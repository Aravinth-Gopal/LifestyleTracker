package com.lifestyletracker.ui

import com.lifestyletracker.logic.Palette
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.lifestyletracker.nap.NapController
import com.lifestyletracker.nap.openQuietAccess
import com.lifestyletracker.widget.WidgetSetupActivity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.CheckInSlot
import com.lifestyletracker.data.ThemeChoice
import com.lifestyletracker.logic.DayClock
import com.lifestyletracker.prompts.Scheduler
import com.lifestyletracker.voice.SideButton
import com.lifestyletracker.widget.QuickWidget
import kotlinx.coroutines.launch

/** Every setting belongs to one of these. The gear on a page opens its own group. */
enum class Group(val title: String, val about: String) {
    FEELINGS("Home, check-ins and feelings", "Questions, check-in times, quotes"),
    GOALS("Goals", "Questions about your goals"),
    TASKS("Tasks and reminders", "Reminders, alarms, calendar"),
    NOTES("Notes, voice and AI", "Photos, recordings, AI models"),
    HEALTH("Health", "Steps, sleep, heart rate"),
    PHONE("Phone use", "App questions, floating button, report"),
    NAPS("Naps", "Lengths, music, alarm, Do Not Disturb"),
    FOOD("Food and drinks", "Cup sizes, caffeine, water"),
    WEEK("Your week", "Sunday look back"),
    QUIET("Quiet hours and interruptions", "When and how often I may ask"),
    WIDGET("Home screen widget", "Choose its icons and their order"),
    SOUNDS("Sounds", "Notification tones, nap alarm"),
    LOOK("Look, lock and battery", "Colours, fingerprint, battery setup"),
    DATA("Your data", "Backup, import, delete"),
    ABOUT("About and feedback", "Version, report a problem"),
}

