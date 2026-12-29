package com.lifestyletracker

import android.app.AlarmManager
import android.app.Notification
import android.content.Context
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.EnergyNeed
import com.lifestyletracker.data.PromptStatus
import com.lifestyletracker.data.TaskItem
import com.lifestyletracker.data.TaskStatus
import com.lifestyletracker.nap.NapController
import com.lifestyletracker.prompts.ActionReceiver
import com.lifestyletracker.prompts.Notifications
import com.lifestyletracker.prompts.PromptEngine
import com.lifestyletracker.prompts.TaskActions
import com.lifestyletracker.ui.DataActions
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Checks prompts from start to finish inside the separate "Lifestyle DEV" app. */
@RunWith(AndroidJUnit4::class)
class PromptTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val c: Context = test.targetContext
    private val repo get() = c.app.repo
    private val shown get() = Notifications.manager(c).activeNotifications.toList()

    @Before fun start() = runBlocking {
        assertTrue(c.packageName.endsWith(".dev"))
        test.uiAutomation.grantRuntimePermission(c.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        DataActions.deleteAll(c)
        // No quiet hours, so the tests work at any time of day.
        repo.updateSettings { AppSettings(quietStartMin = 0, quietEndMin = 0) }
        Unit
    }

    @After fun end() = runBlocking { DataActions.deleteAll(c) }

    private fun waitFor(what: String, check: () -> Boolean) {
        repeat(50) { if (check()) return; SystemClock.sleep(100) }
        throw AssertionError("Didn't happen in 5 seconds: $what")
    }

    @Test fun aCheckInAppearsOnceAndHidesDetailsOnTheLockScreen() = runBlocking {
        val now = System.currentTimeMillis()
        PromptEngine.checkIn(c, now, review = false)
        waitFor("check-in notification") { shown.any { it.id == Notifications.ID_CHECK_IN } }
        val n = shown.first { it.id == Notifications.ID_CHECK_IN }.notification
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        assertEquals("Time for a quick check-in", n.publicVersion.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(listOf("Pause 1 hour", "Pause until tomorrow"), n.actions.map { it.title.toString() })

        PromptEngine.checkIn(c, now, review = false)      // the same one again
        PromptEngine.checkIn(c, now + 1, review = false)  // another one, much too soon
        assertEquals(1, repo.dao.allPrompts().size)
    }

    @Test fun pausingClearsTheQuestionAndBlocksTheNextOne() = runBlocking {
        PromptEngine.checkIn(c, System.currentTimeMillis(), review = false)
        waitFor("check-in notification") { shown.any { it.id == Notifications.ID_CHECK_IN } }
        ActionReceiver.pause(c, untilTomorrow = false)
        waitFor("notification removed") { shown.none { it.id == Notifications.ID_CHECK_IN } }
        repo.updateSettings { it.copy(minGapMin = 0) }
        PromptEngine.checkIn(c, System.currentTimeMillis(), review = false)
        assertEquals(1, repo.dao.allPrompts().size)
        assertTrue(repo.settings().pausedUntil > System.currentTimeMillis() + 59 * 60_000L)
    }

    @Test fun aFinishedTaskIsAskedAboutWithoutShowingItsTitleWhenLocked() = runBlocking {
        val title = "Call the bank about the loan"
        TaskActions.start(c, TaskItem(title = title, durationMin = 1, energyNeeded = EnergyNeed.LOW, createdAt = 0))
        val task = repo.dao.allTasks().single()
        assertEquals(TaskStatus.STARTED, task.status)
        // Pretend its time has just run out.
        val over = task.copy(expectedEndAt = System.currentTimeMillis())
        repo.dao.save(over)
        PromptEngine.taskEnd(c, task.id, over.expectedEndAt!!)
        waitFor("task notification") { shown.any { it.id == Notifications.ID_TASK } }
        val n = shown.first { it.id == Notifications.ID_TASK }.notification
        assertEquals(title, n.extras.getString(Notification.EXTRA_TEXT))
        assertTrue(title !in n.publicVersion.extras.toString() && n.publicVersion.extras.getString(Notification.EXTRA_TEXT) == "A quick question")

        TaskActions.done(c, task.id)
        waitFor("notification removed") { shown.none { it.id == Notifications.ID_TASK } }
        assertEquals(TaskStatus.DONE, repo.dao.task(task.id)!!.status)
        assertEquals(PromptStatus.ANSWERED, repo.dao.allPrompts().single().status)
    }

    @Test fun aNapSetsTheStrongestAlarmAndEndingItRemovesIt() = runBlocking {
        val alarms = c.getSystemService(AlarmManager::class.java)
        val before = alarms.nextAlarmClock?.triggerTime
        val nap = NapController.start(c, minutes = 1, trackUri = null, energyBefore = 2)
        waitFor("alarm clock set") { alarms.nextAlarmClock?.triggerTime == nap.alarmAt || (before ?: Long.MAX_VALUE) < nap.alarmAt }
        assertNotNull(repo.dao.activeNap())
        NapController.end(c)
        waitFor("alarm clock removed") { alarms.nextAlarmClock?.triggerTime != nap.alarmAt }
        assertNull(repo.dao.activeNap())
        assertEquals(2, repo.dao.allNaps().single().energyBefore)
    }
}
