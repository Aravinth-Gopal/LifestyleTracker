package com.lifestyletracker.ai

import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import com.lifestyletracker.app
import com.lifestyletracker.data.AiStep
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.Note
import com.lifestyletracker.data.SuggestionKind
import com.lifestyletracker.data.Transcript
import com.lifestyletracker.data.VoiceNote
import com.lifestyletracker.insight.Insights
import com.lifestyletracker.logic.Finds
import com.lifestyletracker.logic.Neat
import com.lifestyletracker.logic.Speech
import com.lifestyletracker.logic.Tags
import com.lifestyletracker.photo.PhotoFiles
import com.lifestyletracker.prompts.Notifications
import com.lifestyletracker.ui.AppLock
import com.lifestyletracker.voice.OldAudio
import com.lifestyletracker.voice.Voice
import com.lifestyletracker.voice.VoiceFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.ZoneId

/** Turns recordings into notes and makes notes neat, without the user having to wait for it. */
object NoteWork {
    /** The recording or note that is being worked on now. */
    val busy = MutableStateFlow<String?>(null)
    private val running = Mutex()
    private const val JOB_CHARGING = 71
    private const val JOB_SOON = 72
    const val JOB_CLEAN = 73
    const val JOB_WEEK = 74

    /** Starts the weekly look back, or with [start] only puts that week into words. */
    fun week(c: Context, start: LocalDate? = null) {
        try { c.startForegroundService(Intent(c, WorkService::class.java).putExtra(WorkService.WEEK, start?.toString() ?: WorkService.NEWEST)) }
        catch (e: IllegalStateException) { if (start == null) schedule(c, JOB_WEEK) { setMinimumLatency(1000) } }
    }

    /** Looks once a day for recordings that are old enough to go. */
    fun cleanDaily(c: Context) {
        val jobs = c.getSystemService(JobScheduler::class.java)
        if (jobs.getPendingJob(JOB_CLEAN) == null) schedule(c, JOB_CLEAN) { setPeriodic(24 * 3_600_000L).setPersisted(true) }
    }

    /** The chosen model, or the best one that is there. */
    fun speechModel(c: Context, s: AppSettings): SpeechModel? =
        (listOfNotNull(SpeechModel.of(s.speechModel)) + SpeechModel.entries).firstOrNull { Models.installed(c, it.pack) }
    fun canWrite(c: Context) = Models.installed(c, ModelPack.GEMMA)
    fun charging(c: Context) = c.getSystemService(BatteryManager::class.java).isCharging

    fun isLong(v: VoiceNote, s: AppSettings) = s.longWhenCharging && Neat.isLong(0, v.durationMs, s.longFromMin)
    fun isLong(n: Note, s: AppSettings) = s.longWhenCharging && Neat.isLong(Neat.wordCount(n.original ?: n.text), null, s.longFromMin)

    /** Starts whatever can be done now. Long work is left for the charger. */
    suspend fun kick(c: Context) {
        val s = c.app.repo.settings(); val dao = c.app.repo.dao
        val voices = if (speechModel(c, s) != null) dao.waitingVoiceNotes().filter { VoiceFiles.file(c, it.id).exists() } else emptyList()
        val notes = if (canWrite(c)) dao.waitingNotes() else emptyList()
        if (voices.isEmpty() && notes.isEmpty()) return
        val power = charging(c)
        if (power || voices.any { !isLong(it, s) } || notes.any { !isLong(it, s) }) start(c, null)
        if (!power && (voices.any { isLong(it, s) } || notes.any { isLong(it, s) })) schedule(c, JOB_CHARGING) { setRequiresCharging(true).setPersisted(true) }
    }

    /** Works on one entry right away, however long it is. */
    fun now(c: Context, id: String) = start(c, id)

    private fun start(c: Context, id: String?) {
        try { c.startForegroundService(Intent(c, WorkService::class.java).putExtra(WorkService.ONLY, id)) }
        // Android doesn't let every app start from the background. The system then runs it a little later.
        catch (e: IllegalStateException) { schedule(c, JOB_SOON) { setMinimumLatency(1000) } }
    }

