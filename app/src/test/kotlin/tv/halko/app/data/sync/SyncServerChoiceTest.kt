// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.silo.SiloSourceFactory

class SyncServerChoiceTest {
    private val silo = SourceConfig(SourceId("silo:den"), SiloSourceFactory.KIND, "Den", emptyMap())
    private val jellyfin = SourceConfig(SourceId("jellyfin:den"), "jellyfin", "Media box", emptyMap())

    @Test
    fun aSiloServerSyncsWithTraktAndSimklByDefaultButNotMdbList() {
        val s = SyncSettings()
        assertTrue(s.includes(silo, Tracker.TRAKT.id))
        assertTrue(s.includes(silo, Tracker.SIMKL.id))
        assertFalse(s.includes(silo, SyncServiceIds.MDBLIST))
    }

    @Test
    fun otherServersSyncWithEveryServiceByDefault() {
        val s = SyncSettings()
        assertTrue(s.includes(jellyfin, SyncServiceIds.MDBLIST))
        assertTrue(s.includes(jellyfin, Tracker.TRAKT.id))
    }

    @Test
    fun aSavedChoiceCoversEveryService() {
        val off = SyncSettings(sourceOverrides = mapOf(silo.id.value to false))
        assertFalse(off.includes(silo, Tracker.TRAKT.id))
        assertFalse(off.includes(silo, SyncServiceIds.MDBLIST))
        val on = SyncSettings(sourceOverrides = mapOf(silo.id.value to true))
        assertTrue(on.includes(silo, SyncServiceIds.MDBLIST))
        assertTrue(on.includes(silo, Tracker.SIMKL.id))
    }

    @Test
    fun theServersSwitchShowsOnWhenAConnectedServiceSyncsIt() {
        val traktOnly = SyncSettings(trackers = mapOf(Tracker.TRAKT to TrackerState(signedIn = true)))
        assertTrue(traktOnly.includes(silo))
        val mdblistOnly = SyncSettings(apiKey = "key")
        assertFalse(mdblistOnly.includes(silo))
    }

    @Test
    fun turningTheSwitchOffAndOnAgainLeavesTheDefaults() {
        val start = SyncSettings(apiKey = "key", trackers = mapOf(Tracker.TRAKT to TrackerState(signedIn = true)))
        assertTrue(start.includes(silo))
        val off = start.withServerSwitch(silo, false)
        assertFalse(off.includes(silo))
        assertFalse(off.includes(silo, Tracker.TRAKT.id))
        val back = off.withServerSwitch(silo, true)
        assertTrue(back.includes(silo))
        assertTrue(back.includes(silo, Tracker.TRAKT.id))
        assertFalse(back.includes(silo, SyncServiceIds.MDBLIST))
        assertTrue(back.sourceOverrides.isEmpty())
    }

    @Test
    fun turningTheSwitchOnWhereItsOffByDefaultTurnsItOnForEveryService() {
        val mdblistOnly = SyncSettings(apiKey = "key")
        assertFalse(mdblistOnly.includes(silo))
        val on = mdblistOnly.withServerSwitch(silo, true)
        assertTrue(on.includes(silo, SyncServiceIds.MDBLIST))
        val offAgain = on.withServerSwitch(silo, false)
        assertTrue(offAgain.sourceOverrides.isEmpty())
        assertFalse(offAgain.includes(silo, SyncServiceIds.MDBLIST))
    }
}
