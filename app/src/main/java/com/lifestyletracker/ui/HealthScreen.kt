package com.lifestyletracker.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.HealthDay
import com.lifestyletracker.health.HealthReader
import com.lifestyletracker.logic.HealthRules
import com.lifestyletracker.logic.HeartLine
import com.lifestyletracker.prompts.Scheduler
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private fun number(n: Int): String = NumberFormat.getIntegerInstance().format(n)

/** "Updated 2:40 PM", with a hint when newer data may still be on its way. Watch data is never live. */
private fun updated(at: Long?, s: AppSettings): String {
    if (at == null) return "Update time unknown."
    val today = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDate() == LocalDate.now()
    return "Updated ${if (today) clock(at) else dateAndClock(at)}." +
        if (HealthRules.isLate(at, System.currentTimeMillis(), s.healthLateHours)) " Newer data may still be on your watch." else ""
}

@Composable
private fun StepsText(h: HealthDay?, s: AppSettings) {
    val steps = h?.steps
    if (steps == null) { Text("No steps received yet today."); return }
    val left = s.stepGoal - steps
    Text("${number(steps)} of ${number(s.stepGoal)} steps", style = MaterialTheme.typography.titleLarge)
    LinearProgressIndicator(progress = { (steps.toFloat() / s.stepGoal).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
    Text(if (left > 0) "${number(left)} left." else "Goal reached. Well walked.")
    Quiet(updated(h.stepsUpdatedAt, s))
}

/** The short version on Home. */
@Composable
fun HealthCard(s: AppSettings, gear: () -> Unit, open: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    if (!s.healthOn && s.healthCardDone) return
    val days by remember { c.app.repo.dao.healthDays(1) }.collectAsStateWithLifecycle(emptyList())
    LifecycleResumeEffect(s.healthOn) { c.app.scope.launch { runCatching { HealthReader.refresh(c) } }; onPauseOrDispose { } }
    val today = days.firstOrNull { it.day == LocalDate.now().toString() }
    Panel {
        if (s.healthOn) CardTitle("Health and wellbeing", gear) else Title("Health and wellbeing")
        if (!s.healthOn) {
            Text("New: see your steps, sleep and heart rate from your watch, next to the rest of your day.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = open) { Text("Connect") }
                TextButton(onClick = { scope.launch { c.app.repo.updateSettings { it.copy(healthCardDone = true) } } }) { Text("Not now") }
            }
        } else {
            if (s.stepsOn) StepsText(today, s)
            if (s.sleepOn) today?.sleepMin?.let { Text("Slept ${minutesText(it)}") }
            if (s.heartOn && today?.heartLast != null) {
                val start = LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                val half = HeartLine.lastHalfHour(today.heartLine, today.heartLastAt, start)
                if (half != null) Text("Heart rate: ${half.first} on average" + if (half.third - half.second >= 5 * 60_000L) ", ${clock(half.second)} to ${clock(half.third)}" else " at ${clock(half.third)}")
                else Text("Heart rate ${today.heartLast} at ${today.heartLastAt?.let(::clock)}")
                if (HealthRules.isLate(today.heartLastAt, System.currentTimeMillis(), s.healthLateHours)) Quiet("Newer data may still be on your watch.")
            }
            FilledTonalButton(onClick = open) { Text("Open health") }
        }
    }
}

@Composable
fun HealthScreen(s: AppSettings, gear: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val days by remember { c.app.repo.dao.healthDays(14) }.collectAsStateWithLifecycle(emptyList())
    var granted by remember { mutableStateOf(HealthReader.wanted(c).filter { HealthReader.allowed(c, it) }.toSet()) }
    var problem by remember { mutableStateOf(false) }
    var refused by remember { mutableStateOf(false) }
    var guide by remember(s.healthGuideDone) { mutableStateOf(!s.healthGuideDone) }

    fun refresh(back: Long) = scope.launch { problem = !HealthReader.refresh(c, back) }
    val wanted = remember { HealthReader.wanted(c) }
    val shares = remember { HealthReader.samsungShares(c) }
    fun grantedNow() = wanted.filter { HealthReader.allowed(c, it) }.toSet()
    fun set(change: (AppSettings) -> AppSettings) = scope.launch {
        Scheduler.health(c, c.app.repo.updateSettings(change))
        problem = !HealthReader.refresh(c)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answer ->
        granted = grantedNow()
        refused = answer.isNotEmpty() && answer.values.none { it }
        // Each part switches itself on when it is allowed for the first time.
        set { it.copy(stepsOn = it.stepsOn || HealthReader.STEPS in granted, sleepOn = it.sleepOn || HealthReader.SLEEP in granted, heartOn = it.heartOn || HealthReader.HEART in granted,
            vitalsOn = it.vitalsOn || granted.any { p -> p in HealthReader.VITALS },
            // Newly allowed data: read the past 30 days once more.
            healthFillVersion = if (answer.values.any { ok -> ok }) 0 else it.healthFillVersion) }
    }
    LifecycleResumeEffect(Unit) {
        granted = grantedNow()
        refresh(7)
        onPauseOrDispose { }
    }
    val samsungHealth = remember { c.packageManager.getLaunchIntentForPackage(HealthRules.SAMSUNG) }
    var openDay by remember { mutableStateOf<String?>(null) }
    val dataAllowed = granted.any { it != HealthReader.BACKGROUND }
    val today = days.firstOrNull { it.day == LocalDate.now().toString() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        PageTitle("Health", gear)
        if (!HealthReader.available(c)) { Text("This phone doesn't have Health Connect, so this page can't work here."); return@Column }
        if (problem) Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
            Text("Health Connect didn't answer just now. You're seeing the last saved numbers."); FilledTonalButton(onClick = { refresh(1) }) { Text("Try again") }
        }

        if (guide) Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
            Title("Connect your watch data")
            if (samsungHealth == null) Text("1. Let your health app share. In the app that counts your steps or belongs to your watch, look for Health Connect and allow steps, sleep and heart rate.")
            else Text("1. Let Samsung Health share. Open Samsung Health, tap the three dots, then Settings, then Health Connect. Allow steps, sleep and heart rate.")
            if (samsungHealth != null) FilledTonalButton(onClick = { open(c, samsungHealth) }) { Text("Open Samsung Health") }
            Text("2. Let this app read it. I only read, and I never change anything there.")
            if (granted.containsAll(wanted)) Text("✓ This is already allowed.")
            else if (!refused) Button(onClick = { AppLock.expectShortTrip(); ask.launch(wanted.toTypedArray()) }) { Text("Allow reading") }
            else FilledTonalButton(onClick = {
                open(c, Intent("android.health.connect.action.MANAGE_HEALTH_PERMISSIONS").putExtra(Intent.EXTRA_PACKAGE_NAME, c.packageName))
            }) { Text("Allow it in Health Connect") }
            if (dataAllowed && HealthReader.BACKGROUND !in granted) Quiet("\"Access data in the background\" is still off. Without it, the evening reminder uses the numbers from the last time you opened the app.")
            if (samsungHealth != null) Text("3. Avoid double steps. When Samsung Health shares steps, I use only those, because it already combines your phone and watch.")
            Quiet("If another app shows too many steps, open Health Connect, then \"Data sources and priority\", and move Samsung Health to the top.")
            TextButton(onClick = { open(c, Intent("android.health.connect.action.HEALTH_HOME_SETTINGS")) { open(c, Intent(Settings.ACTION_SETTINGS)) } }) { Text("Open Health Connect") }
            if (dataAllowed) Button(onClick = { guide = false; set { it.copy(healthGuideDone = true) } }) { Text("I've done this") }
        }

        if (!guide && dataAllowed && !granted.containsAll(wanted)) Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
            Title("More from your watch")
            Text("Still switched off: " + wanted.filter { it !in granted }.joinToString { HealthReader.VITALS[it] ?: when (it) { HealthReader.STEPS -> "steps"; HealthReader.SLEEP -> "sleep"; HealthReader.HEART -> "heart rate"; else -> "background access" } } + ".")
            if (!refused) Button(onClick = { AppLock.expectShortTrip(); ask.launch(wanted.toTypedArray()) }) { Text("Allow") }
            else FilledTonalButton(onClick = { open(c, Intent("android.health.connect.action.MANAGE_HEALTH_PERMISSIONS").putExtra(Intent.EXTRA_PACKAGE_NAME, c.packageName)) }) { Text("Allow it in Health Connect") }
            Quiet("In Samsung Health, under Settings and Health Connect, these must be allowed too.")
        }

        if (s.stepsOn && !s.stepGoalChosen) Panel(color = MaterialTheme.colorScheme.primaryContainer) {
            Title("What's your daily step goal?")
            NumberRow("Goal", s.stepGoal, "steps", 500..50_000) { v -> set { it.copy(stepGoal = v, stepGoalChosen = true) } }
            Button(onClick = { set { it.copy(stepGoalChosen = true) } }) { Text("Use ${number(s.stepGoal)}") }
        }

        if (s.stepsOn) Panel { Title("Steps today"); if (HealthReader.STEPS in granted) StepsText(today, s) else Quiet("Not allowed in Health Connect.") }
        if (s.stepsOn && HealthRules.isLate(today?.stepsUpdatedAt, System.currentTimeMillis(), s.healthLateHours)) samsungHealth?.let { i ->
            FilledTonalButton(onClick = { open(c, i) }) { Text("Open Samsung Health to update") }
        }
        DayDetails(today ?: HealthDay(LocalDate.now().toString()), s, granted, isToday = true)

        val past = days.filter { it.day != LocalDate.now().toString() }
        if (past.isNotEmpty()) Panel {
            Title("Earlier days")
            Quiet("Tap a day for the details.")
            past.forEach { d ->
                Row(Modifier.fillMaxWidth().clickable { openDay = if (openDay == d.day) null else d.day }.padding(vertical = 4.dp), Arrangement.spacedBy(12.dp), Alignment.Top) {
                    Text(LocalDate.parse(d.day).format(DateTimeFormatter.ofPattern("EEE d MMM")), Modifier.weight(0.4f))
                    Column(Modifier.weight(0.6f)) {
                        val parts = listOfNotNull(
                            d.steps?.takeIf { s.stepsOn }?.let { "${number(it)} steps" + if (d.stepGoal != null && it >= d.stepGoal) " ✓" else "" },
                            d.sleepMin?.takeIf { s.sleepOn }?.let { "slept ${minutesText(it)}" },
                            d.heartMin?.takeIf { s.heartOn }?.let { "heart rate $it to ${d.heartMax}" },
                        )
                        Text(if (parts.isEmpty()) "No data" else parts.joinToString("\n"))
                    }
                }
                if (openDay == d.day) DayDetails(d, s, granted, isToday = false)
            }
        }

        if (s.heartOn && HealthReader.HEART in granted) DelayPanel(s)
        if (shares != null) {
            val missing = HealthReader.VITALS.filterKeys { it !in shares }.values
            if (missing.isNotEmpty()) Quiet("Samsung Health on this phone doesn't share these with other apps: ${missing.joinToString()}. Its sleep score and stress level aren't shared either.")
        }
        Quiet("This is not a medical feature. Numbers come from your watch and phone, and can be wrong or late.")
    }
}

