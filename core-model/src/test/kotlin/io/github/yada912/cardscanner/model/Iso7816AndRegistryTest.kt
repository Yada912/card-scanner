package io.github.yada912.cardscanner.model

import io.github.yada912.cardscanner.model.apdu.ApduCommand
import io.github.yada912.cardscanner.model.apdu.ApduResponse
import io.github.yada912.cardscanner.model.apdu.BerTlvParser
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.registry.AidRegistry
import io.github.yada912.cardscanner.model.registry.ChipIdentifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Iso7816AndRegistryTest {

    @Test
    fun apduCommandParsesAllShortAndExtendedCases() {
        // Case 1: header only
        val c1 = ApduCommand.parse(HexCodec.decode("00B00000"))!!
        assertEquals(0xB0, c1.ins)
        assertEquals(null, c1.le)
        assertTrue(c1.data.isEmpty())

        // Case 2S: Le=00 -> 256
        val c2 = ApduCommand.parse(HexCodec.decode("00B0000000"))!!
        assertEquals(256, c2.le)

        // Case 4S: SELECT NDEF Type 4 AID
        val select = ApduCommand.selectAid(HexCodec.decode(AidRegistry.AID_NDEF_TYPE4), includeLe = true)
        val parsed = ApduCommand.parse(select.toBytes())!!
        assertTrue(parsed.isSelectAid())
        assertEquals(AidRegistry.AID_NDEF_TYPE4, parsed.dataHex)
        assertEquals(256, parsed.le)

        // Case 3E: extended Lc
        val extData = ByteArray(300) { 0x41 }
        val extCmd = ApduCommand(0x00, 0xD6, 0x00, 0x00, extData, le = null)
        val extParsed = ApduCommand.parse(extCmd.toBytes())!!
        assertEquals(300, extParsed.data.size)
        assertEquals(null, extParsed.le)
    }

    @Test
    fun berTlvParserParsesNestedFciStructure() {
        // 6F [ 84 07 D2760000850101  A5 03 88 01 01 ]
        val fci = HexCodec.decode("6F0E8407D2760000850101A503880101")
        val nodes = BerTlvParser.parse(fci)
        assertEquals(1, nodes.size)
        assertEquals("6F", nodes[0].tagHex)
        val dfName = nodes[0].findFirst("84")
        assertNotNull(dfName)
        assertEquals(AidRegistry.AID_NDEF_TYPE4, dfName!!.valueHex)
        val sfi = nodes[0].findFirst("88")
        assertEquals("01", sfi!!.valueHex)

        val resp = ApduResponse.parse(fci + HexCodec.decode("9000"))!!
        assertTrue(resp.isSuccess)
        assertEquals("9000", resp.statusWordHex)
    }

    @Test
    fun aidRegistryAndChipIdentifierDetectKnownChipsAndAids() {
        assertEquals("NFC Forum Type 4 NDEF v2", AidRegistry.findAid(AidRegistry.AID_NDEF_TYPE4)?.name)
        assertEquals("GPN Indonesia (Gerbang Pembayaran Nasional)", AidRegistry.findAid("A0000006021010")?.name)
        assertEquals("BCA Flazz", AidRegistry.findAid("F0464C415A5A")?.name)
        assertEquals("KMT / Commuter Line FeliCa", AidRegistry.findFeliCaSystemCode("8008")?.name)

        val ntag215 = ChipIdentifier.identify(
            technologies = listOf(NfcTechnology.NFC_A, NfcTechnology.MIFARE_ULTRALIGHT),
            atqaHex = "0044",
            sakHex = "00",
            ultralightVersionHex = "0004040201001103",
        )
        assertEquals("NTAG215 (540B)", ntag215.chipName)
        assertEquals(IdentificationConfidence.HIGH, ntag215.confidence)

        val classic1k = ChipIdentifier.identify(
            technologies = listOf(NfcTechnology.NFC_A, NfcTechnology.MIFARE_CLASSIC),
            atqaHex = "0004",
            sakHex = "08",
        )
        assertEquals("MIFARE Classic 1K", classic1k.chipName)

        val hcePeer = ChipIdentifier.identify(
            technologies = listOf(NfcTechnology.NFC_A, NfcTechnology.ISO_DEP),
            atqaHex = "0004",
            sakHex = "20",
            uidHex = "08AABBCC",
        )
        assertTrue(hcePeer.chipName.contains("HCE"))
    }
}
