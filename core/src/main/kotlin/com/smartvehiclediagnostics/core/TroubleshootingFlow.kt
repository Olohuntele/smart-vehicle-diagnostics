package com.smartvehiclediagnostics.core

enum class StepKind {
    QUESTION,
    CHECK,
    TEST,
    REPAIR,
    VERIFY
}

sealed interface Target {
    data class Goto(val stepId: String) : Target
    data object Done : Target
    data object ReturnToUntestedTest : Target
    data object NeedsFurtherDiagnosis : Target
}

data class Outcome(val label: String, val target: Target)

data class FlowStep(
    val id: String,
    val kind: StepKind,
    val instruction: String,
    val safetyNote: String?,
    val outcomes: List<Outcome>
)

data class TroubleshootingFlow(
    val id: String,
    val title: String,
    val steps: List<FlowStep>,
    val reviewStatus: ReviewStatus
) {
    init {
        require(steps.isNotEmpty()) { "Troubleshooting flow must contain at least one step." }
        require(steps.map { it.id }.toSet().size == steps.size) {
            "Troubleshooting flow step IDs must be unique."
        }
        val stepIds = steps.mapTo(mutableSetOf()) { it.id }
        steps.forEach { step ->
            require(step.outcomes.isNotEmpty()) {
                "Step '${step.id}' must have at least one outcome."
            }
            step.outcomes.forEach { outcome ->
                if (outcome.target is Target.Goto) {
                    require(outcome.target.stepId in stepIds) {
                        "Step '${step.id}' outcome '${outcome.label}' points to missing step '${outcome.target.stepId}'."
                    }
                }
            }
        }
    }
}

data class FlowHistoryEntry(val stepId: String, val chosenLabel: String)

sealed interface ChooseResult {
    data class Advanced(val step: FlowStep) : ChooseResult
    data class Finished(val target: Target.Done) : ChooseResult
    data object NeedsFurther : ChooseResult
    data class UnknownOutcome(val label: String) : ChooseResult
}

class FlowRunner(private val flow: TroubleshootingFlow) {
    var currentStep: FlowStep = flow.steps.first()
        private set

    private val recordedHistory = mutableListOf<FlowHistoryEntry>()
    val history: List<FlowHistoryEntry>
        get() = recordedHistory.toList()

    fun choose(label: String): ChooseResult {
        val outcome = currentStep.outcomes.firstOrNull { it.label == label }
            ?: return ChooseResult.UnknownOutcome(label)

        recordedHistory += FlowHistoryEntry(currentStep.id, label)

        return when (val target = outcome.target) {
            is Target.Goto -> advanceTo(target.stepId)
            Target.Done -> ChooseResult.Finished(Target.Done)
            Target.NeedsFurtherDiagnosis -> ChooseResult.NeedsFurther
            Target.ReturnToUntestedTest -> {
                val testedStepIds = recordedHistory.mapTo(mutableSetOf()) { it.stepId }
                val nextTest = flow.steps.firstOrNull {
                    it.kind == StepKind.TEST && it.id !in testedStepIds
                }
                if (nextTest == null) {
                    ChooseResult.NeedsFurther
                } else {
                    currentStep = nextTest
                    ChooseResult.Advanced(nextTest)
                }
            }
        }
    }

    private fun advanceTo(stepId: String): ChooseResult.Advanced {
        val step = flow.steps.first { it.id == stepId }
        currentStep = step
        return ChooseResult.Advanced(step)
    }
}

object FlowRegistry {
    private val singleCylinderMisfire = TroubleshootingFlow(
        id = "single-cylinder-misfire",
        title = "Single-cylinder misfire",
        reviewStatus = ReviewStatus.DRAFT,
        steps = listOf(
            FlowStep(
                id = "s1",
                kind = StepKind.QUESTION,
                instruction = "Is the check-engine light flashing?",
                safetyNote = null,
                outcomes = listOf(
                    Outcome("Yes, flashing", Target.Goto("s2urgent")),
                    Outcome("No, steady or off", Target.Goto("s2"))
                )
            ),
            FlowStep(
                id = "s2urgent",
                kind = StepKind.CHECK,
                instruction = "A flashing light means an active misfire that may damage the catalytic converter. Reduce load and avoid driving the vehicle further than necessary until it is checked.",
                safetyNote = null,
                outcomes = listOf(Outcome("Understood, continue", Target.Goto("s2")))
            ),
            FlowStep(
                id = "s2",
                kind = StepKind.CHECK,
                instruction = "Record the fault code and any freeze-frame data before doing anything else.",
                safetyNote = "Clearing codes erases stored data, so record it first.",
                outcomes = listOf(Outcome("Recorded", Target.Goto("s3")))
            ),
            FlowStep(
                id = "s3",
                kind = StepKind.CHECK,
                instruction = "Inspect the spark plug and ignition coil on the cylinder named by the code.",
                safetyNote = null,
                outcomes = listOf(
                    Outcome("Found obvious damage or wear", Target.Goto("s5")),
                    Outcome("Nothing obvious found", Target.Goto("s4"))
                )
            ),
            FlowStep(
                id = "s4",
                kind = StepKind.TEST,
                instruction = "Swap the ignition coil from the named cylinder with the coil from another cylinder. Clear the code only after recording it, drive the vehicle, then rescan and see whether the misfire code moves to the other cylinder.",
                safetyNote = null,
                outcomes = listOf(
                    Outcome("Misfire followed the coil", Target.Goto("s5")),
                    Outcome("Misfire stayed on the same cylinder", Target.Goto("s6")),
                    Outcome("Misfire code did not return", Target.Goto("s7"))
                )
            ),
            FlowStep(
                id = "s5",
                kind = StepKind.REPAIR,
                instruction = "Replace the faulty ignition coil and inspect the spark plug, replacing it if worn.",
                safetyNote = null,
                outcomes = listOf(Outcome("Repair done", Target.Goto("s7")))
            ),
            FlowStep(
                id = "s6",
                kind = StepKind.TEST,
                instruction = "Remove the injector for the named cylinder and test by hand whether it sprays fuel properly.",
                safetyNote = "Fuel is flammable. Work away from sparks and flames.",
                outcomes = listOf(
                    Outcome("Injector is blocked or not spraying", Target.Goto("s8")),
                    Outcome("Injector sprays normally", Target.NeedsFurtherDiagnosis)
                )
            ),
            FlowStep(
                id = "s8",
                kind = StepKind.REPAIR,
                instruction = "Clean or replace the injector.",
                safetyNote = null,
                outcomes = listOf(Outcome("Repair done", Target.Goto("s7")))
            ),
            FlowStep(
                id = "s7",
                kind = StepKind.VERIFY,
                instruction = "Drive the vehicle and ask the owner: has the misfire code come back, is the engine running smoothly, and has fuel use improved?",
                safetyNote = null,
                outcomes = listOf(
                    Outcome("Fully resolved", Target.Done),
                    Outcome("Better but not fully gone", Target.ReturnToUntestedTest),
                    Outcome("No improvement", Target.ReturnToUntestedTest)
                )
            )
        )
    )

    fun forDtc(dtc: Dtc): TroubleshootingFlow? {
        val code = dtc.code
        if (!code.startsWith("P03")) return null
        val cylinder = code.substring(3).toIntOrNull() ?: return null
        return singleCylinderMisfire.takeIf { cylinder in 1..12 }
    }
}
