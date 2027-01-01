package com.smartvehiclediagnostics.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DiagnosticReportResolverTest {
    @Test
    fun `unavailable monitor status does not request Mode 03`() {
        val link = StubVehicleLink(response(0x43))
        val reading = Reading<PidReading>(
            DataState.CommFailure("No response"),
            DataSource.SIMULATED
        )

        assertSame(
            DiagnosticReportResolution.StatusUnavailable,
            DiagnosticReportResolver.resolve(link, reading)
        )
        assertTrue(link.requests.isEmpty())
    }

    @Test
    fun `zero fault codes skips Mode 03`() {
        val link = StubVehicleLink(response(0x43))

        assertSame(
            DiagnosticReportResolution.NoFaultCodes,
            DiagnosticReportResolver.resolve(link, statusReading(0))
        )
        assertTrue(link.requests.isEmpty())
    }

    @Test
    fun `matching Mode 03 response creates a report with the reading source`() {
        val link = StubVehicleLink(response(0x43, 0x02, 0x03, 0x00, 0x04, 0x20))

        val ready = assertInstanceOf(
            DiagnosticReportResolution.Ready::class.java,
            DiagnosticReportResolver.resolve(link, statusReading(2))
        )

        assertEquals(listOf("P0300", "P0420"), ready.dtcs.map { it.code })
        assertEquals(DataSource.SIMULATED, ready.report.dataSource)
        assertEquals(listOf(0x03, 0x00), link.requests.single().map { it.toInt() and 0xFF })
    }

    @Test
    fun `ambiguous Mode 03 response is not turned into a report`() {
        val link = StubVehicleLink(response(0x43, 0x02, 0x03, 0x00, 0x04, 0x20))

        assertSame(
            DiagnosticReportResolution.CouldNotInterpretMode03,
            DiagnosticReportResolver.resolve(link, statusReading(3))
        )
    }

    @Test
    fun `Mode 03 failure or communication error is not turned into a report`() {
        val responses = listOf(
            response(0x41, 0x00),
            VehicleResponse.Error("ECU did not respond")
        )

        responses.forEach { response ->
            val link = StubVehicleLink(response)
            assertSame(
                DiagnosticReportResolution.CouldNotInterpretMode03,
                DiagnosticReportResolver.resolve(link, statusReading(1))
            )
        }
    }

    private fun statusReading(count: Int): Reading<PidReading> = Reading(
        DataState.Valid<PidReading>(
            PidReading.MonitorStatus(milOn = count > 0, dtcCount = count),
            "status"
        ),
        DataSource.SIMULATED
    )

    private fun response(vararg bytes: Int) =
        VehicleResponse.Response(ByteArray(bytes.size) { bytes[it].toByte() })

    private class StubVehicleLink(private val response: VehicleResponse) : VehicleLink {
        override val isSimulated: Boolean = true
        val requests = mutableListOf<ByteArray>()

        override fun send(request: ByteArray): VehicleResponse {
            requests += request.copyOf()
            return response
        }
    }
}
