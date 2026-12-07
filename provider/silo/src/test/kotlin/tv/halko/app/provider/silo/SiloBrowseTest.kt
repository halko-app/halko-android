// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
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
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.SourceConfig

class SiloBrowseTest {
    private val source = SourceId("silo-1")

    private class Host : HostContext {
        override val clientId = "client-1"
        override val appVersion = "0.3.0"
        override val deviceName = "Den"
        override val isTelevision = true
        override suspend fun updateSecrets(source: SourceId, values: Map<String, String>) = Unit
        override suspend fun findInCatalog(source: SourceId, type: MediaType, ids: ExternalIds): MediaRef? = null
    }

    private val page = """{"items":[
        {"content_id":"m1","type":"movie","title":"Seen","user_state":{"played":true}},
        {"content_id":"m2","type":"movie","title":"Unseen","user_state":{"played":false}},
        {"content_id":"m3","type":"movie","title":"New"}
    ]}"""

    private val sent = ArrayList<HttpUrl>()

    /** A fake server that answers every catalogue page with [page], or refuses a query with rule groups when [refuseGroups]. */
    private fun silo(refuseGroups: Boolean = false): SiloSource {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request().also { sent += it.url }
            val refuse = refuseGroups && request.url.queryParameter("groups") != null
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if (refuse) 422 else 200).message(if (refuse) "Unprocessable" else "OK")
                .body((if (refuse) "{}" else page).toResponseBody("application/json".toMediaType())).build()
        }.build()
        val http = SiloHttp(client, Host(), "http://192.168.1.20:8090".toHttpUrl())
        return SiloSource(SourceConfig(source, "silo", "Den", mapOf(tv.halko.app.provider.SourceKeys.SERVER_NAME to "Den")), http, Host())
    }

    @Test
    fun unwatchedOnlyAsksTheServerForUnwatchedTitlesAndKeepsOnlyThose() = runTest {
        val items = silo().browse(MediaRef(source, "1"), BrowseQuery(unwatchedOnly = true), null).items
        assertEquals(listOf("Unseen", "New"), items.map { it.title })
        val rule = Json.parseToJsonElement(sent.single().queryParameter("groups")!!).jsonArray.single()
            .jsonObject.getValue("rules").jsonArray.single().jsonObject
        assertEquals("watched", rule.getValue("field").jsonPrimitive.content)
        assertEquals("is", rule.getValue("op").jsonPrimitive.content)
        assertEquals(false, rule.getValue("value").jsonPrimitive.boolean)
    }

    @Test
    fun aServerThatRefusesTheRuleStillGivesOnlyUnwatchedTitles() = runTest {
        val items = silo(refuseGroups = true).browse(MediaRef(source, "1"), BrowseQuery(unwatchedOnly = true), null).items
        assertEquals(listOf("Unseen", "New"), items.map { it.title })
        assertNull(sent.last().queryParameter("groups"))
    }

    @Test
    fun aNormalListingSendsNoRuleAndKeepsEverything() = runTest {
        val items = silo().browse(MediaRef(source, "1"), BrowseQuery(), null).items
        assertEquals(3, items.size)
        assertNull(sent.single().queryParameter("groups"))
    }
}
