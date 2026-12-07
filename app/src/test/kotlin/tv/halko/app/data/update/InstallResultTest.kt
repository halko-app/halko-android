// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.update

import android.content.pm.PackageInstaller
import org.junit.Assert.assertEquals
import org.junit.Test

class InstallResultTest {

    private val update = AvailableUpdate("0.8.0-beta.5", "", true, "https://example.com/halko.apk", 1, "https://example.com/halko.apk.sha256")
    private val installing = UpdateState.Installing(update)

    @Test
    fun `cancelling in Android's dialog offers the update again`() {
        assertEquals(UpdateState.Available(update), afterInstall(installing, PackageInstaller.STATUS_FAILURE_ABORTED))
    }

    @Test
    fun `a failed install says so`() {
        assertEquals(
            UpdateState.Failed("There isn't enough space to install the update."),
            afterInstall(installing, PackageInstaller.STATUS_FAILURE_STORAGE),
        )
        assertEquals(
            UpdateState.Failed("The update couldn't be installed."),
            afterInstall(installing, PackageInstaller.STATUS_FAILURE_CONFLICT),
        )
    }

    @Test
    fun `success and a state that isn't installing are left alone`() {
        assertEquals(installing, afterInstall(installing, PackageInstaller.STATUS_SUCCESS))
        assertEquals(UpdateState.UpToDate, afterInstall(UpdateState.UpToDate, PackageInstaller.STATUS_FAILURE))
    }
}
