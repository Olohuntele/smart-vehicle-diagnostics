package com.smartvehiclediagnostics.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit

class StreamAdapterConnection(
    private val input: InputStream,
    private val output: OutputStream,
    override val isSimulated: Boolean
) : AdapterConnection {
    private val incoming = LinkedBlockingDeque<ReadEvent>()
    private val discardedLock = Any()
    private val closeLock = Any()
    private val discardedBytes = StringBuilder()
    private val readerStopped = CountDownLatch(1)

    @Volatile
    private var commandStartedAtNanos = NO_COMMAND

    @Volatile
    private var closed = false

    @Volatile
    private var inputEnded = false

    @Volatile
    private var inputFailure: IOException? = null

    private val readerThread = Thread(::readInput, "elm327-stream-reader").apply {
        isDaemon = true
        start()
    }

    val isClosed: Boolean
        get() = closed || inputEnded || inputFailure != null

    internal val isReaderThreadAlive: Boolean
        get() = readerThread.isAlive

    @Synchronized
    override fun write(command: String) {
        if (closed || inputEnded || inputFailure != null) {
            throw IOException("Adapter stream is closed")
        }

        val writeBoundary = System.nanoTime()
        val bufferedEvents = mutableListOf<ReadEvent>()
        incoming.drainTo(bufferedEvents)

        val discarded = ByteArrayOutputStream()
        bufferedEvents.forEach { event ->
            when (event) {
                is ReadEvent.Bytes -> discarded.write(event.bytes)
                is ReadEvent.End, is ReadEvent.Failure -> incoming.offerLast(event)
            }
        }
        appendDiscarded(decode(discarded.toByteArray()))
        commandStartedAtNanos = writeBoundary

        output.write(command.toByteArray(StandardCharsets.US_ASCII))
        output.flush()
    }

    override fun takeDiscardedBytes(): String = synchronized(discardedLock) {
        val value = discardedBytes.toString()
        discardedBytes.setLength(0)
        value
    }

    override fun readReply(timeoutMillis: Long): AdapterReadResult {
        require(timeoutMillis > 0) { "Timeout must be positive" }
        val boundary = commandStartedAtNanos
        if (boundary == NO_COMMAND) throw IOException("No adapter command has been written")

        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        val reply = ByteArrayOutputStream()
        val discarded = ByteArrayOutputStream()

        while (true) {
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) {
                return AdapterReadResult(decode(reply.toByteArray()), true, decode(discarded.toByteArray()))
            }

            val event = try {
                incoming.pollFirst(remaining, TimeUnit.NANOSECONDS)
            } catch (exception: InterruptedException) {
                Thread.currentThread().interrupt()
                appendDiscarded(decode(discarded.toByteArray()))
                throw IOException("Interrupted while waiting for adapter reply", exception)
            } ?: return AdapterReadResult(decode(reply.toByteArray()), true, decode(discarded.toByteArray()))

            when (event) {
                is ReadEvent.Bytes -> {
                    if (event.receivedAtNanos <= boundary) {
                        discarded.write(event.bytes)
                        continue
                    }

                    val promptIndex = event.bytes.indexOf(PROMPT_BYTE)
                    if (promptIndex < 0) {
                        reply.write(event.bytes)
                        continue
                    }

                    reply.write(event.bytes, 0, promptIndex + 1)
                    if (promptIndex + 1 < event.bytes.size) {
                        incoming.offerFirst(
                            ReadEvent.Bytes(
                                event.bytes.copyOfRange(promptIndex + 1, event.bytes.size),
                                event.receivedAtNanos
                            )
                        )
                    }
                    return AdapterReadResult(decode(reply.toByteArray()), false, decode(discarded.toByteArray()))
                }
                ReadEvent.End -> {
                    appendDiscarded(decode(discarded.toByteArray()))
                    throw IOException("Adapter stream closed before the ELM327 prompt")
                }
                is ReadEvent.Failure -> {
                    appendDiscarded(decode(discarded.toByteArray()))
                    throw IOException("Adapter stream read failed", event.cause)
                }
            }
        }
    }

    override fun close() {
        synchronized(closeLock) {
            if (closed) return
            closed = true
        }

        var closeFailure: IOException? = null
        try {
            output.close()
        } catch (exception: IOException) {
            closeFailure = exception
        }
        try {
            input.close()
        } catch (exception: IOException) {
            if (closeFailure == null) closeFailure = exception
            else closeFailure.addSuppressed(exception)
        }
        incoming.offerLast(ReadEvent.End)

        readerThread.interrupt()
        try {
            readerThread.join()
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            val interrupted = IOException("Interrupted while closing adapter stream", exception)
            if (closeFailure == null) closeFailure = interrupted
            else closeFailure.addSuppressed(interrupted)
        }
        closeFailure?.let { throw it }
    }

    internal fun awaitReaderStopped(timeoutMillis: Long): Boolean =
        readerStopped.await(timeoutMillis, TimeUnit.MILLISECONDS)

    private fun readInput() {
        val buffer = ByteArray(256)
        try {
            while (!closed) {
                val count = input.read(buffer)
                if (count < 0) {
                    inputEnded = true
                    incoming.offerLast(ReadEvent.End)
                    return
                }
                if (count == 0) continue
                incoming.putLast(
                    ReadEvent.Bytes(buffer.copyOf(count), System.nanoTime())
                )
            }
        } catch (exception: IOException) {
            if (!closed) {
                inputFailure = exception
                incoming.offerLast(ReadEvent.Failure(exception))
            }
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            if (!closed) {
                val failure = IOException("Adapter reader was interrupted", exception)
                inputFailure = failure
                incoming.offerLast(ReadEvent.Failure(failure))
            }
        } finally {
            readerStopped.countDown()
        }
    }

    private fun appendDiscarded(value: String) {
        if (value.isEmpty()) return
        synchronized(discardedLock) {
            discardedBytes.append(value)
        }
    }

    private fun decode(bytes: ByteArray): String =
        String(bytes, StandardCharsets.ISO_8859_1)

    private sealed interface ReadEvent {
        data class Bytes(val bytes: ByteArray, val receivedAtNanos: Long) : ReadEvent
        data object End : ReadEvent
        data class Failure(val cause: IOException) : ReadEvent
    }

    companion object {
        private val PROMPT_BYTE = 0x3E.toByte()
        private const val NO_COMMAND = Long.MIN_VALUE
    }
}
