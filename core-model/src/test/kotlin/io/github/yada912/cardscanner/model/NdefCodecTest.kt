package io.github.yada912.cardscanner.model

import io.github.yada912.cardscanner.model.codec.NdefCodec
import io.github.yada912.cardscanner.model.codec.NdefPayloadBuilder
import io.github.yada912.cardscanner.model.codec.WifiAuthType
import io.github.yada912.cardscanner.model.codec.WifiEncryptionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NdefCodecTest {

    @Test
    fun roundTripMultiRecordMessageWithAllTypedBuilders() {
        val records = listOf(
            NdefPayloadBuilder.text("Halo Indonesia NFC", languageCode = "id"),
            NdefPayloadBuilder.text("UTF-16 日本語テスト", languageCode = "ja", utf16 = true),
            NdefPayloadBuilder.uri("https://github.com/Yada912/card-scanner"),
            NdefPayloadBuilder.mimeText("application/json", """{"door":"main"}"""),
            NdefPayloadBuilder.wifi(
                ssid = "LabNet-5G",
                authType = WifiAuthType.WPA2_PSK,
                encryptionType = WifiEncryptionType.AES,
                networkKey = "supersecret123",
            ),
            NdefPayloadBuilder.vCard(
                fullName = "Yada Dev",
                phone = "+6281234567890",
                email = "yada@example.org",
                organization = "CardScanner",
            ),
            NdefPayloadBuilder.androidApplication("io.github.yada912.cardscanner"),
            NdefPayloadBuilder.external("cardscanner.local:badge", "BADGE-42".toByteArray()),
            NdefPayloadBuilder.smartPoster("https://example.org", title = "Open Portal"),
        )

        val bytes = NdefCodec.encode(records)
        val decoded = NdefCodec.decode(bytes)
        assertEquals(records.size, decoded.size)

        val p0 = decoded[0].parsed as ParsedNdefPayload.Text
        assertEquals("id", p0.languageCode)
        assertEquals("Halo Indonesia NFC", p0.text)
        assertEquals("UTF-8", p0.encoding)

        val p1 = decoded[1].parsed as ParsedNdefPayload.Text
        assertEquals("ja", p1.languageCode)
        assertEquals("UTF-16 日本語テスト", p1.text)
        assertEquals("UTF-16", p1.encoding)

        val p2 = decoded[2].parsed as ParsedNdefPayload.Uri
        assertEquals("https://github.com/Yada912/card-scanner", p2.uri)
        assertEquals(0x04, p2.prefixCode)

        val p3 = decoded[3].parsed as ParsedNdefPayload.Mime
        assertEquals("application/json", p3.mimeType)
        assertEquals("""{"door":"main"}""", p3.textPreview)

        val p4 = decoded[4].parsed as ParsedNdefPayload.WifiConfig
        assertEquals("LabNet-5G", p4.ssid)
        assertEquals("WPA2_PSK", p4.authType)
        assertEquals("AES", p4.encryptionType)
        assertEquals("supersecret123", p4.networkKey)

        val p5 = decoded[5].parsed as ParsedNdefPayload.VCard
        assertEquals("Yada Dev", p5.fullName)
        assertEquals("+6281234567890", p5.phone)
        assertEquals("yada@example.org", p5.email)

        val p6 = decoded[6].parsed as ParsedNdefPayload.AndroidApplication
        assertEquals("io.github.yada912.cardscanner", p6.packageName)

        val p7 = decoded[7].parsed as ParsedNdefPayload.External
        assertEquals("cardscanner.local:badge", p7.domainAndType)
        assertEquals("BADGE-42", p7.payloadTextPreview)

        val p8 = decoded[8].parsed as ParsedNdefPayload.SmartPoster
        assertEquals("https://example.org", p8.uri)
        assertEquals("Open Portal", p8.titles.first().text)
    }

    @Test
    fun handlesLargeLongRecordWithoutShortRecordFlag() {
        val longBody = "X".repeat(600)
        val record = NdefPayloadBuilder.text(longBody, "en")
        val encoded = NdefCodec.encode(listOf(record))
        // SR bit (0x10) must be clear
        assertTrue((encoded[0].toInt() and 0x10) == 0)
        val decoded = NdefCodec.decode(encoded)
        assertEquals(1, decoded.size)
        assertEquals(longBody, (decoded[0].parsed as ParsedNdefPayload.Text).text)
    }
}
