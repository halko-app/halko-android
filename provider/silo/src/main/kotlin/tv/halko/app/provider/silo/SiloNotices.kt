// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Notice
import tv.halko.app.core.model.NoticeKind
import tv.halko.app.core.model.NoticeTarget
import tv.halko.app.core.model.SourceId

@Serializable
internal data class SiloNotificationList(val items: List<SiloNotification> = emptyList())

/** One delivery in the profile's inbox. [seriesId] and [episodeId] are catalogue content ids, as items use. */
@Serializable
internal data class SiloNotification(
    val id: String,
    val type: String,
    @SerialName("series_id") val seriesId: String? = null,
    @SerialName("episode_id") val episodeId: String? = null,
    @SerialName("series_title") val seriesTitle: String? = null,
    @SerialName("episode_title") val episodeTitle: String? = null,
    @SerialName("season_number") val seasonNumber: Int? = null,
    @SerialName("episode_number") val episodeNumber: Int? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("poster_url") val posterUrl: String? = null,
    /** Facts that depend on [type]; unknown keys are ignored. */
    @SerialName("reason_flags") val flags: JsonObject = JsonObject(emptyMap()),
    @SerialName("created_at") val createdAt: String,
    @SerialName("read_at") val readAt: String? = null,
)

/** The profile's inbox on a Silo server. */
internal class SiloNotices(private val source: SourceId, private val http: SiloHttp) {

    /** Null when the server's inbox is off or missing (an older server). */
    suspend fun newest(limit: Int): List<Notice>? {
        val list = try {
            http.get("/api/v2/notifications", mapOf("status" to "all", "limit" to limit.coerceIn(1, 200).toString()), SiloNotificationList.serializer())
        } catch (e: SiloHttpException) {
            if (e.code == 404 || e.kind == tv.halko.app.provider.ServerRefusal.Kind.FEATURE_OFF) return null
            throw e
        }
        return list.items.mapNotNull { notice(it, source) }
    }

    suspend fun markRead(ids: List<String>) {
        for (id in ids) {
            if (!tv.halko.app.provider.RequestPaths.isSafeId(id)) continue
            try {
                http.send("POST", "/api/v2/notifications/$id/read")
            } catch (e: SiloHttpException) {
                // Gone on the server (expired, or another profile's): nothing left to mark.
                if (e.code != 404) throw e
            }
        }
    }

    companion object {
        /** Halko's notice for a delivery, or null for a kind Halko doesn't show or one with nothing to name. */
        internal fun notice(n: SiloNotification, source: SourceId): Notice? {
            // A fact of an unexpected shape (an object, a list) reads as missing, so one odd delivery can't stop the rest.
            val primitive = { key: String -> n.flags[key] as? JsonPrimitive }
            val flag = { key: String -> primitive(key)?.contentOrNull?.takeIf { it.isNotBlank() } }
            // Films and shows have separate TMDB ids: without the type, the Discover page can't be told.
            val type = when (flag("media_type")) {
                null -> null
                "movie" -> MediaType.MOVIE
                else -> MediaType.SHOW
            }
            val tmdbId = primitive("tmdb_id")?.longOrNull?.takeIf { it > 0 } ?: flag("tmdb_id")?.toLongOrNull()?.takeIf { it > 0 }
            val onServer = n.seriesId?.takeIf { it.isNotBlank() }?.let { NoticeTarget.Item(MediaRef(source, it)) }
            val discover = if (type != null && tmdbId != null) NoticeTarget.Title(type, tmdbId) else null
            val named = n.seriesTitle?.takeIf { it.isNotBlank() } ?: flag("title")
            val (kind, opens, detail) = when (n.type) {
                "request.fulfilled" -> {
                    val follower = primitive("follower")?.booleanOrNull == true
                    Triple(if (follower) NoticeKind.REQUEST_READY_TOLD else NoticeKind.REQUEST_READY, onServer ?: discover, null)
                }
                "request.approved" -> Triple(NoticeKind.REQUEST_APPROVED, discover, null)
                "request.declined" -> Triple(NoticeKind.REQUEST_DECLINED, discover, flag("reason")?.take(MAX_REASON))
                "watchlist.available" -> Triple(NoticeKind.WATCHLIST_READY, onServer ?: discover, null)
                "episode.available" -> {
                    val episode = n.episodeId?.takeIf { it.isNotBlank() }?.let { NoticeTarget.Item(MediaRef(source, it)) }
                    Triple(NoticeKind.NEW_EPISODE, episode ?: onServer, episodeLabel(n))
                }
                else -> return null
            }
            return Notice(
                id = n.id,
                kind = kind,
                title = named ?: return null,
                detail = detail,
                poster = poster(n),
                atEpochMs = epochMs(n.createdAt) ?: return null,
                read = n.readAt != null,
                opens = opens,
                about = discover,
            )
        }

        /** "S2 · E1 · Pilot", as the app writes an episode elsewhere. */
        private fun episodeLabel(n: SiloNotification): String? = listOfNotNull(
            if (n.seasonNumber != null && n.episodeNumber != null) "S${n.seasonNumber} · E${n.episodeNumber}" else null,
            n.episodeTitle?.takeIf { it.isNotBlank() },
        ).joinToString(" · ").ifEmpty { null }

        /** The server's public poster address; a bare TMDB path is turned into one. Local artwork without one shows none. */
        private fun poster(n: SiloNotification): String? {
            n.posterUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let { return it }
            val path = n.posterPath?.takeIf { it.startsWith("/") && !it.startsWith("//") }
                ?: (n.flags["poster_path"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.startsWith("/") && !it.startsWith("//") }
            return path?.let { "https://image.tmdb.org/t/p/w342$it" }
        }

        private fun epochMs(at: String): Long? = runCatching { java.time.OffsetDateTime.parse(at).toInstant().toEpochMilli() }.getOrNull()

        private const val MAX_REASON = 300
    }
}
