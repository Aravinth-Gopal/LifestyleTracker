package com.lifestyletracker

import android.app.Notification
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lifestyletracker.data.AiStep
import com.lifestyletracker.data.Note
import com.lifestyletracker.data.EnergyNeed
import com.lifestyletracker.data.Repeat
import com.lifestyletracker.data.Suggestion
import com.lifestyletracker.data.SuggestionKind
import com.lifestyletracker.data.SuggestionState
import com.lifestyletracker.data.TaskItem
import com.lifestyletracker.data.TaskStatus
import com.lifestyletracker.prompts.Notifications
import com.lifestyletracker.prompts.Reminders
import com.lifestyletracker.prompts.Scheduler
import com.lifestyletracker.prompts.TaskActions
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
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
class ReminderTest {
    private val c: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo = c.app.repo
    private val hour = 3_600_000L

    @Before fun clean() = runBlocking {
        assertTrue(c.packageName.endsWith(".dev"))
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(c.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        repo.dao.allTasks().forEach { TaskActions.delete(c, it) }
        repo.deleteEverything()
    }
    @After fun after() = runBlocking { repo.dao.allTasks().forEach { TaskActions.delete(c, it) } }

    private fun task(title: String, at: Long, repeat: Repeat = Repeat.NONE) = TaskItem(title = title, durationMin = 30, energyNeeded = EnergyNeed.LOW, createdAt = 1, remindAt = at, repeat = repeat)

    private fun shown(id: String): Notification? {
        repeat(20) { Notifications.manager(c).activeNotifications.firstOrNull { it.tag == id && it.id == Notifications.ID_REMINDER }?.let { return it.notification }; Thread.sleep(100) }
        return null
    }

    @Test fun anAlarmBringsTheReminderByItself() = runBlocking {
        val r = task("Call Ravi", System.currentTimeMillis() + 4000)
        Reminders.save(c, r)
        assertNull(Notifications.manager(c).activeNotifications.firstOrNull { it.tag == r.id })
        Thread.sleep(5500)
        val n = shown(r.id); assertNotNull(n)
        assertEquals("Call Ravi", n!!.extras.getString(Notification.EXTRA_TITLE)); assertEquals(2, n.actions.size)
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        assertFalse("the lock screen shows no title", n.publicVersion.extras.toString().contains("Ravi") || n.publicVersion.extras.getString(Notification.EXTRA_TEXT)!!.contains("Ravi"))
        repo.dao.task(r.id)!!.let { assertNull(it.ringsAt()); assertEquals("still to do", TaskStatus.OPEN, it.status) }
        assertFalse("not twice", Reminders.fire(c, r.id))
    }

    @Test fun repeatingAndSnoozing() = runBlocking {
        val now = System.currentTimeMillis()
        val r = task("Tablet", now - 1000, Repeat.DAILY)
        repo.dao.save(r); assertTrue(Reminders.fire(c, r.id))
        val next = repo.dao.task(r.id)!!
        assertTrue(next.remindAt!! - r.remindAt!! in 23 * hour..25 * hour)
        assertEquals(10, Reminders.snooze(c, r.id))
        val later = repo.dao.task(r.id)!!.snoozedUntil!!
        assertTrue(later - System.currentTimeMillis() in 590_000L..600_000L)
        assertFalse("not before its time", Reminders.fire(c, r.id))
        assertTrue(Reminders.fire(c, r.id, later + 1)); val after = repo.dao.task(r.id)!!
        assertNull(after.snoozedUntil); assertEquals("the daily time stays", next.remindAt, after.remindAt); assertEquals(next.remindAt, after.ringsAt())
        Reminders.snooze(c, r.id); TaskActions.done(c, r.id)
        val open = repo.dao.task(r.id)!!; assertNull(open.snoozedUntil); assertEquals(TaskStatus.OPEN, open.status); assertEquals(next.remindAt, open.remindAt)
        val copy = repo.dao.allTasks().single { it.status == TaskStatus.DONE }; assertEquals("Tablet", copy.title); assertNotNull(copy.completedAt); assertNull(copy.ringsAt())
        TaskActions.backToList(c, copy.id); assertEquals("undo leaves only the repeating one", listOf(r.id), repo.dao.allTasks().map { it.id })
    }

    @Test fun mondayToFridaySkipsTheWeekend() = runBlocking {
        val zone = java.time.ZoneId.systemDefault()
        var day = java.time.LocalDate.now().plusDays(1); while (day.dayOfWeek != java.time.DayOfWeek.SATURDAY) day = day.plusDays(1)
        val saturday = day.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val r = task("Stand-up", saturday, Repeat.WEEKDAYS); Reminders.save(c, r)
        val saved = repo.dao.task(r.id)!!.remindAt!!
        assertEquals("starts on Monday", day.plusDays(2).atTime(9, 0).atZone(zone).toInstant().toEpochMilli(), saved)
        val friday = day.minusDays(1).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        repo.dao.save(r.copy(remindAt = friday)); assertTrue(Reminders.fire(c, r.id, friday + 1000)); assertEquals("Friday is followed by Monday", saved, repo.dao.task(r.id)!!.remindAt)
        val e = com.lifestyletracker.phone.OtherApps.event("x", saturday, 60, Repeat.WEEKDAYS); assertEquals(saved, e.getLongExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0))
    }

