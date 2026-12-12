// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.ConfigField
import tv.halko.app.provider.DeviceCodeAuth
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.ProviderFactory
import tv.halko.app.provider.SourceConfig

/**
 * Owns the saved source configurations: loads them at start-up, turns each into a
 * live [MediaSource] through its factory, and keeps the [SourceRegistry] in step.
 */
class SourceManager(
    context: Context,
    private var store: SourceStore,
    private val registry: SourceRegistry,
    factories: List<ProviderFactory<MediaSource>>,
    private val scope: CoroutineScope,
    catalogLookup: (suspend (SourceId, tv.halko.app.core.model.MediaType, tv.halko.app.core.model.ExternalIds) -> tv.halko.app.core.model.MediaRef?)? = null,
    addressInUse: (String) -> String = { it },
    /** The same factories asking each address itself, never a server's second one in its place. */
    plainFactories: List<ProviderFactory<MediaSource>> = factories,
) {
    private val plain = plainFactories.associateBy { it.kind }

    private val factories = java.util.concurrent.ConcurrentHashMap(factories.associateBy { it.kind })

    private val _factoryList = MutableStateFlow(factories)
    /** Every built-in factory, for "Add source" screens. */
    val factoryList: StateFlow<List<ProviderFactory<MediaSource>>> = _factoryList.asStateFlow()

    /** Form-configured sources (no device sign-in): validates with the provider and saves. */
    suspend fun configure(kind: String, input: Map<String, String>): List<SourceConfig> =
        configureIf(kind, input) { true }!!

    /**
     * Signs in like [configure], then adds the servers only if [accept] still holds, checked under the same lock as a
     * profile switch so no switch can come between; null when it didn't (nothing added).
     */
    suspend fun configureIf(kind: String, input: Map<String, String>, accept: () -> Boolean): List<SourceConfig>? {
        val factory = factories[kind] ?: error("Unknown source type $kind")
        val configs = factory.configure(input, host)
        return configs.takeIf { addIf(it, accept) }
    }
    private val host = AndroidHostContext(context, ::updateValues, catalogLookup, addressInUse)
    /** For servers of a profile not in use: values they refresh are dropped, never saved over the profile in use. */
    private val detachedHost = AndroidHostContext(context, { _, _ -> })
    private val lock = Mutex()

    /** Ends [config]'s sign-in on its server without adding it to the servers in use (a removed profile's server). */
    suspend fun signOut(config: SourceConfig) {
        val factory = factories[config.factoryKind] ?: return
        tv.halko.app.provider.runCatchingCancellable { factory.create(config, detachedHost).signOut() }
    }

    private val _configs = MutableStateFlow<List<SourceConfig>>(emptyList())
    val configs: StateFlow<List<SourceConfig>> = _configs.asStateFlow()

    fun start() {
        scope.launch {
            lock.withLock {
                val loaded = store.load()
                // Servers saved before names stopped using addresses are renamed once.
                val saved = ServerNames.named(loaded)
                if (saved != loaded) store.save(saved)
                _configs.value = saved
                saved.forEach(::activate)
            }
        }
    }

    /** Takes every server out of use, ahead of a profile switch, so nothing can reach the old profile's servers. */
    suspend fun withdraw() = lock.withLock { _configs.value.forEach { registry.unregister(it.id) } }

    /** Swaps in another profile's servers: everything registered is replaced. */
    suspend fun switchStore(newStore: SourceStore) = lock.withLock {
        _configs.value.forEach { registry.unregister(it.id) }
        store = newStore
        val loaded = store.load()
        val saved = ServerNames.named(loaded)
        if (saved != loaded) store.save(saved)
        _configs.value = saved
        saved.forEach(::activate)
    }

    suspend fun remoteProfiles(id: SourceId): List<tv.halko.app.provider.RemoteProfile> {
        val config = _configs.value.firstOrNull { it.id == id } ?: return emptyList()
        return factories[config.factoryKind]?.remoteProfiles(config, host).orEmpty()
    }

    /** Re-binds a server to another of its users/profiles, replacing its config. */
    suspend fun switchRemoteProfile(id: SourceId, profileId: String, pin: String?) {
        val config = _configs.value.firstOrNull { it.id == id } ?: return
        val factory = factories[config.factoryKind] ?: return
        val replacement = factory.switchProfile(config, profileId, pin, host)
        lock.withLock {
            registry.unregister(id)
            // Keeps the server's priority (registering appends, so the registry is put back in order too).
            val merged = ServerOrder.replaced(_configs.value, id, replacement)
            store.save(merged)
            _configs.value = merged
            replacement.forEach(::activate)
            registry.order(merged.map { it.id })
        }
        // A new id (Silo names it after the profile): carry the server's side menu choices over to it.
        replacement.singleOrNull()?.id?.takeIf { it != id }?.let { onReplaced(id, it) }
    }

    /** Told when a server's id changes on switching its user, so settings keyed by it can follow. */
    var onReplaced: suspend (old: SourceId, new: SourceId) -> Unit = { _, _ -> }

    /** May throw [tv.halko.app.provider.ProviderException] when [input] is invalid. */
    fun deviceAuth(kind: String, input: Map<String, String> = emptyMap()): DeviceCodeAuth? =
        factories[kind]?.deviceAuth(host, input)

    /** A form-configured kind's second way in, with a code approved on another device; null when it has none. */
    fun codeSignIn(kind: String): tv.halko.app.provider.CodeSignIn? = factories[kind]?.codeSignIn(host)

    /** Fields to ask for before sign-in (e.g. a server address); empty when none. */
    fun configFields(kind: String): List<ConfigField> = factories[kind]?.configFields.orEmpty()

    /** Servers of [kind] on the home network that Halko doesn't have, as they answer. */
    fun findServers(kind: String): kotlinx.coroutines.flow.Flow<tv.halko.app.provider.FoundServer> =
        factories[kind]?.findServers(_configs.value) ?: kotlinx.coroutines.flow.emptyFlow()

    /**
     * The server Halko already has at [address], if any, of whatever type: checked before signing in, so adding a
     * server twice is a choice ("Sign in again") rather than a quiet replacement.
     */
    fun alreadyAt(address: String?): SourceConfig? {
        val typed = address?.takeIf { it.isNotBlank() } ?: return null
        return _configs.value.firstOrNull { c -> // Emby's is saved with its API's folder on the end.
            c.values["url"]?.trimEnd('/')?.removeSuffix("/emby")?.let { tv.halko.app.provider.ServerAddress.same(typed, it) } == true }
    }

    /** Adds or replaces sources (matched by id). */
    suspend fun add(newConfigs: List<SourceConfig>) {
        addIf(newConfigs) { true }
    }

    /** [add], only if [accept] holds under the lock a profile switch also takes; false when nothing was added. */
    suspend fun addIf(newConfigs: List<SourceConfig>, accept: () -> Boolean): Boolean = lock.withLock {
        if (!accept()) return@withLock false
        val merged = named(_configs.value, ServerOrder.merged(_configs.value, newConfigs))
        store.save(merged)
        _configs.value = merged
        newConfigs.forEach(::activate)
        registry.order(merged.map { it.id })
        true
    }

    /** Puts the servers in priority order, [ids] first. */
    suspend fun reorder(ids: List<SourceId>) = lock.withLock {
        val ordered = ServerOrder.reordered(_configs.value, ids)
        store.save(ordered)
        _configs.value = ordered
        registry.order(ordered.map { it.id })
    }

    /** Moves server [id] [delta] places in the priority order, from the order as it is when the move runs. */
    suspend fun move(id: SourceId, delta: Int) = lock.withLock {
        val ordered = ServerOrder.moved(_configs.value, id, delta)
        if (ordered == _configs.value) return@withLock
        store.save(ordered)
        _configs.value = ordered
        registry.order(ordered.map { it.id })
    }

    suspend fun remove(id: SourceId) = lock.withLock {
        val removed = _configs.value.firstOrNull { it.id == id }
        val remaining = _configs.value.filterNot { it.id == id }
        val source = registry[id]
        store.save(remaining)
        _configs.value = remaining
        registry.unregister(id)
        // Ends the sign-in on the server too, unless another saved entry uses it. Removal doesn't wait for it.
        if (removed != null && source != null && !SignIns.shared(removed, remaining)) scope.launch { source.signOut() }
    }

    /** Names a server in Halko; blank goes back to the server's own name. */
    suspend fun rename(id: SourceId, name: String) = lock.withLock {
        val key = tv.halko.app.provider.SourceKeys.CUSTOM_NAME
        val clean = name.trim().take(MAX_NAME)
        val updated = _configs.value.map { c ->
            if (c.id != id) c else c.copy(values = if (clean.isEmpty()) c.values - key else c.values + (key to clean))
        }
        store.save(updated)
        _configs.value = updated
    }

    /** Whether the server [config] can be given a second address. */
    fun takesSecondAddress(config: SourceConfig): Boolean = factories[config.factoryKind]?.takesSecondAddress == true

    /** Whether [config]'s own server answers at [address]. */
    fun isAt(config: SourceConfig, address: String): Boolean =
        plain[config.factoryKind]?.isAt(config, address, host) == true

    /**
     * Gives a server a second address, for when the first can't be reached; blank takes it away. Throws
     * [tv.halko.app.provider.ProviderException] when the server isn't found there.
     */
    suspend fun setSecondAddress(id: SourceId, entered: String) {
        val key = tv.halko.app.provider.SourceKeys.SECOND_URL
        if (_configs.value.none { it.id == id }) return
        val typed = entered.trim()
        // Any read renews a sign-in that has run out, which the check at the new address can't do itself.
        if (typed.isNotEmpty()) {
            tv.halko.app.provider.runCatchingCancellable {
                kotlinx.coroutines.withTimeoutOrNull(RENEW_WAIT_MS) { registry[id]?.libraries() }
            }
        }
        val config = _configs.value.firstOrNull { it.id == id } ?: return
        val address = if (typed.isEmpty()) null else plain.getValue(config.factoryKind).secondAddress(config, typed, host)
        if (address != null && address == config.values["url"]) throw tv.halko.app.provider.ProviderException("That's the address Halko already uses.")
        lock.withLock {
            val updated = _configs.value.map { c ->
                if (c.id != id) c else c.copy(values = if (address == null) c.values - key else c.values + (key to address))
            }
            store.save(updated)
            _configs.value = updated
        }
    }

    /** Persists values a live source refreshed itself (rotated tokens, new addresses). */
    private suspend fun updateValues(id: SourceId, values: Map<String, String>) = lock.withLock {
        // The server may have just told Halko its own name.
        val updated = ServerNames.named(_configs.value.map { if (it.id == id) it.copy(values = it.values + values) else it })
        store.save(updated)
        _configs.value = updated
    }

    /**
     * [merged] with default names, numbered in the order the servers were added ([before] first), so adding a
     * server never renames one already there.
     */
    private fun named(before: List<SourceConfig>, merged: List<SourceConfig>): List<SourceConfig> {
        val byId = merged.associateBy { it.id }
        val oldIds = before.map { it.id }.toSet()
        val inAddedOrder = before.mapNotNull { byId[it.id] } + merged.filter { it.id !in oldIds }
        val names = ServerNames.named(inAddedOrder).associateBy { it.id }
        return merged.map { names.getValue(it.id) }
    }

    private fun activate(config: SourceConfig) {
        val factory = factories[config.factoryKind] ?: return // a source type this build doesn't include
        registry.register(factory.create(config, host))
    }

    private companion object {
        const val MAX_NAME = 40
        const val RENEW_WAIT_MS = 8_000L
    }
}
