package com.lifestyletracker.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.EnergyNeed
import com.lifestyletracker.data.Repeat
import com.lifestyletracker.data.TaskItem
import com.lifestyletracker.data.TaskStatus
import com.lifestyletracker.logic.TaskPicker
import com.lifestyletracker.logic.When
import com.lifestyletracker.prompts.Reminders
import com.lifestyletracker.prompts.TaskActions
import kotlinx.coroutines.launch

/** What a task depends on. */
enum class Depends(val label: String, val heading: String) {
    TIME("At a time", "At a time"), DAY("By a day", "At a time"), MOOD("When I have the energy", "When you have the energy"), NOTHING("Any time", "Any time");
    companion object { fun of(t: TaskItem) = when { t.remindAt != null -> TIME; t.dueAt != null -> DAY; t.byMood -> MOOD; else -> NOTHING } }
}

/** One list for everything to do. A reminder is a task with a time. */
@Composable
fun TasksScreen(s: AppSettings, addNew: Boolean, added: () -> Unit, gear: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val tasks by remember { c.app.repo.dao.tasks() }.collectAsStateWithLifecycle(emptyList())
    var editing by remember { mutableStateOf<TaskItem?>(null) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    val canNotify = rememberCanNotify()
    fun new() { editing = TaskItem(title = "", durationMin = 30, energyNeeded = EnergyNeed.MEDIUM, createdAt = System.currentTimeMillis()) }
    LaunchedEffect(addNew) { if (addNew) { new(); added() } }
    val open = tasks.filter { it.status != TaskStatus.DONE }
    val done = tasks.filter { it.status == TaskStatus.DONE }.sortedByDescending { it.completedAt ?: it.remindedAt ?: 0 }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageTitle("Tasks", gear) { Button(onClick = ::new) { Text("Add") } } }
        if (!canNotify && open.any { it.ringsAt() != null || it.status == TaskStatus.STARTED }) item { NotificationCard("Reminders need notifications", "Without this permission, your reminders can't show up.") }
        if (!s.remindersOn && open.any { it.ringsAt() != null }) item { Quiet("Reminders are switched off in Settings, so none will show up.") }
        if (open.isEmpty()) item { Quiet("Nothing to do. Suspicious, but well done.") }
        listOf(listOf(Depends.TIME, Depends.DAY), listOf(Depends.MOOD), listOf(Depends.NOTHING)).forEach { kinds ->
            val group = open.filter { Depends.of(it) in kinds }.sortedWith(compareBy<TaskItem> { it.ringsAt() ?: it.remindAt ?: it.dueAt ?: 0 }.thenBy { it.createdAt })
            if (group.isNotEmpty()) item(key = kinds.first().name) { Quiet(kinds.first().heading) }
            items(group, key = { it.id }) { t -> TaskRow(t, { editing = t }) }
        }
        if (done.isNotEmpty()) item { TextButton(onClick = { showDone = !showDone }) { Text(if (showDone) "Hide finished tasks" else "Show finished tasks (${done.size})") } }
        if (showDone) items(done.take(100), key = { "d-${it.id}" }) { t ->
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(t.title); Quiet(t.completedAt?.let { "Done ${dateAndClock(it)}" } ?: t.remindedAt?.let { "Reminded ${dateAndClock(it)}" } ?: "Earlier") }
                TextButton(onClick = { scope.launch { TaskActions.backToList(c, t.id) } }) { Text("Undo") }
                TextButton(onClick = { scope.launch { TaskActions.delete(c, t) } }) { Text("Delete") }
            }
        }
    }
    editing?.let { TaskEditor(it, isNew = tasks.none { t -> t.id == it.id }, s) { editing = null } }
}

