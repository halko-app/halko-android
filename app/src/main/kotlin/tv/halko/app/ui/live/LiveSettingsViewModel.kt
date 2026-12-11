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
    /**
     * Every value the setting can take. On the phone a tap opens them as a list with the one in use ticked; the TV's
     * press still steps to the next value ([onClick]).
     */
    val choices: List<SettingChoice>? = null,
    /** Tapping opens a page of its own ([onClick]); the value only sums it up, so the phone never shows it as a switch. */
    val opens: Boolean = false,
    /** A change that can't be undone: on the phone a tap asks this first; the TV's press acts at once, on its own page. */
    val confirm: SettingConfirm? = null,
    val onClick: () -> Unit = {},
)

/** What the phone asks before a setting acts: the question, a line saying what is lost, and the word on its button. */
data class SettingConfirm(val question: String, val detail: String, val action: String)

/** One value a setting can take: its words, whether it's the one in use, and what picking it does. */
data class SettingChoice(val label: String, val chosen: Boolean, val pick: () -> Unit)

/** [options] as choices, in order, with [current] ticked; picking one passes it to [pick]. */
fun <T> settingChoices(options: List<T>, current: T, label: (T) -> String, pick: (T) -> Unit): List<SettingChoice> =
    options.map { o -> SettingChoice(label(o), o == current) { pick(o) } }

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
     * On the TV a press steps to the next value; on the phone a setting with more than two values opens a list. Related
     * settings are grouped. [onTv] words the remote's rows for the remote; the phone gets touch words, and leaves out
     * what only the TV's guide uses (how Live TV opens, the guide's layout and how far back it shows) until the phone has
     * a guide.
     */
    fun rows(s: LiveSettings, onTv: Boolean = true): List<SettingRow> = listOfNotNull(
        SettingRow("Opening Live TV", if (s.resumeLastChannel) "Last channel" else "Guide", choices = settingChoices(listOf(true, false), s.resumeLastChannel, { if (it) "Last channel" else "Guide" }) { v -> update { it.copy(resumeLastChannel = v) } }) {
            update { it.copy(resumeLastChannel = !it.resumeLastChannel) }
        }.takeIf { onTv },
        SettingRow("Channel info closes after", if (s.overlayTimeoutSec == 0) "Never" else "${s.overlayTimeoutSec} s", choices = settingChoices(OVERLAY_TIMEOUTS, s.overlayTimeoutSec, { if (it == 0) "Never" else "$it s" }) { v -> update { it.copy(overlayTimeoutSec = v) } }) {
            val choices = OVERLAY_TIMEOUTS
            update { it.copy(overlayTimeoutSec = choices[(choices.indexOf(it.overlayTimeoutSec) + 1) % choices.size]) }
        },
        settingsGroup(
            if (onTv) "Guide and channels" else "Channel list",
            listOfNotNull(
                SettingRow("Guide layout", if (s.guideGrid) "Grid" else "List", choices = settingChoices(listOf(true, false), s.guideGrid, { if (it) "Grid" else "List" }) { v -> update { it.copy(guideGrid = v) } }) { update { it.copy(guideGrid = !it.guideGrid) } }.takeIf { onTv },
                SettingRow("Channel numbers", if (s.showChannelNumbers) "On" else "Off") {
                    update { it.copy(showChannelNumbers = !it.showChannelNumbers) }
                },
                SettingRow("Recent and All channels in categories", if (s.showAllAndRecentGroups) "On" else "Off") {
                    update { it.copy(showAllAndRecentGroups = !it.showAllAndRecentGroups) }
                },
                SettingRow("Guide shows past", "${s.guidePastHours} h", choices = settingChoices(PAST_HOURS, s.guidePastHours, { "$it h" }) { v -> update { it.copy(guidePastHours = v) } }) {
                    update { it.copy(guidePastHours = next(PAST_HOURS, it.guidePastHours)) }
                }.takeIf { onTv },
            ),
            value = if (onTv) (if (s.guideGrid) "Grid" else "List") else "",
        ),
        settingsGroup(
            "Playback and streams",
            listOf(
                SettingRow("Buffer size", BUFFER_LABELS[s.bufferLevel.coerceIn(0, 4)], choices = settingChoices(BUFFER_LABELS.indices.toList(), s.bufferLevel.coerceIn(0, 4), { BUFFER_LABELS[it] }) { v -> update { it.copy(bufferLevel = v) } }) {
                    update { it.copy(bufferLevel = (it.bufferLevel + 1) % BUFFER_LABELS.size) }
                },
                SettingRow("Reconnect when a stream drops", if (s.autoReconnect) "On" else "Off") { update { it.copy(autoReconnect = !it.autoReconnect) } },
                SettingRow("Restart stalled streams", if (s.autoRestartStalled) "On" else "Off") {
                    update { it.copy(autoRestartStalled = !it.autoRestartStalled) }
                },
                SettingRow("Aspect ratio", ASPECT_LABELS[s.aspectMode.coerceIn(0, 2)], choices = settingChoices(listOf(0, 1, 2), s.aspectMode.coerceIn(0, 2), { ASPECT_LABELS[it] }) { v -> update { it.copy(aspectMode = v) } }) { update { it.copy(aspectMode = (it.aspectMode + 1) % 3) } },
            ),
            value = BUFFER_LABELS[s.bufferLevel.coerceIn(0, 4)] + " buffer",
        ),
        // Rarely changed, each with a safe default: kept out of the way, last on the page.
        settingsGroup(
            "Advanced",
            listOf(
                SettingRow(if (onTv) "Up / Channel+ goes to" else "Channel up goes to", if (s.invertChannelSwitching) "Previous channel" else "Next channel", choices = settingChoices(listOf(false, true), s.invertChannelSwitching, { if (it) "Previous channel" else "Next channel" }) { v -> update { it.copy(invertChannelSwitching = v) } }) {
                    update { it.copy(invertChannelSwitching = !it.invertChannelSwitching) }
                },
                SettingRow("EPG time shift", shiftLabel(s.epgShiftHours), choices = settingChoices(SHIFT_HOURS, s.epgShiftHours, ::shiftLabel) { v -> update { it.copy(epgShiftHours = v) } }) {
                    update { it.copy(epgShiftHours = if (it.epgShiftHours >= 12) -12 else it.epgShiftHours + 1) }
                },
                SettingRow("Decoder", DECODER_LABELS[if (s.preferSoftwareDecoder) 1 else 0], choices = settingChoices(listOf(false, true), s.preferSoftwareDecoder, { DECODER_LABELS[if (it) 1 else 0] }) { v -> update { it.copy(preferSoftwareDecoder = v) } }) {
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
    fun playlistUpdateRows(s: LiveSettings, onTv: Boolean): List<SettingRow> {
        // A phone leaves it when away from Wi-Fi.
        val onOpen = { on: Boolean -> if (!on) "Off" else if (onTv) "After a minute" else "After a minute, on Wi-Fi" }
        val heading = "Updating"
        return listOf(
            SettingRow("Update when Halko opens", onOpen(s.updateOnStart), section = heading, choices = settingChoices(listOf(true, false), s.updateOnStart, onOpen) { v -> update { it.copy(updateOnStart = v) } }) {
                update { it.copy(updateOnStart = !it.updateOnStart) }
            },
            SettingRow("Update playlists every", everyLabel(s.playlistUpdateHours), section = heading, choices = settingChoices(UPDATE_HOURS, s.playlistUpdateHours, ::everyLabel) { v -> update { it.copy(playlistUpdateHours = v) } }) {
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
                    "The player Halko says it is to your IPTV provider: VLC, since some providers only answer players they " +
                        "know. If a playlist is refused, enter the one your provider asks for. Leave empty for VLC.",
                ) { value ->
                    update { it.copy(userAgent = value.trim().ifEmpty { IptvUserAgents.DEFAULT }) }
                },
            ),
        )
    }

    private fun next(options: List<Int>, current: Int) = options[(options.indexOf(current) + 1).mod(options.size)]

    companion object {
        val BUFFER_LABELS = listOf("Default", "Small", "Medium", "Large", "Very large")
        /** Seconds before the OK overlay closes by itself; 0 = never. */
        val OVERLAY_TIMEOUTS = listOf(5, 10, 15, 30, 0)
        val SHIFT_HOURS = (-12..12).toList()
        val DECODER_LABELS = listOf("Hardware", "Prefer software")
        fun shiftLabel(hours: Int) = when {
            hours == 0 -> "None"
            hours > 0 -> "+$hours h"
            else -> "$hours h"
        }
        val ASPECT_LABELS = listOf("Fit", "Zoom", "Stretch")
        val PAST_HOURS = listOf(1, 2, 3, 6, 12, 24)
        val UPDATE_HOURS = listOf(1, 2, 3, 4, 6, 8, 12, 18, 24, 48, 72, 168)

        /** "6 hours", "3 days". */
        fun everyLabel(hours: Int) = when {
            hours == 1 -> "1 hour"
            hours > 24 && hours % 24 == 0 -> "${hours / 24} days"
            else -> "$hours hours"
        }
    }
}
