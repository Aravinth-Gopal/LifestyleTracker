package com.lifestyletracker

import android.app.Notification
import android.content.Context
import android.health.connect.HealthConnectException
import android.health.connect.HealthConnectManager
import android.health.connect.InsertRecordsResponse
import android.health.connect.TimeInstantRangeFilter
import android.health.connect.datatypes.HeartRateRecord
import android.health.connect.datatypes.HeartRateVariabilityRmssdRecord
import android.health.connect.datatypes.Metadata
import android.health.connect.datatypes.OxygenSaturationRecord
import android.health.connect.datatypes.Record
import android.health.connect.datatypes.SleepSessionRecord
import android.health.connect.datatypes.StepsRecord
import android.health.connect.datatypes.units.Percentage
import android.os.OutcomeReceiver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.HealthDay
import com.lifestyletracker.data.PromptKind
import com.lifestyletracker.health.HealthReader
import com.lifestyletracker.logic.HeartLine
import com.lifestyletracker.prompts.Notifications
import com.lifestyletracker.prompts.PromptEngine
import com.lifestyletracker.prompts.Scheduler
import com.lifestyletracker.ui.DataActions
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Puts sample data in Health Connect on the virtual phone and reads it back, inside "Lifestyle DEV". */
@RunWith(AndroidJUnit4::class)
class HealthTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val c: Context = test.targetContext
    private val repo get() = c.app.repo
    private val health = c.getSystemService(HealthConnectManager::class.java)
    private val today = LocalDate.now()
    private val midnight = today.atStartOfDay(ZoneId.systemDefault()).toInstant()
    private val steps get() = Notifications.manager(c).activeNotifications.filter { it.id == Notifications.ID_STEPS }
    private val on = AppSettings(quietStartMin = 0, quietEndMin = 0, stepsOn = true, sleepOn = true, heartOn = true, vitalsOn = true, healthFillVersion = HealthReader.FILL_VERSION)

    private fun <T> wait(start: (OutcomeReceiver<T, HealthConnectException>) -> Unit): T {
        val f = CompletableFuture<T>()
        start(object : OutcomeReceiver<T, HealthConnectException> {
            override fun onResult(r: T) { f.complete(r) }
            override fun onError(e: HealthConnectException) { f.completeExceptionally(e) }
        })
        return f.get(20, TimeUnit.SECONDS)
    }
    private fun insert(vararg r: Record) = wait<InsertRecordsResponse> { health.insertRecords(r.toList(), c.mainExecutor, it) }
    private fun clear() = listOf(StepsRecord::class.java, SleepSessionRecord::class.java, HeartRateRecord::class.java, HeartRateVariabilityRmssdRecord::class.java, OxygenSaturationRecord::class.java).forEach { type ->
        wait<Void> { health.deleteRecords(type, TimeInstantRangeFilter.Builder().setStartTime(midnight.minusSeconds(3 * 86_400)).setEndTime(midnight.plusSeconds(86_400)).build(), c.mainExecutor, it) }
    }
    private fun meta() = Metadata.Builder().build()
    private fun walk(n: Long) = Instant.now().let { StepsRecord.Builder(meta(), midnight.plusSeconds(1), it.minusSeconds(1), n).build() }

    @Before fun start() = runBlocking {
        assertTrue(c.packageName.endsWith(".dev"))
        (HealthReader.BASIC + HealthReader.VITALS.keys + listOf("STEPS", "SLEEP", "HEART_RATE", "HEART_RATE_VARIABILITY", "OXYGEN_SATURATION").map { "android.permission.health.WRITE_$it" } + android.Manifest.permission.POST_NOTIFICATIONS)
            .forEach { test.uiAutomation.grantRuntimePermission(c.packageName, it) }
        clear(); DataActions.deleteAll(c)
        repo.updateSettings { on }
        Unit
    }

    private var keep = false
    @After fun end() = runBlocking { if (keep) return@runBlocking; clear(); DataActions.deleteAll(c); Notifications.manager(c).cancel(Notifications.ID_STEPS) }

    @Test fun readsStepsSleepAndHeartRate() = runBlocking {
        val now = Instant.now()
        val bed = midnight.minusSeconds(3600); val wake = midnight.plusSeconds(6 * 3600)
        insert(walk(4321),
            HeartRateRecord.Builder(meta(), now.minusSeconds(300), now.minusSeconds(60), listOf(HeartRateRecord.HeartRateSample(61, now.minusSeconds(200)), HeartRateRecord.HeartRateSample(97, now.minusSeconds(100)))).build(),
            SleepSessionRecord.Builder(meta(), bed, wake).setStages(listOf(
                SleepSessionRecord.Stage(bed, bed.plusSeconds(3600), SleepSessionRecord.StageType.STAGE_TYPE_SLEEPING_DEEP),
                SleepSessionRecord.Stage(bed.plusSeconds(3600), bed.plusSeconds(5400), SleepSessionRecord.StageType.STAGE_TYPE_AWAKE),
                SleepSessionRecord.Stage(bed.plusSeconds(5400), wake, SleepSessionRecord.StageType.STAGE_TYPE_SLEEPING_LIGHT))).build())
        assertTrue(HealthReader.refresh(c, 1))
        val d = repo.dao.healthDayNow(today.toString())!!
        assertEquals(4321, d.steps); assertEquals(8000, d.stepGoal)
        assertTrue("updated just now", System.currentTimeMillis() - d.stepsUpdatedAt!! < 60_000)
        assertEquals(390, d.sleepMin); assertEquals(60, d.deepMin); assertNull(d.remMin)
        assertEquals(61, d.heartMin); assertEquals(97, d.heartMax); assertEquals(97, d.heartLast)

        clear()
        assertTrue(HealthReader.refresh(c, 1))
        assertEquals("a missing reading keeps the saved number", 4321, repo.dao.healthDayNow(today.toString())!!.steps)
    }

    /** Skipped unless asked for with "-e sample yes": leaves sample data behind, to look at the screens on the virtual phone. */
    @Test fun leavesSampleDataForLookingAtTheScreens() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("sample") == "yes")
        val now = Instant.now()
        insert(walk(6100), *(1L..5L).map { n -> StepsRecord.Builder(meta(), midnight.minusSeconds(n * 86_400 - 36_000), midnight.minusSeconds(n * 86_400 - 60_000), 5000 + n * 900).build() }.toTypedArray(),
            HeartRateRecord.Builder(meta(), now.minusSeconds(300), now, listOf(HeartRateRecord.HeartRateSample(58, now.minusSeconds(200)), HeartRateRecord.HeartRateSample(74, now.minusSeconds(60)))).build(),
            SleepSessionRecord.Builder(meta(), midnight.plusSeconds(3600), midnight.plusSeconds(28_800)).setStages(listOf(
                SleepSessionRecord.Stage(midnight.plusSeconds(3600), midnight.plusSeconds(9000), SleepSessionRecord.StageType.STAGE_TYPE_SLEEPING_LIGHT),
                SleepSessionRecord.Stage(midnight.plusSeconds(9000), midnight.plusSeconds(13_000), SleepSessionRecord.StageType.STAGE_TYPE_SLEEPING_DEEP),
                SleepSessionRecord.Stage(midnight.plusSeconds(13_000), midnight.plusSeconds(14_000), SleepSessionRecord.StageType.STAGE_TYPE_AWAKE),
                SleepSessionRecord.Stage(midnight.plusSeconds(14_000), midnight.plusSeconds(28_800), SleepSessionRecord.StageType.STAGE_TYPE_SLEEPING_REM))).build(),
            SleepSessionRecord.Builder(meta(), midnight.plusSeconds(33_000), midnight.plusSeconds(35_100)).build(),
            HeartRateRecord.Builder(meta(), midnight, midnight.plusSeconds(36_000), (0L until 120L).map { i -> HeartRateRecord.HeartRateSample(52 + (i * 7 % 13) + if (i > 90) 25 else 0, midnight.plusSeconds(i * 300)) }).build(),
            HeartRateVariabilityRmssdRecord.Builder(meta(), midnight.plusSeconds(9000), 41.0).build(), OxygenSaturationRecord.Builder(meta(), midnight.plusSeconds(9000), Percentage.fromValue(96.0)).build())
        keep = true
    }

    /** Samsung Health keeps one record for the whole day, which ends in the future while the day is still going on. */
    @Test fun aStepRecordForTheWholeDayCountsInFullToday() = runBlocking {
        insert(StepsRecord.Builder(meta(), midnight, midnight.plusSeconds(86_399), 7000).build())
        assertTrue(HealthReader.refresh(c, 1))
        assertEquals(7000, repo.dao.healthDayNow(today.toString())!!.steps)
    }

    @Test fun readsNapsVitalsAndTheHeartRateLine() = runBlocking {
        val yesterday = midnight.minusSeconds(86_400)
        fun sleep(a: Long, b: Long) = SleepSessionRecord.Builder(meta(), yesterday.plusSeconds(a * 60), yesterday.plusSeconds(b * 60)).build()
        val night = yesterday.plusSeconds(3 * 3600)
        insert(sleep(60, 480), sleep(840, 870),
            HeartRateRecord.Builder(meta(), night, night.plusSeconds(600), listOf(HeartRateRecord.HeartRateSample(50, night.plusSeconds(1)), HeartRateRecord.HeartRateSample(54, night.plusSeconds(400)))).build(),
            HeartRateRecord.Builder(meta(), night.plusSeconds(36_000), night.plusSeconds(36_060), listOf(HeartRateRecord.HeartRateSample(120, night.plusSeconds(36_010)))).build(),
            HeartRateVariabilityRmssdRecord.Builder(meta(), night, 42.5).build(),
            OxygenSaturationRecord.Builder(meta(), night, Percentage.fromValue(97.0)).build(), OxygenSaturationRecord.Builder(meta(), night.plusSeconds(60), Percentage.fromValue(93.0)).build())
        repeat(2) { assertTrue(HealthReader.refresh(c, 1)) } // twice: nothing may be listed twice
        val d = repo.dao.healthDayNow(today.minusDays(1).toString())!!
        assertEquals(420, d.sleepMin); assertNull(d.awakeMin)
        assertEquals(52, d.sleepHeartAvg); assertEquals(50, d.sleepHeartMin); assertEquals(120, d.heartMax)
        assertEquals(42.5, d.hrvMs!!, 0.01); assertEquals(95.0, d.oxygenAvg!!, 0.01); assertEquals(93.0, d.oxygenMin!!, 0.01); assertNull(d.breathing)
        assertEquals(listOf(50, 54), HeartLine.decode(d.heartLine).drop(36).take(2))
        val nap = repo.dao.allWatchNaps().single()
        assertEquals(30, nap.asleepMin)

        repo.dao.save(nap.copy(hidden = true)); HealthReader.refresh(c, 1)
        assertTrue("a hidden nap stays hidden", repo.dao.allWatchNaps().single().hidden)
        assertEquals(1, repo.snapshot().watchNaps.size)
    }

    @Test fun measuresHowLateHeartRateArrivesWithoutKeepingIt() = runBlocking {
        val now = Instant.now()
        fun beat(minutesAgo: Long) = now.minusSeconds(minutesAgo * 60).let { HeartRateRecord.Builder(meta(), it, it.plusSeconds(1), listOf(HeartRateRecord.HeartRateSample(113, it))).build() }
        insert(beat(90)) // the first copy only marks the start
        assertNull(HealthReader.delays(c)!!.past)

        HealthReader.look(c)
        assertEquals("no look unless the check was started", "", repo.settings().heartLooks)
        repo.updateSettings { it.copy(heartLooksUntil = System.currentTimeMillis() + 3_600_000) }
        insert(beat(20)); HealthReader.look(c)
        val s = repo.settings()
        assertFalse("the heart rate itself isn't saved", Regex("(^|\\D)113(\\D|$)").containsMatchIn(s.heartLooks))
        val l = HealthReader.delays(c)!!.looks!!
        assertEquals(1, l.looks); assertEquals(0, l.fresh); assertEquals(1, l.usable); assertEquals(20, l.halfMin)

        Scheduler.heartLook(c, s)
        fun alarmSet() = plannedAlarms().any { "heart-look" in it }
        assertTrue("the next look is planned", alarmSet())
        Scheduler.heartLook(c, repo.updateSettings { it.copy(heartLooksUntil = 0) })
        assertFalse("stopping cancels it", alarmSet())
    }
    /** In Android's list, the name of a waiting alarm stands on the line after the app's. */
    private fun plannedAlarms() = android.os.ParcelFileDescriptor.AutoCloseInputStream(test.uiAutomation.executeShellCommand("dumpsys alarm")).bufferedReader().readLines()
        .zipWithNext().filter { (a, _) -> "RTC_WAKEUP #" in a && "${c.packageName}}" in a }.map { it.second }

    @Test fun nothingIsInventedWithoutData() = runBlocking {
        assertTrue(HealthReader.refresh(c, 3))
        assertEquals(0, repo.dao.allHealthDays().size)
        PromptEngine.steps(c, System.currentTimeMillis())
        assertEquals(0, repo.dao.allPrompts().size)
    }

    @Test fun remindsOnceWhenCloseAndHidesTheNumberWhenLocked() = runBlocking {
        val now = System.currentTimeMillis()
        repo.dao.save(HealthDay(today.toString(), steps = 5000, stepsUpdatedAt = now)); PromptEngine.steps(c, now)
        assertEquals("5,000 is too far from 8,000", 0, repo.dao.allPrompts().size)

        repo.dao.save(HealthDay(today.toString(), steps = 6100, stepsUpdatedAt = now - 3 * 3_600_000)); PromptEngine.steps(c, now)
        repeat(50) { if (steps.isEmpty()) Thread.sleep(100) }
        val n = steps.single().notification
        assertEquals("1,900 steps to go", n.extras.getString(Notification.EXTRA_TITLE))
        assertTrue("says the data is late", "Last update" in n.extras.getString(Notification.EXTRA_TEXT)!!)
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        assertFalse(n.publicVersion.extras.toString().contains("1,900"))

        PromptEngine.steps(c, now + 1)
        assertEquals(listOf(PromptKind.STEPS), repo.dao.allPrompts().map { it.kind })
    }
}
