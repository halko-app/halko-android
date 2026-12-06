// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.search

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

class VoiceTargetTest {
    private fun item(title: String, type: MediaType) = MediaItem(ref = MediaRef(SourceId("s"), title + type), type = type, title = title)
    private fun channel(name: String) = Channel(SourceId("p"), name, null, name)

    @Test
    fun anExactFilmPlays() {
        val film = item("The Matrix", MediaType.MOVIE)
        val target = voiceTarget("matrix", listOf(item("The Matrix Reloaded", MediaType.MOVIE), film), emptyList())
        assertEquals(VoiceTarget.Play(film.ref), target)
    }

    @Test
    fun aShowOpensItsPage() {
        val show = item("The Office", MediaType.SHOW)
        assertEquals(VoiceTarget.Open(show.ref), voiceTarget("the office", listOf(show), emptyList()))
    }

    @Test
    fun aChannelTunesInWhenNoTitleMatches() {
        val bbc = channel("BBC One HD")
        assertEquals(VoiceTarget.Tune(bbc), voiceTarget("BBC One", listOf(item("BBC One Christmas", MediaType.MOVIE)), listOf(channel("BBC One Scotland"), bbc)))
    }

    @Test
    fun anythingLessThanAnExactMatchOpensSearch() {
        assertEquals(VoiceTarget.Search("matrix"), voiceTarget("matrix", listOf(item("The Matrix Reloaded", MediaType.MOVIE)), emptyList()))
        assertEquals(VoiceTarget.Search("!!"), voiceTarget("!!", emptyList(), emptyList()))
    }
}
