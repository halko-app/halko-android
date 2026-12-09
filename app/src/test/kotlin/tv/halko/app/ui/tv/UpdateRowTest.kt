// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import tv.halko.app.data.update.AvailableUpdate
import tv.halko.app.data.update.UpdateState

class UpdateRowTest {
    private val found = AvailableUpdate(
        version = "0.8.0-beta.12",
        notes = "",
        prerelease = true,
        apkUrl = "https://example.com/halko.apk",
        apkSize = 1L,
        checksumUrl = "https://example.com/halko.apk.sha256",
    )

    private fun row(state: UpdateState) = updateRow(state, onCheck = {}, onInstall = {}, onOpenPermission = {})

    @Test fun theRowKeepsItsKeyInEveryState() {
        // The list tells rows apart by key. When a check found an update the row's title changed, its key with it, the focused
        // row was dropped and focus fell to the next row down.
        val states = listOf(
            UpdateState.Idle,
            UpdateState.Checking,
            UpdateState.UpToDate,
            UpdateState.Available(found),
            UpdateState.Downloading(found, 0.4f),
            UpdateState.NeedsPermission(found),
            UpdateState.Installing(found),
            UpdateState.Failed("No connection"),
        )
        states.forEach { assertEquals(UPDATE_ROW_KEY, row(it).key) }
    }

    @Test fun theTitleStillSaysWhatWasFound() {
        assertEquals("Updates", row(UpdateState.Checking).title)
        assertEquals("Halko 0.8.0-beta.12 (beta)", row(UpdateState.Available(found)).title)
        assertNotEquals(row(UpdateState.Checking).title, row(UpdateState.Available(found)).title)
    }
}
