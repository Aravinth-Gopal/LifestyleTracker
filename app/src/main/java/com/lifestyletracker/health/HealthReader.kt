package com.lifestyletracker.health

import android.content.Context
import android.content.pm.PackageManager
import android.health.connect.AggregateRecordsRequest
import android.health.connect.AggregateRecordsResponse
import android.health.connect.HealthConnectException
import android.health.connect.HealthConnectManager
import android.health.connect.HealthPermissions
import android.health.connect.ReadRecordsRequest
import android.health.connect.ReadRecordsRequestUsingFilters
import android.health.connect.ReadRecordsResponse
import android.health.connect.TimeInstantRangeFilter
import android.health.connect.datatypes.DataOrigin
import android.health.connect.datatypes.HeartRateRecord
import android.health.connect.datatypes.HeartRateVariabilityRmssdRecord
import android.health.connect.datatypes.InstantRecord
import android.health.connect.datatypes.OxygenSaturationRecord
import android.health.connect.datatypes.Record
import android.health.connect.datatypes.RespiratoryRateRecord
import android.health.connect.datatypes.RestingHeartRateRecord
import android.health.connect.datatypes.SkinTemperatureRecord
import android.health.connect.datatypes.SleepSessionRecord
import android.health.connect.datatypes.SleepSessionRecord.StageType
import android.health.connect.datatypes.StepsRecord
import android.os.Build
import android.os.OutcomeReceiver
import android.util.Log
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.HealthDay
import com.lifestyletracker.data.WatchNap
import com.lifestyletracker.logic.DayClock
import com.lifestyletracker.logic.Entry
import com.lifestyletracker.logic.HealthRules
import com.lifestyletracker.logic.HeartDelay
import com.lifestyletracker.logic.HeartLine
import com.lifestyletracker.logic.Look
import com.lifestyletracker.logic.LookResult
import com.lifestyletracker.logic.Night
import com.lifestyletracker.logic.PastDelay
import com.lifestyletracker.logic.SleepKind
import com.lifestyletracker.logic.SleepPart
import com.lifestyletracker.logic.SleepSession
import com.lifestyletracker.logic.StepPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Reads health data from Health Connect on this phone. It never writes there. */
object HealthReader {
    const val STEPS = HealthPermissions.READ_STEPS
    const val SLEEP = HealthPermissions.READ_SLEEP
    const val HEART = HealthPermissions.READ_HEART_RATE
    /** Needed for the evening reminder, when the app isn't open. */
    const val BACKGROUND = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"

    const val RESTING = HealthPermissions.READ_RESTING_HEART_RATE
    const val HRV = HealthPermissions.READ_HEART_RATE_VARIABILITY
    const val OXYGEN = HealthPermissions.READ_OXYGEN_SATURATION
    const val BREATHING = HealthPermissions.READ_RESPIRATORY_RATE
    const val SKIN = "android.permission.health.READ_SKIN_TEMPERATURE"
    val VITALS = mapOf(RESTING to "resting heart rate", HRV to "heart rate variability (HRV)", OXYGEN to "blood oxygen", BREATHING to "breathing rate", SKIN to "skin temperature")
    val BASIC = listOf(STEPS, SLEEP, HEART, BACKGROUND)

    /** Without an extra permission, Health Connect shows an app the 30 days before it was connected. */
    private const val FIRST_FILL_DAYS = 29L
    /** Raise this when the reader learns something new, so the past days are read once more. */
    const val FILL_VERSION = 2
    private val reading = Mutex()

