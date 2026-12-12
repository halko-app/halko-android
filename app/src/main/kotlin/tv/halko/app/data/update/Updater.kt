// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import tv.halko.app.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

@Serializable
internal data class GhAsset(
    val name: String,
    @SerialName("browser_download_url") val url: String,
    val size: Long = 0,
)

@Serializable
internal data class GhRelease(
    @SerialName("tag_name") val tag: String,
    val name: String? = null,
    val body: String? = null,
    val prerelease: Boolean = false,
    val draft: Boolean = false,
    val assets: List<GhAsset> = emptyList(),
)

/** A newer release than the installed one. */
data class AvailableUpdate(
    val version: String,
    val notes: String,
    val prerelease: Boolean,
    internal val apkUrl: String,
    internal val apkSize: Long,
    internal val checksumUrl: String,
    /** The APK's SHA-256 when the offer carries it (halko.tv's list); otherwise [checksumUrl] has it. */
    internal val sha256: String? = null,
    /** The same version from the other source, tried when this one's download fails. */
    internal val fallback: AvailableUpdate? = null,
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val update: AvailableUpdate) : UpdateState
    data class Downloading(val update: AvailableUpdate, val progress: Float) : UpdateState
    /** Android must allow Halko to install apps before the update can proceed. */
    data class NeedsPermission(val update: AvailableUpdate) : UpdateState
    data class Installing(val update: AvailableUpdate) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** True from "a newer version exists" until it's installing: drives the yellow update badge on TV and phone. */
val UpdateState.updatePending: Boolean
    get() = this is UpdateState.Available || this is UpdateState.NeedsPermission ||
        this is UpdateState.Downloading || this is UpdateState.Installing

/** What the state becomes when Android's installer answers. Only an install in progress is changed. */
internal fun afterInstall(state: UpdateState, status: Int): UpdateState {
    val installing = state as? UpdateState.Installing ?: return state
    return when (status) {
        PackageInstaller.STATUS_PENDING_USER_ACTION, PackageInstaller.STATUS_SUCCESS -> state
        // Cancelled in Android's dialog: offer it again.
        PackageInstaller.STATUS_FAILURE_ABORTED -> UpdateState.Available(installing.update)
        PackageInstaller.STATUS_FAILURE_STORAGE -> UpdateState.Failed("There isn't enough space to install the update.")
        else -> UpdateState.Failed("The update couldn't be installed.")
    }
}

private const val SOURCE_TIMEOUT_MS = 45_000L

private val UpdateState.busy: Boolean
    get() = this is UpdateState.Downloading || this is UpdateState.Installing

internal fun MutableStateFlow<UpdateState>.beginInstall(update: AvailableUpdate, allowed: () -> Boolean): Boolean =
    synchronized(this) {
        if (value.busy) return false
        val permitted = allowed()
        value = if (permitted) UpdateState.Downloading(update, 0f) else UpdateState.NeedsPermission(update)
        permitted
    }

/** Which check is the newest, and what "Checking" stands in for; read and written only while holding the state. */
internal class CheckTurns {
    var latest = 0L
    var restore: UpdateState = UpdateState.Idle
}

internal suspend fun MutableStateFlow<UpdateState>.checkForUpdate(
    quiet: Boolean,
    prompt: MutableStateFlow<AvailableUpdate?>,
    turns: CheckTurns,
    fetch: suspend () -> AvailableUpdate?,
) {
    // Only the newest check may write: an older one (another channel, a background check overtaken by the viewer's own)
    // is dropped. A background check never starts while the viewer is checking. A check may run while Android's
    // permission is still wanted, so a box left on that screen for days still hears of a newer update.
    val (mine, expected) = synchronized(this) {
        val current = value
        if (current.busy || (quiet && current == UpdateState.Checking)) return
        if (current != UpdateState.Checking) turns.restore = current
        if (!quiet) value = UpdateState.Checking
        ++turns.latest to (if (quiet) current else UpdateState.Checking)
    }
    val result = try {
        fetch()?.let { UpdateState.Available(it) } ?: UpdateState.UpToDate
    } catch (e: kotlinx.coroutines.CancellationException) {
        synchronized(this) { if (turns.latest == mine && value == UpdateState.Checking) value = turns.restore }
        throw e
    } catch (e: Exception) {
        // A background check that fails (no network at start-up is normal) leaves what was shown, a permission request
        // included.
        if (quiet) return
        UpdateState.Failed(e.message ?: "Couldn't check for updates.")
    }
    // An install, or its permission request, started meanwhile wins: the result and its prompt are dropped together.
    synchronized(this) {
        if (turns.latest != mine || value != expected) return
        value = result
        val offer = (result as? UpdateState.Available)?.update
        // A prompt still on screen follows the newest answer, so Install never fetches an older version.
        if (quiet && offer != null) prompt.value = offer else if (prompt.value != null) prompt.value = offer
    }
}

