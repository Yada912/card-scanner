package io.github.yada912.cardscanner.system.nfc

import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.NfcA
import android.nfc.tech.NfcF
import io.github.yada912.cardscanner.model.ApduExchange
import io.github.yada912.cardscanner.model.CardCategory
import io.github.yada912.cardscanner.model.CardOrigin
import io.github.yada912.cardscanner.model.DetectedAid
import io.github.yada912.cardscanner.model.EMoneyData
import io.github.yada912.cardscanner.model.EMoneyIssuer
import io.github.yada912.cardscanner.model.IsoDepData
import io.github.yada912.cardscanner.model.NfcAData
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.NfcFData
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.apdu.ApduCommand
import io.github.yada912.cardscanner.model.apdu.ApduResponse
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.emoney.EMoneyProtocolCodec
import io.github.yada912.cardscanner.model.registry.AidRegistry
import io.github.yada912.cardscanner.model.registry.ChipIdentifier
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

data class EMoneyReadOutcome(
    val card: NfcCard,
    val eMoney: EMoneyData?,
    val reasonIfNotEMoney: String? = null,
    val probeReportJson: String? = null,
)

@Serializable
private data class UnknownEMoneyProbeReport(
    val uidHex: String?,
    val technologies: List<String>,
    val chipName: String?,
    val atqaHex: String?,
    val sakHex: String?,
    val historicalBytesHex: String?,
    val felicaSystemCodeHex: String?,
    val detectedAids: List<String>,
    val readOnlyProbes: List<ApduExchange>,
)

/**
 * Strictly READ-ONLY e-money reader engine for ISO-DEP prepaid cards
 * (Mandiri e-Money, BNI TapCash, BCA Flazz Gen 1/2, BRI BRIZZI, Bank DKI JakCard)
 * and FeliCa transit cards (KMT Commuter Line, Suica/PASMO/ICOCA).
 *
 * Never sends write, credit, debit, or authentication commands.
 */
class EMoneyReaderEngine {