    private fun manager(c: Context): HealthConnectManager? = c.getSystemService(HealthConnectManager::class.java)
    fun available(c: Context) = manager(c) != null
    fun allowed(c: Context, permission: String) = c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** The extra types that Samsung Health on this phone is able to share. Asking for others would be pointless. Null when it isn't installed. */
    fun samsungShares(c: Context): Set<String>? {
        val asked = runCatching { c.packageManager.getPackageInfo(HealthRules.SAMSUNG, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())) }
            .getOrNull()?.requestedPermissions?.toSet() ?: return null
        return VITALS.keys.filter { it.replace(".READ_", ".WRITE_") in asked }.toSet()
    }
    fun wanted(c: Context): List<String> = BASIC + (samsungShares(c) ?: VITALS.keys).filter { it != SKIN || Build.VERSION.SDK_INT >= 35 }

    private suspend fun <T> call(start: (OutcomeReceiver<T, HealthConnectException>) -> Unit): T = suspendCancellableCoroutine { k ->
        start(object : OutcomeReceiver<T, HealthConnectException> {
            override fun onResult(result: T) = k.resume(result)
            override fun onError(error: HealthConnectException) = k.resumeWithException(error)
        })
    }

    private val worker = Dispatchers.Default.asExecutor()
    private fun range(from: Long, to: Long) = TimeInstantRangeFilter.Builder().setStartTime(Instant.ofEpochMilli(from)).setEndTime(Instant.ofEpochMilli(to)).build()
    private fun origin(pkg: String) = DataOrigin.Builder().setPackageName(pkg).build()

    private suspend fun stepTotal(m: HealthConnectManager, from: Long, to: Long, source: String?): Long? {
        val request = AggregateRecordsRequest.Builder<Long>(range(from, to)).addAggregationType(StepsRecord.STEPS_COUNT_TOTAL)
        source?.let { request.addDataOriginsFilter(origin(it)) }
        val response: AggregateRecordsResponse<Long> = call { m.aggregate(request.build(), worker, it) }
        return response.get(StepsRecord.STEPS_COUNT_TOTAL)
    }

    private suspend fun <T : Record> newest(m: HealthConnectManager, type: Class<T>, from: Long, to: Long, source: String?, count: Int): List<T> {
        val request: ReadRecordsRequest<T> = ReadRecordsRequestUsingFilters.Builder(type).setTimeRangeFilter(range(from, to)).setAscending(false).setPageSize(count)
            .apply { source?.let { addDataOrigins(origin(it)) } }.build()
        val response: ReadRecordsResponse<T> = call { m.readRecords(request, worker, it) }
        return response.records
    }

    private suspend fun <T : Record> all(m: HealthConnectManager, type: Class<T>, from: Long, to: Long, source: String? = null): List<T> {
        val records = mutableListOf<T>()
        var page = -1L
        do {
            val request: ReadRecordsRequest<T> = ReadRecordsRequestUsingFilters.Builder(type).setTimeRangeFilter(range(from, to)).setPageSize(1000)
                .apply { source?.let { addDataOrigins(origin(it)) }; if (page != -1L) setPageToken(page) }.build()
            val response: ReadRecordsResponse<T> = call { m.readRecords(request, worker, it) }
            records += response.records; page = response.nextPageToken
        } while (page != -1L)
        return records
    }

    /** Health Connect only totals the apps on its priority list. For others, the records are there but the total is empty. */
    private suspend fun addUpSteps(m: HealthConnectManager, from: Long, to: Long, source: String?): Long? =
        // One app only, never a sum of several, so the same walk can't count twice.
        all(m, StepsRecord::class.java, from, to, source).groupBy { it.metadata.dataOrigin.packageName }.values
            .maxOfOrNull { l -> HealthRules.steps(l.map { StepPart(it.startTime.toEpochMilli(), it.endTime.toEpochMilli(), it.count) }, from, to).toLong() }

    private suspend fun samples(m: HealthConnectManager, from: Long, to: Long): List<Pair<Long, Int>> {
        val records = all(m, HeartRateRecord::class.java, from, to)
        val source = HealthRules.onlySource(records.mapNotNull { it.metadata.dataOrigin.packageName }.toSet())
        return records.filter { source == null || it.metadata.dataOrigin.packageName == source }
            .flatMap { r -> r.samples.map { it.time.toEpochMilli() to it.beatsPerMinute.toInt() } }.filter { it.first in from until to }
    }

    private suspend fun readDay(c: Context, m: HealthConnectManager, day: LocalDate, s: AppSettings, night: Night?): HealthDay {
        val zone = ZoneId.systemDefault()
        val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
        // Always ask for the whole day, also for today. Samsung Health keeps one step record from midnight to midnight,
        // and Health Connect would only hand out the share of it that lies before "now".
        val to = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        var out = HealthDay(day.toString())

        if (s.stepsOn && allowed(c, STEPS)) {
            val source = HealthRules.onlySource(newest(m, StepsRecord::class.java, from, to, HealthRules.SAMSUNG, 1).mapNotNull { it.metadata.dataOrigin.packageName }.toSet())
            val steps = stepTotal(m, from, to, source) ?: addUpSteps(m, from, to, source)
            if (steps != null) out = out.copy(steps = steps.toInt(), stepGoal = s.stepGoal, stepsSource = source,
                stepsUpdatedAt = newest(m, StepsRecord::class.java, from, to, source, 50).maxOfOrNull { it.metadata.lastModifiedTime.toEpochMilli() })
        }
        if (night != null) out = out.copy(sleepMin = night.asleepMin, sleepFrom = night.from, sleepTo = night.to, deepMin = night.deepMin, remMin = night.remMin,
            lightMin = night.lightMin, awakeMin = night.awakeMin, wakeUps = night.wakeUps, sleepUpdatedAt = night.updatedAt)
        if (s.heartOn && allowed(c, HEART)) {
            val beats = samples(m, from, to)
            if (beats.isNotEmpty()) {
                val last = beats.maxBy { it.first }
                out = out.copy(heartMin = beats.minOf { it.second }, heartMax = beats.maxOf { it.second }, heartAvg = Math.round(beats.map { it.second }.average()).toInt(),
                    heartLast = last.second, heartLastAt = last.first, heartLine = HeartLine.encode(beats, from))
            }
            if (night != null) {
                val asleep = samples(m, night.from, night.to).filter { (at, _) -> HealthRules.asleepAt(night, at) }.map { it.second }
                if (asleep.isNotEmpty()) out = out.copy(sleepHeartAvg = Math.round(asleep.average()).toInt(), sleepHeartMin = asleep.min())
            }
        }
        if (s.vitalsOn) {
            // Measured mostly at night, so use the night if there is one.
            val a = night?.from ?: from; val b = night?.to ?: to
            suspend fun <T : InstantRecord> values(permission: String, type: Class<T>, start: Long, end: Long, value: (T) -> Double) =
                if (allowed(c, permission)) all(m, type, start, end).map(value) else emptyList()
            val resting = values(RESTING, RestingHeartRateRecord::class.java, from, to) { it.beatsPerMinute.toDouble() }
            val hrv = values(HRV, HeartRateVariabilityRmssdRecord::class.java, a, b) { it.heartRateVariabilityMillis }
            val oxygen = values(OXYGEN, OxygenSaturationRecord::class.java, a, b) { it.percentage.value }
            val breathing = values(BREATHING, RespiratoryRateRecord::class.java, a, b) { it.rate }
            val skin = if (Build.VERSION.SDK_INT >= 35 && allowed(c, SKIN)) all(m, SkinTemperatureRecord::class.java, a, b).flatMap { r -> r.deltas.map { it.delta.inCelsius } } else emptyList()
            fun List<Double>.mean() = if (isEmpty()) null else Math.round(average() * 10) / 10.0
            out = out.copy(restingHeart = resting.mean()?.let { Math.round(it).toInt() }, hrvMs = hrv.mean(), oxygenAvg = oxygen.mean(), oxygenMin = oxygen.minOrNull(),
                breathing = breathing.mean(), skinDelta = skin.mean())
        }
        return out
    }

    private fun session(r: SleepSessionRecord) = SleepSession(
        r.startTime.toEpochMilli(), r.endTime.toEpochMilli(), r.metadata.dataOrigin.packageName.orEmpty(), r.metadata.lastModifiedTime.toEpochMilli(),
        r.stages.map { p ->
            SleepPart(p.startTime.toEpochMilli(), p.endTime.toEpochMilli(), when (p.type) {
                StageType.STAGE_TYPE_AWAKE, StageType.STAGE_TYPE_AWAKE_IN_BED, StageType.STAGE_TYPE_AWAKE_OUT_OF_BED -> SleepKind.AWAKE
                StageType.STAGE_TYPE_SLEEPING_DEEP -> SleepKind.DEEP
                StageType.STAGE_TYPE_SLEEPING_REM -> SleepKind.REM
                StageType.STAGE_TYPE_SLEEPING_LIGHT -> SleepKind.LIGHT
                else -> SleepKind.ASLEEP
            })
        }, r.metadata.id,
    )

    private fun sixPm(day: LocalDate) = day.atTime(LocalTime.of(18, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Reads today and the [back] days before it, because watch data can arrive late. Returns false if Health Connect gave an error. */
    suspend fun refresh(c: Context, back: Long = 1): Boolean = reading.withLock {
        val repo = c.app.repo
        val s = repo.settings()
        val m = manager(c)
        if (m == null || !s.healthOn || (listOf(STEPS, SLEEP, HEART) + VITALS.keys).none { allowed(c, it) }) return@withLock true
        val today = LocalDate.now()
        val filled = s.healthFillVersion >= FILL_VERSION
        val days = if (filled) back else FIRST_FILL_DAYS
        try {
            // A night belongs to the day it ends on: from 6 pm the evening before until 6 pm.
            val sessions = if (s.sleepOn && allowed(c, SLEEP)) all(m, SleepSessionRecord::class.java, sixPm(today.minusDays(days + 1)), System.currentTimeMillis() + 60_000).map(::session) else emptyList()
            val inNights = mutableSetOf<String>()
            for (n in 0..days) {
                val day = today.minusDays(n)
                val near = sessions.filter { it.to > sixPm(day.minusDays(1)) && it.to <= sixPm(day) }
                val night = HealthRules.night(near, ZoneId.systemDefault())
                night?.sessions?.forEach { inNights += it.id }
                val new = readDay(c, m, day, s, night)
                val old = repo.dao.healthDayNow(day.toString())
                var merged = HealthRules.merge(old, new)
                if (n > 0) merged = merged.copy(stepGoal = old?.stepGoal) // Past days keep the goal they had.
                // An earlier version could take an afternoon nap for the night.
                if (night == null && near.isNotEmpty()) merged = merged.copy(sleepMin = null, sleepFrom = null, sleepTo = null, deepMin = null, remMin = null, lightMin = null, awakeMin = null, wakeUps = null, sleepUpdatedAt = null)
                if (merged != old && merged != HealthDay(day.toString())) repo.dao.save(merged)
            }
            if (s.watchNapsOn) HealthRules.naps(sessions.filter { it.to > sixPm(today.minusDays(days + 1)) }, inNights).forEach { nap ->
                // Nights on the edge of the period aren't complete, so leave out sleep that ended before the first day.
                if (nap.from >= sixPm(today.minusDays(days + 1))) repo.dao.save(WatchNap(nap.id, nap.from, nap.to, nap.asleepMin, repo.dao.watchNap(nap.id)?.hidden ?: false))
            }
            inNights.forEach { repo.dao.deleteWatchNap(it) }
            if (!filled) repo.updateSettings { it.copy(healthFillVersion = FILL_VERSION) }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("LifestyleTracker", "Health Connect can't be read now: ${e.javaClass.simpleName}")
            false
        }
    }

    /**
     * Steps in the last hour, or null when nobody can know. Samsung Health keeps one entry for the whole day, so this needs
     * short entries that the phone writes itself, and they must be new.
     */
    suspend fun lastHourSteps(c: Context, now: Long = System.currentTimeMillis()): Int? {
        val m = manager(c) ?: return null
        if (!allowed(c, STEPS)) return null
        val from = now - 3_600_000L
        return try {
            all(m, StepsRecord::class.java, from, now).filter { it.metadata.dataOrigin.packageName != HealthRules.SAMSUNG && it.endTime.toEpochMilli() - it.startTime.toEpochMilli() <= 30 * 60_000L }
                .groupBy { it.metadata.dataOrigin.packageName }.values.filter { l -> l.maxOf { it.endTime.toEpochMilli() } >= now - 30 * 60_000L }
                .maxOfOrNull { l -> HealthRules.steps(l.map { StepPart(it.startTime.toEpochMilli(), it.endTime.toEpochMilli(), it.count) }, from, now) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
    }

    /** What the delay check found so far. [steps] is about steps saved in short pieces by the phone itself. */
    class Delays(val newest: Long?, val past: PastDelay?, val looks: LookResult?, val steps: PastDelay?)

    private fun awake(s: AppSettings) = { at: Long -> !DayClock.isWithin(DayClock.minuteOfDay(at, ZoneId.systemDefault()), s.quietStartMin, s.quietEndMin) }

    /** Heart rate entries of Samsung Health if it shares them, otherwise of every app. */
    private suspend fun heartEntries(m: HealthConnectManager, from: Long, to: Long): List<Pair<Entry, List<Long>>> {
        val records = all(m, HeartRateRecord::class.java, from, to)
        val source = HealthRules.onlySource(records.mapNotNull { it.metadata.dataOrigin.packageName }.toSet())
        return records.filter { (source == null || it.metadata.dataOrigin.packageName == source) && it.samples.isNotEmpty() }.map { r ->
            val times = r.samples.map { it.time.toEpochMilli() }
            Entry(times.min(), times.max(), r.metadata.lastModifiedTime.toEpochMilli()) to times
        }
    }

    /** Works out how late watch data arrives. Returns null when Health Connect can't be read. */
    suspend fun delays(c: Context): Delays? {
        val m = manager(c) ?: return null
        val s = c.app.repo.settings()
        val now = System.currentTimeMillis()
        val from = now - 7 * 86_400_000L
        return try {
            val heart = heartEntries(m, from, now)
            val times = heart.flatMap { it.second }.filter { it <= now }
            val seen = HeartDelay.read(s.heartLooks)
            // Samsung Health keeps one step entry for a whole day, which can't tell whether someone just moved.
            val steps = if (!allowed(c, STEPS)) emptyList() else all(m, StepsRecord::class.java, from, now)
                .filter { it.metadata.dataOrigin.packageName != HealthRules.SAMSUNG && it.endTime.toEpochMilli() - it.startTime.toEpochMilli() <= 30 * 60_000L }
                .map { Entry(it.startTime.toEpochMilli(), it.endTime.toEpochMilli(), it.metadata.lastModifiedTime.toEpochMilli()) }
            Delays(times.maxOrNull(), HeartDelay.past(heart.map { it.first }, awake(s)), if (seen.isEmpty()) null else HeartDelay.looks(seen, times, now, awake(s)), HeartDelay.past(steps, awake(s)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("LifestyleTracker", "Health Connect can't be read now: ${e.javaClass.simpleName}")
            null
        }
    }

    /** One look during the 24-hour check: writes down how new the newest heart rate is, not the heart rate itself. */
    suspend fun look(c: Context) {
        val m = manager(c) ?: return
        val now = System.currentTimeMillis()
        val s = c.app.repo.settings()
        if (now > s.heartLooksUntil || !s.heartOn || !allowed(c, HEART)) return
        // An error is not "no data", so a failed look is left out instead of counted as late.
        val newest = try { heartEntries(m, now - 86_400_000L, now).maxOfOrNull { it.first.last } } catch (e: HealthConnectException) { return }
        c.app.repo.updateSettings { it.copy(heartLooks = HeartDelay.write(HeartDelay.read(it.heartLooks) + Look(now, newest))) }
    }
}
