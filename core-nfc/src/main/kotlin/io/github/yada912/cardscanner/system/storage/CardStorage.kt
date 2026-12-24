package io.github.yada912.cardscanner.system.storage

import io.github.yada912.cardscanner.model.ApduLogEntry
import io.github.yada912.cardscanner.model.CardCollection
import io.github.yada912.cardscanner.model.CardFilter
import io.github.yada912.cardscanner.model.CardRevision
import io.github.yada912.cardscanner.model.CardSortOrder
import io.github.yada912.cardscanner.model.DiagnosticEvent
import io.github.yada912.cardscanner.model.EMoneySnapshot
import io.github.yada912.cardscanner.model.EmulationSlot
import io.github.yada912.cardscanner.model.MifareKeyEntry
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.ParsedNdefPayload
import io.github.yada912.cardscanner.model.ScanHistoryEntry
import io.github.yada912.cardscanner.model.VaultStats
import io.github.yada912.cardscanner.model.validation.EmulationAssessor
import kotlinx.coroutines.flow.Flow

object DefaultMifareKeys {
    val BUILT_IN: List<MifareKeyEntry> = listOf(
        MifareKeyEntry("FFFFFFFFFFFF", "Factory Default (FF)", isBuiltIn = true),
        MifareKeyEntry("A0A1A2A3A4A5", "MAD Key A", isBuiltIn = true),
        MifareKeyEntry("D3F7D3F7D3F7", "NFC Forum NDEF Key A", isBuiltIn = true),
        MifareKeyEntry("000000000000", "All Zeros", isBuiltIn = true),
        MifareKeyEntry("B0B1B2B3B4B5", "Common Transport Key B", isBuiltIn = true),
        MifareKeyEntry("4D3A99C351DD", "Standard Access Key 1", isBuiltIn = true),
        MifareKeyEntry("1A982C7E459A", "Standard Access Key 2", isBuiltIn = true),
        MifareKeyEntry("AABBCCDDEEFF", "Test Pattern Key", isBuiltIn = true),
        MifareKeyEntry("714C5C886E97", "Common Key 3", isBuiltIn = true),
        MifareKeyEntry("587EE5F9350F", "Common Key 4", isBuiltIn = true),
        MifareKeyEntry("A0478CC39091", "Common Key 5", isBuiltIn = true),
        MifareKeyEntry("533CB6C723F6", "Common Key 6", isBuiltIn = true),
        MifareKeyEntry("8FD0A4F256E9", "Common Key 7", isBuiltIn = true),
    )
}

internal object CardFilterMatcher {
    fun apply(
        cards: List<NfcCard>,
        filter: CardFilter,
        collectionCardIds: Set<String>?,
    ): List<NfcCard> {
        val query = filter.query?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val filtered = cards.filter { card ->
            if (!filter.includeArchived && card.archived) return@filter false
            if (filter.favoritesOnly && !card.favorite) return@filter false
            if (filter.origins.isNotEmpty() && card.origin !in filter.origins) return@filter false
            if (filter.categories.isNotEmpty() && card.category !in filter.categories) return@filter false
            if (filter.technologies.isNotEmpty() && filter.technologies.none { it in card.technologies }) {
                return@filter false
            }
            if (!filter.tag.isNullOrBlank() && card.tags.none { it.equals(filter.tag, ignoreCase = true) }) {
                return@filter false
            }
            if (collectionCardIds != null && card.id !in collectionCardIds) {
                return@filter false
            }
            if (filter.hceCapableOnly && !EmulationAssessor.assess(card).canActivateHce) {
                return@filter false
            }
            if (query != null && !matchesQuery(card, query)) {
                return@filter false
            }
            true
        }

        return when (filter.sortOrder) {
            CardSortOrder.UPDATED_DESC -> filtered.sortedByDescending { it.updatedAtEpochMs }
            CardSortOrder.CREATED_DESC -> filtered.sortedByDescending { it.createdAtEpochMs }
            CardSortOrder.NAME_ASC -> filtered.sortedBy { it.name.lowercase() }
            CardSortOrder.LAST_USED_DESC -> filtered.sortedByDescending { it.lastUsedAtEpochMs ?: 0L }
            CardSortOrder.USAGE_COUNT_DESC -> filtered.sortedByDescending { it.usageCount }
        }
    }

