// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.setup

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.ServerReach
import tv.halko.app.data.iptv.PlaylistStatus
import tv.halko.app.player.AudioPassthrough
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.HdrFormats
import tv.halko.app.provider.HdrSupport
import tv.halko.app.provider.MediaSource
import tv.halko.app.core.model.Page
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession
import tv.halko.app.provider.ProviderException
import java.net.ConnectException
import java.net.SocketTimeoutException

class SetupCheckTest {
    private val den = SourceId("den")

    private inner class Server(private val answer: suspend () -> List<Library>) : MediaSource {
        override val id = den
        override val capabilities = emptySet<MediaSource.Capability>()
        override suspend fun libraries() = answer()
        override suspend fun browse(library: MediaRef, query: BrowseQuery, cursor: String?): Page<MediaItem> = error("unused")
        override suspend fun item(ref: MediaRef): MediaItem = error("unused")
        override suspend fun children(ref: MediaRef): List<MediaItem> = error("unused")
        override suspend fun startPlayback(ref: MediaRef, request: PlaybackRequest): PlaybackSession = error("unused")
    }

    private suspend fun ask(reach: ServerReach = ServerReach(), answer: suspend () -> List<Library>) = SetupCheck.ask(Server(answer), reach)

    private val films = Library(MediaRef(den, "1"), "Films", MediaType.MOVIE)

    @Test
    fun `a server that answers is working, and no longer offline`() = runTest {
        val reach = ServerReach().apply { failed(den, ConnectException()) }
        assertEquals(ServerCheck.Working(1), ask(reach) { listOf(films) })
        assertTrue(reach.offline.value.isEmpty())
    }

    @Test
    fun `a server that can't be reached is offline, for the rest of the app too`() = runTest {
        val reach = ServerReach()
        assertEquals(ServerCheck.Offline, ask(reach) { throw ConnectException("refused") })
        assertEquals(setOf(den), reach.offline.value)
    }

    @Test
    fun `a server that takes too long isn't answering`() = runTest {
        assertEquals(ServerCheck.NotAnswering, ask { awaitCancellation() })
        assertEquals(ServerCheck.NotAnswering, ask { withTimeout(10) { awaitCancellation() } })
        assertEquals(ServerCheck.NotAnswering, ask { throw SocketTimeoutException("Read timed out") })
    }

    @Test
    fun `a refusal is in Halko's words, never the server's`() = runTest {
        assertEquals(ServerCheck.Refused("Sign in again."), ask { throw ProviderException("Sign in again.") })
        assertEquals(ServerCheck.Refused("The server answered with an error."), ask { throw IllegalStateException("<html>") })
    }

    @Test
    fun `playlists say when they were last updated, and what went wrong`() {
        fun words(status: PlaylistStatus?) = SetupCheck.words(status) { "2 hours ago" }
        assertEquals(CheckWords("Updated", "Channels and guide updated 2 hours ago"), words(PlaylistStatus(lastRefreshEpochMs = 1)))
        assertEquals(CheckWords("Updating…"), words(PlaylistStatus(refreshing = true, error = "x")))
        assertEquals(
            CheckWords("Needs a look", "The playlist couldn't be downloaded. Channels and guide updated 2 hours ago.", failed = true),
            words(PlaylistStatus(error = "The playlist couldn't be downloaded", lastRefreshEpochMs = 1)),
        )
        assertEquals("Not updated yet", words(PlaylistStatus()).value)
        assertNull(words(null).detail)
    }

    @Test
    fun `the summary counts what failed`() {
        val ok = ServerCheck.Working(3)
        val bad = CheckWords("Needs a look", failed = true)
        assertEquals("Nothing wrong found", SetupCheck.summary(listOf(ok), emptyList()))
        assertEquals("1 thing needs a look", SetupCheck.summary(listOf(ok, ServerCheck.Offline), emptyList()))
        assertEquals("2 things need a look", SetupCheck.summary(listOf(ServerCheck.Offline), listOf(bad)))
        assertEquals("Checking…", SetupCheck.summary(listOf(ServerCheck.Checking, ServerCheck.Offline), emptyList()))
        assertEquals("No servers or playlists yet", SetupCheck.summary(emptyList(), emptyList()))
    }

    private val facts = DeviceFacts(
        screen = DeviceFacts.Screen(3840, 2160, 60),
        hdr = HdrSupport(decoders = HdrFormats(hdr10 = true, hlg = true, dolbyVision = mapOf(8 to 6)), display = HdrFormats(hdr10 = true, dolbyVision = mapOf(8 to 0))),
        video = setOf("hevc", "h264", "vp9"),
        eightBitOnly = setOf("vp9"),
        passthrough = setOf("eac3", "ac3"),
        passthroughMode = AudioPassthrough.AUTO,
    )

    @Test
    fun `the device's own words`() {
        assertEquals("3840 × 2160, up to 60 Hz", SetupCheck.screen(facts).value)
        assertEquals("Dolby Vision, HDR10", SetupCheck.hdr(facts).value)
        assertEquals("H.264, HEVC, VP9 (8-bit only)", SetupCheck.video(facts).value)
        assertEquals("Dolby Digital, Dolby Digital Plus", SetupCheck.passthrough(facts).value)
        assertEquals("Doesn't say", SetupCheck.screen(facts.copy(screen = null)).value)
    }

    @Test
    fun `no HDR says which side lacks it`() {
        fun detail(decoders: HdrFormats, display: HdrFormats) = SetupCheck.hdr(facts.copy(hdr = HdrSupport(decoders, display))).also { assertEquals("None", it.value) }.detail
        val has = HdrFormats(hdr10 = true)
        assertTrue(detail(has, HdrFormats())!!.contains("the screen doesn't show it"))
        assertTrue(detail(HdrFormats(), has)!!.contains("doesn't decode it"))
        assertNull(detail(HdrFormats(), HdrFormats()))
        assertEquals("Doesn't say", SetupCheck.hdr(facts.copy(hdr = null)).value)
    }

    @Test
    fun `passthrough says whose choice it is`() {
        assertEquals("Off", SetupCheck.passthrough(facts.copy(passthroughMode = AudioPassthrough.OFF, passthrough = emptySet())).value)
        assertEquals("None", SetupCheck.passthrough(facts.copy(passthrough = emptySet())).value)
        assertTrue(SetupCheck.passthrough(facts.copy(passthroughMode = AudioPassthrough.ON)).detail!!.contains("Settings › Playback"))
    }
}
