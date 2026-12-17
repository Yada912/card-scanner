package io.github.yada912.cardscanner.model

import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.codec.NdefCodec
import io.github.yada912.cardscanner.model.codec.NdefPayloadBuilder
import io.github.yada912.cardscanner.model.export.CardExportCodec
import io.github.yada912.cardscanner.model.export.ExportFormat
import io.github.yada912.cardscanner.model.export.ExportOptions
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class CardExportCodecTest {

    private fun buildMifareCard(): NfcCard {
        val sectors = (0 until 16).map { s ->
            val blocks = (0 until 4).map { b ->
                val abs = s * 4 + b
                val data = when {
                    abs == 0 -> "04112233210804006263646566676869"
                    b == 3 -> "FFFFFFFFFFFFFF078069FFFFFFFFFFFF"
                    else -> "%02X".format(abs).repeat(16)
                }
                MifareBlock(
                    absoluteIndex = abs,
                    blockInSector = b,
                    dataHex = data,
                    isTrailer = b == 3,
                    isManufacturerBlock = abs == 0,
                )
            }
            MifareSector(s, authenticatedKeyA = "FFFFFFFFFFFF", authStatus = SectorAuthStatus.AUTHENTICATED_KEY_A, blocks = blocks)
        }
        val records = listOf(NdefPayloadBuilder.text("Gym Locker #42", "en"))
        return NfcCard(
            id = "card-mc-1",
            name = "Gym Badge",
            origin = CardOrigin.SCANNED,
            category = CardCategory.ACCESS_BADGE,
            notes = "Locker room card",
            tags = listOf("gym", "mifare"),
            customFields = mapOf("z_key" to "valZ", "a_key" to "valA"),
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 2000L,
            uidHex = "04112233",
            technologies = listOf(NfcTechnology.NFC_A, NfcTechnology.MIFARE_CLASSIC, NfcTechnology.NDEF),
            ndefRecords = records,
            rawNdefHex = HexCodec.encode(NdefCodec.encode(records)),
            nfcA = NfcAData("0004", "08"),
            mifareClassic = MifareClassicData(
                variant = MifareClassicVariant.CLASSIC_1K,
                sizeBytes = 1024,
                sectorCount = 16,
                blockCount = 64,
                sectors = sectors,
            ),
        )
    }

    @Test
    fun cardJsonExportImportRoundTripAndTamperDetection() {
        val card = buildMifareCard()
        val artifact = CardExportCodec.exportCard(card, ExportFormat.CARD_JSON_V1)
        assertFalse(artifact.encrypted)
        assertEquals(ExportFormat.CARD_JSON_V1, CardExportCodec.detectFormat(artifact.bytes))

        val json = artifact.bytes.toString(StandardCharsets.UTF_8)
        val imported = CardExportCodec.importCardJson(json)
        assertTrue(imported.isSuccess)
        assertEquals(card.uidHex, imported.getOrNull()!!.uidHex)
        assertEquals(16, imported.getOrNull()!!.mifareClassic!!.sectors.size)

        // Tamper with card name without updating integritySha256
        val tampered = json.replace("Gym Badge", "Tampered Badge")
        val tamperedResult = CardExportCodec.importCardJson(tampered)
        assertEquals(ErrorCode.IMPORT_CHECKSUM_MISMATCH, tamperedResult.errorOrNull()?.code)
    }

    @Test
    fun encryptedCardJsonAndBundleRoundTripWithAesGcm() {
        val card = buildMifareCard()
        val encrypted = CardExportCodec.exportCard(
            card = card,
            format = ExportFormat.CARD_JSON_V1,
            options = ExportOptions(passphrase = "hunter2-nfc"),
        )
        assertTrue(encrypted.encrypted)
        val json = encrypted.bytes.toString(StandardCharsets.UTF_8)
        assertFalse(json.contains("Gym Locker #42"))

        // Wrong passphrase fails
        val wrong = CardExportCodec.importCardJson(json, passphrase = "wrong-password")
        assertEquals(ErrorCode.IMPORT_DECRYPTION_FAILED, wrong.errorOrNull()?.code)

        // Correct passphrase succeeds
        val ok = CardExportCodec.importCardJson(json, passphrase = "hunter2-nfc")
        assertTrue(ok.isSuccess)
        assertEquals("Gym Badge", ok.getOrNull()!!.name)

        // Bundle encryption test
        val col = CardCollection("c1", "Everyday", cardIds = listOf(card.id), createdAtEpochMs = 1L, updatedAtEpochMs = 1L)
        val bundle = CardExportCodec.exportBundle(
            cards = listOf(card),
            collections = listOf(col),
            options = ExportOptions(passphrase = "bundle-pass"),
        )
        val importedBundle = CardExportCodec.importBundleJson(
            bundle.bytes.toString(StandardCharsets.UTF_8),
            passphrase = "bundle-pass",
        )
        assertTrue(importedBundle.isSuccess)
        assertEquals(1, importedBundle.getOrNull()!!.cards.size)
        assertEquals(1, importedBundle.getOrNull()!!.collections.size)
    }

    @Test
    fun flipperNfcMfdNdefAndCompactUriRoundTrips() {
        val mc = buildMifareCard()

        // Flipper .nfc
        val flipper = CardExportCodec.exportCard(mc, ExportFormat.FLIPPER_NFC)
        assertEquals(ExportFormat.FLIPPER_NFC, CardExportCodec.detectFormat(flipper.bytes))
        val fromFlipper = CardExportCodec.importFlipperNfc(flipper.bytes.toString(StandardCharsets.UTF_8)).getOrNull()!!
        assertEquals("04112233", fromFlipper.uidHex)
        assertEquals(16, fromFlipper.mifareClassic!!.sectorCount)
        assertEquals("04112233210804006263646566676869", fromFlipper.mifareClassic!!.sectors[0].blocks[0].dataHex)

        // .mfd binary 1024 bytes
        val mfd = CardExportCodec.exportCard(mc, ExportFormat.MIFARE_MFD)
        assertEquals(1024, mfd.bytes.size)
        val fromMfd = CardExportCodec.importMifareMfd(mfd.bytes, "backup.mfd").getOrNull()!!
        assertEquals(MifareClassicVariant.CLASSIC_1K, fromMfd.mifareClassic!!.variant)
        assertArrayEquals(mfd.bytes, CardExportCodec.encodeMifareMfd(fromMfd))

        // .ndef binary
        val ndefArt = CardExportCodec.exportCard(mc, ExportFormat.RAW_NDEF)
        val fromNdef = CardExportCodec.importRawNdef(ndefArt.bytes).getOrNull()!!
        assertEquals("Gym Locker #42", (fromNdef.ndefRecords[0].parsed as ParsedNdefPayload.Text).text)

        // Compact cardscanner:// URI
        val uri = CardExportCodec.exportCompactUri(mc)
        assertTrue(uri.startsWith("cardscanner://card/v1/"))
        val fromUri = CardExportCodec.importCompactUri(uri).getOrNull()!!
        assertEquals(mc.id, fromUri.id)
        assertEquals(mc.uidHex, fromUri.uidHex)
    }
}
