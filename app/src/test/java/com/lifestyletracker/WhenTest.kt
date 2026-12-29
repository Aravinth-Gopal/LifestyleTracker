package com.lifestyletracker

import com.lifestyletracker.data.Repeat
import com.lifestyletracker.logic.When
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class WhenTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun ms(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()
    private fun text(at: Long) = Instant.ofEpochMilli(at).atZone(zone).toLocalDateTime().toString()
    // Monday 28 December 2026, 2 in the afternoon
    private val monday = ms("2026-12-28T14:00")
    private fun read(s: String, now: Long = monday, past: Boolean = false) = When.read(s, now, zone, 4 * 60, 10 * 60, past)
    private fun sure(s: String, expected: String, now: Long = monday) { val m = read(s, now); assertEquals(s, expected, text(m.options.first())); assertTrue("$s should be clear", m.sure) }
    private fun asks(s: String, vararg expected: String, now: Long = monday) { val m = read(s, now); assertEquals(s, expected.toList(), m.options.map(::text)); assertFalse("$s should ask", m.sure) }

    @Test fun `clear times`() {
        sure("tomorrow at 5 pm", "2026-12-29T17:00"); sure("tomorrow 5:30pm", "2026-12-29T17:30"); sure("today at 17:45", "2026-12-28T17:45")
        sure("friday 10.30 am", "2027-01-01T10:30"); sure("day after tomorrow at noon", "2026-12-30T12:00"); sure("at 9 pm", "2026-12-28T21:00")
        sure("at 9 am", "2026-12-29T09:00"); sure("tonight at 9", "2026-12-28T21:00"); sure("tomorrow morning at 7", "2026-12-29T07:00")
        sure("tomorrow at midnight", "2026-12-30T00:00"); sure("tomorrow at half past five in the evening", "2026-12-29T17:30")
    }

    @Test fun `parts of the day without a time`() {
        sure("tomorrow morning", "2026-12-29T09:00"); sure("this evening", "2026-12-28T19:00"); sure("tonight", "2026-12-28T21:00")
        sure("in the morning", "2026-12-29T09:00")
    }

    @Test fun `how far away`() {
        sure("in 20 minutes", "2026-12-28T14:20"); sure("in an hour", "2026-12-28T15:00"); sure("in half an hour", "2026-12-28T14:30"); sure("in two hours", "2026-12-28T16:00")
        sure("in 3 days", "2026-12-31T10:00"); sure("in a week at 6 pm", "2027-01-04T18:00")
    }

    @Test fun `days and dates`() {
        sure("on wednesday", "2026-12-30T10:00"); sure("monday", "2027-01-04T10:00"); sure("on the 14th", "2027-01-14T10:00"); sure("on the 30th", "2026-12-30T10:00")
        sure("14 jan", "2027-01-14T10:00"); sure("march 3rd at 4 pm", "2027-03-03T16:00"); sure("5/1", "2027-01-05T10:00"); sure("this weekend", "2027-01-02T10:00")
        sure("by friday", "2027-01-01T10:00"); sure("before wednesday", "2026-12-29T10:00"); sure("before the 9th", "2027-01-08T10:00"); sure("end of the month", "2026-12-31T10:00")
        assertFalse(read("on wednesday").hasTime); assertTrue(read("wednesday 4 pm").hasTime)
    }

    @Test fun `afternoon is likelier for small hours, and the other choice is offered`() {
        val m = read("tomorrow at 5")
        assertEquals(listOf("2026-12-29T17:00", "2026-12-29T05:00"), m.options.map(::text)); assertTrue(m.sure)
        sure("tomorrow at five thirty", "2026-12-29T17:30"); sure("6 30", "2026-12-28T18:30"); sure("at 12", "2026-12-29T12:00")
    }

    @Test fun `it asks when both halves of the day make sense`() {
        asks("tomorrow at 8", "2026-12-29T08:00", "2026-12-29T20:00"); asks("at 9", "2026-12-28T21:00", "2026-12-29T09:00")
        // In the afternoon, 9 in the morning is over, so there is nothing to ask.
        sure("today at 9", "2026-12-28T21:00")
    }

    @Test fun `next friday can be two days`() = asks("next friday at 4 pm", "2027-01-01T16:00", "2027-01-08T16:00")

    @Test fun `after midnight tomorrow can be two days`() {
        val late = ms("2026-12-28T01:30") // The user's day is still Sunday.
        asks("tomorrow at 5 pm", "2026-12-28T17:00", "2026-12-29T17:00", now = late)
        asks("tomorrow", "2026-12-28T10:00", "2026-12-29T10:00", now = late)
        sure("today at 5 pm", "2026-12-28T17:00", now = late); sure("on tuesday", "2026-12-29T10:00", now = late); sure("monday 6 pm", "2026-12-28T18:00", now = late)
        val both = read("tomorrow at 5", late)
        assertEquals(listOf("2026-12-28T17:00", "2026-12-29T17:00", "2026-12-28T05:00", "2026-12-29T05:00"), both.options.map(::text)); assertFalse(both.sure)
    }

    @Test fun `a time that is over is only a guess`() = asks("today at 1 pm", "2026-12-29T13:00")

    @Test fun `repeating`() {
        val m = read("every day at 8 am"); assertEquals(Repeat.DAILY, m.repeat); assertEquals("2026-12-29T08:00", text(m.options.first()))
        val w = read("every friday at 6 pm"); assertEquals(Repeat.WEEKLY, w.repeat); assertEquals("2027-01-01T18:00", text(w.options.first()))
        assertEquals(Repeat.DAILY, read("every night at 10").repeat); assertEquals("2026-12-28T22:00", text(read("every night at 10").options.first()))
        assertEquals("2026-12-30T08:00", text(When.next(ms("2026-12-28T08:00"), Repeat.DAILY, ms("2026-12-29T08:00"), zone)!!))
        assertEquals("2027-01-08T18:00", text(When.next(ms("2027-01-01T18:00"), Repeat.WEEKLY, ms("2027-01-01T18:00"), zone)!!))
        assertNull(When.next(monday, Repeat.NONE, monday, zone))
    }

    @Test fun `a range starts at its first time`() {
        sure("friday from 3 to 4 pm", "2027-01-01T15:00"); sure("tomorrow 11 to 1 pm", "2026-12-29T11:00"); sure("tomorrow 10:30 am - 12", "2026-12-29T10:30"); sure("tomorrow between 9 and 11 am", "2026-12-29T09:00")
        sure("tomorrow 14 to 15:30", "2026-12-29T14:00"); sure("tomorrow 11 to 14", "2026-12-29T11:00"); sure("tomorrow from 10 pm to 1 am", "2026-12-29T22:00"); sure("tomorrow 3 to 4 30 in the afternoon", "2026-12-29T15:00")
        assertEquals(listOf("2026-12-29T15:00", "2026-12-29T03:00"), read("tomorrow from 3 to 4").options.map(::text))
        fun past(s: String, expected: String) = assertEquals(s, expected, text(read(s, ms("2026-12-28T20:00"), past = true).options.single()))
        past("from 2 to 3 pm", "2026-12-28T14:00"); past("11 to 1 pm", "2026-12-28T11:00")
    }

    @Test fun `several days or times become several phrases`() {
        assertEquals(listOf("every monday at 6 pm", "every wednesday at 6 pm"), When.several("every monday and wednesday at 6 pm"))
        assertEquals(listOf("monday at 7", "wednesday at 7", "friday at 7"), When.several("Monday, Wednesday and Friday at 7"))
        assertEquals(listOf("every day at 9 am", "every day at 9 pm"), When.several("every day at 9 am and 9 pm")); assertEquals(listOf("at 6", "at 6:30"), When.several("at 6 and again at 6 30"))
        assertEquals(listOf("tomorrow at 6 pm", "tomorrow at 7 pm"), When.several("tomorrow at 6 and 7 pm")); assertEquals(listOf("at 11 am", "at 1 pm"), When.several("at 11 and 1 pm"))
        for (one in listOf("tomorrow at 5", "friday from 3 to 4 pm", "in 2 to 3 days", "for 2 and a half hours", "on the 5th and 14 jan", "")) assertEquals(one, listOf(one), When.several(one))
        assertEquals("a range is not a list", 1, When.several("between 9 and 11 am").size)
    }

    @Test fun `on weekdays`() {
        fun check(s: String, expected: String, now: Long = monday) { val m = read(s, now); assertEquals(s, Repeat.WEEKDAYS, m.repeat); assertEquals(s, expected, text(m.options.first())) }
        check("every weekday at 7 am", "2026-12-29T07:00"); check("on weekdays at 8 pm", "2026-12-28T20:00"); check("monday to friday at 9 am", "2026-12-29T09:00"); check("every weekday", "2026-12-29T10:00")
        val friday = ms("2027-01-01T14:00"); check("every weekday at 7 am", "2027-01-04T07:00", friday)
        assertEquals("2027-01-04T07:00", text(When.next(ms("2027-01-01T07:00"), Repeat.WEEKDAYS, friday, zone)!!)); assertEquals("2026-12-29T07:00", text(When.next(ms("2026-12-28T07:00"), Repeat.WEEKDAYS, monday, zone)!!))
        val sundays = read("on sundays at 10 am"); assertEquals(Repeat.WEEKLY, sundays.repeat); assertEquals("2027-01-03T10:00", text(sundays.options.first()))
        val weekend = read("every weekend"); assertEquals(Repeat.WEEKLY, weekend.repeat); assertEquals("2027-01-02T10:00", text(weekend.options.first()))
        assertEquals(Repeat.NONE, read("on sunday at 10 am").repeat); assertEquals(Repeat.NONE, read("next week").repeat)
    }

    @Test fun `how long something planned takes`() {
        assertEquals(60, When.length("friday from 3 to 4 pm")); assertEquals(120, When.length("11 to 1 pm")); assertEquals(180, When.length("10 pm to 1 am")); assertEquals(90, When.length("3 to 4 30"))
        assertEquals(120, When.length("tomorrow at 5 for two hours")); assertEquals(60, When.length("for an hour")); assertEquals(480, When.length("9 to 5"))
        assertNull(When.length("tomorrow at 5")); assertNull("not a time", When.length("in 2 to 3 days")); assertNull(When.length("on 28-12-2026")); assertNull(When.length("5 to 5"))
    }

    @Test fun `naps with a range`() {
        val at = ms("2026-12-28T20:00")
        fun nap(s: String) = When.span(s, at, zone, 240)?.let { text(it.first) to it.second }
        assertEquals("2026-12-28T14:00" to 60, nap("slept from 2 to 3 in the afternoon")); assertEquals("2026-12-28T13:00" to 30, nap("slept 1 to 1 30 pm")); assertNull(nap("slept 2 to 3 hours"))
        assertEquals("not over yet today, so yesterday", "2026-12-27T14:00", text(When.span("slept from 2 to 3 in the afternoon", monday, zone, 240)!!.first)); assertNull(nap("felt great"))
    }

    @Test fun `no time at all stays empty`() { assertTrue(read("").options.isEmpty()); assertTrue(read("soon").options.isEmpty()); assertTrue(read("some day").options.isEmpty()) }

    @Test fun `things that already happened never lie ahead`() {
        fun past(s: String, expected: String, now: Long = monday) = assertEquals(s, expected, text(read(s, now, past = true).options.single()))
        past("now", "2026-12-28T14:00"); past("", "2026-12-28T14:00"); past("at 1", "2026-12-28T13:00"); past("in the morning", "2026-12-28T09:00")
        past("an hour ago", "2026-12-28T13:00"); past("yesterday at 6 pm", "2026-12-27T18:00"); past("yesterday", "2026-12-27T12:00"); past("at 11", "2026-12-28T11:00")
        past("in the evening", "2026-12-27T19:00", ms("2026-12-28T01:30")); past("at 4", "2026-12-28T04:00")
    }

    @Test fun `lengths`() {
        assertEquals(20, When.minutes("twenty minutes")); assertEquals(60, When.minutes("an hour")); assertEquals(30, When.minutes("half an hour")); assertEquals(90, When.minutes("1.5 hours"))
        assertEquals(90, When.minutes("one and a half hours")); assertEquals(75, When.minutes("1 hour 15 minutes")); assertNull(When.minutes("a while")); assertNull(When.minutes(""))
    }
}
