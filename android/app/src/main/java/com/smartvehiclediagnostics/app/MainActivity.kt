package com.smartvehiclediagnostics.app

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.smartvehiclediagnostics.core.ChooseResult
import com.smartvehiclediagnostics.core.DataSource
import com.smartvehiclediagnostics.core.DataState
import com.smartvehiclediagnostics.core.DiagnosticReportResolution
import com.smartvehiclediagnostics.core.DiagnosticReportResolver
import com.smartvehiclediagnostics.core.Elm327InitializationResult
import com.smartvehiclediagnostics.core.Elm327Link
import com.smartvehiclediagnostics.core.FlowRegistry
import com.smartvehiclediagnostics.core.FlowRunner
import com.smartvehiclediagnostics.core.PidReading
import com.smartvehiclediagnostics.core.Reading
import com.smartvehiclediagnostics.core.SimulatedEcu
import com.smartvehiclediagnostics.core.SimulatedEcuScenario
import com.smartvehiclediagnostics.core.StreamAdapterConnection
import com.smartvehiclediagnostics.core.Target
import com.smartvehiclediagnostics.core.TroubleshootingFlow
import com.smartvehiclediagnostics.core.VehicleSession
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private data class DisplayPid(val pid: Int, val label: String)

private data class ScenarioData(
    val readings: Map<Int, Reading<PidReading>>,
    val reportResolution: DiagnosticReportResolution
)

private data class PairedAdapterDevice(
    val name: String,
    val address: String,
    val device: BluetoothDevice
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

private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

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
    var destination by rememberSaveable { mutableStateOf("home") }
    when (destination) {
        "simulator" -> SimulatorScreen(onHome = { destination = "home" })
        "real" -> RealAdapterScreen(onBack = { destination = "home" })
        else -> HomeScreen(
            onSimulator = { destination = "simulator" },
            onRealAdapter = { destination = "real" }
        )
    }
}

@Composable
private fun HomeScreen(onSimulator: () -> Unit, onRealAdapter: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Vehicle diagnostics", style = MaterialTheme.typography.headlineMedium)
        Button(onClick = onSimulator, modifier = Modifier.fillMaxWidth()) {
            Text("Simulator scenarios")
        }
        OutlinedButton(onClick = onRealAdapter, modifier = Modifier.fillMaxWidth()) {
            Text("Real adapter (experimental)")
        }
    }
}

