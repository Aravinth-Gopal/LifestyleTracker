package com.lifestyletracker.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifestyletracker.photo.PhotoTest

/** Lets the user try how well Gemma reads their own photos, before photo notes are built. */
@Composable
fun PhotoPanel(otherWork: Boolean) {
    val c = LocalContext.current
    val busy by PhotoTest.busy.collectAsStateWithLifecycle()
    val result by PhotoTest.result.collectAsStateWithLifecycle()
    var noCamera by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> AppLock.tripOver(); uri?.let { PhotoTest.read(c, it) } }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        AppLock.tripOver()
        if (ok) PhotoTest.read(c, PhotoTest.cameraUri(c)) else PhotoTest.cameraFile(c).delete()
    }
    // Keeps Android from slowing the model down.
    val view = LocalView.current
    DisposableEffect(busy) { if (busy) view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }

    Panel {
        Title("Photo test")
        Text("See how well Gemma reads your photos. It works on this phone, without internet.")
        val ready = !busy && !otherWork
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = ready, onClick = {
                AppLock.expectShortTrip()
                noCamera = try { take.launch(PhotoTest.cameraUri(c)); false } catch (e: android.content.ActivityNotFoundException) { AppLock.tripOver(); true }
            }) { Text("Take a photo") }
            FilledTonalButton(enabled = ready, onClick = { AppLock.expectShortTrip(); pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Pick from gallery") }
        }
        if (noCamera) Text("I couldn't find a camera app on this phone.")
        if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Quiet("Gemma is reading your photo. Please keep the app open. The first photo takes longest.")
            TextButton(onClick = { PhotoTest.stop() }) { Text("Stop") }
        }
        result?.let { r ->
            r.picture?.let { p -> Image(remember(p) { p.asImageBitmap() }, "Your photo", Modifier.fillMaxWidth().heightIn(max = 280.dp)) }
            if (r.problem != null) Text("Gemma couldn't read this photo: ${r.problem}")
            else {
                Quiet("Read in %.1f s with the ${if (r.graphics) "graphics chip" else "main chip"}".format(r.seconds))
                SelectionContainer { Text(r.text.orEmpty().ifBlank { "(no answer)" }) }
            }
            TextButton(onClick = { PhotoTest.forget(c) }) { Text("Clear") }
        }
        Quiet("This is only a test. The app doesn't keep the photo or the text. Check names, numbers and dates against the photo, because Gemma can misread them.")
    }
}
