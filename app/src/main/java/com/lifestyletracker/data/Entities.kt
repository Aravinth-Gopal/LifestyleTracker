package com.lifestyletracker.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

enum class CheckInKind { MANUAL, SCHEDULED, REVIEW }
enum class EnergyNeed { LOW, MEDIUM, HIGH }
enum class TaskStatus { OPEN, STARTED, DONE }
enum class IntakeType { TEA, COFFEE, WATER, FOOD }
enum class PromptKind { CHECK_IN, TASK_DONE, STEPS }
enum class PromptStatus { SENT, ANSWERED }
/** How often a reminder comes back. */
enum class Repeat { NONE, DAILY, WEEKDAYS, WEEKLY }
/** Whether the AI still has something to do for an entry. */
enum class AiStep { NONE, WAITING, FAILED }
/** What a note can suggest. WAKE goes to the Clock app and EVENT to the calendar app. */
enum class SuggestionKind { TASK, REMINDER, ACTIVITY, NAP, WAKE, EVENT }
enum class SuggestionState { OPEN, ADDED, DISMISSED }

// All times are "epoch milliseconds": the number of milliseconds since 1 January 1970.

@Serializable
@Entity(tableName = "check_in", indices = [Index("at")])
data class CheckIn(
    @PrimaryKey val id: String = newId(),
    val at: Long,
    val kind: CheckInKind,
    val promptId: String? = null,
    val activity: String,
    val energy: Int,
    val mood: Int,
    val planned: Boolean,
    val followUpQuestion: String? = null,
    val followUpAnswer: String? = null,
)

@Serializable
@Entity(tableName = "task")
data class TaskItem(
    @PrimaryKey val id: String = newId(),
    val title: String,
    val durationMin: Int,
    val energyNeeded: EnergyNeed,
    val status: TaskStatus = TaskStatus.OPEN,
    val createdAt: Long,
    val startedAt: Long? = null,
    val expectedEndAt: Long? = null,
    val completedAt: Long? = null,
    /** Do not suggest this task again before this time ("Later" or "Not today"). */
    val hiddenUntil: Long? = null,
    /** A day without a clock time. */
    val dueAt: Long? = null,
    /** When to remind, also in quiet hours. For a repeating task this is always the next time. */
    val remindAt: Long? = null,
    val repeat: Repeat = Repeat.NONE,
    val remindedAt: Long? = null,
    /** Set by "in 10 minutes" on the notification. */
    val snoozedUntil: Long? = null,
    /** Has a length, so it can be started. Everything else is simply done or not done. */
    val timed: Boolean = false,
    /** Suits a certain energy, so it is offered when the user feels like it. */
    val byMood: Boolean = false,
) {
    /** When the phone still has to remind, or null. */
    fun ringsAt(): Long? = if (status == TaskStatus.DONE) null else listOfNotNull(remindAt?.takeIf { (remindedAt ?: Long.MIN_VALUE) < it }, snoozedUntil).minOrNull()
}

/** What a goal is measured by. All but the first two are counted by the app itself. */
enum class GoalKind { YES_NO, NUMBER, STEPS, SLEEP, SCREEN, WATER }

@Serializable
@Entity(tableName = "goal")
data class Goal(
    @PrimaryKey val id: String = newId(),
    val title: String,
    /** Why it matters, in the user's own words. */
    val why: String = "",
    val kind: GoalKind = GoalKind.YES_NO,
    /** Minutes for sleep and screen time. */
    val target: Int = 1,
    val unit: String = "",
    /** On how many days a week, when no weekdays are chosen. */
    val perWeek: Int = 7,
    /** Chosen weekdays as bits, Monday first. 0 means any day. */
    val days: Int = 0,
    /** Asked once a week instead of by day. */
    val weekly: Boolean = false,
    /** Minute of the day for the question, or null for none. */
    val askAt: Int? = null,
    /** For weekly goals: 1 is Monday, 7 is Sunday. */
    val askDay: Int = 6,
    val createdAt: Long,
    val endedAt: Long? = null,
    /** One of the soft colours, see Colours. */
    val color: Int = 0,
    /** The name of a GoalIcon. Empty means: one that fits the title. */
    val icon: String = "",
)

/** The user's answer for one day. */
@Serializable
@Entity(tableName = "goal_entry", primaryKeys = ["goalId", "day"])
data class GoalEntry(val goalId: String, val day: String, val value: Int, val at: Long)

