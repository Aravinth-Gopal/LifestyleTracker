package com.lifestyletracker.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lifestyletracker.logic.Frame
import com.lifestyletracker.photo.PhotoFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

/** A small picture of a photo in a note. Says so when the photo isn't on this phone. */
@Composable
fun PhotoThumb(id: String, side: Dp, onClick: (() -> Unit)? = null) {
    val c = LocalContext.current
    val found by produceState<Pair<Boolean, Bitmap?>>(false to null, id) { value = withContext(Dispatchers.IO) { true to PhotoFiles.load(c, id, 500) } }
    Surface(Modifier.size(side).clip(RoundedCornerShape(12.dp)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        val b = found.second
        if (b != null) Image(remember(b) { b.asImageBitmap() }, "Photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (found.first) Box(Modifier.padding(6.dp), Alignment.Center) { Text("Photo not on this phone", style = MaterialTheme.typography.labelSmall) }
    }
}

@Composable
private fun FullScreen(onBack: () -> Unit, content: @Composable () -> Unit) =
    Dialog(onBack, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) { Box(Modifier.safeDrawingPadding()) { content() } }
    }

/** One photo on the whole screen. Two fingers make it larger, and so does a double tap. */
@Composable
fun PhotoView(id: String, canEdit: Boolean, onEdit: () -> Unit, onRemove: () -> Unit, onBack: () -> Unit) {
    val c = LocalContext.current
    val found by produceState<Pair<Boolean, Bitmap?>>(false to null, id) { value = withContext(Dispatchers.IO) { true to PhotoFiles.load(c, id) } }
    var zoom by remember(id) { mutableFloatStateOf(1f) }
    var moved by remember(id) { mutableStateOf(Offset.Zero) }
    var asking by remember { mutableStateOf(false) }
    FullScreen(onBack) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                TextButton(onClick = onBack) { Text("Back", color = Color.White) }
                Row {
                    if (canEdit && found.second != null) TextButton(onClick = onEdit) { Text("Crop and rotate", color = Color.White) }
                    TextButton(onClick = { asking = true }) { Text("Remove", color = Color.White) }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()
                .pointerInput(id) { detectTapGestures(onDoubleTap = { if (zoom > 1f) { zoom = 1f; moved = Offset.Zero } else zoom = 2.5f }) }
                .pointerInput(id) { detectTransformGestures { _, pan, by, _ ->
                    zoom = (zoom * by).coerceIn(1f, 8f)
                    val x = size.width * (zoom - 1) / 2; val y = size.height * (zoom - 1) / 2
                    moved = Offset((moved.x + pan.x).coerceIn(-x, x), (moved.y + pan.y).coerceIn(-y, y))
                } }, Alignment.Center) {
                val b = found.second
                if (b != null) Image(remember(b) { b.asImageBitmap() }, "Photo", Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = moved.x; translationY = moved.y })
                else if (found.first) Text("This photo isn't on this phone. Older backups had no photos in them.", Modifier.padding(24.dp))
                else CircularProgressIndicator()
            }
        }
        if (asking) Confirm("Remove this photo?", "It is deleted when you save the note.", "Remove", { asking = false; onRemove() }, { asking = false })
    }
}

/**
 * Crop and rotate. [id] is a photo that is already in the note, or null for the one that was just taken or picked.
 * [onDone] gets the name of the new photo file.
 */
