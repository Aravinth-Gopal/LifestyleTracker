package com.lifestyletracker.ui

import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.lifestyletracker.nap.NapController
import com.lifestyletracker.prompts.Notifications

private fun name(c: Context, uri: Uri?): String = if (uri == null) "Silent" else runCatching { RingtoneManager.getRingtone(c, uri)?.getTitle(c) }.getOrNull() ?: "Chosen sound"

/** Android keeps the sound of each kind of notification itself, so its own page is the reliable place to change it. */
@Composable
fun SoundSettings() {
    val c = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        AppLock.tripOver()
        r.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)?.let { NapController.setSound(c, it); tick++ }
    }
    @Composable fun Line(title: String, value: String, tap: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = tap).heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f)); Text(value, color = MaterialTheme.colorScheme.primary)
    }
    val seen = tick // Read here, so that coming back shows the new names.
    Quiet("Tap one, then tap Sound on the page that opens.")
    Notifications.SOUNDS.forEach { (id, title) ->
        val sound = remember(seen) { Notifications.manager(c).getNotificationChannel(id)?.let { ch -> if (ch.importance < android.app.NotificationManager.IMPORTANCE_DEFAULT) "Silent" else name(c, ch.sound) } ?: "" }
        Line(title, sound) { open(c, Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, id)) }
    }
    val alarm = remember(seen) { NapController.sound(c) }
    Line("Nap alarm", if (alarm == null) "Phone's alarm sound" else name(c, alarm)) {
        AppLock.expectShortTrip()
        runCatching { pick.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM).putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Nap alarm")
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true).putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, alarm ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))) }
    }
    if (alarm != null) TextButton(onClick = { NapController.setSound(c, null); tick++ }) { Text("Use the phone's alarm sound again") }
}
