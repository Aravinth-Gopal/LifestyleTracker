package com.lifestyletracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.Goal
import com.lifestyletracker.data.GoalKind
import com.lifestyletracker.logic.GoalDay
import com.lifestyletracker.logic.Goals
import com.lifestyletracker.prompts.GoalBook
import com.lifestyletracker.prompts.GoalView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** All goals with their progress, worked out again whenever an answer or the data behind them changes. Null while loading. */
@Composable
fun rememberGoals(s: AppSettings): List<GoalView>? {
    val c = LocalContext.current
    val dao = c.app.repo.dao
    val from = remember { LocalDate.now().minusDays(40) }
    val goals by remember { dao.goals() }.collectAsStateWithLifecycle(null)
    val entries by remember { dao.goalEntriesFrom(from.toString()) }.collectAsStateWithLifecycle(emptyList())
    val health by remember { dao.healthDays(3) }.collectAsStateWithLifecycle(emptyList())
    val water by remember { dao.lastWater() }.collectAsStateWithLifecycle(null)
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    var views by remember { mutableStateOf<List<GoalView>?>(null) }
    LaunchedEffect(goals, entries, health, water, tick, s) { if (goals != null) views = withContext(Dispatchers.IO) { GoalBook.views(c) } }
    return views
}

/** On Home: what is still open today, and the first step for somebody without a goal. */
@Composable
fun GoalCard(s: AppSettings, gear: () -> Unit, open: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val views = rememberGoals(s) ?: return
    if (views.isEmpty() && s.goalIdeasHidden) return
    Panel {
        CardTitle("Goals", gear)
        if (views.isEmpty()) {
            Text("Got a resolution, or something you'd like to do more often? I'll ask at a time you choose, and I don't do guilt trips.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = open) { Text("Set a goal") }
                TextButton(onClick = { scope.launch { c.app.repo.updateSettings { it.copy(goalIdeasHidden = true) } } }) { Text("Not now") }
            }
        } else {
            val asking = views.filter { it.asks }
            asking.take(3).forEach { Answer(it) }
            val rest = views - asking.take(3).toSet()
            rest.take(4).forEach { v -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                Text(v.goal.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (v.week.reached) "✓ ${v.week.done} of ${v.week.wanted}" else "${v.week.done} of ${v.week.wanted}", color = MaterialTheme.colorScheme.primary)
            } }
            TextButton(onClick = open) { Text(if (views.size > 7) "See all ${views.size} goals" else "Open goals") }
        }
    }
}

/** One question, answered on the spot. */
@Composable
private fun Answer(v: GoalView, why: Boolean = true) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val g = v.goal
    var typing by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(g.title + if (g.weekly) ", this week?" else ", today?", style = MaterialTheme.typography.titleMedium)
        if (why && g.why.isNotBlank()) Quiet("“${g.why}”")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (g.kind == GoalKind.YES_NO) FilledTonalButton(onClick = { scope.launch { GoalBook.answer(c, g.id, 1) } }) { Text("Yes") }
            else {
                FilledTonalButton(onClick = { scope.launch { GoalBook.answer(c, g.id, g.target) } }) { Text("${g.target} ${g.unit}".trim()) }
                TextButton(onClick = { typing = true }) { Text("Other number") }
            }
            TextButton(onClick = { scope.launch { GoalBook.answer(c, g.id, 0) } }) { Text("Not this time") }
        }
    }
    if (typing) NumberDialog(g.title, 0..9999, g.unit, { typing = false }) { n -> typing = false; scope.launch { GoalBook.answer(c, g.id, n) } }
}

@Composable
fun GoalsScreen(s: AppSettings, gear: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val views = rememberGoals(s)
    val all by remember { c.app.repo.dao.goals() }.collectAsStateWithLifecycle(emptyList())
    val ended = all.filter { it.endedAt != null }.sortedByDescending { it.endedAt }
    var editing by remember { mutableStateOf<Goal?>(null) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var showEnded by rememberSaveable { mutableStateOf(false) }
    val canNotify = rememberCanNotify()
    fun new(g: Goal = Goal(title = "", createdAt = System.currentTimeMillis(), askAt = 20 * 60)) { editing = g }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageTitle("Goals", gear) { Button(onClick = { new() }) { Text("Add") } } }
        if (!canNotify && views.orEmpty().any { it.goal.askAt != null }) item { NotificationCard("Want to be asked?", "With notifications allowed, I can ask about a goal at the time you chose.") }
        items(views.orEmpty(), key = { it.goal.id }) { v -> GoalRow(v, s, openId == v.goal.id, { openId = if (openId == v.goal.id) null else v.goal.id }) { editing = v.goal } }
        if (views != null && views.size < 3) item { Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
            Title(if (views.isEmpty()) "Start with one or two" else "More ideas")
            if (views.isEmpty()) Text("Small and often beats big and once. Tap one and adjust it, or tap Add for your own.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Goals.ideas(System.currentTimeMillis(), s.stepGoal).filter { i -> views.none { it.goal.title == i.label } }.forEach { i -> AssistChip({ new(i.goal) }, { Text(i.label) }) } }
        } }
        if (ended.isNotEmpty()) item { TextButton(onClick = { showEnded = !showEnded }) { Text(if (showEnded) "Hide ended goals" else "Show ended goals (${ended.size})") } }
        if (showEnded) items(ended, key = { "e-${it.id}" }) { g -> Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(g.title); Quiet("Ended ${dateAndClock(g.endedAt!!)}") }
            TextButton(onClick = { scope.launch { GoalBook.save(c, g.copy(endedAt = null)) } }) { Text("Start again") }
        } }
    }
    editing?.let { g -> GoalEditor(g, isNew = all.none { it.id == g.id }) { editing = null } }
}

