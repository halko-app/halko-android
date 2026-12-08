// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import tv.halko.app.provider.iptv.IptvUserAgents
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.halko.app.data.iptv.IptvManager
import tv.halko.app.data.settings.LiveSettings
import tv.halko.app.data.settings.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One row in Settings › Live TV & guide: a label, the current value, and what pressing it does. */
data class SettingRow(
    val title: String,
    val value: String,
    /** When set, clicking opens a text field instead of calling [onClick]. */
    val edit: TextEdit? = null,
    /** When set, clicking opens these rows as a sub-page (Back returns to this row). */
    val children: List<SettingRow>? = null,
    /** A small heading drawn above this row when it starts a new section of the page. */
    val section: String? = null,
    /** A picture of what the setting shows (a poster badge), drawn before the title. */
    val sample: (@androidx.compose.runtime.Composable () -> Unit)? = null,
    /** Tells the row apart from its neighbours; needed when a group's title can change while it's open. */
    val key: String = title,
    /** Pressing it also leaves the sub-page it's on (a choice that finishes the job). */
    val back: Boolean = false,
    /** A second line under the title, saying more about the value. */
    val detail: String? = null,
    /** For a group: a note under its rows when it's open, explaining them. */
    val note: String? = null,
    /**
     * A picture of what choosing this row gives (a theme's Home). On the TV the focused row's picture shows beside the
     * list; on the phone a group whose rows all have one is drawn as a grid of cards.
     */
    val preview: (@androidx.compose.runtime.Composable () -> Unit)? = null,
    /** The same picture drawn for the phone's card grid; falls back to [preview]. */
    val cardPreview: (@androidx.compose.runtime.Composable () -> Unit)? = null,
    /** For a card: this is the choice in use. */
    val chosen: Boolean = false,
    val onClick: () -> Unit = {},
)

/**
 * The groups opened on a settings page, outermost first: as much of [path] (row keys) as still exists in [rows], so a
 * page whose group has gone falls back to its parent.
 */
fun openedGroups(rows: List<SettingRow>, path: List<String>): List<SettingRow> {
    val found = ArrayList<SettingRow>()
    var level = rows
    for (key in path) {
        val group = level.firstOrNull { it.key == key && it.children != null } ?: break
        found += group
        level = group.children.orEmpty()
    }
    return found
}

/**
 * Related settings tucked into one row that opens them as a sub-page. Give a [key] when two groups on a page can share
 * a title (two playlists left unnamed), so each opens its own page.
 */
fun settingsGroup(
    title: String,
    children: List<SettingRow>,
    value: String = "",
    sample: (@androidx.compose.runtime.Composable () -> Unit)? = null,
    note: String? = null,
    key: String = title,
): SettingRow = SettingRow(title, value, children = children, sample = sample, key = key, note = note)

/** The integration's logo as a settings row's [SettingRow.sample]; null when the kind has none. */
fun logoFor(kind: String): (@androidx.compose.runtime.Composable () -> Unit)? =
    tv.halko.app.ui.common.Integration.forKind(kind)?.let { i -> { tv.halko.app.ui.common.IntegrationLogo(i) } }

fun logoOf(integration: tv.halko.app.ui.common.Integration): @androidx.compose.runtime.Composable () -> Unit =
    { tv.halko.app.ui.common.IntegrationLogo(integration) }

/** A free-text setting: the current value and what to do with the new one. */
data class TextEdit(
    val current: String,
    val hint: String,
    /** Hide what's typed (API keys and passwords). */
    val secret: Boolean = false,
    val onSave: (String) -> Unit,
)

