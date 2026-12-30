package com.smartvehiclediagnostics.core

enum class SimulatedEcuScenario {
    NORMAL_RUNNING,
    TWO_DTCS,
    CYLINDER_1_MISFIRE,
    ECU_NOT_RESPONDING,
    UNSUPPORTED_PID
}
