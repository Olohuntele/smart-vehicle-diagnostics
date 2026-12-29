package com.smartvehiclediagnostics.core

interface VehicleLink {
    val isSimulated: Boolean

    fun send(request: ByteArray): VehicleResponse
}
