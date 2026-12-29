package com.lifestyletracker.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifestyletracker.ai.NoteWork
import com.lifestyletracker.app
import com.lifestyletracker.data.AiStep
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.Note
import com.lifestyletracker.data.SuggestionState
import com.lifestyletracker.data.VoiceNote
import com.lifestyletracker.data.newId
import com.lifestyletracker.logic.Tags
import com.lifestyletracker.photo.PhotoFiles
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

/** Stands for the photo that was just taken or picked. */
private const val NEW_PHOTO = "new"

/** The journal: everything typed, spoken or photographed, newest first. */
@Composable
fun NotesScreen(s: AppSettings, photoNow: Boolean, taken: () -> Unit, gear: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val notes by remember { c.app.repo.dao.notes() }.collectAsStateWithLifecycle(emptyList())
    val voices by remember { c.app.repo.dao.voiceNotes() }.collectAsStateWithLifecycle(emptyList())
    val busy by NoteWork.busy.collectAsStateWithLifecycle()
    val found by remember { c.app.repo.dao.openSuggestions() }.collectAsStateWithLifecycle(emptyList())
    val player = rememberPlayer()
    var search by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    // Kept when Android closes the app behind the camera, so a half-written note survives.
    var newId by rememberSaveable { mutableStateOf<String?>(null) }
    var newAt by rememberSaveable { mutableLongStateOf(0) }
    var newPhoto by rememberSaveable { mutableStateOf(false) }
    fun write(photo: Boolean) { newAt = System.currentTimeMillis(); newPhoto = photo; newId = newId() }
    LaunchedEffect(photoNow) { if (photoNow) { write(photo = true); taken() } }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { VoiceService.recover(c); OldAudio.clean(c); PhotoFiles.clean(c); NoteWork.kick(c) } }
    newId?.let { id -> NoteEditor(remember(id) { Note(id = id, text = "", createdAt = newAt, updatedAt = newAt) }, s, isNew = true, busy = false, player, camera = newPhoto) { newId = null }; return }
    open?.let { id -> notes.firstOrNull { it.id == id }?.let { n -> NoteEditor(n, s, isNew = false, busy == n.id, player) { player.close(); open = null }; return } }

    val tags = notes.flatMap { it.tagList() }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    val shown = notes.filter { n ->
        (tag == null || tag in n.tagList()) && search.trim().split(' ').all { n.text.contains(it, true) || n.tags.contains(it, true) || n.original?.contains(it, true) == true }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageTitle("Notes", gear) }
        item { FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            if (s.voiceOn) Button(onClick = { player.close(); c.startActivity(Intent(c, VoiceActivity::class.java)) }) { Text("Record") }
            FilledTonalButton(onClick = { write(photo = false) }) { Text("Write") }
            if (s.photosOn) FilledTonalButton(onClick = { write(photo = true) }) { Text("Photo") }
        } }
        item { OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), label = { Text("Search") }, singleLine = true) }
        if (tags.isNotEmpty()) item { Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            tags.forEach { t -> FilterChip(tag == t, { tag = if (tag == t) null else t }, { Text("#$t") }) }
        } }
        if (found.isNotEmpty()) {
            item { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Found in your notes", style = MaterialTheme.typography.titleLarge)
                if (found.size > 1) TextButton(onClick = { scope.launch { found.forEach { c.app.repo.dao.save(it.copy(state = SuggestionState.DISMISSED)) } } }) { Text("None of these") }
            } }
            items(found, key = { "s-${it.id}" }) { SuggestionCard(it, s) }
            item { Text("All notes", style = MaterialTheme.typography.titleLarge) }
        }
        // Recordings that aren't text yet.
        items(voices.filter { it.step != AiStep.NONE }, key = { it.id }) { v -> WaitingVoice(v, s, busy == v.id, player) }
        if (shown.isEmpty() && voices.none { it.step != AiStep.NONE }) item { Quiet(if (notes.isEmpty()) "No notes yet." else "Nothing matches that.") }
        items(shown, key = { it.id }) { n ->
            Panel(Modifier.clickable { open = n.id }) {
                if (n.text.isNotBlank()) Text(n.text, maxLines = 5, overflow = TextOverflow.Ellipsis)
                n.photoList().let { p -> if (p.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    p.take(3).forEach { PhotoThumb(it, 72.dp) }
                    if (p.size > 3) Quiet("+${p.size - 3}")
                } }
                val state = when {
                    busy == n.id -> if (n.step == AiStep.WAITING) "Making it neat…" else "Looking for things to do…"
                    n.look == AiStep.WAITING && n.step == AiStep.NONE && NoteWork.canWrite(c) -> "I'll look for things to do in a moment"
                    n.step == AiStep.WAITING && !NoteWork.canWrite(c) -> null
                    n.step == AiStep.WAITING -> if (NoteWork.isLong(n, s) && !NoteWork.charging(c)) "Will be made neat while charging" else "Waiting to be made neat"
                    n.remark != null -> "Has something to check"
                    else -> null
                }
                state?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
                Quiet(listOfNotNull(dateAndClock(n.createdAt), if (n.voiceId != null) "spoken" else null, n.tagList().joinToString(" ") { "#$it" }.ifEmpty { null }).joinToString(" · "))
            }
        }
    }
}