    fun readEMoneyCard(
        tag: Tag,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): EMoneyReadOutcome {
        val uidBytes = tag.id ?: ByteArray(0)
        val uidHex = HexCodec.encode(uidBytes).ifEmpty { null }
        val technologies = tag.techList.mapNotNull { NfcTechnology.fromAndroidClassName(it) }

        val nfcAData = NfcA.get(tag)?.let { nfcA ->
            NfcAData(
                atqaHex = HexCodec.encode(nfcA.atqa),
                sakHex = "%02X".format(nfcA.sak.toInt() and 0xFF),
                maxTransceiveLength = nfcA.maxTransceiveLength,
                timeoutMs = nfcA.timeout,
            )
        }
        val nfcFData = NfcF.get(tag)?.let { nfcF ->
            NfcFData(
                manufacturerHex = HexCodec.encode(nfcF.manufacturer),
                systemCodeHex = HexCodec.encode(nfcF.systemCode),
                maxTransceiveLength = nfcF.maxTransceiveLength,
            )
        }

        var detectedAids = mutableListOf<DetectedAid>()
        var transcript = mutableListOf<ApduExchange>()
        var histHex: String? = null
        var hiLayerHex: String? = null
        var maxLen = 0
        var extSupported = false

        var eMoneyData: EMoneyData? = null

        IsoDep.get(tag)?.let { isoDep ->
            histHex = isoDep.historicalBytes?.let { HexCodec.encode(it) }
            hiLayerHex = isoDep.hiLayerResponse?.let { HexCodec.encode(it) }
            maxLen = isoDep.maxTransceiveLength
            extSupported = isoDep.isExtendedLengthApduSupported

            val isoResult = runCatching {
                readIsoDepEMoney(isoDep, nowEpochMs)
            }.getOrNull()
            if (isoResult != null) {
                eMoneyData = isoResult.eMoney
                detectedAids.addAll(isoResult.detectedAids)
                transcript.addAll(isoResult.transcript)
            }
        }

        if (eMoneyData == null) {
            NfcF.get(tag)?.let { nfcF ->
                val felicaResult = runCatching {
                    readFelicaEMoney(nfcF, uidBytes, nfcFData?.systemCodeHex, nowEpochMs)
                }.getOrNull()
                if (felicaResult != null) {
                    eMoneyData = felicaResult.eMoney
                    transcript.addAll(felicaResult.transcript)
                }
            }
        }

        val isoDepData = if (NfcTechnology.ISO_DEP in technologies) {
            IsoDepData(
                historicalBytesHex = histHex,
                hiLayerResponseHex = hiLayerHex,
                maxTransceiveLength = maxLen,
                isExtendedLengthSupported = extSupported,
                detectedAids = detectedAids,
                apduTranscript = transcript,
            )
        } else {
            null
        }

        val chipSummary = ChipIdentifier.identify(
            technologies = technologies,
            atqaHex = nfcAData?.atqaHex,
            sakHex = nfcAData?.sakHex,
            historicalBytesHex = histHex,
            felicaSystemCodeHex = nfcFData?.systemCodeHex,
            uidHex = uidHex,
        )

        val defaultName = if (eMoneyData != null) {
            val suffix = eMoneyData!!.cardNumber?.takeLast(4) ?: uidHex?.take(8)
            if (!suffix.isNullOrEmpty()) "${eMoneyData!!.issuer.displayName} ($suffix)" else eMoneyData!!.issuer.displayName
        } else {
            buildString {
                append(chipSummary.chipName)
                if (uidHex != null) append(" (${uidHex.take(8)})")
            }
        }

        val card = NfcCard(
            id = UUID.randomUUID().toString(),
            name = defaultName,
            origin = CardOrigin.SCANNED,
            category = if (eMoneyData != null) CardCategory.TRANSIT else CardCategory.OTHER,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs,
            uidHex = uidHex,
            technologies = technologies,
            chipSummary = chipSummary,
            nfcA = nfcAData,
            nfcF = nfcFData,
            isoDep = isoDepData,
            eMoney = eMoneyData,
        )

        val reason = if (eMoneyData == null) {
            when {
                NfcTechnology.MIFARE_CLASSIC in technologies && NfcTechnology.ISO_DEP !in technologies ->
                    "MIFARE Classic tag detected — not a public ISO-DEP/FeliCa e-money card."
                NfcTechnology.ISO_DEP !in technologies && NfcTechnology.NFC_F !in technologies ->
                    "Tag does not expose ISO-DEP or FeliCa (NfcF) e-money interfaces."
                else ->
                    "No supported public read-only e-money balance responded on this card."
            }
        } else {
            null
        }

        val probeJson = if (eMoneyData == null) {
            buildReadOnlyProbeReportJson(card, transcript)
        } else {
            null
        }

        return EMoneyReadOutcome(
            card = card,
            eMoney = eMoneyData,
            reasonIfNotEMoney = reason,
            probeReportJson = probeJson,
        )
    }

    private val probePrettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    fun buildReadOnlyProbeReportJson(card: NfcCard, transcript: List<ApduExchange>): String {
        val report = UnknownEMoneyProbeReport(
            uidHex = card.uidHex,
            technologies = card.technologies.map { it.name },
            chipName = card.chipSummary?.chipName,
            atqaHex = card.nfcA?.atqaHex,
            sakHex = card.nfcA?.sakHex,
            historicalBytesHex = card.isoDep?.historicalBytesHex,
            felicaSystemCodeHex = card.nfcF?.systemCodeHex,
            detectedAids = card.isoDep?.detectedAids.orEmpty().map { "${it.aidHex} (${it.selectStatusWord})" },
            readOnlyProbes = transcript,
        )
        return probePrettyJson.encodeToString(report)
    }

    /**
     * Convenience hook used by [TagReaderEngine] during general scans so e-money
     * balances are automatically detected without reopening the tag outside ISO-DEP/NfcF.
     */
    fun probeEMoneyFromIsoDep(
        isoDep: IsoDep,
        nowEpochMs: Long,
    ): EMoneyData? = runCatching {
        readIsoDepEMoneyConnected(isoDep, nowEpochMs).eMoney
    }.getOrNull()

