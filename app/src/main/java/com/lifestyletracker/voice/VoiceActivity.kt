package com.lifestyletracker.voice

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifestyletracker.ui.AppTheme
import com.lifestyletracker.ui.Confirm
import com.lifestyletracker.ui.Question
import com.lifestyletracker.ui.Quiet
import com.lifestyletracker.ui.rememberSettings
import kotlinx.coroutines.delay

/** Records a voice note. It opens without the app lock because it can only add, never show or play. */
class VoiceActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        setRecentsScreenshotEnabled(false)
        setContent {
            val s = rememberSettings()
            AppTheme(s) {
                if (s == null) return@AppTheme
                val state by VoiceService.state.collectAsStateWithLifecycle()
                var asked by rememberSaveable { mutableStateOf(false) }
                var refused by rememberSaveable { mutableStateOf(false) }
                var dropping by remember { mutableStateOf(false) }
                val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
                    if (ok) VoiceService.start(this, s.voiceMaxMin) else refused = true
                }
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                    val now = state
                    when {
                        !s.voiceOn -> { Question("Voice notes are turned off"); Quiet("You can turn them on again in Settings."); Close() }
                        now is VoiceService.State.Recording -> {
                            var shown by remember { mutableLongStateOf(0L) }
                            var loud by remember { mutableFloatStateOf(0f) }
                            LaunchedEffect(now) { while (true) { shown = SystemClock.elapsedRealtime() - now.since; loud = VoiceService.loudness(); delay(100) } }
                            Question("I'm listening")
                            Text("%d:%02d".format(shown / 60_000, shown / 1000 % 60), style = MaterialTheme.typography.displayMedium)
                            LinearProgressIndicator({ loud }, Modifier.fillMaxWidth())
                            Quiet("You can switch the screen off. It stops by itself after ${s.voiceMaxMin} min.")
                            Button(onClick = { VoiceService.send(this@VoiceActivity, VoiceService.SAVE) }, Modifier.fillMaxWidth().heightIn(min = 64.dp)) { Text("Stop and save") }
                            TextButton(onClick = { dropping = true }, Modifier.fillMaxWidth()) { Text("Throw away") }
                            if (dropping) Confirm("Throw this recording away?", "It can't be brought back.", "Throw away",
                                { dropping = false; VoiceService.send(this@VoiceActivity, VoiceService.DISCARD); finish() }, { dropping = false })
                        }
                        now is VoiceService.State.Saving -> Question("Saving…")
                        now is VoiceService.State.Saved -> LaunchedEffect(now) {
                            Toast.makeText(this@VoiceActivity, "Voice note saved.", Toast.LENGTH_SHORT).show()
                            VoiceService.state.value = VoiceService.State.Idle
                            finish()
                        }
                        now is VoiceService.State.Failed -> {
                            Question("That didn't work"); Text(now.why)
                            Button(onClick = { VoiceService.state.value = VoiceService.State.Idle; VoiceService.start(this@VoiceActivity, s.voiceMaxMin) }, Modifier.fillMaxWidth()) { Text("Try again") }
                            TextButton(onClick = { VoiceService.state.value = VoiceService.State.Idle; finish() }, Modifier.fillMaxWidth()) { Text("Close") }
                        }
                        refused -> {
                            Question("The microphone is off for this app")
                            Quiet("Without it I can't record voice notes. Everything else still works.")
                            Button(onClick = {
                                refused = false
                                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                            }, Modifier.fillMaxWidth()) { Text("Open the app's settings") }
                            Close()
                        }
                        else -> {
                            Question("Voice note")
                            Quiet("Recordings are encrypted and stay on this phone. The microphone is only on while you record.")
                            Button(onClick = { if (VoiceService.allowed(this@VoiceActivity)) VoiceService.start(this@VoiceActivity, s.voiceMaxMin) else ask.launch(Manifest.permission.RECORD_AUDIO) },
                                Modifier.fillMaxWidth().heightIn(min = 64.dp)) { Text("Record") }
                            Close()
                            // The tap on the widget or button was already the wish to record.
                            LaunchedEffect(Unit) { if (!asked) { asked = true; if (VoiceService.allowed(this@VoiceActivity)) VoiceService.start(this@VoiceActivity, s.voiceMaxMin) } }
                        }
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Close() = TextButton(onClick = { finish() }, Modifier.fillMaxWidth()) { Text("Close") }
}
