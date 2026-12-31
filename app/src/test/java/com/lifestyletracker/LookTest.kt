package com.lifestyletracker

import com.lifestyletracker.data.Goal
import com.lifestyletracker.data.GoalKind
import com.lifestyletracker.logic.Colours
import com.lifestyletracker.logic.GoalIcon
import com.lifestyletracker.logic.GoalPlace
import com.lifestyletracker.logic.GoalToday
import com.lifestyletracker.logic.Goals
import com.lifestyletracker.logic.Palette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LookTest {
    @Test fun `text is readable in every theme, light and dark`() {
        for (p in Palette.entries) for (dark in listOf(false, true)) Colours.tones(p, dark).run {
            mapOf("text" to (text to background), "text on card" to (text to card), "quiet text" to (muted to background), "quiet text on card" to (muted to card), "quiet text on the bar" to (muted to bar), "quiet text in a circle" to (muted to highest), "main button" to (onPrimary to primary),
                "main colour as text" to (primary to card), "main colour on the page" to (primary to background), "box" to (onPrimaryBox to primaryBox), "second" to (onSecond to second), "second box" to (onSecondBox to secondBox), "main colour in a box" to (primary to secondBox))
                .forEach { (what, c) -> val r = Colours.contrast(c.first, c.second); assertTrue("$p dark=$dark $what: $r", r >= 4.5) }
            assertTrue("outline", Colours.contrast(outline, card) >= 3)
        }
        listOf(false, true).forEach { assertEquals("really black", 0, Colours.tones(Palette.BLACK, it).background) }
        for (i in 0..7) for (dark in listOf(false, true)) Colours.goal(i, dark).let { (a, b) -> assertTrue(Colours.contrast(a, b) >= 4.5) }
        assertEquals(21.0, Colours.contrast(0, 0xFFFFFF), 0.01)
    }

    @Test fun `a goal finds its place for today`() {
        val today = LocalDate.of(2027, 1, 6); fun d(n: Int) = LocalDate.of(2027, 1, n)
        fun place(g: Goal, v: Map<LocalDate, Int>) = GoalToday.place(g, v[today], Goals.week(g, v, today, d(1)), g.weekly || Goals.onDay(g, today))
        val run = Goal(title = "Run", perWeek = 3, createdAt = 0)
        assertEquals(GoalPlace.OPEN, place(run, mapOf(d(5) to 1))); assertEquals(GoalPlace.DONE, place(run, mapOf(today to 1))); assertEquals(GoalPlace.SKIPPED, place(run, mapOf(today to 0)))
        assertEquals("reached this week, so it rests", GoalPlace.DONE, place(run, mapOf(d(3) to 1, d(4) to 1, d(5) to 1)))
        assertEquals(GoalPlace.LATER, place(run.copy(days = 1), emptyMap())); assertEquals(GoalPlace.DONE, place(run.copy(weekly = true), mapOf(d(4) to 1)))
        val steps = Goal(title = "Walk", kind = GoalKind.STEPS, target = 5000, createdAt = 0); assertEquals(GoalPlace.OPEN, place(steps, mapOf(today to 10))); assertEquals(GoalPlace.DONE, place(steps, mapOf(today to 5000)))
        val screen = Goal(title = "Phone", kind = GoalKind.SCREEN, target = 60, createdAt = 0); assertEquals(GoalPlace.OPEN, place(screen, mapOf(today to 5)))
        assertEquals("rest days and screen time aren't in the ring", 1 to 2, GoalToday.ring(listOf(run to GoalPlace.DONE, steps to GoalPlace.OPEN, screen to GoalPlace.OPEN, run to GoalPlace.LATER)))
    }

    @Test fun `goals get a fitting picture`() {
        fun g(t: String, i: String = "", k: GoalKind = GoalKind.YES_NO) = GoalIcon.of(Goal(title = t, icon = i, kind = k, createdAt = 0))
        assertEquals(GoalIcon.FITNESS, g("Physio")); assertEquals(GoalIcon.BOOK, g("Read 10 pages")); assertEquals(GoalIcon.PEOPLE, g("Call family")); assertEquals(GoalIcon.FLAG, g("Finish the thing")); assertEquals("not 'brun'", GoalIcon.FLAG, g("Brunch"))
        assertEquals("the user's choice wins", GoalIcon.STAR, g("Read", "STAR")); assertEquals(GoalIcon.MOON, g("x", k = GoalKind.SLEEP)); assertEquals(GoalIcon.FLAG, g("x", "GONE"))
    }
}
