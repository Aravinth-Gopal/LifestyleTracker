package com.lifestyletracker

import com.lifestyletracker.ai.ModelPack
import com.lifestyletracker.logic.Speech
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTest {
    private val rate = Speech.RATE

    @Test fun `short recordings stay in one piece`() {
        assertEquals(listOf(0 until rate * 20), Speech.split(ShortArray(rate * 20) { 500 }))
        assertEquals(emptyList<IntRange>(), Speech.split(ShortArray(0)))
    }

    @Test fun `long recordings are cut in the pauses and lose nothing`() {
        // Someone talks for 70 seconds and pauses at 20 and 44 seconds.
        val sound = ShortArray(rate * 70) { i -> val s = i.toDouble() / rate; if (s in 20.0..20.6 || s in 44.0..44.6) 0 else 4000 }
        val parts = Speech.split(sound)
        assertEquals(3, parts.size)
        assertTrue(parts[0].last.toDouble() / rate in 20.0..20.7); assertTrue(parts[1].last.toDouble() / rate in 44.0..44.7)
        assertEquals(0, parts.first().first); assertEquals(sound.size - 1, parts.last().last)
        parts.zipWithNext().forEach { (a, b) -> assertEquals(a.last + 1, b.first) }
        assertTrue(parts.all { it.last - it.first < rate * 30 })
    }

    @Test fun `without any pause no part is too long`() =
        assertTrue(Speech.split(ShortArray(rate * 200) { 4000 }).all { it.last - it.first < rate * 30 })

    @Test fun `wrong words are counted, commas and capitals are not`() {
        assertEquals(0 to 5, Speech.wrongWords("Today was okay, I think.", "today was okay i think"))
        assertEquals(1 to 4, Speech.wrongWords("call Ravi about lunch", "call ravine about lunch"))
        assertEquals(1 to 3, Speech.wrongWords("buy some milk", "buy milk"))
        assertEquals(1 to 2, Speech.wrongWords("buy milk", "buy the milk"))
        assertEquals(0 to 2, Speech.wrongWords("don’t worry", "don't worry"))
    }

    @Test fun `accuracy over several recordings`() {
        assertEquals(75, Speech.percentRight(listOf("call Ravi about lunch" to "call ravine about lunch")))
        assertEquals(0, Speech.percentRight(listOf("yes" to "no no no no")))
        assertNull(Speech.percentRight(emptyList())); assertNull(Speech.percentRight(listOf("" to "something")))
    }

    @Test fun `noises are not words`() {
        assertEquals("", Speech.withoutNoises("(static)")); assertEquals("", Speech.withoutNoises(" [BLANK_AUDIO] ")); assertEquals("", Speech.withoutNoises("♪♪ ."))
        assertEquals("Hello there, Ravi.", Speech.withoutNoises("(coughs) Hello there, Ravi."))
        assertEquals("Call at 5 (maybe 6), then go.", Speech.withoutNoises("Call at 5 (maybe 6), then go."))
    }

    @Test fun `recordings expire only after the chosen days`() {
        val day = 86_400_000L
        assertTrue(Speech.expired(0, 7 * day, 7)); assertFalse(Speech.expired(0, 7 * day - 1, 7))
        assertFalse("0 means keep", Speech.expired(0, 9999 * day, 0)); assertFalse(Speech.expired(10 * day, 0, 7))
    }

    @Test fun `a wav file has the right header`() {
        val w = Speech.wav(ShortArray(100) { it.toShort() }, 10 until 20)
        assertEquals(64, w.size); assertEquals("RIFF", String(w, 0, 4)); assertEquals(10, w[44].toInt())
    }

    @Test fun `every model file can be recognised by its size`() {
        val files = ModelPack.entries.flatMap { it.files }
        assertEquals(files.size, files.map { it.size }.toSet().size)
        assertTrue(files.all { it.sha256.length == 64 })
    }
}
