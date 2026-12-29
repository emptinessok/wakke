package io.github.emptinessok.smena.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Формат хранения: одна запись на строку. Без сторонних библиотек.
 * Испорченная строка пропускается, остальные будильники читаются.
 * Записанное прежними версиями приложения читается и переносится: 1.0 писала «smena 1», 1.1 «smena 2»,
 * с 1.2 по 1.4 «smena 3», с 1.5 по 1.6 «smena 4», 1.7 и первая сборка 1.7.1 «smena 5».
 */
object StateCodec {
    private const val HEADER = "smena 6"
    private const val OLD_HEADER = "smena 1"

    fun encode(state: AlarmState): String = buildString {
        append(HEADER).append('\n')
        state.plan?.let { plan ->
            val pattern = plan.cycle.days.joinToString("") { it.code.toString() }
            append("plan $pattern ${plan.cycle.anchor} ${plan.dayTime} ${plan.nightTime} ${flag(plan.enabled)} ")
            append("${plan.skipped ?: "-"}\n")
            plan.changes.toSortedMap().forEach { (date, change) ->
                append("change $date ${change.shift.code} ${change.time ?: "-"}\n")
            }
        }
        state.alarms.forEach { alarm ->
            val days = alarm.days.map { it.value }.sorted().joinToString("").ifEmpty { "-" }
            val dates = alarm.dates.sorted().joinToString(",").ifEmpty { "-" }
            append("alarm ${alarm.id} ${alarm.time} ${flag(alarm.enabled)} ${alarm.repeat.name} $days $dates ")
            append("${alarm.volume} ${flag(alarm.temporary)} ${escape(alarm.sound)} ")
            append("${alarm.gentle?.let(::word) ?: "-"} ${alarm.skipped ?: "-"} ${clean(alarm.name)}\n")
        }
        state.snoozes.forEach {
            append("snooze ${it.at.toEpochMilli()} ${it.count} ${it.alarmId ?: "-"} ")
            append("${it.volume} ${escape(it.sound)} ${it.unanswered?.toEpochMilli() ?: "-"} ${clean(it.label)}\n")
        }
        with(state.settings) {
            append("settings $snoozeMinutes $rampSeconds ${flag(vibrate)} ${theme.name} ")
            append("$shiftVolume ${escape(shiftSound)} ${word(shiftGentle)} $ringMinutes\n")
        }
    }

    /** [phoneVolume]: громкость будильника в самом телефоне. Прежние версии звонили на ней, её и оставляем. */
    fun decode(text: String?, phoneVolume: () -> Int = { DEFAULT_VOLUME }): AlarmState {
        val lines = text?.split('\n').orEmpty()
        val header = lines.firstOrNull()
        val old = when (header) {
            HEADER, "smena 5", "smena 4", "smena 3", "smena 2" -> false
            OLD_HEADER -> true
            else -> return AlarmState()
        }
        // Мягкий подъём и отменённые звонки появились в 1.5.
        val fresh = header == HEADER || header == "smena 5" || header == "smena 4"
        // 1.1 вместо числа писала «M», «Сразу максимум», или «G», «Постепенно» до громкости телефона.
        val volume = { code: String ->
            if (code == "M") VOLUMES.last else code.toIntOrNull()?.coerceIn(VOLUMES) ?: phoneVolume()
        }

        var plan: ShiftPlan? = null
        val changes = HashMap<LocalDate, DayChange>()
        val alarms = ArrayList<Alarm>()
        val snoozes = ArrayList<Snooze>()
        var settings = Settings()

        for (line in lines.drop(1)) {
            runCatching {
                val kind = line.substringBefore(' ')
                val rest = line.substringAfter(' ', "")
                when (kind) {
                    "plan" -> {
                        val p = rest.split(' ')
                        plan = ShiftPlan(
                            cycle = Cycle(p[0].map { Shift.fromCode(it)!! }, LocalDate.parse(p[1])),
                            dayTime = LocalTime.parse(p[2]),
                            nightTime = LocalTime.parse(p[3]),
                            enabled = p[4] == "1",
                            skipped = p.getOrNull(5)?.let(::moment),
                        )
                    }
                    "change" -> {
                        val p = rest.split(' ')
                        val time = if (p[2] == "-") null else LocalTime.parse(p[2])
                        changes[LocalDate.parse(p[0])] = DayChange(Shift.fromCode(p[1][0])!!, time)
                    }
                    "alarm" -> alarms += if (old) oldAlarm(rest) else alarm(rest, volume, fresh)
                    "snooze" -> snoozes += if (old) oldSnooze(rest) else newSnooze(rest, volume, marked = header == HEADER)
                    "settings" -> settings = if (old) oldSettings(rest) else newSettings(rest, volume)
                }
            }
        }
        if (old) {
            // Раньше мелодия и громкость были общими: переносим их на каждый будильник.
            val level = phoneVolume()
            settings = settings.copy(shiftVolume = level)
            alarms.replaceAll { it.copy(sound = settings.shiftSound, volume = level) }
            snoozes.replaceAll { it.copy(sound = settings.shiftSound, volume = level) }
        }
        // До 1.5 музыки не было: кто уже живёт по графику, включит её сам, а новому графику она достанется сразу.
        if (!fresh) settings = settings.copy(shiftGentle = if (plan == null) NEW_GENTLE else Gentle())
        // Номер у каждого будильника свой: по нему его находят и список, и отложенный сигнал.
        return AlarmState(plan?.copy(changes = changes), alarms.distinctBy { it.id }, settings, snoozes)
    }

