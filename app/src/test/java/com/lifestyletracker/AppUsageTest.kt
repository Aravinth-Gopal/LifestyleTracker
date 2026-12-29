package com.lifestyletracker

import com.lifestyletracker.logic.AppTotal
import com.lifestyletracker.logic.DailyUsage
import com.lifestyletracker.logic.SessionRules
import com.lifestyletracker.logic.UseEvent
import com.lifestyletracker.logic.UseKind.OPENED
import com.lifestyletracker.logic.UseKind.PAUSED
import com.lifestyletracker.logic.UseKind.SCREEN_OFF
import com.lifestyletracker.logic.UseKind.UNLOCKED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUsageTest {
    private val min = 60_000L
    private fun open(t: Int, app: String, page: String = "a") = UseEvent(t * min, OPENED, app, page)
    private fun leave(t: Int, app: String, page: String = "a") = UseEvent(t * min, PAUSED, app, page)
    private fun off(t: Int) = UseEvent(t * min, SCREEN_OFF)
    private fun unlock(t: Int) = UseEvent(t * min, UNLOCKED)
    private fun totals(vararg e: UseEvent, from: Int = 0, to: Int = 1000) =
        DailyUsage.totals(e.toList(), from * min, to * min, setOf("popup"), setOf("home"))

    @Test fun `adds up time and sorts by it, without the home screen`() = assertEquals(
        listOf(AppTotal("chat", 12 * min, 2), AppTotal("maps", 5 * min, 1)),
        totals(open(0, "home"), leave(1, "home"), open(1, "chat"), leave(4, "chat"), open(4, "maps"), leave(9, "maps"), open(9, "chat"), leave(18, "chat"), off(18)))

    @Test fun `moving between pages of one app is a single open`() = assertEquals(
        listOf(AppTotal("chat", 10 * min, 1)),
        // Both orders happen in real life: old page leaves first, or new page opens first.
        totals(open(0, "chat", "a"), leave(3, "chat", "a"), open(3, "chat", "b"), open(6, "chat", "c"), leave(6, "chat", "b"), leave(10, "chat", "c")))

    @Test fun `unlocking into the same app is a new open, in either order`() {
        assertEquals(listOf(AppTotal("chat", 4 * min, 2)), totals(open(0, "chat"), off(2), unlock(5), open(5, "chat"), leave(7, "chat")))
        assertEquals(listOf(AppTotal("chat", 4 * min, 2)), totals(open(0, "chat"), off(2), open(5, "chat"), unlock(5), open(6, "chat", "b"), leave(7, "chat", "b")))
    }

    @Test fun `the screen coming back on without unlocking is not a new open`() =
        assertEquals(listOf(AppTotal("chat", 4 * min, 1)), totals(open(0, "chat"), off(2), open(5, "chat"), leave(7, "chat")))

    @Test fun `opening another app from the lock screen counts once`() =
        assertEquals(1, totals(open(0, "chat"), off(2), open(5, "maps"), unlock(5), leave(7, "maps")).first { it.pkg == "maps" }.opens)

    @Test fun `a permission pop-up does not count as leaving the app`() =
        assertEquals(listOf(AppTotal("chat", 6 * min, 1)), totals(open(0, "chat"), leave(2, "chat"), open(2, "popup"), leave(3, "popup"), open(3, "chat"), leave(7, "chat")))

    @Test fun `use that crosses the start and end of the day is cut there`() =
        assertEquals(listOf(AppTotal("chat", 20 * min, 0)), totals(open(5, "chat"), leave(50, "chat"), from = 10, to = 30))

    // ---- Long sessions: ask after 10 minutes, over after 5 minutes away

    private fun SessionRules.use(app: String, from: Int, to: Int) = use(app, from * min, to * min, 10 * min, 5 * min)

    @Test fun `asks after ten minutes, then every ten minutes after No`() {
        val r = SessionRules()
        r.use("chat", 0, 9); assertFalse(r.isDue("chat"))
        r.use("chat", 9, 10); assertTrue(r.isDue("chat"))
        r.asked("chat", 10 * min); assertFalse(r.isDue("chat"))
        r.use("chat", 10, 19); assertFalse(r.isDue("chat"))
        r.use("chat", 19, 20); assertTrue(r.isDue("chat"))
    }

    @Test fun `after No and Carry on it asks every five minutes`() {
        val r = SessionRules()
        r.use("chat", 0, 10); assertTrue(r.isDue("chat"))
        r.asked("chat", 10 * min); r.carryOn("chat", 5 * min)
        r.use("chat", 10, 14); assertFalse(r.isDue("chat"))
        r.use("chat", 14, 15); assertTrue(r.isDue("chat"))
        // Letting the next question pass, without any answer, keeps the five minutes.
        r.asked("chat", 10 * min)
        r.use("chat", 15, 20); assertTrue(r.isDue("chat"))
        r.useful("chat"); r.use("chat", 20, 60); assertFalse(r.isDue("chat"))
        // A new session starts with ten minutes again.
        r.use("chat", 65, 74); assertFalse(r.isDue("chat"))
        r.use("chat", 74, 75); assertTrue(r.isDue("chat"))
    }

    @Test fun `Yes stops the questions until the session ends`() {
        val r = SessionRules()
        r.use("chat", 0, 10); r.asked("chat", 10 * min); r.useful("chat")
        r.use("chat", 10, 60); assertFalse(r.isDue("chat"))
        r.use("chat", 64, 90); assertFalse("a 4 minute break is the same session", r.isDue("chat"))
        r.use("chat", 95, 104); assertFalse(r.isDue("chat"))
        r.use("chat", 104, 105); assertTrue("a 5 minute break starts a new session", r.isDue("chat"))
    }

    @Test fun `short breaks do not reset the time, and apps are counted apart`() {
        val r = SessionRules()
        r.use("chat", 0, 6); r.use("photos", 6, 10); r.use("chat", 10, 14)
        assertTrue(r.isDue("chat")); assertFalse(r.isDue("photos"))
        assertEquals(10 * min, r.usedMs("chat"))
    }
}
