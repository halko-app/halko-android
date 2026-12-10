// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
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

/**
 * How to connect a service: the steps in order, and the page where it starts. [intro] says up front what setting it up
 * involves, where that isn't obvious.
 */
@Serializable
data class SetupHelp(
    val steps: List<String>,
    val link: String? = null,
    val linkLabel: String? = null,
    val intro: String? = null,
)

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
    /** Another address of the same server, used when the first can't be reached ([ProviderFactory.secondAddress]). */
    const val SECOND_URL = "secondUrl"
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

    /** Where [url], an address of a server's, is asked for now: the same place on its second address while that is in use. */
    fun addressInUse(url: String): String = url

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

/** A server found on the home network: what it calls itself, and its [address] as [ProviderFactory.configure] takes it. */
data class FoundServer(val name: String, val address: String)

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
     * For a source set up from a form ([configure]): a second way in, with a code approved on another device that is
     * already signed in to the server. Null when the kind has none.
     */
    fun codeSignIn(host: HostContext): CodeSignIn? = null

    /**
     * For sources set up from a form (no device sign-in): validates [input] against the
     * service and returns the sources to save. Throws [ProviderException] with a
     * user-facing message when the details are wrong.
     */
    suspend fun configure(input: Map<String, String>, host: HostContext): List<SourceConfig> =
        throw UnsupportedOperationException("$kind is set up with deviceAuth")

    /** Servers of this kind on the home network that aren't among [have], as they answer; none when the kind can't be looked for. */
    fun findServers(have: List<SourceConfig>): Flow<FoundServer> = emptyFlow()

    /** Whether a server of this kind can be given a second address; not when the service itself lists them all. */
    val takesSecondAddress: Boolean get() = false

    /**
     * The address to save for [config]'s server when someone types [entered] as its second one, once the server has
     * answered there. Throws [ProviderException] when nothing does, or when it is a different server.
     */
    suspend fun secondAddress(config: SourceConfig, entered: String, host: HostContext): String =
        throw UnsupportedOperationException("$kind has no second address")

    /**
     * Whether [config]'s own server is at [address], asked without its sign-in. It blocks for a few seconds at most, on
     * the caller's own thread: many requests can be waiting on the answer, holding the threads a coroutine would need.
     */
    fun isAt(config: SourceConfig, address: String, host: HostContext): Boolean = false

    /** Users or profiles the signed-in account can act as (Plex Home users, Silo household profiles). */
    suspend fun remoteProfiles(config: SourceConfig, host: HostContext): List<RemoteProfile> = emptyList()

    /**
     * Re-binds [config] to another of its account's profiles. Returns the replacement
     * config(s); ids may change. Throws [ProviderException] for a wrong PIN.
     */
    suspend fun switchProfile(config: SourceConfig, profileId: String, pin: String?, host: HostContext): List<SourceConfig> =
        throw UnsupportedOperationException("$kind has no profiles")
}

/**
 * Signing in to a server with a code shown on this device and approved on another one already signed in to it. The
 * server can turn it off, so the form asks [enabled] before offering it.
 */
interface CodeSignIn {
    /** Says briefly that the server has it turned off, for the sign-in form. */
    val offNote: String

    /** Whether the server at [input]'s address allows it now; null when that can't be asked (no address, no answer). */
    suspend fun enabled(input: Map<String, String>): Boolean?

    /** The sign-in itself, for the server at [input]'s address, and for the Halko profile at [PROFILE] when given. */
    fun auth(input: Map<String, String>): DeviceCodeAuth

    companion object {
        /** Key in [auth]'s input: the Halko profile the sign-in is for, so each profile is its own device. */
        const val PROFILE = "halkoProfile"
    }
}

/** A sign-in code ran out before it was approved. */
class CodeExpiredException(message: String) : ProviderException(message)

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

    /**
     * True when an expired code is replaced by a new one without asking. False when each code makes a request on the
     * server, so Halko stops and offers a new code instead of asking again and again.
     */
    val renewsExpiredCode: Boolean get() = true
}

@Serializable
data class DeviceCode(
    val userCode: String,
    val verificationUrl: String,
    val expiresAtEpochMs: Long,
    val pollIntervalMs: Long,
    /** Opaque provider state needed to poll. */
    val state: Map<String, String> = emptyMap(),
    /** The steps to show in place of "go to [verificationUrl] and enter", when the code is entered somewhere else. */
    val instructions: String? = null,
)
