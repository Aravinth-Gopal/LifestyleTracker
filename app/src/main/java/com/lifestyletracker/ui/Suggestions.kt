package com.lifestyletracker.ui

import android.app.DatePickerDialog
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.CheckIn
import com.lifestyletracker.data.CheckInKind
import com.lifestyletracker.data.EnergyNeed
import com.lifestyletracker.data.Nap
import com.lifestyletracker.data.Repeat
import com.lifestyletracker.data.Suggestion
import com.lifestyletracker.data.SuggestionKind
import com.lifestyletracker.data.SuggestionState
import com.lifestyletracker.data.TaskItem
import com.lifestyletracker.logic.AlarmRules
import com.lifestyletracker.logic.HealthRules
import com.lifestyletracker.phone.OtherApps
import com.lifestyletracker.prompts.Reminders
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val zone: ZoneId get() = ZoneId.systemDefault()
private fun dateOf(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
fun dayText(at: Long): String = DateTimeFormatter.ofPattern("EEE d MMM").withZone(zone).format(Instant.ofEpochMilli(at))
fun dayAndClock(at: Long): String = "${dayText(at)}, ${clock(at)}"
fun repeatText(r: Repeat) = when (r) { Repeat.NONE -> "Once"; Repeat.DAILY -> "Every day"; Repeat.WEEKDAYS -> "Mon to Fri"; Repeat.WEEKLY -> "Every week" }

/** Asks for a day that isn't over yet. Gives back noon of that day. */
fun pickDay(c: Context, at: Long?, onPicked: (Long) -> Unit) {
    val old = at?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } ?: LocalDate.now()
    DatePickerDialog(c, { _, y, m, d -> onPicked(LocalDate.of(y, m + 1, d).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()) }, old.year, old.monthValue - 1, old.dayOfMonth)
        .apply { datePicker.minDate = System.currentTimeMillis() - 1000 }.show()
}

/** Asks for a day and a time in the future. */
fun pickFuture(c: Context, at: Long?, defaultMin: Int, onPicked: (Long) -> Unit) = pickDay(c, at) { day ->
    val old = at?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
    pickTime(c, old?.let { it.hour * 60 + it.minute } ?: defaultMin) { min ->
        onPicked(Instant.ofEpochMilli(day).atZone(zone).toLocalDate().atTime(min / 60, min % 60).atZone(zone).toInstant().toEpochMilli())
    }
}

/** A choice that also stands out on a coloured card. */
@Composable
private fun Choice(on: Boolean, pick: () -> Unit, label: @Composable () -> Unit) = FilterChip(on, pick, label,
    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primary, selectedLabelColor = MaterialTheme.colorScheme.onPrimary))

