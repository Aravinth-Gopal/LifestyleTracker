package com.lifestyletracker.prompts

import android.content.Context
import com.lifestyletracker.app
import com.lifestyletracker.data.PromptKind
import com.lifestyletracker.data.PromptLog
import com.lifestyletracker.data.TaskItem
import com.lifestyletracker.data.TaskStatus
import com.lifestyletracker.logic.DayClock
import com.lifestyletracker.logic.Decision
import com.lifestyletracker.logic.HealthRules
import com.lifestyletracker.logic.PromptPolicy
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.ZoneId

/** The only place that sends prompts, so the interruption limits always apply. */
object PromptEngine {
    private val oneAtATime = Mutex()
    private const val DAY = 24 * 3_600_000L

    suspend fun checkIn(c: Context, scheduledAt: Long, review: Boolean) = oneAtATime.withLock {
        val repo = c.app.repo
        val s = repo.settings()
        val now = System.currentTimeMillis()
        // Without permission nobody would see it, so it must not count as "sent and ignored".
        if (!Notifications.allowed(c)) return@withLock
        val recent = repo.dao.promptsSince(now - 2 * DAY)
        if (recent.any { it.kind == PromptKind.CHECK_IN && it.scheduledAt == scheduledAt }) return@withLock
        when (val d = PromptPolicy.decide(PromptKind.CHECK_IN, scheduledAt, now, s, recent, repo.dao.activeNap()?.alarmAt, ZoneId.systemDefault())) {
            is Decision.Send -> {
                val wait = s.promptWaitMin * 60_000L
                val log = PromptLog(kind = PromptKind.CHECK_IN, scheduledAt = scheduledAt, sentAt = now, expiresAt = now + wait)
                repo.dao.save(log)
                Notifications.checkIn(c, log.id, review, wait, (now / 3_600_000L).toInt())
            }
            is Decision.Wait -> Scheduler.delayedCheckIn(c, d.until, scheduledAt, review)
            is Decision.Skip -> Unit
        }
    }

    suspend fun taskEnd(c: Context, taskId: String, scheduledAt: Long) = oneAtATime.withLock {
        val repo = c.app.repo
        val task = repo.dao.task(taskId) ?: return@withLock
        if (task.status != TaskStatus.STARTED || task.expectedEndAt != scheduledAt || !Notifications.allowed(c)) return@withLock
        val s = repo.settings()
        val now = System.currentTimeMillis()
        val recent = repo.dao.promptsSince(now - 2 * DAY)
        if (recent.any { it.refId == taskId && it.scheduledAt == scheduledAt }) return@withLock
        when (val d = PromptPolicy.decide(PromptKind.TASK_DONE, scheduledAt, now, s, recent, repo.dao.activeNap()?.alarmAt, ZoneId.systemDefault())) {
            is Decision.Send -> {
                val wait = s.promptWaitMin * 60_000L
                repo.dao.save(PromptLog(kind = PromptKind.TASK_DONE, refId = taskId, scheduledAt = scheduledAt, sentAt = now, expiresAt = now + wait))
                Notifications.taskDone(c, task, wait)
            }
            is Decision.Wait -> Scheduler.taskEnd(c, task, d.until)
            is Decision.Skip -> Unit
        }
    }

    /** The evening step reminder. It says nothing when there is no step count for today. */
    suspend fun steps(c: Context, scheduledAt: Long) = oneAtATime.withLock {
        val repo = c.app.repo
        val s = repo.settings()
        val now = System.currentTimeMillis()
        val today = repo.dao.healthDayNow(LocalDate.now().toString()) ?: return@withLock
        val steps = today.steps ?: return@withLock
        if (!Notifications.allowed(c) || !HealthRules.closeToGoal(steps, s.stepGoal, s.stepReminderPercent)) return@withLock
        val recent = repo.dao.promptsSince(now - 2 * DAY)
        val dayStart = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (recent.any { it.kind == PromptKind.STEPS && it.sentAt >= dayStart }) return@withLock
        when (val d = PromptPolicy.decide(PromptKind.STEPS, scheduledAt, now, s, recent, repo.dao.activeNap()?.alarmAt, ZoneId.systemDefault())) {
            is Decision.Send -> {
                // A reminder needs no answer, so it can never count as ignored.
                repo.dao.save(PromptLog(kind = PromptKind.STEPS, scheduledAt = scheduledAt, sentAt = now, expiresAt = Long.MAX_VALUE))
                Notifications.steps(c, steps, s.stepGoal, today.stepsUpdatedAt, HealthRules.isLate(today.stepsUpdatedAt, now, s.healthLateHours))
            }
            is Decision.Wait -> Scheduler.delayedSteps(c, d.until, scheduledAt)
            is Decision.Skip -> Unit
        }
    }

    /** After a restart: send a check-in that was due while the phone was off, if it's still recent. */
    suspend fun catchUp(c: Context) {
        val s = c.app.repo.settings()
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        s.slots.filter { it.enabled }
            .map { DayClock.previous(it.minuteOfDay, now, zone) to it.review }
            .filter { now - it.first < 60 * 60_000L }
            .maxByOrNull { it.first }?.let { (at, review) -> checkIn(c, at, review) }
    }
}

/** Everything that can happen to a saved task, shared by the screens and the notification buttons. */
object TaskActions {
    suspend fun start(c: Context, t: TaskItem) {
        val now = System.currentTimeMillis()
        val started = t.copy(status = TaskStatus.STARTED, startedAt = now, expectedEndAt = now + t.durationMin * 60_000L, hiddenUntil = null)
        c.app.repo.dao.save(started)
        Scheduler.taskEnd(c, started)
    }

    suspend fun done(c: Context, id: String): TaskItem? { clear(c, id); return Reminders.done(c, id) }

    /** Adds half of the original time, and at least 10 minutes. */
    suspend fun moreTime(c: Context, id: String) {
        change(c, id) { it.copy(expectedEndAt = System.currentTimeMillis() + maxOf(10, it.durationMin / 2) * 60_000L) }
            ?.let { Scheduler.taskEnd(c, it) }
    }

    suspend fun backToList(c: Context, id: String) { clear(c, id); Reminders.undo(c, id) }

    suspend fun later(c: Context, t: TaskItem) {
        val hours = c.app.repo.settings().laterHours
        c.app.repo.dao.save(t.copy(hiddenUntil = System.currentTimeMillis() + hours * 3_600_000L))
    }

    suspend fun notToday(c: Context, t: TaskItem) {
        val end = DayClock.rangeOf(System.currentTimeMillis(), c.app.repo.settings().dayStartMin, ZoneId.systemDefault()).second
        c.app.repo.dao.save(t.copy(hiddenUntil = end))
    }

    suspend fun delete(c: Context, t: TaskItem) {
        clear(c, t.id); Scheduler.cancelReminder(c, t.id)
        c.app.repo.dao.delete(t)
    }

    private suspend fun clear(c: Context, id: String) {
        Scheduler.cancelTask(c, id)
        Notifications.manager(c).cancel(id, Notifications.ID_REMINDER)
        Notifications.cancelTask(c, id)
        c.app.repo.dao.markTaskPromptsAnswered(id)
    }

    private suspend fun change(c: Context, id: String, f: (TaskItem) -> TaskItem): TaskItem? {
        clear(c, id)
        return c.app.repo.dao.task(id)?.let(f)?.also { c.app.repo.dao.save(it) }
    }
}
