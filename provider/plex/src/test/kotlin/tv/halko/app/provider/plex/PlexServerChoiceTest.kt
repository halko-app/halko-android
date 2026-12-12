// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import org.junit.Assert.assertEquals
import org.junit.Test

class PlexServerChoiceTest {
    private fun config(owned: Boolean) =
        PlexAuth.configFor(PlexResource(name = "Den", clientIdentifier = "abc", provides = "server", owned = owned, accessToken = "shared".takeIf { !owned }), "TOKEN")

    @Test
    fun saysWhoseEachServerIs() {
        assertEquals("Your server", PlexAuth.describe(config(owned = true)))
        assertEquals("Shared with you", PlexAuth.describe(config(owned = false)))
    }
}
