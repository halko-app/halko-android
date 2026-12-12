// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.discover

import kotlinx.serialization.json.JsonObject

/** How a service carries a title. Renting and buying are never offers: they stay information on Discover. */
enum class OfferKind { FREE, ADS, SUBSCRIPTION }

/** A provider TMDB lists for a title in one country. */
data class ProviderEntry(val id: Int, val name: String)

/** One country's entry in TMDB's watch providers for a title (the data is JustWatch's). */
data class RegionProviders(
    /** TMDB's where-to-watch page for the title in this country. */
    val link: String? = null,
    val flatrate: List<ProviderEntry> = emptyList(),
    val free: List<ProviderEntry> = emptyList(),
    val ads: List<ProviderEntry> = emptyList(),
    val rent: List<ProviderEntry> = emptyList(),
    val buy: List<ProviderEntry> = emptyList(),
)

/** TMDB's watch providers for one title: every country comes in the one reply. */
data class WatchProviders(val regions: Map<String, RegionProviders>) {
    companion object {
        val NONE = WatchProviders(emptyMap())
    }
}

/**
 * One of the viewer's services carrying a title: [region] is the country whose catalogue was read, [link] TMDB's
 * where-to-watch page there.
 */
data class ServiceOffer(val service: StreamingService, val kind: OfferKind, val region: String, val link: String?)

/** The `results` object of a watch providers reply (or of `watch/providers` appended to a title's details). */
fun parseWatchProviders(results: JsonObject?): WatchProviders {
    if (results == null) return WatchProviders.NONE
    val regions = results.mapNotNull { (country, value) ->
        val entry = runCatching { TmdbJson.decodeFromJsonElement(TmdbRegionProviders.serializer(), value) }.getOrNull()
            ?: return@mapNotNull null
        fun List<TmdbProvider>.plain() = map { ProviderEntry(it.id, it.name) }
        country to RegionProviders(
            link = entry.link,
            flatrate = entry.flatrate.plain(),
            free = entry.free.plain(),
            ads = entry.ads.plain(),
            rent = entry.rent.plain(),
            buy = entry.buy.plain(),
        )
    }.toMap()
    return WatchProviders(regions)
}

/**
 * The viewer's own services that carry a title, in the viewer's order (never TMDB's). Each service is read in its own
 * catalogue: [StreamingService.region] for one from another country, [country] otherwise. A plan or an old name
 * counts as its service ("Netflix basic with Ads" is Netflix). Free beats with-ads beats subscription; renting and
 * buying are left out.
 */
fun offersFor(reply: WatchProviders, myServices: List<StreamingService>, country: String): List<ServiceOffer> {
    val seen = HashSet<String>()
    return myServices.mapNotNull { service ->
        val key = TmdbClient.serviceKey(service.name, service.id)
        if (!seen.add(key)) return@mapNotNull null
        val region = service.region ?: country
        val entry = reply.regions[region] ?: return@mapNotNull null
        fun List<ProviderEntry>.has() = any { it.id == service.id || TmdbClient.serviceKey(it.name, it.id) == key }
        val kind = when {
            entry.free.has() -> OfferKind.FREE
            entry.ads.has() -> OfferKind.ADS
            entry.flatrate.has() -> OfferKind.SUBSCRIPTION
            else -> return@mapNotNull null
        }
        ServiceOffer(service, kind, region, entry.link)
    }
}
