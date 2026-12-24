package io.github.yada912.cardscanner.model.analysis

import io.github.yada912.cardscanner.model.MifareKeyEntry
import io.github.yada912.cardscanner.model.MifareUltralightVariant
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.SectorAuthStatus
import io.github.yada912.cardscanner.model.codec.HexCodec
import kotlinx.serialization.Serializable

/**
 * Pure-Kotlin offline NFC Protocol Analyzer & Lab utilities:
 * ISO 7816-4 / DESFire status word decoder, BER-TLV tree parser,
 * MIFARE Classic Access Bits & Value Block decoder, NDEF byte-map inspector,
 * chip fingerprinter, vault health auditor, Hex+ASCII formatter, `.dic` keylist codec,
 * and NTAG21x safe configuration command builder.
 */
object NfcProtocolAnalyzer {

    private val COMMON_SW: Map<String, String> = mapOf(
        "9000" to "OK (Success)",
        "9100" to "DESFire OK (Success)",
        "91AF" to "DESFire Additional Frame",
        "91AE" to "DESFire Authentication Error",
        "919D" to "DESFire Permission Denied",
        "91BE" to "DESFire Boundary Error",
        "91CA" to "DESFire Command Aborted",
        "91DE" to "DESFire Duplicate Error",
        "91EE" to "DESFire EEPROM Error",
        "91F0" to "DESFire File Not Found",
        "91A0" to "DESFire Application Not Found",
        "6281" to "Warning: Part of returned data corrupted",
        "6282" to "Warning: End of file before Le bytes",
        "6283" to "Warning: Selected file invalidated",
        "6300" to "Warning: Auth failed / State unchanged",
        "6581" to "Memory failure",
        "6700" to "Wrong length (Lc/Le)",
        "6881" to "Logical channel not supported",
        "6882" to "Secure messaging not supported",
        "6982" to "Security status not satisfied",
        "6983" to "Authentication method blocked",
        "6984" to "Referenced data invalidated",
        "6985" to "Conditions of use not satisfied",
        "6986" to "Command not allowed (no EF selected)",
        "6A80" to "Incorrect parameters in command data",
        "6A81" to "Function not supported",
        "6A82" to "File or application not found",
        "6A83" to "Record not found",
        "6A84" to "Not enough memory space",
        "6A86" to "Incorrect P1/P2 parameters",
        "6A88" to "Referenced data not found",
        "6B00" to "Wrong P1/P2 offset",
        "6D00" to "Instruction (INS) not supported",
        "6E00" to "Class (CLA) not supported",
        "6F00" to "Internal error (no precise diagnosis)",
        "0000" to "FeliCa Status OK",
    )

    fun decodeStatusWord(swHex: String): String {
        val norm = HexCodec.normalize(swHex)
        if (norm.isEmpty()) return "No status word"
        COMMON_SW[norm]?.let { return it }
        return when {
            norm.startsWith("61") && norm.length == 4 -> "More data available (${norm.substring(2).toIntOrNull(16) ?: 0} bytes)"
            norm.startsWith("6C") && norm.length == 4 -> "Wrong Le; retry with Le=${norm.substring(2)}"
            norm.startsWith("63C") && norm.length == 4 -> "Verify failed (${norm.substring(3).toIntOrNull(16) ?: 0} retries left)"
            else -> "Unknown status 0x$norm"
        }
    }

    private val COMMON_TLV_TAGS: Map<String, String> = mapOf(
        "6F" to "FCI Template",
        "84" to "DF Name (AID)",
        "A5" to "FCI Proprietary Template",
        "BF0C" to "FCI Issuer Discretionary Data",
        "61" to "Application Template",
        "4F" to "Application Identifier (AID)",
        "50" to "Application Label",
        "57" to "Track 2 Equivalent Data",
        "5A" to "Application PAN",
        "5F20" to "Cardholder Name",
        "5F24" to "Expiration Date (YYMMDD)",
        "5F28" to "Issuer Country Code",
        "5F2D" to "Language Preference",
        "70" to "READ RECORD Response Template",
        "77" to "Response Message Template Format 2",
        "80" to "Response Message Template Format 1",
        "87" to "Application Priority Indicator",
        "8C" to "CDOL1",
        "8E" to "CVM List",
        "9F12" to "Application Preferred Name",
        "9F38" to "PDOL",
    )

