// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.sources

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.SourceManager
import tv.halko.app.provider.CodeExpiredException
import tv.halko.app.provider.DeviceCode
import tv.halko.app.provider.DeviceCodeAuth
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

    /** What happened to each server's second address just now ("Checking…", or why it wasn't saved). */
    private val _secondNotes = MutableStateFlow<Map<SourceId, String>>(emptyMap())
    val secondNotes: StateFlow<Map<SourceId, String>> = _secondNotes.asStateFlow()

    fun takesSecondAddress(config: SourceConfig): Boolean = manager.takesSecondAddress(config)

    fun setSecondAddress(id: SourceId, address: String) {
        _secondNotes.update { it + (id to "Checking…") }
        viewModelScope.launch {
            val problem = try {
                // Leaving the page doesn't lose it.
                withContext(NonCancellable) { manager.setSecondAddress(id, address) }
                null
            } catch (e: ProviderException) {
                e.message
            } catch (e: IOException) {
                "Couldn't check that address. Try again."
            }
            _secondNotes.update { if (problem == null) it - id else it + (id to problem) }
        }
    }

    /** Moves a server up (negative [delta]) or down the priority list. */
    fun move(entry: tv.halko.app.ui.common.ReorderEntry, delta: Int) {
        // Worked out under the manager's lock, so a second press before the first is saved moves on from it.
        viewModelScope.launch { manager.move(SourceId(entry.key), delta) }
    }

    /** Puts the servers in the order of [keys]. */
    fun order(keys: List<String>): Job = viewModelScope.launch { manager.reorder(keys.map(::SourceId)) }
}

/** What a server's second address is for. */
const val SECOND_ADDRESS_HELP = "Used when this server's own address doesn't answer, such as when you're away from home."

/** A server's second address in full, to change; null when it has none. */
fun savedSecondAddress(config: SourceConfig): String? =
    config.values[tv.halko.app.provider.SourceKeys.SECOND_URL]?.trimEnd('/')?.removeSuffix("/emby")?.let { full ->
        // A bare http address means the server's usual port, so the web's own is said.
        val afterScheme = full.removePrefix("http://")
        if (afterScheme == full || Regex(":\\d+(/|$)").containsMatchIn(afterScheme)) full
        else "http://" + afterScheme.substringBefore('/') + ":80" + afterScheme.substringAfter('/', "").let { if (it.isEmpty()) "" else "/$it" }
    }

/** A server's second address as Settings shows it, without what is usual; null when it has none. */
fun secondAddress(config: SourceConfig): String? =
    config.values[tv.halko.app.provider.SourceKeys.SECOND_URL]?.removePrefix("http://")?.trimEnd('/')?.removeSuffix("/emby")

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
    /** [instructions], when set, say where to enter the code in place of "go to [url]". */
    data class ShowCode(val code: String, val url: String, val instructions: String? = null) : LinkState
    /** The code ran out before it was approved; a new one is offered rather than made without asking. */
    data object Expired : LinkState
    /** Signed in; waiting for the viewer to pick servers. */
    data class Choose(val offers: List<ServerOffer>, val picked: Set<String> = emptySet()) : LinkState
    /** [again] when every server was already in Halko: its sign-in was renewed, nothing was added. */
    data class Linked(val serverNames: List<String>, val note: String? = null, val again: Boolean = false) : LinkState
    data class Failed(val message: String) : LinkState
}

/**
 * Drives a code-based sign-in: show the code, poll until approved, then save the sources. With [codeSignIn] it is the
 * server's own code sign-in, offered beside a form's username and password ([tv.halko.app.provider.CodeSignIn]).
 */
class DeviceLinkViewModel(
    private val manager: SourceManager,
    private val kind: String,
    private val input: Map<String, String>,
    private val codeSignIn: Boolean = false,
) : ViewModel() {

    private val _state = MutableStateFlow<LinkState>(LinkState.Starting)
    val state: StateFlow<LinkState> = _state.asStateFlow()
    private var job: Job? = null
    private val foreground = MutableStateFlow(true)

    init {
        start()
    }

    /** The screen tells this when the app goes to the background and back: polling waits meanwhile. */
    fun setForeground(on: Boolean) {
        foreground.value = on
    }

    fun start() {
        job?.cancel()
        job = viewModelScope.launch {
            val auth = try {
                if (codeSignIn) manager.codeSignIn(kind)?.auth(input) else manager.deviceAuth(kind, input)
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
                // Polling stops when the screen closes: the loop runs in this view model's scope.
                val outcome = CodeLinkLoop(auth, foreground).run { code ->
                    _state.value = LinkState.ShowCode(code.userCode, code.verificationUrl, code.instructions)
                }
                val configs = when (outcome) {
                    CodeLinkLoop.Outcome.Expired -> {
                        _state.value = LinkState.Expired
                        return@launch
                    }
                    is CodeLinkLoop.Outcome.Approved -> outcome.configs
                }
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
        val before = manager.configs.value
        manager.add(configs)
        val again = signedInAgain(configs, before)
        _state.value = LinkState.Linked(
            if (again) configs.map { c -> before.first { it.id == c.id }.let(::shownName) } else configs.map { it.displayName },
            tv.halko.app.provider.ServerAddress.noteFor(input["url"], configs),
            again,
        )
    }

    private fun noSourcesMessage() = when (kind) {
        PlexSourceFactory.KIND -> "Signed in, but no Plex Media Servers are available on this account."
        else -> "Signed in, but nothing was found to add."
    }
}

/**
 * Shows a code and polls until it is approved. An expired code is replaced when the sign-in renews codes by itself
 * ([DeviceCodeAuth.renewsExpiredCode]); otherwise polling stops and the outcome is [Outcome.Expired]. Nothing is
 * polled while [foreground] is false (the app is in the background); on return the code's expiry is checked first.
 */
internal class CodeLinkLoop(
    private val auth: DeviceCodeAuth,
    private val foreground: StateFlow<Boolean> = MutableStateFlow(true),
    private val now: () -> Long = System::currentTimeMillis,
) {
    sealed interface Outcome {
        data class Approved(val configs: List<SourceConfig>) : Outcome
        data object Expired : Outcome
    }

    /** Runs until approved or expired; [show] is given each code to put on screen. Refusals throw [ProviderException]. */
    suspend fun run(show: (DeviceCode) -> Unit): Outcome {
        var code = auth.start()
        show(code)
        val drops = PollDrops()
        while (true) {
            delay(code.pollIntervalMs)
            foreground.first { it }
            val expired = now() >= code.expiresAtEpochMs || try {
                drops.poll { auth.poll(code) }?.let { return Outcome.Approved(it) }
                false
            } catch (e: CodeExpiredException) {
                true
            }
            if (expired) {
                if (!auth.renewsExpiredCode) return Outcome.Expired
                code = auth.start()
                show(code)
            }
        }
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

/** True when every one of [added] was already among [before]: a renewed sign-in, not a new server. */
fun signedInAgain(added: List<SourceConfig>, before: List<SourceConfig>): Boolean =
    added.isNotEmpty() && added.all { c -> before.any { it.id == c.id } }

/** What a finished sign-in says: "Added Den" or, for a server Halko had, "Signed in again to Den". */
fun linkedTitle(state: LinkState.Linked): String =
    (if (state.again) "Signed in again to " else "Added ") + state.serverNames.joinToString()

/** The words for adding a server Halko already has, the same on the TV and the phone. */
object ServerAgain {
    fun title(name: String) = "Halko already has this server: $name"
    const val BODY = "Sign in again to update it? Its libraries and settings stay as they are."
    const val ACTION = "Sign in again"
}
