package com.lifestyletracker.logic

import com.lifestyletracker.data.AppDaySum
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.CheckIn
import com.lifestyletracker.data.HealthDay
import com.lifestyletracker.data.Intake
import com.lifestyletracker.data.IntakeType
import com.lifestyletracker.data.PromptKind
import com.lifestyletracker.data.PromptLog
import com.lifestyletracker.data.PromptStatus
import com.lifestyletracker.data.TaskItem
import com.lifestyletracker.data.TaskStatus
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.roundToInt

/** One day of everything that is compared. Null means "no data", never zero. */
data class DayFacts(
    val day: LocalDate,
    val screenMin: Int? = null, val opens: Int? = null,
    val energy: List<Int> = emptyList(), val mood: List<Int> = emptyList(), val planned: Int = 0,
    val sent: Int = 0, val answered: Int = 0,
    val steps: Int? = null, val sleepMin: Int? = null,
    val caffeineMg: Int? = null, val lateCaffeine: Boolean? = null,
    val tasksDone: Int = 0,
)

/** [lowerIsBetter] is null where neither more nor less is plainly better. */
enum class Metric(val title: String, val lowerIsBetter: Boolean?) {
    SCREEN("Screen time", true), OPENS("App opens", true), MOOD("Mood", false), ENERGY("Energy", false), SLEEP("Sleep", false), STEPS("Steps", false),
    CAFFEINE("Caffeine", null), CONSISTENCY("Consistency", false), PLANNED("Planned time", false), TASKS("Finished tasks", false),
}
enum class Change { BETTER, WORSE, SAME, DIFFERENT, NONE }

/** [before] is the week before, and only set when the two may be compared. [amount] counts what the number is based on. */
data class Line(val metric: Metric, val value: Double, val before: Double?, val change: Change, val perDay: List<Double?>, val amount: Int)
data class Week(val start: LocalDate, val lines: List<Line>, val missing: List<Metric>, val baseline: Boolean) {
    val end: LocalDate get() = start.plusDays(6)
    fun of(c: Change) = lines.filter { it.change == c }
}

/** Compares full weeks, Sunday to Saturday. All arithmetic of the weekly insight happens here. */
object Weeks {
    private const val ENOUGH_DAYS = 5
    private const val ENOUGH_ANSWERS = 5

    /** The Sunday that starts the newest week whose Saturday is completely over. */
    fun lastFinished(today: LocalDate): LocalDate = today.with(TemporalAdjusters.previous(DayOfWeek.SATURDAY)).minusDays(6)

    fun days(from: LocalDate, to: LocalDate, checkIns: List<CheckIn>, prompts: List<PromptLog>, apps: List<AppDaySum>, health: List<HealthDay>, intakes: List<Intake>, tasks: List<TaskItem>,
             s: AppSettings, zone: ZoneId): List<DayFacts> {
        fun dayOf(at: Long) = DayClock.dayOf(at, s.dayStartMin, zone)
        val c = checkIns.groupBy { dayOf(it.at) }; val i = intakes.groupBy { dayOf(it.at) }
        // A check-in that was cleared by "Pause" wasn't ignored, so it doesn't count.
        val p = prompts.filter { it.kind == PromptKind.CHECK_IN && it.expiresAt != Long.MAX_VALUE }.groupBy { dayOf(it.sentAt) }
        val a = apps.associateBy { it.day }; val h = health.associateBy { it.day }
        val t = tasks.filter { it.status == TaskStatus.DONE && it.completedAt != null }.groupBy { dayOf(it.completedAt!!) }
        return generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.map { d ->
            val mine = c[d].orEmpty(); val drinks = i[d].orEmpty()
            // Without any entry nobody knows whether there was no coffee or just nothing logged.
            val known = mine.isNotEmpty() || drinks.isNotEmpty()
            val late = drinks.any { (it.type == IntakeType.TEA || it.type == IntakeType.COFFEE) && isLate(it.at, s.lateCaffeineMin, s.dayStartMin, zone) }
            DayFacts(d, a[d.toString()]?.let { (it.ms / 60_000).toInt() }, a[d.toString()]?.opens, mine.map { it.energy }, mine.map { it.mood }, mine.count { it.planned },
                p[d].orEmpty().size, p[d].orEmpty().count { it.status == PromptStatus.ANSWERED }, h[d.toString()]?.steps, h[d.toString()]?.sleepMin,
                if (known && s.foodOn) drinks.sumOf { it.caffeineMgEstimate ?: 0 } else null, if (known && s.foodOn) late else null, t[d].orEmpty().size)
        }.toList()
    }

