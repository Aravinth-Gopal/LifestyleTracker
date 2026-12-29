package com.lifestyletracker.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class DatabaseKeyLostException(cause: Throwable? = null) :
    Exception("The key that unlocks your data can't be read. Nothing has been deleted.", cause)

/**
 * The database is locked with a random key. That key is itself encrypted by a second key which
 * lives in the phone's secure hardware (Android Keystore) and can't be copied off the phone.
 */
object DatabaseKey {
    private const val ALIAS = "lifestyle_db_key"
    private const val TRANSFORM = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12

    fun loadOrCreate(context: Context, database: File): ByteArray {
        val file = File(context.noBackupFilesDir, database.name + ".key")
        val raw = when {
            file.exists() -> try {
                decrypt(AtomicFile(file).readFully())
            } catch (e: Exception) {
                throw DatabaseKeyLostException(e)
            }
            // Data without its key: stop, rather than quietly replacing it with an empty database.
            database.exists() -> throw DatabaseKeyLostException()
            else -> ByteArray(32).also { SecureRandom().nextBytes(it); write(file, encrypt(it)) }
        }
        // SQLCipher's format for a raw 256-bit key: x'...hex...'
        return "x'${raw.joinToString("") { "%02x".format(it) }}'".toByteArray(Charsets.US_ASCII)
    }

    private fun write(file: File, bytes: ByteArray) {
        val atomic = AtomicFile(file)
        val out = atomic.startWrite()
        try {
            out.write(bytes)
            atomic.finishWrite(out)
        } catch (e: Exception) {
            atomic.failWrite(out)
            throw e
        }
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, hardwareKey(create = true)) }
        return cipher.iv + cipher.doFinal(plain)
    }

    private fun decrypt(stored: ByteArray): ByteArray {
        val spec = GCMParameterSpec(128, stored, 0, IV_BYTES)
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, hardwareKey(create = false), spec) }
        return cipher.doFinal(stored, IV_BYTES, stored.size - IV_BYTES)
    }

    private fun hardwareKey(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create) { "Keystore key is missing" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
        }.generateKey()
    }
}
