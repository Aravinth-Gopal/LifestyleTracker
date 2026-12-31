package com.lifestyletracker

import com.lifestyletracker.data.Goal
import com.lifestyletracker.data.GoalKind
import com.lifestyletracker.logic.GoalDay
import com.lifestyletracker.logic.Goals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GoalsTest {
    /** A Wednesday. Its week starts on Sunday 3 January. */
    private val today = LocalDate.of(2027, 1, 6)
    private val since = LocalDate.of(2026, 12, 20)
    private fun d(n: Int) = LocalDate.of(2027, 1, n)
    private val run = Goal(title = "Run", perWeek = 3, createdAt = 0)

    @Test fun `days a week are counted from Sunday`() {
        val v = mapOf(d(2) to 1, d(3) to 1, d(4) to 0, d(5) to 1); val w = Goals.week(run, v, today, since)
        assertEquals(2, w.done); assertEquals(3, w.wanted); assertFalse(w.reached)
        assertEquals(listOf(GoalDay.MET, GoalDay.NOT, GoalDay.MET, GoalDay.OPEN), w.days.take(4))
        assertTrue(Goals.asks(run, v, today)); assertFalse("answered", Goals.asks(run, v + (today to 0), today))
        assertFalse("three are enough", Goals.asks(run, v + (d(4) to 1), today)); assertFalse(Goals.asks(run.copy(endedAt = 1), v, today))
    }

    @Test fun `certain days rest on the others`() {
        val g = run.copy(days = 0b0010101) // Monday, Wednesday, Friday
        val w = Goals.week(g, mapOf(d(4) to 1, d(5) to 1), today, since)
        assertEquals(3, w.wanted); assertEquals("Tuesday isn't one of them", 1, w.done); assertEquals(GoalDay.REST, w.days[0]); assertEquals("Mon, Wed, Fri", Goals.how(g))
        assertTrue(Goals.asks(g, emptyMap(), today)); assertFalse(Goals.asks(g, emptyMap(), d(5)))
    }

    @Test fun `a weekly goal is asked until it has an answer`() {
        val g = run.copy(weekly = true)
        assertTrue(Goals.asks(g, mapOf(d(2) to 1), today)); assertFalse(Goals.asks(g, mapOf(d(3) to 0), today))
        assertEquals(1, Goals.week(g, mapOf(d(3) to 1, d(4) to 1), today, since).done)
    }

    @Test fun `numbers need the target and screen time stays below it`() {
        val read = Goal(title = "Read", kind = GoalKind.NUMBER, target = 10, unit = "pages", createdAt = 0)
        assertEquals(listOf(true, false, null), listOf(Goals.met(read, 10), Goals.met(read, 9), Goals.met(read, null))); assertEquals("10 pages, every day", Goals.how(read))
        val screen = Goal(title = "Phone", kind = GoalKind.SCREEN, target = 180, createdAt = 0); val v = mapOf(d(5) to 170, d(4) to 200, today to 20)
        val w = Goals.week(screen, v, today, since); assertEquals("today can still grow", 1, w.done); assertEquals(GoalDay.OPEN, w.days[3]); assertEquals(GoalDay.NOT, w.days[1])
        val steps = Goal(title = "Walk", kind = GoalKind.STEPS, target = 8000, createdAt = 0)
        assertEquals("not failed before the day is over", GoalDay.OPEN, Goals.week(steps, mapOf(today to 100), today, since).days[3]); assertEquals(GoalDay.MET, Goals.week(steps, mapOf(today to 8000), today, since).days[3])
        assertFalse("never asked, the app counts", Goals.asks(steps, emptyMap(), today))
    }

    @Test fun `weeks from before the goal say nothing`() {
        val v = (20..26).associate { LocalDate.of(2026, 12, it) to 1 } + (d(3) to 1)
        assertEquals(listOf(null, null, true, false), Goals.week(run, v, today, since).before)
        assertEquals(List(4) { null }, Goals.week(run, v, today, today).before)
    }

    @Test fun `the words are honest but kind`() {
        fun say(done: Int, day: LocalDate) = Goals.word(run, Goals.week(run, (3 until 3 + done).associate { d(it) to 1 }, day, since), day)
        assertEquals("Done for this week. Nicely kept.", say(3, today)); assertEquals("1 of 3 this week, 2 to go.", say(1, today)); assertTrue(say(0, d(9)).endsWith("Sunday is a new week."))
        (0..3).forEach { a -> (3..9).forEach { b -> assertFalse(Regex("fail|missed|bad|broke", RegexOption.IGNORE_CASE).containsMatchIn(say(a, d(b)))) } }
        assertTrue(Goals.ideas(0, 8000).all { Goals.how(it.goal).isNotBlank() }); assertNull(Goals.ideas(0, 8000).first { it.goal.kind == GoalKind.STEPS }.goal.askAt)
    }
}