internal suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
    withTimeoutOrNull(SOURCE_TIMEOUT_MS) { Result.success(block()) }
        ?: Result.failure(IllegalStateException("The update server took too long to answer."))
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

private val BETA = booleanPreferencesKey("update_beta_channel")

internal suspend fun DataStore<Preferences>.betaChannel(): Boolean = data.first()[BETA] ?: false

data class UpdateSettings(val betaChannel: Boolean = false, val autoCheck: Boolean = true)

/**
 * In-app updates from halko.tv and GitHub Releases: asks both, takes the newer offer, downloads the APK, verifies its
 * SHA-256 checksum and that it is Halko's own newer build, and hands it to the system installer.
 */
class Updater(
    private val context: Context,
    private val dataStore: DataStore<Preferences>,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
    private val repo: String = BuildConfig.UPDATE_REPO,
    private val listUrl: String = UpdateSources.LIST_URL,
) {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    /** The GitHub release list uses this: it never follows a redirect from HTTPS to plain HTTP. */
    private val http = httpsOnly(client)

    /** Everything else (halko.tv's list, every download) follows no redirect by itself; [open] follows the few allowed ones. */
    private val direct = client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    val settings: StateFlow<UpdateSettings> = dataStore.data.map {
        UpdateSettings(betaChannel = it[BETA] ?: false, autoCheck = it[AUTO] ?: true)
    }.stateIn(scope, SharingStarted.Eagerly, UpdateSettings())

    val installedVersion: String = BuildConfig.VERSION_NAME

    private val turns = CheckTurns()

    private val _prompt = MutableStateFlow<AvailableUpdate?>(null)
    /** Set by the background check so the app can offer the update once. */
    val prompt: StateFlow<AvailableUpdate?> = _prompt.asStateFlow()

    fun dismissPrompt() {
        _prompt.value = null
    }

    suspend fun update(change: (UpdateSettings) -> UpdateSettings) {
        val next = change(settings.value)
        dataStore.edit {
            it[BETA] = next.betaChannel
            it[AUTO] = next.autoCheck
        }
    }

    /** Background check at start-up, when enabled. */
    fun start() {
        scope.launch {
            kotlinx.coroutines.delay(START_DELAY_MS)
            lastQuietCheckAt = System.currentTimeMillis()
            if (settings.value.autoCheck) check(quiet = true)
        }
    }

    @Volatile private var lastQuietCheckAt: Long? = null

    /**
     * When Halko comes to the front. A TV box can keep Halko running for days, so the start-up check alone would leave
     * an update unseen until the next cold start: check again once a day has passed since the last quiet check.
     */
    fun onForeground() {
        val now = System.currentTimeMillis()
        if (!settings.value.autoCheck || !recheckDue(lastQuietCheckAt, now)) return
        lastQuietCheckAt = now
        scope.launch { check(quiet = true) }
    }

    /** [quiet] checks don't surface errors (no network at start-up is normal). */
    suspend fun check(quiet: Boolean = false) {
        _state.checkForUpdate(quiet, _prompt, turns) {
            val beta = dataStore.betaChannel()
            val installed = versionCode(installedVersion)
            val abis = android.os.Build.SUPPORTED_ABIS.toList()
            // Both sources are asked every time: one that is stale, stuck or wrong can't hold anyone back unseen.
            val (fromHost, fromGithub) = coroutineScope {
                val host = async { attempt { runInterruptible(Dispatchers.IO) { fetchHostOffer(beta, installed, abis) } } }
                val github = async { attempt { runInterruptible(Dispatchers.IO) { fetchGithubOffer(beta, installed, abis) } } }
                host.await() to github.await()
            }
            UpdateSources.combine(fromHost, fromGithub).getOrThrow()
        }
    }

    // Interrupting the thread alone needn't stop a blocking socket read.
    private fun OkHttpClient.fetchList(request: Request): Response {
        val call = newCall(request)
        call.timeout().deadline(SOURCE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        return call.execute()
    }

    /** What halko.tv's list offers this device, or null for nothing newer. Throws when the list can't be read. */
    private fun fetchHostOffer(beta: Boolean, installed: Long, abis: List<String>): AvailableUpdate? {
        val request = Request.Builder().url(listUrl).build()
        val text = direct.fetchList(request).use { r ->
            if (!r.isSuccessful) throw IllegalStateException("The update server returned HTTP ${r.code}.")
            readLimited(r.body, UpdateSources.MAX_LIST_BYTES)
        }
        return UpdateSources.pickHost(UpdateSources.parseList(text), beta, installed, abis)
    }

    /** What GitHub's releases offer this device, or null for nothing newer. Throws when they can't be read. */
    private fun fetchGithubOffer(beta: Boolean, installed: Long, abis: List<String>): AvailableUpdate? {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$repo/releases?per_page=20")
            .header("Accept", "application/vnd.github+json")
            .build()
        val releases = http.fetchList(request).use { r ->
            if (r.code == 404) throw IllegalStateException("No public releases found for $repo.")
            if (!r.isSuccessful) throw IllegalStateException("The update server returned HTTP ${r.code}.")
            json.decodeFromString(ListSerializer(GhRelease.serializer()), readLimited(r.body, UpdateSources.MAX_GITHUB_LIST_BYTES))
        }
        return pick(releases, beta, installed, abis)
    }

    /** Downloads, verifies and installs [update]. */
    fun install(update: AvailableUpdate) {
        if (!_state.beginInstall(update) { context.packageManager.canRequestPackageInstalls() }) return
        scope.launch {
            try {
                val file = download(update)
                _state.value = UpdateState.Installing(update)
                runInterruptible(Dispatchers.IO) { commit(file) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = UpdateState.Failed(e.message ?: "The update couldn't be installed.")
            }
        }
    }

    /** Android's answer to the install, from [InstallResultReceiver]. */
    fun installResult(status: Int) {
        _state.update { afterInstall(it, status) }
    }

    /** Opens Android's "Install unknown apps" page for Halko. */
    fun permissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Downloads and checks [update]; when either fails and the other source offered the same version, tries that one.
     * A file that downloads whole but is refused (the wrong version, another key) counts as a failure here, so the
     * other source still gets its turn. Returns a file that is safe to hand to Android.
     */
    private suspend fun download(update: AvailableUpdate): File {
        try {
            return fetchChecked(update)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val other = update.fallback ?: throw e
            try {
                return fetchChecked(other)
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (second: Exception) {
                // The first source's reason is the one shown; the second is kept with it.
                e.addSuppressed(second)
                throw e
            }
        }
    }

    private suspend fun fetchChecked(update: AvailableUpdate): File {
        val file = fetchApk(update)
        val beta = dataStore.betaChannel()
        runInterruptible(Dispatchers.IO) { verifyDownload(file, update, beta) }
        return file
    }

    private suspend fun fetchApk(update: AvailableUpdate): File = runInterruptible(Dispatchers.IO) {
        // The checksum's address is checked before the APK is fetched, so a bad one costs nothing to find.
        if (update.sha256 == null) startAllowed(update.checksumUrl)
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "halko-${update.version}.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        open(direct, update.apkUrl).use { r ->
            if (!r.isSuccessful) throw IllegalStateException("Download failed (HTTP ${r.code}).")
            val total = r.body.contentLength().takeIf { it > 0 } ?: update.apkSize
            if (total > UpdateSources.MAX_APK_BYTES) throw IllegalStateException("The update is larger than Halko expects, so it wasn't downloaded.")
            var read = 0L
            r.body.byteStream().use { input ->
                file.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        read += n
                        if (read > UpdateSources.MAX_APK_BYTES) {
                            file.delete()
                            throw IllegalStateException("The update is larger than Halko expects, so the download was stopped.")
                        }
                        if (total > 0) _state.value = UpdateState.Downloading(update, read.toFloat() / total)
                    }
                }
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        val expected = update.sha256 ?: open(direct, update.checksumUrl).use { r ->
            if (r.isSuccessful) expectedSum(readLimited(r.body, UpdateSources.MAX_CHECKSUM_BYTES)) else null
        }
        if (expected == null) {
            file.delete()
            throw IllegalStateException("Couldn't read the update's checksum, so the download was discarded. Try again later.")
        }
        if (expected != actual) {
            file.delete()
            throw IllegalStateException("The download didn't match its checksum; it was discarded.")
        }
        file
    }

    /** What Android reports for [info], with its signing certificates' fingerprints; null when there is no [info]. */
    private fun factsOf(info: PackageInfo?): ApkFacts? = info?.let {
        val signers = it.signingInfo?.apkContentsSigners?.map { s ->
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { b -> "%02x".format(b) }
        }?.takeIf { list -> list.isNotEmpty() }
        ApkFacts(it.packageName, it.versionName, it.longVersionCode, signers)
    }

    /** Throws, and deletes [file], unless it is safe to install as [offered]. */
    private fun verifyDownload(file: File, offered: AvailableUpdate, beta: Boolean) {
        // The checksum comes from the same place as the APK, so it only proves the download is whole. What makes it safe
        // to install is here: it must be Halko, the version offered, newer, on the right channel and signed by the key
        // the installed app has. Android enforces the key itself too, and the session is pinned to Halko's package.
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val own = factsOf(pm.getPackageInfo(context.packageName, flags))
            ?: throw IllegalStateException("Couldn't read the installed version, so the update wasn't installed.")
        // Some Android 9 to 11 builds return nothing when an APK file is asked for its certificates: read it without them
        // then, and leave the key to Android's own check, which still applies.
        val downloaded = factsOf(pm.getPackageArchiveInfo(file.path, flags) ?: pm.getPackageArchiveInfo(file.path, 0))
        UpdateSources.refusal(downloaded, own, offered, beta)?.let { problem ->
            file.delete()
            throw IllegalStateException(problem)
        }
    }

    /** Hands [file], already checked by [verifyDownload], to Android's installer. */
    private fun commit(file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        val sessionId = installer.createSession(params)
        var committed = false
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite("halko.apk", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val intent = Intent(context, InstallResultReceiver::class.java)
                val pending = PendingIntent.getBroadcast(
                    context, sessionId, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(pending.intentSender)
                committed = true
            }
        } catch (e: Throwable) {
            if (!committed) runCatching { installer.abandonSession(sessionId) }
            throw e
        }
    }

    companion object {
        /**
         * A client for the updater's own calls. The shared client follows a redirect from HTTPS to HTTP (OkHttp's
         * default), and the app allows plain HTTP for servers on the home network, so a link that sent the updater to an
         * insecure address would have been followed. This one refuses any redirect that changes scheme; HTTPS to HTTPS
         * (GitHub sends downloads on to its storage host) still works. It shares the connections and limits of [client].
         */
        internal fun httpsOnly(client: OkHttpClient): OkHttpClient = client.newBuilder().followSslRedirects(false).build()

        /**
         * Starts a download at [url], following at most a few redirects by hand, and only the ones [UpdateSources] allows:
         * HTTPS, on GitHub's own storage, never from halko.tv's download host. [client] must not follow redirects itself.
         * The first address must also be one of the two download homes.
         */
        internal fun open(client: OkHttpClient, url: String): Response {
            var current = startAllowed(url)
            repeat(UpdateSources.MAX_REDIRECTS + 1) {
                val response = client.newCall(Request.Builder().url(current).build()).execute()
                if (!response.isRedirect) return response
                val next = response.header("Location")?.let { current.resolve(it) }
                response.close()
                if (next == null || !UpdateSources.redirectAllowed(current, next)) {
                    throw IllegalStateException("The update's download was sent somewhere Halko doesn't download from, so it was stopped.")
                }
                current = next
            }
            throw IllegalStateException("The update's download was sent on too many times, so it was stopped.")
        }

        /** [url] as an address a download may start at (HTTPS, at one of the two download homes); otherwise it throws. */
        internal fun startAllowed(url: String): HttpUrl {
            val parsed = requireHttps(url).toHttpUrl()
            if (!UpdateSources.downloadAllowed(parsed)) {
                throw IllegalStateException("The update's address isn't one Halko downloads from, so nothing was downloaded.")
            }
            return parsed
        }

        /** The body as text, refusing one longer than [max] bytes (by its header, and again as it is read). */
        internal fun readLimited(body: ResponseBody, max: Int): String {
            if (body.contentLength() > max) throw IllegalStateException("The update server's answer is larger than Halko expects.")
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            body.byteStream().use { input ->
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (out.size() + n > max) throw IllegalStateException("The update server's answer is larger than Halko expects.")
                    out.write(buffer, 0, n)
                }
            }
            return out.toString(Charsets.UTF_8.name())
        }

        /** [url] when it is an https address; otherwise the update fails with an ordinary error, nothing is fetched. */
        internal fun requireHttps(url: String): String {
            if (url.toHttpUrlOrNull()?.isHttps != true) {
                throw IllegalStateException("The update's address isn't a secure (HTTPS) one, so nothing was downloaded.")
            }
            return url
        }

        /** Why a downloaded file can't be installed as this app's update, or null when it is this app. */
        fun notThisApp(own: String, downloaded: String?): String? = when (downloaded) {
            own -> null
            null -> "The download isn't an app Android can read, so it was discarded."
            else -> "The download isn't Halko, so it was discarded."
        }

        private val AUTO = booleanPreferencesKey("update_auto_check")
        private const val START_DELAY_MS = 20_000L
        private const val RECHECK_MS = 24 * 60 * 60_000L

        /** A quiet check is due again a day after the last one; never before the start-up check has run. */
        fun recheckDue(lastCheckAt: Long?, now: Long): Boolean = lastCheckAt != null && now - lastCheckAt >= RECHECK_MS

        /** Same scheme as the build: 1.2.3-beta.4 -> 1020304, 1.2.3 -> 1020399. */
        fun versionCode(version: String): Long {
            val v = version.removePrefix("v")
            val core = v.substringBefore('-').split('.').map { it.toLongOrNull() ?: 0 }
            val beta = Regex("beta\\.(\\d+)").find(v)?.groupValues?.get(1)?.toLongOrNull()
            val base = core.getOrElse(0) { 0 } * 10_000 + core.getOrElse(1) { 0 } * 100 + core.getOrElse(2) { 0 }
            return base * 100 + (beta ?: if (v.contains('-')) 0 else 99)
        }

        /**
         * Processor types releases have been built for, as Android names them; APKs end "-<abi>.apk". Releases now
         * carry only the ARM ones; the x86 names stay so older releases' files are still recognised.
         */
        internal val RELEASE_ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

        /**
         * The APK in a release for this device: the first of [abis] (the device's own, most preferred first) that the
         * release has a build for. A release without per-processor builds offers its universal APK (no ABI in its
         * name) to everyone. Null when there's nothing this device can install: the universal APK holds only the
         * processor types the split ones do, so it's no use to a device none of them suits.
         */
        internal fun apkFor(assets: List<GhAsset>, abis: List<String>): GhAsset? {
            val apks = assets.filter { it.name.startsWith("halko-") && it.name.endsWith(".apk") && "plugin" !in it.name }
            abis.forEach { abi -> apks.firstOrNull { it.name.endsWith("-$abi.apk") }?.let { return it } }
            val (split, universal) = apks.partition { apk -> RELEASE_ABIS.any { apk.name.endsWith("-$it.apk") } }
            return if (split.isEmpty()) universal.firstOrNull() else null
        }

        /** The SHA-256 a `.sha256` file holds (64 hex digits, a file name may follow), or null if it holds none. */
        internal fun expectedSum(text: String): String? =
            text.trim().substringBefore(' ').lowercase().takeIf { s -> s.length == 64 && s.all { it in '0'..'9' || it in 'a'..'f' } }

        /** The newest release on the channel that's newer than [installedCode] and has an APK for this device. */
        internal fun pick(releases: List<GhRelease>, beta: Boolean, installedCode: Long, abis: List<String> = emptyList()): AvailableUpdate? =
            releases
                .filter { !it.draft && (beta || !UpdateSources.isPrerelease(it.tag, it.prerelease)) }
                .mapNotNull { r ->
                    val apk = apkFor(r.assets, abis) ?: return@mapNotNull null
                    // Without its checksum file a download can't be checked, so the release isn't offered at all.
                    val sum = r.assets.firstOrNull { it.name == apk.name + ".sha256" } ?: return@mapNotNull null
                    Triple(r, apk, sum)
                }
                .maxByOrNull { (r, _, _) -> versionCode(r.tag) }
                ?.takeIf { (r, _, _) -> versionCode(r.tag) > installedCode }
                ?.let { (r, apk, sum) ->
                    AvailableUpdate(
                        version = r.tag.removePrefix("v"),
                        notes = UpdateNotes.plainShort(r.body.orEmpty()),
                        prerelease = UpdateSources.isPrerelease(r.tag, r.prerelease),
                        apkUrl = apk.url,
                        apkSize = apk.size,
                        checksumUrl = sum.url,
                    )
                }
    }
}

/** Receives the installer's result; asks the user to confirm when Android requires it, and passes the rest on. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
            context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            (context.applicationContext as? tv.halko.app.HalkoApplication)?.container?.updater?.installResult(status)
        }
    }
}
