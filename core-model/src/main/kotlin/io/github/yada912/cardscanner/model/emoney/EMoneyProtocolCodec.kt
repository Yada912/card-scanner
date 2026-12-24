package io.github.yada912.cardscanner.model.emoney

import io.github.yada912.cardscanner.model.EMoneyTransaction
import io.github.yada912.cardscanner.model.analysis.NfcProtocolAnalyzer
import io.github.yada912.cardscanner.model.codec.HexCodec
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Pure-Kotlin, strictly READ-ONLY protocol builders and response decoders
 * for regional e-money and transit smartcards (Indonesian ISO-DEP prepaid cards,
 * Singapore CEPAS/EZ-Link, Hong Kong Octopus, Japan FeliCa IC, and EMV public metadata).
 *
 * Security / Scope invariant: contains ZERO write, credit, debit, or load commands.
 */
object EMoneyProtocolCodec {

    // --- ISO-DEP AIDs & Read-Only Commands ---
    const val MANDIRI_AID_8 = "0000000000000001"
    const val MANDIRI_AID_7 = "00000000000001"
    const val MANDIRI_CMD_READ_INFO = "00B300003F"
    const val MANDIRI_CMD_READ_BALANCE = "00B500000A"

    const val BNI_TAPCASH_AID = "A000000341000101"
    const val SG_EZLINK_AID = "A000000341000101"
    const val BNI_CMD_GET_PURSE = "9032030000"
    const val BNI_CMD_GET_LOG = "903203000100"

    const val BCA_FLAZZ_AID_GEN1 = "A0000000180F0000018001"
    const val BCA_FLAZZ_AID_GEN2 = "A000000018434D"
    const val BCA_CMD_READ_BALANCE_GEN1 = "5A00000004"
    const val BCA_CMD_READ_BALANCE_GEN2 = "805C000204"
    const val BCA_CMD_READ_CARD_NO_1 = "00B0000008"
    const val BCA_CMD_READ_CARD_NO_2 = "00B0010008"

    const val BRI_BRIZZI_SELECT_APP = "905A00000300000100"
    const val BRI_BRIZZI_READ_INFO_FILE0 = "90BD0000070000000017000000"
    const val BRI_BRIZZI_GET_VALUE_FILE1 = "906C0000010100"
    const val BRI_BRIZZI_READ_DATA_FILE1 = "90BD0000070100000004000000"

    const val JAKCARD_AID = "D360000001000001"
    const val JAKCARD_DESFIRE_SELECT_APP = "905A00000301000000"
    const val JAKCARD_CMD_READ_BINARY_BAL = "00B0000004"
    const val JAKCARD_CMD_GET_VALUE = "906C0000010100"

    const val EMV_PPSE_AID = "325041592E5359532E4444463031"

    // --- FeliCa Service Codes ---
    const val FELICA_SERVICE_KMT_BALANCE = 0x100B
    const val FELICA_SERVICE_SUICA_HISTORY = 0x090F
    const val FELICA_SERVICE_OCTOPUS = 0x0117

