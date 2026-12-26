package io.github.emptinessok.smena.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.emptinessok.smena.alarm.AlarmSound
import io.github.emptinessok.smena.alarm.ImportResult
import io.github.emptinessok.smena.alarm.RingService
import io.github.emptinessok.smena.alarm.SoundLibrary
import io.github.emptinessok.smena.alarm.SoundSource
import io.github.emptinessok.smena.alarm.TAG
import io.github.emptinessok.smena.core.AlarmState
import io.github.emptinessok.smena.core.BuiltInSound
import io.github.emptinessok.smena.core.Sounds
import io.github.emptinessok.smena.core.VOLUMES
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Название мелодии для показа. У мелодии из телефона его знает только система. */
fun soundTitle(context: Context, sound: String): String =
    Sounds.title(sound)
        ?: runCatching { RingtoneManager.getRingtone(context, Uri.parse(sound))?.getTitle(context) }.getOrNull()
        ?: "Мелодия телефона"

/**
 * Прослушивание при выборе мелодии и громкости. Звучит так же громко, как прозвучит сам будильник.
 * Чужая музыка на это время замолкает.
 */
@Stable
class SoundPreview(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(AlarmSound.alarmAttributes())
        .build()

    /** Мелодия, которая играет сейчас. */
    var playing by mutableStateOf<String?>(null)
        private set

    private var player: MediaPlayer? = null
    private var gain = 1f

    /** Первое нажатие включает, повторное выключает. */
    fun toggle(sound: String, volume: Int) = if (playing == sound) stop() else play(sound, volume)

    /** Если [sound] уже играет, меняет только громкость. */
    fun play(sound: String, volume: Int) {
        if (playing != sound) stop()
        gain = AlarmSound.prepare(context, volume)
        val current = player
        if (current != null) {
            current.setVolume(gain, gain)
        } else {
            audio.requestAudioFocus(focus)
            start(sound, SoundLibrary.sources(context, sound))
        }
    }

    fun stop() {
        if (player == null) return
        release()
        finish()
    }

    private fun finish() {
        audio.abandonAudioFocusRequest(focus)
        // Если зазвонил будильник, громкость телефона теперь его: вернёт её он сам.
        if (RingService.ringing.value == null) AlarmSound.restoreVolume(context)
    }

    private fun release() {
        player?.let {
            runCatching { it.stop() }
            it.release()
        }
        player = null
        playing = null
    }

    private fun start(sound: String, sources: List<SoundSource>) {
        val source = sources.firstOrNull()
        if (source == null) {
            finish()
            return
        }
        val media = MediaPlayer()
        player = media
        playing = sound
        // Не открылась: пробуем следующий источник, как это сделал бы сам сигнал.
        fun next() {
            if (player !== media) return
            release()
            start(sound, sources.drop(1))
        }
        try {
            media.setAudioAttributes(AlarmSound.alarmAttributes())
            SoundLibrary.load(context, media, source)
            media.setVolume(gain, gain)
            media.setOnPreparedListener { if (player === it) it.start() }
            media.setOnCompletionListener { if (player === it) stop() }
            media.setOnErrorListener { _, _, _ ->
                next()
                true
            }
            media.prepareAsync()
        } catch (e: Exception) {
            Log.w(TAG, "cannot preview $source", e)
            next()
        }
    }
}

