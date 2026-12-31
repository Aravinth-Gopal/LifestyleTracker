package com.lifestyletracker.prompts

import android.content.Context
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.Goal
import com.lifestyletracker.data.GoalEntry
import com.lifestyletracker.data.GoalKind
import com.lifestyletracker.data.IntakeType
import com.lifestyletracker.logic.DayClock
import com.lifestyletracker.logic.GoalWeek
import com.lifestyletracker.logic.Goals
import java.time.LocalDate
import java.time.ZoneId

/** A goal with what is known about it now. [today] is the value of today, or null. */
data class GoalView(val goal: Goal, val week: GoalWeek, val today: Int?, val asks: Boolean, val values: Map<LocalDate, Int>)

/** Brings goals together with the user's answers and with what the app counts itself. */
object GoalBook {
    private val zone: ZoneId get() = ZoneId.systemDefault()
    fun today(s: AppSettings, now: Long = System.currentTimeMillis()): LocalDate = DayClock.dayOf(now, s.dayStartMin, zone)

    suspend fun views(c: Context, now: Long = System.currentTimeMillis()): List<GoalView> {
        val dao = c.app.repo.dao; val s = c.app.repo.settings(); val day = today(s, now)
        return dao.allGoals().filter { it.endedAt == null }.map { view(c, it, s, day) }
    }

    suspend fun view(c: Context, g: Goal, s: AppSettings, day: LocalDate): GoalView {
        val v = values(c, g, s, Goals.weekStart(day).minusWeeks(4), day)
        return GoalView(g, Goals.week(g, v, day, DayClock.dayOf(g.createdAt, s.dayStartMin, zone)), v[day], Goals.asks(g, v, day), v)
    }

    private suspend fun values(c: Context, g: Goal, s: AppSettings, from: LocalDate, to: LocalDate): Map<LocalDate, Int> {
        val dao = c.app.repo.dao
        return when (g.kind) {
            GoalKind.YES_NO, GoalKind.NUMBER -> dao.goalEntries(g.id, from.toString()).associate { LocalDate.parse(it.day) to it.value }
            GoalKind.STEPS -> dao.healthDaysIn(from.toString(), to.toString()).mapNotNull { h -> h.steps?.let { LocalDate.parse(h.day) to it } }.toMap()
            GoalKind.SLEEP -> dao.healthDaysIn(from.toString(), to.toString()).mapNotNull { h -> h.sleepMin?.let { LocalDate.parse(h.day) to it } }.toMap()
            GoalKind.SCREEN -> dao.appDaySums(from.toString(), to.toString()).associate { LocalDate.parse(it.day) to (it.ms / 60_000).toInt() }
            GoalKind.WATER -> dao.intakesIn(DayClock.startOf(from, s.dayStartMin, zone), DayClock.startOf(to.plusDays(1), s.dayStartMin, zone)).filter { it.type == IntakeType.WATER }
                .groupBy { DayClock.dayOf(it.at, s.dayStartMin, zone) }.mapValues { it.value.size }
        }
    }

    suspend fun save(c: Context, g: Goal) { c.app.repo.dao.save(g); Scheduler.goal(c, g, c.app.repo.settings()) }

    suspend fun answer(c: Context, id: String, value: Int, day: LocalDate? = null) {
        val dao = c.app.repo.dao
        if (dao.goal(id) == null) return
        dao.save(GoalEntry(id, (day ?: today(c.app.repo.settings())).toString(), value, System.currentTimeMillis()))
        Notifications.manager(c).cancel(id, Notifications.ID_GOAL)
    }

    /** Stops asking. The goal and its history stay in the backup and in the diary. */
    suspend fun end(c: Context, g: Goal) { save(c, g.copy(endedAt = System.currentTimeMillis())); Notifications.manager(c).cancel(g.id, Notifications.ID_GOAL) }
    suspend fun delete(c: Context, g: Goal) { end(c, g); c.app.repo.dao.deleteEntries(g.id); c.app.repo.dao.delete(g) }

    /** The user chose this time, so it is sent like a reminder. A pause is still respected. */
    suspend fun ask(c: Context, id: String, now: Long = System.currentTimeMillis()) {
        val s = c.app.repo.settings(); val g = c.app.repo.dao.goal(id) ?: return
        Scheduler.goal(c, g, s)
        if (s.goalsOn && s.pausedUntil <= now && view(c, g, s, today(s, now)).asks) Notifications.goal(c, g)
    }
}
