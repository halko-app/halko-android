// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.data.settings.LiveSettings

class PlaylistTimesTest {
    @Test
    fun timesReadAsHoursUpToADayThenDays() = assertEquals(
        listOf("1 hour", "2 hours", "24 hours", "2 days", "7 days"),
        listOf(1, 2, 24, 48, 168).map { LiveSettingsViewModel.everyLabel(it) },
    )

    @Test
    fun aTimeTheBrowserSetsReadsAsHours() = assertEquals("30 hours", LiveSettingsViewModel.everyLabel(30))

    @Test
    fun theDefaultIsOneOfTheChoices() = assertTrue(LiveSettings().playlistUpdateHours in LiveSettingsViewModel.UPDATE_HOURS)

    @Test
    fun playlistsUpdateWhenHalkoOpensUnlessTurnedOff() = assertTrue(LiveSettings().updateOnStart)
}
