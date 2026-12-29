package com.lifestyletracker.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.lifestyletracker.ui.Quiet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Plays one recording at a time, straight from memory. */
class Player(private val c: Context, private val scope: CoroutineScope) {
    /** The recording that is open, playing or paused. */
    var open by mutableStateOf<String?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var position by mutableIntStateOf(0)
        private set
    var length by mutableIntStateOf(0)
        private set
    private var player: MediaPlayer? = null
    private val audio = c.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        // A phone call or another player: pause, and leave it to the user to go on.
        .setOnAudioFocusChangeListener({ if (it < 0) pause() }, Handler(Looper.getMainLooper())).build()

    fun close() {
        player?.release(); player = null
        audio.abandonAudioFocusRequest(focus)
        open = null; playing = false; position = 0; length = 0
    }

    fun play(id: String) {
        if (open == id) { player?.let { if (audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { it.start(); playing = true } }; return }
        close(); open = id
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { runCatching { VoiceFiles.read(c, id) }.getOrNull() }
            if (open != id) return@launch
            if (bytes == null) return@launch close()
            player = MediaPlayer().apply {
                setAudioAttributes(focus.audioAttributes)
                setDataSource(VoiceFiles.InMemory(bytes))
                setOnPreparedListener { length = it.duration.coerceAtLeast(0); this@Player.play(id) }
                // Stays open at the end, so that it can be played again or moved back.
                setOnCompletionListener { this@Player.playing = false; position = length; audio.abandonAudioFocusRequest(focus) }
                setOnErrorListener { _, _, _ -> close(); true }
                prepareAsync()
            }
        }
    }

    fun pause() { player?.takeIf { playing }?.pause(); playing = false }

    fun seek(ms: Int) {
        val to = ms.coerceIn(0, length)
        player?.takeIf { length > 0 }?.let { it.seekTo(to.toLong(), MediaPlayer.SEEK_CLOSEST); position = to }
    }

    internal fun follow() { player?.takeIf { playing }?.let { position = it.currentPosition.coerceIn(0, length) } }
}

@Composable
fun rememberPlayer(): Player {
    val c = LocalContext.current; val scope = rememberCoroutineScope()
    val p = remember { Player(c, scope) }
    LaunchedEffect(p.playing) { while (p.playing) { p.follow(); delay(200) } }
    // Outside the app there is no button to stop the sound.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { p.pause() }
    DisposableEffect(Unit) { onDispose { p.close() } }
    return p
}

private fun clock(ms: Int) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)

/** Play, pause, a bar to move through the recording, and close. */
@Composable
fun PlayerBar(id: String, p: Player) {
    if (p.open != id) { FilledTonalButton(onClick = { p.play(id) }) { Text("Play") }; return }
    // While the user drags, the bar follows the finger and not the sound.
    var dragged by remember(id) { mutableFloatStateOf(-1f) }
    val at = if (dragged >= 0) dragged.toInt() else p.position
    Column(Modifier.fillMaxWidth()) {
        Slider(at.toFloat(), { dragged = it }, Modifier.fillMaxWidth().semantics { contentDescription = "Position in the recording"; stateDescription = "${clock(at)} of ${clock(p.length)}" },
            enabled = p.length > 0, valueRange = 0f..p.length.coerceAtLeast(1).toFloat(), onValueChangeFinished = { if (dragged >= 0) p.seek(dragged.toInt()); dragged = -1f })
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Button(onClick = { if (p.playing) p.pause() else p.play(id) }) { Text(if (p.playing) "Pause" else "Play") }
            Quiet("${clock(at)} / ${clock(p.length)}", Modifier.weight(1f))
            TextButton(onClick = { p.close() }) { Text("Close") }
        }
    }
}
