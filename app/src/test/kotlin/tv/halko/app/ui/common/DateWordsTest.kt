// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DateWordsTest {
    private val zone = ZoneId.of("Australia/Sydney")
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int) =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun aDateIsDayFirstWithTheMonthInWords() {
        assertEquals("10 Dec 2026", DateWords.date(LocalDate.of(2026, 12, 10), Locale.UK))
        // A device set to US English still never reads 12/10/26.
        assertEquals("10 Dec 2026", DateWords.date(LocalDate.of(2026, 12, 10), Locale.US))
    }

    @Test
    fun aTimeHasTheDaysNameAndTheDevicesClock() {
        assertEquals("Thu 10 Dec, 10:00", DateWords.dayAndTime(at(2026, 12, 10, 10, 0), zone, Locale.UK))
        val us = DateWords.dayAndTime(at(2026, 12, 10, 22, 5), zone, Locale.US)
        assertEquals("Thu 10 Dec, 10:05", us.substringBefore(" ").substringBefore(" PM").substringBefore(" pm"))
        assertFalse(us.contains("12/10"))
    }
}
