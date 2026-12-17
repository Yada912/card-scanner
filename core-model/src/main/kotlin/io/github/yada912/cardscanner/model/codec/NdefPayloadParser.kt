package io.github.yada912.cardscanner.model.codec

import io.github.yada912.cardscanner.model.NdefTnf
import io.github.yada912.cardscanner.model.ParsedNdefPayload
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

object NdefPayloadParser {

    val URI_PREFIXES: List<String> = listOf(
        "",
        "http://www.",
        "https://www.",
        "http://",
        "https://",
        "tel:",
        "mailto:",
        "ftp://anonymous:anonymous@",
        "ftp://ftp.",
        "ftps://",
        "sftp://",
        "smb://",
        "nfs://",
        "ftp://",
        "dav://",
        "news:",
        "telnet://",
        "imap:",
        "rtsp://",
        "urn:",
        "pop:",
        "sip:",
        "sips:",
        "tftp:",
        "btspp://",
        "btl2cap://",
        "btgoep://",
        "tcpobex://",
        "irdaobex://",
        "file://",
        "urn:epc:id:",
        "urn:epc:tag:",
        "urn:epc:pat:",
        "urn:epc:raw:",
        "urn:epc:",
        "urn:nfc:",
    )

    fun parse(tnf: NdefTnf, typeBytes: ByteArray, payloadBytes: ByteArray): ParsedNdefPayload {
        val typeString = typeBytes.toString(StandardCharsets.US_ASCII)
        return when (tnf) {
            NdefTnf.EMPTY -> ParsedNdefPayload.Raw("Empty NDEF record", "")
            NdefTnf.WELL_KNOWN -> when (typeString) {
                "T" -> parseText(payloadBytes)
                "U" -> parseUri(payloadBytes)
                "Sp" -> parseSmartPoster(payloadBytes)
                else -> ParsedNdefPayload.Raw("Well-known type '$typeString'", HexCodec.encode(payloadBytes))
            }
            NdefTnf.MIME_MEDIA -> parseMime(typeString, payloadBytes)
            NdefTnf.ABSOLUTE_URI -> ParsedNdefPayload.Uri(
                uri = typeBytes.toString(StandardCharsets.UTF_8).ifEmpty {
                    payloadBytes.toString(StandardCharsets.UTF_8)
                },
                prefixCode = 0,
            )
            NdefTnf.EXTERNAL_TYPE -> {
                if (typeString == "android.com:pkg") {
                    ParsedNdefPayload.AndroidApplication(
                        packageName = payloadBytes.toString(StandardCharsets.UTF_8),
                    )
                } else {
                    ParsedNdefPayload.External(
                        domainAndType = typeString,
                        payloadTextPreview = printableUtf8OrNull(payloadBytes),
                        dataHex = HexCodec.encode(payloadBytes),
                    )
                }
            }
            else -> ParsedNdefPayload.Raw("TNF ${tnf.name} ($typeString)", HexCodec.encode(payloadBytes))
        }
    }

    fun parseText(payloadBytes: ByteArray): ParsedNdefPayload.Text {
        if (payloadBytes.isEmpty()) return ParsedNdefPayload.Text(languageCode = "", text = "")
        val status = payloadBytes[0].toInt() and 0xFF
        val isUtf16 = (status and 0x80) != 0
        val langLen = (status and 0x3F).coerceAtMost(payloadBytes.size - 1)
        val languageCode = payloadBytes.copyOfRange(1, 1 + langLen).toString(StandardCharsets.US_ASCII)
        val charset: Charset = if (isUtf16) StandardCharsets.UTF_16 else StandardCharsets.UTF_8
        val text = payloadBytes.copyOfRange(1 + langLen, payloadBytes.size).toString(charset)
        return ParsedNdefPayload.Text(
            languageCode = languageCode,
            text = text,
            encoding = if (isUtf16) "UTF-16" else "UTF-8",
        )
    }

    fun parseUri(payloadBytes: ByteArray): ParsedNdefPayload.Uri {
        if (payloadBytes.isEmpty()) return ParsedNdefPayload.Uri(uri = "", prefixCode = 0)
        val prefixCode = payloadBytes[0].toInt() and 0xFF
        val prefix = URI_PREFIXES.getOrElse(prefixCode) { "" }
        val suffix = payloadBytes.copyOfRange(1, payloadBytes.size).toString(StandardCharsets.UTF_8)
        return ParsedNdefPayload.Uri(uri = prefix + suffix, prefixCode = prefixCode)
    }

    private fun parseMime(mimeType: String, payloadBytes: ByteArray): ParsedNdefPayload {
        val lower = mimeType.lowercase()
        return when {
            lower == "application/vnd.wfa.wsc" -> parseWifiWsc(payloadBytes)
            lower == "text/vcard" || lower == "text/x-vcard" -> parseVCard(payloadBytes)
            else -> ParsedNdefPayload.Mime(
                mimeType = mimeType,
                textPreview = printableUtf8OrNull(payloadBytes),
                dataHex = HexCodec.encode(payloadBytes),
            )
        }
    }

