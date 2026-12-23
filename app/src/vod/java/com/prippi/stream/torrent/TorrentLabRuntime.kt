package com.prippi.stream.torrent

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.prippi.stream.TorrentPlaybackRuntime
import com.prippi.stream.TorrentPlaybackRuntime.Phase
import com.prippi.stream.TorrentPlaybackRuntime.Status
import com.prippi.stream.TorrentStreamPolicy
import org.libtorrent4j.*
import org.libtorrent4j.swig.settings_pack
import java.io.File
import java.io.IOException

import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** One player-owned torrent, never attached to the offline download service. */
class TorrentLabRuntime : TorrentPlaybackRuntime {
    private val closed = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    private val lock = Any()
    private var manager: SessionManager? = null
    @Volatile private var cache: RollingTorrentCache? = null
    private val handle: TorrentHandle? get() = cache?.handle
    private var directory: File? = null
    private var selected: Selected? = null
    private var report: (Status) -> Unit = {}
    private var lastStatusAt = 0L

    private var appContext: Context?=null
    private val mainHandler=android.os.Handler(android.os.Looper.getMainLooper())
    private data class Selected(val offset: Long, val size: Long, val pieceLength: Int)

    init {
        active?.close()
        active=this
    }

    override fun dataSource(context: Context, uri: String, status: (Status) -> Unit): DataSource.Factory {
        report = status
        appContext=context.applicationContext
        return DataSource.Factory { Source(context.applicationContext, uri) }
    }

    override fun attachPlayer(player: androidx.media3.common.Player, finish: () -> Unit) {
        if(!com.prippi.stream.BuildConfig.TORRENT_LAB)return
        val context=appContext ?: return
        val command=File(context.filesDir,"torrent-lab-command.json")
        mainHandler.post(object:Runnable {
            override fun run() {
                if(closed.get())return
                if(command.isFile) {
                    val json=runCatching{org.json.JSONObject(command.readText())}.getOrNull()
                    command.delete()
                    when(json?.optString("action")) {
                        "seek"->player.seekTo(json.optLong("position_ms").coerceAtLeast(0))
                        "pause"->player.pause()
                        "play"->player.play()
                        "close"->{finish();return}
                    }
                }
                val json=org.json.JSONObject().put("state",player.playbackState)
                    .put("play_when_ready",player.playWhenReady).put("torrent_paused",paused.get())
                    .put("playing",player.isPlaying).put("position_ms",player.currentPosition)
                    .put("duration_ms",player.duration).put("buffer_ms",player.totalBufferedDuration)
                    .put("width",player.videoSize.width).put("height",player.videoSize.height)
                runCatching {
                    val atomic=android.util.AtomicFile(File(context.filesDir,"torrent-lab-status.json"))
                    val stream=atomic.startWrite()
                    try { stream.write(json.toString().toByteArray());atomic.finishWrite(stream) }
                    catch(e:Exception){atomic.failWrite(stream)}
                }
                mainHandler.postDelayed(this,1000)
            }
        })
    }

    private fun live() {
        if (closed.get() || Thread.currentThread().isInterrupted) throw IOException("Torrent interrotto")
    }

