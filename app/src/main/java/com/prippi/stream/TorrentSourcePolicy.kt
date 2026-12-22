package com.prippi.stream

/** Local metadata rules only. No tracker contact or shared health assumptions. */
object TorrentSourcePolicy {
    val reference=Regex("prippivod:[?]key=(movie|tv):([1-9][0-9]{0,9}):([0-9]{1,2}):([0-9]{1,3}):([0-9a-f]{32})(?:&prippi_s=[0-9]{1,2}&prippi_e=[0-9]{1,3})?")
    fun sourceId(uri:String):String? {
        if(uri.startsWith("prippivod:"))return reference.matchEntire(uri)?.let{"ref:"+it.groupValues[5]}
        if(!uri.startsWith("magnet:?") || uri.length>8192 || uri.any{it.isWhitespace()})return null
        val hashes=runCatching{TorrentStreamPolicy.queryValues(uri,"xt")}.getOrNull() ?: return null
        val v1=mutableSetOf<String>();val v2=mutableSetOf<String>()
        for(xt in hashes) {
            when {
                Regex("urn:btih:[a-f0-9]{40}",RegexOption.IGNORE_CASE).matches(xt)->v1+=xt.drop(9).lowercase()
                Regex("urn:btih:[a-z2-7]{32}",RegexOption.IGNORE_CASE).matches(xt)-> {
                    var value=0;var bits=0;val hex=StringBuilder()
                    for(c in xt.drop(9).uppercase()) {
                        value=(value shl 5) or "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(c);bits+=5
                        if(bits>=8){bits-=8;hex.append(((value ushr bits) and 255).toString(16).padStart(2,'0'));value=value and ((1 shl bits)-1)}
                    }
                    v1+=hex.toString()
                }
                Regex("urn:btmh:1220[a-f0-9]{64}",RegexOption.IGNORE_CASE).matches(xt)->v2+=xt.drop(9).lowercase()
            }
        }
        if(v1.size>1 || v2.size>1)return null
        return v1.singleOrNull()?.let{"btih:$it"} ?: v2.singleOrNull()?.let{"btmh:$it"}
    }

    fun cooldownMs(failures:Int):Long = (15L*60*1000*(1L shl (failures-1).coerceIn(0,5))).coerceAtMost(6L*60*60*1000)
    fun suppressed(until:Long,now:Long):Boolean = until>now && until-now<=6L*60*60*1000
}