    private fun parseSmartPoster(payloadBytes: ByteArray): ParsedNdefPayload.SmartPoster {
        val nested = runCatching { NdefCodec.decode(payloadBytes) }.getOrDefault(emptyList())
        var uri: String? = null
        val titles = mutableListOf<ParsedNdefPayload.Text>()
        var actionCode: Int? = null
        for (rec in nested) {
            val typeAscii = HexCodec.decodeOrNull(rec.typeHex)?.toString(StandardCharsets.US_ASCII)
            when (val p = rec.parsed) {
                is ParsedNdefPayload.Uri -> if (uri == null) uri = p.uri
                is ParsedNdefPayload.Text -> titles += p
                else -> if (rec.tnf == NdefTnf.WELL_KNOWN && typeAscii == "act") {
                    val actBytes = HexCodec.decodeOrNull(rec.payloadHex)
                    if (actBytes != null && actBytes.isNotEmpty()) {
                        actionCode = actBytes[0].toInt() and 0xFF
                    }
                }
            }
        }
        return ParsedNdefPayload.SmartPoster(
            uri = uri,
            titles = titles,
            actionCode = actionCode,
            embeddedRecords = nested,
        )
    }

    private fun parseVCard(payloadBytes: ByteArray): ParsedNdefPayload.VCard {
        val raw = payloadBytes.toString(StandardCharsets.UTF_8)
        var fullName: String? = null
        var phone: String? = null
        var email: String? = null
        var org: String? = null
        for (line in raw.lineSequence()) {
            val trimmed = line.trim()
            val idx = trimmed.indexOf(':')
            if (idx <= 0) continue
            val key = trimmed.substring(0, idx).uppercase()
            val value = trimmed.substring(idx + 1).trim()
            when {
                key == "FN" -> fullName = value
                key.startsWith("TEL") && phone == null -> phone = value
                key.startsWith("EMAIL") && email == null -> email = value
                key.startsWith("ORG") && org == null -> org = value
            }
        }
        return ParsedNdefPayload.VCard(
            rawVCard = raw,
            fullName = fullName,
            phone = phone,
            email = email,
            organization = org,
        )
    }

    /**
     * Parses WFA Simple Configuration (WSC) NFC Wi-Fi credentials TLV structure.
     */
    fun parseWifiWsc(payloadBytes: ByteArray): ParsedNdefPayload.WifiConfig {
        var ssid = ""
        var authType = "OPEN"
        var encryptionType = "NONE"
        var networkKey: String? = null
        var macAddress: String? = null
        var hidden = false

        fun walkTlvs(bytes: ByteArray, start: Int, end: Int) {
            var offset = start
            while (offset + 4 <= end) {
                val tag = HexCodec.bigEndianBytesToInt(bytes, offset, 2)
                val len = HexCodec.bigEndianBytesToInt(bytes, offset + 2, 2)
                offset += 4
                if (len < 0 || offset + len > end) break
                val value = bytes.copyOfRange(offset, offset + len)
                offset += len
                when (tag) {
                    0x100E -> walkTlvs(value, 0, value.size) // Credential container
                    0x1045 -> ssid = value.toString(StandardCharsets.UTF_8)
                    0x1003 -> if (value.size >= 2) {
                        authType = decodeWifiAuth(HexCodec.bigEndianBytesToInt(value, 0, 2))
                    }
                    0x100F -> if (value.size >= 2) {
                        encryptionType = decodeWifiEncryption(HexCodec.bigEndianBytesToInt(value, 0, 2))
                    }
                    0x1027 -> networkKey = value.toString(StandardCharsets.UTF_8)
                    0x1020 -> macAddress = HexCodec.encode(value, ":")
                    0x1048 -> if (value.isNotEmpty() && (value[0].toInt() and 0xFF) == 1) hidden = true
                }
            }
        }

        walkTlvs(payloadBytes, 0, payloadBytes.size)
        return ParsedNdefPayload.WifiConfig(
            ssid = ssid,
            authType = authType,
            encryptionType = encryptionType,
            networkKey = networkKey,
            macAddress = macAddress,
            hidden = hidden,
        )
    }

    private fun decodeWifiAuth(code: Int): String = when (code) {
        0x0001 -> "OPEN"
        0x0002 -> "WPA_PSK"
        0x0004 -> "SHARED"
        0x0008 -> "WPA_ENTERPRISE"
        0x0010 -> "WPA2_ENTERPRISE"
        0x0020 -> "WPA2_PSK"
        0x0022 -> "WPA_WPA2_PSK"
        else -> "0x${code.toString(16).uppercase()}"
    }

    private fun decodeWifiEncryption(code: Int): String = when (code) {
        0x0001 -> "NONE"
        0x0002 -> "WEP"
        0x0004 -> "TKIP"
        0x0008 -> "AES"
        0x000C -> "AES_TKIP"
        else -> "0x${code.toString(16).uppercase()}"
    }

    private fun printableUtf8OrNull(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return ""
        if (bytes.size > 4096) return null
        val text = bytes.toString(StandardCharsets.UTF_8)
        val printable = text.count { !it.isISOControl() || it == '\n' || it == '\r' || it == '\t' }
        return if (printable >= (text.length * 0.85)) text else null
    }
}
