// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import tv.halko.app.discover.ServiceOffer
import tv.halko.app.discover.StreamingService

/**
 * One of the viewer's services carrying a title, as a title page or menu shows it. [canOpen]: Halko may open its app
 * on this device; otherwise it is information only ("On <service>"). [installed]: its app is there to open.
 */
data class WatchOnOption(val offer: ServiceOffer, val app: ServiceApp?, val canOpen: Boolean, val installed: Boolean) {
    val name: String get() = offer.service.name
    val infoOnly: Boolean get() = !canOpen
}

/**
 * The rules for "Watch on <service>". The viewer's servers always come first: a service is never the main action
 * while a server has the title, and never a menu entry ahead of a server.
 */
object WatchOn {
    /** Offers show only with a TMDB key and once the viewer has chosen their services themselves ([chosen] non-null). */
    fun applies(hasKey: Boolean, chosen: List<StreamingService>?): Boolean = hasKey && !chosen.isNullOrEmpty()

    /**
     * [offers] (already in the viewer's order) as a title page lists them: apps that are installed first, then ones
     * that aren't, then services Halko can't open here; the viewer's order within each. [hideMissing] (a setting)
     * leaves out services whose app isn't installed.
     */
    fun options(
        offers: List<ServiceOffer>,
        tv: Boolean,
        installed: (ServiceApp) -> Boolean,
        hideMissing: Boolean = false,
        appFor: (String) -> ServiceApp? = ServiceApps::forService,
    ): List<WatchOnOption> = offers.map { offer ->
        val app = appFor(offer.service.name)
        val canOpen = ServiceApps.enabledOn(app, tv)
        WatchOnOption(offer, app, canOpen, installed = canOpen && installed(app!!))
    }.filterNot { hideMissing && it.canOpen && !it.installed }
        .sortedBy { if (it.installed) 0 else if (it.canOpen) 1 else 2 }

    /** What a menu offers: only services it can open straight away. A menu is for acting, not explaining. */
    /**
     * The services "Available on" lists: only those Halko can play the title in on this device (its app is checked
     * here and installed). Information-only services and missing apps are left out.
     */
    fun playable(options: List<WatchOnOption>): List<WatchOnOption> = options.filter { it.canOpen && it.installed }

    fun forMenu(options: List<WatchOnOption>): List<WatchOnOption> = options.filter { it.canOpen && it.installed }

    /** The title page's main action for a title no server has: the first service Halko can open here. */
    fun main(options: List<WatchOnOption>, onServer: Boolean): WatchOnOption? =
        if (onServer) null else options.firstOrNull { it.canOpen }
}

/**
 * "My services" as last chosen by the viewer, one per line: "id|region|name" (the region empty for the viewer's own
 * country). Kept beside the saved choice so a title page needs no list of services from TMDB.
 */
internal fun encodeMyServices(services: List<StreamingService>): String =
    services.joinToString("\n") { "${it.id}|${it.region.orEmpty()}|${it.name.replace('\n', ' ')}" }

internal fun decodeMyServices(saved: String): List<StreamingService> = saved.lines().mapNotNull { line ->
    val parts = line.split('|', limit = 3)
    if (parts.size < 3) return@mapNotNull null
    val id = parts[0].toIntOrNull() ?: return@mapNotNull null
    StreamingService(id, parts[2], logo = null, region = parts[1].ifEmpty { null })
}
