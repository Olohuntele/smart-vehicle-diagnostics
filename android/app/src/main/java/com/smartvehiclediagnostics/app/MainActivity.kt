package com.smartvehiclediagnostics.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.smartvehiclediagnostics.core.ChooseResult
import com.smartvehiclediagnostics.core.DataSource
import com.smartvehiclediagnostics.core.DataState
import com.smartvehiclediagnostics.core.DiagnosticReportResolution
import com.smartvehiclediagnostics.core.DiagnosticReportResolver
import com.smartvehiclediagnostics.core.FlowRegistry
import com.smartvehiclediagnostics.core.FlowRunner
import com.smartvehiclediagnostics.core.PidReading
import com.smartvehiclediagnostics.core.Reading
import com.smartvehiclediagnostics.core.SimulatedEcu
import com.smartvehiclediagnostics.core.SimulatedEcuScenario
import com.smartvehiclediagnostics.core.Target
import com.smartvehiclediagnostics.core.TroubleshootingFlow
import com.smartvehiclediagnostics.core.VehicleSession
import java.util.Locale

private data class DisplayPid(val pid: Int, val label: String)

private data class ScenarioData(
    val readings: Map<Int, Reading<PidReading>>,
    val reportResolution: DiagnosticReportResolution
)

private sealed interface FlowEnding {
    data object Resolved : FlowEnding
    data object NeedsFurther : FlowEnding
}

private data class FlowProgress(
    val runner: FlowRunner,
    val ending: FlowEnding?,
    val returnedToUntestedTest: Boolean
)

private val displayPids = listOf(
    DisplayPid(0x0C, "RPM"),
    DisplayPid(0x0D, "Speed"),
    DisplayPid(0x05, "Coolant"),
    DisplayPid(0x11, "Throttle"),
    DisplayPid(0x01, "Fault-code status")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ScenarioScreen()
                }
            }
        }
    }
}

