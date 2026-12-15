package com.prippi.stream.torrent

import android.content.Context
import com.prippi.stream.ForumReleaseParser
import com.prippi.stream.ContentItem
import com.prippi.stream.PlaybackRequest
import com.prippi.stream.TorrentSourceIndex
import com.prippi.stream.TorrentSourcePolicy
import com.prippi.stream.PosterQuality
import org.json.JSONArray

/** Private, device-local release index; no account credentials, shared export or Git data. */
class TorrentLabCatalog(private val context: Context) : TorrentSourceIndex {
    private val reader=VodIndexReader.get(context)
    private val prefs=context.getSharedPreferences(if(com.prippi.stream.BuildConfig.TORRENT_LAB)"torrent_lab_catalog" else "vod_playback",Context.MODE_PRIVATE)
    private val healthPrefs=context.getSharedPreferences("torrent_lab_health",Context.MODE_PRIVATE)
    @Volatile private var settingsReady=false
    @Volatile private var enabled=false
    @Volatile private var maxHeight=1080
    @Volatile private var allowHdr=false
    @Volatile private var healthSnapshot=org.json.JSONObject()
    private val settingsListener=android.content.SharedPreferences.OnSharedPreferenceChangeListener{_,_->warmSettings()}
    init {prefs.registerOnSharedPreferenceChangeListener(settingsListener);warmSettings()}
    private fun warmSettings() {
        Thread({
            enabled=prefs.getBoolean("enabled",!com.prippi.stream.BuildConfig.TORRENT_LAB)
            maxHeight=prefs.getInt("max_height",if(com.prippi.stream.BuildConfig.TORRENT_LAB)1080 else 2160);allowHdr=prefs.getBoolean("allow_hdr",!com.prippi.stream.BuildConfig.TORRENT_LAB)
            healthSnapshot=runCatching{org.json.JSONObject(healthPrefs.getString("sources","{}") ?: "{}")}.getOrDefault(org.json.JSONObject())
            // The former 45s switch watchdog produced false negatives. Once per
            // policy revision, retire those temporary conclusions, not files or
            // successful decode evidence. Sources are still checked on selection.
            if(healthPrefs.getInt("startup_budget_revision",0)<2) {
                val now=System.currentTimeMillis()
                healthSnapshot.keys().forEach{key->healthSnapshot.optJSONObject(key)?.let{entry->
                    if(entry.optLong("until")>now){entry.put("until",0);entry.put("failures",0)}
                }}
                healthPrefs.edit().putString("sources",healthSnapshot.toString()).putInt("startup_budget_revision",2).apply()
            }
            settingsReady=true
            PosterQuality.invalidate()
        },"PrippiVodPreferences").apply{isDaemon=true}.start()
    }
    private val discovery by lazy { RemoteVodDiscovery(context,this) }
    override fun discover(item:ContentItem,callback:(List<PlaybackRequest>)->Unit):Boolean =
        discovery.start(item,callback)
    override fun cancelDiscovery() { discovery.cancel() }
    private fun health()=org.json.JSONObject(healthSnapshot.toString())
    override fun sourceFailed(uri:String) {
        val sid=TorrentSourcePolicy.sourceId(uri) ?: return
        val rows=health();val previous=rows.optJSONObject(sid)
        val failures=(previous?.optInt("failures") ?: 0).coerceIn(0,6)+1
        rows.put(sid,org.json.JSONObject().put("failures",failures)
            .put("until",System.currentTimeMillis()+TorrentSourcePolicy.cooldownMs(failures)))
        // Keep only device-local bounded health. Never claim global source death.
        if(rows.length()>200)rows.keys().asSequence().filter{it!=sid}.firstOrNull()?.let{rows.remove(it)}
        healthSnapshot=rows;healthPrefs.edit().putString("sources",rows.toString()).apply()
        PosterQuality.invalidate()
    }
    override fun sourceDecoded(uri:String,width:Int,height:Int) {
        if(width<=0 || height<=0)return
        val sid=TorrentSourcePolicy.sourceId(uri) ?: return
        val rows=health();val old=rows.optJSONObject(sid)
        if(old!=null && old.optInt("width")==width && old.optInt("height")==height && old.optLong("until")==0L)return
        rows.put(sid,org.json.JSONObject().put("failures",0).put("until",0)
            .put("width",width).put("height",height).put("decoded_at",System.currentTimeMillis()))
        healthSnapshot=rows;healthPrefs.edit().putString("sources",rows.toString()).apply()
        PosterQuality.invalidate()
    }

