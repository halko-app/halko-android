// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.iptv

import java.io.BufferedReader
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.ChannelGroup
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.IptvCatalog

/**
 * Extended M3U playlists (#EXTM3U / #EXTINF with tvg-* attributes), including the
 * catch-up attributes used by most providers: catchup, catchup-days, catchup-source.
 */
object M3uParser {

    private val ATTRIBUTE = Regex("""([\w-]+)="([^"]*)"""")

    fun parse(reader: BufferedReader, playlist: SourceId): IptvCatalog {
        val channels = ArrayList<Channel>()
        val groups = LinkedHashMap<String, ChannelGroup>()
        val epgUrls = LinkedHashSet<String>()
        var header: Map<String, String> = emptyMap()

        var pending: Pending? = null
        for (raw in reader.lineSequence()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXTM3U") -> {
                    header = attributes(line)
                    (header["url-tvg"] ?: header["x-tvg-url"])
                        ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.let(epgUrls::addAll)
                }
                line.startsWith("#EXTINF") -> pending = Pending(attributes(line), displayName(line))
                line.startsWith("#EXTGRP:") -> pending = pending?.copy(group = line.removePrefix("#EXTGRP:").trim())
                line.startsWith("#") -> Unit // #EXTVLCOPT and other directives
                else -> {
                    val entry = pending ?: Pending(emptyMap(), line)
                    pending = null
                    val attrs = entry.attributes
                    val groupName = attrs["group-title"]?.takeIf { it.isNotBlank() } ?: entry.group ?: UNGROUPED
                    val group = groups.getOrPut(groupName) { ChannelGroup(playlist, groupName, groupName) }
                    channels += Channel(
                        playlist = playlist,
                        // The stream URL is the only identity that survives playlist reordering.
                        id = line,
                        number = (attrs["tvg-chno"] ?: attrs["channel-number"])?.toIntOrNull(),
                        name = attrs["tvg-name"]?.takeIf { entry.name.isBlank() } ?: entry.name,
                        logo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() },
                        groupId = group.id,
                        epgId = attrs["tvg-id"]?.takeIf { it.isNotBlank() },
                        catchupDays = (attrs["catchup-days"] ?: attrs["tvg-rec"] ?: header["catchup-days"])?.toIntOrNull() ?: 0,
                        url = line,
                        catchupMode = (attrs["catchup"] ?: attrs["catchup-type"] ?: header["catchup"])?.lowercase(),
                        catchupSource = attrs["catchup-source"] ?: header["catchup-source"],
                    )
                }
            }
        }
        return IptvCatalog(groups.values.toList(), channels, epgUrls.toList())
    }

    private data class Pending(val attributes: Map<String, String>, val name: String, val group: String? = null)

    private fun attributes(line: String): Map<String, String> =
        ATTRIBUTE.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }

    /** "#EXTINF:-1 attrs,Title": the title starts after the first comma outside quoted attributes. */
    private fun displayName(line: String): String {
        var inQuotes = false
        line.forEachIndexed { i, c ->
            if (c == '"') inQuotes = !inQuotes
            if (c == ',' && !inQuotes) return line.substring(i + 1).trim()
        }
        return ""
    }

    const val UNGROUPED = "Uncategorised"
}
