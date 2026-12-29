package com.lifestyletracker.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val zone: ZoneId get() = ZoneId.systemDefault()
fun clock(at: Long): String = DateTimeFormatter.ofPattern("h:mm a").withZone(zone).format(Instant.ofEpochMilli(at))
fun dateAndClock(at: Long): String = DateTimeFormatter.ofPattern("d MMM, h:mm a").withZone(zone).format(Instant.ofEpochMilli(at))
fun clockOf(minuteOfDay: Int): String =
    java.time.LocalTime.of(minuteOfDay / 60 % 24, minuteOfDay % 60).format(DateTimeFormatter.ofPattern("h:mm a"))

fun minutesText(min: Int): String = when {
    min < 60 -> "$min min"
    min % 60 == 0 -> "${min / 60} h"
    else -> "${min / 60} h ${min % 60} min"
}

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable ColumnScope.() -> Unit,
) = Card(
    modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
    colors = CardDefaults.cardColors(containerColor = color, contentColor = MaterialTheme.colorScheme.onSurface),
) { Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp), content = content) }

/** The name of a page, with its own settings one tap away. */
@Composable
fun PageTitle(text: String, settings: (() -> Unit)? = null, more: @Composable () -> Unit = { }) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
    more()
    if (settings != null) Gear(text, settings)
}

@Composable
fun Gear(of: String, open: () -> Unit) = androidx.compose.material3.IconButton(onClick = open, modifier = Modifier.heightIn(max = 40.dp)) {
    androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(com.lifestyletracker.R.drawable.ic_settings), "Settings for $of", tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A card title with its own settings. */
@Composable
fun CardTitle(text: String, settings: () -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Title(text) }; Gear(text, settings) }

/** The date, the day and a line that changes through the day. */
@Composable
fun DayHeader(day: java.time.LocalDate, now: Long, s: com.lifestyletracker.data.AppSettings, page: Int) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(day.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")), style = MaterialTheme.typography.headlineMedium)
    if (s.quotesOn) Text(com.lifestyletracker.logic.Quotes.at(now, s.ownQuotes, page), style = MaterialTheme.typography.bodyMedium, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun Title(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

@Composable
fun Quiet(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Five equal buttons, 1 to 5. */
@Composable
fun Scale(selected: Int?, low: String, high: String, onPick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            for (n in 1..5) {
                val on = n == selected
                FilledTonalButton(
                    onClick = { onPick(n) },
                    modifier = Modifier.weight(1f).heightIn(min = 60.dp).semantics {
                        contentDescription = "$n of 5" + if (n == 1) ", $low" else if (n == 5) ", $high" else ""
                    },
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                        contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                ) { Text("$n", style = MaterialTheme.typography.titleLarge) }
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Quiet(low); Quiet(high) }
    }
}

@Composable
fun Confirm(title: String, text: String, yes: String, onYes: () -> Unit, onNo: () -> Unit) = AlertDialog(
    onDismissRequest = onNo, title = { Text(title) }, text = { Text(text) },
    confirmButton = { TextButton(onClick = onYes) { Text(yes) } },
    dismissButton = { TextButton(onClick = onNo) { Text("Cancel") } },
)

fun pickTime(c: Context, minuteOfDay: Int, onPicked: (Int) -> Unit) = TimePickerDialog(
    c, { _, h, m -> onPicked(h * 60 + m) }, minuteOfDay / 60 % 24, minuteOfDay % 60, DateFormat.is24HourFormat(c),
).show()

/** Asks for a date, then a time. Never returns a moment in the future. */
fun pickDateTime(c: Context, at: Long, onPicked: (Long) -> Unit) {
    val old = Instant.ofEpochMilli(at).atZone(zone)
    DatePickerDialog(c, { _, y, m, d ->
        pickTime(c, old.hour * 60 + old.minute) { min ->
            val new = java.time.LocalDate.of(y, m + 1, d).atTime(min / 60, min % 60).atZone(zone).toInstant().toEpochMilli()
            onPicked(minOf(new, System.currentTimeMillis()))
        }
    }, old.year, old.monthValue - 1, old.dayOfMonth).apply { datePicker.maxDate = System.currentTimeMillis() }.show()
}
