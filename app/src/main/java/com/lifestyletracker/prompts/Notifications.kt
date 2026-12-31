package com.lifestyletracker.prompts

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import com.lifestyletracker.R
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.Goal
import com.lifestyletracker.data.GoalKind
import com.lifestyletracker.data.TaskItem
import com.lifestyletracker.nap.AlarmActivity
import com.lifestyletracker.phone.PhoneService
import com.lifestyletracker.ui.CheckInActivity
import com.lifestyletracker.ui.MainActivity
import com.lifestyletracker.ui.minutesText
import com.lifestyletracker.voice.VoiceActivity
import com.lifestyletracker.voice.VoiceService

object Notifications {
    private const val CHECK_IN = "check_in"
    private const val TASKS = "tasks"
    private const val NAP = "nap_running"
    private const val ALARM = "nap_alarm"
    private const val ALARM_BACKUP = "nap_alarm_backup"
    private const val PHONE = "phone_running"
    private const val APPS = "app_questions"
    private const val REPORT = "report"
    private const val STEPS = "steps"
    private const val VOICE = "voice_recording"
    private const val WORK = "note_work"
    private const val REMINDERS = "reminders"
    private const val GOALS = "goals"
    private const val FOUND = "found_in_notes"
    private const val WEEK = "week"
    const val ID_CHECK_IN = 10
    const val ID_TASK = 11
    const val ID_NAP = 20
    const val ID_ALARM = 21
    const val ID_PHONE = 30
    const val ID_ASK = 31
    const val ID_REPORT = 32
    const val ID_STEPS = 40
    const val ID_VOICE = 50
    const val ID_WORK = 51
    const val ID_FOUND = 52
    const val ID_WEEK = 53
    const val ID_REMINDER = 60
    const val ID_GOAL = 61
    /** The ones whose sound the user may want to choose, with a plain name. */
    val SOUNDS = listOf(CHECK_IN to "Check-ins", REMINDERS to "Reminders", GOALS to "Goals", APPS to "App questions", TASKS to "Task follow-ups")

    fun manager(c: Context): NotificationManager = c.getSystemService(NotificationManager::class.java)

    fun allowed(c: Context) =
        c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
            manager(c).areNotificationsEnabled()

