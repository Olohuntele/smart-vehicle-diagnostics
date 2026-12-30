package com.smartvehiclediagnostics.core

// The name and flag identify synthetic replies so they are not mistaken for vehicle measurements.
class SimulatedEcu(private val scenario: SimulatedEcuScenario) : VehicleLink {
    override val isSimulated: Boolean = true

    override fun send(request: ByteArray): VehicleResponse {
        if (scenario == SimulatedEcuScenario.ECU_NOT_RESPONDING) {
            return VehicleResponse.Error("Simulated ECU is not responding")
        }
        if (request.size != 2) return VehicleResponse.Error("Simulated ECU expects a two-byte request")

        val service = request[0].toInt() and 0xFF
        val pid = request[1].toInt() and 0xFF
        if (scenario == SimulatedEcuScenario.UNSUPPORTED_PID && service == 0x01) {
            return response(0x7F, 0x01, 0x11)
        }

        return when (service) {
            0x01 -> mode01(pid)
            0x03 -> when (scenario) {
                SimulatedEcuScenario.TWO_DTCS -> response(0x43, 0x02, 0x03, 0x00, 0x04, 0x20)
                SimulatedEcuScenario.CYLINDER_1_MISFIRE -> response(0x43, 0x01, 0x03, 0x01)
                else -> response(0x43)
            }
            else -> response(0x7F, service, 0x11)
        }
    }

    private fun mode01(pid: Int): VehicleResponse =
        when (pid) {
            0x01 -> response(
                0x41,
                0x01,
                when (scenario) {
                    SimulatedEcuScenario.TWO_DTCS -> 0x02
                    SimulatedEcuScenario.CYLINDER_1_MISFIRE -> 0x81
                    else -> 0x00
                }
            )
            0x05 -> response(0x41, 0x05, 0x5A)
            0x0C -> response(0x41, 0x0C, 0x1B, 0x58)
            0x0D -> response(0x41, 0x0D, 0x3C)
            0x11 -> response(0x41, 0x11, 0x80)
            else -> response(0x7F, 0x01, 0x12)
        }

    private fun response(vararg bytes: Int): VehicleResponse.Response =
        VehicleResponse.Response(ByteArray(bytes.size) { bytes[it].toByte() })
}
