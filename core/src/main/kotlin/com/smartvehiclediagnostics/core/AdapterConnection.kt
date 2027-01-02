package com.smartvehiclediagnostics.core

data class AdapterReadResult(
    // Includes '>' when received; on timeout this holds any partial reply.
    val rawReply: String,
    val timedOut: Boolean,
    val discardedBeforeCommand: String = ""
)

interface AdapterConnection : AutoCloseable {
    val isSimulated: Boolean

    fun write(command: String)

    fun takeDiscardedBytes(): String = ""

    fun readReply(timeoutMillis: Long): AdapterReadResult

    override fun close()
}