    fun probeEMoneyFromNfcF(
        nfcF: NfcF,
        idm: ByteArray,
        systemCodeHex: String?,
        nowEpochMs: Long,
    ): EMoneyData? = runCatching {
        readFelicaEMoney(nfcF, idm, systemCodeHex, nowEpochMs)?.eMoney
    }.getOrNull()

    internal data class ProbeResult(
        val eMoney: EMoneyData?,
        val detectedAids: List<DetectedAid>,
        val transcript: List<ApduExchange>,
    )

    private fun readIsoDepEMoney(isoDep: IsoDep, nowEpochMs: Long): ProbeResult {
        isoDep.connect()
        isoDep.timeout = 4000
        return try {
            readIsoDepEMoneyConnected(isoDep, nowEpochMs)
        } finally {
            runCatching { isoDep.close() }
        }
    }

    internal fun readIsoDepEMoneyConnected(isoDep: IsoDep, nowEpochMs: Long): ProbeResult {
        val transcript = mutableListOf<ApduExchange>()
        val detectedAids = mutableListOf<DetectedAid>()

        fun send(label: String, cmdHex: String): ApduResponse? {
            val cmdBytes = HexCodec.decodeOrNull(cmdHex) ?: return null
            val t0 = System.currentTimeMillis()
            val raw = runCatching { isoDep.transceive(cmdBytes) }.getOrNull() ?: return null
            val elapsed = System.currentTimeMillis() - t0
            val parsed = ApduResponse.parse(raw) ?: return null
            transcript += ApduExchange(
                commandHex = cmdHex,
                responseHex = HexCodec.encode(parsed.data),
                statusWord = parsed.statusWordHex,
                durationMs = elapsed,
                label = label,
            )
            return parsed
        }

        fun recordAid(aidHex: String, resp: ApduResponse) {
            val known = AidRegistry.findAid(aidHex)
            detectedAids += DetectedAid(
                aidHex = aidHex,
                name = known?.name,
                category = known?.category ?: "TRANSIT",
                fciHex = HexCodec.encode(resp.data).ifEmpty { null },
                selectStatusWord = resp.statusWordHex,
            )
        }

        // 1. Mandiri e-Money (8-byte or 7-byte AID)
        for (aid in listOf(EMoneyProtocolCodec.MANDIRI_AID_8, EMoneyProtocolCodec.MANDIRI_AID_7)) {
            val selHex = HexCodec.encode(ApduCommand.selectAid(HexCodec.decode(aid)).toBytes())
            val sel = send("Mandiri SELECT AID", selHex)
            if (sel != null && sel.isSuccess) {
                val balResp = send("Mandiri READ BALANCE", EMoneyProtocolCodec.MANDIRI_CMD_READ_BALANCE)
                val bal = balResp?.takeIf { it.isSuccess }?.let { EMoneyProtocolCodec.parseMandiriBalance(it.data) }
                if (bal != null) {
                    recordAid(aid, sel)
                    val infoResp = send("Mandiri READ INFO", EMoneyProtocolCodec.MANDIRI_CMD_READ_INFO)
                    val cardNum = infoResp?.takeIf { it.isSuccess }?.let { EMoneyProtocolCodec.parseMandiriCardNumber(it.data) }
                    return ProbeResult(
                        eMoney = EMoneyData(
                            issuer = EMoneyIssuer.MANDIRI_EMONEY,
                            cardGeneration = "ISO-DEP e-Money",
                            balanceMinorUnits = bal,
                            currencyCode = "IDR",
                            cardNumber = cardNum,
                            lastCheckedEpochMs = nowEpochMs,
                            readOnlyTranscript = transcript.toList(),
                        ),
                        detectedAids = detectedAids,
                        transcript = transcript,
                    )
                }
            }
        }

        // 2. BNI TapCash / SG EZ-Link (CEPAS)
        run {
            val selHex = HexCodec.encode(ApduCommand.selectAid(HexCodec.decode(EMoneyProtocolCodec.BNI_TAPCASH_AID)).toBytes())
            val sel = send("CEPAS SELECT AID", selHex)
            val purse = send("CEPAS GET PURSE", EMoneyProtocolCodec.BNI_CMD_GET_PURSE)
            val parsedPurse = purse?.takeIf { it.isSuccess }?.let { EMoneyProtocolCodec.parseBniTapCashPurse(it.data) }
            if (parsedPurse != null) {
                if (sel != null && sel.isSuccess) recordAid(EMoneyProtocolCodec.BNI_TAPCASH_AID, sel)
                val logResp = send("CEPAS GET LOG", EMoneyProtocolCodec.BNI_CMD_GET_LOG)
                val txns = logResp?.takeIf { it.isSuccess }?.let { EMoneyProtocolCodec.parseBniTapCashLogs(it.data) }.orEmpty()
                val looksLikeSgEzLink = parsedPurse.cardNumber?.let {
                    it.startsWith("100") || it.startsWith("111")
                } == true && parsedPurse.balanceMinorUnits in -500L..100_000L
                val issuer = if (looksLikeSgEzLink) EMoneyIssuer.SG_EZLINK else EMoneyIssuer.BNI_TAPCASH
                return ProbeResult(
                    eMoney = EMoneyData(
                        issuer = issuer,
                        cardGeneration = if (looksLikeSgEzLink) "CEPAS 2.0" else "CEPAS",
                        balanceMinorUnits = parsedPurse.balanceMinorUnits,
                        currencyCode = issuer.defaultCurrencyCode,
                        cardNumber = parsedPurse.cardNumber,
                        lastCheckedEpochMs = nowEpochMs,
                        transactions = txns,
                        readOnlyTranscript = transcript.toList(),
                    ),
                    detectedAids = detectedAids,
                    transcript = transcript,
                )
            }
        }

        // 3. BCA Flazz (Gen 1 & Gen 2)
        for ((aid, genLabel, balCmd) in listOf(
            Triple(EMoneyProtocolCodec.BCA_FLAZZ_AID_GEN2, "Gen 2", EMoneyProtocolCodec.BCA_CMD_READ_BALANCE_GEN2),
            Triple(EMoneyProtocolCodec.BCA_FLAZZ_AID_GEN1, "Gen 1/2", EMoneyProtocolCodec.BCA_CMD_READ_BALANCE_GEN1),
        )) {
            val selHex = HexCodec.encode(ApduCommand.selectAid(HexCodec.decode(aid)).toBytes())
            val sel = send("BCA Flazz $genLabel SELECT", selHex)
            if (sel != null && sel.isSuccess) {
                var balResp = send("BCA Flazz READ BALANCE", balCmd)
                var bal = balResp?.takeIf { it.isSuccess }?.let { EMoneyProtocolCodec.parseBcaFlazzBalance(it.data) }
                if (bal == null) {
                    val altCmd = if (balCmd == EMoneyProtocolCodec.BCA_CMD_READ_BALANCE_GEN2) {
                        EMoneyProtocolCodec.BCA_CMD_READ_BALANCE_GEN1
                    } else {
                        EMoneyProtocolCodec.BCA_CMD_READ_BALANCE_GEN2
                    }
                    balResp = send("BCA Flazz ALT READ BALANCE", altCmd)
                    bal = balResp?.takeIf { it.isSuccess }?.let { EMoneyProtocolCodec.parseBcaFlazzBalance(it.data) }
                }
                if (bal != null) {
                    recordAid(aid, sel)
                    val numResp = send("BCA Flazz READ CARD NO", EMoneyProtocolCodec.BCA_CMD_READ_CARD_NO_1)
                        ?.takeIf { it.isSuccess }
                        ?: send("BCA Flazz READ CARD NO ALT", EMoneyProtocolCodec.BCA_CMD_READ_CARD_NO_2)
                    val cardNum = numResp?.takeIf { it.isSuccess }?.let { EMoneyProtocolCodec.parseBcaFlazzCardNumber(it.data) }
                    return ProbeResult(
                        eMoney = EMoneyData(
                            issuer = EMoneyIssuer.BCA_FLAZZ,
                            cardGeneration = genLabel,
                            balanceMinorUnits = bal,
                            currencyCode = "IDR",
                            cardNumber = cardNum,
                            lastCheckedEpochMs = nowEpochMs,
                            readOnlyTranscript = transcript.toList(),
                        ),
                        detectedAids = detectedAids,
                        transcript = transcript,
                    )
                }
            }
        }

        // 4. BRI BRIZZI (DESFire ISO-wrapped)
        run {
            val sel = send("BRIZZI SELECT APP", EMoneyProtocolCodec.BRI_BRIZZI_SELECT_APP)
            if (sel != null && (sel.isSuccess || sel.statusWordHex == "9100")) {
                val valResp = send("BRIZZI GET VALUE", EMoneyProtocolCodec.BRI_BRIZZI_GET_VALUE_FILE1)
                val valBal = valResp?.takeIf { it.isSuccess || it.statusWordHex == "9100" }
                    ?.let { EMoneyProtocolCodec.parseBriBrizziBalance(it.data, littleEndian = true) }
                val bal = valBal ?: run {
                    val rdResp = send("BRIZZI READ DATA", EMoneyProtocolCodec.BRI_BRIZZI_READ_DATA_FILE1)
                    rdResp?.takeIf { it.isSuccess || it.statusWordHex == "9100" }
                        ?.let { EMoneyProtocolCodec.parseBriBrizziBalance(it.data, littleEndian = false) }
                }
                if (bal != null) {
                    val infoResp = send("BRIZZI READ INFO", EMoneyProtocolCodec.BRI_BRIZZI_READ_INFO_FILE0)
                    val cardNum = infoResp?.takeIf { it.isSuccess || it.statusWordHex == "9100" }
                        ?.let { EMoneyProtocolCodec.parseBriBrizziCardNumber(it.data) }
                    return ProbeResult(
                        eMoney = EMoneyData(
                            issuer = EMoneyIssuer.BRI_BRIZZI,
                            cardGeneration = "DESFire",
                            balanceMinorUnits = bal,
                            currencyCode = "IDR",
                            cardNumber = cardNum,
                            lastCheckedEpochMs = nowEpochMs,
                            readOnlyTranscript = transcript.toList(),
                        ),
                        detectedAids = detectedAids,
                        transcript = transcript,
                    )
                }
            }
        }

        // 5. Bank DKI JakCard
        run {
            val selHex = HexCodec.encode(ApduCommand.selectAid(HexCodec.decode(EMoneyProtocolCodec.JAKCARD_AID)).toBytes())
            val sel = send("JakCard SELECT AID", selHex)
            if (sel != null && sel.isSuccess) {
                val balResp = send("JakCard READ BALANCE", EMoneyProtocolCodec.JAKCARD_CMD_READ_BINARY_BAL)
                val bal = balResp?.takeIf { it.isSuccess }?.let { EMoneyProtocolCodec.parseJakCardBalance(it.data, littleEndian = false) }
                if (bal != null) {
                    recordAid(EMoneyProtocolCodec.JAKCARD_AID, sel)
                    return ProbeResult(
                        eMoney = EMoneyData(
                            issuer = EMoneyIssuer.BANK_DKI_JAKCARD,
                            cardGeneration = "ISO-DEP",
                            balanceMinorUnits = bal,
                            currencyCode = "IDR",
                            lastCheckedEpochMs = nowEpochMs,
                            readOnlyTranscript = transcript.toList(),
                        ),
                        detectedAids = detectedAids,
                        transcript = transcript,
                    )
                }
            }
            val dfSel = send("JakCard DESFire SELECT", EMoneyProtocolCodec.JAKCARD_DESFIRE_SELECT_APP)
            if (dfSel != null && (dfSel.isSuccess || dfSel.statusWordHex == "9100")) {
                val balResp = send("JakCard GET VALUE", EMoneyProtocolCodec.JAKCARD_CMD_GET_VALUE)
                val bal = balResp?.takeIf { it.isSuccess || it.statusWordHex == "9100" }
                    ?.let { EMoneyProtocolCodec.parseJakCardBalance(it.data, littleEndian = true) }
                if (bal != null) {
                    return ProbeResult(
                        eMoney = EMoneyData(
                            issuer = EMoneyIssuer.BANK_DKI_JAKCARD,
                            cardGeneration = "DESFire",
                            balanceMinorUnits = bal,
                            currencyCode = "IDR",
                            lastCheckedEpochMs = nowEpochMs,
                            readOnlyTranscript = transcript.toList(),
                        ),
                        detectedAids = detectedAids,
                        transcript = transcript,
                    )
                }
            }
        }

        // 6. EMV Bank Card Read-Only Public Metadata (no balance stored on chip)
        run {
            val ppseSel = HexCodec.encode(ApduCommand.selectAid(HexCodec.decode(EMoneyProtocolCodec.EMV_PPSE_AID)).toBytes())
            val resp = send("EMV SELECT PPSE", ppseSel)
            if (resp != null && resp.isSuccess) {
                val summary = EMoneyProtocolCodec.parseEmvPpseSummary(resp.data)
                if (summary != null) {
                    recordAid(summary.aidHex ?: EMoneyProtocolCodec.EMV_PPSE_AID, resp)
                    return ProbeResult(
                        eMoney = EMoneyData(
                            issuer = EMoneyIssuer.EMV_BANK_CARD,
                            cardGeneration = summary.applicationLabel ?: "EMV Contactless",
                            balanceMinorUnits = 0L,
                            currencyCode = "INTL",
                            cardNumber = summary.maskedPan,
                            lastCheckedEpochMs = nowEpochMs,
                            readOnlyTranscript = transcript.toList(),
                            notes = buildString {
                                append("Bank debit/credit cards store account balances server-side; chip exposes public metadata only.")
                                summary.applicationLabel?.let { append(" App: $it.") }
                                summary.expiryYyMm?.let { append(" Exp: $it.") }
                            },
                        ),
                        detectedAids = detectedAids,
                        transcript = transcript,
                    )
                }
            }
        }

        return ProbeResult(eMoney = null, detectedAids = detectedAids, transcript = transcript)
    }

