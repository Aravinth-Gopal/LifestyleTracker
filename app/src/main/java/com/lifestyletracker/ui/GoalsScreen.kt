package com.lifestyletracker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import com.lifestyletracker.R
import com.lifestyletracker.logic.Colours
import com.lifestyletracker.logic.GoalIcon
import com.lifestyletracker.logic.GoalPlace
import com.lifestyletracker.logic.GoalToday
import com.lifestyletracker.prompts.GoalDone
import kotlinx.coroutines.delay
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
import androidx.compose.material3.FilterChip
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
    // A new day starts fresh, even while the page is open.
    LaunchedEffect(s.dayStartMin) { var day = GoalBook.today(s); while (true) { delay(30_000); GoalBook.today(s).let { if (it != day) { day = it; tick++ } } } }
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
            val (done, all) = GoalToday.ring(views.map { it.goal to it.place })
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                if (all > 0) Ring(done, all, 72.dp, small = true)
                Column(Modifier.weight(1f)) { Text(if (all == 0) "Nothing planned today" else if (done == all) "All done for today. Lovely." else "$done of $all done today", style = MaterialTheme.typography.titleMedium)
                    Quiet(if (all > done) "Tap a circle when you've done it." else "The rest of the day is yours.") }
            }
            views.filter { it.place == GoalPlace.OPEN }.take(4).forEach { GoalLine(it, plain = true) }
            TextButton(onClick = open) { Text("All goals") }
        }
    }
}

/** How much of today is done. */
@Composable
private fun Ring(done: Int, all: Int, side: Dp, small: Boolean = false) {
    val part by animateFloatAsState(if (all == 0) 0f else done.toFloat() / all, tween(700), label = "ring")
    val back = MaterialTheme.colorScheme.surfaceContainerHighest; val front = MaterialTheme.colorScheme.primary
    Box(Modifier.size(side).semantics { contentDescription = "$done of $all goals done today" }, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.minDimension * 0.11f; val a = Offset(w / 2, w / 2); val d = Size(size.width - w, size.height - w)
            drawArc(back, 0f, 360f, false, a, d, style = Stroke(w))
            if (part > 0) drawArc(front, -90f, 360f * part, false, a, d, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (small) "$done/$all" else "$done of $all", style = if (small) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium)
            if (!small) Quiet("today")
        }
    }
}

@Composable
fun GoalsScreen(s: AppSettings, gear: () -> Unit) {
    val c = LocalContext.current
    val views = rememberGoals(s)
    val all by remember { c.app.repo.dao.goals() }.collectAsStateWithLifecycle(emptyList())
    var editing by remember { mutableStateOf<Goal?>(null) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var history by rememberSaveable { mutableStateOf(false) }
    val canNotify = rememberCanNotify()
    fun new(g: Goal = Goal(title = "", createdAt = System.currentTimeMillis(), askAt = 20 * 60)) { editing = g.copy(color = all.size % 8) }
    if (history) { GoalHistory(s, all) { history = false }; return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle("Goals", gear) }
        item { Button(onClick = { new() }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("+  Set a goal", style = MaterialTheme.typography.titleMedium) } }
        if (views == null) return@LazyColumn
        if (!canNotify && views.any { it.goal.askAt != null }) item { NotificationCard("Want to be asked?", "With notifications allowed, I can ask about a goal at the time you chose.") }
        if (views.isEmpty()) item { Ideas(views, s, "Start with one or two") { new(it) } }
        val (done, planned) = GoalToday.ring(views.map { it.goal to it.place })
        if (planned > 0) item(key = "ring") { Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) { Ring(done, planned, 150.dp) } }
        listOf(GoalPlace.OPEN to "Today", GoalPlace.LATER to "Not planned today", GoalPlace.SKIPPED to "Not this time", GoalPlace.DONE to "Done").forEach { (place, title) ->
            val group = views.filter { it.place == place }
            if (group.isNotEmpty()) item(key = title) { Quiet(title, Modifier.padding(top = 6.dp)) }
            items(group, key = { it.goal.id }) { v -> Box(Modifier.animateItem()) { GoalRow(v, s, openId == v.goal.id, { openId = if (openId == v.goal.id) null else v.goal.id }) { editing = v.goal } } }
        }
        if (all.isNotEmpty()) item { TextButton(onClick = { history = true }, modifier = Modifier.fillMaxWidth()) { Text("Goals history") } }
        if (views.size in 1..2) item { Ideas(views, s, "More ideas") { new(it) } }
    }
    editing?.let { g -> GoalEditor(g, isNew = all.none { it.id == g.id }) { editing = null } }
}