    @Test fun aMissedReminderComesLateInsteadOfNever() = runBlocking {
        val r = task("Pay the bill", System.currentTimeMillis() - 3 * hour)
        repo.dao.save(r)
        Scheduler.rescheduleAll(c) // what happens after a restart
        val n = shown(r.id); assertNotNull(n); assertTrue(n!!.extras.getString(Notification.EXTRA_TEXT)!!.startsWith("This was for"))
        Notifications.manager(c).cancelAll(); Scheduler.rescheduleAll(c); Thread.sleep(500)
        assertNull(Notifications.manager(c).activeNotifications.firstOrNull { it.tag == r.id })
    }

    @Test fun switchedOffMeansSilent() = runBlocking {
        repo.updateSettings { it.copy(remindersOn = false) }
        val r = task("x", System.currentTimeMillis() - 1000); repo.dao.save(r)
        assertFalse(Reminders.fire(c, r.id)); Thread.sleep(300)
        assertNull(Notifications.manager(c).activeNotifications.firstOrNull { it.tag == r.id })
    }

    @Test fun suggestionsAndRemindersAreInTheBackup() = runBlocking {
        repo.dao.save(Note(id = "n", text = "a", createdAt = 1, updatedAt = 1))
        repo.dao.save(Suggestion(noteId = "n", kind = SuggestionKind.TASK, title = "Buy milk", createdAt = 1)); repo.dao.save(Suggestion(noteId = "n", kind = SuggestionKind.TASK, title = "Old", state = SuggestionState.ADDED, createdAt = 1))
        Reminders.save(c, task("r", System.currentTimeMillis() + hour))
        assertEquals(listOf("Buy milk"), repo.dao.openSuggestions().first().map { it.title })
        val b = repo.snapshot(); repo.deleteEverything(); repo.restore(b)
        assertEquals(2, repo.dao.allSuggestions().size); repo.dao.allTasks().single().let { assertEquals("r", it.title); assertNotNull(it.ringsAt()) }
        repo.dao.deleteOpenSuggestions("n"); assertEquals(listOf("Old"), repo.dao.allSuggestions().map { it.title })
        assertEquals(AiStep.NONE, repo.dao.note("n")!!.look)
    }

    @Test fun doneBeforeItsTimeMeansNoReminderToday() = runBlocking {
        val at = System.currentTimeMillis() + 60_000
        val once = task("Once", at); val daily = task("Every day", at, Repeat.DAILY); Reminders.save(c, once); Reminders.save(c, daily)
        TaskActions.done(c, once.id); TaskActions.done(c, daily.id)
        assertNull(repo.dao.task(once.id)!!.ringsAt()); assertFalse(Reminders.fire(c, once.id, at + 1))
        if (java.time.LocalTime.now() < java.time.LocalTime.of(23, 58)) assertTrue("tomorrow", repo.dao.task(daily.id)!!.ringsAt()!! - at in 23 * hour..25 * hour)
        assertEquals("a double tap counts once", null, TaskActions.done(c, once.id))
        assertEquals(2, repo.dao.allTasks().count { it.status == TaskStatus.DONE })
    }

    @Test fun feelingsAndScreenHoursAreInTheBackup() = runBlocking {
        repo.dao.save(com.lifestyletracker.data.Feeling(id = "f", at = 5, name = "Tired", then = "Nap")); repo.dao.save(com.lifestyletracker.data.PhoneDay("2026-12-28", "5,6"))
        val b = com.lifestyletracker.data.Backup.fromJson(repo.snapshot().toJson()); repo.deleteEverything(); assertEquals(0, repo.dao.allFeelings().size); repeat(2) { repo.restore(b) }
        assertEquals("Nap", repo.dao.allFeelings().single().then); assertEquals(listOf(5L, 6L), repo.dao.phoneDaysBefore("2026-12-29").first().single().list())
    }
}
