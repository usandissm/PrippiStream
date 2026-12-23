package com.prippi.stream.torrent

import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams

/** libtorrent's process-wide native initialization/teardown must not overlap. */
internal object NativeTorrentLifecycle {
    private val lock = Any()

    fun start(manager: SessionManager, params: SessionParams, before: () -> Unit = {}, after: () -> Unit = {}) {
        synchronized(lock) {
            before()
            try { manager.start(params) } finally { after() }
        }
    }

    fun stop(manager: SessionManager?) {
        synchronized(lock) { manager?.stop() }
    }
}
