package com.lifestyletracker.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.CheckIn
import com.lifestyletracker.data.CheckInKind
import com.lifestyletracker.data.TaskItem
import com.lifestyletracker.logic.FollowUps
import com.lifestyletracker.logic.TaskPicker
import com.lifestyletracker.nap.NapPicker
import com.lifestyletracker.prompts.Notifications
import com.lifestyletracker.prompts.TaskActions
import kotlinx.coroutines.launch

/**
 * The check-in questions. It opens without the app lock because it shows nothing that was saved:
 * no history, no recent activities, and no task title until the user unlocks.
 */
class CheckInActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        setRecentsScreenshotEnabled(false)
        val promptId = intent.getStringExtra(PROMPT_ID)
        val review = intent.getBooleanExtra(REVIEW, false)
        setContent {
            val s = rememberSettings()
            AppTheme(s) {
                if (s != null) Column(
                    Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                    Arrangement.spacedBy(20.dp),
                ) {
                    if (s.checkInsOn) CheckInFlow(s, promptId, review) { finish() }
                    else {
                        Question("Check-ins are turned off")
                        Quiet("You can turn them on again in Settings.")
                        TextButton(onClick = { finish() }) { Text("Close") }
                    }
                }
            }
        }
    }

    companion object {
        const val PROMPT_ID = "prompt"
        const val REVIEW = "review"
    }
}

private val activities = listOf("Work", "Study", "Phone", "Eating", "Resting", "Chores", "Exercise", "With people", "Travelling", "Watching something")

