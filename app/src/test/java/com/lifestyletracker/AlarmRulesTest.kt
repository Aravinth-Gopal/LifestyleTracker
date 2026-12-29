package com.lifestyletracker

import com.lifestyletracker.data.Repeat
import com.lifestyletracker.logic.AlarmRules
import com.lifestyletracker.logic.When
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class AlarmRulesTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun ms(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()
    private fun text(at: Long) = Instant.ofEpochMilli(at).atZone(zone).toLocalDateTime().toString()
    private fun alarm(words: String, now: String, waking: Boolean = true) = AlarmRules.likeliest(When.read(words, ms(now), zone, 240, 600), ms(now), zone, waking)
    private fun first(words: String, now: String, waking: Boolean = true) = alarm(words, now, waking).let { assertTrue("$words should be clear", it.sure); text(it.options.first()) }

    @Test fun `waking up is in the morning, but a nap ends soon`() {
        assertEquals("2026-12-29T07:00", first("at 7", "2026-12-28T23:00")); assertEquals("2026-12-29T06:30", first("at 6 30", "2026-12-28T14:00"))
        assertEquals("2026-12-28T16:00", first("at 4", "2026-12-28T15:10")); assertEquals("2026-12-28T07:00", first("at 7", "2026-12-28T02:38"))
        assertEquals("2026-12-29T06:00", first("tomorrow at 6", "2026-12-28T20:00")); assertEquals("2026-12-29T12:00", first("at 12", "2026-12-28T20:00"))
        assertEquals("the other half of the day is offered too", 2, alarm("at 4", "2026-12-28T15:10").options.size)
        assertEquals("2026-12-28T19:00", first("at 7 pm", "2026-12-28T14:00")); assertEquals("2026-12-28T15:30", first("in half an hour", "2026-12-28T15:00"))
    }

    @Test fun `any other alarm is the next time the clock shows it`() {
        assertEquals("2026-12-28T17:00", first("at 5", "2026-12-28T10:00", waking = false)); assertEquals("2026-12-29T05:00", first("at 5", "2026-12-28T22:00", waking = false))
    }

    @Test fun `after midnight the day of tomorrow must be picked`() {
        val m = alarm("tomorrow at 7", "2026-12-28T01:30")
        assertFalse(m.sure); assertEquals(listOf("2026-12-28T07:00", "2026-12-29T07:00"), m.options.map(::text))
    }

    @Test fun `an alarm for a later day would ring too early`() {
        val now = ms("2026-12-28T14:00")
        fun far(at: String, repeat: Repeat = Repeat.NONE) = AlarmRules.tooFar(ms(at), repeat, now, zone)
        assertFalse(far("2026-12-29T06:30")); assertFalse(far("2026-12-28T15:00")); assertFalse(far("2026-12-29T14:00"))
        assertTrue(far("2026-12-29T14:01")); assertTrue(far("2027-01-01T06:00")); assertTrue(far("2026-12-30T06:30"))
        assertFalse("weekdays can be given", far("2027-01-01T06:00", Repeat.WEEKLY)); assertFalse(far("2026-12-29T07:00", Repeat.DAILY))
        assertFalse("seconds don't matter", AlarmRules.tooFar(now + 90 * 60_000L + 37_000L, Repeat.NONE, now + 5_000L, zone))
    }

    @Test fun `when a repeating alarm rings first`() {
        val now = ms("2026-12-28T14:00")
        assertEquals("2026-12-29T06:00", text(AlarmRules.rings(ms("2027-01-01T06:00"), Repeat.DAILY, now, zone))); assertEquals("2027-01-01T06:00", text(AlarmRules.rings(ms("2027-01-08T06:00"), Repeat.WEEKLY, now, zone)))
        assertEquals("2026-12-29T06:00", text(AlarmRules.rings(ms("2026-12-29T06:00"), Repeat.WEEKDAYS, now, zone))); assertEquals("2027-01-04T06:00", text(AlarmRules.rings(ms("2027-01-04T06:00"), Repeat.WEEKDAYS, ms("2027-01-01T14:00"), zone)))
        assertEquals("2027-01-04T09:00", text(AlarmRules.rings(ms("2026-12-28T09:00"), Repeat.WEEKLY, now, zone))); assertEquals("2027-01-08T06:00", text(AlarmRules.rings(ms("2027-01-08T06:00"), Repeat.NONE, now, zone)))
    }

    @Test fun `weekdays start with Sunday as 1`() {
        assertEquals(listOf(6), AlarmRules.days(ms("2027-01-01T06:00"), Repeat.WEEKLY, zone)) // a Friday
        assertEquals(listOf(1), AlarmRules.days(ms("2027-01-03T06:00"), Repeat.WEEKLY, zone)); assertEquals(listOf(7), AlarmRules.days(ms("2027-01-02T06:00"), Repeat.WEEKLY, zone))
        assertEquals((1..7).toList(), AlarmRules.days(0, Repeat.DAILY, zone)); assertTrue(AlarmRules.days(0, Repeat.NONE, zone).isEmpty()); assertEquals("Monday to Friday", listOf(2, 3, 4, 5, 6), AlarmRules.days(0, Repeat.WEEKDAYS, zone))
    }

    @Test fun `checking whether an alarm is really set`() {
        val at = ms("2026-12-29T06:30")
        assertTrue(AlarmRules.matches(at, at)); assertTrue(AlarmRules.matches(at - 37_000, at)); assertFalse(AlarmRules.matches(null, at)); assertFalse(AlarmRules.matches(at - 120_000, at))
    }
}
