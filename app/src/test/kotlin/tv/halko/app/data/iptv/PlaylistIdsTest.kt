// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.iptv.XtreamKeys

/** Adding a playlist never takes the place of a different one that happens to share its id. */
class PlaylistIdsTest {
    private fun xtream(server: String) =
        SourceConfig(SourceId("xtream:tv.example:alex"), "xtream", "Den", mapOf(XtreamKeys.SERVER to server))

    @Test fun anotherPortGetsItsOwnId() {
        val saved = listOf(xtream("http://tv.example:8080"))
        val added = distinctFrom(saved, listOf(xtream("http://tv.example:9090"))).single()
        assertNotEquals(saved.single().id, added.id)
        // Added again, it finds itself rather than a third id.
        assertEquals(added.id, distinctFrom(saved + added, listOf(xtream("http://tv.example:9090"))).single().id)
    }

    @Test fun theSamePlaylistSavedAgainKeepsItsId() {
        val saved = listOf(xtream("http://tv.example:8080"))
        assertEquals(saved.single().id, distinctFrom(saved, listOf(xtream("http://tv.example:8080"))).single().id)
    }
}
