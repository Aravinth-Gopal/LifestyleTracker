package com.lifestyletracker

import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.PromptKind
import com.lifestyletracker.data.PromptLog
import com.lifestyletracker.data.PromptStatus
import com.lifestyletracker.logic.DayClock
import com.lifestyletracker.logic.Decision
import com.lifestyletracker.logic.PromptPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

private val india: ZoneId = ZoneId.of("Asia/Kolkata")
private const val MIN = 60_000L
private fun at(text: String) = LocalDateTime.parse(text).atZone(india).toInstant().toEpochMilli()

class PromptPolicyTest {
    private val s = AppSettings()

    private fun sent(time: Long, status: PromptStatus = PromptStatus.ANSWERED) =
        PromptLog(kind = PromptKind.CHECK_IN, scheduledAt = time, sentAt = time, expiresAt = time + 90 * MIN, status = status)

    private fun decide(now: Long, scheduled: Long = now, settings: AppSettings = s, recent: List<PromptLog> = emptyList(),
                       nap: Long? = null, kind: PromptKind = PromptKind.CHECK_IN) =
        PromptPolicy.decide(kind, scheduled, now, settings, recent, nap, india)

    @Test fun `every default check-in time is allowed`() {
        listOf("11:00", "15:00", "19:00", "23:00").forEach { assertEquals(Decision.Send, decide(at("2026-12-25T$it"))) }
    }

    @Test fun `quiet hours start at 1 am and end at 9 am`() {
        assertEquals(Decision.Send, decide(at("2026-12-26T00:59")))
        assertTrue(decide(at("2026-12-26T01:00")) is Decision.Skip)
        assertTrue(decide(at("2026-12-26T05:00")) is Decision.Skip)
        assertEquals(Decision.Wait(at("2026-12-26T09:00")), decide(at("2026-12-26T08:59")))
        assertEquals(Decision.Send, decide(at("2026-12-26T09:00")))
    }

    @Test fun `questions are at least 45 minutes apart`() {
        val first = at("2026-12-25T11:00")
        assertEquals(Decision.Wait(first + 45 * MIN), decide(first + 44 * MIN, recent = listOf(sent(first))))
        assertEquals(Decision.Send, decide(first + 45 * MIN, recent = listOf(sent(first))))
    }

    @Test fun `never more than 8 in a day, counted from 4 am`() {
        val start = at("2026-12-25T09:00")
        val eight = (0 until 8).map { sent(start + it * 60 * MIN) }
        assertTrue(decide(at("2026-12-25T23:00"), recent = eight) is Decision.Skip)
        assertTrue("00:30 still belongs to the same day", decide(at("2026-12-26T00:30"), recent = eight) is Decision.Skip)
        assertEquals(Decision.Send, decide(at("2026-12-26T11:00"), recent = eight))
        assertEquals(Decision.Send, decide(at("2026-12-25T23:00"), recent = eight.take(7)))
    }

    @Test fun `pause silences check-ins`() {
        val now = at("2026-12-25T15:00")
        assertEquals(Decision.Wait(now + 60 * MIN), decide(now, settings = s.copy(pausedUntil = now + 60 * MIN)))
        assertTrue(decide(now, settings = s.copy(pausedUntil = at("2026-12-26T04:00"))) is Decision.Skip)
        assertEquals(Decision.Send, decide(now, settings = s.copy(pausedUntil = now)))
    }

    @Test fun `late check-ins are dropped, not delivered in a pile`() {
        assertEquals(Decision.Send, decide(at("2026-12-25T11:59"), scheduled = at("2026-12-25T11:00")))
        assertTrue(decide(at("2026-12-25T12:01"), scheduled = at("2026-12-25T11:00")) is Decision.Skip)
    }

    @Test fun `a running nap is not interrupted`() {
        val now = at("2026-12-25T15:00")
        assertEquals(Decision.Wait(now + 25 * MIN), decide(now, nap = now + 20 * MIN))
        assertEquals("an old nap has no effect", Decision.Send, decide(now, nap = now - 60 * MIN))
    }

