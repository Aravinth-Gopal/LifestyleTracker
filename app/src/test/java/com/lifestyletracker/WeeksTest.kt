package com.lifestyletracker

import com.lifestyletracker.data.AppDaySum
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.CheckIn
import com.lifestyletracker.data.CheckInKind
import com.lifestyletracker.data.HealthDay
import com.lifestyletracker.data.Intake
import com.lifestyletracker.data.IntakeType
import com.lifestyletracker.data.PromptKind
import com.lifestyletracker.data.PromptLog
import com.lifestyletracker.data.PromptStatus
import com.lifestyletracker.logic.Change
import com.lifestyletracker.logic.DayFacts
import com.lifestyletracker.logic.Links
import com.lifestyletracker.logic.Metric
import com.lifestyletracker.logic.WeekWords
import com.lifestyletracker.logic.Weeks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class WeeksTest {
    private val zone = ZoneId.of("Asia/Kolkata"); private val s = AppSettings()
    private val sunday = LocalDate.parse("2027-01-03")
    private fun ms(t: String) = LocalDateTime.parse(t).atZone(zone).toInstant().toEpochMilli()
    private fun week(start: LocalDate, screen: Int?, sleep: Int?, steps: Int?, mood: Int = 3, planned: Int = 1, answered: Int = 2, caffeine: Int? = 80) =
        (0L..6L).map { DayFacts(start.plusDays(it), screen, 50, listOf(3, 3), listOf(mood, mood), planned, 4, answered, steps, sleep, caffeine) }
    private fun compare(old: List<DayFacts>, new: List<DayFacts>, since: LocalDate = sunday.minusDays(9)) = Weeks.compare(sunday, old + new, since, s)
    private val example = compare(week(sunday.minusDays(7), 300, 400, 5000), week(sunday, 340, 370, 6420, planned = 2))

    @Test fun `only weeks with a finished Saturday count`() {
        assertEquals(sunday, Weeks.lastFinished(LocalDate.parse("2027-01-10"))); assertEquals(sunday, Weeks.lastFinished(LocalDate.parse("2027-01-16")))
        assertEquals(sunday.minusWeeks(1), Weeks.lastFinished(LocalDate.parse("2027-01-09"))); assertEquals(LocalDate.parse("2026-12-20"), Weeks.lastFinished(LocalDate.parse("2026-12-28")))
    }

    @Test fun `better and worse are both named`() {
        fun c(m: Metric) = example.lines.single { it.metric == m }.change
        assertEquals(Change.WORSE, c(Metric.SCREEN)); assertEquals(Change.WORSE, c(Metric.SLEEP)); assertEquals(Change.BETTER, c(Metric.STEPS)); assertEquals(Change.BETTER, c(Metric.PLANNED))
        assertEquals(Change.SAME, c(Metric.MOOD)); assertEquals(Change.SAME, c(Metric.CONSISTENCY)); assertEquals("40 min a day more", Weeks.difference(Metric.SCREEN, 340.0, 300.0))
        assertTrue(WeekWords.plain(example), WeekWords.plain(example).startsWith("Better: steps (1,420 a day more) and planned time (")); assertTrue("Worse: screen time (40 min a day more) and sleep (30 min a night less)." in WeekWords.plain(example))
        assertEquals("Better: steps and planned time. Worse: screen time and sleep.", WeekWords.short(example))
    }

    @Test fun `the first full week is only a starting point`() {
        val w = compare(week(sunday.minusDays(7), 300, 400, 5000), week(sunday, 340, 370, 6420), since = sunday.minusDays(2))
        assertTrue(w.baseline); assertTrue(w.lines.isNotEmpty() && w.lines.all { it.change == Change.NONE && it.before == null }); assertTrue("starting point" in WeekWords.plain(w)); assertTrue(WeekWords.facts(w).isBlank())
    }

    @Test fun `missing days are not zero and too few days are not compared`() {
        val new = week(sunday, 340, 370, 6420).mapIndexed { i, d -> if (i < 3) d.copy(steps = null, screenMin = null) else d }
        val w = compare(week(sunday.minusDays(7), 300, 400, 5000), new); val steps = w.lines.single { it.metric == Metric.STEPS }
        assertEquals(6420.0, steps.value, 0.0); assertEquals(4, steps.amount); assertEquals(Change.NONE, steps.change); assertNull(steps.perDay[0])
        assertTrue(Metric.SCREEN in compare(week(sunday.minusDays(7), 1, 1, 1), week(sunday, null, 1, 1)).missing)
    }

    @Test fun `more sleep is only better towards the good range`() {
        assertEquals(Change.BETTER, Weeks.change(Metric.SLEEP, 400.0, 360.0, s)); assertEquals(Change.WORSE, Weeks.change(Metric.SLEEP, 620.0, 560.0, s)); assertEquals(Change.DIFFERENT, Weeks.change(Metric.SLEEP, 500.0, 440.0, s))
        assertEquals(Change.DIFFERENT, Weeks.change(Metric.CAFFEINE, 200.0, 100.0, s)); assertEquals(Change.SAME, Weeks.change(Metric.MOOD, 3.6, 3.5, s))
    }

    @Test fun `entries land on the right day`() {
        val late = ms("2027-01-05T01:30") // still the evening of the 4th
        val d = Weeks.days(sunday, sunday.plusDays(6), listOf(CheckIn(at = late, kind = CheckInKind.MANUAL, activity = "x", energy = 2, mood = 4, planned = true)),
            listOf(PromptStatus.ANSWERED, PromptStatus.SENT).map { PromptLog(kind = PromptKind.CHECK_IN, scheduledAt = 0, sentAt = ms("2027-01-04T15:00"), expiresAt = 5, status = it) } +
                PromptLog(kind = PromptKind.CHECK_IN, scheduledAt = 0, sentAt = ms("2027-01-04T19:00"), expiresAt = Long.MAX_VALUE) + PromptLog(kind = PromptKind.STEPS, scheduledAt = 0, sentAt = ms("2027-01-04T20:00"), expiresAt = 5),
            listOf(AppDaySum("2027-01-04", 3_600_000, 9)), listOf(HealthDay("2027-01-04", steps = 100, sleepMin = 400)),
            listOf(Intake(at = ms("2027-01-05T00:30"), type = IntakeType.COFFEE, name = "Coffee", caffeineMgEstimate = 80), Intake(at = ms("2027-01-06T10:00"), type = IntakeType.TEA, name = "Tea", caffeineMgEstimate = 35)), emptyList(), s, zone).associateBy { it.day.dayOfMonth }
        val four = d.getValue(4); assertEquals(listOf(2), four.energy); assertEquals(1, four.planned); assertEquals("paused ones and step reminders don't count", 2 to 1, four.sent to four.answered)
        assertEquals(60, four.screenMin); assertEquals(80, four.caffeineMg); assertEquals(true, four.lateCaffeine); assertEquals(false, d.getValue(6).lateCaffeine)
        assertNull("nothing logged is not zero", d.getValue(7).caffeineMg); assertNull(d.getValue(7).lateCaffeine); assertNull(d.getValue(7).steps)
    }

    @Test fun `the checks on the AI's text`() {
        val w = compare(week(sunday.minusDays(7), 300, 400, 5000), week(sunday, 340, 370, 6420))
        fun p(t: String) = WeekWords.problem(t, w)
        val right = "Your legs did well: 6,420 steps a day, 1,420 a day more than the week before. Screen time went up by 40 min a day, to 5 h 40 min. Sleep was 6 h 10 min a night, 30 min less. Mood and energy stayed about the same."
        assertNull(p(right))
        assertNull("another word for it", p(right.replace("Screen time went up", "Time on screens went up")))
        assertNotNull("a new number", p(right.replace("40 min a day", "45 min a day"))); assertNotNull("numbers swapped", p(right.replace("6 h 10 min a night", "5 h 40 min a night")))
        assertNotNull("wrong direction", p(right.replace("went up by", "went down by"))); assertNotNull(p(right.replace("30 min less", "30 min more")))
        assertNotNull("leaves out sleep", p("Your legs did well: 6,420 steps a day. Screen time went up by 40 min a day.")); assertNotNull("a reason", p("$right That is because of your phone."))
        val half = "Your legs did well: 6,420 steps a day. Screen time went up by 40 min a day."
        assertEquals("$half Also worse: sleep (30 min a night less).", WeekWords.complete(half, w)); assertNull(p(WeekWords.complete(half, w))); assertEquals(right, WeekWords.complete(right, w)); assertEquals("", WeekWords.complete("", w))
        assertNotNull(p(right.replace("Mood and energy stayed about the same", "Mood improved"))); assertNotNull(p(right.replace("Mood and energy stayed about the same", "Your energy was twenty points higher"))); assertNotNull(p(""))
    }

    @Test fun `short labels for the bars`() { assertEquals("4:05", Weeks.barLabel(Metric.SCREEN, 245.0)); assertEquals("80", Weeks.barLabel(Metric.CAFFEINE, 80.0)); assertEquals("6,420", Weeks.barLabel(Metric.STEPS, 6420.0)) }

    @Test fun `links need enough days and a clear difference`() {
        fun days(n: Int, late: (Int) -> Boolean, sleep: (Int) -> Int) = (0 until n).map { DayFacts(sunday.plusDays(it.toLong()), lateCaffeine = late(it), sleepMin = if (it == 0) 420 else sleep(it - 1)) }
        val clear = Links.find(days(30, { it % 3 == 0 }) { (if (it % 3 == 0) 360 else 430) + it % 7 }, s).first()
        assertTrue(clear.answer!!, clear.answer!!.startsWith("On 10 days with tea or coffee from 5 PM on, you slept 1 h 10 min less than on 19 other days")); assertTrue("may be linked" in clear.answer!!)
        assertNull(Links.find(days(13, { it % 2 == 0 }) { 360 }, s).first().answer); assertEquals("12 of 14 days so far", Links.find(days(13, { it % 2 == 0 }) { 360 }, s).first().status)
        assertNull("too few late days", Links.find(days(30, { it == 5 }) { if (it == 5) 100 else 430 }, s).first().answer)
        assertNull("just noise", Links.find(days(30, { it % 3 == 0 }) { 420 + (it * 37) % 60 }, s).first().answer)
    }

    @Test fun `chance is honest about random data`() {
        val r = kotlin.random.Random(3); val found = (1..200).count { Links.chance(List(10) { r.nextDouble() }, List(12) { r.nextDouble() }) <= 0.02 }
        assertTrue("$found of 200", found <= 12)
        assertTrue(Links.chance(List(8) { 1.0 + it * 0.01 }, List(8) { 2.0 + it * 0.01 }) < 0.01)
    }
}
