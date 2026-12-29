package com.lifestyletracker.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.Feeling
import com.lifestyletracker.data.IntakeType
import com.lifestyletracker.data.TaskItem
import com.lifestyletracker.logic.DayClock
import com.lifestyletracker.logic.Mood
import com.lifestyletracker.logic.Tip
import com.lifestyletracker.logic.Tips
import com.lifestyletracker.prompts.TaskActions
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.ZoneId

/** "How are you?" in one tap, and then an offer or two. */
@Composable
fun FeelingCard(s: AppSettings, tasks: List<TaskItem>, go: (Screen) -> Unit, gear: (Group) -> Unit) {
    val c = LocalContext.current
    val dao = c.app.repo.dao
    val scope = rememberCoroutineScope()
    var typing by rememberSaveable { mutableStateOf(false) }
    var typed by rememberSaveable { mutableStateOf("") }
    var savedId by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var offered by rememberSaveable { mutableStateOf<String?>(null) }
    var breathing by rememberSaveable { mutableStateOf(false) }

    fun felt(what: String) = scope.launch {
        val f = Feeling(at = System.currentTimeMillis(), name = what)
        dao.save(f); name = what; typed = ""; typing = false; offered = null; savedId = f.id
    }
    /** Remembers what was picked, so that the diary shows it. */
    fun then(t: Tip) = scope.launch { savedId?.let { id -> dao.feeling(id)?.let { dao.save(it.copy(then = t.label)) } } }

    Panel {
        if (savedId == null) {
            CardTitle("How are you?") { gear(Group.FEELINGS) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Mood.entries.forEach { m -> FilledTonalButton(onClick = { felt(m.label) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(m.label) } }
                TextButton(onClick = { typing = !typing }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Type it…") }
            }
            if (typing) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(typed, { typed = it.take(80) }, Modifier.weight(1f), label = { Text("I feel…") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { if (typed.isNotBlank()) felt(typed.trim()) })
                Button(enabled = typed.isNotBlank(), onClick = { felt(typed.trim()) }) { Text("Save") }
            }
        } else {
            val mood = Mood.guess(name); val now = System.currentTimeMillis()
            Title("$name, saved at ${clock(remember(savedId) { now })}")
            val task = when (offered) { Tip.BIG_TASK.name -> Tips.big(tasks, now); Tip.EASY_TASK.name -> Tips.easy(tasks, now); else -> null }
            if (task != null) {
                Text(task.title, style = MaterialTheme.typography.titleLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (task.timed) Button(onClick = { scope.launch { TaskActions.start(c, task) }; savedId = null }) { Text("Start") }
                    else Button(onClick = { scope.launch { TaskActions.done(c, task.id) }; savedId = null }) { Text("Done") }
                    TextButton(onClick = { go(Screen.TASKS) }) { Text("Other tasks") }
                    TextButton(onClick = { savedId = null }) { Text("Not now") }
                }
            } else {
                val tips = if (s.tipsOn) Tips.forMood(mood, s, DayClock.minuteOfDay(now, ZoneId.systemDefault()), tasks, now) else emptyList()
                if (tips.isNotEmpty()) {
                    Text(mood?.answer ?: "Noted. Would one of these help?")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        tips.forEach { t -> FilledTonalButton(modifier = Modifier.heightIn(min = 48.dp), onClick = {
                            then(t)
                            when (t) {
                                Tip.BIG_TASK, Tip.EASY_TASK -> offered = t.name
                                Tip.NAP -> { savedId = null; go(Screen.NAP) }
                                Tip.WATER, Tip.TEA -> { scope.launch { c.app.repo.logDrink(if (t == Tip.TEA) IntakeType.TEA else IntakeType.WATER) }; toast(c, if (t == Tip.TEA) "Enjoy it. One tea logged." else "Good. One water logged."); savedId = null }
                                Tip.MUSIC -> { playMusic(c); savedId = null }
                                Tip.BREATHE -> breathing = true
                                Tip.WALK -> { toast(c, "Ten minutes is plenty. Off you go."); savedId = null }
                                Tip.WRITE -> { c.startActivity(Intent(c, QuickNoteActivity::class.java)); savedId = null }
                            }
                        }) { Text(t.label) } }
                    }
                } else Quiet("Noted. You'll find it under Today.")
                TextButton(onClick = { savedId = null }) { Text("I'm fine") }
            }
        }
    }
    if (breathing) Breathing { breathing = false; savedId = null }
}

private fun toast(c: Context, text: String) = Toast.makeText(c.applicationContext, text, Toast.LENGTH_SHORT).show()

/** Opens the phone's music app. */
private fun playMusic(c: Context) = try {
    c.startActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
} catch (e: ActivityNotFoundException) { toast(c, "I couldn't find a music app on this phone.") }

/** Two minutes: 4 seconds in, 6 seconds out. */
@Composable
fun Breathing(close: () -> Unit) {
    val rounds = 12
    var round by remember { mutableIntStateOf(0) }
    var inward by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (round < rounds) { inward = true; delay(4_000); inward = false; delay(6_000); round++ } }
    val size by animateFloatAsState(if (inward) 1f else 0.45f, tween(if (inward) 4_000 else 6_000), label = "breath")
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) { Column(Modifier.safeDrawingPadding().padding(24.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
            Text(if (round >= rounds) "That's two minutes. Better?" else if (inward) "Breathe in" else "Breathe out", style = MaterialTheme.typography.headlineMedium)
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { Box(Modifier.size(260.dp).graphicsLayer { scaleX = size; scaleY = size }.background(MaterialTheme.colorScheme.primaryContainer, CircleShape)) }
            Quiet("This is a calming exercise, not medical advice.")
            Button(onClick = close, modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 52.dp)) { Text(if (round >= rounds) "Done" else "Stop") }
        } }
    }
}
