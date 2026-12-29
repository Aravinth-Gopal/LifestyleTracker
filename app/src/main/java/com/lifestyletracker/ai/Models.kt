package com.lifestyletracker.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** One file of a model. The size tells which file it is, and the SHA-256 fingerprint proves that it is complete and genuine. */
data class ModelFile(val name: String, val size: Long, val sha256: String)

/** A model that the user can import. */
enum class ModelPack(val label: String, val files: List<ModelFile>) {
    WHISPER("Whisper small (English)", listOf(
        ModelFile("small.en-encoder.int8.onnx", 112_442_483, "8bdac288f369aa94ee2194059238c465ed82ea9d47ee8fa4a8c0a891873e462f"),
        ModelFile("small.en-decoder.int8.onnx", 262_223_042, "710ccf890e10f3faa15f51ec346081a2723c9f3adb6e4da81c6573a5a6f877fb"),
        ModelFile("small.en-tokens.txt", 835_554, "306cd27f03c1a714eca7108e03d66b7dc042abe8c258b44c199a7ed9838dd930"),
    )),
    PARAKEET("Parakeet 0.6B v2 (English)", listOf(
        ModelFile("encoder.int8.onnx", 652_282_309, "928beda4b0aeebed5f577a60d7047a798228073fc3d32782ed3e7526f5760353"),
        ModelFile("decoder.int8.onnx", 7_257_753, "4d097bae3bac5c96018d5293ba39f1b657296102b142affda40378f38b020f41"),
        ModelFile("joiner.int8.onnx", 1_739_080, "77a29f3e5ac7d37074e0af465391b80f314015d5b97f0f90c6c7767f1d56f428"),
        ModelFile("tokens.txt", 9_384, "ec182b70dd42113aff6c5372c75cac58c952443eb22322f57bbd7f53977d497d"),
    )),
    GEMMA("Gemma 4 E2B", listOf(
        ModelFile("gemma-4-E2B-it.litertlm", 2_481_831_936L, "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415"),
    ));

    val size get() = files.sumOf { it.size }
}

/** The ways to turn speech into text that can be compared. */
enum class SpeechModel(val label: String, val pack: ModelPack) {
    WHISPER("Whisper small", ModelPack.WHISPER),
    PARAKEET("Parakeet", ModelPack.PARAKEET),
    GEMMA("Gemma, main chip", ModelPack.GEMMA),
    GEMMA_GPU("Gemma, graphics chip", ModelPack.GEMMA);

    companion object { fun of(name: String?) = entries.firstOrNull { it.name == name } }
}

/** The imported model files. They stay outside the encrypted database: they are public files, not personal data. */
object Models {
    /** Space that must stay free after an import, so that the phone keeps working well. Gemma also writes about 0.9 GB of working files. */
    private fun spare(p: ModelPack) = if (p == ModelPack.GEMMA) 1_500_000_000L else 500_000_000L

    fun folder(c: Context, p: ModelPack) = File(File(c.noBackupFilesDir, "models"), p.name.lowercase())
    fun file(c: Context, p: ModelPack, f: ModelFile) = File(folder(c, p), f.name)
    fun has(c: Context, p: ModelPack, f: ModelFile) = file(c, p, f).length() == f.size
    fun installed(c: Context, p: ModelPack) = p.files.all { has(c, p, it) }
    fun missing(c: Context, p: ModelPack) = p.files.filterNot { has(c, p, it) }
    fun delete(c: Context, p: ModelPack) { folder(c, p).deleteRecursively(); AiService.cache(c).deleteRecursively() }

    /** Finds out by size and fingerprint what each file is, whatever its name. Returns one line per file for the user. */
    fun import(c: Context, uris: List<Uri>, progress: (String, Int) -> Unit): List<String> = uris.map { uri ->
        var name = "A file"
        try {
            var size = -1L
            c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst()) { name = it.getString(0) ?: name; if (!it.isNull(1)) size = it.getLong(1) }
            }
            val (pack, file) = ModelPack.entries.flatMap { p -> p.files.map { p to it } }.firstOrNull { it.second.size == size }
                ?: return@map "$name: not one of the model files, or the download isn't complete."
            if (has(c, pack, file)) return@map "$name: already here."
            val folder = folder(c, pack).apply { mkdirs() }
            if (folder.usableSpace < size + spare(pack)) return@map "$name: not enough free space. It needs ${sizeText(size + spare(pack) - folder.usableSpace)} more."
            val part = File(folder, file.name + ".part")
            try {
                if (copy(c, uri, part, size) { progress(name, it) } != file.sha256) return@map "$name: the file is damaged. Please download it again."
                if (!part.renameTo(file(c, pack, file))) throw IOException("it can't be saved")
            } finally { part.delete() }
            "$name: imported."
        } catch (e: Exception) {
            "$name: that didn't work (${e.message ?: e.javaClass.simpleName})."
        }
    }

    private fun copy(c: Context, from: Uri, to: File, size: Long, progress: (Int) -> Unit): String {
        val hash = MessageDigest.getInstance("SHA-256")
        val input = c.contentResolver.openInputStream(from) ?: throw IOException("the file can't be opened")
        input.use { i -> to.outputStream().use { o ->
            val buffer = ByteArray(1 shl 20); var done = 0L; var shown = -1
            while (true) {
                val n = i.read(buffer); if (n < 0) break
                o.write(buffer, 0, n); hash.update(buffer, 0, n); done += n
                val percent = (done * 100 / size).toInt(); if (percent != shown) { shown = percent; progress(percent) }
            }
            o.fd.sync()
        } }
        return hash.digest().joinToString("") { "%02x".format(it) }
    }

    fun sizeText(bytes: Long) = if (bytes >= 1_000_000_000) "%.1f GB".format(bytes / 1e9) else if (bytes == 0L) "0 MB" else "${(bytes / 1_000_000).coerceAtLeast(1)} MB"
}