    /** After [from], or in the small hours that still belong to the evening before. */
    fun isLate(at: Long, from: Int, dayStartMin: Int, zone: ZoneId) = DayClock.minuteOfDay(at, zone).let { it >= from || it < dayStartMin }

    private fun List<Double?>.mean() = filterNotNull().takeIf { it.isNotEmpty() }?.average()

    private fun perDay(m: Metric, d: DayFacts): Double? = when (m) {
        Metric.SCREEN -> d.screenMin?.toDouble(); Metric.OPENS -> d.opens?.toDouble(); Metric.STEPS -> d.steps?.toDouble(); Metric.SLEEP -> d.sleepMin?.toDouble()
        Metric.CAFFEINE -> d.caffeineMg?.toDouble(); Metric.MOOD -> d.mood.takeIf { it.isNotEmpty() }?.average(); Metric.ENERGY -> d.energy.takeIf { it.isNotEmpty() }?.average()
        Metric.CONSISTENCY -> if (d.sent == 0) null else 100.0 * d.answered / d.sent
        Metric.PLANNED -> if (d.mood.isEmpty()) null else 100.0 * d.planned / d.mood.size
        Metric.TASKS -> d.tasksDone.toDouble()
    }

    /** The week's number, and how many days, answers or questions it is based on. */
    private fun total(m: Metric, l: List<DayFacts>): Pair<Double, Int>? = when (m) {
        Metric.MOOD -> l.flatMap { it.mood }.let { if (it.isEmpty()) null else it.average() to it.size }
        Metric.ENERGY -> l.flatMap { it.energy }.let { if (it.isEmpty()) null else it.average() to it.size }
        Metric.CONSISTENCY -> l.sumOf { it.sent }.let { n -> if (n == 0) null else 100.0 * l.sumOf { it.answered } / n to n }
        Metric.PLANNED -> l.sumOf { it.mood.size }.let { n -> if (n == 0) null else 100.0 * l.sumOf { it.planned } / n to n }
        Metric.TASKS -> l.sumOf { it.tasksDone }.let { it.toDouble() to it }
        else -> l.map { perDay(m, it) }.let { v -> v.mean()?.let { it to v.count { x -> x != null } } }
    }

    private fun enough(m: Metric, amount: Int) = when (m) { Metric.MOOD, Metric.ENERGY, Metric.CONSISTENCY, Metric.PLANNED -> amount >= ENOUGH_ANSWERS; Metric.TASKS -> true; else -> amount >= ENOUGH_DAYS }

    /** Smaller differences than this are called "about the same". */
    fun small(m: Metric): Double = when (m) { Metric.SCREEN -> 10.0; Metric.OPENS -> 5.0; Metric.MOOD, Metric.ENERGY -> 0.2; Metric.SLEEP -> 10.0; Metric.STEPS -> 300.0; Metric.CAFFEINE -> 15.0; Metric.CONSISTENCY, Metric.PLANNED -> 5.0; Metric.TASKS -> 1.0 }

    fun change(m: Metric, value: Double, before: Double, s: AppSettings): Change {
        // Compare what is shown, so that the words always fit the numbers on the screen.
        val a = shown(m, value); val b = shown(m, before)
        if (abs(a - b) < small(m) - 1e-9 || abs(a - b) < abs(b) * 0.03) return Change.SAME
        if (m == Metric.SLEEP) {
            // More sleep isn't always better: what counts is getting closer to the range the user chose.
            fun away(x: Double) = when { x < s.sleepGoodFromMin -> s.sleepGoodFromMin - x; x > s.sleepGoodToMin -> x - s.sleepGoodToMin; else -> 0.0 }
            return when { away(a) < away(b) -> Change.BETTER; away(a) > away(b) -> Change.WORSE; else -> Change.DIFFERENT }
        }
        return when (m.lowerIsBetter) { null -> Change.DIFFERENT; true -> if (a < b) Change.BETTER else Change.WORSE; false -> if (a > b) Change.BETTER else Change.WORSE }
    }

