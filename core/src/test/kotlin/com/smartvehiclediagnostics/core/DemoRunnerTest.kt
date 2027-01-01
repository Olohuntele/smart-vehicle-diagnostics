package com.smartvehiclediagnostics.core

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DemoRunnerTest {
    @Test
    fun `banner is first output line in each run`() {
        listOf(listOf("0"), emptyList()).forEach { input ->
            val output = runDemo(input)

            assertTrue(output.first() == "SIMULATED DATA - NOT FROM A REAL VEHICLE")
        }
    }

    @Test
    fun `cylinder one scenario can finish Yaris path and prints history`() {
        val output = runDemo(
            listOf("3", "o", "y", "2", "1", "2", "1", "1", "2", "1", "1", "1", "0")
        )

        assertTrue(output.any { it == "Flow finished." })
        assertTrue(output.contains("History:"))
        assertTrue(output.contains("9. s7: Fully resolved"))
        assertTrue(output.any { it.contains("Cylinder 1 misfire detected") })
        assertTrue(output.any { it.contains("50.2 %") })
        assertTrue(output.any { it.contains("1750.0 rpm") })
    }

    @Test
    fun `nonresponding scenario reports communication failures without measurements`() {
        val output = runDemo(listOf("4", "0"))

        assertTrue(output.any { it.contains("communication failure:") })
        assertFalse(output.any { it.contains("1750.0 rpm") || it.contains("60.0 km/h") })
        assertTrue(output.contains("Could not read the vehicle's fault-code status, so no report can be given."))
        assertFalse(output.any { it.startsWith("Data source:") || it.contains("Highest severity") })
        assertFalse(output.contains("Owner or technician view? (o/t)"))
    }

    @Test
    fun `normal scenario reports no stored codes without prompting for a report`() {
        val output = runDemo(listOf("1", "0"))

        assertTrue(output.contains("No fault codes are stored."))
        assertFalse(output.any { it.startsWith("Data source:") || it.contains("Highest severity") })
        assertFalse(output.contains("Owner or technician view? (o/t)"))
    }

    @Test
    fun `two fault codes show the existing knowledge and missing entry`() {
        val output = runDemo(listOf("2", "o", "0")).joinToString("\n")

        assertTrue(output.contains("P0300"))
        assertTrue(output.contains("Random / multiple cylinder misfire detected"))
        assertTrue(output.contains("P0420"))
        assertTrue(output.contains("no knowledge entry yet"))
    }

    @Test
    fun `invalid menu input re-prompts without crashing`() {
        val output = runDemo(listOf("", "not a choice", "0"))

        assertTrue(output.count { it == "1 Normal running" } == 3)
    }

    @Test
    fun `end of input exits cleanly`() {
        val output = runDemo(emptyList())

        assertTrue(output.isNotEmpty())
    }

    private fun runDemo(script: List<String>): List<String> {
        val inputs = script.iterator()
        val output = mutableListOf<String>()
        DemoRunner(
            input = { if (inputs.hasNext()) inputs.next() else null },
            output = output::add
        ).run()
        return output
    }
}
