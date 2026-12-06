// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import org.junit.Assert.assertEquals
import org.junit.Test

class PlexHomeHubsTest {
    private fun hub(id: String, type: String = "movie", title: String = id) =
        PlexHub(hubIdentifier = id, title = title, type = type, metadata = listOf(PlexMetadata(ratingKey = "1")))

    @Test
    fun keepsPinnedHubsHalkoDoesNotBuild() {
        val hubs = listOf(
            hub("home.continue"),
            hub("movie.inprogress.1"),
            hub("tv.ondeck.2", "episode"),
            hub("movie.recentlyadded.1"),
            hub("home.playlists", "playlist"),
            hub("movie.recentlyreleased.1"),
            hub("custom.collection.1.12"),
            hub("movie.photo", "photo"),
            hub("movie.topunwatched.1", title = ""),
        )
        assertEquals(
            listOf("movie.recentlyreleased.1", "custom.collection.1.12"),
            PlexSource.homeHubs(hubs).map { it.hubIdentifier },
        )
    }
}
