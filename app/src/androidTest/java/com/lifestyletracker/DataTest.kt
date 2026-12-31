package com.lifestyletracker

import android.content.Context
import android.net.Uri
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lifestyletracker.data.AppDatabase
import com.lifestyletracker.data.AppDay
import com.lifestyletracker.data.DatabaseKey
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.DatabaseKeyLostException
import com.lifestyletracker.data.HealthDay
import com.lifestyletracker.data.IntakeType
import com.lifestyletracker.data.Note
import com.lifestyletracker.data.Repo
import com.lifestyletracker.ui.DataActions
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Runs inside the separate "Lifestyle DEV" app, never inside the app that holds the user's data. */
@RunWith(AndroidJUnit4::class)
class DataTest {
    private val c: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "test.db"
    private val keyFile get() = File(c.noBackupFilesDir, "$name.key")
    private val secret = "my very secret sentence"

    @Before fun isDevApp() = assertTrue(c.packageName.endsWith(".dev"))
    @Before @After fun clean() { c.deleteDatabase(name); keyFile.delete() }

    private fun note(text: String) = Note(text = text, createdAt = 1, updatedAt = 1)

    @Test fun theFileOnDiskIsUnreadable() = runBlocking {
        val db = AppDatabase.open(c, name)
        db.dao().save(note(secret))
        val folder = c.getDatabasePath(name).parentFile!!
        val files = folder.listFiles()!!.filter { it.name.startsWith(name) && it.length() > 0 }
        assertTrue(files.isNotEmpty())
        files.forEach { f ->
            val raw = f.readBytes().toString(Charsets.ISO_8859_1)
            assertFalse("${f.name} contains readable text", secret in raw)
            assertFalse("${f.name} is a plain database", raw.startsWith("SQLite format 3"))
        }
        db.close()
    }

    @Test fun dataIsStillThereAfterReopening() = runBlocking {
        AppDatabase.open(c, name).apply { dao().save(note(secret)); close() }
        val again = AppDatabase.open(c, name)
        assertEquals(listOf(secret), again.dao().allNotes().map { it.text })
        again.close()
    }

    @Test fun aLostKeyNeverErasesData() = runBlocking {
        AppDatabase.open(c, name).apply { dao().save(note(secret)); close() }
        val file = c.getDatabasePath(name)
        val before = file.readBytes()
        val key = keyFile.readBytes()

        keyFile.delete()
        assertThrows(DatabaseKeyLostException::class.java) { AppDatabase.open(c, name) }
        keyFile.writeBytes(ByteArray(60))
        assertThrows(DatabaseKeyLostException::class.java) { AppDatabase.open(c, name) }
        assertArrayEquals("the data file is untouched", before, file.readBytes())

        keyFile.writeBytes(key)
        val again = AppDatabase.open(c, name)
        assertEquals(1, again.dao().allNotes().size)
        again.close()
    }

    @Test fun exportDeleteImportBringsEverythingBack() = runBlocking {
        val db = AppDatabase.open(c, name)
        val repo = Repo(c, db)
        repo.dao.save(note("வணக்கம், \"hello\""))
        repo.logDrink(IntakeType.COFFEE)
        repo.updateSettings { it.copy(minGapMin = 77, coffeeMg = 95) }
        val file = File(c.cacheDir, "backup.json").apply { writeText(repo.snapshot().toJson()) }

        repo.deleteEverything()
        assertEquals(0, repo.dao.allNotes().size + repo.dao.allIntakes().size)
        assertEquals(AppSettings(), repo.settings())

        val backup = DataActions.read(c, Uri.fromFile(file))
        repeat(2) { repo.restore(backup) } // twice, to show that importing again adds no doubles
        assertEquals(listOf("வணக்கம், \"hello\""), repo.dao.allNotes().map { it.text })
        assertEquals(listOf(80), repo.dao.allIntakes().map { it.caffeineMgEstimate })
        assertEquals(77, repo.settings().minGapMin)
        assertEquals(77, repo.settingsFlow.first().minGapMin)
        db.close(); file.delete(); Unit
    }

    /** Starts from a real Part A database, encrypted, and lets the app upgrade it. */
    @Test fun upgradingFromPartAKeepsEverything() = upgradeFrom(1)
    @Test fun upgradingFromPartBKeepsEverything() = upgradeFrom(2)
    @Test fun upgradingFromPartCKeepsEverything() = upgradeFrom(3)
    @Test fun upgradingFromVersion13KeepsEverything() = upgradeFrom(4)
    @Test fun upgradingFromVersion14KeepsEverything() = upgradeFrom(5)
    @Test fun upgradingFromVersion15KeepsEverything() = upgradeFrom(6)
    @Test fun upgradingFromVersion17KeepsEverything() = upgradeFrom(7)
    @Test fun upgradingFromVersion110KeepsEverything() = upgradeFrom(8)
    @Test fun upgradingFromVersion111KeepsEverything() = upgradeFrom(9)
    @Test fun upgradingFromVersion114KeepsEverything() = upgradeFrom(10)
    @Test fun upgradingFromVersion115KeepsEverything() = upgradeFrom(11)

