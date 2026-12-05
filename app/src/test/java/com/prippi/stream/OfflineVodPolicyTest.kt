package com.prippi.stream

import org.junit.Assert.*
import org.junit.Test

class OfflineVodPolicyTest {
    private fun member(index:Int,name:String,bytes:Long=100_000)=OfflineVodPolicy.Member(index,name,bytes)

    @Test fun seasonPackSelectsOnlyTheExactVideoAndItsSubtitles() {
        val files=listOf(member(0,"Show/Show.S02E01.mkv"),member(1,"Show/Show.S02E02.mkv"),
            member(2,"Subs/Show.S02E02.ita.forced.srt",200),member(3,"Subs/Show.S02E01.srt",220),
            member(4,"Show/Show.S03E02.mkv"),member(5,"Show/Show.S02E02.sample.mp4"))
        val selected=OfflineVodPolicy.select(files,2,2)!!
        assertEquals(1,selected.video.index)
        assertEquals(listOf(2),selected.subtitles.map{it.index})
        assertEquals(100_200L,selected.totalBytes)
    }
    @Test fun joinedEpisodesAndAmbiguousFilesAreNotGuessed() {
        assertNull(OfflineVodPolicy.select(listOf(member(0,"Show.S02E02-E03.mkv")),2,2))
        assertNull(OfflineVodPolicy.select(listOf(member(0,"Show.S02E02.mkv"),member(1,"other/Show.S02E02.mkv")),2,2))
        assertNull(OfflineVodPolicy.select(listOf(member(0,"Show.S02E021.mkv")),2,2))
    }
    @Test fun movieMayIncludeMatchingSubtitlesButNotADifferentFilm() {
        val selected=OfflineVodPolicy.select(listOf(member(0,"Film.mkv"),member(1,"Subs/Film.ita.srt",200),
            member(2,"Other.srt",200),member(3,"Film.en.srt",OfflineVodPolicy.MAX_SUBTITLE_BYTES+1)),0,0)!!
        assertEquals(listOf(1),selected.subtitles.map{it.index})
        assertNull(OfflineVodPolicy.select(listOf(member(0,"Film.mkv"),member(1,"Other.mkv")),0,0))
    }
    @Test fun invalidPathsAreRejectedEvenForUnselectedMembers() {
        for(path in listOf("../Other.mkv","/Other.mkv","C:/Other.mkv","sub\\Other.mkv","a//Others.mkv","a/./Others.mkv")) {
            assertFalse(OfflineVodPolicy.safePath(path))
            assertNull(OfflineVodPolicy.select(listOf(member(0,"Film.mkv"),member(1,path)),0,0))
        }
    }
    @Test fun freeSpaceAndProgressAreCheckedBeforeCompletion() {
        val reserve=TorrentStreamPolicy.FREE_RESERVE_BYTES
        assertFalse(OfflineVodPolicy.fits(10_000,reserve+9_999))
        assertTrue(OfflineVodPolicy.fits(10_000,reserve+10_000))
        assertFalse(OfflineVodPolicy.fits(Long.MAX_VALUE,Long.MAX_VALUE))
        assertEquals(50f,OfflineVodPolicy.progress(500,1000),0f)
        assertTrue(OfflineVodPolicy.progress(1000,1000)<100f)
        assertEquals(3L,OfflineVodPolicy.etaSeconds(501,1000,200))
        assertNull(OfflineVodPolicy.etaSeconds(501,1000,0))
    }

    @Test fun offlineForcedSubtitlesKeepTheirOwnLanguage() {
        assertEquals(OfflineVodPolicy.Subtitle("it",true),OfflineVodPolicy.subtitle("Serie.S02E02.ita.forzati.srt"))
        assertEquals(OfflineVodPolicy.Subtitle("en",true),OfflineVodPolicy.subtitle("Serie.S02E02.EN.forced.srt"))
        assertEquals(OfflineVodPolicy.Subtitle("und",false),OfflineVodPolicy.subtitle("Serie.S02E02.srt"))
    }
}
