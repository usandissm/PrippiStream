package com.prippi.stream

import org.junit.Assert.*
import org.junit.Test

class AlternativeQualityPolicyTest {
    @Test fun qualityRowsSortAllResolutionsAndKeepDuplicateHeights() {
        assertEquals(listOf(1,3,2,0,4),AlternativeQualityPolicy.qualityOrder(listOf(720,2160,1080,2160,480)))
    }

    @Test fun fallbackTriesEachPeerAtSameHeightBeforeDescending() {
        val first=source(2160).copy(url="first",manifest="torrent")
        val second=first.copy(url="second")
        val hd=first.copy(url="fhd",maxVideoHeight=1080)
        val other=hd.copy(url="fhd2")
        val standard=first.copy(url="standard",manifest="hls",maxVideoHeight=720)
        assertEquals(listOf(second,hd,other,standard),
            TorrentAutoQuality.fallback(2160,listOf(first,hd,second,other,second),listOf(standard),setOf("first")))
        assertEquals(listOf(standard),
            TorrentAutoQuality.fallback(1080,listOf(first,hd,second,other),listOf(standard),setOf("fhd","fhd2")))
    }
    private fun source(height:Int,label:String="Sorgente")=PlaybackRequest("https://example.invalid/video","","progressive","it","{}",label=label,maxVideoHeight=height)

    @Test fun excludesSameAndLowerQuality() {
        assertEquals(listOf(2160),AlternativeQualityPolicy.alternatives(source(1080),listOf(source(720),source(1080),source(2160))).map{it.maxVideoHeight})
    }
    @Test fun unknownStandardIsNotFalselyAssumed720() {
        assertEquals(0,AlternativeQualityPolicy.standardHeight(source(0)))
        assertEquals(listOf(2160,1080),AlternativeQualityPolicy.alternatives(source(0),listOf(source(1080),source(2160))).map{it.maxVideoHeight})
    }
    @Test fun deduplicatesQualityChoicesAndKeepsBestFirst() {
        assertEquals(listOf(2160,1080),AlternativeQualityPolicy.alternatives(source(720),listOf(source(1080),source(2160),source(1080))).map{it.maxVideoHeight})
    }
    @Test fun readsKnownQualityLabel() {
        assertEquals(1080,AlternativeQualityPolicy.standardHeight(source(0,"Sorgente 1080p")))
        assertTrue(AlternativeQualityPolicy.alternatives(source(2160),listOf(source(1080))).isEmpty())
    }
    @Test fun separatesSdrHdr10PlusAndDolbyVisionAtSameResolution() {
        val sdr=source(2160).copy(dynamicRange="sdr",videoCodec="hevc")
        val hdr=sdr.copy(dynamicRange="hdr10",url="https://example.invalid/hdr")
        val dv=sdr.copy(dynamicRange="dolby_vision",url="https://example.invalid/dv")
        val plus=sdr.copy(dynamicRange="hdr10plus",url="https://example.invalid/plus")
        val choices=AlternativeQualityPolicy.choices(source(1080),listOf(dv,hdr,sdr,plus))
        assertEquals(listOf("sdr","hdr10","hdr10plus","dolby_vision"),choices.map{it.range})
        assertEquals(listOf("SDR","HDR10","HDR10+","Dolby Vision"),choices.map{it.rangeLabel})
        assertTrue(choices.all{it.sources.all{r->r.dynamicRange==it.range}})
    }
    @Test fun fallbackSourcesStayInsideChosenRange() {
        val sdr=source(2160).copy(dynamicRange="sdr")
        val sdr2=sdr.copy(url="https://example.invalid/sdr2")
        val dv=sdr.copy(dynamicRange="dolby_vision",url="https://example.invalid/dv")
        val chosen=AlternativeQualityPolicy.choices(source(1080),listOf(sdr,dv,sdr2)).first()
        assertEquals(2,chosen.sources.size);assertFalse(chosen.sources.contains(dv))
    }
    @Test fun unknownGammaNeverBecomesSdrAndRoundTripKeepsMetadata() {
        val r=source(2160).copy(videoCodec="hevc",dynamicRange="unknown")
        val restored=PlaybackRequest.fromJson(r.toJson())
        assertEquals("hevc",restored.videoCodec);assertEquals("unknown",restored.dynamicRange)
        assertEquals("Gamma non indicata",AlternativeQualityPolicy.choices(source(1080),listOf(restored)).single().rangeLabel)
    }
    @Test fun qualityChoicesContainNoSameOrLowerResolutionEvenForHdr() {
        assertTrue(AlternativeQualityPolicy.choices(source(2160),listOf(source(2160).copy(dynamicRange="dolby_vision"))).isEmpty())
        assertTrue(AlternativeQualityPolicy.choices(source(1080),listOf(source(1080).copy(dynamicRange="hdr10"))).isEmpty())
    }
    @Test fun unifiedMenuPrefersExistingStreamWithoutAskingForSourceType() {
        val native=AlternativeQualityPolicy.Choice(1080,"sdr",emptyList())
        val remote=AlternativeQualityPolicy.Choice(1080,"unknown",listOf(source(1080)))
        val uhd=AlternativeQualityPolicy.Choice(2160,"sdr",listOf(source(2160)))
        val menu=AlternativeQualityPolicy.unified(listOf(remote,uhd),listOf(native))
        assertEquals(listOf(2160,1080),menu.map{it.height})
        assertTrue(menu.last().sources.isEmpty())
    }
    @Test fun unifiedMenuIncludesHdAndPreservesHdrVariants() {
        val menu=AlternativeQualityPolicy.unified(listOf(AlternativeQualityPolicy.Choice(2160,"dolby_vision",listOf(source(2160)))),
            listOf(AlternativeQualityPolicy.Choice(720,"unknown",emptyList()),AlternativeQualityPolicy.Choice(2160,"sdr",emptyList())))
        assertEquals(listOf(2160,2160,720),menu.map{it.height})
        assertEquals("HD · 720p",menu.last().title)
    }
    @Test fun cinemaAspectRatioKeepsNominalQualityLabel() {
        assertEquals(2160,AlternativeQualityPolicy.nominalHeight(3832,1600))
        assertEquals(1080,AlternativeQualityPolicy.nominalHeight(1920,800))
        assertEquals(720,AlternativeQualityPolicy.nominalHeight(1280,544))
    }
}