    fun createChannels(c: Context) {
        fun channel(id: String, name: String, importance: Int, block: NotificationChannel.() -> Unit = {}) =
            NotificationChannel(id, name, importance).apply {
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                block()
            }
        manager(c).createNotificationChannels(listOf(
            channel(CHECK_IN, "Check-ins", NotificationManager.IMPORTANCE_HIGH),
            channel(APPS, "App questions", NotificationManager.IMPORTANCE_HIGH),
            channel(STEPS, "Evening step reminder", NotificationManager.IMPORTANCE_DEFAULT),
            channel(REPORT, "End-of-day report", NotificationManager.IMPORTANCE_LOW),
            channel(VOICE, "Recording a voice note", NotificationManager.IMPORTANCE_LOW),
            channel(WORK, "Working on your notes", NotificationManager.IMPORTANCE_MIN),
            channel(REMINDERS, "Your reminders", NotificationManager.IMPORTANCE_HIGH),
            channel(GOALS, "Your goals", NotificationManager.IMPORTANCE_HIGH),
            channel(FOUND, "Suggestions from your notes", NotificationManager.IMPORTANCE_LOW),
            channel(WEEK, "Your week", NotificationManager.IMPORTANCE_DEFAULT),
            channel(PHONE, "App watching and floating button", NotificationManager.IMPORTANCE_MIN),
            channel(TASKS, "Task follow-ups", NotificationManager.IMPORTANCE_DEFAULT),
            channel(NAP, "Nap in progress", NotificationManager.IMPORTANCE_LOW),
            // Silent, because the app plays the alarm sound itself on the alarm volume.
            channel(ALARM, "Nap alarm", NotificationManager.IMPORTANCE_HIGH) { setSound(null, null) },
            channel(ALARM_BACKUP, "Nap alarm (backup)", NotificationManager.IMPORTANCE_HIGH) {
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
                )
                enableVibration(true)
            },
        ))
    }

    /** What strangers see on the lock screen: that the app wants something, and nothing else. */
    private fun publicVersion(c: Context, channel: String, text: String): Notification =
        Notification.Builder(c, channel).setSmallIcon(R.drawable.ic_check)
            .setContentTitle(c.getString(R.string.app_name)).setContentText(text).build()

    fun screen(c: Context, intent: Intent, id: String): PendingIntent = PendingIntent.getActivity(
        c, 0, intent.setData(Uri.parse("lifestyle://open/$id")),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun action(c: Context, label: String, action: String, ref: String? = null) = Notification.Action.Builder(
        null, label,
        PendingIntent.getBroadcast(
            c, 0, ActionReceiver.intent(c, action, ref), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ),
    ).build()

    fun checkIn(c: Context, promptId: String, review: Boolean, waitMs: Long, turn: Int) {
        val lines = if (review) listOf("Day's nearly done. How did it really go?", "Closing time. Quick look back?")
        else listOf("What are you up to?", "Quick check: still on course?", "Twenty seconds. What's happening?", "Status report, please. A short one.")
        val open = Intent(c, CheckInActivity::class.java).putExtra(CheckInActivity.PROMPT_ID, promptId)
            .putExtra(CheckInActivity.REVIEW, review)
        val n = Notification.Builder(c, CHECK_IN)
            .setSmallIcon(R.drawable.ic_check)
            .setContentTitle(if (review) "Review of the day" else "Check-in")
            .setContentText(lines[Math.floorMod(turn, lines.size)])
            .setContentIntent(screen(c, open, "checkin/$promptId"))
            .setAutoCancel(true).setTimeoutAfter(waitMs)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(c, CHECK_IN, "Time for a quick check-in"))
            .addAction(action(c, "Pause 1 hour", ActionReceiver.PAUSE_HOUR))
            .addAction(action(c, "Pause until tomorrow", ActionReceiver.PAUSE_TOMORROW))
            .build()
        manager(c).notify(ID_CHECK_IN, n)
    }

    fun taskDone(c: Context, task: TaskItem, waitMs: Long) {
        val n = Notification.Builder(c, TASKS)
            .setSmallIcon(R.drawable.ic_task)
            .setContentTitle("Time's up. Is it done?")
            .setContentText(task.title)
            .setContentIntent(screen(c, Intent(c, MainActivity::class.java), "main"))
            .setAutoCancel(true).setTimeoutAfter(waitMs)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(c, TASKS, "A quick question"))
            .addAction(action(c, "Done", ActionReceiver.TASK_DONE, task.id))
            .addAction(action(c, "More time", ActionReceiver.TASK_MORE, task.id))
            .addAction(action(c, "Pause 1 hour", ActionReceiver.PAUSE_HOUR))
            .build()
        manager(c).notify(task.id, ID_TASK, n)
    }

    fun cancelTask(c: Context, taskId: String) = manager(c).cancel(taskId, ID_TASK)

    fun reminder(c: Context, r: TaskItem, dueAt: Long, now: Long, snoozeMin: Int) {
        val late = now - dueAt > 5 * 60_000L
        manager(c).notify(r.id, ID_REMINDER, Notification.Builder(c, REMINDERS).setSmallIcon(R.drawable.ic_check)
            .setContentTitle(r.title).setContentText(if (late) "This was for ${com.lifestyletracker.ui.dateAndClock(dueAt)}. Your phone was off or busy." else "Your reminder for ${com.lifestyletracker.ui.clock(dueAt)}")
            .setCategory(Notification.CATEGORY_REMINDER).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(c, REMINDERS, "A reminder you set"))
            .setContentIntent(screen(c, Intent(c, MainActivity::class.java).putExtra(MainActivity.TASKS, true), "reminders"))
            .addAction(action(c, "Done", ActionReceiver.REMINDER_DONE, r.id)).addAction(action(c, "In $snoozeMin min", ActionReceiver.REMINDER_LATER, r.id)).build())
    }

    fun goal(c: Context, g: Goal) {
        val open = screen(c, Intent(c, MainActivity::class.java).putExtra(MainActivity.PAGE, com.lifestyletracker.ui.Screen.GOALS.name), "goals")
        val n = Notification.Builder(c, GOALS).setSmallIcon(R.drawable.ic_goal).setContentTitle(g.title)
            .setContentText(if (g.kind == GoalKind.YES_NO) (if (g.weekly) "Did you do it this week?" else "Did you do it today?") else "How many ${g.unit.ifEmpty { "today" }}? Tap to add it.")
            .setCategory(Notification.CATEGORY_REMINDER).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(publicVersion(c, GOALS, "A question about one of your goals")).setContentIntent(open)
        if (g.kind == GoalKind.YES_NO) n.addAction(action(c, "Yes", ActionReceiver.GOAL_YES, g.id)).addAction(action(c, "Not this time", ActionReceiver.GOAL_NO, g.id))
        manager(c).notify(g.id, ID_GOAL, n.build())
    }

    fun week(c: Context, text: String) = manager(c).notify(ID_WEEK, Notification.Builder(c, WEEK).setSmallIcon(R.drawable.ic_today)
        .setContentTitle("Your week is ready").setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
        .setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(publicVersion(c, WEEK, "Your weekly look back is ready"))
        .setContentIntent(screen(c, Intent(c, MainActivity::class.java).putExtra(MainActivity.WEEK, true), "week")).build())

    fun found(c: Context, n: Int) = manager(c).notify(ID_FOUND, Notification.Builder(c, FOUND).setSmallIcon(R.drawable.ic_note)
        .setContentTitle(if (n == 1) "I found something in your note" else "I found $n things in your note").setContentText("Have a look and tap Add if it's right.")
        .setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(publicVersion(c, FOUND, "Your note is ready"))
        .setContentIntent(screen(c, Intent(c, MainActivity::class.java).putExtra(MainActivity.NOTES, true), "notes")).build())

    fun working(c: Context, title: String): Notification = Notification.Builder(c, WORK).setSmallIcon(R.drawable.ic_note)
        .setContentTitle(title).setContentText("This happens on your phone, without internet.")
        .setOngoing(true).setContentIntent(screen(c, Intent(c, MainActivity::class.java), "main")).build()

    fun recording(c: Context): Notification {
        fun button(label: String, what: String) = Notification.Action.Builder(null, label, PendingIntent.getService(c, 0, VoiceService.intent(c, what), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()
        return Notification.Builder(c, VOICE).setSmallIcon(R.drawable.ic_mic).setContentTitle("Recording a voice note")
            .setUsesChronometer(true).setWhen(System.currentTimeMillis()).setShowWhen(true).setOngoing(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(screen(c, Intent(c, VoiceActivity::class.java), "voice"))
            .addAction(button("Stop and save", VoiceService.SAVE)).build()
    }

    fun napRunning(c: Context, text: String): Notification = Notification.Builder(c, NAP)
        .setSmallIcon(R.drawable.ic_moon).setContentTitle("Nap time").setContentText(text)
        .setOngoing(true).setContentIntent(screen(c, Intent(c, MainActivity::class.java), "main"))
        .addAction(action(c, "End nap", ActionReceiver.END_NAP)).build()

    fun napAlarm(c: Context, napId: String, backup: Boolean = false): Notification {
        val open = screen(c, AlarmActivity.intent(c, napId), "alarm/$napId")
        return Notification.Builder(c, if (backup) ALARM_BACKUP else ALARM)
            .setSmallIcon(R.drawable.ic_moon).setContentTitle("Time to wake up")
            .setContentText("Tap to stop the alarm")
            .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(!backup).setContentIntent(open).setFullScreenIntent(open, true)
            .addAction(action(c, "Stop", ActionReceiver.END_NAP)).build()
            .apply { if (backup) flags = flags or Notification.FLAG_INSISTENT }
    }

    fun test(c: Context) = manager(c).notify(ID_CHECK_IN, Notification.Builder(c, CHECK_IN).setSmallIcon(R.drawable.ic_check)
        .setContentTitle("It works").setContentText("Test received at ${com.lifestyletracker.ui.clock(System.currentTimeMillis())}.")
        .setAutoCancel(true).build())

    fun napMissed(c: Context) {
        manager(c).notify(ID_ALARM, Notification.Builder(c, TASKS).setSmallIcon(R.drawable.ic_moon)
            .setContentTitle("Your nap alarm was missed").setContentText("The phone was restarting when it should have rung.")
            .setAutoCancel(true).build())
    }

    private fun phonePage(c: Context) = screen(c, Intent(c, MainActivity::class.java).putExtra(MainActivity.PHONE_USE, true), "phone")

    /** Android insists on this one while apps are watched or the bubble is on. */
    fun phoneRunning(c: Context, s: AppSettings?): Notification = Notification.Builder(c, PHONE)
        .setSmallIcon(R.drawable.ic_check)
        .setContentTitle(when {
            s == null -> "Running"
            s.sessionsOn && s.bubbleShown -> "App questions and floating button are on"
            s.sessionsOn -> "App questions are on"
            else -> "Floating button is on"
        })
        .setContentText("Tap to change").setOngoing(true).setShowWhen(false)
        .setVisibility(Notification.VISIBILITY_SECRET).setContentIntent(phonePage(c)).build()

    /** Used when the question can't be shown as a card over the app. */
    fun askUseful(c: Context, pkg: String, app: String, minutes: Long) {
        val home = PendingIntent.getActivity(c, 0, PhoneService.homeIntent(), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager(c).notify(ID_ASK, Notification.Builder(c, APPS).setSmallIcon(R.drawable.ic_check)
            .setContentTitle("Are you doing something useful?").setContentText("$app: $minutes minute${if (minutes == 1L) "" else "s"} so far")
            .setAutoCancel(true).setContentIntent(phonePage(c)).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(c, APPS, "A quick question"))
            .addAction(action(c, "Yes", ActionReceiver.APP_USEFUL, pkg))
            .addAction(Notification.Action.Builder(null, "Close it", home).build())
            .addAction(action(c, "Carry on", ActionReceiver.APP_CARRY_ON, pkg)).build())
    }

    fun report(c: Context, totalMs: Long, apps: Int) = manager(c).notify(ID_REPORT, Notification.Builder(c, REPORT)
        .setSmallIcon(R.drawable.ic_today).setContentTitle("Your phone day")
        .setContentText("${minutesText((totalMs / 60_000).toInt())} in $apps app${if (apps == 1) "" else "s"}. Tap for the list.")
        .setAutoCancel(true).setContentIntent(phonePage(c)).setVisibility(Notification.VISIBILITY_PRIVATE)
        .setPublicVersion(publicVersion(c, REPORT, "Your daily report is ready")).build())

    fun steps(c: Context, steps: Int, goal: Int, updatedAt: Long?, late: Boolean) {
        val n = java.text.NumberFormat.getIntegerInstance()
        val text = "${n.format(steps)} of ${n.format(goal)}. A short walk could finish it." +
            if (late && updatedAt != null) " Last update from your watch or phone: ${com.lifestyletracker.ui.clock(updatedAt)}, so you may already be there." else ""
        manager(c).notify(ID_STEPS, Notification.Builder(c, STEPS).setSmallIcon(R.drawable.ic_steps)
            .setContentTitle("${n.format(goal - steps)} steps to go").setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(screen(c, Intent(c, MainActivity::class.java).putExtra(MainActivity.HEALTH, true), "health"))
            .setPublicVersion(publicVersion(c, STEPS, "A small evening reminder")).build())
    }
}
