// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl

/** One file of a release on halko.tv's list. [sha256] is the file's SHA-256 in lower-case hex. */
@Serializable
internal data class HostAsset(val name: String, val size: Long = 0, val sha256: String = "")

/** One release on halko.tv's list. The notes are Markdown, like a GitHub release's. */
@Serializable
internal data class HostRelease(
    val tag: String,
    val prerelease: Boolean = false,
    val notes: String = "",
    val assets: List<HostAsset> = emptyList(),
)

/** halko.tv's `updates/releases.json`. An object, not a bare list, so a field can be added later. */
@Serializable
internal data class HostList(val releases: List<HostRelease> = emptyList())

/** What the updater reads from an APK, or from the installed app, before trusting it. [signers] is null when unreadable. */
internal data class ApkFacts(
    val packageName: String?,
    val versionName: String?,
    val versionCode: Long,
    /** SHA-256 of each signing certificate, lower-case hex. */
    val signers: List<String>?,
)

/**
 * The two places an update can come from, and the rules that keep a wrong list or a wrong file from doing harm.
 *
 * Android is the real protection: it installs an update only if the installed app's key signed it and its version code
 * is higher. These rules keep the list from holding people back or nagging them, and keep a download from going
 * anywhere unexpected. The addresses on halko.tv's list are never used: the app builds them from the tag and file name.
 */
internal object UpdateSources {
    const val LIST_URL = "https://halko.tv/updates/releases.json"
    const val DOWNLOAD_HOST = "dl.halko.tv"

    /** The largest list, notes or checksum file read, and the largest APK downloaded. */
    const val MAX_LIST_BYTES = 1_000_000
    /** GitHub's answer for 20 releases repeats every file's uploader, so it is several times larger than halko.tv's list. */
    const val MAX_GITHUB_LIST_BYTES = 8_000_000
    const val MAX_CHECKSUM_BYTES = 4_096
    const val MAX_APK_BYTES = 200L * 1024 * 1024
    const val MAX_NOTES_CHARS = 4_000
    const val MAX_REDIRECTS = 4

    private val tag = Regex("""v\d{1,3}\.\d{1,3}\.\d{1,3}(-beta\.\d{1,3})?""")
    private val apkName = Regex("""halko-[A-Za-z0-9._-]{1,80}\.apk""")
    private val sha256 = Regex("""[0-9a-f]{64}""")
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    /** True for a tag the project uses: `v1.2.3` or `v1.2.3-beta.4`. */
    fun validTag(value: String): Boolean = tag.matches(value)

    /** The download address for [name] in release [releaseTag], built here; null when either is malformed. */
    fun hostUrl(releaseTag: String, name: String): String? =
        if (validTag(releaseTag) && apkName.matches(name)) "https://$DOWNLOAD_HOST/$releaseTag/$name" else null

    /** A tag with a suffix is a pre-release, whatever the list says: a list can't promote a beta to a stable release. */
    fun isPrerelease(releaseTag: String, listed: Boolean): Boolean = listed || '-' in releaseTag

    fun parseList(text: String): List<HostRelease> = json.decodeFromString(HostList.serializer(), text).releases

