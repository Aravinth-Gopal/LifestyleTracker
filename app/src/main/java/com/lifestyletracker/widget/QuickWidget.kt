package com.lifestyletracker.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import com.lifestyletracker.R
import com.lifestyletracker.data.IntakeType
import com.lifestyletracker.logic.WidgetButton
import com.lifestyletracker.logic.WidgetPlan
import com.lifestyletracker.prompts.ActionReceiver
import com.lifestyletracker.prompts.Notifications
import com.lifestyletracker.ui.CheckInActivity
import com.lifestyletracker.ui.MainActivity
import com.lifestyletracker.ui.QuickNoteActivity
import com.lifestyletracker.ui.Screen
import com.lifestyletracker.voice.VoiceActivity

fun WidgetButton.icon() = when (this) {
    WidgetButton.NOTE -> R.drawable.ic_note; WidgetButton.VOICE -> R.drawable.ic_mic; WidgetButton.PHOTO -> R.drawable.ic_camera; WidgetButton.TASK -> R.drawable.ic_task
    WidgetButton.CHECK_IN -> R.drawable.ic_check; WidgetButton.FEELING -> R.drawable.ic_mood; WidgetButton.NAP -> R.drawable.ic_moon; WidgetButton.TEA -> R.drawable.ic_tea
    WidgetButton.COFFEE -> R.drawable.ic_coffee; WidgetButton.WATER -> R.drawable.ic_water; WidgetButton.FOOD -> R.drawable.ic_food; WidgetButton.HOME -> R.drawable.ic_home; WidgetButton.GOALS -> R.drawable.ic_goal
}

/** Home screen buttons. Every widget has its own choice, and its size decides the rows. Pages with saved things still open behind the app lock. */
class QuickWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, manager: AppWidgetManager, ids: IntArray) = ids.forEach { show(c, manager, it) }
    /** The user dragged it larger or smaller. */
    override fun onAppWidgetOptionsChanged(c: Context, manager: AppWidgetManager, id: Int, options: Bundle) = show(c, manager, id)
    override fun onDeleted(c: Context, ids: IntArray) { memory(c).edit().apply { ids.forEach { remove("$it") } }.apply() }

    companion object {
        private fun memory(c: Context) = c.getSharedPreferences("widgets", Context.MODE_PRIVATE)
        fun buttons(c: Context, id: Int): List<WidgetButton> = WidgetPlan.read(memory(c).getString("$id", null))
        fun save(c: Context, id: Int, buttons: List<WidgetButton>) { memory(c).edit().putString("$id", WidgetPlan.write(buttons)).commit(); show(c, c.getSystemService(AppWidgetManager::class.java), id) }

        /** The sizes the home screen shows this widget in, upright and sideways, in dp. Upright comes first. */
        fun sizes(manager: AppWidgetManager, id: Int): List<SizeF> {
            val o = manager.getAppWidgetOptions(id)
            val exact = o.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java).orEmpty().filter { it.width > 0 && it.height > 0 }
            if (exact.isNotEmpty()) return exact.distinct().sortedBy { it.width }.take(16)
            fun n(key: String) = o.getInt(key, 0).toFloat()
            return listOf(SizeF(n(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), n(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)), SizeF(n(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH), n(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)))
                .filter { it.width > 0 && it.height > 0 }.distinct().ifEmpty { listOf(SizeF(300f, 70f)) }
        }

        fun show(c: Context, manager: AppWidgetManager, id: Int) {
            val b = buttons(c, id)
            manager.updateAppWidget(id, RemoteViews(sizes(manager, id).associateWith { views(c, WidgetPlan.rows(b, it.width, it.height)) }))
        }

        fun views(c: Context, rows: List<List<WidgetButton?>>) = RemoteViews(c.packageName, R.layout.widget_quick).apply {
            removeAllViews(android.R.id.background)
            rows.forEach { row ->
                addView(android.R.id.background, RemoteViews(c.packageName, R.layout.widget_row).apply {
                    row.forEach { b -> addView(R.id.widget_row, RemoteViews(c.packageName, R.layout.widget_button).apply {
                        if (b != null) { setImageViewResource(R.id.widget_icon, b.icon()); setTextViewText(R.id.widget_label, b.label); setContentDescription(R.id.widget_button, b.label); setOnClickPendingIntent(R.id.widget_button, tap(c, b)) }
                    }) }
                })
            }
        }

        private fun tap(c: Context, b: WidgetButton): PendingIntent {
            fun log(type: IntakeType) = PendingIntent.getBroadcast(c, 0, ActionReceiver.intent(c, ActionReceiver.LOG_DRINK, type.name), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            fun page(p: Screen, new: String? = null) = Notifications.screen(c, Intent(c, MainActivity::class.java).putExtra(MainActivity.PAGE, p.name).apply { if (new != null) putExtra(MainActivity.NEW, new) }, "widget-${b.name}")
            return when (b) {
                WidgetButton.NOTE -> Notifications.screen(c, Intent(c, QuickNoteActivity::class.java), "widget-note")
                WidgetButton.VOICE -> Notifications.screen(c, Intent(c, VoiceActivity::class.java), "widget-voice")
                WidgetButton.CHECK_IN -> Notifications.screen(c, Intent(c, CheckInActivity::class.java), "widget-check-in")
                WidgetButton.TEA -> log(IntakeType.TEA); WidgetButton.COFFEE -> log(IntakeType.COFFEE); WidgetButton.WATER -> log(IntakeType.WATER)
                WidgetButton.PHOTO -> page(Screen.NOTES, "photo"); WidgetButton.TASK -> page(Screen.TASKS, "task")
                WidgetButton.FEELING, WidgetButton.HOME -> page(Screen.HOME); WidgetButton.NAP -> page(Screen.NAP); WidgetButton.GOALS -> page(Screen.GOALS); WidgetButton.FOOD -> page(Screen.FOOD)
            }
        }
    }
}
