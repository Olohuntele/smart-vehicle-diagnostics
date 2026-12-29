package com.smartvehiclediagnostics.core

object PidDecoder {
    // Explicit service/PID checks prevent valid-looking bytes from being misread as another signal.
    fun decode(payload: ByteArray, requestedPid: Int): DataState<PidReading> {
        if (requestedPid !in 0..0xFF) return DataState.CommFailure("Requested PID must be between 0 and 255")
        if (payload.size < 3) return DataState.CommFailure("Mode 01 response is too short")

        val service = payload[0].toInt() and 0xFF
        val responsePid = payload[1].toInt() and 0xFF
        if (service == 0x7F) {
            if (responsePid != 0x01) return DataState.CommFailure("Negative response is for a different service")
            val reasonCode = payload[2].toInt() and 0xFF
            return if (reasonCode == 0x11 || reasonCode == 0x12) {
                DataState.Unsupported
            } else {
                DataState.CommFailure("ECU rejected Mode 01 request with code 0x${reasonCode.toString(16)}")
            }
        }
        if (service != 0x41) return DataState.CommFailure("Expected Mode 01 response service 0x41")
        if (responsePid != requestedPid) return DataState.CommFailure("Response PID does not match the request")

        val requiredSize = if (requestedPid == 0x0C) 4 else 3
        if (payload.size < requiredSize) return DataState.CommFailure("Mode 01 response is missing PID data bytes")

        val a = payload[2].toInt() and 0xFF
        val b = if (payload.size >= 4) payload[3].toInt() and 0xFF else 0
        return when (requestedPid) {
            0x0C -> valid(PidReading.Measurement((256 * a + b) / 4.0), "rpm")
            0x0D -> valid(PidReading.Measurement(a.toDouble()), "km/h")
            0x05 -> valid(PidReading.Measurement((a - 40).toDouble()), "C")
            0x11 -> valid(PidReading.Measurement(a * 100.0 / 255.0), "%")
            0x01 -> valid(PidReading.MonitorStatus((a and 0x80) != 0, a and 0x7F), "status")
            else -> DataState.Unsupported
        }
    }

    private fun valid(value: PidReading, unit: String): DataState.Valid<PidReading> =
        DataState.Valid(value, unit)
}
