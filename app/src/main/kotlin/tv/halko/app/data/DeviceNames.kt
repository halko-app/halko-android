// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

/** The name servers show for this device. */
object DeviceNames {
    /**
     * [chosen] (the device's own name) or else [model], skipping anything that reads as a hardware code, such as an
     * emulator's "sdk_gphone64_arm64"; then a plain description of the kind of device.
     */
    fun friendly(chosen: String?, model: String?, television: Boolean): String =
        listOf(chosen, model)
            .mapNotNull { it?.trim() }
            .firstOrNull { it.isNotEmpty() && !isCode(it) }
            ?: if (television) "Android TV" else "Android phone"

    /** One word joined by underscores, or the emulator's "sdk" builds. */
    private fun isCode(name: String): Boolean = ('_' in name && ' ' !in name) || name.startsWith("sdk ", ignoreCase = true)
}
