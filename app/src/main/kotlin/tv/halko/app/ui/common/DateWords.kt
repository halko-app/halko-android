// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Dates as the app writes them everywhere: day first with the month in words, in the device's language ("10 Dec 2026",
 * "Thu 10 Dec, 10:00 am"), so a date never reads as 12/10/26 whatever the device's region. Times follow the device's clock.
 */
object DateWords {
    /** "10 Dec 2026". */
    fun date(date: LocalDate, locale: Locale = Locale.getDefault()): String =
        date.format(DateTimeFormatter.ofPattern("d MMM yyyy", locale))

    /** "Thu 10 Dec, 10:00 am": the day's name, its date and the time on the device's clock. */
    fun dayAndTime(epochMs: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val at = Instant.ofEpochMilli(epochMs).atZone(zone)
        val day = at.format(DateTimeFormatter.ofPattern("EEE d MMM", locale))
        val time = at.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
        return "$day, $time"
    }
}