    @Serializable
    data class TlvNode(
        val tagHex: String,
        val tagName: String?,
        val length: Int,
        val valueHex: String,
        val asciiPreview: String?,
        val children: List<TlvNode> = emptyList(),
    )

    fun parseBerTlv(hex: String, maxDepth: Int = 8): List<TlvNode> {
        val bytes = HexCodec.decodeOrNull(hex) ?: return emptyList()
        return parseBerTlvBytes(bytes, 0, bytes.size, 0, maxDepth)
    }

    private fun parseBerTlvBytes(
        bytes: ByteArray,
        start: Int,
        end: Int,
        depth: Int,
        maxDepth: Int,
    ): List<TlvNode> {
        if (depth > maxDepth) return emptyList()
        val nodes = mutableListOf<TlvNode>()
        var i = start
        while (i < end) {
            // Skip padding bytes 0x00 / 0xFF
            val first = bytes[i].toInt() and 0xFF
            if (first == 0x00 || first == 0xFF) {
                i++
                continue
            }
            val tagStart = i
            val constructed = (first and 0x20) != 0
            i++
            if ((first and 0x1F) == 0x1F) {
                while (i < end) {
                    val next = bytes[i].toInt() and 0xFF
                    i++
                    if ((next and 0x80) == 0) break
                }
            }
            if (i >= end) break
            val tagHex = HexCodec.encode(bytes.copyOfRange(tagStart, i))

            val lenByte = bytes[i].toInt() and 0xFF
            i++
            val length = if ((lenByte and 0x80) == 0) {
                lenByte
            } else {
                val count = lenByte and 0x7F
                if (count == 0 || count > 4 || i + count > end) break
                var acc = 0
                repeat(count) {
                    acc = (acc shl 8) or (bytes[i].toInt() and 0xFF)
                    i++
                }
                acc
            }
            if (length < 0 || i + length > end) break
            val valueBytes = bytes.copyOfRange(i, i + length)
            val valHex = HexCodec.encode(valueBytes)
            val ascii = valueBytes.takeIf { it.isNotEmpty() && it.all { b -> val u = b.toInt() and 0xFF; u in 0x20..0x7E } }
                ?.toString(Charsets.US_ASCII)
            val children = if (constructed && length > 0) {
                parseBerTlvBytes(valueBytes, 0, valueBytes.size, depth + 1, maxDepth)
            } else {
                emptyList()
            }
            nodes += TlvNode(
                tagHex = tagHex,
                tagName = COMMON_TLV_TAGS[tagHex],
                length = length,
                valueHex = valHex,
                asciiPreview = ascii,
                children = children,
            )
            i += length
        }
        return nodes
    }

    @Serializable
    data class MifareAccessDecodeResult(
        val isValid: Boolean,
        val summary: String,
        val block0Desc: String,
        val block1Desc: String,
        val block2Desc: String,
        val trailerDesc: String,
        val brickWarning: String? = null,
    )

    private fun dataBlockPerm(c1: Int, c2: Int, c3: Int): String = when ((c1 shl 2) or (c2 shl 1) or c3) {
        0 -> "Transport: R/W Key A|B, Inc/Dec/Rest A|B"
        1 -> "Value R/W A|B, Dec/Rest A|B (No Write)"
        2 -> "Read-only Key A|B"
        3 -> "Data R Key A|B, W Key B only"
        4 -> "Value R A|B, W/Inc/Dec/Rest Key B"
        5 -> "Read Key B only (No Write)"
        6 -> "Value R A|B, Dec/Rest A|B, W Key B"
        7 -> "LOCKED (Never R/W)"
        else -> "Unknown"
    }

    private fun trailerPerm(c1: Int, c2: Int, c3: Int): String = when ((c1 shl 2) or (c2 shl 1) or c3) {
        0 -> "KeyA: W=A | Access: R=A,W=never | KeyB: R/W=A"
        1 -> "KeyA: W=A | Access: R=A,W=A | KeyB: R/W=A (Transport)"
        2 -> "KeyA: never | Access: R=A,W=never | KeyB: R=A,W=never (LOCKED)"
        3 -> "KeyA: W=B | Access: R=A|B,W=B | KeyB: W=B"
        4 -> "KeyA: W=B | Access: R=A|B,W=never | KeyB: W=B"
        5 -> "KeyA: never | Access: R=A|B,W=B | KeyB: never"
        6 -> "KeyA: never | Access: R=A|B,W=never | KeyB: never (LOCKED)"
        7 -> "KeyA: never | Access: R=A|B,W=never | KeyB: never (LOCKED)"
        else -> "Unknown"
    }

