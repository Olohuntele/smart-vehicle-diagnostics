package com.smartvehiclediagnostics.core

sealed interface PidReading {
    data class Measurement(val value: Double) : PidReading
    data class MonitorStatus(val milOn: Boolean, val dtcCount: Int) : PidReading
}
