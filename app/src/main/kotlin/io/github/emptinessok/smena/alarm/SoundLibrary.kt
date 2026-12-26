package io.github.emptinessok.smena.alarm

import android.content.Context
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.Settings as SystemSettings
import android.util.Log
import androidx.annotation.RawRes
import io.github.emptinessok.smena.R
import io.github.emptinessok.smena.core.Sounds
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** Откуда проигрывателю читать мелодию. */
sealed interface SoundSource {
    data class Builtin(@param:RawRes val res: Int) : SoundSource
    data class Stored(val file: File) : SoundSource
    data class Phone(val uri: Uri) : SoundSource
}

/** Чем кончилось добавление своего файла. */
sealed interface ImportResult {
    data class Added(val sound: String) : ImportResult
    data object TooBig : ImportResult
    data object Unreadable : ImportResult
}

/**
 * Мелодии: встроенные, из телефона и свои. Всё, что должно звучать на сигнале, лежит в памяти,
 * доступной сразу после перезагрузки, ещё до того, как телефон разблокировали.
 */
object SoundLibrary {
    const val MAX_BYTES = 30L * 1024 * 1024

    private fun root(context: Context) = context.createDeviceProtectedStorageContext().filesDir

    /** Файлы, добавленные пользователем. */
    private fun ownFolder(context: Context) = File(root(context), "sounds")

    /** Копии выбранных мелодий телефона. */
    private fun copyFolder(context: Context) = File(root(context), "melody")

    private fun copyName(uri: String) = Integer.toHexString(uri.hashCode())

    @RawRes
    fun resource(id: String): Int = when (id) {
        "kolokolchiki" -> R.raw.kolokolchiki
        "marimba" -> R.raw.marimba
        "kapel" -> R.raw.kapel
        "les" -> R.raw.les
        "shkatulka" -> R.raw.shkatulka
        "podyom" -> R.raw.podyom
        "klassika" -> R.raw.klassika
        "tihoe" -> R.raw.tihoe
        else -> R.raw.rassvet
    }

    /** Встроенный «Рассвет»: он есть всегда. */
    val fallback: List<SoundSource> = listOf(SoundSource.Builtin(R.raw.rassvet))

    /** Что играть: по порядку, пока что-то не откроется. Последним всегда стоит «Рассвет». */
    fun sources(context: Context, sound: String): List<SoundSource> {
        val own = Sounds.ownFile(sound)
        val chosen: List<SoundSource> = when {
            own != null -> listOfNotNull(
                File(ownFolder(context), own).takeIf { it.length() > 0 }?.let { SoundSource.Stored(it) },
            )
            Sounds.isPhone(sound) -> listOfNotNull(
                File(copyFolder(context), copyName(sound)).takeIf { it.length() > 0 }?.let { SoundSource.Stored(it) },
                SoundSource.Phone(Uri.parse(sound)),
            )
            else -> listOf(SoundSource.Builtin(resource(sound)))
        }
        return (chosen + fallback).distinct()
    }

