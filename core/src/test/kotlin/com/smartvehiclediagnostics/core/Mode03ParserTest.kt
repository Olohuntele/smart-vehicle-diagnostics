package com.smartvehiclediagnostics.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

class Mode03ParserTest {
    @Test
    fun `expected count selects pairs-only response with three codes`() {
        val result = Mode03Parser.parse(bytes(0x43, 0x01, 0x43, 0x01, 0x96, 0x02, 0x34), expectedCount = 3)

        val decoded = assertInstanceOf(Mode03Result.Decoded::class.java, result)
        assertEquals(Mode03Interpretation.PAIRS_ONLY, decoded.interpretation)
        assertEquals(listOf("P0143", "P0196", "P0234"), decoded.dtcs.map { it.code })
    }

    @Test
    fun `expected count selects count-byte response`() {
        val result = Mode03Parser.parse(bytes(0x43, 0x02, 0x03, 0x00, 0x04, 0x20), expectedCount = 2)

        val decoded = assertInstanceOf(Mode03Result.Decoded::class.java, result)
        assertEquals(Mode03Interpretation.COUNT_BYTE, decoded.interpretation)
        assertEquals(listOf("P0300", "P0420"), decoded.dtcs.map { it.code })
    }

    @Test
    fun `unknown count returns both candidates`() {
        val result = Mode03Parser.parse(bytes(0x43, 0x01, 0x43, 0x01, 0x96, 0x02, 0x34))

        val ambiguous = assertInstanceOf(Mode03Result.Ambiguous::class.java, result)
        assertInstanceOf(Mode03Candidate.Invalid::class.java, ambiguous.countByteCandidate)
        assertEquals(listOf("P0143", "P0196", "P0234"), (ambiguous.pairsOnlyCandidate as Mode03Candidate.Decoded).dtcs.map { it.code })
    }

    @Test
    fun `neither matching count returns ambiguous candidates`() {
        val result = Mode03Parser.parse(bytes(0x43, 0x02, 0x03, 0x00, 0x04, 0x20), expectedCount = 3)

        assertInstanceOf(Mode03Result.Ambiguous::class.java, result)
    }

    @Test
    fun `both interpretations matching count remains ambiguous`() {
        val result = Mode03Parser.parse(bytes(0x43, 0x00, 0x00), expectedCount = 0)

        val ambiguous = assertInstanceOf(Mode03Result.Ambiguous::class.java, result)
        assertEquals(emptyList<Dtc>(), (ambiguous.countByteCandidate as Mode03Candidate.Decoded).dtcs)
        assertEquals(emptyList<Dtc>(), (ambiguous.pairsOnlyCandidate as Mode03Candidate.Decoded).dtcs)
    }

    @Test
    fun `known limitation keeps equally plausible single DTC interpretations ambiguous`() {
        // Only real vehicle captures can resolve whether this payload includes a count byte.
        val result = Mode03Parser.parse(bytes(0x43, 0x01, 0x33, 0x00, 0x00, 0x00, 0x00), expectedCount = 1)

        val ambiguous = assertInstanceOf(Mode03Result.Ambiguous::class.java, result)
        assertEquals(listOf("P3300"), (ambiguous.countByteCandidate as Mode03Candidate.Decoded).dtcs.map { it.code })
        assertEquals(listOf("P0133"), (ambiguous.pairsOnlyCandidate as Mode03Candidate.Decoded).dtcs.map { it.code })
    }

    @Test
    fun `rejects wrong service and invalid expected count`() {
        assertInstanceOf(Mode03Result.Failure::class.java, Mode03Parser.parse(bytes(0x41, 0x00)))
        assertInstanceOf(Mode03Result.Failure::class.java, Mode03Parser.parse(bytes(0x43), expectedCount = 128))
    }

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }
}
