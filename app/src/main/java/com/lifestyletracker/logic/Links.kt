package com.lifestyletracker.logic

import com.lifestyletracker.data.AppSettings
import kotlin.math.abs
import kotlin.random.Random

/** One fixed question about the user's days, and what the data says so far. */
data class Link(val question: String, val days: Int, val answer: String?, val status: String)

/**
 * Looks for things that tend to happen on the same days. It asks a few fixed questions only: with many questions,
 * some would look like a pattern by pure chance. It never says that one thing causes the other.
 */
object Links {
    const val DAYS_NEEDED = 14
    private const val GROUP_NEEDED = 4
    /** How often a difference this big would turn up by chance, at most. */
    private const val CHANCE = 0.02
    private const val SHUFFLES = 4000

    private class Pair(val yes: Boolean, val value: Double)

    /** [days] must be full days in order. */
    fun find(days: List<DayFacts>, s: AppSettings): List<Link> {
        val byDay = days.associateBy { it.day }
        fun next(d: DayFacts) = byDay[d.day.plusDays(1)]
        val lots = median(days.mapNotNull { it.screenMin }); val walks = median(days.mapNotNull { it.steps })
        val late = clock(s.lateCaffeineMin); val short = Weeks.time(s.sleepGoodFromMin)
        fun DayFacts.moodNow() = mood.takeIf { it.isNotEmpty() }?.average()
        fun DayFacts.energyNow() = energy.takeIf { it.isNotEmpty() }?.average()
        return listOf(
            question("Do you sleep less after tea or coffee from $late on?", days.mapNotNull { d -> pair(d.lateCaffeine, next(d)?.sleepMin?.toDouble()) }, 20.0,
                "with tea or coffee from $late on", "you slept", ::sleep),
            question("Is your energy different after a night under $short?", days.mapNotNull { d -> pair(d.sleepMin?.let { it < s.sleepGoodFromMin }, d.energyNow()) }, 0.4,
                "after a night under $short", "your energy was", ::level),
            question("Is your mood different on days with more screen time?", days.mapNotNull { d -> pair(lots?.let { m -> d.screenMin?.let { it > m } }, d.moodNow()) }, 0.4,
                "with more than ${lots?.let { Weeks.time(it) }} of screen time", "your mood was", ::level),
            question("Do you sleep less after days with more screen time?", days.mapNotNull { d -> pair(lots?.let { m -> d.screenMin?.let { it > m } }, next(d)?.sleepMin?.toDouble()) }, 20.0,
                "with more than ${lots?.let { Weeks.time(it) }} of screen time", "you slept", ::sleep),
            question("Is your mood different on days with more steps?", days.mapNotNull { d -> pair(walks?.let { m -> d.steps?.let { it > m } }, d.moodNow()) }, 0.4,
                "with more than ${walks?.let { "%,d".format(java.util.Locale.US, it) }} steps", "your mood was", ::level),
        )
    }

    private fun pair(yes: Boolean?, value: Double?) = if (yes == null || value == null) null else Pair(yes, value)
    private fun median(l: List<Int>) = l.sorted().let { if (it.isEmpty()) null else it[(it.size - 1) / 2] }
    private fun clock(min: Int) = java.time.LocalTime.of(min / 60 % 24, min % 60).format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH)).replace(":00", "")
    private fun sleep(d: Double) = "${Weeks.time(Math.round(abs(d)).toInt())} ${if (d < 0) "less" else "more"}"
    private fun level(d: Double) = "%.1f points %s".format(java.util.Locale.US, abs(d), if (d < 0) "lower" else "higher")

    private fun question(q: String, l: List<Pair>, least: Double, group: String, what: String, show: (Double) -> String): Link {
        val yes = l.filter { it.yes }.map { it.value }; val no = l.filterNot { it.yes }.map { it.value }
        if (l.size < DAYS_NEEDED) return Link(q, l.size, null, "${l.size} of $DAYS_NEEDED days so far")
        if (yes.size < GROUP_NEEDED || no.size < GROUP_NEEDED) return Link(q, l.size, null, "Too few days of one kind to compare (${yes.size} and ${no.size})")
        val d = yes.average() - no.average()
        if (abs(d) < least || chance(yes, no) > CHANCE) return Link(q, l.size, null, "No clear difference in ${l.size} days")
        return Link(q, l.size, "On ${yes.size} days $group, $what ${show(d)} than on ${no.size} other days. These may be linked.", "${l.size} days")
    }

    /** How often random groups of the same size differ at least this much. The fixed seed gives the same answer every time. */
    fun chance(a: List<Double>, b: List<Double>): Double {
        val all = (a + b).toDoubleArray(); val seen = abs(a.average() - b.average()); val r = Random(7)
        val sum = all.sum(); var hits = 0
        repeat(SHUFFLES) {
            for (i in 0 until a.size) { val j = r.nextInt(i, all.size); val t = all[i]; all[i] = all[j]; all[j] = t }
            var x = 0.0; for (i in 0 until a.size) x += all[i]
            if (abs(x / a.size - (sum - x) / b.size) >= seen - 1e-9) hits++
        }
        return (hits + 1.0) / (SHUFFLES + 1)
    }
}
