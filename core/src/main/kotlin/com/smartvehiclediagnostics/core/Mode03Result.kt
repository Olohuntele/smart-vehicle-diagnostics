package com.smartvehiclediagnostics.core

sealed interface Mode03Result {
    data class Decoded(val dtcs: List<Dtc>, val interpretation: Mode03Interpretation) : Mode03Result
    data class Ambiguous(
        val countByteCandidate: Mode03Candidate,
        val pairsOnlyCandidate: Mode03Candidate
    ) : Mode03Result
    data class Failure(val reason: String) : Mode03Result
}
