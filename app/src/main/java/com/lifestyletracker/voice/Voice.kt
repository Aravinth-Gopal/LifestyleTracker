package com.lifestyletracker.voice

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.lifestyletracker.ai.AiService
import com.lifestyletracker.ai.Models
import com.lifestyletracker.ai.SpeechModel
import com.lifestyletracker.app
import com.lifestyletracker.data.Transcript
import com.lifestyletracker.data.VoiceNote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Turns recordings into text, one after the other. */
object Voice {
    data class Work(val voiceId: String, val model: SpeechModel, val left: Int)
    /** What is being worked on now, or null. */
    val work = MutableStateFlow<Work?>(null)
    /** Problems of the last run, one line each. */
    val problems = MutableStateFlow<List<String>>(emptyList())
    private var job: Job? = null

    fun heat(c: Context): Double? = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }?.let { it / 10.0 }

    fun run(c: Context, notes: List<VoiceNote>, models: List<SpeechModel>) {
        if (job?.isActive == true) return
        val app = c.applicationContext
        problems.value = emptyList()
        // Model by model, so that every recording meets a phone in a similar state.
        val todo = models.filter { Models.installed(app, it.pack) }.flatMap { m -> notes.filter { VoiceFiles.file(app, it.id).exists() }.map { it to m } }
        job = c.app.scope.launch(Dispatchers.Default) {
            val failed = mutableMapOf<SpeechModel, Int>()
            try {
                todo.forEachIndexed { i, (note, model) ->
                    // Two failures in a row: this model won't work here, so don't try it on every recording.
                    if ((failed[model] ?: 0) >= 2) return@forEachIndexed
                    work.value = Work(note.id, model, todo.size - i)
                    try {
                        val heard = AiService.transcribe(app, model, VoiceFiles.samples(VoiceFiles.read(app, note.id)))
                        c.app.repo.dao.save(Transcript(note.id, model.name, heard.text, heard.loadMs, heard.runMs, heat(app), System.currentTimeMillis()))
                        failed[model] = 0
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { failed[model] = (failed[model] ?: 0) + 1; problems.value += "${model.label}: ${e.message ?: e.javaClass.simpleName}" }
                }
            } finally { work.value = null }
        }
    }

    fun stop() { job?.cancel() }

    suspend fun delete(c: Context, note: VoiceNote) = withContext(Dispatchers.IO) {
        VoiceFiles.delete(c, note.id)
        c.app.repo.dao.deleteTranscripts(note.id)
        c.app.repo.dao.delete(note)
    }
}

/** Holding the phone's side button. Android only gives it to the app chosen as digital assistant. */
object SideButton {
    private fun part(c: Context) = android.content.ComponentName(c.packageName, "com.lifestyletracker.voice.AssistButton")
    fun offered(c: Context) = c.packageManager.getComponentEnabledSetting(part(c)) == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    fun offer(c: Context, on: Boolean) = c.packageManager.setComponentEnabledSetting(part(c),
        if (on) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED, android.content.pm.PackageManager.DONT_KILL_APP)
    fun chosen(c: Context) = c.getSystemService(android.app.role.RoleManager::class.java).isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT)
}
