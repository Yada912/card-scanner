package io.github.yada912.cardscanner.model

import io.github.yada912.cardscanner.model.codec.NdefPayloadBuilder
import io.github.yada912.cardscanner.model.registry.AidRegistry
import io.github.yada912.cardscanner.model.validation.CardDiffEngine
import io.github.yada912.cardscanner.model.validation.CardValidator
import io.github.yada912.cardscanner.model.validation.EmulationAssessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidationDiffAssessmentTest {

    @Test
    fun validatorRejectsUnsafeTrailerAndInvalidAid() {
        assertNull(
            CardValidator.validateMifareBlockWrite(
                blockIndex = 3,
                dataHex = "FFFFFFFFFFFFFF078069FFFFFFFFFFFF",
                allowTrailer = true,
                allowBlock0 = false,
            ),
        )
        assertNotNull(
            CardValidator.validateMifareBlockWrite(
                blockIndex = 3,
                dataHex = "FFFFFFFFFFFF00000069FFFFFFFFFFFF",
                allowTrailer = true,
                allowBlock0 = false,
            ),
        )
        assertNotNull(
            CardValidator.validateMifareBlockWrite(
                blockIndex = 0,
                dataHex = "00".repeat(16),
                allowTrailer = false,
                allowBlock0 = false,
            ),
        )
        assertNotNull(
            CardValidator.validateUltralightPageWrite(
                pageIndex = 2,
                dataHex = "00000000",
                allowSystemPageWrite = false,
            ),
        )

        val badAidCard = NfcCard(
            id = "bad-aid",
            name = "Bad AID",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
            virtualProfile = VirtualCardProfile(aids = listOf("1234")), // < 5 bytes
        )
        assertFalse(CardValidator.validateCard(badAidCard).isValid)
    }

    @Test
    fun diffEngineDetectsMetadataAndBlockChanges() {
        val base = NfcCard(
            id = "c1",
            name = "Card A",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
            ndefRecords = listOf(NdefPayloadBuilder.text("Hello")),
        )
        val edited = base.copy(
            name = "Card A (Updated)",
            ndefRecords = listOf(NdefPayloadBuilder.text("World")),
        )
        val diff = CardDiffEngine.diff(base, edited)
        assertFalse(diff.isIdentical)
        assertTrue(diff.changes.any { it.path == "name" })
        assertTrue(diff.changes.any { it.path == "ndefRecords[0]" })
        assertTrue(CardDiffEngine.diff(base, base).isIdentical)
    }

    @Test
    fun emulationAssessorEvaluatesCapabilitiesAccurately() {
        val classicNoNdef = NfcCard(
            id = "mc-only",
            name = "Classic Badge",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
            technologies = listOf(NfcTechnology.NFC_A, NfcTechnology.MIFARE_CLASSIC),
        )
        val a1 = EmulationAssessor.assess(classicNoNdef)
        assertEquals(EmulationSupportLevel.HARDWARE_UID_OR_CRYPTO_UNSUPPORTED, a1.level)
        assertFalse(a1.canActivateHce)

        val ndefUltralight = NfcCard(
            id = "ul-ndef",
            name = "NDEF Sticker",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
            technologies = listOf(NfcTechnology.NFC_A, NfcTechnology.MIFARE_ULTRALIGHT, NfcTechnology.NDEF),
            ndefRecords = listOf(NdefPayloadBuilder.uri("https://example.com")),
        )
        val a2 = EmulationAssessor.assess(ndefUltralight)
        assertEquals(EmulationSupportLevel.CONVERTIBLE_TO_NDEF_VIRTUAL, a2.level)
        assertTrue(a2.canActivateHce)
        assertEquals(listOf(AidRegistry.AID_NDEF_TYPE4), a2.supportedAids)
    }
}