    private fun compatible(row:org.json.JSONObject, health:org.json.JSONObject, now:Long, manual:Boolean=false):Boolean {
        val height=row.optInt("height")
        if(height !in setOf(1080,2160) || height>maxHeight)return false
        val sid=TorrentSourcePolicy.sourceId(row.optString("magnet")) ?: return false
        if(!manual && TorrentSourcePolicy.suppressed(health.optJSONObject(sid)?.optLong("until") ?: 0,now)) return false
        // A device's advertised HDR/codec capabilities can be incomplete.
        // Show indexed choices and let the player handle actual decode failure.
        return true
    }

    override fun prefetchBadge(item:ContentItem):Boolean = if(settingsReady && !enabled)true else reader.prefetchBadge(item)

    override fun badgeHeight(item:ContentItem):Int {
        if(!PosterQuality.supports(item))return 0
        val observed=reader.observedSeriesBadge(item)
        if(!settingsReady || !enabled)return observed
        val health=healthSnapshot
        val now=System.currentTimeMillis()
        val indexed=reader.cached(item,wholeSeries=item.isSeries && !item.isEpisode,forBadge=true).asSequence()
            .filter{PosterQuality.covers(item,it.optInt("season"),it.optInt("episode")) && compatible(it,health,now)}
            .maxOfOrNull{it.optInt("height")} ?: 0
        return maxOf(indexed,observed)
    }
    override fun candidates(item: ContentItem): List<PlaybackRequest> = candidates(item,false)
    override fun manualCandidates(item: ContentItem): List<PlaybackRequest> = candidates(item,true)
    private fun candidates(item: ContentItem, manual:Boolean): List<PlaybackRequest> {
        if(item.isLive || item.isEvent || (item.isSeries && !item.isEpisode))return emptyList()
        if(!settingsReady || !enabled)return emptyList()
        val type=if(item.isEpisode)"tv" else "movie"
        val id=reader.identity(item) ?: return emptyList()
        if(id.isBlank())return emptyList()
        val rows=reader.cached(item)
        val localHealth=healthSnapshot;val now=System.currentTimeMillis()
        return rows.filter { r ->
            r.optString("tmdb")==id && r.optString("type")==type &&
                (!item.isEpisode || r.optInt("season")==item.season && r.optInt("episode")==item.episode) &&
                compatible(r,localHealth,now,manual)
        }.sortedWith(compareByDescending<org.json.JSONObject>{it.optInt("height")}.thenBy{it.optBoolean("hdr")})
            .distinctBy{Triple(TorrentSourcePolicy.sourceId(it.optString("magnet")),it.optInt("season"),it.optInt("episode"))}
            .take(12).map { r ->
            val uri=r.optString("magnet")+if(type=="tv")"&prippi_s=${item.season}&prippi_e=${item.episode}" else ""
            PlaybackRequest(uri,"","torrent","it","{}",
            label="Alternativa ${r.optInt("height")}p",server="torrent_lab",subtitlesEnabled=true,
                requiresMain10 = r.optInt("bit_depth")==10 || r.optString("profile").lowercase().replace(" ","")=="main10",
                maxVideoHeight=r.optInt("height"),textLanguage="it",videoCodec=r.optString("codec","unknown"),dynamicRange=r.optString("dynamic_range","unknown")) }.also{result->
            android.util.Log.i("PrippiVod","candidates type=$type tmdb=$id season=${item.season} episode=${item.episode} cached=${rows.size} eligible=${result.size} cap=$maxHeight hdr=$allowHdr")
        }
    }
    override fun prefetch(items:List<ContentItem>) { reader.prefetch(items) }
    override fun lookupPending(item:ContentItem):Boolean = reader.lookupPending(item)

    companion object {
    fun save(context: Context,releases: List<ForumReleaseParser.Release>) {
        VodIndexReader.get(context).importLab(releases)
        val prefs=context.getSharedPreferences("torrent_lab_catalog",Context.MODE_PRIVATE)
        val previous=runCatching { JSONArray(prefs.getString("releases","[]")) }.getOrDefault(JSONArray())
        val values=(0 until previous.length()).mapNotNull { previous.optJSONObject(it) }.toMutableList()
        releases.forEach { r ->
            values.removeAll{TorrentSourcePolicy.sourceId(it.optString("magnet"))==TorrentSourcePolicy.sourceId(r.magnet) && it.optInt("season")==r.season && it.optInt("episode")==r.episode && it.optString("tmdb")==r.tmdb && it.optString("type")==r.type}
            values+=r.toJson().put("seen_at",System.currentTimeMillis())
        }
        prefs.edit().putString("releases",JSONArray(values.takeLast(500)).toString()).apply()
    }
    }
}
