package io.github.yada912.cardscanner.ui.screens.write

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.yada912.cardscanner.model.NdefRecordModel
import io.github.yada912.cardscanner.model.ParsedNdefPayload
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.codec.NdefPayloadBuilder
import io.github.yada912.cardscanner.model.codec.WifiAuthType
import io.github.yada912.cardscanner.model.codec.WifiEncryptionType
import io.github.yada912.cardscanner.ui.components.OledModalDialog
import io.github.yada912.cardscanner.ui.components.OledOutlinedButton
import io.github.yada912.cardscanner.ui.components.OledPillChip
import io.github.yada912.cardscanner.ui.components.OledPrimaryButton
import io.github.yada912.cardscanner.ui.components.OledSwitchRow
import io.github.yada912.cardscanner.ui.components.OledTextField
import io.github.yada912.cardscanner.ui.theme.LocalOledPalette
import java.nio.charset.StandardCharsets

private enum class NdefBuilderKind(val label: String) {
    TEXT("Text"),
    URI("URI"),
    WIFI("Wi-Fi"),
    VCARD("vCard"),
    MIME_TEXT("MIME Text"),
    MIME_HEX("MIME Hex"),
    AAR("Android App"),
    EXTERNAL("External"),
    SMART_POSTER("Smart Poster"),
    EMPTY("Empty"),
}

