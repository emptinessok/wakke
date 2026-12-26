package io.github.emptinessok.smena.core

/** Встроенная мелодия: [id] хранится в настройках, [title] показывается. */
data class BuiltInSound(val id: String, val title: String)

/**
 * Мелодия задаётся одной строкой: идентификатор встроенной, «own:имя файла» для добавленной
 * пользователем или адрес мелодии из телефона («content://…»).
 */
object Sounds {
    const val DEFAULT = "rassvet"

    /** Музыка до звонка, пока не выбрали другую. */
    const val QUIET = "tihoe"
    private const val OWN = "own:"

    /** В порядке показа. */
    val builtIn: List<BuiltInSound> = listOf(
        BuiltInSound(DEFAULT, "Рассвет"),
        BuiltInSound("kolokolchiki", "Колокольчики"),
        BuiltInSound("marimba", "Маримба"),
        BuiltInSound("kapel", "Капель"),
        BuiltInSound("les", "Утро в лесу"),
        BuiltInSound("shkatulka", "Музыкальная шкатулка"),
        BuiltInSound("podyom", "Подъём"),
        BuiltInSound("klassika", "Классический"),
    )

    /** Спокойные, для музыки до звонка. Тоже в порядке показа. */
    val calm: List<BuiltInSound> = listOf(BuiltInSound(QUIET, "Тихое утро")) +
        listOf("les", "kapel", "kolokolchiki", "shkatulka", DEFAULT).map { id -> builtIn.first { it.id == id } }

    fun own(fileName: String): String = OWN + fileName

    /** Имя файла своей мелодии или null, если это не своя. */
    fun ownFile(sound: String): String? = if (sound.startsWith(OWN)) sound.removePrefix(OWN) else null

    fun isPhone(sound: String): Boolean = ownFile(sound) == null && "://" in sound

    /** Название для показа; у мелодии телефона его знает только система, поэтому null. */
    fun title(sound: String): String? {
        ownFile(sound)?.let { return fileTitle(it) }
        if (isPhone(sound)) return null
        return ((builtIn + calm).firstOrNull { it.id == sound } ?: builtIn.first()).title
    }

    /** «Моя песня.mp3» показываем как «Моя песня». */
    fun fileTitle(fileName: String): String = fileName.substringBeforeLast('.').ifBlank { fileName }

    /**
     * Имя, под которым сохранить добавленный файл: без путей и переводов строк,
     * не длиннее разумного и не занятое среди [taken].
     */
    fun freeFileName(original: String, taken: Set<String>): String {
        val cleaned = original.substringAfterLast('/').substringAfterLast('\\')
            .filterNot { it.isISOControl() }
            .trim().trimStart('.')
            .ifBlank { "Мелодия" }
        val dot = cleaned.lastIndexOf('.')
        val extension = if (dot > 0 && cleaned.length - dot <= 6) cleaned.substring(dot) else ""
        // 60 знаков: в кириллице это 120 байт, в пределах длины имени файла.
        val stem = cleaned.removeSuffix(extension).take(60).trim().ifBlank { "Мелодия" }
        var name = stem + extension
        var number = 2
        while (name in taken) name = "$stem (${number++})$extension"
        return name
    }
}
