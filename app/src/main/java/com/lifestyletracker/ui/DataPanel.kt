package com.lifestyletracker.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lifestyletracker.App
import com.lifestyletracker.app
import com.lifestyletracker.data.Backup
import com.lifestyletracker.data.BackupException
import com.lifestyletracker.data.FullBackup
import com.lifestyletracker.data.TaskStatus
import com.lifestyletracker.nap.NapController
import com.lifestyletracker.prompts.Notifications
import com.lifestyletracker.prompts.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId

/** Export, import and delete-all. */
object DataActions {
    private fun files(n: FullBackup.Count) = listOfNotNull(
        "${n.photos} photo${if (n.photos == 1) "" else "s"}".takeIf { n.photos > 0 }, "${n.sounds} recording${if (n.sounds == 1) "" else "s"}".takeIf { n.sounds > 0 })

    /** Returns what was written, in words. */
    suspend fun export(c: Context, to: Uri, csv: Boolean): String = withContext(Dispatchers.IO) {
        val backup = c.app.repo.snapshot()
        val out = c.contentResolver.openOutputStream(to, "wt") ?: throw IOException("The file can't be opened.")
        val n = out.use { if (csv) { backup.writeCsvZip(it, ZoneId.systemDefault()); FullBackup.Count() } else FullBackup.write(c, backup, it) }
        "Saved " + (listOf("${backup.total()} entries") + files(n)).joinToString() + "." + if (n.failed > 0) " ${n.failed} files couldn't be read and are not in the backup." else ""
    }

    suspend fun read(c: Context, from: Uri): Backup = withContext(Dispatchers.IO) { FullBackup.read(c, from) }

    /** The entries come first, because only files that belong to one are brought back. */
    suspend fun import(c: Context, b: Backup, from: Uri? = null): String = withContext(Dispatchers.IO) {
        c.app.repo.restore(b)
        Scheduler.rescheduleAll(c)
        val n = from?.let { FullBackup.restoreFiles(c, it) } ?: FullBackup.Count()
        "Import finished." + files(n).let { if (it.isEmpty()) "" else " Brought back ${it.joinToString(" and ")}." } + if (n.failed > 0) " ${n.failed} files couldn't be saved. Is there enough space?" else ""
    }

    suspend fun deleteAll(c: Context) {
        val repo = c.app.repo
        NapController.end(c)
        repo.dao.allTasks().filter { it.status == TaskStatus.STARTED }.forEach { Scheduler.cancelTask(c, it.id) }
        Scheduler.cancelDelayedCheckIn(c)
        repo.dao.allTasks().forEach { Scheduler.cancelReminder(c, it.id) }
        repo.dao.allGoals().forEach { Scheduler.cancelGoal(c, it.id) }
        Notifications.manager(c).cancelAll()
        c.contentResolver.persistedUriPermissions.forEach {
            runCatching { c.contentResolver.releasePersistableUriPermission(it.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        com.lifestyletracker.voice.VoiceService.send(c, com.lifestyletracker.voice.VoiceService.DISCARD)
        com.lifestyletracker.voice.Voice.stop()
        com.lifestyletracker.ai.NoteWork.cancel(c)
        com.lifestyletracker.voice.VoiceFiles.deleteAll(c)
        com.lifestyletracker.photo.PhotoTest.forget(c)
        com.lifestyletracker.photo.PhotoFiles.deleteAll(c)
        repo.deleteEverything()
        Scheduler.rescheduleAll(c)
    }
}

@Composable
fun DataPanel() {
    val c = LocalContext.current
    // Uses the app's own scope, so leaving the screen can't cut an export or import in half.
    val scope = (c.applicationContext as App).scope
    val ui = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var exportAs by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf<Pair<Backup, Uri>?>(null) }
    var deleting by remember { mutableStateOf(false) }

    fun work(block: suspend () -> String?) {
        busy = true; message = null
        scope.launch {
            val result = try { block() }
            catch (e: BackupException) { e.message }
            catch (e: Exception) { "That didn't work: ${e.message ?: e.javaClass.simpleName}" }
            ui.launch { message = result; busy = false }
        }
    }

    val saveAll = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) work { DataActions.export(c, uri, csv = false) }
    }
    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) work { DataActions.export(c, uri, csv = true) }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work { importing = DataActions.read(c, uri) to uri; null }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FilledTonalButton(enabled = !busy, onClick = { exportAs = "all" }) { Text("Export a full backup") }
        FilledTonalButton(enabled = !busy, onClick = { exportAs = "csv" }) { Text("Export for a spreadsheet (CSV)") }
        FilledTonalButton(enabled = !busy, onClick = { AppLock.expectShortTrip(); open.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/json", "application/octet-stream", "text/plain")) }) { Text("Import a backup") }
        TextButton(enabled = !busy, onClick = { deleting = true }) { Text("Delete everything", color = MaterialTheme.colorScheme.error) }
        if (busy) Quiet("Working on it…")
        message?.let { Text(it) }
    }

    exportAs?.let { kind ->
        Confirm("This file won't be locked", "Inside the app your data is encrypted. An exported file isn't, so anyone who gets it can read it. Keep it somewhere safe." +
            if (kind == "csv") "\n\nThis version is for spreadsheets, without photos and recordings. To move your data back into the app, you need the full backup." else "\n\nIt holds everything, with your photos and voice recordings, so it can be large.",
            "Export", {
                exportAs = null
                AppLock.expectShortTrip()
                val name = "lifestyletracker-${LocalDate.now()}"
                if (kind == "csv") saveCsv.launch("$name-spreadsheet.zip") else saveAll.launch("$name-full.zip")
            }, { exportAs = null })
    }
    importing?.let { (b, from) ->
        Confirm("Import this backup?", "It was made on ${dateAndClock(b.exportedAt)} and has ${b.total()} entries. Entries you already have stay as they are. Your settings will be replaced by the ones in the file.",
            "Import", { importing = null; work { DataActions.import(c, b, from) } }, { importing = null })
    }
    if (deleting) {
        var typed by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { deleting = false }, title = { Text("Delete everything?") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("This removes all your check-ins, tasks, naps, food, notes, photos, voice recordings and settings from this phone. It can't be undone. Files you exported earlier stay where they are.")
                OutlinedTextField(typed, { typed = it }, label = { Text("Type delete to confirm") }, singleLine = true)
            } },
            confirmButton = { TextButton(enabled = typed.trim().equals("delete", ignoreCase = true), onClick = {
                deleting = false; work { DataActions.deleteAll(c); "Everything has been deleted." }
            }) { Text("Delete everything", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}
