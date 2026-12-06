// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class AudioOutputTest {

    @Test
    fun `off never claims passthrough`() {
        assertTrue(AudioOutput.passthroughCodecs(AudioPassthrough.OFF) { true }.isEmpty())
    }

    @Test
    fun `always claims Dolby and DTS whatever the output reports`() {
        assertEquals(setOf("ac3", "eac3", "dca", "truehd"), AudioOutput.passthroughCodecs(AudioPassthrough.ON) { false })
    }

    @Test
    fun `automatic follows what the TV or receiver reports`() {
        val reported = setOf(C.ENCODING_AC3, C.ENCODING_E_AC3)
        assertEquals(setOf("ac3", "eac3"), AudioOutput.passthroughCodecs(AudioPassthrough.AUTO) { it in reported })
    }

    @Test
    fun `missing native decoders leave the codec list alone`() {
        // Plain JVM tests can't load the FFmpeg libraries; that must degrade to "nothing extra", not a crash.
        assertTrue(AudioOutput.softwareCodecs().isEmpty())
    }
}
