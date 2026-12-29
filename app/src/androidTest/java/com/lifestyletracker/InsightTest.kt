package com.lifestyletracker

import android.app.Notification
import android.content.Context
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lifestyletracker.data.AppDay
import com.lifestyletracker.data.CheckIn
import com.lifestyletracker.data.CheckInKind
import com.lifestyletracker.data.HealthDay
import com.lifestyletracker.data.Insight
import com.lifestyletracker.data.Intake
import com.lifestyletracker.data.IntakeType
import com.lifestyletracker.data.PromptKind
import com.lifestyletracker.data.PromptLog
import com.lifestyletracker.data.PromptStatus
import com.lifestyletracker.insight.Insights
import com.lifestyletracker.logic.Change
import com.lifestyletracker.logic.Metric
import com.lifestyletracker.logic.WeekWords
import com.lifestyletracker.logic.Weeks
import com.lifestyletracker.prompts.Notifications
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

/** Made-up weeks, only inside the separate "Lifestyle DEV" app, never inside the app that holds the user's data. */
@RunWith(AndroidJUnit4::class)
class InsightTest {
    private val c: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo = c.app.repo; private val zone = ZoneId.systemDefault()
    private val start = Weeks.lastFinished(LocalDate.now())
    private fun argument(name: String): String? = InstrumentationRegistry.getArguments().getString(name)
    private fun LocalDate.ms(h: Int) = atTime(h, 0).atZone(zone).toInstant().toEpochMilli()