    private fun prepare(context: Context, source: String): Selected = synchronized(lock) {
        selected?.let { return it }
        live()
        val root = File(context.cacheDir, "torrent-lab").apply { mkdirs() }
        // A killed process cannot clean up. On first use in this process there is
        // no previous live native session; remove only our own orphaned lab cache.
        if(clearedOrphans.compareAndSet(false,true))root.listFiles()?.forEach{it.deleteRecursively()}
        // Only this isolated root; no download directories or persistent content touched.
        root.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24 * 60 * 60 * 1000L }
            ?.forEach { it.deleteRecursively() }
        val dir = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
        directory = dir
        val settings = SettingsPack().connectionsLimit(40).activeDownloads(1).activeSeeds(0)
            .activeLimit(1).uploadRateLimit(128 * 1024)
            .setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), false)
            .setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), false)
        val session = SessionManager()
        manager = session
        val params = SessionParams().apply { setSettings(settings) }
        report(Status(Phase.DISCOVERY))
        NativeTorrentLifecycle.start(session,params)
        live()
        val selectedUri=SelectedVod.resolve(context,source)
        val info = if (selectedUri.startsWith("magnet:?")) {
            val bytes = session.fetchMagnet(selectedUri, 25, dir) ?: throw IOException("Metadati non disponibili entro 25 secondi")
            live()
            TorrentInfo(bytes)
        } else {
            // Lab accepts HTTPS .torrent metadata only, never arbitrary local file paths.
            val u = URL(source)
            require(u.protocol == "https" && u.userInfo == null && u.path.endsWith(".torrent"))
            val connection = u.openConnection().apply { connectTimeout=12_000; readTimeout=12_000 }
            val bytes = connection.getInputStream().use { it.readBytesLimited(4 * 1024 * 1024) }
            live()
            TorrentInfo(bytes)
        }
        val files = info.files()
        val requested = TorrentStreamPolicy.queryValues(source,"prippi_file").lastOrNull()?.toIntOrNull()
        val season=TorrentStreamPolicy.queryValues(source,"prippi_s").lastOrNull()?.toIntOrNull()
        val episode=TorrentStreamPolicy.queryValues(source,"prippi_e").lastOrNull()?.toIntOrNull()
        val videos = (0 until files.numFiles()).filter { TorrentStreamPolicy.isVideo(files.filePath(it)) }
        val matched=if(season!=null && episode!=null)videos.filter {
            TorrentStreamPolicy.episodeMatches(files.filePath(it),season,episode)
        } else videos
        val index = (if(requested!=null)requested.takeIf { it in matched } else matched.singleOrNull())
            ?: throw IOException("Torrent multi-video: selezionare prima un file preciso")
        val size = files.fileSize(index)
        val offset = files.fileOffset(index)
        val stats = StatFs(dir.absolutePath)
        val free = stats.availableBytes
        val total = stats.totalBytes
        com.prippi.stream.AppDiagnostics.event("torrent_storage free_mib=${free/1048576} total_mib=${total/1048576} " +
            "reserve_mib=${TorrentStreamPolicy.streamReserve(free,total)/1048576} piece_bytes=${info.pieceLength()}")
        val windows = TorrentStreamPolicy.Windows(offset, size, info.pieceLength(), free, total)
        com.prippi.stream.AppDiagnostics.event("torrent_cache budget_mib=${windows.budget/1048576} slot_pieces=${windows.slotPieces}")
        cache = RollingTorrentCache(session, info, dir, files.filePath(index), windows, paused::get, ::live)
        Selected(offset, size, info.pieceLength()).also {
            selected=it
            report(Status(Phase.PREPARING))
        }
    }

    private fun waitPiece(piece: Int) {
        // The timeout measures a stall, not a slow piece: it restarts whenever payload arrives.
        var started=SystemClock.elapsedRealtime()
        var lastPayload=-1L
        while (true) {
            live()
            if(paused.get()) { Thread.sleep(100);started=SystemClock.elapsedRealtime();continue }
            val torrent=handle ?: throw IOException("Torrent chiuso")
            val now=SystemClock.elapsedRealtime()
            if(now-lastStatusAt>1_000) {
                lastStatusAt=now
                val s=torrent.status()
                val payload=s.totalPayloadDownload()
                if(payload>lastPayload) { if(lastPayload>=0)started=now; lastPayload=payload }
                report(Status(Phase.TRANSFER, s.downloadPayloadRate(), s.numPeers(), payload,
                    TorrentStreamPolicy.startupBytes((selected?.pieceLength ?: 0).toLong())))
            }
            if (torrent.havePiece(piece)) return
            if(now-started>TorrentStreamPolicy.PIECE_TIMEOUT_MS) throw IOException("Torrent troppo lento: buffer non disponibile")
            Thread.sleep(50)
        }
    }

    override fun setPaused(paused: Boolean) {
        this.paused.set(paused)
        if(closed.get())return
        runCatching { if(paused)handle?.pause() else handle?.resume() }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private inner class Source(val context: Context,val source: String) : BaseDataSource(true) {
        private var currentPiece = -1
        private var currentFile: File? = null
        private var file: Selected?=null
        private var position=0L
        private var remaining=0L
        private var opened=false
        private var dataUri: Uri?=null
        override fun open(spec: DataSpec): Long {
            transferInitializing(spec)
            val f=prepare(context,source);file=f
            position=spec.position
            if(position>f.size) throw IOException("Posizione oltre la fine del video")
            remaining=if(spec.length==C.LENGTH_UNSET.toLong()) f.size-position else minOf(spec.length,f.size-position)
            dataUri=spec.uri
            if(remaining>0) locate(f)
            opened=true;transferStarted(spec)
            return remaining
        }
        private fun locate(f: Selected): File {
            val piece = ((f.offset+position)/f.pieceLength).toInt()
            if(piece == currentPiece) return checkNotNull(currentFile)
            val target = synchronized(lock) {
                live()
                checkNotNull(cache).ensure(piece, ::waitPiece)
            }
            val until=SystemClock.elapsedRealtime()+2_000
            while(!target.exists() && SystemClock.elapsedRealtime()<until) {live();Thread.sleep(25)}
            currentPiece = piece
            currentFile = target
            return target
        }
        override fun read(buffer: ByteArray,offset: Int,length: Int): Int {
            if(length==0)return 0
            if(remaining==0L)return C.RESULT_END_OF_INPUT
            live()
            val f=file ?: throw IOException("Sorgente non aperta")
            val target=locate(f)
            val absolute=f.offset+position
            val count=minOf(length.toLong(),remaining,f.pieceLength-absolute%f.pieceLength).toInt()
            val read=synchronized(lock) {
                live()
                checkNotNull(cache).read(target,position,buffer,offset,count)
            }
            if(read<=0)throw IOException("Dati torrent non ancora scritti su disco")
            position+=read;remaining-=read;bytesTransferred(read)
            return read
        }
        override fun getUri(): Uri?=dataUri
        override fun close() {
            currentFile=null;currentPiece=-1;dataUri=null
            if(opened){opened=false;transferEnded()}
        }
    }

    override fun close() {
        if(!closed.compareAndSet(false,true))return
        if(active===this)active=null
        report={}
        appContext=null
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { handle?.pause() }
        android.util.Log.i("TorrentLab","stop_requested")
        // Never block the player/UI on native shutdown. Cancellation is immediate for reads.
        Thread({
            synchronized(lock) {
                runCatching { handle?.pause() }
                runCatching { NativeTorrentLifecycle.stop(manager) }
                runCatching { cache?.closeInput() }
                manager=null;cache=null;selected=null
                directory?.let { dir ->
                    if(dir.parentFile?.name=="torrent-lab") {
                        android.util.Log.i("TorrentLab","cache_removed=${dir.deleteRecursively()}")
                    }
                }
            }
        },"torrent-stop").start()
    }

    private fun java.io.InputStream.readBytesLimited(limit: Int): ByteArray {
        val out=java.io.ByteArrayOutputStream()
        val buffer=ByteArray(8192)
        while(true) {
            live();val n=read(buffer);if(n<0)break
            if(out.size()+n>limit)throw IOException("Metadati torrent troppo grandi")
            out.write(buffer,0,n)
        }
        return out.toByteArray()
    }

    companion object {
        @Volatile private var active: TorrentLabRuntime?=null
        private val clearedOrphans=AtomicBoolean(false)
    }
}
