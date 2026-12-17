package io.github.yada912.cardscanner.system.nfc

import android.nfc.NdefMessage
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareClassic
import android.nfc.tech.MifareUltralight
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.nfc.tech.NfcA
import android.nfc.tech.NfcB
import android.nfc.tech.NfcF
import android.nfc.tech.NfcV
import io.github.yada912.cardscanner.model.ApduExchange
import io.github.yada912.cardscanner.model.ErrorCode
import io.github.yada912.cardscanner.model.MifareBlock
import io.github.yada912.cardscanner.model.MifarePage
import io.github.yada912.cardscanner.model.NdefRecordModel
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.RawBlock
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.WriteDryRunReport
import io.github.yada912.cardscanner.model.WriteMode
import io.github.yada912.cardscanner.model.WriteRequest
import io.github.yada912.cardscanner.model.WriteResult
import io.github.yada912.cardscanner.model.apdu.ApduCommand
import io.github.yada912.cardscanner.model.apdu.ApduResponse
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.codec.NdefCodec
import io.github.yada912.cardscanner.model.codec.NdefPayloadBuilder
import io.github.yada912.cardscanner.model.registry.AidRegistry
import io.github.yada912.cardscanner.model.validation.CardValidator
import java.io.ByteArrayOutputStream

/**
 * Multi-technology NFC writer with pre-flight dry-run validation, safety guards
 * (MIFARE access bits, Block 0, Ultralight system pages, irreversible read-only confirmation),
 * and post-write read-back verification.
 */
class TagWriterEngine {

    fun dryRunCheck(
        tag: Tag,
        request: WriteRequest,
        sourceCard: NfcCard? = null,
    ): SystemResult<WriteDryRunReport> {
        val uidHex = tag.id?.let { HexCodec.encode(it) }?.ifEmpty { null }
        val techs = tag.techList.mapNotNull { NfcTechnology.fromAndroidClassName(it) }
        val warnings = mutableListOf<String>()
        val blockers = mutableListOf<String>()
        var requiredBytes: Int? = null
        var availableBytes: Int? = null

        when (request.mode) {
            WriteMode.NDEF_FROM_CARD_OR_RECORDS, WriteMode.ERASE_NDEF_BLANK -> {
                val ndefBytes = resolveNdefBytes(request, sourceCard)
                if (ndefBytes == null) {
                    blockers += "No NDEF records or source card NDEF payload supplied."
                } else {
                    requiredBytes = ndefBytes.size
                    val ndef = Ndef.get(tag)
                    val formatable = NdefFormatable.get(tag)
                    val isoDep = IsoDep.get(tag)
                    when {
                        ndef != null -> {
                            availableBytes = ndef.maxSize
                            if (!ndef.isWritable) blockers += "Target NDEF tag is read-only."
                            if (ndefBytes.size > ndef.maxSize) {
                                blockers += "NDEF payload (${ndefBytes.size}B) exceeds tag capacity (${ndef.maxSize}B)."
                            }
                        }
                        formatable != null -> {
                            if (!request.options.formatIfNdefFormatable) {
                                blockers += "Tag is NdefFormatable; enable formatIfNdefFormatable to format it."
                            } else {
                                warnings += "Tag will be formatted as NDEF before writing."
                            }
                        }
                        isoDep != null -> {
                            warnings += "Tag lacks Android Ndef tech; will attempt Type 4 NDEF APDU write."
                        }
                        else -> blockers += "Target tag does not support NDEF or Type 4 ISO-DEP."
                    }
                }
            }

            WriteMode.MAKE_NDEF_READ_ONLY -> {
                if (!request.options.confirmIrreversibleReadOnly) {
                    blockers += "confirmIrreversibleReadOnly must be true to permanently lock a tag."
                }
                val ndef = Ndef.get(tag)
                if (ndef == null) {
                    blockers += "Target tag does not expose Android Ndef tech."
                } else if (!ndef.canMakeReadOnly()) {
                    blockers += "Target tag does not support permanent read-only locking."
                } else {
                    warnings += "Making a tag read-only is permanent and cannot be undone."
                }
            }

            WriteMode.MIFARE_ULTRALIGHT_PAGES -> {
                if (MifareUltralight.get(tag) == null) {
                    blockers += "Target tag does not support MifareUltralight."
                }
                val pages = resolveUltralightPages(request, sourceCard)
                if (pages.isEmpty()) blockers += "No Ultralight/NTAG pages specified."
                for (p in pages) {
                    CardValidator.validateUltralightPageWrite(
                        pageIndex = p.index,
                        dataHex = p.dataHex,
                        allowSystemPageWrite = request.options.allowSystemPageWrite,
                    )?.let { blockers += "Page ${p.index}: $it" }
                }
            }

            WriteMode.MIFARE_CLASSIC_BLOCKS -> {
                if (MifareClassic.get(tag) == null) {
                    blockers += "Target tag does not support MifareClassic."
                }
                val blocks = resolveMifareBlocks(request, sourceCard)
                if (blocks.isEmpty()) blockers += "No MIFARE Classic blocks specified."
                for (b in blocks) {
                    CardValidator.validateMifareBlockWrite(
                        blockIndex = b.absoluteIndex,
                        dataHex = b.dataHex,
                        allowTrailer = request.options.allowSectorTrailerWrite,
                        allowBlock0 = request.options.allowBlock0Write,
                    )?.let { blockers += "Block ${b.absoluteIndex}: $it" }
                }
            }

            WriteMode.NFC_V_BLOCKS -> {
                if (NfcV.get(tag) == null) blockers += "Target tag does not support ISO 15693 (NfcV)."
                val blocks = resolveNfcVBlocks(request, sourceCard)
                if (blocks.isEmpty()) blockers += "No NFC-V blocks specified."
                for (b in blocks) {
                    if (HexCodec.decodeOrNull(b.dataHex)?.isEmpty() != false) {
                        blockers += "Block ${b.index} has invalid hex data."
                    }
                }
            }

            WriteMode.ISO_DEP_APDU_SEQUENCE, WriteMode.RAW_TECH_TRANSCEIVE_SEQUENCE -> {
                val targetTech = if (request.mode == WriteMode.ISO_DEP_APDU_SEQUENCE) {
                    NfcTechnology.ISO_DEP
                } else {
                    request.rawTechnology
                }
                if (targetTech !in techs) {
                    blockers += "Target tag does not expose ${targetTech.name}."
                }
                if (request.rawCommandsHex.isEmpty()) {
                    blockers += "No raw hex commands supplied."
                }
                for ((idx, hex) in request.rawCommandsHex.withIndex()) {
                    if (!HexCodec.isValidHex(hex) || HexCodec.normalize(hex).isEmpty()) {
                        blockers += "Command #$idx is not valid hex."
                    }
                }
            }
        }

        return SystemResult.success(
            WriteDryRunReport(
                isCompatible = blockers.isEmpty(),
                targetUidHex = uidHex,
                targetTechnologies = techs,
                requiredBytes = requiredBytes,
                availableBytes = availableBytes,
                warnings = warnings,
                blockingIssues = blockers,
            ),
        )
    }

