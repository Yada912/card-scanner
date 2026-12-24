package io.github.yada912.cardscanner.system.nfc

import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareClassic
import android.nfc.tech.MifareUltralight
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.nfc.tech.NfcA
import android.nfc.tech.NfcB
import android.nfc.tech.NfcBarcode
import android.nfc.tech.NfcF
import android.nfc.tech.NfcV
import io.github.yada912.cardscanner.model.ApduExchange
import io.github.yada912.cardscanner.model.CardCategory
import io.github.yada912.cardscanner.model.CardOrigin
import io.github.yada912.cardscanner.model.DetectedAid
import io.github.yada912.cardscanner.model.EMoneyData
import io.github.yada912.cardscanner.model.ErrorCode
import io.github.yada912.cardscanner.model.IsoDepData
import io.github.yada912.cardscanner.model.MifareBlock
import io.github.yada912.cardscanner.model.MifareClassicData
import io.github.yada912.cardscanner.model.MifareClassicVariant
import io.github.yada912.cardscanner.model.MifarePage
import io.github.yada912.cardscanner.model.MifareSector
import io.github.yada912.cardscanner.model.MifareUltralightData
import io.github.yada912.cardscanner.model.MifareUltralightVariant
import io.github.yada912.cardscanner.model.NdefMetadata
import io.github.yada912.cardscanner.model.NdefRecordModel
import io.github.yada912.cardscanner.model.NfcAData
import io.github.yada912.cardscanner.model.NfcBData
import io.github.yada912.cardscanner.model.NfcBarcodeData
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.NfcFData
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.NfcVData
import io.github.yada912.cardscanner.model.RawBlock
import io.github.yada912.cardscanner.model.ScanSessionConfig
import io.github.yada912.cardscanner.model.SectorAuthStatus
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.apdu.ApduCommand
import io.github.yada912.cardscanner.model.apdu.ApduResponse
import io.github.yada912.cardscanner.model.codec.CrcUtils
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.codec.NdefCodec
import io.github.yada912.cardscanner.model.export.CardExportCodec
import io.github.yada912.cardscanner.model.hce.PeerTransferProtocol
import io.github.yada912.cardscanner.model.registry.AidRegistry
import io.github.yada912.cardscanner.model.registry.ChipIdentifier
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID

data class ReadTagOutput(
    val card: NfcCard,
    val receivedViaPeerTransfer: Boolean = false,
)

/**
 * Comprehensive multi-technology NFC tag & peer reader.
 * Strictly connects and closes one TagTechnology at a time.
 */
