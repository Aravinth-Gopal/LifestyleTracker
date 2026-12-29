package com.lifestyletracker.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.logic.DayClock
import com.lifestyletracker.logic.UsualUse
import com.lifestyletracker.phone.AppChoice
import com.lifestyletracker.phone.PhoneService
import com.lifestyletracker.phone.PhoneUsage
import com.lifestyletracker.prompts.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun useTime(ms: Long) = if (ms < 60_000) "under 1 min" else minutesText((ms / 60_000).toInt())
private fun opens(n: Int) = if (n == 1) "opened once" else "opened $n times"

/** The short version on Home. */
@Composable
fun PhoneCard(s: AppSettings, day: LocalDate, from: Long, now: Long, gear: () -> Unit, open: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val list by remember(day) { c.app.repo.dao.appDay(day.toString()) }.collectAsStateWithLifecycle(emptyList())
    val before by remember(day) { c.app.repo.dao.phoneDaysBefore(day.toString()) }.collectAsStateWithLifecycle(emptyList())
    LifecycleResumeEffect(s.reportOn) { c.app.scope.launch { runCatching { PhoneUsage.saveRecentDays(c) } }; onPauseOrDispose { } }
    val anyOn = s.reportOn || s.sessionsOn || s.bubbleOn
    if (!anyOn && s.phoneCardDone) return
    Panel {
        if (anyOn) CardTitle("Phone use", gear) else Title("Phone use")
        if (!anyOn) {
            Text("New: see where your screen time goes, get a nudge in long app sessions, and jot notes from a floating button.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = gear) { Text("Set it up") }
                TextButton(onClick = { scope.launch { c.app.repo.updateSettings { it.copy(phoneCardDone = true) } } }) { Text("Not now") }
            }
        } else {
            if (s.reportOn) {
                val total = list.sumOf { it.ms }
                if (list.isEmpty()) Text("Nothing counted yet today.")
                else {
                    Text("${useTime(total)} so far", style = MaterialTheme.typography.titleLarge)
                    val more = UsualUse.difference(total, before.map { it.list() }, now - from)
                    Quiet(when {
                        more == null -> "After ${UsualUse.DAYS_NEEDED} full days, I'll compare this with your usual."
                        kotlin.math.abs(more) < 5 * 60_000L -> "About your usual by this time."
                        else -> "${useTime(kotlin.math.abs(more))} ${if (more > 0) "more" else "less"} than usual by this time."
                    })
                    list.take(3).forEach { a -> Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(a.label, Modifier.weight(1f)); Text(useTime(a.ms), color = MaterialTheme.colorScheme.primary) } }
                }
            }
            if (s.reportOn) FilledTonalButton(onClick = open) { Text("See all apps") }
        }
    }
}

@Composable
fun PhoneScreen(s: AppSettings, gear: () -> Unit) {
    val c = LocalContext.current
    val dao = c.app.repo.dao
    var usage by remember { mutableStateOf(PhoneUsage.allowed(c)) }
    val today = remember { DayClock.dayOf(System.currentTimeMillis(), s.dayStartMin, ZoneId.systemDefault()) }
    var day by remember { mutableStateOf(today) }
    val list by remember(day) { dao.appDay(day.toString()) }.collectAsStateWithLifecycle(emptyList())
    val days by remember { dao.appDays() }.collectAsStateWithLifecycle(emptyList())

    LifecycleResumeEffect(Unit) {
        usage = PhoneUsage.allowed(c)
        c.app.scope.launch { runCatching { PhoneService.sync(c); PhoneUsage.saveRecentDays(c) } }
        onPauseOrDispose { }
    }
    val pkg = Uri.parse("package:${c.packageName}")
    val help = "If the switch there is greyed out: open this app's settings page, tap the three dots, then \"Allow restricted settings\"."

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageTitle("Phone use", gear) }

        if (!usage) item { Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
            Title("Allow \"Usage access\"")
            Text("The daily report and the app questions need it. It shows me which app is open and for how long, never what's inside.")
            Button(onClick = { open(c, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, pkg)) { open(c, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } }) { Text("Open the setting") }
            Quiet("Find this app in the list and switch it on. $help")
        } }
        if (!s.reportOn) item { Panel { Text("Counting is switched off, so there is nothing new here."); FilledTonalButton(onClick = gear) { Text("Open its settings") } } }

        if (s.reportOn || days.isNotEmpty()) {
            item { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                val first = days.firstOrNull()?.let(LocalDate::parse) ?: today
                TextButton(enabled = day > first, onClick = { day = day.minusDays(1) }) { Text("Earlier") }
                Text(if (day == today) "Today so far" else day.format(DateTimeFormatter.ofPattern("EEE, d MMM")), style = MaterialTheme.typography.titleLarge)
                TextButton(enabled = day < today, onClick = { day = day.plusDays(1) }) { Text("Later") }
            } }
            if (list.isEmpty()) item { Quiet("Nothing counted for this day.") }
            else item { Quiet("${useTime(list.sumOf { it.ms })} in ${list.size} app${if (list.size == 1) "" else "s"}. A day starts at ${clockOf(s.dayStartMin)}.") }
            val most = list.maxOfOrNull { it.ms }?.coerceAtLeast(1) ?: 1
            items(list, key = { it.pkg }) { a ->
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text(a.label, Modifier.weight(1f)); Text(useTime(a.ms), color = MaterialTheme.colorScheme.primary)
                    }
                    LinearProgressIndicator(progress = { a.ms.toFloat() / most }, modifier = Modifier.fillMaxWidth())
                    Quiet(opens(a.opens))
                }
            }
        }
    }
}

