package com.lifestyletracker.logic

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/** A ready-made theme. Only the hue and strength differ; the lightness is fixed, so text stays readable in every one. */
enum class Palette(val label: String, val hue: Float, val strength: Float, val hue2: Float, val strength2: Float) {
    STONE("Stone", 38f, 0.20f, 150f, 0.12f), TEAL("Teal", 176f, 0.50f, 34f, 0.55f), INDIGO("Indigo", 244f, 0.42f, 210f, 0.35f),
    CLAY("Clay", 16f, 0.48f, 45f, 0.40f), FOREST("Forest", 128f, 0.28f, 65f, 0.30f), PLUM("Plum", 325f, 0.30f, 270f, 0.28f),
    /** Real black, so an OLED screen switches those pixels off. There is no light version. */
    BLACK("Black", 38f, 0.16f, 200f, 0.10f);

    val alwaysDark get() = this == BLACK
}

/** Every colour as 0xRRGGBB. */
data class Tones(val background: Int, val card: Int, val bar: Int, val high: Int, val highest: Int, val text: Int, val muted: Int, val outline: Int,
                 val primary: Int, val onPrimary: Int, val primaryBox: Int, val onPrimaryBox: Int, val second: Int, val onSecond: Int, val secondBox: Int, val onSecondBox: Int)

object Colours {
    fun hsl(h: Float, s: Float, l: Float): Int {
        val c = (1 - abs(2 * l - 1)) * s; val x = c * (1 - abs((h / 60) % 2 - 1)); val m = l - c / 2
        val (r, g, b) = when ((h / 60).toInt() % 6) { 0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x); 3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x) }
        fun p(v: Float) = ((v + m) * 255).roundToInt().coerceIn(0, 255)
        return (p(r) shl 16) or (p(g) shl 8) or p(b)
    }

    /** How well text stands out, from 1 to 21. 4.5 is the usual minimum for normal text. */
    fun contrast(a: Int, b: Int): Double {
        fun light(c: Int): Double { fun f(v: Int) = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
            return 0.2126 * f(c shr 16 and 255) + 0.7152 * f(c shr 8 and 255) + 0.0722 * f(c and 255) }
        val x = light(a); val y = light(b); return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }

    fun tones(p: Palette, dark: Boolean): Tones {
        val h = p.hue; val quiet = p.strength * 0.35f
        fun n(l: Float) = hsl(h, quiet, l)
        fun a(l: Float) = hsl(h, p.strength, l)
        fun b(l: Float) = hsl(p.hue2, p.strength2, l)
        // Cards are only just lighter than black, and white is softened, so that nothing glares at night.
        if (p.alwaysDark) return Tones(0x000000, n(0.065f), 0x000000, n(0.12f), n(0.16f), n(0.88f), n(0.70f), n(0.46f), a(0.78f), a(0.10f), a(0.20f), a(0.90f), b(0.74f), b(0.10f), b(0.17f), b(0.90f))
        return if (dark) Tones(n(0.085f), n(0.13f), n(0.115f), n(0.18f), n(0.22f), n(0.91f), n(0.75f), n(0.50f), a(0.77f), a(0.13f), a(0.27f), a(0.91f), b(0.74f), b(0.13f), b(0.25f), b(0.91f))
        else Tones(n(0.965f), 0xFFFFFF, n(0.935f), n(0.91f), n(0.89f), n(0.11f), n(0.31f), n(0.48f), a(0.27f), 0xFFFFFF, a(0.87f), a(0.14f), b(0.30f), 0xFFFFFF, b(0.87f), b(0.13f))
    }

    /** Soft colours for goals: the box and what is drawn on it. */
    val goalNames = listOf("Sand", "Clay", "Rose", "Plum", "Blue", "Teal", "Green", "Olive")
    private val goalHues = listOf(38f, 16f, 345f, 280f, 212f, 176f, 130f, 68f)
    fun goal(i: Int, dark: Boolean): Pair<Int, Int> = goalHues[Math.floorMod(i, goalHues.size)].let { h -> if (dark) hsl(h, 0.30f, 0.29f) to hsl(h, 0.45f, 0.88f) else hsl(h, 0.45f, 0.86f) to hsl(h, 0.50f, 0.17f) }
}
