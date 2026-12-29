package com.lifestyletracker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.logic.NapStats
import com.lifestyletracker.nap.NapPicker

@Composable
fun NapScreen(s: AppSettings, gear: () -> Unit, done: () -> Unit) {
    val naps by LocalContext.current.app.repo.dao.let { dao -> remember { dao.naps() } }.collectAsStateWithLifecycle(emptyList())
    var energy by rememberSaveable { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(16.dp)) {
        PageTitle("Want to take a nap?", gear)
        Panel {
            Title("Energy right now?")
            Scale(energy, "Empty", "Full") { energy = it }
            Quiet("Optional, but it lets us compare your naps later.")
        }
        Panel { NapPicker(s, energy, showTrackNames = true, onStarted = done) }
        Panel {
            Title("Which naps work?")
            val stats = NapStats.byLength(naps)
            if (stats.isEmpty()) Quiet("Rate your energy before and after a nap, and the comparison appears here.")
            stats.forEach { Text("${minutesText(it.minutes)}: energy changed by %+.1f on average (${it.count} ${if (it.count == 1) "nap" else "naps"})".format(it.averageChange)) }
        }
    }
}