@Composable
private fun ScenarioScreen() {
    var selectedScenarioName by rememberSaveable { mutableStateOf<String?>(null) }
    var showOwnerReport by rememberSaveable { mutableStateOf(true) }
    var showGuidedFlow by rememberSaveable { mutableStateOf(false) }
    var chosenOutcomeLabels by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val selectedScenario = selectedScenarioName?.let { SimulatedEcuScenario.valueOf(it) }
    val activeScenario = selectedScenario ?: SimulatedEcuScenario.NORMAL_RUNNING
    BackHandler(enabled = showGuidedFlow || selectedScenario != null) {
        if (showGuidedFlow) {
            showGuidedFlow = false
        } else {
            selectedScenarioName = null
            chosenOutcomeLabels = emptyList()
        }
    }
    val scenarioData = remember(activeScenario) {
        val link = SimulatedEcu(activeScenario)
        val session = VehicleSession(link)
        val readings = displayPids.associate { it.pid to session.readPid(it.pid) }
        ScenarioData(
            readings,
            DiagnosticReportResolver.resolve(link, checkNotNull(readings[0x01]))
        )
    }
    val readings = scenarioData.readings
    val bannerReading = checkNotNull(readings[0x01])

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
    ) {
        SimulationBanner(bannerReading)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (selectedScenario == null) {
                Text("Vehicle diagnostics", style = MaterialTheme.typography.headlineMedium)
                Text("Choose a simulator scenario")
                SimulatedEcuScenario.entries.forEach { scenario ->
                    Button(
                        onClick = {
                            selectedScenarioName = scenario.name
                            showGuidedFlow = false
                            chosenOutcomeLabels = emptyList()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(scenario.name)
                    }
                }
            } else {
                if (showGuidedFlow) {
                    val flow = (scenarioData.reportResolution as? DiagnosticReportResolution.Ready)
                        ?.dtcs
                        ?.firstNotNullOfOrNull(FlowRegistry::forDtc)
                        ?: error("Guided flow was opened without a matching fault code.")
                    val progress = remember(flow, chosenOutcomeLabels) {
                        replayFlow(flow, chosenOutcomeLabels)
                    }
                    GuidedFlowScreen(
                        flow = flow,
                        progress = progress,
                        onOutcomeSelected = { label ->
                            chosenOutcomeLabels = chosenOutcomeLabels + label
                        },
                        onBackToReport = { showGuidedFlow = false },
                        onStartOver = { chosenOutcomeLabels = emptyList() }
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(activeScenario.name, style = MaterialTheme.typography.headlineSmall)
                        Button(
                            onClick = {
                                selectedScenarioName = null
                                chosenOutcomeLabels = emptyList()
                            }
                        ) {
                            Text("Back")
                        }
                    }
                    displayPids.forEach { displayPid ->
                        PidCard(displayPid, checkNotNull(readings[displayPid.pid]))
                    }
                    ReportSection(
                        resolution = scenarioData.reportResolution,
                        showOwnerReport = showOwnerReport,
                        onOwnerSelected = { showOwnerReport = true },
                        onTechnicianSelected = { showOwnerReport = false },
                        onStartGuidedCheck = { showGuidedFlow = true }
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun ReportSection(
    resolution: DiagnosticReportResolution,
    showOwnerReport: Boolean,
    onOwnerSelected: () -> Unit,
    onTechnicianSelected: () -> Unit,
    onStartGuidedCheck: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Report", style = MaterialTheme.typography.titleLarge)
            when (resolution) {
                DiagnosticReportResolution.StatusUnavailable ->
                    Text("Could not read the vehicle's fault-code status, so no report can be given.")
                DiagnosticReportResolution.NoFaultCodes ->
                    Text("No fault codes are stored.")
                DiagnosticReportResolution.CouldNotInterpretMode03 ->
                    Text("Mode 03 reply could not be interpreted safely.")
                is DiagnosticReportResolution.Ready -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (showOwnerReport) {
                            Button(onClick = onOwnerSelected) { Text("Owner") }
                            OutlinedButton(onClick = onTechnicianSelected) { Text("Technician") }
                        } else {
                            OutlinedButton(onClick = onOwnerSelected) { Text("Owner") }
                            Button(onClick = onTechnicianSelected) { Text("Technician") }
                        }
                    }
                    Text(
                        if (showOwnerReport) resolution.report.renderOwner()
                        else resolution.report.renderTechnician()
                    )
                    if (resolution.dtcs.any { FlowRegistry.forDtc(it) != null }) {
                        Button(
                            onClick = onStartGuidedCheck,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Start guided check")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GuidedFlowScreen(
    flow: TroubleshootingFlow,
    progress: FlowProgress,
    onOutcomeSelected: (String) -> Unit,
    onBackToReport: () -> Unit,
    onStartOver: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(flow.title, style = MaterialTheme.typography.headlineSmall)
            OutlinedButton(onClick = onBackToReport) {
                Text("Back to report")
            }
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            Text(
                "Guidance status: ${flow.reviewStatus}",
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodySmall
            )
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    progress.runner.currentStep.kind.name,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(progress.runner.currentStep.instruction)
                progress.runner.currentStep.safetyNote?.let { Text(it) }
            }
        }
        if (progress.returnedToUntestedTest) {
            Text("Returned to an untested test", style = MaterialTheme.typography.bodyMedium)
        }
        when (progress.ending) {
            null -> progress.runner.currentStep.outcomes.forEach { outcome ->
                Button(
                    onClick = { onOutcomeSelected(outcome.label) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(outcome.label)
                }
            }
            FlowEnding.Resolved -> Text("Resolved", style = MaterialTheme.typography.titleMedium)
            FlowEnding.NeedsFurther ->
                Text("Needs further diagnosis", style = MaterialTheme.typography.titleMedium)
        }
        if (progress.ending != null) {
            Text("History", style = MaterialTheme.typography.titleMedium)
            progress.runner.history.forEachIndexed { index, entry ->
                Text("${index + 1}. ${entry.stepId}: ${entry.chosenLabel}")
            }
            OutlinedButton(onClick = onStartOver) {
                Text("Start over")
            }
        }
    }
}

private fun replayFlow(flow: TroubleshootingFlow, chosenOutcomeLabels: List<String>): FlowProgress {
    val runner = FlowRunner(flow)
    var ending: FlowEnding? = null
    var returnedToUntestedTest = false
    for (label in chosenOutcomeLabels) {
        val returnsToTest = runner.currentStep.outcomes
            .firstOrNull { it.label == label }
            ?.target == Target.ReturnToUntestedTest
        returnedToUntestedTest = false
        when (runner.choose(label)) {
            is ChooseResult.Advanced -> returnedToUntestedTest = returnsToTest
            is ChooseResult.Finished -> {
                ending = FlowEnding.Resolved
                break
            }
            ChooseResult.NeedsFurther -> {
                ending = FlowEnding.NeedsFurther
                break
            }
            is ChooseResult.UnknownOutcome ->
                error("Could not replay saved guided-check outcome '$label'.")
        }
    }
    return FlowProgress(runner, ending, returnedToUntestedTest)
}

@Composable
private fun SimulationBanner(reading: Reading<PidReading>) {
    val message = when (reading.source) {
        DataSource.SIMULATED -> "SIMULATED DATA - NOT FROM A REAL VEHICLE"
        DataSource.REAL -> "REAL VEHICLE DATA"
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFC107))
    ) {
        Text(
            text = message,
            modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.titleSmall,
            color = Color(0xFF1F1B00)
        )
    }
}

@Composable
private fun PidCard(displayPid: DisplayPid, reading: Reading<PidReading>) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(displayPid.label, style = MaterialTheme.typography.titleMedium)
            Text(reading.valueDescription())
            Text("Data state: ${reading.stateName()}")
            Text("Source: ${reading.source}")
        }
    }
}

private fun Reading<PidReading>.stateName(): String =
    when (state) {
        is DataState.Valid -> "Valid"
        DataState.Unsupported -> "Unsupported"
        DataState.NotDecoded -> "NotDecoded"
        is DataState.CommFailure -> "CommFailure"
        DataState.Missing -> "Missing"
    }

private fun Reading<PidReading>.valueDescription(): String =
    when (val result = state) {
        is DataState.Valid -> when (val value = result.value) {
            is PidReading.Measurement ->
                String.format(Locale.ROOT, "%.1f %s", value.value, result.unit)
            is PidReading.MonitorStatus ->
                "MIL ${if (value.milOn) "on" else "off"}, ${value.dtcCount} fault code(s)"
        }
        DataState.Unsupported -> "Unsupported by ECU"
        DataState.NotDecoded -> "Response was not decoded"
        is DataState.CommFailure -> result.reason
        DataState.Missing -> "No reading available"
    }
