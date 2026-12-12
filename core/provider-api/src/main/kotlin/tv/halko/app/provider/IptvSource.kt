// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.ChannelGroup
import tv.halko.app.core.model.Programme
import tv.halko.app.core.model.SourceId

/** A playlist's channel list and where its guide data lives. */
data class IptvCatalog(
    val groups: List<ChannelGroup>,
    val channels: List<Channel>,
    /** XMLTV sources advertised by the playlist (url-tvg) or the provider (xmltv.php). */
    val epgUrls: List<String>,
)

/** An IPTV playlist: Xtream Codes or M3U. */
interface IptvSource {
    val id: SourceId

    /** This playlist's own User-Agent for playlist, guide and stream requests; null uses the app's setting. */
    val userAgent: String? get() = null

    /** Fetches groups and channels. */
    suspend fun load(): IptvCatalog

    /**
     * Streams the full guide to [onProgramme] without holding it in memory; the host
     * stores it. [onChannelName] reports XMLTV display names, used to match channels
     * whose playlist entry has no EPG id. A source that reads several guides calls [onGuideEnd] after each: true keeps
     * what that guide sent, false drops everything sent since the last guide that was kept (it failed part-way).
     */
    suspend fun loadEpg(
        onProgramme: (Programme) -> Unit,
        onGuideEnd: (kept: Boolean) -> Unit = {},
        onChannelName: (epgId: String, name: String) -> Unit = { _, _ -> },
    )

    fun liveUrl(channel: Channel): String

    /** Catch-up (timeshift) URL, or null when the channel has no archive for that programme. */
    fun catchupUrl(channel: Channel, programme: Programme, nowEpochMs: Long = System.currentTimeMillis()): String?

    /** How many streams the account allows at once and how many are open now; null when the playlist can't say. */
    suspend fun streams(): StreamAllowance? = null

    /** The account's state (when it ends, whether it is a trial, its stream limit); null when the playlist can't say. */
    suspend fun account(): PlaylistAccount? = streams()?.let { PlaylistAccount(streams = it) }
}

/** An account's stream limit: at most [max] at once, [active] open now (null when the provider doesn't say). */
data class StreamAllowance(val max: Int, val active: Int? = null)

/**
 * What a playlist account's provider says about it: when it ends ([expiresEpochMs], null when it doesn't end or the
 * date can't be read with confidence), whether it is a [trial], and its stream limit ([streams], null when not given).
 */
data class PlaylistAccount(
    val expiresEpochMs: Long? = null,
    val trial: Boolean = false,
    val streams: StreamAllowance? = null,
    /** The provider's word for an account that isn't active ("disabled", "banned"), lower case; null while it is. */
    val inactive: String? = null,
)
