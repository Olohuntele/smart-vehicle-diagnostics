package com.smartvehiclediagnostics.core

enum class Severity {
    INFORMATION,
    ADVISORY,
    WARNING,
    CRITICAL
}

enum class ReviewStatus {
    DRAFT,
    REVIEWED
}

data class DtcKnowledge(
    val code: Dtc,
    val system: String,
    val title: String,
    val meaning: String,
    val baseSeverity: Severity,
    val severityBasis: String,
    val escalation: String?,
    /** Kept in supplied order; causes are not ranked. */
    val possibleCauses: List<String>,
    val commonSymptoms: List<String>,
    val firstChecks: List<String>,
    val confirmingTests: List<String>,
    val toolsNeeded: List<String>,
    val ownerSummary: String,
    val notAProofNote: String,
    val reviewStatus: ReviewStatus
)

sealed interface KnowledgeResult {
    data class Found(val entry: DtcKnowledge) : KnowledgeResult
    data class NotFound(val code: Dtc) : KnowledgeResult
}

object KnowledgeBase {
    private val entries = listOf(
        DtcKnowledge(
            code = knownDtc("P0301"),
            system = "Engine: ignition, fuel, air or mechanical",
            title = "Cylinder 1 misfire detected",
            meaning = "The engine control unit has detected misfires in cylinder 1.",
            baseSeverity = Severity.WARNING,
            severityBasis = "Misfires reduce power and increase emissions and fuel use.",
            escalation = "If the check-engine light is flashing, an active misfire may overheat and damage the catalytic converter: treat as CRITICAL and reduce load / stop driving soon.",
            possibleCauses = listOf(
                "faulty ignition coil on cylinder 1",
                "worn or fouled spark plug on cylinder 1",
                "blocked or faulty fuel injector on cylinder 1",
                "faulty coil boot, plug lead or wiring connector",
                "vacuum or intake air leak near cylinder 1",
                "low compression in cylinder 1"
            ),
            commonSymptoms = listOf(
                "higher fuel consumption",
                "rough running or reduced power",
                "check-engine light on"
            ),
            firstChecks = listOf(
                "record the fault code and any freeze-frame data",
                "inspect the spark plug and ignition coil on cylinder 1"
            ),
            confirmingTests = listOf(
                "swap the cylinder 1 coil with another cylinder's coil and see if the misfire follows it",
                "remove the cylinder 1 injector and test by hand whether it sprays fuel properly",
                "compression test on cylinder 1"
            ),
            toolsNeeded = listOf(
                "scan tool with freeze-frame data",
                "spark plug socket",
                "compression tester"
            ),
            ownerSummary = "One cylinder of the engine is not burning fuel properly. This can waste fuel and reduce power.",
            notAProofNote = "A misfire code names the cylinder, not the faulty part. The coil, spark plug, injector and other causes must be tested one at a time, and more than one fault can be present.",
            reviewStatus = ReviewStatus.DRAFT
        ),
        DtcKnowledge(
            code = knownDtc("P0300"),
            system = "Engine: ignition, fuel, air or mechanical",
            title = "Random / multiple cylinder misfire detected",
            meaning = "The engine control unit has detected misfires that are not limited to one cylinder, or that move between cylinders.",
            baseSeverity = Severity.WARNING,
            severityBasis = "Misfires reduce power and increase emissions and fuel use.",
            escalation = "If the check-engine light is flashing, an active misfire may overheat and damage the catalytic converter: treat as CRITICAL and reduce load / stop driving soon.",
            possibleCauses = listOf(
                "worn spark plugs",
                "faulty ignition coil, coil boot or plug lead",
                "faulty or clogged fuel injector",
                "vacuum or intake air leak",
                "low fuel pressure (weak pump, clogged filter)",
                "low engine compression",
                "poor or contaminated fuel",
                "EGR valve stuck open",
                "crankshaft or camshaft sensor problems",
                "timing chain or belt jumped a tooth"
            ),
            commonSymptoms = listOf(
                "rough idle",
                "hesitation or power loss",
                "flashing check-engine light",
                "higher fuel consumption"
            ),
            firstChecks = listOf(
                "read freeze-frame data and check for cylinder-specific misfire codes (P0301 onwards) stored with it",
                "inspect spark plugs, coils and leads",
                "check for vacuum or intake leaks",
                "review fuel trim data"
            ),
            confirmingTests = listOf(
                "swap a suspect coil to another cylinder and see if the misfire follows it",
                "compression test",
                "fuel pressure test"
            ),
            toolsNeeded = listOf(
                "scan tool with freeze-frame and live data",
                "spark plug socket",
                "compression tester",
                "fuel pressure gauge",
                "multimeter"
            ),
            ownerSummary = "The engine is not burning fuel smoothly in one or more cylinders. It can have several different causes.",
            notAProofNote = "A misfire code does not prove that an ignition coil or any other single part has failed. Ignition, fuel, air and mechanical faults can all cause it, so the cause must be confirmed by testing.",
            reviewStatus = ReviewStatus.DRAFT
        ),
        DtcKnowledge(
            code = knownDtc("P0171"),
            system = "Engine: fuel and air mixture",
            title = "System too lean (bank 1)",
            meaning = "The engine control unit is adding more fuel than normal to compensate for too much air or too little fuel, and has reached its limit.",
            baseSeverity = Severity.ADVISORY,
            severityBasis = "A lean condition is usually a gradual fault that affects economy and emissions before drivability.",
            escalation = "If the engine also runs roughly, hesitates or misfires, treat as WARNING.",
            possibleCauses = listOf(
                "vacuum or intake air leak after the air-flow sensor",
                "dirty or faulty mass air flow sensor",
                "low fuel pressure (weak pump, clogged filter)",
                "clogged fuel injectors",
                "exhaust leak before the oxygen sensor",
                "crankcase ventilation (PCV) fault"
            ),
            commonSymptoms = listOf(
                "rough idle",
                "hesitation",
                "slightly higher fuel consumption"
            ),
            firstChecks = listOf(
                "look and listen for vacuum or intake leaks",
                "check the air filter and intake pipework",
                "review fuel trim data at idle and at higher engine speed"
            ),
            confirmingTests = listOf(
                "smoke test of the intake",
                "fuel pressure test",
                "mass air flow sensor reading check against specification"
            ),
            toolsNeeded = listOf(
                "scan tool with live data",
                "fuel pressure gauge",
                "smoke machine if available"
            ),
            ownerSummary = "The engine is getting too much air or not enough fuel for the mixture it wants.",
            notAProofNote = "This code does not point to one failed part. Leaks, sensors and fuel supply problems can all cause it, so each must be checked before replacing anything.",
            reviewStatus = ReviewStatus.DRAFT
        )
    ).associateBy { it.code }

