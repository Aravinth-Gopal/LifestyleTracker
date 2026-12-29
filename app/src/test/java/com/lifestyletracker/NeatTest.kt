package com.lifestyletracker

import com.lifestyletracker.logic.Neat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NeatTest {
    @Test fun `the example itself passes the checks`() = assertEquals(Neat.Result(true, emptyList()), Neat.check(Neat.EXAMPLE_ROUGH, Neat.EXAMPLE_NEAT))

    @Test fun `numbers are the same as words or digits`() {
        assertEquals(setOf("20", "25", "5", "30"), Neat.numbers("twenty minutes, twenty five steps, at 5:30"))
        assertEquals(emptySet<String>(), Neat.numbers("that one was good"))
        assertTrue(Neat.check("nap for twenty minutes then work", "I took a nap for 20 minutes, then worked.").remarks.isEmpty())
    }

    @Test fun `a lost or invented number is pointed out`() {
        assertEquals(listOf("Left out: 5"), Neat.check("dentist tomorrow at 5 and buy milk", "Dentist tomorrow, and buy milk.").remarks)
        assertEquals(listOf("New, please check: 6"), Neat.check("dentist tomorrow and buy milk", "Dentist tomorrow at 6, and buy milk.").remarks)
    }

    @Test fun `a lost name or a lost not is pointed out`() {
        assertEquals(listOf("Left out: Ravi"), Neat.check("I met Ravi at the office and we talked", "I met someone at the office and we talked.").remarks)
        assertEquals(1, Neat.check("I did not go to the gym", "I went to the gym.").remarks.size)
    }

    @Test fun `an answer that adds or drops too much is refused`() {
        assertFalse(Neat.check("what should i cook tonight", "You could cook pasta with tomatoes, garlic, basil and fresh parmesan. It takes twenty minutes and tastes wonderful with bread.").usable)
        assertFalse(Neat.check(List(60) { "word$it" }.joinToString(" "), "word1 word2").usable)
        assertFalse(Neat.check("some text", "").usable)
    }

    @Test fun `wrapping around the answer is removed`() {
        assertEquals("I had lunch.", Neat.clean("Here is the neat note:\n\nI had lunch."))
        assertEquals("I had lunch.", Neat.clean("\"I had lunch.\""))
        assertEquals("- milk\n- bread", Neat.clean("* **milk**\n* bread"))
    }

    @Test fun `long notes are cut between sentences and lose nothing`() {
        val text = List(100) { "This is sentence number $it." }.joinToString(" ")
        val parts = Neat.split(text, 60)
        assertEquals(text, parts.joinToString(" ")); assertTrue(parts.all { it.endsWith(".") && it.split(" ").size <= 60 })
        val endless = List(500) { "w$it" }.joinToString(" ")
        assertEquals(endless, Neat.split(endless, 100).joinToString(" ")); assertEquals(5, Neat.split(endless, 100).size)
        assertEquals(listOf("short note"), Neat.split("short note"))
    }

    @Test fun `long means minutes spoken or as many words typed`() {
        assertTrue(Neat.isLong(0, 180_000, 3)); assertFalse(Neat.isLong(9999, 20_000, 3))
        assertTrue(Neat.isLong(400, null, 3)); assertFalse(Neat.isLong(100, null, 3))
    }
}
