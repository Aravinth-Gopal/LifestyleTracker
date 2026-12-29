package com.lifestyletracker.logic

import com.lifestyletracker.data.HealthDay
import com.lifestyletracker.data.Nap
import java.time.Instant
import java.time.ZoneId

enum class SleepKind { AWAKE, LIGHT, DEEP, REM, ASLEEP }
data class SleepPart(val from: Long, val to: Long, val kind: SleepKind)
data class SleepSession(val from: Long, val to: Long, val source: String, val updatedAt: Long, val parts: List<SleepPart> = emptyList(), val id: String = "")

data class StepPart(val from: Long, val to: Long, val count: Long)

data class Night(
    val from: Long, val to: Long, val asleepMin: Int, val deepMin: Int?, val remMin: Int?, val lightMin: Int?, val updatedAt: Long,
    /** Null when the watch gave no sleep stages, because then nobody knows. */
    val awakeMin: Int?, val wakeUps: Int?, val sessions: List<SleepSession>,
)

data class NapSeen(val id: String, val from: Long, val to: Long, val asleepMin: Int)

object HealthRules {
    const val SAMSUNG = "com.sec.android.app.shealth"
    private const val MIN = 60_000L
    private const val SAME_NIGHT = 2 * 60 * MIN

    /**
     * Samsung Health has already combined the phone and the watch. When it's there, use it alone, so that
     * the phone's own step counter can't add the same walk again. Null means "everything, combined by Health Connect".
     */
    fun onlySource(sources: Set<String>): String? = SAMSUNG.takeIf { it in sources }

    /**
     * Adds up step records of one app between [from] and [to]. Time that two records share counts once,
     * and a record that crosses midnight counts only for its part of the day.
     */
    fun steps(records: List<StepPart>, from: Long, to: Long): Int {
        var total = 0.0; var done = from
        records.filter { it.to > it.from }.sortedBy { it.from }.forEach { r ->
            val a = maxOf(r.from, done); val b = minOf(r.to, to)
            if (b > a) { total += r.count * ((b - a).toDouble() / (r.to - r.from)); done = b }
        }
        return Math.round(total).toInt()
    }

    private const val NAP_MAX = 3 * 60 * MIN
    private const val NAP_MIN = 5 * MIN

    /** One app only: Samsung Health if it is there, otherwise the one with the most sleep. */
    private fun oneApp(all: List<SleepSession>): List<SleepSession> {
        val bySource = all.filter { it.to > it.from }.groupBy { it.source }
        return (bySource[SAMSUNG] ?: bySource.values.maxByOrNull { l -> l.sumOf { it.to - it.from } }).orEmpty().sortedBy { it.from }
    }

    /** Under 3 hours and started between 9 am and 9 pm. */
    private fun looksLikeNap(s: SleepSession, zone: ZoneId) = s.to - s.from < NAP_MAX && Instant.ofEpochMilli(s.from).atZone(zone).hour in 9..20

    /** The main sleep of a night, joined with parts close to it: up to two hours away, or one hour for a daytime doze. */
    fun night(all: List<SleepSession>, zone: ZoneId): Night? {
        val list = oneApp(all)
        val main = list.filter { !looksLikeNap(it, zone) }.maxByOrNull { it.to - it.from } ?: return null
        var from = main.from; var to = main.to
        val used = mutableSetOf(main)
        while (true) {
            val next = list.firstOrNull {
                val near = if (looksLikeNap(it, zone)) SAME_NIGHT / 2 else SAME_NIGHT
                it !in used && it.from < to + near && it.to > from - near
            } ?: break
            used += next; from = minOf(from, next.from); to = maxOf(to, next.to)
        }
        val parts = used.flatMap { it.parts }
        fun minutes(kind: SleepKind) = length(parts.filter { it.kind == kind }.map { it.from to it.to }).takeIf { it > 0 }?.let { (it / MIN).toInt() }
        val awake = parts.filter { it.kind == SleepKind.AWAKE }
        return Night(from, to, asleep(used), minutes(SleepKind.DEEP), minutes(SleepKind.REM), minutes(SleepKind.LIGHT), used.maxOf { it.updatedAt },
            if (parts.isEmpty()) null else minutes(SleepKind.AWAKE) ?: 0, if (parts.isEmpty()) null else awake.count { it.to - it.from >= 5 * MIN }, used.sortedBy { it.from })
    }

    private fun asleep(sessions: Collection<SleepSession>): Int {
        val awake = length(sessions.flatMap { it.parts }.filter { it.kind == SleepKind.AWAKE }.map { it.from to it.to })
        return ((length(sessions.map { it.from to it.to }) - awake) / MIN).toInt().coerceAtLeast(0)
    }

    /** True when [at] lies in the night and not in a part marked awake. */
    fun asleepAt(n: Night, at: Long) = n.sessions.any { s -> at in s.from..s.to && s.parts.none { it.kind == SleepKind.AWAKE && at >= it.from && at < it.to } }

    /** Every other sleep of at least 5 minutes. [inNights] holds the ids that already belong to a night. */
    fun naps(all: List<SleepSession>, inNights: Set<String>): List<NapSeen> =
        oneApp(all).filter { it.id !in inNights && it.to - it.from >= NAP_MIN }.map { NapSeen(it.id, it.from, it.to, asleep(listOf(it))) }

    /** True when the nap was also started with the app, so that it isn't listed twice. */
    fun sameNap(from: Long, to: Long, app: List<Nap>) =
        app.any { it.endedAt != null && it.startedAt - 15 * MIN < to && it.endedAt + 15 * MIN > from }

    /** Total length of the ranges, counting overlaps once. */
    private fun length(ranges: List<Pair<Long, Long>>): Long {
        var total = 0L; var end = Long.MIN_VALUE
        ranges.sortedBy { it.first }.forEach { (a, b) -> if (b > end) { total += b - maxOf(a, end); end = b } }
        return total
    }

    /** Fills gaps in the new reading from what was saved before, so a failed or partial read never erases a number. */
    fun merge(old: HealthDay?, new: HealthDay): HealthDay {
        if (old == null) return new
        val s = if (new.steps == null) old else new
        val n = if (new.sleepMin == null) old else new
        val h = if (new.heartMin == null) old else new
        return HealthDay(new.day, s.steps, s.stepGoal, s.stepsSource, s.stepsUpdatedAt, n.sleepMin, n.sleepFrom, n.sleepTo, n.deepMin, n.remMin,
            n.lightMin, n.sleepUpdatedAt, h.heartMin, h.heartMax, h.heartAvg, h.heartLast, h.heartLastAt, HeartLine.merge(old.heartLine, new.heartLine),
            n.awakeMin, n.wakeUps, new.sleepHeartAvg ?: old.sleepHeartAvg, new.sleepHeartMin ?: old.sleepHeartMin, new.restingHeart ?: old.restingHeart,
            new.hrvMs ?: old.hrvMs, new.oxygenAvg ?: old.oxygenAvg, new.oxygenMin ?: old.oxygenMin, new.breathing ?: old.breathing, new.skinDelta ?: old.skinDelta)
    }

    /** "Close to the goal": not there yet, but at least [percent] of the way. */
    fun closeToGoal(steps: Int, goal: Int, percent: Int) = steps < goal && steps * 100L >= goal.toLong() * percent

    fun isLate(updatedAt: Long?, now: Long, hours: Int) = updatedAt == null || now - updatedAt > hours * 60 * MIN
}
