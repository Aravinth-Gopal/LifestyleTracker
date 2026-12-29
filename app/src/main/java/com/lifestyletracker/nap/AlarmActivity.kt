package com.lifestyletracker.nap

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lifestyletracker.app
import com.lifestyletracker.ui.AppTheme
import com.lifestyletracker.ui.Question
import com.lifestyletracker.ui.Quiet
import com.lifestyletracker.ui.Scale
import com.lifestyletracker.ui.rememberSettings
import kotlinx.coroutines.launch

/** The wake-up screen. It may show over the lock screen, so it contains no private details. */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        enableEdgeToEdge()
        val napId = intent.getStringExtra(NAP_ID).orEmpty()
        setContent {
            val s = rememberSettings()
            val scope = rememberCoroutineScope()
            var awake by rememberSaveable { mutableStateOf(intent.getBooleanExtra(AWAKE, false)) }
            AppTheme(s) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), Arrangement.spacedBy(20.dp, Alignment.CenterVertically)) {
                    if (!awake) {
                        BackHandler { }
                        Question("Rise and, if you must, shine.")
                        Button(onClick = { scope.launch { NapController.end(this@AlarmActivity); awake = true } },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp)) {
                            Text("I'm awake", style = MaterialTheme.typography.headlineSmall)
                        }
                        FilledTonalButton(onClick = { scope.launch { NapController.snooze(this@AlarmActivity); finish() } },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)) { Text("${s?.snoozeMin ?: 5} more minutes") }
                    } else {
                        Question("How's your energy now?")
                        Quiet("This is how we find out which naps actually work for you.")
                        val finishWith: (Int?) -> Unit = { value ->
                            scope.launch {
                                app.repo.dao.nap(napId)?.let { app.repo.dao.save(it.copy(energyAfter = value, reviewed = true)) }
                                finish()
                            }
                        }
                        Scale(null, "Empty", "Full") { finishWith(it) }
                        TextButton(onClick = { finishWith(null) }) { Text("Skip") }
                    }
                }
            }
        }
    }

    companion object {
        private const val NAP_ID = "nap"
        private const val AWAKE = "awake"
        fun intent(c: Context, napId: String, awake: Boolean = false): Intent = Intent(c, AlarmActivity::class.java)
            .putExtra(NAP_ID, napId).putExtra(AWAKE, awake).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
