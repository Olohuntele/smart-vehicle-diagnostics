package com.smartvehiclediagnostics.core

sealed interface VehicleResponse {
    data class Response(val bytes: ByteArray) : VehicleResponse
    data class Error(val reason: String) : VehicleResponse
}
