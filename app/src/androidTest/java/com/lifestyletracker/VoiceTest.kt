package com.lifestyletracker

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lifestyletracker.ai.AiException
import com.lifestyletracker.ai.AiService
import com.lifestyletracker.ai.ModelPack
import com.lifestyletracker.ai.Models
import com.lifestyletracker.ai.NoteWork
import com.lifestyletracker.ai.SpeechModel
import com.lifestyletracker.data.AiStep
import com.lifestyletracker.data.Note
import com.lifestyletracker.data.Transcript
import com.lifestyletracker.data.VoiceNote
import com.lifestyletracker.logic.Speech
import com.lifestyletracker.photo.PhotoTest
import com.lifestyletracker.voice.OldAudio
import com.lifestyletracker.voice.Voice
import com.lifestyletracker.voice.VoiceFiles
import com.lifestyletracker.voice.VoiceService
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Runs inside the separate "Lifestyle DEV" app, never inside the app that holds the user's data. */
@RunWith(AndroidJUnit4::class)
class VoiceTest {
    private val c: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo = c.app.repo
    private fun argument(name: String): String? = InstrumentationRegistry.getArguments().getString(name)

    @Before fun clean() = runBlocking {
        assertTrue(c.packageName.endsWith(".dev"))
        VoiceFiles.deleteAll(c); repo.deleteEverything()
    }

    private fun tone(seconds: Int) = ShortArray(Speech.RATE * seconds) { (8000 * sin(2 * PI * 440 * it / Speech.RATE)).toInt().toShort() }