    fun writeTag(
        tag: Tag,
        request: WriteRequest,
        sourceCard: NfcCard? = null,
        mifareKeyDictHex: List<String> = emptyList(),
    ): SystemResult<WriteResult> {
        val startMs = System.currentTimeMillis()
        val dryRun = dryRunCheck(tag, request, sourceCard).getOrNull()!!
        if (!dryRun.isCompatible) {
            val firstBlocker = dryRun.blockingIssues.firstOrNull() ?: "Write preflight failed"
            val code = when {
                firstBlocker.contains("read-only", ignoreCase = true) -> ErrorCode.TAG_READ_ONLY
                firstBlocker.contains("capacity", ignoreCase = true) -> ErrorCode.TAG_CAPACITY_EXCEEDED
                firstBlocker.contains("confirmIrreversible", ignoreCase = true) ||
                    firstBlocker.contains("override", ignoreCase = true) ||
                    firstBlocker.contains("trailer", ignoreCase = true) -> ErrorCode.UNSAFE_OPERATION_BLOCKED
                else -> ErrorCode.VALIDATION_FAILED
            }
            return SystemResult.failure(code, firstBlocker)
        }

        return try {
            when (request.mode) {
                WriteMode.NDEF_FROM_CARD_OR_RECORDS -> writeNdef(tag, request, sourceCard, startMs, dryRun.warnings)
                WriteMode.ERASE_NDEF_BLANK -> writeNdef(
                    tag,
                    request.copy(ndefRecords = listOf(NdefPayloadBuilder.empty())),
                    sourceCard = null,
                    startMs = startMs,
                    warnings = dryRun.warnings,
                )
                WriteMode.MAKE_NDEF_READ_ONLY -> makeReadOnly(tag, startMs, dryRun.warnings)
                WriteMode.MIFARE_ULTRALIGHT_PAGES -> writeUltralightPages(tag, request, sourceCard, startMs, dryRun.warnings)
                WriteMode.MIFARE_CLASSIC_BLOCKS -> writeMifareClassicBlocks(tag, request, sourceCard, mifareKeyDictHex, startMs, dryRun.warnings)
                WriteMode.NFC_V_BLOCKS -> writeNfcVBlocks(tag, request, sourceCard, startMs, dryRun.warnings)
                WriteMode.ISO_DEP_APDU_SEQUENCE -> writeRawSequence(tag, NfcTechnology.ISO_DEP, request.rawCommandsHex, startMs, dryRun.warnings)
                WriteMode.RAW_TECH_TRANSCEIVE_SEQUENCE -> writeRawSequence(tag, request.rawTechnology, request.rawCommandsHex, startMs, dryRun.warnings)
            }
        } catch (e: Exception) {
            SystemResult.failure(
                ErrorCode.TAG_LOST,
                "NFC write failed: ${e.message ?: e::class.java.simpleName}",
                e.message,
            )
        }
    }

