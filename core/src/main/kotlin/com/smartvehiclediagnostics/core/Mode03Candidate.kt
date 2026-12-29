package com.smartvehiclediagnostics.core

sealed interface Mode03Candidate {
    data class Decoded(val dtcs: List<Dtc>) : Mode03Candidate
    data class Invalid(val reason: String) : Mode03Candidate
}
