package com.lifestyletracker.logic

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/** Everything about speech that is plain arithmetic, so it can be tested without a phone. */
object Speech {
    const val RATE = 16_000
    /** The models take at most 30 seconds at once. */
    private const val LONGEST = 28 * RATE
    private const val SHORTEST = 15 * RATE
    private const val WINDOW = RATE / 10

    /** Cuts a long recording at its quietest moments, so that no word is cut in half. Returns start and end positions. */
    fun split(sound: ShortArray): List<IntRange> {
        val parts = mutableListOf<IntRange>()
        var from = 0
        while (sound.size - from > LONGEST) {
            var best = from + LONGEST; var quietest = Long.MAX_VALUE
            var at = from + SHORTEST
            while (at + WINDOW <= from + LONGEST) {
                var loud = 0L
                for (i in at until at + WINDOW) loud += Math.abs(sound[i].toInt())
                if (loud <= quietest) { quietest = loud; best = at + WINDOW / 2 }
                at += WINDOW / 2
            }
            parts += from until best
            from = best
        }
        if (from < sound.size) parts += from until sound.size
        return parts
    }

    /** Speech models describe noises, as in "(static)" or "[BLANK_AUDIO]". Those aren't the user's words. */
    fun withoutNoises(heard: String) = heard.replace(Regex("[(\\[*♪][\\p{L}_ ]{1,30}[)\\]*♪]"), " ").replace("♪", " ").replace(Regex("[ \\t]{2,}"), " ").trim().let { if (it.any(Char::isLetterOrDigit)) it else "" }

    /** True when a recording is older than the user wants to keep it. 0 days means: keep everything. */
    fun expired(createdAt: Long, now: Long, days: Int) = days > 0 && now - createdAt >= days * 86_400_000L

    fun join(parts: List<String>) = parts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

    /** Turns samples into a WAV file in memory. */
    fun wav(sound: ShortArray, part: IntRange): ByteArray {
        val n = (part.last - part.first + 1) * 2
        val b = ByteBuffer.allocate(44 + n).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + n).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(n)
        for (i in part) b.putShort(sound[i])
        return b.array()
    }

    private fun words(s: String) = s.lowercase().replace('’', '\'').split(Regex("[^\\p{L}\\p{M}\\p{N}']+")).map { it.trim('\'') }.filter { it.isNotEmpty() }

    /** Words that would have to be changed, added or removed, and how many words were really said. */
    fun wrongWords(said: String, heard: String): Pair<Int, Int> {
        val a = words(said); val b = words(heard)
        var row = IntArray(b.size + 1) { it }
        for (i in 1..a.size) {
            val next = IntArray(b.size + 1); next[0] = i
            for (j in 1..b.size) next[j] = min(min(next[j - 1], row[j]) + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            row = next
        }
        return row[b.size] to a.size
    }

    /** Words right in percent over several recordings, or null when nothing can be compared. */
    fun percentRight(pairs: List<Pair<String, String>>): Int? {
        val all = pairs.map { wrongWords(it.first, it.second) }
        val total = all.sumOf { it.second }
        return if (total == 0) null else max(0, Math.round(100.0 * (total - all.sumOf { it.first }) / total).toInt())
    }
}