/** Sleep, heart rate and the other vitals of one day. */
@Composable
private fun DayDetails(d: HealthDay, s: AppSettings, granted: Set<String>, isToday: Boolean) {
    if (s.sleepOn) Panel {
        Title(if (isToday) "Last night's sleep" else "Sleep")
        if (HealthReader.SLEEP !in granted) Quiet("Not allowed in Health Connect.")
        else if (d.sleepMin == null) Text(if (isToday) "No sleep received yet for last night." else "No sleep recorded.")
        else {
            Text(minutesText(d.sleepMin), style = MaterialTheme.typography.titleLarge)
            if (d.sleepFrom != null && d.sleepTo != null) Text("From ${clock(d.sleepFrom)} to ${clock(d.sleepTo)}.")
            if (d.awakeMin != null) {
                val inBed = d.sleepMin + d.awakeMin
                if (inBed > 0) Text("Quality: asleep ${d.sleepMin * 100 / inBed}% of the time" + when (d.wakeUps) { null, 0 -> ""; 1 -> ", awake once for 5 minutes or more"; else -> ", awake ${d.wakeUps} times for 5 minutes or more" } + ".")
            }
            val stages = listOfNotNull(d.deepMin?.let { "deep" to it }, d.remMin?.let { "REM" to it }, d.lightMin?.let { "light" to it })
            if (stages.isNotEmpty()) Text(stages.joinToString(", ") { (name, min) -> "$name ${minutesText(min)} (${min * 100 / d.sleepMin.coerceAtLeast(1)}%)" }.replaceFirstChar(Char::uppercase))
            if (d.sleepHeartAvg != null) Text("Heart rate asleep: average ${d.sleepHeartAvg}, lowest ${d.sleepHeartMin}")
            if (d.awakeMin != null) Quiet("Worked out from your sleep stages. It isn't Samsung's sleep score, which isn't shared.")
            if (isToday) Quiet("Updated ${d.sleepUpdatedAt?.let(::dateAndClock) ?: "at an unknown time"}.")
        }
    }
    if (s.heartOn) Panel {
        Title(if (isToday) "Heart rate today" else "Heart rate")
        if (HealthReader.HEART !in granted) Quiet("Not allowed in Health Connect.")
        else if (d.heartMin == null) Text(if (isToday) "No heart rate received yet today." else "No heart rate recorded.")
        else {
            if (isToday) d.heartLast?.let { Text("$it beats per minute", style = MaterialTheme.typography.titleLarge) }
            Text("Lowest ${d.heartMin}, highest ${d.heartMax}, average ${d.heartAvg ?: "unknown"}")
            if (d.heartLine != null) HeartChart(HeartLine.decode(d.heartLine))
            if (isToday) Quiet((d.heartLastAt?.let { "Measured at ${clock(it)}." } ?: "") + if (HealthRules.isLate(d.heartLastAt, System.currentTimeMillis(), s.healthLateHours)) " Newer data may still be on your watch." else "")
        }
    }
    val vitals = listOfNotNull(
        d.restingHeart?.let { "Resting heart rate: $it" },
        d.hrvMs?.let { "Heart rate variability (HRV): $it ms" },
        d.oxygenAvg?.let { "Blood oxygen: $it% on average, lowest ${d.oxygenMin}%" },
        d.breathing?.let { "Breathing: $it breaths per minute" },
        d.skinDelta?.let { "Skin temperature: ${if (it > 0) "+" else ""}$it °C from your usual" },
    )
    if (s.vitalsOn && (vitals.isNotEmpty() || isToday)) Panel {
        Title("Other vitals")
        if (vitals.isEmpty()) Text("Nothing received yet today.") else vitals.forEach { Text(it) }
    }
}

