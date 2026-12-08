// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** A streaming service's own colour for its chip, and the text colour that reads on it. */
class ServiceLook(val container: Color, val content: Color)

/**
 * The colour a service's chip takes when service logos are off: the service's own, so a chip reads as that service at a
 * glance. Matched on TMDB's name, case ignored; null for a service without one here, which keeps the plain chip. Text
 * keeps at least 4.5 to 1 on each colour (a test checks it): when a colour fails with one text colour, change the text
 * colour, never the service's colour.
 */
fun serviceLook(name: String): ServiceLook? {
    val n = name.lowercase()
    // A key starting with "=" is the whole name ("Max" but not "Cinemax"); any other is found anywhere in it.
    return SERVICE_LOOKS.firstOrNull { (keys, _) -> keys.any { k -> if (k.startsWith("=")) n.trim() == k.drop(1) else k in n } }?.second
}

private val White = Color.White
private val Black = Color.Black

/** Checked in order, so "disney" catches "Disney Plus" and a longer name comes before a shorter one it contains. */
internal val SERVICE_LOOKS: List<Pair<List<String>, ServiceLook>> = listOf(
    listOf("netflix") to ServiceLook(Color(0xFFB20710), White),
    listOf("hulu") to ServiceLook(Color(0xFF1CE783), Black),
    listOf("disney") to ServiceLook(Color(0xFF113CCF), White),
    listOf("prime video", "amazon") to ServiceLook(Color(0xFF00A8E1), Black),
    listOf("apple tv") to ServiceLook(Color(0xFF2C2C2E), White),
    listOf("paramount") to ServiceLook(Color(0xFF0064FF), White),
    listOf("peacock") to ServiceLook(Color(0xFFF2B600), Black),
    listOf("youtube") to ServiceLook(Color(0xFFCC0000), White),
    listOf("hbo max", "=max") to ServiceLook(Color(0xFF002BE7), White),
    listOf("=stan") to ServiceLook(Color(0xFF0072CE), White),
    listOf("binge") to ServiceLook(Color(0xFF5A2D82), White),
    listOf("foxtel") to ServiceLook(Color(0xFFF26522), Black),
    listOf("kayo") to ServiceLook(Color(0xFF00E5A0), Black),
    listOf("crave") to ServiceLook(Color(0xFF1B5BC8), White),
    listOf("now tv", "=now") to ServiceLook(Color(0xFF00818A), White),
    listOf("crunchyroll") to ServiceLook(Color(0xFFF47521), Black),
    listOf("britbox") to ServiceLook(Color(0xFF1D1D82), White),
    listOf("mubi") to ServiceLook(Color(0xFF001489), White),
)

/** A service's logo as TMDB supplies it, unaltered, at [size]: before its name on chips and "Watch on" buttons. */
@androidx.compose.runtime.Composable
fun ServiceLogo(url: String?, size: androidx.compose.ui.unit.Dp, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    if (url == null) return
    coil3.compose.AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
        modifier = modifier
            .then(androidx.compose.ui.Modifier.size(size))
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp)),
    )
}
