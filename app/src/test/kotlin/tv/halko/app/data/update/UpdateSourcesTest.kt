// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.update

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateSourcesTest {
    private val sum = "a".repeat(64)
    private val arm = listOf("arm64-v8a")

    private fun release(tag: String, pre: Boolean = false, sha: String = sum, notes: String = "Fixes.") = HostRelease(
        tag = tag,
        prerelease = pre,
        notes = notes,
        assets = listOf(
            HostAsset("halko-${tag.removePrefix("v")}.apk", 100, sha),
            HostAsset("halko-${tag.removePrefix("v")}-arm64-v8a.apk", 60, sha),
        ),
    )

    private fun offer(version: String, pre: Boolean = false) =
        AvailableUpdate(version, "", pre, "https://dl.halko.tv/v$version/halko-$version.apk", 1, "", sha256 = sum)

    // The list

    @Test
    fun `an address is built from the tag and file name, and only from well formed ones`() {
        assertEquals("https://dl.halko.tv/v0.8.0-beta.13/halko-0.8.0-beta.13.apk", UpdateSources.hostUrl("v0.8.0-beta.13", "halko-0.8.0-beta.13.apk"))
        assertEquals("https://dl.halko.tv/v1.2.3/halko-1.2.3-arm64-v8a.apk", UpdateSources.hostUrl("v1.2.3", "halko-1.2.3-arm64-v8a.apk"))
        listOf("1.2.3", "v1.2", "v1.2.3-rc.1", "v1.2.3/../x", "v1.2.3?x=1", "", "v1.2.3-beta.").forEach {
            assertNull("tag $it", UpdateSources.hostUrl(it, "halko-1.2.3.apk"))
        }
        listOf("halko-1.2.3.apk/../../evil.apk", "evil.apk", "halko-1.2.3.zip", "halko-1.2.3.apk?x=1", "halko-.apk", "../halko-1.apk", "halko-a b.apk").forEach {
            assertNull("file $it", UpdateSources.hostUrl("v1.2.3", it))
        }
    }

    @Test
    fun `the list is read, and an address in it is ignored`() {
        val text = """{"releases":[{"tag":"v0.8.0","prerelease":false,"notes":"Hello","url":"https://evil.example/x","assets":[
            {"name":"halko-0.8.0.apk","size":10,"sha256":"$sum","url":"https://evil.example/halko.apk"}]}]}"""
        val picked = UpdateSources.pickHost(UpdateSources.parseList(text), beta = false, installedCode = 1, abis = emptyList())
        assertEquals("https://dl.halko.tv/v0.8.0/halko-0.8.0.apk", picked?.apkUrl)
        assertEquals(sum, picked?.sha256)
        assertEquals("Hello", picked?.notes)
    }

    @Test
    fun `the newest release that fits is offered`() {
        val list = listOf(release("v0.8.0-beta.12", pre = true), release("v0.8.0-beta.13", pre = true), release("v0.7.9"))
        val installed = Updater.versionCode("0.8.0-beta.11")
        assertEquals("0.8.0-beta.13", UpdateSources.pickHost(list, beta = true, installedCode = installed, abis = arm)?.version)
        assertEquals("0.7.9", UpdateSources.pickHost(list, beta = false, installedCode = Updater.versionCode("0.7.0"), abis = arm)?.version)
        assertNull(UpdateSources.pickHost(list, beta = true, installedCode = Updater.versionCode("0.8.0-beta.13"), abis = arm))
    }

    @Test
    fun `a list can't turn a beta into a stable release`() {
        val list = listOf(release("v0.8.0-beta.13", pre = false))
        assertNull(UpdateSources.pickHost(list, beta = false, installedCode = 1, abis = arm))
        assertTrue(UpdateSources.pickHost(list, beta = true, installedCode = 1, abis = arm)!!.prerelease)
    }

    @Test
    fun `a file without a proper checksum, a bad tag or a bad name is never offered`() {
        assertNull(UpdateSources.pickHost(listOf(release("v1.0.1", sha = "nothex")), beta = false, installedCode = 1, abis = arm))
        assertNull(UpdateSources.pickHost(listOf(release("v1.0.1", sha = "a".repeat(63))), beta = false, installedCode = 1, abis = arm))
        assertNull(UpdateSources.pickHost(listOf(release("latest")), beta = false, installedCode = 1, abis = arm))
        val odd = HostRelease("v1.0.1", assets = listOf(HostAsset("../halko-1.0.1.apk", 1, sum)))
        assertNull(UpdateSources.pickHost(listOf(odd), beta = false, installedCode = 1, abis = arm))
        // An upper-case checksum is accepted and kept in lower case.
        assertEquals(sum, UpdateSources.pickHost(listOf(release("v1.0.1", sha = sum.uppercase())), beta = false, installedCode = 1, abis = arm)?.sha256)
    }

    @Test
    fun `the device's own processor build is preferred and notes are cut to a limit`() {
        val picked = UpdateSources.pickHost(listOf(release("v1.0.1", notes = "x".repeat(10_000))), beta = false, installedCode = 1, abis = arm)!!
        assertEquals("https://dl.halko.tv/v1.0.1/halko-1.0.1-arm64-v8a.apk", picked.apkUrl)
        assertEquals(UpdateSources.MAX_NOTES_CHARS, picked.notes.length)
    }

    // Two sources

    @Test
    fun `the newer of two offers wins`() {
        assertEquals("0.8.0-beta.13", UpdateSources.newest(offer("0.8.0-beta.12", true), offer("0.8.0-beta.13", true))?.version)
        assertEquals("0.8.0-beta.13", UpdateSources.newest(offer("0.8.0-beta.13", true), offer("0.8.0-beta.12", true))?.version)
        assertEquals("0.8.0-beta.12", UpdateSources.newest(null, offer("0.8.0-beta.12", true))?.version)
        assertNull(UpdateSources.newest(null, null))
    }

    @Test
    fun `on a tie halko dot tv leads and the other is kept for the download`() {
        val host = offer("0.8.0-beta.13", true)
        val github = AvailableUpdate("0.8.0-beta.13", "", true, "https://github.com/x/halko.apk", 1, "https://github.com/x/halko.apk.sha256")
        val chosen = UpdateSources.newest(host, github)!!
        assertEquals(host.apkUrl, chosen.apkUrl)
        assertSame(github, chosen.fallback)
    }

    @Test
    fun `a stale list can't hide an update the other source has`() {
        // halko.tv answers "nothing newer" (an old list), GitHub has the fix.
        val result = UpdateSources.combine(Result.success(null), Result.success(offer("0.8.1")))
        assertEquals("0.8.1", result.getOrThrow()?.version)
    }

    @Test
    fun `one source failing is not an error, both failing is`() {
        val down = Result.failure<AvailableUpdate?>(IllegalStateException("down"))
        assertEquals("0.8.1", UpdateSources.combine(down, Result.success(offer("0.8.1"))).getOrThrow()?.version)
        assertEquals("0.8.1", UpdateSources.combine(Result.success(offer("0.8.1")), down).getOrThrow()?.version)
        assertNull(UpdateSources.combine(down, Result.success(null)).getOrThrow())
        val both = UpdateSources.combine(down, Result.failure(IllegalStateException("also down")))
        assertTrue(both.isFailure)
        val message = both.exceptionOrNull()!!.message!!
        assertTrue(message, "down" in message && "also down" in message)
    }

    @Test
    fun `a bad checksum on this device's own build never becomes an offer of another file`() {
        val split = HostRelease(
            "v1.0.1",
            assets = listOf(HostAsset("halko-1.0.1.apk", 100, sum), HostAsset("halko-1.0.1-arm64-v8a.apk", 60, "")),
        )
        assertNull(UpdateSources.pickHost(listOf(split), beta = false, installedCode = 1, abis = arm))
    }

    // Addresses

    @Test
    fun `downloads start only at halko dot tv or GitHub, over https`() {
        assertTrue(UpdateSources.downloadAllowed("https://dl.halko.tv/v1.0.0/halko-1.0.0.apk".toHttpUrl()))
        assertTrue(UpdateSources.downloadAllowed("https://github.com/halko-app/halko-android/releases/download/v1/halko.apk".toHttpUrl()))
        assertTrue(UpdateSources.downloadAllowed("https://release-assets.githubusercontent.com/x".toHttpUrl()))
        listOf(
            "http://dl.halko.tv/v1.0.0/halko-1.0.0.apk",
            "https://evil.example/halko.apk",
            "https://dl.halko.tv.evil.example/halko.apk",
            "https://evilgithubusercontent.com/halko.apk",
            "https://github.com.evil.example/halko.apk",
        ).forEach { assertFalse(it, UpdateSources.downloadAllowed(it.toHttpUrl())) }
    }

    @Test
    fun `a redirect goes only to https on GitHub's storage, and never from halko dot tv`() {
        val github = "https://github.com/halko-app/halko-android/releases/download/v1/halko.apk".toHttpUrl()
        val host = "https://dl.halko.tv/v1/halko.apk".toHttpUrl()
        assertTrue(UpdateSources.redirectAllowed(github, "https://objects.githubusercontent.com/x".toHttpUrl()))
        assertFalse(UpdateSources.redirectAllowed(github, "http://objects.githubusercontent.com/x".toHttpUrl()))
        assertFalse(UpdateSources.redirectAllowed(github, "https://evil.example/x".toHttpUrl()))
        assertFalse(UpdateSources.redirectAllowed(host, "https://objects.githubusercontent.com/x".toHttpUrl()))
        assertFalse(UpdateSources.redirectAllowed(host, "https://dl.halko.tv/other".toHttpUrl()))
    }

    private fun client(answer: (okhttp3.Request) -> Response) = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(Interceptor { chain -> answer(chain.request()) })
        .build()

    private fun reply(request: okhttp3.Request, code: Int, location: String? = null, body: String = "") =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("x")
            .apply { location?.let { header("Location", it) } }
            .body(body.toResponseBody()).build()

    @Test
    fun `open follows GitHub's own redirect and stops at any other`() {
        val good = client { r ->
            if (r.url.host == "github.com") reply(r, 302, "https://release-assets.githubusercontent.com/file") else reply(r, 200, body = "apk")
        }
        Updater.open(good, "https://github.com/halko-app/halko-android/releases/download/v1/halko.apk").use {
            assertEquals(200, it.code)
            assertEquals("release-assets.githubusercontent.com", it.request.url.host)
        }
        val plain = client { r -> reply(r, 302, "http://objects.githubusercontent.com/file") }
        assertThrows(IllegalStateException::class.java) { Updater.open(plain, "https://github.com/a/b/releases/download/v1/halko.apk") }
        val elsewhere = client { r -> reply(r, 302, "https://evil.example/file") }
        assertThrows(IllegalStateException::class.java) { Updater.open(elsewhere, "https://github.com/a/b/releases/download/v1/halko.apk") }
    }

    @Test
    fun `open never follows a redirect from halko dot tv, and gives up on a loop`() {
        val moved = client { r -> reply(r, 302, "https://objects.githubusercontent.com/file") }
        assertThrows(IllegalStateException::class.java) { Updater.open(moved, "https://dl.halko.tv/v1.0.0/halko-1.0.0.apk") }
        val loop = client { r -> reply(r, 302, "https://objects.githubusercontent.com/again") }
        assertThrows(IllegalStateException::class.java) { Updater.open(loop, "https://github.com/a/b/releases/download/v1/halko.apk") }
        assertThrows(IllegalStateException::class.java) { Updater.open(client { r -> reply(r, 200) }, "https://evil.example/halko.apk") }
        assertThrows(IllegalStateException::class.java) { Updater.open(client { r -> reply(r, 200) }, "http://dl.halko.tv/halko.apk") }
    }

    @Test
    fun `an answer larger than the limit is refused`() {
        assertEquals("ok", Updater.readLimited("ok".toResponseBody(), 10))
        assertEquals("1234567890", Updater.readLimited("1234567890".toResponseBody(), 10))
        assertThrows(IllegalStateException::class.java) { Updater.readLimited("12345678901".toResponseBody(), 10) }
    }

    // The downloaded file

    private val ours = listOf("1".repeat(64))
    private val installed = ApkFacts("tv.halko.app", "0.8.0-beta.12", 80012, ours)
    private val offered = offer("0.8.0-beta.13", pre = true)
    private val good = ApkFacts("tv.halko.app", "0.8.0-beta.13", 80013, ours)

    @Test
    fun `the file that was offered, signed by the installed app's key, is accepted`() {
        assertNull(UpdateSources.refusal(good, installed, offered, betaChannel = true))
        // A certificate that can't be read leaves the decision to Android.
        assertNull(UpdateSources.refusal(good.copy(signers = null), installed, offered, betaChannel = true))
        assertNull(UpdateSources.refusal(good, installed.copy(signers = null), offered, betaChannel = true))
    }

    @Test
    fun `a file that isn't the offer, isn't newer, or is signed by another key is refused`() {
        assertNotNull(UpdateSources.refusal(null, installed, offered, betaChannel = true))
        assertNotNull(UpdateSources.refusal(good.copy(packageName = "com.example.other"), installed, offered, betaChannel = true))
        assertNotNull(UpdateSources.refusal(good.copy(versionName = "0.8.0-beta.11"), installed, offered, betaChannel = true))
        assertNotNull(UpdateSources.refusal(good.copy(versionCode = 80012), installed, offered, betaChannel = true))
        assertNotNull(UpdateSources.refusal(good.copy(signers = listOf("2".repeat(64))), installed, offered, betaChannel = true))
        assertNotNull(UpdateSources.refusal(good.copy(signers = ours + "2".repeat(64)), installed, offered, betaChannel = true))
    }

    @Test
    fun `a beta is refused on the stable channel, whatever the offer says`() {
        assertNotNull(UpdateSources.refusal(good, installed, offered, betaChannel = false))
        // The list called it stable; the file's own version says beta.
        assertNotNull(UpdateSources.refusal(good, installed, offered.copy(prerelease = false), betaChannel = false))
        val stable = offer("0.8.0")
        assertNull(UpdateSources.refusal(good.copy(versionName = "0.8.0", versionCode = 80099), installed, stable, betaChannel = false))
    }
}
