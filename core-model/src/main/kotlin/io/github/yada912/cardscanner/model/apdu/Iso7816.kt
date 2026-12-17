package io.github.yada912.cardscanner.model.apdu

import io.github.yada912.cardscanner.model.codec.HexCodec

object Iso7816Constants {
    const val SW_OK = 0x9000
    const val SW_WRONG_LENGTH = 0x6700
    const val SW_SECURITY_STATUS_NOT_SATISFIED = 0x6982
    const val SW_CONDITIONS_NOT_SATISFIED = 0x6985
    const val SW_COMMAND_NOT_ALLOWED = 0x6986
    const val SW_WRONG_DATA = 0x6A80
    const val SW_FILE_OR_APP_NOT_FOUND = 0x6A82
    const val SW_INCORRECT_P1_P2 = 0x6A86
    const val SW_INS_NOT_SUPPORTED = 0x6D00
    const val SW_CLA_NOT_SUPPORTED = 0x6E00
    const val SW_UNKNOWN = 0x6F00

    const val INS_SELECT = 0xA4
    const val INS_READ_BINARY = 0xB0
    const val INS_UPDATE_BINARY = 0xD6
    const val INS_GET_RESPONSE = 0xC0
}

data class ApduCommand(
    val cla: Int,
    val ins: Int,
    val p1: Int,
    val p2: Int,
    val data: ByteArray = ByteArray(0),
    val le: Int? = null,
    val rawBytes: ByteArray = ByteArray(0),
) {
    val headerHex: String
        get() = HexCodec.encode(
            byteArrayOf(cla.toByte(), ins.toByte(), p1.toByte(), p2.toByte()),
        )

    val dataHex: String get() = HexCodec.encode(data)

    fun isSelectAid(): Boolean =
        (cla and 0xFC) == 0x00 && ins == Iso7816Constants.INS_SELECT && p1 == 0x04

    fun isSelectFile(): Boolean =
        (cla and 0xFC) == 0x00 && ins == Iso7816Constants.INS_SELECT && (p1 == 0x00 || p1 == 0x02)

    fun toBytes(): ByteArray {
        if (rawBytes.isNotEmpty()) return rawBytes
        val out = ArrayList<Byte>(8 + data.size)
        out.add(cla.toByte())
        out.add(ins.toByte())
        out.add(p1.toByte())
        out.add(p2.toByte())
        val needsExtended = data.size > 255 || (le != null && le > 256)
        if (data.isNotEmpty()) {
            if (needsExtended) {
                out.add(0x00)
                out.add(((data.size ushr 8) and 0xFF).toByte())
                out.add((data.size and 0xFF).toByte())
            } else {
                out.add(data.size.toByte())
            }
            data.forEach { out.add(it) }
        }
        if (le != null) {
            if (needsExtended) {
                if (data.isEmpty()) out.add(0x00)
                val encodedLe = if (le >= 65536) 0 else le
                out.add(((encodedLe ushr 8) and 0xFF).toByte())
                out.add((encodedLe and 0xFF).toByte())
            } else {
                val encodedLe = if (le >= 256) 0 else le
                out.add(encodedLe.toByte())
            }
        }
        return out.toByteArray()
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ApduCommand) return false
        return cla == other.cla &&
            ins == other.ins &&
            p1 == other.p1 &&
            p2 == other.p2 &&
            data.contentEquals(other.data) &&
            le == other.le
    }

    override fun hashCode(): Int {
        var result = cla
        result = 31 * result + ins
        result = 31 * result + p1
        result = 31 * result + p2
        result = 31 * result + data.contentHashCode()
        result = 31 * result + (le ?: 0)
        return result
    }

    companion object {
        fun parse(bytes: ByteArray): ApduCommand? {
            if (bytes.size < 4) return null
            val cla = bytes[0].toInt() and 0xFF
            val ins = bytes[1].toInt() and 0xFF
            val p1 = bytes[2].toInt() and 0xFF
            val p2 = bytes[3].toInt() and 0xFF

            if (bytes.size == 4) {
                return ApduCommand(cla, ins, p1, p2, ByteArray(0), null, bytes)
            }
            if (bytes.size == 5) {
                val rawLe = bytes[4].toInt() and 0xFF
                return ApduCommand(cla, ins, p1, p2, ByteArray(0), if (rawLe == 0) 256 else rawLe, bytes)
            }

            val b4 = bytes[4].toInt() and 0xFF
            if (b4 != 0) {
                val lc = b4
                return when (bytes.size) {
                    5 + lc -> ApduCommand(cla, ins, p1, p2, bytes.copyOfRange(5, 5 + lc), null, bytes)
                    5 + lc + 1 -> {
                        val rawLe = bytes[5 + lc].toInt() and 0xFF
                        ApduCommand(
                            cla,
                            ins,
                            p1,
                            p2,
                            bytes.copyOfRange(5, 5 + lc),
                            if (rawLe == 0) 256 else rawLe,
                            bytes,
                        )
                    }
                    else -> null
                }
            } else {
                if (bytes.size < 7) return null
                val extVal = ((bytes[5].toInt() and 0xFF) shl 8) or (bytes[6].toInt() and 0xFF)
                if (bytes.size == 7) {
                    val le = if (extVal == 0) 65536 else extVal
                    return ApduCommand(cla, ins, p1, p2, ByteArray(0), le, bytes)
                }
                val lc = extVal
                return when (bytes.size) {
                    7 + lc -> ApduCommand(cla, ins, p1, p2, bytes.copyOfRange(7, 7 + lc), null, bytes)
                    7 + lc + 2 -> {
                        val rawLe = ((bytes[7 + lc].toInt() and 0xFF) shl 8) or
                            (bytes[7 + lc + 1].toInt() and 0xFF)
                        ApduCommand(
                            cla,
                            ins,
                            p1,
                            p2,
                            bytes.copyOfRange(7, 7 + lc),
                            if (rawLe == 0) 65536 else rawLe,
                            bytes,
                        )
                    }
                    else -> null
                }
            }
        }

        fun selectAid(aid: ByteArray, includeLe: Boolean = true): ApduCommand =
            ApduCommand(
                cla = 0x00,
                ins = Iso7816Constants.INS_SELECT,
                p1 = 0x04,
                p2 = 0x00,
                data = aid,
                le = if (includeLe) 0x00 else null,
            )

        fun selectFile(fileId: ByteArray): ApduCommand =
            ApduCommand(
                cla = 0x00,
                ins = Iso7816Constants.INS_SELECT,
                p1 = 0x00,
                p2 = 0x0C,
                data = fileId,
                le = null,
            )

        fun readBinary(offset: Int, length: Int): ApduCommand =
            ApduCommand(
                cla = 0x00,
                ins = Iso7816Constants.INS_READ_BINARY,
                p1 = (offset ushr 8) and 0x7F,
                p2 = offset and 0xFF,
                data = ByteArray(0),
                le = length,
            )

        fun updateBinary(offset: Int, data: ByteArray): ApduCommand =
            ApduCommand(
                cla = 0x00,
                ins = Iso7816Constants.INS_UPDATE_BINARY,
                p1 = (offset ushr 8) and 0x7F,
                p2 = offset and 0xFF,
                data = data,
                le = null,
            )
    }
}