    /** Подключает источник к проигрывателю; бросает исключение, если прочитать его нельзя. */
    fun load(context: Context, player: MediaPlayer, source: SoundSource) {
        when (source) {
            is SoundSource.Builtin -> context.resources.openRawResourceFd(source.res).use {
                player.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
            is SoundSource.Stored -> player.setDataSource(context, Uri.fromFile(source.file))
            is SoundSource.Phone -> player.setDataSource(context, source.uri)
        }
    }

    /** Добавленные мелодии по алфавиту. */
    fun own(context: Context): List<String> =
        ownFolder(context).listFiles()
            ?.filter { it.isFile && !it.name.startsWith(".") }
            ?.map { Sounds.own(it.name) }
            ?.sortedBy { Sounds.title(it).orEmpty().lowercase() }
            .orEmpty()

    /** Копирует выбранный файл к себе и проверяет, что он играет. Долго: не на главном потоке. */
    fun add(context: Context, uri: Uri): ImportResult {
        val folder = ownFolder(context).apply { mkdirs() }
        val draft = File(folder, ".draft")
        return try {
            val whole = context.contentResolver.openInputStream(uri)!!.use { input ->
                draft.outputStream().use { copyLimited(input, it) }
            }
            when {
                !whole -> ImportResult.TooBig
                !playable(context, draft) -> ImportResult.Unreadable
                else -> {
                    val name = Sounds.freeFileName(displayName(context, uri), folder.list()?.toSet().orEmpty())
                    if (draft.renameTo(File(folder, name))) ImportResult.Added(Sounds.own(name)) else ImportResult.Unreadable
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "cannot add $uri", e)
            ImportResult.Unreadable
        } finally {
            draft.delete()
        }
    }

    fun delete(context: Context, sound: String) {
        Sounds.ownFile(sound)?.let { File(ownFolder(context), it).delete() }
    }

    /**
     * Делает копию мелодии телефона, чтобы она играла и до разблокировки, и после удаления оригинала.
     * false: прочитать её не получается или она больше [MAX_BYTES]. Остальные мелодии уже лежат у приложения.
     * Мелодию «по умолчанию» не копируем: Android и так держит её доступной, и она может смениться.
     */
    fun keep(context: Context, sound: String): Boolean {
        if (!Sounds.isPhone(sound)) return true
        val uri = Uri.parse(sound)
        if (uri.authority == SystemSettings.AUTHORITY) return true
        val folder = copyFolder(context).apply { mkdirs() }
        val target = File(folder, copyName(sound))
        val draft = File(folder, "draft")
        return try {
            val whole = context.contentResolver.openInputStream(uri)!!.use { input ->
                draft.outputStream().use { copyLimited(input, it) }
            }
            whole && draft.length() > 0 && draft.renameTo(target)
        } catch (e: Exception) {
            Log.w(TAG, "cannot copy $uri", e)
            // Оригинал уже не читается, а прежняя копия годится.
            target.length() > 0
        } finally {
            draft.delete()
        }
    }

    /** Убирает копии мелодий, на которых больше ничего не звонит. */
    fun dropUnused(context: Context, used: Set<String>) {
        val needed = used.map { copyName(it) }.toSet()
        copyFolder(context).listFiles()?.filter { it.name !in needed }?.forEach { it.delete() }
    }

    private fun copyLimited(input: InputStream, output: OutputStream): Boolean {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return true
            total += read
            if (total > MAX_BYTES) return false
            output.write(buffer, 0, read)
        }
    }

    /** Файл открывается, и в нём есть звук, который этот телефон умеет раскодировать. */
    private fun playable(context: Context, file: File): Boolean {
        val player = MediaPlayer()
        return try {
            load(context, player, SoundSource.Stored(file))
            player.prepare()
            // Длина бывает неизвестна (-1), это не беда; ноль значит, что звука нет.
            player.duration != 0 && hasKnownSound(file)
        } catch (e: Exception) {
            Log.w(TAG, "not a sound: $file", e)
            false
        } finally {
            player.release()
        }
    }

    /** Видео без звука и редкие кодеки проигрыватель открывает без ошибки, но молчит. */
    private fun hasKnownSound(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.path)
            val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }
            (0 until extractor.trackCount)
                .mapNotNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) }
                .filter { it.startsWith("audio/") }
                .any { type ->
                    type == MediaFormat.MIMETYPE_AUDIO_RAW ||
                        decoders.any { decoder -> decoder.supportedTypes.any { it.equals(type, ignoreCase = true) } }
                }
        } catch (e: Exception) {
            // Разобрать дорожки не вышло, но проигрыватель файл открыл: верим ему.
            Log.w(TAG, "cannot inspect $file", e)
            true
        } finally {
            extractor.release()
        }
    }

    private fun displayName(context: Context, uri: Uri): String {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()
        return name ?: uri.lastPathSegment.orEmpty()
    }
}
