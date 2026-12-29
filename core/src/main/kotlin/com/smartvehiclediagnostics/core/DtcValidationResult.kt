package com.smartvehiclediagnostics.core

sealed interface DtcValidationResult {
    data class Valid(val dtc: Dtc) : DtcValidationResult
    data class Invalid(val reason: String) : DtcValidationResult
}
