package io.github.yada912.cardscanner.system

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.yada912.cardscanner.model.CardCategory
import io.github.yada912.cardscanner.model.CardMetadataPatch
import io.github.yada912.cardscanner.model.CardOrigin
import io.github.yada912.cardscanner.model.ErrorCode
import io.github.yada912.cardscanner.model.MifareBlock
import io.github.yada912.cardscanner.model.MifareClassicData
import io.github.yada912.cardscanner.model.MifareClassicVariant
import io.github.yada912.cardscanner.model.MifarePage
import io.github.yada912.cardscanner.model.MifareSector
import io.github.yada912.cardscanner.model.MifareUltralightData
import io.github.yada912.cardscanner.model.MifareUltralightVariant
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.ParsedNdefPayload
import io.github.yada912.cardscanner.model.SectorAuthStatus
import io.github.yada912.cardscanner.model.codec.NdefPayloadBuilder
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VaultEndpointTest {

    private lateinit var system: CardScannerSystem

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        system = CardScannerSystem.createForTesting(ctx)
    }

    @Test
    fun editNdefRecordsReorderAndRestoreRevision() = runTest {
        val created = system.vault.createDraftCard(
            name = "My Smart Tag",
            category = CardCategory.SMART_TAG,
            ndefRecords = listOf(
                NdefPayloadBuilder.text("First"),
                NdefPayloadBuilder.uri("https://example.com"),
            ),
            tags = listOf("tag1"),
        ).getOrNull()!!

        val appended = system.vault.appendNdefRecord(created.id, NdefPayloadBuilder.text("Third")).getOrNull()!!
        assertEquals(3, appended.ndefRecords.size)

        val reordered = system.vault.reorderNdefRecords(created.id, listOf(2, 0, 1)).getOrNull()!!
        assertEquals("Third", (reordered.ndefRecords[0].parsed as ParsedNdefPayload.Text).text)

        val patched = system.vault.updateMetadata(
            created.id,
            CardMetadataPatch(favorite = true, notes = "Updated note"),
        ).getOrNull()!!
        assertTrue(patched.favorite)

        val revs = system.vault.listRevisions(created.id).getOrNull()!!
        assertTrue(revs.size >= 3)

        val restored = system.vault.restoreRevision(created.id, revs.last().revisionId).getOrNull()!!
        assertEquals(2, restored.ndefRecords.size)

        val dup = system.vault.duplicateCard(created.id, targetOrigin = CardOrigin.TEMPLATE).getOrNull()!!
        val diff = system.vault.diffCards(created.id, dup.id).getOrNull()!!
        assertFalse(diff.isIdentical) // name and origin differ
    }

    @Test
    fun lowLevelMifareAndUltralightEditsEnforceSafetyGuards() = runTest {
        val dumpCard = NfcCard(
            id = "dump-1",
            name = "Raw Dump",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
            technologies = listOf(NfcTechnology.MIFARE_CLASSIC, NfcTechnology.MIFARE_ULTRALIGHT),
            mifareClassic = MifareClassicData(
                variant = MifareClassicVariant.CLASSIC_1K,
                sizeBytes = 1024,
                sectorCount = 1,
                blockCount = 4,
                sectors = listOf(
                    MifareSector(
                        index = 0,
                        authStatus = SectorAuthStatus.AUTHENTICATED_KEY_A,
                        blocks = listOf(
                            MifareBlock(0, 0, "04112233000000000000000000000000", isManufacturerBlock = true),
                            MifareBlock(1, 1, "00".repeat(16)),
                            MifareBlock(3, 3, "FFFFFFFFFFFFFF078069FFFFFFFFFFFF", isTrailer = true),
                        ),
                    ),
                ),
            ),
            mifareUltralight = MifareUltralightData(
                variant = MifareUltralightVariant.NTAG_213,
                pageCount = 6,
                pages = listOf(
                    MifarePage(0, "04112233", isSystemPage = true),
                    MifarePage(4, "0300FE00", isSystemPage = false),
                ),
            ),
        )
        system.vault.saveCard(dumpCard)

        // Block 0 blocked without override
        val b0Blocked = system.vault.updateMifareClassicBlock(dumpCard.id, 0, "AA".repeat(16))
        assertEquals(ErrorCode.UNSAFE_OPERATION_BLOCKED, b0Blocked.errorOrNull()?.code)

        // Corrupted access-bit trailer rejected even with allowTrailer = true
        val badTrailer = system.vault.updateMifareClassicBlock(
            dumpCard.id,
            3,
            "FFFFFFFFFFFF00000069FFFFFFFFFFFF",
            allowTrailer = true,
        )
        assertEquals(ErrorCode.UNSAFE_OPERATION_BLOCKED, badTrailer.errorOrNull()?.code)

        // Regular data block succeeds
        val b1Ok = system.vault.updateMifareClassicBlock(dumpCard.id, 1, "DEADBEEF".repeat(4))
        assertTrue(b1Ok.isSuccess)

        // Ultralight page 0 blocked unless allowSystemPageWrite = true
        assertEquals(
            ErrorCode.UNSAFE_OPERATION_BLOCKED,
            system.vault.updateUltralightPage(dumpCard.id, 0, "11223344").errorOrNull()?.code,
        )
        assertTrue(system.vault.updateUltralightPage(dumpCard.id, 4, "CAFEBABE").isSuccess)
    }
}