    private fun readFelicaEMoney(
        nfcF: NfcF,
        idm: ByteArray,
        systemCodeHex: String?,
        nowEpochMs: Long,
    ): ProbeResult? {
        if (idm.size != 8) return null
        val transcript = mutableListOf<ApduExchange>()
        nfcF.connect()
        nfcF.timeout = 4000
        return try {
            val sys = systemCodeHex?.uppercase().orEmpty()
            // 1. KMT Commuter Line (or generic check on 0x100B)
            if (sys == "8008" || sys == "90B7" || sys.isEmpty()) {
                val cmd = EMoneyProtocolCodec.buildFelicaReadWithoutEncryption(
                    idm = idm,
                    serviceCode = EMoneyProtocolCodec.FELICA_SERVICE_KMT_BALANCE,
                    blockCount = 1,
                )
                val t0 = System.currentTimeMillis()
                val resp = runCatching { nfcF.transceive(cmd) }.getOrNull()
                if (resp != null) {
                    transcript += ApduExchange(
                        commandHex = HexCodec.encode(cmd),
                        responseHex = HexCodec.encode(resp),
                        statusWord = if (resp.size >= 12) "%02X%02X".format(resp[10], resp[11]) else "",
                        durationMs = System.currentTimeMillis() - t0,
                        label = "FeliCa KMT READ 0x100B",
                    )
                    val bal = EMoneyProtocolCodec.parseFelicaKmtBlock(resp)
                    if (bal != null) {
                        return ProbeResult(
                            eMoney = EMoneyData(
                                issuer = EMoneyIssuer.KMT_COMMUTER,
                                cardGeneration = "FeliCa",
                                balanceMinorUnits = bal,
                                currencyCode = "IDR",
                                cardNumber = HexCodec.encode(idm),
                                lastCheckedEpochMs = nowEpochMs,
                                readOnlyTranscript = transcript,
                            ),
                            detectedAids = emptyList(),
                            transcript = transcript,
                        )
                    }
                }
            }

            // 1b. Hong Kong Octopus (FeliCa 0x8008, Service 0x0117)
            if (sys == "8008" || sys.isEmpty()) {
                val cmd = EMoneyProtocolCodec.buildFelicaReadWithoutEncryption(
                    idm = idm,
                    serviceCode = EMoneyProtocolCodec.FELICA_SERVICE_OCTOPUS,
                    blockCount = 1,
                )
                val t0 = System.currentTimeMillis()
                val resp = runCatching { nfcF.transceive(cmd) }.getOrNull()
                if (resp != null) {
                    transcript += ApduExchange(
                        commandHex = HexCodec.encode(cmd),
                        responseHex = HexCodec.encode(resp),
                        statusWord = if (resp.size >= 12) "%02X%02X".format(resp[10], resp[11]) else "",
                        durationMs = System.currentTimeMillis() - t0,
                        label = "FeliCa Octopus READ 0x0117",
                    )
                    val tenths = EMoneyProtocolCodec.parseFelicaOctopusBlock(resp)
                    if (tenths != null) {
                        return ProbeResult(
                            eMoney = EMoneyData(
                                issuer = EMoneyIssuer.HK_OCTOPUS,
                                cardGeneration = "FeliCa 8008",
                                balanceMinorUnits = tenths,
                                currencyCode = "HKD",
                                cardNumber = HexCodec.encode(idm),
                                lastCheckedEpochMs = nowEpochMs,
                                readOnlyTranscript = transcript,
                            ),
                            detectedAids = emptyList(),
                            transcript = transcript,
                        )
                    }
                }
            }

            // 2. Japan FeliCa Transit IC (Suica/PASMO/ICOCA, Service 0x090F)
            if (sys == "0003" || sys.isEmpty()) {
                val cmd = EMoneyProtocolCodec.buildFelicaReadWithoutEncryption(
                    idm = idm,
                    serviceCode = EMoneyProtocolCodec.FELICA_SERVICE_SUICA_HISTORY,
                    blockCount = 10,
                )
                val t0 = System.currentTimeMillis()
                val resp = runCatching { nfcF.transceive(cmd) }.getOrNull()
                if (resp != null) {
                    transcript += ApduExchange(
                        commandHex = HexCodec.encode(cmd),
                        responseHex = HexCodec.encode(resp),
                        statusWord = if (resp.size >= 12) "%02X%02X".format(resp[10], resp[11]) else "",
                        durationMs = System.currentTimeMillis() - t0,
                        label = "FeliCa Transit READ 0x090F",
                    )
                    val parsed = EMoneyProtocolCodec.parseFelicaSuicaBlocks(resp)
                    if (parsed != null) {
                        return ProbeResult(
                            eMoney = EMoneyData(
                                issuer = EMoneyIssuer.FELICA_TRANSIT_JP,
                                cardGeneration = "FeliCa 0003",
                                balanceMinorUnits = parsed.first,
                                currencyCode = "JPY",
                                cardNumber = HexCodec.encode(idm),
                                lastCheckedEpochMs = nowEpochMs,
                                transactions = parsed.second,
                                readOnlyTranscript = transcript,
                            ),
                            detectedAids = emptyList(),
                            transcript = transcript,
                        )
                    }
                }
            }

            ProbeResult(eMoney = null, detectedAids = emptyList(), transcript = transcript)
        } finally {
            runCatching { nfcF.close() }
        }
    }
}
