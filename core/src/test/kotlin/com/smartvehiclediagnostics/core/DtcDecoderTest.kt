package com.smartvehiclediagnostics.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

class DtcDecoderTest {
    @Test
    fun `decodes all DTC families and nibbles`() {
        assertEquals("P0171", decoded(0x01, 0x71).code)
        assertEquals("P2000", decoded(0x20, 0x00).code)
        assertEquals("C0035", decoded(0x40, 0x35).code)
        assertEquals("B1234", decoded(0x92, 0x34).code)
        assertEquals("U0100", decoded(0xC1, 0x00).code)
        assertEquals("P0300", decoded(0x03, 0x00).code)
    }

    @Test
    fun `skips padding pairs`() {
        val result = DtcDecoder.decode(byteArrayOf(0x00, 0x00, 0x01, 0x71, 0x00, 0x00))

        val decoded = assertInstanceOf(DtcListResult.Decoded::class.java, result)
        assertEquals(listOf("P0171"), decoded.dtcs.map { it.code })
    }

    @Test
    fun `rejects odd byte count and accepts empty input`() {
        assertInstanceOf(DtcListResult.Invalid::class.java, DtcDecoder.decode(byteArrayOf(0x01)))
        assertEquals(DtcListResult.Decoded(emptyList()), DtcDecoder.decode(byteArrayOf()))
    }

    @Test
    fun `validates DTC strings`() {
        assertInstanceOf(DtcValidationResult.Valid::class.java, Dtc.create("p0171"))
        assertInstanceOf(DtcValidationResult.Invalid::class.java, Dtc.create("X0171"))
        assertInstanceOf(DtcValidationResult.Invalid::class.java, Dtc.create("P017"))
    }

    private fun decoded(a: Int, b: Int): Dtc =
        (DtcDecoder.decodePair(a, b) as DtcPairResult.Decoded).dtc
}
