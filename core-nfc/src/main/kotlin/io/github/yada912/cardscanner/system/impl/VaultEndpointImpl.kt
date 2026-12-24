package io.github.yada912.cardscanner.system.impl

import io.github.yada912.cardscanner.model.CardCategory
import io.github.yada912.cardscanner.model.CardCollection
import io.github.yada912.cardscanner.model.CardDiff
import io.github.yada912.cardscanner.model.CardFilter
import io.github.yada912.cardscanner.model.CardMetadataPatch
import io.github.yada912.cardscanner.model.CardOrigin
import io.github.yada912.cardscanner.model.CardRevision
import io.github.yada912.cardscanner.model.ErrorCode
import io.github.yada912.cardscanner.model.MifareKeyEntry
import io.github.yada912.cardscanner.model.NdefRecordModel
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.VaultStats
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.codec.NdefCodec
import io.github.yada912.cardscanner.model.validation.CardDiffEngine
import io.github.yada912.cardscanner.model.validation.CardValidator
import io.github.yada912.cardscanner.system.endpoints.VaultEndpoint
import io.github.yada912.cardscanner.system.storage.CardStorage
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class VaultEndpointImpl(
    private val storage: CardStorage,
    private val onCardUpdated: ((NfcCard) -> Unit)? = null,
) : VaultEndpoint {

    override fun observeCards(filter: CardFilter): Flow<List<NfcCard>> =
        storage.observeCards(filter)

    override suspend fun listCards(filter: CardFilter): SystemResult<List<NfcCard>> =
        SystemResult.success(storage.listCards(filter))

    override suspend fun getCard(cardId: String): SystemResult<NfcCard> {
        val card = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        return SystemResult.success(card)
    }

    override suspend fun createDraftCard(
        name: String,
        category: CardCategory,
        ndefRecords: List<NdefRecordModel>,
        notes: String,
        tags: List<String>,
    ): SystemResult<NfcCard> {
        if (name.isBlank()) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Card name must not be blank")
        }
        val now = System.currentTimeMillis()
        val rawHex = if (ndefRecords.isNotEmpty()) {
            runCatching { HexCodec.encode(NdefCodec.encode(ndefRecords)) }.getOrNull()
        } else {
            null
        }
        val techs = if (ndefRecords.isNotEmpty()) listOf(NfcTechnology.NDEF) else emptyList()
        val draft = NfcCard(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            origin = CardOrigin.DRAFT_TO_WRITE,
            category = category,
            notes = notes,
            tags = tags.distinct(),
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            technologies = techs,
            ndefRecords = ndefRecords,
            rawNdefHex = rawHex,
        )
        val validation = CardValidator.validateCard(draft)
        if (!validation.isValid) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, validation.issues.first().message)
        }
        val saved = storage.upsertCard(draft, revisionReason = null)
        return SystemResult.success(saved)
    }

    override suspend fun saveCard(card: NfcCard, revisionReason: String): SystemResult<NfcCard> {
        val validation = CardValidator.validateCard(card)
        if (!validation.isValid) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, validation.issues.first().message)
        }
        val updated = card.copy(updatedAtEpochMs = System.currentTimeMillis())
        val saved = storage.upsertCard(updated, revisionReason = revisionReason)
        onCardUpdated?.invoke(saved)
        return SystemResult.success(saved)
    }

    override suspend fun updateMetadata(cardId: String, patch: CardMetadataPatch): SystemResult<NfcCard> {
        val existing = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        val patchedName = patch.name
        if (patchedName != null && patchedName.isBlank()) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Card name must not be blank")
        }
        val updated = existing.copy(
            name = patchedName?.trim() ?: existing.name,
            category = patch.category ?: existing.category,
            notes = patch.notes ?: existing.notes,
            tags = patch.tags?.distinct() ?: existing.tags,
            favorite = patch.favorite ?: existing.favorite,
            archived = patch.archived ?: existing.archived,
            colorHex = patch.colorHex ?: existing.colorHex,
            iconKey = patch.iconKey ?: existing.iconKey,
            customFields = patch.customFields ?: existing.customFields,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        val saved = storage.upsertCard(updated, revisionReason = "update_metadata")
        onCardUpdated?.invoke(saved)
        return SystemResult.success(saved)
    }

    override suspend fun setCardNdefRecords(cardId: String, records: List<NdefRecordModel>): SystemResult<NfcCard> {
        val existing = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        val rawHex = if (records.isNotEmpty()) {
            val encoded = runCatching { NdefCodec.encode(records) }.getOrElse {
                return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Invalid NDEF records: ${it.message}")
            }
            HexCodec.encode(encoded)
        } else {
            ""
        }
        val techs = if (records.isNotEmpty() && NfcTechnology.NDEF !in existing.technologies) {
            existing.technologies + NfcTechnology.NDEF
        } else {
            existing.technologies
        }
        val updated = existing.copy(
            technologies = techs,
            ndefRecords = records,
            rawNdefHex = rawHex,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        val saved = storage.upsertCard(updated, revisionReason = "edit_ndef_records")
        onCardUpdated?.invoke(saved)
        return SystemResult.success(saved)
    }

    override suspend fun appendNdefRecord(cardId: String, record: NdefRecordModel): SystemResult<NfcCard> {
        val existing = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        return setCardNdefRecords(cardId, existing.ndefRecords + record)
    }

    override suspend fun updateNdefRecord(cardId: String, index: Int, record: NdefRecordModel): SystemResult<NfcCard> {
        val existing = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        if (index !in existing.ndefRecords.indices) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "NDEF record index $index out of bounds")
        }
        val mutable = existing.ndefRecords.toMutableList()
        mutable[index] = record
        return setCardNdefRecords(cardId, mutable)
    }

    override suspend fun removeNdefRecord(cardId: String, index: Int): SystemResult<NfcCard> {
        val existing = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        if (index !in existing.ndefRecords.indices) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "NDEF record index $index out of bounds")
        }
        val mutable = existing.ndefRecords.toMutableList()
        mutable.removeAt(index)
        return setCardNdefRecords(cardId, mutable)
    }

    override suspend fun reorderNdefRecords(cardId: String, newOrderIndices: List<Int>): SystemResult<NfcCard> {
        val existing = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        val size = existing.ndefRecords.size
        if (newOrderIndices.size != size || newOrderIndices.sorted() != (0 until size).toList()) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "newOrderIndices must be a permutation of 0 until $size")
        }
        val reordered = newOrderIndices.map { existing.ndefRecords[it] }
        return setCardNdefRecords(cardId, reordered)
    }

    override suspend fun updateMifareClassicBlock(
        cardId: String,
        blockIndex: Int,
        newDataHex: String,
        allowTrailer: Boolean,
        allowBlock0: Boolean,
    ): SystemResult<NfcCard> {
        val existing = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        val mc = existing.mifareClassic
            ?: return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Card does not contain MIFARE Classic data")

        CardValidator.validateMifareBlockWrite(blockIndex, newDataHex, allowTrailer, allowBlock0)?.let { msg ->
            val code = if (msg.contains("override") || msg.contains("trailer")) {
                ErrorCode.UNSAFE_OPERATION_BLOCKED
            } else {
                ErrorCode.VALIDATION_FAILED
            }
            return SystemResult.failure(code, msg)
        }

        val normalizedHex = HexCodec.normalize(newDataHex)
        var found = false
        val newSectors = mc.sectors.map { sector ->
            val newBlocks = sector.blocks.map { block ->
                if (block.absoluteIndex == blockIndex) {
                    found = true
                    block.copy(dataHex = normalizedHex)
                } else {
                    block
                }
            }
            sector.copy(blocks = newBlocks)
        }
        if (!found) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Block index $blockIndex not found in stored dump")
        }
        val updated = existing.copy(
            mifareClassic = mc.copy(sectors = newSectors),
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        val saved = storage.upsertCard(updated, revisionReason = "edit_mifare_block_$blockIndex")
        onCardUpdated?.invoke(saved)
        return SystemResult.success(saved)
    }

    override suspend fun updateUltralightPage(
        cardId: String,
        pageIndex: Int,
        newDataHex: String,
        allowSystemPageWrite: Boolean,
    ): SystemResult<NfcCard> {
        val existing = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        val ul = existing.mifareUltralight
            ?: return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Card does not contain MIFARE Ultralight data")

        CardValidator.validateUltralightPageWrite(pageIndex, newDataHex, allowSystemPageWrite)?.let { msg ->
            val code = if (msg.contains("override")) ErrorCode.UNSAFE_OPERATION_BLOCKED else ErrorCode.VALIDATION_FAILED
            return SystemResult.failure(code, msg)
        }

        val normalizedHex = HexCodec.normalize(newDataHex)
        var found = false
        val newPages = ul.pages.map { page ->
            if (page.index == pageIndex) {
                found = true
                page.copy(dataHex = normalizedHex)
            } else {
                page
            }
        }
        if (!found) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Page index $pageIndex not found in stored dump")
        }
        val updated = existing.copy(
            mifareUltralight = ul.copy(pages = newPages),
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        val saved = storage.upsertCard(updated, revisionReason = "edit_ultralight_page_$pageIndex")
        onCardUpdated?.invoke(saved)
        return SystemResult.success(saved)
    }

    override suspend fun updateNfcVBlock(cardId: String, blockIndex: Int, newDataHex: String): SystemResult<NfcCard> {
        val existing = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        val nfcV = existing.nfcV
            ?: return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Card does not contain NFC-V data")
        if (!HexCodec.isValidHex(newDataHex) || HexCodec.normalize(newDataHex).isEmpty()) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Invalid hex data for NFC-V block")
        }
        val normalizedHex = HexCodec.normalize(newDataHex)
        var found = false
        val newBlocks = nfcV.blocks.map { blk ->
            if (blk.index == blockIndex) {
                found = true
                blk.copy(dataHex = normalizedHex)
            } else {
                blk
            }
        }
        if (!found) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "NFC-V block $blockIndex not found")
        }
        val updated = existing.copy(
            nfcV = nfcV.copy(blocks = newBlocks),
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        val saved = storage.upsertCard(updated, revisionReason = "edit_nfcv_block_$blockIndex")
        onCardUpdated?.invoke(saved)
        return SystemResult.success(saved)
    }

    override suspend fun duplicateCard(
        cardId: String,
        newName: String?,
        targetOrigin: CardOrigin?,
    ): SystemResult<NfcCard> {
        val existing = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        val now = System.currentTimeMillis()
        val dup = existing.copy(
            id = UUID.randomUUID().toString(),
            name = newName?.takeIf { it.isNotBlank() } ?: "${existing.name} (Copy)",
            origin = targetOrigin ?: existing.origin,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            lastUsedAtEpochMs = null,
            usageCount = 0,
            sourceCardId = existing.id,
        )
        return SystemResult.success(storage.upsertCard(dup, revisionReason = null))
    }

    override suspend fun setArchived(cardId: String, archived: Boolean): SystemResult<NfcCard> =
        updateMetadata(cardId, CardMetadataPatch(archived = archived))

    override suspend fun deleteCard(cardId: String): SystemResult<Unit> {
        val deleted = storage.deleteCard(cardId)
        return if (deleted) {
            SystemResult.success(Unit)
        } else {
            SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        }
    }

    override suspend fun listRevisions(cardId: String): SystemResult<List<CardRevision>> {
        storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        return SystemResult.success(storage.listRevisions(cardId))
    }

    override suspend fun restoreRevision(cardId: String, revisionId: String): SystemResult<NfcCard> {
        storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        val rev = storage.getRevision(cardId, revisionId)
            ?: return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Revision '$revisionId' not found")
        val restored = rev.snapshot.copy(updatedAtEpochMs = System.currentTimeMillis())
        val saved = storage.upsertCard(restored, revisionReason = "restore_revision_$revisionId")
        onCardUpdated?.invoke(saved)
        return SystemResult.success(saved)
    }

    override suspend fun diffCards(cardAId: String, cardBId: String): SystemResult<CardDiff> {
        val a = storage.getCard(cardAId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardAId' not found")
        val b = storage.getCard(cardBId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardBId' not found")
        return SystemResult.success(CardDiffEngine.diff(a, b))
    }

    override fun observeCollections(): Flow<List<CardCollection>> = storage.observeCollections()

    override suspend fun createCollection(
        name: String,
        description: String,
        colorHex: String?,
        iconKey: String?,
    ): SystemResult<CardCollection> {
        if (name.isBlank()) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Collection name must not be blank")
        }
        val now = System.currentTimeMillis()
        val col = CardCollection(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            description = description,
            colorHex = colorHex,
            iconKey = iconKey,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        return SystemResult.success(storage.upsertCollection(col))
    }

    override suspend fun updateCollection(
        collectionId: String,
        name: String?,
        description: String?,
        colorHex: String?,
        iconKey: String?,
    ): SystemResult<CardCollection> {
        val existing = storage.getCollection(collectionId)
            ?: return SystemResult.failure(ErrorCode.COLLECTION_NOT_FOUND, "Collection '$collectionId' not found")
        if (name != null && name.isBlank()) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Collection name must not be blank")
        }
        val updated = existing.copy(
            name = name?.trim() ?: existing.name,
            description = description ?: existing.description,
            colorHex = colorHex ?: existing.colorHex,
            iconKey = iconKey ?: existing.iconKey,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        return SystemResult.success(storage.upsertCollection(updated))
    }

    override suspend fun deleteCollection(collectionId: String): SystemResult<Unit> {
        return if (storage.deleteCollection(collectionId)) {
            SystemResult.success(Unit)
        } else {
            SystemResult.failure(ErrorCode.COLLECTION_NOT_FOUND, "Collection '$collectionId' not found")
        }
    }

    override suspend fun addCardToCollection(collectionId: String, cardId: String): SystemResult<CardCollection> {
        storage.getCollection(collectionId)
            ?: return SystemResult.failure(ErrorCode.COLLECTION_NOT_FOUND, "Collection '$collectionId' not found")
        storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        val updated = storage.addCardToCollection(collectionId, cardId)
            ?: return SystemResult.failure(ErrorCode.INTERNAL_ERROR, "Failed to link card to collection")
        return SystemResult.success(updated)
    }

    override suspend fun removeCardFromCollection(collectionId: String, cardId: String): SystemResult<CardCollection> {
        storage.getCollection(collectionId)
            ?: return SystemResult.failure(ErrorCode.COLLECTION_NOT_FOUND, "Collection '$collectionId' not found")
        val updated = storage.removeCardFromCollection(collectionId, cardId)
            ?: return SystemResult.failure(ErrorCode.INTERNAL_ERROR, "Failed to remove card from collection")
        return SystemResult.success(updated)
    }

    override suspend fun listMifareKeys(): SystemResult<List<MifareKeyEntry>> =
        SystemResult.success(storage.listMifareKeys())

    override suspend fun addMifareKey(keyHex: String, label: String): SystemResult<MifareKeyEntry> {
        val norm = HexCodec.normalize(keyHex)
        if (!HexCodec.isValidHex(norm) || norm.length != 12) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "MIFARE key must be 6 bytes (12 hex chars)")
        }
        val entry = storage.addMifareKey(
            MifareKeyEntry(
                keyHex = norm,
                label = label.ifBlank { "Custom Key" },
                isBuiltIn = false,
                addedAtEpochMs = System.currentTimeMillis(),
            ),
        )
        return SystemResult.success(entry)
    }

    override suspend fun removeMifareKey(keyHex: String): SystemResult<Unit> {
        val removed = storage.removeMifareKey(keyHex)
        return if (removed) {
            SystemResult.success(Unit)
        } else {
            SystemResult.failure(ErrorCode.UNSAFE_OPERATION_BLOCKED, "Cannot delete built-in or non-existent key")
        }
    }

    override suspend fun getVaultStats(): SystemResult<VaultStats> =
        SystemResult.success(storage.getVaultStats())

    override suspend fun getLastExportEpochMs(): Long? = storage.getLastExportEpochMs()
}
