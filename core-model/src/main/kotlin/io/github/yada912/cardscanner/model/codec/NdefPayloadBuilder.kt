package io.github.yada912.cardscanner.model.codec

import io.github.yada912.cardscanner.model.NdefRecordModel
import io.github.yada912.cardscanner.model.NdefTnf
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

enum class WifiAuthType(val code: Int) {
    OPEN(0x0001),
    WPA_PSK(0x0002),
    WPA2_PSK(0x0020),
    WPA_WPA2_PSK(0x0022),
}

enum class WifiEncryptionType(val code: Int) {
    NONE(0x0001),
    WEP(0x0002),
    TKIP(0x0004),
    AES(0x0008),
    AES_TKIP(0x000C),
}

object NdefPayloadBuilder {

    fun empty(): NdefRecordModel = NdefRecordModel(
        tnf = NdefTnf.EMPTY,
        typeHex = "",
        idHex = "",
        payloadHex = "",
        parsed = NdefPayloadParser.parse(NdefTnf.EMPTY, ByteArray(0), ByteArray(0)),
    )

    fun text(text: String, languageCode: String = "en", utf16: Boolean = false): NdefRecordModel {
        val langBytes = languageCode.toByteArray(StandardCharsets.US_ASCII)
        require(langBytes.size <= 63) { "Language code must be <= 63 ASCII bytes" }
        val charset = if (utf16) StandardCharsets.UTF_16 else StandardCharsets.UTF_8
        val textBytes = text.toByteArray(charset)
        val status = (if (utf16) 0x80 else 0x00) or (langBytes.size and 0x3F)
        val payload = ByteArray(1 + langBytes.size + textBytes.size)
        payload[0] = status.toByte()
        langBytes.copyInto(payload, destinationOffset = 1)
        textBytes.copyInto(payload, destinationOffset = 1 + langBytes.size)

        val typeBytes = byteArrayOf('T'.code.toByte())
        return NdefRecordModel(
            tnf = NdefTnf.WELL_KNOWN,
            typeHex = HexCodec.encode(typeBytes),
            payloadHex = HexCodec.encode(payload),
            parsed = NdefPayloadParser.parse(NdefTnf.WELL_KNOWN, typeBytes, payload),
        )
    }

    fun uri(uri: String): NdefRecordModel {
        var bestPrefixCode = 0
        var bestPrefixLen = 0
        for (i in 1 until NdefPayloadParser.URI_PREFIXES.size) {
            val prefix = NdefPayloadParser.URI_PREFIXES[i]
            if (uri.startsWith(prefix) && prefix.length > bestPrefixLen) {
                bestPrefixCode = i
                bestPrefixLen = prefix.length
            }
        }
        val restBytes = uri.substring(bestPrefixLen).toByteArray(StandardCharsets.UTF_8)
        val payload = ByteArray(1 + restBytes.size)
        payload[0] = bestPrefixCode.toByte()
        restBytes.copyInto(payload, destinationOffset = 1)

        val typeBytes = byteArrayOf('U'.code.toByte())
        return NdefRecordModel(
            tnf = NdefTnf.WELL_KNOWN,
            typeHex = HexCodec.encode(typeBytes),
            payloadHex = HexCodec.encode(payload),
            parsed = NdefPayloadParser.parse(NdefTnf.WELL_KNOWN, typeBytes, payload),
        )
    }

    fun mime(mimeType: String, data: ByteArray): NdefRecordModel {
        val typeBytes = mimeType.toByteArray(StandardCharsets.US_ASCII)
        return NdefRecordModel(
            tnf = NdefTnf.MIME_MEDIA,
            typeHex = HexCodec.encode(typeBytes),
            payloadHex = HexCodec.encode(data),
            parsed = NdefPayloadParser.parse(NdefTnf.MIME_MEDIA, typeBytes, data),
        )
    }

    fun mimeText(mimeType: String, text: String): NdefRecordModel =
        mime(mimeType, text.toByteArray(StandardCharsets.UTF_8))

