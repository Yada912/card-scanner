package io.github.yada912.cardscanner.model.codec

import io.github.yada912.cardscanner.model.NdefRecordModel
import io.github.yada912.cardscanner.model.NdefTnf
import java.io.ByteArrayOutputStream

/**
 * Pure Kotlin NFC Forum NDEF binary encoder and decoder.
 */
object NdefCodec {

    fun encode(records: List<NdefRecordModel>): ByteArray {
        if (records.isEmpty()) return ByteArray(0)
        val out = ByteArrayOutputStream()
        for (i in records.indices) {
            val rec = records[i]
            val typeBytes = HexCodec.decode(rec.typeHex)
            val idBytes = HexCodec.decode(rec.idHex)
            val payloadBytes = HexCodec.decode(rec.payloadHex)

            require(typeBytes.size <= 255) { "NDEF type length > 255: ${typeBytes.size}" }
            require(idBytes.size <= 255) { "NDEF id length > 255: ${idBytes.size}" }

            val mb = i == 0
            val me = i == records.lastIndex
            val sr = payloadBytes.size <= 255
            val il = idBytes.isNotEmpty()

            var header = rec.tnf.code and 0x07
            if (mb) header = header or 0x80
            if (me) header = header or 0x40
            if (sr) header = header or 0x10
            if (il) header = header or 0x08

            out.write(header)
            out.write(typeBytes.size and 0xFF)
            if (sr) {
                out.write(payloadBytes.size and 0xFF)
            } else {
                out.write(HexCodec.intToBigEndianBytes(payloadBytes.size))
            }
            if (il) {
                out.write(idBytes.size and 0xFF)
            }
            out.write(typeBytes)
            if (il) {
                out.write(idBytes)
            }
            out.write(payloadBytes)
        }
        return out.toByteArray()
    }

    fun decode(bytes: ByteArray): List<NdefRecordModel> {
        if (bytes.isEmpty()) return emptyList()
        val records = mutableListOf<NdefRecordModel>()
        var offset = 0
        var inChunk = false
        var chunkTnf = NdefTnf.EMPTY
        var chunkType = ByteArray(0)
        var chunkId = ByteArray(0)
        val chunkPayload = ByteArrayOutputStream()

        while (offset < bytes.size) {
            val header = bytes[offset++].toInt() and 0xFF
            val mb = (header and 0x80) != 0
            val me = (header and 0x40) != 0
            val cf = (header and 0x20) != 0
            val sr = (header and 0x10) != 0
            val il = (header and 0x08) != 0
            val tnf = NdefTnf.fromCode(header and 0x07)

            require(!mb || records.isEmpty() && !inChunk) {
                "Unexpected NDEF MB flag at offset ${offset - 1}"
            }
            require(offset < bytes.size) { "Truncated NDEF record type length" }
            val typeLen = bytes[offset++].toInt() and 0xFF

            val payloadLen = if (sr) {
                require(offset < bytes.size) { "Truncated NDEF short payload length" }
                bytes[offset++].toInt() and 0xFF
            } else {
                require(offset + 4 <= bytes.size) { "Truncated NDEF 32-bit payload length" }
                val len = HexCodec.bigEndianBytesToInt(bytes, offset, 4)
                offset += 4
                len
            }
            require(payloadLen >= 0) { "Negative NDEF payload length" }

            val idLen = if (il) {
                require(offset < bytes.size) { "Truncated NDEF id length" }
                bytes[offset++].toInt() and 0xFF
            } else {
                0
            }

            require(offset + typeLen + idLen + payloadLen <= bytes.size) {
                "Truncated NDEF record body at offset $offset"
            }

            val typeBytes = bytes.copyOfRange(offset, offset + typeLen)
            offset += typeLen
            val idBytes = bytes.copyOfRange(offset, offset + idLen)
            offset += idLen
            val payloadBytes = bytes.copyOfRange(offset, offset + payloadLen)
            offset += payloadLen

            if (cf && !inChunk) {
                inChunk = true
                chunkTnf = tnf
                chunkType = typeBytes
                chunkId = idBytes
                chunkPayload.reset()
                chunkPayload.write(payloadBytes)
            } else if (inChunk) {
                require(tnf == NdefTnf.UNCHANGED) { "Expected UNCHANGED TNF in NDEF chunk" }
                chunkPayload.write(payloadBytes)
                if (!cf) {
                    val fullPayload = chunkPayload.toByteArray()
                    inChunk = false
                    records += buildRecord(chunkTnf, chunkType, chunkId, fullPayload)
                }
            } else {
                records += buildRecord(tnf, typeBytes, idBytes, payloadBytes)
            }

            if (me && !inChunk) {
                break
            }
        }
        require(!inChunk) { "Unterminated NDEF chunked record" }
        return records
    }

    private fun buildRecord(
        tnf: NdefTnf,
        typeBytes: ByteArray,
        idBytes: ByteArray,
        payloadBytes: ByteArray,
    ): NdefRecordModel {
        val parsed = runCatching {
            NdefPayloadParser.parse(tnf, typeBytes, payloadBytes)
        }.getOrNull()
        return NdefRecordModel(
            tnf = tnf,
            typeHex = HexCodec.encode(typeBytes),
            idHex = HexCodec.encode(idBytes),
            payloadHex = HexCodec.encode(payloadBytes),
            parsed = parsed,
        )
    }
}
