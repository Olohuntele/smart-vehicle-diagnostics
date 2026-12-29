package com.smartvehiclediagnostics.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

class VehicleSessionTest {
    @Test
    fun `simulated ECU reading is tagged simulated`() {
        val reading = VehicleSession(SimulatedEcu(SimulatedEcuScenario.NORMAL_RUNNING)).readPid(0x0D)

        assertEquals(DataSource.SIMULATED, reading.source)
        assertEquals(DataState.Valid(PidReading.Measurement(60.0), "km/h"), reading.state)
    }

    @Test
    fun `real link test double reading is tagged real`() {
        val link = object : VehicleLink {
            override val isSimulated = false
            override fun send(request: ByteArray): VehicleResponse =
                VehicleResponse.Response(byteArrayOf(0x41, 0x0D, 0x3C))
        }

        val reading = VehicleSession(link).readPid(0x0D)

        assertEquals(DataSource.REAL, reading.source)
        assertEquals(DataState.Valid(PidReading.Measurement(60.0), "km/h"), reading.state)
    }

    @Test
    fun `no response returns a communication failure with source`() {
        val reading = VehicleSession(SimulatedEcu(SimulatedEcuScenario.ECU_NOT_RESPONDING)).readPid(0x0D)

        assertEquals(DataSource.SIMULATED, reading.source)
        assertInstanceOf(DataState.CommFailure::class.java, reading.state)
    }
}