    fun decodeMifareAccessBits(trailerHex: String): MifareAccessDecodeResult {
        val bytes = HexCodec.decodeOrNull(trailerHex)
            ?: return MifareAccessDecodeResult(false, "Invalid hex", "-", "-", "-", "-", "Invalid trailer hex.")
        val (b6, b7, b8) = when (bytes.size) {
            16 -> Triple(bytes[6].toInt() and 0xFF, bytes[7].toInt() and 0xFF, bytes[8].toInt() and 0xFF)
            3, 4 -> Triple(bytes[0].toInt() and 0xFF, bytes[1].toInt() and 0xFF, bytes[2].toInt() and 0xFF)
            else -> return MifareAccessDecodeResult(
                false,
                "Expected 16-byte trailer or 3-byte access bits",
                "-", "-", "-", "-",
                "Trailer must be 16 bytes (32 hex chars) or 3 bytes (6 hex chars).",
            )
        }
        val c1Inv = b6 and 0x0F
        val c2Inv = (b6 ushr 4) and 0x0F
        val c3Inv = b7 and 0x0F
        val c1 = (b7 ushr 4) and 0x0F
        val c2 = b8 and 0x0F
        val c3 = (b8 ushr 4) and 0x0F

        val valid = (c1Inv == (c1 xor 0x0F)) && (c2Inv == (c2 xor 0x0F)) && (c3Inv == (c3 xor 0x0F))
        if (!valid) {
            return MifareAccessDecodeResult(
                isValid = false,
                summary = "INVALID access bit complements!",
                block0Desc = "Invalid",
                block1Desc = "Invalid",
                block2Desc = "Invalid",
                trailerDesc = "Invalid",
                brickWarning = "CRITICAL: Writing inverted/mismatched access bits permanently BRICKS this sector!",
            )
        }
        fun bit(v: Int, idx: Int) = (v ushr idx) and 1
        val b0 = dataBlockPerm(bit(c1, 0), bit(c2, 0), bit(c3, 0))
        val b1 = dataBlockPerm(bit(c1, 1), bit(c2, 1), bit(c3, 1))
        val b2 = dataBlockPerm(bit(c1, 2), bit(c2, 2), bit(c3, 2))
        val trCode = (bit(c1, 3) shl 2) or (bit(c2, 3) shl 1) or bit(c3, 3)
        val tr = trailerPerm(bit(c1, 3), bit(c2, 3), bit(c3, 3))
        val brickWarn = if (trCode in listOf(2, 6, 7)) {
            "WARNING: Trailer locks access bit writes permanently — sector cannot be changed later."
        } else {
            null
        }
        return MifareAccessDecodeResult(
            isValid = true,
            summary = if (brickWarn == null) "Valid (${HexCodec.encode(byteArrayOf(b6.toByte(), b7.toByte(), b8.toByte()))})" else "Valid — LOCKED trailer",
            block0Desc = b0,
            block1Desc = b1,
            block2Desc = b2,
            trailerDesc = tr,
            brickWarning = brickWarn,
        )
    }

    @Serializable
    data class MifareValueBlockResult(
        val value: Int,
        val addressByte: Int,
        val isValid: Boolean,
    )

    fun decodeMifareValueBlock(blockHex: String): MifareValueBlockResult? {
        val b = HexCodec.decodeOrNull(blockHex) ?: return null
        if (b.size != 16) return null
        fun leInt(offset: Int): Int =
            (b[offset].toInt() and 0xFF) or
                ((b[offset + 1].toInt() and 0xFF) shl 8) or
                ((b[offset + 2].toInt() and 0xFF) shl 16) or
                ((b[offset + 3].toInt() and 0xFF) shl 24)
        val v1 = leInt(0)
        val vInv = leInt(4)
        val v2 = leInt(8)
        val addr = b[12].toInt() and 0xFF
        val addrInv = b[13].toInt() and 0xFF
        val addr2 = b[14].toInt() and 0xFF
        val addrInv2 = b[15].toInt() and 0xFF
        val ok = (v1 == v2) && (v1 == vInv.inv()) && (addr == addr2) && (addrInv == addrInv2) && (addr == (addrInv xor 0xFF))
        if (!ok) return null
        return MifareValueBlockResult(value = v1, addressByte = addr, isValid = true)
    }

