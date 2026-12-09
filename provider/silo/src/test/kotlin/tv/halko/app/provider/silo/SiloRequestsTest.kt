// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.RequestState

class SiloRequestsTest {
    @Test
    fun mapsTheUserFacingState() {
        assertEquals(RequestState.PENDING, SiloSource.requestState("pending"))
        assertEquals(RequestState.PROCESSING, SiloSource.requestState("processing"))
        assertEquals(RequestState.PARTLY_AVAILABLE, SiloSource.requestState("partially_available"))
        assertEquals(RequestState.DECLINED, SiloSource.requestState("declined"))
        assertEquals(RequestState.CANCELLED, SiloSource.requestState("cancelled"))
        assertEquals(RequestState.FAILED, SiloSource.requestState("failed"))
        assertEquals(RequestState.NONE, SiloSource.requestState(null))
    }

    @Test
    fun titleStateFollowsTheDetail() {
        fun detail(json: String) = SiloSource.titleState(SiloJson.decodeFromString(RequestMediaDetail.serializer(), json))
        assertEquals(RequestState.AVAILABLE, detail("""{"availability":"available","request":{"requestable":false,"reason":"already_available"}}"""))
        assertEquals(RequestState.PENDING, detail("""{"availability":"missing","request":{"state":"pending","requestable":false,"reason":"already_requested"}}"""))
        assertEquals(RequestState.LIMIT_REACHED, detail("""{"availability":"missing","request":{"requestable":false,"reason":"quota_exceeded"}}"""))
        assertEquals(RequestState.NONE, detail("""{"availability":"missing","request":{"requestable":true}}"""))
    }

    @Test
    fun requestsAreUsableOnlyWhenAvailableAndAllowed() {
        assertTrue(SiloCapability("available").usable)
        assertFalse(SiloCapability("available", allowed = false).usable)
        assertFalse(SiloCapability("not_configured").usable)
    }

    @Test
    fun readsMyRequests() {
        val body = """{"items":[{"id":"1","media_type":"series","tmdb_id":1399,"title":"Show","poster_path":"/p.jpg","state":"processing","download":{"phase":"downloading","percent":43,"downloads":1,"updated_at":"2026-01-02T03:04:05Z"}}]}"""
        val r = SiloJson.decodeFromString(SiloMediaRequestList.serializer(), body).items.single()
        assertEquals(1399L, r.tmdbId)
        assertEquals(43, r.download?.percent)
        assertEquals("processing", r.state)
    }
}
