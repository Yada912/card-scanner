package io.github.yada912.cardscanner.model

import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.emoney.EMoneyProtocolCodec
import io.github.yada912.cardscanner.model.validation.CardSignatureMatcher
import io.github.yada912.cardscanner.model.validation.SignatureMatchLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EMoneyAndSignatureTest {

    @Test
    fun parsesMandiriEMoneyBalanceAndCardNumber() {
        // 45,000 IDR in little-endian = 0x0000AFC8 -> C8 AF 00 00
        val balBytes = HexCodec.decode("C8AF0000000000000000")
        assertEquals(45_000L, EMoneyProtocolCodec.parseMandiriBalance(balBytes))

        val infoBytes = HexCodec.decode("60329876543210980000")
        assertEquals("6032987654321098", EMoneyProtocolCodec.parseMandiriCardNumber(infoBytes))
    }

    @Test
    fun parsesBniTapCashPurseAndLogs() {
        // bytes 2..4 = 0x0186A0 (100,000 IDR BE), bytes 8..15 = BCD CAN
        val purse = HexCodec.decode("00000186A00000007546123456789012")
        val parsed = EMoneyProtocolCodec.parseBniTapCashPurse(purse)
        assertNotNull(parsed)
        assertEquals(100_000L, parsed!!.balanceMinorUnits)
        assertEquals("7546123456789012", parsed.cardNumber)

        // Single 16-byte log record: type 0x31 (Top-Up), amt 0x00C350 (50,000), sec = 0x00000001
        val logData = HexCodec.decode("3100C350000000010000000000000000")
        val logs = EMoneyProtocolCodec.parseBniTapCashLogs(logData)
        assertEquals(1, logs.size)
        assertEquals("Top-Up", logs[0].typeLabel)
        assertEquals(50_000L, logs[0].amountMinorUnits)
        assertNotNull(logs[0].timestampText)
    }

    @Test
    fun parsesBcaFlazzBriBrizziAndJakCard() {
        // 75,000 IDR BE = 0x000124F8
        assertEquals(75_000L, EMoneyProtocolCodec.parseBcaFlazzBalance(HexCodec.decode("000124F8")))
        assertEquals("0145123456789012", EMoneyProtocolCodec.parseBcaFlazzCardNumber(HexCodec.decode("0145123456789012")))

        // BRIZZI info file: 3 prefix bytes + 8 BCD card no bytes
        val brizziInfo = HexCodec.decode("0000006013001234567890")
        assertEquals("6013001234567890", EMoneyProtocolCodec.parseBriBrizziCardNumber(brizziInfo))
        // 25,000 IDR LE = A8 61 00 00
        assertEquals(25_000L, EMoneyProtocolCodec.parseBriBrizziBalance(HexCodec.decode("A8610000"), littleEndian = true))
        assertEquals(25_000L, EMoneyProtocolCodec.parseJakCardBalance(HexCodec.decode("000061A8"), littleEndian = false))
    }

    @Test
    fun parsesFelicaKmtAndSuicaResponses() {
        val idm = HexCodec.decode("0102030405060708")
        val cmd = EMoneyProtocolCodec.buildFelicaReadWithoutEncryption(idm, EMoneyProtocolCodec.FELICA_SERVICE_KMT_BALANCE, 1)
        assertEquals(0x06.toByte(), cmd[1])
        assertEquals(0x0B.toByte(), cmd[11])
        assertEquals(0x10.toByte(), cmd[12])

        // KMT response: 13-byte header + 16-byte block (30,000 IDR LE = 30 75 00 00)
        val kmtResp = HexCodec.decode("1D07010203040506070800000130750000000000000000000000000000")
        assertEquals(30_000L, EMoneyProtocolCodec.parseFelicaKmtBlock(kmtResp))

        // Suica response: proc 0x01 (Fare), date 2026-12-25 -> ((26 shl 9) | (12 shl 5) | 25) = 0x3599, bal 1230 JPY LE = CE 04
        val suicaBlock = ByteArray(16)
        suicaBlock[1] = 0x01
        suicaBlock[4] = 0x35
        suicaBlock[5] = 0x99.toByte()
        suicaBlock[10] = 0xCE.toByte()
        suicaBlock[11] = 0x04
        val suicaHeader = HexCodec.decode("1D070102030405060708000001")
        val suicaResp = suicaHeader + suicaBlock
        val parsedSuica = EMoneyProtocolCodec.parseFelicaSuicaBlocks(suicaResp)
        assertNotNull(parsedSuica)
        assertEquals(1230L, parsedSuica!!.first)
        assertEquals("2026-12-25", parsedSuica.second[0].timestampText)
        assertEquals("Fare", parsedSuica.second[0].typeLabel)
    }

    @Test
    fun formatsBalancesDeltasAndMasksCardNumbers() {
        assertEquals("Rp 45.000", EMoneyTopUpRegistry.formatBalance(45_000L, "IDR"))
        assertEquals("+Rp 50.000", EMoneyTopUpRegistry.formatDelta(50_000L, "IDR"))
        assertEquals("-Rp 12.500", EMoneyTopUpRegistry.formatDelta(-12_500L, "IDR"))
        assertEquals("¥1,230", EMoneyTopUpRegistry.formatBalance(1_230L, "JPY"))
        assertEquals("6032 •••• •••• 1098", EMoneyTopUpRegistry.maskCardNumber("6032987654321098"))
    }

    @Test
    fun matchesCustomLabeledCardsByUidAndSignatures() {
        val bikeKeyVault = NfcCard(
            id = "vault-bike",
            name = "My Bike Key",
            origin = CardOrigin.SCANNED,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
            uidHex = "91920BB3",
            technologies = listOf(NfcTechnology.NFC_A, NfcTechnology.MIFARE_CLASSIC),
            chipSummary = ChipIdentification("MIFARE Classic 1K", "MIFARE Classic"),
            nfcA = NfcAData(atqaHex = "0004", sakHex = "08"),
        )

        assertTrue(CardSignatureMatcher.isCustomLabeled(bikeKeyVault))

        val autoNamed = bikeKeyVault.copy(id = "auto-1", name = "MIFARE Classic 1K (91920BB3)")
        assertFalse(CardSignatureMatcher.isCustomLabeled(autoNamed))

        // Repeat scan of exact same bike key
        val rescanExact = bikeKeyVault.copy(id = "scan-2", name = "MIFARE Classic 1K (91920BB3)")
        val exactMatches = CardSignatureMatcher.findMatches(rescanExact, listOf(bikeKeyVault))
        assertEquals(1, exactMatches.size)
        assertEquals(SignatureMatchLevel.EXACT_CARD, exactMatches[0].matchLevel)
        assertEquals("My Bike Key", exactMatches[0].matchedCardName)
        assertTrue(exactMatches[0].isCustomLabeled)

        // Different UID but same chip + ATQA/SAK + tech stack + AIDs -> STRONG or SIMILAR signature
        val cloneCard = NfcCard(
            id = "scan-3",
            name = "MIFARE Classic 1K (AABBCCDD)",
            origin = CardOrigin.SCANNED,
            createdAtEpochMs = 2L,
            updatedAtEpochMs = 2L,
            uidHex = "AABBCCDD",
            technologies = listOf(NfcTechnology.NFC_A, NfcTechnology.MIFARE_CLASSIC),
            chipSummary = ChipIdentification("MIFARE Classic 1K", "MIFARE Classic"),
            nfcA = NfcAData(atqaHex = "0004", sakHex = "08"),
        )
        val sigMatches = CardSignatureMatcher.findMatches(cloneCard, listOf(bikeKeyVault))
        assertEquals(1, sigMatches.size)
        assertEquals(SignatureMatchLevel.SIMILAR_SIGNATURE, sigMatches[0].matchLevel)
        assertEquals("My Bike Key", sigMatches[0].matchedCardName)

        // Unrelated card -> no match
        val unrelated = NfcCard(
            id = "scan-4",
            name = "NTAG215",
            origin = CardOrigin.SCANNED,
            createdAtEpochMs = 3L,
            updatedAtEpochMs = 3L,
            uidHex = "04112233445566",
            technologies = listOf(NfcTechnology.NFC_A, NfcTechnology.NDEF),
            chipSummary = ChipIdentification("NTAG215", "NTAG"),
            nfcA = NfcAData(atqaHex = "0044", sakHex = "00"),
        )
        assertTrue(CardSignatureMatcher.findMatches(unrelated, listOf(bikeKeyVault)).isEmpty())
    }
}
