package com.lifestyletracker.prompts

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.lifestyletracker.ai.NoteWork
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.Goal
import com.lifestyletracker.data.TaskItem
import com.lifestyletracker.data.TaskStatus
import com.lifestyletracker.insight.Insights
import com.lifestyletracker.logic.DayClock
import com.lifestyletracker.logic.Goals
import com.lifestyletracker.logic.HeartDelay
import com.lifestyletracker.phone.PhoneService
import com.lifestyletracker.ui.MainActivity
import java.time.Instant
import java.time.ZoneId

/** Sets the phone's alarms. Android forgets them after a restart, so [rescheduleAll] runs again then. */
object Scheduler {
    private const val MAX_SLOTS = 12

    private fun alarms(c: Context) = c.getSystemService(AlarmManager::class.java)

    private fun pending(c: Context, action: String, id: String, fill: Intent.() -> Unit = {}): PendingIntent =
        PendingIntent.getBroadcast(
            c, 0,
            Intent(c, AlarmReceiver::class.java).setAction(action).setData(Uri.parse("lifestyle://$action/$id")).apply(fill),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun setExact(c: Context, at: Long, p: PendingIntent) {
        val am = alarms(c)
        if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
    }

    suspend fun rescheduleAll(c: Context) {
        val repo = c.app.repo
        val s = repo.settings()
        checkIns(c, s)
        report(c, s)
        health(c, s)
        heartLook(c, s)
        insight(c, s)
        if (Insights.waiting(c) != null) NoteWork.week(c) // missed, for example because the phone was off
        PhoneService.sync(c)
        repo.dao.allTasks().filter { it.status == TaskStatus.STARTED && (it.expectedEndAt ?: 0) > System.currentTimeMillis() }
            .forEach { taskEnd(c, it) }
        Reminders.reschedule(c)
        repo.dao.allGoals().forEach { goal(c, it, s) }
        repo.dao.activeNap()?.takeIf { it.alarmAt > System.currentTimeMillis() }?.let { nap(c, it.id, it.alarmAt) }
    }

    fun checkIns(c: Context, s: AppSettings) {
        val now = System.currentTimeMillis()
        for (i in 0 until MAX_SLOTS) {
            val slot = s.slots.getOrNull(i)
            if (slot == null || !slot.enabled || !s.checkInsOn) {
                alarms(c).cancel(pending(c, AlarmReceiver.CHECK_IN, "$i"))
            } else {
                val at = DayClock.next(slot.minuteOfDay, now, ZoneId.systemDefault())
                setExact(c, at, pending(c, AlarmReceiver.CHECK_IN, "$i") {
                    putExtra(AlarmReceiver.AT, at).putExtra(AlarmReceiver.REVIEW, slot.review)
                })
            }
        }
    }

    /** Runs once a day: reads the latest health data and, if the goal is close, sends the reminder. */
    fun health(c: Context, s: AppSettings) {
        val now = System.currentTimeMillis()
        val at = DayClock.next(s.stepReminderMin, now, ZoneId.systemDefault())
        if (s.healthOn) setExact(c, at, pending(c, AlarmReceiver.HEALTH, "daily") { putExtra(AlarmReceiver.AT, at) })
        else alarms(c).cancel(pending(c, AlarmReceiver.HEALTH, "daily"))
    }

    fun delayedSteps(c: Context, at: Long, scheduledAt: Long) =
        setExact(c, at, pending(c, AlarmReceiver.HEALTH, "delayed") { putExtra(AlarmReceiver.AT, scheduledAt) })

    /** Only during the 24-hour delay check that the user starts. */
    fun heartLook(c: Context, s: AppSettings) {
        val at = System.currentTimeMillis() + HeartDelay.LOOK_EVERY
        if (s.heartOn && at <= s.heartLooksUntil) setExact(c, at, pending(c, AlarmReceiver.HEART_LOOK, "next"))
        else alarms(c).cancel(pending(c, AlarmReceiver.HEART_LOOK, "next"))
    }

    fun report(c: Context, s: AppSettings) {
        val now = System.currentTimeMillis()
        val at = DayClock.next(s.reportMin, now, ZoneId.systemDefault())
        if (s.reportOn) setExact(c, at, pending(c, AlarmReceiver.REPORT, "daily") { putExtra(AlarmReceiver.AT, at) })
        else alarms(c).cancel(pending(c, AlarmReceiver.REPORT, "daily"))
    }

    /** Every Sunday. The look back needs Saturday to be completely over. */
    fun insight(c: Context, s: AppSettings) {
        val now = java.time.ZonedDateTime.now(); var at = now.toLocalDate().with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.SUNDAY)).atTime(DayClock.time(s.insightMin)).atZone(now.zone)
        if (at <= now) at = at.plusWeeks(1)
        if (s.insightOn) setExact(c, at.toInstant().toEpochMilli(), pending(c, AlarmReceiver.INSIGHT, "weekly"))
        else alarms(c).cancel(pending(c, AlarmReceiver.INSIGHT, "weekly"))
    }

    fun insightAt(c: Context, at: Long) = setExact(c, at, pending(c, AlarmReceiver.INSIGHT, "delayed"))

    fun delayedCheckIn(c: Context, at: Long, scheduledAt: Long, review: Boolean) =
        setExact(c, at, pending(c, AlarmReceiver.CHECK_IN, "delayed") {
            putExtra(AlarmReceiver.AT, scheduledAt).putExtra(AlarmReceiver.REVIEW, review)
        })

    fun cancelDelayedCheckIn(c: Context) = alarms(c).cancel(pending(c, AlarmReceiver.CHECK_IN, "delayed"))

    fun taskEnd(c: Context, t: TaskItem, at: Long = t.expectedEndAt!!) =
        setExact(c, at, pending(c, AlarmReceiver.TASK, t.id) {
            putExtra(AlarmReceiver.ID, t.id).putExtra(AlarmReceiver.AT, t.expectedEndAt!!)
        })

    fun cancelTask(c: Context, id: String) = alarms(c).cancel(pending(c, AlarmReceiver.TASK, id))

    private fun reminderPending(c: Context, id: String) = pending(c, AlarmReceiver.REMINDER, id) { putExtra(AlarmReceiver.ID, id) }
    fun cancelReminder(c: Context, id: String) = alarms(c).cancel(reminderPending(c, id))
    fun reminder(c: Context, t: TaskItem) {
        val at = t.ringsAt()
        if (at == null) cancelReminder(c, t.id) else setExact(c, at, reminderPending(c, t.id))
    }

    private fun goalPending(c: Context, id: String) = pending(c, AlarmReceiver.GOAL, id) { putExtra(AlarmReceiver.ID, id) }
    fun cancelGoal(c: Context, id: String) = alarms(c).cancel(goalPending(c, id))
    /** The next time to ask about a goal. Whether it is still open is decided at that moment. */
    fun goal(c: Context, g: Goal, s: AppSettings) {
        if (!s.goalsOn || g.endedAt != null || g.askAt == null || Goals.auto(g.kind)) return cancelGoal(c, g.id)
        val zone = ZoneId.systemDefault()
        var at = DayClock.next(g.askAt, System.currentTimeMillis(), zone)
        if (g.weekly) while (Instant.ofEpochMilli(at).atZone(zone).dayOfWeek.value != g.askDay.coerceIn(1, 7)) at = DayClock.next(g.askAt, at, zone)
        setExact(c, at, goalPending(c, g.id))
    }

    private fun napPending(c: Context, id: String) =
        pending(c, AlarmReceiver.NAP, "current") { putExtra(AlarmReceiver.ID, id) }

    /** setAlarmClock is Android's strongest alarm: it wakes the phone even in battery saving. */
    fun nap(c: Context, id: String, at: Long) {
        val show = Notifications.screen(c, Intent(c, MainActivity::class.java), "main")
        alarms(c).setAlarmClock(AlarmManager.AlarmClockInfo(at, show), napPending(c, id))
    }

    /** One harmless notification a minute from now, so the user can see that background alarms work. */
    fun test(c: Context) = setExact(c, System.currentTimeMillis() + 60_000L, pending(c, AlarmReceiver.TEST, "test"))

    fun cancelNap(c: Context) = alarms(c).cancel(napPending(c, ""))
}