@Composable
fun PhotoCrop(id: String?, onDone: (String) -> Unit, onCancel: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var frame by remember { mutableStateOf(Frame()) }
    var changed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    var problem by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(id) {
        photo = withContext(Dispatchers.IO) { runCatching { if (id == null) PhotoFiles.loadFresh(c) else PhotoFiles.load(c, id) }.getOrNull() }
        if (photo == null) problem = "This photo can't be opened."
        busy = false
    }
    fun turn(right: Boolean) {
        val b = photo ?: return
        busy = true
        scope.launch {
            photo = withContext(Dispatchers.Default) { PhotoFiles.turn(b, right) }
            frame = if (right) frame.turnedRight() else frame.turnedLeft()
            changed = true; busy = false
        }
    }
    val back = { if (problem == null && (id == null || changed)) leaving = true else onCancel() }
    FullScreen(back) {
        Column(Modifier.fillMaxSize().padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
            Text("Drag the corners to crop", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleMedium)
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                photo?.let { CropArea(it, frame) { f -> frame = f; changed = true } }
                problem?.let { Text(it, Modifier.padding(24.dp)) }
                if (busy) CircularProgressIndicator()
            }
            val ready = photo != null && !busy
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                FilledTonalButton(enabled = ready, onClick = { turn(false) }) { Text("Turn left") }
                FilledTonalButton(enabled = ready, onClick = { turn(true) }) { Text("Turn right") }
                TextButton(enabled = ready && !frame.whole, onClick = { frame = Frame() }) { Text("Whole photo", color = if (ready && !frame.whole) Color.White else Color.Gray) }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = back, modifier = Modifier.weight(1f)) { Text("Cancel", color = Color.White) }
                Button(enabled = ready, modifier = Modifier.weight(1f), onClick = {
                    val b = photo ?: return@Button
                    busy = true
                    scope.launch {
                        val saved = withContext(Dispatchers.IO) { runCatching { PhotoFiles.save(c, PhotoFiles.crop(b, frame)) } }
                        busy = false
                        saved.onSuccess(onDone).onFailure { problem = "The photo couldn't be saved. Is there enough space on the phone?" }
                    }
                }) { Text("Use photo") }
            }
        }
        if (leaving) Confirm(if (id == null) "Leave this photo out?" else "Leave without changing the photo?", if (id == null) "It won't be added to your note." else "The photo stays as it was.", "Leave", onCancel, { leaving = false })
    }
}

@Composable
private fun CropArea(photo: Bitmap, frame: Frame, onChange: (Frame) -> Unit) {
    val picture = remember(photo) { photo.asImageBitmap() }
    val now by androidx.compose.runtime.rememberUpdatedState(frame)
    val change by androidx.compose.runtime.rememberUpdatedState(onChange)
    // Room around the photo, so that the corners can be held without starting the phone's Back gesture.
    BoxWithConstraints(Modifier.fillMaxSize().systemGestureExclusion()) {
        val edge = with(androidx.compose.ui.platform.LocalDensity.current) { 28.dp.toPx() }
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val scale = min((w - 2 * edge) / photo.width, (h - 2 * edge) / photo.height).coerceAtLeast(0.001f)
        val size = Size(photo.width * scale, photo.height * scale)
        val at = Offset((w - size.width) / 2, (h - size.height) / 2)
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Photo to crop" }.pointerInput(photo, w, h) {
            var held: Frame.Grip? = null
            val reach = 32.dp.toPx(); val smallest = 56.dp.toPx()
            detectDragGestures(
                onDragStart = { p -> held = now.grab((p.x - at.x) / size.width, (p.y - at.y) / size.height, reach / size.width, reach / size.height) },
                onDragEnd = { held = null }, onDragCancel = { held = null },
            ) { touch, by ->
                touch.consume()
                held?.let { change(now.drag(it, by.x / size.width, by.y / size.height, min(1f, smallest / size.width), min(1f, smallest / size.height))) }
            }
        }) {
            drawImage(picture, dstOffset = IntOffset(at.x.roundToInt(), at.y.roundToInt()), dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
            val l = at.x + frame.left * size.width; val r = at.x + frame.right * size.width
            val t = at.y + frame.top * size.height; val b = at.y + frame.bottom * size.height
            val dark = Color.Black.copy(alpha = 0.6f)
            drawRect(dark, at, Size(size.width, t - at.y)); drawRect(dark, Offset(at.x, b), Size(size.width, at.y + size.height - b))
            drawRect(dark, Offset(at.x, t), Size(l - at.x, b - t)); drawRect(dark, Offset(r, t), Size(at.x + size.width - r, b - t))
            for (i in 1..2) {
                val x = l + (r - l) * i / 3; val y = t + (b - t) * i / 3
                drawLine(Color.White.copy(alpha = 0.4f), Offset(x, t), Offset(x, b), 1.dp.toPx()); drawLine(Color.White.copy(alpha = 0.4f), Offset(l, y), Offset(r, y), 1.dp.toPx())
            }
            drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(2.dp.toPx()))
            val arm = 22.dp.toPx(); val thick = 5.dp.toPx()
            listOf(Triple(l, t, 1 to 1), Triple(r, t, -1 to 1), Triple(l, b, 1 to -1), Triple(r, b, -1 to -1)).forEach { (x, y, way) ->
                drawLine(Color.White, Offset(x, y), Offset(x + arm * way.first, y), thick, StrokeCap.Round); drawLine(Color.White, Offset(x, y), Offset(x, y + arm * way.second), thick, StrokeCap.Round)
            }
        }
    }
}
