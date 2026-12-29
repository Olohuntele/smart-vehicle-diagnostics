package com.smartvehiclediagnostics.core

sealed interface DtcListResult {
    data class Decoded(val dtcs: List<Dtc>) : DtcListResult
    data class Invalid(val reason: String) : DtcListResult
}
