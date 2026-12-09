// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.discover

import tv.halko.app.core.model.MediaType
import tv.halko.app.provider.ProviderException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

enum class RequestStatus(val label: String) {
    NONE("Not on your server"),
    REQUESTED("Requested"),
    DOWNLOADING("Requested · downloading"),
    PARTLY_AVAILABLE("Partly available"),
    AVAILABLE("Available"),
    /** The server won't take a request from this profile now: its request limit is used up. */
    LIMIT_REACHED("Request limit reached"),
    /** The server won't take a request for this title at all. */
    UNAVAILABLE("Can't be requested"),
    ;

    /** There is nothing to ask for: it's already asked for, or the server won't take a request. */
    val blocksRequest: Boolean get() = this == REQUESTED || this == DOWNLOADING || this == LIMIT_REACHED || this == UNAVAILABLE
}

/** Requests through Overseerr / Jellyseerr ("Seerr"), which forward to Radarr and Sonarr. */
class SeerrClient(private val client: OkHttpClient, serverUrl: String, private val apiKey: String) {

    private val base: HttpUrl = normalize(serverUrl) ?: throw ProviderException("Enter the Seerr address, e.g. http://192.168.1.20:5055.")

    /** Checks the address and API key. */
    suspend fun check() {
        call("GET", "api/v1/auth/me", null)
    }

    /** Requests a movie, or every season of a show. */
    suspend fun request(type: MediaType, tmdbId: Long) {
        val body = buildJsonObject {
            put("mediaType", if (type == MediaType.MOVIE) "movie" else "tv")
            put("mediaId", tmdbId)
            if (type != MediaType.MOVIE) put("seasons", "all")
        }.toString()
        call("POST", "api/v1/request", body)
    }

    /** Where a title stands in Seerr: not requested, requested, downloading, or (partly) on the server. */
    suspend fun status(type: MediaType, tmdbId: Long): RequestStatus {
        val body = call("GET", "api/v1/${if (type == MediaType.MOVIE) "movie" else "tv"}/$tmdbId", null)
        return parseStatus(body)
    }

    private suspend fun call(method: String, path: String, json: String?): String {
        val request = Request.Builder()
            .url(base.newBuilder().addPathSegments(path).build())
            .header("X-Api-Key", apiKey)
            .header("Accept", "application/json")
            .method(method, json?.toRequestBody("application/json".toMediaType()))
            .build()
        return runInterruptible(Dispatchers.IO) {
            try {
                client.newCall(request).execute().use { response ->
                    when {
                        response.isSuccessful -> response.body.string()
                        response.code == 401 || response.code == 403 -> throw ProviderException("Seerr rejected the API key.")
                        response.code == 409 -> throw ProviderException("This has already been requested.")
                        else -> throw ProviderException("Seerr returned an error (HTTP ${response.code}).")
                    }
                }
            } catch (e: ProviderException) {
                throw e
            } catch (e: IOException) {
                throw ProviderException("Couldn't reach Seerr at $base.", e)
            }
        }
    }

    companion object {
        /**
         * Seerr's mediaInfo.status: 1 unknown, 2 pending, 3 processing, 4 partly available, 5 available, 6 blocklisted,
         * 7 deleted. After a decline Seerr sets it back to unknown but keeps the request, so only a request still pending
         * (1) or approved (2) counts as one.
         */
        fun parseStatus(body: String): RequestStatus {
            val info = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(body) }.getOrNull()
                ?.let { it as? kotlinx.serialization.json.JsonObject }
                ?.get("mediaInfo") as? kotlinx.serialization.json.JsonObject ?: return RequestStatus.NONE
            val code = (info["status"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
            val requests = (info["requests"] as? kotlinx.serialization.json.JsonArray).orEmpty().count { r ->
                val status = ((r as? kotlinx.serialization.json.JsonObject)?.get("status") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
                status == null || status == 1 || status == 2
            }
            return when (code) {
                2 -> RequestStatus.REQUESTED
                3 -> RequestStatus.DOWNLOADING
                4 -> RequestStatus.PARTLY_AVAILABLE
                5 -> RequestStatus.AVAILABLE
                6 -> RequestStatus.UNAVAILABLE
                7 -> RequestStatus.NONE
                else -> if (requests > 0) RequestStatus.REQUESTED else RequestStatus.NONE
            }
        }

        fun normalize(input: String): HttpUrl? {
            val trimmed = input.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            val url = (if ("://" in trimmed) trimmed else "http://$trimmed").toHttpUrlOrNull() ?: return null
            return url.newBuilder().apply { if (!url.encodedPath.endsWith("/")) addPathSegment("") }.build()
        }
    }
}
