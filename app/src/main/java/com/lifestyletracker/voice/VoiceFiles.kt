package com.lifestyletracker.voice

import android.content.Context
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.lifestyletracker.logic.Speech
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The recordings, one encrypted file each. Every file has its own random key, and that key is locked
 * by one that lives in the phone's secure hardware. A playable copy is only ever made in memory.
 */
object VoiceFiles {
    private const val ALIAS = "lifestyle_voice_key"
    private const val TRANSFORM = "AES/GCM/NoPadding"
    private const val IV = 12
    private const val LOCKED_KEY = 32 + 16
    private const val VERSION: Byte = 1

    fun folder(c: Context) = File(c.noBackupFilesDir, "voice").apply { mkdirs() }
    fun file(c: Context, id: String) = File(folder(c), "$id.enc")
    /** The recording while it is being made. It is locked and removed as soon as it is finished. */
    fun unfinished(c: Context, id: String) = File(folder(c), "$id.aac")
    fun size(c: Context) = folder(c).listFiles().orEmpty().sumOf { it.length() }

    /** Locks a finished recording. The open copy is removed only after the locked one is complete. */
    fun lock(c: Context, id: String) {
        val open = unfinished(c, id)
        val part = File(folder(c), "$id.part")
        part.outputStream().use { it.write(encrypt(open.readBytes())); it.fd.sync() }
        if (!part.renameTo(file(c, id))) throw IOException("The recording can't be saved.")
        open.delete()
    }

    fun read(c: Context, id: String): ByteArray = decrypt(file(c, id).readBytes())

    fun delete(c: Context, id: String) { file(c, id).delete() }
    fun deleteAll(c: Context) { folder(c).listFiles().orEmpty().forEach { it.delete() } }

    fun encrypt(plain: ByteArray): ByteArray {
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val outer = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, hardwareKey()) }
        val inner = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES")) }
        return byteArrayOf(VERSION) + outer.iv + outer.doFinal(key) + inner.iv + inner.doFinal(plain)
    }

    fun decrypt(stored: ByteArray): ByteArray {
        if (stored.size < 1 + IV + LOCKED_KEY + IV || stored[0] != VERSION) throw IOException("This recording is damaged.")
        val outer = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, hardwareKey(), GCMParameterSpec(128, stored, 1, IV)) }
        val key = outer.doFinal(stored, 1 + IV, LOCKED_KEY)
        val at = 1 + IV + LOCKED_KEY
        val inner = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, stored, at, IV)) }
        return inner.doFinal(stored, at + IV, stored.size - at - IV)
    }

    @Synchronized private fun hardwareKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }

    /** Lets Android's player and decoder read a recording straight from memory. */
    class InMemory(private val bytes: ByteArray) : MediaDataSource() {
        override fun getSize() = bytes.size.toLong()
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= bytes.size) return -1
            val n = minOf(size.toLong(), bytes.size - position).toInt()
            bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
            return n
        }
        override fun close() = Unit
    }

    /** Unpacks a recording into the plain samples that speech models need. */
    fun samples(recording: ByteArray): ShortArray {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(InMemory(recording))
            val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: throw IOException("There is no sound in this recording.")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).apply { configure(format, null, null, 0); start() }
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE); var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val out = ByteArrayOutputStream(); val info = MediaCodec.BufferInfo()
            var fed = false; var done = false
            while (!done) {
                if (!fed) codec.dequeueInputBuffer(10_000).takeIf { it >= 0 }?.let { i ->
                    val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                    if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true }
                    else { codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0); extractor.advance() }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) codec.outputFormat.let { rate = it.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = it.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
                else if (o >= 0) {
                    val b = codec.getOutputBuffer(o)!!
                    val chunk = ByteArray(info.size); b.position(info.offset); b.get(chunk); out.write(chunk)
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) done = true
                }
            }
            val raw = ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            val all = ShortArray(raw.remaining()).also { raw.get(it) }
            val frames = all.size / channels
            // First channel only, and stretched to 16,000 samples a second if the phone recorded differently.
            return if (rate == Speech.RATE && channels == 1) all
            else ShortArray((frames.toLong() * Speech.RATE / rate).toInt()) { all[(it.toLong() * rate / Speech.RATE).toInt().coerceAtMost(frames - 1) * channels] }
        } finally {
            runCatching { codec?.stop() }; codec?.release(); extractor.release()
        }
    }
}
