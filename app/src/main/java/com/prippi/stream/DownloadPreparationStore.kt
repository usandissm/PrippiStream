package com.prippi.stream

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Large episode queues and playback data must not cross Android Binder. */
internal object DownloadPreparationStore {
    const val EXTRA_KEY = "download_preparation_key"
    private val validKey = Regex("[a-f0-9-]{36}")
    private const val MAX_AGE_MS = 24 * 60 * 60 * 1000L

    private fun directory(context: Context) = File(context.cacheDir, "download-preparation")

    fun put(context: Context, payload: JSONObject): String {
        val directory = directory(context).apply { mkdirs() }
        val expires = System.currentTimeMillis() - MAX_AGE_MS
        directory.listFiles().orEmpty().filter { it.lastModified() < expires }.forEach { it.delete() }
        val key = UUID.randomUUID().toString()
        val file = AtomicFile(File(directory, key))
        val out = file.startWrite()
        try {
            out.write(payload.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch (error: Exception) {
            file.failWrite(out)
            throw error
        }
        return key
    }

    fun get(context: Context, key: String): JSONObject? {
        if (!validKey.matches(key)) return null
        return runCatching { JSONObject(AtomicFile(File(directory(context), key)).readFully().toString(Charsets.UTF_8)) }.getOrNull()
    }
}
