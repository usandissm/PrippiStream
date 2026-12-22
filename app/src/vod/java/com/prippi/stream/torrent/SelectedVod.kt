package com.prippi.stream.torrent

import android.content.Context
import android.util.AtomicFile
import com.prippi.stream.DeviceProof
import com.prippi.stream.TorrentSourcePolicy
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.io.File

/** Resolve one choice only, on the playback/download worker. Never persist the reply. */
internal object SelectedVod {
    fun resolve(context:Context,uri:String):String {
        if(!uri.startsWith("prippivod:"))return uri // already queued by an older build
        val match=requireNotNull(TorrentSourcePolicy.reference.matchEntire(uri))
        val (type,id,season,episode,ref)=match.destructured
        val token=AtomicFile(File(context.filesDir,"live-device.token")).readFully().toString(Charsets.US_ASCII).trim()
        require(Regex("[A-Za-z0-9_-]{43}").matches(token))
        val body=JSONObject().put("type",type).put("tmdb",id).put("season",season.toInt())
            .put("episode",episode.toInt()).put("title","Selection").put("ref",ref).toString()
        val conn=URL("https://prippistream-live.prippistream-profiles.workers.dev/v2/vod/source").openConnection() as HttpURLConnection
        try {
            conn.requestMethod="POST";conn.doOutput=true;conn.useCaches=false
            conn.connectTimeout=3500;conn.readTimeout=5000
            conn.setRequestProperty("Content-Type","application/json")
            DeviceProof.sign(conn,token,body)
            conn.outputStream.use{it.write(body.toByteArray())}
            check(conn.responseCode==200){"Sorgente non disponibile"}
            val json=conn.inputStream.bufferedReader().use{reader->
                val out=StringBuilder()
                val chunk=CharArray(1024)
                while(true){val n=reader.read(chunk);if(n<0)break;require(out.length+n<=16384);out.append(chunk,0,n)}
                JSONObject(out.toString())
            }
            val magnet=json.getString("magnet")
            require(magnet.startsWith("magnet:?") && TorrentSourcePolicy.sourceId(magnet)!=null)
            return magnet
        }finally{conn.disconnect()}
    }
}
