package com.lifestyletracker.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lifestyletracker.BuildConfig
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import kotlinx.coroutines.launch

/** Some advice only makes sense on a Samsung phone. */
val onSamsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

/** Shown once, on a phone where nothing was saved yet. */
@Composable
fun Welcome(s: AppSettings) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    fun set(change: (AppSettings) -> AppSettings) = scope.launch { c.app.repo.updateSettings(change) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(14.dp)) {
        Question("Hello. I'm your private assistant.")
        Text("I ask a few short questions a day, keep your goals, tasks, notes and naps, and show you where the day goes.")
        Panel {
            Title("Your data stays with you")
            Text("I have no internet access at all, so nothing you write can leave this phone unless you export it. That also means nobody can restore it for you. Make a backup now and then, under Settings, Your data.")
        }
        Panel {
            Title("What would you like?")
            Quiet("You can change all of this later in Settings.")
            SwitchRow("Check-ins", "Four short questions a day, never at night", s.checkInsOn) { v -> set { it.copy(checkInsOn = v) } }
            SwitchRow("Goals", "New Year's resolutions welcome", s.goalsOn) { v -> set { it.copy(goalsOn = v) } }
            SwitchRow("Tasks and reminders", null, s.tasksOn) { v -> set { it.copy(tasksOn = v) } }
            SwitchRow("Notes", "Typed, spoken or photographed", s.notesOn) { v -> set { it.copy(notesOn = v) } }
            SwitchRow("Food and drinks", null, s.foodOn) { v -> set { it.copy(foodOn = v) } }
            SwitchRow("Naps", null, s.napsOn) { v -> set { it.copy(napsOn = v) } }
        }
        Panel {
            Title("Good to know")
            Text("• This is a beta. Things may break or change.\n• Steps, sleep and heart rate are optional and come through Health Connect.\n• The AI is optional too. Everything else works without it.\n• This is not a medical app.")
        }
        Button(onClick = { set { it.copy(welcomeDone = true) } }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Let's start") }
    }
}

/** What a tester needs to report a problem. The user sees every word before it is sent. */
private fun report() = "What happened:\n\n\nWhat I expected:\n\n\nHow to make it happen again:\n\n\n---\nLifestyleTracker ${BuildConfig.VERSION_NAME}\nPhone: ${Build.MANUFACTURER} ${Build.MODEL}\nAndroid ${Build.VERSION.RELEASE}"

/** In Settings. The app itself can't send anything, so another app does it after the user's own tap. */
@Composable
fun AboutPanel() {
    val c = LocalContext.current
    Text("LifestyleTracker ${BuildConfig.VERSION_NAME}")
    if ("beta" in BuildConfig.VERSION_NAME) Quiet("This is a beta version. Thank you for testing it.")
    Button(onClick = { feedback(c) }) { Text("Send feedback") }
    Quiet("Opens ${if (BuildConfig.PROJECT_PAGE.isEmpty()) "an app of your choice" else "the project's page in your browser"} with your phone model and Android version filled in. Nothing you saved is added. ${if (BuildConfig.PROJECT_PAGE.isEmpty()) "" else "Reports there are public, so leave out anything private."}")
    if (BuildConfig.PROJECT_PAGE.isNotEmpty()) FilledTonalButton(onClick = { open(c, Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.PROJECT_PAGE))) }) { Text("User manual and new versions") }
}

private fun feedback(c: Context) {
    val share = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "LifestyleTracker feedback").putExtra(Intent.EXTRA_TEXT, report()), "Send feedback")
    if (BuildConfig.PROJECT_PAGE.isEmpty()) open(c, share)
    else open(c, Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.PROJECT_PAGE + "/issues/new").buildUpon().appendQueryParameter("body", report()).build())) { open(c, share) }
}