    private fun matchesQuery(card: NfcCard, q: String): Boolean {
        if (card.name.lowercase().contains(q)) return true
        if (card.notes.lowercase().contains(q)) return true
        if (card.uidHex?.lowercase()?.contains(q) == true) return true
        if (card.chipSummary?.chipName?.lowercase()?.contains(q) == true) return true
        if (card.tags.any { it.lowercase().contains(q) }) return true
        if (card.customFields.values.any { it.lowercase().contains(q) }) return true
        card.eMoney?.let { em ->
            if (em.issuer.displayName.lowercase().contains(q)) return true
            if (em.cardNumber?.lowercase()?.contains(q) == true) return true
        }
        for (rec in card.ndefRecords) {
            when (val p = rec.parsed) {
                is ParsedNdefPayload.Text -> if (p.text.lowercase().contains(q)) return true
                is ParsedNdefPayload.Uri -> if (p.uri.lowercase().contains(q)) return true
                is ParsedNdefPayload.WifiConfig -> if (p.ssid.lowercase().contains(q)) return true
                is ParsedNdefPayload.VCard -> if (p.rawVCard.lowercase().contains(q)) return true
                is ParsedNdefPayload.Mime -> if (p.textPreview?.lowercase()?.contains(q) == true) return true
                else -> {}
            }
        }
        return false
    }
}

interface CardStorage {
    fun observeCards(filter: CardFilter = CardFilter()): Flow<List<NfcCard>>
    fun listCards(filter: CardFilter = CardFilter()): List<NfcCard>
    fun getCard(cardId: String): NfcCard?
    fun upsertCard(card: NfcCard, revisionReason: String? = null): NfcCard
    fun deleteCard(cardId: String): Boolean
    fun listRevisions(cardId: String): List<CardRevision>
    fun getRevision(cardId: String, revisionId: String): CardRevision?

    fun observeCollections(): Flow<List<CardCollection>>
    fun listCollections(): List<CardCollection>
    fun getCollection(collectionId: String): CardCollection?
    fun upsertCollection(collection: CardCollection): CardCollection
    fun deleteCollection(collectionId: String): Boolean
    fun addCardToCollection(collectionId: String, cardId: String): CardCollection?
    fun removeCardFromCollection(collectionId: String, cardId: String): CardCollection?

    fun observeSlots(): Flow<List<EmulationSlot>>
    fun listSlots(): List<EmulationSlot>
    fun assignSlot(slotIndex: Int, cardId: String?, label: String?, updatedAtEpochMs: Long): EmulationSlot
    fun getActiveEmulationCardId(): String?
    fun setActiveEmulationCardId(cardId: String?)

    fun listMifareKeys(): List<MifareKeyEntry>
    fun addMifareKey(entry: MifareKeyEntry): MifareKeyEntry
    fun removeMifareKey(keyHex: String): Boolean

    fun observeApduLogs(limit: Int = 200): Flow<List<ApduLogEntry>>
    fun appendApduLog(entry: ApduLogEntry): ApduLogEntry
    fun clearApduLogs(cardId: String? = null)

    fun observeScanHistory(limit: Int = 100): Flow<List<ScanHistoryEntry>>
    fun appendScanHistory(entry: ScanHistoryEntry): ScanHistoryEntry
    fun clearScanHistory()

    fun observeDiagnosticEvents(limit: Int = 200): Flow<List<DiagnosticEvent>>
    fun appendDiagnosticEvent(event: DiagnosticEvent): DiagnosticEvent
    fun clearDiagnosticEvents()

    fun appendEMoneySnapshot(snapshot: EMoneySnapshot): EMoneySnapshot
    fun observeEMoneySnapshots(signatureKey: String? = null, limit: Int = 50): Flow<List<EMoneySnapshot>>
    fun getLatestEMoneySnapshot(signatureKey: String): EMoneySnapshot?
    fun updateEMoneySnapshotMeta(snapshotId: Long, note: String?, category: String?): Boolean
    fun clearEMoneySnapshots(signatureKey: String? = null)

    fun getLastExportEpochMs(): Long?
    fun setLastExportEpochMs(epochMs: Long)

    fun getVaultStats(): VaultStats
}
