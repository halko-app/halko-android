// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceNamesTest {
    @Test
    fun `a name the viewer or maker gave the device is used`() {
        assertEquals("Den TV", DeviceNames.friendly("Den TV", "sdk_google_atv64_arm64", television = true))
        assertEquals("Pixel 9", DeviceNames.friendly("Pixel 9", "Pixel 9", television = false))
        assertEquals("SHIELD Android TV", DeviceNames.friendly(null, "SHIELD Android TV", television = true))
        assertEquals("Chromecast", DeviceNames.friendly("  ", "Chromecast", television = true))
    }

    @Test
    fun `a hardware code is never shown`() {
        assertEquals("Android TV", DeviceNames.friendly("sdk_google_atv64_arm64", "sdk_google_atv64_arm64", television = true))
        assertEquals("Android phone", DeviceNames.friendly(null, "sdk_gphone64_arm64", television = false))
        assertEquals("Android TV", DeviceNames.friendly(null, "", television = true))
        // A chosen name that is a code falls back to the model when the model reads well.
        assertEquals("Streamer 4K", DeviceNames.friendly("full_oem_x86", "Streamer 4K", television = true))
    }
}
