package com.prippi.stream

/** Fail closed for HDR formats whose output/decoder support is not established. */
object VideoRangePolicy {
    data class Capabilities(val hdr10Display:Boolean=false,val hdr10plusDisplay:Boolean=false,
        val dolbyVisionDisplay:Boolean=false,val tenBitDecoder:Boolean=false,
        val hdr10plusDecoder:Boolean=false,val dolbyVisionDecoder:Boolean=false)
    fun supports(range:String,c:Capabilities):Boolean = when(range) {
        "sdr","unknown"->true // codec/resolution check is separate; unknown != SDR.
        "hdr10"->c.hdr10Display && c.tenBitDecoder
        "hdr10plus"->c.hdr10plusDisplay && c.hdr10plusDecoder
        "dolby_vision"->c.dolbyVisionDisplay && c.dolbyVisionDecoder
        else->false // Generic HDR label has no reliable transfer-format identity.
    }
}
