package com.smartvehiclediagnostics.core

sealed interface SupportedPidsResult {
    data class Decoded(val pids: Set<Int>) : SupportedPidsResult
    data class Failure(val reason: String) : SupportedPidsResult
}