    private fun writeNdef(
        tag: Tag,
        request: WriteRequest,
        sourceCard: NfcCard?,
        startMs: Long,
        warnings: List<String>,
    ): SystemResult<WriteResult> {
        val uidHex = tag.id?.let { HexCodec.encode(it) }?.ifEmpty { null }
        val ndefBytes = resolveNdefBytes(request, sourceCard)
            ?: return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Empty NDEF payload")
        val msg = NdefMessage(ndefBytes)

        val ndef = Ndef.get(tag)
        if (ndef != null) {
            ndef.connect()
            try {
                if (!ndef.isWritable) return SystemResult.failure(ErrorCode.TAG_READ_ONLY, "Tag is read-only")
                if (ndefBytes.size > ndef.maxSize) {
                    return SystemResult.failure(ErrorCode.TAG_CAPACITY_EXCEEDED, "Payload exceeds tag maxSize ${ndef.maxSize}")
                }
                ndef.writeNdefMessage(msg)
                var verified = false
                if (request.options.verifyAfterWrite) {
                    val readBack = ndef.ndefMessage?.toByteArray()
                    verified = readBack != null && readBack.contentEquals(ndefBytes)
                }
                return SystemResult.success(
                    WriteResult(
                        targetUidHex = uidHex,
                        mode = request.mode,
                        bytesOrBlocksWritten = ndefBytes.size,
                        verified = verified,
                        warnings = warnings,
                        durationMs = System.currentTimeMillis() - startMs,
                    ),
                )
            } finally {
                runCatching { ndef.close() }
            }
        }

        val formatable = NdefFormatable.get(tag)
        if (formatable != null) {
            formatable.connect()
            try {
                formatable.format(msg)
                return SystemResult.success(
                    WriteResult(
                        targetUidHex = uidHex,
                        mode = request.mode,
                        bytesOrBlocksWritten = ndefBytes.size,
                        verified = false,
                        warnings = warnings,
                        durationMs = System.currentTimeMillis() - startMs,
                    ),
                )
            } finally {
                runCatching { formatable.close() }
            }
        }

        val isoDep = IsoDep.get(tag)
            ?: return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Tag does not support NDEF")

        return writeType4NdefOverIsoDep(isoDep, uidHex, request.mode, ndefBytes, request.options.verifyAfterWrite, startMs, warnings)
    }

