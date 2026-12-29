package com.lifestyletracker

import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.Backup
import com.lifestyletracker.data.EnergyNeed
import com.lifestyletracker.data.Reminder
import com.lifestyletracker.data.Repeat
import com.lifestyletracker.data.TaskItem
import com.lifestyletracker.data.TaskStatus
import com.lifestyletracker.logic.DailyUsage
import com.lifestyletracker.logic.HeartLine
import com.lifestyletracker.logic.Mood
import com.lifestyletracker.logic.Quotes
import com.lifestyletracker.logic.Tip
import com.lifestyletracker.logic.Tips
import com.lifestyletracker.logic.UseEvent
import com.lifestyletracker.logic.UseKind
import com.lifestyletracker.logic.UsualUse
import com.lifestyletracker.logic.WidgetButton
import com.lifestyletracker.logic.WidgetPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTest {
    private val hour = 3_600_000L
    private val s = AppSettings()
    private fun task(name: String, need: EnergyNeed? = null, at: Long? = null) = TaskItem(id = name, title = name, durationMin = 30, energyNeeded = need ?: EnergyNeed.MEDIUM, byMood = need != null, createdAt = 1, remindAt = at)

    @Test fun `typed feelings are understood, and unclear ones are not guessed`() {
        assertEquals(Mood.TIRED, Mood.guess("Tired")); assertEquals(Mood.CALM, Mood.guess("Positive & calm"))
        assertEquals(Mood.ANXIOUS, Mood.guess("a bit stressed about work")); assertEquals(Mood.SLEEPY, Mood.guess("SO sleepy!"))
        assertNull(Mood.guess("not good")); assertNull(Mood.guess("I don't feel happy")); assertNull(Mood.guess("happy but tired")); assertNull(Mood.guess("hmm")); assertNull(Mood.guess("மகிழ்ச்சி"))
    }

    @Test fun `suggestions fit the feeling, the hour and the switches`() {
        val none = emptyList<TaskItem>()
        assertEquals(listOf(Tip.NAP, Tip.WATER, Tip.TEA, Tip.MUSIC), Tips.forMood(Mood.TIRED, s, 11 * 60, none, 0))
        assertFalse("no tea in the evening", Tip.TEA in Tips.forMood(Mood.TIRED, s, 20 * 60, none, 0)); assertFalse("or at night", Tip.TEA in Tips.forMood(Mood.SLEEPY, s, 60, none, 0))
        assertFalse(Tip.NAP in Tips.forMood(Mood.SLEEPY, s.copy(napsOn = false), 600, none, 0))
        assertEquals(Tip.BREATHE, Tips.forMood(Mood.ANXIOUS, s, 600, none, 0).first())
        val tasks = listOf(task("desk", EnergyNeed.LOW), task("report", EnergyNeed.HIGH), task("milk"), task("call", at = 5))
        assertEquals("report", Tips.big(tasks, 0)!!.title); assertEquals("desk", Tips.easy(tasks, 0)!!.title)
        assertTrue(Tip.EASY_TASK in Tips.forMood(Mood.TIRED, s, 20 * 60, tasks, 0)); assertEquals(Tip.BIG_TASK, Tips.forMood(Mood.ENERGETIC, s, 600, tasks, 0).first())
        assertNull("a reminder comes at its own time", Tips.big(listOf(task("call", at = 5)), 0)); assertNull(Tips.easy(listOf(task("milk")), 0))
        Mood.entries.forEach { m -> assertTrue(Tips.forMood(m, s, 600, tasks, 0).size in 2..4) }
    }

    @Test fun `quotes change through the day, differ between pages and show the user's own`() {
        val day = (0 until 8).map { Quotes.at(it * 3 * hour, emptyList(), 0) }
        assertEquals(8, day.toSet().size); assertEquals(Quotes.at(0, emptyList(), 0), Quotes.at(2 * hour, emptyList(), 0))
        (0 until 60).forEach { assertNotEquals(Quotes.at(it * 3 * hour, emptyList(), 0), Quotes.at(it * 3 * hour, emptyList(), 1)) }
        assertTrue((0 until 60).any { Quotes.at(it * 3 * hour, listOf("Mine"), 0) == "Mine" })
    }

    @Test fun `screen time is compared at the same time of day`() {
        val quiet = List(24) { if (it == 0) hour / 2 else 0L }; val late = List(24) { if (it == 10) hour else 0L }
        assertEquals(hour / 4, UsualUse.upTo(quiet, hour / 2)); assertEquals(0, UsualUse.upTo(late, 10 * hour)); assertEquals(hour, UsualUse.upTo(late, 24 * hour))
        assertNull(UsualUse.difference(hour, listOf(quiet, late), 5 * hour))
        assertEquals(hour - (hour / 2 * 2 / 3), UsualUse.difference(hour, listOf(quiet, late, quiet), 5 * hour))
    }

    @Test fun `hours add up to the same total as the apps`() {
        val e = listOf(UseEvent(-10, UseKind.OPENED, "a", "x"), UseEvent(hour + 600_000, UseKind.PAUSED, "a", "x"), UseEvent(2 * hour, UseKind.OPENED, "home", "h"), UseEvent(3 * hour, UseKind.OPENED, "b", "y"), UseEvent(3 * hour + 60_000, UseKind.SCREEN_OFF))
        val hours = DailyUsage.byHour(e, 0, 24 * hour, emptySet(), setOf("home"))
        assertEquals(listOf(hour, 600_000L, 0L, 60_000L), hours.take(4)); assertEquals(24, hours.size)
        assertEquals(DailyUsage.totals(e, 0, 24 * hour, emptySet(), setOf("home")).sumOf { it.ms }, hours.sum())
    }

    @Test fun `the last half hour of heart rate`() {
        val min = 60_000L
        val line = HeartLine.encode(listOf(10 * min to 200, 60 * min to 70, 75 * min to 80, 88 * min to 90), 0)
        val (avg, from, to) = HeartLine.lastHalfHour(line, 88 * min, 0)!!
        assertEquals(80, avg); assertEquals(60 * min, from); assertEquals(88 * min, to)
        assertNull(HeartLine.lastHalfHour(null, 5, 0)); assertNull(HeartLine.lastHalfHour(line, null, 0))
    }

    @Test fun `a widget remembers its buttons, also from the version with shapes`() {
        assertEquals(WidgetPlan.FIRST, WidgetPlan.read(null)); assertEquals(WidgetPlan.FIRST, WidgetPlan.read("nonsense")); assertEquals(WidgetPlan.FIRST, WidgetPlan.read("ROW3:"))
        val l = listOf(WidgetButton.WATER, WidgetButton.NAP)
        assertEquals(l, WidgetPlan.read(WidgetPlan.write(l))); assertEquals(l, WidgetPlan.read("GRID23:WATER,NAP"))
    }

    @Test fun `icons flow into the rows that fit the widget`() {
        fun shape(n: Int, w: Float, h: Float) = WidgetPlan.rows(WidgetButton.entries.take(n), w, h).let { r -> r.map { x -> x.count { it != null } } }
        assertEquals(listOf(5), shape(5, 330f, 75f)); assertEquals(listOf(3), shape(3, 330f, 75f))
        assertEquals("twice as high", listOf(3, 2), shape(5, 330f, 160f)); assertEquals("a square", listOf(2, 2), shape(4, 160f, 160f)); assertEquals(listOf(3, 3, 3, 3), shape(12, 330f, 340f))
        assertEquals("narrow and high", listOf(1, 1, 1, 1), shape(4, 80f, 340f)); assertEquals("too many for one row", listOf(5), shape(12, 330f, 75f)); assertEquals("tiny", listOf(1), shape(5, 40f, 40f))
        for (n in 1..12) for (w in 60..420 step 20) for (h in 40..420 step 20) { val r = WidgetPlan.rows(WidgetButton.entries.take(n), w.toFloat(), h.toFloat())
            assertEquals(minOf(n, WidgetPlan.room(w.toFloat(), h.toFloat())), r.sumOf { it.count { b -> b != null } }); assertEquals(1, r.map { it.size }.toSet().size); assertTrue(r.none { x -> x.all { it == null } }) }
    }

    @Test fun `reminders from an older backup become tasks`() {
        val old = Backup(format = 10, exportedAt = 1, settings = s, tasks = listOf(task("t")), reminders = listOf(
            Reminder("r1", "Daily", at = 50, repeat = Repeat.DAILY, lastSentAt = 40, createdAt = 1), Reminder("r2", "Gone", at = 10, active = false, lastSentAt = 11, createdAt = 1), Reminder("r3", "Later", at = 10, active = false, lastSentAt = 11, snoozedUntil = 60, createdAt = 1)))
        val l = Backup.fromJson(old.toJson()).allTasks().associateBy { it.id }
        assertTrue("old tasks keep Start and their energy", l["t"]!!.timed && l["t"]!!.byMood)
        assertEquals(50L, l["r1"]!!.ringsAt()); assertEquals(Repeat.DAILY, l["r1"]!!.repeat); assertEquals(60L, l["r3"]!!.ringsAt())
        assertEquals(TaskStatus.DONE, l["r2"]!!.status); assertNull(l["r2"]!!.ringsAt()); assertNull("nobody said when it was done", l["r2"]!!.completedAt)
    }
}
