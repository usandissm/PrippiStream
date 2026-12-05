package com.prippi.stream

import org.junit.Assert.*
import org.junit.Test

class QualitySwitchPolicyTest {
    private val old=PlaybackRequest("https://example.invalid/old","","hls","it","{}")
    private val next=old.copy(url="https://example.invalid/new",maxVideoHeight=2160)
    private fun change(playing:Boolean=true,targets:List<PlaybackRequest> = listOf(next))=QualitySwitchPolicy(listOf(old),0,targets,
        QualitySwitchPolicy.Snapshot(12_345,100_000,playing))
    @Test fun exactPositionAndPausedStateRemainCaptured() {
        val c=change(false)
        assertEquals(12_345,c.snapshot.positionMs);assertFalse(c.snapshot.playWhenReady)
        assertEquals(12_345,c.positionFor(100_000));assertEquals(12_345,c.positionFor(-1))
    }
    @Test fun shorterVersionIsClampedAndDurationDifferenceDetected() {
        val c=change()
        assertEquals(9_000,c.positionFor(10_000));assertTrue(c.durationDiffers(40_000))
        assertFalse(c.durationDiffers(-1));assertFalse(c.durationDiffers(99_000))
    }
    @Test fun triesAlternativeThenRollsBackOnlyOnce() {
        val c=change(targets=listOf(next,next.copy(url="https://example.invalid/new2")))
        assertEquals(QualitySwitchPolicy.Failure.NEXT_TARGET,c.failure(0));assertFalse(c.restoring)
        assertEquals(QualitySwitchPolicy.Failure.RESTORE_PREVIOUS,c.failure(1));assertTrue(c.restoring)
        assertEquals(QualitySwitchPolicy.Failure.EXHAUSTED,c.failure(0))
    }
    @Test fun failedFirstSourceRestoresExactPreviousRequest() {
        val c=change()
        assertEquals(QualitySwitchPolicy.Failure.RESTORE_PREVIOUS,c.failure(0))
        assertSame(old,c.previous[c.previousIndex])
    }
    @Test fun snapshotKeepsTrackPreferencesAndPlaybackParameters() {
        val tracks=MediaTrackPreferences(StoredTrackPreference(TrackPreferenceMode.TRACK,TrackDescriptor("it","Italiano")),StoredTrackPreference(TrackPreferenceMode.OFF))
        val s=QualitySwitchPolicy.Snapshot(4000,100000,false,.4f,1.25f,1f,tracks,true)
        assertEquals("it",s.tracks.audio?.descriptor?.language);assertEquals(TrackPreferenceMode.OFF,s.tracks.subtitles?.mode)
        assertTrue(s.subtitlesUserChanged);assertEquals(.4f,s.volume,.001f);assertEquals(1.25f,s.speed,.001f)
    }
    @Test fun budgetDoesNotExpireWhileAppIsInBackground() {
        val budget=TorrentStartupBudget(0,1000)
        assertFalse(budget.tick(0,true));assertFalse(budget.tick(400,true))
        assertFalse(budget.tick(600,false));assertFalse(budget.tick(100000,true))
        assertTrue(budget.tick(100600,true))
    }
    @Test fun resolvingAndMediaHaveIndependentAdequateBudgets() {
        assertTrue(QualitySwitchPolicy.resolveBudgetMs()>60_000)
        assertEquals(90_000,QualitySwitchPolicy.mediaBudgetMs("torrent"))
        val resolving=TorrentStartupBudget(0,QualitySwitchPolicy.resolveBudgetMs())
        resolving.tick(0,true);assertFalse(resolving.tick(61_000,true))
        val media=TorrentStartupBudget(61_000,QualitySwitchPolicy.mediaBudgetMs("hls"))
        media.tick(61_000,true);assertFalse(media.tick(62_000,true))
    }
    @Test fun signedSourcesAreRenewedButTorrentAndStaticFilesAreNot() {
        assertTrue(QualitySwitchPolicy.needsFreshSource(old,"streamingcommunity"))
        assertTrue(QualitySwitchPolicy.needsFreshSource(old.copy(server="streamingcommunityws"),"other"))
        assertTrue(QualitySwitchPolicy.needsFreshSource(old.copy(bootstrapUrl="https://example.invalid/embed"),"other"))
        assertFalse(QualitySwitchPolicy.needsFreshSource(old,"local_fixture"))
        assertFalse(QualitySwitchPolicy.needsFreshSource(old.copy(manifest="torrent"),"streamingcommunity"))
    }
    @Test fun renewedPreviousPlanCanTryItsOwnFreshFallbacks() {
        val c=change()
        assertEquals(QualitySwitchPolicy.Failure.RESTORE_PREVIOUS,c.failure(0))
        assertEquals(QualitySwitchPolicy.Failure.NEXT_TARGET,c.failure(0,2))
        assertEquals(QualitySwitchPolicy.Failure.EXHAUSTED,c.failure(1,2))
        assertTrue(c.exhausted)
    }
}
