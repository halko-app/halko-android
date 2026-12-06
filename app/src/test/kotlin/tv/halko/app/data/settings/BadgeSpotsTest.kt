// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class BadgeSpotsTest {
    @Test
    fun `only moved badges are saved and they read back`() {
        val o = PosterOverlays()
            .moved(PosterBadge.HDR, BadgeSpot.TOP_RIGHT)
            .moved(PosterBadge.SCORE, BadgeSpot.RIGHT) // its usual place: not saved
        val saved = PosterBadge.encode(o.spots)
        assertEquals("HDR=TOP_RIGHT", saved)
        val back = PosterOverlays(spots = PosterBadge.decode(saved))
        assertEquals(BadgeSpot.TOP_RIGHT, back.spot(PosterBadge.HDR))
        assertEquals(BadgeSpot.TOP_LEFT, back.spot(PosterBadge.RESOLUTION))
    }

    @Test
    fun `server badges sit on the left side unless moved`() {
        assertEquals(BadgeSpot.LEFT, PosterOverlays().spot(PosterBadge.SERVER))
        assertEquals(BadgeSpot.BOTTOM_LEFT, PosterOverlays().moved(PosterBadge.SERVER, BadgeSpot.BOTTOM_LEFT).spot(PosterBadge.SERVER))
    }

    @Test
    fun `unknown badges and places are ignored`() {
        assertEquals(mapOf(PosterBadge.SUBTITLES to BadgeSpot.TOP_LEFT), PosterBadge.decode("NOPE=TOP_LEFT,HDR=MIDDLE,SUBTITLES=TOP_LEFT,junk"))
        assertEquals(emptyMap<PosterBadge, BadgeSpot>(), PosterBadge.decode(null))
    }
}
