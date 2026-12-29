package com.lifestyletracker.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifestyletracker.ai.NoteWork
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.health.HealthReader
import com.lifestyletracker.insight.Insights
import com.lifestyletracker.logic.Change
import com.lifestyletracker.logic.Line
import com.lifestyletracker.logic.Link
import com.lifestyletracker.logic.Links
import com.lifestyletracker.logic.Metric
import com.lifestyletracker.logic.Week
import com.lifestyletracker.logic.WeekWords
import com.lifestyletracker.logic.Weeks
import com.lifestyletracker.prompts.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val short = DateTimeFormatter.ofPattern("d MMM")

/** The look back at each full week, and what may be linked. */
@Composable
fun InsightScreen(s: AppSettings, gear: () -> Unit, go: (Screen) -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var weeks by remember { mutableStateOf<List<LocalDate>?>(null) }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var week by remember { mutableStateOf<Week?>(null) }
    var links by remember { mutableStateOf<List<Link>>(emptyList()) }
    val writing by Insights.writing.collectAsStateWithLifecycle()
    var tried by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { weeks = withContext(Dispatchers.IO) { runCatching { HealthReader.refresh(c, 8) }; Insights.weeks(c) } }
    val start = picked?.let(LocalDate::parse) ?: weeks?.firstOrNull()
    LaunchedEffect(start, s) {
        if (start == null) return@LaunchedEffect
        val (w, l) = withContext(Dispatchers.Default) { Insights.week(c, start) to Insights.links(c, start) }
        week = w; links = l
        if (start == weeks?.firstOrNull() && s.insightSeenWeek != start.toString()) c.app.repo.updateSettings { it.copy(insightSeenWeek = start.toString()) }
    }
    val saved by remember(start) { start?.let { c.app.repo.dao.insight(it.toString()) } ?: flowOf(null) }.collectAsStateWithLifecycle(null)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageTitle("Your week", gear) }
        val w = week?.takeIf { it.start == start }
        val all = weeks
        if (all != null && all.isEmpty()) item { Panel {
            Title("Your first full week is still running")
            val next = Weeks.lastFinished(LocalDate.now()).plusWeeks(1).let { n -> if (n < LocalDate.now().minusDays(6)) n.plusWeeks(1) else n }
            Text("A week runs from Sunday to Saturday. The first page comes on a Sunday at ${clockOf(s.insightMin)}, at the earliest on ${next.plusDays(7).format(short)}. It's only the starting point; the comparing begins a week later.")
        } }
        if (start != null && all != null && all.isNotEmpty()) {
            item { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                val i = all.indexOf(start)
                TextButton(enabled = i < all.size - 1, onClick = { picked = all[i + 1].toString() }) { Text("Earlier") }
                Text("${start.format(short)} to ${start.plusDays(6).format(short)}", style = MaterialTheme.typography.titleMedium)
                TextButton(enabled = i > 0, onClick = { picked = all[i - 1].toString() }) { Text("Later") }
            } }
            if (w != null) {
                val words = if (s.insightWords) Insights.words(saved, w) else null
                item { Panel(color = MaterialTheme.colorScheme.primaryContainer) {
                    Text(words ?: WeekWords.plain(w), style = MaterialTheme.typography.bodyLarge)
                    if (words != null) Quiet("Written by Gemma on your phone from the numbers below. The app has checked every number.")
                    else if (writing == start) Quiet("Gemma is putting this into words…")
                    else if (s.insightWords && !w.baseline && WeekWords.facts(w).isNotBlank() && NoteWork.canWrite(c)) {
                        if (tried == start.toString()) Quiet("Gemma's version didn't pass the checks, so this plain one stays.")
                        else TextButton(onClick = { scope.launch { if (!Insights.write(c, start)) tried = start.toString() } }) { Text("Let Gemma write it") }
                    }
                } }
                section("Better", w.of(Change.BETTER)); section("Worse", w.of(Change.WORSE)); section("Changed", w.of(Change.DIFFERENT))
                section("About the same", w.of(Change.SAME)); section(if (w.baseline) "Your starting point" else "Not enough data to compare", w.of(Change.NONE))
                val gone = w.missing.filter { it != Metric.TASKS }
                if (gone.isNotEmpty()) item { Panel {
                    Title("No data for"); Text(gone.joinToString { it.title })
                    if (Metric.SCREEN in gone && !s.reportOn) { Quiet("Screen time is only saved while \"Count my apps\" is on."); FilledTonalButton(onClick = { go(Screen.PHONE) }) { Text("Open Phone use") } }
                } }
                if (s.linksOn) item { LinkPanel(links) }
                item { Panel {
                    Title("How this is worked out")
                    Quiet("Only full days count, from Sunday to Saturday, and a day starts at ${clockOf(s.dayStartMin)}. Two weeks are compared when both have enough data: 5 days, or 5 check-ins.")
                    Quiet("Consistency is the check-ins you answered, divided by the ones sent. Paused ones don't count.")
                    Quiet("Productivity has two parts: the share of check-ins you marked as planned, and the tasks you finished.")
                    Quiet("Sleep is better when it gets closer to ${Weeks.time(s.sleepGoodFromMin)} to ${Weeks.time(s.sleepGoodToMin)} a night. Caffeine is an estimate from the drinks you logged, so it isn't judged.")
                } }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(title: String, lines: List<Line>) {
    if (lines.isEmpty()) return
    item { Panel { Title(title); lines.forEach { LineRow(it) } } }
}

@Composable
private fun LineRow(l: Line) {
    var open by rememberSaveable(l.metric) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { open = !open }, Arrangement.spacedBy(4.dp)) {
        Text(l.metric.title, fontWeight = FontWeight.SemiBold)
        Text(Weeks.value(l.metric, l.value))
        if (l.before != null) Quiet((if (l.change == Change.SAME) "Before: " else "${Weeks.difference(l.metric, l.value, l.before)}. Before: ") + Weeks.value(l.metric, l.before))
        if (open) { WeekBars(l); Weeks.basis(l).takeIf { it.isNotEmpty() }?.let { Quiet(it.replaceFirstChar(Char::uppercase)) } }
    }
}

