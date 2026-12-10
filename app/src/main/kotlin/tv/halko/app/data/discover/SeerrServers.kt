// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import tv.halko.app.discover.SeerrClient
import tv.halko.app.discover.SeerrLogins
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.jellyfin.JellyfinSourceFactory
import tv.halko.app.provider.jellyfin.JfKeys
import tv.halko.app.provider.plex.PlexKeys
import tv.halko.app.provider.plex.PlexSourceFactory

/**
 * One Overseerr / Jellyseerr the household uses, and the media server it serves. A household can run one for each of
 * its servers; requests for a server go through the Seerr tied to it.
 */
@Serializable
data class SeerrServer(
    val id: String,
    val url: String,
    /** The kind of media server Seerr uses ([SeerrLogins.PLEX], [SeerrLogins.JELLYFIN], [SeerrLogins.EMBY]); null until Seerr has said. */
    val kind: Int? = null,
    /** The server it serves, by [SeerrTies.keyOf]; null while it is tied to none, when it serves any title. */
    val server: String? = null,
)

/** A media server a Seerr can be tied to, as the household has it. */
data class TieChoice(val key: String, val name: String, val url: String?)

/** Which server each Seerr serves, and how that is worked out. */
object SeerrTies {
    private val json = Json { ignoreUnknownKeys = true }
    private val listSerializer = ListSerializer(SeerrServer.serializer())

    fun encode(list: List<SeerrServer>): String = json.encodeToString(listSerializer, list)

    fun decode(stored: String?): List<SeerrServer> =
        stored?.let { runCatching { json.decodeFromString(listSerializer, it) }.getOrNull() }.orEmpty()

    /** A new Seerr's id: short, and not one already in [taken]. */
    fun newId(taken: Collection<String>): String {
        while (true) {
            val id = "s" + java.util.UUID.randomUUID().toString().replace("-", "").take(8)
            if (id !in taken) return id
        }
    }

    /**
     * The key a Seerr is tied with: the server's own id, which every profile's copy of that server shares. Null for a
     * server Seerr can't serve (Silo, a playlist) and for one saved without its id.
     */
    fun keyOf(c: SourceConfig): String? = when (c.factoryKind) {
        PlexSourceFactory.KIND -> c.values[PlexKeys.MACHINE_ID]
        JellyfinSourceFactory.JELLYFIN, JellyfinSourceFactory.EMBY -> c.values[JfKeys.SERVER_ID]
        else -> null
    }?.takeIf { it.isNotBlank() }?.let { "${c.factoryKind}:$it" }

    /** The Seerr kind of media server a key is for; null for a key that isn't one. */
    fun kindOf(key: String): Int? = when (key.substringBefore(':')) {
        PlexSourceFactory.KIND -> SeerrLogins.PLEX
        JellyfinSourceFactory.JELLYFIN -> SeerrLogins.JELLYFIN
        JellyfinSourceFactory.EMBY -> SeerrLogins.EMBY
        else -> null
    }

    /** The household's servers a Seerr of [kind] can serve, one per server whichever profiles have it, in the order given. */
    fun choices(kind: Int?, servers: List<SourceConfig>): List<TieChoice> =
        servers.mapNotNull { c -> keyOf(c)?.takeIf { kind == null || kindOf(it) == kind }?.let { TieChoice(it, c.displayName, addressOf(c)) } }
            .distinctBy { it.key }

    private fun addressOf(c: SourceConfig): String? =
        c.values[JfKeys.URL] ?: c.values[PlexKeys.LAST_ADDRESS]

    /**
     * The server a newly added Seerr serves without asking: the only one of its kind not tied to another Seerr, or the
     * one at the address Seerr's admin gave for it. Null when the viewer has to choose (or there is nothing to choose).
     */
    fun autoTie(logins: SeerrLogins, choices: List<TieChoice>, taken: Set<String>): String? {
        val ofKind = choices.filter { kindOf(it.key) == logins.mediaServer }
        val free = ofKind.filter { it.key !in taken }
        if (free.size == 1) return free.single().key
        val host = logins.externalHost?.let { SeerrClient.normalize(it)?.host } ?: return null
        return ofKind.filter { c -> c.url?.let { SeerrClient.normalize(it)?.host }.equals(host, ignoreCase = true) }
            .singleOrNull()?.key
    }

    /**
     * The Seerr servers a profile with [servers] requests through: each tied to one of its servers, and any tied to none.
     * A Seerr tied to a server the profile doesn't have is someone else's.
     */
    fun forProfile(all: List<SeerrServer>, servers: List<SourceConfig>): List<SeerrServer> {
        val mine = servers.mapNotNull(::keyOf).toSet()
        return all.filter { it.server == null || it.server in mine }
    }
}
