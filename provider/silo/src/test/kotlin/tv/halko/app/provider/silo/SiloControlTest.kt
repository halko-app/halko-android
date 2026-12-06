// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.provider.RemoteCommand

class SiloControlTest {
    private fun frame(json: String) = SiloJson.decodeFromString(ControlFrame.serializer(), json)

    @Test
    fun mapsCommands() {
        assertEquals(RemoteCommand.Pause, SiloControl.command(frame("""{"type":"command","command_id":"c","session_id":"s","name":"pause"}""")))
        assertEquals(RemoteCommand.Resume, SiloControl.command(frame("""{"type":"command","command_id":"c","session_id":"s","name":"unpause","payload":{}}""")))
        assertEquals(
            RemoteCommand.Stop("Maintenance"),
            SiloControl.command(frame("""{"type":"command","command_id":"c","session_id":"s","name":"terminate","reason":"Maintenance","issued_by":{"kind":"admin"},"deadline_ms":3000,"payload":{}}""")),
        )
        assertEquals(RemoteCommand.Stop(null), SiloControl.command(frame("""{"type":"command","command_id":"c","session_id":"s","name":"stop","reason":""}""")))
    }

    @Test
    fun mapsMessages() {
        assertEquals(
            RemoteCommand.Message(null, "Dinner's ready"),
            SiloControl.command(frame("""{"type":"command","command_id":"c","session_id":"s","name":"display_message","payload":{"message":"Dinner's ready"}}""")),
        )
        assertNull(SiloControl.command(frame("""{"type":"command","command_id":"c","session_id":"s","name":"display_message","payload":{}}""")))
        val restart = SiloControl.command(frame("""{"type":"command","command_id":"c","session_id":"s","name":"server_restarting","payload":{"title":"Restart","message":"Back soon"}}"""))
        assertEquals(RemoteCommand.Message("Restart", "Back soon"), restart)
    }

    @Test
    fun rejectsWhatItCantDo() {
        assertNull(SiloControl.command(frame("""{"type":"command","command_id":"c","session_id":"s","name":"seek","payload":{"position":10}}""")))
        assertNull(SiloControl.command(frame("""{"type":"command","command_id":"c","session_id":"s","name":"plan_invalidated"}""")))
    }

    @Test
    fun helloAndRepliesUseTheWireNames() {
        val hello = SiloJson.encodeToString(
            ControlHello.serializer(),
            ControlHello(sessionId = "s", client = ControlClient("Halko", "0.7.0"), capabilities = ControlCommands(SiloControl.SUPPORTED)),
        )
        assertTrue(hello, hello.contains("\"type\":\"hello\"") && hello.contains("\"session_id\":\"s\"") && hello.contains("\"commands\":[\"pause\""))
        val ack = SiloJson.encodeToString(ControlReply.serializer(), ControlReply("ack", "c", "s", "accepted"))
        assertEquals("""{"type":"ack","command_id":"c","session_id":"s","status":"accepted"}""", ack)
    }
}
