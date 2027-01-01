package com.smartvehiclediagnostics.app

import android.os.Bundle
import androidx.activity.ComponentActivity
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.smartvehiclediagnostics.core.DataSource
import com.smartvehiclediagnostics.core.DataState
import com.smartvehiclediagnostics.core.PidReading
import com.smartvehiclediagnostics.core.Reading
import com.smartvehiclediagnostics.core.SimulatedEcu
import com.smartvehiclediagnostics.core.SimulatedEcuScenario
import com.smartvehiclediagnostics.core.VehicleSession
import java.util.Locale

private data class DisplayPid(val pid: Int, val label: String)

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
    val selectedScenario = selectedScenarioName?.let { SimulatedEcuScenario.valueOf(it) }
    val activeScenario = selectedScenario ?: SimulatedEcuScenario.NORMAL_RUNNING
    val readings = remember(activeScenario) {
        val session = VehicleSession(SimulatedEcu(activeScenario))
        displayPids.associate { it.pid to session.readPid(it.pid) }
    }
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
                        onClick = { selectedScenarioName = scenario.name },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(scenario.name)
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(activeScenario.name, style = MaterialTheme.typography.headlineSmall)
                    Button(onClick = { selectedScenarioName = null }) {
                        Text("Scenarios")
                    }
                }
                displayPids.forEach { displayPid ->
                    PidCard(displayPid, checkNotNull(readings[displayPid.pid]))
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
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
