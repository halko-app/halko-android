// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.sources

import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.SourceConfig

/** A server a sign-in found. [added] when Halko already has it. */
data class ServerOffer(val config: SourceConfig, val detail: String, val added: Boolean)

/** Which of a sign-in's servers to add. None is picked for the viewer. */
object ServerOffers {
    fun of(found: List<SourceConfig>, existing: Set<SourceId>, about: (SourceConfig) -> String): List<ServerOffer> =
        found.map { ServerOffer(it, about(it), it.id in existing) }

    /** Worth asking: more than one server, and at least one Halko doesn't have. */
    fun needsChoice(offers: List<ServerOffer>): Boolean = offers.size > 1 && offers.any { !it.added }

    /** The ones to save: those [picked] (by source id), and those already added so they take the new sign-in. */
    fun chosen(offers: List<ServerOffer>, picked: Set<String>): List<SourceConfig> =
        offers.filter { it.added || it.config.id.value in picked }.map { it.config }
}
