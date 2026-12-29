package com.lifestyletracker.nap

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.MusicTrack
import com.lifestyletracker.ui.AppLock
import com.lifestyletracker.ui.Panel
import com.lifestyletracker.ui.Quiet
import com.lifestyletracker.ui.Title
import kotlinx.coroutines.launch

/** Choose a length and a sound, then start. Used by the check-in and by the Nap screen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NapPicker(s: AppSettings, energyBefore: Int?, showTrackNames: Boolean, onStarted: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var minutes by rememberSaveable { mutableStateOf(s.napOptions.getOrElse(1) { 20 }.toString()) }
    var custom by rememberSaveable { mutableStateOf(false) }
    var track by rememberSaveable { mutableStateOf(s.lastTrackUri?.takeIf { uri -> s.tracks.any { it.uri == uri } }) }
    var warnings by remember { mutableStateOf(NapController.warnings(c)) }
    var starting by remember { mutableStateOf(false) }
    val length = minutes.toIntOrNull()?.takeIf { it in 1..180 }

    fun begin() {
        if (starting || length == null) return
        starting = true
        scope.launch { NapController.start(c, length, track, energyBefore); starting = false; onStarted() }
    }

    val addMusic = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            val new = uris.map { uri ->
                runCatching { c.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                MusicTrack(uri.toString(), fileName(c, uri))
            }
            c.app.repo.updateSettings { old -> old.copy(tracks = (old.tracks + new).distinctBy { it.uri }) }
            track = new.first().uri
        }
    }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        warnings = NapController.warnings(c)
        begin()
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Title("How long?")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            s.napOptions.forEach { m ->
                FilterChip(!custom && minutes == "$m", { custom = false; minutes = "$m" }, { Text("$m min") }, Modifier.heightIn(min = 48.dp))
            }
            FilterChip(custom, { custom = true; minutes = "" }, { Text("Custom") }, Modifier.heightIn(min = 48.dp))
        }
        if (custom) OutlinedTextField(minutes, { minutes = it.filter(Char::isDigit).take(3) }, Modifier.fillMaxWidth(),
            label = { Text("Minutes, 1 to 180") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        Title("With what?")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(track == null, { track = null }, { Text("Silence") }, Modifier.heightIn(min = 48.dp))
            s.tracks.forEachIndexed { i, t ->
                FilterChip(track == t.uri, { track = t.uri }, { Text(if (showTrackNames) t.name else "Music ${i + 1}") }, Modifier.heightIn(min = 48.dp))
            }
        }
        TextButton(onClick = { AppLock.expectShortTrip(); addMusic.launch(arrayOf("audio/*")) }) { Text("Choose music from this phone") }
        if (warnings.isNotEmpty()) Panel(color = androidx.compose.material3.MaterialTheme.colorScheme.secondaryContainer) {
            warnings.forEach { Text(it) }
            if (warnings.any { it.startsWith("Your alarm volume") }) TextButton(onClick = {
                NapController.raiseAlarmVolume(c); warnings = NapController.warnings(c)
            }) { Text("Turn the alarm up") }
        }
        if (s.napQuiet && !s.napQuietAsked && !NapController.canBeQuiet(c)) Panel(color = androidx.compose.material3.MaterialTheme.colorScheme.secondaryContainer) {
            Title("Silence calls and messages while you nap?")
            Text("I can switch on Do Not Disturb and switch it off when you wake up. Your nap alarm still rings. Android wants you to allow this once.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { AppLock.expectShortTrip(); scope.launch { c.app.repo.updateSettings { it.copy(napQuietAsked = true) } }; openQuietAccess(c) }) { Text("Allow it") }
                TextButton(onClick = { scope.launch { c.app.repo.updateSettings { it.copy(napQuietAsked = true) } } }) { Text("No thanks") }
            }
        }
        Button(enabled = length != null, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp), onClick = {
            if (c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                begin()
            } else askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }) { Text(if (length != null) "Start a $length-minute nap" else "Start nap") }
        if (!com.lifestyletracker.prompts.Notifications.allowed(c)) Quiet("I'll ask to send notifications, so the alarm can show a Stop button on your lock screen.")
    }
}

/** Android's page where the user lets this app use Do Not Disturb. */
fun openQuietAccess(c: Context) {
    runCatching { c.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private fun fileName(c: Context, uri: Uri): String = runCatching {
    c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0).substringBeforeLast('.') else null
    }
}.getOrNull() ?: "Music"
