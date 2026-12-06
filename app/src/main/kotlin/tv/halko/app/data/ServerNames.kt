// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.SourceKeys
import tv.halko.app.provider.iptv.M3uKeys
import tv.halko.app.provider.iptv.M3uSourceFactory
import tv.halko.app.provider.iptv.XtreamKeys
import tv.halko.app.provider.iptv.XtreamSourceFactory
import tv.halko.app.provider.jellyfin.JellyfinSourceFactory
import tv.halko.app.provider.silo.SiloSourceFactory

/**
 * The names servers and playlists are saved under: the server's own name, else its software ("Silo", "Emby"); a
 * playlist's typed name, else its kind. Never an address. A second one of the same kind and name gets a number ("Silo 2").
 * The user can rename any of them ([SourceKeys.CUSTOM_NAME]); that name is shown instead.
 */
object ServerNames {
    /** [config]'s own default name, keeping a number it was given earlier. */
    fun defaultName(config: SourceConfig): String {
        val own = config.values[SourceKeys.SERVER_NAME]?.trim()?.takeIf { it.isNotEmpty() }
        val saved = config.displayName.trim()
        val base = when (config.factoryKind) {
            SiloSourceFactory.KIND -> own ?: "Silo"
            JellyfinSourceFactory.JELLYFIN -> own ?: "Jellyfin"
            JellyfinSourceFactory.EMBY -> own ?: "Emby"
            M3uSourceFactory.KIND -> saved.takeUnless { isAddress(it, config.values[M3uKeys.URL]) } ?: "M3U playlist"
            XtreamSourceFactory.KIND -> saved.takeUnless { isAddress(it, config.values[XtreamKeys.SERVER]) } ?: "Xtream Codes"
            else -> saved
        }
        return if (Regex("${Regex.escape(base)} \\d+").matches(saved)) saved else base
    }

    /** The name Halko made up for [config] before any number: its own or its software's; null for a typed name. */
    private fun madeUp(config: SourceConfig): String? {
        val own = config.values[SourceKeys.SERVER_NAME]?.trim()?.takeIf { it.isNotEmpty() }
        return when (config.factoryKind) {
            SiloSourceFactory.KIND -> own ?: "Silo"
            JellyfinSourceFactory.JELLYFIN -> own ?: "Jellyfin"
            JellyfinSourceFactory.EMBY -> own ?: "Emby"
            M3uSourceFactory.KIND -> "M3U playlist".takeIf { base(config.displayName.trim()) == it }
            XtreamSourceFactory.KIND -> "Xtream Codes".takeIf { base(config.displayName.trim()) == it }
            else -> null
        }
    }

    /**
     * [configs] (in their saved order) with their default names; one whose name is already taken by an earlier one
     * gets the lowest free number. Names the user chose are what's shown, so they take their place in the count.
     */
    fun named(configs: List<SourceConfig>): List<SourceConfig> {
        val saved = configs.map(::defaultName)
        // A number Halko added goes once no other server of the same kind has that name.
        val defaults = configs.mapIndexed { i, c ->
            val plain = madeUp(c)
            val needed = configs.indices.any { j ->
                j != i && custom(configs[j]) == null && configs[j].factoryKind == c.factoryKind &&
                    base(saved[j]).equals(plain, ignoreCase = true)
            }
            if (custom(c) == null && plain != null && saved[i] != plain && !needed) plain else saved[i]
        }
        // Names already numbered keep their number whatever the order: the first holder of each is reserved.
        val reserved = HashMap<String, Int>()
        configs.forEachIndexed { i, c ->
            if (custom(c) == null && defaults[i] != base(defaults[i])) reserved.putIfAbsent(key(c, defaults[i]), i)
        }
        val taken = configs.mapNotNull { c -> custom(c)?.let { key(c, it) } }.toMutableSet()
        return configs.mapIndexed { i, c ->
            if (custom(c) != null) return@mapIndexed c.copy(displayName = defaults[i])
            var name = defaults[i]
            val clash = key(c, name) in taken || reserved[key(c, name)].let { it != null && it != i }
            if (clash) {
                val stem = base(name)
                name = generateSequence(2) { it + 1 }.map { "$stem $it" }
                    .first { key(c, it) !in taken && key(c, it) !in reserved }
            }
            taken += key(c, name)
            c.copy(displayName = name)
        }
    }

    /** Names clash only within one kind of server: a Jellyfin and an Emby server may share a name. */
    private fun key(c: SourceConfig, name: String) = c.factoryKind + "\u0000" + name.lowercase()

    private fun custom(c: SourceConfig): String? = c.values[SourceKeys.CUSTOM_NAME]?.trim()?.takeIf { it.isNotEmpty() }

    /** [name] without a trailing number ("Silo 2" → "Silo"). */
    private fun base(name: String): String = name.replace(Regex(" \\d+$"), "").ifEmpty { name }

    /** Whether [name] is just the address in [url] (how unnamed playlists used to be saved). */
    private fun isAddress(name: String, url: String?): Boolean {
        if (name.isEmpty()) return true
        if (url == null) return false
        val host = runCatching { java.net.URI(url.trim()).host }.getOrNull()
        return name.equals(url.trim(), ignoreCase = true) || (host != null && name.equals(host, ignoreCase = true))
    }
}
