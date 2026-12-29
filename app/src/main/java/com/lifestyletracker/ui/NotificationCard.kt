package com.lifestyletracker.ui

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.lifestyletracker.prompts.Notifications

/** True while notifications are allowed. Checked again each time the user comes back to the app. */
@Composable
fun rememberCanNotify(): Boolean {
    val c = LocalContext.current
    var allowed by remember { mutableStateOf(Notifications.allowed(c)) }
    LifecycleResumeEffect(Unit) { allowed = Notifications.allowed(c); onPauseOrDispose { } }
    return allowed
}

@Composable
fun NotificationCard(title: String, reason: String) {
    val c = LocalContext.current
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refused = !it }
    Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
        Title(title)
        Text(reason)
        if (refused) {
            Quiet("That's fine, the rest of the app still works. If you change your mind, use the settings page.")
            Button(onClick = {
                AppLock.expectShortTrip()
                c.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName))
            }) { Text("Open settings page") }
        } else Button(onClick = { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Allow notifications") }
    }
}