    private fun upgradeFrom(version: Int) = runBlocking {
        System.loadLibrary("sqlcipher")
        val key = DatabaseKey.loadOrCreate(c, c.getDatabasePath(name))
        MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java, emptyList(), SupportOpenHelperFactory(key)).createDatabase(name, version).apply {
            execSQL(if (version >= 9) "INSERT INTO note (id, text, tags, createdAt, updatedAt, step, look, photos) VALUES ('n1', '$secret', '', 1, 1, 'NONE', 'NONE', '')" else if (version >= 7) "INSERT INTO note (id, text, tags, createdAt, updatedAt, step, look) VALUES ('n1', '$secret', '', 1, 1, 'NONE', 'NONE')" else if (version >= 6) "INSERT INTO note (id, text, tags, createdAt, updatedAt, step) VALUES ('n1', '$secret', '', 1, 1, 'NONE')" else "INSERT INTO note (id, text, tags, createdAt, updatedAt) VALUES ('n1', '$secret', '', 1, 1)")
            execSQL("INSERT INTO setting (`key`, value) VALUES ('app', '{\"minGapMin\":77}')")
            if (version >= 2) execSQL("INSERT INTO app_day (day, pkg, label, ms, opens) VALUES ('2026-12-24', 'a.b', 'Chat', 5, 1)")
            if (version >= 3) execSQL("INSERT INTO health_day (day, steps, sleepMin) VALUES ('2026-12-24', 4000, 400)")
            execSQL(if (version >= 10) "INSERT INTO task (id, title, durationMin, energyNeeded, status, createdAt, repeat, timed, byMood) VALUES ('t1', 'old task', 30, 'LOW', 'OPEN', 1, 'NONE', 1, 1)" else "INSERT INTO task (id, title, durationMin, energyNeeded, status, createdAt) VALUES ('t1', 'old task', 30, 'LOW', 'OPEN', 1)")
            if (version >= 6) execSQL("UPDATE note SET original = 'rough'")
            if (version == 5) execSQL("INSERT INTO voice_note (id, createdAt, durationMs, text) VALUES ('v1', 5, 1000, 'hello')")
            if (version >= 6) execSQL("INSERT INTO voice_note (id, createdAt, durationMs, text, step) VALUES ('v1', 5, 1000, 'hello', 'NONE')")
            if (version >= 10) execSQL("INSERT INTO feeling (id, at, name) VALUES ('f1', 5, 'Tired')")
            if (version >= 11) execSQL("INSERT INTO goal (id, title, why, kind, target, unit, perWeek, days, weekly, askDay, createdAt) VALUES ('g1', 'Physio', '', 'YES_NO', 1, '', 3, 0, 0, 6, 1)")
            if (version in 7..9) {
                execSQL("INSERT INTO reminder (id, title, at, `repeat`, active, lastSentAt, createdAt) VALUES ('r1', 'daily one', 5000, 'DAILY', 1, 4000, 1)")
                execSQL("INSERT INTO reminder (id, title, at, `repeat`, active, lastSentAt, createdAt) VALUES ('r2', 'sent one', 10, 'NONE', 0, 11, 1)")
            }
            close()
        }
        val db = AppDatabase.open(c, name)
        assertEquals(listOf(secret), db.dao().allNotes().map { it.text })
        val repo = Repo(c, db)
        assertEquals(77, repo.settings().minGapMin)
        assertFalse("new features start switched off", repo.settings().run { sessionsOn || reportOn || bubbleOn })
        db.dao().saveAppDays(listOf(AppDay("2026-12-25", "a.b", "Chat", 60_000, 2)))
        assertEquals(minOf(version, 2), repo.snapshot().appDays.size)
        if (version >= 3) repo.snapshot().healthDays.single().let { assertEquals(4000, it.steps); assertEquals(400, it.sleepMin) }
        db.dao().allNotes().single().let { assertEquals(com.lifestyletracker.data.AiStep.NONE, it.step); assertEquals(if (version >= 6) "rough" else null, it.original); assertEquals(com.lifestyletracker.data.AiStep.NONE, it.look); assertEquals(emptyList<String>(), it.photoList()) }
        db.dao().task("t1")!!.let { assertEquals("old task", it.title); assertEquals(null, it.dueAt); assertTrue("keeps Start and its energy", it.timed && it.byMood); assertEquals(null, it.ringsAt()) }
        assertEquals(if (version in 7..9) 3 else 1, db.dao().allTasks().size); assertEquals(if (version >= 10) 1 else 0, db.dao().allFeelings().size); assertEquals(if (version >= 11) listOf("Physio" to "") else emptyList(), db.dao().allGoals().map { it.title to it.icon })
        if (version in 7..9) {
            db.dao().task("r1")!!.let { assertEquals("daily one", it.title); assertEquals(5000L, it.ringsAt()); assertEquals(com.lifestyletracker.data.Repeat.DAILY, it.repeat); assertFalse(it.timed || it.byMood) }
            db.dao().task("r2")!!.let { assertEquals(com.lifestyletracker.data.TaskStatus.DONE, it.status); assertEquals(null, it.completedAt) }
        }
        if (version >= 5) db.dao().allVoiceNotes().single().let { assertEquals("hello", it.text); assertEquals(com.lifestyletracker.data.AiStep.NONE, it.step) }
        db.dao().save(HealthDay("2026-12-26", steps = 5, hrvMs = 40.5))
        assertEquals(5, repo.snapshot().healthDays.last().steps)
        assertFalse(repo.settings().healthOn)
        db.close()
    }

    @Test fun theAppHasNoInternetPermission() {
        val asked = c.packageManager.getPackageInfo(c.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions!!.toList()
        assertFalse("android.permission.INTERNET" in asked)
        assertFalse("android.permission.ACCESS_NETWORK_STATE" in asked)
    }
}
