// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.iptv.ChannelPref
import tv.halko.app.data.iptv.IptvManager
import tv.halko.app.core.model.Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** One group in the channel manager: how many channels it has and how many the user hid. */
data class ManagedGroup(val playlist: SourceId, val id: String, val name: String, val channels: Int, val hidden: Int)

/**
 * Settings › Live TV & guide › Manage channels: groups → channels → one channel (rename, renumber, hide, reset).
 * Changes are stored as overrides, so they survive playlist refreshes.
 */
class ChannelManagerViewModel(private val manager: IptvManager) : ViewModel() {

    val groups: Flow<List<ManagedGroup>> = manager.revision.map {
        val counts = manager.allChannelsForManager().groupBy { (c, _) -> c.playlist to c.groupId }
        val multiple = manager.playlists.value.size > 1
        manager.groupEntries().map { entry ->
            val g = entry.group
            val channels = counts[g.playlist to g.id].orEmpty()
            val playlistName = if (multiple) manager.playlists.value.firstOrNull { it.id == g.playlist }?.let { tv.halko.app.ui.sources.shownName(it) } else null
            ManagedGroup(
                playlist = g.playlist,
                id = g.id,
                name = listOfNotNull(g.name, playlistName).joinToString(" · "),
                channels = channels.size,
                hidden = channels.count { (_, hidden) -> hidden },
            )
        }.filter { it.channels > 0 }
    }.flowOn(Dispatchers.IO)

    fun channels(playlist: SourceId, groupId: String): Flow<List<Pair<Channel, Boolean>>> = manager.revision.map {
        manager.channelsForManager(playlist, groupId)
    }.flowOn(Dispatchers.IO)

    fun channel(playlist: SourceId, id: String): Flow<ChannelPref?> = manager.revision.map {
        manager.channelPref(playlist, id)
    }.flowOn(Dispatchers.IO)

    fun groupRows(groups: List<ManagedGroup>, onOpen: (ManagedGroup) -> Unit): List<SettingRow> = groups.map { g ->
        SettingRow(g.name, groupSummary(g)) { onOpen(g) }
    }

    fun channelRows(channels: List<Pair<Channel, Boolean>>, onOpen: (Channel) -> Unit): List<SettingRow> = channels.map { (c, hidden) ->
        SettingRow(listOfNotNull(c.number?.toString(), c.name).joinToString("  "), if (hidden) "Hidden" else "Shown", opens = true) { onOpen(c) }
    }

    fun editorRows(playlist: SourceId, id: String, pref: ChannelPref): List<SettingRow> = listOf(
        SettingRow(
            "Name",
            pref.name,
            edit = TextEdit(pref.name, "Leave blank to use \"${pref.originalName}\"") { set { manager.setChannelName(playlist, id, it) } },
        ),
        SettingRow(
            "Channel number",
            pref.number?.toString() ?: "None",
            edit = TextEdit(pref.number?.toString().orEmpty(), "Leave blank to use the playlist's number") { text ->
                parseNumber(text)?.let { number -> set { manager.setChannelNumber(playlist, id, number.value) } }
            },
        ),
        SettingRow("Show in lists and the guide", if (pref.hidden) "Hidden" else "Shown") {
            set { manager.setChannelHidden(playlist, id, !pref.hidden) }
        },
        SettingRow(
            "Reset to the playlist's name and number",
            resetSummary(pref),
            // Only a channel with changes asks: a reset with nothing to undo does nothing.
            confirm = tv.halko.app.ui.live.SettingConfirm(
                "Reset ${pref.name}?",
                "Its name, number and whether it shows go back to the playlist's. Your changes to it are lost.",
                "Reset",
            ).takeIf { resetSummary(pref) != NO_CHANGES },
        ) { set { manager.resetChannel(playlist, id) } },
    )

    private fun set(block: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) { block() }
    }

    companion object {
        fun groupSummary(g: ManagedGroup): String =
            "${g.channels} channel${if (g.channels == 1) "" else "s"}" + if (g.hidden > 0) " · ${g.hidden} hidden" else ""

        const val NO_CHANGES = "No changes"

        fun resetSummary(p: ChannelPref): String {
            val changes = listOfNotNull(
                "renamed".takeIf { p.name != p.originalName },
                "renumbered".takeIf { p.number != p.originalNumber },
                "hidden".takeIf { p.hidden },
            )
            return if (changes.isEmpty()) NO_CHANGES else changes.joinToString(", ").replaceFirstChar { it.uppercase() }
        }

        /** Wraps the parsed number so "blank = use the playlist's" (null) differs from "invalid" (no result). */
        @JvmInline
        value class Number(val value: Int?)

        /** Blank clears the override; 1–99999 sets it; anything else is ignored. */
        fun parseNumber(text: String): Number? {
            val t = text.trim()
            if (t.isEmpty()) return Number(null)
            return t.toIntOrNull()?.takeIf { it in 1..99_999 }?.let { Number(it) }
        }
    }
}
