package io.github.yada912.cardscanner.model

import kotlinx.serialization.Serializable

@Serializable
data class CardMetadataPatch(
    val name: String? = null,
    val category: CardCategory? = null,
    val notes: String? = null,
    val tags: List<String>? = null,
    val favorite: Boolean? = null,
    val archived: Boolean? = null,
    val colorHex: String? = null,
    val iconKey: String? = null,
    val customFields: Map<String, String>? = null,
)

@Serializable
data class CardRevision(
    val revisionId: String,
    val cardId: String,
    val createdAtEpochMs: Long,
    val reason: String,
    val snapshot: NfcCard,
)

@Serializable
data class CardCollection(
    val id: String,
    val name: String,
    val description: String = "",
    val colorHex: String? = null,
    val iconKey: String? = null,
    val cardIds: List<String> = emptyList(),
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

@Serializable
enum class CardSortOrder {
    UPDATED_DESC,
    CREATED_DESC,
    NAME_ASC,
    LAST_USED_DESC,
    USAGE_COUNT_DESC,
}

@Serializable
data class CardFilter(
    val query: String? = null,
    val origins: Set<CardOrigin> = emptySet(),
    val categories: Set<CardCategory> = emptySet(),
    val technologies: Set<NfcTechnology> = emptySet(),
    val tag: String? = null,
    val collectionId: String? = null,
    val favoritesOnly: Boolean = false,
    val includeArchived: Boolean = false,
    val hceCapableOnly: Boolean = false,
    val sortOrder: CardSortOrder = CardSortOrder.UPDATED_DESC,
)

@Serializable
data class CardDiff(
    val cardAId: String,
    val cardBId: String,
    val isIdentical: Boolean,
    val changes: List<CardFieldChange>,
)

@Serializable
data class CardFieldChange(
    val path: String,
    val before: String?,
    val after: String?,
)

@Serializable
data class VaultStats(
    val totalCards: Int,
    val activeCards: Int,
    val archivedCards: Int,
    val favoriteCards: Int,
    val hceEmulatableCards: Int,
    val collectionsCount: Int,
    val quickSlotsAssigned: Int,
    val totalRevisions: Int,
    val countsByOrigin: Map<CardOrigin, Int>,
    val countsByCategory: Map<CardCategory, Int>,
)

@Serializable
data class MifareKeyEntry(
    val keyHex: String,
    val label: String,
    val isBuiltIn: Boolean = false,
    val addedAtEpochMs: Long = 0L,
)

@Serializable
data class EmulationSlot(
    val slotIndex: Int,
    val cardId: String?,
    val label: String = "",
    val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class ApduLogEntry(
    val id: Long = 0L,
    val timestampEpochMs: Long,
    val cardId: String?,
    val cardName: String?,
    val commandHex: String,
    val responseHex: String,
    val statusWord: String,
    val matchedRuleName: String? = null,
    val processingTimeMicros: Long = 0L,
)

@Serializable
data class ScanHistoryEntry(
    val id: Long = 0L,
    val timestampEpochMs: Long,
    val uidHex: String?,
    val chipName: String?,
    val technologies: List<NfcTechnology>,
    val savedCardId: String?,
    val summary: String,
)