data class ApduResponse(
    val data: ByteArray,
    val sw1: Int,
    val sw2: Int,
) {
    val statusWord: Int get() = ((sw1 and 0xFF) shl 8) or (sw2 and 0xFF)
    val statusWordHex: String get() = "%02X%02X".format(sw1 and 0xFF, sw2 and 0xFF)
    val isSuccess: Boolean get() = statusWord == Iso7816Constants.SW_OK

    fun toBytes(): ByteArray = data + byteArrayOf(sw1.toByte(), sw2.toByte())

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ApduResponse) return false
        return sw1 == other.sw1 && sw2 == other.sw2 && data.contentEquals(other.data)
    }

    override fun hashCode(): Int = 31 * data.contentHashCode() + statusWord

    companion object {
        fun parse(raw: ByteArray): ApduResponse? {
            if (raw.size < 2) return null
            return ApduResponse(
                data = raw.copyOfRange(0, raw.size - 2),
                sw1 = raw[raw.size - 2].toInt() and 0xFF,
                sw2 = raw[raw.size - 1].toInt() and 0xFF,
            )
        }

        fun status(sw: Int): ByteArray = byteArrayOf(
            ((sw ushr 8) and 0xFF).toByte(),
            (sw and 0xFF).toByte(),
        )

        fun ok(data: ByteArray = ByteArray(0)): ByteArray =
            data + status(Iso7816Constants.SW_OK)
    }
}

data class BerTlvNode(
    val tagHex: String,
    val isConstructed: Boolean,
    val value: ByteArray,
    val children: List<BerTlvNode> = emptyList(),
) {
    val valueHex: String get() = HexCodec.encode(value)

    fun findFirst(tagHex: String): BerTlvNode? {
        val target = HexCodec.normalize(tagHex)
        if (this.tagHex == target) return this
        for (child in children) {
            val found = child.findFirst(target)
            if (found != null) return found
        }
        return null
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BerTlvNode) return false
        return tagHex == other.tagHex && value.contentEquals(other.value) && children == other.children
    }

    override fun hashCode(): Int = 31 * tagHex.hashCode() + value.contentHashCode()
}

object BerTlvParser {
    fun parse(bytes: ByteArray): List<BerTlvNode> = parseRange(bytes, 0, bytes.size)

    private fun parseRange(bytes: ByteArray, start: Int, end: Int): List<BerTlvNode> {
        val nodes = mutableListOf<BerTlvNode>()
        var offset = start
        while (offset < end) {
            val b0 = bytes[offset].toInt() and 0xFF
            if (b0 == 0x00 || b0 == 0xFF) {
                offset++
                continue
            }
            val tagStart = offset++
            val isConstructed = (b0 and 0x20) != 0
            if ((b0 and 0x1F) == 0x1F) {
                while (offset < end) {
                    val next = bytes[offset++].toInt() and 0xFF
                    if ((next and 0x80) == 0) break
                }
            }
            val tagBytes = bytes.copyOfRange(tagStart, offset)
            if (offset >= end) break

            val lenFirst = bytes[offset++].toInt() and 0xFF
            val len = if ((lenFirst and 0x80) == 0) {
                lenFirst
            } else {
                val lenBytesCount = lenFirst and 0x7F
                if (lenBytesCount == 0 || lenBytesCount > 4 || offset + lenBytesCount > end) break
                var l = 0
                for (i in 0 until lenBytesCount) {
                    l = (l shl 8) or (bytes[offset++].toInt() and 0xFF)
                }
                l
            }

            if (len < 0 || offset + len > end) break
            val value = bytes.copyOfRange(offset, offset + len)
            offset += len
            val children = if (isConstructed) parseRange(value, 0, value.size) else emptyList()
            nodes += BerTlvNode(
                tagHex = HexCodec.encode(tagBytes),
                isConstructed = isConstructed,
                value = value,
                children = children,
            )
        }
        return nodes
    }
}
