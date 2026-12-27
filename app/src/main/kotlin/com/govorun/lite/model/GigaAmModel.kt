package com.govorun.lite.model

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Locale

/** Offline GigaAM v4 RNN-T, with an INT8 encoder and a formatted RU/EN head. */
object GigaAmModel {
    const val ENCODER = "encoder.int8.onnx"
    const val DECODER = "decoder.onnx"
    const val TOKENS = "tokens.txt"
    private const val ASSETS_SUBDIR = "models/gigaam-v4"

    data class ModelFile(val name: String, val sizeBytes: Long, val sha256: String)

    val FILES = listOf(
        ModelFile(ENCODER, 242_986_632L, "1af20471da2556a18af2438b0729c62a020475f72b2f4fce5e01b6fc8f4357c3"),
        ModelFile(DECODER, 6_423_427L, "e92cd311b5a941d2f2e7cc1864548faa8318dc4d87613c262cedb5094afaad4b"),
        ModelFile(TOKENS, 5_961L, "612c6364586d5f263bff74576767e4282729f1bc7ff89d112ac2300cead6f0d9"),
    )
    val TOTAL_BYTES = FILES.sumOf { it.sizeBytes }

    fun modelDir(context: Context) = File(context.filesDir, "models/gigaam-v4-e2e-rnnt")

    // Metadata only on UI thread. Full hashing is performed by ensureInstalled on Engine.audio.
    @Volatile private var verified: List<Pair<Long, Long>>? = null
    private fun metadata(context: Context) = FILES.map {
        val f = File(modelDir(context), it.name)
        Pair(f.length(), f.lastModified())
    }
    fun hasCandidate(context: Context) = FILES.all { file ->
        File(modelDir(context), file.name).length() == file.sizeBytes
    }
    fun isInstalled(context: Context) = hasCandidate(context) && verified == metadata(context)

    private fun correct(file: File, spec: ModelFile): Boolean {
        if (file.length() != spec.sizeBytes) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 255) } == spec.sha256
    }

    fun isBundled(context: Context): Boolean = try {
        val assets = context.assets.list(ASSETS_SUBDIR).orEmpty().toSet()
        FILES.all { it.name in assets }
    } catch (_: java.io.IOException) { false }

    @Synchronized
    fun ensureInstalled(context: Context) {
        val dir = modelDir(context)
        if (!isInstalled(context)) {
            check(dir.isDirectory || dir.mkdirs()) { "Cannot create model directory" }
            RandomAccessFile(File(dir, ".install.lock"), "rw").use { lock ->
                lock.channel.lock().use {
                    installMissing(context, dir)
                    verified = metadata(context)
                }
            }
        }
        // Only the app-owned model cache is obsolete. Personal dictionaries live elsewhere.
        val previous = File(dir.parentFile, "gigaam-v3-e2e-rnnt")
        if (previous.isDirectory) {
            for (part in listOf("encoder_int8.onnx", "decoder.onnx", "joint.onnx", "tokens.txt")) {
                File(previous, "gigaam_v3_e2e_rnnt_$part").delete()
            }
            previous.delete()
        }
    }

    private fun installMissing(context: Context, dir: File) {
        for (file in FILES) {
            val target = File(dir, file.name)
            if (correct(target, file)) continue
            val temporary = File(dir, file.name + ".partial")
            try {
                context.assets.open("$ASSETS_SUBDIR/${file.name}").use { input ->
                    temporary.outputStream().use { output -> input.copyTo(output) }
                }
                check(correct(temporary, file) && temporary.renameTo(target)) {
                    "Incomplete bundled model: ${file.name}"
                }
            } finally {
                temporary.delete()
            }
        }
    }
}
