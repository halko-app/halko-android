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

    private fun seerr(id: String, name: String, status: RequestStatus?) = tv.halko.app.data.discover.TargetState(
        tv.halko.app.data.discover.RequestTarget.Seerr(tv.halko.app.data.discover.SeerrServer(id, "http://192.168.1.20:5055"), name),
        status,
    )

    @Test
    fun `one place to request reads as that place`() {
        assertEquals(RequestStatus.DOWNLOADING, requestSummary(listOf(seerr("s1", "Den", RequestStatus.DOWNLOADING))))
        assertEquals(null, requestSummary(listOf(seerr("s1", "Den", null))))
        assertEquals(null, requestSummary(emptyList()))
    }

    @Test
    fun `asked for on one server and not the other still offers Request`() {
        val states = listOf(seerr("s1", "Den", RequestStatus.REQUESTED), seerr("s2", "Media box", RequestStatus.NONE))
        assertEquals(RequestStatus.NONE, requestSummary(states))
        assertEquals(DiscoverAction.REQUEST, discoverAction(MediaType.MOVIE, null, requestSummary(states), canRequest = true))
    }

    @Test
    fun `asked for everywhere reads as the furthest along`() {
        val states = listOf(seerr("s1", "Den", RequestStatus.REQUESTED), seerr("s2", "Media box", RequestStatus.DOWNLOADING))
        assertEquals(RequestStatus.DOWNLOADING, requestSummary(states))
        assertEquals(DiscoverAction.REQUESTED, discoverAction(MediaType.MOVIE, null, requestSummary(states), canRequest = true))
    }

    @Test
    fun `each choice says where the title stands there`() {
        assertEquals("Den", requestChoiceLabel(seerr("s1", "Den", RequestStatus.NONE)))
        assertEquals("Den · Requested", requestChoiceLabel(seerr("s1", "Den", RequestStatus.REQUESTED)))
        assertEquals("Den · can't be reached", requestChoiceLabel(seerr("s1", "Den", null)))
    }

    @Test
    fun `signing in names the server whose account it uses`() {
        assertEquals("Sign in with Den", seerrSignInTitle("Den", email = false))
        assertEquals("Sign in to Seerr", seerrSignInTitle("Den", email = true))
        assertEquals("Sign in to Seerr", seerrSignInTitle(null, email = false))
    }

    // A place that delivers to one server, as a server taking requests itself does.
    private fun silo(name: String, status: RequestStatus?) = tied("x-$name", name, status)

    private fun tied(id: String, server: String, status: RequestStatus?) = tv.halko.app.data.discover.TargetState(
        tv.halko.app.data.discover.RequestTarget.Seerr(tv.halko.app.data.discover.SeerrServer(id, "http://192.168.1.20:5055"), server, setOf(SourceId(server))),
        status,
    )

    @Test
    fun `a title no server has can be requested everywhere`() {
        val states = listOf(silo("Silo", RequestStatus.NONE), tied("s1", "Den", RequestStatus.NONE), seerr("s2", "Untied", RequestStatus.NONE))
        assertEquals(states, requestPlaces(states, haveIt = null))
    }

    @Test
    fun `one server's copy leaves the others open`() {
        val states = listOf(silo("Silo", RequestStatus.NONE), tied("s1", "Den", RequestStatus.NONE), seerr("s2", "Untied", RequestStatus.NONE))
        val places = requestPlaces(states, haveIt = setOf(SourceId("Silo")))
        assertEquals(listOf("Den"), places.map { it.target.name })
        assertEquals("Request on Den", requestMoreLabel(places))
        assertEquals(emptyList<String>(), requestPlaces(states, haveIt = setOf(SourceId("Silo"), SourceId("Den"))).map { it.target.name })
        assertEquals("Request on another server", requestMoreLabel(states))
    }
}
