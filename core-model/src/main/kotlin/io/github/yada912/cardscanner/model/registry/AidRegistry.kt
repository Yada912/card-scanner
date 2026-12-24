package io.github.yada912.cardscanner.model.registry

import io.github.yada912.cardscanner.model.codec.HexCodec

data class KnownAidEntry(
    val aidHex: String,
    val name: String,
    val category: String,
    val probeByDefault: Boolean = true,
)

data class KnownFeliCaSystemCode(
    val systemCodeHex: String,
    val name: String,
    val category: String,
)

object AidRegistry {
    const val AID_NDEF_TYPE4 = "D2760000850101"
    const val AID_NDEF_TYPE4_V1 = "D2760000850100"
    const val AID_CARD_SCANNER_PEER = "F04341524453434E" // "CARDSCN" proprietary F0 AID
    const val AID_PPSE = "325041592E5359532E4444463031" // 2PAY.SYS.DDF01
    const val AID_PSE = "315041592E5359532E4444463031"  // 1PAY.SYS.DDF01

    val KNOWN_AIDS: List<KnownAidEntry> = listOf(
        KnownAidEntry(AID_NDEF_TYPE4, "NFC Forum Type 4 NDEF v2", "NDEF"),
        KnownAidEntry(AID_NDEF_TYPE4_V1, "NFC Forum Type 4 NDEF v1", "NDEF"),
        KnownAidEntry(AID_CARD_SCANNER_PEER, "YanNFC Multi Tool Peer Transfer", "PEER"),
        KnownAidEntry(AID_PPSE, "EMV Contactless PPSE", "PAYMENT"),
        KnownAidEntry(AID_PSE, "EMV Contact PSE", "PAYMENT"),
        KnownAidEntry("A0000000031010", "Visa Credit/Debit", "PAYMENT"),
        KnownAidEntry("A0000000032010", "Visa Electron", "PAYMENT"),
        KnownAidEntry("A0000000041010", "Mastercard Credit/Debit", "PAYMENT"),
        KnownAidEntry("A0000000043060", "Maestro", "PAYMENT"),
        KnownAidEntry("A00000002501", "American Express", "PAYMENT"),
        KnownAidEntry("A0000000651010", "JCB", "PAYMENT"),
        KnownAidEntry("A0000003330101", "UnionPay", "PAYMENT"),
        KnownAidEntry("A0000006021010", "GPN Indonesia (Gerbang Pembayaran Nasional)", "PAYMENT"),
        KnownAidEntry("A000000396564341", "MIFARE DESFire / NXP Application", "ACCESS"),
        KnownAidEntry("D276000085010101", "MIFARE DESFire Master PICC", "ACCESS"),
        KnownAidEntry("A00000030800001000", "NIST PIV Identity Applet", "IDENTITY"),
        KnownAidEntry("D27600012401", "OpenPGP Card", "IDENTITY"),
        KnownAidEntry("A0000006472F0001", "FIDO2 / CTAP2 Authenticator", "IDENTITY"),
        KnownAidEntry("A0000005272101", "Yubico OATH", "IDENTITY"),
        KnownAidEntry("A000000151000000", "GlobalPlatform Card Manager", "PLATFORM"),
        // Regional Indonesian smartcard / transit identifiers (read-only AID recognition)
        KnownAidEntry("0000000000000001", "Mandiri e-Money (8B AID)", "TRANSIT", probeByDefault = false),
        KnownAidEntry("00000000000001", "Mandiri e-Money / Generic Prepaid", "TRANSIT", probeByDefault = false),
        KnownAidEntry("A000000341000101", "BNI TapCash (CEPAS)", "TRANSIT", probeByDefault = false),
        KnownAidEntry("A000000003000000", "BNI TapCash / JavaCard Applet", "TRANSIT", probeByDefault = false),
        KnownAidEntry("A0000000180F0000018001", "BCA Flazz (Gen 1/2)", "TRANSIT", probeByDefault = false),
        KnownAidEntry("A000000018434D", "BCA Flazz (Gen 2)", "TRANSIT", probeByDefault = false),
        KnownAidEntry("4252495A5A49", "BRI BRIZZI", "TRANSIT", probeByDefault = false),
        KnownAidEntry("F0464C415A5A", "BCA Flazz", "TRANSIT", probeByDefault = false),
        KnownAidEntry("D360000001000001", "Bank DKI JakCard", "TRANSIT", probeByDefault = false),
    )

    val KNOWN_FELICA_SYSTEM_CODES: List<KnownFeliCaSystemCode> = listOf(
        KnownFeliCaSystemCode("88B4", "FeliCa Lite-S", "SMART_TAG"),
        KnownFeliCaSystemCode("8008", "KMT / Commuter Line FeliCa", "TRANSIT"),
        KnownFeliCaSystemCode("0003", "Suica / PASMO / Transit IC", "TRANSIT"),
        KnownFeliCaSystemCode("FE00", "FeliCa Common Area", "SMART_TAG"),
    )

    private val aidMap: Map<String, KnownAidEntry> = KNOWN_AIDS.associateBy { HexCodec.normalize(it.aidHex) }
    private val felicaMap: Map<String, KnownFeliCaSystemCode> =
        KNOWN_FELICA_SYSTEM_CODES.associateBy { HexCodec.normalize(it.systemCodeHex) }

    fun findAid(aidHex: String): KnownAidEntry? {
        val norm = HexCodec.normalize(aidHex)
        aidMap[norm]?.let { return it }
        return KNOWN_AIDS.firstOrNull { norm.startsWith(HexCodec.normalize(it.aidHex)) }
    }

    fun findFeliCaSystemCode(systemCodeHex: String): KnownFeliCaSystemCode? =
        felicaMap[HexCodec.normalize(systemCodeHex)]

    fun defaultProbeAids(): List<String> =
        KNOWN_AIDS.filter { it.probeByDefault }.map { it.aidHex }
}
