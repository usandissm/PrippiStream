package com.prippi.stream.torrent

import android.content.Context
import android.media.MediaCodecList
import android.util.AtomicFile
import androidx.work.*
import com.prippi.stream.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.*

/** Bounded private cache. UI reads RAM only; all IO and decoding checks are queued. */
class VodIndexReader private constructor(private val context:Context) {
    private data class Entry(val query:JSONObject,val at:Long,val success:Long,val rows:List<JSONObject>)
    private val cache=ConcurrentHashMap<String,Entry>()
    // Scrolling must not evict playback entries or turn into disk writes.
    private val badgeCache=ConcurrentHashMap<String,Entry>()
    private val badgeJobs=java.util.concurrent.atomic.AtomicInteger()
    private data class BadgeAlias(val id:String?, val at:Long)
    private val badgeAliases=ConcurrentHashMap<String,BadgeAlias>()
    private val resolvingBadges=ConcurrentHashMap.newKeySet<String>()
    private val badgeResolver=ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,ArrayBlockingQueue(2),
        {r->Thread(r,"PrippiBadgeIdentity").apply{isDaemon=true}},ThreadPoolExecutor.AbortPolicy())
    private val pending=ConcurrentHashMap.newKeySet<String>()
    private val retry=ConcurrentHashMap<String,Long>()
    private val decoders=ConcurrentHashMap<String,Boolean>()
    @Volatile private var hdrOutputs=emptySet<Int>()
    private val disk=AtomicFile(File(context.noBackupFilesDir,"vod-index-v2.json"))
    private val io=ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,ArrayBlockingQueue(32),
        {r->Thread(r,"PrippiVodCache").apply{isDaemon=true}},ThreadPoolExecutor.AbortPolicy())
    init {
        io.execute {
            AtomicFile(File(context.noBackupFilesDir,"vod-index-v1.json")).delete()
            load()
            runCatching {
                val codecs=MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                val decodersOnly = codecs.filterNot { it.isEncoder }
                PlaybackCompatibility.decoderTypes = decodersOnly.flatMap { it.supportedTypes.toList() }.map { it.lowercase() }.toSet()
                val hevc = decodersOnly.filter { it.supportedTypes.contains("video/hevc") }
                val levels = hevc.map { runCatching { it.getCapabilitiesForType("video/hevc").profileLevels }.getOrNull() }
                PlaybackCompatibility.main10 = if (levels.isEmpty() || levels.any { it == null || it.isEmpty() }) null
                else levels.any { profiles -> profiles!!.any { p -> p.profile in setOf(
                    android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,
                    android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10,
                    android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus) } }
                hdrOutputs=context.getSystemService(android.view.WindowManager::class.java).defaultDisplay.hdrCapabilities?.supportedHdrTypes?.toSet().orEmpty()
                for(mime in listOf("video/avc","video/hevc","video/av01","video/dolby-vision"))for(height in listOf(1080,2160)) {
                    val matching=codecs.filter{c->!c.isEncoder && c.supportedTypes.any{it.equals(mime,true)} &&
                        runCatching{c.getCapabilitiesForType(mime).videoCapabilities.areSizeAndRateSupported(if(height==2160)3840 else 1920,height,24.0)}.getOrDefault(false)}
                    decoders["$mime:$height"]=matching.isNotEmpty()
                    val profiles=matching.flatMap{c->runCatching{c.getCapabilitiesForType(mime).profileLevels.map{it.profile}}.getOrDefault(emptyList())}.toSet()
                    val tenBit=when(mime) {
                        "video/hevc"->setOf(android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10,android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus)
                        "video/av01"->setOf(android.media.MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10,android.media.MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10,android.media.MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10Plus)
                        else->emptySet()
                    }
                    decoders["$mime:$height:10bit"]=profiles.any{it in tenBit}
                    val plus=when(mime){"video/hevc"->android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus;"video/av01"->android.media.MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10Plus;else->-1}
                    decoders["$mime:$height:hdr10plus"]=plus in profiles
                }
            }
            PosterQuality.invalidate()
            // Refresh a few remembered titles, not the whole catalogue at startup.
            cache.values.sortedBy{it.at}.take(4).forEach{schedule(it.query)}
        }
        runCatching {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("vod-index-cache",ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<VodCacheRefreshWorker>(1,TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build()).build())
        }
    }
    private fun query(item:ContentItem, forBadge:Boolean=false):JSONObject? {
        val raw=item.toJson()
        if(item.isLive || item.isEvent || raw.optString("_app_offline_download_key").isNotBlank())return null
        val parent=raw.optJSONObject("_app_series_parent")?.let{ContentItem.fromJson(it)}
        val type=if(item.isSeries || item.isEpisode)"tv" else "movie"
        val id=identity(item,raw,forBadge) ?: return null
        val season=if(type=="tv")item.season.takeIf{it>0} ?: 1 else 0
        if(VodCachePolicy.key(type,id,season)==null)return null
        val title=(parent?.title?.takeIf{it.isNotBlank()} ?: item.title).replace(Regex("[\\x00-\\x1f]")," ").take(140)
        if(title.length<2)return null
        return JSONObject().put("type",type).put("tmdb",id).put("season",season).put("episode",0).put("title",title)
    }
    fun identity(item:ContentItem, raw:JSONObject=item.toJson(), forBadge:Boolean=false):String? =
        SeriesBadgeIdentity.explicitId(item,raw) ?: badgeAlias(item,raw)?.id.takeIf{forBadge || !item.isEpisode}
    private fun key(q:JSONObject)=VodCachePolicy.key(q.optString("type"),q.optString("tmdb"),q.optInt("season"))
    private fun entry(key: String) = listOfNotNull(cache[key], badgeCache[key]).maxByOrNull { it.at }
    fun cached(item:ContentItem, wholeSeries:Boolean=false, forBadge:Boolean=false):List<JSONObject> {
        val q=query(item,forBadge) ?: return emptyList()
        val now = System.currentTimeMillis()
        val k = key(q) ?: return emptyList()
        if(wholeSeries && item.mediaType!="season" && q.optString("type")=="tv") {
            val prefix = k.substringBeforeLast(':') + ":"
            return (cache.keys + badgeCache.keys).asSequence().filter{it.startsWith(prefix)}
                .mapNotNull{entry(it)}.filter{VodCachePolicy.usable(it.success,now)}.flatMap{it.rows.asSequence()}.toList()
        }
        return entry(k)?.takeIf{VodCachePolicy.usable(it.success,now)}?.rows.orEmpty()
    }
    fun decoderSupports(mime:String,height:Int)=decoders["$mime:$height"]==true
    fun rangeSupported(codec:String,height:Int,range:String):Boolean {
        val mime=when(codec){"hevc"->"video/hevc";"av1"->"video/av01";else->"video/avc"}
        return VideoRangePolicy.supports(range,VideoRangePolicy.Capabilities(
            hdr10Display=android.view.Display.HdrCapabilities.HDR_TYPE_HDR10 in hdrOutputs,
            hdr10plusDisplay=android.view.Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS in hdrOutputs,
            dolbyVisionDisplay=android.view.Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in hdrOutputs,
            tenBitDecoder=decoders["$mime:$height:10bit"]==true,
            hdr10plusDecoder=decoders["$mime:$height:hdr10plus"]==true,
            dolbyVisionDecoder=codec=="hevc" && decoderSupports("video/dolby-vision",height)))
    }
    fun importLab(releases:List<ForumReleaseParser.Release>) {
        if(!BuildConfig.TORRENT_LAB)return
        // Keep the existing diagnostic import workflow, without exposing it in
        // ordinary builds or performing disk IO on the player's UI thread.
        releases.groupBy{"${it.type}:${it.tmdb}:${it.season}"}.forEach{(k,rows)->
            val first=rows.first();val q=JSONObject().put("type",first.type).put("tmdb",first.tmdb)
                .put("season",first.season).put("episode",0).put("title",first.label.take(140))
            cache[k]=Entry(q,System.currentTimeMillis(),System.currentTimeMillis(),rows.map{it.toJson()})
        }
        trim();PosterQuality.invalidate();runCatching{io.execute{persist()}}
    }
    fun prefetch(items:List<ContentItem>) {
        items.asSequence().mapNotNull{runCatching{query(it)}.getOrNull()}.distinctBy{key(it)}.take(8).forEach{schedule(it)}
    }
    fun lookupPending(item:ContentItem):Boolean = query(item)?.let(::key)?.let(pending::contains)==true
    private fun badgeAlias(item:ContentItem,raw:JSONObject=item.toJson()) =
        SeriesBadgeIdentity.aliasKey(item,raw)?.let{badgeAliases[it]}?.takeIf{
            val ttl=if(it.id!=null)VodCachePolicy.MAX_AGE_MS else VodCachePolicy.MISS_MS
            System.currentTimeMillis()-it.at in 0 until ttl
        }

    fun prefetchBadge(item:ContentItem):Boolean {
        query(item,forBadge=true)?.let{return schedule(it,badgeOnly=true)}
        val raw=item.toJson()
        val alias=SeriesBadgeIdentity.aliasKey(item,raw) ?: return true
        if(raw.optString("_app_offline_download_key").isNotBlank() || badgeAlias(item,raw)!=null)return true
        if(!resolvingBadges.add(alias))return false
        try {
            badgeResolver.execute {
                try {
                    val id=runCatching {
                        val query=JSONObject(raw.toString()).put("_app_badge_type",if(item.isSeries)"tv" else "movie")
                        SeriesBadgeIdentity.validId(PythonBridge.seriesBadgeTmdb(query))
                    }.getOrNull()
                    badgeAliases[alias]=BadgeAlias(id,System.currentTimeMillis())
                    while(badgeAliases.size>128)badgeAliases.minByOrNull{it.value.at}?.let{badgeAliases.remove(it.key)}
                    if(id!=null) {
                        PosterQuality.invalidate()
                        query(item,forBadge=true)?.let{schedule(it,badgeOnly=true)}
                    }
                } finally {resolvingBadges.remove(alias)}
            }
        } catch(_:RejectedExecutionException){resolvingBadges.remove(alias)}
        // Keep a visible poster retrying through temporary queue saturation.
        return false
    }

    fun observedSeriesBadge(item:ContentItem):Int {
        if(!item.isSeries || item.isEpisode)return 0
        val id=SeriesBadgeIdentity.explicitId(item) ?: badgeAlias(item)?.id ?: return 0
        return PosterQuality.rememberedSeriesHeight(id,item.season.takeIf{item.mediaType=="season"})
    }

    private fun schedule(q:JSONObject,badgeOnly:Boolean=false):Boolean {
        val k=key(q) ?: return true
        val now=System.currentTimeMillis();val old=entry(k)
        if(!VodCachePolicy.needsRefresh(old?.at ?: 0,old?.rows?.isNotEmpty()==true,now) || (retry[k] ?: 0)>now) return true
        if(!pending.add(k))return true
        if(badgeOnly && badgeJobs.incrementAndGet()>4) {
            badgeJobs.decrementAndGet();pending.remove(k);return false
        }
        fun finish() {pending.remove(k);if(badgeOnly)badgeJobs.decrementAndGet()}
        try {io.execute {try {refresh(q,badgeOnly)}finally{finish()}}}
        catch(_:RejectedExecutionException){finish();return false}
        return true
    }
    private fun token()=runCatching{AtomicFile(File(context.filesDir,"live-device.token")).readFully().toString(Charsets.US_ASCII).trim()}
        .getOrNull()?.takeIf{Regex("[A-Za-z0-9_-]{43}").matches(it)}
    private fun retryLater(key:String) {
        val now=System.currentTimeMillis()
        if(retry.size>=96) {
            retry.entries.removeIf{it.value<=now}
            if(retry.size>=96)retry.minByOrNull{it.value}?.let{retry.remove(it.key)}
        }
        retry[key]=now+60_000
    }

    private fun refresh(q:JSONObject,badgeOnly:Boolean=false) {
        val k=key(q) ?: return
        val previous=entry(k)
        val token=token() ?: run{android.util.Log.i("PrippiVod","refresh key=$k access=missing");retryLater(k);return}
        val conn=URL("https://prippistream-live.prippistream-profiles.workers.dev/v2/vod/season").openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects=false;conn.connectTimeout=2500;conn.readTimeout=3500
            conn.requestMethod="POST";conn.doOutput=true
            DeviceProof.sign(conn,token,q.toString());conn.setRequestProperty("Content-Type","application/json")
            conn.setRequestProperty("User-Agent","PrippiStream-VOD/1.0")
            conn.outputStream.use{it.write(q.toString().toByteArray())}
            if(conn.responseCode in listOf(401,403)){
                val changed=cache.isNotEmpty() || badgeCache.isNotEmpty()
                cache.clear();badgeCache.clear();if(changed){persist();PosterQuality.invalidate()}
                retryLater(k);return
            }
            val code=conn.responseCode
            android.util.Log.i("PrippiVod","refresh key=$k http=$code")
            check(code==200)
            val data=conn.inputStream.use{input->
                val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
                while(true){val n=input.read(buffer);if(n<0)break;check(out.size()+n<=110000);out.write(buffer,0,n)}
                JSONObject(out.toByteArray().toString(Charsets.UTF_8))
            }
            require(data.optInt("version")==2)
            val success=data.optLong("last_success")
            val rows=VodIndexPayload.parse(q,data,System.currentTimeMillis())
            // HTTP/parse failures never erase old metadata. A valid empty index
            // response is cached briefly, preventing repeated misses at each tap.
            val current=Entry(q,System.currentTimeMillis(),success,rows)
            if(badgeOnly) {
                badgeCache[k]=current
                if(badgeCache.size>48)badgeCache.minByOrNull{it.value.at}?.let{badgeCache.remove(it.key)}
            } else {
                cache[k]=current
                badgeCache.remove(k)
                trim();persist()
            }
            retry.remove(k)
            if(rows.isNotEmpty() || previous?.rows?.isNotEmpty()==true) PosterQuality.invalidate()
            android.util.Log.i("PrippiVod","cache key=$k rows=${rows.size} success=${success>0}")
        } catch(e:Exception){android.util.Log.i("PrippiVod","refresh key=$k error=${e.javaClass.simpleName}");retryLater(k)}
        finally{conn.disconnect()}
    }
    private fun trim(){cache.entries.sortedByDescending{it.value.at}.drop(VodCachePolicy.MAX_ENTRIES).forEach{cache.remove(it.key)}}
    private fun load() {
        runCatching {
            val file=disk.baseFile;if(!file.isFile || file.length()>VodCachePolicy.MAX_BYTES)return
            val entries=JSONObject(disk.readFully().toString(Charsets.UTF_8)).getJSONArray("entries")
            for(i in 0 until minOf(entries.length(),VodCachePolicy.MAX_ENTRIES)) {
                val e=entries.getJSONObject(i);val q=e.getJSONObject("query");val k=key(q) ?: continue
                val success=e.optLong("success");if(success>0 && !VodCachePolicy.usable(success,System.currentTimeMillis()))continue
                val rows=e.getJSONArray("rows");if(rows.length()>200)continue
                val checked=VodIndexPayload.parse(q,JSONObject().put("version",2).put("mode","preventive").put("queued",false)
                    .put("last_success",success).put("releases",rows),System.currentTimeMillis())
                cache[k]=Entry(q,e.optLong("at"),success,checked)
            }
        }
    }
    private fun persist() {
        val entries=JSONArray()
        cache.values.sortedByDescending{it.at}.take(VodCachePolicy.MAX_ENTRIES).forEach{e->
            entries.put(JSONObject().put("query",e.query).put("at",e.at).put("success",e.success).put("rows",JSONArray(e.rows)))
        }
        val bytes=JSONObject().put("version",2).put("entries",entries).toString().toByteArray()
        if(bytes.size>VodCachePolicy.MAX_BYTES)return
        runCatching {
            val stream=disk.startWrite()
            try{stream.write(bytes);disk.finishWrite(stream)}catch(e:Exception){disk.failWrite(stream);throw e}
        }
    }
    fun refreshRemembered():Boolean = runCatching {
        io.submit{cache.values.sortedBy{it.at}.take(4).forEach {e->
            if(VodCachePolicy.needsRefresh(e.at,e.rows.isNotEmpty(),System.currentTimeMillis()))refresh(e.query)
        }}.get(40,TimeUnit.SECONDS);true
    }.getOrDefault(false)
    companion object {
        @Volatile private var instance:VodIndexReader?=null
        fun get(context:Context):VodIndexReader=instance ?: synchronized(this){instance ?: VodIndexReader(context.applicationContext).also{instance=it}}
    }
}

class VodCacheRefreshWorker(context:Context,params:WorkerParameters):Worker(context,params) {
    override fun doWork():Result = if(VodIndexReader.get(applicationContext).refreshRemembered())Result.success() else Result.retry()
}
