package com.lifestyletracker.logic

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** The part of a photo to keep. All sides are shares of the whole photo, from 0 to 1. */
data class Frame(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) {
    /** What a finger holds: one side, a corner (two sides), or the whole frame (all four). */
    data class Grip(val left: Boolean = false, val top: Boolean = false, val right: Boolean = false, val bottom: Boolean = false)
    data class Cut(val x: Int, val y: Int, val width: Int, val height: Int)

    val whole get() = this == Frame()

    /** What is under a finger at [x], [y]. [reachX] and [reachY] say how close to a side still counts. Corners go first. */
    fun grab(x: Float, y: Float, reachX: Float, reachY: Float): Grip? {
        // In a small frame both sides are within reach, so take the nearer one.
        val byX = abs(x - left) <= abs(x - right); val byY = abs(y - top) <= abs(y - bottom)
        val nearX = abs(x - if (byX) left else right) / reachX; val nearY = abs(y - if (byY) top else bottom) / reachY
        val insideX = x in left..right; val insideY = y in top..bottom
        return when {
            hypot(nearX, nearY) <= 1.5f && nearX <= 1.2f && nearY <= 1.2f -> Grip(byX, byY, !byX, !byY)
            nearX <= 1f && insideY -> Grip(left = byX, right = !byX)
            nearY <= 1f && insideX -> Grip(top = byY, bottom = !byY)
            insideX && insideY -> Grip(true, true, true, true)
            else -> null
        }
    }

    /** Moves what is held. The frame never leaves the photo and never gets smaller than [minX] by [minY]. */
    fun drag(g: Grip, dx: Float, dy: Float, minX: Float, minY: Float): Frame {
        if (g.left && g.right) {
            val mx = dx.coerceIn(-left, 1 - right); val my = dy.coerceIn(-top, 1 - bottom)
            return Frame(left + mx, top + my, right + mx, bottom + my)
        }
        return Frame(
            if (g.left) (left + dx).coerceIn(0f, maxOf(0f, right - minX)) else left,
            if (g.top) (top + dy).coerceIn(0f, maxOf(0f, bottom - minY)) else top,
            if (g.right) (right + dx).coerceIn(minOf(1f, left + minX), 1f) else right,
            if (g.bottom) (bottom + dy).coerceIn(minOf(1f, top + minY), 1f) else bottom,
        )
    }

    /** The same part of the photo after the photo is turned a quarter to the right. */
    fun turnedRight() = Frame(1 - bottom, left, 1 - top, right)
    fun turnedLeft() = Frame(top, 1 - right, bottom, 1 - left)

    /** The part to keep in pixels, always inside the photo and never empty. */
    fun cut(width: Int, height: Int): Cut {
        val x = (left * width).roundToInt().coerceIn(0, width - 1); val y = (top * height).roundToInt().coerceIn(0, height - 1)
        return Cut(x, y, ((right * width).roundToInt() - x).coerceIn(1, width - x), ((bottom * height).roundToInt() - y).coerceIn(1, height - y))
    }
}
