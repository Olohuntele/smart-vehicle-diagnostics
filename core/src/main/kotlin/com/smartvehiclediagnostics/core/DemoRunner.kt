package com.smartvehiclediagnostics.core

import java.util.Locale

class DemoRunner(
    private val input: () -> String?,
    private val output: (String) -> Unit
) {
    fun run() {
        output("SIMULATED DATA - NOT FROM A REAL VEHICLE")
        while (true) {
            printMenu()
            when (input()?.trim()) {
                null, "0" -> return
                "1" -> runScenario(SimulatedEcuScenario.NORMAL_RUNNING)
                "2" -> runScenario(SimulatedEcuScenario.TWO_DTCS)
                "3" -> runScenario(SimulatedEcuScenario.CYLINDER_1_MISFIRE)
                "4" -> runScenario(SimulatedEcuScenario.ECU_NOT_RESPONDING)
                else -> output("Invalid selection. Please choose 0, 1, 2, 3, or 4.")
            }
        }
    }

    private fun printMenu() {
        output("Select a scenario:")
        output("1 Normal running")
        output("2 Two fault codes")
        output("3 Cylinder 1 misfire")
        output("4 ECU not responding")
        output("0 Exit")
    }

    private fun runScenario(scenario: SimulatedEcuScenario) {
        val link = SimulatedEcu(scenario)
        val session = VehicleSession(link)
        val pids = listOf(0x0C, 0x0D, 0x05, 0x11, 0x01)
        val readings = pids.associateWith { pid -> session.readPid(pid) }
        readings.forEach { (pid, reading) -> printReading(pid, reading) }

        val monitorStatus = when (val state = readings.getValue(0x01).state) {
            is DataState.Valid -> state.value as? PidReading.MonitorStatus
            else -> null
        }
        if (monitorStatus == null) {
            output("Could not read the vehicle's fault-code status, so no report can be given.")
            return
        }
        if (monitorStatus.dtcCount == 0) {
            output("No fault codes are stored.")
            return
        }
        val dtcs = readDtcs(link, monitorStatus.dtcCount) ?: return

        val reportView = chooseReportView() ?: return
        val report = DiagnosticReport(dtcs, DataSource.SIMULATED)
        output(if (reportView == "o") report.renderOwner() else report.renderTechnician())

        val flow = dtcs.firstNotNullOfOrNull(FlowRegistry::forDtc) ?: return
        if (chooseGuidedTroubleshooting() == true) {
            runFlow(flow)
        }
    }

    private fun printReading(pid: Int, reading: Reading<PidReading>) {
        val rendered = when (val state = reading.state) {
            is DataState.Valid -> when (val value = state.value) {
                is PidReading.Measurement -> String.format(Locale.ROOT, "%.1f %s", value.value, state.unit)
                is PidReading.MonitorStatus ->
                    "MIL ${if (value.milOn) "on" else "off"}, ${value.dtcCount} code(s) (${state.unit})"
            }
            DataState.Unsupported -> "not supported"
            DataState.NotDecoded -> "not decoded"
            is DataState.CommFailure -> "communication failure: ${state.reason}"
            DataState.Missing -> "not decoded"
        }
        output("PID 0x${pid.toString(16).uppercase().padStart(2, '0')}: $rendered; Data source: ${reading.source}")
    }

    private fun readDtcs(link: VehicleLink, expectedCount: Int): List<Dtc>? {
        val response = when (val reply = link.send(byteArrayOf(0x03, 0x00))) {
            is VehicleResponse.Response -> reply.bytes
            is VehicleResponse.Error -> {
                output("Mode 03 reply could not be interpreted safely.")
                return null
            }
        }
        return when (val parsed = Mode03Parser.parse(response, expectedCount)) {
            is Mode03Result.Decoded -> {
                output("DTCs: ${parsed.dtcs.joinToString { it.code }}")
                parsed.dtcs
            }
            is Mode03Result.Ambiguous, is Mode03Result.Failure -> {
                output("Mode 03 reply could not be interpreted safely.")
                null
            }
        }
    }

    private fun chooseReportView(): String? {
        while (true) {
            output("Owner or technician view? (o/t)")
            when (input()?.trim()?.lowercase()) {
                null -> return null
                "o" -> return "o"
                "t" -> return "t"
                else -> output("Please enter o or t.")
            }
        }
    }

    private fun chooseGuidedTroubleshooting(): Boolean? {
        while (true) {
            output("Start the guided troubleshooting? (y/n)")
            when (input()?.trim()?.lowercase()) {
                null -> return null
                "y" -> return true
                "n" -> return false
                else -> output("Please enter y or n.")
            }
        }
    }

    private fun runFlow(flow: TroubleshootingFlow) {
        val runner = FlowRunner(flow)
        while (true) {
            val step = runner.currentStep
            output(step.instruction)
            step.safetyNote?.let(output)
            step.outcomes.forEachIndexed { index, outcome -> output("${index + 1}. ${outcome.label}") }
            val selected = readOutcome(step.outcomes.size) ?: return
            when (runner.choose(step.outcomes[selected - 1].label)) {
                is ChooseResult.Advanced -> Unit
                is ChooseResult.Finished -> {
                    output("Flow finished.")
                    printHistory(runner.history)
                    return
                }
                ChooseResult.NeedsFurther -> {
                    output("Flow needs further diagnosis.")
                    printHistory(runner.history)
                    return
                }
                is ChooseResult.UnknownOutcome -> error("Selected outcome was validated before choosing.")
            }
        }
    }

    private fun readOutcome(outcomeCount: Int): Int? {
        while (true) {
            output("Choose an outcome number:")
            val value = input()?.trim() ?: return null
            val selected = value.toIntOrNull()
            if (selected != null && selected in 1..outcomeCount) return selected
            output("Invalid outcome. Enter a number from 1 to $outcomeCount.")
        }
    }

    private fun printHistory(history: List<FlowHistoryEntry>) {
        output("History:")
        history.forEachIndexed { index, entry ->
            output("${index + 1}. ${entry.stepId}: ${entry.chosenLabel}")
        }
    }
}
