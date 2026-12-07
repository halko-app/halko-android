// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.sources

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.SourceManager
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.plex.PlexSourceFactory
import tv.halko.app.provider.silo.SiloSourceFactory
import java.io.IOException

class SourcesViewModel(private val manager: SourceManager) : ViewModel() {
    val sources: StateFlow<List<SourceConfig>> = manager.configs

    fun remove(id: SourceId) {
        viewModelScope.launch { manager.remove(id) }
    }

    fun rename(id: SourceId, name: String) {
        viewModelScope.launch { manager.rename(id, name) }
    }

    /** Moves a server up (negative [delta]) or down the priority list. */
    fun move(entry: tv.halko.app.ui.common.ReorderEntry, delta: Int) {
        val ids = manager.configs.value.map { it.id }.toMutableList()
        val from = ids.indexOfFirst { it.value == entry.key }
        if (from < 0) return
        val to = (from + delta).coerceIn(0, ids.lastIndex)
        if (to == from) return
        ids.add(to, ids.removeAt(from))
        viewModelScope.launch { manager.reorder(ids) }
    }
}

/** The servers in priority order, labelled Priority 1, 2 and so on, for Settings › Media servers › Server priority. */
fun serverPriorityEntries(configs: List<SourceConfig>): List<tv.halko.app.ui.common.ReorderEntry> =
    configs.mapIndexed { i, c ->
        tv.halko.app.ui.common.ReorderEntry(
            key = c.id.value,
            name = shownName(c),
            detail = "Priority ${i + 1}",
            hidden = false,
            logo = tv.halko.app.ui.common.Integration.forKind(c.factoryKind),
        )
    }

sealed interface LinkState {
    data object Starting : LinkState
    data class ShowCode(val code: String, val url: String) : LinkState
    /** Signed in; waiting for the viewer to pick servers. */
    data class Choose(val offers: List<ServerOffer>, val picked: Set<String> = emptySet()) : LinkState
    data class Linked(val serverNames: List<String>, val note: String? = null) : LinkState
    data class Failed(val message: String) : LinkState
}

/** Drives a code-based sign-in: show the code, poll until approved, then save the sources. */
class DeviceLinkViewModel(
    private val manager: SourceManager,
    private val kind: String,
    private val input: Map<String, String>,
) : ViewModel() {

    private val _state = MutableStateFlow<LinkState>(LinkState.Starting)
    val state: StateFlow<LinkState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        start()
    }

    fun start() {
        job?.cancel()
        job = viewModelScope.launch {
            val auth = try {
                manager.deviceAuth(kind, input)
            } catch (e: ProviderException) {
                _state.value = LinkState.Failed(e.message ?: "Sign-in isn't available for this source.")
                return@launch
            }
            if (auth == null) {
                _state.value = LinkState.Failed("Sign-in isn't available for this source.")
                return@launch
            }
            try {
                _state.value = LinkState.Starting
                var code = auth.start()
                _state.value = LinkState.ShowCode(code.userCode, code.verificationUrl)
                val drops = PollDrops()
                while (true) {
                    if (System.currentTimeMillis() >= code.expiresAtEpochMs) {
                        code = auth.start()
                        _state.value = LinkState.ShowCode(code.userCode, code.verificationUrl)
                    }
                    delay(code.pollIntervalMs)
                    val configs = drops.poll { auth.poll(code) } ?: continue
                    if (configs.isEmpty()) {
                        _state.value = LinkState.Failed(noSourcesMessage())
                    } else {
                        val offers = ServerOffers.of(configs, manager.configs.value.map { it.id }.toSet(), auth::about)
                        if (auth.offersChoice && ServerOffers.needsChoice(offers)) {
                            _state.value = LinkState.Choose(offers)
                        } else {
                            add(configs)
                        }
                    }
                    return@launch
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProviderException) {
                _state.value = LinkState.Failed(e.message ?: "Couldn't complete sign-in.")
            } catch (e: Exception) {
                _state.value = LinkState.Failed("Couldn't complete sign-in. Check your connection and try again.")
            }
        }
    }

    /** Ticks or unticks a server that was found. */
    fun toggle(id: String) = _state.update { s ->
        if (s is LinkState.Choose) s.copy(picked = if (id in s.picked) s.picked - id else s.picked + id) else s
    }

    /** Adds the ticked servers. A second tap while they are being added does nothing. */
    fun confirm() {
        val choice = _state.value as? LinkState.Choose ?: return
        val configs = ServerOffers.chosen(choice.offers, choice.picked)
        if (configs.isEmpty() || job?.isActive == true) return
        job = viewModelScope.launch {
            try {
                add(configs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = LinkState.Failed("Couldn't save the servers. Try again.")
            }
        }
    }

    private suspend fun add(configs: List<SourceConfig>) {
        manager.add(configs)
        _state.value = LinkState.Linked(configs.map { it.displayName }, tv.halko.app.provider.ServerAddress.noteFor(input["url"], configs))
    }

    private fun noSourcesMessage() = when (kind) {
        PlexSourceFactory.KIND -> "Signed in, but no Plex Media Servers are available on this account."
        else -> "Signed in, but nothing was found to add."
    }
}

/**
 * Polls for a sign-in that the viewer is approving, often in a browser on another device. A dropped connection reads as
 * "not yet" until [limit] come in a row; a refusal ([ProviderException]) still ends the sign-in at once.
 */
internal class PollDrops(private val limit: Int = 3) {
    private var inARow = 0

    suspend fun <T> poll(block: suspend () -> T?): T? = try {
        block().also { inARow = 0 }
    } catch (e: ProviderException) {
        throw e
    } catch (e: IOException) {
        if (++inARow >= limit) throw e
        null
    }
}

/** The name the user gave the server, else its saved name: its own, or its software's (data/ServerNames.kt). */
fun serverName(config: tv.halko.app.provider.SourceConfig): String = shownName(config)

/** The name the user gave the server in Halko, if any. */
fun customName(config: tv.halko.app.provider.SourceConfig): String? =
    config.values[tv.halko.app.provider.SourceKeys.CUSTOM_NAME]?.takeIf { it.isNotBlank() }

/** How a server is named in lists (Media servers, sync, switching user): the user's name for it, else the saved one. */
fun shownName(config: tv.halko.app.provider.SourceConfig): String = customName(config) ?: config.displayName

/** The kinds of server that can be added, as (kind, name), in the order "Add a server" lists them. */
fun serverTypeChoices(pluginKinds: List<Pair<String, String>>): List<Pair<String, String>> =
    listOf(PlexSourceFactory.KIND to "Plex account", SiloSourceFactory.KIND to "Silo server") + pluginKinds

fun kindLabel(kind: String): String = when (kind) {
    PlexSourceFactory.KIND -> "Plex"
    SiloSourceFactory.KIND -> "Silo"
    tv.halko.app.provider.jellyfin.JellyfinSourceFactory.JELLYFIN -> "Jellyfin"
    tv.halko.app.provider.jellyfin.JellyfinSourceFactory.EMBY -> "Emby"
    else -> kind
}
