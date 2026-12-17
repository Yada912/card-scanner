package io.github.yada912.cardscanner.model.export

import io.github.yada912.cardscanner.model.CardCollection
import io.github.yada912.cardscanner.model.CardOrigin
import io.github.yada912.cardscanner.model.ErrorCode
import io.github.yada912.cardscanner.model.MifareBlock
import io.github.yada912.cardscanner.model.MifareClassicData
import io.github.yada912.cardscanner.model.MifareClassicVariant
import io.github.yada912.cardscanner.model.MifarePage
import io.github.yada912.cardscanner.model.MifareSector
import io.github.yada912.cardscanner.model.MifareUltralightData
import io.github.yada912.cardscanner.model.MifareUltralightVariant
import io.github.yada912.cardscanner.model.NfcAData
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.SectorAuthStatus
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.codec.CrcUtils
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.codec.NdefCodec
import io.github.yada912.cardscanner.model.registry.ChipIdentifier
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
enum class ExportFormat(
    val extension: String,
    val mimeType: String,
    val supportsMultiCard: Boolean,
) {
    CARD_JSON_V1(".nfccard.json", "application/json", false),
    BUNDLE_JSON_V1(".nfcbundle.json", "application/json", true),
    FLIPPER_NFC(".nfc", "text/plain", false),
    MIFARE_MFD(".mfd", "application/octet-stream", false),
    RAW_NDEF(".ndef", "application/vnd.nfc.ndef", false),
    COMPACT_URI(".txt", "text/plain", false),
}

@Serializable
data class ExportOptions(
    val prettyPrint: Boolean = true,
    val includeRawDumps: Boolean = true,
    val includeMifareKeys: Boolean = true,
    val includeApduTranscript: Boolean = true,
    val passphrase: String? = null,
)

@Serializable
data class ExportArtifact(
    val format: ExportFormat,
    val suggestedFileName: String,
    val mimeType: String,
    val bytes: ByteArray,
    val sha256Hex: String,
    val encrypted: Boolean,
    val cardCount: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ExportArtifact) return false
        return format == other.format &&
            suggestedFileName == other.suggestedFileName &&
            bytes.contentEquals(other.bytes) &&
            sha256Hex == other.sha256Hex &&
            encrypted == other.encrypted &&
            cardCount == other.cardCount
    }

    override fun hashCode(): Int = 31 * format.hashCode() + bytes.contentHashCode()
}

@Serializable
enum class ImportConflictPolicy {
    KEEP_BOTH,
    OVERWRITE,
    SKIP,
}

@Serializable
data class ImportPreview(
    val detectedFormat: ExportFormat,
    val schemaVersion: Int = 1,
    val encrypted: Boolean = false,
    val cardCount: Int = 0,
    val collectionCount: Int = 0,
    val cardNames: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
)

@Serializable
data class ImportResult(
    val importedCards: List<NfcCard>,
    val skippedCount: Int = 0,
    val importedCollectionsCount: Int = 0,
    val warnings: List<String> = emptyList(),
)

@Serializable
data class EncryptionMeta(
    val kdf: String,
    val cipher: String,
    val iterations: Int,
    val saltBase64: String,
    val ivBase64: String,
)

@Serializable
data class CardEnvelopeV1(
    val schema: String = SCHEMA_CARD,
    val schemaVersion: Int = 1,
    val exportedAtEpochMs: Long,
    val encrypted: Boolean = false,
    val encryptionMeta: EncryptionMeta? = null,
    val integritySha256: String,
    val payload: NfcCard? = null,
    val encryptedPayloadBase64: String? = null,
) {
    companion object {
        const val SCHEMA_CARD = "card-scanner.card"
    }
}

@Serializable
data class BundlePayloadV1(
    val cards: List<NfcCard>,
    val collections: List<CardCollection> = emptyList(),
)

@Serializable
data class BundleEnvelopeV1(
    val schema: String = SCHEMA_BUNDLE,
    val schemaVersion: Int = 1,
    val exportedAtEpochMs: Long,
    val encrypted: Boolean = false,
    val encryptionMeta: EncryptionMeta? = null,
    val integritySha256: String,
    val payload: BundlePayloadV1? = null,
    val encryptedPayloadBase64: String? = null,
) {
    companion object {
        const val SCHEMA_BUNDLE = "card-scanner.bundle"
    }
}

object CardExportCodec {
    private const val COMPACT_URI_PREFIX = "cardscanner://card/v1/"
    private const val PBKDF2_ITERATIONS = 120_000
    private const val AES_KEY_BITS = 256