    @Serializable
    data class NdefFrameInspection(
        val index: Int,
        val headerByteHex: String,
        val mb: Boolean,
        val me: Boolean,
        val cf: Boolean,
        val sr: Boolean,
        val il: Boolean,
        val tnf: Int,
        val typeLength: Int,
        val idLength: Int,
        val payloadLength: Int,
        val typeText: String,
        val offsetBytes: Int,
        val totalBytes: Int,
    )

    fun inspectNdefFrames(rawNdefHex: String): List<NdefFrameInspection> {
        val bytes = HexCodec.decodeOrNull(rawNdefHex) ?: return emptyList()
        val frames = mutableListOf<NdefFrameInspection>()
        var offset = 0
        var idx = 0
        while (offset < bytes.size) {
            val start = offset
            val header = bytes[offset++].toInt() and 0xFF
            val mb = (header and 0x80) != 0
            val me = (header and 0x40) != 0
            val cf = (header and 0x20) != 0
            val sr = (header and 0x10) != 0
            val il = (header and 0x08) != 0
            val tnf = header and 0x07

            if (offset >= bytes.size) break
            val typeLen = bytes[offset++].toInt() and 0xFF
            val payloadLen = if (sr) {
                if (offset >= bytes.size) break
                bytes[offset++].toInt() and 0xFF
            } else {
                if (offset + 4 > bytes.size) break
                val v = ((bytes[offset].toInt() and 0xFF) shl 24) or
                    ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
                    ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
                    (bytes[offset + 3].toInt() and 0xFF)
                offset += 4
                v
            }
            val idLen = if (il) {
                if (offset >= bytes.size) break
                bytes[offset++].toInt() and 0xFF
            } else 0

            if (payloadLen < 0 || offset + typeLen + idLen + payloadLen > bytes.size) break
            val typeBytes = bytes.copyOfRange(offset, offset + typeLen)
            val typeText = typeBytes.takeIf { it.isNotEmpty() && it.all { b -> val u = b.toInt() and 0xFF; u in 0x20..0x7E } }
                ?.toString(Charsets.US_ASCII)
                ?: HexCodec.encode(typeBytes)
            offset += typeLen + idLen + payloadLen
            frames += NdefFrameInspection(
                index = idx++,
                headerByteHex = "%02X".format(header),
                mb = mb,
                me = me,
                cf = cf,
                sr = sr,
                il = il,
                tnf = tnf,
                typeLength = typeLen,
                idLength = idLen,
                payloadLength = payloadLen,
                typeText = typeText,
                offsetBytes = start,
                totalBytes = offset - start,
            )
            if (me) break
        }
        return frames
    }

    @Serializable
    data class ChipFingerprintReport(
        val chipName: String,
        val family: String,
        val uidClass: String,
        val magicTagHint: String,
        val clonableOnStockAndroid: String,
        val hceSuitability: String,
        val notes: List<String>,
    )