@Composable
private fun Ideas(views: List<GoalView>, s: AppSettings, title: String, pick: (Goal) -> Unit) = Panel {
    Title(title)
    if (views.isEmpty()) Text("Small and often beats big and once. Tap an idea and adjust it, or set your own above.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Goals.ideas(System.currentTimeMillis(), s.stepGoal).filter { i -> views.none { it.goal.title == i.label } }.forEach { i ->
        AssistChip({ pick(i.goal) }, { Text(i.label) }, leadingIcon = { Icon(painterResource(GoalIcon.of(i.goal).drawable()), null, Modifier.size(18.dp)) }) } }
}

fun GoalIcon.drawable() = when (this) {
    GoalIcon.FLAG -> R.drawable.ic_goal; GoalIcon.FITNESS -> R.drawable.ic_fitness; GoalIcon.STEPS -> R.drawable.ic_steps; GoalIcon.HEART -> R.drawable.ic_heart; GoalIcon.BOOK -> R.drawable.ic_book; GoalIcon.NOTE -> R.drawable.ic_note
    GoalIcon.WATER -> R.drawable.ic_water; GoalIcon.FOOD -> R.drawable.ic_food; GoalIcon.MOON -> R.drawable.ic_moon; GoalIcon.PHONE -> R.drawable.ic_phone; GoalIcon.PEOPLE -> R.drawable.ic_people; GoalIcon.WALLET -> R.drawable.ic_wallet
    GoalIcon.STAR -> R.drawable.ic_star; GoalIcon.MOOD -> R.drawable.ic_mood; GoalIcon.CAMERA -> R.drawable.ic_camera
}

@Composable
private fun Badge(g: Goal, side: Dp = 42.dp) { val (box, on) = goalColours(g.color); Box(Modifier.size(side).background(box, CircleShape), Alignment.Center) { Icon(painterResource(GoalIcon.of(g).drawable()), null, Modifier.size(side * 0.52f), tint = on) } }

