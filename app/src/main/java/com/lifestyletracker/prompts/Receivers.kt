package com.lifestyletracker.prompts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import com.lifestyletracker.ai.NoteWork
import com.lifestyletracker.app
import com.lifestyletracker.data.IntakeType
import com.lifestyletracker.health.HealthReader
import com.lifestyletracker.nap.NapController
import com.lifestyletracker.nap.NapService
import com.lifestyletracker.phone.PhoneService
import com.lifestyletracker.phone.PhoneUsage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lets a receiver finish database work before Android puts the app back to sleep. */
private fun BroadcastReceiver.work(c: Context, block: suspend () -> Unit) {
    val result = goAsync()
    c.app.scope.launch {
        try {
            block()
        } catch (e: Exception) {
            Log.e("LifestyleTracker", "Background work failed: ${e.javaClass.simpleName}")
        } finally {
            result.finish()
        }
    }
}

/** Called by the alarms that [Scheduler] sets. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val at = i.getLongExtra(AT, 0)
        when (i.action) {
            // Ring first, without waiting for the database.
            NAP -> { NapController.loud(c); NapService.ring(c, i.getStringExtra(ID).orEmpty()) }
            CHECK_IN -> work(c) {
                Scheduler.checkIns(c, c.app.repo.settings())
                PromptEngine.checkIn(c, at, i.getBooleanExtra(REVIEW, false))
            }
            TEST -> Notifications.test(c)
            HEALTH -> work(c) {
                Scheduler.health(c, c.app.repo.settings())
                HealthReader.refresh(c)
                PromptEngine.steps(c, at)
            }
            REPORT -> work(c) {
                Scheduler.report(c, c.app.repo.settings())
                PhoneUsage.sendReport(c, at)
            }
            HEART_LOOK -> work(c) { Scheduler.heartLook(c, c.app.repo.settings()); HealthReader.look(c) }
            INSIGHT -> work(c) { Scheduler.insight(c, c.app.repo.settings()); NoteWork.week(c) }
            GOAL -> work(c) { GoalBook.ask(c, i.getStringExtra(ID).orEmpty()) }
            REMINDER -> work(c) { Reminders.fire(c, i.getStringExtra(ID).orEmpty()) }
            TASK -> work(c) { PromptEngine.taskEnd(c, i.getStringExtra(ID).orEmpty(), at) }
        }
    }

    companion object {
        const val CHECK_IN = "check-in"
        const val TASK = "task"
        const val REMINDER = "reminder"
        const val INSIGHT = "insight"
        const val GOAL = "goal"
        const val HEART_LOOK = "heart-look"
        const val NAP = "nap"
        const val TEST = "test"
        const val REPORT = "report"
        const val HEALTH = "health"
        const val AT = "at"
        const val ID = "id"
        const val REVIEW = "review"
    }
}

/** Restores every schedule after a restart, an app update, or a clock or time zone change. */
class SystemReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val action = i.action
        if (action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED)) return
        work(c) {
            Scheduler.rescheduleAll(c)
            if (action == Intent.ACTION_BOOT_COMPLETED) {
                NapController.closeMissedNap(c)
                PromptEngine.catchUp(c)
                PhoneUsage.saveRecentDays(c)
            }
        }
    }
}

/** Buttons in notifications and on the home screen widget. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val ref = i.getStringExtra(REF).orEmpty()
        work(c) {
            val repo = c.app.repo
            when (i.action) {
                PAUSE_HOUR, PAUSE_TOMORROW -> {
                    pause(c, i.action == PAUSE_TOMORROW)
                    toast(c, if (i.action == PAUSE_HOUR) "Quiet for an hour." else "Quiet until tomorrow.")
                }
                TASK_DONE -> { TaskActions.done(c, ref); toast(c, "Done. Nicely finished.") }
                GOAL_YES -> { GoalBook.answer(c, ref, 1); toast(c, "Well done.") }
                GOAL_NO -> { GoalBook.answer(c, ref, 0); toast(c, "That's fine. There's always a next time.") }
                TASK_MORE -> { TaskActions.moreTime(c, ref); toast(c, "Fine. I'll ask again later.") }
                END_NAP -> NapController.end(c)
                REMINDER_DONE -> { TaskActions.done(c, ref); toast(c, "Done.") }
                REMINDER_LATER -> { val min = Reminders.snooze(c, ref); toast(c, "I'll remind you again in $min min.") }
                APP_USEFUL -> withContext(Dispatchers.Main) { PhoneService.running?.answerUseful(ref) }
                APP_CARRY_ON -> withContext(Dispatchers.Main) { PhoneService.running?.answerCarryOn(ref) }
                LOG_DRINK -> {
                    val type = IntakeType.valueOf(ref)
                    val name = type.name.lowercase()
                    val now = System.currentTimeMillis()
                    when {
                        !repo.settings().foodOn -> toast(c, "Food and drinks are turned off in Settings.")
                        // A double tap by accident shouldn't count as two cups.
                        now - (repo.dao.lastIntakeAt(type) ?: 0) < 3_000 -> toast(c, "Already logged that $name.")
                        else -> { repo.logDrink(type, now); toast(c, "Logged one $name.") }
                    }
                }
            }
        }
    }

    private suspend fun toast(c: Context, text: String) = withContext(Dispatchers.Main) {
        Toast.makeText(c.applicationContext, text, Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val PAUSE_HOUR = "pause-hour"
        const val PAUSE_TOMORROW = "pause-tomorrow"
        const val TASK_DONE = "task-done"
        const val TASK_MORE = "task-more"
        const val GOAL_YES = "goal-yes"
        const val GOAL_NO = "goal-no"
        const val END_NAP = "end-nap"
        const val REMINDER_DONE = "reminder-done"
        const val REMINDER_LATER = "reminder-later"
        const val LOG_DRINK = "log-drink"
        const val APP_USEFUL = "app-useful"
        const val APP_CARRY_ON = "app-carry-on"
        private const val REF = "ref"

        fun intent(c: Context, action: String, ref: String? = null): Intent =
            Intent(c, ActionReceiver::class.java).setAction(action).putExtra(REF, ref)
                .setData(Uri.parse("lifestyle://action/$action/${ref.orEmpty()}"))

        suspend fun pause(c: Context, untilTomorrow: Boolean) {
            c.app.repo.pause(untilTomorrow)
            // A prompt that was cleared by pausing wasn't ignored, so don't hold it against anyone.
            c.app.repo.openCheckInPrompt()?.let { c.app.repo.dao.save(it.copy(expiresAt = Long.MAX_VALUE)) }
            Notifications.manager(c).cancel(Notifications.ID_CHECK_IN)
        }
    }
}
