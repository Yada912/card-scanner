package io.github.yada912.cardscanner.model.hce

import io.github.yada912.cardscanner.model.ApduMatchMode
import io.github.yada912.cardscanner.model.ApduRule
import io.github.yada912.cardscanner.model.HceFile
import io.github.yada912.cardscanner.model.NdefRecordModel
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.VirtualCardMode
import io.github.yada912.cardscanner.model.VirtualCardProfile
import io.github.yada912.cardscanner.model.apdu.ApduCommand
import io.github.yada912.cardscanner.model.apdu.ApduResponse
import io.github.yada912.cardscanner.model.apdu.Iso7816Constants
import io.github.yada912.cardscanner.model.codec.CrcUtils
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.codec.NdefCodec
import io.github.yada912.cardscanner.model.export.CardExportCodec
import io.github.yada912.cardscanner.model.export.ExportFormat
import io.github.yada912.cardscanner.model.export.ExportOptions
import io.github.yada912.cardscanner.model.registry.AidRegistry
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.withLock

object PeerTransferProtocol {
    const val AID_HEX = AidRegistry.AID_CARD_SCANNER_PEER
    const val PROTOCOL_VERSION: Int = 0x01
    const val FLAG_GZIP_JSON: Int = 0x01
    const val CHUNK_SIZE_BYTES: Int = 200
    const val CLA_PEER: Int = 0x80
    const val INS_READ_CHUNK: Int = 0xB0

    fun buildReadChunkCommand(chunkIndex: Int): ByteArray = byteArrayOf(
        CLA_PEER.toByte(),
        INS_READ_CHUNK.toByte(),
        ((chunkIndex ushr 8) and 0xFF).toByte(),
        (chunkIndex and 0xFF).toByte(),
        0x00,
    )

    fun compressPayload(bytes: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(bytes) }
        return baos.toByteArray()
    }

    fun decompressPayload(bytes: ByteArray): ByteArray {
        GZIPInputStream(ByteArrayInputStream(bytes)).use { return it.readBytes() }
    }

    data class SelectMetadata(
        val version: Int,
        val isGzipped: Boolean,
        val totalLength: Int,
        val sha256: ByteArray,
    )

    fun parseSelectMetadata(data: ByteArray): SelectMetadata? {
        if (data.size < 38) return null
        val version = data[0].toInt() and 0xFF
        val flags = data[1].toInt() and 0xFF
        val totalLen = HexCodec.bigEndianBytesToInt(data, 2, 4)
        val sha256 = data.copyOfRange(6, 38)
        return SelectMetadata(
            version = version,
            isGzipped = (flags and FLAG_GZIP_JSON) != 0,
            totalLength = totalLen,
            sha256 = sha256,
        )
    }
}

data class HceProcessResult(
    val responseBytes: ByteArray,
    val statusWordHex: String,
    val matchedRuleName: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HceProcessResult) return false
        return responseBytes.contentEquals(other.responseBytes) &&
            statusWordHex == other.statusWordHex &&
            matchedRuleName == other.matchedRuleName
    }

    override fun hashCode(): Int = 31 * responseBytes.contentHashCode() + statusWordHex.hashCode()
}

/**
 * Pure Kotlin thread-safe HCE APDU state machine supporting:
 * 1. NFC Forum Type 4 Tag NDEF (AID D2760000850101, CC E103, NDEF E104, optional UPDATE BINARY)
 * 2. Custom ISO-DEP AID + APDU rule replay (EXACT, PREFIX, MASK_HEX with ?? wildcards) + HCE files
 * 3. CardScanner Peer-Transfer (AID F04341524453434E) streaming chunked gzipped card JSON
 */