private enum class After { FOLLOW_UP, NAP, TASK, END }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CheckInActivity.CheckInFlow(s: AppSettings, promptFromIntent: String?, review: Boolean, close: () -> Unit) {
    val repo = app.repo
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableIntStateOf(0) }
    var activity by rememberSaveable { mutableStateOf("") }
    var other by rememberSaveable { mutableStateOf("") }
    var energy by rememberSaveable { mutableIntStateOf(0) }
    var mood by rememberSaveable { mutableIntStateOf(0) }
    var saved by remember { mutableStateOf<CheckIn?>(null) }
    var after by remember { mutableStateOf(After.FOLLOW_UP) }
    var offer by remember { mutableStateOf<TaskItem?>(null) }
    var saving by remember { mutableStateOf(false) }

    BackHandler(enabled = step in 1..3) { step-- }

    fun nextOffer() {
        scope.launch {
            offer = if (s.tasksOn && s.taskOffersOn && energy >= s.taskOfferEnergy)
                TaskPicker.pick(repo.dao.allTasks(), System.currentTimeMillis()) else null
            after = when {
                s.napsOn && s.napOffersOn && energy <= s.napOfferEnergy -> After.NAP
                offer != null -> After.TASK
                else -> After.END
            }
        }
    }

    fun save(planned: Boolean) {
        if (saving) return
        saving = true
        scope.launch {
            val now = System.currentTimeMillis()
            // A check-in opened by hand also answers a prompt that is still waiting.
            val prompt = promptFromIntent ?: repo.openCheckInPrompt(now)?.id
            val question = if (s.followUpsOn) FollowUps.pick(energy, mood, planned, review, (now / 3_600_000L).toInt()) else null
            val c = CheckIn(
                at = now, promptId = prompt, activity = activity, energy = energy, mood = mood, planned = planned,
                kind = if (review) CheckInKind.REVIEW else if (prompt != null) CheckInKind.SCHEDULED else CheckInKind.MANUAL,
                followUpQuestion = question,
            )
            repo.dao.save(c)
            prompt?.let { repo.dao.markAnswered(it) }
            Notifications.manager(this@CheckInFlow).cancel(Notifications.ID_CHECK_IN)
            saved = c
            step = 4
            if (question == null) nextOffer()
        }
    }

    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text(if (review) "Review of the day" else "Check-in", style = MaterialTheme.typography.titleLarge)
        TextButton(onClick = close) { Text("Close") }
    }
    if (step < 4) LinearProgressIndicator(progress = { (step + 1) / 5f }, modifier = Modifier.fillMaxWidth())

    when (step) {
        0 -> {
            Question(if (review) "What took most of your evening?" else "What are you doing?")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                activities.forEach { a ->
                    FilledTonalButton(onClick = { activity = a; step = 1 }, modifier = Modifier.heightIn(min = 48.dp)) { Text(a) }
                }
            }
            val useOther = { if (other.isNotBlank()) { activity = other.trim(); step = 1 } }
            OutlinedTextField(other, { other = it.take(80) }, Modifier.fillMaxWidth(), label = { Text("Something else") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions { useOther() })
            if (other.isNotBlank()) Button(onClick = useOther) { Text("Next") }
        }
        1 -> { Question("Energy?"); Scale(energy.takeIf { it > 0 }, "Empty", "Full") { energy = it; step = 2 } }
        2 -> { Question("Mood?"); Scale(mood.takeIf { it > 0 }, "Low", "Great") { mood = it; step = 3 } }
        3 -> {
            Question(if (review) "Did today go roughly to plan?" else "Was this planned?")
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                Button(onClick = { save(true) }, modifier = Modifier.weight(1f).heightIn(min = 60.dp)) { Text("Yes") }
                FilledTonalButton(onClick = { save(false) }, modifier = Modifier.weight(1f).heightIn(min = 60.dp)) { Text("No") }
            }
        }
        else -> saved?.let { c ->
            when (after) {
                After.FOLLOW_UP -> c.followUpQuestion?.let { q ->
                    var answer by rememberSaveable { mutableStateOf("") }
                    Question(q)
                    OutlinedTextField(answer, { answer = it }, Modifier.fillMaxWidth(), label = { Text("A few words is plenty") }, minLines = 2,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(enabled = answer.isNotBlank(), onClick = {
                            scope.launch { repo.dao.save(c.copy(followUpAnswer = answer.trim())); nextOffer() }
                        }) { Text("Save") }
                        TextButton(onClick = { nextOffer() }) { Text("Skip") }
                    }
                }
                After.NAP -> {
                    Question("Want to take a nap?")
                    Quiet("You're running on fumes. A short one might beat pushing through.")
                    NapPicker(s, energy, showTrackNames = false) { close() }
                    TextButton(onClick = close) { Text("No thanks") }
                }
                After.TASK -> offer?.let { TaskOffer(s, it, close) }
                After.END -> if (review) {
                    Question("Day logged. Sleep well when you get there.")
                    Button(onClick = { startActivity(Intent(this@CheckInFlow, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); close() }) { Text("See today") }
                } else LaunchedEffect(Unit) { close() }
            }
        }
    }
}

@Composable
private fun CheckInActivity.TaskOffer(s: AppSettings, task: TaskItem, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var visible by remember { mutableStateOf(!s.appLockOn || AppLock.unlocked || !AppLock.phoneHasLock(this)) }
    Question("You've got energy. Spend it on something?")
    if (!visible) {
        Quiet("One of your saved tasks suits this moment.")
        Button(onClick = { AppLock.ask(this, "Show the task") { visible = true } }) { Text("Unlock to see it") }
        TextButton(onClick = close) { Text("No thanks") }
    } else {
        Panel {
            Text(task.title, style = MaterialTheme.typography.titleLarge)
            Quiet("${minutesText(task.durationMin)} · ${TaskPicker.label(task.energyNeeded)}")
        }
        Button(onClick = { scope.launch { TaskActions.start(this@TaskOffer, task); close() } }, modifier = Modifier.fillMaxWidth()) { Text("Start") }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(onClick = { scope.launch { TaskActions.later(this@TaskOffer, task); close() } }, modifier = Modifier.weight(1f)) { Text("Later") }
            FilledTonalButton(onClick = { scope.launch { TaskActions.notToday(this@TaskOffer, task); close() } }, modifier = Modifier.weight(1f)) { Text("Not today") }
        }
    }
}

@Composable
fun Question(text: String) = Text(text, style = MaterialTheme.typography.headlineMedium)
