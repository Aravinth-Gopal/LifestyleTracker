package com.lifestyletracker.ui

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.lifestyletracker.app
import kotlinx.coroutines.launch

/** A blank note. It opens without the app lock because it can only add, never show. */
class QuickNoteActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        setRecentsScreenshotEnabled(false)
        setContent {
            val s = rememberSettings()
            AppTheme(s) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), Arrangement.spacedBy(12.dp)) {
                    if (s?.notesOn == false) {
                        Question("Notes are turned off")
                        Quiet("You can turn them on again in Settings.")
                        TextButton(onClick = { finish() }) { Text("Close") }
                    } else {
                        val scope = rememberCoroutineScope()
                        val focus = remember { FocusRequester() }
                        var text by rememberSaveable { mutableStateOf("") }
                        var saving by remember { mutableStateOf(false) }
                        var leaving by remember { mutableStateOf(false) }
                        val leave = { if (text.isBlank()) finish() else leaving = true }
                        BackHandler(onBack = leave)
                        if (leaving) Confirm("Throw this note away?", "It hasn't been saved.", "Throw away", { finish() }, { leaving = false })
                        Question("Quick note")
                        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().weight(1f).focusRequester(focus),
                            label = { Text("Write it down. Use #tags if you like.") },
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                        Button(enabled = text.isNotBlank() && !saving, modifier = Modifier.fillMaxWidth(), onClick = {
                            saving = true
                            scope.launch {
                                app.repo.saveTyped(text.trim())
                                Toast.makeText(this@QuickNoteActivity, "Saved.", Toast.LENGTH_SHORT).show()
                                finish()
                            }
                        }) { Text("Save") }
                        TextButton(onClick = leave, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
                        LaunchedEffect(Unit) { focus.requestFocus() }
                    }
                }
            }
        }
    }
}
