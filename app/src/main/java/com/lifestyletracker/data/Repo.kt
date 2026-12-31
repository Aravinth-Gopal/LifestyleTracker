package com.lifestyletracker.data

import android.content.Context
import androidx.room.withTransaction
import com.lifestyletracker.ai.NoteWork
import com.lifestyletracker.logic.DayClock
import com.lifestyletracker.logic.Tags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.time.ZoneId

class Repo(private val context: Context, val db: AppDatabase) {
    val dao = db.dao()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    private val settingsLock = Mutex()

    val settingsFlow: Flow<AppSettings> = dao.settingFlow(SETTINGS).map(::parse).distinctUntilChanged()

    suspend fun settings(): AppSettings = parse(dao.setting(SETTINGS))

    suspend fun updateSettings(change: (AppSettings) -> AppSettings): AppSettings = settingsLock.withLock {
        val new = change(settings())
        dao.save(SettingRow(SETTINGS, json.encodeToString(AppSettings.serializer(), new)))
        new
    }

    private fun parse(text: String?): AppSettings =
        text?.let { runCatching { json.decodeFromString(AppSettings.serializer(), it) }.getOrNull() } ?: AppSettings()

    /** Saves a quickly typed note. The AI looks for things to do in it afterwards, and makes it neat if the user switched that on. */
    suspend fun saveTyped(text: String, now: Long = System.currentTimeMillis()) {
        val s = settings(); val able = NoteWork.canWrite(context)
        val neat = s.tidyTyped && able; val look = s.suggestOn && able
        dao.save(Note(text = text, tags = Tags.collect(text, ""), createdAt = now, updatedAt = now, step = if (neat) AiStep.WAITING else AiStep.NONE, look = if (look) AiStep.WAITING else AiStep.NONE))
        if (neat || look) NoteWork.kick(context)
    }

    suspend fun logDrink(type: IntakeType, now: Long = System.currentTimeMillis()): Intake {
        val s = settings()
        val drink = when (type) {
            IntakeType.TEA -> Intake(at = now, type = type, name = "Tea", sizeMl = s.teaMl, caffeineMgEstimate = s.teaMg)
            IntakeType.COFFEE -> Intake(at = now, type = type, name = "Coffee", sizeMl = s.coffeeMl, caffeineMgEstimate = s.coffeeMg)
            IntakeType.WATER -> Intake(at = now, type = type, name = "Water", sizeMl = s.waterMl)
            IntakeType.FOOD -> error("Food needs a name")
        }
        dao.save(drink)
        return drink
    }

    /** A check-in prompt that is still waiting for its answer, if there is one. */
    suspend fun openCheckInPrompt(now: Long = System.currentTimeMillis()): PromptLog? =
        dao.promptsSince(now - 24 * 3_600_000L)
            .firstOrNull { it.kind == PromptKind.CHECK_IN && it.status == PromptStatus.SENT && it.expiresAt > now }

    suspend fun pause(untilTomorrow: Boolean, now: Long = System.currentTimeMillis()) = updateSettings {
        it.copy(
            pausedUntil = if (untilTomorrow) DayClock.rangeOf(now, it.dayStartMin, ZoneId.systemDefault()).second
            else now + 3_600_000L
        )
    }

    suspend fun snapshot(): Backup = db.withTransaction {
        Backup(
            exportedAt = System.currentTimeMillis(), settings = settings(),
            checkIns = dao.allCheckIns(), tasks = dao.allTasks(), naps = dao.allNaps(), intakes = dao.allIntakes(),
            favourites = dao.allFavourites(), notes = dao.allNotes(), prompts = dao.allPrompts(), appDays = dao.allAppDays(), healthDays = dao.allHealthDays(), watchNaps = dao.allWatchNaps(), voiceNotes = dao.allVoiceNotes(), transcripts = dao.allTranscripts(), suggestions = dao.allSuggestions(), goals = dao.allGoals(), goalEntries = dao.allGoalEntries(), feelings = dao.allFeelings(), phoneDays = dao.allPhoneDays(), insights = dao.allInsights(),
        )
    }

    /** Adds everything from the file. Entries that are already here stay as they are. */
    suspend fun restore(b: Backup) {
        db.withTransaction {
            dao.addCheckIns(b.checkIns)
            dao.addTasks(b.allTasks())
            // A nap that was running when the file was made must not start ringing now.
            dao.addNaps(b.naps.map { if (it.endedAt == null) it.copy(endedAt = it.alarmAt, reviewed = true) else it })
            dao.addIntakes(b.intakes)
            dao.addFavourites(b.favourites)
            dao.addNotes(b.notes)
            dao.addPrompts(b.prompts)
            dao.addAppDays(b.appDays)
            dao.addHealthDays(b.healthDays)
            dao.addWatchNaps(b.watchNaps)
            dao.addVoiceNotes(b.voiceNotes)
            dao.addTranscripts(b.transcripts)
            dao.addSuggestions(b.suggestions)
            dao.addFeelings(b.feelings)
            dao.addGoals(b.goals)
            dao.addGoalEntries(b.goalEntries)
            dao.addPhoneDays(b.phoneDays)
            dao.addInsights(b.insights)
        }
        // Permission to open music files doesn't travel with a backup, so keep this phone's own list.
        updateSettings { b.settings.copy(tracks = it.tracks, lastTrackUri = it.lastTrackUri, pausedUntil = 0, heartLooksUntil = it.heartLooksUntil, heartLooks = it.heartLooks) }
    }

    suspend fun deleteEverything() = withContext(Dispatchers.IO) { db.clearAllTables() }

    private companion object { const val SETTINGS = "app" }
}
