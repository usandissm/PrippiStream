package com.prippi.stream

import org.junit.Assert.assertEquals
import org.junit.Test

class EpisodeNameTest {
    @Test fun dropsSeasonEpisodeCodes() {
        assertEquals("Attivare il grasso bruno", episodeNameOnly("1x01 - Attivare il grasso bruno", "Rooster"))
        assertEquals("Che il gioco abbia inizio", episodeNameOnly("2x07 - Che il gioco abbia inizio", "Dexter: Resurrection"))
        assertEquals("Pilot", episodeNameOnly("S01E01 - Pilot", "Show"))
        assertEquals("Pilot", episodeNameOnly("S01E01: Pilot", "Show"))
    }

    @Test fun genericEpisodeLabelsBecomeEmpty() {
        assertEquals("", episodeNameOnly("16x02 - Ep.02", "MasterChef Italia"))
        assertEquals("", episodeNameOnly("8x05 - Ep.05", "GialappaShow"))
        assertEquals("", episodeNameOnly("Episodio 3", "Serie"))
        assertEquals("", episodeNameOnly("1x05", "Serie"))
        assertEquals("", episodeNameOnly("S.8 Ep.01", "GialappaShow"))
        assertEquals("Finale", episodeNameOnly("S8 Ep 01 - Finale", "Show"))
    }

    @Test fun dropsRepeatedShowName() {
        assertEquals("Che il gioco", episodeNameOnly("Dexter: Resurrection - 2x07 - Che il gioco", "Dexter: Resurrection"))
        assertEquals("", episodeNameOnly("The Crown", "The Crown"))
    }

    @Test fun keepsRealTitles() {
        assertEquals("The Crown Jewels", episodeNameOnly("The Crown Jewels", "The Crown Show"))
        assertEquals("Episodes of life", episodeNameOnly("Episodes of life", "Show"))
        assertEquals("1984", episodeNameOnly("1984", "Show"))
        assertEquals("Crowning", episodeNameOnly("Crowning", "Crown"))
    }

    @Test fun downloadTitleHasNoDuplicates() {
        val entry = DownloadEntry(
            key = "k", title = "Dexter: Resurrection - 2x07 - Che il gioco", showTitle = "Dexter: Resurrection",
            thumbnail = "", status = "done", progress = 100f, quality = "", error = "", showKey = "s",
            season = 2, episode = 7, totalBytes = 0,
        )
        assertEquals("Dexter: Resurrection · S02E07 · Che il gioco", entry.displayTitle)
        val crown = entry.copy(
            title = "The Crown", showTitle = "The Crown", season = 4, episode = 2,
            contentJson = """{"title":"4x02 - La prova di Balmoral","infoLabels":{"title":"The Crown"}}""",
        )
        assertEquals("The Crown · S04E02 · La prova di Balmoral", crown.displayTitle)
        assertEquals("The Crown · S04E02", crown.copy(contentJson = "{broken").displayTitle)
        assertEquals("GialappaShow · S08E05", entry.copy(title = "8x05 - Ep.05", showTitle = "GialappaShow", season = 8, episode = 5).displayTitle)
    }
}
