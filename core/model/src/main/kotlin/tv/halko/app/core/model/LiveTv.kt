// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.core.model

import kotlinx.serialization.Serializable

@Serializable
data class ChannelGroup(
    val playlist: SourceId,
    val id: String,
    val name: String,
)

@Serializable
data class Channel(
    val playlist: SourceId,
    val id: String,
    val number: Int?,
    val name: String,
    val logo: String? = null,
    val groupId: String? = null,
    /** Matches XMLTV `channel@id` / XC `epg_channel_id`. */
    val epgId: String? = null,
    /** Days of catch-up archive the provider offers for this channel; 0 = none. */
    val catchupDays: Int = 0,
    /** Direct stream URL when the playlist provides one (M3U). */
    val url: String? = null,
    /** M3U catch-up mode (default, append, shift, flussonic, xc) and its URL template. */
    val catchupMode: String? = null,
    val catchupSource: String? = null,
)

@Serializable
data class Programme(
    val channelEpgId: String,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val title: String,
    val description: String? = null,
    val category: String? = null,
    val episodeLabel: String? = null,
    val icon: String? = null,
) {
    fun isLiveAt(nowEpochMs: Long): Boolean = nowEpochMs in startEpochMs until endEpochMs
}
