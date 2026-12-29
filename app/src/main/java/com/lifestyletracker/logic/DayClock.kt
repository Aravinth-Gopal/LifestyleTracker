package com.lifestyletracker.logic

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** A "day" runs from 4:00 am to 4:00 am by default, so 1 am still belongs to the evening before. */
object DayClock {
    fun time(minuteOfDay: Int): LocalTime = LocalTime.of((minuteOfDay / 60) % 24, minuteOfDay % 60)

    fun dayOf(at: Long, dayStartMin: Int, zone: ZoneId): LocalDate {
        val local = Instant.ofEpochMilli(at).atZone(zone)
        return if (local.toLocalTime() < time(dayStartMin)) local.toLocalDate().minusDays(1) else local.toLocalDate()
    }

    fun startOf(day: LocalDate, dayStartMin: Int, zone: ZoneId): Long =
        day.atTime(time(dayStartMin)).atZone(zone).toInstant().toEpochMilli()

    /** Start (included) and end (not included) of the day that contains [at]. */
    fun rangeOf(at: Long, dayStartMin: Int, zone: ZoneId): Pair<Long, Long> {
        val day = dayOf(at, dayStartMin, zone)
        return startOf(day, dayStartMin, zone) to startOf(day.plusDays(1), dayStartMin, zone)
    }

    /** The next moment, strictly after [now], when the clock shows [minuteOfDay]. */
    fun next(minuteOfDay: Int, now: Long, zone: ZoneId): Long {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return (0L..2L).map { today.plusDays(it).atTime(time(minuteOfDay)).atZone(zone).toInstant().toEpochMilli() }
            .first { it > now }
    }

    /** The most recent moment, at or before [now], when the clock showed [minuteOfDay]. */
    fun previous(minuteOfDay: Int, now: Long, zone: ZoneId): Long {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return (0L..2L).map { today.minusDays(it).atTime(time(minuteOfDay)).atZone(zone).toInstant().toEpochMilli() }
            .first { it <= now }
    }

    /** Works for ranges that cross midnight too. The same start and end means "no quiet hours". */
    fun isWithin(minuteOfDay: Int, start: Int, end: Int): Boolean = when {
        start == end -> false
        start < end -> minuteOfDay in start until end
        else -> minuteOfDay >= start || minuteOfDay < end
    }

    fun minuteOfDay(at: Long, zone: ZoneId): Int =
        Instant.ofEpochMilli(at).atZone(zone).toLocalTime().let { it.hour * 60 + it.minute }
}