    private fun writeType4NdefOverIsoDep(
        isoDep: IsoDep,
        uidHex: String?,
        mode: WriteMode,
        ndefBytes: ByteArray,
        verify: Boolean,
        startMs: Long,
        warnings: List<String>,
    ): SystemResult<WriteResult> {
        val transcript = mutableListOf<ApduExchange>()
        isoDep.connect()
        isoDep.timeout = 4000
        try {
            fun tx(cmd: ApduCommand, label: String): ApduResponse {
                val raw = cmd.toBytes()
                val resBytes = isoDep.transceive(raw)
                val parsed = ApduResponse.parse(resBytes)
                    ?: throw IllegalStateException("Malformed APDU response")
                transcript += ApduExchange(HexCodec.encode(raw), HexCodec.encode(parsed.data), parsed.statusWordHex, label = label)
                if (!parsed.isSuccess) throw IllegalStateException("$label failed with SW=${parsed.statusWordHex}")
                return parsed
            }

            tx(ApduCommand.selectAid(HexCodec.decode(AidRegistry.AID_NDEF_TYPE4)), "SELECT NDEF AID")
            tx(ApduCommand.selectFile(HexCodec.decode("E104")), "SELECT NDEF FILE")
            tx(ApduCommand.updateBinary(0, byteArrayOf(0x00, 0x00)), "CLEAR NLEN")

            var offset = 0
            while (offset < ndefBytes.size) {
                val end = minOf(offset + 200, ndefBytes.size)
                val chunk = ndefBytes.copyOfRange(offset, end)
                tx(ApduCommand.updateBinary(2 + offset, chunk), "UPDATE BINARY @$offset")
                offset = end
            }
            tx(ApduCommand.updateBinary(0, HexCodec.shortToBigEndianBytes(ndefBytes.size)), "COMMIT NLEN")

            var verified = false
            if (verify) {
                val readOut = ByteArrayOutputStream(ndefBytes.size)
                var readOff = 2
                while (readOut.size() < ndefBytes.size) {
                    val len = minOf(200, ndefBytes.size - readOut.size())
                    val r = tx(ApduCommand.readBinary(readOff, len), "VERIFY READ @$readOff")
                    if (r.data.isEmpty()) break
                    readOut.write(r.data)
                    readOff += r.data.size
                }
                verified = readOut.toByteArray().contentEquals(ndefBytes)
            }

            return SystemResult.success(
                WriteResult(
                    targetUidHex = uidHex,
                    mode = mode,
                    bytesOrBlocksWritten = ndefBytes.size,
                    verified = verified,
                    commandTranscript = transcript,
                    warnings = warnings,
                    durationMs = System.currentTimeMillis() - startMs,
                ),
            )
        } finally {
            runCatching { isoDep.close() }
        }
    }

    private fun makeReadOnly(tag: Tag, startMs: Long, warnings: List<String>): SystemResult<WriteResult> {
        val uidHex = tag.id?.let { HexCodec.encode(it) }?.ifEmpty { null }
        val ndef = Ndef.get(tag)
            ?: return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Tag does not support Ndef")
        ndef.connect()
        try {
            if (!ndef.canMakeReadOnly()) {
                return SystemResult.failure(ErrorCode.UNSAFE_OPERATION_BLOCKED, "Tag cannot be made read-only")
            }
            val locked = ndef.makeReadOnly()
            return if (locked) {
                SystemResult.success(
                    WriteResult(
                        targetUidHex = uidHex,
                        mode = WriteMode.MAKE_NDEF_READ_ONLY,
                        bytesOrBlocksWritten = 0,
                        verified = !ndef.isWritable,
                        warnings = warnings,
                        durationMs = System.currentTimeMillis() - startMs,
                    ),
                )
            } else {
                SystemResult.failure(ErrorCode.IO_ERROR, "makeReadOnly() returned false")
            }
        } finally {
            runCatching { ndef.close() }
        }
    }

    private fun writeUltralightPages(
        tag: Tag,
        request: WriteRequest,
        sourceCard: NfcCard?,
        startMs: Long,
        warnings: List<String>,
    ): SystemResult<WriteResult> {
        val uidHex = tag.id?.let { HexCodec.encode(it) }?.ifEmpty { null }
        val ul = MifareUltralight.get(tag)
            ?: return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Tag lacks MifareUltralight")
        val pages = resolveUltralightPages(request, sourceCard)

        ul.connect()
        try {
            val pwdBytes = HexCodec.decodeOrNull(request.options.ultralightPasswordHex)
            if (pwdBytes != null && pwdBytes.size == 4) {
                ul.transceive(byteArrayOf(0x1B) + pwdBytes)
            }
            var count = 0
            for (page in pages) {
                val data = HexCodec.decode(page.dataHex)
                ul.writePage(page.index, data)
                count++
            }
            var verified = false
            if (request.options.verifyAfterWrite && pages.isNotEmpty()) {
                verified = pages.all { p ->
                    val burst = runCatching { ul.readPages(p.index) }.getOrNull() ?: return@all false
                    burst.size >= 4 && burst.copyOfRange(0, 4).contentEquals(HexCodec.decode(p.dataHex))
                }
            }
            return SystemResult.success(
                WriteResult(
                    targetUidHex = uidHex,
                    mode = WriteMode.MIFARE_ULTRALIGHT_PAGES,
                    bytesOrBlocksWritten = count,
                    verified = verified,
                    warnings = warnings,
                    durationMs = System.currentTimeMillis() - startMs,
                ),
            )
        } finally {
            runCatching { ul.close() }
        }
    }

