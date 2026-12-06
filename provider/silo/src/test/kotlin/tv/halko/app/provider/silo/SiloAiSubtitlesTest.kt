// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SiloAiSubtitlesTest {
    @Test
    fun readsJobsWithStringIds() {
        val json = """{"job":{"id":"42","media_file_id":"7","kind":"translate","source_index":2,"source_language":"en","target_language":"fr","engine":"x","model":"m","status":"completed","progress":1,"progress_message":"","result_subtitle_id":"913","created_at":"2026-01-02T03:04:05.000Z","updated_at":"2026-01-02T03:04:05.000Z"}}"""
        val job = SiloJson.decodeFromString(SubtitleAiJobEnvelope.serializer(), json).job
        assertEquals("42", job.id)
        assertEquals("completed", job.status)
        assertEquals("913", job.resultSubtitleId)
    }

    @Test
    fun sendsTheCreationFieldsSiloExpects() {
        val body = SiloJson.encodeToString(SubtitleAiCreate.serializer(), SubtitleAiCreate("7", "transcribe_translate", -1, "", "fr", 61.5))
        assertTrue(body, body.contains("\"media_file_id\":\"7\"") && body.contains("\"source_index\":-1") && body.contains("\"start_position\":61.5"))
    }

    @Test
    fun readsInventoryOrdinals() {
        val item = SiloJson.decodeFromString(SubtitleItem.serializer(), """{"track_id":"file:7:subtitle:3","combined_index":3,"codec":"subrip","language":"en"}""")
        assertEquals(3, item.combinedIndex)
    }
}
