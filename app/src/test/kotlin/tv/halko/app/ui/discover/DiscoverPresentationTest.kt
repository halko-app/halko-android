// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.discover.RequestStatus

class DiscoverPresentationTest {
    private val local = MediaRef(SourceId("plex"), "1")

    @Test
    fun `on your server plays films and opens shows`() {
        assertEquals(DiscoverAction.PLAY, discoverAction(MediaType.MOVIE, local, null, canRequest = true))
        assertEquals(DiscoverAction.OPEN, discoverAction(MediaType.SHOW, local, RequestStatus.AVAILABLE, canRequest = true))
        assertEquals("On your server", discoverStatus(local, RequestStatus.AVAILABLE))
    }

    @Test
    fun `requested titles can't be requested again`() {
        assertEquals(DiscoverAction.REQUESTED, discoverAction(MediaType.MOVIE, null, RequestStatus.DOWNLOADING, canRequest = true))
        assertEquals("Requested · downloading", discoverStatus(null, RequestStatus.DOWNLOADING))
    }

    @Test
    fun `no request button when the server won't take one`() {
        assertEquals(DiscoverAction.REQUESTED, discoverAction(MediaType.MOVIE, null, RequestStatus.LIMIT_REACHED, canRequest = true))
        assertEquals("Request limit reached", discoverStatus(null, RequestStatus.LIMIT_REACHED))
        assertEquals(DiscoverAction.REQUESTED, discoverAction(MediaType.SHOW, null, RequestStatus.UNAVAILABLE, canRequest = true))
        assertEquals("Can't be requested", discoverStatus(null, RequestStatus.UNAVAILABLE))
    }

    @Test
    fun `request needs Seerr`() {
        assertEquals(DiscoverAction.REQUEST, discoverAction(MediaType.MOVIE, null, RequestStatus.NONE, canRequest = true))
        assertEquals(DiscoverAction.NONE, discoverAction(MediaType.MOVIE, null, null, canRequest = false))
        assertEquals("Not on your server", discoverStatus(null, null))
    }
}
