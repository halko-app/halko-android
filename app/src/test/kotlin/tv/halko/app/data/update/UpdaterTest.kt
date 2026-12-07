// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    @Test
    fun versionsOrderLikeSemver() {
        assertTrue(Updater.versionCode("1.2.3") > Updater.versionCode("1.2.3-beta.4"))
        assertTrue(Updater.versionCode("1.2.3-beta.5") > Updater.versionCode("1.2.3-beta.4"))
        assertTrue(Updater.versionCode("1.3.0-beta.1") > Updater.versionCode("1.2.9"))
        assertTrue(Updater.versionCode("0.1.0") > Updater.versionCode("0.1.0-dev"))
        assertEquals(1_020_399L, Updater.versionCode("v1.2.3"))
    }

    private fun release(tag: String, pre: Boolean = false, apk: Boolean = true) = GhRelease(
        tag = tag,
        prerelease = pre,
        assets = if (apk) listOf(GhAsset("halko-${tag.removePrefix("v")}.apk", "https://x/$tag.apk"), GhAsset("halko-${tag.removePrefix("v")}.apk.sha256", "https://x/$tag.sha")) else emptyList(),
    )

    @Test
    fun stableChannelSkipsBetas() {
        val releases = listOf(release("v1.1.0-beta.1", pre = true), release("v1.0.1"), release("v1.0.0"))
        val installed = Updater.versionCode("1.0.0")
        assertEquals("1.0.1", Updater.pick(releases, beta = false, installedCode = installed)?.version)
        assertEquals("1.1.0-beta.1", Updater.pick(releases, beta = true, installedCode = installed)?.version)
        assertEquals("https://x/v1.0.1.sha", Updater.pick(releases, beta = false, installedCode = installed)?.checksumUrl)
    }

    @Test
    fun nothingWhenUpToDateOrNoApk() {
        assertNull(Updater.pick(listOf(release("v1.0.0")), beta = false, installedCode = Updater.versionCode("1.0.0")))
        assertNull(Updater.pick(listOf(release("v2.0.0", apk = false)), beta = false, installedCode = 1))
    }

    @Test
    fun `a release whose APK has no checksum file is never offered`() {
        val unsigned = GhRelease(tag = "v1.0.2", prerelease = false, assets = listOf(GhAsset("halko-1.0.2.apk", "https://x/v1.0.2.apk")))
        val installed = Updater.versionCode("1.0.0")
        assertNull(Updater.pick(listOf(unsigned), beta = false, installedCode = installed))
        // The newest release that can be checked is offered instead.
        assertEquals("1.0.1", Updater.pick(listOf(unsigned, release("v1.0.1")), beta = false, installedCode = installed)?.version)
    }

    @Test
    fun `a checksum file is read as 64 hex digits, with or without the file name after it`() {
        val sum = "16fc0e18145cf79c85bbb5af74c49ffac15049fcb0a665f82ae799d1aaaf5918"
        assertEquals(sum, Updater.expectedSum("$sum  halko-0.8.0-beta.5.apk\n"))
        assertEquals(sum, Updater.expectedSum(sum.uppercase()))
        assertNull(Updater.expectedSum(""))
        assertNull(Updater.expectedSum("<html>Not Found</html>"))
        assertNull(Updater.expectedSum(sum.dropLast(1)))
    }

    private fun asset(name: String) = GhAsset(name, "https://x/$name")

    @Test
    fun `picks the build for the device's processor`() {
        val assets = listOf(
            asset("halko-1.0.0.apk"),
            asset("halko-1.0.0-arm64-v8a.apk"),
            asset("halko-1.0.0-armeabi-v7a.apk"),
        )
        assertEquals("halko-1.0.0-arm64-v8a.apk", Updater.apkFor(assets, listOf("arm64-v8a", "armeabi-v7a", "armeabi"))?.name)
        // Many TV boxes run 32-bit Android on 64-bit chips and only list 32-bit ABIs.
        assertEquals("halko-1.0.0-armeabi-v7a.apk", Updater.apkFor(assets, listOf("armeabi-v7a", "armeabi"))?.name)
        // The universal APK holds the same processor types as the split ones: a device none of them suits (an x86_64
        // one without ARM translation, now that x86_64 isn't built) is offered nothing rather than an APK that won't install.
        assertNull(Updater.apkFor(assets, listOf("x86_64", "x86")))
        // A Chromebook that translates ARM lists the ARM types too, and gets an ARM build.
        assertEquals("halko-1.0.0-arm64-v8a.apk", Updater.apkFor(assets, listOf("x86_64", "x86", "arm64-v8a", "armeabi-v7a"))?.name)
    }

    @Test
    fun `releases without split builds still update`() {
        assertEquals("halko-0.2.0.apk", Updater.apkFor(listOf(asset("halko-0.2.0.apk"), asset("halko-0.2.0.apk.sha256")), listOf("arm64-v8a"))?.name)
        assertNull(Updater.apkFor(listOf(asset("halko-1.0.0-x86_64.apk")), listOf("arm64-v8a")))
        // Releases from before the split builds have only the universal APK, whatever the processor.
        assertEquals("halko-0.2.0.apk", Updater.apkFor(listOf(asset("halko-0.2.0.apk")), listOf("x86_64"))?.name)
    }

    @Test
    fun onlyThisAppIsInstalledAsAnUpdate() {
        assertNull(Updater.notThisApp(own = "tv.halko.app", downloaded = "tv.halko.app"))
        // Another app offered as the update, or a file Android can't read as an app: refused, with a reason.
        assertTrue(Updater.notThisApp(own = "tv.halko.app", downloaded = "com.example.other")!!.isNotBlank())
        assertTrue(Updater.notThisApp(own = "tv.halko.app", downloaded = null)!!.isNotBlank())
    }
}
