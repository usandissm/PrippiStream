package com.prippi.stream

import org.junit.Assert.*
import org.junit.Test

class VideoRangePolicyTest {
    @Test fun noHdrOnUnverifiedDisplayOrDecoder() {
        val c=VideoRangePolicy.Capabilities()
        for(range in listOf("hdr10","hdr10plus","dolby_vision","hdr"))assertFalse(VideoRangePolicy.supports(range,c))
        assertTrue(VideoRangePolicy.supports("sdr",c));assertTrue(VideoRangePolicy.supports("unknown",c))
    }
    @Test fun hdr10RequiresBothTenBitDecoderAndHdrOutput() {
        assertFalse(VideoRangePolicy.supports("hdr10",VideoRangePolicy.Capabilities(hdr10Display=true)))
        assertFalse(VideoRangePolicy.supports("hdr10",VideoRangePolicy.Capabilities(tenBitDecoder=true)))
        assertTrue(VideoRangePolicy.supports("hdr10",VideoRangePolicy.Capabilities(hdr10Display=true,tenBitDecoder=true)))
    }
    @Test fun dolbyVisionCannotBeSubstitutedByGenericHevcOrHdr10() {
        val hdr10=VideoRangePolicy.Capabilities(hdr10Display=true,tenBitDecoder=true)
        assertFalse(VideoRangePolicy.supports("dolby_vision",hdr10))
        assertFalse(VideoRangePolicy.supports("dolby_vision",hdr10.copy(dolbyVisionDisplay=true)))
        assertTrue(VideoRangePolicy.supports("dolby_vision",hdr10.copy(dolbyVisionDisplay=true,dolbyVisionDecoder=true)))
    }
    @Test fun hdr10PlusRequiresSpecificCapabilities() {
        val hdr10=VideoRangePolicy.Capabilities(hdr10Display=true,tenBitDecoder=true)
        assertFalse(VideoRangePolicy.supports("hdr10plus",hdr10))
        assertTrue(VideoRangePolicy.supports("hdr10plus",hdr10.copy(hdr10plusDisplay=true,hdr10plusDecoder=true)))
    }
}