    /** The newest release on halko.tv's list that is newer than [installedCode] and has a checkable APK for this device. */
    fun pickHost(list: List<HostRelease>, beta: Boolean, installedCode: Long, abis: List<String>): AvailableUpdate? =
        list
            .filter { validTag(it.tag) && (beta || !isPrerelease(it.tag, it.prerelease)) }
            .mapNotNull { release ->
                // The file for this device is chosen first, then it must have a proper checksum: a bad checksum on a
                // processor's own build never turns into an offer of another file.
                val files = release.assets.filter { apkName.matches(it.name) }
                val apk = Updater.apkFor(files.map { GhAsset(it.name, "", it.size) }, abis) ?: return@mapNotNull null
                val sum = files.first { it.name == apk.name }.sha256.lowercase()
                if (!sha256.matches(sum)) return@mapNotNull null
                Triple(release, apk, sum)
            }
            .maxByOrNull { (release, _, _) -> Updater.versionCode(release.tag) }
            ?.takeIf { (release, _, _) -> Updater.versionCode(release.tag) > installedCode }
            ?.let { (release, apk, sum) ->
                AvailableUpdate(
                    version = release.tag.removePrefix("v"),
                    notes = UpdateNotes.plain(release.notes).take(MAX_NOTES_CHARS),
                    prerelease = isPrerelease(release.tag, release.prerelease),
                    apkUrl = hostUrl(release.tag, apk.name) ?: return@let null,
                    apkSize = apk.size,
                    checksumUrl = "",
                    sha256 = sum,
                )
            }

    /**
     * Both sources are asked every time, so one that is stale, stuck or tampered with can't hold anyone back unseen.
     * The newer offer wins; on a tie [first] (halko.tv) leads and [second] is kept as the fallback for the download.
     */
    fun newest(first: AvailableUpdate?, second: AvailableUpdate?): AvailableUpdate? = when {
        first == null -> second
        second == null -> first
        Updater.versionCode(second.version) > Updater.versionCode(first.version) -> second
        Updater.versionCode(second.version) == Updater.versionCode(first.version) -> first.copy(fallback = second)
        else -> first
    }

    /**
     * One source failing is not an error; "no update" from one doesn't hide an update the other offers. Both failing is,
     * and the message gives both reasons.
     */
    fun combine(first: Result<AvailableUpdate?>, second: Result<AvailableUpdate?>): Result<AvailableUpdate?> {
        val a = first.exceptionOrNull()
        val b = second.exceptionOrNull()
        if (a != null && b != null) {
            val both = IllegalStateException("Couldn't check for updates. halko.tv: ${a.message} GitHub: ${b.message}", a)
            both.addSuppressed(b)
            return Result.failure(both)
        }
        return Result.success(newest(first.getOrNull(), second.getOrNull()))
    }

    /** Where a download may start: halko.tv's download host, or GitHub's own. Always HTTPS. */
    fun downloadAllowed(url: HttpUrl): Boolean =
        url.isHttps && (url.host == DOWNLOAD_HOST || url.host == "github.com" || githubStorage(url.host))

    /** A redirect is followed only to HTTPS on GitHub's own storage, and never from halko.tv's download host. */
    fun redirectAllowed(from: HttpUrl, to: HttpUrl): Boolean =
        from.host != DOWNLOAD_HOST && to.isHttps && (to.host == "github.com" || githubStorage(to.host))

    private fun githubStorage(host: String) = host == "githubusercontent.com" || host.endsWith(".githubusercontent.com")

    /**
     * Why a downloaded file can't be installed as the update that was offered, or null when it can. The file must be
     * Halko, the version offered, newer than the installed one, on the right channel, and signed by one key that is
     * the installed app's own. When a certificate can't be read (some older Android builds), Android's own check decides.
     */
    fun refusal(file: ApkFacts?, own: ApkFacts, offered: AvailableUpdate, betaChannel: Boolean): String? {
        Updater.notThisApp(own = own.packageName.orEmpty(), downloaded = file?.packageName)?.let { return it }
        file!!
        if (file.versionName != offered.version) return "The download isn't the version that was offered, so it was discarded."
        if (file.versionCode <= own.versionCode) return "The download isn't newer than the installed version, so it was discarded."
        if (!betaChannel && (offered.prerelease || '-' in file.versionName.orEmpty())) {
            return "The download is a beta, and this device is on the stable channel, so it was discarded."
        }
        val theirs = file.signers
        val ours = own.signers
        if (theirs != null && ours != null && (theirs.size != 1 || theirs != ours)) {
            return "The download wasn't signed with the same key as this app, so it was discarded."
        }
        return null
    }
}
