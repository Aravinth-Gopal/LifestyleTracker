package com.lifestyletracker.prompts

import android.content.Context
import com.lifestyletracker.app
import com.lifestyletracker.data.Repeat
import com.lifestyletracker.data.TaskItem
import com.lifestyletracker.data.TaskStatus
import com.lifestyletracker.data.newId
import com.lifestyletracker.logic.When
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId

/** Tasks with a time. Their reminders don't count towards the limits on questions, and quiet hours don't stop them. */
object Reminders {
    /** Marks the entry that a finished repeating task leaves behind. */
    private const val COPY = "done-"
    private val one = Mutex()
    private val zone: ZoneId get() = ZoneId.systemDefault()

    /** Saves any task and sets or removes its alarm. */
    suspend fun save(c: Context, new: TaskItem) = one.withLock { keep(c, new) }

    private suspend fun keep(c: Context, new: TaskItem) {
        val at = new.remindAt
        val t = if (at != null && new.repeat == Repeat.WEEKDAYS) new.copy(remindAt = When.workday(at, zone)) else new
        c.app.repo.dao.save(t); Scheduler.reminder(c, t)
    }

    /** Sends the reminder if it is due, and plans the next one. Safe to call twice. */
    suspend fun fire(c: Context, id: String, now: Long = System.currentTimeMillis()): Boolean = one.withLock {
        val t = c.app.repo.dao.task(id)?.takeIf { it.status != TaskStatus.DONE } ?: return@withLock false
        val at = t.remindAt?.takeIf { (t.remindedAt ?: Long.MIN_VALUE) < it && it <= now }; val again = t.snoozedUntil?.takeIf { it <= now }
        if (at == null && again == null) { Scheduler.reminder(c, t); return@withLock false }
        val s = c.app.repo.settings()
        if (s.remindersOn) Notifications.reminder(c, t, at ?: again!!, now, s.reminderSnoozeMin)
        val next = at?.let { When.next(it, t.repeat, now, zone) }
        val after = t.copy(remindAt = next ?: t.remindAt, remindedAt = if (at != null) now else t.remindedAt, snoozedUntil = null)
        c.app.repo.dao.save(after)
        Scheduler.reminder(c, after)
        s.remindersOn
    }

    /** Done for good, or for a repeating task: done this time, and back on the list for the next. */
    suspend fun done(c: Context, id: String, now: Long = System.currentTimeMillis()): TaskItem? = one.withLock {
        val dao = c.app.repo.dao
        val t = dao.task(id)?.takeIf { it.status != TaskStatus.DONE } ?: return@withLock null
        val at = t.remindAt
        if (at == null || t.repeat == Repeat.NONE) return@withLock t.copy(status = TaskStatus.DONE, completedAt = now, snoozedUntil = null).also { keep(c, it) }
        dao.save(t.copy(id = COPY + newId(), status = TaskStatus.DONE, completedAt = now, remindAt = null, repeat = Repeat.NONE, remindedAt = null, snoozedUntil = null))
        // Done before today's reminder: that one isn't needed any more.
        val early = at > now && Instant.ofEpochMilli(at).atZone(zone).toLocalDate() == Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val open = t.copy(status = TaskStatus.OPEN, startedAt = null, expectedEndAt = null, snoozedUntil = null, remindAt = if (early) When.next(at, t.repeat, at, zone) ?: at else at)
        open.also { keep(c, it) }
    }

    /** Takes back "done". */
    suspend fun undo(c: Context, id: String) = one.withLock {
        val dao = c.app.repo.dao
        dao.task(id)?.let { if (it.id.startsWith(COPY)) dao.delete(it) else keep(c, it.copy(status = TaskStatus.OPEN, startedAt = null, expectedEndAt = null, completedAt = null)) }
    }

    suspend fun snooze(c: Context, id: String): Int = one.withLock {
        val min = c.app.repo.settings().reminderSnoozeMin
        Notifications.manager(c).cancel(id, Notifications.ID_REMINDER)
        c.app.repo.dao.task(id)?.let { keep(c, it.copy(snoozedUntil = System.currentTimeMillis() + min * 60_000L)) }
        min
    }

    /** Sets all alarms again. Reminders that came due while the phone was off are sent late rather than never. */
    suspend fun reschedule(c: Context) {
        val now = System.currentTimeMillis()
        c.app.repo.dao.allTasks().forEach { t -> t.ringsAt()?.let { if (it <= now) fire(c, t.id, now) else Scheduler.reminder(c, t) } }
    }
}
