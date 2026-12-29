package com.lifestyletracker

import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.HealthDay
import com.lifestyletracker.data.Nap
import com.lifestyletracker.data.PromptKind
import com.lifestyletracker.data.PromptLog
import com.lifestyletracker.logic.Decision
import com.lifestyletracker.logic.HealthRules
import com.lifestyletracker.logic.HeartLine
import com.lifestyletracker.logic.HealthRules.SAMSUNG
import com.lifestyletracker.logic.PromptPolicy
import com.lifestyletracker.logic.SleepKind
import com.lifestyletracker.logic.SleepPart
import com.lifestyletracker.logic.SleepSession
import com.lifestyletracker.logic.StepPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class HealthRulesTest {
    private val utc = ZoneId.of("UTC")
    private val min = 60_000L
    private fun sleep(from: Int, to: Int, source: String = SAMSUNG, vararg parts: SleepPart) = SleepSession(from * min, to * min, source, 1, parts.toList())
    private fun part(from: Int, to: Int, kind: SleepKind) = SleepPart(from * min, to * min, kind)

    @Test fun `uses only Samsung Health when it is there, so steps are not counted twice`() {
        assertEquals(SAMSUNG, HealthRules.onlySource(setOf("android", SAMSUNG)))
        assertNull(HealthRules.onlySource(setOf("android")))
    }

    @Test fun `overlapping records and midnight are not counted twice`() {
        fun p(a: Int, b: Int, n: Long) = StepPart(a * min, b * min, n)
        assertEquals(300, HealthRules.steps(listOf(p(0, 10, 100), p(10, 20, 200)), 0, 60 * min))
        assertEquals("half of the second one overlaps", 150, HealthRules.steps(listOf(p(0, 10, 100), p(5, 15, 100)), 0, 60 * min))
        assertEquals("only the part after midnight", 50, HealthRules.steps(listOf(p(0, 10, 100)), 5 * min, 60 * min))
    }

    @Test fun `time awake is not sleep, and stages are added up`() {
        val n = HealthRules.night(listOf(sleep(0, 480, SAMSUNG, part(0, 200, SleepKind.LIGHT), part(200, 260, SleepKind.DEEP), part(260, 280, SleepKind.AWAKE), part(280, 480, SleepKind.REM))), utc)!!
        assertEquals(460, n.asleepMin); assertEquals(60, n.deepMin); assertEquals(200, n.remMin); assertEquals(200, n.lightMin)
    }

    @Test fun `without stages the whole session counts and no stages are invented`() {
        val n = HealthRules.night(listOf(sleep(0, 420)), utc)!!
        assertEquals(420, n.asleepMin); assertNull(n.deepMin); assertNull(n.remMin); assertNull(n.lightMin)
    }

    @Test fun `a night in two parts is joined, and an afternoon nap is not`() {
        val n = HealthRules.night(listOf(sleep(0, 200), sleep(230, 400), sleep(900, 930)), utc)!!
        assertEquals(370, n.asleepMin); assertEquals(0L, n.from); assertEquals(400 * min, n.to)
    }

    @Test fun `daytime sleep is a nap, also when the watch was off at night`() {
        val nap = sleep(840, 885, SAMSUNG, part(850, 860, SleepKind.AWAKE)).copy(id = "nap") // 2 pm to 2:45 pm
        assertNull(HealthRules.night(listOf(nap), utc))
        val n = HealthRules.night(listOf(sleep(60, 480).copy(id = "night"), nap), utc)!!
        assertEquals(listOf("night"), n.sessions.map { it.id })
        val naps = HealthRules.naps(listOf(sleep(60, 480).copy(id = "night"), nap), setOf("night"))
        assertEquals("nap", naps.single().id); assertEquals(35, naps.single().asleepMin)
    }

    @Test fun `a nap started in the app is not listed twice`() {
        val app = Nap(startedAt = 840 * min, plannedMin = 20, alarmAt = 860 * min, endedAt = 860 * min)
        assertTrue(HealthRules.sameNap(845 * min, 870 * min, listOf(app))); assertFalse(HealthRules.sameNap(1000 * min, 1020 * min, listOf(app)))
    }

    @Test fun `quality counts longer times awake, and stays empty without stages`() {
        val n = HealthRules.night(listOf(sleep(0, 480, SAMSUNG, part(0, 200, SleepKind.LIGHT), part(200, 203, SleepKind.AWAKE), part(203, 300, SleepKind.REM), part(300, 310, SleepKind.AWAKE), part(310, 480, SleepKind.LIGHT))), utc)!!
        assertEquals(13, n.awakeMin); assertEquals(1, n.wakeUps)
        assertTrue(HealthRules.asleepAt(n, 100 * min)); assertFalse(HealthRules.asleepAt(n, 305 * min))
        val plain = HealthRules.night(listOf(sleep(0, 480)), utc)!!
        assertNull(plain.awakeMin); assertNull(plain.wakeUps)
    }

    @Test fun `a day of heart rate fits in 384 characters and comes back right`() {
        val line = HeartLine.encode((0 until 1440).map { it * min to 60 + it % 5 }, 0)!!
        assertEquals(384, line.length)
        assertTrue(HeartLine.decode(line).all { it == 62 })
        val gaps = HeartLine.encode(listOf(0L to 70, 7 * min to 200), 0)
        assertEquals(listOf(70, 200, 0), HeartLine.decode(gaps).take(3))
        assertNull(HeartLine.encode(emptyList(), 0))
        assertEquals("gaps keep older values", listOf(62, 80, 62), HeartLine.decode(HeartLine.merge(line, HeartLine.encode(listOf(6 * min to 80), 0))).take(3))
    }

    @Test fun `one step record for the whole day counts in full`() =
        assertEquals(5000, HealthRules.steps(listOf(StepPart(0, 1440 * min - 1, 5000)), 0, 1440 * min))

    @Test fun `the same night from two apps counts once`() =
        assertEquals(400, HealthRules.night(listOf(sleep(0, 400), sleep(0, 450, "other.app")), utc)!!.asleepMin)

    @Test fun `no sleep data stays no sleep data`() = assertNull(HealthRules.night(emptyList(), utc))

    @Test fun `a reading without data never erases a saved number`() {
        val old = HealthDay("2026-12-26", steps = 5000, sleepMin = 400, heartMin = 50, heartMax = 120)
        assertEquals(old, HealthRules.merge(old, HealthDay("2026-12-26")))
        val new = HealthRules.merge(old, HealthDay("2026-12-26", steps = 6000))
        assertEquals(6000, new.steps); assertEquals(400, new.sleepMin); assertEquals(50, new.heartMin)
    }

    @Test fun `close means from 70 percent up to just under the goal`() {
        assertFalse(HealthRules.closeToGoal(5599, 8000, 70)); assertTrue(HealthRules.closeToGoal(5600, 8000, 70))
        assertTrue(HealthRules.closeToGoal(7999, 8000, 70)); assertFalse(HealthRules.closeToGoal(8000, 8000, 70))
    }

    @Test fun `data is late after two hours, or when its time is unknown`() {
        assertFalse(HealthRules.isLate(0, 120 * min, 2)); assertTrue(HealthRules.isLate(0, 121 * min, 2)); assertTrue(HealthRules.isLate(null, 0, 2))
    }

    @Test fun `the step reminder follows the same limits as other prompts`() {
        val zone = ZoneId.of("Asia/Kolkata")
        fun at(h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, 26, h, m).atZone(zone).toInstant().toEpochMilli()
        fun sent(t: Long) = PromptLog(kind = PromptKind.CHECK_IN, scheduledAt = t, sentAt = t, expiresAt = t + 1)
        val on = AppSettings(stepsOn = true)
        fun decide(s: AppSettings, now: Long, vararg recent: PromptLog) = PromptPolicy.decide(PromptKind.STEPS, at(20), now, s, recent.toList(), null, zone)
        assertEquals(Decision.Send, decide(on, at(20), sent(at(19))))
        assertEquals(Decision.Wait(at(20, 15)), decide(on, at(20), sent(at(19, 30))))
        assertTrue(decide(on, at(20), *Array(8) { sent(at(9 + it)) }) is Decision.Skip)
        assertTrue(decide(on.copy(stepReminderOn = false), at(20)) is Decision.Skip)
        assertTrue(decide(on.copy(pausedUntil = at(23)), at(20)) is Decision.Skip)
        assertTrue("too late in the evening", decide(on, at(21, 40)) is Decision.Skip)
    }
}