    private fun schedule(c: Context, id: Int, set: JobInfo.Builder.() -> Unit) {
        c.getSystemService(JobScheduler::class.java).schedule(JobInfo.Builder(id, ComponentName(c, ChargingJob::class.java)).apply(set).build())
    }

    fun cancel(c: Context) {
        c.getSystemService(JobScheduler::class.java).run { cancel(JOB_CHARGING); cancel(JOB_SOON) }
        c.stopService(Intent(c, WorkService::class.java))
    }

    /** Does everything that is waiting. With [only] set, that one entry is done even if it is long. */
    suspend fun run(c: Context, only: String? = null) = running.withLock {
        val dao = c.app.repo.dao
        try {
            var mine = only
            while (true) {
                val s = c.app.repo.settings()
                val v = dao.waitingVoiceNotes().firstOrNull { VoiceFiles.file(c, it.id).exists() && (it.id == only || charging(c) || !isLong(it, s)) } ?: break
                val model = speechModel(c, s) ?: break
                busy.value = v.id
                val note = listen(c, v, model, s)
                if (v.id == only) mine = note
            }
            if (canWrite(c)) {
                fun next(l: List<Note>, s: AppSettings) = l.firstOrNull { it.id == only || it.id == mine || charging(c) || !isLong(it, s) }
                if (next(dao.waitingNotes(), c.app.repo.settings()) != null) write(c) { next(dao.waitingNotes(), it) }
            }
        } finally { busy.value = null }
    }