/** The day's heart rate, one point for every 5 minutes. Gaps stay gaps. */
@Composable
private fun HeartChart(v: IntArray) {
    val seen = v.filter { it > 0 }
    if (seen.size < 2) return
    val low = seen.min(); val high = seen.max().coerceAtLeast(low + 10)
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Column(Modifier.height(96.dp), Arrangement.SpaceBetween) { Quiet("$high"); Quiet("$low") }
        Canvas(Modifier.weight(1f).height(96.dp).semantics { contentDescription = "Heart rate through the day, from $low to $high" }) {
            fun x(i: Int) = size.width * i / (HeartLine.SLOTS - 1)
            fun y(bpm: Int) = size.height * (high - bpm) / (high - low)
            for (q in 0..4) drawLine(grid, Offset(size.width * q / 4, 0f), Offset(size.width * q / 4, size.height), 1.dp.toPx())
            var last = -1
            for (i in v.indices) if (v[i] > 0) {
                // Up to 15 minutes apart still counts as one line, because the watch often measures every 10 minutes.
                if (last >= 0 && i - last <= 3) drawLine(line, Offset(x(last), y(v[last])), Offset(x(i), y(v[i])), 2.dp.toPx(), StrokeCap.Round)
                else drawCircle(line, 1.5.dp.toPx(), Offset(x(i), y(v[i])))
                last = i
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 32.dp), Arrangement.SpaceBetween) { listOf("12 AM", "6 AM", "12 PM", "6 PM", "12 AM").forEach { Text(it, style = MaterialTheme.typography.labelSmall) } }
}

