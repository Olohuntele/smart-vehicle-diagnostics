package com.smartvehiclediagnostics.core

sealed interface DtcPairResult {
    data class Decoded(val dtc: Dtc) : DtcPairResult
    data object Padding : DtcPairResult
    data class Invalid(val reason: String) : DtcPairResult
}
