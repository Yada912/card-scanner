package io.github.yada912.cardscanner.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class CardOrigin {
    SCANNED,
    CLONED,
    DRAFT_TO_WRITE,
    VIRTUAL_CARD,
    IMPORTED,
    TEMPLATE,
}

@Serializable
enum class CardCategory {
    ACCESS_BADGE,
    TRANSIT,
    PAYMENT_INFO,
    LOYALTY,
    IDENTITY,
    CONTACT_VCARD,
    WIFI_CREDENTIALS,
    SMART_TAG,
    DEVICE_PEER,
    CUSTOM,
    OTHER,
}

@Serializable
enum class NfcTechnology(val androidTechClassName: String) {
    NFC_A("android.nfc.tech.NfcA"),
    NFC_B("android.nfc.tech.NfcB"),
    NFC_F("android.nfc.tech.NfcF"),
    NFC_V("android.nfc.tech.NfcV"),
    ISO_DEP("android.nfc.tech.IsoDep"),
    NDEF("android.nfc.tech.Ndef"),
    NDEF_FORMATABLE("android.nfc.tech.NdefFormatable"),
    MIFARE_CLASSIC("android.nfc.tech.MifareClassic"),
    MIFARE_ULTRALIGHT("android.nfc.tech.MifareUltralight"),
    NFC_BARCODE("android.nfc.tech.NfcBarcode"),
    ;

    companion object {
        fun fromAndroidClassName(className: String): NfcTechnology? =
            entries.firstOrNull { it.androidTechClassName == className }
    }
}

@Serializable
data class ChipIdentification(
    val chipName: String,
    val family: String,
    val manufacturer: String? = null,
    val probableProtocol: String? = null,
    val confidence: IdentificationConfidence = IdentificationConfidence.MEDIUM,
    val notes: String? = null,
)

@Serializable
enum class IdentificationConfidence {
    HIGH,
    MEDIUM,
    LOW,
}

@Serializable
data class NfcCard(
    val id: String,
    val name: String,
    val origin: CardOrigin = CardOrigin.SCANNED,
    val category: CardCategory = CardCategory.OTHER,
    val notes: String = "",
    val tags: List<String> = emptyList(),
    val favorite: Boolean = false,
    val archived: Boolean = false,
    val colorHex: String? = null,
    val iconKey: String? = null,
    val customFields: Map<String, String> = emptyMap(),
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val lastUsedAtEpochMs: Long? = null,
    val usageCount: Int = 0,
    val uidHex: String? = null,
    val technologies: List<NfcTechnology> = emptyList(),
    val chipSummary: ChipIdentification? = null,
    val ndefRecords: List<NdefRecordModel> = emptyList(),
    val rawNdefHex: String? = null,
    val ndefMetadata: NdefMetadata? = null,
    val nfcA: NfcAData? = null,
    val nfcB: NfcBData? = null,
    val nfcF: NfcFData? = null,
    val nfcV: NfcVData? = null,
    val isoDep: IsoDepData? = null,
    val mifareClassic: MifareClassicData? = null,
    val mifareUltralight: MifareUltralightData? = null,
    val nfcBarcode: NfcBarcodeData? = null,
    val virtualProfile: VirtualCardProfile? = null,
    val sourceCardId: String? = null,
    val eMoney: EMoneyData? = null,
)

@Serializable
data class NdefMetadata(
    val type: String? = null,
    val maxSizeBytes: Int = 0,
    val isWritable: Boolean = false,
    val canMakeReadOnly: Boolean = false,
    val isFormatable: Boolean = false,
)

@Serializable
enum class NdefTnf(val code: Int) {
    EMPTY(0x00),
    WELL_KNOWN(0x01),
    MIME_MEDIA(0x02),
    ABSOLUTE_URI(0x03),
    EXTERNAL_TYPE(0x04),
    UNKNOWN(0x05),
    UNCHANGED(0x06),
    RESERVED(0x07),
    ;

