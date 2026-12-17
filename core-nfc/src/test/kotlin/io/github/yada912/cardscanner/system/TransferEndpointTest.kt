package io.github.yada912.cardscanner.system

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import io.github.yada912.cardscanner.model.CardCategory
import io.github.yada912.cardscanner.model.codec.NdefPayloadBuilder
import io.github.yada912.cardscanner.model.export.ExportFormat
import io.github.yada912.cardscanner.model.export.ExportOptions
import io.github.yada912.cardscanner.model.export.ImportConflictPolicy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TransferEndpointTest {

    private lateinit var context: Context
    private lateinit var system: CardScannerSystem

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        system = CardScannerSystem.createForTesting(context)
    }

    @Test
    fun exportInspectAndImportAcrossConflictPolicies() = runTest {
        val card = system.vault.createDraftCard(
            name = "Transit Card",
            category = CardCategory.TRANSIT,
            ndefRecords = listOf(NdefPayloadBuilder.uri("https://transit.example/123")),
        ).getOrNull()!!

        val col = system.vault.createCollection("Wallet").getOrNull()!!
        system.vault.addCardToCollection(col.id, card.id)

        // Export to file on disk
        val outFile = File(context.cacheDir, "test_export.nfccard.json")
        val exported = system.transfer.exportCardToFile(
            cardId = card.id,
            destinationFile = outFile,
            format = ExportFormat.CARD_JSON_V1,
            options = ExportOptions(passphrase = "secret-export"),
        )
        assertTrue(exported.isSuccess)
        assertTrue(outFile.exists())

        // Inspect via Uri.fromFile
        val preview = system.transfer.inspectImportUri(Uri.fromFile(outFile)).getOrNull()!!
        assertEquals(ExportFormat.CARD_JSON_V1, preview.detectedFormat)
        assertTrue(preview.encrypted)

        // Import KEEP_BOTH creates second copy
        val keepBoth = system.transfer.importFromUri(
            Uri.fromFile(outFile),
            passphrase = "secret-export",
            conflictPolicy = ImportConflictPolicy.KEEP_BOTH,
        ).getOrNull()!!
        assertEquals(1, keepBoth.importedCards.size)
        assertEquals(2, system.vault.listCards().getOrNull()!!.size)

        // Import SKIP skips existing ID
        val skip = system.transfer.importFromBytes(
            outFile.readBytes(),
            passphrase = "secret-export",
            conflictPolicy = ImportConflictPolicy.SKIP,
        ).getOrNull()!!
        assertEquals(1, skip.skippedCount)

        // Import OVERWRITE updates in place and keeps count at 2
        val overwrite = system.transfer.importFromBytes(
            outFile.readBytes(),
            passphrase = "secret-export",
            conflictPolicy = ImportConflictPolicy.OVERWRITE,
        ).getOrNull()!!
        assertEquals(1, overwrite.importedCards.size)
        assertEquals(2, system.vault.listCards().getOrNull()!!.size)

        // Compact URI round-trip
        val uri = system.transfer.exportCompactUri(card.id).getOrNull()!!
        val fromCompact = system.transfer.importFromCompactUri(uri).getOrNull()!!
        assertEquals(1, fromCompact.importedCards.size)
        assertEquals(3, system.vault.listCards().getOrNull()!!.size)

        // Bundle export
        val bundle = system.transfer.exportBundle().getOrNull()!!
        assertEquals(3, bundle.cardCount)
    }
}