@Composable
private fun GoalRow(v: GoalView, s: AppSettings, open: Boolean, toggle: () -> Unit, edit: () -> Unit) {
    val g = v.goal; val today = GoalBook.today(s)
    Panel {
        Column(Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Close" else "Show details", onClick = toggle), Arrangement.spacedBy(8.dp)) {
            Title(g.title); Quiet(Goals.how(g))
            if (g.why.isNotBlank()) Text("“${g.why}”")
            LinearProgressIndicator(progress = { (v.week.done.toFloat() / v.week.wanted).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Text(Goals.word(g, v.week, today))
            if (Goals.auto(g.kind)) Quiet(v.today?.let { "Today so far: ${Goals.value(g, it)}" } ?: missing(g, s))
            if (!g.weekly) Days(v, today)
        }
        if (v.asks) Answer(v, why = false)
        if (open) {
            val before = v.week.before.filterNotNull()
            Quiet(if (before.isEmpty()) "Your weeks appear here once the first one is over." else "Reached in ${before.count { it }} of the last ${before.size} week${if (before.size == 1) "" else "s"}.")
            if (!Goals.auto(g.kind)) Changes(v, today)
            TextButton(onClick = edit) { Text("Change this goal") }
        }
    }
}

private fun missing(g: Goal, s: AppSettings) = when (g.kind) {
    GoalKind.STEPS -> if (s.stepsOn) "No steps received yet today." else "Needs your steps. Connect them on Home, under Health and wellbeing."
    GoalKind.SLEEP -> if (s.sleepOn) "No sleep received yet for last night." else "Needs your sleep. Connect it on Home, under Health and wellbeing."
    GoalKind.SCREEN -> if (s.reportOn) "Nothing counted yet today." else "Needs \"Count my apps\". Switch it on in Settings, under Phone use."
    else -> "No water logged yet today."
}

private val letters = listOf("S", "M", "T", "W", "T", "F", "S")
private val dayNames = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")

/** The week as seven circles. Filled is done, a ring is today. */
@Composable
private fun Days(v: GoalView, today: LocalDate) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
    val start = Goals.weekStart(today)
    v.week.days.forEachIndexed { i, d ->
        val isToday = start.plusDays(i.toLong()) == today
        val said = when (d) { GoalDay.MET -> "done"; GoalDay.NOT -> "not done"; GoalDay.OPEN -> "open"; GoalDay.REST -> "free day" }
        Box(Modifier.size(34.dp).background(if (d == GoalDay.MET) MaterialTheme.colorScheme.primary else if (d == GoalDay.REST) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)
            .then(if (isToday) Modifier.border(2.dp, MaterialTheme.colorScheme.secondary, CircleShape) else Modifier).semantics { contentDescription = "${dayNames[i]}: $said" }, Alignment.Center) {
            Text(if (d == GoalDay.MET) "✓" else letters[i], color = if (d == GoalDay.MET) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Lets the user add or correct the last days. */
@Composable
private fun Changes(v: GoalView, today: LocalDate) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val g = v.goal
    var typing by remember { mutableStateOf<LocalDate?>(null) }
    Title("Correct a day")
    (0L..6L).forEach { n ->
        val d = today.minusDays(n); val now = v.values[d]
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Text(if (n == 0L) "Today" else d.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM")), Modifier.weight(1f))
            if (g.kind == GoalKind.YES_NO) {
                FilterChip(now != null && now > 0, { scope.launch { GoalBook.answer(c, g.id, 1, d) } }, { Text("Yes") }); FilterChip(now == 0, { scope.launch { GoalBook.answer(c, g.id, 0, d) } }, { Text("No") })
            } else TextButton(onClick = { typing = d }) { Text(now?.let { Goals.value(g, it) } ?: "Add") }
            if (now != null) TextButton(onClick = { scope.launch { c.app.repo.dao.deleteEntry(g.id, d.toString()) } }) { Text("Clear") }
        }
    }
    typing?.let { d -> NumberDialog(g.title, 0..9999, g.unit, { typing = null }) { n -> typing = null; scope.launch { GoalBook.answer(c, g.id, n, d) } } }
}

@Composable
private fun GoalEditor(g: Goal, isNew: Boolean, close: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(g.title) }
    var why by remember { mutableStateOf(g.why) }
    var kind by remember { mutableStateOf(g.kind) }
    val hours = kind == GoalKind.SLEEP || kind == GoalKind.SCREEN
    var amount by remember { mutableStateOf(if (g.kind == GoalKind.YES_NO) "10" else "${g.target}") }
    var unit by remember { mutableStateOf(g.unit) }
    var often by remember { mutableIntStateOf(if (g.weekly) 2 else if (g.days != 0) 1 else 0) }
    var per by remember { mutableIntStateOf(g.perWeek.coerceIn(1, 7)) }
    var days by remember { mutableIntStateOf(g.days) }
    var askAt by remember { mutableStateOf(g.askAt) }
    var askDay by remember { mutableIntStateOf(g.askDay) }
    var asking by remember { mutableStateOf<String?>(null) }
    val n = amount.toIntOrNull()?.takeIf { it in 1..99_999 }
    val auto = Goals.auto(kind)
    val ok = title.isNotBlank() && (kind == GoalKind.YES_NO || n != null) && (often != 1 || days != 0)
    AlertDialog(onDismissRequest = close, title = { Text(if (isNew) "New goal" else "Change goal") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
            val sentences = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
            OutlinedTextField(title, { title = it.take(80) }, label = { Text("I want to…") }, singleLine = true, keyboardOptions = sentences)
            OutlinedTextField(why, { why = it.take(160) }, label = { Text("Because… (optional)") }, keyboardOptions = sentences)
            Quiet("How is it counted?")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(GoalKind.YES_NO to "Yes or no", GoalKind.NUMBER to "A number", GoalKind.STEPS to "Steps", GoalKind.SLEEP to "Sleep", GoalKind.SCREEN to "Screen time", GoalKind.WATER to "Water").forEach { (k, name) ->
                    FilterChip(kind == k, { if (kind != k) { kind = k; amount = when (k) { GoalKind.STEPS -> "8000"; GoalKind.SLEEP -> "420"; GoalKind.SCREEN -> "180"; GoalKind.WATER -> "6"; else -> "10" }; if (Goals.auto(k) && often == 2) often = 0 } }, { Text(name) })
                }
            }
            if (auto) Quiet("I count this myself, so I don't have to ask.")
            if (kind != GoalKind.YES_NO) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(amount, { amount = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(when (kind) { GoalKind.SCREEN -> "At most, minutes"; GoalKind.SLEEP -> "At least, minutes"; GoalKind.STEPS -> "Steps"; GoalKind.WATER -> "Glasses"; else -> "At least" }) })
                if (kind == GoalKind.NUMBER) OutlinedTextField(unit, { unit = it.take(12) }, Modifier.weight(1f), singleLine = true, label = { Text("Pages, min…") })
            }
            if (hours && n != null) Quiet("That's ${Goals.time(n)}.")
            Quiet("How often?")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(often == 0, { often = 0 }, { Text("Days a week") }); FilterChip(often == 1, { often = 1 }, { Text("Certain days") }); if (!auto) FilterChip(often == 2, { often = 2 }, { Text("Once a week") })
            }
            if (often == 0) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { (1..7).forEach { x -> FilterChip(per == x, { per = x }, { Text(if (x == 7) "Every day" else "$x") }) } }
            val names = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
            if (often == 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { names.forEachIndexed { i, x -> val bit = 1 shl i; FilterChip(days and bit != 0, { days = days xor bit }, { Text(x) }) } }
            if (!auto) {
                SwitchRow("Ask me", "With a notification", askAt != null) { askAt = if (it) 20 * 60 else null }
                askAt?.let { at ->
                    if (often == 2) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { names.forEachIndexed { i, x -> FilterChip(askDay == i + 1, { askDay = i + 1 }, { Text(x) }) } }
                    TimeRow("At", at) { askAt = it }
                }
            }
            if (!isNew) Row { TextButton(onClick = { asking = "end" }) { Text("End goal") }; TextButton(onClick = { asking = "delete" }) { Text("Delete") } }
        } },
        confirmButton = { TextButton(enabled = ok, onClick = { scope.launch {
            GoalBook.save(c, g.copy(title = title.trim(), why = why.trim(), kind = kind, target = if (kind == GoalKind.YES_NO) 1 else n!!, unit = if (kind == GoalKind.NUMBER) unit.trim() else "", weekly = often == 2 && !auto, days = if (often == 1) days else 0, perWeek = per, askAt = if (auto) null else askAt, askDay = askDay)); close()
        } }) { Text("Save") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
    when (asking) {
        "end" -> Confirm("End this goal?", "I'll stop asking. You can start it again later, with everything you did so far.", "End goal", { scope.launch { GoalBook.end(c, g); close() } }, { asking = null })
        "delete" -> Confirm("Delete this goal?", "All its answers are deleted too. This can't be undone.", "Delete", { scope.launch { GoalBook.delete(c, g); close() } }, { asking = null })
    }
}
