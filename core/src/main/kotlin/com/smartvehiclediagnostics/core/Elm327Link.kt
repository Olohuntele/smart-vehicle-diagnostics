package com.smartvehiclediagnostics.core

import java.io.IOException
import java.time.Instant
import java.util.Locale

sealed interface Elm327InitializationResult {
    data class Success(val identityLine: String) : Elm327InitializationResult
    data class Failure(val reason: String) : Elm327InitializationResult
}

data class Elm327TranscriptEntry(
    val timestamp: Instant,
    val command: String,
    val rawReply: String,
    val timedOut: Boolean,
    val discardedBeforeCommand: String = ""
)

class Elm327Link(
    private val connection: AdapterConnection,
    private val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS
) : VehicleLink, AutoCloseable {
    init {
        require(timeoutMillis > 0) { "Timeout must be positive" }
    }

    override val isSimulated: Boolean
        get() = connection.isSimulated

    private val transcriptEntries = mutableListOf<Elm327TranscriptEntry>()
    private var initialized = false

    @Synchronized
    fun initialize(): Elm327InitializationResult {
        initialized = false

        val reset = when (val exchange = exchange("ATZ")) {
            is ExchangeResult.Failure ->
                return Elm327InitializationResult.Failure(exchange.reason)
            is ExchangeResult.Success -> exchange.reply
        }
        if (reset.timedOut) {
            return Elm327InitializationResult.Failure(timeoutReason("ATZ", reset.rawReply))
        }
        if (!reset.rawReply.contains('>')) {
            return Elm327InitializationResult.Failure("ATZ reply ended without the prompt: ${reset.rawReply}")
        }

        val identityLine = meaningfulLines(reset.rawReply, "ATZ").firstOrNull()
            ?: return Elm327InitializationResult.Failure(
                "ATZ did not return an adapter identity line: ${reset.rawReply}"
            )
        if (isNonDataReply(identityLine)) {
            return Elm327InitializationResult.Failure(identityLine)
        }

        for (command in SETUP_COMMANDS) {
            val reply = when (val exchange = exchange(command)) {
                is ExchangeResult.Failure ->
                    return Elm327InitializationResult.Failure(exchange.reason)
                is ExchangeResult.Success -> exchange.reply
            }
            if (reply.timedOut) {
                return Elm327InitializationResult.Failure(timeoutReason(command, reply.rawReply))
            }
            if (!reply.rawReply.contains('>')) {
                return Elm327InitializationResult.Failure(
                    "$command reply ended without the prompt: ${reply.rawReply}"
                )
            }

            val lines = meaningfulLines(reply.rawReply, command)
            if (lines.size != 1 || !lines.single().equals("OK", ignoreCase = true)) {
                val reason = lines.firstOrNull { isNonDataReply(it) } ?: reply.rawReply.trim()
                return Elm327InitializationResult.Failure(
                    "Unexpected reply to $command: $reason"
                )
            }
        }

        initialized = true
        return Elm327InitializationResult.Success(identityLine)
    }

    @Synchronized
    override fun send(request: ByteArray): VehicleResponse {
        if (!initialized) return VehicleResponse.Error("ELM327 link is not initialized")

        val command = when (val validation = encodeRequest(request)) {
            is RequestEncoding.Failure -> return VehicleResponse.Error(validation.reason)
            is RequestEncoding.Success -> validation
        }
        val reply = when (val exchange = exchange(command.command)) {
            is ExchangeResult.Failure -> return VehicleResponse.Error(exchange.reason)
            is ExchangeResult.Success -> exchange.reply
        }
        if (reply.timedOut) return VehicleResponse.Error(timeoutReason(command.command, reply.rawReply))
        if (!reply.rawReply.contains('>')) {
            return VehicleResponse.Error("Reply ended without the ELM327 prompt: ${reply.rawReply}")
        }

        val lines = meaningfulLines(reply.rawReply, command.command)
        lines.firstOrNull { isNonDataReply(it) }?.let { return VehicleResponse.Error(it) }
        if (lines.isEmpty()) {
            return VehicleResponse.Error("Empty ELM327 reply: ${reply.rawReply}")
        }
        if (lines.size > 1) {
            return VehicleResponse.Error("Multiple response lines are ambiguous: ${lines.joinToString(" | ")}")
        }

        val hexLine = lines.single()
        if (hexLine.any { !it.isWhitespace() && !it.isHexDigit() }) {
            return VehicleResponse.Error("Unrecognized ELM327 reply: $hexLine")
        }

        val compactHex = hexLine.filterNot(Char::isWhitespace)
        if (compactHex.length % 2 != 0) {
            return VehicleResponse.Error("Malformed odd-length hexadecimal reply: $hexLine")
        }
        if (compactHex.isEmpty()) {
            return VehicleResponse.Error("Empty ELM327 hexadecimal reply")
        }

        val bytes = ByteArray(compactHex.length / 2) { index ->
            compactHex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
        return validateResponse(command, bytes)?.let(VehicleResponse::Error)
            ?: VehicleResponse.Response(bytes)
    }

    @Synchronized
    fun transcript(): List<Elm327TranscriptEntry> = transcriptEntries.toList()

    @Synchronized
    fun exportTranscript(): String = transcriptEntries.joinToString("\n") { entry ->
        val discarded = if (entry.discardedBeforeCommand.isEmpty()) "" else
            " DISCARDED ${escapeTraffic(entry.discardedBeforeCommand)}"
        "${entry.timestamp} TX ${escapeTraffic(entry.command)} RX ${escapeTraffic(entry.rawReply)}" +
            "$discarded timedOut=${entry.timedOut}"
    }

    @Synchronized
    override fun close() {
        initialized = false
        connection.close()
    }

    private fun exchange(command: String): ExchangeResult {
        val wireCommand = "$command\r"
        val timestamp = Instant.now()
        var discarded = ""

        return try {
            connection.write(wireCommand)
            discarded = connection.takeDiscardedBytes()
            val reply = connection.readReply(timeoutMillis)
            transcriptEntries += Elm327TranscriptEntry(
                timestamp,
                wireCommand,
                reply.rawReply,
                reply.timedOut,
                discarded + reply.discardedBeforeCommand
            )
            ExchangeResult.Success(reply)
        } catch (exception: IOException) {
            discarded += connection.takeDiscardedBytes()
            transcriptEntries += Elm327TranscriptEntry(timestamp, wireCommand, "", false, discarded)
            ExchangeResult.Failure("Adapter I/O error for $command: ${exception.message ?: "unknown I/O error"}")
        }
    }

    private fun encodeRequest(request: ByteArray): RequestEncoding {
        if (request.isEmpty()) return RequestEncoding.Failure("OBD request is empty")
        val service = request[0].toInt() and 0xFF
        val values = request.map { it.toInt() and 0xFF }

        val commandValues = when (service) {
            0x01, 0x09 -> {
                if (values.size != 2) {
                    return RequestEncoding.Failure("Mode ${service.toString(16).uppercase()} requires one PID")
                }
                values
            }
            0x02 -> {
                if (values.size != 3) {
                    return RequestEncoding.Failure("Mode 02 requires a PID and freeze-frame number")
                }
                values
            }
            0x03 -> {
                if (values.size != 1 && !(values.size == 2 && values[1] == 0)) {
                    return RequestEncoding.Failure("Mode 03 accepts no PID")
                }
                listOf(0x03)
            }
            0x07 -> {
                if (values.size != 1) {
                    return RequestEncoding.Failure("Mode 07 accepts no PID")
                }
                values
            }
            else -> {
                val label = if (service == 0x04) "Mode 04 clear-codes request is prohibited"
                else "OBD service 0x${service.toString(16).uppercase().padStart(2, '0')} is not allowed"
                return RequestEncoding.Failure(label)
            }
        }

        val command = commandValues.joinToString("") {
            String.format(Locale.ROOT, "%02X", it)
        }
        return RequestEncoding.Success(command, service, values)
    }

    private fun validateResponse(command: RequestEncoding.Success, bytes: ByteArray): String? {
        val responseService = bytes[0].toInt() and 0xFF
        val expectedService = command.service + 0x40
        if (responseService == 0x7F) {
            if (bytes.size < 3) return "Malformed negative response: fewer than three bytes"
            val rejectedService = bytes[1].toInt() and 0xFF
            if (rejectedService != command.service) {
                return "Negative response is for service 0x${rejectedService.toString(16).padStart(2, '0')}"
            }
        } else if (responseService != expectedService) {
            return "Unexpected response service 0x${responseService.toString(16).padStart(2, '0')}"
        }

        if (bytes.size > MAX_SINGLE_FRAME_BYTES) {
            return "Response exceeds a single OBD frame; multi-frame replies are not supported"
        }

        if (responseService == 0x7F) return null
        when (command.service) {
            0x01 -> {
                if (bytes.size < 3) return "Malformed Mode 01 response: missing PID data"
                if ((bytes[1].toInt() and 0xFF) != command.requestBytes[1]) {
                    return "Mode 01 response PID does not match the request"
                }
                if (command.requestBytes[1] == 0x0C && bytes.size < 4) {
                    return "Malformed Mode 01 PID 0C response: missing data byte"
                }
            }
            0x02 -> {
                if (bytes.size < 3) return "Malformed Mode 02 response: missing PID/frame data"
                if ((bytes[1].toInt() and 0xFF) != command.requestBytes[1]) {
                    return "Mode 02 response PID does not match the request"
                }
                if ((bytes[2].toInt() and 0xFF) != command.requestBytes[2]) {
                    return "Mode 02 response frame does not match the request"
                }
            }
            0x09 -> {
                if (bytes.size < 2) return "Malformed Mode 09 response: missing PID"
                if ((bytes[1].toInt() and 0xFF) != command.requestBytes[1]) {
                    return "Mode 09 response PID does not match the request"
                }
            }
        }
        return null
    }

    private fun meaningfulLines(rawReply: String, command: String): List<String> {
        val withoutPrompt = rawReply.substringBefore('>')
        return withoutPrompt
            .split(Regex("[\\r\\n]+"))
            .map(String::trim)
            .filter(String::isNotEmpty)
            .filterNot { it.equals(command, ignoreCase = true) }
            .filterNot(::isSearchingLine)
            .filterNot(::isSuccessfulBusInitLine)
    }

    private fun isNonDataReply(line: String): Boolean {
        val normalized = line.trim().uppercase(Locale.ROOT)
        return normalized in NON_DATA_REPLIES || normalized.startsWith("BUS INIT")
    }

    private fun isSearchingLine(line: String): Boolean =
        line.equals("SEARCHING...", ignoreCase = true) || line.equals("SEARCHING", ignoreCase = true)

    private fun isSuccessfulBusInitLine(line: String): Boolean {
        val normalized = line.trim().uppercase(Locale.ROOT)
        if (!normalized.startsWith("BUS INIT:")) return false

        val status = normalized.substringAfter(':').trim().trimStart('.').trim()
        return status == "OK"
    }

    private fun timeoutReason(command: String, rawReply: String): String =
        "Timed out waiting for the ELM327 prompt after $command; raw reply: $rawReply"

    private fun escapeTraffic(value: String): String =
        value.replace("\r", "\\r").replace("\n", "\\n")

    private fun Char.isHexDigit(): Boolean =
        this in '0'..'9' || uppercaseChar() in 'A'..'F'

    private sealed interface ExchangeResult {
        data class Success(val reply: AdapterReadResult) : ExchangeResult
        data class Failure(val reason: String) : ExchangeResult
    }

    private sealed interface RequestEncoding {
        data class Success(
            val command: String,
            val service: Int,
            val requestBytes: List<Int>
        ) : RequestEncoding

        data class Failure(val reason: String) : RequestEncoding
    }

    companion object {
        private const val DEFAULT_TIMEOUT_MILLIS = 5_000L
        private const val MAX_SINGLE_FRAME_BYTES = 7
        private val SETUP_COMMANDS = listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATSP0")
        private val NON_DATA_REPLIES = setOf(
            "NO DATA",
            "UNABLE TO CONNECT",
            "CAN ERROR",
            "BUFFER FULL",
            "STOPPED",
            "?"
        )
    }
}
