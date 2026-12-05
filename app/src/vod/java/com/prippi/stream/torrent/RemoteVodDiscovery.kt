package com.prippi.stream.torrent

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import com.prippi.stream.ContentItem
import com.prippi.stream.ForumReleaseParser
import com.prippi.stream.PlaybackRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

/** Compatibility diagnostic lookup; ordinary playback uses the RAM cache only. */
class RemoteVodDiscovery(private val context:Context,private val catalog:TorrentLabCatalog) {
    private val handler=Handler(Looper.getMainLooper())
    private val generation=AtomicInteger()
    private var busy=false
    fun cancel(){generation.incrementAndGet();busy=false}

    fun start(item:ContentItem,callback:(List<PlaybackRequest>)->Unit):Boolean {
        // Diagnostic entry point only; normal playback never calls discovery.
        catalog.prefetch(listOf(item))
        check(Looper.myLooper()==Looper.getMainLooper())
        if(busy || item.isLive || item.isEvent || item.isSeries ||
            !context.getSharedPreferences("torrent_lab_catalog",Context.MODE_PRIVATE).getBoolean("enabled",false))return false
        val parent=item.toJson().optJSONObject("_app_series_parent")?.let{ContentItem.fromJson(it)}
        val id=parent?.tmdbId?.takeIf{it.isNotBlank()} ?: item.tmdbId
        if(!Regex("[1-9][0-9]{0,9}").matches(id))return false
        val title=(if(item.isEpisode)parent?.title?.takeIf{it.isNotBlank()}
            ?: item.toJson().optJSONObject("infoLabels")?.optString("tvshowtitle").orEmpty() else item.title).take(140)
        if(title.length<2)return false
        val token=runCatching{AtomicFile(File(context.filesDir,"live-device.token")).readFully().toString(Charsets.US_ASCII).trim()}
            .getOrNull()?.takeIf{Regex("[A-Za-z0-9_-]{43}").matches(it)} ?: return false
        val type=if(item.isEpisode)"tv" else "movie"
        val query=JSONObject().put("type",type).put("tmdb",id).put("title",title)
            .put("season",if(item.isEpisode)item.season else 0).put("episode",if(item.isEpisode)item.episode else 0)
        busy=true
        val current=generation.incrementAndGet()
        Thread({
            val rows=runCatching {
                val conn=URL("https://prippistream-live.prippistream-profiles.workers.dev/v1/vod/lookup")
                    .openConnection() as HttpURLConnection
                try {
                    conn.instanceFollowRedirects=false;conn.connectTimeout=2500;conn.readTimeout=3500
                    conn.requestMethod="POST";conn.doOutput=true
                    conn.setRequestProperty("Authorization","Bearer $token")
                    conn.setRequestProperty("User-Agent","PrippiStream-VOD/1.0")
                    conn.setRequestProperty("Content-Type","application/json")
                    conn.outputStream.use{it.write(query.toString().toByteArray())}
                    check(conn.responseCode==200)
                    val data=conn.inputStream.use{input->
                        val output=ByteArrayOutputStream()
                        val buffer=ByteArray(8192)
                        while(true) {
                            val count=input.read(buffer);if(count<0)break
                            check(output.size()+count<=110000);output.write(buffer,0,count)
                        }
                        JSONObject(output.toByteArray().toString(Charsets.UTF_8))
                    }
                    val success=data.optLong("last_success",0)
                    if(success<=0 || System.currentTimeMillis()-success>7*86400000L)emptyList()
                    else {
                        val releases=data.optJSONArray("releases") ?: JSONArray()
                        val links=JSONArray()
                        for(i in 0 until releases.length()) {
                            val row=releases.optJSONObject(i) ?: continue
                            if(row.optString("tmdb")==id && row.optString("type")==type &&
                                (!item.isEpisode || row.optInt("season")==item.season && row.optInt("episode")==item.episode)) {
                                links.put(JSONObject().put("label",row.optString("label")).put("url",row.optString("magnet")))
                            }
                        }
                        ForumReleaseParser.parse(JSONObject().put("tmdb","https://www.themoviedb.org/$type/$id").put("links",links))
                    }
                } finally {conn.disconnect()}
            }.getOrDefault(emptyList())
            handler.post {
                if(generation.get()!=current)return@post
                busy=false
                if(rows.isNotEmpty())TorrentLabCatalog.save(context,rows)
                callback(if(rows.isNotEmpty())catalog.candidates(item) else emptyList())
            }
        },"PrippiVodIndex").start()
        return true
    }
}