@Composable
private fun TaskRow(t: TaskItem, edit: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var ticked by remember(t.id, t.remindAt, t.status) { mutableStateOf(false) }
    Panel(Modifier.clickable(onClick = edit)) { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Checkbox(ticked, { if (!ticked) { ticked = true; scope.launch { TaskActions.done(c, t.id); ticked = false } } }, Modifier.semantics { contentDescription = "Done: ${t.title}" })
        Column(Modifier.weight(1f)) {
            Title(t.title)
            val now = System.currentTimeMillis(); val ring = t.ringsAt()
            when {
                ring != null -> Text(dayAndClock(ring) + if (t.repeat == Repeat.NONE) "" else " · ${repeatText(t.repeat)}", color = MaterialTheme.colorScheme.primary)
                t.remindAt != null -> Text("Was for ${dayAndClock(t.remindAt)}", color = MaterialTheme.colorScheme.error)
                t.dueAt != null -> Text(if (isOver(t.dueAt)) "Was due ${dayText(t.dueAt)}" else "Due ${dayText(t.dueAt)}", color = if (isOver(t.dueAt)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
            val more = listOfNotNull(TaskPicker.label(t.energyNeeded).takeIf { t.byMood }, minutesText(t.durationMin).takeIf { t.timed },
                if (t.status == TaskStatus.STARTED) (t.expectedEndAt?.takeIf { it > now }?.let { "in progress until ${clock(it)}" } ?: "time's up") else null)
            if (more.isNotEmpty()) Quiet(more.joinToString(" · "))
        }
        if (t.timed && t.status == TaskStatus.OPEN) TextButton(onClick = { scope.launch { TaskActions.start(c, t) } }) { Text("Start") }
    } }
}

/** True once the day itself is over. */
private fun isOver(due: Long) = java.time.Instant.ofEpochMilli(due).atZone(java.time.ZoneId.systemDefault()).toLocalDate() < java.time.LocalDate.now()

@Composable
private fun TaskEditor(t: TaskItem, isNew: Boolean, s: AppSettings, close: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(t.title) }
    var on by remember { mutableStateOf(Depends.of(t)) }
    var at by remember { mutableStateOf(t.ringsAt() ?: t.remindAt) }
    var repeat by remember { mutableStateOf(t.repeat) }
    var due by remember { mutableStateOf(t.dueAt) }
    var need by remember { mutableStateOf(t.energyNeeded) }
    var timed by remember { mutableStateOf(t.timed) }
    var minutes by remember { mutableStateOf("${t.durationMin}") }
    var saving by remember { mutableStateOf(false) }
    val min = minutes.toIntOrNull()?.takeIf { it in 1..600 }
    val now = System.currentTimeMillis()
    // An old reminder may keep its past time while something else is changed.
    // A repeating one whose time is over today starts the next time it comes round.
    val first = at?.let { if (it > now) it else When.next(it, repeat, now, java.time.ZoneId.systemDefault()) ?: it }
    val timeOk = on != Depends.TIME || (first != null && (first > now || (at == t.remindAt && !isNew)))
    AlertDialog(
        onDismissRequest = close, title = { Text(if (isNew) "New task" else "Edit task") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(title, { title = it.take(200) }, label = { Text("What is it?") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(Depends.NOTHING, Depends.TIME, Depends.DAY, Depends.MOOD).forEach { d -> FilterChip(on == d, { on = d }, { Text(d.label) }) } }
            when (on) {
                Depends.TIME -> {
                    TextButton(onClick = { pickFuture(c, at, s.reminderDefaultMin) { at = it } }) { Text(first?.let { "Remind me ${dayAndClock(it)}" } ?: "Pick a day and time") }
                    if (first != null && first <= now) Quiet("This time is over. Pick a new one to be reminded again.")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Repeat.entries.forEach { x -> FilterChip(repeat == x, { repeat = x }, { Text(repeatText(x)) }) } }
                }
                Depends.DAY -> TextButton(onClick = { pickDay(c, due) { due = it } }) { Text(due?.let { "Due ${dayText(it)}" } ?: "Pick a day") }
                Depends.MOOD -> {
                    Quiet("I'll offer it when your energy fits.")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { EnergyNeed.entries.forEach { e -> FilterChip(need == e, { need = e }, { Text(e.name.lowercase().replaceFirstChar { it.uppercase() }) }) } }
                }
                Depends.NOTHING -> Unit
            }
            SwitchRow("It takes a while", "Adds a Start button, and I ask when the time is up", timed) { timed = it }
            if (timed) OutlinedTextField(minutes, { minutes = it.filter(Char::isDigit).take(3) }, label = { Text("Rough minutes") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        } },
        confirmButton = { TextButton(enabled = !saving && title.isNotBlank() && timeOk && (on != Depends.DAY || due != null) && (!timed || min != null), onClick = {
            saving = true
            scope.launch {
                val sameTime = on == Depends.TIME && at == (t.ringsAt() ?: t.remindAt)
                // The newest state, in case a reminder arrived while this was open.
                val base = if (isNew) t else c.app.repo.dao.task(t.id) ?: return@launch close()
                Reminders.save(c, base.copy(title = title.trim(), timed = timed, durationMin = min ?: t.durationMin, byMood = on == Depends.MOOD, energyNeeded = need, dueAt = due.takeIf { on == Depends.DAY },
                    remindAt = if (on != Depends.TIME) null else if (sameTime && t.ringsAt() != null) base.remindAt else first, repeat = if (on == Depends.TIME) repeat else Repeat.NONE, snoozedUntil = if (sameTime) base.snoozedUntil else null))
                close()
            }
        }) { Text("Save") } },
        dismissButton = {
            if (!isNew) TextButton(onClick = { scope.launch { TaskActions.delete(c, t); close() } }) { Text("Delete") }
            else TextButton(onClick = close) { Text("Cancel") }
        },
    )
}