    /** [since] is the first day the app was used. Without a full week before this one there is nothing to compare with. */
    fun compare(start: LocalDate, all: List<DayFacts>, since: LocalDate, s: AppSettings): Week {
        val now = all.filter { it.day >= start && it.day < start.plusDays(7) }; val old = all.filter { it.day >= start.minusDays(7) && it.day < start }
        val baseline = since > start.minusDays(7)
        val missing = mutableListOf<Metric>()
        val lines = Metric.entries.mapNotNull { m ->
            val v = total(m, now); val b = total(m, old)
            if (v == null) { missing += m; return@mapNotNull null }
            if (m == Metric.TASKS && v.second == 0 && (b?.second ?: 0) == 0) return@mapNotNull null
            val before = b?.first?.takeIf { !baseline && enough(m, v.second) && enough(m, b.second) }
            Line(m, v.first, before, if (before == null) Change.NONE else change(m, v.first, before, s), now.map { perDay(m, it) }, v.second)
        }
        return Week(start, lines, missing, baseline)
    }

    // ---- Words for numbers. Everything on the screen and everything the AI gets comes from here.

    /** The value the way it is shown, so that two shown values always differ by the shown difference. */
    fun shown(m: Metric, v: Double): Double = when (m) { Metric.MOOD, Metric.ENERGY -> (v * 10).roundToInt() / 10.0; Metric.STEPS -> (v / 10).roundToInt() * 10.0; else -> v.roundToInt().toDouble() }

    fun time(min: Int): String = when { min < 60 -> "$min min"; min % 60 == 0 -> "${min / 60} h"; else -> "${min / 60} h ${min % 60} min" }
    private fun whole(v: Double) = "%,d".format(java.util.Locale.US, v.roundToInt())

    /** Without "a day", as in "5 h 12 min" or "71%". */
    fun plainValue(m: Metric, v: Double): String = shown(m, v).let { x -> when (m) {
        Metric.SCREEN, Metric.SLEEP -> time(x.toInt()); Metric.MOOD, Metric.ENERGY -> "%.1f".format(java.util.Locale.US, x); Metric.CAFFEINE -> "${whole(x)} mg"; Metric.CONSISTENCY, Metric.PLANNED -> "${whole(x)}%"; else -> whole(x)
    } }
    /** Short enough for a seventh of the screen: "4:42" for 4 h 42 min. */
    fun barLabel(m: Metric, v: Double): String = if (m == Metric.SCREEN || m == Metric.SLEEP) shown(m, v).toInt().let { "%d:%02d".format(java.util.Locale.US, it / 60, it % 60) } else plainValue(m, v).removeSuffix(" mg")
    private fun per(m: Metric) = when (m) { Metric.SCREEN, Metric.OPENS, Metric.STEPS, Metric.CAFFEINE -> " a day"; Metric.SLEEP -> " a night"; else -> "" }

    fun value(m: Metric, v: Double): String = when (m) {
        Metric.MOOD, Metric.ENERGY -> "${plainValue(m, v)} of 5"; Metric.CAFFEINE -> "about ${plainValue(m, v)} a day"
        Metric.CONSISTENCY -> "${plainValue(m, v)} of check-ins answered"; Metric.PLANNED -> "${plainValue(m, v)} of check-ins planned"; else -> plainValue(m, v) + per(m)
    }

    /** As in "40 min a day less". Points are used for percentages, because "5% more" would mean something else. */
    fun difference(m: Metric, v: Double, before: Double): String {
        val d = shown(m, v) - shown(m, before); val word = if (d > 0) "more" else "less"
        return when (m) {
            Metric.MOOD, Metric.ENERGY -> "%.1f".format(java.util.Locale.US, abs(d)) + if (d > 0) " higher" else " lower"
            Metric.CONSISTENCY, Metric.PLANNED -> "${whole(abs(d))} points " + if (d > 0) "higher" else "lower"
            Metric.TASKS -> "${whole(abs(d))} " + if (d > 0) "more" else "fewer"; Metric.OPENS -> "${whole(abs(d))} a day " + if (d > 0) "more" else "fewer"
            Metric.SCREEN, Metric.SLEEP -> "${time(abs(d).roundToInt())}${per(m)} $word"; else -> "${plainValue(m, abs(d))}${per(m)} $word"
        }
    }

    /** What the number is based on, as in "6 of 7 days". */
    fun basis(l: Line): String = when (l.metric) {
        Metric.MOOD, Metric.ENERGY, Metric.PLANNED -> "from ${l.amount} check-in${if (l.amount == 1) "" else "s"}"; Metric.CONSISTENCY -> "${l.amount} sent"; Metric.TASKS -> ""; else -> "${l.amount} of 7 days"
    }
}