@Composable
private fun SimulatorScreen(onHome: () -> Unit) {
    var selectedScenarioName by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedScenario = selectedScenarioName?.let { SimulatedEcuScenario.valueOf(it) }
    val activeScenario = selectedScenario ?: SimulatedEcuScenario.NORMAL_RUNNING
    BackHandler(enabled = true) {
        if (selectedScenario != null) selectedScenarioName = null else onHome()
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

    if (selectedScenario == null) {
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
                Text("Vehicle diagnostics", style = MaterialTheme.typography.headlineMedium)
                Text("Choose a simulator scenario")
                OutlinedButton(onClick = onHome) {
                    Text("Back to start")
                }
                SimulatedEcuScenario.entries.forEach { scenario ->
                    Button(
                        onClick = { selectedScenarioName = scenario.name },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(scenario.name)
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    } else {
        DiagnosticsContent(
            title = activeScenario.name,
            readings = readings,
            resolution = scenarioData.reportResolution,
            onBack = { selectedScenarioName = null }
        )
    }
}

@Composable
private fun DiagnosticsContent(
    title: String,
    readings: Map<Int, Reading<PidReading>>,
    resolution: DiagnosticReportResolution,
    onBack: () -> Unit,
    backLabel: String = "Back",
    adapterIdentity: String? = null,
    transcriptProvider: (() -> String)? = null,
    connectionLostMessage: String? = null,
    experimental: Boolean = false
) {
    var showOwnerReport by rememberSaveable { mutableStateOf(true) }
    var showGuidedFlow by rememberSaveable { mutableStateOf(false) }
    var chosenOutcomeLabels by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var showTranscript by rememberSaveable { mutableStateOf(false) }
    var transcriptText by remember { mutableStateOf("") }
    val bannerReading = checkNotNull(readings[0x01])

    BackHandler(enabled = true) {
        if (showGuidedFlow) showGuidedFlow = false else onBack()
    }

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
            if (experimental) {
                Text("Real-vehicle support is experimental and has not been verified on real cars.")
            }
            adapterIdentity?.let {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Reported by the adapter; may not be genuine")
                        Text(it)
                    }
                }
            }
            if (connectionLostMessage != null) {
                Text(connectionLostMessage, color = MaterialTheme.colorScheme.error)
            }
            if (transcriptProvider != null) {
                OutlinedButton(
                    onClick = {
                        transcriptText = transcriptProvider()
                        showTranscript = true
                    }
                ) {
                    Text("Transcript")
                }
            }
            if (showGuidedFlow) {
                val flow = (resolution as? DiagnosticReportResolution.Ready)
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
                    Text(title, style = MaterialTheme.typography.headlineSmall)
                    Button(onClick = onBack) { Text(backLabel) }
                }
                displayPids.forEach { displayPid ->
                    PidCard(displayPid, checkNotNull(readings[displayPid.pid]))
                }
                ReportSection(
                    resolution = resolution,
                    showOwnerReport = showOwnerReport,
                    onOwnerSelected = { showOwnerReport = true },
                    onTechnicianSelected = { showOwnerReport = false },
                    onStartGuidedCheck = { showGuidedFlow = true }
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }

    if (showTranscript) TranscriptDialog(transcriptText) { showTranscript = false }
}

@Composable
private fun RealAdapterScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    val executor = remember { Executors.newSingleThreadExecutor() }
    val cancelled = remember { AtomicBoolean(false) }
    val socketReference = remember { AtomicReference<BluetoothSocket?>(null) }
    val linkReference = remember { AtomicReference<Elm327Link?>(null) }
    var pairedDevices by remember { mutableStateOf<List<PairedAdapterDevice>>(emptyList()) }
    var isBusy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Pair the adapter in Android Bluetooth settings, then load paired devices.") }
    var error by remember { mutableStateOf<String?>(null) }
    var identity by remember { mutableStateOf<String?>(null) }
    var transcriptLink by remember { mutableStateOf<Elm327Link?>(null) }
    var data by remember { mutableStateOf<ScenarioData?>(null) }
    var connectionLostMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            cancelled.set(true)
            executor.shutdownNow()
            Thread({
                try {
                    socketReference.getAndSet(null)?.close()
                } catch (_: IOException) {}
                try {
                    linkReference.getAndSet(null)?.close()
                } catch (_: IOException) {}
            }, "elm327-bluetooth-cleanup").apply {
                isDaemon = true
                start()
            }
        }
    }

    val updateOnUi: ((() -> Unit) -> Unit) = { update ->
        activity.runOnUiThread {
            if (!cancelled.get()) update()
        }
    }

    fun finishWithError(message: String) {
        updateOnUi {
            error = message
            isBusy = false
        }
    }

    val loadPairedDevices: () -> Unit = {
        if (!cancelled.get()) {
            isBusy = true
            error = null
            message = "Looking for paired Bluetooth devices..."
            executor.execute {
                try {
                    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
                    when {
                        adapter == null -> updateOnUi {
                            message = "Bluetooth is not available on this device."
                            isBusy = false
                        }
                        !adapter.isEnabled -> updateOnUi {
                            message = "Bluetooth is off. Turn it on in Android settings, then try again."
                            isBusy = false
                        }
                        else -> {
                            val devices = adapter.bondedDevices
                                .map { device ->
                                    PairedAdapterDevice(
                                        name = device.name ?: "Paired device",
                                        address = device.address,
                                        device = device
                                    )
                                }
                                .sortedBy(PairedAdapterDevice::name)
                            updateOnUi {
                                pairedDevices = devices
                                message = if (devices.isEmpty()) {
                                    "No paired devices found. Pair the ELM327 adapter in Android Bluetooth settings first."
                                } else {
                                    "Select your paired ELM327 adapter."
                                }
                                isBusy = false
                            }
                        }
                    }
                } catch (_: SecurityException) {
                    finishWithError("Bluetooth permission was denied. Allow Nearby devices access and try again.")
                }
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!cancelled.get()) {
            if (granted) {
                loadPairedDevices()
            } else {
                error = "Bluetooth permission was denied. Allow Nearby devices access and try again."
            }
        }
    }

    val requestPairedDevices = {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            loadPairedDevices()
        }
    }

    val connectToDevice: (BluetoothDevice) -> Unit = { device ->
        if (!cancelled.get()) {
            isBusy = true
            error = null
            message = "Connecting to the paired adapter..."
            identity = null
            data = null
            connectionLostMessage = null
            executor.execute {
                try {
                    socketReference.getAndSet(null)?.close()
                    linkReference.getAndSet(null)?.close()
                    updateOnUi { transcriptLink = null }
                    val socket = device.createRfcommSocketToServiceRecord(sppUuid)
                    socketReference.set(socket)
                    if (cancelled.get()) {
                        socket.close()
                        return@execute
                    }
                    socket.connect()
                    if (cancelled.get()) {
                        socket.close()
                        return@execute
                    }
                    val connection = StreamAdapterConnection(
                        socket.inputStream,
                        socket.outputStream,
                        isSimulated = false
                    )
                    val link = Elm327Link(connection)
                    linkReference.set(link)
                    updateOnUi { transcriptLink = link }

                    when (val initialization = link.initialize()) {
                        is Elm327InitializationResult.Failure -> updateOnUi {
                            error = "Adapter initialization failed: ${initialization.reason}"
                            message = "Connection was opened, but the adapter could not be initialized."
                            isBusy = false
                        }
                        is Elm327InitializationResult.Success -> {
                            updateOnUi {
                                identity = initialization.identityLine
                                message = "Adapter initialized. Reading diagnostic data..."
                            }
                            val session = VehicleSession(link)
                            val readings = displayPids.associate { it.pid to session.readPid(it.pid) }
                            val reportResolution = DiagnosticReportResolver.resolve(
                                link,
                                checkNotNull(readings[0x01])
                            )
                            updateOnUi {
                                data = ScenarioData(readings, reportResolution)
                                connectionLostMessage = if (connection.isClosed) {
                                    "Connection lost while reading. Values marked CommFailure are incomplete."
                                } else {
                                    null
                                }
                                isBusy = false
                                message = "Diagnostic readings received."
                            }
                        }
                    }
                } catch (_: SecurityException) {
                    finishWithError("Bluetooth permission was denied. Allow Nearby devices access and reconnect.")
                } catch (_: IOException) {
                    finishWithError("Could not connect to the paired adapter. Confirm it is powered and in range.")
                } catch (_: IllegalArgumentException) {
                    finishWithError("The adapter connection could not be opened.")
                } catch (_: IllegalStateException) {
                    finishWithError("Bluetooth is unavailable or the adapter is no longer reachable.")
                }
            }
        }
    }

    val currentData = data
    if (currentData != null) {
        DiagnosticsContent(
            title = "Real adapter",
            readings = currentData.readings,
            resolution = currentData.reportResolution,
            onBack = onBack,
            backLabel = "Disconnect and go back",
            adapterIdentity = identity,
            transcriptProvider = { transcriptLink?.exportTranscript().orEmpty() },
            connectionLostMessage = connectionLostMessage,
            experimental = true
        )
    } else {
        BackHandler(enabled = true, onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Real adapter (experimental)", style = MaterialTheme.typography.headlineMedium)
            Text("Real-vehicle support is experimental and has not been verified on real cars.")
            Text("Pair the adapter yourself in Android Bluetooth settings. This screen uses paired devices only.")
            OutlinedButton(onClick = onBack) { Text("Back") }
            Text(message)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            identity?.let {
                Text("Reported by the adapter; may not be genuine")
                Text(it)
            }
            transcriptLink?.let { link ->
                TranscriptButton(link)
            }
            Button(
                onClick = requestPairedDevices,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isBusy) "Please wait..." else "Find paired devices")
            }
            pairedDevices.forEach { device ->
                OutlinedButton(
                    onClick = { connectToDevice(device.device) },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("${device.name}\n${device.address}")
                }
            }
        }
    }
}

