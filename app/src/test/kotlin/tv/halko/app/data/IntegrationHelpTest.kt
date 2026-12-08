// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.provider.SetupHelp

class IntegrationHelpTest {
    @Test
    fun `trackers say up front that they take some setting up, and where to start`() {
        for (help in listOf(IntegrationHelp.TRAKT, IntegrationHelp.SIMKL)) {
            assertTrue(help.intro.orEmpty().contains("set it up once yourself"))
            assertNotNull(help.link)
            assertNotNull(help.linkLabel)
        }
    }

    @Test
    fun `the web configuration gets the intro with the steps`() {
        val json = Json.encodeToString(SetupHelp.serializer(), IntegrationHelp.TRAKT)
        assertEquals(IntegrationHelp.TRAKT, Json.decodeFromString(SetupHelp.serializer(), json))
        assertTrue(json.contains("\"intro\""))
    }
}
