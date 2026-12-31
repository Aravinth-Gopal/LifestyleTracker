package com.lifestyletracker.data

import com.lifestyletracker.logic.HeartLine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupException(message: String) : Exception(message)

@Serializable
data class Backup(
    val app: String = APP,
    val format: Int = FORMAT,
    val exportedAt: Long,
    val settings: AppSettings,
    val checkIns: List<CheckIn> = emptyList(),
    val tasks: List<TaskItem> = emptyList(),
    val naps: List<Nap> = emptyList(),
    val intakes: List<Intake> = emptyList(),
    val favourites: List<FoodFavourite> = emptyList(),
    val notes: List<Note> = emptyList(),
    val prompts: List<PromptLog> = emptyList(),
    val appDays: List<AppDay> = emptyList(),
    val healthDays: List<HealthDay> = emptyList(),
    val watchNaps: List<WatchNap> = emptyList(),
    /** Only the words. Recordings and photos are separate files, see FullBackup. */
    val voiceNotes: List<VoiceNote> = emptyList(),
    val transcripts: List<Transcript> = emptyList(),
    val suggestions: List<Suggestion> = emptyList(),
    /** Only in backups from before format 11. Now they are tasks. */
    val reminders: List<Reminder> = emptyList(),
    val feelings: List<Feeling> = emptyList(),
    val goals: List<Goal> = emptyList(),
    val goalEntries: List<GoalEntry> = emptyList(),
    val phoneDays: List<PhoneDay> = emptyList(),
    val insights: List<Insight> = emptyList(),
) {
    fun total() = checkIns.size + tasks.size + naps.size + intakes.size + favourites.size + notes.size + appDays.size + healthDays.size + watchNaps.size + voiceNotes.size + reminders.size + feelings.size + goals.size + goalEntries.size

    /** Tasks from any version, with older reminders among them. */
    fun allTasks(): List<TaskItem> = (if (format < 11) tasks.map { it.copy(timed = true, byMood = true) } else tasks) + reminders.map { it.asTask() }

    fun toJson(): String = json.encodeToString(serializer(), this)

    /** One spreadsheet file per kind of entry, packed into a single zip. */
    fun writeCsvZip(out: OutputStream, zone: ZoneId) {
        val f = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone)
        fun t(ms: Long?) = ms?.let { f.format(Instant.ofEpochMilli(it)) }
        ZipOutputStream(out).use { zip ->
            fun file(name: String, header: List<String>, rows: List<List<Any?>>) {
                zip.putNextEntry(ZipEntry("$name.csv"))
                // The invisible first character tells Excel the file is UTF-8, so Tamil text shows correctly.
                zip.write(("\uFEFF" + Csv.table(header, rows)).toByteArray())
                zip.closeEntry()
            }
            file("check-ins", listOf("time", "kind", "activity", "energy", "mood", "planned", "question", "answer"),
                checkIns.map { listOf(t(it.at), it.kind, it.activity, it.energy, it.mood, it.planned, it.followUpQuestion, it.followUpAnswer) })
            file("tasks", listOf("title", "minutes", "energy_needed", "status", "created", "started", "completed", "due", "remind_at", "repeats"),
                tasks.map { listOf(it.title, it.durationMin, it.energyNeeded, it.status, t(it.createdAt), t(it.startedAt), t(it.completedAt), t(it.dueAt), t(it.remindAt), it.repeat) })
            file("naps", listOf("started", "planned_minutes", "ended", "music", "energy_before", "energy_after", "mood_after"),
                naps.map { listOf(t(it.startedAt), it.plannedMin, t(it.endedAt), it.withMusic, it.energyBefore, it.energyAfter, it.moodAfter) })
            file("food-and-drinks", listOf("time", "type", "name", "size_ml", "portion", "caffeine_mg_ESTIMATE"),
                intakes.map { listOf(t(it.at), it.type, it.name, it.sizeMl, it.portion, it.caffeineMgEstimate) })
            file("notes", listOf("created", "updated", "tags", "text", "original_text", "photos"),
                notes.map { listOf(t(it.createdAt), t(it.updatedAt), it.tags, it.text, it.original, it.photoList().size) })
            file("prompts", listOf("sent", "kind", "status"),
                prompts.map { listOf(t(it.sentAt), it.kind, it.status) })
            file("health", listOf("day", "steps", "step_goal", "sleep_minutes", "sleep_from", "sleep_to", "deep_minutes", "rem_minutes", "light_minutes", "heart_lowest", "heart_highest", "heart_average",
                "awake_minutes", "times_awake", "sleep_heart_average", "sleep_heart_lowest", "resting_heart", "hrv_ms", "oxygen_average", "oxygen_lowest", "breaths_per_minute", "skin_temperature_change_c"),
                healthDays.map { listOf(it.day, it.steps, it.stepGoal, it.sleepMin, t(it.sleepFrom), t(it.sleepTo), it.deepMin, it.remMin, it.lightMin, it.heartMin, it.heartMax, it.heartAvg,
                    it.awakeMin, it.wakeUps, it.sleepHeartAvg, it.sleepHeartMin, it.restingHeart, it.hrvMs, it.oxygenAvg, it.oxygenMin, it.breathing, it.skinDelta) })
            file("heart-rate", listOf("day", "time", "beats_per_minute_5_min_average"),
                healthDays.flatMap { d -> HeartLine.decode(d.heartLine).withIndex().filter { it.value > 0 }.map { listOf(d.day, HeartLine.time(it.index), it.value) } })
            file("watch-naps", listOf("started", "ended", "minutes_asleep"), watchNaps.filter { !it.hidden }.map { listOf(t(it.startedAt), t(it.endedAt), it.asleepMin) })
            file("goals", listOf("goal", "why", "how", "day", "value"), goals.flatMap { g -> goalEntries.filter { it.goalId == g.id }.ifEmpty { listOf(null) }.map { listOf(g.title, g.why, com.lifestyletracker.logic.Goals.how(g), it?.day, it?.value) } })
            file("feelings", listOf("time", "feeling", "then"), feelings.map { listOf(t(it.at), it.name, it.then) })
            file("voice-notes", listOf("recorded", "seconds", "corrected_text", "speech_model", "recognised_text"),
                voiceNotes.flatMap { v -> transcripts.filter { it.voiceId == v.id }.ifEmpty { listOf(null) }.map { listOf(t(v.createdAt), v.durationMs / 1000, v.text, it?.model, it?.text) } })
            file("phone-use", listOf("day", "app", "package", "minutes", "opens"),
                appDays.map { listOf(it.day, it.label, it.pkg, "%.1f".format(java.util.Locale.ROOT, it.ms / 60_000.0), it.opens) })
        }
    }

    companion object {
        const val APP = "LifestyleTracker"
        const val FORMAT = 13
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

        /** Reads and checks the whole file before anything is saved. */
        fun fromJson(text: String): Backup {
            val b = try {
                json.decodeFromString(serializer(), text)
            } catch (e: IllegalArgumentException) {
                throw BackupException("This isn't a LifestyleTracker export, or the file is damaged.")
            }
            if (b.app != APP) throw BackupException("This file wasn't made by LifestyleTracker.")
            if (b.format > FORMAT) throw BackupException("This file was made by a newer version of the app.")
            return b
        }
    }
}

object Csv {
    fun cell(v: Any?): String {
        val s = v?.toString() ?: ""
        return if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    fun table(header: List<String>, rows: List<List<Any?>>): String =
        (listOf(header) + rows).joinToString("\r\n", postfix = "\r\n") { row -> row.joinToString(",") { cell(it) } }
}
