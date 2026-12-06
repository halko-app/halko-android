// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.core.model

import kotlinx.serialization.Serializable

/** A film or show on a list from an online service or an uploaded export. */
@Serializable
data class ListedTitle(
    val type: MediaType,
    val ids: ExternalIds,
    val title: String? = null,
    val year: Int? = null,
)

/** One of a service's lists, before its titles are read. [ref] is the service's own path for it. */
data class ServiceListInfo(
    val ref: String,
    val name: String,
    val owner: String? = null,
    val itemCount: Int? = null,
)