@Composable
fun NdefRecordEditorDialog(
    initialRecord: NdefRecordModel? = null,
    onDismiss: () -> Unit,
    onConfirm: (NdefRecordModel) -> Unit,
) {
    val palette = LocalOledPalette.current
    val initialParsed = initialRecord?.parsed

    var kind by remember(initialRecord) {
        mutableStateOf(
            when (initialParsed) {
                is ParsedNdefPayload.Text -> NdefBuilderKind.TEXT
                is ParsedNdefPayload.Uri -> NdefBuilderKind.URI
                is ParsedNdefPayload.WifiConfig -> NdefBuilderKind.WIFI
                is ParsedNdefPayload.VCard -> NdefBuilderKind.VCARD
                is ParsedNdefPayload.Mime -> if (initialParsed.textPreview != null) NdefBuilderKind.MIME_TEXT else NdefBuilderKind.MIME_HEX
                is ParsedNdefPayload.AndroidApplication -> NdefBuilderKind.AAR
                is ParsedNdefPayload.External -> NdefBuilderKind.EXTERNAL
                is ParsedNdefPayload.SmartPoster -> NdefBuilderKind.SMART_POSTER
                null -> if (initialRecord != null && initialRecord.payloadHex.isEmpty()) NdefBuilderKind.EMPTY else NdefBuilderKind.TEXT
                else -> NdefBuilderKind.TEXT
            },
        )
    }

    var textValue by remember { mutableStateOf((initialParsed as? ParsedNdefPayload.Text)?.text ?: "") }
    var langCode by remember { mutableStateOf((initialParsed as? ParsedNdefPayload.Text)?.languageCode ?: "en") }
    var useUtf16 by remember { mutableStateOf((initialParsed as? ParsedNdefPayload.Text)?.encoding == "UTF-16") }

    var uriValue by remember { mutableStateOf((initialParsed as? ParsedNdefPayload.Uri)?.uri ?: (initialParsed as? ParsedNdefPayload.SmartPoster)?.uri ?: "https://") }
    var spTitle by remember { mutableStateOf((initialParsed as? ParsedNdefPayload.SmartPoster)?.titles?.firstOrNull()?.text ?: "") }
    var spAction by remember { mutableStateOf((initialParsed as? ParsedNdefPayload.SmartPoster)?.actionCode?.toString() ?: "") }

    var wifiSsid by remember { mutableStateOf((initialParsed as? ParsedNdefPayload.WifiConfig)?.ssid ?: "") }
    var wifiKey by remember { mutableStateOf((initialParsed as? ParsedNdefPayload.WifiConfig)?.networkKey ?: "") }
    var wifiMac by remember { mutableStateOf((initialParsed as? ParsedNdefPayload.WifiConfig)?.macAddress ?: "") }
    var wifiAuth by remember { mutableStateOf(WifiAuthType.WPA2_PSK) }
    var wifiEnc by remember { mutableStateOf(WifiEncryptionType.AES) }

    var vcardName by remember { mutableStateOf((initialParsed as? ParsedNdefPayload.VCard)?.fullName ?: "") }
    var vcardPhone by remember { mutableStateOf((initialParsed as? ParsedNdefPayload.VCard)?.phone ?: "") }
    var vcardEmail by remember { mutableStateOf((initialParsed as? ParsedNdefPayload.VCard)?.email ?: "") }
    var vcardOrg by remember { mutableStateOf((initialParsed as? ParsedNdefPayload.VCard)?.organization ?: "") }

    var mimeType by remember { mutableStateOf((initialParsed as? ParsedNdefPayload.Mime)?.mimeType ?: "text/plain") }
    var mimeBody by remember {
        mutableStateOf(
            when (initialParsed) {
                is ParsedNdefPayload.Mime -> initialParsed.textPreview ?: initialParsed.dataHex
                else -> ""
            },
        )
    }

    var aarPkg by remember { mutableStateOf((initialParsed as? ParsedNdefPayload.AndroidApplication)?.packageName ?: "io.github.yada912.cardscanner") }

    var extDomain by remember { mutableStateOf((initialParsed as? ParsedNdefPayload.External)?.domainAndType ?: "example.com:custom") }
    var extPayload by remember {
        mutableStateOf(
            (initialParsed as? ParsedNdefPayload.External)?.let { it.payloadTextPreview ?: it.dataHex } ?: "",
        )
    }
    var extAsHex by remember { mutableStateOf(false) }

    var errorMessage by remember { mutableStateOf<String?>(null) }

    OledModalDialog(
        title = if (initialRecord == null) "Add NDEF Record" else "Edit NDEF Record",
        subtitle = "Backed by NdefPayloadBuilder",
        onDismiss = onDismiss,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            NdefBuilderKind.entries.forEach { entry ->
                OledPillChip(
                    label = entry.label,
                    selected = kind == entry,
                    onClick = {
                        kind = entry
                        errorMessage = null
                    },
                )
            }
        }

        when (kind) {
            NdefBuilderKind.TEXT -> {
                OledTextField(textValue, { textValue = it }, "Text Content", singleLine = false, minLines = 2)
                OledTextField(langCode, { langCode = it }, "Language Code (e.g. en)")
                OledSwitchRow("Encode as UTF-16", useUtf16) { useUtf16 = it }
            }
            NdefBuilderKind.URI -> {
                OledTextField(uriValue, { uriValue = it }, "URI (https://, tel:, mailto:, etc.)")
            }
            NdefBuilderKind.WIFI -> {
                OledTextField(wifiSsid, { wifiSsid = it }, "Network SSID")
                Text("Authentication", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    WifiAuthType.entries.forEach { auth ->
                        OledPillChip(auth.name, wifiAuth == auth, { wifiAuth = auth })
                    }
                }
                Text("Encryption", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    WifiEncryptionType.entries.forEach { enc ->
                        OledPillChip(enc.name, wifiEnc == enc, { wifiEnc = enc })
                    }
                }
                OledTextField(wifiKey, { wifiKey = it }, "Network Key / Passphrase (optional)")
                OledTextField(wifiMac, { wifiMac = it }, "MAC Address Hex (optional, 12 hex)", monospace = true)
            }
            NdefBuilderKind.VCARD -> {
                OledTextField(vcardName, { vcardName = it }, "Full Name")
                OledTextField(vcardPhone, { vcardPhone = it }, "Phone")
                OledTextField(vcardEmail, { vcardEmail = it }, "Email")
                OledTextField(vcardOrg, { vcardOrg = it }, "Organization")
            }
            NdefBuilderKind.MIME_TEXT -> {
                OledTextField(mimeType, { mimeType = it }, "MIME Type (e.g. text/plain, application/json)")
                OledTextField(mimeBody, { mimeBody = it }, "Text Payload", singleLine = false, minLines = 2)
            }
            NdefBuilderKind.MIME_HEX -> {
                OledTextField(mimeType, { mimeType = it }, "MIME Type (e.g. application/octet-stream)")
                OledTextField(mimeBody, { mimeBody = it.uppercase() }, "Payload Hex", monospace = true, singleLine = false, minLines = 2)
            }
            NdefBuilderKind.AAR -> {
                OledTextField(aarPkg, { aarPkg = it }, "Android Package Name", monospace = true)
            }
            NdefBuilderKind.EXTERNAL -> {
                OledTextField(extDomain, { extDomain = it }, "Domain:Type (e.g. example.com:mytype)")
                OledSwitchRow("Payload input is Hex", extAsHex) { extAsHex = it }
                OledTextField(
                    value = extPayload,
                    onValueChange = { extPayload = if (extAsHex) it.uppercase() else it },
                    label = if (extAsHex) "Payload Hex" else "Payload UTF-8 Text",
                    monospace = extAsHex,
                    singleLine = false,
                    minLines = 2,
                )
            }
            NdefBuilderKind.SMART_POSTER -> {
                OledTextField(uriValue, { uriValue = it }, "Target URI")
                OledTextField(spTitle, { spTitle = it }, "Title (optional)")
                OledTextField(langCode, { langCode = it }, "Title Language Code")
                OledTextField(spAction, { spAction = it.filter(Char::isDigit) }, "Action Code (0=Exec,1=Save,2=Edit, optional)")
            }
            NdefBuilderKind.EMPTY -> {
                Text(
                    text = "Creates a standard TNF=EMPTY NDEF record via NdefPayloadBuilder.empty().",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
            }
        }

        if (errorMessage != null) {
            Text(errorMessage!!, style = MaterialTheme.typography.bodySmall, color = palette.error)
        }

        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OledOutlinedButton("Cancel", onClick = onDismiss, modifier = Modifier.weight(1f))
            OledPrimaryButton(
                text = if (initialRecord == null) "Add Record" else "Save Record",
                modifier = Modifier.weight(1f),
                onClick = {
                    val built = runCatching {
                        when (kind) {
                            NdefBuilderKind.TEXT -> NdefPayloadBuilder.text(textValue, langCode.ifBlank { "en" }, useUtf16)
                            NdefBuilderKind.URI -> {
                                require(uriValue.isNotBlank()) { "URI must not be empty" }
                                NdefPayloadBuilder.uri(uriValue.trim())
                            }
                            NdefBuilderKind.WIFI -> {
                                require(wifiSsid.isNotBlank()) { "SSID must not be empty" }
                                NdefPayloadBuilder.wifi(
                                    ssid = wifiSsid.trim(),
                                    authType = wifiAuth,
                                    encryptionType = wifiEnc,
                                    networkKey = wifiKey.ifBlank { null },
                                    macAddress = wifiMac.ifBlank { null },
                                )
                            }
                            NdefBuilderKind.VCARD -> {
                                require(vcardName.isNotBlank()) { "Full name must not be empty" }
                                NdefPayloadBuilder.vCard(
                                    fullName = vcardName.trim(),
                                    phone = vcardPhone.ifBlank { null },
                                    email = vcardEmail.ifBlank { null },
                                    organization = vcardOrg.ifBlank { null },
                                )
                            }
                            NdefBuilderKind.MIME_TEXT -> {
                                require(mimeType.isNotBlank()) { "MIME type required" }
                                NdefPayloadBuilder.mimeText(mimeType.trim(), mimeBody)
                            }
                            NdefBuilderKind.MIME_HEX -> {
                                require(mimeType.isNotBlank()) { "MIME type required" }
                                val bytes = HexCodec.decodeOrNull(mimeBody) ?: error("Invalid hex payload")
                                NdefPayloadBuilder.mime(mimeType.trim(), bytes)
                            }
                            NdefBuilderKind.AAR -> {
                                require(aarPkg.isNotBlank()) { "Package name required" }
                                NdefPayloadBuilder.androidApplication(aarPkg.trim())
                            }
                            NdefBuilderKind.EXTERNAL -> {
                                require(extDomain.isNotBlank()) { "Domain:type required" }
                                val bytes = if (extAsHex) {
                                    HexCodec.decodeOrNull(extPayload) ?: error("Invalid hex payload")
                                } else {
                                    extPayload.toByteArray(StandardCharsets.UTF_8)
                                }
                                NdefPayloadBuilder.external(extDomain.trim(), bytes)
                            }
                            NdefBuilderKind.SMART_POSTER -> {
                                require(uriValue.isNotBlank()) { "URI required" }
                                NdefPayloadBuilder.smartPoster(
                                    uri = uriValue.trim(),
                                    title = spTitle.ifBlank { null },
                                    languageCode = langCode.ifBlank { "en" },
                                    actionCode = spAction.toIntOrNull(),
                                )
                            }
                            NdefBuilderKind.EMPTY -> NdefPayloadBuilder.empty()
                        }
                    }
                    built.onSuccess(onConfirm).onFailure { err ->
                        errorMessage = err.message ?: "Invalid NDEF record inputs"
                    }
                },
            )
        }
    }
}

