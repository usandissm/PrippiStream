package com.prippi.stream.torrent

import android.os.StatFs
import com.prippi.stream.TorrentStreamPolicy
import org.libtorrent4j.*
import org.libtorrent4j.swig.*
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/** Only complete, verified pieces can be served from a retired generation.
 * Never truncate a file under a live handle: libtorrent would still advertise it. */
internal class RollingTorrentCache(
    private val session: SessionManager,
    private val info: TorrentInfo,
    private val root: File,
    private val relativePath: String,
    private val windows: TorrentStreamPolicy.Windows,
    private val paused: () -> Boolean,
    private val live: () -> Unit,
    private val peers: tcp_endpoint_vector = tcp_endpoint_vector(),
) {
    private class Slot(val dir: File, val file: File, val pieces: IntRange) {
        val ready = java.util.BitSet()
    }
    private var active: Slot? = null
    private var previous: Slot? = null
    @Volatile var handle: TorrentHandle? = null
        private set
    private var sequence = 0
    private var last = -1
    private var input: RandomAccessFile? = null
    private var opened: Slot? = null

    private fun rotate(first: Int) {
        live()
        previous?.let {
            if (opened === it) closeInput()
            if (!it.dir.deleteRecursively()) throw IOException("Impossibile liberare il buffer precedente")
            previous = null
        }
        val range = windows.window(first, StatFs(root.absolutePath).availableBytes)
        checkSpace((range.last-first+1L)*windows.pieceLength)
        val old = handle
        if (old != null) {
            val slot = checkNotNull(active)
            val connections = peer_info_vector()
            old.swig().get_peer_info(connections)
            if (connections.size > 0) {
                peers.clear()
                for (i in 0 until connections.size) peers.add(connections[i].remote_endpoint())
            }
            // A piece can pass its hash check while the final writes are still queued.
            // Wait before removing the handle or the retired slot may contain holes.
            val done = java.util.concurrent.CountDownLatch(1)
            val listener = object : AlertListener {
                override fun types() = intArrayOf(org.libtorrent4j.alerts.AlertType.CACHE_FLUSHED.swig())
                override fun alert(alert: org.libtorrent4j.alerts.Alert<*>) {
                    if (alert is org.libtorrent4j.alerts.CacheFlushedAlert && alert.handle() == old) done.countDown()
                }
            }
            session.addListener(listener)
            try {
                old.flushCache()
                if (!done.await(3, java.util.concurrent.TimeUnit.SECONDS)) throw IOException("Buffer non sincronizzato")
            } finally { session.removeListener(listener) }
            old.pause()
            // Preserve only pieces verified by libtorrent.
            val verified = old.status(TorrentHandle.QUERY_PIECES).pieces()
            for (p in slot.pieces) {
                if (p < verified.size() && verified.getBit(p)) slot.ready.set(p-slot.pieces.first)
            }
            session.remove(old)
            handle = null
            previous = slot
            active = null
        }
        live()
        val dir = File(root,"window-${sequence++}")
        if (!dir.mkdir()) throw IOException("Cache temporanea non disponibile")
        val file = File(dir, relativePath).canonicalFile
        require(file.toPath().startsWith(dir.canonicalFile.toPath())) { "Percorso torrent non sicuro" }
        val priorities = byte_vector(info.numPieces(), Priority.IGNORE.swig())
        for (p in range) priorities[p] = Priority.DEFAULT.swig()
        val params = add_torrent_params().apply {
            set_ti(info.swig())
            save_path = dir.absolutePath
            storage_mode = storage_mode_t.storage_mode_sparse
            set_piece_priorities(priorities)
            setPeers(this@RollingTorrentCache.peers)
            flags = flags.and_(TorrentFlags.AUTO_MANAGED.inv()).or_(TorrentFlags.PAUSED)
        }
        val error = error_code()
        val torrent = TorrentHandle(session.swig().add_torrent(params,error))
        if (error.value()!=0 || !torrent.isValid) throw IOException("Avvio buffer fallito: "+error.message())
        handle = torrent
        active = Slot(dir,file,range)
        last = -1
        prioritize(first)
        if (!paused()) torrent.resume()
        android.util.Log.i("TorrentLab","window=${sequence} pieces=${range.last-first+1} budget=${windows.budget}")
    }

    private fun checkSpace(bytes: Long) {
        val free = StatFs(root.absolutePath).availableBytes
        if (free < windows.reserve + TorrentStreamPolicy.STREAM_OVERHEAD_BYTES + bytes)
            throw IOException("Spazio insufficiente per il buffer P2P: libero_mib=${free/1048576} riserva_mib=${windows.reserve/1048576} richiesti_mib=${bytes/1048576}")
    }

    private fun prioritize(piece: Int) {
        val torrent = checkNotNull(handle)
        val slot = checkNotNull(active)
        if (last == piece) return
        last = piece
        torrent.clearPieceDeadlines()
        windows.ahead(piece,slot.pieces.last).forEachIndexed { index,p ->
            torrent.setPieceDeadline(p, index*250)
        }
    }

    fun ensure(piece: Int, wait: (Int) -> Unit): File {
        live()

        val cached = previous
        if (cached != null && piece in cached.pieces && cached.ready[piece-cached.pieces.first] && cached.file.exists())
            return cached.file
        if (active?.pieces?.contains(piece) != true) rotate(piece)
        val slot = checkNotNull(active)
        checkSpace(0)
        prioritize(piece)
        wait(piece)
        slot.ready.set(piece-slot.pieces.first)
        // Start fetching the next window while the decoder still has the tail of this one.
        if (slot.pieces.last < windows.video.last &&
            slot.pieces.last in windows.ahead(piece,slot.pieces.last) &&
            (piece..slot.pieces.last).all { checkNotNull(handle).havePiece(it) }) {
            rotate(slot.pieces.last+1)
        }
        return slot.file
    }

    fun read(file: File, position: Long, buffer: ByteArray, offset: Int, count: Int): Int {
        if (opened?.file != file) {
            closeInput()
            input = RandomAccessFile(file,"r")
            opened = active?.takeIf { it.file == file } ?: previous
        }
        val reader = checkNotNull(input)
        if (reader.filePointer != position) reader.seek(position)
        return reader.read(buffer,offset,count)
    }

    fun closeInput() {
        input?.close()
        input = null
        opened = null
    }
}
