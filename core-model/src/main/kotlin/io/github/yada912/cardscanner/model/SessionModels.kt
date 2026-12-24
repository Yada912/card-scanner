package io.github.yada912.cardscanner.model

import io.github.yada912.cardscanner.model.validation.CardSignatureMatch
import kotlinx.serialization.Serializable

@Serializable
enum class NfcAdapterState {
    UNSUPPORTED,
    DISABLED,
    TURNING_ON,
    ENABLED,
    TURNING_OFF,
}

@Serializable
data class OemGuidance(
    val isInfinixOrTranssion: Boolean = false,
    val suggestedReaderPresenceCheckDelayMs: Int = 250,
    val tips: List<String> = emptyList(),
)

@Serializable
data class HardwareCapabilities(
    val deviceManufacturer: String,
    val deviceModel: String,
    val deviceProduct: String,
    val androidVersionRelease: String,
    val sdkInt: Int,
    val hasNfcHardware: Boolean,
    val isNfcEnabled: Boolean,
    val adapterState: NfcAdapterState,
    val supportsHceIsoDep: Boolean,
    val supportsHceF: Boolean,
    val supportsOffHostUicc: Boolean,
    val supportsOffHostEse: Boolean,
    val supportsMifareClassicFeature: Boolean,
    val mifareClassicNote: String,
    val hceSelectionModeOther: String,
    val supportsReaderMode: Boolean = true,
    val oemGuidance: OemGuidance = OemGuidance(),
)

@Serializable
data class ScanSessionConfig(
    val autoSaveToVault: Boolean = true,
    val defaultSaveCategory: CardCategory = CardCategory.OTHER,
    val readMifareClassicSectors: Boolean = true,
    val readMifareUltralightPages: Boolean = true,
    val readNfcVBlocks: Boolean = true,
    val maxNfcVBlocksToRead: Int = 64,
    val readEMoneyBalance: Boolean = true,
    val probeKnownAids: Boolean = true,
    val customAidsToProbe: List<String> = emptyList(),
    val customApduCommandsHex: List<String> = emptyList(),
    val acceptPeerTransfer: Boolean = true,
    val readerPresenceCheckDelayMs: Int? = null,
    val muteReaderSound: Boolean = false,
    val continuousMode: Boolean = true,
    val dedupCooldownMs: Long = 2000L,
)

@Serializable
enum class ScanSessionState {
    IDLE,
    ARMED_WAITING_FOR_TAG,
    READING_TAG,
    RAW_SESSION_OPEN,
    ERROR,
}

@Serializable
sealed class ScanEvent {
    data class TagDetected(
        val uidHex: String?,
        val technologies: List<NfcTechnology>,
        val timestampEpochMs: Long,
    ) : ScanEvent()

    data class CardReadSuccess(
        val card: NfcCard,
        val savedToVault: Boolean,
        val receivedViaPeerTransfer: Boolean = false,
        val signatureMatches: List<CardSignatureMatch> = emptyList(),
        val durationMs: Long,
        val diffCount: Int = 0,
        val diffSummary: String? = null,
    ) : ScanEvent()

    data class ReadFailed(
        val uidHex: String?,
        val error: SystemError,
    ) : ScanEvent()
}

@Serializable
enum class WriteMode {
    NDEF_FROM_CARD_OR_RECORDS,
    MIFARE_ULTRALIGHT_PAGES,
    MIFARE_CLASSIC_BLOCKS,
    NFC_V_BLOCKS,
    ISO_DEP_APDU_SEQUENCE,
    RAW_TECH_TRANSCEIVE_SEQUENCE,
    ERASE_NDEF_BLANK,
    MAKE_NDEF_READ_ONLY,
}

@Serializable
data class WriteOptions(
    val formatIfNdefFormatable: Boolean = true,
    val verifyAfterWrite: Boolean = true,
    val allowSectorTrailerWrite: Boolean = false,
    val allowBlock0Write: Boolean = false,
    val allowSystemPageWrite: Boolean = false,
    val confirmIrreversibleReadOnly: Boolean = false,
    val mifareAuthKeysHex: List<String> = emptyList(),
    val ultralightPasswordHex: String? = null,
    val startUltralightPage: Int = 4,
    val startMifareBlock: Int = 1,
    val startNfcVBlock: Int = 0,
)

@Serializable
data class WriteRequest(
    val mode: WriteMode,
    val sourceCardId: String? = null,
    val ndefRecords: List<NdefRecordModel> = emptyList(),
    val ultralightPages: List<MifarePage> = emptyList(),
    val mifareBlocks: List<MifareBlock> = emptyList(),
    val nfcVBlocks: List<RawBlock> = emptyList(),
    val rawTechnology: NfcTechnology = NfcTechnology.ISO_DEP,
    val rawCommandsHex: List<String> = emptyList(),
    val options: WriteOptions = WriteOptions(),
)

@Serializable
data class WriteDryRunReport(
    val isCompatible: Boolean,
    val targetUidHex: String?,
    val targetTechnologies: List<NfcTechnology>,
    val requiredBytes: Int? = null,
    val availableBytes: Int? = null,
    val warnings: List<String> = emptyList(),
    val blockingIssues: List<String> = emptyList(),
)

@Serializable
data class WriteResult(
    val targetUidHex: String?,
    val mode: WriteMode,
    val bytesOrBlocksWritten: Int,
    val verified: Boolean,
    val commandTranscript: List<ApduExchange> = emptyList(),
    val warnings: List<String> = emptyList(),
    val durationMs: Long,
)

@Serializable
enum class WriteSessionState {
    IDLE,
    ARMED_WAITING_FOR_TAG,
    WRITING_TAG,
    ERROR,
}

@Serializable
sealed class WriteEvent {
    data class ReadyForTag(val mode: WriteMode) : WriteEvent()
    data class Completed(val result: WriteResult) : WriteEvent()
    data class Failed(val error: SystemError) : WriteEvent()
}

@Serializable
enum class EmulationState {
    INACTIVE,
    HCE_UNAVAILABLE,
    ACTIVE_READY,
    ENGAGED_WITH_READER,
    DEACTIVATED,
    ERROR,
}

@Serializable
enum class DiagnosticSeverity {
    INFO,
    WARN,
    ERROR,
}

@Serializable
data class DiagnosticEvent(
    val id: Long = 0L,
    val timestampEpochMs: Long,
    val severity: DiagnosticSeverity,
    val component: String,
    val message: String,
    val details: Map<String, String> = emptyMap(),
)

@Serializable
data class AppReleaseInfo(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val isDebugBuild: Boolean,
    val minSdk: Int = 26,
    val targetSdk: Int = 35,
    val licenseSpdx: String = "PolyForm-Noncommercial-1.0.0",
    val repositoryUrl: String = "https://github.com/Yada912/card-scanner",
    val privacyPolicyUrl: String = "https://github.com/Yada912/card-scanner/blob/main/PRIVACY_POLICY.md",
    val hasInternetPermission: Boolean = false,
)
