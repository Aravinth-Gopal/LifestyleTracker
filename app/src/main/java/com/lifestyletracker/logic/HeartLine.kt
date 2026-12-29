package com.lifestyletracker.logic

import java.util.Base64

/**
 * A day of heart rate in as little space as possible: the average of every 5 minutes, one byte each, 0 for "no data".
 * That is 288 bytes, or 384 characters as text, so a whole year takes about 140 KB.
 */
object HeartLine {
    const val SLOTS = 288
    private const val SLOT_MS = 5 * 60_000L

    fun encode(samples: List<Pair<Long, Int>>, dayStart: Long): String? {
        val sum = LongArray(SLOTS); val n = IntArray(SLOTS)
        samples.forEach { (at, bpm) ->
            val i = Math.floorDiv(at - dayStart, SLOT_MS)
            if (i in 0 until SLOTS && bpm > 0) { sum[i.toInt()] += bpm.toLong(); n[i.toInt()]++ }
        }
        if (n.all { it == 0 }) return null
        return text(IntArray(SLOTS) { if (n[it] == 0) 0 else Math.round(sum[it].toDouble() / n[it]).toInt() })
    }

    fun decode(line: String?): IntArray =
        if (line == null) IntArray(SLOTS) else Base64.getDecoder().decode(line).let { b -> IntArray(SLOTS) { if (it < b.size) b[it].toInt() and 0xFF else 0 } }

    /** The new values win; older ones stay where the new reading has a gap. */
    fun merge(old: String?, new: String?): String? {
        if (old == null || new == null) return new ?: old
        val a = decode(old); val b = decode(new)
        return text(IntArray(SLOTS) { if (b[it] > 0) b[it] else a[it] })
    }

    /** The average of the last half hour that has data, up to [lastAt], and when that half hour was. */
    fun lastHalfHour(line: String?, lastAt: Long?, dayStart: Long): Triple<Int, Long, Long>? {
        if (line == null || lastAt == null) return null
        val last = Math.floorDiv(lastAt - dayStart, SLOT_MS).toInt().takeIf { it in 0 until SLOTS } ?: return null
        val v = decode(line); val used = (maxOf(0, last - 5)..last).filter { v[it] > 0 }
        if (used.isEmpty()) return null
        return Triple(Math.round(used.map { v[it] }.average()).toInt(), dayStart + used.first() * SLOT_MS, lastAt)
    }

    fun time(slot: Int): String = "%02d:%02d".format(java.util.Locale.ROOT, slot * 5 / 60, slot * 5 % 60)

    private fun text(v: IntArray): String = Base64.getEncoder().encodeToString(ByteArray(SLOTS) { v[it].coerceIn(0, 255).toByte() })
}
