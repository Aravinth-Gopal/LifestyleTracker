package com.lifestyletracker.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.painterResource
import com.lifestyletracker.R
import com.lifestyletracker.data.Feeling
import com.lifestyletracker.data.Goal
import com.lifestyletracker.data.GoalEntry
import com.lifestyletracker.data.GoalKind
import com.lifestyletracker.data.HealthDay
import com.lifestyletracker.data.Note
import com.lifestyletracker.data.TaskItem
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.CheckIn
import com.lifestyletracker.data.Intake
import com.lifestyletracker.data.IntakeType
import com.lifestyletracker.data.Nap
import com.lifestyletracker.data.TaskStatus
import com.lifestyletracker.data.WatchNap
import com.lifestyletracker.logic.DayClock
import com.lifestyletracker.logic.Drinks
import com.lifestyletracker.logic.Goals
import com.lifestyletracker.logic.HealthRules
import com.lifestyletracker.logic.PromptPolicy
import com.lifestyletracker.nap.AlarmActivity
import com.lifestyletracker.nap.NapController
import com.lifestyletracker.prompts.ActionReceiver
import com.lifestyletracker.prompts.Scheduler
import com.lifestyletracker.prompts.TaskActions
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The diary of one day: everything felt, done, logged or slept, newest first. */
@Composable
fun TodayScreen(s: AppSettings, go: (Screen) -> Unit) {
    val c = LocalContext.current
    val dao = c.app.repo.dao
    val scope = rememberCoroutineScope()
    val zone = ZoneId.systemDefault()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    LifecycleResumeEffect(Unit) { now = System.currentTimeMillis(); onPauseOrDispose { } }
    val today = DayClock.dayOf(now, s.dayStartMin, zone)
    var back by rememberSaveable { mutableIntStateOf(0) }
    val day = today.minusDays(back.toLong())
    val (from, to) = remember(day, s.dayStartMin) { DayClock.startOf(day, s.dayStartMin, zone) to DayClock.startOf(day.plusDays(1), s.dayStartMin, zone) }

    val checkIns by remember(from, to) { dao.checkInsBetween(from, to) }.collectAsStateWithLifecycle(emptyList())
    val feelings by remember(from, to) { dao.feelingsBetween(from, to) }.collectAsStateWithLifecycle(emptyList())
    val intakes by remember(from, to) { dao.intakesBetween(from, to) }.collectAsStateWithLifecycle(emptyList())
    val watchNaps by remember(from, to) { dao.watchNaps(from, to) }.collectAsStateWithLifecycle(emptyList())
    val notes by remember(from, to) { dao.notesBetween(from, to) }.collectAsStateWithLifecycle(emptyList())
    val goals by remember { dao.goals() }.collectAsStateWithLifecycle(emptyList())
    val answers by remember(day) { dao.goalEntriesFrom(day.toString()) }.collectAsStateWithLifecycle(emptyList())
    val tasks by remember { dao.tasks() }.collectAsStateWithLifecycle(emptyList())
    val naps by remember { dao.naps() }.collectAsStateWithLifecycle(emptyList())
    val nights by remember { dao.healthDays(60) }.collectAsStateWithLifecycle(emptyList())
    var watchNap by remember { mutableStateOf<WatchNap?>(null) }
    var editing by remember { mutableStateOf<Intake?>(null) }
    var showing by remember { mutableStateOf<CheckIn?>(null) }
    var feeling by remember { mutableStateOf<Feeling?>(null) }
    var task by remember { mutableStateOf<TaskItem?>(null) }

    val finished = tasks.filter { it.status == TaskStatus.DONE && (it.completedAt ?: 0) in from until to }
    val night = nights.firstOrNull { it.day == day.toString() }?.takeIf { s.sleepOn && it.sleepMin != null && it.sleepTo != null }
    val timeline = (checkIns.map { it.at to it } + feelings.map { it.at to it } + (if (s.goalsOn) answers.filter { it.day == day.toString() && it.value > 0 }.mapNotNull { e -> goals.firstOrNull { it.id == e.goalId }?.let { g -> e.at.coerceIn(from, to - 1) to (g to e) } } else emptyList()) + intakes.map { it.at to it } + finished.map { it.completedAt!! to it } + (if (s.notesOn) notes.map { it.createdAt to it } else emptyList()) +
        listOfNotNull(night?.let { it.sleepTo!! to it }) +
        naps.filter { it.startedAt in from until to && it.endedAt != null }.map { it.startedAt to it } +
        watchNaps.filter { s.sleepOn && s.watchNapsOn && !HealthRules.sameNap(it.startedAt, it.endedAt, naps) }.map { it.startedAt to it }).sortedByDescending { it.first }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { DayHeader(day, now, s, page = 1) }
        item { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            TextButton(onClick = { back++ }) { Text("Day before") }
            if (back > 0) { TextButton(onClick = { back = 0 }) { Text("Today") }; TextButton(onClick = { back-- }) { Text("Day after") } }
        } }
        item {
            fun count(n: Int, one: String, many: String = one + "s") = if (n == 0) null else "$n ${if (n == 1) one else many}"
            val parts = listOfNotNull(count(checkIns.size, "check-in")?.let { "$it, ${checkIns.count { x -> x.planned }} planned" }, count(feelings.size, "feeling"), count(finished.size, "task done", "tasks done"), count(notes.size, "note").takeIf { s.notesOn })
            if (parts.isNotEmpty()) Panel { Title(if (back == 0) "So far" else "That day"); Text(parts.joinToString(" · ")) }
        }
        if (timeline.isEmpty()) item { Quiet(if (back == 0) "Nothing yet. The day is young, or you're being mysterious." else "Nothing was logged that day.") }
        items(timeline) { (at, entry) ->
            when (entry) {
                is CheckIn -> Entry(at, entry.activity, listOfNotNull(checkInDetail(entry), entry.followUpAnswer).joinToString("\n"), R.drawable.ic_check) { showing = entry }
                is Feeling -> Entry(at, "Felt: ${entry.name}", entry.then?.let { "Then: $it" }, R.drawable.ic_mood) { feeling = entry }
                is Pair<*, *> -> { val g = entry.first as Goal; val e = entry.second as GoalEntry; Entry(at, "Goal: ${g.title}", if (g.kind == GoalKind.NUMBER) Goals.value(g, e.value) else null, R.drawable.ic_goal) { go(Screen.GOALS) } }
                is TaskItem -> Entry(at, "Done: ${entry.title}", null, R.drawable.ic_task) { task = entry }
                is Note -> Entry(at, entry.text.ifBlank { "A photo" }.lineSequence().first().take(80), "Note" + if (entry.photoList().isNotEmpty() && entry.text.isNotBlank()) " with a photo" else "", R.drawable.ic_note) { go(Screen.NOTES) }
                is HealthDay -> Entry(at, "Woke up", "Slept ${minutesText(entry.sleepMin!!)}", R.drawable.ic_moon) { go(Screen.HEALTH) }
                is Intake -> Entry(at, entry.name, intakeDetail(entry), when (entry.type) { IntakeType.TEA -> R.drawable.ic_tea; IntakeType.COFFEE -> R.drawable.ic_coffee; IntakeType.WATER -> R.drawable.ic_water; IntakeType.FOOD -> R.drawable.ic_food }) { editing = entry }
                is WatchNap -> Entry(at, "Nap, ${minutesText(entry.asleepMin)} asleep", "From your watch, ${clock(at)} to ${clock(entry.endedAt)}", R.drawable.ic_moon) { watchNap = entry }
                is Nap -> Entry(at, "Nap, ${minutesText(entry.plannedMin)}",
                    listOfNotNull(
                        if (entry.energyBefore != null && entry.energyAfter != null) "Energy ${entry.energyBefore} before, ${entry.energyAfter} after" else entry.energyAfter?.let { "Energy $it afterwards" },
                        entry.moodAfter?.let { "mood $it" }).joinToString(", ").ifEmpty { null }, R.drawable.ic_moon) { go(Screen.NAP) }
            }
        }
        item { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            TextButton(onClick = { go(Screen.CHECK_INS) }) { Text("All check-ins") }
            TextButton(onClick = { go(Screen.INSIGHT) }) { Text("Your weeks") }
        } }
    }
    editing?.let { IntakeEditor(it) { editing = null } }
    watchNap?.let { n -> Confirm("Hide this nap?", "Your watch recorded it from ${clock(n.startedAt)} to ${clock(n.endedAt)}. It stays in your health app.", "Hide",
        { scope.launch { dao.save(n.copy(hidden = true)); watchNap = null } }, { watchNap = null }) }
    showing?.let { CheckInEditor(it) { showing = null } }
    feeling?.let { f -> Confirm("Remove this feeling?", "\"${f.name}\" at ${clock(f.at)}. This can't be undone.", "Remove", { scope.launch { dao.delete(f); feeling = null } }, { feeling = null }) }
    task?.let { t -> Confirm("Not done after all?", "\"${t.title}\" goes back to your tasks.", "Put it back", { scope.launch { TaskActions.backToList(c, t.id); task = null } }, { task = null }) }
}

@Composable
fun Entry(at: Long, title: String, detail: String?, icon: Int? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), Arrangement.spacedBy(16.dp),
) {
    Quiet(clock(at), Modifier.padding(top = 2.dp).widthIn(min = 66.dp))
    if (icon != null) Icon(painterResource(icon), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
    androidx.compose.foundation.layout.Column {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (detail != null) Quiet(detail)
    }
}

