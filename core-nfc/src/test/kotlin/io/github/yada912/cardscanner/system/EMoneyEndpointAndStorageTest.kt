package io.github.yada912.cardscanner.system

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.yada912.cardscanner.model.CardOrigin
import io.github.yada912.cardscanner.model.EMoneyData
import io.github.yada912.cardscanner.model.EMoneyIssuer
import io.github.yada912.cardscanner.model.EMoneySnapshot
import io.github.yada912.cardscanner.model.HardwareCapabilities
import io.github.yada912.cardscanner.model.NfcAdapterState
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.validation.CardSignatureMatcher
import io.github.yada912.cardscanner.system.storage.SqliteCardStorage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class EMoneyEndpointAndStorageTest {

    @Test
    fun persistsEMoneySnapshotsAndSupportsEndpointActions() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = SqliteCardStorage(ctx, dbName = "emoney_test_${System.nanoTime()}.db")
        try {
            val caps = HardwareCapabilities(
                deviceManufacturer = "INFINIX",
                deviceModel = "X6812B",
                deviceProduct = "X6812B-OP",
                androidVersionRelease = "11",
                sdkInt = 30,
                hasNfcHardware = true,
                isNfcEnabled = true,
                adapterState = NfcAdapterState.ENABLED,
                supportsHceIsoDep = true,
                supportsHceF = true,
                supportsOffHostUicc = false,
                supportsOffHostEse = false,
                supportsMifareClassicFeature = true,
                mifareClassicNote = "ok",
                hceSelectionModeOther = "ASK_IF_CONFLICT",
            )
            val system = CardScannerSystem.createForTesting(ctx, db, caps)

            val card = NfcCard(
                id = "em-1",
                name = "Mandiri e-Money (1098)",
                origin = CardOrigin.SCANNED,
                createdAtEpochMs = 1000L,
                updatedAtEpochMs = 1000L,
                uidHex = "04AABBCC112233",
                technologies = listOf(NfcTechnology.ISO_DEP),
                eMoney = EMoneyData(
                    issuer = EMoneyIssuer.MANDIRI_EMONEY,
                    cardGeneration = "ISO-DEP",
                    balanceMinorUnits = 45_000L,
                    currencyCode = "IDR",
                    cardNumber = "6032987654321098",
                    lastCheckedEpochMs = 1000L,
                ),
            )
            db.upsertCard(card)

            val sigKey = CardSignatureMatcher.computeSignatureKey(card)
            db.appendEMoneySnapshot(
                EMoneySnapshot(
                    cardId = card.id,
                    signatureKey = sigKey,
                    issuer = EMoneyIssuer.MANDIRI_EMONEY,
                    cardNumber = card.eMoney?.cardNumber,
                    balanceMinorUnits = 45_000L,
                    deltaMinorUnits = null,
                    currencyCode = "IDR",
                    timestampEpochMs = 1000L,
                ),
            )
            db.appendEMoneySnapshot(
                EMoneySnapshot(
                    cardId = card.id,
                    signatureKey = sigKey,
                    issuer = EMoneyIssuer.MANDIRI_EMONEY,
                    cardNumber = card.eMoney?.cardNumber,
                    balanceMinorUnits = 95_000L,
                    deltaMinorUnits = 50_000L,
                    currencyCode = "IDR",
                    timestampEpochMs = 2000L,
                ),
            )

            val history = system.eMoney.observeBalanceHistory(sigKey, limit = 10).first()
            assertEquals(2, history.size)
            assertEquals(95_000L, history[0].balanceMinorUnits)
            assertEquals(50_000L, history[0].deltaMinorUnits)

            val labeled = system.eMoney.labelEMoneyCard(card.id, "Commuter Toll Card")
            assertTrue(labeled is SystemResult.Success)
            assertEquals("Commuter Toll Card", labeled.getOrNull()?.name)

            val thresholded = system.eMoney.setLowBalanceThreshold(card.id, 50_000L)
            assertEquals(50_000L, thresholded.getOrNull()?.eMoney?.lowBalanceThresholdMinorUnits)

            val receipt = system.eMoney.exportBalanceReceiptText(card.id, includeFullCardNumber = false).getOrNull()
            assertNotNull(receipt)
            assertTrue(receipt!!.contains("Commuter Toll Card"))
            assertTrue(receipt.contains("6032 •••• •••• 1098"))

            val apps = system.eMoney.resolveTopUpApps(EMoneyIssuer.MANDIRI_EMONEY)
            assertTrue(apps.any { it.info.packageName == "id.bmri.livin" })

            // Snapshot note/category metadata + CSV/MD export
            val firstSnapId = history[0].id
            val metaRes = system.eMoney.updateSnapshotMeta(firstSnapId, "Tol Dalam Kota", "Toll")
            assertTrue(metaRes is SystemResult.Success)
            val updatedHist = system.eMoney.observeBalanceHistory(sigKey, limit = 10).first()
            assertEquals("Tol Dalam Kota", updatedHist[0].note)
            assertEquals("Toll", updatedHist[0].category)
            assertTrue(system.eMoney.exportExpensesCsv(sigKey).getOrNull()!!.contains("Tol Dalam Kota"))
            assertTrue(system.eMoney.exportExpensesMarkdown(sigKey).getOrNull()!!.contains("Toll"))

            // Redacted diagnostics export
            system.diagnostics.log(
                io.github.yada912.cardscanner.model.DiagnosticSeverity.INFO,
                "Scan",
                "Read card 04AABBCC112233",
                mapOf("uid" to "04AABBCC112233", "cardId" to card.id),
            )
            val redacted = system.diagnostics.exportDiagnosticReport(includeVaultSummary = true, redactSensitiveIds = true).getOrNull()!!
            assertTrue(!redacted.contains("04AABBCC112233"))

            // Backup timestamp tracking
            db.setLastExportEpochMs(5_000_000L)
            assertEquals(5_000_000L, system.vault.getLastExportEpochMs())

            system.eMoney.clearBalanceHistory(sigKey)
            assertTrue(system.eMoney.observeBalanceHistory(sigKey).first().isEmpty())
        } finally {
            db.close()
        }
    }
}
