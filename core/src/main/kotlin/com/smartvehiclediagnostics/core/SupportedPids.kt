package com.smartvehiclediagnostics.core

object SupportedPids {
    private val validBases = setOf(0x00, 0x20, 0x40, 0x60)

    // The bitmap is MSB-first; its final bit also advertises support for the next range PID.
    fun decode(payload: ByteArray, base: Int): SupportedPidsResult {
        if (base !in validBases) {
            return SupportedPidsResult.Failure("Base PID must be one of 0x00, 0x20, 0x40, or 0x60")
        }
        if (payload.size < 6) {
            return SupportedPidsResult.Failure("Supported-PID response is missing bitmap bytes")
        }
        if ((payload[0].toInt() and 0xFF) != 0x41) {
            return SupportedPidsResult.Failure("Expected Mode 01 response service 0x41")
        }
        if ((payload[1].toInt() and 0xFF) != base) {
            return SupportedPidsResult.Failure("Supported-PID response base does not match the request")
        }

        val supported = buildSet {
            for (bitIndex in 0 until 32) {
                val byteValue = payload[2 + bitIndex / 8].toInt() and 0xFF
                val mask = 1 shl (7 - bitIndex % 8)
                if ((byteValue and mask) != 0) add(base + bitIndex + 1)
            }
        }
        return SupportedPidsResult.Decoded(supported)
    }
}
