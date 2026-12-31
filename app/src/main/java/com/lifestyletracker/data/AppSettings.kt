package com.lifestyletracker.data

import kotlinx.serialization.Serializable

@Serializable
data class CheckInSlot(val minuteOfDay: Int, val enabled: Boolean = true, val review: Boolean = false)

@Serializable
data class MusicTrack(val uri: String, val name: String)

enum class ThemeChoice { SYSTEM, LIGHT, DARK }

/** Everything the user can change. New fields must have a default, so older saved settings still load. */
@Serializable
data class AppSettings(
    // On/off switches
    val checkInsOn: Boolean = true,
    val followUpsOn: Boolean = true,
    val tasksOn: Boolean = true,
    val taskOffersOn: Boolean = true,
    val napsOn: Boolean = true,
    val napOffersOn: Boolean = true,
    val foodOn: Boolean = true,
    val notesOn: Boolean = true,
    val photosOn: Boolean = true,
    val appLockOn: Boolean = true,

    // Check-ins
    val slots: List<CheckInSlot> = listOf(
        CheckInSlot(11 * 60),
        CheckInSlot(15 * 60),
        CheckInSlot(19 * 60),
        CheckInSlot(23 * 60, review = true),
    ),

    // Home
    val quotesOn: Boolean = true,
    /** The user's own lines, one each. They take turns with the built-in ones. */
    val ownQuotes: List<String> = emptyList(),
    val feelingsOn: Boolean = true,
    val goalsOn: Boolean = true,
    val goalIdeasHidden: Boolean = false,
    val tipsOn: Boolean = true,
    val waterOn: Boolean = true,
    val waterHours: Int = 3,
    val waterHiddenUntil: Long = 0,
    val walkHintOn: Boolean = true,
    /** This many steps within an hour count as a lot. */
    val walkSteps: Int = 3000,
    val walkHiddenUntil: Long = 0,

    // Interruption limits
    val quietStartMin: Int = 60,
    val quietEndMin: Int = 9 * 60,
    val minGapMin: Int = 45,
    val maxPromptsPerDay: Int = 8,
    /** How long a prompt waits for an answer before it counts as ignored. */
    val promptWaitMin: Int = 90,
    val dayStartMin: Int = 4 * 60,

    // Tasks and naps
    val taskOfferEnergy: Int = 4,
    val laterHours: Int = 3,
    val napOfferEnergy: Int = 2,
    val napOptions: List<Int> = listOf(10, 20, 30),
    val napFadeSec: Int = 30,
    val snoozeMin: Int = 5,
    val alarmRingMin: Int = 10,
    /** Do Not Disturb during naps, once Android allows it. Alarms still ring. */
    val napQuiet: Boolean = true,
    val napQuietAsked: Boolean = false,

    // Drinks. Caffeine figures are rough estimates that the user can edit.
    val teaMl: Int = 150,
    val teaMg: Int = 35,
    val coffeeMl: Int = 150,
    val coffeeMg: Int = 80,
    val waterMl: Int = 250,

    // Phone use. Off until the user turns them on, because they need special permissions.
    val sessionsOn: Boolean = false,
    val reportOn: Boolean = false,
    val bubbleOn: Boolean = false,
    val watched: List<String> = listOf("com.instagram.android", "com.whatsapp", "com.snapchat.android"),
    val sessionAskMin: Int = 10,
    val sessionRepeatMin: Int = 5,
    val sessionEndMin: Int = 5,
    val sessionInQuietHours: Boolean = false,
    val reportMin: Int = 23 * 60 + 30,
    val bubbleHideInGames: Boolean = true,
    val bubbleHideInFullScreen: Boolean = true,

    // Health. Off until the user connects Health Connect.
    val stepsOn: Boolean = false,
    val sleepOn: Boolean = false,
    val heartOn: Boolean = false,
    val vitalsOn: Boolean = false,
    val watchNapsOn: Boolean = true,
    val stepGoal: Int = 8000,
    val stepReminderOn: Boolean = true,
    val stepReminderMin: Int = 20 * 60,
    val stepReminderPercent: Int = 70,
    /** After this many hours without new watch data, say that the number may be behind. */
    val healthLateHours: Int = 2,
    /** The 24-hour delay check: when it ends, and what each look found (times only, no heart rate). */
    val heartLooksUntil: Long = 0,
    val heartLooks: String = "",

    // Voice notes
    val voiceOn: Boolean = true,
    val voiceMaxMin: Int = 10,
    /** The name of the chosen SpeechModel, or null while none is chosen. */
    val speechModel: String? = null,
    /** Delete recordings after this many days. 0 means keep them. Notes and texts always stay. */
    val audioKeepDays: Int = 0,
    /** Let the AI make notes neat without being asked. The original always stays. */
    val tidyVoice: Boolean = true,
    val tidyTyped: Boolean = false,
    val longWhenCharging: Boolean = true,
    /** Look for tasks, reminders and activities in new notes. They are only added after a tap. */
    val suggestOn: Boolean = true,
    /** Alarms are sent to the phone's Clock app, events to its calendar app. */
    val alarmsOn: Boolean = true,
    val calendarOn: Boolean = true,
    val remindersOn: Boolean = true,
    val reminderSnoozeMin: Int = 10,
    /** Used when a day is said without a time. */
    val reminderDefaultMin: Int = 10 * 60,
    /** A recording from this length on, or as many words typed, counts as long. */
    val longFromMin: Int = 3,
    /** Switched off by itself when the graphics chip fails and the main chip works. */
    val aiGraphics: Boolean = true,

    // Weekly insight
    val insightOn: Boolean = true,
    val insightMin: Int = 20 * 60,
    /** Let the AI put the finished numbers into words. */
    val insightWords: Boolean = true,
    val linksOn: Boolean = true,
    /** Sleep within this range counts as good. */
    val sleepGoodFromMin: Int = 7 * 60,
    val sleepGoodToMin: Int = 9 * 60,
    val lateCaffeineMin: Int = 17 * 60,
    val insightSentWeek: String = "",
    val insightSeenWeek: String = "",

    // App
    val theme: ThemeChoice = ThemeChoice.SYSTEM,
    val palette: com.lifestyletracker.logic.Palette = com.lifestyletracker.logic.Palette.STONE,
    val lockAfterMin: Int = 1,

    // Remembered choices
    val tracks: List<MusicTrack> = emptyList(),
    val lastTrackUri: String? = null,
    val pausedUntil: Long = 0,
    val lessOftenAskedAt: Long = 0,
    val batteryGuideDone: Boolean = false,
    val welcomeDone: Boolean = false,
    val phoneCardDone: Boolean = false,
    val healthCardDone: Boolean = false,
    val healthGuideDone: Boolean = false,
    val stepGoalChosen: Boolean = false,
    /** Which version of the reader has already loaded the past 30 days. */
    val healthFillVersion: Int = 0,
    val bubbleHidden: Boolean = false,
    val lastReportDay: String = "",
    val bubbleX: Int = -1,
    val bubbleY: Int = -1,
) {
    val bubbleShown get() = bubbleOn && notesOn && !bubbleHidden
    val healthOn get() = stepsOn || sleepOn || heartOn || vitalsOn
}