    private suspend fun listen(c: Context, v: VoiceNote, model: SpeechModel, s: AppSettings): String? {
        val dao = c.app.repo.dao
        val heard = try { AiService.transcribe(c, model, VoiceFiles.samples(VoiceFiles.read(c, v.id))).let { it.copy(text = Speech.withoutNoises(it.text)) } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { Log.w("LifestyleTracker", "Listening failed: ${e.javaClass.simpleName}"); dao.voiceNote(v.id)?.let { dao.save(it.copy(step = AiStep.FAILED)) }; return null }
        // The user may have deleted it in the meantime.
        val now = dao.voiceNote(v.id) ?: return null
        dao.save(Transcript(v.id, model.name, heard.text, heard.loadMs, heard.runMs, Voice.heat(c), System.currentTimeMillis()))
        if (heard.text.isBlank()) { dao.save(now.copy(step = AiStep.FAILED)); return null }
        val note = Note(text = heard.text, tags = Tags.collect(heard.text, ""), createdAt = v.createdAt, updatedAt = v.createdAt, voiceId = v.id,
            step = if (s.tidyVoice && canWrite(c)) AiStep.WAITING else AiStep.NONE, look = if (s.suggestOn && canWrite(c)) AiStep.WAITING else AiStep.NONE)
        dao.save(note)
        dao.save(now.copy(step = AiStep.NONE))
        return note.id
    }

    /** One session for all notes, because starting the model takes longest. */
    private suspend fun write(c: Context, next: suspend (AppSettings) -> Note?) {
        val dao = c.app.repo.dao; val repo = c.app.repo
        var graphics = repo.settings().aiGraphics
        while (true) {
            val first = next(repo.settings()) ?: return
            var tried: Note = first
            try {
                AiService.writing(c) {
                    while (true) {
                        val n = next(repo.settings()) ?: break
                        tried = n; busy.value = n.id
                        val rough = n.original ?: n.text
                        val neat = if (n.step == AiStep.WAITING) tidy(rough, graphics) else null
                        // Always look at the original words, because tidying may have lost something.
                        val found = if (n.look == AiStep.WAITING) find(rough, graphics) else null
                        // Works with the main chip after the graphics chip failed: remember that.
                        if (graphics != repo.settings().aiGraphics) repo.updateSettings { it.copy(aiGraphics = graphics) }
                        if (neat != null) finish(c, n, rough, neat)
                        if (found != null) suggest(c, n, rough, found)
                    }
                }
                return
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                Log.w("LifestyleTracker", "Writing failed: ${e.javaClass.simpleName}")
                if (graphics) { graphics = false; continue }
                dao.note(tried.id)?.let {
                    val neat = it.step == AiStep.WAITING
                    dao.save(it.copy(step = if (neat) AiStep.FAILED else it.step, look = if (it.look == AiStep.WAITING) AiStep.FAILED else it.look,
                        remark = if (neat) "The AI couldn't make this neat: ${e.message ?: "unknown reason"}" else it.remark))
                }
            }
        }
    }

    private suspend fun suggest(c: Context, before: Note, rough: String, answer: String) {
        val dao = c.app.repo.dao; val s = c.app.repo.settings()
        val n = dao.note(before.id)?.takeIf { it.look == AiStep.WAITING } ?: return
        dao.deleteOpenSuggestions(n.id)
        val all = Finds.read(answer, rough, n.id, n.createdAt, ZoneId.systemDefault(), s.dayStartMin, s.reminderDefaultMin)
        val new = Finds.fresh(all.filter { it.kind != SuggestionKind.WAKE || s.alarmsOn }, dao.suggestionsOf(n.id))
        new.forEach { dao.save(it) }
        dao.save(n.copy(look = AiStep.NONE))
        if (new.isNotEmpty() && !AppLock.visible) Notifications.found(c, new.size)
    }

    private suspend fun finish(c: Context, before: Note, rough: String, neat: String) {
        val dao = c.app.repo.dao
        // Changed, deleted or cancelled while the AI was working: the user's version wins.
        val n = dao.note(before.id)?.takeIf { it.step == AiStep.WAITING && it.text == before.text && it.original == before.original } ?: return
        val check = Neat.check(rough, neat)
        dao.save(if (!check.usable) n.copy(step = AiStep.FAILED, remark = check.remarks.joinToString("\n"))
        else n.copy(text = neat, original = rough, step = AiStep.NONE, remark = check.remarks.joinToString("\n").ifEmpty { null }, tags = Tags.collect(rough, n.tags)))
    }
}

/** Keeps the phone awake while a note is being worked on. */
class WorkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var awake: PowerManager.WakeLock? = null
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val week = i?.getStringExtra(WEEK)
        startForeground(Notifications.ID_WORK, Notifications.working(this, if (week != null) "Getting your week ready" else "Working on your notes"), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        if (awake == null) awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LifestyleTracker:notes").apply { setReferenceCounted(false) }
        awake?.acquire(30 * 60_000L)
        val before = job
        job = scope.launch {
            before?.join()
            try {
                when (week) { null -> NoteWork.run(applicationContext, i?.getStringExtra(ONLY)); NEWEST -> Insights.announce(applicationContext); else -> Insights.write(applicationContext, LocalDate.parse(week)) }
            }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Log.w("LifestyleTracker", "Note work failed: ${e.javaClass.simpleName}") }
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { scope.cancel(); awake?.release(); super.onDestroy() }
    companion object { const val ONLY = "only"; const val WEEK = "week"; const val NEWEST = "newest" }
}

/** Android starts this when the phone is charging, and once a day for cleaning up. */
class ChargingJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    override fun onStartJob(p: JobParameters): Boolean {
        scope.launch {
            runCatching { when (p.jobId) { NoteWork.JOB_CLEAN -> { OldAudio.clean(applicationContext); PhotoFiles.clean(applicationContext) }; NoteWork.JOB_WEEK -> Insights.announce(applicationContext); else -> NoteWork.run(applicationContext) } }
            jobFinished(p, false)
        }
        return true
    }
    /** Unplugged or out of time. Unfinished notes keep waiting, so nothing is lost by trying again. */
    override fun onStopJob(p: JobParameters): Boolean { scope.cancel(); return true }
}
