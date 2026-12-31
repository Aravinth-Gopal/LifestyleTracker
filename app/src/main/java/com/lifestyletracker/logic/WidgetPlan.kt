package com.lifestyletracker.logic

import kotlin.math.abs
import kotlin.math.ln

/** The buttons a home screen widget can have. The names are saved, so never rename them. */
enum class WidgetButton(val label: String) {
    NOTE("Note"), VOICE("Voice"), PHOTO("Photo"), TASK("Task"), CHECK_IN("Check in"), FEELING("Feeling"), NAP("Nap"),
    TEA("Tea"), COFFEE("Coffee"), WATER("Water"), FOOD("Food"), HOME("Open app"), GOALS("Goals"),
}

/** How the buttons of one widget are placed. The icons always have the same size; only the space between them changes. */
object WidgetPlan {
    /** The least room for one icon with its word, in dp. */
    const val CELL_WIDTH = 56f
    const val CELL_HEIGHT = 54f
    const val EDGE = 12f
    val FIRST = listOf(WidgetButton.NOTE, WidgetButton.TEA, WidgetButton.COFFEE, WidgetButton.CHECK_IN, WidgetButton.VOICE)

    /** How many fit into a widget of this size. */
    fun room(width: Float, height: Float): Int = across(width) * down(height)
    private fun across(width: Float) = ((width - EDGE) / CELL_WIDTH).toInt().coerceAtLeast(1)
    private fun down(height: Float) = ((height - EDGE) / CELL_HEIGHT).toInt().coerceAtLeast(1)

    /** Rows for a widget of [width] by [height] dp, spread as evenly as possible. What doesn't fit is left out, last ones first. */
    fun rows(buttons: List<WidgetButton>, width: Float, height: Float): List<List<WidgetButton?>> {
        val b = buttons.distinct().take(room(width, height)); if (b.isEmpty()) return emptyList()
        val columns = (1..down(height)).map { r -> (b.size + r - 1) / r }.filter { it <= across(width) }.distinct()
            // Best is when an icon has about as much space beside it as above it.
            .minBy { c -> val r = (b.size + c - 1) / c; abs(ln((width / c) / (height / r))) }
        return b.chunked(columns).map { row -> List(columns) { row.getOrNull(it) } }
    }

    fun write(buttons: List<WidgetButton>) = "buttons:" + buttons.joinToString(",") { it.name }
    /** Also reads version 1.12, which had a shape in front of the colon. */
    fun read(text: String?): List<WidgetButton> = text?.substringAfter(':', "")?.split(',')?.mapNotNull { n -> WidgetButton.entries.firstOrNull { it.name == n } }?.distinct()?.ifEmpty { null } ?: FIRST
}
