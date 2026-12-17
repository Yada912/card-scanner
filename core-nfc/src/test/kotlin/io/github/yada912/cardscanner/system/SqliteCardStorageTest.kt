package io.github.yada912.cardscanner.system

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.yada912.cardscanner.model.ApduLogEntry
import io.github.yada912.cardscanner.model.CardCategory
import io.github.yada912.cardscanner.model.CardFilter
import io.github.yada912.cardscanner.model.CardOrigin
import io.github.yada912.cardscanner.model.CardSortOrder
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.ScanHistoryEntry
import io.github.yada912.cardscanner.model.codec.NdefPayloadBuilder
import io.github.yada912.cardscanner.system.storage.SqliteCardStorage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SqliteCardStorageTest {

    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var storage: SqliteCardStorage

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbName = "test_vault_${System.nanoTime()}.db"
        storage = SqliteCardStorage(context, dbName)
    }

    @After
    fun tearDown() {
        storage.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun persistsCardsRevisionsCollectionsSlotsKeysAndLogsAcrossReopen() = runTest {
        val c1 = NfcCard(
            id = "c1",
            name = "Office Keycard",
            origin = CardOrigin.SCANNED,
            category = CardCategory.ACCESS_BADGE,
            tags = listOf("work", "door"),
            favorite = true,
            createdAtEpochMs = 100L,
            updatedAtEpochMs = 200L,
            uidHex = "04AABBCC",
            technologies = listOf(NfcTechnology.NFC_A, NfcTechnology.NDEF),
            ndefRecords = listOf(NdefPayloadBuilder.text("Door 3F")),
        )
        val c2 = NfcCard(
            id = "c2",
            name = "Apartment Lobby",
            origin = CardOrigin.VIRTUAL_CARD,
            category = CardCategory.ACCESS_BADGE,
            createdAtEpochMs = 150L,
            updatedAtEpochMs = 250L,
            technologies = listOf(NfcTechnology.ISO_DEP),
            ndefRecords = listOf(NdefPayloadBuilder.uri("https://home.local")),
        )
        storage.upsertCard(c1)
        storage.upsertCard(c2)

        // Update c1 with revision
        storage.upsertCard(c1.copy(name = "Office Keycard v2", updatedAtEpochMs = 300L), revisionReason = "rename")
        assertEquals(1, storage.listRevisions("c1").size)

        // Collection
        val col = io.github.yada912.cardscanner.model.CardCollection(
            id = "col-1",
            name = "Daily",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )
        storage.upsertCollection(col)
        storage.addCardToCollection("col-1", "c1")
        storage.upsertCollection(col.copy(name = "Daily Wallet", updatedAtEpochMs = 2L))

        // Slot & Active card
        storage.assignSlot(0, "c2", "Lobby", 500L)
        storage.setActiveEmulationCardId("c2")

        // Custom MIFARE key
        storage.addMifareKey(
            io.github.yada912.cardscanner.model.MifareKeyEntry("112233445566", "Office Sector 4", false, 600L),
        )

        // Logs & History
        storage.appendApduLog(ApduLogEntry(timestampEpochMs = 10L, cardId = "c2", cardName = "Lobby", commandHex = "00A40400", responseHex = "", statusWord = "9000"))
        storage.appendScanHistory(ScanHistoryEntry(timestampEpochMs = 20L, uidHex = "04AABBCC", chipName = "NTAG215", technologies = listOf(NfcTechnology.NDEF), savedCardId = "c1", summary = "Read"))

        // Close and reopen SQLite database
        storage.close()
        storage = SqliteCardStorage(context, dbName)

        assertEquals(2, storage.listCards().size)
        assertEquals("Office Keycard v2", storage.getCard("c1")?.name)
        assertEquals(1, storage.listRevisions("c1").size)
        assertEquals("Daily Wallet", storage.getCollection("col-1")?.name)
        assertEquals(listOf("c1"), storage.getCollection("col-1")?.cardIds)
        assertEquals("c2", storage.listSlots()[0].cardId)
        assertEquals("c2", storage.getActiveEmulationCardId())
        assertTrue(storage.listMifareKeys().any { it.keyHex == "112233445566" })
        assertTrue(storage.listMifareKeys().any { it.keyHex == "FFFFFFFFFFFF" && it.isBuiltIn })
        assertEquals(1, storage.observeApduLogs().first().size)
        assertEquals(1, storage.observeScanHistory().first().size)

        // Filter & sort check
        val queryMatch = storage.listCards(CardFilter(query = "Door 3F", sortOrder = CardSortOrder.NAME_ASC))
        assertEquals(1, queryMatch.size)
        assertEquals("c1", queryMatch[0].id)

        // Delete cascades revisions and clears active card when deleted
        assertTrue(storage.deleteCard("c2"))
        assertNull(storage.getActiveEmulationCardId())
        assertNotNull(storage.getVaultStats())
    }
}
