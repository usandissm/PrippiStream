package com.prippi.stream.torrent

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.os.SystemClock
import android.util.AtomicFile
import com.prippi.stream.*
import org.json.JSONArray
import org.json.JSONObject
import org.libtorrent4j.*
import org.libtorrent4j.swig.settings_pack
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/** Separate private storage; legacy download DB and files are never written here. */
internal class OfflineVodQueue private constructor(private val context:Context) {
    private val root=File(context.noBackupFilesDir,"offline-vod-v1")
    private val db=AtomicFile(File(root,"jobs.json"))
    private val nativeStart=AtomicFile(File(root,"native-start"))
    private val executor=Executors.newSingleThreadExecutor{r->Thread(r,"PrippiOfflineVod").apply{isDaemon=true}}
    private val jobs=linkedMapOf<String,JSONObject>()
    private var loaded=false
    @Volatile private var network=false
    private val running=mutableSetOf<String>()
    private val remaining=mutableMapOf<String,Long>()
    private val retired=mutableSetOf<String>()

    private fun load() {
        if(loaded)return
        val data=try{JSONArray(db.readFully().toString(Charsets.UTF_8))}
        catch(e:java.io.FileNotFoundException){
            check(!db.baseFile.exists()){"Registro download non leggibile"};JSONArray()
        }
        val opened=linkedMapOf<String,JSONObject>()
        repeat(data.length()) { i->
            val row=data.getJSONObject(i);val key=row.getString("key")
            require(validKey(key));opened[key]=row
        }
        jobs.putAll(opened)
        val interrupted=runCatching{nativeStart.readFully().toString(Charsets.UTF_8)}.getOrNull()
        if(interrupted!=null) {
            jobs[interrupted]?.takeIf{it.optString("status") in active}?.let {
                it.put("status","paused").put("speed",0)
                    .put("error","Avvio P2P interrotto. Riprendi per riprovare.")
                persist()
            }
            nativeStart.delete()
        }
        loaded=true
    }

