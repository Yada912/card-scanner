package io.github.yada912.cardscanner.model.validation

import io.github.yada912.cardscanner.model.CardDiff
import io.github.yada912.cardscanner.model.CardFieldChange
import io.github.yada912.cardscanner.model.NfcCard

object CardDiffEngine {

    fun diff(a: NfcCard, b: NfcCard): CardDiff {
        val changes = mutableListOf<CardFieldChange>()

        fun cmp(path: String, v1: Any?, v2: Any?) {
            if (v1 != v2) {
                changes += CardFieldChange(path, v1?.toString(), v2?.toString())
            }
        }

        cmp("name", a.name, b.name)
        cmp("origin", a.origin, b.origin)
        cmp("category", a.category, b.category)
        cmp("notes", a.notes, b.notes)
        cmp("tags", a.tags, b.tags)
        cmp("favorite", a.favorite, b.favorite)
        cmp("archived", a.archived, b.archived)
        cmp("uidHex", a.uidHex, b.uidHex)
        cmp("technologies", a.technologies, b.technologies)
        cmp("rawNdefHex", a.rawNdefHex, b.rawNdefHex)
        cmp("ndefRecords.size", a.ndefRecords.size, b.ndefRecords.size)

        val maxNdef = maxOf(a.ndefRecords.size, b.ndefRecords.size)
        for (i in 0 until maxNdef) {
            val r1 = a.ndefRecords.getOrNull(i)
            val r2 = b.ndefRecords.getOrNull(i)
            if (r1 != r2) {
                changes += CardFieldChange(
                    "ndefRecords[$i]",
                    r1?.let { "${it.tnf}:${it.typeHex}:${it.payloadHex}" },
                    r2?.let { "${it.tnf}:${it.typeHex}:${it.payloadHex}" },
                )
            }
        }

        cmp("nfcA", a.nfcA, b.nfcA)
        cmp("nfcB", a.nfcB, b.nfcB)
        cmp("nfcF", a.nfcF, b.nfcF)
        cmp("nfcV", a.nfcV, b.nfcV)
        cmp("isoDep", a.isoDep, b.isoDep)
        cmp("virtualProfile", a.virtualProfile, b.virtualProfile)

        // Compare MIFARE Classic blocks cleanly by absolute index
        val blocksA = a.mifareClassic?.sectors?.flatMap { it.blocks }?.associateBy { it.absoluteIndex }.orEmpty()
        val blocksB = b.mifareClassic?.sectors?.flatMap { it.blocks }?.associateBy { it.absoluteIndex }.orEmpty()
        for (idx in (blocksA.keys + blocksB.keys).sorted()) {
            val hexA = blocksA[idx]?.dataHex
            val hexB = blocksB[idx]?.dataHex
            if (hexA != hexB) {
                changes += CardFieldChange("mifareClassic.block[$idx]", hexA, hexB)
            }
        }

        // Compare Ultralight pages by index
        val pagesA = a.mifareUltralight?.pages?.associateBy { it.index }.orEmpty()
        val pagesB = b.mifareUltralight?.pages?.associateBy { it.index }.orEmpty()
        for (idx in (pagesA.keys + pagesB.keys).sorted()) {
            val hexA = pagesA[idx]?.dataHex
            val hexB = pagesB[idx]?.dataHex
            if (hexA != hexB) {
                changes += CardFieldChange("mifareUltralight.page[$idx]", hexA, hexB)
            }
        }

        return CardDiff(
            cardAId = a.id,
            cardBId = b.id,
            isIdentical = changes.isEmpty(),
            changes = changes,
        )
    }
}
