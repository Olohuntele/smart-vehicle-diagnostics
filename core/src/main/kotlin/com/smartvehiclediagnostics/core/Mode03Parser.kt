package com.smartvehiclediagnostics.core

object Mode03Parser {
    // ECU payload conventions differ, so neither count-byte nor pairs-only framing is assumed.
    fun parse(payload: ByteArray, expectedCount: Int? = null): Mode03Result {
        if (expectedCount != null && expectedCount !in 0..127) {
            return Mode03Result.Failure("Expected DTC count must be between 0 and 127")
        }
        if (payload.isEmpty() || (payload[0].toInt() and 0xFF) != 0x43) {
            return Mode03Result.Failure("Mode 03 payload must start with service byte 0x43")
        }

        val countByteCandidate = parseCountByte(payload)
        val pairsOnlyCandidate = parsePairsOnly(payload)
        if (expectedCount == null) {
            return Mode03Result.Ambiguous(countByteCandidate, pairsOnlyCandidate)
        }

        val countMatches = countByteCandidate.matches(expectedCount)
        val pairsMatch = pairsOnlyCandidate.matches(expectedCount)
        return when {
            countMatches && !pairsMatch -> countByteCandidate.toResult(Mode03Interpretation.COUNT_BYTE)
            pairsMatch && !countMatches -> pairsOnlyCandidate.toResult(Mode03Interpretation.PAIRS_ONLY)
            else -> Mode03Result.Ambiguous(countByteCandidate, pairsOnlyCandidate)
        }
    }

    private fun parseCountByte(payload: ByteArray): Mode03Candidate {
        if (payload.size < 2) return Mode03Candidate.Invalid("Count-byte interpretation is missing its count")

        val count = payload[1].toInt() and 0xFF
        val pairBytes = count * 2
        val dataStart = 2
        val dataEnd = dataStart + pairBytes
        if (payload.size < dataEnd) {
            return Mode03Candidate.Invalid("Count-byte interpretation is missing declared DTC bytes")
        }

        if ((dataEnd until payload.size).any { payload[it].toInt() != 0 }) {
            return Mode03Candidate.Invalid("Count-byte interpretation has non-padding trailing bytes")
        }
        return payload.decodeRange(dataStart, dataEnd)
    }

    private fun parsePairsOnly(payload: ByteArray): Mode03Candidate = payload.decodeRange(1, payload.size)

    private fun ByteArray.decodeRange(start: Int, end: Int): Mode03Candidate =
        when (val result = DtcDecoder.decode(copyOfRange(start, end))) {
            is DtcListResult.Decoded -> Mode03Candidate.Decoded(result.dtcs)
            is DtcListResult.Invalid -> Mode03Candidate.Invalid(result.reason)
        }

    private fun Mode03Candidate.matches(expectedCount: Int): Boolean =
        this is Mode03Candidate.Decoded && dtcs.size == expectedCount

    private fun Mode03Candidate.toResult(interpretation: Mode03Interpretation): Mode03Result =
        when (this) {
            is Mode03Candidate.Decoded -> Mode03Result.Decoded(dtcs, interpretation)
            is Mode03Candidate.Invalid -> Mode03Result.Ambiguous(
                countByteCandidate = this,
                pairsOnlyCandidate = this
            )
        }
}
