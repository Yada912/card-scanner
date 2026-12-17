package io.github.yada912.cardscanner.model.codec

import java.security.MessageDigest

object CrcUtils {
    /**
     * Computes ISO/IEC 14443-A 2-byte CRC_A (initial value 0x6363, LSB first).
     */
    fun crc16A(data: ByteArray): ByteArray {
        var crc = 0x6363
        for (b in data) {
            var ch = (b.toInt() and 0xFF) xor (crc and 0xFF)
            ch = (ch xor (ch shl 4)) and 0xFF
            crc = (crc ushr 8) xor (ch shl 8) xor (ch shl 3) xor (ch ushr 4)
            crc = crc and 0xFFFF
        }
        return byteArrayOf(
            (crc and 0xFF).toByte(),
            ((crc ushr 8) and 0xFF).toByte(),
        )
    }

    fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    fun sha256Hex(bytes: ByteArray): String = HexCodec.encode(sha256(bytes))
}

data class MifareAccessBitsInfo(
    val isValid: Boolean,
    val c1Nibble: Int,
    val c2Nibble: Int,
    val c3Nibble: Int,
    val trailerPermBits: Triple<Int, Int, Int>,
)

object MifareAccessBits {
    /**
     * Validates bytes 6..8 of a 16-byte MIFARE Classic sector trailer (or standalone 3-byte
     * access-bits tuple) against the inverted complement rules defined in NXP MF1S503x.
     */
    fun validateTrailer(trailerBytes: ByteArray): MifareAccessBitsInfo {
        if (trailerBytes.size != 16) {
            return MifareAccessBitsInfo(
                isValid = false,
                c1Nibble = 0,
                c2Nibble = 0,
                c3Nibble = 0,
                trailerPermBits = Triple(0, 0, 0),
            )
        }
        return validateAccessBytes(
            byte6 = trailerBytes[6].toInt() and 0xFF,
            byte7 = trailerBytes[7].toInt() and 0xFF,
            byte8 = trailerBytes[8].toInt() and 0xFF,
        )
    }

    fun validateAccessBytes(byte6: Int, byte7: Int, byte8: Int): MifareAccessBitsInfo {
        val c1Inv = byte6 and 0x0F
        val c2Inv = (byte6 ushr 4) and 0x0F
        val c3Inv = byte7 and 0x0F
        val c1 = (byte7 ushr 4) and 0x0F
        val c2 = byte8 and 0x0F
        val c3 = (byte8 ushr 4) and 0x0F

        val c1Ok = c1Inv == (c1.inv() and 0x0F)
        val c2Ok = c2Inv == (c2.inv() and 0x0F)
        val c3Ok = c3Inv == (c3.inv() and 0x0F)

        val trailerC1 = (c1 ushr 3) and 0x01
        val trailerC2 = (c2 ushr 3) and 0x01
        val trailerC3 = (c3 ushr 3) and 0x01

        return MifareAccessBitsInfo(
            isValid = c1Ok && c2Ok && c3Ok,
            c1Nibble = c1,
            c2Nibble = c2,
            c3Nibble = c3,
            trailerPermBits = Triple(trailerC1, trailerC2, trailerC3),
        )
    }

    fun encodeAccessBytes(c1Nibble: Int, c2Nibble: Int, c3Nibble: Int): ByteArray {
        val c1 = c1Nibble and 0x0F
        val c2 = c2Nibble and 0x0F
        val c3 = c3Nibble and 0x0F
        val c1Inv = c1.inv() and 0x0F
        val c2Inv = c2.inv() and 0x0F
        val c3Inv = c3.inv() and 0x0F
        return byteArrayOf(
            ((c2Inv shl 4) or c1Inv).toByte(),
            ((c1 shl 4) or c3Inv).toByte(),
            ((c3 shl 4) or c2).toByte(),
        )
    }
}
