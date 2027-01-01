package com.smartvehiclediagnostics.core

sealed interface DiagnosticReportResolution {
    data object StatusUnavailable : DiagnosticReportResolution
    data object NoFaultCodes : DiagnosticReportResolution
    data object CouldNotInterpretMode03 : DiagnosticReportResolution
    data class Ready(val dtcs: List<Dtc>, val report: DiagnosticReport) : DiagnosticReportResolution
}

object DiagnosticReportResolver {
    fun resolve(
        link: VehicleLink,
        statusReading: Reading<PidReading>
    ): DiagnosticReportResolution {
        val monitorStatus = when (val state = statusReading.state) {
            is DataState.Valid -> state.value as? PidReading.MonitorStatus
            else -> null
        } ?: return DiagnosticReportResolution.StatusUnavailable

        if (monitorStatus.dtcCount == 0) {
            return DiagnosticReportResolution.NoFaultCodes
        }

        val payload = when (val response = link.send(byteArrayOf(0x03, 0x00))) {
            is VehicleResponse.Response -> response.bytes
            is VehicleResponse.Error -> return DiagnosticReportResolution.CouldNotInterpretMode03
        }

        return when (val parsed = Mode03Parser.parse(payload, monitorStatus.dtcCount)) {
            is Mode03Result.Decoded -> DiagnosticReportResolution.Ready(
                parsed.dtcs,
                DiagnosticReport(parsed.dtcs, statusReading.source)
            )
            is Mode03Result.Ambiguous, is Mode03Result.Failure ->
                DiagnosticReportResolution.CouldNotInterpretMode03
        }
    }
}
