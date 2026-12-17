package io.github.yada912.cardscanner.model.codec

object HexCodec {
    private val HEX_CHARS = "0123456789ABCDEF".toCharArray()

    fun encode(bytes: ByteArray, separator: String = ""): String {
        if (bytes.isEmpty()) return ""
        val sb = StringBuilder(bytes.size * (2 + separator.length))
        for (i in bytes.indices) {
            if (i > 0 && separator.isNotEmpty()) sb.append(separator)
            val v = bytes[i].toInt() and 0xFF
            sb.append(HEX_CHARS[v ushr 4])
            sb.append(HEX_CHARS[v and 0x0F])
        }
        return sb.toString()
    }

    fun normalize(hex: String): String {
        val cleaned = buildString(hex.length) {
            val trimmed = hex.trim()
            val start = if (trimmed.startsWith("0x", ignoreCase = true)) 2 else 0
            for (i in start until trimmed.length) {
                val c = trimmed[i]
                if (!c.isWhitespace() && c != ':' && c != '-' && c != '_') {
                    append(c.uppercaseChar())
                }
            }
        }
        return cleaned
    }

    fun isValidHex(hex: String): Boolean {
        val clean = normalize(hex)
        if (clean.length % 2 != 0) return false
        return clean.all { it in '0'..'9' || it in 'A'..'F' }
    }

    fun decode(hex: String): ByteArray {
        val clean = normalize(hex)
        require(clean.length % 2 == 0) { "Hex string must have even length, got ${clean.length}" }
        val result = ByteArray(clean.length / 2)
        for (i in result.indices) {
            val hi = hexDigit(clean[i * 2])
            val lo = hexDigit(clean[i * 2 + 1])
            result[i] = ((hi shl 4) or lo).toByte()
        }
        return result
    }

    fun decodeOrNull(hex: String?): ByteArray? {
        if (hex == null) return null
        return runCatching { decode(hex) }.getOrNull()
    }

    fun shortToBigEndianBytes(value: Int): ByteArray = byteArrayOf(
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte(),
    )

    fun intToBigEndianBytes(value: Int): ByteArray = byteArrayOf(
        ((value ushr 24) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte(),
    )

    fun bigEndianBytesToInt(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): Int {
        require(offset >= 0 && length in 1..4 && offset + length <= bytes.size) {
            "Invalid offset=$offset, length=$length for byte array of size ${bytes.size}"
        }
        var value = 0
        for (i in 0 until length) {
            value = (value shl 8) or (bytes[offset + i].toInt() and 0xFF)
        }
        return value
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'A'..'F' -> c - 'A' + 10
        in 'a'..'f' -> c - 'a' + 10
        else -> throw IllegalArgumentException("Invalid hex character: '$c'")
    }
}