@Composable
private fun WaitingVoice(v: VoiceNote, s: AppSettings, busy: Boolean, player: Player) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    val model = NoteWork.speechModel(c, s)
    Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
        Title("Voice note, ${secondsText(v.durationMs)}")
        Text(when {
            busy -> "Turning it into text…"
            model == null -> "To turn it into text, import a speech model in Settings, under Notes, voice and AI."
            v.step == AiStep.FAILED -> "I couldn't hear any words in this one."
            NoteWork.isLong(v, s) && !NoteWork.charging(c) -> "This is a long one. It becomes text while the phone is charging."
            else -> "It becomes text in a moment."
        })
        Quiet(dateAndClock(v.createdAt))
        PlayerBar(v.id, player)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (model != null && !busy) TextButton(onClick = { scope.launch { c.app.repo.dao.save(v.copy(step = AiStep.WAITING)); NoteWork.now(c, v.id) } }) { Text(if (v.step == AiStep.FAILED) "Try again" else "Do it now") }
            if (!busy) TextButton(onClick = { asking = true }) { Text("Delete") }
        }
    }
    if (asking) Confirm("Delete this voice note?", "The recording will be gone. This can't be undone.", "Delete", { asking = false; player.close(); scope.launch { Voice.delete(c, v) } }, { asking = false })
}

