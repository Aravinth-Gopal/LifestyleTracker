package com.lifestyletracker.phone

import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import com.lifestyletracker.data.Repeat
import com.lifestyletracker.logic.AlarmRules
import com.lifestyletracker.logic.When
import com.lifestyletracker.ui.AppLock
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId

/** Hands alarms and events to the phone's own Clock and Calendar. This app can't look into either of them. */
object OtherApps {
    fun alarm(at: Long, repeat: Repeat, label: String, zone: ZoneId = ZoneId.systemDefault()): Intent {
        val t = Instant.ofEpochMilli(at).atZone(zone)
        return Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, t.hour).putExtra(AlarmClock.EXTRA_MINUTES, t.minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label).putExtra(AlarmClock.EXTRA_SKIP_UI, true).apply {
                val days = AlarmRules.days(at, repeat, zone)
                if (days.isNotEmpty()) putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, ArrayList(days))
            }
    }

    fun alarmList() = Intent(AlarmClock.ACTION_SHOW_ALARMS)

    /** A new event, filled in but not saved: that happens in the calendar app. With [minutes] null it takes the whole day. */
    fun event(title: String, day: Long, minutes: Int?, repeat: Repeat, zone: ZoneId = ZoneId.systemDefault()): Intent {
        val at = if (repeat == Repeat.WEEKDAYS) When.workday(day, zone) else day
        // Some calendars read whole days in another time zone. Noon is the same date in all of them.
        val start = if (minutes == null) Instant.ofEpochMilli(at).atZone(zone).toLocalDate().atTime(12, 0).atZone(zone).toInstant().toEpochMilli() else at
        return Intent(Intent.ACTION_INSERT, Events.CONTENT_URI)
            .putExtra(Events.TITLE, title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + (minutes ?: 0) * 60_000L)
            .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, minutes == null)
            .apply { when (repeat) { Repeat.NONE -> Unit; Repeat.WEEKDAYS -> putExtra(Events.RRULE, "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"); else -> putExtra(Events.RRULE, "FREQ=${repeat.name}") } }
    }

    /** False when no app on this phone can do it. */
    fun open(c: Context, i: Intent): Boolean = try {
        c.startActivity(i)
        AppLock.expectShortTrip()
        true
    } catch (e: ActivityNotFoundException) { false } catch (e: SecurityException) { false }

    /** When the phone's next alarm rings, whichever app set it. */
    fun nextAlarm(c: Context): Long? = c.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime

    /** Waits a few seconds for the phone to show an alarm at this time. False doesn't prove that there is none. */
    suspend fun sawAlarm(c: Context, at: Long): Boolean {
        repeat(24) { if (AlarmRules.matches(nextAlarm(c), at)) return true; delay(250) }
        return false
    }
}