    private fun persist() {
        root.mkdirs()
        val out=db.startWrite()
        try{out.write(JSONArray(jobs.values.toList()).toString().toByteArray());db.finishWrite(out)}
        catch(e:Exception){db.failWrite(out);throw e}
    }
    @Synchronized fun enqueue(item:ContentItem,request:PlaybackRequest) {
        check(Build.VERSION.SDK_INT>=28 && !item.isLive && !item.isEvent && !(item.isSeries && !item.isEpisode))
        require(request.manifest=="torrent" && request.maxVideoHeight in setOf(1080,2160) && TorrentSourcePolicy.sourceId(request.url)!=null)
        val sourceId=TorrentSourcePolicy.sourceId(request.url)
        load();root.mkdirs()
        check(jobs.size<256){"Troppi download alternativi in elenco"}
        check(OfflineVodPolicy.fits(0,StatFs(root.path).availableBytes)){"Spazio insufficiente: servono almeno 2 GiB liberi di riserva"}
        val identity="${item.continueWatchingKey}:${item.season}:${item.episode}:${request.maxVideoHeight}:${request.dynamicRange}"
        check(jobs.values.none{it.optString("identity")==identity}){"Questo download è già in elenco"}
        val key=OfflineVodPolicy.PREFIX+UUID.randomUUID().toString()
        jobs[key]=JSONObject().put("key",key).put("identity",identity).put("status","queued")
            .put("magnet",request.url).put("source_id",sourceId).put("height",request.maxVideoHeight)
            .put("range",request.dynamicRange).put("item",item.toJson()).put("updated",System.currentTimeMillis())
        try{persist()}catch(e:Exception){jobs.remove(key);throw e}
    }
    @Synchronized fun entries():List<DownloadEntry> {
        load()
        return jobs.values.toList().asReversed().mapNotNull{row->
            val item=ContentItem.fromJson(row.optJSONObject("item") ?: return@mapNotNull null)
            val key=row.getString("key")
            val done=row.optString("status")=="done"
            val localFile=if(done) completeFile(row) else null
            val available=localFile!=null
            val height=row.optInt("height")
            val total=row.optLong("expected")
            val bytes=row.optLong("done")
            val status=when {
                done && !available->"error"
                row.optString("status")=="downloading" && key !in running->"queued"
                else->row.optString("status")
            }
            DownloadEntry(key,item.title,if(item.isEpisode)item.continueWatchingTitle else "",item.posterUrl,
                status,if(available)100f else OfflineVodPolicy.progress(bytes,total),
                if(height==2160)"4K · 2160p" else "Full HD · 1080p",
                if(done && !available)"File non disponibile" else row.optString("error"),
                item.continueWatchingKey,item.season,item.episode,localFile?.length() ?: bytes,row.getJSONObject("item").toString(),
                mediaPath=localFile?.absolutePath.orEmpty(),
                offlineAvailable=available,expectedBytes=total,speedBytesPerSecond=if(key in running)row.optLong("speed") else 0)
        }
    }
    @Synchronized fun pause(key:String) {
        load();val row=jobs[key] ?: return
        if(row.optString("status") in active){row.put("status","paused").put("speed",0);persist()}
    }
    @Synchronized fun resume(key:String) {
        load();val row=jobs[key] ?: return
        if(row.optString("status") in setOf("paused","error") || row.optString("status")=="done" && completeFile(row)==null) {
            row.put("status","queued").remove("error");persist()
        }
    }
    @Synchronized fun remove(key:String) {
        load();val row=jobs.remove(key) ?: return
        try{persist()}catch(e:Exception){jobs[key]=row;throw e}
        if(key in running) retired.add(key) else cleanFiles(key)
    }
    private fun cleanFiles(key:String) {
        executor.execute {
            runCatching { directory(key).deleteRecursively(); AtomicFile(File(root,"$key.torrent-meta")).delete() }
            synchronized(this){retired.remove(key)}
        }
    }
    @Synchronized fun playback(key:String):PlaybackRequest {
        load();val row=jobs[key] ?: error("Download non trovato")
        val file=completeFile(row)?.takeIf{row.optString("status")=="done"} ?: error("Il download non è completo")
        val subs=row.optJSONArray("subtitles") ?: JSONArray()
        val urls=(0 until subs.length()).mapNotNull{i->
            val sub=subs.optJSONObject(i) ?: return@mapNotNull null
            storedFile(key,sub.optString("path"),sub.optLong("bytes"))?.let{Uri.fromFile(it).toString()}
        }
        return PlaybackRequest(Uri.fromFile(file).toString(),"","progressive","it","{}",
            label=if(row.optInt("height")==2160)"4K" else "Full HD",server="offline_vod",
            subtitleUrls=urls,subtitlesEnabled=true,dynamicRange=row.optString("range","unknown"))
    }
    private fun completeFile(row:JSONObject)=storedFile(row.getString("key"),row.optString("video"),row.optLong("video_bytes"))
    private fun storedFile(key:String,path:String,bytes:Long):File? = runCatching {
        if(!OfflineVodPolicy.safePath(path) || bytes<=0)return null
        val parent=directory(key).canonicalFile
        val file=File(parent,path).canonicalFile
        file.takeIf{it.toPath().startsWith(parent.toPath()) && it.isFile && it.length()==bytes}
    }.getOrNull()
    private fun directory(key:String):File {
        check(validKey(key))
        val parent=root.canonicalFile
        val child=File(parent,key)
        check(child.canonicalFile==child && child.parentFile==parent){"Percorso download non valido"}
        return child
    }
    @Synchronized fun tick(online:Boolean) {
        load();network=online
        if(jobs.isEmpty())return
        if(!online) {
            val waiting=jobs.values.filter{it.optString("status") in setOf("queued","downloading")}
            if(waiting.isNotEmpty()){waiting.forEach{it.put("status","waiting_network").put("speed",0)};persist()}
            return
        }
        for(row in jobs.values) {
            if(running.isNotEmpty())break
            val key=row.getString("key")
            if(key in running || row.optString("status") !in active)continue
            val task=JSONObject(row.toString())
            if(!PythonBridge.reserveDownload(key))break
            running.add(key)
            try {
                executor.execute {
                    try { runDownload(key,task) }
                    finally { finishWorker(key) }
                }
            } catch(e:Exception) {
                finishWorker(key)
                throw e
            }
        }
    }
    @Synchronized private fun finishWorker(key:String) {
        running.remove(key)
        remaining.remove(key)
        PythonBridge.releaseDownload(key)
        if(key in retired)cleanFiles(key)
    }
    @Synchronized private fun fits(key:String, bytes:Long):Boolean {
        val reserved=remaining.filterKeys{it!=key}.values.sum()
        if(!OfflineVodPolicy.fits(bytes,StatFs(root.path).availableBytes-reserved))return false
        remaining[key]=bytes
        return true
    }
    fun suspendNetwork(){network=false}
    @Synchronized private fun wants(key:String)=network && jobs[key]?.optString("status") in active && key !in retired
    private class InterruptedDownload:Exception()
    private class DownloadIssue(message:String):Exception(message)
    @Synchronized private fun update(key:String,save:Boolean=false,change:(JSONObject)->Unit) {
        val row=jobs[key] ?: return
        if(row.optString("status") !in active)return
        change(row);if(save)persist()
    }
    private fun runDownload(key:String,task:JSONObject) {
        var session:SessionManager?=null
        var selection:OfflineVodPolicy.Selection?=null
        var failure:String?=null
        var completed=false
        try {
            if(!wants(key))throw InterruptedDownload()
            val dir=directory(key).apply{mkdirs()}
            val meta=AtomicFile(File(root,"$key.torrent-meta"))
            val magnet=SelectedVod.resolve(context,task.getString("magnet"))
            val expected=TorrentSourcePolicy.sourceId(magnet) ?: throw DownloadIssue("Sorgente non valida")
            val settings=SettingsPack().connectionsLimit(40).activeDownloads(1).activeSeeds(0)
                .activeLimit(1).uploadRateLimit(128*1024)
                .setBoolean(settings_pack.bool_types.enable_upnp.swigValue(),false)
                .setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(),false)
            val engine=SessionManager();session=engine
            NativeTorrentLifecycle.start(engine,SessionParams().apply{setSettings(settings)},
                before={
                    if(!wants(key))throw InterruptedDownload()
                    val out=nativeStart.startWrite()
                    try{out.write(key.toByteArray());nativeStart.finishWrite(out)}
                    catch(e:Exception){nativeStart.failWrite(out);throw e}
                },after={nativeStart.delete()})
            android.util.Log.i("PrippiOfflineVod","native_ready key=$key")
            update(key){it.put("status","downloading").put("speed",0)}
            val cached=runCatching{meta.readFully()}.getOrNull()
            val bytes=cached ?: engine.fetchMagnet(magnet,25,dir) ?: throw DownloadIssue("Metadati non disponibili. Riprova.")
            if(!wants(key))throw InterruptedDownload()
            if(bytes.size !in 1..8*1024*1024)throw DownloadIssue("Metadati troppo grandi")
            val info=TorrentInfo(bytes)
            val hashes=info.infoHashes()
            val actual=if(expected.startsWith("btih:") && hashes.hasV1())"btih:"+hashes.getV1().toHex()
                else if(expected.startsWith("btmh:") && hashes.hasV2())"btmh:1220"+Sha256Hash(hashes.swig().getV2()).toHex() else ""
            if(!info.isValid || !actual.equals(expected,true))throw DownloadIssue("Identità dei metadati non valida")
            val files=info.files()
            if(files.numFiles() !in 1..5000)throw DownloadIssue("Pacchetto con troppi file")
            val members=(0 until files.numFiles()).map{index->
                if(files.fileAbsolutePath(index) || files.fileFlags(index).and_(FileStorage.FLAG_SYMLINK).non_zero())
                    throw DownloadIssue("Percorso file non valido")
                OfflineVodPolicy.Member(index,files.filePath(index),files.fileSize(index))
            }
            if(members.map{it.path}.toSet().size!=members.size)throw DownloadIssue("Percorsi duplicati nel pacchetto")
            val item=ContentItem.fromJson(task.getJSONObject("item"))
            val selected=OfflineVodPolicy.select(members,item.season,item.episode.takeIf{item.isEpisode} ?: 0)
                ?: throw DownloadIssue("Impossibile identificare un solo file video per il contenuto")
            selection=selected
            // Existing partial files are not credited before libtorrent checks
            // their pieces. Check again after the recheck with verified bytes.
            if(!fits(key,if(cached==null)selected.totalBytes else 0))
                throw DownloadIssue("Spazio insufficiente per il file e la riserva")
            if(cached==null) {
                val out=meta.startWrite()
                try{out.write(bytes);meta.finishWrite(out)}catch(e:Exception){meta.failWrite(out);throw e}
            }
            update(key,true){it.put("expected",selected.totalBytes)}
            val wanted=(listOf(selected.video)+selected.subtitles).map{it.index}.toSet()
            val priority=Array(files.numFiles()){if(it in wanted)Priority.DEFAULT else Priority.IGNORE}
            engine.download(info,dir,null,priority,null,TorrentFlags.PAUSED)
            val deadline=SystemClock.elapsedRealtime()+5000
            var handle:TorrentHandle?=null
            while(handle?.isValid!=true && SystemClock.elapsedRealtime()<deadline && wants(key)){handle=engine.find(info.infoHash());Thread.sleep(50)}
            val torrent=handle?.takeIf{it.isValid} ?: throw DownloadIssue("Impossibile avviare il download")
            android.util.Log.i("PrippiOfflineVod","transfer_ready key=$key")
            torrent.unsetFlags(TorrentFlags.AUTO_MANAGED)
            TorrentStreamPolicy.queryValues(magnet,"tr").distinct().take(24).filter{it.startsWith("udp://") || it.startsWith("https://") || it.startsWith("http://")}
                .forEach{torrent.addTracker(AnnounceEntry(it))}
            torrent.resume()
            var lastSave=0L;var lastProgress=SystemClock.elapsedRealtime();var best=-1L
            while(wants(key)) {
                val status=torrent.status()
                val fileProgress=torrent.fileProgress(TorrentHandle.PIECE_GRANULARITY)
                val size=(listOf(selected.video)+selected.subtitles).sumOf{fileProgress.getOrElse(it.index){0}.coerceIn(0,it.bytes)}
                val now=SystemClock.elapsedRealtime()
                if(size>best){best=size;lastProgress=now}
                if(status.state() !in setOf(TorrentStatus.State.CHECKING_FILES,TorrentStatus.State.CHECKING_RESUME_DATA) &&
                    !fits(key,selected.totalBytes-size))
                    throw DownloadIssue("Spazio insufficiente per terminare il download")
                val save=now-lastSave>=5000
                update(key,save){it.put("done",size).put("speed",status.downloadPayloadRate().toLong().coerceAtLeast(0))}
                if(save)lastSave=now
                if(status.isFinished && size==selected.totalBytes &&
                    (listOf(selected.video)+selected.subtitles).all{storedFile(key,it.path,it.bytes)!=null}) {
                    torrent.pause()
                    completed=true;break
                }
                if(now-lastProgress>180_000 && status.state() !in setOf(TorrentStatus.State.CHECKING_FILES,TorrentStatus.State.CHECKING_RESUME_DATA))
                    throw DownloadIssue("Nessun avanzamento. Riprendi per riprovare.")
                Thread.sleep(1000)
            }
        } catch(e:DownloadIssue){failure=e.message}
        catch(_:InterruptedDownload){}
        catch(e:Exception){failure="Preparazione o verifica del download non riuscita";android.util.Log.w("PrippiOfflineVod",e.javaClass.simpleName)}
        catch(_:LinkageError){failure="Motore download non disponibile su questo dispositivo"}
        finally {
            runCatching{NativeTorrentLifecycle.stop(session)}
            synchronized(this) {
                jobs[key]?.let { row ->
                    if(row!=null && row.optString("status") in active) {
                        val status=when{completed->"done";!network->"waiting_network";failure!=null->"error";else->"queued"}
                        row.put("status",status).put("speed",0).put("error",if(status=="error")failure else "")
                        if(completed && selection!=null) {
                            row.put("done",selection.totalBytes).put("video",selection.video.path).put("video_bytes",selection.video.bytes)
                            row.put("subtitles",JSONArray(selection.subtitles.map{JSONObject().put("path",it.path).put("bytes",it.bytes)}))
                        }
                        persist()
                    }
                }
            }
        }
    }
    companion object {
        private val active=setOf("queued","downloading","waiting_network")
        private val keyFormat=Regex("vod-local-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")
        private fun validKey(value:String)=keyFormat.matches(value)
        @Volatile private var instance:OfflineVodQueue?=null
        fun install(context:Context){synchronized(this){if(instance==null)instance=OfflineVodQueue(context.applicationContext)}}
        fun get():OfflineVodQueue=checkNotNull(instance)
    }
}
