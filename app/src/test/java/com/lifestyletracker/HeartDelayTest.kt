package com.lifestyletracker

import com.lifestyletracker.logic.Entry
import com.lifestyletracker.logic.HeartDelay
import com.lifestyletracker.logic.Look
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeartDelayTest {
    private val min = 60_000L
    private val always = { _: Long -> true }

    @Test fun oldDaysCopiedInOneGoDontCount() {
        val copied = (1L..50L).map { Entry(it * min, it * min, 1000 * min) }
        assertNull(HeartDelay.past(copied, always))
        val p = HeartDelay.past(copied + Entry(1010 * min, 1020 * min, 1050 * min), always)!!
        assertEquals(1, p.entries); assertEquals(30, p.halfMin); assertEquals(10, p.spanMin)
    }

    @Test fun halfAndNineOutOfTen() {
        val list = listOf(Entry(0, 0, 1)) + (1L..10L).map { Entry(it * 100 * min, it * 100 * min, it * 100 * min + it * 10 * min) }
        val p = HeartDelay.past(list, always)!!
        assertEquals(10, p.entries); assertEquals(50, p.halfMin); assertEquals(90, p.mostMin)
        assertEquals("quiet hours are left out", 5, HeartDelay.past(list) { it > 500 * min }!!.entries)
        assertNull(HeartDelay.past(emptyList(), always))
    }

    @Test fun looksCountLateDataButNotAWatchThatWasOff() {
        val measured = (0L..100L).map { it * 10 * min } // every 10 minutes until minute 1000, then the watch is off
        val r = HeartDelay.looks(listOf(
            Look(505 * min, 500 * min),  // 5 min old
            Look(520 * min, 495 * min),  // 25 min old
            Look(600 * min, 400 * min),  // 200 min old: it was measured, but had not arrived
            Look(700 * min, null),       // nothing had arrived at all
            Look(1100 * min, 1000 * min), // watch off
        ), measured, 2000 * min, always)
        assertEquals(4, r.looks); assertEquals(1, r.fresh); assertEquals(2, r.usable); assertEquals(1, r.notMeasuring); assertEquals(25, r.halfMin)
        assertNull(HeartDelay.looks(emptyList(), measured, 0, always).halfMin)
    }

    @Test fun looksAreSavedAndReadBack() {
        val l = listOf(Look(5, 3), Look(9, null))
        assertEquals(l, HeartDelay.read(HeartDelay.write(l)))
        assertEquals(emptyList<Look>(), HeartDelay.read("")); assertEquals(emptyList<Look>(), HeartDelay.read("x,y;3"))
    }
}
