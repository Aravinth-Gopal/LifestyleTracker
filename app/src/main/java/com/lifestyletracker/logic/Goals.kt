package com.lifestyletracker.logic

import com.lifestyletracker.data.Goal
import com.lifestyletracker.data.GoalKind
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** One day of a goal. OPEN means it can still happen, or nobody answered. An unanswered day is never called a failure. */
enum class GoalDay { MET, NOT, OPEN, REST }

/** How a goal is going. [done] of [wanted] in this week, the seven days from Sunday, and the four weeks before. */
data class GoalWeek(val done: Int, val wanted: Int, val days: List<GoalDay>, val before: List<Boolean?>) { val reached get() = done >= wanted }

/** What a new goal can start from. */
data class GoalIdea(val label: String, val goal: Goal)

object Goals {
    fun weekStart(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))

    /** The app counts these itself, so it never asks. */
    fun auto(k: GoalKind) = k !in setOf(GoalKind.YES_NO, GoalKind.NUMBER)

    fun met(g: Goal, value: Int?): Boolean? = when {
        value == null -> null
        g.kind == GoalKind.YES_NO -> value > 0
        g.kind == GoalKind.SCREEN -> value <= g.target
        else -> value >= g.target
    }

    /** Chosen weekdays as bits, Monday first. None means any day. */
    fun onDay(g: Goal, day: LocalDate) = g.days == 0 || g.days and (1 shl (day.dayOfWeek.value - 1)) != 0
    fun wanted(g: Goal) = if (g.weekly) 1 else if (g.days != 0) Integer.bitCount(g.days and 127) else g.perWeek.coerceIn(1, 7)

    private fun state(g: Goal, day: LocalDate, value: Int?, today: LocalDate): GoalDay = when (met(g, value)) {
        // Screen time only counts once the day is over, because it can still grow.
        true -> if (g.kind == GoalKind.SCREEN && day >= today) GoalDay.OPEN else GoalDay.MET
        false -> if (auto(g.kind) && g.kind != GoalKind.SCREEN && day >= today) GoalDay.OPEN else GoalDay.NOT
        null -> if (g.weekly || onDay(g, day)) GoalDay.OPEN else GoalDay.REST
    }

    private fun done(g: Goal, start: LocalDate, values: Map<LocalDate, Int>, today: LocalDate) = (0L..6L).count { n ->
        val d = start.plusDays(n); d <= today && (g.weekly || g.days == 0 || onDay(g, d)) && state(g, d, values[d], today) == GoalDay.MET }

    fun week(g: Goal, values: Map<LocalDate, Int>, today: LocalDate, since: LocalDate): GoalWeek {
        val start = weekStart(today)
        return GoalWeek(if (g.weekly) minOf(1, done(g, start, values, today)) else done(g, start, values, today), wanted(g), (0L..6L).map { start.plusDays(it).let { d -> state(g, d, values[d], today) } },
            // Only complete weeks, and none from before the goal existed.
            (4L downTo 1L).map { n -> start.minusWeeks(n).let { s -> if (s < since) null else done(g, s, values, today) >= wanted(g) } })
    }

    /** Whether to ask on this day: it is planned, not answered yet, and the week isn't reached already. */
    fun asks(g: Goal, values: Map<LocalDate, Int>, day: LocalDate): Boolean {
        if (g.endedAt != null || auto(g.kind)) return false
        if (g.weekly) return (0L..6L).none { values.containsKey(weekStart(day).plusDays(it)) }
        return onDay(g, day) && !values.containsKey(day) && (g.days != 0 || done(g, weekStart(day), values, day) < wanted(g))
    }

    fun how(g: Goal): String {
        val what = when (g.kind) { GoalKind.YES_NO -> ""; GoalKind.NUMBER -> "${g.target} ${g.unit}".trim(); GoalKind.STEPS -> "%,d steps".format(java.util.Locale.ENGLISH, g.target)
            GoalKind.SLEEP -> "at least ${time(g.target)} of sleep"; GoalKind.SCREEN -> "at most ${time(g.target)} on the phone"; GoalKind.WATER -> "${g.target} glasses of water" }
        val often = if (g.weekly) "once a week" else if (g.days != 0) names(g.days) else if (g.perWeek >= 7) "every day" else if (g.perWeek == 1) "once a week" else "${g.perWeek} days a week"
        return listOf(what, often).filter { it.isNotEmpty() }.joinToString(", ").replaceFirstChar(Char::uppercase)
    }
    private val short = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    fun names(days: Int) = short.filterIndexed { i, _ -> days and (1 shl i) != 0 }.joinToString()
    fun time(min: Int) = if (min < 60) "$min min" else if (min % 60 == 0) "${min / 60} h" else "${min / 60} h ${min % 60} min"
    fun value(g: Goal, v: Int) = when (g.kind) { GoalKind.YES_NO -> if (v > 0) "Yes" else "Not today"; GoalKind.NUMBER -> "$v ${g.unit}".trim(); GoalKind.STEPS -> "%,d steps".format(java.util.Locale.ENGLISH, v); GoalKind.WATER -> "$v of ${g.target} glasses"; else -> time(v) }

    /** Honest, and never a scolding. */
    fun word(g: Goal, w: GoalWeek, today: LocalDate): String {
        val left = w.wanted - w.done; val days = 7 - (today.toEpochDay() - weekStart(today).toEpochDay()).toInt()
        return when {
            w.reached -> "Done for this week. Nicely kept."
            g.weekly -> "Once this week. There's still time."
            left <= days -> if (w.done == 0) "$left to go this week. One is a start." else "${w.done} of ${w.wanted} this week, $left to go."
            else -> "${w.done} of ${w.wanted} this week. Each one still counts, and Sunday is a new week."
        }
    }

    fun ideas(now: Long, stepGoal: Int): List<GoalIdea> {
        fun g(title: String, kind: GoalKind, target: Int = 1, unit: String = "", per: Int = 7, weekly: Boolean = false) = GoalIdea(title, Goal(title = title, kind = kind, target = target, unit = unit, perWeek = per, weekly = weekly, createdAt = now, askAt = if (auto(kind)) null else 20 * 60))
        return listOf(g("Exercise", GoalKind.YES_NO, per = 3), g("Read", GoalKind.NUMBER, 10, "pages"), g("Walk more", GoalKind.STEPS, stepGoal), g("Sleep enough", GoalKind.SLEEP, 7 * 60), g("Less screen time", GoalKind.SCREEN, 3 * 60),
            g("Drink water", GoalKind.WATER, 6), g("Learn something", GoalKind.NUMBER, 30, "min", 5), g("Meditate", GoalKind.NUMBER, 10, "min"), g("Save money", GoalKind.YES_NO, weekly = true), g("Call family", GoalKind.YES_NO, weekly = true))
    }
}