/** Прослушивание, которое замолкает само, когда с экрана ушли. */
@Composable
private fun rememberSoundPreview(): SoundPreview {
    val context = LocalContext.current
    val preview = remember { SoundPreview(context) }
    DisposableEffect(preview) { onDispose { preview.stop() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { preview.stop() }
    return preview
}

/**
 * Громкость сигнала столбиками: нажать или провести пальцем. Выбранную сразу слышно:
 * мелодия [sound] несколько секунд играет так, как прозвучит будильник.
 */
@Composable
fun VolumePicker(sound: String, volume: Int, onChange: (Int) -> Unit) {
    val paper = LocalPaper.current
    val preview = rememberSoundPreview()
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(tries) {
        delay(3_000)
        preview.stop()
    }

    val steps = VOLUMES.last
    val set: (Int) -> Unit = { value ->
        val next = value.coerceIn(VOLUMES)
        // Палец ведут по столбикам: одна и та же громкость приходит много раз.
        if (next != volume || preview.playing == null) {
            if (next != volume) onChange(next)
            preview.play(sound, next)
            tries++
        }
    }
    val choose by rememberUpdatedState(set)

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .pointerInput(Unit) { detectTapGestures { choose((it.x / size.width * steps).toInt() + 1) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { event, _ -> choose((event.position.x / size.width * steps).toInt() + 1) }
            }
            .semantics {
                contentDescription = "Громкость сигнала"
                progressBarRangeInfo = ProgressBarRangeInfo(volume.toFloat(), 1f..steps.toFloat(), steps - 2)
                setProgress { value ->
                    choose(value.roundToInt())
                    true
                }
            },
    ) {
        val gap = 4.dp.toPx()
        val width = (size.width - gap * (steps - 1)) / steps
        repeat(steps) { index ->
            val height = size.height * (0.3f + 0.7f * (index + 1) / steps)
            drawRoundRect(
                color = if (index < volume) ACCENT else paper.faint,
                topLeft = Offset(index * (width + gap), size.height - height),
                size = Size(width, height),
                cornerRadius = CornerRadius(8.dp.toPx()),
            )
        }
    }
}

@Composable
fun rememberSoundTitle(sound: String): String {
    val context = LocalContext.current
    return remember(sound) { soundTitle(context, sound) }
}

/** Строка с тем, что выбрано: «Мелодия», «Мягкий подъём». Нажатие открывает шторку. */
@Composable
fun ValueRow(title: String, value: String, height: Dp, weight: FontWeight, onClick: () -> Unit) {
    val paper = LocalPaper.current
    Row(Modifier.fillMaxWidth().heightIn(min = height).springClick(onClick), verticalAlignment = Alignment.CenterVertically) {
        Label(title, Modifier.padding(end = 16.dp), size = 17.sp, weight = weight)
        Label(value, Modifier.weight(1f), size = 17.sp, color = paper.soft, align = TextAlign.End, maxLines = 1)
        LineIcon(Icons.FORWARD, paper.soft, Modifier.padding(start = 8.dp), size = 18.dp, stroke = 2.4f)
    }
    Divider()
}

/** Шторка выбора мелодии, [sounds] в ней встроенные. Выбор действует сразу. */
@Composable
fun BoxScope.SoundSheet(
    visible: Boolean,
    state: AlarmState,
    actions: Actions,
    selected: String,
    volume: Int,
    onChoose: (String) -> Unit,
    title: String = "Мелодия",
    sounds: List<BuiltInSound> = Sounds.builtIn,
    onDismiss: () -> Unit,
) = Sheet(visible, onDismiss) {
    Label(title, Modifier.padding(bottom = 16.dp), size = 22.sp, weight = FontWeight.Bold)
    SoundPicker(state, actions, selected, volume, sounds, onChoose)
    SolidButton("Готово", Modifier.padding(top = 12.dp), onClick = onDismiss)
}

/** Встроенные мелодии в два столбца, под ними свои, ниже вход к файлам и мелодиям телефона. */
@Composable
private fun SoundPicker(
    state: AlarmState,
    actions: Actions,
    selected: String,
    volume: Int,
    sounds: List<BuiltInSound>,
    onChoose: (String) -> Unit,
) {
    val context = LocalContext.current
    val paper = LocalPaper.current
    val scope = rememberCoroutineScope()
    val preview = rememberSoundPreview()

    var own by remember { mutableStateOf(SoundLibrary.own(context)) }
    // Мелодия телефона остаётся на виду, пока шторка открыта, даже если слушают уже другую.
    var phone by rememberSaveable { mutableStateOf(selected.takeIf { Sounds.isPhone(it) }) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirming by rememberSaveable { mutableStateOf<String?>(null) }

    fun choose(sound: String) {
        confirming = null
        note = null
        onChoose(sound)
        preview.play(sound, volume)
    }

    // Мелодию телефона сначала копируем к себе: так она прозвучит и после перезагрузки.
    fun choosePhone(sound: String) {
        scope.launch {
            if (withContext(Dispatchers.IO) { SoundLibrary.keep(context, sound) }) {
                phone = sound
                choose(sound)
            } else {
                note = "Эта мелодия не читается или больше 30\u00A0МБ. Оставил прежнюю."
            }
        }
    }

    val addFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            note = null
            scope.launch {
                val result = withContext(Dispatchers.IO) { SoundLibrary.add(context, uri) }
                busy = false
                own = SoundLibrary.own(context)
                when (result) {
                    is ImportResult.Added -> choose(result.sound)
                    ImportResult.TooBig -> note = "Файл больше 30\u00A0МБ. Возьмите покороче."
                    ImportResult.Unreadable -> note = "Этот файл не открылся как звук. Подойдут mp3, m4a, ogg и wav."
                }
            }
        }
    }

    val phonePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val uri = IntentCompat.getParcelableExtra(data, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            Log.i(TAG, "picked $uri")
            if (uri != null) choosePhone(uri.toString())
        } else {
            Log.i(TAG, "picker closed without a choice: ${result.resultCode}")
        }
    }

    fun delete(sound: String) {
        preview.stop()
        actions.update { it.withoutSound(sound) }
        SoundLibrary.delete(context, sound)
        own = SoundLibrary.own(context)
        confirming = null
        if (selected == sound) onChoose(Sounds.DEFAULT)
    }

    /** Нажатие выбирает и сразу играет, повторное останавливает. */
    @Composable
    fun Melody(sound: String, title: String, size: TextUnit, modifier: Modifier) {
        val chosen = selected == sound
        val playing = preview.playing == sound
        val color = if (chosen) paper.onSolid else paper.ink
        Row(
            modifier
                .heightIn(min = 52.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(if (chosen) paper.solid else Color.Transparent)
                .selectable(selected = chosen, role = Role.RadioButton) {
                    when {
                        chosen -> preview.toggle(sound, volume)
                        Sounds.isPhone(sound) -> choosePhone(sound)
                        else -> choose(sound)
                    }
                }
                .semantics { if (chosen) contentDescription = (if (playing) "Остановить: " else "Послушать: ") + title }
                .padding(start = 14.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(title, Modifier.weight(1f), size, FontWeight.SemiBold, color, lineHeight = size * 1.2f, maxLines = 2)
            if (chosen) LineIcon(if (playing) Icons.STOP else Icons.PLAY, color, size = 18.dp, stroke = 1.8f, filled = true)
        }
    }

    BoxWithConstraints {
        // Буквы растут с системным шрифтом, пока «Колокольчики» помещаются в свой столбец: слово посередине не рвём.
        val size = with(LocalDensity.current) {
            ((maxWidth / 2 - 46.dp) / 7.3f).coerceAtLeast(12.dp).coerceAtMost(16.sp.toDp()).toSp()
        }
        Column(Modifier.clip(RoundedCornerShape(30.dp)).background(paper.faint).padding(4.dp)) {
            sounds.chunked(2).forEach { pair ->
                Row { pair.forEach { Melody(it.id, it.title, size, Modifier.weight(1f)) } }
            }
            phone?.let { Melody(it, remember(it) { soundTitle(context, it) }, size, Modifier.fillMaxWidth()) }
            own.forEach { sound ->
                val title = Sounds.title(sound).orEmpty()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Melody(sound, title, size, Modifier.weight(1f))
                    if (confirming == sound) {
                        Box(
                            Modifier
                                .padding(start = 6.dp)
                                .springClick({ delete(sound) })
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .background(paper.ink)
                                .padding(horizontal = 16.dp)
                                .semantics { contentDescription = "Точно удалить: $title" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Label("Удалить", size = 15.sp, weight = FontWeight.Bold, color = paper.bg)
                        }
                    } else {
                        Box(
                            Modifier
                                .size(48.dp)
                                .springClick({ confirming = sound })
                                .semantics { contentDescription = "Удалить: $title" },
                            contentAlignment = Alignment.Center,
                        ) {
                            LineIcon(Icons.TRASH, paper.soft, size = 22.dp, stroke = 2f)
                        }
                    }
                }
                if (confirming == sound) {
                    Label(
                        if (sound == selected || sound in state.usedSounds()) {
                            "Будильники с этой мелодией перейдут на «Рассвет»."
                        } else {
                            "Файл удалится только из приложения."
                        },
                        Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        size = 14.sp,
                        color = paper.soft,
                    )
                }
            }
        }
    }

    Source(if (busy) "Добавляю…" else "Своя песня из файла", "mp3, m4a, ogg или wav до 30\u00A0МБ", Icons.PLUS) {
        if (!busy) {
            runCatching { addFile.launch(arrayOf("audio/*", "application/ogg")) }
                .onFailure { note = "На этом телефоне не нашлось окна для выбора файлов." }
        }
    }
    Divider()
    Source("Мелодии телефона", null, Icons.FORWARD) {
        runCatching {
            phonePicker.launch(
                Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                    .putExtra(
                        RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                        selected.takeIf { Sounds.isPhone(it) }?.let { Uri.parse(it) },
                    ),
            )
        }.onFailure { note = "Список мелодий телефона не открылся." }
    }
    note?.let { Label(it, Modifier.padding(top = 4.dp, bottom = 8.dp), size = 15.sp, color = paper.soft) }
}

/** Откуда ещё взять мелодию. */
@Composable
private fun Source(title: String, hint: String?, icon: String, onClick: () -> Unit) {
    val paper = LocalPaper.current
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).springClick(onClick), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Label(title, size = 17.sp, weight = FontWeight.SemiBold)
            if (hint != null) Label(hint, size = 14.sp, color = paper.soft)
        }
        LineIcon(icon, paper.ink, size = 20.dp, stroke = 2.4f)
    }
}