fun summarizeNdefRecord(record: NdefRecordModel): Pair<String, String> = when (val p = record.parsed) {
    is ParsedNdefPayload.Text -> "TEXT (${p.languageCode})" to p.text
    is ParsedNdefPayload.Uri -> "URI" to p.uri
    is ParsedNdefPayload.WifiConfig -> "WI-FI" to "${p.ssid} (${p.authType}/${p.encryptionType})"
    is ParsedNdefPayload.VCard -> "vCARD" to (p.fullName ?: p.rawVCard.lineSequence().firstOrNull().orEmpty())
    is ParsedNdefPayload.Mime -> "MIME (${p.mimeType})" to (p.textPreview ?: "${p.dataHex.length / 2} bytes")
    is ParsedNdefPayload.AndroidApplication -> "AAR" to p.packageName
    is ParsedNdefPayload.SmartPoster -> "SMART POSTER" to "${p.titles.firstOrNull()?.text ?: ""} ${p.uri ?: ""}".trim()
    is ParsedNdefPayload.External -> "EXT (${p.domainAndType})" to (p.payloadTextPreview ?: "${p.dataHex.length / 2} bytes")
    is ParsedNdefPayload.Raw -> "RAW" to p.description
    null -> record.tnf.name to if (record.payloadHex.isEmpty()) "(empty)" else "${record.payloadHex.length / 2} bytes"
}
