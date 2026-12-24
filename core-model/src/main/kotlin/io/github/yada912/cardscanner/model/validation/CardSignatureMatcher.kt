package io.github.yada912.cardscanner.model.validation

import io.github.yada912.cardscanner.model.EMoneyTopUpRegistry
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.SignatureMatchStrategy
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.signatureMatchStrategy
import kotlinx.serialization.Serializable

@Serializable
enum class SignatureMatchLevel {
    EXACT_CARD,
    STRONG_SIGNATURE,
    SIMILAR_SIGNATURE,
}

@Serializable
data class SignalScore(
    val signal: String,
    val points: Int,
)

@Serializable
data class CardSignatureMatch(
    val matchedCardId: String,
    val matchedCardName: String,
    val matchLevel: SignatureMatchLevel,
    val score: Int,
    val matchedSignals: List<String>,
    val isCustomLabeled: Boolean,
    val signalBreakdown: List<SignalScore> = emptyList(),
)

/**
 * Compares a freshly scanned NFC card/object against saved Vault cards using
 * deterministic hardware, payload, and e-money signatures so custom user labels
 * are surfaced on repeat scans instead of raw chip/UID strings.
 */
object CardSignatureMatcher {

    fun isCustomLabeled(card: NfcCard): Boolean {
        val name = card.name.trim()
        if (name.isEmpty()) return false

        val chipName = card.chipSummary?.chipName?.trim()
        val uidPrefix = card.uidHex?.let { HexCodec.normalize(it).take(8) }
        if (!chipName.isNullOrEmpty()) {
            if (name.equals(chipName, ignoreCase = true)) return false
            if (!uidPrefix.isNullOrEmpty() && name.equals("$chipName ($uidPrefix)", ignoreCase = true)) return false
        }

        val eMoney = card.eMoney
        if (eMoney != null) {
            val issuerName = eMoney.issuer.displayName
            if (name.equals(issuerName, ignoreCase = true)) return false
            val suffix = eMoney.cardNumber?.takeLast(4) ?: uidPrefix
            if (!suffix.isNullOrEmpty() && name.equals("$issuerName ($suffix)", ignoreCase = true)) return false
        }
        return true
    }

    fun computeSignatureKey(card: NfcCard): String {
        val em = card.eMoney
        val cardNum = em?.cardNumber?.filter { it.isLetterOrDigit() }?.takeIf { it.length >= 6 }
        if (em != null && cardNum != null) {
            return "emoney:${em.issuer.name}:$cardNum"
        }
        val uid = card.uidHex?.let { HexCodec.normalize(it) }?.takeIf { it.isNotEmpty() }
        if (uid != null) {
            return "uid:$uid"
        }
        return "card:${card.id}"
    }

