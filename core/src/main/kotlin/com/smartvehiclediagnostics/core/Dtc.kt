package com.smartvehiclediagnostics.core

@JvmInline
value class Dtc private constructor(val code: String) {
    companion object {
        // Strict syntax validation prevents malformed codes from entering diagnostic results.
        fun create(input: String): DtcValidationResult {
            val normalized = input.uppercase()
            if (!normalized.matches(Regex("[PCBU][0-9A-F]{4}"))) {
                return DtcValidationResult.Invalid("DTC must be a letter P, C, B, or U followed by four hex digits")
            }
            return DtcValidationResult.Valid(Dtc(normalized))
        }
    }
}