    private const val MAX_SANE_IDR_BALANCE = 50_000_000L
    private const val MAX_SANE_SGD_CENTS = 100_000L // S$1,000.00
    private const val CEPAS_EPOCH_SECONDS = 788918400L // 1995-01-01T00:00:00Z
    private val CEPAS_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneOffset.UTC)

    /** Decodes packed BCD nibbles into digits. Returns null if any nibble > 9. */
    fun decodeBcdDigits(bytes: ByteArray, offset: Int, length: Int): String? {
        if (offset < 0 || length <= 0 || offset + length > bytes.size) return null
        val sb = StringBuilder(length * 2)
        for (i in offset until offset + length) {
            val b = bytes[i].toInt() and 0xFF
            val hi = (b ushr 4) and 0x0F
            val lo = b and 0x0F
            if (hi > 9 || lo > 9) return null
            sb.append(hi).append(lo)
        }
        return sb.toString()
    }

    /** Mandiri e-Money: 4-byte little-endian balance at bytes 0..3. */
    fun parseMandiriBalance(data: ByteArray): Long? {
        if (data.size < 4) return null
        val balance = (data[0].toLong() and 0xFF) or
            ((data[1].toLong() and 0xFF) shl 8) or
            ((data[2].toLong() and 0xFF) shl 16) or
            ((data[3].toLong() and 0xFF) shl 24)
        return balance.takeIf { it in 0..MAX_SANE_IDR_BALANCE }
    }

    /** Mandiri e-Money: 16-digit BCD card number at bytes 0..7. */
    fun parseMandiriCardNumber(data: ByteArray): String? {
        if (data.size < 8) return null
        return decodeBcdDigits(data, 0, 8)?.takeIf { it.any { ch -> ch != '0' } }
    }

    data class CepasPurseResult(
        val balanceMinorUnits: Long,
        val cardNumber: String?,
    )

    /**
     * BNI TapCash (CEPAS):
     * - Bytes 2..4: 3-byte signed big-endian purse balance
     * - Bytes 8..15: 8-byte BCD Card Application Number (CAN)
     */
    fun parseBniTapCashPurse(data: ByteArray): CepasPurseResult? {
        if (data.size < 5) return null
        var raw = ((data[2].toInt() and 0xFF) shl 16) or
            ((data[3].toInt() and 0xFF) shl 8) or
            (data[4].toInt() and 0xFF)
        if ((raw and 0x800000) != 0) {
            raw = raw or 0xFF000000.toInt()
        }
        val balance = raw.toLong()
        if (balance !in -500_000L..MAX_SANE_IDR_BALANCE) return null
        val can = if (data.size >= 16) {
            decodeBcdDigits(data, 8, 8)?.takeIf { it.any { ch -> ch != '0' } }
        } else {
            null
        }
        return CepasPurseResult(balanceMinorUnits = balance, cardNumber = can)
    }

    /**
     * Singapore EZ-Link / NETS FlashPay (CEPAS 2.0):
     * Returns purse balance in SGD cents (e.g. 1250 -> S$12.50) and 16-digit CAN.
     */
    fun parseSgEzLinkPurse(data: ByteArray): CepasPurseResult? {
        val parsed = parseBniTapCashPurse(data) ?: return null
        if (parsed.balanceMinorUnits !in -500L..MAX_SANE_SGD_CENTS) return null
        return parsed
    }

    /**
     * BNI TapCash / CEPAS transaction log parser (16 bytes per record):
     * - Byte 0: transaction type
     * - Bytes 1..3: 3-byte signed big-endian amount
     * - Bytes 4..7: 4-byte unsigned BE seconds since 1995-01-01T00:00:00Z
     */
    fun parseBniTapCashLogs(data: ByteArray): List<EMoneyTransaction> {
        val result = mutableListOf<EMoneyTransaction>()
        var offset = 0
        while (offset + 16 <= data.size) {
            val slice = data.copyOfRange(offset, offset + 16)
            offset += 16
            if (slice.all { it == 0.toByte() }) continue

            val typeByte = slice[0].toInt() and 0xFF
            val typeLabel = when (typeByte) {
                0x30 -> "Payment"
                0x31 -> "Top-Up"
                0x32 -> "Refund"
                0x33 -> "Purchase"
                0x75, 0x76 -> "Debit"
                else -> "Txn 0x%02X".format(typeByte)
            }
            var rawAmt = ((slice[1].toInt() and 0xFF) shl 16) or
                ((slice[2].toInt() and 0xFF) shl 8) or
                (slice[3].toInt() and 0xFF)
            if ((rawAmt and 0x800000) != 0) rawAmt = rawAmt or 0xFF000000.toInt()
            val sec = ((slice[4].toLong() and 0xFF) shl 24) or
                ((slice[5].toLong() and 0xFF) shl 16) or
                ((slice[6].toLong() and 0xFF) shl 8) or
                (slice[7].toLong() and 0xFF)
            val tsText = if (sec > 0) {
                runCatching {
                    CEPAS_DATE_FORMAT.format(Instant.ofEpochSecond(CEPAS_EPOCH_SECONDS + sec))
                }.getOrNull()
            } else {
                null
            }
            result += EMoneyTransaction(
                timestampText = tsText,
                amountMinorUnits = rawAmt.toLong(),
                typeLabel = typeLabel,
                rawHex = HexCodec.encode(slice),
            )
        }
        return result
    }

    /** BCA Flazz (Gen 1 & Gen 2): 4-byte big-endian unsigned IDR balance at bytes 0..3. */
    fun parseBcaFlazzBalance(data: ByteArray): Long? {
        if (data.size < 4) return null
        val balance = ((data[0].toLong() and 0xFF) shl 24) or
            ((data[1].toLong() and 0xFF) shl 16) or
            ((data[2].toLong() and 0xFF) shl 8) or
            (data[3].toLong() and 0xFF)
        return balance.takeIf { it in 0..MAX_SANE_IDR_BALANCE }
    }

    /** BCA Flazz card number: 8-byte BCD digits. */
    fun parseBcaFlazzCardNumber(data: ByteArray): String? {
        if (data.size < 8) return null
        return decodeBcdDigits(data, 0, 8)?.takeIf { it.any { ch -> ch != '0' } }
    }

    /** BRI BRIZZI info file (File 0): 16-digit BCD card number at bytes 3..10. */
    fun parseBriBrizziCardNumber(data: ByteArray): String? {
        if (data.size < 11) return null
        return decodeBcdDigits(data, 3, 8)?.takeIf { it.any { ch -> ch != '0' } }
    }

    /** BRI BRIZZI / DESFire GetValue (little-endian 4-byte) or ReadData (big-endian 4-byte). */
    fun parseBriBrizziBalance(data: ByteArray, littleEndian: Boolean): Long? {
        if (data.size < 4) return null
        val balance = if (littleEndian) {
            (data[0].toLong() and 0xFF) or
                ((data[1].toLong() and 0xFF) shl 8) or
                ((data[2].toLong() and 0xFF) shl 16) or
                ((data[3].toLong() and 0xFF) shl 24)
        } else {
            ((data[0].toLong() and 0xFF) shl 24) or
                ((data[1].toLong() and 0xFF) shl 16) or
                ((data[2].toLong() and 0xFF) shl 8) or
                (data[3].toLong() and 0xFF)
        }
        return balance.takeIf { it in 0..MAX_SANE_IDR_BALANCE }
    }

    /** Bank DKI JakCard: 4-byte balance (supports BE binary read or LE DESFire GetValue). */
    fun parseJakCardBalance(data: ByteArray, littleEndian: Boolean): Long? =
        parseBriBrizziBalance(data, littleEndian)

    /**
     * Builds a FeliCa Read Without Encryption (command 0x06) frame for sequential blocks 0..blockCount-1.
     */
    fun buildFelicaReadWithoutEncryption(
        idm: ByteArray,
        serviceCode: Int,
        blockCount: Int,
    ): ByteArray {
        require(idm.size == 8) { "FeliCa IDm must be 8 bytes" }
        val count = blockCount.coerceIn(1, 12)
        val totalLen = 1 + 1 + 8 + 1 + 2 + 1 + (count * 2)
        val cmd = ByteArray(totalLen)
        var i = 0
        cmd[i++] = totalLen.toByte()
        cmd[i++] = 0x06.toByte() // Read Without Encryption
        idm.copyInto(cmd, destinationOffset = i)
        i += 8
        cmd[i++] = 0x01.toByte() // Number of services
        // Service code in little-endian
        cmd[i++] = (serviceCode and 0xFF).toByte()
        cmd[i++] = ((serviceCode ushr 8) and 0xFF).toByte()
        cmd[i++] = count.toByte()
        for (blk in 0 until count) {
            cmd[i++] = 0x80.toByte() // 2-byte block list element, access mode 0
            cmd[i++] = blk.toByte()
        }
        return cmd
    }

    /**
     * Parses a KMT Commuter Line FeliCa Read Without Encryption response (Service 0x100B).
     * Response format: [len, 0x07, IDm(8), status1, status2, blockCount, blocks(16*n)]
     * Balance is stored as LE uint32 at bytes 0..3 of block 0.
     */
    fun parseFelicaKmtBlock(response: ByteArray): Long? {
        if (response.size < 13 + 16) return null
        if (response[1] != 0x07.toByte()) return null
        if (response[10] != 0x00.toByte() || response[11] != 0x00.toByte()) return null
        val blockCount = response[12].toInt() and 0xFF
        if (blockCount < 1) return null
        val b = 13
        val balance = (response[b].toLong() and 0xFF) or
            ((response[b + 1].toLong() and 0xFF) shl 8) or
            ((response[b + 2].toLong() and 0xFF) shl 16) or
            ((response[b + 3].toLong() and 0xFF) shl 24)
        return balance.takeIf { it in 0..MAX_SANE_IDR_BALANCE }
    }

    /**
     * Parses Hong Kong Octopus FeliCa Read Without Encryption response (Service 0x0117).
     * Balance in 0.1 HKD tenths = BE uint32(block[0..3]) - 350.
     */
    fun parseFelicaOctopusBlock(response: ByteArray): Long? {
        if (response.size < 13 + 16) return null
        if (response[1] != 0x07.toByte()) return null
        if (response[10] != 0x00.toByte() || response[11] != 0x00.toByte()) return null
        val blockCount = response[12].toInt() and 0xFF
        if (blockCount < 1) return null
        val b = 13
        val raw = ((response[b].toLong() and 0xFF) shl 24) or
            ((response[b + 1].toLong() and 0xFF) shl 16) or
            ((response[b + 2].toLong() and 0xFF) shl 8) or
            (response[b + 3].toLong() and 0xFF)
        val tenths = raw - 350L
        return tenths.takeIf { it in -500L..30_000L }
    }

    /**
     * Parses Japan FeliCa Transit IC (Suica/PASMO/ICOCA/Kitaca/TOICA/SUGOCA/nimoca/Hayakaken)
     * history response (Service 0x090F).
     * Each 16-byte block:
     * - Byte 0: terminal / operator family hint
     * - Byte 1: process type
     * - Bytes 4..5: packed date (year-2000: 7 bits, month: 4 bits, day: 5 bits)
     * - Bytes 10..11: balance in JPY (little-endian uint16)
     */
    fun parseFelicaSuicaBlocks(response: ByteArray): Pair<Long, List<EMoneyTransaction>>? {
        if (response.size < 13 + 16) return null
        if (response[1] != 0x07.toByte()) return null
        if (response[10] != 0x00.toByte() || response[11] != 0x00.toByte()) return null
        val blockCount = response[12].toInt() and 0xFF
        if (blockCount < 1 || response.size < 13 + blockCount * 16) return null

        val txns = mutableListOf<EMoneyTransaction>()
        for (idx in 0 until blockCount) {
            val offset = 13 + idx * 16
            val blk = response.copyOfRange(offset, offset + 16)
            if (blk.all { it == 0.toByte() }) continue

            val terminal = blk[0].toInt() and 0xFF
            val regionHint = when (terminal) {
                0x03 -> "JR/Rail"
                0x05 -> "Bus"
                0x16 -> "Rail Gate"
                0xC7 -> "POS"
                0xC8 -> "Vending"
                else -> null
            }
            val proc = blk[1].toInt() and 0xFF
            val typeLabel = when (proc) {
                0x01, 0x07 -> if (regionHint != null) "Fare ($regionHint)" else "Fare"
                0x02 -> "Charge / Top-Up"
                0x0F -> "Bus Fare"
                0x1F -> "Mobile / Auto-Charge"
                0x46 -> "POS Purchase"
                0x48 -> "Vending"
                else -> "Transit 0x%02X".format(proc)
            }
            val dateWord = ((blk[4].toInt() and 0xFF) shl 8) or (blk[5].toInt() and 0xFF)
            val year = 2000 + ((dateWord ushr 9) and 0x7F)
            val month = (dateWord ushr 5) and 0x0F
            val day = dateWord and 0x1F
            val dateText = if (month in 1..12 && day in 1..31) {
                "%04d-%02d-%02d".format(year, month, day)
            } else {
                null
            }
            val bal = ((blk[10].toInt() and 0xFF) or ((blk[11].toInt() and 0xFF) shl 8)).toLong()
            txns += EMoneyTransaction(
                timestampText = dateText,
                balanceAfterMinorUnits = bal,
                typeLabel = typeLabel,
                rawHex = HexCodec.encode(blk),
            )
        }
        val latestBalance = txns.firstOrNull()?.balanceAfterMinorUnits ?: return null
        return latestBalance to txns
    }

    data class EmvMetadataSummary(
        val aidHex: String?,
        val applicationLabel: String?,
        val maskedPan: String? = null,
        val expiryYyMm: String? = null,
    )

    /**
     * Parses public EMV PPSE (2PAY.SYS.DDF01) FCI BER-TLV response for read-only metadata display.
     * Never returns CVV or full unmasked PAN.
     */
    fun parseEmvPpseSummary(fciBytes: ByteArray): EmvMetadataSummary? {
        if (fciBytes.isEmpty()) return null
        val nodes = NfcProtocolAnalyzer.parseBerTlv(HexCodec.encode(fciBytes))
        if (nodes.isEmpty()) return null

        var foundAid: String? = null
        var foundLabel: String? = null
        var foundMaskedPan: String? = null
        var foundExpiry: String? = null

        fun walk(list: List<NfcProtocolAnalyzer.TlvNode>) {
            for (n in list) {
                when (n.tagHex) {
                    "4F" -> if (foundAid == null) foundAid = n.valueHex
                    "50" -> if (foundLabel == null) foundLabel = n.asciiPreview?.trim()?.takeIf { it.isNotEmpty() }
                    "5A" -> if (foundMaskedPan == null) {
                        val rawDigits = n.valueHex.trimEnd('F', 'f')
                        if (rawDigits.length >= 10) {
                            foundMaskedPan = "${rawDigits.take(4)} •••• •••• ${rawDigits.takeLast(4)}"
                        }
                    }
                    "5F24" -> if (foundExpiry == null && n.valueHex.length >= 4) {
                        foundExpiry = "${n.valueHex.substring(0, 2)}/${n.valueHex.substring(2, 4)}"
                    }
                }
                if (n.children.isNotEmpty()) walk(n.children)
            }
        }
        walk(nodes)
        if (foundAid == null && foundLabel == null) return null
        return EmvMetadataSummary(
            aidHex = foundAid,
            applicationLabel = foundLabel,
            maskedPan = foundMaskedPan,
            expiryYyMm = foundExpiry,
        )
    }
}