    fun findMatches(
        scanned: NfcCard,
        vaultCards: List<NfcCard>,
    ): List<CardSignatureMatch> {
        val scannedUid = scanned.uidHex?.let { HexCodec.normalize(it) }?.takeIf { it.isNotEmpty() }
        val scannedNdef = scanned.rawNdefHex?.let { HexCodec.normalize(it) }?.takeIf { it.isNotEmpty() }
        val scannedAids = scanned.isoDep?.detectedAids.orEmpty()
            .map { HexCodec.normalize(it.aidHex) }
            .filter { it.isNotEmpty() }
            .toSet()
        val scannedSysCode = scanned.nfcF?.systemCodeHex?.let { HexCodec.normalize(it) }?.takeIf { it.isNotEmpty() }
        val scannedAtqa = scanned.nfcA?.atqaHex?.let { HexCodec.normalize(it) }?.takeIf { it.isNotEmpty() }
        val scannedSak = scanned.nfcA?.sakHex?.let { HexCodec.normalize(it) }?.takeIf { it.isNotEmpty() }
        val scannedChip = scanned.chipSummary?.chipName?.trim()?.takeIf { it.isNotEmpty() }
        val scannedTechs = scanned.technologies.toSet()
        val scannedEm = scanned.eMoney
        val scannedEmNum = scannedEm?.cardNumber?.filter { it.isLetterOrDigit() }?.takeIf { it.length >= 6 }

        val matches = mutableListOf<CardSignatureMatch>()

        for (candidate in vaultCards) {
            if (candidate.id == scanned.id || candidate.archived) continue

            val strategy = candidate.signatureMatchStrategy()
            var score = 0
            var exact = false
            val breakdown = mutableListOf<SignalScore>()

            fun addSignal(label: String, pts: Int, markExact: Boolean = false) {
                score += pts
                if (markExact) exact = true
                breakdown += SignalScore(label, pts)
            }

            val candEm = candidate.eMoney
            val candEmNum = candEm?.cardNumber?.filter { it.isLetterOrDigit() }?.takeIf { it.length >= 6 }
            val candUid = candidate.uidHex?.let { HexCodec.normalize(it) }?.takeIf { it.isNotEmpty() }
            val candNdef = candidate.rawNdefHex?.let { HexCodec.normalize(it) }?.takeIf { it.isNotEmpty() }
            val candAids = candidate.isoDep?.detectedAids.orEmpty()
                .map { HexCodec.normalize(it.aidHex) }
                .filter { it.isNotEmpty() }
                .toSet()
            val candSysCode = candidate.nfcF?.systemCodeHex?.let { HexCodec.normalize(it) }?.takeIf { it.isNotEmpty() }
            val candAtqa = candidate.nfcA?.atqaHex?.let { HexCodec.normalize(it) }?.takeIf { it.isNotEmpty() }
            val candSak = candidate.nfcA?.sakHex?.let { HexCodec.normalize(it) }?.takeIf { it.isNotEmpty() }
            val candChip = candidate.chipSummary?.chipName?.trim()?.takeIf { it.isNotEmpty() }
            val candTechs = candidate.technologies.toSet()

            when (strategy) {
                SignatureMatchStrategy.EMONEY_CARD_NO -> {
                    if (scannedEm != null && candEm != null && scannedEm.issuer == candEm.issuer &&
                        scannedEmNum != null && candEmNum != null && scannedEmNum == candEmNum
                    ) {
                        addSignal("E-Money #${EMoneyTopUpRegistry.maskCardNumber(scannedEmNum)}", 95, markExact = true)
                    }
                }
                SignatureMatchStrategy.UID_AND_TECH -> {
                    if (scannedUid != null && candUid != null && scannedUid.length >= 8 && scannedUid == candUid) {
                        addSignal("UID: $scannedUid", 75, markExact = true)
                    }
                    if (scannedAtqa != null && scannedSak != null && scannedAtqa == candAtqa && scannedSak == candSak) {
                        addSignal("ATQA/SAK: $scannedAtqa/$scannedSak", 15)
                    }
                    if (scannedTechs.isNotEmpty() && scannedTechs == candTechs) {
                        addSignal("Tech Stack", 10)
                    }
                }
                SignatureMatchStrategy.NDEF_HASH -> {
                    if (scannedNdef != null && candNdef != null && scannedNdef == candNdef) {
                        addSignal("NDEF Payload", 90, markExact = true)
                    }
                }
                SignatureMatchStrategy.AID_SET -> {
                    val overlapAids = scannedAids.intersect(candAids)
                    if (overlapAids.isNotEmpty()) {
                        val allMatch = scannedAids == candAids && candAids.isNotEmpty()
                        addSignal(
                            "AIDs: ${overlapAids.take(2).joinToString(",")}",
                            if (allMatch) 85 else 60,
                            markExact = allMatch,
                        )
                    }
                }
                SignatureMatchStrategy.AUTO -> {
                    // 1. Exact E-Money (issuer + card number)
                    if (scannedEm != null && candEm != null && scannedEm.issuer == candEm.issuer) {
                        if (scannedEmNum != null && candEmNum != null && scannedEmNum == candEmNum) {
                            addSignal("E-Money #${EMoneyTopUpRegistry.maskCardNumber(scannedEmNum)}", 85, markExact = true)
                        } else {
                            addSignal("Issuer: ${scannedEm.issuer.displayName}", 15)
                        }
                    }

                    // 2. Exact UID match (>= 4 bytes / 8 hex chars)
                    if (scannedUid != null && candUid != null && scannedUid.length >= 8 && scannedUid == candUid) {
                        addSignal("UID: $scannedUid", 65, markExact = true)
                    }

                    // 3. Exact raw NDEF payload match
                    if (scannedNdef != null && candNdef != null && scannedNdef == candNdef) {
                        addSignal("NDEF Payload", 25)
                    }

                    // 4. Overlapping ISO-DEP AIDs
                    val overlapAids = scannedAids.intersect(candAids)
                    if (overlapAids.isNotEmpty()) {
                        addSignal("AIDs: ${overlapAids.take(2).joinToString(",")}", 20)
                    }

                    // 5. FeliCa system code match
                    if (scannedSysCode != null && candSysCode != null && scannedSysCode == candSysCode) {
                        addSignal("FeliCa Sys: $scannedSysCode", 20)
                    }

                    // 6. ATQA + SAK match
                    if (scannedAtqa != null && scannedSak != null && scannedAtqa == candAtqa && scannedSak == candSak) {
                        addSignal("ATQA/SAK: $scannedAtqa/$scannedSak", 15)
                    }

                    // 7. Chip name match
                    if (scannedChip != null && candChip != null && scannedChip.equals(candChip, ignoreCase = true)) {
                        addSignal("Chip: $scannedChip", 15)
                    }

                    // 8. Exact technology stack match
                    if (scannedTechs.isNotEmpty() && scannedTechs == candTechs) {
                        addSignal("Tech Stack", 10)
                    }
                }
            }

            val level = when {
                exact -> SignatureMatchLevel.EXACT_CARD
                score >= 60 -> SignatureMatchLevel.STRONG_SIGNATURE
                score >= 40 -> SignatureMatchLevel.SIMILAR_SIGNATURE
                else -> null
            } ?: continue

            val clampedScore = when (level) {
                SignatureMatchLevel.EXACT_CARD -> score.coerceIn(85, 100)
                SignatureMatchLevel.STRONG_SIGNATURE -> score.coerceIn(60, 95)
                SignatureMatchLevel.SIMILAR_SIGNATURE -> score.coerceIn(40, 59)
            }

            matches += CardSignatureMatch(
                matchedCardId = candidate.id,
                matchedCardName = candidate.name,
                matchLevel = level,
                score = clampedScore,
                matchedSignals = breakdown.map { it.signal },
                isCustomLabeled = isCustomLabeled(candidate),
                signalBreakdown = breakdown,
            )
        }

        return matches.sortedWith(
            compareBy<CardSignatureMatch> { it.matchLevel.ordinal }
                .thenByDescending { it.isCustomLabeled }
                .thenByDescending { it.score },
        )
    }
}