/** One tap on "How are you?". */
@Serializable
@Entity(tableName = "feeling", indices = [Index("at")])
data class Feeling(
    @PrimaryKey val id: String = newId(),
    val at: Long,
    /** The word on the button, or what the user typed. */
    val name: String,
    /** What the user picked afterwards, such as "Nap". */
    val then: String? = null,
)

/** Screen time of one day by the hour, so that "less than usual" compares the same time of day. */
@Serializable
@Entity(tableName = "phone_day")
data class PhoneDay(@PrimaryKey val day: String, /** Milliseconds for each hour since the day started, separated by commas. */ val hours: String) {
    fun list(): List<Long> = hours.split(',').mapNotNull { it.toLongOrNull() }
}

@Serializable
@Entity(tableName = "nap", indices = [Index("startedAt")])
data class Nap(
    @PrimaryKey val id: String = newId(),
    val startedAt: Long,
    val plannedMin: Int,
    val alarmAt: Long,
    val endedAt: Long? = null,
    val withMusic: Boolean = false,
    val energyBefore: Int? = null,
    val energyAfter: Int? = null,
    /** True once the "energy now?" question was answered or skipped. */
    val reviewed: Boolean = false,
    val moodAfter: Int? = null,
)

@Serializable
@Entity(tableName = "intake", indices = [Index("at")])
data class Intake(
    @PrimaryKey val id: String = newId(),
    val at: Long,
    val type: IntakeType,
    val name: String,
    val sizeMl: Int? = null,
    /** An estimate, never a measurement. */
    val caffeineMgEstimate: Int? = null,
    /** Free text for food, such as "small" or "2 pieces". */
    val portion: String? = null,
)

@Serializable
@Entity(tableName = "food_favourite")
data class FoodFavourite(@PrimaryKey val name: String)

@Serializable
@Entity(tableName = "note", indices = [Index("updatedAt")])
data class Note(
    @PrimaryKey val id: String = newId(),
    val text: String,
    /** Lower-case tags separated by single spaces. */
    val tags: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    /** What was really said or typed, once [text] holds the neat version. */
    val original: String? = null,
    /** The recording this note came from. */
    val voiceId: String? = null,
    val step: AiStep = AiStep.NONE,
    /** What to check in the neat version, or why there is none. One line each. */
    val remark: String? = null,
    /** Whether the AI still has to look for tasks, reminders and activities in this note. */
    val look: AiStep = AiStep.NONE,
    /** The names of its photos separated by single spaces. The pictures are encrypted files, see PhotoFiles. */
    val photos: String = "",
) {
    fun tagList(): List<String> = tags.split(' ').filter { it.isNotBlank() }
    /** Only plain names, so that a damaged backup can never point at another file. */
    fun photoList(): List<String> = photos.split(' ').filter { it.isNotEmpty() && it.all { ch -> ch.isLetterOrDigit() || ch == '-' } }
}

@Serializable
@Entity(tableName = "prompt_log", indices = [Index("sentAt")])
data class PromptLog(
    @PrimaryKey val id: String = newId(),
    val kind: PromptKind,
    val refId: String? = null,
    val scheduledAt: Long,
    val sentAt: Long,
    /** After this time an unanswered prompt counts as ignored. */
    val expiresAt: Long,
    val status: PromptStatus = PromptStatus.SENT,
)

@Serializable
@Entity(tableName = "app_day", primaryKeys = ["day", "pkg"])
data class AppDay(
    /** The day it belongs to, such as 2026-12-25. Days run from 4 am to 4 am by default. */
    val day: String,
    val pkg: String,
    val label: String,
    val ms: Long,
    val opens: Int,
)

/** One calendar day from Health Connect, midnight to midnight like Samsung Health. Empty means "no data", never zero. */
@Serializable
@Entity(tableName = "health_day")
data class HealthDay(
    @PrimaryKey val day: String,
    val steps: Int? = null,
    val stepGoal: Int? = null,
    val stepsSource: String? = null,
    val stepsUpdatedAt: Long? = null,
    /** The night that ended on this day. */
    val sleepMin: Int? = null,
    val sleepFrom: Long? = null,
    val sleepTo: Long? = null,
    val deepMin: Int? = null,
    val remMin: Int? = null,
    val lightMin: Int? = null,
    val sleepUpdatedAt: Long? = null,
    val heartMin: Int? = null,
    val heartMax: Int? = null,
    val heartAvg: Int? = null,
    val heartLast: Int? = null,
    val heartLastAt: Long? = null,
    /** Average heart rate for every 5 minutes of the day, one byte each. See HeartLine. */
    val heartLine: String? = null,
    val awakeMin: Int? = null,
    /** Times awake for 5 minutes or more. */
    val wakeUps: Int? = null,
    val sleepHeartAvg: Int? = null,
    val sleepHeartMin: Int? = null,
    // Only filled when Samsung Health shares them.
    val restingHeart: Int? = null,
    val hrvMs: Double? = null,
    val oxygenAvg: Double? = null,
    val oxygenMin: Double? = null,
    val breathing: Double? = null,
    val skinDelta: Double? = null,
)

