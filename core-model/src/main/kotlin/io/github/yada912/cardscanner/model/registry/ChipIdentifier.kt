package io.github.yada912.cardscanner.model.registry

import io.github.yada912.cardscanner.model.ChipIdentification
import io.github.yada912.cardscanner.model.IdentificationConfidence
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.codec.HexCodec

object ChipIdentifier {

    fun identify(
        technologies: List<NfcTechnology>,
        atqaHex: String? = null,
        sakHex: String? = null,
        ultralightVersionHex: String? = null,
        historicalBytesHex: String? = null,
        felicaSystemCodeHex: String? = null,
        uidHex: String? = null,
    ): ChipIdentification {
        // 1. Check NXP GET_VERSION for Ultralight / NTAG family if available (8 bytes)
        val ver = HexCodec.decodeOrNull(ultralightVersionHex)
        if (ver != null && ver.size >= 8) {
            val prodType = ver[2].toInt() and 0xFF
            val prodSub = ver[3].toInt() and 0xFF
            val storageCode = ver[6].toInt() and 0xFF
            if (prodType == 0x04) { // NTAG21x
                val ntagName = when (storageCode) {
                    0x0F -> "NTAG213 (180B)"
                    0x11 -> "NTAG215 (540B)"
                    0x13 -> "NTAG216 (924B)"
                    else -> "NTAG21x (subtype 0x%02X)".format(prodSub)
                }
                return ChipIdentification(
                    chipName = ntagName,
                    family = "NTAG / ISO 14443-3A",
                    manufacturer = "NXP Semiconductors",
                    probableProtocol = "Type 2 Tag",
                    confidence = IdentificationConfidence.HIGH,
                )
            }
            if (prodType == 0x03) {
                return ChipIdentification(
                    chipName = "MIFARE Ultralight EV1",
                    family = "MIFARE Ultralight",
                    manufacturer = "NXP Semiconductors",
                    probableProtocol = "Type 2 Tag",
                    confidence = IdentificationConfidence.HIGH,
                )
            }
        }

        // 2. Check FeliCa (NFC-F)
        if (NfcTechnology.NFC_F in technologies) {
            val knownFeliCa = felicaSystemCodeHex?.let { AidRegistry.findFeliCaSystemCode(it) }
            return ChipIdentification(
                chipName = knownFeliCa?.name ?: "Sony FeliCa / NFC-F Tag",
                family = "FeliCa (JIS X 6319-4)",
                manufacturer = "Sony",
                probableProtocol = "Type 3 Tag",
                confidence = if (knownFeliCa != null) IdentificationConfidence.HIGH else IdentificationConfidence.MEDIUM,
            )
        }

        // 3. Check ISO 15693 (NFC-V)
        if (NfcTechnology.NFC_V in technologies) {
            return ChipIdentification(
                chipName = "ISO 15693 Vicinity Tag (ICODE / ST25TV)",
                family = "ISO/IEC 15693",
                probableProtocol = "Type 5 Tag",
                confidence = IdentificationConfidence.MEDIUM,
            )
        }

        // 4. Check ISO 14443-B
        if (NfcTechnology.NFC_B in technologies && NfcTechnology.NFC_A !in technologies) {
            return ChipIdentification(
                chipName = "ISO 14443-4 Type B Smartcard",
                family = "ISO/IEC 14443-B",
                probableProtocol = "ISO-DEP Type B",
                confidence = IdentificationConfidence.MEDIUM,
            )
        }

        // 5. Identify via ATQA + SAK for ISO 14443-A
        val atqa = atqaHex?.let { HexCodec.normalize(it) }
        val sakInt = sakHex?.let { HexCodec.decodeOrNull(it)?.firstOrNull()?.toInt()?.and(0xFF) }

        if (sakInt != null) {
            return when {
                sakInt == 0x08 -> ChipIdentification(
                    chipName = "MIFARE Classic 1K",
                    family = "MIFARE Classic",
                    manufacturer = "NXP Semiconductors",
                    probableProtocol = "Crypto-1",
                    confidence = IdentificationConfidence.HIGH,
                )
                sakInt == 0x18 -> ChipIdentification(
                    chipName = "MIFARE Classic 4K",
                    family = "MIFARE Classic",
                    manufacturer = "NXP Semiconductors",
                    probableProtocol = "Crypto-1",
                    confidence = IdentificationConfidence.HIGH,
                )
                sakInt == 0x09 -> ChipIdentification(
                    chipName = "MIFARE Classic Mini (320B)",
                    family = "MIFARE Classic",
                    manufacturer = "NXP Semiconductors",
                    probableProtocol = "Crypto-1",
                    confidence = IdentificationConfidence.HIGH,
                )
                sakInt == 0x10 || sakInt == 0x11 -> ChipIdentification(
                    chipName = "MIFARE Plus 2K/4K (SL2)",
                    family = "MIFARE Plus",
                    manufacturer = "NXP Semiconductors",
                    probableProtocol = "AES / Crypto-1",
                    confidence = IdentificationConfidence.MEDIUM,
                )
                sakInt == 0x00 && NfcTechnology.MIFARE_ULTRALIGHT in technologies -> ChipIdentification(
                    chipName = "MIFARE Ultralight / NTAG21x",
                    family = "ISO 14443-3A Type 2",
                    manufacturer = "NXP Semiconductors",
                    probableProtocol = "Type 2 Tag",
                    confidence = IdentificationConfidence.MEDIUM,
                )
                (sakInt == 0x20 || sakInt == 0x28 || sakInt == 0x38) -> {
                    val uidNorm = uidHex?.let { HexCodec.normalize(it) } ?: ""
                    val isRandomHceUid = uidNorm.startsWith("08") && uidNorm.length == 8
                    when {
                        isRandomHceUid && NfcTechnology.ISO_DEP in technologies -> ChipIdentification(
                            chipName = "Android HCE / Virtual ISO-DEP Device",
                            family = "ISO/IEC 14443-4A",
                            probableProtocol = "ISO-DEP Type 4",
                            confidence = IdentificationConfidence.MEDIUM,
                            notes = "UID starts with 0x08 (random/emulated single-size UID).",
                        )
                        atqa == "0344" || historicalBytesHex?.contains("8081") == true -> ChipIdentification(
                            chipName = "MIFARE DESFire EV1/EV2/EV3",
                            family = "MIFARE DESFire",
                            manufacturer = "NXP Semiconductors",
                            probableProtocol = "ISO-DEP Type 4",
                            confidence = IdentificationConfidence.HIGH,
                        )
                        else -> ChipIdentification(
                            chipName = if (sakInt == 0x28) {
                                "SmartMX / Dual-Interface JCOP (Classic + ISO-DEP)"
                            } else {
                                "ISO 14443-4A Smartcard / ISO-DEP"
                            },
                            family = "ISO/IEC 14443-4A",
                            probableProtocol = "ISO-DEP Type 4",
                            confidence = IdentificationConfidence.MEDIUM,
                        )
                    }
                }
                sakInt == 0x88 -> ChipIdentification(
                    chipName = "Infineon MIFARE Classic 1K Compatible",
                    family = "MIFARE Classic",
                    manufacturer = "Infineon",
                    probableProtocol = "Crypto-1",
                    confidence = IdentificationConfidence.MEDIUM,
                )
                else -> ChipIdentification(
                    chipName = "ISO 14443-A Tag (ATQA=${atqa ?: "?"}, SAK=$sakHex)",
                    family = "ISO/IEC 14443-A",
                    confidence = IdentificationConfidence.LOW,
                )
            }
        }

        if (NfcTechnology.NDEF in technologies) {
            return ChipIdentification(
                chipName = "Generic NDEF Tag",
                family = "NFC Forum NDEF",
                confidence = IdentificationConfidence.LOW,
            )
        }

        return ChipIdentification(
            chipName = "Unknown NFC Tag",
            family = "Generic NFC",
            confidence = IdentificationConfidence.LOW,
        )
    }
}