    fun fingerprintChip(card: NfcCard): ChipFingerprintReport {
        val uidLenBytes = card.uidHex?.let { HexCodec.normalize(it).length / 2 } ?: 0
        val uidClass = when (uidLenBytes) {
            4 -> "4-byte (Single / Classic)"
            7 -> "7-byte (Double / NTAG or DESFire)"
            8 -> "8-byte (FeliCa IDm / ISO 15693)"
            10 -> "10-byte (Triple)"
            0 -> "Virtual / None"
            else -> "$uidLenBytes-byte"
        }
        val notes = mutableListOf<String>()
        val isClassic = NfcTechnology.MIFARE_CLASSIC in card.technologies
        val isUl = NfcTechnology.MIFARE_ULTRALIGHT in card.technologies
        val isIsoDep = NfcTechnology.ISO_DEP in card.technologies
        val isFelica = NfcTechnology.NFC_F in card.technologies
        val isEMoney = card.eMoney != null

        val magicHint = when {
            isClassic && uidLenBytes == 4 -> "Standard UID; Gen2/CUID blank accepts Block 0 write via stock Android"
            isUl -> "NTAG/Ultralight UID is factory read-only unless using a magic UID-writable blank"
            isFelica -> "FeliCa IDm is hardware-locked"
            else -> "Standard silicon / non-magic interface"
        }
        val clonable = when {
            isEMoney -> "NO — Protected by issuer SAM cryptography"
            isClassic -> "Partial (readable sectors → Gen2/CUID blank)"
            isUl || card.ndefRecords.isNotEmpty() -> "YES (NDEF / unlocked user pages)"
            isIsoDep -> "Metadata/NDEF only (no private keys)"
            else -> "Depends on tag writability"
        }
        val hceSuitability = when {
            isEMoney -> "NOT supported on stock Android HCE"
            isClassic && !isIsoDep -> "NOT supported (Crypto-1 / static UID)"
            card.virtualProfile != null -> "READY (Virtual HCE Card)"
            isIsoDep -> "Partial (ISO-DEP APDU by AID only)"
            else -> "NDEF Type-4 emulation possible via Virtual Card"
        }
        card.nfcA?.let { notes += "ATQA=${it.atqaHex} SAK=${it.sakHex}" }
        card.isoDep?.historicalBytesHex?.let { notes += "ATS/Hist=$it" }
        card.nfcF?.systemCodeHex?.let { notes += "FeliCa Sys=$it" }
        return ChipFingerprintReport(
            chipName = card.chipSummary?.chipName ?: "Unknown NFC Chip",
            family = card.chipSummary?.family ?: "Unknown",
            uidClass = uidClass,
            magicTagHint = magicHint,
            clonableOnStockAndroid = clonable,
            hceSuitability = hceSuitability,
            notes = notes,
        )
    }

    @Serializable
    data class VaultAuditIssue(
        val severity: String,
        val cardId: String?,
        val cardName: String,
        val title: String,
        val detail: String,
    )

    @Serializable
    data class VaultAuditReport(
        val issues: List<VaultAuditIssue>,
        val defaultKeyCardsCount: Int,
        val nearFullNdefCount: Int,
        val backupStaleDays: Int?,
    )

    private val FACTORY_DEFAULT_KEYS = setOf("FFFFFFFFFFFF", "A0A1A2A3A4A5", "D3F7D3F7D3F7", "000000000000")

    fun auditVault(
        cards: List<NfcCard>,
        lastBackupEpochMs: Long?,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): VaultAuditReport {
        val issues = mutableListOf<VaultAuditIssue>()
        var defaultKeyCards = 0
        var nearFull = 0

        for (card in cards) {
            if (card.archived) continue
            val mc = card.mifareClassic
            if (mc != null) {
                val usingDefault = mc.sectors.count { s ->
                    (s.authStatus != SectorAuthStatus.AUTH_FAILED && s.authStatus != SectorAuthStatus.NOT_ATTEMPTED) &&
                        (s.authenticatedKeyA?.uppercase() in FACTORY_DEFAULT_KEYS || s.authenticatedKeyB?.uppercase() in FACTORY_DEFAULT_KEYS)
                }
                if (usingDefault > 0) {
                    defaultKeyCards++
                    issues += VaultAuditIssue(
                        severity = "WARN",
                        cardId = card.id,
                        cardName = card.name,
                        title = "$usingDefault sector(s) use factory default keys",
                        detail = "Own tags using default keys can be read by any standard NFC reader.",
                    )
                }
            }
            val meta = card.ndefMetadata
            val rawBytes = card.rawNdefHex?.let { HexCodec.normalize(it).length / 2 } ?: 0
            if (meta != null && meta.maxSizeBytes > 0 && rawBytes > 0) {
                val ratio = rawBytes.toFloat() / meta.maxSizeBytes.toFloat()
                if (ratio >= 0.85f) {
                    nearFull++
                    issues += VaultAuditIssue(
                        severity = "INFO",
                        cardId = card.id,
                        cardName = card.name,
                        title = "NDEF memory ${(ratio * 100).toInt()}% full",
                        detail = "$rawBytes / ${meta.maxSizeBytes} bytes used.",
                    )
                }
            }
        }

        val staleDays = lastBackupEpochMs?.let { ((nowEpochMs - it) / 86_400_000L).toInt().coerceAtLeast(0) }
        if (cards.isNotEmpty() && (staleDays == null || staleDays >= 30)) {
            issues += VaultAuditIssue(
                severity = "INFO",
                cardId = null,
                cardName = "Vault Backup",
                title = if (staleDays == null) "No Vault bundle backup yet" else "Last backup was $staleDays days ago",
                detail = "Export an encrypted Vault bundle from Transfer Hub to keep your cards safe.",
            )
        }

        return VaultAuditReport(
            issues = issues,
            defaultKeyCardsCount = defaultKeyCards,
            nearFullNdefCount = nearFull,
            backupStaleDays = staleDays,
        )
    }

