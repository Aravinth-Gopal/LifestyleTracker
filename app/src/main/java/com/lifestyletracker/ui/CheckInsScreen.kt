package com.lifestyletracker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifestyletracker.app
import com.lifestyletracker.data.CheckIn
import kotlinx.coroutines.launch

fun checkInDetail(c: CheckIn) = "Energy ${c.energy}, mood ${c.mood}, ${if (c.planned) "planned" else "not planned"}"

/** Every check-in, newest first. Any of them can be corrected, however old. */
@Composable
fun CheckInsScreen() {
    val dao = LocalContext.current.app.repo.dao
    val list by remember { dao.checkInsBetween(0, Long.MAX_VALUE) }.collectAsStateWithLifecycle(emptyList())
    var editing by remember { mutableStateOf<CheckIn?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("All check-ins", style = MaterialTheme.typography.headlineMedium) }
        item { Quiet(if (list.isEmpty()) "No check-ins yet." else "Tap one to change it.") }
        items(list, key = { it.id }) { c -> Entry(c.at, c.activity, "${dateAndClock(c.at)} · ${checkInDetail(c)}") { editing = c } }
    }
    editing?.let { CheckInEditor(it) { editing = null } }
}

@Composable
fun CheckInEditor(ci: CheckIn, close: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var at by remember { mutableLongStateOf(ci.at) }
    var activity by remember { mutableStateOf(ci.activity) }
    var energy by remember { mutableIntStateOf(ci.energy) }
    var mood by remember { mutableIntStateOf(ci.mood) }
    var planned by remember { mutableStateOf(ci.planned) }
    var answer by remember { mutableStateOf(ci.followUpAnswer.orEmpty()) }
    var deleting by remember { mutableStateOf(false) }
    val sentences = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
    AlertDialog(
        onDismissRequest = close, title = { Text("Edit check-in") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = { pickDateTime(c, at) { at = it } }) { Text("Time: ${dateAndClock(at)}") }
                OutlinedTextField(activity, { activity = it.take(80) }, Modifier.fillMaxWidth(), label = { Text("What were you doing?") }, singleLine = true, keyboardOptions = sentences)
                Quiet("Energy"); Scale(energy, "Empty", "Full") { energy = it }
                Quiet("Mood"); Scale(mood, "Low", "Great") { mood = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(planned, { planned = true }, { Text("Planned") })
                    FilterChip(!planned, { planned = false }, { Text("Not planned") })
                }
                ci.followUpQuestion?.let { q ->
                    Quiet(q)
                    OutlinedTextField(answer, { answer = it }, Modifier.fillMaxWidth(), label = { Text("Your answer") }, keyboardOptions = sentences)
                }
            }
        },
        confirmButton = { TextButton(enabled = activity.isNotBlank(), onClick = {
            scope.launch {
                c.app.repo.dao.save(ci.copy(at = at, activity = activity.trim(), energy = energy, mood = mood, planned = planned,
                    followUpAnswer = answer.trim().ifEmpty { null }))
                close()
            }
        }) { Text("Save") } },
        dismissButton = { Row {
            TextButton(onClick = { deleting = true }) { Text("Delete") }
            TextButton(onClick = close) { Text("Cancel") }
        } },
    )
    if (deleting) Confirm("Delete this check-in?", "This can't be undone.", "Delete", { scope.launch { c.app.repo.dao.delete(ci); close() } }, { deleting = false })
}
