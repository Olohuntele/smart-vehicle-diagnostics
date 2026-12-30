package com.smartvehiclediagnostics.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SimulatedEcuTest {
    @Test
    fun `normal scenario sends clearly simulated Mode 01 readings`() {
        val ecu = SimulatedEcu(SimulatedEcuScenario.NORMAL_RUNNING)

        assertTrue(ecu.isSimulated)
        val response = ecu.send(bytes(0x01, 0x0C)) as VehicleResponse.Response
        val decoded = PidDecoder.decode(response.bytes, 0x0C)

        assertEquals(DataState.Valid(PidReading.Measurement(1750.0), "rpm"), decoded)
    }

    @Test
    fun `two DTC scenario decodes through the ECU link`() {
        val ecu = SimulatedEcu(SimulatedEcuScenario.TWO_DTCS)
        val response = ecu.send(bytes(0x03, 0x00)) as VehicleResponse.Response
        val parsed = Mode03Parser.parse(response.bytes, expectedCount = 2)

        val decoded = assertInstanceOf(Mode03Result.Decoded::class.java, parsed)
        assertEquals(listOf("P0300", "P0420"), decoded.dtcs.map { it.code })
    }

    @Test
    fun `cylinder one misfire scenario decodes its Mode 03 reply`() {
        val ecu = SimulatedEcu(SimulatedEcuScenario.CYLINDER_1_MISFIRE)
        val response = ecu.send(bytes(0x03, 0x00)) as VehicleResponse.Response

        val decoded = assertInstanceOf(
            Mode03Result.Decoded::class.java,
            Mode03Parser.parse(response.bytes, expectedCount = 1)
        )
        assertEquals(listOf("P0301"), decoded.dtcs.map { it.code })
    }

    @Test
    fun `cylinder one misfire scenario reports MIL on and one code`() {
        val ecu = SimulatedEcu(SimulatedEcuScenario.CYLINDER_1_MISFIRE)
        val response = ecu.send(bytes(0x01, 0x01)) as VehicleResponse.Response

        assertEquals(
            DataState.Valid(PidReading.MonitorStatus(milOn = true, dtcCount = 1), "status"),
            PidDecoder.decode(response.bytes, 0x01)
        )
    }

    @Test
    fun `no response and unsupported PID are explicit`() {
        val silent = SimulatedEcu(SimulatedEcuScenario.ECU_NOT_RESPONDING)
        assertInstanceOf(VehicleResponse.Error::class.java, silent.send(bytes(0x01, 0x0D)))

        val unsupported = SimulatedEcu(SimulatedEcuScenario.UNSUPPORTED_PID)
        val response = unsupported.send(bytes(0x01, 0x0D)) as VehicleResponse.Response
        assertEquals(DataState.Unsupported, PidDecoder.decode(response.bytes, 0x0D))
    }

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }
}