class LiveSettingsViewModel(
    private val repository: SettingsRepository,
    private val manager: IptvManager,
) : ViewModel() {

    val settings: StateFlow<LiveSettings> =
        repository.live.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LiveSettings())

    private fun update(change: (LiveSettings) -> LiveSettings) {
        viewModelScope.launch { repository.updateLive(change) }
    }

    /**
     * Values cycle on each press, which works the same with a remote and a touchscreen. Related settings are grouped.
     * [onTv] words the remote's rows for the remote; the phone gets touch words.
     */
    fun rows(s: LiveSettings, onTv: Boolean = true): List<SettingRow> = listOf(
        SettingRow("Opening Live TV", if (s.resumeLastChannel) "Last channel" else "Guide") {
            update { it.copy(resumeLastChannel = !it.resumeLastChannel) }
        },
        SettingRow("Channel info closes after", if (s.overlayTimeoutSec == 0) "Never" else "${s.overlayTimeoutSec} s") {
            val choices = OVERLAY_TIMEOUTS
            update { it.copy(overlayTimeoutSec = choices[(choices.indexOf(it.overlayTimeoutSec) + 1) % choices.size]) }
        },
        settingsGroup(
            "Guide and channels",
            listOf(
                SettingRow("Guide layout", if (s.guideGrid) "Grid" else "List") { update { it.copy(guideGrid = !it.guideGrid) } },
                SettingRow("Channel numbers", if (s.showChannelNumbers) "On" else "Off") {
                    update { it.copy(showChannelNumbers = !it.showChannelNumbers) }
                },
                SettingRow("Recent and All channels in categories", if (s.showAllAndRecentGroups) "On" else "Off") {
                    update { it.copy(showAllAndRecentGroups = !it.showAllAndRecentGroups) }
                },
                SettingRow("Guide shows past", "${s.guidePastHours} h") {
                    update { it.copy(guidePastHours = next(PAST_HOURS, it.guidePastHours)) }
                },
            ),
            value = if (s.guideGrid) "Grid" else "List",
        ),
        settingsGroup(
            "Playback and streams",
            listOf(
                SettingRow("Buffer size", BUFFER_LABELS[s.bufferLevel.coerceIn(0, 4)]) {
                    update { it.copy(bufferLevel = (it.bufferLevel + 1) % BUFFER_LABELS.size) }
                },
                SettingRow("Reconnect when a stream drops", if (s.autoReconnect) "On" else "Off") { update { it.copy(autoReconnect = !it.autoReconnect) } },
                SettingRow("Restart stalled streams", if (s.autoRestartStalled) "On" else "Off") {
                    update { it.copy(autoRestartStalled = !it.autoRestartStalled) }
                },
                SettingRow("Aspect ratio", ASPECT_LABELS[s.aspectMode.coerceIn(0, 2)]) { update { it.copy(aspectMode = (it.aspectMode + 1) % 3) } },
            ),
            value = BUFFER_LABELS[s.bufferLevel.coerceIn(0, 4)] + " buffer",
        ),
        // Rarely changed, each with a safe default: kept out of the way, last on the page.
        settingsGroup(
            "Advanced",
            listOf(
                SettingRow(if (onTv) "Up / Channel+ goes to" else "Channel up goes to", if (s.invertChannelSwitching) "Previous channel" else "Next channel") {
                    update { it.copy(invertChannelSwitching = !it.invertChannelSwitching) }
                },
                SettingRow("EPG time shift", shiftLabel(s.epgShiftHours)) {
                    update { it.copy(epgShiftHours = if (it.epgShiftHours >= 12) -12 else it.epgShiftHours + 1) }
                },
                SettingRow("Decoder", if (s.preferSoftwareDecoder) "Prefer software" else "Hardware") {
                    update { it.copy(preferSoftwareDecoder = !it.preferSoftwareDecoder) }
                },
            ),
            value = "",
        ),
    )

    /**
     * How playlists update, under "Updating" on the Playlists page (with each playlist's own Update now), not on the
     * Live TV & guide page.
     */
    fun playlistUpdateRows(s: LiveSettings): List<SettingRow> {
        val heading = "Updating"
        return listOf(
            SettingRow("Update playlists every", "${s.playlistUpdateHours} h", section = heading) {
                update { it.copy(playlistUpdateHours = next(UPDATE_HOURS, it.playlistUpdateHours)) }
            },
            SettingRow("Update while Halko is closed", if (s.backgroundUpdates) "On" else "Off", section = heading) {
                update { it.copy(backgroundUpdates = !it.backgroundUpdates) }
            },
            SettingRow("Update all playlists now", "", section = heading) { manager.refreshAll() },
            SettingRow(
                "User-Agent",
                IptvUserAgents.labelFor(s.userAgent) ?: s.userAgent.let { if (it.length > 28) it.take(27) + "…" else it },
                section = heading,
                edit = TextEdit(
                    s.userAgent,
                    "How Halko identifies itself to your IPTV provider. If a playlist is refused, enter the one your " +
                        "provider asks for. Leave empty to use Halko's own.",
                ) { value ->
                    update { it.copy(userAgent = value.trim().ifEmpty { IptvUserAgents.DEFAULT }) }
                },
            ),
        )
    }

    private fun shiftLabel(hours: Int) = when {
        hours == 0 -> "None"
        hours > 0 -> "+$hours h"
        else -> "$hours h"
    }

    private fun next(options: List<Int>, current: Int) = options[(options.indexOf(current) + 1).mod(options.size)]

    companion object {
        val BUFFER_LABELS = listOf("Default", "Small", "Medium", "Large", "Very large")
        /** Seconds before the OK overlay closes by itself; 0 = never. */
        val OVERLAY_TIMEOUTS = listOf(5, 10, 15, 30, 0)
        val ASPECT_LABELS = listOf("Fit", "Zoom", "Stretch")
        val PAST_HOURS = listOf(1, 2, 3, 6, 12, 24)
        val UPDATE_HOURS = listOf(6, 12, 24, 48)
    }
}