@Composable
private fun NoteEditor(n: Note, s: AppSettings, isNew: Boolean, busy: Boolean, player: Player, camera: Boolean = false, close: () -> Unit) {
    val c = LocalContext.current
    val dao = c.app.repo.dao
    val scope = rememberCoroutineScope()
    // A finished neat version replaces the text on the screen, unless the user is editing it.
    var base by rememberSaveable(n.id) { mutableStateOf(n.text) }
    var text by rememberSaveable(n.id) { mutableStateOf(n.text) }
    var tags by rememberSaveable(n.id) { mutableStateOf(n.tags) }
    var rough by rememberSaveable(n.id) { mutableStateOf(n.original.orEmpty()) }
    LaunchedEffect(n.text, n.original) {
        if (text == base) text = n.text
        base = n.text; rough = n.original.orEmpty()
    }
    var showRough by rememberSaveable(n.id) { mutableStateOf(false) }
    var asking by remember { mutableStateOf<String?>(null) }
    var filesChanged by remember { mutableIntStateOf(0) }
    val open by remember { dao.openSuggestions() }.collectAsStateWithLifecycle(emptyList())
    val found = open.filter { it.noteId == n.id }
    var looked by rememberSaveable(n.id) { mutableStateOf(false) }
    val sound = remember(n.voiceId, filesChanged) { n.voiceId != null && VoiceFiles.file(c, n.voiceId).exists() }
    var photos by rememberSaveable(n.id) { mutableStateOf(n.photos) }
    // Photo files made on this page. The ones that don't end up in the saved note are deleted again.
    var made by rememberSaveable(n.id) { mutableStateOf("") }
    val shown = n.copy(photos = photos).photoList()
    var cropping by rememberSaveable(n.id) { mutableStateOf<String?>(null) }
    var viewing by rememberSaveable(n.id) { mutableStateOf<String?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        AppLock.tripOver()
        if (ok) cropping = NEW_PHOTO else PhotoFiles.fresh(c).delete()
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        AppLock.tripOver()
        if (uri != null) scope.launch {
            if (withContext(Dispatchers.IO) { runCatching { PhotoFiles.copyFrom(c, uri) }.isSuccess }) cropping = NEW_PHOTO else trouble = "This photo can't be opened."
        }
    }
    fun photograph() {
        trouble = null; AppLock.expectShortTrip()
        try { take.launch(PhotoFiles.freshUri(c)) } catch (e: ActivityNotFoundException) { AppLock.tripOver(); trouble = "I couldn't find a camera app on this phone." }
    }
    var started by rememberSaveable(n.id) { mutableStateOf(false) }
    LaunchedEffect(n.id) { if (camera && !started) { started = true; photograph() } }

    val changed = text != n.text || tags != n.tags || photos != n.photos
    /** Deletes the files of photos that no saved note uses. Goes on when this page is already closed. */
    fun sweep(files: List<String>) = c.app.scope.launch(Dispatchers.IO) {
        val kept = dao.note(n.id)?.photoList().orEmpty()
        files.filter { it !in kept }.forEach { PhotoFiles.delete(c, it) }
    }
    val quit = { sweep(made.split(' ').filter { it.isNotEmpty() }); close() }
    val leave = { if (changed) asking = "leave" else quit() }
    BackHandler(onBack = leave)

    fun save(then: () -> Unit = {}) = scope.launch {
        val old = if (isNew) n else dao.note(n.id) ?: return@launch close()
        // Editing the text by hand cancels a neat version that is still being made.
        dao.save(old.copy(text = text.trim(), photos = photos, tags = Tags.collect(text, tags), updatedAt = System.currentTimeMillis(), step = if (text.trim() == old.text) old.step else AiStep.NONE, remark = if (text.trim() == old.text) old.remark else null,
            look = if (isNew && text.isNotBlank() && s.suggestOn && NoteWork.canWrite(c)) AiStep.WAITING else old.look))
        sweep(old.photoList() + made.split(' ').filter { it.isNotEmpty() })
        if (isNew) NoteWork.kick(c)
        then()
    }
    /** [from] is the rough text. It is kept as the original once the neat version is there. */
    fun neat(from: String) = scope.launch {
        val old = if (isNew) n else dao.note(n.id) ?: return@launch close()
        dao.save(old.copy(photos = photos, text = if (old.original == null) from else old.text, original = if (old.original == null) null else from, tags = Tags.collect(from, tags),
            updatedAt = System.currentTimeMillis(), step = AiStep.WAITING, remark = null, look = if (isNew && s.suggestOn) AiStep.WAITING else old.look))
        sweep(old.photoList() + made.split(' ').filter { it.isNotEmpty() })
        base = if (old.original == null) from else old.text; text = base
        NoteWork.now(c, n.id)
        if (isNew) close()
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            TextButton(onClick = leave) { Text("Back") }
            if (!isNew) TextButton(onClick = { asking = "delete" }) { Text("Delete") }
        }
        if (busy) Panel(color = MaterialTheme.colorScheme.secondaryContainer) { Text((if (n.step == AiStep.WAITING) "Making it neat…" else "Looking for things to do…") + " This can take a minute. You can leave this page.") }
        else if (n.step == AiStep.WAITING && NoteWork.canWrite(c)) Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
            Text(if (NoteWork.isLong(n, s) && !NoteWork.charging(c)) "This is a long note. It becomes neat while the phone is charging." else "Waiting to be made neat.")
            TextButton(onClick = { NoteWork.now(c, n.id) }) { Text("Do it now") }
        }
        n.remark?.let { r -> Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
            Title("Please check"); r.lines().forEach { Text(it) }
            TextButton(onClick = { scope.launch { dao.note(n.id)?.let { dao.save(it.copy(remark = null, step = if (it.step == AiStep.FAILED) AiStep.NONE else it.step)) } } }) { Text("It's fine") }
        } }
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 180.dp), label = { Text(if (n.original != null) "Neat version" else "Note") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
        OutlinedTextField(tags, { tags = it }, Modifier.fillMaxWidth(), label = { Text("Tags, separated by spaces") }, singleLine = true)
        if (shown.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            shown.forEach { id -> PhotoThumb(id, 104.dp) { viewing = id } }
        }
        if (s.photosOn) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { photograph() }) { Text("Take a photo") }
            FilledTonalButton(onClick = { trouble = null; AppLock.expectShortTrip(); pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Pick from gallery") }
        }
        trouble?.let { Text(it) }
        Button(enabled = (text.isNotBlank() || shown.isNotEmpty()) && (changed || isNew), modifier = Modifier.fillMaxWidth(), onClick = { save(close) }) { Text("Save") }
        if (n.original == null && NoteWork.canWrite(c) && !busy && n.step != AiStep.WAITING)
            FilledTonalButton(enabled = text.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = { neat(text.trim()) }) { Text("Make it neat") }
        found.forEach { SuggestionCard(it, s) }
        if (!isNew && n.text.isNotBlank() && NoteWork.canWrite(c) && !busy && n.look != AiStep.WAITING && found.isEmpty()) TextButton(enabled = !changed, modifier = Modifier.fillMaxWidth(), onClick = {
            scope.launch { dao.note(n.id)?.let { dao.save(it.copy(look = AiStep.WAITING)); NoteWork.now(c, n.id) }; looked = true }
        }) { Text("Look for things to add") }
        if (looked && !busy && n.look == AiStep.NONE && found.isEmpty()) Quiet("Nothing new found in this note.")
        if (n.look == AiStep.FAILED) Quiet("The AI couldn't look through this note. You can try again.")
        if (sound && n.voiceId != null) Panel {
            Title("Recording")
            PlayerBar(n.voiceId, player)
            TextButton(onClick = { asking = "sound" }) { Text("Delete audio") }
        }
        if (n.original != null) Panel {
            Title(if (n.voiceId != null) "What you originally said" else "What you originally wrote")
            if (!showRough) { Text(n.original, maxLines = 4, overflow = TextOverflow.Ellipsis); TextButton(onClick = { showRough = true }) { Text("Show all, or correct it") } }
            else {
                OutlinedTextField(rough, { rough = it }, Modifier.fillMaxWidth())
                if (NoteWork.canWrite(c) && !busy) FilledTonalButton(enabled = rough.isNotBlank(), onClick = { asking = "again" }) { Text("Make neat again from this") }
                TextButton(onClick = { asking = "back" }) { Text("Use my original instead") }
            }
        }
    }
    viewing?.let { id -> PhotoView(id, s.photosOn, onEdit = { viewing = null; cropping = id }, onRemove = { viewing = null; photos = (shown - id).joinToString(" ") }, onBack = { viewing = null }) }
    cropping?.let { which ->
        val done = { cropping = null; if (which == NEW_PHOTO) PhotoFiles.fresh(c).delete() }
        PhotoCrop(which.takeIf { it != NEW_PHOTO }, onDone = { id ->
            made = "$made $id".trim()
            photos = (if (which == NEW_PHOTO) shown + id else shown.map { if (it == which) id else it }).joinToString(" ")
            done()
        }, onCancel = { done() })
    }
    val no = { asking = null }
    when (asking) {
        "delete" -> Confirm("Delete this note?", (if (sound && shown.isNotEmpty()) "Its recording and photos are deleted too. " else if (sound) "Its recording is deleted too. " else if (shown.isNotEmpty()) "Its photos are deleted too. " else "") + "This can't be undone.", "Delete", {
            player.close()
            scope.launch { dao.deleteOpenSuggestions(n.id); n.voiceId?.let { id -> dao.voiceNote(id)?.let { Voice.delete(c, it) } }; dao.delete(n); sweep(n.photoList() + made.split(' ').filter { it.isNotEmpty() }); close() }
        }, no)
        "leave" -> Confirm("Leave without saving?", if (isNew) "This note hasn't been saved." else "Your changes to this note will be lost.", "Leave", { quit() }, no)
        "sound" -> Confirm("Delete the recording?", "The note and your original words stay.", "Delete audio", { asking = null; player.close(); n.voiceId?.let { VoiceFiles.delete(c, it) }; filesChanged++ }, no)
        "again" -> Confirm("Make it neat again?", "The neat version above will be replaced, including your changes to it.", "Replace", { asking = null; neat(rough.trim()) }, no)
        "back" -> Confirm("Go back to your original?", "The neat version will be removed.", "Go back", { asking = null; scope.launch {
            dao.note(n.id)?.let { o -> dao.save(o.copy(text = o.original ?: o.text, original = null, step = AiStep.NONE, remark = null, updatedAt = System.currentTimeMillis())); base = o.original ?: o.text; text = base }
        } }, no)
    }
}
