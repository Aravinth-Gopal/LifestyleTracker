package com.lifestyletracker.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.lifestyletracker.R
import com.lifestyletracker.app
import com.lifestyletracker.prompts.Notifications
import com.lifestyletracker.prompts.Scheduler
import kotlinx.coroutines.launch

@SuppressLint("BatteryLife") // This app isn't on the Play Store, and its reminders are its main job.
@Composable
fun BatteryScreen(done: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val name = androidx.compose.ui.res.stringResource(R.string.app_name)
    fun unrestricted() = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
    var free by remember { mutableStateOf(unrestricted()) }
    var fullScreen by remember { mutableStateOf(Notifications.manager(c).canUseFullScreenIntent()) }
    var testSet by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        free = unrestricted(); fullScreen = Notifications.manager(c).canUseFullScreenIntent()
        onPauseOrDispose { }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        Text("Battery setup", style = MaterialTheme.typography.headlineMedium)
        Quiet("${if (onSamsung) "Samsung saves" else "Many phones save"} battery by putting apps to sleep. A sleeping assistant isn't much of an assistant, so let's make an exception.")

        Panel {
            Title("1. Let the app work in the background")
            if (free) Text("✓ This is already allowed.")
            else {
                Text("Tap the button, then tap Allow.")
                Button(onClick = {
                    open(c, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}")))
                }) { Text("Allow background work") }
            }
        }
        Panel {
            Title(if (onSamsung) "2. Samsung's sleeping apps" else "2. Your phone's own battery saver")
            if (!free) Text("Do step 1 first.")
            else if (!onSamsung) {
                Text("Some brands have an extra list of apps that may run in the background, often called \"Auto-start\" or \"Protected apps\". If yours has one, add $name there.")
                FilledTonalButton(onClick = { open(c, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))) }) { Text("Open this app's settings page") }
                Quiet("dontkillmyapp.com explains this for each brand. Then use the test below.")
            } else {
                Text("Step 1 should cover this too. Samsung usually hides apps with that exemption from its \"Never sleeping apps\" list, so there's nothing to add if you can't find $name there.")
                Quiet("Samsung doesn't explain this officially, so use the test below to be sure.")
                FilledTonalButton(onClick = {
                    open(c, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")))
                }) { Text("Open this app's settings page") }
                TextButton(onClick = {
                    val list = Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY")
                        .setPackage("com.samsung.android.lool").putExtra("activity_type", 2)
                    open(c, list) { open(c, Intent(Settings.ACTION_SETTINGS)) }
                }) { Text("Look at Samsung's list") }
            }
        }
        if (!fullScreen) Panel {
            Title("3. Allow full-screen alarms")
            Text("This lets the nap alarm fill the screen, so it's easy to stop while half asleep.")
            Button(onClick = {
                open(c, Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${c.packageName}")))
            }) { Text("Open the setting") }
        }
        Panel {
            Title("Try it")
            Text("I'll send a test notification in one minute. Lock the phone and see if it arrives.")
            FilledTonalButton(onClick = { Scheduler.test(c); testSet = true }) { Text("Send a test in 1 minute") }
            if (testSet) Quiet(if (Notifications.allowed(c)) "On its way. Lock the phone now." else "Notifications are off, so the test can't appear. Allow them on the Home page first.")
        }
        Quiet("One warning: \"Force stop\" in the phone's settings cancels every alarm and check-in until you open the app again.")
        Button(onClick = { scope.launch { c.app.repo.updateSettings { it.copy(batteryGuideDone = true) }; done() } }, modifier = Modifier.fillMaxWidth()) { Text("I've done this") }
    }
}

fun open(c: Context, i: Intent, otherwise: () -> Unit = { Toast.makeText(c, "This phone doesn't have that page.", Toast.LENGTH_LONG).show() }) {
    AppLock.expectShortTrip()
    try { c.startActivity(i) } catch (e: Exception) { otherwise() }
}