    companion object {
        fun fromCode(code: Int): NdefTnf = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

@Serializable
data class NdefRecordModel(
    val tnf: NdefTnf,
    val typeHex: String,
    val idHex: String = "",
    val payloadHex: String,
    val parsed: ParsedNdefPayload? = null,
)

@Serializable
sealed class ParsedNdefPayload {
    @Serializable
    @SerialName("text")
    data class Text(
        val languageCode: String,
        val text: String,
        val encoding: String = "UTF-8",
    ) : ParsedNdefPayload()

    @Serializable
    @SerialName("uri")
    data class Uri(
        val uri: String,
        val prefixCode: Int = 0,
    ) : ParsedNdefPayload()

    @Serializable
    @SerialName("mime")
    data class Mime(
        val mimeType: String,
        val textPreview: String? = null,
        val dataHex: String,
    ) : ParsedNdefPayload()

    @Serializable
    @SerialName("wifi")
    data class WifiConfig(
        val ssid: String,
        val authType: String,
        val encryptionType: String,
        val networkKey: String? = null,
        val macAddress: String? = null,
        val hidden: Boolean = false,
    ) : ParsedNdefPayload()

    @Serializable
    @SerialName("vcard")
    data class VCard(
        val rawVCard: String,
        val fullName: String? = null,
        val phone: String? = null,
        val email: String? = null,
        val organization: String? = null,
    ) : ParsedNdefPayload()

    @Serializable
    @SerialName("aar")
    data class AndroidApplication(
        val packageName: String,
    ) : ParsedNdefPayload()

    @Serializable
    @SerialName("smart_poster")
    data class SmartPoster(
        val uri: String? = null,
        val titles: List<Text> = emptyList(),
        val actionCode: Int? = null,
        val embeddedRecords: List<NdefRecordModel> = emptyList(),
    ) : ParsedNdefPayload()

    @Serializable
    @SerialName("external")
    data class External(
        val domainAndType: String,
        val payloadTextPreview: String? = null,
        val dataHex: String,
    ) : ParsedNdefPayload()

    @Serializable
    @SerialName("raw")
    data class Raw(
        val description: String,
        val dataHex: String,
    ) : ParsedNdefPayload()
}

@Serializable
data class NfcAData(
    val atqaHex: String,
    val sakHex: String,
    val maxTransceiveLength: Int = 0,
    val timeoutMs: Int = 0,
)

@Serializable
data class NfcBData(
    val applicationDataHex: String,
    val protocolInfoHex: String,
    val maxTransceiveLength: Int = 0,
)

@Serializable
data class NfcFData(
    val manufacturerHex: String,
    val systemCodeHex: String,
    val maxTransceiveLength: Int = 0,
    val blocks: List<RawBlock> = emptyList(),
)

@Serializable
data class NfcVData(
    val dsfIdHex: String,
    val responseFlagsHex: String,
    val blockCount: Int? = null,
    val blockSizeBytes: Int? = null,
    val icReferenceHex: String? = null,
    val blocks: List<RawBlock> = emptyList(),
)

@Serializable
data class RawBlock(
    val index: Int,
    val dataHex: String,
    val locked: Boolean = false,
)

@Serializable
data class IsoDepData(
    val historicalBytesHex: String? = null,
    val hiLayerResponseHex: String? = null,
    val maxTransceiveLength: Int = 0,
    val isExtendedLengthSupported: Boolean = false,
    val detectedAids: List<DetectedAid> = emptyList(),
    val apduTranscript: List<ApduExchange> = emptyList(),
)

@Serializable
data class DetectedAid(
    val aidHex: String,
    val name: String? = null,
    val category: String? = null,
    val fciHex: String? = null,
    val selectStatusWord: String,
)

@Serializable
data class ApduExchange(
    val commandHex: String,
    val responseHex: String,
    val statusWord: String,
    val durationMs: Long = 0,
    val label: String? = null,
)

@Serializable
enum class MifareClassicVariant(
    val displayName: String,
    val expectedSizeBytes: Int,
    val expectedSectorCount: Int,
    val expectedBlockCount: Int,
) {
    MINI("MIFARE Classic Mini (320B)", 320, 5, 20),
    CLASSIC_1K("MIFARE Classic 1K", 1024, 16, 64),
    CLASSIC_2K("MIFARE Classic 2K", 2048, 32, 128),
    CLASSIC_4K("MIFARE Classic 4K", 4096, 40, 256),
    UNKNOWN("MIFARE Classic (Unknown)", 0, 0, 0),
}

@Serializable
enum class SectorAuthStatus {
    AUTHENTICATED_KEY_A,
    AUTHENTICATED_KEY_B,
    AUTHENTICATED_BOTH,
    AUTH_FAILED,
    NOT_ATTEMPTED,
    HARDWARE_UNSUPPORTED,
}

@Serializable
data class MifareClassicData(
    val variant: MifareClassicVariant,
    val sizeBytes: Int,
    val sectorCount: Int,
    val blockCount: Int,
    val hardwareSupported: Boolean = true,
    val sectors: List<MifareSector> = emptyList(),
)

@Serializable
data class MifareSector(
    val index: Int,
    val authenticatedKeyA: String? = null,
    val authenticatedKeyB: String? = null,
    val authStatus: SectorAuthStatus = SectorAuthStatus.NOT_ATTEMPTED,
    val blocks: List<MifareBlock> = emptyList(),
)

@Serializable
data class MifareBlock(
    val absoluteIndex: Int,
    val blockInSector: Int,
    val dataHex: String,
    val isTrailer: Boolean = false,
    val isManufacturerBlock: Boolean = false,
)

@Serializable
enum class MifareUltralightVariant(val displayName: String) {
    ULTRALIGHT("MIFARE Ultralight"),
    ULTRALIGHT_C("MIFARE Ultralight C"),
    ULTRALIGHT_EV1("MIFARE Ultralight EV1"),
    NTAG_213("NTAG213"),
    NTAG_215("NTAG215"),
    NTAG_216("NTAG216"),
    UNKNOWN("MIFARE Ultralight / NTAG"),
}

@Serializable
data class MifareUltralightData(
    val variant: MifareUltralightVariant,
    val versionBytesHex: String? = null,
    val signatureHex: String? = null,
    val pageCount: Int,
    val pages: List<MifarePage> = emptyList(),
)

@Serializable
data class MifarePage(
    val index: Int,
    val dataHex: String,
    val isSystemPage: Boolean = false,
)

@Serializable
data class NfcBarcodeData(
    val type: Int,
    val barcodeHex: String,
)
