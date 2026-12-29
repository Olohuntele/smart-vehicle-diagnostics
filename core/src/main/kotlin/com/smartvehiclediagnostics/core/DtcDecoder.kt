package com.smartvehiclediagnostics.core

object DtcDecoder {
    // OBD-II encodes the family and first digit in A, followed by three hex nibbles.
    fun decodePair(a: Int, b: Int): DtcPairResult {
        if (a !in 0..0xFF || b !in 0..0xFF) {
            return DtcPairResult.Invalid("DTC bytes must each be between 0 and 255")
        }
        if (a == 0 && b == 0) return DtcPairResult.Padding

        val family = when ((a shr 6) and 0x03) {
            0 -> 'P'
            1 -> 'C'
            2 -> 'B'
            else -> 'U'
        }
        val code = buildString {
            append(family)
            append(((a shr 4) and 0x03).toString(16))
            append((a and 0x0F).toString(16))
            append(((b shr 4) and 0x0F).toString(16))
            append((b and 0x0F).toString(16))
        }.uppercase()
        return when (val validation = Dtc.create(code)) {
            is DtcValidationResult.Valid -> DtcPairResult.Decoded(validation.dtc)
            is DtcValidationResult.Invalid -> DtcPairResult.Invalid(validation.reason)
        }
    }

    // Empty data means no codes; an unmatched byte is reported instead of silently dropped.
    fun decode(bytes: ByteArray): DtcListResult {
        if (bytes.size % 2 != 0) return DtcListResult.Invalid("DTC data contains an unmatched byte")

        val dtcs = mutableListOf<Dtc>()
        var index = 0
        while (index < bytes.size) {
            when (val result = decodePair(bytes[index].toInt() and 0xFF, bytes[index + 1].toInt() and 0xFF)) {
                is DtcPairResult.Decoded -> dtcs += result.dtc
                DtcPairResult.Padding -> Unit
                is DtcPairResult.Invalid -> return DtcListResult.Invalid(result.reason)
            }
            index += 2
        }
        return DtcListResult.Decoded(dtcs)
    }
}
