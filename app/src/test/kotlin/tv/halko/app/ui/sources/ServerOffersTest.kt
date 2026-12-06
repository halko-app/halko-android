// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.SourceConfig

class ServerOffersTest {
    private fun server(id: String) = SourceConfig(SourceId(id), "plex", id, emptyMap())

    private fun offers(vararg found: String, existing: Set<String> = emptySet()) =
        ServerOffers.of(found.map(::server), existing.map(::SourceId).toSet()) { "About ${it.displayName}" }

    @Test
    fun `several new servers are a choice, with none picked for the viewer`() {
        val offers = offers("den", "loft")
        assertTrue(ServerOffers.needsChoice(offers))
        assertEquals(emptyList<SourceConfig>(), ServerOffers.chosen(offers, emptySet()))
        assertEquals(listOf("loft"), ServerOffers.chosen(offers, setOf("loft")).map { it.displayName })
        assertEquals("About den", offers.first().detail)
    }

    @Test
    fun `a single server is added without asking`() {
        assertFalse(ServerOffers.needsChoice(offers("den")))
    }

    @Test
    fun `servers already added stay, and take the new sign-in`() {
        val offers = offers("den", "loft", existing = setOf("den"))
        assertTrue(offers.first().added)
        assertTrue(ServerOffers.needsChoice(offers))
        assertEquals(listOf("den"), ServerOffers.chosen(offers, emptySet()).map { it.displayName })
        assertEquals(listOf("den", "loft"), ServerOffers.chosen(offers, setOf("loft")).map { it.displayName })
    }

    @Test
    fun `signing in again with nothing new asks nothing`() {
        assertFalse(ServerOffers.needsChoice(offers("den", "loft", existing = setOf("den", "loft"))))
    }
}
