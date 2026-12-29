package com.lifestyletracker.ui

import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.health.HealthReader
import com.lifestyletracker.logic.HeartDelay
import com.lifestyletracker.logic.PastDelay
import com.lifestyletracker.prompts.Scheduler
import kotlinx.coroutines.launch

private fun pastText(p: PastDelay) =
    "Half arrived within ${minutesText(p.halfMin)}, and 9 out of 10 within ${minutesText(p.mostMin)}."

/** Shows how late the watch's heart rate arrives. A stress check only makes sense when that is quick enough. */
@Composable
fun DelayPanel(s: AppSettings) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<HealthReader.Delays?>(null) }
    val now = System.currentTimeMillis()
    val running = s.heartLooksUntil > now

    Panel {
        Title("How late is your watch?")
        Text("A stress check only helps if your heart rate reaches this phone quickly. Here you can measure that. I use only the times, never the heart rate itself.")
        Button(enabled = !busy, onClick = {
            busy = true
            scope.launch { val d = HealthReader.delays(c); found = d; failed = d == null; busy = false }
        }) { Text(if (busy) "Checking…" else if (found == null) "Check now" else "Check again") }
        if (failed) Text("Health Connect didn't answer just now. Please try again in a moment.")
        found?.let { d ->
            Text(d.newest?.let { "Newest heart rate: measured ${dateAndClock(it)}, ${minutesText(((System.currentTimeMillis() - it) / 60_000).toInt().coerceAtLeast(0))} ago." } ?: "No heart rate in the last 7 days.")
            val p = d.past
            if (p == null) Text("Past days: not enough data yet.")
            else {
                Text("Past days: ${p.entries} ${if (p.entries == 1) "entry" else "entries"} on ${p.days} ${if (p.days == 1) "day" else "days"}. ${pastText(p)}")
                Quiet("One entry usually covers ${minutesText(p.spanMin)}. It can really have been quicker, because Samsung Health may save an entry again later.")
            }
            d.looks?.let { l ->
                Text("24-hour check: your newest heart rate was at most ${HeartDelay.FRESH} min old in ${l.fresh} of ${l.looks} looks, and at most ${HeartDelay.USABLE} min old in ${l.usable} of ${l.looks}." +
                    (l.halfMin?.let { " Usually about ${minutesText(it)} old." } ?: ""))
                if (l.notMeasuring > 0) Quiet("Left out: ${l.notMeasuring}, because no heart rate was measured around then, or it hasn't arrived yet.")
            }
            Text(d.steps?.let { "Phone's own steps: ${it.entries} short entries. ${pastText(it)}" } ?: "Phone's own steps: none found, so I couldn't tell whether you were sitting still.")
        }
        if (running) {
            Text("The 24-hour check is running until ${dateAndClock(s.heartLooksUntil)}. Looks so far: ${HeartDelay.read(s.heartLooks).size}.")
            FilledTonalButton(onClick = { scope.launch { Scheduler.heartLook(c, c.app.repo.updateSettings { it.copy(heartLooksUntil = 0) }) } }) { Text("Stop the 24-hour check") }
        } else {
            FilledTonalButton(onClick = {
                scope.launch {
                    Scheduler.heartLook(c, c.app.repo.updateSettings { it.copy(heartLooksUntil = System.currentTimeMillis() + 86_400_000L, heartLooks = "") })
                    HealthReader.look(c)
                }
            }) { Text("Start a 24-hour check") }
            Quiet("It looks every 15 minutes for one day, then stops by itself. It uses a little battery. Times in your quiet hours don't count.")
        }
    }
}
