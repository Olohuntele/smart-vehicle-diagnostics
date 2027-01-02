package com.smartvehiclediagnostics.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class Elm327LinkTest {
    @Test
    fun `initialization sends setup commands and returns the ATZ identity line`() {
        val connection = ScriptedConnection(
            replies = listOf(
                reply("ATZ\r\r\nELM327 v2.1\r\n>"),
                reply("ATE0\r\nOK\r\n>"),
                reply("OK\r\n>"),
                reply("OK\r\n>"),
                reply("OK\r\n>"),
                reply("OK\r\n>")
            )
        )
        val link = Elm327Link(connection)

        val result = assertInstanceOf(
            Elm327InitializationResult.Success::class.java,
            link.initialize()
        )

        assertEquals("ELM327 v2.1", result.identityLine)
        assertEquals(
            listOf("ATZ\r", "ATE0\r", "ATL0\r", "ATS0\r", "ATH0\r", "ATSP0\r"),
            connection.writes
        )
    }

    @Test
    fun `echoed request is stripped`() {
        val link = readyLink("010D\r410D3C\r>")

        assertEquals(
            listOf(0x41, 0x0D, 0x3C),
            responseBytes(link.send(bytes(0x01, 0x0D)))
        )
    }

    @Test
    fun `reply without echo is accepted`() {
        val link = readyLink("410D3C\r>")

        assertEquals(
            listOf(0x41, 0x0D, 0x3C),
            responseBytes(link.send(bytes(0x01, 0x0D)))
        )
    }

    @Test
    fun `hex bytes separated by spaces are accepted`() {
        val link = readyLink("41 0D 3C\r>")

        assertEquals(
            listOf(0x41, 0x0D, 0x3C),
            responseBytes(link.send(bytes(0x01, 0x0D)))
        )
    }

    @Test
    fun `hex bytes without spaces are accepted`() {
        val link = readyLink("410D3C\r>")

        assertEquals(
            listOf(0x41, 0x0D, 0x3C),
            responseBytes(link.send(bytes(0x01, 0x0D)))
        )
    }

    @Test
    fun `SEARCHING line before data is ignored`() {
        val link = readyLink("SEARCHING...\r\n410D3C\r>")

        assertEquals(
            listOf(0x41, 0x0D, 0x3C),
            responseBytes(link.send(bytes(0x01, 0x0D)))
        )
    }

    @Test
    fun `normal Mode 01 reply retains response service and PID`() {
        val (link, connection) = readyLinkWithConnection("410C1B58\r>")

        assertEquals(
            listOf(0x41, 0x0C, 0x1B, 0x58),
            responseBytes(link.send(bytes(0x01, 0x0C)))
        )
        assertEquals(
            listOf("ATZ\r", "ATE0\r", "ATL0\r", "ATS0\r", "ATH0\r", "ATSP0\r", "010C\r"),
            connection.writes
        )
    }

    @Test
    fun `Mode 01 speed data equal to response service is accepted`() {
        val link = readyLink("410D41\r>")

        assertEquals(
            listOf(0x41, 0x0D, 0x41),
            responseBytes(link.send(bytes(0x01, 0x0D)))
        )
    }

    @Test
    fun `Mode 01 coolant data equal to response service is accepted`() {
        val link = readyLink("410541\r>")

        assertEquals(
            listOf(0x41, 0x05, 0x41),
            responseBytes(link.send(bytes(0x01, 0x05)))
        )
    }

    @Test
    fun `Mode 03 P0143 payload reaches parser and decodes`() {
        val link = readyLink("43010143\r>")

        val response = link.send(bytes(0x03, 0x00)) as VehicleResponse.Response
        val parsed = assertInstanceOf(
            Mode03Result.Decoded::class.java,
            Mode03Parser.parse(response.bytes, expectedCount = 1)
        )

        assertEquals(listOf("P0143"), parsed.dtcs.map { it.code })
    }

    @Test
    fun `single-line reply with data equal to service marker is accepted`() {
        val link = readyLink("411141\r>")

        assertEquals(
            listOf(0x41, 0x11, 0x41),
            responseBytes(link.send(bytes(0x01, 0x11)))
        )
    }

    @Test
    fun `successful BUS INIT lines are ignored before Mode 01 data`() {
        val replies = listOf(
            "SEARCHING...\r\nBUS INIT: OK\r\n41 00 BE 3E B8 11\r>",
            "BUS INIT: ...OK\r\n4100BE3EB811\r>"
        )

        replies.forEach { rawReply ->
            val link = readyLink(rawReply)

            assertEquals(
                listOf(0x41, 0x00, 0xBE, 0x3E, 0xB8, 0x11),
                responseBytes(link.send(bytes(0x01, 0x00)))
            )
        }
    }

    @Test
    fun `failed BUS INIT returns its raw reason`() {
        val rawReason = "BUS INIT: ...ERROR"
        val link = readyLink("$rawReason\r>")

        assertEquals(VehicleResponse.Error(rawReason), link.send(bytes(0x01, 0x00)))
    }

    @Test
    fun `Mode 03 no codes response is accepted`() {
        val (link, connection) = readyLinkWithConnection("43\r>")

        val response = link.send(bytes(0x03, 0x00))
        assertEquals("03\r", connection.writes.last())
        assertEquals(Mode03Result.Decoded(emptyList(), Mode03Interpretation.PAIRS_ONLY), parseMode03(response, 0))
    }

    @Test
    fun `Mode 03 one code response is accepted`() {
        val link = readyLink("43 01 03 01\r>")

        assertEquals(
            listOf("P0301"),
            assertInstanceOf(Mode03Result.Decoded::class.java, parseMode03(link.send(bytes(0x03, 0x00)), 1))
                .dtcs.map { it.code }
        )
    }

    @Test
    fun `Mode 03 two codes response is accepted`() {
        val link = readyLink("430203000420\r>")

        assertEquals(
            listOf("P0300", "P0420"),
            assertInstanceOf(Mode03Result.Decoded::class.java, parseMode03(link.send(bytes(0x03, 0x00)), 2))
                .dtcs.map { it.code }
        )
    }

    @Test
    fun `Mode 02 07 and 09 read requests are encoded and allowed`() {
        val (link, connection) = readyLinkWithConnection(
            "42020001\r>",
            "47\r>",
            "490201\r>"
        )

        assertEquals(listOf(0x42, 0x02, 0x00, 0x01), responseBytes(link.send(bytes(0x02, 0x02, 0x00))))
        assertEquals(listOf(0x47), responseBytes(link.send(bytes(0x07))))
        assertEquals(listOf(0x49, 0x02, 0x01), responseBytes(link.send(bytes(0x09, 0x02))))
        assertEquals(listOf("020200\r", "07\r", "0902\r"), connection.writes.takeLast(3))
    }

    @Test
    fun `NO DATA remains an error with its raw reason`() {
        val link = readyLink("NO DATA\r>")

        assertEquals(VehicleResponse.Error("NO DATA"), link.send(bytes(0x01, 0x0D)))
    }

    @Test
    fun `UNABLE TO CONNECT remains an error with its raw reason`() {
        val link = readyLink("UNABLE TO CONNECT\r>")

        assertEquals(VehicleResponse.Error("UNABLE TO CONNECT"), link.send(bytes(0x01, 0x0D)))
    }

    @Test
    fun `other adapter status replies remain errors`() {
        listOf("BUS INIT: ...ERROR", "CAN ERROR", "BUFFER FULL", "STOPPED", "?").forEach { raw ->
            val link = readyLink("$raw\r>")

            assertEquals(VehicleResponse.Error(raw), link.send(bytes(0x01, 0x0D)))
        }
    }

    @Test
    fun `timeout returns an error and records the partial raw reply`() {
        val link = readyLink(AdapterReadResult("SEARCHING...", timedOut = true))

        val error = assertInstanceOf(VehicleResponse.Error::class.java, link.send(bytes(0x01, 0x0D)))

        assertTrue(error.reason.contains("Timed out"))
        assertTrue(error.reason.contains("SEARCHING..."))
        assertEquals("SEARCHING...", link.transcript().last().rawReply)
        assertTrue(link.transcript().last().timedOut)
    }

    @Test
    fun `garbage reply is rejected`() {
        val link = readyLink("engine says hello\r>")

        assertEquals(
            VehicleResponse.Error("Unrecognized ELM327 reply: engine says hello"),
            link.send(bytes(0x01, 0x0D))
        )
    }

    @Test
    fun `odd length hexadecimal reply is rejected`() {
        val link = readyLink("410D3C0\r>")

        assertEquals(
            VehicleResponse.Error("Malformed odd-length hexadecimal reply: 410D3C0"),
            link.send(bytes(0x01, 0x0D))
        )
    }

    @Test
    fun `reply without prompt is rejected`() {
        val link = readyLink("410D3C")

        assertEquals(
            VehicleResponse.Error("Reply ended without the ELM327 prompt: 410D3C"),
            link.send(bytes(0x01, 0x0D))
        )
    }

    @Test
    fun `multi-frame sized reply is rejected`() {
        val link = readyLink("410D3C0000000000\r>")

        val error = assertInstanceOf(VehicleResponse.Error::class.java, link.send(bytes(0x01, 0x0D)))

        assertTrue(error.reason.contains("multi-frame replies are not supported"))
    }

    @Test
    fun `multiple ECU lines are rejected instead of selecting one`() {
        val link = readyLink("410D3C\r\n410D40\r>")

        val error = assertInstanceOf(VehicleResponse.Error::class.java, link.send(bytes(0x01, 0x0D)))

        assertTrue(error.reason.contains("Multiple response lines"))
    }

    @Test
    fun `multiple ECU CR-delimited lines are rejected`() {
        val link = readyLink("410D3C\r410D40\r>")

        val error = assertInstanceOf(VehicleResponse.Error::class.java, link.send(bytes(0x01, 0x0D)))

        assertTrue(error.reason.contains("Multiple response lines"))
    }

    @Test
    fun `Mode 04 and other non-whitelisted services are refused without writing`() {
        val (link, connection) = readyLinkWithConnection("410D3C\r>")
        val writesBefore = connection.writes.size

        assertEquals(
            VehicleResponse.Error("Mode 04 clear-codes request is prohibited"),
            link.send(bytes(0x04))
        )
        listOf(0x00, 0x05, 0x06, 0x08, 0x0A, 0xFF).forEach { service ->
            assertInstanceOf(VehicleResponse.Error::class.java, link.send(bytes(service)))
        }
        assertEquals(writesBefore, connection.writes.size)
    }

    @Test
    fun `transcript exports sent commands raw replies timestamps and timeout status only`() {
        val link = readyLink("410D3C\r>")
        link.send(bytes(0x01, 0x0D))

        val entries = link.transcript()
        val exported = link.exportTranscript()

        assertEquals(7, entries.size)
        assertEquals("010D\r", entries.last().command)
        assertEquals("410D3C\r>", entries.last().rawReply)
        assertFalse(entries.last().timedOut)
        assertTrue(exported.contains("TX 010D\\r RX 410D3C\\r> timedOut=false"))
        assertFalse(exported.contains("ELM327Link"))
    }

    @Test
    fun `isSimulated follows the connection flag`() {
        assertTrue(Elm327Link(ScriptedConnection(true, initReplies())).isSimulated)
        assertFalse(Elm327Link(ScriptedConnection(false, initReplies())).isSimulated)
    }

    @Test
    fun `uninitialized link refuses requests without sending them`() {
        val connection = ScriptedConnection(isSimulated = false)
        val link = Elm327Link(connection)

        assertEquals(
            VehicleResponse.Error("ELM327 link is not initialized"),
            link.send(bytes(0x01, 0x0D))
        )
        assertTrue(connection.writes.isEmpty())
    }

    @Test
    fun `close forwards to the adapter connection`() {
        val connection = ScriptedConnection(isSimulated = false)
        val link = Elm327Link(connection)

        link.close()

        assertTrue(connection.closed)
    }

    private fun readyLink(vararg response: String): Elm327Link =
        readyLink(*response.map(::reply).toTypedArray())

    private fun readyLink(vararg response: AdapterReadResult): Elm327Link {
        return readyLinkWithConnection(*response).first
    }

    private fun readyLinkWithConnection(vararg response: String): Pair<Elm327Link, ScriptedConnection> =
        readyLinkWithConnection(*response.map(::reply).toTypedArray())

    private fun readyLinkWithConnection(vararg response: AdapterReadResult): Pair<Elm327Link, ScriptedConnection> {
        val connection = ScriptedConnection(replies = initReplies() + response)
        val link = Elm327Link(connection)
        assertInstanceOf(Elm327InitializationResult.Success::class.java, link.initialize())
        return link to connection
    }

    private fun initReplies(): List<AdapterReadResult> = listOf(
        reply("ATZ\r\r\nELM327 v2.1\r\n>"),
        reply("OK\r>"),
        reply("OK\r>"),
        reply("OK\r>"),
        reply("OK\r>"),
        reply("OK\r>")
    )

    private fun parseMode03(response: VehicleResponse, count: Int): Mode03Result {
        val bytes = (response as VehicleResponse.Response).bytes
        return Mode03Parser.parse(bytes, count)
    }

    private fun responseBytes(response: VehicleResponse): List<Int> =
        (response as VehicleResponse.Response).bytes.map { it.toInt() and 0xFF }

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    private fun reply(raw: String): AdapterReadResult = AdapterReadResult(raw, timedOut = false)

    private class ScriptedConnection(
        override val isSimulated: Boolean = false,
        replies: List<AdapterReadResult> = emptyList()
    ) : AdapterConnection {
        val writes = mutableListOf<String>()
        var closed = false
            private set
        private val scriptedReplies = ArrayDeque(replies)

        override fun write(command: String) {
            writes += command
        }

        override fun readReply(timeoutMillis: Long): AdapterReadResult {
            assertTrue(timeoutMillis > 0)
            return scriptedReplies.removeFirst()
        }

        override fun close() {
            closed = true
        }
    }
}
