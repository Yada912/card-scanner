package io.github.yada912.cardscanner.system.impl

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import io.github.yada912.cardscanner.model.CardFilter
import io.github.yada912.cardscanner.model.CardOrigin
import io.github.yada912.cardscanner.model.DiagnosticSeverity
import io.github.yada912.cardscanner.model.ErrorCode
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.export.CardExportCodec
import io.github.yada912.cardscanner.model.export.ExportArtifact
import io.github.yada912.cardscanner.model.export.ExportFormat
import io.github.yada912.cardscanner.model.export.ExportOptions
import io.github.yada912.cardscanner.model.export.ImportConflictPolicy
import io.github.yada912.cardscanner.model.export.ImportPreview
import io.github.yada912.cardscanner.model.export.ImportResult
import io.github.yada912.cardscanner.system.endpoints.DiagnosticsEndpoint
import io.github.yada912.cardscanner.system.endpoints.ShareableExport
import io.github.yada912.cardscanner.system.endpoints.TransferEndpoint
import io.github.yada912.cardscanner.system.storage.CardStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID

class TransferEndpointImpl(
    private val context: Context,
    private val storage: CardStorage,
    private val diagnostics: DiagnosticsEndpoint,
) : TransferEndpoint {

    private val fileProviderAuthority: String
        get() = "${context.packageName}.fileprovider"

    override suspend fun exportCard(
        cardId: String,
        format: ExportFormat,
        options: ExportOptions,
    ): SystemResult<ExportArtifact> {
        val card = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        return runCatching {
            CardExportCodec.exportCard(card, format, options)
        }.fold(
            onSuccess = { SystemResult.success(it) },
            onFailure = { SystemResult.failure(ErrorCode.EXPORT_FAILED, "Export failed: ${it.message}", it.message) },
        )
    }

    override suspend fun exportBundle(
        cardIds: List<String>?,
        includeCollections: Boolean,
        options: ExportOptions,
    ): SystemResult<ExportArtifact> {
        val cards = if (cardIds == null) {
            storage.listCards(CardFilter(includeArchived = true))
        } else {
            cardIds.mapNotNull { storage.getCard(it) }
        }
        val collections = if (includeCollections) storage.listCollections() else emptyList()
        return runCatching {
            CardExportCodec.exportBundle(cards, collections, options)
        }.fold(
            onSuccess = {
                storage.setLastExportEpochMs(System.currentTimeMillis())
                SystemResult.success(it)
            },
            onFailure = { SystemResult.failure(ErrorCode.EXPORT_FAILED, "Bundle export failed: ${it.message}", it.message) },
        )
    }

    override suspend fun exportCardToFile(
        cardId: String,
        destinationFile: File,
        format: ExportFormat,
        options: ExportOptions,
    ): SystemResult<ExportArtifact> = withContext(Dispatchers.IO) {
        val artifact = exportCard(cardId, format, options).let {
            if (it is SystemResult.Failure) return@withContext it
            it.getOrNull()!!
        }
        runCatching {
            destinationFile.parentFile?.mkdirs()
            destinationFile.writeBytes(artifact.bytes)
            artifact
        }.fold(
            onSuccess = { SystemResult.success(it) },
            onFailure = { SystemResult.failure(ErrorCode.IO_ERROR, "Failed writing file: ${it.message}", it.message) },
        )
    }

    override suspend fun exportCardToUri(
        cardId: String,
        destinationUri: Uri,
        format: ExportFormat,
        options: ExportOptions,
    ): SystemResult<ExportArtifact> = withContext(Dispatchers.IO) {
        val artifact = exportCard(cardId, format, options).let {
            if (it is SystemResult.Failure) return@withContext it
            it.getOrNull()!!
        }
        writeBytesToUri(destinationUri, artifact)
    }

    override suspend fun exportBundleToUri(
        destinationUri: Uri,
        cardIds: List<String>?,
        includeCollections: Boolean,
        options: ExportOptions,
    ): SystemResult<ExportArtifact> = withContext(Dispatchers.IO) {
        val artifact = exportBundle(cardIds, includeCollections, options).let {
            if (it is SystemResult.Failure) return@withContext it
            it.getOrNull()!!
        }
        writeBytesToUri(destinationUri, artifact)
    }

    override suspend fun prepareShareableExport(
        cardId: String,
        format: ExportFormat,
        options: ExportOptions,
    ): SystemResult<ShareableExport> = withContext(Dispatchers.IO) {
        val artifact = exportCard(cardId, format, options).let {
            if (it is SystemResult.Failure) return@withContext it
            it.getOrNull()!!
        }
        buildShareable(artifact)
    }

    override suspend fun prepareShareableBundle(
        cardIds: List<String>?,
        options: ExportOptions,
    ): SystemResult<ShareableExport> = withContext(Dispatchers.IO) {
        val artifact = exportBundle(cardIds, includeCollections = true, options = options).let {
            if (it is SystemResult.Failure) return@withContext it
            it.getOrNull()!!
        }
        buildShareable(artifact)
    }

    override suspend fun exportCompactUri(cardId: String, options: ExportOptions): SystemResult<String> {
        val card = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        return runCatching {
            CardExportCodec.exportCompactUri(card, options)
        }.fold(
            onSuccess = { SystemResult.success(it) },
            onFailure = { SystemResult.failure(ErrorCode.EXPORT_FAILED, "Compact URI export failed: ${it.message}", it.message) },
        )
    }

    override suspend fun inspectImportBytes(bytes: ByteArray, fileNameHint: String?): SystemResult<ImportPreview> =
        CardExportCodec.inspectBytes(bytes, fileNameHint)

    override suspend fun inspectImportUri(uri: Uri): SystemResult<ImportPreview> = withContext(Dispatchers.IO) {
        val (bytes, nameHint) = readBytesFromUri(uri)
            ?: return@withContext SystemResult.failure(ErrorCode.IO_ERROR, "Could not read URI: $uri")
        CardExportCodec.inspectBytes(bytes, nameHint)
    }

    override suspend fun importFromBytes(
        bytes: ByteArray,
        passphrase: String?,
        conflictPolicy: ImportConflictPolicy,
        fileNameHint: String?,
    ): SystemResult<ImportResult> {
        val decoded = CardExportCodec.importAny(bytes, passphrase, fileNameHint)
        if (decoded is SystemResult.Failure) return decoded
        val payload = decoded.getOrNull()!!

        val imported = mutableListOf<NfcCard>()
        var skipped = 0
        val warnings = mutableListOf<String>()
        val now = System.currentTimeMillis()

        for (rawCard in payload.cards) {
            val existing = storage.getCard(rawCard.id)
            if (existing != null) {
                when (conflictPolicy) {
                    ImportConflictPolicy.SKIP -> {
                        skipped++
                        continue
                    }
                    ImportConflictPolicy.OVERWRITE -> {
                        val saved = storage.upsertCard(
                            rawCard.copy(updatedAtEpochMs = now),
                            revisionReason = "import_overwrite",
                        )
                        imported += saved
                    }
                    ImportConflictPolicy.KEEP_BOTH -> {
                        val renamed = rawCard.copy(
                            id = UUID.randomUUID().toString(),
                            name = "${rawCard.name} (Imported)",
                            origin = CardOrigin.IMPORTED,
                            createdAtEpochMs = now,
                            updatedAtEpochMs = now,
                        )
                        imported += storage.upsertCard(renamed, revisionReason = null)
                    }
                }
            } else {
                val toSave = rawCard.copy(
                    origin = if (rawCard.origin == CardOrigin.SCANNED) CardOrigin.IMPORTED else rawCard.origin,
                    updatedAtEpochMs = now,
                )
                imported += storage.upsertCard(toSave, revisionReason = null)
            }
        }

        var colImported = 0
        for (col in payload.collections) {
            if (storage.getCollection(col.id) == null || conflictPolicy == ImportConflictPolicy.OVERWRITE) {
                storage.upsertCollection(col)
                col.cardIds.forEach { cid ->
                    if (storage.getCard(cid) != null) {
                        storage.addCardToCollection(col.id, cid)
                    }
                }
                colImported++
            }
        }

        diagnostics.log(
            DiagnosticSeverity.INFO,
            "Transfer",
            "Imported ${imported.size} card(s), skipped $skipped",
        )
        return SystemResult.success(
            ImportResult(
                importedCards = imported,
                skippedCount = skipped,
                importedCollectionsCount = colImported,
                warnings = warnings,
            ),
        )
    }

    override suspend fun importFromUri(
        uri: Uri,
        passphrase: String?,
        conflictPolicy: ImportConflictPolicy,
    ): SystemResult<ImportResult> = withContext(Dispatchers.IO) {
        val (bytes, nameHint) = readBytesFromUri(uri)
            ?: return@withContext SystemResult.failure(ErrorCode.IO_ERROR, "Could not read URI: $uri")
        importFromBytes(bytes, passphrase, conflictPolicy, nameHint)
    }

    override suspend fun importFromCompactUri(
        uriString: String,
        conflictPolicy: ImportConflictPolicy,
    ): SystemResult<ImportResult> = importFromBytes(
        bytes = uriString.trim().toByteArray(StandardCharsets.UTF_8),
        passphrase = null,
        conflictPolicy = conflictPolicy,
        fileNameHint = "compact.uri.txt",
    )

    private fun writeBytesToUri(destinationUri: Uri, artifact: ExportArtifact): SystemResult<ExportArtifact> {
        return runCatching {
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                out.write(artifact.bytes)
                out.flush()
            } ?: error("ContentResolver returned null OutputStream")
            artifact
        }.fold(
            onSuccess = { SystemResult.success(it) },
            onFailure = { SystemResult.failure(ErrorCode.IO_ERROR, "Failed writing URI: ${it.message}", it.message) },
        )
    }

    private fun readBytesFromUri(uri: Uri): Pair<ByteArray, String?>? {
        return runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            var name: String? = uri.lastPathSegment
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) name = c.getString(0)
                }
            }
            bytes to name
        }.getOrNull()
    }

    private fun buildShareable(artifact: ExportArtifact): SystemResult<ShareableExport> {
        return runCatching {
            val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val outFile = File(exportsDir, artifact.suggestedFileName)
            outFile.writeBytes(artifact.bytes)
            val contentUri = FileProvider.getUriForFile(context, fileProviderAuthority, outFile)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = artifact.mimeType
                putExtra(Intent.EXTRA_STREAM, contentUri)
                putExtra(Intent.EXTRA_SUBJECT, artifact.suggestedFileName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ShareableExport(
                artifact = artifact,
                file = outFile,
                contentUri = contentUri,
                shareIntent = Intent.createChooser(shareIntent, "Share NFC Card Export"),
            )
        }.fold(
            onSuccess = { SystemResult.success(it) },
            onFailure = {
                SystemResult.failure(
                    ErrorCode.EXPORT_FAILED,
                    "Failed preparing shareable export (ensure FileProvider '$fileProviderAuthority' is declared): ${it.message}",
                    it.message,
                )
            },
        )
    }
}