    /** [fresh]: в строке уже есть мягкий подъём и отменённый звонок, до 1.5 их не было. */
    private fun alarm(rest: String, volume: (String) -> Int, fresh: Boolean): Alarm {
        val p = rest.split(' ', limit = if (fresh) 12 else 10)
        return Alarm(
            id = p[0].toInt(),
            time = LocalTime.parse(p[1]),
            enabled = p[2] == "1",
            repeat = Repeat.valueOf(p[3]),
            days = if (p[4] == "-") emptySet() else p[4].map { DayOfWeek.of(it.digitToInt()) }.toSet(),
            dates = dates(p[5]),
            volume = volume(p[6]),
            temporary = p[7] == "1",
            sound = unescape(p[8]),
            gentle = if (fresh) gentle(p[9]) else null,
            skipped = if (fresh) moment(p[10]) else null,
            name = p.getOrElse(if (fresh) 11 else 9) { "" },
        )
    }

    private fun oldAlarm(rest: String): Alarm {
        val p = rest.split(' ', limit = 6)
        val once = p[3] == "1"
        val name = p.getOrElse(5) { "" }
        return Alarm(
            id = p[0].toInt(),
            time = LocalTime.parse(p[1]),
            enabled = p[2] == "1",
            repeat = if (once) Repeat.ONCE else Repeat.DATES,
            dates = dates(p[4]),
            // Имя «Разовый» ставило само приложение, а теперь это и так написано под временем.
            name = if (once && name == "Разовый") "" else name,
        )
    }

    /** [marked]: в строке уже есть, отложился ли он сам, до «smena 6» этого не было. */
    private fun newSnooze(rest: String, volume: (String) -> Int, marked: Boolean): Snooze {
        val p = rest.split(' ', limit = if (marked) 7 else 6)
        return Snooze(
            at = Instant.ofEpochMilli(p[0].toLong()),
            count = p[1].toInt(),
            alarmId = p[2].toIntOrNull(),
            volume = volume(p[3]),
            sound = unescape(p[4]),
            unanswered = if (marked) p[5].toLongOrNull()?.let(Instant::ofEpochMilli) else null,
            label = p.getOrElse(if (marked) 6 else 5) { "" },
        )
    }

    private fun oldSnooze(rest: String): Snooze {
        val p = rest.split(' ', limit = 3)
        return Snooze(Instant.ofEpochMilli(p[0].toLong()), p.getOrElse(2) { "" }, p[1].toInt())
    }

    private fun newSettings(rest: String, volume: (String) -> Int): Settings {
        val p = rest.split(' ')
        return Settings(
            snoozeMinutes = p[0].toInt(),
            rampSeconds = p[1].toInt(),
            vibrate = p[2] == "1",
            theme = ThemeMode.valueOf(p[3]),
            shiftVolume = volume(p[4]),
            shiftSound = unescape(p[5]),
            shiftGentle = p.getOrNull(6)?.let(::gentle) ?: Gentle(),
            // До 1.7 всегда звонил 10 минут.
            ringMinutes = p.getOrNull(7)?.toInt() ?: 10,
        )
    }

    private fun oldSettings(rest: String): Settings {
        val p = rest.split(' ', limit = 5)
        return Settings(
            snoozeMinutes = p[0].toInt(),
            rampSeconds = p[1].toInt(),
            vibrate = p[2] == "1",
            theme = ThemeMode.valueOf(p[3]),
            shiftSound = p.getOrNull(4)?.takeUnless { it == "-" || it.isEmpty() } ?: Sounds.DEFAULT,
        )
    }

    private fun dates(text: String): Set<LocalDate> =
        if (text == "-") emptySet() else text.split(',').map { LocalDate.parse(it) }.toSet()

    private fun moment(text: String): LocalDateTime? = if (text == "-") null else LocalDateTime.parse(text)

    /** «5:tihoe»: за сколько минут и что играть. */
    private fun word(gentle: Gentle) = "${gentle.minutes}:${escape(gentle.sound)}"

    /** Не разобрали: музыки не будет, а сам будильник останется. */
    private fun gentle(text: String): Gentle? =
        text.substringBefore(':').toIntOrNull()?.let { Gentle(it, unescape(text.substringAfter(':'))) }

    private fun flag(value: Boolean) = if (value) "1" else "0"

    /** Мелодия это одно слово строки, а в имени своего файла могут быть пробелы. */
    private fun escape(text: String) =
        text.replace("%", "%25").replace(" ", "%20").replace("\n", "%0A").replace("\r", "%0D")

    private fun unescape(text: String) =
        text.replace("%0D", "\r").replace("%0A", "\n").replace("%20", " ").replace("%25", "%")

    /** Имя занимает конец строки, поэтому переводы строк в нём недопустимы. */
    private fun clean(text: String) = text.replace('\n', ' ').replace('\r', ' ').trim()
}
