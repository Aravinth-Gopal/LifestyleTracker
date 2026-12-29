package com.lifestyletracker.logic

import com.lifestyletracker.data.Repeat
import java.time.Instant
import java.time.ZoneId

/** What the phone's Clock app can be asked for: a time and weekdays, but never a date. */
object AlarmRules {
    /** Weekdays the way Android's Clock wants them: Sunday is 1 and Saturday is 7. */
    fun days(at: Long, repeat: Repeat, zone: ZoneId): List<Int> = when (repeat) {
        Repeat.NONE -> emptyList()
        Repeat.DAILY -> (1..7).toList()
        Repeat.WEEKDAYS -> (2..6).toList()
        Repeat.WEEKLY -> listOf(Instant.ofEpochMilli(at).atZone(zone).dayOfWeek.value % 7 + 1)
    }

    /** When the alarm rings first. A repeating one can start before the day that was said. */
    fun rings(at: Long, repeat: Repeat, now: Long, zone: ZoneId): Long = when (repeat) {
        Repeat.NONE -> at
        Repeat.DAILY -> DayClock.next(DayClock.minuteOfDay(at, zone), now, zone)
        Repeat.WEEKDAYS -> When.next(DayClock.previous(DayClock.minuteOfDay(at, zone), now, zone), repeat, now, zone)!!
        Repeat.WEEKLY -> { var t = Instant.ofEpochMilli(at).atZone(zone); while (t.minusWeeks(1).toInstant().toEpochMilli() > now) t = t.minusWeeks(1); while (t.toInstant().toEpochMilli() <= now) t = t.plusWeeks(1); t.toInstant().toEpochMilli() }
    }

    /** True when an alarm without a date would ring too early, because the day that is meant lies further ahead. */
    fun tooFar(at: Long, repeat: Repeat, now: Long, zone: ZoneId): Boolean =
        repeat == Repeat.NONE && at - DayClock.next(DayClock.minuteOfDay(at, zone), now, zone) >= 60_000L

    /**
     * Alarms are often said without am or pm. A wake-up is most likely in the morning, unless that time comes up within
     * three hours, as before a nap. Any other alarm is most likely the next time the clock shows it.
     */
    fun likeliest(m: Moment, now: Long, zone: ZoneId, waking: Boolean): Moment {
        if (m.options.size < 2) return m
        val soon = m.options.sorted()
        fun fits(t: Long) = Instant.ofEpochMilli(t).atZone(zone).hour in 3..12
        val halves = soon.size == 2 && soon[1] - soon[0] == 12 * 3_600_000L
        if (!halves) { val l = soon.filter { !waking || fits(it) }.ifEmpty { soon }; return m.copy(options = l, sure = l.size == 1) }
        val first = if (!waking || soon[0] - now <= 3 * 3_600_000L) soon[0] else soon.firstOrNull(::fits) ?: soon[0]
        return m.copy(options = listOf(first) + (soon - first), sure = true)
    }

    /** True when the phone's next alarm, whichever app set it, rings within a minute of [at]. */
    fun matches(next: Long?, at: Long): Boolean = next != null && Math.abs(next - at) <= 60_000L
}