@Composable
fun SettingsScreen(s: AppSettings, opened: Group?, onOpen: (Group?) -> Unit, go: (Screen) -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    fun set(change: (AppSettings) -> AppSettings) {
        scope.launch { Scheduler.checkIns(c, c.app.repo.updateSettings(change)) }
    }
    val list = rememberLazyListState()
    // Item 0 is the page title. A group opened from a gear moves to the top.
    LaunchedEffect(opened) { if (opened != null) list.animateScrollToItem(opened.ordinal + 1) }

    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Settings", style = MaterialTheme.typography.headlineMedium) }
        items(Group.entries, key = { it.name }) { g ->
            val open = g == opened
            Panel {
                Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable(role = Role.Button, onClickLabel = if (open) "Close" else "Open") { onOpen(if (open) null else g) }, Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(g.title, style = MaterialTheme.typography.titleMedium, color = if (open) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface); if (!open) Quiet(g.about) }
                    Text(if (open) "−" else "+", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                }
                if (open) when (g) {
                    Group.FEELINGS -> {
                        SwitchRow("How are you?", "One tap on Home, any time", s.feelingsOn) { v -> set { it.copy(feelingsOn = v) } }
                        if (s.feelingsOn) SwitchRow("Suggest something afterwards", "A task, music, tea, a nap…", s.tipsOn) { v -> set { it.copy(tipsOn = v) } }
                        SwitchRow("Check-ins", "Questions at the times below", s.checkInsOn) { v -> set { it.copy(checkInsOn = v) } }
                        SwitchRow("Follow-up question", "One extra question after each check-in", s.followUpsOn) { v -> set { it.copy(followUpsOn = v) } }
                        if (s.checkInsOn) { Title("Check-in times")
                        s.slots.forEachIndexed { i, slot ->
                            val quiet = DayClock.isWithin(slot.minuteOfDay, s.quietStartMin, s.quietEndMin)
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    TextButton(onClick = { pickTime(c, slot.minuteOfDay) { m -> set { it.withSlot(i, slot.copy(minuteOfDay = m)) } } }) {
                                        Text(clockOf(slot.minuteOfDay) + if (slot.review) " (review of the day)" else "", style = MaterialTheme.typography.titleMedium)
                                    }
                                    if (quiet && slot.enabled) Quiet("This is inside your quiet hours, so it won't be sent.", Modifier.padding(start = 12.dp))
                                }
                                if (!slot.review && s.slots.size > 1) TextButton(onClick = { set { it.copy(slots = it.slots.filterIndexed { n, _ -> n != i }) } }) { Text("Remove") }
                                Switch(slot.enabled, { v -> set { it.withSlot(i, slot.copy(enabled = v)) } })
                            }
                        }
                        if (s.slots.size < 8) FilledTonalButton(onClick = {
                            pickTime(c, 13 * 60) { m -> set { old -> old.copy(slots = (old.slots + CheckInSlot(m)).sortedBy { it.minuteOfDay }) } }
                        }) { Text("Add a time") }
                        }
                        SwitchRow("Quotes", "At the top of Home and Today", s.quotesOn) { v -> set { it.copy(quotesOn = v) } }
                        if (s.quotesOn) OwnQuotes(s) { l -> set { it.copy(ownQuotes = l) } }
                    }
                    Group.GOALS -> {
                        SwitchRow("Goals", "Shown on Home, with a question at the time you chose", s.goalsOn) { v -> scope.launch { val new = c.app.repo.updateSettings { it.copy(goalsOn = v) }; c.app.repo.dao.allGoals().forEach { g -> Scheduler.goal(c, g, new) } } }
                        FilledTonalButton(onClick = { go(Screen.GOALS) }) { Text("Open your goals") }
                    }
                    Group.SOUNDS -> SoundSettings()
                    Group.TASKS -> {
                        SwitchRow("Tasks", null, s.tasksOn) { v -> set { it.copy(tasksOn = v) } }
                        SwitchRow("Reminders", "For tasks with a time, also in quiet hours", s.remindersOn) { v -> set { it.copy(remindersOn = v) } }
                        TimeRow("Reminder for a day without a time", s.reminderDefaultMin) { v -> set { it.copy(reminderDefaultMin = v) } }
                        NumberRow("\"In … min\" on a reminder", s.reminderSnoozeMin, "min", 1..240) { v -> set { it.copy(reminderSnoozeMin = v) } }
                        SwitchRow("Offer a task", "After a check-in, when your energy is high", s.taskOffersOn) { v -> set { it.copy(taskOffersOn = v) } }
                        if (s.taskOffersOn) NumberRow("Offer a task from energy", s.taskOfferEnergy, "of 5", 1..5) { v -> set { it.copy(taskOfferEnergy = v) } }
                        NumberRow("\"Later\" means", s.laterHours, "h", 1..12) { v -> set { it.copy(laterHours = v) } }
                        SwitchRow("Alarms from my notes", "Sent to your Clock app when you tap Set alarm", s.alarmsOn) { v -> set { it.copy(alarmsOn = v) } }
                        SwitchRow("Calendar events from my notes", "Opened in your calendar app, where you tap Save", s.calendarOn) { v -> set { it.copy(calendarOn = v) } }
                    }
                    Group.NOTES -> {
                        SwitchRow("Notes", null, s.notesOn) { v -> set { it.copy(notesOn = v) } }
                        SwitchRow("Photos in notes", "Take or pick a photo, then crop and turn it", s.photosOn) { v -> set { it.copy(photosOn = v) } }
                        SwitchRow("Find things in my notes", "Suggests tasks, activities, alarms and events. Nothing is added without your tap.", s.suggestOn) { v -> set { it.copy(suggestOn = v) } }
                        VoiceSettings(s)
                        if (s.voiceOn) SideButtonRow()
                        FilledTonalButton(onClick = { go(Screen.VOICE) }) { Text("AI models, recordings and photo test") }
                    }
                    Group.HEALTH -> HealthSettings(s) { go(Screen.HEALTH) }
                    Group.PHONE -> PhoneSettings(s)
                    Group.NAPS -> {
                        SwitchRow("Naps", null, s.napsOn) { v -> set { it.copy(napsOn = v) } }
                        SwitchRow("Offer a nap", "When your energy is low", s.napOffersOn) { v -> set { it.copy(napOffersOn = v) } }
                        if (s.napOffersOn) NumberRow("Offer a nap up to energy", s.napOfferEnergy, "of 5", 1..5) { v -> set { it.copy(napOfferEnergy = v) } }
                        NapQuietRow(s) { v -> set { it.copy(napQuiet = v, napQuietAsked = true) } }
                        s.napOptions.forEachIndexed { i, m ->
                            NumberRow("Nap choice ${i + 1}", m, "min", 1..180) { v -> set { it.copy(napOptions = it.napOptions.mapIndexed { n, old -> if (n == i) v else old }) } }
                        }
                        NumberRow("Music fades out over", s.napFadeSec, "s", 1..120) { v -> set { it.copy(napFadeSec = v) } }
                        NumberRow("\"More minutes\" after a nap", s.snoozeMin, "min", 1..30) { v -> set { it.copy(snoozeMin = v) } }
                        NumberRow("Alarm rings for up to", s.alarmRingMin, "min", 1..60) { v -> set { it.copy(alarmRingMin = v) } }
                        if (s.tracks.isNotEmpty()) {
                            Quiet("Nap music")
                            s.tracks.forEach { t ->
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Text(t.name, Modifier.weight(1f))
                                    TextButton(onClick = { set { old -> old.copy(tracks = old.tracks - t, lastTrackUri = old.lastTrackUri.takeIf { it != t.uri }) } }) { Text("Remove") }
                                }
                            }
                        }
                    }
                    Group.FOOD -> {
                        SwitchRow("Food and drinks", null, s.foodOn) { v -> set { it.copy(foodOn = v) } }
                        SwitchRow("Remind me on Home to drink water", "Only on the Home page, never as a notification", s.waterOn) { v -> set { it.copy(waterOn = v, waterHiddenUntil = 0) } }
                        if (s.waterOn) NumberRow("After this long without water", s.waterHours, "h", 1..12) { v -> set { it.copy(waterHours = v, waterHiddenUntil = 0) } }
                        Quiet("Caffeine depends on how a drink is made. These are rough estimates, so adjust them to your cup.")
                        NumberRow("Tea", s.teaMl, "ml", 10..1000) { v -> set { it.copy(teaMl = v) } }
                        NumberRow("Caffeine per tea (estimate)", s.teaMg, "mg", 0..500) { v -> set { it.copy(teaMg = v) } }
                        NumberRow("Coffee", s.coffeeMl, "ml", 10..1000) { v -> set { it.copy(coffeeMl = v) } }
                        NumberRow("Caffeine per coffee (estimate)", s.coffeeMg, "mg", 0..500) { v -> set { it.copy(coffeeMg = v) } }
                        NumberRow("Water", s.waterMl, "ml", 10..2000) { v -> set { it.copy(waterMl = v) } }
                    }
                    Group.WEEK -> WeekSettings(s)
                    Group.QUIET -> {
                        TimeRow("Quiet hours start", s.quietStartMin) { v -> set { it.copy(quietStartMin = v) } }
                        TimeRow("Quiet hours end", s.quietEndMin) { v -> set { it.copy(quietEndMin = v) } }
                        if (s.quietStartMin == s.quietEndMin) Quiet("Both times are the same, so there are no quiet hours.")
                        NumberRow("Time between questions", s.minGapMin, "min", 0..240) { v -> set { it.copy(minGapMin = v) } }
                        NumberRow("Most questions in a day", s.maxPromptsPerDay, "", 1..20) { v -> set { it.copy(maxPromptsPerDay = v) } }
                        NumberRow("A question waits for an answer", s.promptWaitMin, "min", 10..240) { v -> set { it.copy(promptWaitMin = v) } }
                        TimeRow("A new day starts at", s.dayStartMin) { v -> set { it.copy(dayStartMin = v) } }
                    }
                    Group.LOOK -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeChoice.entries.forEach { t ->
                                FilterChip(s.theme == t, { set { it.copy(theme = t) } }, { Text(when (t) { ThemeChoice.SYSTEM -> "Like the phone"; ThemeChoice.LIGHT -> "Light"; ThemeChoice.DARK -> "Dark" }) })
                            }
                        }
                        Title("Colours")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Palette.entries.forEach { p -> FilterChip(s.palette == p, { set { it.copy(palette = p) } }, { Text(p.label) }, leadingIcon = { Box(Modifier.size(18.dp).background(swatch(p), CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)) }) }
                        }
                        if (s.palette.alwaysDark) Quiet("Black is always dark. On an OLED screen, black pixels are switched off, which saves some battery and is gentle at night.")
                        SwitchRow("Fingerprint or PIN lock", "For everything you've saved. Adding a quick note, drink or check-in stays open.", s.appLockOn) { v -> set { it.copy(appLockOn = v) } }
                        NumberRow("Lock after leaving for", s.lockAfterMin, "min", 0..60) { v -> set { it.copy(lockAfterMin = v) } }
                        FilledTonalButton(onClick = { go(Screen.BATTERY) }) { Text("Battery setup") }
                    }
                    Group.WIDGET -> WidgetSettings()
                    Group.DATA -> DataPanel()
                    Group.ABOUT -> AboutPanel()
                }
            }
        }
        item { Quiet("This app has no internet permission. What you write stays on this phone, unless you export it.") }
    }
}

