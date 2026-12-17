package io.github.yada912.cardscanner.model.validation

import io.github.yada912.cardscanner.model.NdefRecordModel
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.codec.MifareAccessBits
import io.github.yada912.cardscanner.model.codec.NdefCodec

data class ValidationIssue(
    val field: String,
    val message: String,
    val isBlocking: Boolean = true,
)

data class ValidationReport(
    val isValid: Boolean,
    val issues: List<ValidationIssue> = emptyList(),
)

object CardValidator {

    fun validateCard(card: NfcCard): ValidationReport {
        val issues = mutableListOf<ValidationIssue>()

        if (card.id.isBlank()) {
            issues += ValidationIssue("id", "Card ID must not be blank")
        }
        if (card.name.isBlank()) {
            issues += ValidationIssue("name", "Card name must not be blank")
        }
        if (!card.uidHex.isNullOrBlank() && !HexCodec.isValidHex(card.uidHex)) {
            issues += ValidationIssue("uidHex", "UID must be valid hex")
        }

        validateNdefRecords(card.ndefRecords, issues)

        card.virtualProfile?.let { profile ->
            for ((idx, aid) in profile.aids.withIndex()) {
                val clean = HexCodec.normalize(aid)
                if (!HexCodec.isValidHex(clean) || clean.length !in 10..32) {
                    issues += ValidationIssue(
                        "virtualProfile.aids[$idx]",
                        "ISO 7816 AID '$aid' must be 5 to 16 bytes (10-32 hex chars)",
                    )
                }
            }
            for ((idx, file) in profile.files.withIndex()) {
                val fid = HexCodec.normalize(file.fileIdHex)
                if (!HexCodec.isValidHex(fid) || fid.length != 4) {
                    issues += ValidationIssue(
                        "virtualProfile.files[$idx].fileIdHex",
                        "File ID must be 2 bytes (4 hex chars)",
                    )
                }
                if (!HexCodec.isValidHex(file.contentHex)) {
                    issues += ValidationIssue(
                        "virtualProfile.files[$idx].contentHex",
                        "Virtual file content must be valid hex",
                    )
                }
            }
        }

        card.mifareClassic?.let { mc ->
            for (sector in mc.sectors) {
                for (block in sector.blocks) {
                    val data = HexCodec.decodeOrNull(block.dataHex)
                    if (data == null || data.size != 16) {
                        issues += ValidationIssue(
                            "mifareClassic.block[${block.absoluteIndex}]",
                            "MIFARE Classic block must be exactly 16 bytes",
                        )
                    } else if (block.isTrailer && !MifareAccessBits.validateTrailer(data).isValid) {
                        issues += ValidationIssue(
                            "mifareClassic.block[${block.absoluteIndex}]",
                            "Sector trailer access bits fail complement verification (unsafe to write)",
                        )
                    }
                }
            }
        }

        card.mifareUltralight?.let { ul ->
            for (page in ul.pages) {
                val data = HexCodec.decodeOrNull(page.dataHex)
                if (data == null || data.size != 4) {
                    issues += ValidationIssue(
                        "mifareUltralight.page[${page.index}]",
                        "Ultralight/NTAG page must be exactly 4 bytes",
                    )
                }
            }
        }

        return ValidationReport(
            isValid = issues.none { it.isBlocking },
            issues = issues,
        )
    }

    fun validateNdefRecords(records: List<NdefRecordModel>, outIssues: MutableList<ValidationIssue>) {
        if (records.isEmpty()) return
        for ((idx, rec) in records.withIndex()) {
            if (!HexCodec.isValidHex(rec.typeHex)) {
                outIssues += ValidationIssue("ndefRecords[$idx].typeHex", "Invalid NDEF type hex")
            }
            if (!HexCodec.isValidHex(rec.idHex)) {
                outIssues += ValidationIssue("ndefRecords[$idx].idHex", "Invalid NDEF id hex")
            }
            if (!HexCodec.isValidHex(rec.payloadHex)) {
                outIssues += ValidationIssue("ndefRecords[$idx].payloadHex", "Invalid NDEF payload hex")
            }
        }
        if (outIssues.none { it.field.startsWith("ndefRecords") }) {
            runCatching { NdefCodec.encode(records) }.onFailure {
                outIssues += ValidationIssue("ndefRecords", "Failed to encode NDEF message: ${it.message}")
            }
        }
    }

    fun validateMifareBlockWrite(blockIndex: Int, dataHex: String, allowTrailer: Boolean, allowBlock0: Boolean): String? {
        val bytes = HexCodec.decodeOrNull(dataHex)
            ?: return "Block data must be valid hex"
        if (bytes.size != 16) return "Block data must be exactly 16 bytes (got ${bytes.size})"
        if (blockIndex == 0 && !allowBlock0) {
            return "Block 0 (manufacturer block) modification requires explicit allowBlock0 override"
        }
        val isTrailer = if (blockIndex < 128) (blockIndex % 4 == 3) else ((blockIndex - 128) % 16 == 15)
        if (isTrailer) {
            if (!allowTrailer) {
                return "Sector trailer modification requires explicit allowTrailer override"
            }
            if (!MifareAccessBits.validateTrailer(bytes).isValid) {
                return "Invalid MIFARE sector trailer access bits (would permanently lock sector)"
            }
        }
        return null
    }

    fun validateUltralightPageWrite(pageIndex: Int, dataHex: String, allowSystemPageWrite: Boolean): String? {
        val bytes = HexCodec.decodeOrNull(dataHex)
            ?: return "Page data must be valid hex"
        if (bytes.size != 4) return "Ultralight/NTAG page must be exactly 4 bytes (got ${bytes.size})"
        if (pageIndex < 4 && !allowSystemPageWrite) {
            return "System/lock/CC page $pageIndex requires explicit allowSystemPageWrite override"
        }
        return null
    }
}
