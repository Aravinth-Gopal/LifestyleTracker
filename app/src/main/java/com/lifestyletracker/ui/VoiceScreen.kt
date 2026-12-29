package com.lifestyletracker.ui

import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifestyletracker.ai.ModelPack
import com.lifestyletracker.ai.Models
import com.lifestyletracker.ai.NoteWork
import com.lifestyletracker.ai.SpeechModel
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.Transcript
import com.lifestyletracker.data.VoiceNote
import com.lifestyletracker.logic.Speech
import com.lifestyletracker.voice.OldAudio
import com.lifestyletracker.voice.Player
import com.lifestyletracker.voice.PlayerBar
import com.lifestyletracker.voice.Voice
import com.lifestyletracker.voice.VoiceActivity
import com.lifestyletracker.voice.VoiceFiles
import com.lifestyletracker.voice.VoiceService
import com.lifestyletracker.voice.rememberPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun secondsText(ms: Long) = if (ms < 60_000) "${(ms + 500) / 1000} s" else "%d:%02d min".format(ms / 60_000, ms / 1000 % 60)

/** Voice notes, the speech models, and how well each model does with the user's own voice. */
@Composable
fun VoiceScreen(s: AppSettings, gear: () -> Unit) {
    val c = LocalContext.current
    val dao = c.app.repo.dao
    val scope = rememberCoroutineScope()
    val notes by remember { dao.voiceNotes() }.collectAsStateWithLifecycle(emptyList())
    val transcripts by remember { dao.transcripts() }.collectAsStateWithLifecycle(emptyList())
    val work by Voice.work.collectAsStateWithLifecycle()
    val problems by Voice.problems.collectAsStateWithLifecycle()
    var refresh by remember { mutableIntStateOf(0) }
    val installed = remember(refresh) { ModelPack.entries.filter { Models.installed(c, it) } }
    val usable = SpeechModel.entries.filter { it.pack in installed }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { VoiceService.recover(c) } }

    // The screen stays on during a comparison, so that Android doesn't slow the models down.
    val view = LocalView.current
    DisposableEffect(work != null) { view.keepScreenOn = work != null; onDispose { view.keepScreenOn = false } }

    val player = rememberPlayer()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageTitle("Recordings and AI", gear) { if (s.voiceOn) Button(onClick = { player.close(); c.startActivity(Intent(c, VoiceActivity::class.java)) }) { Text("Record") } } }
        work?.let { w -> item { Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
            Title("${w.model.label} is listening…")
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Quiet("${w.left} ${if (w.left == 1) "job" else "jobs"} to go. Please keep the app open. The first run of a model takes longest.")
            TextButton(onClick = { Voice.stop() }) { Text("Stop") }
        } } }
        if (problems.isNotEmpty()) item { Panel { Title("Some of it didn't work"); problems.distinct().forEach { Text(it) } } }
        item { ModelsPanel(work != null) { refresh++ } }
        if (ModelPack.GEMMA in installed) item { PhotoPanel(work != null) }
        if (usable.isNotEmpty() && notes.isNotEmpty()) item { Scores(s, usable, notes, transcripts, work != null) }
        if (notes.isEmpty()) item { Quiet("No recordings yet. Tap Record and talk the way you normally would.") }
        items(notes, key = { it.id }) { n ->
            VoiceCard(n, transcripts.filter { it.voiceId == n.id }, usable, work, player)
        }
    }
}

/** Opens the file picker in the folder with the models, instead of an empty "Recent" list. */
private object PickModels : ActivityResultContracts.OpenMultipleDocuments() {
    override fun createIntent(context: Context, input: Array<String>): Intent = super.createIntent(context, input)
        .putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download/LifestyleTracker-models"))
}

@Composable
private fun ModelsPanel(busy: Boolean, changed: () -> Unit) {
    val c = LocalContext.current
    val scope = c.app.scope
    var progress by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<List<String>>(emptyList()) }
    var deleting by remember { mutableStateOf<ModelPack?>(null) }
    val pick = rememberLauncherForActivityResult(PickModels) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            withContext(Dispatchers.Main) { progress = "Starting…"; result = emptyList() }
            val lines = withContext(Dispatchers.IO) { Models.import(c, uris) { name, percent -> scope.launch(Dispatchers.Main) { if (progress != null) progress = "$name: $percent%" } } }
            withContext(Dispatchers.Main) { progress = null; result = lines; changed() }
        }
    }
    Panel {
        Title("AI models (optional)")
        Quiet("Everything else works without them. Whisper turns speech into text. Gemma tidies notes and finds tasks, and needs a fast phone with about 8 GB of memory. Download the files yourself, because this app has no internet, then import them here." + if (com.lifestyletracker.BuildConfig.PROJECT_PAGE.isEmpty()) "" else " The user manual has the links.")
        ModelPack.entries.forEach { p ->
            val missing = Models.missing(c, p)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.label)
                    Quiet(when {
                        missing.isEmpty() -> "Ready, ${Models.sizeText(p.size)}"
                        missing.size == p.files.size -> "Not imported, ${Models.sizeText(p.size)}"
                        else -> "Still missing: " + missing.joinToString { it.name }
                    })
                }
                if (missing.size < p.files.size) TextButton(enabled = !busy && progress == null, onClick = { deleting = p }) { Text("Remove") }
            }
        }
        if (ModelPack.entries.any { !Models.installed(c, it) }) {
            Button(enabled = !busy && progress == null, onClick = { AppLock.expectShortTrip(); pick.launch(arrayOf("*/*")) }) { Text("Import model files") }
            Quiet("Pick all the downloaded model files at once. The app works out which is which and checks that each one is complete.")
        }
        progress?.let { Text(it); LinearProgressIndicator(Modifier.fillMaxWidth()) }
        result.forEach { Text(it) }
        if (result.any { it.endsWith("imported.") || it.endsWith("already here.") }) Quiet("You can delete the files marked imported or already here from your Download folder now. The app has its own copy.")
    }
    deleting?.let { p -> Confirm("Remove ${p.label}?", "This frees ${Models.sizeText(p.size)}. Your recordings and texts stay. To use the model again, you need its files again.", "Remove",
        { deleting = null; scope.launch { withContext(Dispatchers.IO) { Models.delete(c, p) }; withContext(Dispatchers.Main) { result = emptyList(); changed() } } }, { deleting = null }) }
}