/** One bar for each day. A day without data has no bar, which is not the same as zero. */
@Composable
private fun WeekBars(l: Line) {
    val top = maxOf(l.perDay.filterNotNull().maxOrNull() ?: return, 1.0)
    val color = MaterialTheme.colorScheme.primary; val base = MaterialTheme.colorScheme.outlineVariant
    val names = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    Canvas(Modifier.fillMaxWidth().height(72.dp).semantics { contentDescription = names.zip(l.perDay).joinToString { (n, v) -> "$n: ${v?.let { Weeks.plainValue(l.metric, it) } ?: "no data"}" } }) {
        val slot = size.width / 7; val wide = slot * 0.55f
        drawLine(base, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        l.perDay.forEachIndexed { i, v -> if (v != null) { val h = maxOf(size.height * (v / top).toFloat(), 2.dp.toPx()); drawRoundRect(color, Offset(slot * i + (slot - wide) / 2, size.height - h), Size(wide, h), CornerRadius(3.dp.toPx())) } }
    }
    Row(Modifier.fillMaxWidth()) { names.forEachIndexed { i, n -> Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(n, style = MaterialTheme.typography.labelSmall); Text(l.perDay[i]?.let { Weeks.barLabel(l.metric, it) } ?: "–", style = MaterialTheme.typography.labelSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    } } }
}

/** Keeps a number and its unit on one line. */
private fun together(s: String) = s.replace(Regex("(?<=\\d) (?=(?:h|min|AM|PM)\\b)"), "\u00A0")

@Composable
private fun LinkPanel(links: List<Link>) = Panel {
    Title("Possible links")
    val found = links.filter { it.answer != null }
    found.forEach { Text(together(it.answer!!)) }
    if (found.isEmpty()) Text("Nothing clear yet.")
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = !open }) { Text(if (open) "Hide the questions" else "What I'm looking for") }
    if (open) links.forEach { Column { Text(together(it.question)); Quiet(it.status) } }
    Quiet("Needs at least ${Links.DAYS_NEEDED} days. A link only means that two things tend to come together, not that one causes the other.")
}

/** On the Today page, until the newest look back has been opened. */
@Composable
fun WeekCard(s: AppSettings, open: () -> Unit) {
    if (!s.insightOn || s.insightSentWeek.isEmpty() || s.insightSeenWeek == s.insightSentWeek) return
    Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
        Title("Your week is ready"); Button(onClick = open) { Text("Look back") }
    }
}

/** Shown in Settings, under Your week. */
@Composable
fun WeekSettings(s: AppSettings) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    fun set(change: (AppSettings) -> AppSettings) { scope.launch { Scheduler.insight(c, c.app.repo.updateSettings(change)) } }
    SwitchRow("Weekly insight", "A notification every Sunday", s.insightOn) { v -> set { it.copy(insightOn = v) } }
    if (s.insightOn) TimeRow("Send it at", s.insightMin) { v -> set { it.copy(insightMin = v) } }
    SwitchRow("Let Gemma write the summary", "Only the wording. All numbers come from the app.", s.insightWords) { v -> set { it.copy(insightWords = v) } }
    SwitchRow("Look for possible links", null, s.linksOn) { v -> set { it.copy(linksOn = v) } }
    TimeRow("Late tea or coffee starts at", s.lateCaffeineMin) { v -> set { it.copy(lateCaffeineMin = v) } }
    NumberRow("Good sleep, from", s.sleepGoodFromMin, "min", 180..720) { v -> set { it.copy(sleepGoodFromMin = v, sleepGoodToMin = maxOf(it.sleepGoodToMin, v)) } }
    NumberRow("Good sleep, up to", s.sleepGoodToMin, "min", 180..900) { v -> set { it.copy(sleepGoodToMin = v, sleepGoodFromMin = minOf(it.sleepGoodFromMin, v)) } }
}
