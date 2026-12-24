package io.github.yada912.cardscanner.model

import io.github.yada912.cardscanner.model.analysis.NfcProtocolAnalyzer
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.codec.NdefCodec
import io.github.yada912.cardscanner.model.codec.NdefPayloadBuilder
import io.github.yada912.cardscanner.model.codec.QrCodeEncoder
import io.github.yada912.cardscanner.model.emoney.EMoneyProtocolCodec
import io.github.yada912.cardscanner.model.validation.CardSignatureMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolLabAndQrTest {

    @Test
    fun qrCodeEncoderBuildsValidFinderPatternsAndHandlesMultipleVersions() {
        val m1 = QrCodeEncoder.encode("cardscanner://c/abc123")
        assertNotNull(m1)
        assertTrue(m1!!.size >= 21)
        // Top-left finder corner (0,0) dark, (1,1) light, (3,3) dark
        assertTrue(m1.get(0, 0))
        assertFalse(m1.get(1, 1))
        assertTrue(m1.get(3, 3))
        // Top-right finder corner
        assertTrue(m1.get(m1.size - 1, 0))
        assertFalse(m1.get(m1.size - 2, 1))
        // Bottom-left finder corner
        assertTrue(m1.get(0, m1.size - 1))

        val longer = "cardscanner://c/" + "A".repeat(220)
        val mLong = QrCodeEncoder.encode(longer)
        assertNotNull(mLong)
        assertTrue(mLong!!.size > m1.size)

        assertNull(QrCodeEncoder.encode(""))
        assertNull(QrCodeEncoder.encode("X".repeat(500)))
    }

    @Test
    fun protocolAnalyzerDecodesStatusWordsTlvAndAccessBits() {
        assertTrue(NfcProtocolAnalyzer.decodeStatusWord("9000").contains("OK"))
        assertTrue(NfcProtocolAnalyzer.decodeStatusWord("6A82").contains("not found", ignoreCase = true))
        assertTrue(NfcProtocolAnalyzer.decodeStatusWord("91AE").contains("DESFire"))
        assertTrue(NfcProtocolAnalyzer.decodeStatusWord("6C10").contains("10"))

        val fciHex = "6F1E840E325041592E5359532E4444463031A50C500A56495341204445424954"
        val nodes = NfcProtocolAnalyzer.parseBerTlv(fciHex)
        assertEquals(1, nodes.size)
        assertEquals("6F", nodes[0].tagHex)
        assertEquals(2, nodes[0].children.size)

        val validTrailer = NfcProtocolAnalyzer.decodeMifareAccessBits("FFFFFFFFFFFFFF078069FFFFFFFFFFFF")
        assertTrue(validTrailer.isValid)
        assertNull(validTrailer.brickWarning)

        val badTrailer = NfcProtocolAnalyzer.decodeMifareAccessBits("FFFFFFFFFFFF00000000FFFFFFFFFFFF")
        assertFalse(badTrailer.isValid)
        assertNotNull(badTrailer.brickWarning)

        // Valid MIFARE value block for int=42, addr=0x05
        val vb = NfcProtocolAnalyzer.decodeMifareValueBlock("2A000000D5FFFFFF2A00000005FA05FA")
        assertNotNull(vb)
        assertEquals(42, vb!!.value)
        assertEquals(5, vb.addressByte)
    }

    @Test
    fun ndefFrameInspectionAndDicCodecAndNtagBuilder() {
        val raw = HexCodec.encode(NdefCodec.encode(listOf(NdefPayloadBuilder.text("YanNFC"))))
        val frames = NfcProtocolAnalyzer.inspectNdefFrames(raw)
        assertEquals(1, frames.size)
        assertTrue(frames[0].mb)
        assertTrue(frames[0].me)
        assertTrue(frames[0].sr)
        assertEquals("T", frames[0].typeText)

        val dic = """
            # Sample keys
            FFFFFFFFFFFF
            a0a1a2a3a4a5 # MAD
            FFFFFFFFFFFF
            BAD
        """.trimIndent()
        val parsed = NfcProtocolAnalyzer.parseMifareDic(dic)
        assertEquals(2, parsed.size)
        val exported = NfcProtocolAnalyzer.formatMifareDic(parsed)
        assertTrue(exported.contains("FFFFFFFFFFFF"))
        assertTrue(exported.contains("A0A1A2A3A4A5"))

        val cmds = NfcProtocolAnalyzer.NtagConfigBuilder.buildPasswordProtectCommands(
            MifareUltralightVariant.NTAG_215,
            "12345678",
            "ABCD",
            4,
        )
        assertNotNull(cmds)
        assertEquals(3, cmds!!.size)
        assertEquals("A28512345678", cmds[0])
        assertEquals("A286ABCD0000", cmds[1])
        assertEquals("A28300000004", cmds[2])
    }

    @Test
    fun extendedEMoneyParsersAndAnalytics() {
        // Formatters
        assertEquals("S$12.50", EMoneyTopUpRegistry.formatBalance(1250L, "SGD"))
        assertEquals("HK$15.3", EMoneyTopUpRegistry.formatBalance(153L, "HKD"))

        // HK Octopus FeliCa (raw = 350 + 153 = 503 = 0x000001F7)
        val octResp = ByteArray(13 + 16)
        octResp[1] = 0x07
        octResp[12] = 0x01
        octResp[15] = 0x01
        octResp[16] = 0xF7.toByte()
        assertEquals(153L, EMoneyProtocolCodec.parseFelicaOctopusBlock(octResp))

        // EMV PPSE FCI summary
        val fci = HexCodec.decode("6F1E840E325041592E5359532E4444463031A50C500A56495341204445424954")
        val emv = EMoneyProtocolCodec.parseEmvPpseSummary(fci)
        assertNotNull(emv)
        assertEquals("VISA DEBIT", emv!!.applicationLabel)

        // Portfolio analytics & exports
        val now = 1_750_000_000_000L
        val card = NfcCard(
            id = "em-1",
            name = "Commuter Card",
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            eMoney = EMoneyData(
                issuer = EMoneyIssuer.MANDIRI_EMONEY,
                balanceMinorUnits = 50_000L,
                currencyCode = "IDR",
                lastCheckedEpochMs = now,
                lowBalanceThresholdMinorUnits = 60_000L,
            ),
        )
        val snaps = listOf(
            EMoneySnapshot(1L, "em-1", "k", EMoneyIssuer.MANDIRI_EMONEY, null, 50_000L, -15_000L, "IDR", now - 1000, "Toll", "Toll"),
            EMoneySnapshot(2L, "em-1", "k", EMoneyIssuer.MANDIRI_EMONEY, null, 65_000L, 50_000L, "IDR", now - 2000, "ATM", "Top-Up"),
        )
        val summary = EMoneyAnalytics.summarize(listOf(card), snaps, now)
        assertEquals(50_000L, summary.totalBalancesByCurrency["IDR"])
        assertEquals(1, summary.lowBalanceCardCount)
        assertEquals(50_000L, summary.topUp30dByCurrency["IDR"])
        assertEquals(15_000L, summary.spend30dByCurrency["IDR"])
        assertTrue(EMoneyAnalytics.exportExpensesCsv(snaps, mapOf("em-1" to "Commuter Card")).contains("Toll"))
        assertTrue(EMoneyAnalytics.exportExpensesMarkdown(snaps, mapOf("em-1" to "Commuter Card")).contains("| Commuter Card |"))
    }

    @Test
    fun signatureMatcherHonorsPinnedStrategyAndPopulatesBreakdown() {
        val rawNdef = HexCodec.encode(NdefCodec.encode(listOf(NdefPayloadBuilder.text("DeskTag"))))
        val saved = NfcCard(
            id = "saved-1",
            name = "Desk Tag",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
            uidHex = "11223344",
            rawNdefHex = rawNdef,
            customFields = emptyMap<String, String>().withSignatureStrategy(SignatureMatchStrategy.NDEF_HASH),
        )
        val tappedDifferentUidSameNdef = NfcCard(
            id = "tap-2",
            name = "NTAG",
            createdAtEpochMs = 2L,
            updatedAtEpochMs = 2L,
            uidHex = "AABBCCDD",
            rawNdefHex = rawNdef,
        )
        val matches = CardSignatureMatcher.findMatches(tappedDifferentUidSameNdef, listOf(saved))
        assertEquals(1, matches.size)
        assertEquals("Desk Tag", matches[0].matchedCardName)
        assertTrue(matches[0].signalBreakdown.isNotEmpty())
        assertEquals("NDEF Payload", matches[0].signalBreakdown[0].signal)
    }
}
