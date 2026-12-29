package com.lifestyletracker

import com.lifestyletracker.logic.Frame
import com.lifestyletracker.logic.Frame.Grip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameTest {
    private val f = Frame(0.2f, 0.3f, 0.8f, 0.9f)
    private fun same(a: Frame, b: Frame) = listOf(a.left to b.left, a.top to b.top, a.right to b.right, a.bottom to b.bottom).forEach { (x, y) -> assertEquals(x, y, 0.0001f) }

    @Test fun aFingerFindsCornersSidesAndTheMiddle() {
        assertEquals(Grip(left = true, top = true), f.grab(0.21f, 0.28f, 0.05f, 0.05f))
        assertEquals(Grip(right = true, bottom = true), f.grab(0.82f, 0.93f, 0.05f, 0.05f))
        assertEquals(Grip(left = true), f.grab(0.18f, 0.6f, 0.05f, 0.05f))
        assertEquals(Grip(bottom = true), f.grab(0.5f, 0.88f, 0.05f, 0.05f))
        assertEquals(Grip(true, true, true, true), f.grab(0.5f, 0.6f, 0.05f, 0.05f))
        assertNull(f.grab(0.05f, 0.1f, 0.05f, 0.05f))
    }

    @Test fun theFrameStaysInsideThePhotoAndKeepsASmallestSize() {
        same(Frame(0f, 0.3f, 0.8f, 0.9f), f.drag(Grip(left = true), -5f, 0f, 0.1f, 0.1f))
        same(Frame(0.7f, 0.8f, 0.8f, 0.9f), f.drag(Grip(left = true, top = true), 5f, 5f, 0.1f, 0.1f))
        same(Frame(0.2f, 0.3f, 0.3f, 1f), f.drag(Grip(right = true, bottom = true), -5f, 5f, 0.1f, 0.1f))
        same(Frame(0.4f, 0f, 1f, 0.6f), f.drag(Grip(true, true, true, true), 5f, -5f, 0.1f, 0.1f))
    }

    @Test fun turningKeepsTheSamePart() {
        same(Frame(0.1f, 0.2f, 0.7f, 0.8f), f.turnedRight())
        same(f, f.turnedRight().turnedLeft())
        same(f, f.turnedRight().turnedRight().turnedRight().turnedRight())
        assertTrue(Frame().turnedRight().whole)
    }

    @Test fun theCutIsAlwaysInsideThePhoto() {
        assertEquals(Frame.Cut(0, 0, 4000, 3000), Frame().cut(4000, 3000))
        assertEquals(Frame.Cut(20, 60, 60, 120), f.cut(100, 200))
        listOf(Frame(1f, 1f, 1f, 1f), Frame(0.999f, 0f, 1f, 0.001f)).forEach { x -> x.cut(10, 7).let { assertTrue("$it", it.x + it.width <= 10 && it.y + it.height <= 7 && it.width >= 1 && it.height >= 1) } }
    }
}