/** Something found in a note. Everything can be changed, and nothing happens before a tap. */
@Composable
fun SuggestionCard(x: Suggestion, s: AppSettings) {
    val c = LocalContext.current
    val dao = c.app.repo.dao
    val scope = rememberCoroutineScope()
    var kind by rememberSaveable(x.id) { mutableStateOf(if (x.kind == SuggestionKind.EVENT && !s.calendarOn) SuggestionKind.REMINDER else x.kind) }
    var title by rememberSaveable(x.id) { mutableStateOf(x.title) }
    var at by rememberSaveable(x.id) { mutableStateOf(x.at) }
    var repeat by rememberSaveable(x.id) { mutableStateOf(x.repeat) }
    var minutes by rememberSaveable(x.id) { mutableStateOf(x.minutes) }
    var allDay by rememberSaveable(x.id) { mutableStateOf(!x.hasTime) }
    var energy by rememberSaveable(x.id) { mutableStateOf(x.energy) }
    var mood by rememberSaveable(x.id) { mutableStateOf(x.mood) }
    var planned by rememberSaveable(x.id) { mutableStateOf(false) }
    var changedTime by rememberSaveable(x.id) { mutableStateOf(false) }
    // The Clock and Calendar don't report back. Once one was opened, the card asks how it went.
    var sent by rememberSaveable(x.id) { mutableStateOf(false) }
    var message by rememberSaveable(x.id) { mutableStateOf<String?>(null) }
    var waiting by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    val now = System.currentTimeMillis()
    val wholeDay = kind == SuggestionKind.TASK || (kind == SuggestionKind.EVENT && allDay)
    fun show(t: Long) = if (wholeDay) dayText(t) else dayAndClock(t)
    val choices = x.choices().filter { it > now }.distinctBy(::show)
    val length = minutes ?: 60
    val over = at?.let { if (wholeDay) dateOf(it) < LocalDate.now() else it <= now } == true
    val tooFar = kind == SuggestionKind.WAKE && at?.let { AlarmRules.tooFar(it, repeat, now, zone) } == true

    fun startOver() { sent = false; message = null }
    fun close(state: SuggestionState) = scope.launch { dao.save(x.copy(state = state)) }
    /** Marks it as added. Returns false after a double tap. */
    suspend fun done(said: String, save: suspend () -> Unit = { }): Boolean {
        if (dao.suggestionsOf(x.noteId).none { it.id == x.id && it.state == SuggestionState.OPEN }) return false
        save()
        dao.save(x.copy(kind = kind, title = title.trim().ifEmpty { x.title }, state = SuggestionState.ADDED))
        Toast.makeText(c.applicationContext, said, Toast.LENGTH_LONG).show()
        return true
    }
    fun ring() = at?.let { AlarmRules.rings(it, repeat, System.currentTimeMillis(), zone) }
    fun alarmDone() = "Alarm set. It rings ${ring()?.let(::dayAndClock)}."

    // Back from the Clock app: if the phone shows the alarm now, nobody has to confirm it.
    LifecycleResumeEffect(sent, kind) {
        if (sent && kind == SuggestionKind.WAKE) scope.launch { ring()?.let { if (OtherApps.sawAlarm(c, it)) done(alarmDone()) } }
        onPauseOrDispose { }
    }

    Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
        Title(when (kind) {
            SuggestionKind.TASK -> "Add this task?"; SuggestionKind.REMINDER -> "Set this reminder?"; SuggestionKind.EVENT -> "Put this in your calendar?"
            SuggestionKind.WAKE -> "Set this alarm?"; SuggestionKind.NAP -> "Log this nap?"; SuggestionKind.ACTIVITY -> "Log this activity?"
        })
        if (kind != SuggestionKind.NAP) OutlinedTextField(title, { title = it.take(200) }, Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
        if (kind != SuggestionKind.NAP && kind != SuggestionKind.ACTIVITY) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(kind == SuggestionKind.TASK, { kind = SuggestionKind.TASK; startOver() }, { Text("Task") })
            Choice(kind == SuggestionKind.REMINDER, { kind = SuggestionKind.REMINDER; startOver() }, { Text("Reminder") })
            if (s.calendarOn) Choice(kind == SuggestionKind.EVENT, { kind = SuggestionKind.EVENT; startOver() }, { Text("Calendar") })
            if (s.alarmsOn || kind == SuggestionKind.WAKE) Choice(kind == SuggestionKind.WAKE, { kind = SuggestionKind.WAKE; startOver() }, { Text("Alarm") })
        }
        val choosing = kind != SuggestionKind.NAP && kind != SuggestionKind.ACTIVITY && choices.size > 1 && !changedTime
        if (choosing) {
            Text(if (at == null) "When do you mean?" else if (x.sure && at == x.at) "I took the likelier time. Right?" else "Your choice:")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { choices.forEach { o -> Choice(at?.let(::show) == show(o), { at = o; startOver() }, { Text(show(o)) }) } }
        }

        @Composable fun TimeLine(text: String, action: String, pick: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, Modifier.weight(1f)); TextButton(onClick = pick) { Text(action) }
        }
        @Composable fun Repeats() = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Repeat.entries.forEach { r -> Choice(repeat == r, { repeat = r; startOver() }, { Text(repeatText(r)) }) } }
        fun pickMoment() = pickFuture(c, at, if (kind == SuggestionKind.WAKE) 7 * 60 else s.reminderDefaultMin) { at = it; changedTime = true; startOver() }
        when (kind) {
            SuggestionKind.TASK -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(at?.let { "Due ${dayText(it)}" } ?: "No due date")
                TextButton(onClick = { pickDay(c, at) { at = it; changedTime = true } }) { Text(if (at == null) "Set one" else "Change") }
                if (at != null) TextButton(onClick = { at = null; changedTime = true }) { Text("Remove") }
            }
            SuggestionKind.REMINDER -> {
                TimeLine(at?.let(::dayAndClock) ?: if (choosing) "Or another time:" else "When should I remind you?", if (at == null) "Pick a time" else "Change", ::pickMoment)
                if (at != null && !x.hasTime && !changedTime) Quiet("You didn't say a time, so I picked ${clock(at!!)}.")
                Repeats()
            }
            SuggestionKind.EVENT -> {
                TimeLine(at?.let(::show) ?: if (choosing) "Or another time:" else "When is it?", if (at != null) "Change" else if (allDay) "Pick a day" else "Pick a time") {
                    if (allDay) pickDay(c, at) { at = it; changedTime = true; startOver() } else pickMoment()
                }
                if (at != null && !allDay && !x.hasTime && !changedTime) Quiet("You didn't say a time, so I picked ${clock(at!!)}.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice(allDay, { allDay = true; startOver() }, { Text("All day") })
                    (listOf(30, 60, 120) + listOfNotNull(minutes)).distinct().sorted().forEach { m -> Choice(!allDay && length == m, { allDay = false; minutes = m; startOver() }, { Text(minutesText(m)) }) }
                    Choice(false, { typing = true }, { Text("Other…") })
                }
                Repeats()
                Quiet("Your calendar opens with this filled in, and you tap Save there. If it syncs with Google or Samsung, the event goes there too.")
            }
            SuggestionKind.WAKE -> {
                TimeLine(ring()?.let(::dayAndClock) ?: if (choosing) "Or another time:" else "When should it ring?", if (at == null) "Pick a time" else "Change", ::pickMoment)
                if (at != null && !x.hasTime && !changedTime) Quiet("You didn't say a time, so I picked ${clock(at!!)}.")
                Repeats()
                if (tooFar) Text("I can only give your Clock app a time, not a date, so this one would ring too early. Please set it there yourself for ${dayText(at!!)}.")
            }
            else -> {
                if (kind == SuggestionKind.NAP) {
                    Text(if (minutes == null) "How long was it?" else "Length")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (s.napOptions + listOfNotNull(minutes)).distinct().sorted().forEach { m -> Choice(minutes == m, { minutes = m }, { Text(minutesText(m)) }) }
                        Choice(false, { typing = true }, { Text("Other…") })
                    }
                }
                val start = kind == SuggestionKind.NAP && (x.hasTime || changedTime)
                TimeLine((if (kind == SuggestionKind.NAP) (if (start) "Started " else "Ended ") else "") + dateAndClock(at ?: now), if (kind == SuggestionKind.NAP) "Set the start" else "Change") {
                    pickDateTime(c, at ?: now) { at = it; changedTime = true }
                }
                Quiet(if (kind == SuggestionKind.NAP) "Energy afterwards" else "Energy"); Scale(energy, "Empty", "Full") { energy = it }
                Quiet("Mood"); Scale(mood, "Low", "Great") { mood = it }
                if (kind == SuggestionKind.ACTIVITY) SwitchRow("It was planned", null, planned) { planned = it }
            }
        }
        if (over && kind in setOf(SuggestionKind.REMINDER, SuggestionKind.EVENT, SuggestionKind.WAKE) && !(kind == SuggestionKind.WAKE && repeat != Repeat.NONE))
            Text("That time is over. Please pick another one.", color = MaterialTheme.colorScheme.error)
        message?.let { Text(it) }

        val ready = when (kind) {
            SuggestionKind.TASK -> title.isNotBlank()
            SuggestionKind.REMINDER -> title.isNotBlank() && at != null && !over
            SuggestionKind.EVENT -> title.isNotBlank() && at != null && !over
            SuggestionKind.WAKE -> at != null && (!over || repeat != Repeat.NONE) && !waiting
            SuggestionKind.NAP -> minutes != null
            SuggestionKind.ACTIVITY -> title.isNotBlank() && energy != null && mood != null
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (kind) {
                SuggestionKind.WAKE -> if (tooFar || sent) {
                    Button(onClick = { if (OtherApps.open(c, OtherApps.alarmList())) sent = true else message = "I couldn't open a clock app." }) { Text("Open Clock") }
                    if (sent) TextButton(onClick = { scope.launch { done("Good.") } }) { Text("It's set") }
                } else Button(enabled = ready, onClick = { scope.launch {
                    val rings = ring() ?: return@launch
                    waiting = true
                    if (!OtherApps.open(c, OtherApps.alarm(rings, repeat, title.trim().ifEmpty { "Alarm" }))) { message = "I couldn't find a clock app that takes alarms from other apps."; waiting = false; return@launch }
                    val seen = OtherApps.sawAlarm(c, rings)
                    AppLock.tripOver(); waiting = false
                    if (seen) done(alarmDone())
                    else {
                        val next = OtherApps.nextAlarm(c)
                        message = if (next != null && next < rings) "I sent it to your Clock app. Another alarm rings before this one, so I can't check it. Please have a look there."
                            else "I sent it to your Clock app, but I can't see the alarm yet. Please check it there."
                        sent = true
                    }
                } }) { Text(if (waiting) "Setting it…" else "Set alarm") }
                SuggestionKind.EVENT -> {
                    if (sent) Button(onClick = { scope.launch { done("Good, it's in your calendar.") } }) { Text("Yes, it's saved") }
                    val open = { if (OtherApps.open(c, OtherApps.event(title.trim(), at!!, if (allDay) null else length, repeat))) { sent = true; message = "Did you save it in your calendar?" } else message = "I couldn't find a calendar app." }
                    if (sent) TextButton(enabled = ready, onClick = open) { Text("Open it again") } else Button(enabled = ready, onClick = open) { Text("Open calendar") }
                }
                else -> Button(enabled = ready, onClick = { scope.launch {
                    val text = title.trim()
                    when (kind) {
                        SuggestionKind.TASK -> done("Task added.") { dao.save(TaskItem(title = text, durationMin = 30, energyNeeded = EnergyNeed.MEDIUM, createdAt = now, dueAt = at)) }
                        SuggestionKind.REMINDER -> done("Reminder set for ${dayAndClock(at!!)}.") { Reminders.save(c, TaskItem(title = text, durationMin = 30, energyNeeded = EnergyNeed.MEDIUM, createdAt = now, remindAt = at!!, repeat = repeat)) }
                        SuggestionKind.NAP -> {
                            val ms = minutes!! * 60_000L
                            val from = if (x.hasTime || changedTime) at ?: now else (at ?: now) - ms
                            if (HealthRules.sameNap(from, from + ms, dao.allNaps())) done("You already have a nap at that time.")
                            else done("Nap logged.") { dao.save(Nap(startedAt = from, plannedMin = minutes!!, alarmAt = from + ms, endedAt = from + ms, energyAfter = energy, moodAfter = mood, reviewed = true)) }
                        }
                        else -> done("Activity logged.") { dao.save(CheckIn(at = at ?: now, kind = CheckInKind.MANUAL, activity = text, energy = energy!!, mood = mood!!, planned = planned)) }
                    }
                } }) { Text("Add") }
            }
            TextButton(onClick = { close(SuggestionState.DISMISSED) }) { Text("No thanks") }
        }
        if (!ready && kind == SuggestionKind.ACTIVITY) Quiet("Pick energy and mood first.")
    }
    if (typing) NumberDialog(if (kind == SuggestionKind.EVENT) "How long does it take?" else "How long was the nap?", 1..999, "min", { typing = false }) { minutes = it; if (kind == SuggestionKind.EVENT) { allDay = false; startOver() }; typing = false }
}

@Composable
fun NumberDialog(title: String, allowed: IntRange, unit: String, close: () -> Unit, onPicked: (Int) -> Unit) {
    var text by remember { mutableStateOf("") }
    val n = text.toIntOrNull()?.takeIf { it in allowed }
    AlertDialog(onDismissRequest = close, title = { Text(title) },
        text = { OutlinedTextField(text, { text = it.filter(Char::isDigit).take("${allowed.last}".length) }, singleLine = true, label = { Text("${allowed.first} to ${allowed.last} $unit") },
            keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)) },
        confirmButton = { TextButton(enabled = n != null, onClick = { onPicked(n!!) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
}
