package com.prippi.stream

/** The cursor belongs to the UI until the last key is released and settles. */
internal class TorrentScrub {
    var target: Long? = null
        private set
    private var held: Int? = null

    fun move(key: Int, position: Long, delta: Long, duration: Long): Long {
        held = key
        return ((target ?: position) + delta).coerceIn(0, duration).also { target = it }
    }

    fun release(key: Int): Boolean {
        if (held != key) return false
        held = null
        return true
    }

    fun take(): Long? {
        if (held != null) return null
        return target.also { cancel() }
    }

    fun cancel() {
        held = null
        target = null
    }
}
