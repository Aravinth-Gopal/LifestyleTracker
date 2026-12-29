package com.lifestyletracker.logic

import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.PromptKind
import com.lifestyletracker.data.PromptLog
import com.lifestyletracker.data.PromptStatus
import java.time.ZoneId

sealed interface Decision {
    data object Send : Decision
    data class Wait(val until: Long) : Decision
    data class Skip(val why: String) : Decision
}

/** Decides whether the app may interrupt the user right now. */
object PromptPolicy {
    private const val MIN = 60_000L
    private const val CHECK_IN_MAX_LATE = 60 * MIN
    private const val TASK_MAX_LATE = 6 * 60 * MIN
    private const val STEPS_MAX_LATE = 90 * MIN
    private const val AFTER_NAP = 5 * MIN

    fun decide(
        kind: PromptKind,
        scheduledAt: Long,
        now: Long,
        s: AppSettings,
        recent: List<PromptLog>,
        napEndsAt: Long?,
        zone: ZoneId,
    ): Decision {
        val on = when (kind) {
            PromptKind.CHECK_IN -> s.checkInsOn
            PromptKind.TASK_DONE -> s.tasksOn
            PromptKind.STEPS -> s.stepsOn && s.stepReminderOn
        }
        if (!on) return Decision.Skip("feature is off")
        val maxLate = when (kind) {
            PromptKind.CHECK_IN -> CHECK_IN_MAX_LATE
            PromptKind.TASK_DONE -> TASK_MAX_LATE
            PromptKind.STEPS -> STEPS_MAX_LATE
        }
        if (now - scheduledAt > maxLate) return Decision.Skip("too late to be useful")

        val (dayStart, _) = DayClock.rangeOf(now, s.dayStartMin, zone)
        if (recent.count { it.sentAt in dayStart..now } >= s.maxPromptsPerDay) return Decision.Skip("daily limit reached")

        // Of all the reasons to wait, the longest one wins.
        var until = now
        if (s.pausedUntil > now) until = maxOf(until, s.pausedUntil)
        if (DayClock.isWithin(DayClock.minuteOfDay(now, zone), s.quietStartMin, s.quietEndMin)) {
            until = maxOf(until, DayClock.next(s.quietEndMin, now, zone))
        }
        if (napEndsAt != null && napEndsAt + AFTER_NAP > now) until = maxOf(until, napEndsAt + AFTER_NAP)
        recent.filter { it.sentAt <= now }.maxOfOrNull { it.sentAt }?.let { until = maxOf(until, it + s.minGapMin * MIN) }

        return when {
            until <= now -> Decision.Send
            until - scheduledAt > maxLate -> Decision.Skip("the wait would be too long")
            else -> Decision.Wait(until)
        }
    }

    fun isIgnored(p: PromptLog, now: Long) = p.status == PromptStatus.SENT && p.expiresAt <= now

    /** True when at least 5 of the last 8 finished prompts were ignored, and we haven't asked for a week. */
    fun shouldOfferLessOften(prompts: List<PromptLog>, s: AppSettings, now: Long): Boolean {
        if (now - s.lessOftenAskedAt < 7 * 24 * 60 * MIN) return false
        val finished = prompts
            .filter { it.sentAt > s.lessOftenAskedAt && (it.status == PromptStatus.ANSWERED || isIgnored(it, now)) }
            .sortedByDescending { it.sentAt }.take(8)
        return finished.count { isIgnored(it, now) } >= 5
    }

    /** "Less often": keep every second check-in that is on, and always keep the review of the day. */
    fun fewerCheckIns(s: AppSettings): AppSettings {
        var position = -1
        return s.copy(slots = s.slots.map { slot ->
            if (!slot.enabled || slot.review) slot
            else { position++; if (position % 2 == 0) slot.copy(enabled = false) else slot }
        })
    }
}