    /** Packs samples the way the recorder does: AAC with a small header before every piece. */
    private fun aac(sound: ShortArray): ByteArray {
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, Speech.RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_BIT_RATE, 48_000)
        }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val raw = ByteBuffer.allocate(sound.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply { asShortBuffer().put(sound) }.array()
        val out = ByteArrayOutputStream(); val info = MediaCodec.BufferInfo(); var at = 0; var fed = false
        while (true) {
            if (!fed) codec.dequeueInputBuffer(10_000).takeIf { it >= 0 }?.let { i ->
                val b = codec.getInputBuffer(i)!!; val n = minOf(b.remaining(), raw.size - at)
                b.put(raw, at, n); val time = at / 2 * 1_000_000L / Speech.RATE; at += n; fed = at == raw.size
                codec.queueInputBuffer(i, 0, n, time, if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
            }
            val o = codec.dequeueOutputBuffer(info, 10_000)
            if (o < 0) continue
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                val n = info.size + 7 // 16,000 samples a second is number 8 in the format's list
                out.write(byteArrayOf(0xFF.toByte(), 0xF1.toByte(), (1 shl 6 or (8 shl 2)).toByte(), (1 shl 6 or (n shr 11)).toByte(), (n shr 3).toByte(), ((n and 7 shl 5) or 0x1F).toByte(), 0xFC.toByte()))
                out.write(ByteArray(info.size).also { codec.getOutputBuffer(o)!!.apply { position(info.offset); get(it) } })
            }
            codec.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        codec.stop(); codec.release()
        return out.toByteArray()
    }

    @Test fun aRecordingOnDiskIsUnreadableAndComesBackWhole() {
        val sound = aac(tone(3))
        VoiceFiles.unfinished(c, "a").writeBytes(sound)
        VoiceFiles.lock(c, "a")
        assertFalse("the open copy is gone", VoiceFiles.unfinished(c, "a").exists())
        val stored = VoiceFiles.file(c, "a").readBytes()
        assertFalse(String(stored, Charsets.ISO_8859_1).contains(String(sound, 100, 40, Charsets.ISO_8859_1)))
        assertArrayEquals(sound, VoiceFiles.read(c, "a"))
        stored[stored.size / 2]++
        assertThrows(Exception::class.java) { VoiceFiles.decrypt(stored) }
    }

    @Test fun samplesKeepTheirLengthAndPitch() {
        val back = VoiceFiles.samples(aac(tone(3)))
        assertTrue("${back.size}", abs(back.size - Speech.RATE * 3) < 4000)
        val middle = back.copyOfRange(Speech.RATE, Speech.RATE * 2)
        val crossings = (1 until middle.size).count { middle[it - 1] < 0 && middle[it] >= 0 }
        assertTrue("$crossings", crossings in 430..450)
    }

    @Test fun aCutOffRecordingIsKept() = runBlocking {
        VoiceFiles.unfinished(c, "cut").writeBytes(aac(tone(2)).let { it.copyOf(it.size - 50) })
        repeat(2) { VoiceService.recover(c) }
        val n = repo.dao.allVoiceNotes().single()
        assertEquals("cut", n.id); assertTrue("${n.durationMs}", n.durationMs in 1700..2300)
        assertTrue(VoiceFiles.file(c, "cut").exists()); assertFalse(VoiceFiles.unfinished(c, "cut").exists())
    }

    @Test fun deletingAndBackupWork() = runBlocking {
        val n = VoiceNote(createdAt = 5, durationMs = 1000, text = "hello")
        VoiceFiles.unfinished(c, n.id).writeBytes(aac(tone(1))); VoiceFiles.lock(c, n.id)
        repo.dao.save(n); repo.dao.save(Transcript(n.id, SpeechModel.WHISPER.name, "hallo", 1, 2, 30.5, 9))
        val backup = repo.snapshot()
        Voice.delete(c, n)
        assertFalse(VoiceFiles.file(c, n.id).exists())
        assertEquals(0, repo.dao.allVoiceNotes().size + repo.dao.allTranscripts().size)
        repo.restore(backup)
        assertEquals("hello", repo.dao.allVoiceNotes().single().text); assertEquals("hallo", repo.dao.allTranscripts().single().text)
        com.lifestyletracker.ui.DataActions.deleteAll(c)
        assertEquals(0L, VoiceFiles.size(c)); assertEquals(0, repo.dao.allVoiceNotes().size)
    }

    @Test fun wrongFilesAreRefused() {
        val before = ModelPack.entries.filter { Models.installed(c, it) }
        val small = File(c.cacheDir, "holiday.jpg").apply { writeText("not a model") }
        // The right size, but the wrong content.
        val fake = File(c.cacheDir, "tokens.txt").apply { writeBytes(ByteArray(9384)) }
        val lines = Models.import(c, listOf(Uri.fromFile(small))) { _, _ -> }
        assertTrue(lines.single(), "not one of the model files" in lines.single())
        assertEquals(before, ModelPack.entries.filter { Models.installed(c, it) })
        small.delete(); fake.delete()
    }

    @Test fun aMissingModelGivesAClearAnswer() = runBlocking {
        val missing = SpeechModel.entries.firstOrNull { !Models.installed(c, it.pack) }
        assumeTrue(missing != null)
        val e = runCatching { AiService.transcribe(c, missing!!, tone(1)) }.exceptionOrNull()
        assertTrue("$e", e is AiException && "isn't installed" in e.message!!)
    }

    @Test fun oldRecordingsGoButTheirTextsStay() = runBlocking {
        val day = 86_400_000L; val now = System.currentTimeMillis()
        suspend fun put(id: String, daysOld: Int, step: AiStep = AiStep.NONE, words: Boolean = true) {
            VoiceFiles.unfinished(c, id).writeBytes(byteArrayOf(1, 2, 3)); VoiceFiles.lock(c, id)
            repo.dao.save(VoiceNote(id, now - daysOld * day - 1000, 1000, step = step))
            if (words) repo.dao.save(Note(id = "n-$id", text = "neat $id", original = "rough $id", createdAt = 1, updatedAt = 1, voiceId = id))
        }
        put("old", 10); put("new", 2); put("waiting", 10, AiStep.WAITING, words = false); put("silent", 10, AiStep.FAILED, words = false); put("untouched", 10, words = false)
        fun left() = VoiceFiles.folder(c).listFiles()!!.map { it.nameWithoutExtension }.toSet()
        assertEquals("off at first", 0, OldAudio.clean(c)); assertEquals(5, left().size)
        repo.updateSettings { it.copy(audioKeepDays = 7) }
        assertEquals(1, OldAudio.clean(c)); assertEquals(setOf("new", "waiting", "silent", "untouched"), left())
        val note = repo.dao.note("n-old")!!
        assertEquals("neat old", note.text); assertEquals("rough old", note.original); assertEquals("old", repo.dao.voiceNote("old")!!.id)
        VoiceService.recover(c); assertEquals(1, OldAudio.clean(c, now + 6 * day)); Unit
    }

    /** Without any model nothing may get lost or stuck. */
    @Test fun withoutAModelRecordingsSimplyWait() = runBlocking {
        assumeTrue(ModelPack.entries.none { Models.installed(c, it) })
        VoiceFiles.unfinished(c, "w").writeBytes(aac(tone(1))); VoiceFiles.lock(c, "w")
        repo.dao.save(VoiceNote("w", 1, 1000, step = AiStep.WAITING))
        repo.dao.save(Note(id = "t", text = "typed", createdAt = 1, updatedAt = 1, step = AiStep.WAITING))
        NoteWork.kick(c); NoteWork.run(c)
        assertEquals(AiStep.WAITING, repo.dao.voiceNote("w")!!.step); assertEquals("typed", repo.dao.note("t")!!.text)
        repo.saveTyped("no model"); assertEquals(AiStep.NONE, repo.dao.allNotes().single { it.text == "no model" }.step)
    }

    /** Runs only with "-e neat yes" and Gemma in place. Shows what Gemma makes of every line in rough.txt. */
    @Test fun gemmaMakesRoughNotesNeat() = runBlocking {
        assumeTrue(argument("neat") == "yes")
        val lines = File(c.filesDir, "rough.txt").readLines().filter { it.isNotBlank() }
        AiService.writing(c) { lines.forEachIndexed { i, rough ->
            val t = System.currentTimeMillis(); val neat = tidy(rough, false); val check = com.lifestyletracker.logic.Neat.check(rough, neat)
            Log.i("NeatTest", "#$i ${System.currentTimeMillis() - t} ms usable=${check.usable} ${check.remarks}\n$neat".replace("\n", " | "))
        } }
    }

    @Test fun aPhotoIsMadeSmallerAndTheRightWayUp() {
        val file = PhotoTest.cameraFile(c)
        val big = android.graphics.Bitmap.createBitmap(4000, 3000, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
        file.outputStream().use { big.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
        // Phones save photos sideways and add "turn me by 90 degrees".
        android.media.ExifInterface(file.path).apply { setAttribute(android.media.ExifInterface.TAG_ORIENTATION, "6"); saveAttributes() }
        val b = PhotoTest.load(c, PhotoTest.cameraUri(c))
        assertEquals(1536, b.width); assertEquals(2048, b.height)
        PhotoTest.forget(c); assertFalse(file.exists())
    }

    /** Runs only with "-e photo yes" and Gemma in place. Shows what Gemma reads in every picture in files/photos. */
    @Test fun gemmaReadsPhotos() = runBlocking {
        assumeTrue(argument("photo") == "yes")
        File(c.filesDir, "photos").listFiles()!!.sorted().forEach { f ->
            val t = System.currentTimeMillis()
            val text = runCatching { AiService.photo(c, PhotoTest.jpeg(PhotoTest.load(c, Uri.fromFile(f))), false) }.getOrElse { "FAILED ${it.message}" }
            Log.i("PhotoTest", "${f.name} ${System.currentTimeMillis() - t} ms | " + text.replace("\n", " | "))
        }
    }

    /** Runs only with "-e whole yes" and Gemma in place. */
    @Test fun longNotesWaitForTheCharger() = runBlocking {
        assumeTrue(argument("whole") == "yes")
        fun shell(s: String) = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(s).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
        val jobs = c.getSystemService(android.app.job.JobScheduler::class.java)
        repo.updateSettings { it.copy(longFromMin = 1, aiGraphics = false) }
        val long = List(40) { "i read page number ${it + 2}" }.joinToString(" and then ")
        try {
            shell("dumpsys battery unplug"); Thread.sleep(1500)
            repo.dao.save(Note(id = "long", text = long, createdAt = 1, updatedAt = 1, step = AiStep.WAITING))
            NoteWork.kick(c); NoteWork.run(c)
            assertEquals("waits without the charger", AiStep.WAITING, repo.dao.note("long")!!.step)
            assertTrue(jobs.getPendingJob(71)!!.isRequireCharging)
        } finally { shell("dumpsys battery reset"); NoteWork.cancel(c) }
    }

    /** Runs only with "-e find yes" and Gemma in place. Shows what is found in every line of rough.txt. */
    @Test fun gemmaFindsThingsInNotes() = runBlocking {
        assumeTrue(argument("find") == "yes")
        val at = java.time.LocalDateTime.parse("2026-12-28T14:00").atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val f = java.text.SimpleDateFormat("EEE d MMM HH:mm", java.util.Locale.ENGLISH)
        AiService.writing(c) { File(c.filesDir, "rough.txt").readLines().filter { it.isNotBlank() }.forEachIndexed { i, rough ->
            val t = System.currentTimeMillis(); val answer = find(rough, false)
            val found = com.lifestyletracker.logic.Finds.read(answer, rough, "n", at, java.time.ZoneId.systemDefault(), 240, 600)
            Log.i("FindTest", "#$i ${System.currentTimeMillis() - t} ms: " + answer.trim().replace("\n", " // ") + " ==> " + found.joinToString("; ") { s -> "${s.kind} '${s.title}' ${s.at?.let { f.format(it) } ?: s.choices().joinToString(" or ") { f.format(it) }.ifEmpty { "-" }}${if (s.repeat.name == "NONE") "" else " " + s.repeat}${s.minutes?.let { " $it min" } ?: ""}${if (s.energy ?: s.mood != null) " energy ${s.energy} mood ${s.mood}" else ""}" })
        } }
    }

    /** Runs only with "-e whole yes": a recording becomes text, then a neat note, with everything kept. */
    @Test fun aRecordingBecomesANeatNote() = runBlocking {
        assumeTrue(argument("whole") == "yes")
        VoiceFiles.unfinished(c, "v").writeBytes(aac(wav("rough"))); VoiceFiles.lock(c, "v")
        repo.dao.save(VoiceNote("v", 5000, 9000, step = AiStep.WAITING))
        NoteWork.run(c)
        val n = repo.dao.allNotes().single()
        Log.i("NeatTest", "said: ${n.original} | neat: ${n.text} | ${n.remark}")
        assertEquals("v", n.voiceId); assertEquals(5000, n.createdAt); assertEquals(AiStep.NONE, n.step); assertTrue(n.original != null && n.text.isNotBlank())
        assertEquals(AiStep.NONE, repo.dao.voiceNote("v")!!.step); assertTrue(VoiceFiles.file(c, "v").exists())
        assertFalse("the graphics chip failed here, so the app remembers the main chip", repo.settings().aiGraphics)
    }

    /** Runs only with "-e sample yes". Leaves two recordings with real speech for looking at the screens. */
    @Test fun leavesSampleRecordings() = runBlocking {
        assumeTrue(argument("sample") == "yes")
        listOf("speech", "long").forEachIndexed { i, name ->
            val said = File(c.filesDir, "$name.txt").readText(); val sound = wav(name)
            VoiceFiles.unfinished(c, name).writeBytes(aac(sound)); VoiceFiles.lock(c, name)
            repo.dao.save(VoiceNote(name, System.currentTimeMillis() - i * 3_600_000L, sound.size * 1000L / Speech.RATE, said))
        }
    }

    private fun wav(name: String): ShortArray {
        val wav = File(c.filesDir, "$name.wav").readBytes()
        val start = String(wav, 0, 100, Charsets.ISO_8859_1).indexOf("data") + 8
        return ShortArray((wav.size - start) / 2).also { ByteBuffer.wrap(wav, start, wav.size - start).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
    }

    /** Runs only with "-e model WHISPER", after the model and speech.wav have been put in place. */
    @Test fun aRealModelUnderstandsSpeech() = runBlocking {
        val name = argument("model"); assumeTrue(name != null)
        val file = argument("wav") ?: "speech"
        val said = File(c.filesDir, "$file.txt").readText()
        val sound = wav(file)
        // Through the recorder's format, as in real life.
        val heard = AiService.transcribe(c, SpeechModel.valueOf(name!!), VoiceFiles.samples(aac(sound)))
        val right = Speech.percentRight(listOf(said to heard.text))!!
        Log.i("VoiceTest", "$name: $right% right, ${sound.size / Speech.RATE} s of speech, load ${heard.loadMs} ms, run ${heard.runMs} ms: ${heard.text}")
        assertTrue("$name got $right%: ${heard.text}", right >= 80)
    }
}
