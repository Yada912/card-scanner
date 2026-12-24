package io.github.yada912.cardscanner.system.storage

import io.github.yada912.cardscanner.model.ApduLogEntry
import io.github.yada912.cardscanner.model.CardCollection
import io.github.yada912.cardscanner.model.CardFilter
import io.github.yada912.cardscanner.model.CardRevision
import io.github.yada912.cardscanner.model.DiagnosticEvent
import io.github.yada912.cardscanner.model.EMoneySnapshot
import io.github.yada912.cardscanner.model.EmulationSlot
import io.github.yada912.cardscanner.model.MifareKeyEntry
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.ScanHistoryEntry
import io.github.yada912.cardscanner.model.VaultStats
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.validation.EmulationAssessor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

class InMemoryCardStorage : CardStorage {
    private val lock = ReentrantReadWriteLock()
    private val cards = linkedMapOf<String, NfcCard>()
    private val revisions = mutableMapOf<String, MutableList<CardRevision>>()
    private val collections = linkedMapOf<String, CardCollection>()
    private val slots = mutableMapOf<Int, EmulationSlot>()
    private val keys = linkedMapOf<String, MifareKeyEntry>()
    private val apduLogs = mutableListOf<ApduLogEntry>()
    private val scanHistory = mutableListOf<ScanHistoryEntry>()
    private val diagnosticEvents = mutableListOf<DiagnosticEvent>()
    private val emoneySnapshots = mutableListOf<EMoneySnapshot>()
    private var activeCardId: String? = null
    private var lastExportEpochMs: Long? = null

    private val seq = AtomicLong(1L)
    private val changeTick = MutableStateFlow(0L)

    init {
        DefaultMifareKeys.BUILT_IN.forEach { keys[it.keyHex] = it }
    }

    private fun notifyChanged() {
        changeTick.value = changeTick.value + 1L
    }

    override fun observeCards(filter: CardFilter): Flow<List<NfcCard>> =
        changeTick.map { listCards(filter) }

    override fun listCards(filter: CardFilter): List<NfcCard> = lock.read {
        val colCardIds = filter.collectionId?.let { collections[it]?.cardIds?.toSet() ?: emptySet() }
        CardFilterMatcher.apply(cards.values.toList(), filter, colCardIds)
    }

    override fun getCard(cardId: String): NfcCard? = lock.read { cards[cardId] }

    override fun upsertCard(card: NfcCard, revisionReason: String?): NfcCard {
        lock.write {
            val previous = cards[card.id]
            if (previous != null && revisionReason != null) {
                val list = revisions.getOrPut(card.id) { mutableListOf() }
                list.add(
                    0,
                    CardRevision(
                        revisionId = UUID.randomUUID().toString(),
                        cardId = card.id,
                        createdAtEpochMs = card.updatedAtEpochMs,
                        reason = revisionReason,
                        snapshot = previous,
                    ),
                )
            }
            cards[card.id] = card
            notifyChanged()
        }
        return card
    }

    override fun deleteCard(cardId: String): Boolean = lock.write {
        val removed = cards.remove(cardId) != null
        if (removed) {
            revisions.remove(cardId)
            collections.replaceAll { _, col -> col.copy(cardIds = col.cardIds.filterNot { it == cardId }) }
            slots.replaceAll { _, slot -> if (slot.cardId == cardId) slot.copy(cardId = null) else slot }
            if (activeCardId == cardId) activeCardId = null
            notifyChanged()
        }
        removed
    }

    override fun listRevisions(cardId: String): List<CardRevision> = lock.read {
        revisions[cardId]?.toList().orEmpty()
    }

    override fun getRevision(cardId: String, revisionId: String): CardRevision? = lock.read {
        revisions[cardId]?.firstOrNull { it.revisionId == revisionId }
    }

    override fun observeCollections(): Flow<List<CardCollection>> =
        changeTick.map { listCollections() }

