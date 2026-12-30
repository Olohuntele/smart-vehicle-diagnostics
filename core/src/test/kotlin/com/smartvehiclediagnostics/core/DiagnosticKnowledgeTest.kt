package com.smartvehiclediagnostics.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DiagnosticKnowledgeTest {
    @Test
    fun `known codes are found and unknown valid code is not guessed`() {
        assertInstanceOf(KnowledgeResult.Found::class.java, KnowledgeBase.lookup(dtc("P0300")))
        assertInstanceOf(KnowledgeResult.Found::class.java, KnowledgeBase.lookup(dtc("P0171")))
        assertEquals(KnowledgeResult.NotFound(dtc("P0420")), KnowledgeBase.lookup(dtc("P0420")))
    }

    @Test
    fun `entries have required content and start as drafts`() {
        listOf("P0300", "P0171").forEach { code ->
            val entry = (KnowledgeBase.lookup(dtc(code)) as KnowledgeResult.Found).entry
            assertTrue(entry.possibleCauses.isNotEmpty())
            assertTrue(entry.firstChecks.isNotEmpty())
            assertTrue(entry.severityBasis.isNotBlank())
            assertTrue(entry.notAProofNote.isNotBlank())
            assertEquals(ReviewStatus.DRAFT, entry.reviewStatus)
        }
    }

    @Test
    fun `P0301 entry has supplied content and cause order`() {
        val entry = (KnowledgeBase.lookup(dtc("P0301")) as KnowledgeResult.Found).entry

        assertEquals("Cylinder 1 misfire detected", entry.title)
        assertEquals(Severity.WARNING, entry.baseSeverity)
        assertEquals(ReviewStatus.DRAFT, entry.reviewStatus)
        assertEquals(
            listOf(
                "faulty ignition coil on cylinder 1",
                "worn or fouled spark plug on cylinder 1",
                "blocked or faulty fuel injector on cylinder 1",
                "faulty coil boot, plug lead or wiring connector",
                "vacuum or intake air leak near cylinder 1",
                "low compression in cylinder 1"
            ),
            entry.possibleCauses
        )
    }

    @Test
    fun `owner report includes source proof note and severity specific technician line`() {
        val p0300 = DiagnosticReport(listOf(dtc("P0300")), DataSource.SIMULATED).renderOwner()
        assertTrue(p0300.startsWith("Data source: SIMULATED"))
        assertTrue(p0300.contains(
            "A misfire code does not prove that an ignition coil or any other single part has failed. Ignition, fuel, air and mechanical faults can all cause it, so the cause must be confirmed by testing."
        ))
        assertTrue(p0300.contains("Have this checked by a technician"))

        val p0171 = DiagnosticReport(listOf(dtc("P0171")), DataSource.REAL).renderOwner()
        assertTrue(p0171.startsWith("Data source: REAL"))
        assertFalse(p0171.contains("Have this checked by a technician"))
    }

    @Test
    fun `technician report preserves causes in supplied order`() {
        listOf("P0300", "P0171").forEach { code ->
            val report = DiagnosticReport(listOf(dtc(code)), DataSource.SIMULATED).renderTechnician()
            val causes = (KnowledgeBase.lookup(dtc(code)) as KnowledgeResult.Found).entry.possibleCauses

            val causePositions = causes.map { report.indexOf("- $it") }
            assertTrue(causePositions.all { it >= 0 })
            assertEquals(causePositions.sorted(), causePositions)
            assertTrue(report.contains("First checks:"))
            assertTrue(report.contains("Confirming tests:"))
            assertTrue(report.contains("Tools needed:"))
        }
    }

    @Test
    fun `unknown codes are reported and ignored for highest severity`() {
        val report = DiagnosticReport(listOf(dtc("P0420")), DataSource.REAL)
        listOf(report.renderOwner(), report.renderTechnician()).forEach {
            assertTrue(it.contains("no knowledge entry yet"))
            assertTrue(it.endsWith("Highest severity: not assessed (no knowledge entry yet for these codes)"))
        }
        assertEquals(null, report.highestSeverity)

        val knownAndUnknown = DiagnosticReport(listOf(dtc("P0171"), dtc("P0420")), DataSource.REAL)
        assertEquals(Severity.ADVISORY, knownAndUnknown.highestSeverity)
        listOf(knownAndUnknown.renderOwner(), knownAndUnknown.renderTechnician()).forEach {
            assertTrue(it.endsWith("Highest severity among known codes: ADVISORY (1 code(s) not assessed)"))
        }
    }

    @Test
    fun `empty report has no severity summary`() {
        val report = DiagnosticReport(emptyList(), DataSource.SIMULATED)

        listOf(report.renderOwner(), report.renderTechnician()).forEach {
            assertTrue(it.endsWith("No fault codes to report."))
            assertFalse(it.contains("Highest severity:"))
        }
    }

    @Test
    fun `all known report has plain highest severity`() {
        val report = DiagnosticReport(listOf(dtc("P0301")), DataSource.SIMULATED)

        listOf(report.renderOwner(), report.renderTechnician()).forEach {
            assertTrue(it.endsWith("Highest severity: WARNING"))
            assertFalse(it.contains("among known codes"))
        }
    }

    private fun dtc(code: String): Dtc =
        (Dtc.create(code) as DtcValidationResult.Valid).dtc
}