class VirtualCardEngine(
    val card: NfcCard,
    private val onNdefUpdated: ((newRawNdefBytes: ByteArray, newRecords: List<NdefRecordModel>) -> Unit)? = null,
) {
    private val lock = ReentrantLock()

    private val profile: VirtualCardProfile = card.virtualProfile ?: defaultProfileFor(card)
    private val registeredAids: Set<String> = buildSet {
        profile.aids.forEach { add(HexCodec.normalize(it)) }
        if (profile.emulateType4Ndef || profile.mode == VirtualCardMode.TYPE4_NDEF_TAG ||
            profile.mode == VirtualCardMode.HYBRID_NDEF_AND_APDU
        ) {
            add(AidRegistry.AID_NDEF_TYPE4)
            add(AidRegistry.AID_NDEF_TYPE4_V1)
        }
        if (profile.mode == VirtualCardMode.PEER_TRANSFER) {
            add(PeerTransferProtocol.AID_HEX)
        }
    }

    private enum class SelectedSubsystem {
        NONE,
        TYPE4_NDEF,
        CUSTOM_APP,
        PEER_TRANSFER,
    }

    private var selectedSubsystem: SelectedSubsystem = SelectedSubsystem.NONE
    private var selectedAidHex: String? = null
    private var selectedFileIdHex: String? = null

    // Type 4 NDEF state
    private val ccFileBytes: ByteArray
    private var ndefFileBytes: ByteArray

    // Custom virtual files
    private val customFiles: Map<String, ByteArray> = profile.files.associate { file ->
        HexCodec.normalize(file.fileIdHex) to (HexCodec.decodeOrNull(file.contentHex) ?: ByteArray(0))
    }

    private val sortedRules: List<ApduRule> = profile.apduRules.sortedBy { it.priority }

    // Peer transfer compressed card payload (lazy built if PEER_TRANSFER or always available if selected)
    private val peerPayloadBytes: ByteArray by lazy {
        val artifact = CardExportCodec.exportCard(
            card = card,
            format = ExportFormat.CARD_JSON_V1,
            options = ExportOptions(prettyPrint = false),
        )
        PeerTransferProtocol.compressPayload(artifact.bytes)
    }

    init {
        val initialNdef = when {
            !card.rawNdefHex.isNullOrBlank() -> HexCodec.decodeOrNull(card.rawNdefHex) ?: ByteArray(0)
            card.ndefRecords.isNotEmpty() -> runCatching { NdefCodec.encode(card.ndefRecords) }.getOrDefault(ByteArray(0))
            else -> ByteArray(0)
        }
        val maxNdefBodySize = maxOf(4090, initialNdef.size + 64)
        val bufferSize = if (profile.allowRemoteNdefWrite) maxNdefBodySize + 2 else maxOf(2 + initialNdef.size, 2)
        ndefFileBytes = ByteArray(bufferSize)
        val nlenBytes = HexCodec.shortToBigEndianBytes(initialNdef.size)
        ndefFileBytes[0] = nlenBytes[0]
        ndefFileBytes[1] = nlenBytes[1]
        initialNdef.copyInto(ndefFileBytes, destinationOffset = 2)

        val maxNdefFileHex = HexCodec.shortToBigEndianBytes(maxNdefBodySize)
        val writeAccessByte: Byte = if (profile.allowRemoteNdefWrite) 0x00 else 0xFF.toByte()
        ccFileBytes = byteArrayOf(
            0x00, 0x0F, // CCLEN = 15
            0x20,       // Mapping version 2.0
            0x00, 0xFF.toByte(), // MLe = 255
            0x00, 0xFF.toByte(), // MLc = 255
            0x04, 0x06, // NDEF File Control TLV (T=04, L=06)
            0xE1.toByte(), 0x04, // File ID E104
            maxNdefFileHex[0], maxNdefFileHex[1], // Max NDEF size
            0x00,       // Read access: unrestricted
            writeAccessByte,
        )
    }

    fun onDeactivated(@Suppress("UNUSED_PARAMETER") reason: Int) {
        lock.withLock {
            selectedSubsystem = SelectedSubsystem.NONE
            selectedAidHex = null
            selectedFileIdHex = null
        }
    }

    fun processCommandApdu(commandApdu: ByteArray): HceProcessResult = lock.withLock {
        val cmd = ApduCommand.parse(commandApdu)
            ?: return HceProcessResult(
                responseBytes = ApduResponse.status(Iso7816Constants.SW_WRONG_LENGTH),
                statusWordHex = "6700",
                matchedRuleName = "malformed_apdu",
            )

        // 1. Always allow explicit SELECT AID first
        if (cmd.isSelectAid()) {
            return handleSelectAid(cmd)
        }

        // 2. Peer-transfer read chunk command
        if (selectedSubsystem == SelectedSubsystem.PEER_TRANSFER &&
            cmd.cla == PeerTransferProtocol.CLA_PEER &&
            cmd.ins == PeerTransferProtocol.INS_READ_CHUNK
        ) {
            return handlePeerReadChunk(cmd)
        }

        // 3. Evaluate custom APDU replay rules if present (allows rules to override or handle custom APDUs)
        val normalizedCmdHex = HexCodec.encode(commandApdu)
        for (rule in sortedRules) {
            if (matchesRule(normalizedCmdHex, rule)) {
                val payload = HexCodec.decodeOrNull(rule.responseHex) ?: ByteArray(0)
                val sw = HexCodec.decodeOrNull(rule.statusWordHex)
                    ?.takeIf { it.size == 2 }
                    ?: ApduResponse.status(Iso7816Constants.SW_OK)
                val full = payload + sw
                return HceProcessResult(
                    responseBytes = full,
                    statusWordHex = HexCodec.encode(sw),
                    matchedRuleName = rule.name.ifBlank { "rule:${rule.id}" },
                )
            }
        }

        // 4. Type 4 NDEF handling
        if (selectedSubsystem == SelectedSubsystem.TYPE4_NDEF) {
            return handleType4Command(cmd)
        }

        // 5. Custom virtual ISO 7816 file handling (SELECT FILE + READ BINARY)
        if (selectedSubsystem == SelectedSubsystem.CUSTOM_APP) {
            if (cmd.isSelectFile()) {
                val fid = HexCodec.encode(cmd.data)
                return if (customFiles.containsKey(fid)) {
                    selectedFileIdHex = fid
                    wrapOk(ByteArray(0), "custom_select_file:$fid")
                } else {
                    wrapStatus(Iso7816Constants.SW_FILE_OR_APP_NOT_FOUND, "custom_file_not_found:$fid")
                }
            }
            if (cmd.cla == 0x00 && cmd.ins == Iso7816Constants.INS_READ_BINARY) {
                val fid = selectedFileIdHex
                    ?: return wrapStatus(Iso7816Constants.SW_CONDITIONS_NOT_SATISFIED, "no_file_selected")
                val file = customFiles[fid]
                    ?: return wrapStatus(Iso7816Constants.SW_FILE_OR_APP_NOT_FOUND, "file_missing")
                return readFromFile(file, cmd, "custom_read_binary:$fid")
            }
        }

        return wrapStatus(Iso7816Constants.SW_INS_NOT_SUPPORTED, "unmatched_apdu")
    }

    private fun handleSelectAid(cmd: ApduCommand): HceProcessResult {
        val aidHex = HexCodec.encode(cmd.data)
        selectedFileIdHex = null

        if (aidHex == PeerTransferProtocol.AID_HEX &&
            (profile.mode == VirtualCardMode.PEER_TRANSFER || registeredAids.contains(aidHex))
        ) {
            selectedSubsystem = SelectedSubsystem.PEER_TRANSFER
            selectedAidHex = aidHex
            val payload = peerPayloadBytes
            val sha = CrcUtils.sha256(payload)
            val meta = ByteArray(38)
            meta[0] = PeerTransferProtocol.PROTOCOL_VERSION.toByte()
            meta[1] = PeerTransferProtocol.FLAG_GZIP_JSON.toByte()
            HexCodec.intToBigEndianBytes(payload.size).copyInto(meta, destinationOffset = 2)
            sha.copyInto(meta, destinationOffset = 6)
            return wrapOk(meta, "peer_transfer_select")
        }

        if ((aidHex == AidRegistry.AID_NDEF_TYPE4 || aidHex == AidRegistry.AID_NDEF_TYPE4_V1) &&
            (profile.emulateType4Ndef || profile.mode == VirtualCardMode.TYPE4_NDEF_TAG ||
                profile.mode == VirtualCardMode.HYBRID_NDEF_AND_APDU)
        ) {
            selectedSubsystem = SelectedSubsystem.TYPE4_NDEF
            selectedAidHex = aidHex
            return wrapOk(ByteArray(0), "type4_ndef_select_aid")
        }

        // Also check if a custom APDU rule explicitly handles this SELECT AID
        val normalizedCmdHex = HexCodec.encode(cmd.toBytes())
        for (rule in sortedRules) {
            if (matchesRule(normalizedCmdHex, rule)) {
                selectedSubsystem = SelectedSubsystem.CUSTOM_APP
                selectedAidHex = aidHex
                val payload = HexCodec.decodeOrNull(rule.responseHex) ?: ByteArray(0)
                val sw = HexCodec.decodeOrNull(rule.statusWordHex)
                    ?.takeIf { it.size == 2 }
                    ?: ApduResponse.status(Iso7816Constants.SW_OK)
                return HceProcessResult(
                    responseBytes = payload + sw,
                    statusWordHex = HexCodec.encode(sw),
                    matchedRuleName = rule.name.ifBlank { "select_rule:${rule.id}" },
                )
            }
        }

        if (aidHex in registeredAids) {
            selectedSubsystem = SelectedSubsystem.CUSTOM_APP
            selectedAidHex = aidHex
            val resp = HexCodec.decodeOrNull(profile.defaultSelectResponseHex)
            return if (resp != null && resp.size >= 2) {
                val swHex = "%02X%02X".format(resp[resp.size - 2].toInt() and 0xFF, resp[resp.size - 1].toInt() and 0xFF)
                HceProcessResult(resp, swHex, "select_registered_aid:$aidHex")
            } else {
                wrapOk(ByteArray(0), "select_registered_aid:$aidHex")
            }
        }

        selectedSubsystem = SelectedSubsystem.NONE
        selectedAidHex = null
        return wrapStatus(Iso7816Constants.SW_FILE_OR_APP_NOT_FOUND, "aid_not_found:$aidHex")
    }

    private fun handlePeerReadChunk(cmd: ApduCommand): HceProcessResult {
        val chunkIndex = ((cmd.p1 and 0xFF) shl 8) or (cmd.p2 and 0xFF)
        val payload = peerPayloadBytes
        val offset = chunkIndex * PeerTransferProtocol.CHUNK_SIZE_BYTES
        if (offset < 0 || offset >= payload.size) {
            return wrapStatus(Iso7816Constants.SW_INCORRECT_P1_P2, "peer_chunk_oob:$chunkIndex")
        }
        val end = minOf(offset + PeerTransferProtocol.CHUNK_SIZE_BYTES, payload.size)
        return wrapOk(payload.copyOfRange(offset, end), "peer_chunk:$chunkIndex")
    }

    private fun handleType4Command(cmd: ApduCommand): HceProcessResult {
        if (cmd.isSelectFile()) {
            val fid = HexCodec.encode(cmd.data)
            return when (fid) {
                "E103" -> {
                    selectedFileIdHex = "E103"
                    wrapOk(ByteArray(0), "type4_select_cc")
                }
                "E104" -> {
                    selectedFileIdHex = "E104"
                    wrapOk(ByteArray(0), "type4_select_ndef")
                }
                else -> wrapStatus(Iso7816Constants.SW_FILE_OR_APP_NOT_FOUND, "type4_file_not_found:$fid")
            }
        }

        if (cmd.cla == 0x00 && cmd.ins == Iso7816Constants.INS_READ_BINARY) {
            val fileBytes = when (selectedFileIdHex) {
                "E103" -> ccFileBytes
                "E104" -> ndefFileBytes
                else -> return wrapStatus(Iso7816Constants.SW_CONDITIONS_NOT_SATISFIED, "type4_no_file_selected")
            }
            return readFromFile(fileBytes, cmd, "type4_read_${selectedFileIdHex}")
        }

        if (cmd.cla == 0x00 && cmd.ins == Iso7816Constants.INS_UPDATE_BINARY) {
            if (selectedFileIdHex != "E104") {
                return wrapStatus(Iso7816Constants.SW_SECURITY_STATUS_NOT_SATISFIED, "type4_write_denied_file")
            }
            if (!profile.allowRemoteNdefWrite) {
                return wrapStatus(Iso7816Constants.SW_SECURITY_STATUS_NOT_SATISFIED, "type4_write_read_only")
            }
            val offset = ((cmd.p1 and 0x7F) shl 8) or (cmd.p2 and 0xFF)
            val data = cmd.data
            if (offset < 0 || offset + data.size > ndefFileBytes.size) {
                return wrapStatus(Iso7816Constants.SW_INCORRECT_P1_P2, "type4_write_oob")
            }
            data.copyInto(ndefFileBytes, destinationOffset = offset)

            val nlen = HexCodec.bigEndianBytesToInt(ndefFileBytes, 0, 2)
            if (offset == 0 && nlen > 0 && 2 + nlen <= ndefFileBytes.size) {
                val newNdefBytes = ndefFileBytes.copyOfRange(2, 2 + nlen)
                val decoded = runCatching { NdefCodec.decode(newNdefBytes) }.getOrNull()
                if (decoded != null) {
                    onNdefUpdated?.invoke(newNdefBytes, decoded)
                }
            }
            return wrapOk(ByteArray(0), "type4_update_binary")
        }

        return wrapStatus(Iso7816Constants.SW_INS_NOT_SUPPORTED, "type4_unsupported_ins")
    }

    private fun readFromFile(fileBytes: ByteArray, cmd: ApduCommand, ruleName: String): HceProcessResult {
        val offset = ((cmd.p1 and 0x7F) shl 8) or (cmd.p2 and 0xFF)
        if (offset < 0 || offset > fileBytes.size) {
            return wrapStatus(Iso7816Constants.SW_INCORRECT_P1_P2, "${ruleName}_oob")
        }
        val requested = cmd.le ?: (fileBytes.size - offset)
        val end = minOf(fileBytes.size, offset + requested)
        val slice = fileBytes.copyOfRange(offset, end)
        return wrapOk(slice, ruleName)
    }

    private fun matchesRule(normalizedCmdHex: String, rule: ApduRule): Boolean {
        val pattern = HexCodec.normalize(rule.matchHex)
        if (pattern.isEmpty()) return false
        return when (rule.matchMode) {
            ApduMatchMode.EXACT -> normalizedCmdHex == pattern
            ApduMatchMode.PREFIX -> normalizedCmdHex.startsWith(pattern)
            ApduMatchMode.MASK_HEX -> {
                if (normalizedCmdHex.length != pattern.length) return false
                for (i in pattern.indices) {
                    val p = pattern[i]
                    if (p != '?' && p != '*' && p != normalizedCmdHex[i]) return false
                }
                true
            }
        }
    }

    private fun wrapOk(data: ByteArray, ruleName: String): HceProcessResult =
        HceProcessResult(
            responseBytes = ApduResponse.ok(data),
            statusWordHex = "9000",
            matchedRuleName = ruleName,
        )

    private fun wrapStatus(sw: Int, ruleName: String): HceProcessResult {
        val bytes = ApduResponse.status(sw)
        return HceProcessResult(
            responseBytes = bytes,
            statusWordHex = "%04X".format(sw and 0xFFFF),
            matchedRuleName = ruleName,
        )
    }

    companion object {
        fun defaultProfileFor(card: NfcCard): VirtualCardProfile {
            val aids = buildSet {
                if (card.ndefRecords.isNotEmpty() || !card.rawNdefHex.isNullOrBlank()) {
                    add(AidRegistry.AID_NDEF_TYPE4)
                }
                card.isoDep?.detectedAids?.forEach { detected ->
                    val norm = HexCodec.normalize(detected.aidHex)
                    if (norm.length in 10..32) add(norm)
                }
                if (isEmpty()) add(AidRegistry.AID_NDEF_TYPE4)
            }.toList()

            val rules = card.isoDep?.apduTranscript.orEmpty()
                .filter { it.commandHex.isNotBlank() && it.statusWord == "9000" }
                .mapIndexed { idx, exchange ->
                    ApduRule(
                        id = "replay_$idx",
                        name = exchange.label ?: "Recorded APDU #$idx",
                        matchMode = ApduMatchMode.EXACT,
                        matchHex = HexCodec.normalize(exchange.commandHex),
                        responseHex = HexCodec.normalize(exchange.responseHex),
                        statusWordHex = HexCodec.normalize(exchange.statusWord),
                        priority = idx,
                    )
                }

            val hasNdef = card.ndefRecords.isNotEmpty() || !card.rawNdefHex.isNullOrBlank()
            val mode = when {
                hasNdef && rules.isNotEmpty() -> VirtualCardMode.HYBRID_NDEF_AND_APDU
                rules.isNotEmpty() -> VirtualCardMode.ISO_DEP_REPLAY
                else -> VirtualCardMode.TYPE4_NDEF_TAG
            }

            return VirtualCardProfile(
                mode = mode,
                aids = aids,
                emulateType4Ndef = hasNdef || mode == VirtualCardMode.TYPE4_NDEF_TAG,
                allowRemoteNdefWrite = false,
                apduRules = rules,
            )
        }
    }
}
