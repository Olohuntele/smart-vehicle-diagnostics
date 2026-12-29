package com.smartvehiclediagnostics.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

class SupportedPidsTest {
    @Test
    fun `decodes highest bit as first PID`() {
        assertSupported(0x00, bytes(0x41, 0x00, 0x80, 0x00, 0x00, 0x00), setOf(0x01))
        assertSupported(0x20, bytes(0x41, 0x20, 0x80, 0x00, 0x00, 0x00), setOf(0x21))
    }

    @Test
    fun `decodes last bit as range end PID`() {
        assertSupported(0x00, bytes(0x41, 0x00, 0x00, 0x00, 0x00, 0x01), setOf(0x20))
    }

    @Test
    fun `decodes all supported PIDs`() {
        assertSupported(0x00, bytes(0x41, 0x00, 0xFF, 0xFF, 0xFF, 0xFF), (0x01..0x20).toSet())
    }

    @Test
    fun `rejects wrong service base and short payload`() {
        assertInstanceOf(SupportedPidsResult.Failure::class.java, SupportedPids.decode(bytes(0x42, 0x00, 0, 0, 0, 0), 0x00))
        assertInstanceOf(SupportedPidsResult.Failure::class.java, SupportedPids.decode(bytes(0x41, 0x20, 0, 0, 0, 0), 0x00))
        assertInstanceOf(SupportedPidsResult.Failure::class.java, SupportedPids.decode(bytes(0x41, 0x00, 0, 0, 0), 0x00))
    }

    private fun assertSupported(base: Int, payload: ByteArray, expected: Set<Int>) {
        val result = assertInstanceOf(SupportedPidsResult.Decoded::class.java, SupportedPids.decode(payload, base))
        assertEquals(expected, result.pids)
    }

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }
}
