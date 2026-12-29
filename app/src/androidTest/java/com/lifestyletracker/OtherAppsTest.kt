package com.lifestyletracker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lifestyletracker.data.Repeat
import com.lifestyletracker.phone.OtherApps
import com.lifestyletracker.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Runs inside the separate "Lifestyle DEV" app, never inside the app that holds the user's data. */
@RunWith(AndroidJUnit4::class)
class OtherAppsTest {
    private val c: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val zone = ZoneId.of("Asia/Kolkata")
    private val alarms = c.getSystemService(AlarmManager::class.java)
    private val mine = PendingIntent.getActivity(c, 991, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    private fun ms(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()

    @Before fun isDevApp() = assertTrue(c.packageName.endsWith(".dev"))
    @After fun clean() = alarms.cancel(mine)

    @Test fun anAlarmCarriesTheTimeTheNameAndTheDays() {
        val once = OtherApps.alarm(ms("2026-12-29T06:30"), Repeat.NONE, "Wake up", zone)
        assertEquals(AlarmClock.ACTION_SET_ALARM, once.action)
        assertEquals(6, once.getIntExtra(AlarmClock.EXTRA_HOUR, -1)); assertEquals(30, once.getIntExtra(AlarmClock.EXTRA_MINUTES, -1))
        assertEquals("Wake up", once.getStringExtra(AlarmClock.EXTRA_MESSAGE)); assertTrue(once.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false))
        assertFalse("without days it rings once", once.hasExtra(AlarmClock.EXTRA_DAYS))
        assertEquals((1..7).toList(), OtherApps.alarm(ms("2026-12-29T07:00"), Repeat.DAILY, "x", zone).getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS)!!.toList())
        assertEquals("Friday", listOf(6), OtherApps.alarm(ms("2027-01-01T07:00"), Repeat.WEEKLY, "x", zone).getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS)!!.toList())
    }

    @Test fun anEventCarriesItsTimeAndLength() {
        val e = OtherApps.event("Dentist", ms("2026-12-29T17:00"), 90, Repeat.NONE, zone)
        assertEquals(Intent.ACTION_INSERT, e.action); assertEquals(CalendarContract.Events.CONTENT_URI, e.data)
        assertEquals("Dentist", e.getStringExtra(CalendarContract.Events.TITLE)); assertFalse(e.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true))
        assertEquals(ms("2026-12-29T17:00"), e.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0)); assertEquals(ms("2026-12-29T18:30"), e.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, 0))
        assertEquals("FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", OtherApps.event("x", 0, 60, Repeat.WEEKDAYS, zone).getStringExtra(CalendarContract.Events.RRULE))
        assertNull(e.getStringExtra(CalendarContract.Events.RRULE)); assertEquals("FREQ=WEEKLY", OtherApps.event("x", 0, 60, Repeat.WEEKLY, zone).getStringExtra(CalendarContract.Events.RRULE))
    }

    @Test fun aWholeDayStaysOnTheSameDateInEveryTimeZone() {
        // Said at 10 in the evening for the 14th: read in world time, 10 pm would still be the 14th, but an early hour would be the 13th.
        for (at in listOf("2027-01-14T00:30", "2027-01-14T10:00", "2027-01-14T23:30")) {
            val e = OtherApps.event("Wedding", ms(at), null, Repeat.NONE, zone)
            assertTrue(e.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false))
            for (extra in listOf(CalendarContract.EXTRA_EVENT_BEGIN_TIME, CalendarContract.EXTRA_EVENT_END_TIME)) for (z in listOf(zone, ZoneOffset.UTC))
                assertEquals("$at $extra $z", "2027-01-14", Instant.ofEpochMilli(e.getLongExtra(extra, 0)).atZone(z).toLocalDate().toString())
        }
    }

    @Test fun itSeesAlarmsOfOtherAppsAndNoticesWhenOneIsMissing() = runBlocking {
        val at = System.currentTimeMillis() / 60_000 * 60_000 + 20 * 60_000L
        val before = OtherApps.nextAlarm(c)
        assertFalse("nothing is set for that time yet", OtherApps.sawAlarm(c, at))
        alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, null), mine)
        assertTrue(OtherApps.sawAlarm(c, at)); assertEquals(at, OtherApps.nextAlarm(c))
        assertFalse("an alarm at another time doesn't count", OtherApps.sawAlarm(c, at + 5 * 60_000L))
        alarms.cancel(mine); Thread.sleep(500)
        assertEquals(before, OtherApps.nextAlarm(c))
    }

    @Test fun aMissingAppGivesAClearAnswer() {
        val activity = InstrumentationRegistry.getInstrumentation().startActivitySync(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try { assertFalse(OtherApps.open(activity, Intent("com.example.nobody.can.do.this", Uri.parse("nobody:here")))) } finally { activity.finish() }
    }

    @Test fun thePermissionForAlarmsIsThereAndNoneForTheCalendar() {
        val asked = c.packageManager.getPackageInfo(c.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions!!.toList()
        assertTrue("com.android.alarm.permission.SET_ALARM" in asked); assertFalse(asked.any { "CALENDAR" in it })
        assertEquals(android.content.pm.PackageManager.PERMISSION_GRANTED, c.checkSelfPermission("com.android.alarm.permission.SET_ALARM"))
    }
}
