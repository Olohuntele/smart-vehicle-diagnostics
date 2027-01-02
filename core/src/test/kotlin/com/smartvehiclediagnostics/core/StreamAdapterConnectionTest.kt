package com.smartvehiclediagnostics.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class StreamAdapterConnectionTest {
    @Test
    fun `read stops at the prompt and returns it`() {
        val input = ControlledInputStream()
        val output = ByteArrayOutputStream()
        val connection = StreamAdapterConnection(input, output, isSimulated = false)

        try {
            connection.write("010D\r")
            input.feedAndAwaitConsumed("410D3C>")

            val reply = connection.readReply(1_000)

            assertEquals("410D3C>", reply.rawReply)
            assertFalse(reply.timedOut)
            assertEquals("010D\r", output.toString(StandardCharsets.US_ASCII.name()))
        } finally {
            connection.close()
        }
    }

    @Test
    fun `timeout returns bytes received before the deadline`() {
        val input = ControlledInputStream()
        val connection = StreamAdapterConnection(input, ByteArrayOutputStream(), isSimulated = false)

        try {
            connection.write("010D\r")
            input.feedAndAwaitConsumed("410D")

            val reply = connection.readReply(40)

            assertEquals("410D", reply.rawReply)
            assertTrue(reply.timedOut)
        } finally {
            connection.close()
        }
    }

    @Test
    fun `reply split across stream chunks is assembled through prompt`() {
        val input = ControlledInputStream()
        val connection = StreamAdapterConnection(input, ByteArrayOutputStream(), isSimulated = true)

        try {
            connection.write("010D\r")
            input.feedAndAwaitConsumed("41 0D")
            input.feedAndAwaitConsumed("3C\r>")

            val reply = connection.readReply(1_000)

            assertEquals("41 0D3C\r>", reply.rawReply)
            assertFalse(reply.timedOut)
        } finally {
            connection.close()
        }
    }

    @Test
    fun `closed input stream is reported as an IOException`() {
        val input = ControlledInputStream()
        val connection = StreamAdapterConnection(input, ByteArrayOutputStream(), isSimulated = false)

        connection.write("010D\r")
        input.close()

        assertThrows(IOException::class.java) {
            connection.readReply(1_000)
        }
        assertTrue(connection.isClosed)
        connection.close()
    }

    @Test
    fun `simulated flag follows constructor argument`() {
        val simulatedInput = ControlledInputStream()
        val realInput = ControlledInputStream()
        val simulated = StreamAdapterConnection(simulatedInput, ByteArrayOutputStream(), isSimulated = true)
        val real = StreamAdapterConnection(realInput, ByteArrayOutputStream(), isSimulated = false)

        try {
            assertTrue(simulated.isSimulated)
            assertFalse(real.isSimulated)
        } finally {
            simulated.close()
            real.close()
        }
    }

    @Test
    fun `late reply after timeout is not used as the next command reply`() {
        val (link, input, connection) = lateReplyScenario()

        val first = assertInstanceOf(VehicleResponse.Error::class.java, link.send(bytes(0x01, 0x0D)))
        assertTrue(first.reason.contains("Timed out"))
        input.feedAndAwaitConsumed("410D3C\r>")

        val next = assertInstanceOf(
            VehicleResponse.Response::class.java,
            link.send(bytes(0x01, 0x0C))
        )

        assertEquals(listOf(0x41, 0x0C, 0x1B, 0x58), next.bytes.map { it.toInt() and 0xFF })
        link.close()
        assertFalse(connection.isReaderThreadAlive)
    }

    @Test
    fun `late reply discarded before a command is recorded in transcript`() {
        val (link, input) = lateReplyScenario()

        link.send(bytes(0x01, 0x0D))
        input.feedAndAwaitConsumed("410D3C\r>")
        link.send(bytes(0x01, 0x0C))

        val entry = link.transcript().last()
        assertEquals("410D3C\r>", entry.discardedBeforeCommand)
        assertTrue(link.exportTranscript().contains("DISCARDED 410D3C\\r>"))
        link.close()
    }

    @Test
    fun `close stops the reader thread`() {
        val connection = StreamAdapterConnection(
            ControlledInputStream(),
            ByteArrayOutputStream(),
            isSimulated = false
        )

        connection.close()

        assertTrue(connection.awaitReaderStopped(TimeUnit.SECONDS.toMillis(1)))
        assertFalse(connection.isReaderThreadAlive)
    }

    private fun lateReplyScenario(): Triple<Elm327Link, ControlledInputStream, StreamAdapterConnection> {
        val input = ControlledInputStream()
        val output = CommandReplyOutputStream(input)
        val connection = StreamAdapterConnection(input, output, isSimulated = false)
        val link = Elm327Link(connection, timeoutMillis = 40)
        assertInstanceOf(Elm327InitializationResult.Success::class.java, link.initialize())
        return Triple(link, input, connection)
    }

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    private class ControlledInputStream : InputStream() {
        private val items = LinkedBlockingQueue<InputItem>()
        private var currentBytes = ByteArray(0)
        private var currentOffset = 0
        private var nextReadLatch: CountDownLatch? = null

        fun feedAndAwaitConsumed(value: String) {
            val latch = CountDownLatch(1)
            items.put(InputItem.Bytes(value.toByteArray(StandardCharsets.ISO_8859_1), latch))
            if (!latch.await(1, TimeUnit.SECONDS)) {
                throw AssertionError("Reader did not consume the input chunk")
            }
        }

        override fun read(): Int {
            val one = ByteArray(1)
            val count = read(one, 0, 1)
            return if (count < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            nextReadLatch?.countDown()
            nextReadLatch = null
            if (length == 0) return 0

            while (currentOffset >= currentBytes.size) {
                when (val item = items.take()) {
                    is InputItem.Bytes -> {
                        currentBytes = item.value
                        currentOffset = 0
                        nextReadLatch = item.consumedLatch
                    }
                    InputItem.End -> return -1
                    null -> throw IOException("Input script returned no event")
                }
            }

            val count = minOf(length, currentBytes.size - currentOffset)
            currentBytes.copyInto(buffer, offset, currentOffset, currentOffset + count)
            currentOffset += count
            return count
        }

        override fun close() {
            items.offer(InputItem.End)
        }

        private sealed interface InputItem {
            data class Bytes(val value: ByteArray, val consumedLatch: CountDownLatch) : InputItem
            data object End : InputItem
        }
    }

    private class CommandReplyOutputStream(
        private val input: ControlledInputStream
    ) : OutputStream() {
        private val commandBytes = ByteArrayOutputStream()

        override fun write(value: Int) {
            if (value == '\r'.code) {
                val command = commandBytes.toString(StandardCharsets.US_ASCII.name())
                commandBytes.reset()
                when (command) {
                    "ATZ" -> input.feedAndAwaitConsumed("ATZ\r\nELM327 v2.1\r\n>")
                    "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0" -> input.feedAndAwaitConsumed("OK\r>")
                    "010D" -> Unit
                    "010C" -> input.feedAndAwaitConsumed("410C1B58\r>")
                    else -> throw IOException("Unexpected scripted command: $command")
                }
            } else {
                commandBytes.write(value)
            }
        }
    }
}