    override fun listCollections(): List<CardCollection> = lock.read {
        collections.values.sortedBy { it.name.lowercase() }
    }

    override fun getCollection(collectionId: String): CardCollection? = lock.read { collections[collectionId] }

    override fun upsertCollection(collection: CardCollection): CardCollection {
        lock.write {
            collections[collection.id] = collection
            notifyChanged()
        }
        return collection
    }

    override fun deleteCollection(collectionId: String): Boolean = lock.write {
        val removed = collections.remove(collectionId) != null
        if (removed) notifyChanged()
        removed
    }

    override fun addCardToCollection(collectionId: String, cardId: String): CardCollection? = lock.write {
        val col = collections[collectionId] ?: return@write null
        if (!cards.containsKey(cardId)) return@write null
        val updatedIds = if (cardId in col.cardIds) col.cardIds else col.cardIds + cardId
        val updated = col.copy(cardIds = updatedIds, updatedAtEpochMs = System.currentTimeMillis())
        collections[collectionId] = updated
        notifyChanged()
        updated
    }

    override fun removeCardFromCollection(collectionId: String, cardId: String): CardCollection? = lock.write {
        val col = collections[collectionId] ?: return@write null
        val updated = col.copy(
            cardIds = col.cardIds.filterNot { it == cardId },
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        collections[collectionId] = updated
        notifyChanged()
        updated
    }

    override fun observeSlots(): Flow<List<EmulationSlot>> =
        changeTick.map { listSlots() }

    override fun listSlots(): List<EmulationSlot> = lock.read {
        (0..9).map { idx -> slots[idx] ?: EmulationSlot(slotIndex = idx, cardId = null) }
    }

    override fun assignSlot(
        slotIndex: Int,
        cardId: String?,
        label: String?,
        updatedAtEpochMs: Long,
    ): EmulationSlot = lock.write {
        val slot = EmulationSlot(
            slotIndex = slotIndex,
            cardId = cardId,
            label = label ?: "",
            updatedAtEpochMs = updatedAtEpochMs,
        )
        slots[slotIndex] = slot
        notifyChanged()
        slot
    }

    override fun getActiveEmulationCardId(): String? = lock.read { activeCardId }

    override fun setActiveEmulationCardId(cardId: String?) {
        lock.write {
            activeCardId = cardId
            notifyChanged()
        }
    }

    override fun listMifareKeys(): List<MifareKeyEntry> = lock.read { keys.values.toList() }

    override fun addMifareKey(entry: MifareKeyEntry): MifareKeyEntry = lock.write {
        val normalized = entry.copy(keyHex = HexCodec.normalize(entry.keyHex))
        keys[normalized.keyHex] = normalized
        notifyChanged()
        normalized
    }

    override fun removeMifareKey(keyHex: String): Boolean = lock.write {
        val norm = HexCodec.normalize(keyHex)
        val existing = keys[norm] ?: return@write false
        if (existing.isBuiltIn) return@write false
        keys.remove(norm)
        notifyChanged()
        true
    }

    override fun observeApduLogs(limit: Int): Flow<List<ApduLogEntry>> =
        changeTick.map {
            lock.read { apduLogs.take(limit) }
        }

    override fun appendApduLog(entry: ApduLogEntry): ApduLogEntry = lock.write {
        val persisted = entry.copy(id = seq.getAndIncrement())
        apduLogs.add(0, persisted)
        if (apduLogs.size > 1000) apduLogs.removeAt(apduLogs.lastIndex)
        notifyChanged()
        persisted
    }

    override fun clearApduLogs(cardId: String?) {
        lock.write {
            if (cardId == null) apduLogs.clear() else apduLogs.removeAll { it.cardId == cardId }
            notifyChanged()
        }
    }

    override fun observeScanHistory(limit: Int): Flow<List<ScanHistoryEntry>> =
        changeTick.map {
            lock.read { scanHistory.take(limit) }
        }

    override fun appendScanHistory(entry: ScanHistoryEntry): ScanHistoryEntry = lock.write {
        val persisted = entry.copy(id = seq.getAndIncrement())
        scanHistory.add(0, persisted)
        if (scanHistory.size > 500) scanHistory.removeAt(scanHistory.lastIndex)
        notifyChanged()
        persisted
    }

    override fun clearScanHistory() {
        lock.write {
            scanHistory.clear()
            notifyChanged()
        }
    }

    override fun observeDiagnosticEvents(limit: Int): Flow<List<DiagnosticEvent>> =
        changeTick.map {
            lock.read { diagnosticEvents.take(limit) }
        }

    override fun appendDiagnosticEvent(event: DiagnosticEvent): DiagnosticEvent = lock.write {
        val persisted = event.copy(id = seq.getAndIncrement())
        diagnosticEvents.add(0, persisted)
        if (diagnosticEvents.size > 500) diagnosticEvents.removeAt(diagnosticEvents.lastIndex)
        notifyChanged()
        persisted
    }

    override fun clearDiagnosticEvents() {
        lock.write {
            diagnosticEvents.clear()
            notifyChanged()
        }
    }

    override fun appendEMoneySnapshot(snapshot: EMoneySnapshot): EMoneySnapshot = lock.write {
        val persisted = snapshot.copy(id = seq.getAndIncrement())
        emoneySnapshots.add(0, persisted)
        if (emoneySnapshots.size > 1000) emoneySnapshots.removeAt(emoneySnapshots.lastIndex)
        notifyChanged()
        persisted
    }

    override fun observeEMoneySnapshots(signatureKey: String?, limit: Int): Flow<List<EMoneySnapshot>> =
        changeTick.map {
            lock.read {
                val filtered = if (signatureKey == null) emoneySnapshots else emoneySnapshots.filter { it.signatureKey == signatureKey }
                filtered.take(limit)
            }
        }

    override fun getLatestEMoneySnapshot(signatureKey: String): EMoneySnapshot? = lock.read {
        emoneySnapshots.firstOrNull { it.signatureKey == signatureKey }
    }

    override fun updateEMoneySnapshotMeta(snapshotId: Long, note: String?, category: String?): Boolean = lock.write {
        val idx = emoneySnapshots.indexOfFirst { it.id == snapshotId }
        if (idx == -1) return@write false
        val current = emoneySnapshots[idx]
        emoneySnapshots[idx] = current.copy(
            note = note?.trim()?.takeIf { it.isNotEmpty() },
            category = category?.trim()?.takeIf { it.isNotEmpty() },
        )
        notifyChanged()
        true
    }

    override fun clearEMoneySnapshots(signatureKey: String?) {
        lock.write {
            if (signatureKey == null) emoneySnapshots.clear() else emoneySnapshots.removeAll { it.signatureKey == signatureKey }
            notifyChanged()
        }
    }

    override fun getLastExportEpochMs(): Long? = lock.read { lastExportEpochMs }

    override fun setLastExportEpochMs(epochMs: Long) {
        lock.write {
            lastExportEpochMs = epochMs
            notifyChanged()
        }
    }

    override fun getVaultStats(): VaultStats = lock.read {
        val all = cards.values.toList()
        VaultStats(
            totalCards = all.size,
            activeCards = all.count { !it.archived },
            archivedCards = all.count { it.archived },
            favoriteCards = all.count { it.favorite },
            hceEmulatableCards = all.count { EmulationAssessor.assess(it).canActivateHce },
            collectionsCount = collections.size,
            quickSlotsAssigned = slots.values.count { it.cardId != null },
            totalRevisions = revisions.values.sumOf { it.size },
            countsByOrigin = all.groupingBy { it.origin }.eachCount(),
            countsByCategory = all.groupingBy { it.category }.eachCount(),
        )
    }
}
