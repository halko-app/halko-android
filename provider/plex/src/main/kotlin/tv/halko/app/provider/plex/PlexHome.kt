// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import okhttp3.HttpUrl.Companion.toHttpUrl
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.RemoteProfile
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.decodeReply

@Serializable
internal data class PlexHomeUser(
    val id: Long? = null,
    val uuid: String,
    val title: String = "",
    val username: String? = null,
    val restricted: Boolean = false,
    /** True when the user has a PIN. */
    val protected: Boolean = false,
    val admin: Boolean = false,
)

@Serializable
internal data class PlexSwitchedUser(val uuid: String? = null, val authToken: String? = null)

/** Plex Home: list the home's users and switch to one (with its PIN when protected). */
internal class PlexHome(private val http: PlexHttp) {

    suspend fun users(accountToken: String): List<PlexHomeUser> {
        val body = http.get(HOME_USERS.toHttpUrl(), accountToken)
        // The endpoint answers either a bare array or { "users": [...] } depending on version.
        val element = PlexJson.parseToJsonElement(body)
        val array = when (element) {
            is JsonArray -> element
            is JsonObject -> element["users"]?.jsonArray ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        return PlexJson.decodeFromJsonElement(ListSerializer(PlexHomeUser.serializer()), array)
    }

    /** Returns the switched user's own plex.tv token. */
    suspend fun switchTo(accountToken: String, uuid: String, pin: String?): String {
        val url = "$HOME_USERS/$uuid/switch".toHttpUrl().newBuilder()
            .apply { if (!pin.isNullOrBlank()) addQueryParameter("pin", pin) }
            .build()
        val user = try {
            PlexJson.decodeReply(PlexSwitchedUser.serializer(), http.post(url, accountToken), "Plex")
        } catch (e: PlexHttpException) {
            if (e.code == 401 || e.code == 403) throw ProviderException("That PIN isn't right.", e)
            throw e
        }
        return user.authToken ?: throw ProviderException("Plex didn't return a token for that user.")
    }

    fun profiles(users: List<PlexHomeUser>, config: SourceConfig): List<RemoteProfile> {
        val current = config.values[PlexKeys.HOME_USER]
        return users.map { u ->
            RemoteProfile(
                id = u.uuid,
                name = u.title.ifBlank { u.username.orEmpty() },
                hasPin = u.protected,
                isCurrent = if (current == null) u.admin else current == u.uuid,
                isRestricted = u.restricted,
            )
        }
    }

    private companion object {
        const val HOME_USERS = "https://clients.plex.tv/api/v2/home/users"
    }
}