/** Shown in Settings, under Health. */
@Composable
fun HealthSettings(s: AppSettings, openHealth: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    fun set(change: (AppSettings) -> AppSettings) = scope.launch { Scheduler.health(c, c.app.repo.updateSettings(change)); HealthReader.refresh(c) }
    if (!s.healthOn) FilledTonalButton(onClick = openHealth) { Text("Connect your watch data") }
    SwitchRow("Steps", null, s.stepsOn) { v -> set { it.copy(stepsOn = v) } }
    if (s.stepsOn) {
        NumberRow("Daily goal", s.stepGoal, "steps", 500..50_000) { v -> set { it.copy(stepGoal = v, stepGoalChosen = true) } }
        SwitchRow("Evening reminder", "At most one a day, and only when you're close", s.stepReminderOn) { v -> set { it.copy(stepReminderOn = v) } }
        if (s.stepReminderOn) {
            TimeRow("Remind me at", s.stepReminderMin) { v -> set { it.copy(stepReminderMin = v) } }
            NumberRow("Only from", s.stepReminderPercent, "% of the goal", 10..99) { v -> set { it.copy(stepReminderPercent = v) } }
        }
    }
    SwitchRow("Sleep", null, s.sleepOn) { v -> set { it.copy(sleepOn = v) } }
    SwitchRow("Heart rate", null, s.heartOn) { v -> set { it.copy(heartOn = v) } }
    if (s.vitalsOn || HealthReader.VITALS.keys.any { HealthReader.allowed(c, it) }) SwitchRow("Other vitals", null, s.vitalsOn) { v -> set { it.copy(vitalsOn = v, healthFillVersion = if (v) 0 else it.healthFillVersion) } }
    if (s.sleepOn) SwitchRow("Naps from the watch", "Shown in Today so far", s.watchNapsOn) { v -> set { it.copy(watchNapsOn = v) } }
    NumberRow("Call data late after", s.healthLateHours, "h", 1..24) { v -> set { it.copy(healthLateHours = v) } }
    FilledTonalButton(onClick = { set { it.copy(healthGuideDone = false) }; openHealth() }) { Text("Show the setup guide") }
    SwitchRow("Say something when I walk a lot", "Needs steps that the phone counts itself", s.walkHintOn) { v -> set { it.copy(walkHintOn = v) } }
    if (s.walkHintOn) NumberRow("A lot means, within an hour", s.walkSteps, "steps", 500..20_000) { v -> set { it.copy(walkSteps = v) } }
}