/** The rule for deleting recordings by themselves. It asks first when that would delete something right now. */
@Composable
private fun AutoDelete(s: AppSettings, changed: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf<Pair<Int, Int>?>(null) } // days, and how many recordings go now
    fun use(days: Int) = scope.launch { c.app.repo.updateSettings { it.copy(audioKeepDays = days) }; withContext(Dispatchers.IO) { OldAudio.clean(c) }; changed() }
    fun choose(days: Int) = scope.launch { val n = withContext(Dispatchers.IO) { OldAudio.due(c, days).size }; if (n == 0) use(days) else asking = days to n }
    var typing by remember { mutableStateOf(false) }
    Text("Delete recordings automatically after")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(s.audioKeepDays == 0, { use(0) }, { Text("Never") })
        val usual = listOf(7, 30, 90)
        usual.forEach { d -> FilterChip(s.audioKeepDays == d, { choose(d) }, { Text("$d days") }) }
        val own = s.audioKeepDays > 0 && s.audioKeepDays !in usual
        FilterChip(own, { typing = true }, { Text(if (own) "${s.audioKeepDays} ${if (s.audioKeepDays == 1) "day" else "days"}" else "Other…") })
    }
    Quiet("Only the sound goes. Your notes and texts stay. A recording that isn't text yet is never deleted automatically.")
    if (typing) {
        var text by remember { mutableStateOf("") }
        val days = text.toIntOrNull()?.takeIf { it in 1..3650 }
        AlertDialog(onDismissRequest = { typing = false }, title = { Text("Delete recordings after") },
            text = { OutlinedTextField(text, { text = it.filter(Char::isDigit).take(4) }, singleLine = true, label = { Text("1 to 3650 days") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)) },
            confirmButton = { TextButton(enabled = days != null, onClick = { typing = false; choose(days!!) }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { typing = false }) { Text("Cancel") } })
    }
    asking?.let { (days, n) -> Confirm("Delete $n old ${if (n == 1) "recording" else "recordings"} now?", "${if (n == 1) "It is" else "They are"} $days ${if (days == 1) "day" else "days"} old or more. The texts stay, but the sound can't be brought back.", "Delete",
        { asking = null; use(days) }, { asking = null }) }
}

@Composable
private fun Scores(s: AppSettings, usable: List<SpeechModel>, notes: List<VoiceNote>, transcripts: List<Transcript>, busy: Boolean) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val withSound = notes.filter { VoiceFiles.file(c, it.id).exists() }
    Panel {
        Title("Which model understands you best?")
        usable.forEach { m ->
            val mine = transcripts.filter { it.model == m.name }.mapNotNull { t -> notes.firstOrNull { it.id == t.voiceId }?.let { it to t } }
            val right = Speech.percentRight(mine.mapNotNull { (n, t) -> n.text?.let { it to t.text } })
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(m.label, fontWeight = FontWeight.SemiBold)
                    if (mine.isEmpty()) Quiet("Not tried yet")
                    else {
                        Text(if (right == null) "Accuracy: type what you really said under a recording" else "$right% of words right, in ${mine.count { it.first.text != null }} ${if (mine.count { it.first.text != null } == 1) "recording" else "recordings"}")
                        val seconds = mine.sumOf { it.first.durationMs } / 1000.0
                        if (seconds > 0) Quiet("%.1f s for 10 s of speech, plus %.1f s to start. Battery up to %s °C.".format(
                            mine.sumOf { it.second.runMs } / 100.0 / seconds, mine.map { it.second.loadMs }.average() / 1000, mine.mapNotNull { it.second.heat }.maxOrNull()?.toString() ?: "?"))
                    }
                }
                if (mine.isNotEmpty()) {
                    if (s.speechModel == m.name) Text("Chosen", color = MaterialTheme.colorScheme.primary)
                    else TextButton(onClick = { scope.launch { c.app.repo.updateSettings { it.copy(speechModel = m.name) } } }) { Text("Choose") }
                }
            }
        }
        val todo = usable.filter { m -> withSound.any { n -> transcripts.none { it.voiceId == n.id && it.model == m.name } } }
        Button(enabled = !busy && todo.isNotEmpty(), onClick = {
            val fresh = withSound.filter { n -> todo.any { m -> transcripts.none { it.voiceId == n.id && it.model == m.name } } }
            Voice.run(c, fresh, todo)
        }) { Text(if (todo.isEmpty()) "All recordings compared" else "Compare on my recordings") }
        Quiet("Close other apps first, and let the phone cool down if it's warm.")
    }
}

