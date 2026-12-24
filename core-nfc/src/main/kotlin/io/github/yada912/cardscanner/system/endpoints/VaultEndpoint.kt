package io.github.yada912.cardscanner.system.endpoints

import io.github.yada912.cardscanner.model.CardCategory
import io.github.yada912.cardscanner.model.CardCollection
import io.github.yada912.cardscanner.model.CardDiff
import io.github.yada912.cardscanner.model.CardFilter
import io.github.yada912.cardscanner.model.CardMetadataPatch
import io.github.yada912.cardscanner.model.CardOrigin
import io.github.yada912.cardscanner.model.CardRevision
import io.github.yada912.cardscanner.model.MifareKeyEntry
import io.github.yada912.cardscanner.model.NdefRecordModel
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.VaultStats
import kotlinx.coroutines.flow.Flow

/**
 * Provides full CRUD, organization (collections, tags, favorites, archive),
 * fine-grained payload modification (NDEF records, MIFARE blocks, Ultralight pages,
 * NFC-V blocks), revision history, diffing, and custom MIFARE key management.
 */
interface VaultEndpoint {
    fun observeCards(filter: CardFilter = CardFilter()): Flow<List<NfcCard>>
    suspend fun listCards(filter: CardFilter = CardFilter()): SystemResult<List<NfcCard>>
    suspend fun getCard(cardId: String): SystemResult<NfcCard>

    suspend fun createDraftCard(
        name: String,
        category: CardCategory = CardCategory.CUSTOM,
        ndefRecords: List<NdefRecordModel> = emptyList(),
        notes: String = "",
        tags: List<String> = emptyList(),
    ): SystemResult<NfcCard>

    suspend fun saveCard(card: NfcCard, revisionReason: String = "manual_save"): SystemResult<NfcCard>
    suspend fun updateMetadata(cardId: String, patch: CardMetadataPatch): SystemResult<NfcCard>

    // NDEF editing
    suspend fun setCardNdefRecords(cardId: String, records: List<NdefRecordModel>): SystemResult<NfcCard>
    suspend fun appendNdefRecord(cardId: String, record: NdefRecordModel): SystemResult<NfcCard>
    suspend fun updateNdefRecord(cardId: String, index: Int, record: NdefRecordModel): SystemResult<NfcCard>
    suspend fun removeNdefRecord(cardId: String, index: Int): SystemResult<NfcCard>
    suspend fun reorderNdefRecords(cardId: String, newOrderIndices: List<Int>): SystemResult<NfcCard>

    // Low-level dump editing with safety validation
    suspend fun updateMifareClassicBlock(
        cardId: String,
        blockIndex: Int,
        newDataHex: String,
        allowTrailer: Boolean = false,
        allowBlock0: Boolean = false,
    ): SystemResult<NfcCard>

    suspend fun updateUltralightPage(
        cardId: String,
        pageIndex: Int,
        newDataHex: String,
        allowSystemPageWrite: Boolean = false,
    ): SystemResult<NfcCard>

    suspend fun updateNfcVBlock(
        cardId: String,
        blockIndex: Int,
        newDataHex: String,
    ): SystemResult<NfcCard>

    suspend fun duplicateCard(
        cardId: String,
        newName: String? = null,
        targetOrigin: CardOrigin? = null,
    ): SystemResult<NfcCard>

    suspend fun setArchived(cardId: String, archived: Boolean): SystemResult<NfcCard>
    suspend fun deleteCard(cardId: String): SystemResult<Unit>

    // Revisions & comparison
    suspend fun listRevisions(cardId: String): SystemResult<List<CardRevision>>
    suspend fun restoreRevision(cardId: String, revisionId: String): SystemResult<NfcCard>
    suspend fun diffCards(cardAId: String, cardBId: String): SystemResult<CardDiff>

    // Collections / folders
    fun observeCollections(): Flow<List<CardCollection>>
    suspend fun createCollection(
        name: String,
        description: String = "",
        colorHex: String? = null,
        iconKey: String? = null,
    ): SystemResult<CardCollection>

    suspend fun updateCollection(
        collectionId: String,
        name: String? = null,
        description: String? = null,
        colorHex: String? = null,
        iconKey: String? = null,
    ): SystemResult<CardCollection>

    suspend fun deleteCollection(collectionId: String): SystemResult<Unit>
    suspend fun addCardToCollection(collectionId: String, cardId: String): SystemResult<CardCollection>
    suspend fun removeCardFromCollection(collectionId: String, cardId: String): SystemResult<CardCollection>

    // Custom MIFARE key dictionary
    suspend fun listMifareKeys(): SystemResult<List<MifareKeyEntry>>
    suspend fun addMifareKey(keyHex: String, label: String): SystemResult<MifareKeyEntry>
    suspend fun removeMifareKey(keyHex: String): SystemResult<Unit>

    // Summary stats
    suspend fun getVaultStats(): SystemResult<VaultStats>
    suspend fun getLastExportEpochMs(): Long?
}
