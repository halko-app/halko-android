// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import kotlinx.serialization.Serializable
import tv.halko.app.core.model.SourceId

/** What a built-in provider factory contributes. */
enum class ExtensionPoint { MEDIA_SOURCE, IPTV_SOURCE, SYNC_SERVICE }

/** A field the "add source" screen renders for a factory, e.g. a server URL or API key. */
@Serializable
data class ConfigField(
    val key: String,
    val label: String,
    val kind: Kind,
    val required: Boolean = true,
    val default: String? = null,
    /** Where the value comes from and what it looks like, shown under the field. */
    val hint: String? = null,
) {
    @Serializable
    enum class Kind { TEXT, URL, SECRET, NUMBER, BOOLEAN }
}

/** How to connect a service: the steps in order, and the page where it starts. */
@Serializable
data class SetupHelp(val steps: List<String>, val link: String? = null, val linkLabel: String? = null)

/** Persisted configuration of one source instance. Secrets are stored encrypted by the host. */
@Serializable
data class SourceConfig(
    val id: SourceId,
    val factoryKind: String,
    val displayName: String,
    val values: Map<String, String>,
)

/** [SourceConfig.values] keys every provider may set. */
object SourceKeys {
    /** The server's own name ("Den"), for labels such as "Jellyfin:Den" where a title is on several servers. */
    const val SERVER_NAME = "serverName"
    /** The name the user gave the server in Halko; shown everywhere in place of the server's own. */
    const val CUSTOM_NAME = "customName"
}

/** A failure whose [message] is written for the user and can be shown as-is. */
open class ProviderException(message: String, cause: Throwable? = null) : java.io.IOException(message, cause)

/** Services the host app offers to providers. */
interface HostContext {
    /** Stable per-install client identifier, sent to servers that track devices. */
    val clientId: String
    val appVersion: String
    val deviceName: String
    val isTelevision: Boolean

    /** The interface's long side in pixels: 1920 on a 1080p TV, 3840 when the interface runs at 4K. */
    val screenWidthPx: Int get() = 1920

    /** Persist updated secrets (e.g. rotated refresh tokens) for a source. */
    suspend fun updateSecrets(source: SourceId, values: Map<String, String>)

    /**
     * Halko's catalogue of [source]'s libraries, searched by IMDb / TMDB / TVDB id. For servers with no lookup of
     * their own; null when the title isn't catalogued (yet).
     */
    suspend fun findInCatalog(
        source: SourceId,
        type: tv.halko.app.core.model.MediaType,
        ids: tv.halko.app.core.model.ExternalIds,
    ): tv.halko.app.core.model.MediaRef? = null
}

/** Common shape of every built-in provider factory (Plex, Silo, IPTV, MDBList…). */
interface ProviderFactory<out T> {
    /** Unique, stable kind, e.g. "plex", "silo", "xtream", "mdblist". */
    val kind: String
    val displayName: String
    val extensionPoint: ExtensionPoint
    val configFields: List<ConfigField>

    /** How to connect one, for the add screens and the web configuration. */
    val setupHelp: SetupHelp? get() = null

    fun create(config: SourceConfig, host: HostContext): T

    /**
     * Code-based sign-in for this kind of source, or null if it has none.
     * [input] holds the user's answers to [configFields] (e.g. a server address).
     */
    fun deviceAuth(host: HostContext, input: Map<String, String> = emptyMap()): DeviceCodeAuth? = null

    /**
     * For sources set up from a form (no device sign-in): validates [input] against the
     * service and returns the sources to save. Throws [ProviderException] with a
     * user-facing message when the details are wrong.
     */
    suspend fun configure(input: Map<String, String>, host: HostContext): List<SourceConfig> =
        throw UnsupportedOperationException("$kind is set up with deviceAuth")

    /** Users or profiles the signed-in account can act as (Plex Home users, Silo household profiles). */
    suspend fun remoteProfiles(config: SourceConfig, host: HostContext): List<RemoteProfile> = emptyList()

    /**
     * Re-binds [config] to another of its account's profiles. Returns the replacement
     * config(s); ids may change. Throws [ProviderException] for a wrong PIN.
     */
    suspend fun switchProfile(config: SourceConfig, profileId: String, pin: String?, host: HostContext): List<SourceConfig> =
        throw UnsupportedOperationException("$kind has no profiles")
}

/** A user or profile on a media server account. */
@Serializable
data class RemoteProfile(
    val id: String,
    val name: String,
    val hasPin: Boolean,
    val isCurrent: Boolean,
    val isRestricted: Boolean = false,
)

/**
 * Interactive sign-in (Plex PIN, Silo device pairing, MDBList device code).
 * The UI shows [DeviceCode.userCode] and [DeviceCode.verificationUrl] and calls
 * [poll] until it returns non-null.
 */
interface DeviceCodeAuth {
    suspend fun start(): DeviceCode

    /**
     * Null while the user hasn't approved yet. Once approved, the sources to add.
     * One sign-in can yield several (e.g. every server on a Plex account), or none.
     */
    suspend fun poll(code: DeviceCode): List<SourceConfig>?
    suspend fun cancel(code: DeviceCode) {}

    /** True when one sign-in can bring servers the viewer may not all want, so Halko asks which to add. */
    val offersChoice: Boolean get() = false

    /** A line about one of the sources found, shown when asking which to add ("Shared with you"). */
    fun about(config: SourceConfig): String = ""
}

@Serializable
data class DeviceCode(
    val userCode: String,
    val verificationUrl: String,
    val expiresAtEpochMs: Long,
    val pollIntervalMs: Long,
    /** Opaque provider state needed to poll. */
    val state: Map<String, String> = emptyMap(),
)
