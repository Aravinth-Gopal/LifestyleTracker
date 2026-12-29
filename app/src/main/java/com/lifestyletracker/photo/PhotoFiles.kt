package com.lifestyletracker.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.util.LruCache
import androidx.core.content.FileProvider
import com.lifestyletracker.app
import com.lifestyletracker.data.Note
import com.lifestyletracker.data.newId
import com.lifestyletracker.logic.Frame
import com.lifestyletracker.voice.VoiceFiles
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/** The photos in notes, one encrypted file each, locked the same way as the recordings. */
object PhotoFiles {
    /** Longest side in pixels. Enough to read a full page of handwriting, at about 1 MB a photo. */
    const val LONGEST = 3000
    private const val DAY = 24 * 3_600_000L
    /** Small pictures for the list, in memory only. */
    private val small = object : LruCache<String, Bitmap>(24 * 1024 * 1024) { override fun sizeOf(key: String, b: Bitmap) = b.allocationByteCount }

    fun folder(c: Context) = File(c.noBackupFilesDir, "photos").apply { mkdirs() }
    fun file(c: Context, id: String) = File(folder(c), "$id.enc")
    fun size(c: Context) = folder(c).listFiles().orEmpty().sumOf { it.length() }

    /** The new photo while it is being cropped. The camera app writes it here. It is removed right after. */
    fun fresh(c: Context) = File(File(c.cacheDir, "photo").apply { mkdirs() }, "note.jpg")
    fun freshUri(c: Context): Uri = FileProvider.getUriForFile(c, "${c.packageName}.photos", fresh(c))
    fun copyFrom(c: Context, from: Uri) {
        (c.contentResolver.openInputStream(from) ?: throw IOException("This photo can't be opened.")).use { i -> fresh(c).outputStream().use { i.copyTo(it) } }
    }

    /** Saves the photo as a new file and returns its name. The place where it was taken is not kept. */
    fun save(c: Context, b: Bitmap): String {
        val id = newId()
        val part = File(folder(c), "$id.part")
        part.outputStream().use { it.write(VoiceFiles.encrypt(ByteArrayOutputStream().also { o -> b.compress(Bitmap.CompressFormat.JPEG, 88, o) }.toByteArray())); it.fd.sync() }
        if (!part.renameTo(file(c, id))) { part.delete(); throw IOException("The photo can't be saved.") }
        return id
    }

    /** Null when the photo isn't on this phone, for example after importing a backup. */
    fun load(c: Context, id: String, longest: Int = LONGEST): Bitmap? {
        val key = "$id@$longest"
        small.get(key)?.let { return it }
        val f = file(c, id).takeIf { it.exists() } ?: return null
        val b = runCatching { decode(ImageDecoder.createSource(ByteBuffer.wrap(VoiceFiles.decrypt(f.readBytes()))), longest) }.getOrNull() ?: return null
        if (longest <= 600) small.put(key, b)
        return b
    }
    fun loadFresh(c: Context): Bitmap = decode(ImageDecoder.createSource(fresh(c)), LONGEST)

    /** The right way up, because the decoder follows the turn mark that cameras write. */
    private fun decode(from: ImageDecoder.Source, longest: Int): Bitmap = ImageDecoder.decodeBitmap(from) { d, info, _ ->
        val big = maxOf(info.size.width, info.size.height)
        if (big > longest) d.setTargetSize((info.size.width.toLong() * longest / big).toInt().coerceAtLeast(1), (info.size.height.toLong() * longest / big).toInt().coerceAtLeast(1))
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }

    fun turn(b: Bitmap, right: Boolean): Bitmap = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(if (right) 90f else -90f) }, false)
    fun crop(b: Bitmap, frame: Frame): Bitmap = frame.cut(b.width, b.height).let { Bitmap.createBitmap(b, it.x, it.y, it.width, it.height) }

    fun delete(c: Context, id: String) { file(c, id).delete(); small.snapshot().keys.filter { it.startsWith("$id@") }.forEach { small.remove(it) } }
    fun deleteAll(c: Context) { folder(c).listFiles().orEmpty().forEach { it.delete() }; fresh(c).delete(); small.evictAll() }

    /** Removes photos that never became part of a note, for example because the phone switched off while writing. A day old at least. */
    suspend fun clean(c: Context, now: Long = System.currentTimeMillis()): Int {
        val used = c.app.repo.dao.allNotes().flatMap(Note::photoList).toSet()
        val lost = folder(c).listFiles().orEmpty().filter { it.nameWithoutExtension !in used && now - it.lastModified() > DAY }
        lost.forEach { it.delete() }
        // A photo that was still being cropped when Android closed the app.
        fresh(c).let { if (it.exists() && now - it.lastModified() > DAY) it.delete() }
        return lost.size
    }
}