/** Android decides what the side button does, so the user has to choose this app there once. */
@Composable
private fun SideButtonRow() {
    val c = LocalContext.current
    var on by remember { mutableStateOf(SideButton.offered(c)) }
    var chosen by remember { mutableStateOf(SideButton.chosen(c)) }
    LifecycleResumeEffect(Unit) { chosen = SideButton.chosen(c); onPauseOrDispose { } }
    SwitchRow("Hold the side button to record", "Switch this on first, or your phone won't list LifestyleTracker as an assistant. It takes the place of Gemini or Bixby on the power button.", on) { v -> SideButton.offer(c, v); on = v }
    if (on) {
        if (chosen) Text("✓ Ready. Hold the power button to try it.")
        else {
            Text("Step 2: tap below, then Digital assistant app, and choose LifestyleTracker voice note. If it isn't there yet, close the phone's settings and open them again.")
            FilledTonalButton(onClick = { open(c, Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS)) { open(c, Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) } }) { Text("Open the setting") }
            if (onSamsung) Quiet("On Samsung, also check Settings, Advanced features, Side button: press and hold should open the digital assistant.")
        }
    } else if (chosen) Quiet("Choose your old assistant again in the phone's settings, under Default apps.")
}

@Composable
private fun OwnQuotes(s: AppSettings, save: (List<String>) -> Unit) {
    var open by remember { mutableStateOf(false) }
    FilledTonalButton(onClick = { open = true }) { Text(if (s.ownQuotes.isEmpty()) "Add your own lines" else "Your own lines (${s.ownQuotes.size})") }
    if (open) {
        var text by remember { mutableStateOf(s.ownQuotes.joinToString("\n")) }
        AlertDialog(onDismissRequest = { open = false }, title = { Text("Your own lines") },
            text = { OutlinedTextField(text, { text = it.take(5000) }, label = { Text("One on each line") }, minLines = 4) },
            confirmButton = { TextButton(onClick = { save(text.lines().map { it.trim().take(200) }.filter { it.isNotEmpty() }); open = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } })
    }
}

@Composable
private fun NapQuietRow(s: AppSettings, onChange: (Boolean) -> Unit) {
    val c = LocalContext.current
    var allowed by remember { mutableStateOf(NapController.canBeQuiet(c)) }
    LifecycleResumeEffect(Unit) { allowed = NapController.canBeQuiet(c); onPauseOrDispose { } }
    SwitchRow("Do Not Disturb during naps", "Your nap alarm still rings", s.napQuiet, onChange)
    if (s.napQuiet && !allowed) FilledTonalButton(onClick = { AppLock.expectShortTrip(); openQuietAccess(c) }) { Text("Allow Do Not Disturb") }
}

/** Widgets that are on the home screen now, and a button for a new one. */
@Composable
private fun WidgetSettings() {
    val c = LocalContext.current
    val widgets = c.getSystemService(AppWidgetManager::class.java)
    val name = ComponentName(c, QuickWidget::class.java)
    var ids by remember { mutableStateOf(widgets.getAppWidgetIds(name).toList()) }
    LifecycleResumeEffect(Unit) { ids = widgets.getAppWidgetIds(name).toList(); onPauseOrDispose { } }
    ids.forEachIndexed { i, id -> FilledTonalButton(onClick = { c.startActivity(WidgetSetupActivity.intent(c, id)) }) { Text(if (ids.size == 1) "Choose icons" else "Choose icons for widget ${i + 1}") } }
    Quiet(if (ids.isEmpty()) "Add it first, then choose its icons here." else "To change the size, hold the widget on your home screen and drag its edges.")
    if (widgets.isRequestPinAppWidgetSupported) FilledTonalButton(onClick = { widgets.requestPinAppWidget(name, null, null) }) { Text(if (ids.isEmpty()) "Add the home screen widget" else "Add another widget") }
}

private fun AppSettings.withSlot(i: Int, slot: CheckInSlot) = copy(slots = slots.mapIndexed { n, old -> if (n == i) slot else old })

@Composable
fun SwitchRow(title: String, detail: String?, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Switch, onValueChange = onChange),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) { Text(title); if (detail != null) Quiet(detail) }
    Switch(on, null)
}

@Composable
private fun ValueRow(title: String, value: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Text(title, Modifier.weight(1f))
    Text(value, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
}

@Composable
fun TimeRow(title: String, minuteOfDay: Int, onChange: (Int) -> Unit) {
    val c = LocalContext.current
    ValueRow(title, clockOf(minuteOfDay)) { pickTime(c, minuteOfDay, onChange) }
}

@Composable
fun NumberRow(title: String, value: Int, unit: String, allowed: IntRange, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ValueRow(title, "$value $unit".trim()) { open = true }
    if (open) {
        var text by remember { mutableStateOf("$value") }
        val number = text.toIntOrNull()?.takeIf { it in allowed }
        AlertDialog(
            onDismissRequest = { open = false }, title = { Text(title) },
            text = {
                OutlinedTextField(text, { text = it.filter(Char::isDigit).take(5) }, singleLine = true, isError = number == null,
                    label = { Text("${allowed.first} to ${allowed.last} $unit".trim()) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            },
            confirmButton = { TextButton(enabled = number != null, onClick = { onChange(number!!); open = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        )
    }
}