class TagReaderEngine(
    private val eMoneyReader: EMoneyReaderEngine = EMoneyReaderEngine(),
) {

    fun readTag(
        tag: Tag,
        config: ScanSessionConfig,
        mifareKeyDictHex: List<String>,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): SystemResult<ReadTagOutput> {
        val uidBytes = tag.id ?: ByteArray(0)
        val uidHex = HexCodec.encode(uidBytes).ifEmpty { null }
        val technologies = tag.techList.mapNotNull { NfcTechnology.fromAndroidClassName(it) }

        return try {
            var nfcAData: NfcAData? = null
            var nfcBData: NfcBData? = null
            var nfcFData: NfcFData? = null
            var nfcVData: NfcVData? = null
            var barcodeData: NfcBarcodeData? = null
            var ndefRecords: List<NdefRecordModel> = emptyList()
            var rawNdefHex: String? = null
            var ndefMetadata: NdefMetadata? = null
            var ultralightData: MifareUltralightData? = null
            var mifareClassicData: MifareClassicData? = null
            var isoDepData: IsoDepData? = null
            var eMoneyData: EMoneyData? = null

            // 1. Metadata-only tech probes (fast, no connect needed for NfcA/NfcB/NfcF params)
            NfcA.get(tag)?.let { nfcA ->
                nfcAData = NfcAData(
                    atqaHex = HexCodec.encode(nfcA.atqa),
                    sakHex = "%02X".format(nfcA.sak.toInt() and 0xFF),
                    maxTransceiveLength = nfcA.maxTransceiveLength,
                    timeoutMs = nfcA.timeout,
                )
            }
            NfcB.get(tag)?.let { nfcB ->
                nfcBData = NfcBData(
                    applicationDataHex = HexCodec.encode(nfcB.applicationData),
                    protocolInfoHex = HexCodec.encode(nfcB.protocolInfo),
                    maxTransceiveLength = nfcB.maxTransceiveLength,
                )
            }
            NfcF.get(tag)?.let { nfcF ->
                nfcFData = NfcFData(
                    manufacturerHex = HexCodec.encode(nfcF.manufacturer),
                    systemCodeHex = HexCodec.encode(nfcF.systemCode),
                    maxTransceiveLength = nfcF.maxTransceiveLength,
                )
            }
            NfcBarcode.get(tag)?.let { bc ->
                barcodeData = NfcBarcodeData(
                    type = bc.type,
                    barcodeHex = HexCodec.encode(bc.barcode),
                )
            }

            // 2. ISO-DEP (check Peer-Transfer first, then AID probing + Type 4 NDEF fallback)
            IsoDep.get(tag)?.let { isoDep ->
                val peerCard = if (config.acceptPeerTransfer) {
                    tryReceivePeerTransfer(isoDep, nowEpochMs)
                } else {
                    null
                }
                if (peerCard != null) {
                    return SystemResult.success(ReadTagOutput(card = peerCard, receivedViaPeerTransfer = true))
                }

                val (data, type4Ndef, isoEMoney) = readIsoDep(isoDep, config, nowEpochMs)
                isoDepData = data
                if (isoEMoney != null) eMoneyData = isoEMoney
                if (type4Ndef != null && ndefRecords.isEmpty()) {
                    rawNdefHex = HexCodec.encode(type4Ndef)
                    ndefRecords = runCatching { NdefCodec.decode(type4Ndef) }.getOrDefault(emptyList())
                }
            }

            // 3. NDEF / NdefFormatable
            Ndef.get(tag)?.let { ndef ->
                val (records, rawHex, meta) = readNdef(ndef)
                if (records.isNotEmpty() || rawHex != null) {
                    ndefRecords = records
                    rawNdefHex = rawHex
                }
                ndefMetadata = meta
            }
            if (ndefMetadata == null && NdefFormatable.get(tag) != null) {
                ndefMetadata = NdefMetadata(
                    type = "NdefFormatable",
                    maxSizeBytes = 0,
                    isWritable = true,
                    canMakeReadOnly = false,
                    isFormatable = true,
                )
            }

            // 4. MIFARE Ultralight / NTAG21x
            if (config.readMifareUltralightPages) {
                MifareUltralight.get(tag)?.let { ul ->
                    ultralightData = readUltralight(ul)
                }
            }

            // 5. MIFARE Classic
            if (config.readMifareClassicSectors) {
                MifareClassic.get(tag)?.let { mc ->
                    mifareClassicData = readMifareClassic(mc, mifareKeyDictHex)
                }
            }

            // 6. ISO 15693 (NFC-V)
            if (config.readNfcVBlocks) {
                NfcV.get(tag)?.let { nfcV ->
                    nfcVData = readNfcV(nfcV, uidBytes, config.maxNfcVBlocksToRead)
                }
            }

            // 7. FeliCa E-Money (when ISO-DEP did not already yield an e-money balance)
            if (config.readEMoneyBalance && eMoneyData == null) {
                NfcF.get(tag)?.let { nfcF ->
                    eMoneyData = eMoneyReader.probeEMoneyFromNfcF(
                        nfcF = nfcF,
                        idm = uidBytes,
                        systemCodeHex = nfcFData?.systemCodeHex,
                        nowEpochMs = nowEpochMs,
                    )
                }
            }

            val chipSummary = ChipIdentifier.identify(
                technologies = technologies,
                atqaHex = nfcAData?.atqaHex,
                sakHex = nfcAData?.sakHex,
                ultralightVersionHex = ultralightData?.versionBytesHex,
                historicalBytesHex = isoDepData?.historicalBytesHex,
                felicaSystemCodeHex = nfcFData?.systemCodeHex,
                uidHex = uidHex,
            )

            val defaultName = buildString {
                append(chipSummary.chipName)
                if (uidHex != null) append(" (${uidHex.take(8)})")
            }

            val card = NfcCard(
                id = UUID.randomUUID().toString(),
                name = defaultName,
                origin = CardOrigin.SCANNED,
                category = if (eMoneyData != null && config.defaultSaveCategory == CardCategory.OTHER) {
                    CardCategory.TRANSIT
                } else {
                    config.defaultSaveCategory
                },
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
                uidHex = uidHex,
                technologies = technologies,
                chipSummary = chipSummary,
                ndefRecords = ndefRecords,
                rawNdefHex = rawNdefHex,
                ndefMetadata = ndefMetadata,
                nfcA = nfcAData,
                nfcB = nfcBData,
                nfcF = nfcFData,
                nfcV = nfcVData,
                isoDep = isoDepData,
                mifareClassic = mifareClassicData,
                mifareUltralight = ultralightData,
                nfcBarcode = barcodeData,
                eMoney = eMoneyData,
            )
            SystemResult.success(ReadTagOutput(card = card, receivedViaPeerTransfer = false))
        } catch (e: Exception) {
            SystemResult.failure(
                ErrorCode.TAG_LOST,
                "Failed to read NFC tag: ${e.message ?: e::class.java.simpleName}",
                e.message,
            )
        }
    }

    private fun readNdef(ndef: Ndef): Triple<List<NdefRecordModel>, String?, NdefMetadata> {
        var bytes: ByteArray? = ndef.cachedNdefMessage?.toByteArray()
        runCatching {
            ndef.connect()
            try {
                val fresh = ndef.ndefMessage?.toByteArray()
                if (fresh != null) bytes = fresh
            } finally {
                runCatching { ndef.close() }
            }
        }
        val meta = NdefMetadata(
            type = ndef.type,
            maxSizeBytes = ndef.maxSize,
            isWritable = ndef.isWritable,
            canMakeReadOnly = ndef.canMakeReadOnly(),
            isFormatable = false,
        )
        val rawHex = bytes?.let { HexCodec.encode(it) }
        val records = bytes?.let { runCatching { NdefCodec.decode(it) }.getOrDefault(emptyList()) }
            ?: emptyList()
        return Triple(records, rawHex, meta)
    }

    private fun tryReceivePeerTransfer(isoDep: IsoDep, nowEpochMs: Long): NfcCard? {
        return runCatching {
            isoDep.connect()
            isoDep.timeout = 4000
            try {
                val selCmd = ApduCommand.selectAid(HexCodec.decode(PeerTransferProtocol.AID_HEX)).toBytes()
                val selResp = ApduResponse.parse(isoDep.transceive(selCmd)) ?: return null
                if (!selResp.isSuccess) return null
                val meta = PeerTransferProtocol.parseSelectMetadata(selResp.data) ?: return null
                if (meta.totalLength <= 0 || meta.totalLength > 4 * 1024 * 1024) return null

                val received = ByteArrayOutputStream(meta.totalLength)
                var chunkIndex = 0
                while (received.size() < meta.totalLength) {
                    val chunkResp = ApduResponse.parse(
                        isoDep.transceive(PeerTransferProtocol.buildReadChunkCommand(chunkIndex++)),
                    ) ?: return null
                    if (!chunkResp.isSuccess || chunkResp.data.isEmpty()) return null
                    received.write(chunkResp.data)
                }
                val payloadBytes = received.toByteArray()
                if (!CrcUtils.sha256(payloadBytes).contentEquals(meta.sha256)) return null

                val jsonBytes = if (meta.isGzipped) {
                    PeerTransferProtocol.decompressPayload(payloadBytes)
                } else {
                    payloadBytes
                }
                val imported = CardExportCodec.importCardJson(jsonBytes.toString(StandardCharsets.UTF_8))
                imported.getOrNull()?.copy(
                    id = UUID.randomUUID().toString(),
                    origin = CardOrigin.IMPORTED,
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                )
            } finally {
                runCatching { isoDep.close() }
            }
        }.getOrNull()
    }

    private fun readIsoDep(
        isoDep: IsoDep,
        config: ScanSessionConfig,
        nowEpochMs: Long,
    ): Triple<IsoDepData, ByteArray?, EMoneyData?> {
        val detectedAids = mutableListOf<DetectedAid>()
        val transcript = mutableListOf<ApduExchange>()
        var type4NdefBytes: ByteArray? = null
        var isoEMoney: EMoneyData? = null

        val histHex = isoDep.historicalBytes?.let { HexCodec.encode(it) }
        val hiLayerHex = isoDep.hiLayerResponse?.let { HexCodec.encode(it) }
        val maxLen = isoDep.maxTransceiveLength
        val extSupported = isoDep.isExtendedLengthApduSupported

        runCatching {
            isoDep.connect()
            isoDep.timeout = 4000
            try {
                if (config.probeKnownAids) {
                    val aidsToProbe = (AidRegistry.defaultProbeAids() + config.customAidsToProbe)
                        .map { HexCodec.normalize(it) }
                        .distinct()
                        .filter { it != PeerTransferProtocol.AID_HEX && it.length in 10..32 }

                    for (aidHex in aidsToProbe) {
                        val cmdBytes = ApduCommand.selectAid(HexCodec.decode(aidHex)).toBytes()
                        val start = System.currentTimeMillis()
                        val rawResp = runCatching { isoDep.transceive(cmdBytes) }.getOrNull() ?: break
                        val elapsed = System.currentTimeMillis() - start
                        val parsed = ApduResponse.parse(rawResp) ?: continue

                        transcript += ApduExchange(
                            commandHex = HexCodec.encode(cmdBytes),
                            responseHex = HexCodec.encode(parsed.data),
                            statusWord = parsed.statusWordHex,
                            durationMs = elapsed,
                            label = "SELECT ${AidRegistry.findAid(aidHex)?.name ?: aidHex}",
                        )

                        if (parsed.isSuccess || parsed.sw1 == 0x62 || parsed.sw1 == 0x63) {
                            val known = AidRegistry.findAid(aidHex)
                            detectedAids += DetectedAid(
                                aidHex = aidHex,
                                name = known?.name,
                                category = known?.category,
                                fciHex = HexCodec.encode(parsed.data).ifEmpty { null },
                                selectStatusWord = parsed.statusWordHex,
                            )

                            if (aidHex == AidRegistry.AID_NDEF_TYPE4 && type4NdefBytes == null) {
                                type4NdefBytes = readType4NdefOverIsoDep(isoDep)
                            }
                        }
                    }
                }

                for (customHex in config.customApduCommandsHex) {
                    val cmdBytes = HexCodec.decodeOrNull(customHex) ?: continue
                    val start = System.currentTimeMillis()
                    val rawResp = runCatching { isoDep.transceive(cmdBytes) }.getOrNull() ?: break
                    val elapsed = System.currentTimeMillis() - start
                    val parsed = ApduResponse.parse(rawResp)
                    transcript += ApduExchange(
                        commandHex = HexCodec.encode(cmdBytes),
                        responseHex = parsed?.let { HexCodec.encode(it.data) } ?: HexCodec.encode(rawResp),
                        statusWord = parsed?.statusWordHex ?: "",
                        durationMs = elapsed,
                        label = "Custom APDU",
                    )
                }

                if (config.readEMoneyBalance) {
                    val emRes = runCatching { eMoneyReader.readIsoDepEMoneyConnected(isoDep, nowEpochMs) }.getOrNull()
                    if (emRes?.eMoney != null) {
                        isoEMoney = emRes.eMoney
                        detectedAids.addAll(emRes.detectedAids.filter { aid -> detectedAids.none { it.aidHex == aid.aidHex } })
                        transcript.addAll(emRes.transcript)
                    }
                }
            } finally {
                runCatching { isoDep.close() }
            }
        }

        return Triple(
            IsoDepData(
                historicalBytesHex = histHex,
                hiLayerResponseHex = hiLayerHex,
                maxTransceiveLength = maxLen,
                isExtendedLengthSupported = extSupported,
                detectedAids = detectedAids,
                apduTranscript = transcript,
            ),
            type4NdefBytes,
            isoEMoney,
        )
    }

    private fun readType4NdefOverIsoDep(isoDep: IsoDep): ByteArray? = runCatching {
        val selNdefFile = ApduResponse.parse(
            isoDep.transceive(ApduCommand.selectFile(HexCodec.decode("E104")).toBytes()),
        ) ?: return null
        if (!selNdefFile.isSuccess) return null

        val lenResp = ApduResponse.parse(
            isoDep.transceive(ApduCommand.readBinary(0, 2).toBytes()),
        ) ?: return null
        if (!lenResp.isSuccess || lenResp.data.size < 2) return null

        val nlen = HexCodec.bigEndianBytesToInt(lenResp.data, 0, 2)
        if (nlen <= 0 || nlen > 32768) return null

        val out = ByteArrayOutputStream(nlen)
        var offset = 2
        while (out.size() < nlen) {
            val chunkLen = minOf(200, nlen - out.size())
            val readResp = ApduResponse.parse(
                isoDep.transceive(ApduCommand.readBinary(offset, chunkLen).toBytes()),
            ) ?: return null
            if (!readResp.isSuccess || readResp.data.isEmpty()) return null
            out.write(readResp.data)
            offset += readResp.data.size
        }
        out.toByteArray()
    }.getOrNull()

    private fun readUltralight(ul: MifareUltralight): MifareUltralightData {
        var versionHex: String? = null
        var variant = when (ul.type) {
            MifareUltralight.TYPE_ULTRALIGHT_C -> MifareUltralightVariant.ULTRALIGHT_C
            MifareUltralight.TYPE_ULTRALIGHT -> MifareUltralightVariant.ULTRALIGHT
            else -> MifareUltralightVariant.UNKNOWN
        }
        var maxPages = if (variant == MifareUltralightVariant.ULTRALIGHT_C) 48 else 16
        val pages = mutableListOf<MifarePage>()

        runCatching {
            ul.connect()
            try {
                // Probe NXP GET_VERSION (0x60). Reconnect if tag NACKs it.
                val versionResp = runCatching { ul.transceive(byteArrayOf(0x60)) }.getOrNull()
                if (versionResp != null && versionResp.size >= 8) {
                    versionHex = HexCodec.encode(versionResp)
                    val prodType = versionResp[2].toInt() and 0xFF
                    val storage = versionResp[6].toInt() and 0xFF
                    if (prodType == 0x04) {
                        when (storage) {
                            0x0F -> { variant = MifareUltralightVariant.NTAG_213; maxPages = 45 }
                            0x11 -> { variant = MifareUltralightVariant.NTAG_215; maxPages = 135 }
                            0x13 -> { variant = MifareUltralightVariant.NTAG_216; maxPages = 231 }
                        }
                    } else if (prodType == 0x03) {
                        variant = MifareUltralightVariant.ULTRALIGHT_EV1
                        maxPages = if (storage == 0x0E) 41 else 20
                    }
                } else {
                    // Tag may have entered HALT state on unsupported 0x60; reconnect before readPages
                    runCatching { ul.close() }
                    ul.connect()
                }

                var pageIdx = 0
                while (pageIdx < maxPages) {
                    val burst = runCatching { ul.readPages(pageIdx) }.getOrNull() ?: break
                    if (burst.size < 16) break
                    for (sub in 0 until 4) {
                        val absPage = pageIdx + sub
                        if (absPage >= maxPages) break
                        val slice = burst.copyOfRange(sub * 4, (sub + 1) * 4)
                        pages += MifarePage(
                            index = absPage,
                            dataHex = HexCodec.encode(slice),
                            isSystemPage = absPage < 4,
                        )
                    }
                    pageIdx += 4
                }
            } finally {
                runCatching { ul.close() }
            }
        }

        return MifareUltralightData(
            variant = variant,
            versionBytesHex = versionHex,
            pageCount = maxOf(maxPages, pages.size),
            pages = pages,
        )
    }

    private fun readMifareClassic(mc: MifareClassic, keyDictHex: List<String>): MifareClassicData {
        val variant = when (mc.size) {
            MifareClassic.SIZE_MINI -> MifareClassicVariant.MINI
            MifareClassic.SIZE_1K -> MifareClassicVariant.CLASSIC_1K
            MifareClassic.SIZE_2K -> MifareClassicVariant.CLASSIC_2K
            MifareClassic.SIZE_4K -> MifareClassicVariant.CLASSIC_4K
            else -> MifareClassicVariant.UNKNOWN
        }

        val keys = keyDictHex.mapNotNull { hex ->
            HexCodec.decodeOrNull(hex)?.takeIf { it.size == 6 }?.let { hex to it }
        }

        val sectors = mutableListOf<MifareSector>()
        var hardwareSupported = true

        try {
            mc.connect()
            try {
                for (sectorIdx in 0 until mc.sectorCount) {
                    var keyAHex: String? = null
                    var keyBHex: String? = null

                    for ((hex, keyBytes) in keys) {
                        if (runCatching { mc.authenticateSectorWithKeyA(sectorIdx, keyBytes) }.getOrDefault(false)) {
                            keyAHex = hex
                            break
                        }
                    }
                    if (keyAHex == null) {
                        for ((hex, keyBytes) in keys) {
                            if (runCatching { mc.authenticateSectorWithKeyB(sectorIdx, keyBytes) }.getOrDefault(false)) {
                                keyBHex = hex
                                break
                            }
                        }
                    }

                    val status = when {
                        keyAHex != null && keyBHex != null -> SectorAuthStatus.AUTHENTICATED_BOTH
                        keyAHex != null -> SectorAuthStatus.AUTHENTICATED_KEY_A
                        keyBHex != null -> SectorAuthStatus.AUTHENTICATED_KEY_B
                        else -> SectorAuthStatus.AUTH_FAILED
                    }

                    val sectorBlocks = mutableListOf<MifareBlock>()
                    if (status != SectorAuthStatus.AUTH_FAILED) {
                        val firstBlock = mc.sectorToBlock(sectorIdx)
                        val count = mc.getBlockCountInSector(sectorIdx)
                        for (rel in 0 until count) {
                            val absIdx = firstBlock + rel
                            val raw = runCatching { mc.readBlock(absIdx) }.getOrNull()
                            if (raw != null && raw.size == 16) {
                                sectorBlocks += MifareBlock(
                                    absoluteIndex = absIdx,
                                    blockInSector = rel,
                                    dataHex = HexCodec.encode(raw),
                                    isTrailer = (rel == count - 1),
                                    isManufacturerBlock = (absIdx == 0),
                                )
                            }
                        }
                    }

                    sectors += MifareSector(
                        index = sectorIdx,
                        authenticatedKeyA = keyAHex,
                        authenticatedKeyB = keyBHex,
                        authStatus = status,
                        blocks = sectorBlocks,
                    )
                }
            } finally {
                runCatching { mc.close() }
            }
        } catch (_: Throwable) {
            hardwareSupported = false
        }

        return MifareClassicData(
            variant = variant,
            sizeBytes = mc.size,
            sectorCount = mc.sectorCount,
            blockCount = mc.blockCount,
            hardwareSupported = hardwareSupported,
            sectors = sectors,
        )
    }

    private fun readNfcV(nfcV: NfcV, uidBytes: ByteArray, maxBlocksToRead: Int): NfcVData {
        val dsfHex = "%02X".format(nfcV.dsfId.toInt() and 0xFF)
        val flagsHex = "%02X".format(nfcV.responseFlags.toInt() and 0xFF)
        var blockCount: Int? = null
        var blockSize: Int? = null
        var icRefHex: String? = null
        val blocks = mutableListOf<RawBlock>()

        runCatching {
            nfcV.connect()
            try {
                // Try unaddressed GET_SYSTEM_INFO (0x2B), fallback addressed (0x22 0x2B + UID)
                val sysInfo = runCatching { nfcV.transceive(byteArrayOf(0x02, 0x2B)) }.getOrNull()
                    ?: if (uidBytes.size == 8) {
                        runCatching { nfcV.transceive(byteArrayOf(0x22, 0x2B) + uidBytes) }.getOrNull()
                    } else {
                        null
                    }

                if (sysInfo != null && sysInfo.size >= 11 && (sysInfo[0].toInt() and 0x01) == 0) {
                    val infoFlags = sysInfo[1].toInt() and 0xFF
                    var idx = 10 // flags(1) + infoFlags(1) + UID(8)
                    if ((infoFlags and 0x01) != 0 && idx < sysInfo.size) idx++ // DSFID
                    if ((infoFlags and 0x02) != 0 && idx < sysInfo.size) idx++ // AFI
                    if ((infoFlags and 0x04) != 0 && idx + 1 < sysInfo.size) {
                        blockCount = (sysInfo[idx].toInt() and 0xFF) + 1
                        blockSize = ((sysInfo[idx + 1].toInt() and 0x1F)) + 1
                        idx += 2
                    }
                    if ((infoFlags and 0x08) != 0 && idx < sysInfo.size) {
                        icRefHex = "%02X".format(sysInfo[idx].toInt() and 0xFF)
                    }
                }

                val limit = minOf(blockCount ?: 32, maxBlocksToRead)
                for (blk in 0 until limit) {
                    val resp = runCatching {
                        nfcV.transceive(byteArrayOf(0x02, 0x20, blk.toByte()))
                    }.getOrNull() ?: break
                    if (resp.size < 2 || (resp[0].toInt() and 0x01) != 0) break
                    blocks += RawBlock(
                        index = blk,
                        dataHex = HexCodec.encode(resp.copyOfRange(1, resp.size)),
                    )
                }
            } finally {
                runCatching { nfcV.close() }
            }
        }

        return NfcVData(
            dsfIdHex = dsfHex,
            responseFlagsHex = flagsHex,
            blockCount = blockCount,
            blockSizeBytes = blockSize,
            icReferenceHex = icRefHex,
            blocks = blocks,
        )
    }
}
