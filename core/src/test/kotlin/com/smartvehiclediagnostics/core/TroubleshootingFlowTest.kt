package com.smartvehiclediagnostics.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class TroubleshootingFlowTest {
    @Test
    fun `flow rejects missing goto target and steps without outcomes`() {
        val missingTarget = assertThrows(IllegalArgumentException::class.java) {
            TroubleshootingFlow(
                id = "invalid",
                title = "Invalid",
                steps = listOf(
                    step("s1", outcomes = listOf(Outcome("go", Target.Goto("missing"))))
                ),
                reviewStatus = ReviewStatus.DRAFT
            )
        }
        assertTrue(missingTarget.message.orEmpty().contains("missing step 'missing'"))

        val noOutcome = assertThrows(IllegalArgumentException::class.java) {
            TroubleshootingFlow(
                id = "invalid",
                title = "Invalid",
                steps = listOf(step("s1", outcomes = emptyList())),
                reviewStatus = ReviewStatus.DRAFT
            )
        }
        assertTrue(noOutcome.message.orEmpty().contains("must have at least one outcome"))
    }

    @Test
    fun `registry returns flow only for cylinder specific misfire codes P0301 through P0312`() {
        val expected = FlowRegistry.forDtc(dtc("P0301"))
        assertNotNull(expected)
        assertEquals(expected, FlowRegistry.forDtc(dtc("P0304")))
        assertEquals(expected, FlowRegistry.forDtc(dtc("P0312")))

        listOf("P0300", "P0313", "P0420").forEach { code ->
            assertNull(FlowRegistry.forDtc(dtc(code)))
        }
    }

    @Test
    fun `Yaris path returns to first untested test and completes with full history`() {
        val runner = FlowRunner(flow())
        val expectedHistory = listOf(
            FlowHistoryEntry("s1", "No, steady or off"),
            FlowHistoryEntry("s2", "Recorded"),
            FlowHistoryEntry("s3", "Nothing obvious found"),
            FlowHistoryEntry("s4", "Misfire followed the coil"),
            FlowHistoryEntry("s5", "Repair done"),
            FlowHistoryEntry("s7", "Better but not fully gone"),
            FlowHistoryEntry("s6", "Injector is blocked or not spraying"),
            FlowHistoryEntry("s8", "Repair done"),
            FlowHistoryEntry("s7", "Fully resolved")
        )

        assertStep(runner.choose("No, steady or off"), runner, "s2")
        assertStep(runner.choose("Recorded"), runner, "s3")
        assertStep(runner.choose("Nothing obvious found"), runner, "s4")
        assertStep(runner.choose("Misfire followed the coil"), runner, "s5")
        assertStep(runner.choose("Repair done"), runner, "s7")
        assertStep(runner.choose("Better but not fully gone"), runner, "s6")
        assertStep(runner.choose("Injector is blocked or not spraying"), runner, "s8")
        assertStep(runner.choose("Repair done"), runner, "s7")
        assertEquals(
            ChooseResult.Finished(Target.Done),
            runner.choose("Fully resolved")
        )
        assertEquals(expectedHistory, runner.history)
    }

    @Test
    fun `flashing path goes through urgent check before recorded data step`() {
        val runner = FlowRunner(flow())

        assertStep(runner.choose("Yes, flashing"), runner, "s2urgent")
        assertStep(runner.choose("Understood, continue"), runner, "s2")
    }

    @Test
    fun `return with both tests already visited needs further diagnosis`() {
        val runner = FlowRunner(flow())
        runner.choose("No, steady or off")
        runner.choose("Recorded")
        runner.choose("Nothing obvious found")
        runner.choose("Misfire stayed on the same cylinder")
        runner.choose("Injector is blocked or not spraying")
        runner.choose("Repair done")

        assertEquals(ChooseResult.NeedsFurther, runner.choose("Better but not fully gone"))
    }

    @Test
    fun `normally spraying injector needs further diagnosis`() {
        val runner = FlowRunner(flow())
        runner.choose("Yes, flashing")
        runner.choose("Understood, continue")
        runner.choose("Recorded")
        runner.choose("Nothing obvious found")
        runner.choose("Misfire stayed on the same cylinder")

        assertEquals(ChooseResult.NeedsFurther, runner.choose("Injector sprays normally"))
    }

    @Test
    fun `unknown outcome leaves current step and history unchanged`() {
        val runner = FlowRunner(flow())
        val initialStep = runner.currentStep

        assertEquals(ChooseResult.UnknownOutcome("Not an outcome"), runner.choose("Not an outcome"))
        assertEquals(initialStep, runner.currentStep)
        assertTrue(runner.history.isEmpty())
    }

    @Test
    fun `flow instructions are nonblank and specified safety notes are present`() {
        val flow = flow()
        assertTrue(flow.steps.all { it.instruction.isNotBlank() })
        assertEquals(
            "Clearing codes erases stored data, so record it first.",
            flow.steps.first { it.id == "s2" }.safetyNote
        )
        assertEquals(
            "Fuel is flammable. Work away from sparks and flames.",
            flow.steps.first { it.id == "s6" }.safetyNote
        )
    }

    @Test
    fun `unknown result is distinct from an advanced step`() {
        assertInstanceOf(
            ChooseResult.UnknownOutcome::class.java,
            FlowRunner(flow()).choose("unknown")
        )
    }

    private fun assertStep(result: ChooseResult, runner: FlowRunner, stepId: String) {
        val advanced = assertInstanceOf(ChooseResult.Advanced::class.java, result)
        assertEquals(stepId, advanced.step.id)
        assertEquals(stepId, runner.currentStep.id)
    }

    private fun flow(): TroubleshootingFlow =
        requireNotNull(FlowRegistry.forDtc(dtc("P0301")))

    private fun step(
        id: String,
        outcomes: List<Outcome>
    ): FlowStep = FlowStep(
        id = id,
        kind = StepKind.CHECK,
        instruction = "instruction",
        safetyNote = null,
        outcomes = outcomes
    )

    private fun dtc(code: String): Dtc =
        (Dtc.create(code) as DtcValidationResult.Valid).dtc
}