    @Before fun clean() = runBlocking {
        assertTrue(c.packageName.endsWith(".dev"))
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(c.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        Notifications.manager(c).cancelAll(); repo.deleteEverything()
    }

    /** One day. Late coffee is followed by a short night, and a short night by little energy. */
    private suspend fun day(d: LocalDate, better: Int, short: Boolean, coffee: Boolean) {
        val n = d.toEpochDay().toInt()
        repo.dao.saveAppDays(listOf(AppDay("$d", "a", "Chat", (300 - better * 40 + n % 5 * 6) * 60_000L, 60), AppDay("$d", "b", "Maps", 10 * 60_000L, 5)))
        repo.dao.save(HealthDay("$d", steps = 5000 + better * 900 + n % 4 * 100, sleepMin = (if (short) 350 else 445) + n % 3 * 5 - better * 12))
        for (h in listOf(11, 15, 19)) {
            repo.dao.save(CheckIn(at = d.ms(h), kind = CheckInKind.SCHEDULED, activity = "Work", energy = if (short) 2 else 4, mood = 3 + (n + h) % 2, planned = better > 0 || h == 11))
            repo.dao.save(PromptLog(kind = PromptKind.CHECK_IN, scheduledAt = d.ms(h), sentAt = d.ms(h), expiresAt = d.ms(h) + 1, status = PromptStatus.ANSWERED))
        }
        repo.dao.save(PromptLog(kind = PromptKind.CHECK_IN, scheduledAt = d.ms(23), sentAt = d.ms(23), expiresAt = d.ms(23) + 1))
        repo.dao.save(Intake(at = d.ms(if (coffee) 18 else 10), type = IntakeType.COFFEE, name = "Coffee", caffeineMgEstimate = 80))
    }

    private suspend fun weeks(n: Int) {
        var coffee = false
        for (i in 0 until n * 7) { val d = start.minusDays((n - 1) * 7L).plusDays(i.toLong()); val short = coffee; coffee = i % 3 == 0; day(d, if (d >= start) 1 else 0, short, coffee) }
    }

    @Test fun theNumbersComeFromTheEntries() = runBlocking {
        weeks(2); val w = Insights.week(c, start)
        assertFalse(w.baseline); assertTrue(w.missing.isEmpty())
        fun c(m: Metric) = w.lines.single { it.metric == m }.change
        assertEquals(Change.BETTER, c(Metric.SCREEN)); assertEquals(Change.BETTER, c(Metric.STEPS)); assertEquals(Change.BETTER, c(Metric.PLANNED)); assertEquals(Change.WORSE, c(Metric.SLEEP)); assertEquals(Change.SAME, c(Metric.CONSISTENCY))
        assertEquals(75.0, w.lines.single { it.metric == Metric.CONSISTENCY }.value, 0.01); assertEquals(listOf(start, start.minusWeeks(1)), Insights.weeks(c, start.plusDays(7).ms(20)))
    }

    @Test fun sundaySendsItOnceAndTheFirstWeekIsOnlyAStart() = runBlocking {
        weeks(1); repo.updateSettings { it.copy(insightWords = false) }
        val due = Insights.due(start, repo.settings())
        Insights.announce(c, due - 60_000); assertNull("too early", shown())
        Insights.announce(c, due + 60_000); val n = shown(); assertNotNull(n)
        assertEquals("Your first full week. This is the starting point.", n!!.extras.getString(Notification.EXTRA_TEXT)); assertTrue(n.publicVersion.extras.getString(Notification.EXTRA_TEXT)!!.startsWith("Your weekly look back"))
        Notifications.manager(c).cancelAll(); Thread.sleep(300); Insights.announce(c, due + 120_000); assertNull("not twice", shown())
        repo.updateSettings { it.copy(insightSentWeek = "") }
        assertNotNull("missed on Sunday, sent on Monday", Insights.waiting(c, due + 12 * 3_600_000L)); assertNull("days late is too late", Insights.waiting(c, due + 60 * 3_600_000L))
        repo.updateSettings { it.copy(insightOn = false) }; assertNull(Insights.waiting(c, due + 60_000))
    }

    @Test fun pausedMeansLaterNotNever() = runBlocking {
        weeks(2); val due = Insights.due(start, repo.settings()); repo.updateSettings { it.copy(insightWords = false, pausedUntil = due + 3_600_000L) }
        Insights.announce(c, due + 1000); assertNull(shown()); assertEquals("", repo.settings().insightSentWeek)
        Insights.announce(c, due + 3_700_000L); assertNotNull(shown())
    }

    @Test fun aHalfFirstWeekIsNotShown() = runBlocking {
        for (i in 4..6) day(start.plusDays(i.toLong()), 0, short = false, coffee = false)
        assertTrue(Insights.weeks(c, start.plusDays(7).ms(20)).isEmpty())
    }

    @Test fun linksUseOnlyTheTimeSinceTheAppIsUsed() = runBlocking {
        weeks(4); val l = Insights.links(c, start)
        assertTrue(l[0].toString(), l[0].answer!!.contains("less than on")); assertTrue(l[1].toString(), l[1].answer!!.contains("your energy was")); assertNull(l[4].answer)
        repo.updateSettings { it.copy(linksOn = false) }; assertTrue(Insights.links(c, start).isEmpty())
    }

    @Test fun oldWordsAreDroppedWhenTheNumbersChange() = runBlocking {
        weeks(2); val w = Insights.week(c, start); val i = Insight("$start", "words", WeekWords.facts(w), 1); repo.dao.save(i)
        assertEquals("words", Insights.words(i, w)); repo.dao.save(HealthDay("$start", steps = 30_000, sleepMin = 100)); assertNull(Insights.words(i, Insights.week(c, start)))
        val b = repo.snapshot(); repo.deleteEverything(); repo.restore(b); assertEquals("words", repo.dao.allInsights().single().text)
    }

    /** Runs only with "-e sample yes": five made-up weeks for looking at the page. */
    @Test fun leavesSampleWeeks() = runBlocking { assumeTrue(argument("sample") == "yes"); weeks(5); if (argument("unsent") != "yes") repo.updateSettings { it.copy(insightSentWeek = "$start") }; Unit }

    /** Runs only with "-e week yes" and Gemma in place: many different weeks, each checked like in real life. */
    @Test fun gemmaPutsWeeksIntoWords() = runBlocking {
        assumeTrue(argument("week") == "yes")
        val s = repo.settings(); val r = kotlin.random.Random(5); var good = 0
        com.lifestyletracker.ai.AiService.writing(c) { repeat(8) { i ->
            fun d(from: LocalDate, k: Double) = (0L..6L).map { com.lifestyletracker.logic.DayFacts(from.plusDays(it), (300 * k).toInt(), (80 / k).toInt(), listOf(3, if (k > 1.05) 4 else 3), listOf(if (k < 0.95) 3 else 4, 4), if (k > 1 && it % 2 == 0L) 2 else 1, 4, if (k > 1.1) 4 else 3, (6000 * k).toInt(), (400 / k).toInt(), (90 * k).toInt(), null, if (it < 3 * k) 1 else 0) }
            val w = Weeks.compare(start, d(start.minusDays(7), 1.0) + d(start, 0.75 + r.nextDouble() * 0.5), start.minusDays(30), s); val facts = WeekWords.facts(w)
            val t = System.currentTimeMillis(); val text = week(facts, false); val p = WeekWords.problem(text, w); if (p == null) good++
            Log.i("WeekTest", "#$i ${System.currentTimeMillis() - t} ms ${p ?: "OK"} | ${facts.replace("\n", " / ")} ==> $text")
        } }
        Log.i("WeekTest", "$good of 8 passed"); Unit
    }

    private fun shown(): Notification? { repeat(8) { Notifications.manager(c).activeNotifications.firstOrNull { it.id == Notifications.ID_WEEK }?.let { return it.notification }; Thread.sleep(100) }; return null }
}