    private fun writeMifareClassicBlocks(
        tag: Tag,
        request: WriteRequest,
        sourceCard: NfcCard?,
        keyDictHex: List<String>,
        startMs: Long,
        warnings: List<String>,
    ): SystemResult<WriteResult> {
        val uidHex = tag.id?.let { HexCodec.encode(it) }?.ifEmpty { null }
        val mc = MifareClassic.get(tag)
            ?: return SystemResult.failure(ErrorCode.MIFARE_CLASSIC_UNSUPPORTED, "Tag lacks MifareClassic")
        val blocks = resolveMifareBlocks(request, sourceCard)
        val keys = (request.options.mifareAuthKeysHex + keyDictHex)
            .distinct()
            .mapNotNull { HexCodec.decodeOrNull(it)?.takeIf { k -> k.size == 6 } }

        mc.connect()
        try {
            var written = 0
            val authenticatedSectors = mutableSetOf<Int>()
            for (blk in blocks) {
                val sector = mc.blockToSector(blk.absoluteIndex)
                if (sector !in authenticatedSectors) {
                    var authed = false
                    for (k in keys) {
                        if (runCatching { mc.authenticateSectorWithKeyA(sector, k) }.getOrDefault(false) ||
                            runCatching { mc.authenticateSectorWithKeyB(sector, k) }.getOrDefault(false)
                        ) {
                            authed = true
                            authenticatedSectors += sector
                            break
                        }
                    }
                    if (!authed) {
                        return SystemResult.failure(ErrorCode.AUTH_FAILED, "Authentication failed for MIFARE sector $sector")
                    }
                }
                mc.writeBlock(blk.absoluteIndex, HexCodec.decode(blk.dataHex))
                written++
            }
            var verified = false
            if (request.options.verifyAfterWrite) {
                verified = blocks.all { blk ->
                    val read = runCatching { mc.readBlock(blk.absoluteIndex) }.getOrNull() ?: return@all false
                    read.contentEquals(HexCodec.decode(blk.dataHex))
                }
            }
            return SystemResult.success(
                WriteResult(
                    targetUidHex = uidHex,
                    mode = WriteMode.MIFARE_CLASSIC_BLOCKS,
                    bytesOrBlocksWritten = written,
                    verified = verified,
                    warnings = warnings,
                    durationMs = System.currentTimeMillis() - startMs,
                ),
            )
        } finally {
            runCatching { mc.close() }
        }
    }

    private fun writeNfcVBlocks(
        tag: Tag,
        request: WriteRequest,
        sourceCard: NfcCard?,
        startMs: Long,
        warnings: List<String>,
    ): SystemResult<WriteResult> {
        val uidHex = tag.id?.let { HexCodec.encode(it) }?.ifEmpty { null }
        val nfcV = NfcV.get(tag)
            ?: return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Tag lacks NfcV")
        val blocks = resolveNfcVBlocks(request, sourceCard)

        nfcV.connect()
        try {
            var written = 0
            for (blk in blocks) {
                val data = HexCodec.decode(blk.dataHex)
                val cmd = byteArrayOf(0x02, 0x21, blk.index.toByte()) + data
                val resp = nfcV.transceive(cmd)
                if (resp.isEmpty() || (resp[0].toInt() and 0x01) != 0) {
                    return SystemResult.failure(ErrorCode.IO_ERROR, "NFC-V write error at block ${blk.index}")
                }
                written++
            }
            var verified = false
            if (request.options.verifyAfterWrite) {
                verified = blocks.all { blk ->
                    val r = runCatching { nfcV.transceive(byteArrayOf(0x02, 0x20, blk.index.toByte())) }.getOrNull()
                        ?: return@all false
                    r.size > 1 && (r[0].toInt() and 0x01) == 0 &&
                        r.copyOfRange(1, r.size).contentEquals(HexCodec.decode(blk.dataHex))
                }
            }
            return SystemResult.success(
                WriteResult(
                    targetUidHex = uidHex,
                    mode = WriteMode.NFC_V_BLOCKS,
                    bytesOrBlocksWritten = written,
                    verified = verified,
                    warnings = warnings,
                    durationMs = System.currentTimeMillis() - startMs,
                ),
            )
        } finally {
            runCatching { nfcV.close() }
        }
    }