    fun wifi(
        ssid: String,
        authType: WifiAuthType = WifiAuthType.WPA2_PSK,
        encryptionType: WifiEncryptionType = WifiEncryptionType.AES,
        networkKey: String? = null,
        macAddress: String? = null,
    ): NdefRecordModel {
        val cred = ByteArrayOutputStream()

        fun writeTlv(tag: Int, value: ByteArray) {
            cred.write(HexCodec.shortToBigEndianBytes(tag))
            cred.write(HexCodec.shortToBigEndianBytes(value.size))
            cred.write(value)
        }

        // Network Index (always 1)
        writeTlv(0x1026, byteArrayOf(0x01))
        // SSID
        writeTlv(0x1045, ssid.toByteArray(StandardCharsets.UTF_8))
        // Auth Type
        writeTlv(0x1003, HexCodec.shortToBigEndianBytes(authType.code))
        // Encryption Type
        writeTlv(0x100F, HexCodec.shortToBigEndianBytes(encryptionType.code))
        // Network Key
        if (!networkKey.isNullOrEmpty()) {
            writeTlv(0x1027, networkKey.toByteArray(StandardCharsets.UTF_8))
        }
        // Optional MAC
        val macBytes = HexCodec.decodeOrNull(macAddress)
        if (macBytes != null && macBytes.size == 6) {
            writeTlv(0x1020, macBytes)
        }

        val credBytes = cred.toByteArray()
        val outer = ByteArrayOutputStream()
        outer.write(HexCodec.shortToBigEndianBytes(0x100E))
        outer.write(HexCodec.shortToBigEndianBytes(credBytes.size))
        outer.write(credBytes)

        return mime("application/vnd.wfa.wsc", outer.toByteArray())
    }

    fun vCard(
        fullName: String,
        phone: String? = null,
        email: String? = null,
        organization: String? = null,
        extraLines: List<String> = emptyList(),
    ): NdefRecordModel {
        val sb = StringBuilder()
        sb.appendLine("BEGIN:VCARD")
        sb.appendLine("VERSION:3.0")
        sb.appendLine("FN:$fullName")
        if (!organization.isNullOrBlank()) sb.appendLine("ORG:$organization")
        if (!phone.isNullOrBlank()) sb.appendLine("TEL;TYPE=CELL:$phone")
        if (!email.isNullOrBlank()) sb.appendLine("EMAIL:$email")
        extraLines.forEach { if (it.isNotBlank()) sb.appendLine(it) }
        sb.append("END:VCARD")
        return mimeText("text/vcard", sb.toString())
    }

    fun androidApplication(packageName: String): NdefRecordModel =
        external("android.com:pkg", packageName.toByteArray(StandardCharsets.UTF_8))

    fun external(domainAndType: String, payload: ByteArray): NdefRecordModel {
        val typeBytes = domainAndType.toByteArray(StandardCharsets.US_ASCII)
        return NdefRecordModel(
            tnf = NdefTnf.EXTERNAL_TYPE,
            typeHex = HexCodec.encode(typeBytes),
            payloadHex = HexCodec.encode(payload),
            parsed = NdefPayloadParser.parse(NdefTnf.EXTERNAL_TYPE, typeBytes, payload),
        )
    }

    fun smartPoster(
        uri: String,
        title: String? = null,
        languageCode: String = "en",
        actionCode: Int? = null,
    ): NdefRecordModel {
        val embedded = mutableListOf<NdefRecordModel>()
        embedded += uri(uri)
        if (!title.isNullOrEmpty()) {
            embedded += text(title, languageCode)
        }
        if (actionCode != null) {
            embedded += NdefRecordModel(
                tnf = NdefTnf.WELL_KNOWN,
                typeHex = HexCodec.encode("act".toByteArray(StandardCharsets.US_ASCII)),
                payloadHex = HexCodec.encode(byteArrayOf((actionCode and 0xFF).toByte())),
            )
        }
        val payload = NdefCodec.encode(embedded)
        val typeBytes = "Sp".toByteArray(StandardCharsets.US_ASCII)
        return NdefRecordModel(
            tnf = NdefTnf.WELL_KNOWN,
            typeHex = HexCodec.encode(typeBytes),
            payloadHex = HexCodec.encode(payload),
            parsed = NdefPayloadParser.parse(NdefTnf.WELL_KNOWN, typeBytes, payload),
        )
    }
}
