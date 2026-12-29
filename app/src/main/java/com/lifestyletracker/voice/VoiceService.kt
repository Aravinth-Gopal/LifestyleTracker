package com.lifestyletracker.voice

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import com.lifestyletracker.ai.NoteWork
import com.lifestyletracker.app
import com.lifestyletracker.data.AiStep
import com.lifestyletracker.data.VoiceNote
import com.lifestyletracker.data.newId
import com.lifestyletracker.prompts.Notifications
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Records while its notification is showing, also with the screen off. It only starts after a tap. */
class VoiceService : Service() {
    private var recorder: MediaRecorder? = null
    private var id = ""
    private var startedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        when (i?.action) {
            START -> if (recorder == null) begin(i.getIntExtra(MAX_MIN, 10))
            SAVE -> finish(keep = true)
            DISCARD -> finish(keep = false)
            else -> if (recorder == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun begin(maxMin: Int) {
        try {
            startForeground(Notifications.ID_VOICE, Notifications.recording(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            id = newId()
            recorder = MediaRecorder(this).apply {
                setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                // This format stays readable even if the phone switches off halfway.
                setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioChannels(1); setAudioSamplingRate(16_000); setAudioEncodingBitRate(48_000)
                setMaxDuration(maxMin * 60_000)
                setOutputFile(VoiceFiles.unfinished(this@VoiceService, id))
                setOnInfoListener { _, what, _ -> if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) finish(keep = true) }
                setOnErrorListener { _, _, _ -> finish(keep = true) }
                prepare(); start()
            }
            startedAt = SystemClock.elapsedRealtime()
            running = this
            state.value = State.Recording(startedAt)
        } catch (e: Exception) {
            Log.w("LifestyleTracker", "Recording can't start: ${e.javaClass.simpleName}")
            runCatching { recorder?.release() }; recorder = null
            VoiceFiles.unfinished(this, id).delete()
            state.value = State.Failed("The microphone isn't available right now. Another app may be using it.")
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
        }
    }

    private fun finish(keep: Boolean) {
        val r = recorder ?: return stopSelf()
        recorder = null; running = null
        val ms = SystemClock.elapsedRealtime() - startedAt
        // stop() fails when nothing was recorded at all.
        val ok = runCatching { r.stop() }.isSuccess
        r.release()
        val name = id
        if (!keep || !ok) {
            VoiceFiles.unfinished(this, name).delete()
            state.value = if (keep) State.Failed("That was too short to record anything.") else State.Idle
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
            return
        }
        state.value = State.Saving
        app.scope.launch {
            state.value = try {
                VoiceFiles.lock(this@VoiceService, name)
                app.repo.dao.save(VoiceNote(name, System.currentTimeMillis() - ms, ms, step = AiStep.WAITING))
                NoteWork.kick(this@VoiceService)
                State.Saved(name)
            } catch (e: Exception) {
                Log.w("LifestyleTracker", "Recording can't be saved: ${e.javaClass.simpleName}")
                State.Failed("The recording couldn't be saved now. The app tries again when you open Voice notes.")
            }
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
        }
    }

    override fun onDestroy() {
        // Android can stop the service. What was recorded so far stays, see recover().
        recorder?.let { runCatching { it.stop() }; it.release(); recorder = null; running = null; state.value = State.Idle }
        super.onDestroy()
    }

    sealed interface State {
        data object Idle : State
        data class Recording(val since: Long) : State
        data object Saving : State
        data class Saved(val id: String) : State
        data class Failed(val why: String) : State
    }

    companion object {
        private const val START = "start"; private const val MAX_MIN = "max"
        const val SAVE = "save"; const val DISCARD = "discard"
        val state = MutableStateFlow<State>(State.Idle)
        private var running: VoiceService? = null

        fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        /** How loud it is now, 0 to 1. */
        fun loudness() = runCatching { running?.recorder?.maxAmplitude }.getOrNull()?.let { Math.sqrt(it / 32767.0).toFloat() } ?: 0f

        fun start(c: Context, maxMin: Int) { c.startForegroundService(Intent(c, VoiceService::class.java).setAction(START).putExtra(MAX_MIN, maxMin)) }
        fun intent(c: Context, action: String): Intent = Intent(c, VoiceService::class.java).setAction(action)
        fun send(c: Context, action: String) { if (state.value is State.Recording) c.startService(intent(c, action)) }

        /** Keeps recordings that were cut off, for example by an empty battery. */
        suspend fun recover(c: Context) {
            if (state.value is State.Recording || state.value is State.Saving) return
            val known = c.app.repo.dao.allVoiceNotes().map { it.id }.toSet()
            VoiceFiles.folder(c).listFiles().orEmpty().filter { it.extension == "aac" }.forEach { f ->
                val id = f.nameWithoutExtension
                runCatching {
                    val ms = VoiceFiles.samples(f.readBytes()).size * 1000L / 16_000
                    val at = f.lastModified() - ms
                    VoiceFiles.lock(c, id)
                    if (id !in known) c.app.repo.dao.save(VoiceNote(id, at, ms, step = AiStep.WAITING))
                }.onFailure { if (f.length() < 1000) f.delete() }
            }
            // Locked, but the app stopped before the entry was written.
            val now = c.app.repo.dao.allVoiceNotes().map { it.id }.toSet()
            VoiceFiles.folder(c).listFiles().orEmpty().filter { it.extension == "enc" && it.nameWithoutExtension !in now }.forEach { f ->
                runCatching { c.app.repo.dao.save(VoiceNote(f.nameWithoutExtension, f.lastModified(), VoiceFiles.samples(VoiceFiles.read(c, f.nameWithoutExtension)).size * 1000L / 16_000, step = AiStep.WAITING)) }
            }
        }
    }
}
