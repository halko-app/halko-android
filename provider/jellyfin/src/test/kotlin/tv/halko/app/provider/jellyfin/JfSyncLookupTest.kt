// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.SyncIdentity

/** A sync looks up many episodes of the same show: the show's episode list is read once, not once per episode. */
class JfSyncLookupTest {
    private val den = SourceId("den")
    private val show = ExternalIds(tvdb = 81189)

    private object Host : HostContext {
        override val clientId = "client-1"
        override val appVersion = "1.0"
        override val deviceName = "Den"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
        override suspend fun findInCatalog(source: SourceId, type: MediaType, ids: ExternalIds): MediaRef? =
            if (type == MediaType.SHOW && ids.tvdb == 81189L) MediaRef(source, "s1") else null
    }

    private val requested = ArrayList<String>()

    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        requested += request.url.encodedPath
        val body = """{"Items":[
            {"Id":"e11","Type":"Episode","ParentIndexNumber":1,"IndexNumber":1},
            {"Id":"e12","Type":"Episode","ParentIndexNumber":1,"IndexNumber":2},
            {"Id":"e21","Type":"Episode","ParentIndexNumber":2,"IndexNumber":1}],"TotalRecordCount":3}"""
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()

    private val source = JellyfinSource(
        SourceConfig(den, "jellyfin", "Den", emptyMap()),
        JellyfinHttp(client, Host, JfFlavour.JELLYFIN, "http://192.168.1.20:8096".toHttpUrl(), "token", "user-1"),
        Host,
    )

    @Test
    fun episodesOfOneShowAreFoundFromOneReadOfItsList() = runBlocking {
        assertEquals(MediaRef(den, "e12"), source.findLocal(SyncIdentity(MediaType.EPISODE, show, season = 1, episode = 2)))
        assertEquals(MediaRef(den, "e21"), source.findLocal(SyncIdentity(MediaType.EPISODE, show, season = 2, episode = 1)))
        assertNull(source.findLocal(SyncIdentity(MediaType.EPISODE, show, season = 9, episode = 9)))
        assertEquals(listOf("/Shows/s1/Episodes"), requested)
    }
}
