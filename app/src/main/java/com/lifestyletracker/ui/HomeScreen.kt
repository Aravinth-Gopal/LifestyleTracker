package com.lifestyletracker.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Icon
import androidx.compose.runtime.produceState
import androidx.compose.ui.res.painterResource
import com.lifestyletracker.R
import com.lifestyletracker.health.HealthReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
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

/** Now: what needs you, how you are, and how the day is going. */
@Composable
fun HomeScreen(s: AppSettings, go: (Screen) -> Unit, gear: (Group) -> Unit) {
    val c = LocalContext.current
    val dao = c.app.repo.dao
    val scope = rememberCoroutineScope()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    val canNotify = rememberCanNotify()
    LifecycleResumeEffect(Unit) { now = System.currentTimeMillis(); onPauseOrDispose { } }
    val day = DayClock.dayOf(now, s.dayStartMin, ZoneId.systemDefault())
    val (from, to) = remember(day, s.dayStartMin) { DayClock.rangeOf(now, s.dayStartMin, ZoneId.systemDefault()) }
    val intakes by remember(from, to) { dao.intakesBetween(from, to) }.collectAsStateWithLifecycle(emptyList())
    val tasks by remember { dao.tasks() }.collectAsStateWithLifecycle(emptyList())
    val naps by remember { dao.naps() }.collectAsStateWithLifecycle(emptyList())
    val prompts by remember(from) { dao.promptsSinceFlow(from - 7 * 24 * 3_600_000L) }.collectAsStateWithLifecycle(emptyList())
    val found by remember { dao.openSuggestions() }.collectAsStateWithLifecycle(emptyList())

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Together in one place, so that a card with nothing to say leaves no gap.
        item { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            DayHeader(day, now, s, page = 0)
            WeekCard(s) { go(Screen.INSIGHT) }
            WaterNudge(s, now)
            WalkHint(s, now)
        } }

        naps.firstOrNull { it.endedAt == null }?.let { nap ->
            item { Panel(color = MaterialTheme.colorScheme.primaryContainer) {
                Title("Nap in progress")
                Text("The alarm rings at ${clock(nap.alarmAt)}.")
                Button(onClick = { scope.launch { NapController.end(c)?.let { c.startActivity(AlarmActivity.intent(c, it.id, awake = true)) } } }) { Text("End nap") }
            } }
        }
        naps.firstOrNull { it.endedAt != null && !it.reviewed && now - it.endedAt < 2 * 3_600_000L }?.let { nap ->
            item { Panel {
                Title("Energy after your nap?")
                Scale(null, "Empty", "Full") { v -> scope.launch { dao.save(nap.copy(energyAfter = v, reviewed = true)) } }
                TextButton(onClick = { scope.launch { dao.save(nap.copy(reviewed = true)) } }) { Text("Skip") }
            } }
        }

        if (s.tasksOn) items(tasks.filter { it.status == TaskStatus.STARTED }, key = { it.id }) { t ->
            Panel(color = MaterialTheme.colorScheme.primaryContainer) {
                Title(t.title)
                val end = t.expectedEndAt ?: 0
                Text(if (end > now) "In progress until about ${clock(end)}." else "Time's up. Is it done?")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { scope.launch { TaskActions.done(c, t.id) } }) { Text("Done") }
                    FilledTonalButton(onClick = { scope.launch { TaskActions.moreTime(c, t.id) } }) { Text("More time") }
                    TextButton(onClick = { scope.launch { TaskActions.backToList(c, t.id) } }) { Text("Stop") }
                }
            }
        }

        if (s.feelingsOn) item { FeelingCard(s, tasks, go, gear) }

        item { Panel {
            CardTitle("Quick buttons") { gear(Group.FOOD) }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                if (s.checkInsOn) QuickButton("Check in", R.drawable.ic_check) { c.startActivity(Intent(c, CheckInActivity::class.java)) }
                if (s.napsOn) QuickButton("Nap", R.drawable.ic_moon) { go(Screen.NAP) }
                if (s.foodOn) QuickButton("Food", R.drawable.ic_food) { go(Screen.FOOD) }
            }
            if (s.foodOn) {
                DrinkButtons()
                Quiet("Today: ${Drinks.count(intakes, IntakeType.TEA)} tea, ${Drinks.count(intakes, IntakeType.COFFEE)} coffee, " +
                    "${Drinks.count(intakes, IntakeType.WATER)} water. Caffeine: about ${Drinks.caffeineEstimate(intakes)} mg (estimate).")
            }
        } }

        if (s.goalsOn) item(key = "goals") { GoalCard(s, { gear(Group.GOALS) }) { go(Screen.GOALS) } }

        // The next things with a time, until the day ends.
        val soon = tasks.filter { (it.ringsAt() ?: Long.MAX_VALUE) < to }.sortedBy { it.ringsAt() }
        if (s.tasksOn && soon.isNotEmpty()) item { Panel {
            CardTitle("Coming up") { gear(Group.TASKS) }
            soon.take(3).forEach { Text("${clock(it.ringsAt()!!)}  ${it.title}") }
            TextButton(onClick = { go(Screen.TASKS) }) { Text(if (soon.size > 3) "See all ${soon.size}" else "Open tasks") }
        } }

        if (found.isNotEmpty()) item { Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
            Title(if (found.size == 1) "I found something in your note" else "I found ${found.size} things in your notes")
            Text(found.take(4).joinToString("\n") { "• " + it.title })
            Button(onClick = { go(Screen.NOTES) }) { Text("Have a look") }
        } }
        if (s.checkInsOn && !canNotify) item {
            NotificationCard("Turn on check-ins", "I need permission to send notifications, so I can ask how it's going at the times you choose.")
        }
        else if (!s.batteryGuideDone) item { Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
            Title("One more step: battery setup")
            Text("${if (onSamsung) "Samsung puts" else "Many phones put"} quiet apps to sleep. A few taps make sure check-ins arrive on time.")
            Button(onClick = { go(Screen.BATTERY) }) { Text("Show me") }
        } }

        if (s.checkInsOn && PromptPolicy.shouldOfferLessOften(prompts, s, now)) item { Panel {
            Title("Am I asking too much?")
            Text("You've let most of my recent questions go by. No offence taken. Want fewer?")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { scope.launch {
                    Scheduler.checkIns(c, c.app.repo.updateSettings { PromptPolicy.fewerCheckIns(it).copy(lessOftenAskedAt = now) })
                } }) { Text("Ask less often") }
                TextButton(onClick = { scope.launch { c.app.repo.updateSettings { it.copy(lessOftenAskedAt = now) } } }) { Text("Keep it as it is") }
            }
        } }

        if (s.healthOn || !s.healthCardDone) item { HealthCard(s, { gear(Group.HEALTH) }) { go(Screen.HEALTH) } }
        if (s.reportOn || s.sessionsOn || s.bubbleOn || !s.phoneCardDone) item { PhoneCard(s, day, from, now, { gear(Group.PHONE) }) { go(Screen.PHONE) } }

        item { Panel {
            val paused = s.pausedUntil > now
            Title(if (paused) "Paused until ${dateAndClock(s.pausedUntil)}" else "Need quiet time?")
            if (paused) FilledTonalButton(onClick = { scope.launch { c.app.repo.updateSettings { it.copy(pausedUntil = 0) } } }) { Text("Resume now") }
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { scope.launch { ActionReceiver.pause(c, false); now = System.currentTimeMillis() } }) { Text("Pause 1 hour") }
                FilledTonalButton(onClick = { scope.launch { ActionReceiver.pause(c, true); now = System.currentTimeMillis() } }) { Text("Until tomorrow") }
            }
        } }

    }
}

