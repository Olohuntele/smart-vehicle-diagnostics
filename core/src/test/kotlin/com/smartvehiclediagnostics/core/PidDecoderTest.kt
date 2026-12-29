package com.smartvehiclediagnostics.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

class PidDecoderTest {
    @Test
    fun `decodes supported Mode 01 values`() {
        assertMeasurement(0x0C, byteArrayOf(0x41, 0x0C, 0x1B, 0x58), 1750.0, "rpm")
        assertMeasurement(0x0D, byteArrayOf(0x41, 0x0D, 0x3C), 60.0, "km/h")
        assertMeasurement(0x05, byteArrayOf(0x41, 0x05, 0x5A), 50.0, "C")
        assertMeasurement(0x11, byteArrayOf(0x41, 0x11, 0xFF.toByte()), 100.0, "%")
    }

    @Test
    fun `decodes MIL and DTC count`() {
        val result = PidDecoder.decode(byteArrayOf(0x41, 0x01, 0x82.toByte()), 0x01)

        val valid = assertInstanceOf(DataState.Valid::class.java, result)
        assertEquals(PidReading.MonitorStatus(milOn = true, dtcCount = 2), valid.value)
        assertEquals("status", valid.unit)
    }

    @Test
    fun `reports wrong service PID and short payload as communication failures`() {
        assertInstanceOf(DataState.CommFailure::class.java, PidDecoder.decode(byteArrayOf(0x42, 0x0D, 0x3C), 0x0D))
        assertInstanceOf(DataState.CommFailure::class.java, PidDecoder.decode(byteArrayOf(0x41, 0x05, 0x3C), 0x0D))
        assertInstanceOf(DataState.CommFailure::class.java, PidDecoder.decode(byteArrayOf(0x41, 0x0C, 0x00), 0x0C))
        assertInstanceOf(DataState.CommFailure::class.java, PidDecoder.decode(byteArrayOf(0x41, 0x0D), 0x0D))
    }

    @Test
    fun `maps unsupported negative response to unsupported state`() {
        assertEquals(
            DataState.Unsupported,
            PidDecoder.decode(byteArrayOf(0x7F, 0x01, 0x11), 0x0D)
        )
    }

    @Test
    fun `returns not decoded for an answered but unimplemented PID`() {
        assertEquals(
            DataState.NotDecoded,
            PidDecoder.decode(byteArrayOf(0x41, 0x02, 0x01), 0x02)
        )
    }

    private fun assertMeasurement(pid: Int, payload: ByteArray, expected: Double, unit: String) {
        val result = PidDecoder.decode(payload, pid)
        val valid = assertInstanceOf(DataState.Valid::class.java, result)
        assertEquals(PidReading.Measurement(expected), valid.value)
        assertEquals(unit, valid.unit)
    }
}
