package com.lifestyletracker.insight

import android.content.Context
import android.util.Log
import com.lifestyletracker.ai.AiService
import com.lifestyletracker.ai.NoteWork
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.Insight
import com.lifestyletracker.health.HealthReader
import com.lifestyletracker.logic.DayClock
import com.lifestyletracker.logic.DayFacts
import com.lifestyletracker.logic.Link
import com.lifestyletracker.logic.Links
import com.lifestyletracker.logic.Week
import com.lifestyletracker.logic.WeekWords
import com.lifestyletracker.logic.Weeks
import com.lifestyletracker.phone.PhoneUsage
import com.lifestyletracker.prompts.Notifications
import com.lifestyletracker.prompts.Scheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The look back at each full week. The numbers are worked out from the entries every time, so late watch data is included. */
object Insights {
    private const val HOUR = 3_600_000L
    /** Links look at the last eight weeks, so that old habits fade out. */
    private const val LINK_DAYS = 56L
    private val one = Mutex()
    /** The week that is being put into words now. */
    val writing = MutableStateFlow<LocalDate?>(null)

    private val zone: ZoneId get() = ZoneId.systemDefault()

    /** The first day with anything from the app itself. Health data goes back further, but says nothing about when the user started. */
    suspend fun since(c: Context, s: AppSettings): LocalDate? {
        val dao = c.app.repo.dao
        return (listOfNotNull(dao.firstCheckIn(), dao.firstPrompt(), dao.firstIntake()).map { DayClock.dayOf(it, s.dayStartMin, zone) } + listOfNotNull(dao.firstAppDay()?.let(LocalDate::parse))).minOrNull()
    }

    private fun today(now: Long, s: AppSettings) = DayClock.dayOf(now, s.dayStartMin, zone)

    /** Starts of all weeks that are complete, newest first. */
    suspend fun weeks(c: Context, now: Long = System.currentTimeMillis()): List<LocalDate> {
        val s = c.app.repo.settings(); val first = since(c, s) ?: return emptyList()
        return generateSequence(Weeks.lastFinished(today(now, s))) { it.minusWeeks(1) }.takeWhile { it >= first }.toList()
    }

    private suspend fun days(c: Context, from: LocalDate, to: LocalDate, s: AppSettings): List<DayFacts> {
        val dao = c.app.repo.dao; val a = DayClock.startOf(from, s.dayStartMin, zone); val b = DayClock.startOf(to.plusDays(1), s.dayStartMin, zone)
        return Weeks.days(from, to, dao.checkInsIn(a, b), dao.promptsSince(a), dao.appDaySums(from.toString(), to.toString()), dao.healthDaysIn(from.toString(), to.toString()), dao.intakesIn(a, b), dao.allTasks(), s, zone)
    }

    suspend fun week(c: Context, start: LocalDate): Week {
        val s = c.app.repo.settings()
        return Weeks.compare(start, days(c, start.minusDays(7), start.plusDays(6), s), since(c, s) ?: start, s)
    }

    /** Only days the app was used on: before that, only the watch data exists. */
    suspend fun links(c: Context, start: LocalDate): List<Link> {
        val s = c.app.repo.settings(); val end = start.plusDays(6); val from = maxOf(end.minusDays(LINK_DAYS - 1), since(c, s) ?: end)
        return if (s.linksOn) Links.find(days(c, from, end, s), s) else emptyList()
    }

    /** The AI's words, if they still fit the numbers. */
    fun words(i: Insight?, w: Week): String? = i?.takeIf { it.facts == WeekWords.facts(w) && it.text.isNotBlank() }?.text

    /** Lets the AI put a week into words and keeps them only if every check passes. Returns whether it worked. */
    suspend fun write(c: Context, start: LocalDate): Boolean = one.withLock {
        val w = week(c, start); val facts = WeekWords.facts(w)
        if (w.baseline || facts.isBlank() || !NoteWork.canWrite(c)) return@withLock false
        writing.value = start
        try {
            var graphics = c.app.repo.settings().aiGraphics
            while (true) {
                try {
                    val text = WeekWords.complete(AiService.writing(c) { week(facts, graphics) }, w)
                    if (graphics != c.app.repo.settings().aiGraphics) c.app.repo.updateSettings { it.copy(aiGraphics = graphics) }
                    val problem = WeekWords.problem(text, w)
                    if (problem != null) { Log.i("LifestyleTracker", "The AI's week was refused: ${problem.substringBefore(':')}"); return@withLock false }
                    c.app.repo.dao.save(Insight(start.toString(), text, facts, System.currentTimeMillis()))
                    return@withLock true
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { if (!graphics) return@withLock false; graphics = false }
            }
            @Suppress("UNREACHABLE_CODE") false
        } finally { writing.value = null }
    }

    /** When the look back at this week is due: on the Sunday after it. */
    fun due(start: LocalDate, s: AppSettings): Long = start.plusDays(7).atTime(DayClock.time(s.insightMin)).atZone(zone).toInstant().toEpochMilli()

    /** The newest full week that hasn't been announced yet, if it is time and not days too late. */
    suspend fun waiting(c: Context, now: Long = System.currentTimeMillis()): LocalDate? {
        val s = c.app.repo.settings()
        if (!s.insightOn) return null
        return weeks(c, now).firstOrNull()?.takeIf { s.insightSentWeek != it.toString() && now >= due(it, s) && now - due(it, s) < 48 * HOUR }
    }

    /** The Sunday work: complete the data, find the words, then tell the user. */
    suspend fun announce(c: Context, now: Long = System.currentTimeMillis()) {
        val start = waiting(c, now) ?: return
        val s = c.app.repo.settings()
        // Pausing and quiet hours hold it back, they don't cancel it.
        val until = maxOf(s.pausedUntil, if (DayClock.isWithin(DayClock.minuteOfDay(now, zone), s.quietStartMin, s.quietEndMin)) DayClock.next(s.quietEndMin, now, zone) else 0)
        if (until > now) return Scheduler.insightAt(c, until + 60_000L)
        runCatching { PhoneUsage.saveRecentDays(c) }; runCatching { HealthReader.refresh(c, 8) }
        if (s.insightWords) runCatching { write(c, start) }
        val w = week(c, start)
        if (w.lines.isEmpty()) return
        c.app.repo.updateSettings { it.copy(insightSentWeek = start.toString()) }
        Notifications.week(c, WeekWords.short(w))
    }
}
