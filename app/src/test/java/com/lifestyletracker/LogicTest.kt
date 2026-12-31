package com.lifestyletracker

import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.Backup
import com.lifestyletracker.data.BackupException
import com.lifestyletracker.data.CheckIn
import com.lifestyletracker.data.CheckInKind
import com.lifestyletracker.data.Csv
import com.lifestyletracker.data.EnergyNeed
import com.lifestyletracker.data.Intake
import com.lifestyletracker.data.IntakeType
import com.lifestyletracker.data.Nap
import com.lifestyletracker.data.Note
import com.lifestyletracker.data.TaskItem
import com.lifestyletracker.data.TaskStatus
import com.lifestyletracker.logic.Drinks
import com.lifestyletracker.logic.FollowUps
import com.lifestyletracker.logic.NapStats
import com.lifestyletracker.logic.Tags
import com.lifestyletracker.logic.TaskPicker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.ZoneId
import java.util.zip.ZipInputStream

class LogicTest {
    private fun task(name: String, need: EnergyNeed, created: Long, hidden: Long? = null, status: TaskStatus = TaskStatus.OPEN) =
        TaskItem(title = name, durationMin = 30, energyNeeded = need, createdAt = created, hiddenUntil = hidden, status = status)

    @Test fun `offers the most demanding task first, then the oldest`() {
        val tasks = listOf(task("low", EnergyNeed.LOW, 1), task("new high", EnergyNeed.HIGH, 3), task("old high", EnergyNeed.HIGH, 2))
        assertEquals("old high", TaskPicker.pick(tasks, 100)?.title)
    }

    @Test fun `does not offer hidden, started or finished tasks`() {
        val tasks = listOf(task("later", EnergyNeed.HIGH, 1, hidden = 200), task("started", EnergyNeed.HIGH, 1, status = TaskStatus.STARTED),
            task("done", EnergyNeed.HIGH, 1, status = TaskStatus.DONE))
        assertNull(TaskPicker.pick(tasks, 100))
        assertEquals("later", TaskPicker.pick(tasks, 200)?.title)
    }

    @Test fun `the follow-up fits the answers`() {
        assertEquals("What are you avoiding right now?", FollowUps.pick(1, 3, planned = false, isReview = false, turn = 0))
        for (energy in 1..5) for (mood in 1..5) for (planned in listOf(true, false)) for (turn in -3..3) {
            assertTrue(FollowUps.pick(energy, mood, planned, false, turn).endsWith("?") || energy == 1 || mood <= 2)
            assertTrue(FollowUps.pick(energy, mood, planned, true, turn) in FollowUps.review)
        }
    }

    @Test fun `naps are compared only when rated before and after`() {
        fun nap(min: Int, before: Int?, after: Int?) = Nap(startedAt = 0, plannedMin = min, alarmAt = 0, energyBefore = before, energyAfter = after)
        val stats = NapStats.byLength(listOf(nap(20, 2, 4), nap(20, 2, 3), nap(20, 2, null), nap(30, null, 5), nap(10, 3, 2)))
        assertEquals(listOf(10, 20), stats.map { it.minutes })
        assertEquals(1.5, stats[1].averageChange, 0.001)
        assertEquals(2, stats[1].count)
    }

    @Test fun `tags come from the box and from the text, including Tamil`() {
        assertEquals("home ideas வேலை", Tags.collect("Fix the tap #Ideas #வேலை", "Home, #ideas"))
        assertEquals("", Tags.collect("no tags here", "  "))
    }

    @Test fun `caffeine adds up and water has none`() {
        val list = listOf(Intake(at = 0, type = IntakeType.TEA, name = "Tea", caffeineMgEstimate = 35),
            Intake(at = 0, type = IntakeType.COFFEE, name = "Coffee", caffeineMgEstimate = 80), Intake(at = 0, type = IntakeType.WATER, name = "Water"))
        assertEquals(115, Drinks.caffeineEstimate(list))
    }

    private val sample = Backup(
        exportedAt = 1_000, settings = AppSettings(minGapMin = 50),
        checkIns = listOf(CheckIn(at = 5, kind = CheckInKind.MANUAL, activity = "Study, \"hard\"", energy = 4, mood = 3, planned = true)),
        notes = listOf(Note(text = "வணக்கம்\nsecond line, with comma", createdAt = 1, updatedAt = 2)),
        intakes = listOf(Intake(at = 9, type = IntakeType.TEA, name = "Tea", sizeMl = 150, caffeineMgEstimate = 35)),
    )

    @Test fun `a backup survives being written and read`() = assertEquals(sample, Backup.fromJson(sample.toJson()))

    @Test fun `wrong, damaged and newer files are refused`() {
        assertThrows(BackupException::class.java) { Backup.fromJson("hello") }
        assertThrows(BackupException::class.java) { Backup.fromJson("{}") }
        assertThrows(BackupException::class.java) { Backup.fromJson(sample.toJson().dropLast(40)) }
        assertThrows(BackupException::class.java) { Backup.fromJson(sample.copy(app = "Other").toJson()) }
        assertThrows(BackupException::class.java) { Backup.fromJson(sample.copy(format = 99).toJson()) }
    }

    @Test fun `spreadsheet cells keep commas, quotes and new lines`() {
        assertEquals("\"a,b\"", Csv.cell("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", Csv.cell("say \"hi\""))
        assertEquals("", Csv.cell(null))
    }

    @Test fun `the spreadsheet zip holds one file per kind of entry`() {
        val bytes = ByteArrayOutputStream().also { sample.writeCsvZip(it, ZoneId.of("Asia/Kolkata")) }.toByteArray()
        val files = buildMap {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) { val e = zip.nextEntry ?: break; put(e.name, zip.readBytes().toString(Charsets.UTF_8)) }
            }
        }
        assertEquals(setOf("check-ins.csv", "tasks.csv", "naps.csv", "food-and-drinks.csv", "notes.csv", "prompts.csv", "health.csv", "heart-rate.csv", "watch-naps.csv", "voice-notes.csv", "feelings.csv", "goals.csv", "phone-use.csv"), files.keys)
        assertTrue("வணக்கம்" in files.getValue("notes.csv"))
        assertTrue("caffeine_mg_ESTIMATE" in files.getValue("food-and-drinks.csv"))
    }
}
