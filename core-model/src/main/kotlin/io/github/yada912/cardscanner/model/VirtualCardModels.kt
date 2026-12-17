package io.github.yada912.cardscanner.model

import kotlinx.serialization.Serializable

@Serializable
enum class VirtualCardMode {
    TYPE4_NDEF_TAG,
    ISO_DEP_REPLAY,
    HYBRID_NDEF_AND_APDU,
    PEER_TRANSFER,
}

@Serializable
data class VirtualCardProfile(
    val mode: VirtualCardMode = VirtualCardMode.TYPE4_NDEF_TAG,
    val aids: List<String> = emptyList(),
    val emulateType4Ndef: Boolean = true,
    val allowRemoteNdefWrite: Boolean = false,
    val defaultSelectResponseHex: String = "9000",
    val files: List<HceFile> = emptyList(),
    val apduRules: List<ApduRule> = emptyList(),
    val requireDeviceUnlock: Boolean = false,
)

@Serializable
data class HceFile(
    val fileIdHex: String,
    val contentHex: String,
    val writable: Boolean = false,
)

@Serializable
enum class ApduMatchMode {
    EXACT,
    PREFIX,
    MASK_HEX,
}

@Serializable
data class ApduRule(
    val id: String,
    val name: String = "",
    val matchMode: ApduMatchMode = ApduMatchMode.EXACT,
    val matchHex: String,
    val responseHex: String = "",
    val statusWordHex: String = "9000",
    val priority: Int = 0,
)

@Serializable
data class VirtualCardSpec(
    val name: String,
    val category: CardCategory = CardCategory.CUSTOM,
    val notes: String = "",
    val tags: List<String> = emptyList(),
    val mode: VirtualCardMode = VirtualCardMode.TYPE4_NDEF_TAG,
    val aids: List<String> = listOf("D2760000850101"),
    val ndefRecords: List<NdefRecordModel> = emptyList(),
    val allowRemoteNdefWrite: Boolean = false,
    val defaultSelectResponseHex: String = "9000",
    val files: List<HceFile> = emptyList(),
    val apduRules: List<ApduRule> = emptyList(),
    val customFields: Map<String, String> = emptyMap(),
)

@Serializable
enum class VirtualCloneMode {
    AUTO,
    TYPE4_NDEF_FROM_CARD,
    ISO_DEP_REPLAY_FROM_CARD,
    HYBRID,
}

@Serializable
enum class EmulationSupportLevel {
    FULL_HCE_SUPPORTED,
    PARTIAL_HCE_AID_ONLY,
    CONVERTIBLE_TO_NDEF_VIRTUAL,
    HARDWARE_UID_OR_CRYPTO_UNSUPPORTED,
}

@Serializable
data class EmulationAssessment(
    val cardId: String,
    val level: EmulationSupportLevel,
    val canActivateHce: Boolean,
    val supportedAids: List<String> = emptyList(),
    val limitations: List<String> = emptyList(),
    val recommendations: List<String> = emptyList(),
)
