package io.github.emptinessok.smena.alarm

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import io.github.emptinessok.smena.core.Settings
import io.github.emptinessok.smena.core.VOLUMES
import io.github.emptinessok.smena.core.gain
import io.github.emptinessok.smena.core.quietGain
import io.github.emptinessok.smena.data.Store
import kotlin.math.roundToInt

/** Звук и вибрация сигнала. Идут по «будильничному» каналу, поэтому беззвучный режим им не мешает. */
internal class AlarmSound(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val attributes = alarmAttributes()
    private val vibrator: Vibrator =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            context.getSystemService(Vibrator::class.java)
        }

    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null

    /** Громкость проигрывателя сейчас и та, до которой она дойдёт: растёт, пока сигнал набирает силу. */
    private var volume = 1f
    private var full = 1f

    /** Это звонок, а не тихая музыка: если он молчит, пусть хотя бы вибрирует, даже когда вибрация выключена. */
    private var ring = false
    private var vibrating = false

    /**
     * [level]: громкость сигнала, см. [VOLUMES].
     * [alreadyRinging]: другой сигнал уже звонил, и начинать снова с шёпота незачем.
     */
    fun start(sound: String, level: Int, settings: Settings, alreadyRinging: Boolean = false) {
        ring = true
        // Прямо в ухо начинаем тихо, даже если нарастание выключено.
        val rampSeconds = if (intoTheEar(audio)) maxOf(settings.rampSeconds, EAR_RAMP_SECONDS) else settings.rampSeconds
        val rampMillis = if (alreadyRinging) 0L else rampSeconds * 1000L
        start(sound, level, rampMillis) { FIRST_VOLUME + (1f - FIRST_VOLUME) * it * it }
        if (settings.vibrate) handler.postDelayed({ vibrate() }, minOf(rampMillis / 2, 10_000L))
    }

    /** Музыка до звонка: начинается еле слышно и растёт [millis], пока он не придёт. */
    fun startQuiet(sound: String, level: Int, millis: Long) = start(sound, level, millis, ::quietGain)

    /** [curve]: какая часть громкости звучит на какой доле пути [millis]. */
    private fun start(sound: String, level: Int, millis: Long, curve: (Float) -> Float) {
        full = prepare(context, level)
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .build()
            .also { audio.requestAudioFocus(it) }
        volume = full * curve(if (millis > 0) 0f else 1f)
        play(SoundLibrary.sources(context, sound))
        if (millis > 0) ramp(SystemClock.elapsedRealtime(), millis, curve)
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        player?.let {
            runCatching { it.stop() }
            it.release()
        }
        player = null
        vibrator.cancel()
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
        restoreVolume(context)
    }

    /** Включает первую мелодию, которая открывается. Не открылась ни одна: пробует снова, молчать нельзя. */
    private fun play(sources: List<SoundSource>) {
        for ((index, source) in sources.withIndex()) {
            val rest = sources.drop(index + 1)
            val media = open(source, rest) ?: continue
            player = media
            watch(media, rest)
            return
        }
        if (ring) vibrate()
        handler.postDelayed({ play(SoundLibrary.fallback) }, RETRY_MILLIS)
    }

    /**
     * Мелодия открылась, но стоит на месте: телефон молчит, а проигрыватель об ошибке не сообщает.
     * [still]: сколько проверок подряд она не сдвинулась с [last].
     */
    private fun watch(media: MediaPlayer, rest: List<SoundSource>, last: Int = -1, still: Int = 0) {
        if (player !== media) return
        val position = media.currentPosition
        val now = if (position == last) still + 1 else 0
        if (now == STILL_LIMIT) {
            Log.w(TAG, "stuck at $position")
            if (ring) vibrate()
            replace(media, rest)
            return
        }
        // Промежутки разные: иначе короткая мелодия, идущая по кругу, каждый раз попадалась бы на том же месте.
        handler.postDelayed({ watch(media, rest, position, now) }, if (now % 2 == 0) 700 else 1_100)
    }

    private fun open(source: SoundSource, rest: List<SoundSource>): MediaPlayer? {
        val media = MediaPlayer()
        val name = when (source) {
            is SoundSource.Builtin -> "builtin ${context.resources.getResourceEntryName(source.res)}"
            is SoundSource.Stored -> "file://${source.file.path}"
            is SoundSource.Phone -> source.uri.toString()
        }
        return try {
            media.setAudioAttributes(attributes)
            SoundLibrary.load(context, media, source)
            media.isLooping = true
            media.setVolume(volume, volume)
            media.setOnErrorListener { failed, what, extra ->
                Log.w(TAG, "$name stopped: $what/$extra")
                replace(failed, rest)
                true
            }
            media.prepare()
            // Мелодия идёт по кругу и сама кончиться не должна. Кончилась: файл не умеет повторяться,
            // включаем его заново. А если он оборвался почти сразу, на него надежды нет.
            val startedAt = SystemClock.elapsedRealtime()
            media.setOnCompletionListener { ended ->
                val short = SystemClock.elapsedRealtime() - startedAt < SHORTEST_MILLIS
                replace(ended, if (short) rest else listOf(source) + rest)
            }
            media.start()
            Log.i(TAG, "playing $name at $full")
            media
        } catch (e: Exception) {
            Log.w(TAG, "cannot play $name", e)
            media.release()
            null
        }
    }

    /** Мелодия осеклась посреди сигнала: берём следующую по списку, в конце всегда встроенная. */
    private fun replace(failed: MediaPlayer, next: List<SoundSource>) {
        if (player !== failed) return
        failed.release()
        player = null
        handler.postDelayed({ play(next.ifEmpty { SoundLibrary.fallback }) }, RETRY_MILLIS)
    }

    private fun ramp(startedAt: Long, duration: Long, curve: (Float) -> Float) {
        handler.post(object : Runnable {
            override fun run() {
                val share = ((SystemClock.elapsedRealtime() - startedAt).toFloat() / duration).coerceIn(0f, 1f)
                volume = full * curve(share)
                player?.setVolume(volume, volume)
                if (share < 1f) handler.postDelayed(this, 200)
            }
        })
    }

    private fun vibrate() {
        if (vibrating) return
        vibrating = true
        val pulse = VibrationEffect.createWaveform(longArrayOf(0, 600, 900), 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(pulse, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(pulse, attributes)
        }
    }

    companion object {
        private const val FIRST_VOLUME = 0.06f
        private const val EAR_RAMP_SECONDS = 15
        private const val RETRY_MILLIS = 500L
        private const val SHORTEST_MILLIS = 2_000L

        /** Около пяти секунд тишины: медленному телефону столько на раскачку хватает. */
        private const val STILL_LIMIT = 6

        /**
         * Устройства, которые носят в ушах. TYPE_BLUETOOTH_SCO здесь нет нарочно: так выглядят
         * и умные часы, и машина, а сам будильник через этот канал не играет.
         */
        @SuppressLint("InlinedApi")
        private val EAR_DEVICES = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_HEARING_AID,
        )

        fun alarmAttributes(): AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        /**
         * Готовит громкость телефона к сигналу и говорит, во сколько раз приглушить проигрыватель,
         * чтобы вышла громкость [level]. Ползунок будильника встаёт на максимум, а убавляет сам проигрыватель:
         * у ползунка есть нижний предел, у каждого телефона свой, и тише него иначе не сделать.
         * Наушники или разговор: звук пришёлся бы прямо в ухо, поэтому громче ползунка не играем.
         */
        fun prepare(context: Context, level: Int): Float {
            val audio = context.getSystemService(AudioManager::class.java)
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            raise(context, audio, if (intoTheEar(audio)) audible(audio) else max)
            return gain(level, audio.getStreamVolume(AudioManager.STREAM_ALARM).toFloat() / max)
        }

        /** Где стоит ползунок будильника в телефоне, по шкале [VOLUMES]. */
        fun phoneVolume(context: Context): Int {
            val audio = context.getSystemService(AudioManager::class.java)
            val share = audible(audio).toFloat() / audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            return (share * VOLUMES.last).roundToInt().coerceIn(VOLUMES)
        }

        /** Ползунок могли выкрутить в самый низ: такой считаем стоящим на середине, молчать нельзя. */
        private fun audible(audio: AudioManager): Int {
            val lowest = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                audio.getStreamMinVolume(AudioManager.STREAM_ALARM)
            } else {
                0
            }
            val current = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            return if (current > lowest) current else (audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) + 1) / 2
        }

        /** Поднимает громкость будильника на время сигнала и запоминает прежнюю, чтобы вернуть. */
        private fun raise(context: Context, audio: AudioManager, level: Int) {
            val current = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            if (level <= current) return
            // Записываем до изменения: если процесс убьют посреди сигнала, громкость всё равно вернётся.
            Store.setVolumeToRestore(context, current)
            runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, level, 0) }
                .onFailure { Log.w(TAG, "cannot raise the alarm volume", it) }
        }

        /** Подключены наушники или идёт разговор. */
        private fun intoTheEar(audio: AudioManager): Boolean {
            val mode = audio.mode
            return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION ||
                audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in EAR_DEVICES }
        }

        /** Возвращает громкость будильника, поднятую на время сигнала. */
        fun restoreVolume(context: Context) {
            val level = Store.volumeToRestore(context) ?: return
            val audio = context.getSystemService(AudioManager::class.java)
            runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, level, 0) }
            // Android 17 приложению в фоне молча отказывает. Тогда помним, пока его не откроют или не зазвонит снова.
            if (audio.getStreamVolume(AudioManager.STREAM_ALARM) == level) Store.setVolumeToRestore(context, null)
        }

        /** То же после сигнала, который оборвался: телефон перезагрузили или приложение убили. */
        fun restoreInterrupted(context: Context) {
            if (RingService.ringing.value != null) return
            val audio = context.getSystemService(AudioManager::class.java)
            val stream = AudioManager.STREAM_ALARM
            // Ползунок уже не на максимуме: его сдвинул сам человек, это его выбор.
            val moved = audio.getStreamVolume(stream) < audio.getStreamMaxVolume(stream)
            if (moved) Store.setVolumeToRestore(context, null) else restoreVolume(context)
        }
    }
}