    private fun writeRawSequence(
        tag: Tag,
        tech: NfcTechnology,
        commandsHex: List<String>,
        startMs: Long,
        warnings: List<String>,
    ): SystemResult<WriteResult> {
        val uidHex = tag.id?.let { HexCodec.encode(it) }?.ifEmpty { null }
        val transcript = mutableListOf<ApduExchange>()

        val techObj = when (tech) {
            NfcTechnology.ISO_DEP -> IsoDep.get(tag)
            NfcTechnology.NFC_A -> NfcA.get(tag)
            NfcTechnology.NFC_B -> NfcB.get(tag)
            NfcTechnology.NFC_F -> NfcF.get(tag)
            NfcTechnology.NFC_V -> NfcV.get(tag)
            NfcTechnology.MIFARE_ULTRALIGHT -> MifareUltralight.get(tag)
            else -> null
        } ?: return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Tag does not support ${tech.name}")

        techObj.connect()
        try {
            for ((idx, hex) in commandsHex.withIndex()) {
                val cmd = HexCodec.decode(hex)
                val t0 = System.currentTimeMillis()
                val rawResp = when (techObj) {
                    is IsoDep -> techObj.transceive(cmd)
                    is NfcA -> techObj.transceive(cmd)
                    is NfcB -> techObj.transceive(cmd)
                    is NfcF -> techObj.transceive(cmd)
                    is NfcV -> techObj.transceive(cmd)
                    is MifareUltralight -> techObj.transceive(cmd)
                    else -> ByteArray(0)
                }
                val elapsed = System.currentTimeMillis() - t0
                val parsed = if (tech == NfcTechnology.ISO_DEP) ApduResponse.parse(rawResp) else null
                transcript += ApduExchange(
                    commandHex = HexCodec.encode(cmd),
                    responseHex = parsed?.let { HexCodec.encode(it.data) } ?: HexCodec.encode(rawResp),
                    statusWord = parsed?.statusWordHex ?: "",
                    durationMs = elapsed,
                    label = "Command #$idx",
                )
            }
            return SystemResult.success(
                WriteResult(
                    targetUidHex = uidHex,
                    mode = if (tech == NfcTechnology.ISO_DEP) WriteMode.ISO_DEP_APDU_SEQUENCE else WriteMode.RAW_TECH_TRANSCEIVE_SEQUENCE,
                    bytesOrBlocksWritten = commandsHex.size,
                    verified = false,
                    commandTranscript = transcript,
                    warnings = warnings,
                    durationMs = System.currentTimeMillis() - startMs,
                ),
            )
        } finally {
            runCatching { techObj.close() }
        }
    }

    private fun resolveNdefBytes(request: WriteRequest, sourceCard: NfcCard?): ByteArray? {
        if (request.mode == WriteMode.ERASE_NDEF_BLANK) {
            return NdefCodec.encode(listOf(NdefPayloadBuilder.empty()))
        }
        val records: List<NdefRecordModel> = request.ndefRecords.ifEmpty { sourceCard?.ndefRecords.orEmpty() }
        if (records.isNotEmpty()) {
            return runCatching { NdefCodec.encode(records) }.getOrNull()
        }
        return sourceCard?.rawNdefHex?.let { HexCodec.decodeOrNull(it) }
    }

    private fun resolveUltralightPages(request: WriteRequest, sourceCard: NfcCard?): List<MifarePage> {
        if (request.ultralightPages.isNotEmpty()) return request.ultralightPages
        return sourceCard?.mifareUltralight?.pages
            ?.filter { it.index >= request.options.startUltralightPage }
            .orEmpty()
    }

    private fun resolveMifareBlocks(request: WriteRequest, sourceCard: NfcCard?): List<MifareBlock> {
        if (request.mifareBlocks.isNotEmpty()) return request.mifareBlocks
        return sourceCard?.mifareClassic?.sectors
            ?.flatMap { it.blocks }
            ?.filter { blk ->
                blk.absoluteIndex >= request.options.startMifareBlock &&
                    (request.options.allowSectorTrailerWrite || !blk.isTrailer) &&
                    (request.options.allowBlock0Write || !blk.isManufacturerBlock)
            }
            .orEmpty()
    }

    private fun resolveNfcVBlocks(request: WriteRequest, sourceCard: NfcCard?): List<RawBlock> {
        if (request.nfcVBlocks.isNotEmpty()) return request.nfcVBlocks
        return sourceCard?.nfcV?.blocks
            ?.filter { it.index >= request.options.startNfcVBlock }
            .orEmpty()
    }
}