@Composable
private fun VoiceCard(n: VoiceNote, texts: List<Transcript>, usable: List<SpeechModel>, work: Voice.Work?, player: Player) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<String?>(null) }
    var changed by remember { mutableIntStateOf(0) }
    val sound = remember(n.id, changed) { VoiceFiles.file(c, n.id).exists() }
    Panel {
        Column { Title(dateAndClock(n.createdAt)); Quiet(secondsText(n.durationMs) + if (sound) "" else ", recording deleted") }
        if (sound) PlayerBar(n.id, player)
        n.text?.let { Quiet("What you said"); Text(it) }
        texts.sortedBy { t -> SpeechModel.of(t.model)?.ordinal ?: 99 }.forEach { t ->
            val right = n.text?.let { Speech.percentRight(listOf(it to t.text)) }
            Quiet((SpeechModel.of(t.model)?.label ?: t.model) + ", %.1f s".format(t.runMs / 1000.0) + (right?.let { ", $it% right" } ?: ""))
            Text(t.text.ifBlank { "(heard nothing)" })
        }
        if (editing) {
            var text by remember { mutableStateOf(n.text.orEmpty()) }
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("What did you really say?") }, supportingText = { Text("Listen first, then type the exact words, for a fair comparison.") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { scope.launch { c.app.repo.dao.save(n.copy(text = text.trim().ifEmpty { null })); editing = false } }) { Text("Save") }
                TextButton(onClick = { editing = false }) { Text("Cancel") }
            }
        } else Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { editing = true }) { Text(if (n.text == null) "Type what I said" else "Correct") }
            if (sound) TextButton(enabled = work == null, onClick = { asking = "sound" }) { Text("Delete audio") }
            TextButton(enabled = work == null, onClick = { asking = "all" }) { Text("Delete") }
        }
    }
    when (asking) {
        "sound" -> Confirm("Delete the recording?", "The texts stay, but you can't listen to it or compare models on it any more.", "Delete audio",
            { asking = null; player.close(); VoiceFiles.delete(c, n.id); changed++ }, { asking = null })
        "all" -> Confirm("Delete this voice note?", "The recording and the texts on this page will be gone. If it became a note, that note stays. This can't be undone.", "Delete",
            { asking = null; player.close(); scope.launch { Voice.delete(c, n) } }, { asking = null })
    }
}

/** Shown in Settings, under Notes. */
@Composable
fun VoiceSettings(s: AppSettings) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val voices by remember { c.app.repo.dao.voiceNotes() }.collectAsStateWithLifecycle(emptyList())
    var refresh by remember { mutableIntStateOf(0) }
    SwitchRow("Voice notes", "Recording from the widget, the floating button and the app", s.voiceOn) { v -> scope.launch { c.app.repo.updateSettings { it.copy(voiceOn = v) } } }
    NumberRow("Longest recording", s.voiceMaxMin, "min", 1..60) { v -> scope.launch { c.app.repo.updateSettings { it.copy(voiceMaxMin = v) } } }
    SwitchRow("Make voice notes neat", "Gemma tidies them by itself. Your own words always stay beside the neat version.", s.tidyVoice) { v -> scope.launch { c.app.repo.updateSettings { it.copy(tidyVoice = v) } } }
    SwitchRow("Make quick typed notes neat too", "For notes from the floating button and the widget", s.tidyTyped) { v -> scope.launch { c.app.repo.updateSettings { it.copy(tidyTyped = v) } } }
    SwitchRow("Long notes only while charging", null, s.longWhenCharging) { v -> scope.launch { c.app.repo.updateSettings { it.copy(longWhenCharging = v) }; NoteWork.kick(c) } }
    if (s.longWhenCharging) NumberRow("A note is long from", s.longFromMin, "min", 1..30) { v -> scope.launch { c.app.repo.updateSettings { it.copy(longFromMin = v) }; NoteWork.kick(c) } }
    SwitchRow("Use the graphics chip for Gemma", "Faster. If it fails, the app switches to the main chip by itself.", s.aiGraphics) { v -> scope.launch { c.app.repo.updateSettings { it.copy(aiGraphics = v) } } }
    AutoDelete(s) { refresh++ }
    Quiet("Recordings take ${Models.sizeText(remember(voices, refresh) { VoiceFiles.size(c) })}. They are part of the full backup.")
}