@Composable
private fun TranscriptButton(link: Elm327Link) {
    var showTranscript by rememberSaveable { mutableStateOf(false) }
    var transcript by remember { mutableStateOf("") }
    OutlinedButton(onClick = {
        transcript = link.exportTranscript()
        showTranscript = true
    }) {
        Text("Transcript")
    }
    if (showTranscript) TranscriptDialog(transcript) { showTranscript = false }
}

@Composable
private fun TranscriptDialog(transcript: String, onClose: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("ELM327 transcript") },
        text = {
            SelectionContainer {
                Text(
                    transcript,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("ELM327 transcript", transcript))
            }) {
                Text("Copy")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    val intent = Intent(Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, transcript)
                    context.startActivity(Intent.createChooser(intent, "Share ELM327 transcript"))
                }) {
                    Text("Share")
                }
                TextButton(onClick = onClose) {
                    Text("Close")
                }
            }
        }
    )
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
        colors = CardDefaults.cardColors(
            containerColor = when (reading.source) {
                DataSource.SIMULATED -> Color(0xFFFFC107)
                DataSource.REAL -> Color(0xFFC8E6C9)
            }
        )
    ) {
        Text(
            text = message,
            modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.titleSmall,
            color = when (reading.source) {
                DataSource.SIMULATED -> Color(0xFF1F1B00)
                DataSource.REAL -> Color(0xFF1B5E20)
            }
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
