package com.smartvehiclediagnostics.core

data class AdapterReadResult(
    // Includes '>' when received; on timeout this holds any partial reply.
    val rawReply: String,
    val timedOut: Boolean
)

interface AdapterConnection : AutoCloseable {
    val isSimulated: Boolean

    fun write(command: String)

    fun readReply(timeoutMillis: Long): AdapterReadResult

    override fun close()
}