    fun formatHexAscii(hex: String, bytesPerLine: Int = 8): String {
        val bytes = HexCodec.decodeOrNull(hex) ?: return hex
        if (bytes.isEmpty()) return ""
        val sb = StringBuilder()
        var i = 0
        while (i < bytes.size) {
            val end = (i + bytesPerLine).coerceAtMost(bytes.size)
            val slice = bytes.copyOfRange(i, end)
            val hexPart = slice.joinToString(" ") { "%02X".format(it) }.padEnd(bytesPerLine * 3 - 1)
            val asciiPart = slice.map { b ->
                val u = b.toInt() and 0xFF
                if (u in 0x20..0x7E) u.toChar() else '.'
            }.joinToString("")
            sb.append("%02X: %s | %s".format(i, hexPart, asciiPart))
            if (end < bytes.size) sb.append('\n')
            i = end
        }
        return sb.toString()
    }

    fun parseMifareDic(content: String, nowEpochMs: Long = System.currentTimeMillis()): List<MifareKeyEntry> {
        val seen = linkedSetOf<String>()
        val entries = mutableListOf<MifareKeyEntry>()
        for (rawLine in content.lines()) {
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) continue
            val candidate = HexCodec.normalize(line)
            if (candidate.length == 12 && seen.add(candidate)) {
                entries += MifareKeyEntry(
                    keyHex = candidate,
                    label = "Imported .dic",
                    isBuiltIn = false,
                    addedAtEpochMs = nowEpochMs,
                )
            }
        }
        return entries
    }

    fun formatMifareDic(keys: List<MifareKeyEntry>): String = buildString {
        appendLine("# YanNFC Multi Tool MIFARE Classic Key Dictionary")
        keys.forEach { entry ->
            appendLine("${entry.keyHex} # ${entry.label}")
        }
    }.trimEnd()

    /**
     * Generates safe stock-Android `NfcA.transceive` commands for NTAG213/215/216
     * version inspection, read-counter checks, and reversible password protection.
     */
    object NtagConfigBuilder {
        fun getVersionCommandHex(): String = "60"
        fun readCounterCommandHex(): String = "3902"

        fun configStartPage(variant: MifareUltralightVariant): Int? = when (variant) {
            MifareUltralightVariant.NTAG_213 -> 41
            MifareUltralightVariant.NTAG_215 -> 131
            MifareUltralightVariant.NTAG_216 -> 227
            else -> null
        }

        fun buildPasswordProtectCommands(
            variant: MifareUltralightVariant,
            passwordHex4Bytes: String,
            packHex2Bytes: String,
            auth0StartPage: Int,
        ): List<String>? {
            val cfgBase = configStartPage(variant) ?: return null
            val pwd = HexCodec.normalize(passwordHex4Bytes)
            val pack = HexCodec.normalize(packHex2Bytes)
            if (pwd.length != 8 || pack.length != 4) return null
            val safeAuth0 = auth0StartPage.coerceIn(4, 255)
            // Write PWD (cfgBase+2), PACK (cfgBase+3), then AUTH0 (cfgBase byte 3)
            return listOf(
                "A2%02X%s".format(cfgBase + 2, pwd),
                "A2%02X%s0000".format(cfgBase + 3, pack),
                "A2%02X000000%02X".format(cfgBase, safeAuth0),
            )
        }
    }
}