/** A daytime sleep that the watch noticed by itself. */
@Serializable
@Entity(tableName = "watch_nap", indices = [Index("startedAt")])
data class WatchNap(
    @PrimaryKey val id: String,
    val startedAt: Long,
    val endedAt: Long,
    val asleepMin: Int,
    val hidden: Boolean = false,
)

/** A recording. The sound itself is an encrypted file next to the database, see VoiceFiles. */
@Serializable
@Entity(tableName = "voice_note", indices = [Index("createdAt")])
data class VoiceNote(
    @PrimaryKey val id: String = newId(),
    val createdAt: Long,
    val durationMs: Long,
    /** What was really said, typed or corrected by the user. */
    val text: String? = null,
    /** Whether it still has to become a note. */
    val step: AiStep = AiStep.NONE,
)

/** What one speech model made of a recording. */
@Serializable
@Entity(tableName = "transcript", primaryKeys = ["voiceId", "model"])
data class Transcript(
    val voiceId: String,
    val model: String,
    val text: String,
    val loadMs: Long,
    val runMs: Long,
    /** Battery temperature right after, in degrees Celsius. */
    val heat: Double? = null,
    val at: Long,
)

/** Something found in a note. It becomes real only when the user taps Add. */
@Serializable
@Entity(tableName = "suggestion", indices = [Index("noteId")])
data class Suggestion(
    @PrimaryKey val id: String = newId(),
    val noteId: String,
    val kind: SuggestionKind,
    val title: String,
    /** For a nap this is when it ended, or when it started if [hasTime] is true. */
    val at: Long? = null,
    /** Every date and time that could be meant, likeliest first, separated by commas. */
    val options: String = "",
    /** False when the user has to pick one of the [options]. */
    val sure: Boolean = true,
    val hasTime: Boolean = false,
    val repeat: Repeat = Repeat.NONE,
    val minutes: Int? = null,
    val energy: Int? = null,
    val mood: Int? = null,
    val state: SuggestionState = SuggestionState.OPEN,
    val createdAt: Long,
) {
    fun choices(): List<Long> = options.split(',').mapNotNull { it.toLongOrNull() }
}

/** Reminders were separate from tasks until version 1.11. This is only for reading older backups. */
@Serializable
data class Reminder(
    val id: String = newId(),
    val title: String,
    val at: Long,
    val repeat: Repeat = Repeat.NONE,
    /** False once a reminder without repeats has been sent. */
    val active: Boolean = true,
    val lastSentAt: Long? = null,
    /** Set by "in 10 minutes" on the notification. */
    val snoozedUntil: Long? = null,
    val createdAt: Long,
) {
    /** One that was already sent goes to the finished tasks, without claiming when it was done. */
    fun asTask() = TaskItem(id = id, title = title, durationMin = 30, energyNeeded = EnergyNeed.MEDIUM, status = if (active || snoozedUntil != null) TaskStatus.OPEN else TaskStatus.DONE,
        createdAt = createdAt, remindAt = at, repeat = repeat, remindedAt = lastSentAt, snoozedUntil = snoozedUntil)
}

/** The total of one day over all apps, straight from the database. */
data class AppDaySum(val day: String, val ms: Long, val opens: Int)

/** The words for one week. The numbers are always worked out again from the entries themselves. */
@Serializable
@Entity(tableName = "insight")
data class Insight(
    /** The Sunday the week starts with, such as 2026-12-27. */
    @PrimaryKey val week: String,
    val text: String,
    /** The facts the words were made from. If they have changed since, the words no longer count. */
    val facts: String,
    val at: Long,
)

@Entity(tableName = "setting")
data class SettingRow(@PrimaryKey val key: String, val value: String)
