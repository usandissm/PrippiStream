package com.prippi.stream

/** Time/identity rules shared by the reader and JVM regression tests. */
object VodCachePolicy {
    const val MAX_ENTRIES=32
    const val MAX_BYTES=4*1024*1024
    const val FRESH_MS=60*60*1000L
    const val MISS_MS=15*60*1000L
    const val MAX_AGE_MS=7*24*60*60*1000L
    fun key(type:String,id:String,season:Int):String? =
        if(type in setOf("movie","tv") && Regex("[1-9][0-9]{0,9}").matches(id) &&
            (if(type=="movie")season==0 else season in 1..99))"$type:$id:$season" else null
    fun usable(success:Long,now:Long)=success>0 && now>=success && now-success<=MAX_AGE_MS
    fun needsRefresh(at:Long,hasRows:Boolean,now:Long)=at<=0 || now<at || now-at>=(if(hasRows)FRESH_MS else MISS_MS)
}
