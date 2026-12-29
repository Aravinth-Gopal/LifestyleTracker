package com.lifestyletracker.logic

/** One saved entry in Health Connect: its first and last measurement, and when it was last written on this phone. */
data class Entry(val first: Long, val last: Long, val savedAt: Long)

/** One look at Health Connect: the newest heart rate that was there at that moment, or null when there was none. */
data class Look(val at: Long, val heart: Long?)

/** How long entries took to arrive, in minutes. [spanMin] is how much time a usual entry covers. */
data class PastDelay(val entries: Int, val days: Int, val halfMin: Int, val mostMin: Int, val spanMin: Int)

/** How old the newest heart rate was at each look, leaving out times when the watch wasn't measuring. */
data class LookResult(val looks: Int, val fresh: Int, val usable: Int, val halfMin: Int?, val notMeasuring: Int)

/**
 * Works out how late the watch's heart rate reaches this phone. It uses times only, never the heart rate itself.
 * This decides whether asking "how are you feeling?" could ever come at the right moment.
 */
object HeartDelay {
    private const val MIN = 60_000L
    const val FRESH = 15
    /** Later than this, the question would be about something that is already over. */
    const val USABLE = 30
    const val LOOK_EVERY = 15 * MIN
    private const val DAY = 24 * 60 * MIN

    private fun part(sorted: List<Int>, share: Double) = sorted[((sorted.size - 1) * share).toInt()]

    /**
     * Looks back at what is already saved. When Samsung Health was first connected, it copied old days in one go,
     * so only measurements taken after that first copy can say something about the delay.
     * An entry that is saved again later looks slower than it was, so these are "at most" numbers.
     */
    fun past(entries: List<Entry>, awake: (Long) -> Boolean): PastDelay? {
        val start = entries.minOfOrNull { it.savedAt } ?: return null
        val list = entries.filter { it.first > start && awake(it.last) }
        if (list.isEmpty()) return null
        val late = list.map { ((it.savedAt - it.last) / MIN).toInt().coerceAtLeast(0) }.sorted()
        return PastDelay(list.size, list.map { Math.floorDiv(it.last, DAY) }.distinct().size, part(late, 0.5), part(late, 0.9),
            part(list.map { ((it.last - it.first) / MIN).toInt() }.sorted(), 0.5))
    }

    /** [measured] holds every measurement known by now, also those that arrived after a look. */
    fun looks(looks: List<Look>, measured: List<Long>, now: Long, awake: (Long) -> Boolean): LookResult {
        val times = measured.sorted()
        var off = 0
        val ages = mutableListOf<Int>()
        looks.filter { awake(it.at) }.forEach { l ->
            val real = times.lastOrNull { it <= l.at }
            val seen = l.heart
            when {
                // Nothing measured around that time: the watch was off or charging. Data that is still on its way looks the same, so recent looks may change later.
                real == null || l.at - real > USABLE * MIN -> off++
                else -> ages += ((l.at - (seen ?: (l.at - DAY))) / MIN).toInt().coerceAtLeast(0)
            }
        }
        ages.sort()
        return LookResult(ages.size, ages.count { it <= FRESH }, ages.count { it <= USABLE }, if (ages.isEmpty()) null else part(ages, 0.5), off)
    }

    fun write(l: List<Look>) = l.joinToString(";") { "${it.at},${it.heart ?: ""}" }
    fun read(s: String): List<Look> = s.split(";").mapNotNull { p ->
        val (a, b) = p.split(",").takeIf { it.size == 2 } ?: return@mapNotNull null
        Look(a.toLongOrNull() ?: return@mapNotNull null, b.toLongOrNull())
    }
}
