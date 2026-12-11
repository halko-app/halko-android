// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.settings

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.ServerReach
import tv.halko.app.data.iptv.PlaylistStatus
import tv.halko.app.data.setup.CheckWords
import tv.halko.app.data.setup.DeviceFacts
import tv.halko.app.data.setup.ServerCheck
import tv.halko.app.data.setup.SetupCheck
import tv.halko.app.player.AudioOutput
import tv.halko.app.player.AudioPassthrough
import tv.halko.app.player.DeviceCapabilities
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.SourceConfig
import tv.halko.app.ui.common.NoticeWords
import tv.halko.app.ui.common.ServerKindLogo
import tv.halko.app.ui.live.SettingRow
import tv.halko.app.ui.sources.shownName

/** Settings › Set up Halko › Check my set-up. Every server is asked when the page opens. */
class SetupCheckViewModel(
    private val servers: StateFlow<List<SourceConfig>>,
    /** Waits a little for a server that is still starting. */
    private val source: suspend (SourceId) -> MediaSource?,
    private val reach: ServerReach,
    playlists: StateFlow<List<SourceConfig>>,
    playlistStatus: StateFlow<Map<SourceId, PlaylistStatus>>,
    private val refreshPlaylist: (SourceId) -> Unit,
    private val device: suspend () -> DeviceFacts,
    private val now: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private val checks = MutableStateFlow<Map<SourceId, ServerCheck>>(emptyMap())
    private val facts = MutableStateFlow<DeviceFacts?>(null)
    private val running = mutableMapOf<SourceId, Job>()

    val rows: StateFlow<List<SettingRow>> = combine(servers, checks, playlists, playlistStatus, facts, ::rows)
        .stateIn(viewModelScope, SharingStarted.Eagerly, rows(servers.value, emptyMap(), playlists.value, playlistStatus.value, null))

    init {
        viewModelScope.launch {
            // A server added while the page is open is asked too.
            servers.collect { list -> list.filter { it.id !in checks.value }.forEach { check(it.id) } }
        }
        viewModelScope.launch { facts.value = device() }
    }

    fun checkAll() {
        servers.value.forEach { check(it.id) }
        viewModelScope.launch { facts.value = device() }
    }

    fun check(id: SourceId) {
        running[id]?.cancel()
        checks.update { it + (id to ServerCheck.Checking) }
        running[id] = viewModelScope.launch {
            val answer = source(id)?.let { SetupCheck.ask(it, reach) } ?: ServerCheck.Refused("Halko couldn't start this server. Close Halko and open it again.")
            checks.update { it + (id to answer) }
        }
    }

    private fun rows(
        servers: List<SourceConfig>,
        checks: Map<SourceId, ServerCheck>,
        playlists: List<SourceConfig>,
        status: Map<SourceId, PlaylistStatus>,
        facts: DeviceFacts?,
    ): List<SettingRow> = buildList {
        val answers = servers.map { checks[it.id] ?: ServerCheck.Checking }
        val lists = playlists.map { SetupCheck.words(status[it.id]) { at -> NoticeWords.whenText(at, now()) } }
        add(SettingRow("Check again", SetupCheck.summary(answers, lists), key = "again", onClick = ::checkAll))
        servers.forEachIndexed { n, config ->
            val words = SetupCheck.words(answers[n])
            add(row(config, words, "Media servers") { check(config.id) })
        }
        playlists.forEachIndexed { n, config ->
            add(row(config, lists[n], "Playlists") { refreshPlaylist(config.id) })
        }
        if (facts != null) {
            fun about(title: String, words: CheckWords) = SettingRow(title, words.value, section = "This device", detail = words.detail, key = "device:$title")
            add(about("Screen", SetupCheck.screen(facts)))
            add(about("HDR", SetupCheck.hdr(facts)))
            add(about("Video formats", SetupCheck.video(facts)))
            add(about("Dolby and DTS passthrough", SetupCheck.passthrough(facts)))
        }
    }

    private fun row(config: SourceConfig, words: CheckWords, section: String, onClick: () -> Unit) = SettingRow(
        shownName(config),
        words.value,
        section = section,
        sample = { ServerKindLogo(config.factoryKind) },
        detail = words.detail,
        key = config.id.value,
        onClick = onClick,
    )

    companion object {
        /** What this device says it can play, as a player would ask it. */
        @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
        suspend fun readDevice(context: Context, passthrough: AudioPassthrough): DeviceFacts = withContext(Dispatchers.Default) {
            val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            val largest = display?.supportedModes.orEmpty().maxWithOrNull(compareBy({ it.physicalWidth.toLong() * it.physicalHeight }, { it.refreshRate }))
            val request = AudioOutput.forOutput(DeviceCapabilities.playbackRequest(context), context, passthrough)
            DeviceFacts(
                screen = largest?.let { DeviceFacts.Screen(maxOf(it.physicalWidth, it.physicalHeight), minOf(it.physicalWidth, it.physicalHeight), Math.round(it.refreshRate)) },
                hdr = request.hdr,
                video = request.videoCodecs,
                eightBitOnly = request.eightBitOnly,
                passthrough = request.audioPassthrough,
                passthroughMode = passthrough,
            )
        }
    }
}