    fun lookup(dtc: Dtc): KnowledgeResult =
        entries[dtc]?.let(KnowledgeResult::Found) ?: KnowledgeResult.NotFound(dtc)
}

private fun knownDtc(code: String): Dtc =
    when (val result = Dtc.create(code)) {
        is DtcValidationResult.Valid -> result.dtc
        is DtcValidationResult.Invalid -> error(result.reason)
    }

class DiagnosticReport(dtcs: List<Dtc>, val dataSource: DataSource) {
    private val items = dtcs.map(KnowledgeBase::lookup)
    private val knownCount = items.count { it is KnowledgeResult.Found }
    private val notAssessedCount = items.size - knownCount

    val highestSeverity: Severity? = items
        .mapNotNull { (it as? KnowledgeResult.Found)?.entry?.baseSeverity }
        .maxByOrNull(Severity::ordinal)

    fun renderOwner(): String = buildString {
        appendLine("Data source: ${dataSource.name}")
        if (items.isEmpty()) {
            append("No fault codes to report.")
            return@buildString
        }
        items.forEachIndexed { index, result ->
            if (index > 0) appendLine()
            when (result) {
                is KnowledgeResult.Found -> appendOwnerEntry(result.entry)
                is KnowledgeResult.NotFound -> {
                    appendLine(result.code.code)
                    append("no knowledge entry yet")
                }
            }
        }
        appendLine()
        appendSeveritySummary()
    }

    fun renderTechnician(): String = buildString {
        appendLine("Data source: ${dataSource.name}")
        if (items.isEmpty()) {
            append("No fault codes to report.")
            return@buildString
        }
        items.forEachIndexed { index, result ->
            if (index > 0) appendLine()
            when (result) {
                is KnowledgeResult.Found -> appendTechnicianEntry(result.entry)
                is KnowledgeResult.NotFound -> {
                    appendLine(result.code.code)
                    append("no knowledge entry yet")
                }
            }
        }
        appendLine()
        appendSeveritySummary()
    }

    private fun StringBuilder.appendSeveritySummary() {
        when {
            knownCount == 0 ->
                append("Highest severity: not assessed (no knowledge entry yet for these codes)")
            notAssessedCount > 0 ->
                append("Highest severity among known codes: ${highestSeverity?.name} ($notAssessedCount code(s) not assessed)")
            else ->
                append("Highest severity: ${highestSeverity?.name}")
        }
    }

    private fun StringBuilder.appendOwnerEntry(entry: DtcKnowledge) {
        appendLine(entry.title)
        appendLine(entry.ownerSummary)
        appendLine("Severity: ${entry.baseSeverity} — ${entry.severityBasis}")
        appendLine("Escalation: ${entry.escalation ?: "None specified."}")
        appendLine(entry.notAProofNote)
        if (entry.baseSeverity == Severity.WARNING || entry.baseSeverity == Severity.CRITICAL) {
            appendLine("Have this checked by a technician")
        }
        append("Code: ${entry.code.code}")
    }

    private fun StringBuilder.appendTechnicianEntry(entry: DtcKnowledge) {
        appendLine("Code: ${entry.code.code}")
        appendLine("System: ${entry.system}")
        appendLine("Title: ${entry.title}")
        appendLine("Meaning: ${entry.meaning}")
        appendLine("Severity: ${entry.baseSeverity}")
        appendLine("Severity basis: ${entry.severityBasis}")
        appendLine("Escalation: ${entry.escalation ?: "None specified."}")
        appendList("Possible causes", entry.possibleCauses)
        appendList("Common symptoms", entry.commonSymptoms)
        appendList("First checks", entry.firstChecks)
        appendList("Confirming tests", entry.confirmingTests)
        appendList("Tools needed", entry.toolsNeeded)
        appendLine("Owner summary: ${entry.ownerSummary}")
        appendLine("Not a proof: ${entry.notAProofNote}")
        append("Review status: ${entry.reviewStatus}")
    }

    private fun StringBuilder.appendList(label: String, values: List<String>) {
        appendLine("$label:")
        values.forEach { appendLine("- $it") }
    }
}
