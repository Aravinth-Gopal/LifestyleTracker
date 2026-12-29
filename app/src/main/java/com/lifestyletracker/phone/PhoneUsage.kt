package com.lifestyletracker.phone

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Process
import com.lifestyletracker.app
import com.lifestyletracker.data.AppDay
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.PhoneDay
import com.lifestyletracker.logic.AppTotal
import com.lifestyletracker.logic.DailyUsage
import com.lifestyletracker.logic.DayClock
import com.lifestyletracker.logic.UseEvent
import com.lifestyletracker.logic.UseKind
import com.lifestyletracker.prompts.Notifications
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

data class AppChoice(val pkg: String, val label: String)

/** Reads Android's list of which app was in front and when. It never sees what's inside an app. */
object PhoneUsage {
    private const val HOUR = 3_600_000L
    private val saving = Mutex()

    /** Small system windows that cover an app for a moment. */
    val seeThrough = setOf("android", "com.android.systemui", "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.samsung.android.permissioncontroller", "com.samsung.android.biometrics.app.setting")

    fun allowed(c: Context): Boolean = c.getSystemService(AppOpsManager::class.java)
        .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED

    /** Android keeps these details for a few days only. Returns nothing without permission. */
    fun events(c: Context, from: Long, to: Long): List<UseEvent> {
        if (!allowed(c)) return emptyList()
        val raw = c.getSystemService(UsageStatsManager::class.java).queryEvents(from, to) ?: return emptyList()
        val e = UsageEvents.Event()
        return buildList {
            while (raw.getNextEvent(e)) {
                val kind = when (e.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> UseKind.OPENED
                    UsageEvents.Event.ACTIVITY_PAUSED -> UseKind.PAUSED
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.KEYGUARD_SHOWN,
                    UsageEvents.Event.DEVICE_SHUTDOWN, UsageEvents.Event.DEVICE_STARTUP -> UseKind.SCREEN_OFF
                    UsageEvents.Event.KEYGUARD_HIDDEN -> UseKind.UNLOCKED
                    else -> continue
                }
                add(UseEvent(e.timeStamp, kind, e.packageName.orEmpty(), e.className.orEmpty()))
            }
        }
    }

    private fun packages(c: Context, category: String) = c.packageManager
        .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), PackageManager.ResolveInfoFlags.of(0))

    fun homeScreens(c: Context): Set<String> = packages(c, Intent.CATEGORY_HOME).map { it.activityInfo.packageName }
        .filter { it != "com.android.settings" }.toSet()

    fun installedApps(c: Context): List<AppChoice> = packages(c, Intent.CATEGORY_LAUNCHER)
        .map { AppChoice(it.activityInfo.packageName, it.activityInfo.applicationInfo.loadLabel(c.packageManager).toString()) }
        .distinctBy { it.pkg }.filter { it.pkg != c.packageName }.sortedBy { it.label.lowercase() }

    private fun info(c: Context, pkg: String): ApplicationInfo? =
        runCatching { c.packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0)) }.getOrNull()

    fun label(c: Context, pkg: String): String = info(c, pkg)?.loadLabel(c.packageManager)?.toString() ?: pkg
    fun isGame(c: Context, pkg: String): Boolean = info(c, pkg)?.category == ApplicationInfo.CATEGORY_GAME

    private suspend fun totals(c: Context, day: LocalDate, s: AppSettings, needWholeDay: Boolean): Pair<List<AppTotal>, List<Long>> = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val from = DayClock.startOf(day, s.dayStartMin, zone)
        val to = minOf(DayClock.startOf(day.plusDays(1), s.dayStartMin, zone), System.currentTimeMillis())
        val list = events(c, from - 24 * HOUR, to)
        // If Android has already thrown away the start of that day, a total would be too low. Better none than wrong.
        if (needWholeDay && list.none { it.at <= from }) emptyList<AppTotal>() to emptyList()
        else (homeScreens(c) + seeThrough).let { out -> DailyUsage.totals(list, from, to, seeThrough, out) to DailyUsage.byHour(list, from, to, seeThrough, out) }
    }

    /** Works out one day and keeps it in the app's own database. */
    suspend fun saveDay(c: Context, day: LocalDate, needWholeDay: Boolean = false) = saving.withLock {
        val repo = c.app.repo
        val old = repo.dao.appDayNow(day.toString()).associateBy { it.pkg }
        val (apps, hours) = totals(c, day, repo.settings(), needWholeDay)
        if (hours.sum() > 0 && hours.sum() >= (repo.dao.phoneDay(day.toString())?.list()?.sum() ?: 0)) repo.dao.save(PhoneDay(day.toString(), hours.joinToString(",")))
        repo.dao.saveAppDays(apps.map {
            val before = old[it.pkg]
            // Totals only grow during a day, so a smaller number means Android has dropped part of the details.
            AppDay(day.toString(), it.pkg, label(c, it.pkg), maxOf(it.ms, before?.ms ?: 0), maxOf(it.opens, before?.opens ?: 0))
        })
    }

    suspend fun today(c: Context): LocalDate = DayClock.dayOf(System.currentTimeMillis(), c.app.repo.settings().dayStartMin, ZoneId.systemDefault())

    /** Saves today so far, and completes the last few days, for example after the phone was switched off. */
    suspend fun saveRecentDays(c: Context) {
        if (!allowed(c) || !c.app.repo.settings().reportOn) return
        val today = today(c)
        for (back in 3L downTo 1L) saveDay(c, today.minusDays(back), needWholeDay = true)
        saveDay(c, today)
    }

    /** The 11:30 pm report. It is quiet and doesn't count as one of the day's questions. */
    suspend fun sendReport(c: Context, scheduledAt: Long) {
        val s = c.app.repo.settings()
        if (!s.reportOn || !allowed(c)) return
        saveRecentDays(c)
        val now = System.currentTimeMillis()
        val day = DayClock.dayOf(scheduledAt, s.dayStartMin, ZoneId.systemDefault()).toString()
        if (s.lastReportDay == day || now - scheduledAt > 3 * HOUR || s.pausedUntil > now) return
        val list = c.app.repo.dao.appDayNow(day)
        if (list.isEmpty()) return
        c.app.repo.updateSettings { it.copy(lastReportDay = day) }
        Notifications.report(c, list.sumOf { it.ms }, list.size)
    }
}