    @Test fun `switches are respected`() {
        val now = at("2026-12-25T15:00")
        assertTrue(decide(now, settings = s.copy(checkInsOn = false)) is Decision.Skip)
        assertTrue(decide(now, settings = s.copy(tasksOn = false), kind = PromptKind.TASK_DONE) is Decision.Skip)
        assertEquals(Decision.Send, decide(now, settings = s.copy(tasksOn = false)))
    }

    @Test fun `a task question waits its turn after a check-in`() {
        val checkIn = at("2026-12-25T11:00")
        assertEquals(Decision.Wait(checkIn + 45 * MIN), decide(checkIn + 30 * MIN, recent = listOf(sent(checkIn)), kind = PromptKind.TASK_DONE))
    }

    @Test fun `offers fewer questions only after many are ignored, and not again for a week`() {
        val now = at("2026-12-25T20:00")
        val ignored = (1..5).map { sent(now - it * 180 * MIN, PromptStatus.SENT) }
        val answered = (6..8).map { sent(now - it * 180 * MIN) }
        assertTrue(PromptPolicy.shouldOfferLessOften(ignored + answered, s, now))
        assertFalse(PromptPolicy.shouldOfferLessOften(ignored.take(4) + answered, s, now))
        assertFalse(PromptPolicy.shouldOfferLessOften(ignored + answered, s.copy(lessOftenAskedAt = now - 24 * 60 * MIN), now))
        val stillWaiting = (1..5).map { sent(now - it * MIN, PromptStatus.SENT) }
        assertFalse("a question that can still be answered isn't ignored", PromptPolicy.shouldOfferLessOften(stillWaiting, s, now))
    }

    @Test fun `asking less often keeps the review of the day`() {
        val fewer = PromptPolicy.fewerCheckIns(s)
        assertEquals(listOf(15 * 60, 23 * 60), fewer.slots.filter { it.enabled }.map { it.minuteOfDay })
        assertEquals("times are kept, only switched off", s.slots.map { it.minuteOfDay }, fewer.slots.map { it.minuteOfDay })
    }
}

class DayClockTest {
    @Test fun `a day runs from 4 am to 4 am`() {
        val friday = LocalDate.of(2026, 12, 25)
        assertEquals(friday, DayClock.dayOf(at("2026-12-25T04:00"), 240, india))
        assertEquals(friday, DayClock.dayOf(at("2026-12-26T01:30"), 240, india))
        assertEquals(friday, DayClock.dayOf(at("2026-12-26T03:59"), 240, india))
        assertEquals(friday.plusDays(1), DayClock.dayOf(at("2026-12-26T04:00"), 240, india))
        assertEquals(at("2026-12-25T04:00") to at("2026-12-26T04:00"), DayClock.rangeOf(at("2026-12-26T01:30"), 240, india))
    }

    @Test fun `finds the next and the previous time on the clock`() {
        val now = at("2026-12-25T15:00")
        assertEquals("not the same moment again", at("2026-12-26T15:00"), DayClock.next(900, now, india))
        assertEquals(at("2026-12-25T19:00"), DayClock.next(1140, now, india))
        assertEquals(now, DayClock.previous(900, now, india))
        assertEquals(at("2026-12-24T19:00"), DayClock.previous(1140, now, india))
    }

    @Test fun `quiet hours may cross midnight`() {
        assertTrue(DayClock.isWithin(23 * 60 + 30, 23 * 60, 7 * 60))
        assertTrue(DayClock.isWithin(6 * 60, 23 * 60, 7 * 60))
        assertFalse(DayClock.isWithin(7 * 60, 23 * 60, 7 * 60))
        assertFalse("same start and end means none", DayClock.isWithin(600, 600, 600))
    }

    @Test fun `works across a clock change in other countries`() {
        val london = ZoneId.of("Europe/London")
        val before = LocalDateTime.parse("2026-10-24T12:00").atZone(london).toInstant().toEpochMilli()
        val next = java.time.Instant.ofEpochMilli(DayClock.next(11 * 60, before, london)).atZone(london)
        assertEquals("2026-10-25T11:00", next.toLocalDateTime().toString())
    }
}
