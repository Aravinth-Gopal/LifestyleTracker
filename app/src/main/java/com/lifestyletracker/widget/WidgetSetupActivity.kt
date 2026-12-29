package com.lifestyletracker.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AssistChip
import androidx.compose.material3.IconButton
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.lifestyletracker.logic.WidgetButton
import com.lifestyletracker.logic.WidgetPlan
import com.lifestyletracker.ui.AppTheme
import com.lifestyletracker.ui.Panel
import com.lifestyletracker.ui.Question
import com.lifestyletracker.ui.Quiet
import com.lifestyletracker.ui.Title
import com.lifestyletracker.ui.rememberSettings

/** Choose the buttons of one widget and their order. */
class WidgetSetupActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, result) // Leaving this page while adding a widget means: don't add it.
        if (id !in getSystemService(AppWidgetManager::class.java).getAppWidgetIds(android.content.ComponentName(this, QuickWidget::class.java)).toList()) { finish(); return }
        val old = QuickWidget.buttons(this, id)
        val size = QuickWidget.sizes(getSystemService(AppWidgetManager::class.java), id).first()
        setContent { AppTheme(rememberSettings()) {
            var chosen by rememberSaveable { mutableStateOf(old.joinToString(",") { it.name }) }
            val buttons = chosen.split(',').mapNotNull { n -> WidgetButton.entries.firstOrNull { it.name == n } }
            fun set(l: List<WidgetButton>) { chosen = l.joinToString(",") { it.name } }
            val room = WidgetPlan.room(size.width, size.height)
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(14.dp)) {
                Question("Your widget")
                Quiet("This is how it looks at its size now.")
                Panel { WidgetPlan.rows(buttons, size.width, size.height).forEach { row -> Row(Modifier.fillMaxWidth()) { row.forEach { w -> Column(Modifier.weight(1f).heightIn(min = 52.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                    if (w != null) { Icon(painterResource(w.icon()), null, tint = MaterialTheme.colorScheme.primary); Text(w.label, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
                } } } } }
                if (buttons.size > room) Text("Only the first $room fit at this size. Make the widget larger on your home screen to see all ${buttons.size}.", color = MaterialTheme.colorScheme.error)
                Title("On the widget, in this order")
                buttons.forEachIndexed { i, w -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Icon(painterResource(w.icon()), null, tint = MaterialTheme.colorScheme.primary); Text(w.label, Modifier.weight(1f))
                    IconButton(enabled = i > 0, onClick = { set(buttons.toMutableList().apply { add(i - 1, removeAt(i)) }) }, modifier = Modifier.semantics { contentDescription = "Move ${w.label} up" }) { Text("↑", style = MaterialTheme.typography.titleLarge) }
                    IconButton(enabled = i < buttons.size - 1, onClick = { set(buttons.toMutableList().apply { add(i + 1, removeAt(i)) }) }, modifier = Modifier.semantics { contentDescription = "Move ${w.label} down" }) { Text("↓", style = MaterialTheme.typography.titleLarge) }
                    TextButton(enabled = buttons.size > 1, onClick = { set(buttons - w) }) { Text("Remove") }
                } }
                val rest = WidgetButton.entries - buttons.toSet()
                if (rest.isNotEmpty()) Title("Tap to add")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { rest.forEach { w ->
                    AssistChip({ set(buttons + w) }, { Text(w.label) }, leadingIcon = { Icon(painterResource(w.icon()), null, Modifier.size(18.dp)) })
                } }
                Quiet("To change the size, hold the widget on your home screen and drag its edges. The icons keep their size and move into more rows when there is room.")
                Button(modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), onClick = { QuickWidget.save(this@WidgetSetupActivity, id, buttons); setResult(RESULT_OK, result); finish() }) { Text("Save") }
                TextButton(onClick = { finish() }, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
            }
        } }
    }

    companion object {
        fun intent(c: Context, id: Int): Intent = Intent(c, WidgetSetupActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
    }
}
