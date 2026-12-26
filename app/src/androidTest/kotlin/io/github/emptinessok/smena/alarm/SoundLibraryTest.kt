package io.github.emptinessok.smena.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import io.github.emptinessok.smena.R
import io.github.emptinessok.smena.core.DEFAULT_VOLUME
import io.github.emptinessok.smena.core.Settings
import io.github.emptinessok.smena.core.Sounds
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Мелодии на настоящем проигрывателе: встроенные, свои файлы и то, что вместо звука подсунуть нельзя. */
class SoundLibraryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext

    @Before
    @After
    fun forgetOwnSounds() = SoundLibrary.own(context).forEach { SoundLibrary.delete(context, it) }

    /** Файл с таким именем, как будто его выбрал человек. */
    private fun file(name: String, write: (File) -> Unit): Uri {
        val file = File(context.cacheDir, name)
        write(file)
        file.deleteOnExit()
        return Uri.fromFile(file)
    }

    private fun song(name: String): Uri = file(name) { target ->
        context.resources.openRawResource(R.raw.kapel).use { input -> target.outputStream().use { input.copyTo(it) } }
    }

    private fun lengthOf(source: SoundSource): Int {
        val player = MediaPlayer()
        return try {
            SoundLibrary.load(context, player, source)
            player.prepare()
            player.duration
        } finally {
            player.release()
        }
    }

    @Test
    fun everyBuiltInSoundOpensAndIsItsOwn() {
        val sounds = (Sounds.builtIn + Sounds.calm).distinct()
        assertEquals(sounds.size, sounds.map { SoundLibrary.resource(it.id) }.toSet().size)
        for (sound in sounds) {
            val length = lengthOf(SoundLibrary.sources(context, sound.id).first())
            assertTrue("${sound.title}: $length", length > 5_000)
        }
    }

    @Test
    fun ownFileIsAddedPlayedAndDeleted() {
        val uri = song("Моя песня.ogg")
        assertEquals(ImportResult.Added("own:Моя песня.ogg"), SoundLibrary.add(context, uri))
        // Тот же файл второй раз не затирает первый.
        assertEquals(ImportResult.Added("own:Моя песня (2).ogg"), SoundLibrary.add(context, uri))
        assertEquals(listOf("own:Моя песня (2).ogg", "own:Моя песня.ogg"), SoundLibrary.own(context).sorted())

        val sound = "own:Моя песня.ogg"
        val sources = SoundLibrary.sources(context, sound)
        assertTrue(sources.first() is SoundSource.Stored)
        assertTrue(lengthOf(sources.first()) > 5_000)

        // Файла больше нет: звонит «Рассвет».
        SoundLibrary.delete(context, sound)
        assertEquals(SoundLibrary.fallback, SoundLibrary.sources(context, sound))
    }

    @Test
    fun notASoundIsRefused() {
        val text = file("письмо.mp3") { it.writeText("Это не музыка. ".repeat(500)) }
        assertEquals(ImportResult.Unreadable, SoundLibrary.add(context, text))
        val picture = file("картинка.mp3") { target ->
            context.resources.openRawResource(R.font.golos_bold).use { input -> target.outputStream().use { input.copyTo(it) } }
        }
        assertEquals(ImportResult.Unreadable, SoundLibrary.add(context, picture))
        assertEquals(emptyList<String>(), SoundLibrary.own(context))
    }

    @Test
    fun tooBigFileIsRefused() {
        val big = file("концерт.wav") { target ->
            target.outputStream().use { out -> repeat(31) { out.write(ByteArray(1024 * 1024)) } }
        }
        assertEquals(ImportResult.TooBig, SoundLibrary.add(context, big))
        assertEquals(emptyList<String>(), SoundLibrary.own(context))
        // И если такой отдало окно мелодий телефона.
        assertFalse(SoundLibrary.keep(context, big.toString()))
    }

    /** Свой файл испортился после добавления: сигнал обязан зазвучать всё равно. */
    @Test
    fun brokenOwnFileStillRings() {
        val sound = (SoundLibrary.add(context, song("песня.ogg")) as ImportResult.Added).sound
        val stored = (SoundLibrary.sources(context, sound).first() as SoundSource.Stored).file
        stored.writeText("испорчен")

        val audio = context.getSystemService(AudioManager::class.java)
        lateinit var alarm: AlarmSound
        instrumentation.runOnMainSync {
            alarm = AlarmSound(context)
            alarm.start(sound, DEFAULT_VOLUME, Settings(vibrate = false))
        }
        Thread.sleep(1_500)
        val playing = audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_ALARM }
        instrumentation.runOnMainSync { alarm.stop() }
        assertTrue("сигнал молчит", playing)
    }

    /** Громкость сигнала от ползунка телефона не зависит: на время звонка он встаёт на максимум. */
    @Test
    fun phoneVolumeGoesUpForTheRingAndComesBack() {
        val audio = context.getSystemService(AudioManager::class.java)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 2, 0)
        lateinit var alarm: AlarmSound
        instrumentation.runOnMainSync {
            alarm = AlarmSound(context)
            alarm.start(Sounds.DEFAULT, 1, Settings(vibrate = false))
        }
        Thread.sleep(1_000)
        val ringing = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        instrumentation.runOnMainSync { alarm.stop() }
        Thread.sleep(500)
        assertEquals(max to 2, ringing to audio.getStreamVolume(AudioManager.STREAM_ALARM))
    }
}