@Composable
private fun AppChooser(chosen: List<String>, close: () -> Unit, save: (List<String>) -> Unit) {
    val c = LocalContext.current
    var apps by remember { mutableStateOf<List<AppChoice>?>(null) }
    var picked by remember { mutableStateOf(chosen.toSet()) }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) { PhoneUsage.installedApps(c) }.sortedBy { it.pkg !in chosen } // chosen ones first
    }
    AlertDialog(
        onDismissRequest = close, title = { Text("Apps to watch") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(apps.orEmpty(), key = { it.pkg }) { a ->
                    val on = a.pkg in picked
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Checkbox) { picked = if (it) picked + a.pkg else picked - a.pkg },
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Checkbox(on, null); Text(a.label) }
                }
            }
        },
        confirmButton = { TextButton(enabled = apps != null, onClick = { save(picked.sorted()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

/** Shown in Settings, under Phone use. */
@Composable
fun PhoneSettings(s: AppSettings) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var usage by remember { mutableStateOf(PhoneUsage.allowed(c)) }
    var overlay by remember { mutableStateOf(Settings.canDrawOverlays(c)) }
    var choosing by remember { mutableStateOf(false) }
    fun set(change: (AppSettings) -> AppSettings) {
        scope.launch {
            Scheduler.report(c, c.app.repo.updateSettings(change))
            PhoneService.sync(c)
            PhoneUsage.saveRecentDays(c)
        }
    }
    LifecycleResumeEffect(Unit) {
        usage = PhoneUsage.allowed(c); overlay = Settings.canDrawOverlays(c)
        c.app.scope.launch { runCatching { PhoneService.sync(c); PhoneUsage.saveRecentDays(c) } }
        onPauseOrDispose { }
    }
    val pkg = Uri.parse("package:${c.packageName}")
    val help = "If the switch there is greyed out: open this app's settings page, tap the three dots, then \"Allow restricted settings\"."
    if (!usage && (s.reportOn || s.sessionsOn)) Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
        Title("Allow \"Usage access\"")
        Text("The daily report and the app questions need it. It shows me which app is open and for how long, never what's inside.")
        Button(onClick = { open(c, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, pkg)) { open(c, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } }) { Text("Open the setting") }
        Quiet("Find this app in the list and switch it on. $help")
    }
    if (!overlay && s.bubbleOn) Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
        Title("Allow \"Appear on top\"")
        Text("The floating button needs it. App questions use it too; without it they come as notifications.")
        Button(onClick = { open(c, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)) }) { Text("Open the setting") }
        if (usage) Quiet(help)
    }
    Title("App questions")
    SwitchRow("Ask in long app sessions", "\"Are you doing something useful?\"" + if (s.sessionsOn && !usage) " Waiting for Usage access." else "", s.sessionsOn) { v -> set { it.copy(sessionsOn = v) } }
    if (s.sessionsOn) {
        Text(if (s.watched.isEmpty()) "No apps chosen." else s.watched.map { PhoneUsage.label(c, it) }.filter { "." !in it }.sorted().joinToString().ifEmpty { "None of the chosen apps are installed." })
        FilledTonalButton(onClick = { choosing = true }) { Text("Choose apps") }
        NumberRow("Ask after", s.sessionAskMin, "min", 1..240) { v -> set { it.copy(sessionAskMin = v) } }
        NumberRow("After \"Carry on\", ask every", s.sessionRepeatMin, "min", 1..240) { v -> set { it.copy(sessionRepeatMin = v) } }
        NumberRow("A session ends after a break of", s.sessionEndMin, "min", 1..120) { v -> set { it.copy(sessionEndMin = v) } }
        SwitchRow("Also ask in quiet hours", "${clockOf(s.quietStartMin)} to ${clockOf(s.quietEndMin)}", s.sessionInQuietHours) { v -> set { it.copy(sessionInQuietHours = v) } }
        Quiet("Never during calls. These questions don't count towards your daily limit.")
    }

    Title("Floating button")
    SwitchRow("Show the button", "Tap it for a quick note over any app" + if (s.bubbleOn && !overlay) ". Waiting for \"Appear on top\"." else "", s.bubbleOn) { v -> set { it.copy(bubbleOn = v, bubbleHidden = false) } }
    if (s.bubbleOn) {
        if (!s.notesOn) Quiet("Notes are switched off in Settings, so the button stays away.")
        if (s.bubbleHidden) Button(onClick = { set { it.copy(bubbleHidden = false) } }) { Text("Bring the button back") }
        SwitchRow("Hide in full screen", "Such as videos", s.bubbleHideInFullScreen) { v -> set { it.copy(bubbleHideInFullScreen = v) } }
        SwitchRow("Hide in games", if (usage) null else "Needs Usage access", s.bubbleHideInGames) { v -> set { it.copy(bubbleHideInGames = v) } }
        Quiet("To hide it yourself, drag it to the bottom of the screen.")
    }

    Title("End-of-day report")
    SwitchRow("Count my apps and send a report", if (s.reportOn && !usage) "Waiting for Usage access." else null, s.reportOn) { v -> set { it.copy(reportOn = v) } }
    if (s.reportOn) TimeRow("Send it at", s.reportMin) { v -> set { it.copy(reportMin = v) } }
    if (choosing) AppChooser(s.watched, { choosing = false }) { picked -> choosing = false; set { it.copy(watched = picked) } }
}
