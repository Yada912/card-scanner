package io.github.yada912.cardscanner.system.endpoints

import android.content.Intent
import android.net.Uri
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.export.ExportArtifact
import io.github.yada912.cardscanner.model.export.ExportFormat
import io.github.yada912.cardscanner.model.export.ExportOptions
import io.github.yada912.cardscanner.model.export.ImportConflictPolicy
import io.github.yada912.cardscanner.model.export.ImportPreview
import io.github.yada912.cardscanner.model.export.ImportResult
import java.io.File

/**
 * Ready-to-share exported file bundled with a FileProvider content URI and ACTION_SEND Intent.
 */
data class ShareableExport(
    val artifact: ExportArtifact,
    val file: File,
    val contentUri: Uri,
    val shareIntent: Intent,
)

/**
 * Exports single cards or full vault bundles as standalone, portable artifacts
 * (.nfccard.json, .nfcbundle.json, Flipper .nfc, MIFARE .mfd, raw .ndef, compact cardscanner:// URI)
 * and imports/validates incoming files or URIs.
 */
interface TransferEndpoint {
    suspend fun exportCard(
        cardId: String,
        format: ExportFormat = ExportFormat.CARD_JSON_V1,
        options: ExportOptions = ExportOptions(),
    ): SystemResult<ExportArtifact>

    suspend fun exportBundle(
        cardIds: List<String>? = null,
        includeCollections: Boolean = true,
        options: ExportOptions = ExportOptions(),
    ): SystemResult<ExportArtifact>

    suspend fun exportCardToFile(
        cardId: String,
        destinationFile: File,
        format: ExportFormat = ExportFormat.CARD_JSON_V1,
        options: ExportOptions = ExportOptions(),
    ): SystemResult<ExportArtifact>

    suspend fun exportCardToUri(
        cardId: String,
        destinationUri: Uri,
        format: ExportFormat = ExportFormat.CARD_JSON_V1,
        options: ExportOptions = ExportOptions(),
    ): SystemResult<ExportArtifact>

    suspend fun exportBundleToUri(
        destinationUri: Uri,
        cardIds: List<String>? = null,
        includeCollections: Boolean = true,
        options: ExportOptions = ExportOptions(),
    ): SystemResult<ExportArtifact>

    suspend fun prepareShareableExport(
        cardId: String,
        format: ExportFormat = ExportFormat.CARD_JSON_V1,
        options: ExportOptions = ExportOptions(),
    ): SystemResult<ShareableExport>

    suspend fun prepareShareableBundle(
        cardIds: List<String>? = null,
        options: ExportOptions = ExportOptions(),
    ): SystemResult<ShareableExport>

    suspend fun exportCompactUri(
        cardId: String,
        options: ExportOptions = ExportOptions(),
    ): SystemResult<String>

    suspend fun inspectImportBytes(
        bytes: ByteArray,
        fileNameHint: String? = null,
    ): SystemResult<ImportPreview>

    suspend fun inspectImportUri(uri: Uri): SystemResult<ImportPreview>

    suspend fun importFromBytes(
        bytes: ByteArray,
        passphrase: String? = null,
        conflictPolicy: ImportConflictPolicy = ImportConflictPolicy.KEEP_BOTH,
        fileNameHint: String? = null,
    ): SystemResult<ImportResult>

    suspend fun importFromUri(
        uri: Uri,
        passphrase: String? = null,
        conflictPolicy: ImportConflictPolicy = ImportConflictPolicy.KEEP_BOTH,
    ): SystemResult<ImportResult>

    suspend fun importFromCompactUri(
        uriString: String,
        conflictPolicy: ImportConflictPolicy = ImportConflictPolicy.KEEP_BOTH,
    ): SystemResult<ImportResult>
}