@Composable
private fun RowScope.QuickButton(label: String, icon: Int, onClick: () -> Unit) = FilledTonalButton(onClick, Modifier.weight(1f).heightIn(min = 64.dp), contentPadding = PaddingValues(4.dp)) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(painterResource(icon), null); Text(label) }
}

/** Only on this page, never as a notification. */
@Composable
private fun WaterNudge(s: AppSettings, now: Long) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val last by remember { c.app.repo.dao.lastWater().map { it ?: 0L } }.collectAsStateWithLifecycle(-1L)
    val asleep = DayClock.isWithin(DayClock.minuteOfDay(now, ZoneId.systemDefault()), s.quietStartMin, s.quietEndMin)
    val since = now - last
    // Somebody who never logs water doesn't want to hear about it.
    if (last <= 0 || !s.foodOn || !s.waterOn || asleep || now < s.waterHiddenUntil || since < s.waterHours * 3_600_000L) return
    Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
        Title(if (since < 16 * 3_600_000L) "It's been ${minutesText((since / 60_000).toInt())} since your last water" else "No water logged for a while")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { scope.launch { c.app.repo.logDrink(IntakeType.WATER) } }) { Text("I had some") }
            TextButton(onClick = { scope.launch { c.app.repo.updateSettings { it.copy(waterHiddenUntil = now + 3_600_000L) } } }) { Text("Not now") }
        }
    }
}

/** Speaks up only when the phone itself counted a lot of steps within the last hour. */
@Composable
private fun WalkHint(s: AppSettings, now: Long) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    if (!s.walkHintOn || !s.stepsOn || now < s.walkHiddenUntil) return
    val steps by produceState<Int?>(null, now / 120_000) { value = withContext(Dispatchers.IO) { HealthReader.lastHourSteps(c) } }
    val n = steps?.takeIf { it >= s.walkSteps } ?: return
    Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
        Title("Walking a lot")
        Text("About ${java.text.NumberFormat.getIntegerInstance().format(n)} steps in the last hour. Keep it up, and rest if you're tired.")
        TextButton(onClick = { scope.launch { c.app.repo.updateSettings { it.copy(walkHiddenUntil = now + 2 * 3_600_000L) } } }) { Text("OK") }
    }
}
