package com.lifestyletracker.data

import android.content.Context
import android.net.Uri
import com.lifestyletracker.app
import com.lifestyletracker.photo.PhotoFiles
import com.lifestyletracker.voice.VoiceFiles
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** One zip file with everything: the entries as backup.json, then every photo and recording as an ordinary file. */
object FullBackup {
    private const val ENTRIES = "backup.json"
    private const val PHOTOS = "photos/"
    private const val SOUNDS = "recordings/"
    private const val MOST_TEXT = 100 * 1024 * 1024
    private const val MOST_FILE = 60 * 1024 * 1024
    private val plain = Regex("[A-Za-z0-9-]{1,80}")

    data class Count(val photos: Int = 0, val sounds: Int = 0, val failed: Int = 0)

    private fun photoNames(b: Backup) = b.notes.flatMap { it.photoList() }.distinct()
    private fun soundNames(b: Backup) = b.voiceNotes.map { it.id }.filter { plain.matches(it) }.distinct()

    suspend fun write(c: Context, b: Backup, to: OutputStream): Count {
        var photos = 0; var sounds = 0; var failed = 0
        ZipOutputStream(to).use { zip ->
            zip.putNextEntry(ZipEntry(ENTRIES)); zip.write(b.toJson().toByteArray()); zip.closeEntry()
            // Pictures and sound are compressed already.
            zip.setLevel(Deflater.NO_COMPRESSION)
            fun add(name: String, read: () -> ByteArray): Boolean {
                // Read first, so that a damaged file leaves no half entry behind.
                val bytes = try { read() } catch (e: Exception) { failed++; return false }
                zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry(); return true
            }
            photoNames(b).filter { PhotoFiles.file(c, it).exists() }.forEach { id -> if (add("$PHOTOS$id.jpg") { VoiceFiles.decrypt(PhotoFiles.file(c, id).readBytes()) }) photos++ }
            soundNames(b).filter { VoiceFiles.file(c, it).exists() }.forEach { id -> if (add("$SOUNDS$id.aac") { VoiceFiles.read(c, id) }) sounds++ }
        }
        return Count(photos, sounds, failed)
    }

    private fun InputStream.limited(most: Int): ByteArray = readNBytes(most + 1).also { if (it.size > most) throw BackupException("This file is too large to be a LifestyleTracker backup.") }
    private fun open(c: Context, from: Uri) = (c.contentResolver.openInputStream(from) ?: throw IOException("The file can't be opened.")).buffered()

    private fun isZip(c: Context, from: Uri) = open(c, from).use { it.read() == 'P'.code && it.read() == 'K'.code }

    /** Reads the entries only, from a full backup or from an older one without photos and recordings. */
    fun read(c: Context, from: Uri): Backup {
        if (!isZip(c, from)) return Backup.fromJson(open(c, from).use { it.limited(MOST_TEXT) }.toString(Charsets.UTF_8))
        ZipInputStream(open(c, from)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name == ENTRIES) return Backup.fromJson(zip.limited(MOST_TEXT).toString(Charsets.UTF_8))
            }
        }
        throw BackupException("This isn't a LifestyleTracker backup. A spreadsheet export can't be imported.")
    }

    /** Brings back photos and recordings that belong to an entry and aren't on this phone. Nothing here is overwritten. */
    suspend fun restoreFiles(c: Context, from: Uri): Count {
        if (!isZip(c, from)) return Count()
        val photosWanted = c.app.repo.dao.allNotes().flatMap { it.photoList() }.toSet()
        val soundsWanted = c.app.repo.dao.allVoiceNotes().map { it.id }.filter { plain.matches(it) }.toSet()
        var photos = 0; var sounds = 0; var failed = 0
        ZipInputStream(open(c, from)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val photo = e.name.startsWith(PHOTOS)
                val id = when { photo -> e.name.removePrefix(PHOTOS).removeSuffix(".jpg"); e.name.startsWith(SOUNDS) -> e.name.removePrefix(SOUNDS).removeSuffix(".aac"); else -> continue }
                if (id !in (if (photo) photosWanted else soundsWanted)) continue
                val file = if (photo) PhotoFiles.file(c, id) else VoiceFiles.file(c, id)
                if (file.exists()) continue
                val bytes = zip.limited(MOST_FILE)
                val part = java.io.File(file.parentFile, "$id.part")
                try {
                    part.outputStream().use { it.write(VoiceFiles.encrypt(bytes)); it.fd.sync() }
                    if (!part.renameTo(file)) throw IOException("The file can't be saved.")
                    if (photo) photos++ else sounds++
                } catch (x: IOException) { failed++ } finally { part.delete() }
            }
        }
        return Count(photos, sounds, failed)
    }
}
