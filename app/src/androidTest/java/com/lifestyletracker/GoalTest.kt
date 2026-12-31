package com.lifestyletracker

import android.app.Notification
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lifestyletracker.data.Backup
import com.lifestyletracker.data.Goal
import com.lifestyletracker.data.GoalKind
import com.lifestyletracker.data.HealthDay
import com.lifestyletracker.data.IntakeType
import com.lifestyletracker.prompts.GoalBook
import com.lifestyletracker.prompts.Notifications
import com.lifestyletracker.prompts.Scheduler
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Runs inside the separate "Lifestyle DEV" app, never inside the app that holds the user's data. */
@RunWith(AndroidJUnit4::class)
class GoalTest {
    private val c: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo = c.app.repo

    @Before fun clean() = runBlocking {
        assertTrue(c.packageName.endsWith(".dev"))
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(c.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        repo.dao.allGoals().forEach { Scheduler.cancelGoal(c, it.id) }; Notifications.manager(c).cancelAll(); repo.deleteEverything()
    }

    private fun shown(id: String): Notification? {
        repeat(15) { Notifications.manager(c).activeNotifications.firstOrNull { it.tag == id }?.let { return it.notification }; Thread.sleep(100) }
        return null
    }
    private fun alarms() = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("dumpsys alarm").use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes().decodeToString() }
        .lines().zipWithNext().count { (a, b) -> "RTC_WAKEUP" in a && c.packageName in a && "*:goal" in b }

    @Test fun aGoalIsAskedOnceAndHidesItsNameWhenLocked() = runBlocking {
        val g = Goal(title = "Stop smoking", askAt = 20 * 60, createdAt = System.currentTimeMillis()); GoalBook.save(c, g); assertEquals(1, alarms())
        GoalBook.ask(c, g.id); val n = shown(g.id)!!
        assertEquals("Stop smoking", n.extras.getString(Notification.EXTRA_TITLE)); assertEquals(2, n.actions.size); assertFalse("smoking" in n.publicVersion.extras.toString() || "smoking" in n.publicVersion.extras.getString(Notification.EXTRA_TEXT)!!)
        GoalBook.answer(c, g.id, 1); Thread.sleep(300); assertNull(Notifications.manager(c).activeNotifications.firstOrNull { it.tag == g.id })
        GoalBook.ask(c, g.id); Thread.sleep(500); assertNull("answered already", Notifications.manager(c).activeNotifications.firstOrNull { it.tag == g.id })
        assertEquals(1, GoalBook.views(c).single().week.done)
        GoalBook.end(c, g); assertEquals(0, alarms()); assertTrue(GoalBook.views(c).isEmpty()); assertEquals(1, repo.dao.allGoalEntries().size)
    }

    @Test fun pausedOrSwitchedOffMeansSilent() = runBlocking {
        val g = Goal(title = "x", askAt = 60, createdAt = 1); GoalBook.save(c, g)
        repo.updateSettings { it.copy(pausedUntil = System.currentTimeMillis() + 60_000) }; GoalBook.ask(c, g.id); Thread.sleep(400); assertNull(Notifications.manager(c).activeNotifications.firstOrNull { it.tag == g.id })
        repo.updateSettings { it.copy(pausedUntil = 0, goalsOn = false) }; GoalBook.ask(c, g.id); Thread.sleep(400); assertNull(Notifications.manager(c).activeNotifications.firstOrNull { it.tag == g.id }); assertEquals(0, alarms())
        repo.updateSettings { it.copy(goalsOn = true) }; Scheduler.rescheduleAll(c); assertEquals("back after a restart", 1, alarms())
    }

    @Test fun waterAndStepsCountThemselves() = runBlocking {
        val day = GoalBook.today(repo.settings()).toString(); val now = System.currentTimeMillis()
        GoalBook.save(c, Goal(id = "w", title = "Water", kind = GoalKind.WATER, target = 2, createdAt = now)); GoalBook.save(c, Goal(id = "s", title = "Walk", kind = GoalKind.STEPS, target = 5000, askAt = 60, createdAt = now)); assertEquals(0, alarms())
        repeat(2) { repo.logDrink(IntakeType.WATER) }; repo.dao.save(HealthDay(day, steps = 4000))
        val v = GoalBook.views(c).associateBy { it.goal.id }; assertEquals(2, v["w"]!!.today); assertEquals(1, v["w"]!!.week.done); assertEquals(4000, v["s"]!!.today); assertEquals(0, v["s"]!!.week.done); assertFalse(v["s"]!!.asks)
    }

    @Test fun finishedGoalsMoveToTheHistoryTheNextDay() = runBlocking {
        val now = System.currentTimeMillis(); val today = GoalBook.today(repo.settings())
        val g = Goal(id = "g", title = "Physio", perWeek = 3, createdAt = now - 5 * 86_400_000L); GoalBook.save(c, g)
        GoalBook.answer(c, "g", 1); assertEquals(com.lifestyletracker.logic.GoalPlace.DONE, GoalBook.views(c).single().place); assertTrue("today isn't history yet", GoalBook.history(c).isEmpty())
        GoalBook.answer(c, "g", 1, today.minusDays(1)); GoalBook.answer(c, "g", 0, today.minusDays(2)); assertEquals(listOf(today.minusDays(1)), GoalBook.history(c).map { it.day })
        assertEquals("tomorrow it is fresh again", com.lifestyletracker.logic.GoalPlace.OPEN, GoalBook.views(c, now + 86_400_000L).single().let { if (it.week.reached) com.lifestyletracker.logic.GoalPlace.OPEN else it.place })
        repo.dao.save(HealthDay(today.minusDays(9).toString(), steps = 9000)); repo.dao.save(HealthDay(today.minusDays(1).toString(), steps = 9000))
        GoalBook.save(c, Goal(id = "s", title = "Walk", kind = GoalKind.STEPS, target = 5000, createdAt = now - 3 * 86_400_000L)); assertEquals("only since the goal exists", 1, GoalBook.history(c).count { it.goal.id == "s" })
        GoalBook.end(c, g); assertEquals("ended goals keep theirs", 1, GoalBook.history(c).count { it.goal.id == "g" })
    }

    @Test fun goalsAreInTheBackup() = runBlocking {
        GoalBook.save(c, Goal(id = "g", title = "Read", why = "I miss it", kind = GoalKind.NUMBER, target = 10, unit = "pages", createdAt = 5)); GoalBook.answer(c, "g", 12)
        val b = Backup.fromJson(repo.snapshot().toJson()); repo.deleteEverything(); repeat(2) { repo.restore(b) }
        assertEquals("I miss it", repo.dao.goal("g")!!.why); assertEquals(12, repo.dao.allGoalEntries().single().value)
        GoalBook.delete(c, repo.dao.goal("g")!!); assertEquals(0, repo.dao.allGoalEntries().size); assertNotNull(Notifications.manager(c).getNotificationChannel("goals"))
    }
}
