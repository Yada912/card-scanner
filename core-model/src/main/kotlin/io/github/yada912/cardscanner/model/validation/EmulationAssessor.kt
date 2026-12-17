package io.github.yada912.cardscanner.model.validation

import io.github.yada912.cardscanner.model.EmulationAssessment
import io.github.yada912.cardscanner.model.EmulationSupportLevel
import io.github.yada912.cardscanner.model.HardwareCapabilities
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.registry.AidRegistry

object EmulationAssessor {

    fun assess(card: NfcCard, capabilities: HardwareCapabilities? = null): EmulationAssessment {
        val limitations = mutableListOf<String>()
        val recommendations = mutableListOf<String>()

        if (capabilities != null && !capabilities.supportsHceIsoDep) {
            limitations += "This device does not advertise Android Host Card Emulation (FEATURE_NFC_HOST_CARD_EMULATION)."
            return EmulationAssessment(
                cardId = card.id,
                level = EmulationSupportLevel.HARDWARE_UID_OR_CRYPTO_UNSUPPORTED,
                canActivateHce = false,
                supportedAids = emptyList(),
                limitations = limitations,
                recommendations = listOf("You can still write NDEF/block data to a physical blank tag or export the card."),
            )
        }

        val profile = card.virtualProfile
        val hasNdef = card.ndefRecords.isNotEmpty() || !card.rawNdefHex.isNullOrBlank()
        val detectedAids = card.isoDep?.detectedAids?.map { it.aidHex }.orEmpty()
        val virtualAids = profile?.aids.orEmpty()
        val allAids = (virtualAids + detectedAids + if (hasNdef) listOf(AidRegistry.AID_NDEF_TYPE4) else emptyList()).distinct()

        // Pure MIFARE Classic / Crypto-1 / UID-only access badges
        val isMifareClassicOnly = NfcTechnology.MIFARE_CLASSIC in card.technologies &&
            NfcTechnology.ISO_DEP !in card.technologies &&
            !hasNdef &&
            profile == null

        if (isMifareClassicOnly) {
            limitations += "Standard unrooted Android HCE only emulates ISO-DEP (ISO 14443-4) APDUs and cannot spoof static hardware UIDs or Crypto-1 sectors."
            recommendations += "Write this dump to a physical MIFARE Classic / Magic Gen2 tag using the Write endpoint."
            recommendations += "Or clone/convert to a Virtual Type 4 NDEF card if the target reader accepts NDEF."
            return EmulationAssessment(
                cardId = card.id,
                level = EmulationSupportLevel.HARDWARE_UID_OR_CRYPTO_UNSUPPORTED,
                canActivateHce = false,
                supportedAids = emptyList(),
                limitations = limitations,
                recommendations = recommendations,
            )
        }

        if (profile != null && allAids.isNotEmpty()) {
            if (NfcTechnology.MIFARE_CLASSIC in card.technologies || card.uidHex != null) {
                limitations += "Android HCE assigns a randomized/system UID (usually starting with 0x08) rather than replaying the original card UID."
            }
            if (card.isoDep?.detectedAids?.any { it.category == "PAYMENT" } == true) {
                limitations += "EMV payment/banking applets rely on dynamic cryptographic keys (ARQC/cryptograms) not present on a passive scan; replay works only for static AID/response probes."
            }
            return EmulationAssessment(
                cardId = card.id,
                level = EmulationSupportLevel.FULL_HCE_SUPPORTED,
                canActivateHce = true,
                supportedAids = allAids,
                limitations = limitations,
                recommendations = recommendations,
            )
        }

        if (hasNdef) {
            if (NfcTechnology.MIFARE_ULTRALIGHT in card.technologies || NfcTechnology.MIFARE_CLASSIC in card.technologies) {
                limitations += "Original tag uses Type 2 / MIFARE transport, so HCE will emulate its NDEF records as a standard NFC Forum Type 4 ISO-DEP tag instead."
            }
            recommendations += "Clone to a Virtual Card (TYPE4_NDEF_FROM_CARD) to broadcast these NDEF records via phone HCE."
            return EmulationAssessment(
                cardId = card.id,
                level = EmulationSupportLevel.CONVERTIBLE_TO_NDEF_VIRTUAL,
                canActivateHce = true,
                supportedAids = listOf(AidRegistry.AID_NDEF_TYPE4),
                limitations = limitations,
                recommendations = recommendations,
            )
        }

        if (NfcTechnology.ISO_DEP in card.technologies && detectedAids.isNotEmpty()) {
            limitations += "AIDs were detected, but custom challenge-response crypto or unknown APDUs cannot be cloned without explicit APDU replay rules."
            recommendations += "Clone to a Virtual Card with ISO_DEP_REPLAY_FROM_CARD or add custom ApduRules."
            return EmulationAssessment(
                cardId = card.id,
                level = EmulationSupportLevel.PARTIAL_HCE_AID_ONLY,
                canActivateHce = true,
                supportedAids = detectedAids,
                limitations = limitations,
                recommendations = recommendations,
            )
        }

        limitations += "No NDEF records, ISO-DEP AIDs, or VirtualCardProfile found on this card; only raw UID/Type-A/Type-V/Type-F parameters exist."
        recommendations += "Write a physical clone to an empty tag or convert into a new Virtual NDEF / APDU card."
        return EmulationAssessment(
            cardId = card.id,
            level = EmulationSupportLevel.HARDWARE_UID_OR_CRYPTO_UNSUPPORTED,
            canActivateHce = false,
            supportedAids = emptyList(),
            limitations = limitations,
            recommendations = recommendations,
        )
    }
}
