// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.SourceConfig

class SignInsTest {
    private fun config(id: String, token: String?) =
        SourceConfig(SourceId(id), "silo", "Den", token?.let { mapOf("refreshToken" to it) }.orEmpty())

    @Test
    fun `a sign-in another entry uses is left alone`() {
        assertTrue(SignIns.shared(config("a", "t1"), listOf(config("b", "t1"))))
        assertFalse(SignIns.shared(config("a", "t1"), listOf(config("b", "t2"), config("c", null))))
        assertFalse(SignIns.shared(config("a", null), listOf(config("b", null))))
    }

    @Test
    fun `an access token another entry uses is left alone too`() {
        fun jellyfin(id: String, token: String) = SourceConfig(SourceId(id), "jellyfin", "Den", mapOf("token" to token))
        assertTrue(SignIns.shared(jellyfin("a", "t1"), listOf(jellyfin("b", "t1"))))
        assertFalse(SignIns.shared(jellyfin("a", "t1"), listOf(jellyfin("b", "t2"))))
    }
}