/** The picture, the name and a circle to tap. */
@Composable
private fun GoalLine(v: GoalView, plain: Boolean = false) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val g = v.goal; val finished = v.place == GoalPlace.DONE
    var typing by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Badge(g)
        Column(Modifier.weight(1f)) {
            Text(g.title, style = MaterialTheme.typography.titleMedium, textDecoration = if (finished) TextDecoration.LineThrough else null)
            Quiet(when {
                Goals.auto(g.kind) && v.today != null && !finished -> "${Goals.value(g, v.today)} so far"
                plain && g.kind == GoalKind.NUMBER -> "${g.target} ${g.unit}".trim()
                else -> "${v.week.done} of ${v.week.wanted} this week"
            })
        }
        // What the app counts itself has nothing to tap.
        if (!Goals.auto(g.kind)) IconButton(onClick = { scope.launch { when {
            finished && v.today != null -> c.app.repo.dao.deleteEntry(g.id, GoalBook.today(c.app.repo.settings()).toString())
            finished -> Unit
            g.kind == GoalKind.NUMBER -> typing = true
            else -> GoalBook.answer(c, g.id, 1)
        } } }) {
            val ring = MaterialTheme.colorScheme.outline
            if (finished) Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.primary, CircleShape).semantics { contentDescription = "Done: ${g.title}. Tap to undo" }, Alignment.Center) { Text("✓", color = MaterialTheme.colorScheme.onPrimary) }
            else Box(Modifier.size(28.dp).border(2.dp, ring, CircleShape).semantics { contentDescription = "Mark as done: ${g.title}" })
        } else if (finished) Text("✓", Modifier.padding(end = 18.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
    }
    if (typing) AlertDialog(onDismissRequest = { typing = false }, title = { Text(g.title) }, text = {
        var n by remember { mutableStateOf("${v.today ?: g.target}") }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(n, { n = it.filter(Char::isDigit).take(5) }, label = { Text(g.unit.ifEmpty { "How many?" }) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Button(enabled = n.toIntOrNull() != null, onClick = { typing = false; scope.launch { GoalBook.answer(c, g.id, n.toInt()) } }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
        }
    }, confirmButton = { TextButton(onClick = { typing = false }) { Text("Cancel") } })
}

@Composable
private fun GoalRow(v: GoalView, s: AppSettings, open: Boolean, toggle: () -> Unit, edit: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val g = v.goal; val today = GoalBook.today(s); val quiet = v.place != GoalPlace.OPEN && !open
    Panel(Modifier.graphicsLayer { alpha = if (quiet) 0.62f else 1f }.clickable(onClickLabel = if (open) "Close" else "Show details", onClick = toggle)) {
        GoalLine(v)
        if (open) {
            if (g.why.isNotBlank()) Text("“${g.why}”")
            Quiet(Goals.how(g)); Text(Goals.word(g, v.week, today))
            if (Goals.auto(g.kind) && v.today == null) Quiet(missing(g, s))
            if (!g.weekly) Days(v, today)
            if (v.place == GoalPlace.OPEN && !Goals.auto(g.kind)) TextButton(onClick = { scope.launch { GoalBook.answer(c, g.id, 0) } }) { Text("Not this time") }
            val before = v.week.before.filterNotNull()
            Quiet(if (before.isEmpty()) "Your weeks appear here once the first one is over." else "Reached in ${before.count { it }} of the last ${before.size} week${if (before.size == 1) "" else "s"}.")
            if (!Goals.auto(g.kind)) Changes(v, today)
            TextButton(onClick = edit) { Text("Change this goal") }
        }
    }
}

/** What was finished on earlier days, and the goals that have ended. */
@Composable
private fun GoalHistory(s: AppSettings, all: List<Goal>, back: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<GoalDone>?>(null) }
    LaunchedEffect(all, s.dayStartMin) { list = withContext(Dispatchers.IO) { GoalBook.history(c) } }
    val ended = all.filter { it.endedAt != null }.sortedByDescending { it.endedAt }
    BackHandler(onBack = back)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { TextButton(onClick = back) { Text("Back") } }
        item { Text("Goals history", style = MaterialTheme.typography.headlineMedium) }
        if (ended.isNotEmpty()) item { Panel { Title("Ended goals"); ended.forEach { g -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Badge(g, 34.dp); Column(Modifier.weight(1f)) { Text(g.title); Quiet("Ended ${dateAndClock(g.endedAt!!)}") }
            TextButton(onClick = { scope.launch { GoalBook.save(c, g.copy(endedAt = null)) } }) { Text("Start again") }
        } } } }
        val days = list.orEmpty().groupBy { it.day }.toList()
        if (list != null && days.isEmpty()) item { Quiet("What you finish today appears here tomorrow.") }
        items(days, key = { it.first.toString() }) { (day, done) -> Panel {
            Title(day.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMMM")))
            done.forEach { d -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Badge(d.goal, 30.dp); Text(d.goal.title, Modifier.weight(1f)); if (d.goal.kind != GoalKind.YES_NO) Quiet(Goals.value(d.goal, d.value)) else Text("✓", color = MaterialTheme.colorScheme.primary)
            } }
        } }
        if (days.isNotEmpty()) item { Quiet("The last 90 days.") }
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
    var color by remember { mutableIntStateOf(g.color) }
    var icon by remember { mutableStateOf(g.icon) }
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
            Quiet("Colour and picture")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Colours.goalNames.forEachIndexed { i, name ->
                Box(Modifier.size(40.dp).background(goalColours(i).first, CircleShape).then(if (color == i) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier).selectable(color == i, role = Role.RadioButton) { color = i }.semantics { contentDescription = name })
            } }
            val shownIcon = GoalIcon.of(g.copy(title = title, kind = kind, icon = icon)); val (box, on) = goalColours(color)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { GoalIcon.entries.forEach { x ->
                val picked = x == shownIcon
                Box(Modifier.size(44.dp).background(if (picked) box else MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape).selectable(picked, role = Role.RadioButton) { icon = x.name }.semantics { contentDescription = x.label }, Alignment.Center) { Icon(painterResource(x.drawable()), null, Modifier.size(22.dp), tint = if (picked) on else MaterialTheme.colorScheme.onSurfaceVariant) }
            } }
            if (!isNew) Row { TextButton(onClick = { asking = "end" }) { Text("End goal") }; TextButton(onClick = { asking = "delete" }) { Text("Delete") } }
        } },
        confirmButton = { TextButton(enabled = ok, onClick = { scope.launch {
            GoalBook.save(c, g.copy(title = title.trim(), why = why.trim(), kind = kind, target = if (kind == GoalKind.YES_NO) 1 else n!!, unit = if (kind == GoalKind.NUMBER) unit.trim() else "", weekly = often == 2 && !auto, days = if (often == 1) days else 0, perWeek = per, askAt = if (auto) null else askAt, askDay = askDay, color = color, icon = icon)); close()
        } }) { Text("Save") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
    when (asking) {
        "end" -> Confirm("End this goal?", "I'll stop asking. You can start it again later, with everything you did so far.", "End goal", { scope.launch { GoalBook.end(c, g); close() } }, { asking = null })
        "delete" -> Confirm("Delete this goal?", "All its answers are deleted too. This can't be undone.", "Delete", { scope.launch { GoalBook.delete(c, g); close() } }, { asking = null })
    }
}
