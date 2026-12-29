package com.lifestyletracker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lifestyletracker.data.Backup
import com.lifestyletracker.data.Note
import com.lifestyletracker.logic.Frame
import com.lifestyletracker.photo.PhotoFiles
import com.lifestyletracker.ui.DataActions
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/** Photos in notes. Runs inside the separate "Lifestyle DEV" app, never inside the app that holds the user's data. */
@RunWith(AndroidJUnit4::class)
class PhotoTests {
    private val c: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo = c.app.repo
    private val day = 24 * 3_600_000L

    @Before fun clean() = runBlocking {
        assertTrue(c.packageName.endsWith(".dev"))
        PhotoFiles.deleteAll(c); repo.deleteEverything()
    }

    /** Red on the left, blue on the right. */
    private fun picture(w: Int = 400, h: Int = 200) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
        setPixels(IntArray(w * h) { if (it % w < w / 2) Color.RED else Color.BLUE }, 0, w, 0, 0, w, h)
    }
    private fun near(expected: Int, b: Bitmap, x: Int, y: Int) = b.getPixel(x, y).let {
        assertTrue("$x,$y is ${Integer.toHexString(it)}", abs(Color.red(it) - Color.red(expected)) < 30 && abs(Color.blue(it) - Color.blue(expected)) < 30)
    }
    private fun note(photos: String) = Note(id = "p", text = "", createdAt = 1, updatedAt = 1, photos = photos)

    @Test fun aPhotoOnDiskIsUnreadableAndComesBack() {
        val id = PhotoFiles.save(c, picture())
        val raw = PhotoFiles.file(c, id).readBytes().toString(Charsets.ISO_8859_1)
        assertFalse("looks like a photo", "JFIF" in raw || raw.startsWith("\u00ff\u00d8"))
        assertEquals(listOf("$id.enc"), PhotoFiles.folder(c).list()!!.toList())
        val back = PhotoFiles.load(c, id)!!
        assertEquals(400 to 200, back.width to back.height); near(Color.RED, back, 50, 100); near(Color.BLUE, back, 350, 100)
        PhotoFiles.load(c, id, 100)!!.let { assertEquals(100 to 50, it.width to it.height) }
        PhotoFiles.delete(c, id)
        assertNull("not from memory either", PhotoFiles.load(c, id, 100))
    }

    @Test fun croppingAndTurningKeepTheRightPart() {
        val right = PhotoFiles.turn(picture(), right = true)
        assertEquals(200 to 400, right.width to right.height); near(Color.RED, right, 100, 50); near(Color.BLUE, right, 100, 350)
        near(Color.BLUE, PhotoFiles.turn(picture(), right = false), 100, 50)
        val part = Frame(left = 0.75f)
        PhotoFiles.crop(picture(), part).let { assertEquals(100 to 200, it.width to it.height); near(Color.BLUE, it, 5, 5) }
        PhotoFiles.crop(right, part.turnedRight()).let { assertEquals(200 to 100, it.width to it.height); near(Color.BLUE, it, 5, 5) }
    }

    @Test fun aPhotoFromTheCameraIsUprightAndForgetsItsPlace() {
        PhotoFiles.fresh(c).outputStream().use { picture(4000, 1000).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(PhotoFiles.fresh(c).path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, "${ExifInterface.ORIENTATION_ROTATE_90}")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "12/1,0/1,0/1"); setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N"); saveAttributes()
        }
        val b = PhotoFiles.loadFresh(c)
        assertEquals(750 to 3000, b.width to b.height); near(Color.RED, b, 300, 100)
        val plain = com.lifestyletracker.voice.VoiceFiles.decrypt(PhotoFiles.file(c, PhotoFiles.save(c, b)).readBytes())
        assertNull(ExifInterface(plain.inputStream()).getAttribute(ExifInterface.TAG_GPS_LATITUDE))
    }

    @Test fun onlyLostPhotosAreCleanedUp() = runBlocking {
        val used = PhotoFiles.save(c, picture()); val lost = PhotoFiles.save(c, picture())
        repo.dao.save(note(used))
        assertEquals("new ones may belong to a note that is still being written", 0, PhotoFiles.clean(c))
        assertEquals(1, PhotoFiles.clean(c, System.currentTimeMillis() + 2 * day))
        assertNotNull(PhotoFiles.load(c, used)); assertNull(PhotoFiles.load(c, lost))
    }

    @Test fun backupDeleteAndImportWorkWithPhotos() = runBlocking {
        val id = PhotoFiles.save(c, picture())
        repo.dao.save(note(id))
        val backup = Backup.fromJson(repo.snapshot().toJson())
        File(c.cacheDir, "csv.zip").outputStream().use { backup.writeCsvZip(it, java.time.ZoneId.systemDefault()) }
        DataActions.deleteAll(c)
        assertEquals(0, PhotoFiles.folder(c).list()!!.size); assertEquals(0, repo.dao.allNotes().size)
        DataActions.import(c, backup)
        assertEquals(listOf(id), repo.dao.allNotes().single().photoList())
        assertNull("the photo itself isn't in the backup", PhotoFiles.load(c, id))
        // A file name from outside can never lead out of the photo folder.
        assertEquals(listOf("ok-1"), note("../../databases/x a/b ok-1").photoList())
    }

    @Test fun aFullBackupBringsBackPhotosAndRecordings() = runBlocking {
        val id = PhotoFiles.save(c, picture()); val stray = PhotoFiles.save(c, picture()); repo.dao.save(note(id))
        val sound = ByteArray(5000) { (it * 7).toByte() }
        com.lifestyletracker.voice.VoiceFiles.unfinished(c, "v1").writeBytes(sound); com.lifestyletracker.voice.VoiceFiles.lock(c, "v1"); repo.dao.save(com.lifestyletracker.data.VoiceNote("v1", 5, 1000))
        val zip = File(c.cacheDir, "full.zip"); val from = Uri.fromFile(zip)
        assertEquals("Saved 2 entries, 1 photo, 1 recording.", DataActions.export(c, from, csv = false))
        val names = java.util.zip.ZipFile(zip).use { z -> z.entries().toList().map { it.name } }
        assertEquals(listOf("backup.json", "photos/$id.jpg", "recordings/v1.aac"), names); assertFalse(names.any { stray in it })
        DataActions.deleteAll(c); assertFalse(com.lifestyletracker.voice.VoiceFiles.file(c, "v1").exists())
        assertEquals("Import finished. Brought back 1 photo and 1 recording.", DataActions.import(c, DataActions.read(c, from), from))
        near(Color.RED, PhotoFiles.load(c, id)!!, 50, 100); org.junit.Assert.assertArrayEquals(sound, com.lifestyletracker.voice.VoiceFiles.read(c, "v1"))
        assertFalse("still locked on the phone", "JFIF" in PhotoFiles.file(c, id).readBytes().toString(Charsets.ISO_8859_1))
        assertEquals("a second time changes nothing", "Import finished.", DataActions.import(c, DataActions.read(c, from), from))
        zip.delete(); Unit
    }

    @Test fun strangeZipFilesDoNoHarm() = runBlocking {
        val zip = File(c.cacheDir, "bad.zip"); val from = Uri.fromFile(zip)
        fun make(vararg files: Pair<String, ByteArray>) = java.util.zip.ZipOutputStream(zip.outputStream()).use { z -> files.forEach { (n, b) -> z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(b); z.closeEntry() } }
        make("notes.csv" to byteArrayOf(1)); org.junit.Assert.assertThrows(com.lifestyletracker.data.BackupException::class.java) { runBlocking { DataActions.read(c, from) } }
        repo.dao.save(note("p1")); val json = repo.snapshot().toJson().toByteArray()
        // Android refuses names that lead out of the folder. Should that ever change, the name still isn't one of ours.
        make("photos/../../evil.jpg" to byteArrayOf(1), "backup.json" to json); runCatching { DataActions.import(c, DataActions.read(c, from), from) }
        make("photos/unknown.jpg" to byteArrayOf(1), "backup.json" to json)
        assertEquals("Import finished.", DataActions.import(c, DataActions.read(c, from), from)); assertEquals(0, PhotoFiles.folder(c).list()!!.size)
        assertFalse(File(c.noBackupFilesDir, "evil.enc").exists()); zip.writeBytes(json); assertEquals(1, DataActions.read(c, from).notes.size); zip.delete(); Unit
    }

    @Test fun aPickedPhotoIsCopied() {
        val f = File(c.filesDir, "pick.jpg"); f.outputStream().use { picture().compress(Bitmap.CompressFormat.JPEG, 90, it) }
        PhotoFiles.copyFrom(c, Uri.fromFile(f))
        assertEquals(400, PhotoFiles.loadFresh(c).width); f.delete(); PhotoFiles.fresh(c).delete()
    }
}
