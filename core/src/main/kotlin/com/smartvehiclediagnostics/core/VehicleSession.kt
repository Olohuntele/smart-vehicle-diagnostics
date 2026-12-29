package com.smartvehiclediagnostics.core

class VehicleSession(private val link: VehicleLink) {
    // Keep source metadata attached even on failure so callers never present simulation as live data.
    fun readPid(pid: Int): Reading<PidReading> {
        val source = if (link.isSimulated) DataSource.SIMULATED else DataSource.REAL
        if (pid !in 0..0xFF) {
            return Reading(DataState.CommFailure("Requested PID must be between 0 and 255"), source)
        }

        val request = byteArrayOf(0x01, pid.toByte())
        val state = when (val response = link.send(request)) {
            is VehicleResponse.Response -> PidDecoder.decode(response.bytes, pid)
            is VehicleResponse.Error -> DataState.CommFailure(response.reason)
        }
        return Reading(state, source)
    }
}
