package com.lifestyletracker.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.FileProvider
import com.lifestyletracker.ai.AiException
import com.lifestyletracker.ai.AiService
import com.lifestyletracker.app
import com.lifestyletracker.logic.PhotoWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File

/** A try-out: lets Gemma read one photo. Nothing is saved. The photo and the answer are gone when the app closes. */
object PhotoTest {
    data class Result(val picture: Bitmap?, val text: String?, val problem: String?, val seconds: Double, val graphics: Boolean)
    val busy = MutableStateFlow(false)
    val result = MutableStateFlow<Result?>(null)
    private var job: Job? = null

    private fun folder(c: Context) = File(c.cacheDir, "photo")
    /** Where the camera app puts the photo for a moment. */
    fun cameraFile(c: Context) = File(folder(c).apply { mkdirs() }, "camera.jpg")
    fun cameraUri(c: Context): Uri = FileProvider.getUriForFile(c, "${c.packageName}.photos", cameraFile(c))
    fun forget(c: Context) { job?.cancel(); result.value = null; folder(c).deleteRecursively() }

    /** Reads a photo the right way up and no larger than needed. */
    fun load(c: Context, from: Uri): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, from)) { d, info, _ ->
        val (w, h) = PhotoWords.fit(info.size.width, info.size.height)
        d.setTargetSize(w, h); d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    fun jpeg(b: Bitmap): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()

    fun read(c: Context, from: Uri) {
        if (busy.value) return
        busy.value = true; result.value = null
        val app = c.applicationContext
        job = c.app.scope.launch(Dispatchers.Default) {
            var picture: Bitmap? = null
            var graphics = app.app.repo.settings().aiGraphics
            var start = SystemClock.elapsedRealtime()
            fun seconds() = (SystemClock.elapsedRealtime() - start) / 1000.0
            try {
                picture = try { load(app, from) } catch (e: java.io.IOException) { throw AiException("this photo can't be opened.") }
                finally { cameraFile(app).delete() }
                val bytes = jpeg(picture)
                val text = try { AiService.photo(app, bytes, graphics) } catch (e: AiException) {
                    if (!graphics) throw e
                    graphics = false; start = SystemClock.elapsedRealtime() // The graphics chip didn't work, so use the main chip.
                    AiService.photo(app, bytes, false)
                }
                result.value = Result(picture, text, null, seconds(), graphics)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { result.value = Result(picture, null, e.message ?: e.javaClass.simpleName, seconds(), graphics) }
            finally { busy.value = false }
        }
    }
    fun stop() { job?.cancel() }
}
