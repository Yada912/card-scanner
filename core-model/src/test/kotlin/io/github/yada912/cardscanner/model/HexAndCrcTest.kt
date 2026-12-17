package io.github.yada912.cardscanner.model

import io.github.yada912.cardscanner.model.codec.CrcUtils
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.codec.MifareAccessBits
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HexAndCrcTest {

    @Test
    fun hexCodecNormalizesAndRoundTrips() {
        val raw = byteArrayOf(0x04, 0xA1.toByte(), 0xB2.toByte(), 0xFF.toByte())
        assertEquals("04A1B2FF", HexCodec.encode(raw))
        assertEquals("04:A1:B2:FF", HexCodec.encode(raw, ":"))
        assertArrayEquals(raw, HexCodec.decode("0x04 a1:b2-ff"))
        assertTrue(HexCodec.isValidHex("04 a1 b2"))
        assertFalse(HexCodec.isValidHex("04A"))
        assertFalse(HexCodec.isValidHex("ZZZZ"))
    }

    @Test
    fun crc16AMatchesStandardNfcVectors() {
        // MIFARE Read block 0 command: 30 00 -> CRC_A = 02 A8
        val crc = CrcUtils.crc16A(byteArrayOf(0x30, 0x00))
        assertEquals("02A8", HexCodec.encode(crc))
    }

    @Test
    fun mifareAccessBitsValidatesFactoryAndDetectsCorruptedTrailer() {
        val factoryTrailer = HexCodec.decode("FFFFFFFFFFFF FF0780 69 FFFFFFFFFFFF")
        val validInfo = MifareAccessBits.validateTrailer(factoryTrailer)
        assertTrue(validInfo.isValid)
        assertEquals(Triple(0, 0, 1), validInfo.trailerPermBits)

        val ndefTrailer = HexCodec.decode("A0A1A2A3A4A5 7F0788 40 D3F7D3F7D3F7")
        assertTrue(MifareAccessBits.validateTrailer(ndefTrailer).isValid)

        // Corrupt inverted complement byte 6
        val badTrailer = HexCodec.decode("FFFFFFFFFFFF 000780 69 FFFFFFFFFFFF")
        assertFalse(MifareAccessBits.validateTrailer(badTrailer).isValid)

        // Encode back factory access bits (C1=0, C2=0, C3=8)
        val encoded = MifareAccessBits.encodeAccessBytes(0x0, 0x0, 0x8)
        assertEquals("FF0780", HexCodec.encode(encoded))
    }
}
