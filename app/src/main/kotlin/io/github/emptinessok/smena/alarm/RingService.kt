package io.github.emptinessok.smena.alarm

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import io.github.emptinessok.smena.core.DEFAULT_VOLUME
import io.github.emptinessok.smena.core.MAX_SNOOZES
import io.github.emptinessok.smena.core.Sounds
import io.github.emptinessok.smena.core.cancelled
import io.github.emptinessok.smena.core.snoozed
import io.github.emptinessok.smena.data.Store
import io.github.emptinessok.smena.ui.CapyWidget
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Что звонит прямо сейчас и с какого времени. Тихая музыка перед звонком тоже здесь, у неё есть [until]. */
data class Ringing(
    val label: String,
    val snoozeCount: Int,
    val sound: String = Sounds.DEFAULT,
    val volume: Int = DEFAULT_VOLUME,
    /** Номер обычного будильника; null: звонит график смен. */
    val alarmId: Int? = null,
    /** Мягкий подъём: разбудила музыка, поэтому звонит сразу на своей громкости. */
    val gentle: Boolean = false,
    /** Это ещё не звонок, а тихая музыка: сам он прозвенит в это время. */
    val until: Instant? = null,
    val since: LocalTime = LocalTime.now(),
)

/** Звонит, пока не выключат или не отложат. Экран сигнала может быть закрыт: звук живёт здесь. */
class RingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var sound: AlarmSound? = null
    private var lastStart = 0

    /** Запустить службу не дали, поэтому приёмник к ней привязался, см. [bind]. */
    override fun onBind(intent: Intent?): IBinder? {
        onStartCommand(intent, 0, lastStart)
        return null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        when (intent?.action) {
            ACTION_RING -> {
                val next = Ringing(
                    label = intent.getStringExtra(EXTRA_LABEL) ?: "Будильник",
                    snoozeCount = intent.getIntExtra(EXTRA_COUNT, 0),
                    sound = intent.getStringExtra(EXTRA_SOUND) ?: Sounds.DEFAULT,
                    volume = intent.getIntExtra(EXTRA_VOLUME, DEFAULT_VOLUME),
                    alarmId = intent.getIntExtra(EXTRA_ALARM, 0).takeIf { it > 0 },
                    gentle = intent.getBooleanExtra(EXTRA_GENTLE, false),
                    until = intent.getLongExtra(EXTRA_UNTIL, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
                )
                if (next.until == null) {
                    ring(next)
                    return START_REDELIVER_INTENT
                }
                playMusic(next, next.until)
            }
            ACTION_SNOOZE -> snooze()
            ACTION_DISMISS -> dismiss()
            // «Ещё посплю»: только музыка. Если звонок успел начаться, он звонит дальше.
            ACTION_HUSH -> if (state.value.let { it == null || it.until != null }) {
                Log.i(TAG, "music stopped")
                finishRinging()
            }
            else -> if (state.value == null) stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    /** Тихая музыка перед звонком. Пока что-то звонит, она ни к чему. */
    private fun playMusic(next: Ringing, until: Instant) {
        if (state.value != null) return
        state.value = next
        show(next)
        sound = AlarmSound(this).also {
            it.startQuiet(next.sound, next.volume, Duration.between(Instant.now(), until).toMillis())
        }
        awaitRing(until)
        Log.i(TAG, "music until $until")
    }

    /** Музыка играет, пока не придёт звонок. Система его не прислала: зовём сами, тем же путём. */
    private fun awaitRing(until: Instant) {
        val left = Duration.between(Instant.now(), until).toMillis() + LATE_MILLIS
        if (left > 0) handler.postDelayed({ awaitRing(until) }, left) else sendBroadcast(Scheduler.ringIntent(this, until))
    }

    private fun show(ringing: Ringing, quiet: Boolean = false) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
        } else {
            0
        }
        ServiceCompat.startForeground(this, Notifications.id(ringing), Notifications.ringing(this, ringing, quiet), type)
        Notifications.showRingGroup(this)
        // До Android 14 в режиме «Ограничено» система молча не показывает уведомление службы, а экран сигнала открывает оно.
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.P..Build.VERSION_CODES.TIRAMISU &&
            getSystemService(ActivityManager::class.java).isBackgroundRestricted
        ) {
            Notifications.updateRinging(this, ringing, quiet)
        }
    }

    private fun ring(next: Ringing) {
        // Тихая музыка ещё не звонок: после неё всё начинается как с тишины.
        val current = state.value?.takeIf { it.until == null }
        // Второй будильник поверх первого не должен звучать тише него.
        val ringing = next.copy(volume = maxOf(next.volume, current?.volume ?: 0))
        // Второй будильник, пока открыт экран первого: всплывать поверх него незачем.
        val quiet = screensShown > 0 && current != null
        opened = screensShown > 0
        // Сначала состояние: экран сигнала может открыться прямо из уведомления.
        state.value = ringing
        // Не далось уведомление: звук важнее, звоним без него.
        runCatching { show(ringing, quiet) }.onFailure { Log.e(TAG, "cannot show the ring", it) }
        // Музыку могли выключить в тот же миг, и телефону уже разрешили уснуть.
        AlarmWakeLock.acquire(this)

        handler.removeCallbacksAndMessages(null)
        sound?.stop()
        val settings = Store.read(this).settings
        // До своей громкости звонок доходит не позже середины: иначе за минуту он успел бы только к самому концу.
        val ramp = if (ringing.gentle) 0 else minOf(settings.rampSeconds, settings.ringMinutes * 30)
        sound = AlarmSound(this).also {
            it.start(ringing.sound, ringing.volume, settings.copy(rampSeconds = ramp), alreadyRinging = current != null)
        }
        handler.postDelayed({ timeout() }, settings.ringMinutes * 60_000L)
        handler.postDelayed({ reopen(ringing) }, REOPEN_MILLIS)
        Log.i(TAG, "ringing")
        // Первый так и не выключили, а его экран уже занят вторым.
        if (current != null && current.alarmId != next.alarmId) {
            Notifications.showMissed(this, current.label, current.alarmId)
            Alarms.tryUpdate(this) { it.withoutSnooze(current.alarmId) }
        }
        backUp(ringing)
    }

    private fun backUp(ringing: Ringing) {
        Alarms.backUp(this, ringing)
        handler.postDelayed({ backUp(ringing) }, BACKUP_MILLIS)
    }

    /**
     * Сигнал висел уведомлением, а телефон заперли или закрыли чужой будильник, который стоял поверх блокировки.
     * Android тогда сам открывает экран сигнала, но в 14 сам же себе это и запрещает. Поэтому там показываем
     * новое уведомление: по нему открыть можно.
     */
    private fun reopen(ringing: Ringing) {
        if (opened || Build.VERSION.SDK_INT != Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        if (getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
            getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
        ) {
            Notifications.renewRinging()
            runCatching { show(ringing) }.onFailure { Log.e(TAG, "cannot show the ring", it) }
        }
        handler.postDelayed({ reopen(ringing) }, REOPEN_MILLIS)
    }

    /** [unanswered]: никто не отозвался, откладываем сами. */
    private fun snooze(unanswered: Boolean = false) {
        val ringing = state.value
        if (ringing == null) {
            stopSelf(lastStart)
            return
        }
        val snooze = Alarms.update(this) {
            it.snoozed(
                Instant.now(), ringing.label, ringing.snoozeCount,
                ringing.sound, ringing.volume, ringing.alarmId, unanswered = unanswered,
            )
        }.snoozes.last()
        Notifications.showSnoozed(this, snooze)
        Log.i(TAG, "snoozed until ${snooze.at}")
        finishRinging()
        if (!unanswered) answered()
    }

    /** Выключили. Если ещё играла музыка, не будет и самого звонка. */
    private fun dismiss() {
        val ringing = state.value
        val until = ringing?.until
        // Сначала тишина: иначе Alarms.update сам попросит музыку замолчать.
        state.value = null
        if (until != null) {
            cancelled = until
            Alarms.update(this) { it.cancelled(until, ZoneId.systemDefault()) }
        } else if (ringing != null) {
            Alarms.tryUpdate(this) { it.withoutSnooze(ringing.alarmId) }
        }
        Log.i(TAG, "dismissed")
        finishRinging()
        if (ringing != null) answered()
    }

    /** Кто отложился сам, пока человек спал, теперь не вернётся. Чтобы он не пропал молча, остаётся уведомление. */
    private fun answered() {
        val slept = Store.read(this).snoozes.filter { it.unanswered != null }
        if (slept.isEmpty()) return
        Alarms.tryUpdate(this) { it.answered() }
        slept.forEach { Notifications.showMissed(this, it.label, it.alarmId, it.unanswered!!) }
    }

    /** Никто не отозвался: откладываем сами, а после нескольких попыток сообщаем о пропуске. */
    private fun timeout() {
        val ringing = state.value ?: return
        if (ringing.snoozeCount < MAX_SNOOZES) {
            snooze(unanswered = true)
        } else {
            Notifications.showMissed(this, ringing.label, ringing.alarmId)
            // За последним разом тоже стоит запасной, а теперь он ни к чему.
            Alarms.tryUpdate(this) { it.withoutSnooze(ringing.alarmId) }
            finishRinging()
        }
    }

    private fun finishRinging() {
        state.value = null
        handler.removeCallbacksAndMessages(null)
        sound?.stop()
        sound = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        AlarmWakeLock.release()
        // Не просто stopSelf(): звонок мог прийти в этот самый миг, и служба ему нужна.
        stopSelf(lastStart)
        // Обычно привязки нет, и система отвечает ошибкой.
        runCatching { applicationContext.unbindService(connection) }
        // Пока звонило, отложенный сигнал этого же будильника виджет не показывал.
        CapyWidget.refresh(this)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        sound?.stop()
        sound = null
        state.value = null
        Notifications.cancelRinging(this)
        AlarmWakeLock.release()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_RING = "io.github.emptinessok.smena.RING"
        const val ACTION_SNOOZE = "io.github.emptinessok.smena.SNOOZE"
        const val ACTION_DISMISS = "io.github.emptinessok.smena.DISMISS"
        const val ACTION_HUSH = "io.github.emptinessok.smena.HUSH"
        private const val EXTRA_LABEL = "label"
        private const val EXTRA_COUNT = "count"
        private const val EXTRA_SOUND = "sound"
        private const val EXTRA_VOLUME = "volume"
        private const val EXTRA_ALARM = "alarm"
        private const val EXTRA_GENTLE = "gentle"
        private const val EXTRA_UNTIL = "until"
        private const val LATE_MILLIS = 5_000L
        private const val BACKUP_MILLIS = 60 * 1000L
        private const val REOPEN_MILLIS = 10_000L

        private val state = MutableStateFlow<Ringing?>(null)

        /** Что звонит прямо сейчас; null значит тишина. */
        val ringing: StateFlow<Ringing?> = state.asStateFlow()

        /** Звонок, который последним отменили под музыку. */
        var cancelled: Instant? = null
            private set

        private var screensShown = 0

        /** Экран этого звонка уже открывался. */
        private var opened = false

        /**
         * Экран сигнала показался или скрылся. Пока он перед глазами, всплывающее уведомление о том же
         * сигнале только закрывает время. Ушли с экрана, не выключив, — оно снова на виду.
         */
        fun onRingScreen(context: Context, shown: Boolean, recreating: Boolean = false) {
            // Счётчик, а не флажок: новый экран может появиться раньше, чем старый доложит, что скрылся.
            screensShown += if (shown) 1 else -1
            if (shown) opened = true
            val ringing = state.value ?: return
            // Экран пересоздаётся (смена темы, шрифта) или дисплей гаснет: напоминать о себе незачем.
            val dark = !context.getSystemService(PowerManager::class.java).isInteractive
            if (!shown && (screensShown > 0 || recreating || dark)) return
            Notifications.updateRinging(context, ringing, quiet = shown)
        }

        fun ringIntent(context: Context, ringing: Ringing): Intent =
            Intent(context, RingService::class.java)
                .setAction(ACTION_RING)
                .putExtra(EXTRA_LABEL, ringing.label)
                .putExtra(EXTRA_COUNT, ringing.snoozeCount)
                .putExtra(EXTRA_SOUND, ringing.sound)
                .putExtra(EXTRA_VOLUME, ringing.volume)
                .putExtra(EXTRA_ALARM, ringing.alarmId ?: 0)
                .putExtra(EXTRA_GENTLE, ringing.gentle)
                .putExtra(EXTRA_UNTIL, ringing.until?.toEpochMilli() ?: 0)

        private val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) = Unit
            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }

        /**
         * До Android 12 в режиме «Ограничено» система молча не запускает службу, если приложением
         * не пользовались больше минуты, то есть каждую ночь. А привязаться к ней разрешает.
         * С Android 12 звонку запуск разрешён, а приложение без запущенной службы система может заморозить.
         */
        fun bind(context: Context, ringing: Ringing): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return false
            // Адрес у каждого звонка свой: по прежнему система второй раз onBind не вызовет.
            val address = Uri.fromParts("ring", "${SystemClock.elapsedRealtime()}", null)
            return context.applicationContext
                .bindService(ringIntent(context, ringing).setData(address), connection, Context.BIND_AUTO_CREATE)
        }

        fun actionIntent(context: Context, action: String): Intent =
            Intent(context, RingService::class.java).setAction(action)
    }
}