    private val canonicalJson = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
        prettyPrint = false
    }

    private val prettyJson = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    fun exportCard(
        card: NfcCard,
        format: ExportFormat = ExportFormat.CARD_JSON_V1,
        options: ExportOptions = ExportOptions(),
        nowEpochMs: Long = System.currentTimeMillis(),
    ): ExportArtifact {
        val sanitized = sanitizeCardForExport(card, options)
        val safeBaseName = sanitizeFileName(sanitized.name.ifBlank { sanitized.id })

        return when (format) {
            ExportFormat.CARD_JSON_V1 -> {
                val canonicalCard = canonicalizeCard(sanitized)
                val canonicalBytes = canonicalJson.encodeToString(canonicalCard).toByteArray(StandardCharsets.UTF_8)
                val sha = CrcUtils.sha256Hex(canonicalBytes)
                val passphrase = options.passphrase?.takeIf { it.isNotEmpty() }
                val envelope = if (passphrase != null) {
                    val (encB64, meta) = encryptAesGcm(canonicalBytes, passphrase)
                    CardEnvelopeV1(
                        exportedAtEpochMs = nowEpochMs,
                        encrypted = true,
                        encryptionMeta = meta,
                        integritySha256 = sha,
                        payload = null,
                        encryptedPayloadBase64 = encB64,
                    )
                } else {
                    CardEnvelopeV1(
                        exportedAtEpochMs = nowEpochMs,
                        encrypted = false,
                        integritySha256 = sha,
                        payload = canonicalCard,
                    )
                }
                val jsonCodec = if (options.prettyPrint) prettyJson else canonicalJson
                val bytes = jsonCodec.encodeToString(envelope).toByteArray(StandardCharsets.UTF_8)
                ExportArtifact(
                    format = ExportFormat.CARD_JSON_V1,
                    suggestedFileName = "$safeBaseName${format.extension}",
                    mimeType = format.mimeType,
                    bytes = bytes,
                    sha256Hex = CrcUtils.sha256Hex(bytes),
                    encrypted = passphrase != null,
                    cardCount = 1,
                )
            }

            ExportFormat.BUNDLE_JSON_V1 -> exportBundle(
                cards = listOf(sanitized),
                collections = emptyList(),
                options = options,
                bundleName = safeBaseName,
                nowEpochMs = nowEpochMs,
            )

            ExportFormat.FLIPPER_NFC -> {
                val text = encodeFlipperNfc(sanitized)
                val bytes = text.toByteArray(StandardCharsets.UTF_8)
                ExportArtifact(
                    format = ExportFormat.FLIPPER_NFC,
                    suggestedFileName = "$safeBaseName.nfc",
                    mimeType = format.mimeType,
                    bytes = bytes,
                    sha256Hex = CrcUtils.sha256Hex(bytes),
                    encrypted = false,
                    cardCount = 1,
                )
            }

            ExportFormat.MIFARE_MFD -> {
                val mfdBytes = encodeMifareMfd(sanitized)
                ExportArtifact(
                    format = ExportFormat.MIFARE_MFD,
                    suggestedFileName = "$safeBaseName.mfd",
                    mimeType = format.mimeType,
                    bytes = mfdBytes,
                    sha256Hex = CrcUtils.sha256Hex(mfdBytes),
                    encrypted = false,
                    cardCount = 1,
                )
            }

            ExportFormat.RAW_NDEF -> {
                val ndefBytes = when {
                    !sanitized.rawNdefHex.isNullOrBlank() -> HexCodec.decodeOrNull(sanitized.rawNdefHex) ?: ByteArray(0)
                    sanitized.ndefRecords.isNotEmpty() -> NdefCodec.encode(sanitized.ndefRecords)
                    else -> ByteArray(0)
                }
                ExportArtifact(
                    format = ExportFormat.RAW_NDEF,
                    suggestedFileName = "$safeBaseName.ndef",
                    mimeType = format.mimeType,
                    bytes = ndefBytes,
                    sha256Hex = CrcUtils.sha256Hex(ndefBytes),
                    encrypted = false,
                    cardCount = 1,
                )
            }

            ExportFormat.COMPACT_URI -> {
                val uri = exportCompactUri(sanitized, options)
                val bytes = uri.toByteArray(StandardCharsets.UTF_8)
                ExportArtifact(
                    format = ExportFormat.COMPACT_URI,
                    suggestedFileName = "$safeBaseName.uri.txt",
                    mimeType = format.mimeType,
                    bytes = bytes,
                    sha256Hex = CrcUtils.sha256Hex(bytes),
                    encrypted = false,
                    cardCount = 1,
                )
            }
        }
    }

    fun exportBundle(
        cards: List<NfcCard>,
        collections: List<CardCollection> = emptyList(),
        options: ExportOptions = ExportOptions(),
        bundleName: String = "yannfc-multi-tool-bundle",
        nowEpochMs: Long = System.currentTimeMillis(),
    ): ExportArtifact {
        val sanitizedCards = cards.map { canonicalizeCard(sanitizeCardForExport(it, options)) }
        val payload = BundlePayloadV1(cards = sanitizedCards, collections = collections)
        val canonicalBytes = canonicalJson.encodeToString(payload).toByteArray(StandardCharsets.UTF_8)
        val sha = CrcUtils.sha256Hex(canonicalBytes)
        val passphrase = options.passphrase?.takeIf { it.isNotEmpty() }

        val envelope = if (passphrase != null) {
            val (encB64, meta) = encryptAesGcm(canonicalBytes, passphrase)
            BundleEnvelopeV1(
                exportedAtEpochMs = nowEpochMs,
                encrypted = true,
                encryptionMeta = meta,
                integritySha256 = sha,
                payload = null,
                encryptedPayloadBase64 = encB64,
            )
        } else {
            BundleEnvelopeV1(
                exportedAtEpochMs = nowEpochMs,
                encrypted = false,
                integritySha256 = sha,
                payload = payload,
            )
        }
        val jsonCodec = if (options.prettyPrint) prettyJson else canonicalJson
        val bytes = jsonCodec.encodeToString(envelope).toByteArray(StandardCharsets.UTF_8)
        val safeBase = sanitizeFileName(bundleName)
        return ExportArtifact(
            format = ExportFormat.BUNDLE_JSON_V1,
            suggestedFileName = "$safeBase${ExportFormat.BUNDLE_JSON_V1.extension}",
            mimeType = ExportFormat.BUNDLE_JSON_V1.mimeType,
            bytes = bytes,
            sha256Hex = CrcUtils.sha256Hex(bytes),
            encrypted = passphrase != null,
            cardCount = sanitizedCards.size,
        )
    }

    fun exportCompactUri(card: NfcCard, options: ExportOptions = ExportOptions()): String {
        val artifact = exportCard(
            card = card,
            format = ExportFormat.CARD_JSON_V1,
            options = options.copy(prettyPrint = false, passphrase = null),
        )
        val gz = ByteArrayOutputStream().use { baos ->
            GZIPOutputStream(baos).use { it.write(artifact.bytes) }
            baos.toByteArray()
        }
        val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString(gz)
        return "$COMPACT_URI_PREFIX$b64"
    }

    fun detectFormat(bytes: ByteArray, fileNameHint: String? = null): ExportFormat? {
        val textPreview = runCatching {
            bytes.copyOfRange(0, minOf(bytes.size, 512)).toString(StandardCharsets.UTF_8).trimStart()
        }.getOrNull()

        if (textPreview != null) {
            if (textPreview.startsWith(COMPACT_URI_PREFIX)) return ExportFormat.COMPACT_URI
            if (textPreview.startsWith("Filetype: Flipper NFC device")) return ExportFormat.FLIPPER_NFC
            if (textPreview.startsWith("{")) {
                if (textPreview.contains(BundleEnvelopeV1.SCHEMA_BUNDLE) ||
                    bytes.toString(StandardCharsets.UTF_8).contains(BundleEnvelopeV1.SCHEMA_BUNDLE)
                ) {
                    return ExportFormat.BUNDLE_JSON_V1
                }
                if (textPreview.contains(CardEnvelopeV1.SCHEMA_CARD) ||
                    bytes.toString(StandardCharsets.UTF_8).contains(CardEnvelopeV1.SCHEMA_CARD)
                ) {
                    return ExportFormat.CARD_JSON_V1
                }
                // Fall back to extension hint or single card JSON
                return if (fileNameHint?.endsWith(".nfcbundle.json", ignoreCase = true) == true) {
                    ExportFormat.BUNDLE_JSON_V1
                } else {
                    ExportFormat.CARD_JSON_V1
                }
            }
        }

        val hint = fileNameHint?.lowercase()
        if (hint?.endsWith(".mfd") == true || bytes.size in setOf(320, 1024, 2048, 4096)) {
            if (hint?.endsWith(".ndef") == true) return ExportFormat.RAW_NDEF
            if (hint?.endsWith(".mfd") == true) return ExportFormat.MIFARE_MFD
            // If valid NDEF message, prefer RAW_NDEF unless exact MFD size
            if (bytes.size in setOf(320, 1024, 2048, 4096)) return ExportFormat.MIFARE_MFD
        }
        if (hint?.endsWith(".ndef") == true || runCatching { NdefCodec.decode(bytes) }.isSuccess) {
            return ExportFormat.RAW_NDEF
        }
        return null
    }

    fun inspectBytes(bytes: ByteArray, fileNameHint: String? = null): SystemResult<ImportPreview> {
        val format = detectFormat(bytes, fileNameHint)
            ?: return SystemResult.failure(
                ErrorCode.IMPORT_INVALID_FORMAT,
                "Could not identify import file format",
            )

        return when (format) {
            ExportFormat.CARD_JSON_V1 -> {
                val env = runCatching {
                    canonicalJson.decodeFromString<CardEnvelopeV1>(bytes.toString(StandardCharsets.UTF_8))
                }.getOrElse {
                    return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Invalid .nfccard.json format", it.message)
                }
                SystemResult.success(
                    ImportPreview(
                        detectedFormat = ExportFormat.CARD_JSON_V1,
                        schemaVersion = env.schemaVersion,
                        encrypted = env.encrypted,
                        cardCount = 1,
                        cardNames = listOfNotNull(env.payload?.name),
                    ),
                )
            }

            ExportFormat.BUNDLE_JSON_V1 -> {
                val env = runCatching {
                    canonicalJson.decodeFromString<BundleEnvelopeV1>(bytes.toString(StandardCharsets.UTF_8))
                }.getOrElse {
                    return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Invalid .nfcbundle.json format", it.message)
                }
                SystemResult.success(
                    ImportPreview(
                        detectedFormat = ExportFormat.BUNDLE_JSON_V1,
                        schemaVersion = env.schemaVersion,
                        encrypted = env.encrypted,
                        cardCount = env.payload?.cards?.size ?: 0,
                        collectionCount = env.payload?.collections?.size ?: 0,
                        cardNames = env.payload?.cards?.map { it.name }.orEmpty(),
                    ),
                )
            }

            ExportFormat.COMPACT_URI -> {
                val uri = bytes.toString(StandardCharsets.UTF_8).trim()
                val decoded = importCompactUri(uri)
                decoded.map { card ->
                    ImportPreview(
                        detectedFormat = ExportFormat.COMPACT_URI,
                        cardCount = 1,
                        cardNames = listOf(card.name),
                    )
                }
            }

            ExportFormat.FLIPPER_NFC -> {
                importFlipperNfc(bytes.toString(StandardCharsets.UTF_8)).map { card ->
                    ImportPreview(
                        detectedFormat = ExportFormat.FLIPPER_NFC,
                        cardCount = 1,
                        cardNames = listOf(card.name),
                    )
                }
            }

            ExportFormat.MIFARE_MFD -> {
                importMifareMfd(bytes, fileNameHint ?: "Imported MFD").map { card ->
                    ImportPreview(
                        detectedFormat = ExportFormat.MIFARE_MFD,
                        cardCount = 1,
                        cardNames = listOf(card.name),
                    )
                }
            }

            ExportFormat.RAW_NDEF -> {
                importRawNdef(bytes, fileNameHint ?: "Imported NDEF").map { card ->
                    ImportPreview(
                        detectedFormat = ExportFormat.RAW_NDEF,
                        cardCount = 1,
                        cardNames = listOf(card.name),
                    )
                }
            }
        }
    }

    fun importAny(
        bytes: ByteArray,
        passphrase: String? = null,
        fileNameHint: String? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): SystemResult<BundlePayloadV1> {
        val format = detectFormat(bytes, fileNameHint)
            ?: return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Unsupported import file format")

        return when (format) {
            ExportFormat.CARD_JSON_V1 -> importCardJson(bytes.toString(StandardCharsets.UTF_8), passphrase)
                .map { BundlePayloadV1(cards = listOf(it)) }

            ExportFormat.BUNDLE_JSON_V1 -> importBundleJson(bytes.toString(StandardCharsets.UTF_8), passphrase)

            ExportFormat.COMPACT_URI -> importCompactUri(bytes.toString(StandardCharsets.UTF_8).trim())
                .map { BundlePayloadV1(cards = listOf(it)) }

            ExportFormat.FLIPPER_NFC -> importFlipperNfc(bytes.toString(StandardCharsets.UTF_8), nowEpochMs)
                .map { BundlePayloadV1(cards = listOf(it)) }

            ExportFormat.MIFARE_MFD -> importMifareMfd(bytes, fileNameHint ?: "MIFARE Dump", nowEpochMs)
                .map { BundlePayloadV1(cards = listOf(it)) }

            ExportFormat.RAW_NDEF -> importRawNdef(bytes, fileNameHint ?: "NDEF Tag", nowEpochMs)
                .map { BundlePayloadV1(cards = listOf(it)) }
        }
    }

    fun importCardJson(jsonText: String, passphrase: String? = null): SystemResult<NfcCard> {
        val envelope = runCatching {
            canonicalJson.decodeFromString<CardEnvelopeV1>(jsonText)
        }.getOrElse {
            return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Failed to parse card JSON", it.message)
        }
        if (envelope.schema != CardEnvelopeV1.SCHEMA_CARD) {
            return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Unexpected schema '${envelope.schema}'")
        }

        val card = if (envelope.encrypted) {
            val meta = envelope.encryptionMeta
                ?: return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Missing encryption metadata")
            val encB64 = envelope.encryptedPayloadBase64
                ?: return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Missing encrypted payload")
            if (passphrase.isNullOrEmpty()) {
                return SystemResult.failure(ErrorCode.IMPORT_DECRYPTION_FAILED, "Passphrase required to decrypt card")
            }
            val decrypted = decryptAesGcm(encB64, meta, passphrase)
                ?: return SystemResult.failure(ErrorCode.IMPORT_DECRYPTION_FAILED, "Incorrect passphrase or corrupted ciphertext")

            if (CrcUtils.sha256Hex(decrypted) != envelope.integritySha256) {
                return SystemResult.failure(ErrorCode.IMPORT_CHECKSUM_MISMATCH, "Integrity SHA-256 check failed")
            }
            runCatching {
                canonicalJson.decodeFromString<NfcCard>(decrypted.toString(StandardCharsets.UTF_8))
            }.getOrElse {
                return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Decrypted payload is not a valid card", it.message)
            }
        } else {
            val payload = envelope.payload
                ?: return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Missing card payload")
            val canonicalBytes = canonicalJson.encodeToString(canonicalizeCard(payload)).toByteArray(StandardCharsets.UTF_8)
            val computedSha = CrcUtils.sha256Hex(canonicalBytes)
            if (!computedSha.equals(envelope.integritySha256, ignoreCase = true)) {
                return SystemResult.failure(
                    ErrorCode.IMPORT_CHECKSUM_MISMATCH,
                    "Card JSON integrity SHA-256 mismatch (expected ${envelope.integritySha256}, got $computedSha)",
                )
            }
            payload
        }

        return SystemResult.success(card)
    }

    fun importBundleJson(jsonText: String, passphrase: String? = null): SystemResult<BundlePayloadV1> {
        val envelope = runCatching {
            canonicalJson.decodeFromString<BundleEnvelopeV1>(jsonText)
        }.getOrElse {
            return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Failed to parse bundle JSON", it.message)
        }
        if (envelope.schema != BundleEnvelopeV1.SCHEMA_BUNDLE) {
            return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Unexpected schema '${envelope.schema}'")
        }

        val bundle = if (envelope.encrypted) {
            val meta = envelope.encryptionMeta
                ?: return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Missing encryption metadata")
            val encB64 = envelope.encryptedPayloadBase64
                ?: return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Missing encrypted payload")
            if (passphrase.isNullOrEmpty()) {
                return SystemResult.failure(ErrorCode.IMPORT_DECRYPTION_FAILED, "Passphrase required to decrypt bundle")
            }
            val decrypted = decryptAesGcm(encB64, meta, passphrase)
                ?: return SystemResult.failure(ErrorCode.IMPORT_DECRYPTION_FAILED, "Incorrect passphrase or corrupted ciphertext")
            if (CrcUtils.sha256Hex(decrypted) != envelope.integritySha256) {
                return SystemResult.failure(ErrorCode.IMPORT_CHECKSUM_MISMATCH, "Bundle SHA-256 check failed")
            }
            runCatching {
                canonicalJson.decodeFromString<BundlePayloadV1>(decrypted.toString(StandardCharsets.UTF_8))
            }.getOrElse {
                return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Decrypted payload is invalid", it.message)
            }
        } else {
            val payload = envelope.payload
                ?: return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Missing bundle payload")
            val canonicalBundle = BundlePayloadV1(
                cards = payload.cards.map { canonicalizeCard(it) },
                collections = payload.collections,
            )
            val canonicalBytes = canonicalJson.encodeToString(canonicalBundle).toByteArray(StandardCharsets.UTF_8)
            val computedSha = CrcUtils.sha256Hex(canonicalBytes)
            if (!computedSha.equals(envelope.integritySha256, ignoreCase = true)) {
                return SystemResult.failure(ErrorCode.IMPORT_CHECKSUM_MISMATCH, "Bundle integrity SHA-256 mismatch")
            }
            payload
        }

        return SystemResult.success(bundle)
    }

    fun importCompactUri(uri: String): SystemResult<NfcCard> {
        val trimmed = uri.trim()
        if (!trimmed.startsWith(COMPACT_URI_PREFIX)) {
            return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Not a cardscanner://card/v1/ URI")
        }
        val b64 = trimmed.removePrefix(COMPACT_URI_PREFIX)
        val compressed = runCatching { Base64.getUrlDecoder().decode(b64) }.getOrElse {
            return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Invalid Base64URL data", it.message)
        }
        val jsonBytes = runCatching {
            GZIPInputStream(ByteArrayInputStream(compressed)).use { it.readBytes() }
        }.getOrElse {
            return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Failed to decompress compact URI", it.message)
        }
        return importCardJson(jsonBytes.toString(StandardCharsets.UTF_8), passphrase = null)
    }

    fun encodeFlipperNfc(card: NfcCard): String {
        val sb = StringBuilder()
        sb.appendLine("Filetype: Flipper NFC device")
        sb.appendLine("Version: 4")
        sb.appendLine("# Generated by YanNFC Multi Tool (${card.name})")

        val deviceType = when {
            card.mifareClassic != null -> "Mifare Classic"
            card.mifareUltralight != null -> "NTAG/Ultralight"
            card.isoDep != null -> "ISO14443-4A"
            card.nfcV != null -> "ISO15693"
            else -> "ISO14443-3A"
        }
        sb.appendLine("Device type: $deviceType")

        card.uidHex?.let { uid ->
            HexCodec.decodeOrNull(uid)?.let { bytes ->
                sb.appendLine("UID: ${HexCodec.encode(bytes, " ")}")
            }
        }
        card.nfcA?.let { nfcA ->
            HexCodec.decodeOrNull(nfcA.atqaHex)?.let { sb.appendLine("ATQA: ${HexCodec.encode(it, " ")}") }
            HexCodec.decodeOrNull(nfcA.sakHex)?.let { sb.appendLine("SAK: ${HexCodec.encode(it, " ")}") }
        }

        card.mifareClassic?.let { mc ->
            val typeStr = when (mc.variant) {
                MifareClassicVariant.MINI -> "MINI"
                MifareClassicVariant.CLASSIC_1K -> "1K"
                MifareClassicVariant.CLASSIC_4K -> "4K"
                else -> "1K"
            }
            sb.appendLine("Mifare Classic type: $typeStr")
            sb.appendLine("Data format version: 2")
            val blocksByIdx = mc.sectors.flatMap { it.blocks }.associateBy { it.absoluteIndex }
            for (idx in 0 until mc.blockCount) {
                val blk = blocksByIdx[idx]
                val formatted = if (blk != null && HexCodec.isValidHex(blk.dataHex)) {
                    HexCodec.encode(HexCodec.decode(blk.dataHex), " ")
                } else {
                    List(16) { "??" }.joinToString(" ")
                }
                sb.appendLine("Block $idx: $formatted")
            }
        }

        card.mifareUltralight?.let { ul ->
            ul.versionBytesHex?.let { v ->
                HexCodec.decodeOrNull(v)?.let { sb.appendLine("Mifare version: ${HexCodec.encode(it, " ")}") }
            }
            sb.appendLine("Pages total: ${ul.pageCount}")
            sb.appendLine("Pages read: ${ul.pages.size}")
            for (page in ul.pages.sortedBy { it.index }) {
                val formatted = HexCodec.decodeOrNull(page.dataHex)?.let { HexCodec.encode(it, " ") } ?: "00 00 00 00"
                sb.appendLine("Page ${page.index}: $formatted")
            }
        }

        return sb.toString()
    }

    fun importFlipperNfc(text: String, nowEpochMs: Long = System.currentTimeMillis()): SystemResult<NfcCard> {
        val lines = text.lines()
        if (lines.none { it.startsWith("Filetype: Flipper NFC device") }) {
            return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Missing Flipper NFC header")
        }

        var name = "Imported Flipper NFC"
        var deviceType = ""
        var uidHex: String? = null
        var atqaHex: String? = null
        var sakHex: String? = null
        var classicType: String? = null
        var pagesTotal: Int? = null
        val blocks = mutableMapOf<Int, String>()
        val pages = mutableListOf<MifarePage>()

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.startsWith("# Generated by YanNFC Multi Tool (") && line.endsWith(")")) {
                name = line.removePrefix("# Generated by YanNFC Multi Tool (").removeSuffix(")")
                continue
            }
            if (line.startsWith("# Generated by card-scanner (") && line.endsWith(")")) {
                name = line.removePrefix("# Generated by card-scanner (").removeSuffix(")")
                continue
            }
            if (line.isEmpty() || line.startsWith("#")) continue
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).trim()
            val value = line.substring(colon + 1).trim()

            when {
                key == "Device type" -> deviceType = value
                key == "UID" -> uidHex = HexCodec.normalize(value)
                key == "ATQA" -> atqaHex = HexCodec.normalize(value)
                key == "SAK" -> sakHex = HexCodec.normalize(value)
                key == "Mifare Classic type" -> classicType = value
                key == "Pages total" -> pagesTotal = value.toIntOrNull()
                key.startsWith("Block ") -> {
                    val idx = key.removePrefix("Block ").trim().toIntOrNull() ?: continue
                    if (!value.contains("?")) {
                        val norm = HexCodec.normalize(value)
                        if (norm.length == 32 && HexCodec.isValidHex(norm)) {
                            blocks[idx] = norm
                        }
                    }
                }
                key.startsWith("Page ") -> {
                    val idx = key.removePrefix("Page ").trim().toIntOrNull() ?: continue
                    if (!value.contains("?")) {
                        val norm = HexCodec.normalize(value)
                        if (HexCodec.isValidHex(norm)) {
                            pages += MifarePage(index = idx, dataHex = norm, isSystemPage = idx < 4)
                        }
                    }
                }
            }
        }

        val techs = mutableListOf(NfcTechnology.NFC_A)
        val mcData = if (deviceType.contains("Classic", ignoreCase = true) || blocks.isNotEmpty()) {
            techs += NfcTechnology.MIFARE_CLASSIC
            val variant = when (classicType?.uppercase()) {
                "MINI" -> MifareClassicVariant.MINI
                "4K" -> MifareClassicVariant.CLASSIC_4K
                "2K" -> MifareClassicVariant.CLASSIC_2K
                else -> MifareClassicVariant.CLASSIC_1K
            }
            rebuildMifareClassicSectors(variant, blocks)
        } else {
            null
        }

        val ulData = if (deviceType.contains("Ultralight", ignoreCase = true) ||
            deviceType.contains("NTAG", ignoreCase = true) ||
            pages.isNotEmpty()
        ) {
            techs += NfcTechnology.MIFARE_ULTRALIGHT
            MifareUltralightData(
                variant = MifareUltralightVariant.ULTRALIGHT,
                pageCount = pagesTotal ?: pages.size,
                pages = pages.sortedBy { it.index },
            )
        } else {
            null
        }

        if (deviceType.contains("ISO14443-4", ignoreCase = true)) {
            techs += NfcTechnology.ISO_DEP
        }

        val nfcA = if (atqaHex != null && sakHex != null) {
            NfcAData(atqaHex = atqaHex, sakHex = sakHex)
        } else {
            null
        }

        return SystemResult.success(
            NfcCard(
                id = UUID.randomUUID().toString(),
                name = name,
                origin = CardOrigin.IMPORTED,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
                uidHex = uidHex,
                technologies = techs.distinct(),
                chipSummary = ChipIdentifier.identify(techs, atqaHex = atqaHex, sakHex = sakHex, uidHex = uidHex),
                nfcA = nfcA,
                mifareClassic = mcData,
                mifareUltralight = ulData,
            ),
        )
    }

    fun encodeMifareMfd(card: NfcCard): ByteArray {
        val mc = card.mifareClassic ?: return ByteArray(0)
        val totalBytes = mc.sizeBytes.takeIf { it > 0 } ?: (mc.blockCount * 16)
        val out = ByteArray(totalBytes)
        for (sector in mc.sectors) {
            for (blk in sector.blocks) {
                val offset = blk.absoluteIndex * 16
                val data = HexCodec.decodeOrNull(blk.dataHex) ?: continue
                if (offset in 0 until totalBytes && data.size == 16 && offset + 16 <= totalBytes) {
                    data.copyInto(out, destinationOffset = offset)
                }
            }
        }
        return out
    }

    fun importMifareMfd(
        bytes: ByteArray,
        name: String = "Imported MFD",
        nowEpochMs: Long = System.currentTimeMillis(),
    ): SystemResult<NfcCard> {
        val variant = when (bytes.size) {
            320 -> MifareClassicVariant.MINI
            1024 -> MifareClassicVariant.CLASSIC_1K
            2048 -> MifareClassicVariant.CLASSIC_2K
            4096 -> MifareClassicVariant.CLASSIC_4K
            else -> return SystemResult.failure(
                ErrorCode.IMPORT_INVALID_FORMAT,
                "Invalid .mfd dump size ${bytes.size} bytes (expected 320, 1024, 2048, or 4096)",
            )
        }
        val blocks = mutableMapOf<Int, String>()
        val blockCount = bytes.size / 16
        for (i in 0 until blockCount) {
            val slice = bytes.copyOfRange(i * 16, (i + 1) * 16)
            blocks[i] = HexCodec.encode(slice)
        }
        val mcData = rebuildMifareClassicSectors(variant, blocks)
        val uidHex = HexCodec.encode(bytes.copyOfRange(0, 4))
        val sakHex = if (variant == MifareClassicVariant.CLASSIC_4K) "18" else "08"
        val atqaHex = if (variant == MifareClassicVariant.CLASSIC_4K) "0002" else "0004"
        val techs = listOf(NfcTechnology.NFC_A, NfcTechnology.MIFARE_CLASSIC)

        return SystemResult.success(
            NfcCard(
                id = UUID.randomUUID().toString(),
                name = name.removeSuffix(".mfd").ifBlank { variant.displayName },
                origin = CardOrigin.IMPORTED,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
                uidHex = uidHex,
                technologies = techs,
                chipSummary = ChipIdentifier.identify(techs, atqaHex = atqaHex, sakHex = sakHex, uidHex = uidHex),
                nfcA = NfcAData(atqaHex = atqaHex, sakHex = sakHex),
                mifareClassic = mcData,
            ),
        )
    }

    fun importRawNdef(
        bytes: ByteArray,
        name: String = "Imported NDEF",
        nowEpochMs: Long = System.currentTimeMillis(),
    ): SystemResult<NfcCard> {
        val records = runCatching { NdefCodec.decode(bytes) }.getOrElse {
            return SystemResult.failure(ErrorCode.IMPORT_INVALID_FORMAT, "Invalid NDEF binary data", it.message)
        }
        return SystemResult.success(
            NfcCard(
                id = UUID.randomUUID().toString(),
                name = name.removeSuffix(".ndef").ifBlank { "Imported NDEF Tag" },
                origin = CardOrigin.IMPORTED,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
                technologies = listOf(NfcTechnology.NDEF),
                ndefRecords = records,
                rawNdefHex = HexCodec.encode(bytes),
            ),
        )
    }

    private fun rebuildMifareClassicSectors(
        variant: MifareClassicVariant,
        blocksByAbsIdx: Map<Int, String>,
    ): MifareClassicData {
        val sectors = mutableListOf<MifareSector>()
        var absIdx = 0
        for (secIdx in 0 until variant.expectedSectorCount) {
            val blocksInSector = if (secIdx < 32) 4 else 16
            val sectorBlocks = mutableListOf<MifareBlock>()
            var anyPresent = false
            for (rel in 0 until blocksInSector) {
                val hex = blocksByAbsIdx[absIdx]
                if (hex != null) {
                    anyPresent = true
                    sectorBlocks += MifareBlock(
                        absoluteIndex = absIdx,
                        blockInSector = rel,
                        dataHex = hex,
                        isTrailer = (rel == blocksInSector - 1),
                        isManufacturerBlock = (absIdx == 0),
                    )
                }
                absIdx++
            }
            sectors += MifareSector(
                index = secIdx,
                authStatus = if (anyPresent) SectorAuthStatus.AUTHENTICATED_KEY_A else SectorAuthStatus.AUTH_FAILED,
                blocks = sectorBlocks,
            )
        }
        return MifareClassicData(
            variant = variant,
            sizeBytes = variant.expectedSizeBytes,
            sectorCount = variant.expectedSectorCount,
            blockCount = variant.expectedBlockCount,
            hardwareSupported = true,
            sectors = sectors,
        )
    }

    private fun sanitizeCardForExport(card: NfcCard, options: ExportOptions): NfcCard {
        var result = card
        if (!options.includeRawDumps) {
            result = result.copy(
                rawNdefHex = null,
                mifareClassic = null,
                mifareUltralight = null,
                nfcF = result.nfcF?.copy(blocks = emptyList()),
                nfcV = result.nfcV?.copy(blocks = emptyList()),
            )
        }
        if (!options.includeMifareKeys && result.mifareClassic != null) {
            val scrubbedSectors = result.mifareClassic!!.sectors.map { sector ->
                sector.copy(authenticatedKeyA = null, authenticatedKeyB = null)
            }
            result = result.copy(mifareClassic = result.mifareClassic!!.copy(sectors = scrubbedSectors))
        }
        if (!options.includeApduTranscript && result.isoDep != null) {
            result = result.copy(isoDep = result.isoDep!!.copy(apduTranscript = emptyList()))
        }
        return result
    }

    private fun canonicalizeCard(card: NfcCard): NfcCard = card.copy(
        customFields = card.customFields.toSortedMap(),
    )

    private fun encryptAesGcm(plaintext: ByteArray, passphrase: String): Pair<String, EncryptionMeta> {
        val rng = SecureRandom()
        val salt = ByteArray(16).also { rng.nextBytes(it) }
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val keyBytes = deriveAesKey(passphrase, salt, PBKDF2_ITERATIONS)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        val ciphertext = cipher.doFinal(plaintext)

        val b64 = Base64.getEncoder()
        return b64.encodeToString(ciphertext) to EncryptionMeta(
            kdf = "PBKDF2WithHmacSHA256",
            cipher = "AES-256-GCM",
            iterations = PBKDF2_ITERATIONS,
            saltBase64 = b64.encodeToString(salt),
            ivBase64 = b64.encodeToString(iv),
        )
    }

    private fun decryptAesGcm(ciphertextB64: String, meta: EncryptionMeta, passphrase: String): ByteArray? {
        return try {
            val decoder = Base64.getDecoder()
            val salt = decoder.decode(meta.saltBase64)
            val iv = decoder.decode(meta.ivBase64)
            val ciphertext = decoder.decode(ciphertextB64)
            val keyBytes = deriveAesKey(passphrase, salt, meta.iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
            cipher.doFinal(ciphertext)
        } catch (_: AEADBadTagException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun deriveAesKey(passphrase: String, salt: ByteArray, iterations: Int): ByteArray {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, AES_KEY_BITS)
        return factory.generateSecret(spec).encoded
    }

    private fun sanitizeFileName(raw: String): String =
        raw.trim()
            .replace(Regex("[^A-Za-z0-9._-]+"), "_")
            .trim('_')
            .ifEmpty { "nfc_card" }
}
