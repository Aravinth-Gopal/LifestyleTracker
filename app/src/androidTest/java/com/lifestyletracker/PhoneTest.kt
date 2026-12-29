package com.lifestyletracker

import android.app.Notification
import android.content.Context
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.logic.DayClock
import com.lifestyletracker.phone.PhoneService
import com.lifestyletracker.phone.PhoneUsage
import com.lifestyletracker.prompts.Notifications
import com.lifestyletracker.prompts.Scheduler
import com.lifestyletracker.ui.DataActions
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId

/** Part B from start to finish, inside the separate "Lifestyle DEV" app. */
@RunWith(AndroidJUnit4::class)
class PhoneTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val c: Context = test.targetContext
    private val repo get() = c.app.repo
    private val shown get() = Notifications.manager(c).activeNotifications.toList()

    private fun shell(cmd: String) = test.uiAutomation.executeShellCommand(cmd).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
    private fun usage(on: Boolean) = shell("appops set ${c.packageName} GET_USAGE_STATS ${if (on) "allow" else "ignore"}")
    private fun waitFor(what: String, check: () -> Boolean) {
        // Android may hold back the notification of a new service for up to 10 seconds.
        repeat(150) { if (check()) return; SystemClock.sleep(100) }
        throw AssertionError("Didn't happen in 15 seconds: $what")
    }

    @Before fun start() = runBlocking {
        assertTrue(c.packageName.endsWith(".dev"))
        test.uiAutomation.grantRuntimePermission(c.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        shell("appops set ${c.packageName} SYSTEM_ALERT_WINDOW allow")
        usage(true)
        DataActions.deleteAll(c)
        repo.updateSettings { AppSettings(checkInsOn = false) }
        Unit
    }

    @After fun end() = runBlocking {
        DataActions.deleteAll(c)
        waitFor("service stopped") { PhoneService.running == null }
    }

    @Test fun theReportIsSavedSentOnceAndPrivate() = runBlocking {
        shell("am start -W -a android.settings.SETTINGS"); SystemClock.sleep(2500); shell("input keyevent HOME"); SystemClock.sleep(1500)
        repo.updateSettings { it.copy(reportOn = true) }
        val now = System.currentTimeMillis()
        PhoneUsage.sendReport(c, now)
        waitFor("report") { shown.any { it.id == Notifications.ID_REPORT } }
        val n = shown.first { it.id == Notifications.ID_REPORT }.notification
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        assertEquals("Your daily report is ready", n.publicVersion.extras.getString(Notification.EXTRA_TEXT))
        val settings = repo.dao.allAppDays().first { it.pkg == "com.android.settings" }
        assertTrue("time ${settings.ms}, opens ${settings.opens}", settings.ms >= 2000 && settings.opens >= 1)

        Notifications.manager(c).cancel(Notifications.ID_REPORT)
        PhoneUsage.sendReport(c, now)
        SystemClock.sleep(700)
        assertTrue("not sent twice", shown.none { it.id == Notifications.ID_REPORT })
    }

    /** Takes up to a minute, because it waits for the real alarm. */
    @Test fun theReportArrivesAtTheChosenTime() = runBlocking {
        val at = System.currentTimeMillis() + 60_000
        val s = repo.updateSettings { it.copy(reportOn = true, reportMin = DayClock.minuteOfDay(at, ZoneId.systemDefault())) }
        Scheduler.report(c, s)
        val end = SystemClock.elapsedRealtime() + 75_000
        while (shown.none { it.id == Notifications.ID_REPORT }) {
            assertTrue("no report after 75 seconds", SystemClock.elapsedRealtime() < end)
            SystemClock.sleep(500)
        }
        assertEquals(s.reportMin, DayClock.minuteOfDay(System.currentTimeMillis(), ZoneId.systemDefault()))
    }

    @Test fun withoutPermissionNothingIsCountedOrInvented() = runBlocking {
        usage(false)
        repo.updateSettings { it.copy(reportOn = true, sessionsOn = true) }
        assertFalse(PhoneUsage.allowed(c))
        PhoneUsage.sendReport(c, System.currentTimeMillis())
        PhoneService.sync(c)
        SystemClock.sleep(500)
        assertEquals(0, repo.dao.allAppDays().size)
        assertTrue(PhoneService.running == null && shown.none { it.id == Notifications.ID_REPORT })
    }

    @Test fun switchingTheBubbleOffStopsTheService() = runBlocking {
        repo.updateSettings { it.copy(bubbleOn = true) }
        PhoneService.sync(c)
        waitFor("service running") { PhoneService.running != null && shown.any { it.id == Notifications.ID_PHONE } }
        assertEquals(Notification.VISIBILITY_SECRET, shown.first { it.id == Notifications.ID_PHONE }.notification.visibility)
        repo.updateSettings { it.copy(bubbleOn = false) }
        waitFor("service stopped") { PhoneService.running == null && shown.none { it.id == Notifications.ID_PHONE } }
    }

    @Test fun theQuestionNotificationHidesTheAppNameWhenLocked() {
        Notifications.askUseful(c, "a.b", "Secret Chat", 10)
        waitFor("question") { shown.any { it.id == Notifications.ID_ASK } }
        val n = shown.first { it.id == Notifications.ID_ASK }.notification
        assertEquals(listOf("Yes", "Close it", "Carry on"), n.actions.map { it.title.toString() })
        assertFalse("Secret Chat" in n.publicVersion.extras.getString(Notification.EXTRA_TEXT)!!)
        Notifications.manager(c).cancel(Notifications.ID_ASK)
    }
}
