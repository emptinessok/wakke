package io.github.emptinessok.smena.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

val KYIV: ZoneId = ZoneId.of("Europe/Kyiv")
val LONDON: ZoneId = ZoneId.of("Europe/London")
val TOKYO: ZoneId = ZoneId.of("Asia/Tokyo")
val BERLIN: ZoneId = ZoneId.of("Europe/Berlin")
val ISTANBUL: ZoneId = ZoneId.of("Europe/Istanbul")

fun date(text: String): LocalDate = LocalDate.parse(text)
fun time(text: String): LocalTime = LocalTime.parse(text)

/** «2026-12-22T20:40» по местному времени. */
fun at(local: String, zone: ZoneId = KYIV): Instant = LocalDateTime.parse(local).atZone(zone).toInstant()

/** Неразрывные пробелы мешают читать ожидания в тестах. */
fun String.plain(): String = replace('\u00A0', ' ')

/** 2 дня, 2 ночи, 4 выходных; 22 декабря 2026 это первый день. */
fun dayNightPlan() = ShiftPlan(Cycle(Patterns.DAY_NIGHT, date("2026-12-22")))

fun twoTwo(anchor: String) = ShiftPlan(Cycle(Patterns.TWO_TWO, date(anchor)))

/** Разовый будильник на ближайшее такое время. */
fun oneShot(id: Int, name: String, time: LocalTime, now: Instant, zone: ZoneId): Alarm =
    Alarm(id, name, time, Repeat.ONCE, dates = setOf(nextDate(time, now, zone)))
