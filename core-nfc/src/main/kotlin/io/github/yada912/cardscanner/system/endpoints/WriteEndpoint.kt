package io.github.yada912.cardscanner.system.endpoints

import android.nfc.Tag
import io.github.yada912.cardscanner.model.NdefRecordModel
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.WriteDryRunReport
import io.github.yada912.cardscanner.model.WriteEvent
import io.github.yada912.cardscanner.model.WriteOptions
import io.github.yada912.cardscanner.model.WriteRequest
import io.github.yada912.cardscanner.model.WriteSessionState
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Arms NFC write operations (NDEF, MIFARE Classic blocks, Ultralight/NTAG pages,
 * NFC-V blocks, raw ISO-DEP/tech commands, erase, and irreversible read-only locking)
 * and executes dry-run compatibility checks.
 */
interface WriteEndpoint {
    val sessionState: StateFlow<WriteSessionState>
    val events: SharedFlow<WriteEvent>

    /** Arms NFC Reader Mode to execute [request] on the next tapped tag/device. */
    suspend fun armWrite(request: WriteRequest): SystemResult<Unit>

    /** Convenience helper to write a stored card's NDEF/blocks/pages onto a physical tag. */
    suspend fun armCloneToPhysicalTag(
        sourceCardId: String,
        options: WriteOptions = WriteOptions(),
    ): SystemResult<Unit>

    /** Convenience helper to write a list of NDEF records onto the next tapped tag. */
    suspend fun armWriteNdefRecords(
        records: List<NdefRecordModel>,
        options: WriteOptions = WriteOptions(),
    ): SystemResult<Unit>

    /** Arms Reader Mode to overwrite a tag with an empty NDEF message. */
    suspend fun armEraseTag(options: WriteOptions = WriteOptions()): SystemResult<Unit>

    /** Arms Reader Mode to permanently lock an NDEF tag read-only ([confirmIrreversible] must be true). */
    suspend fun armMakeReadOnly(confirmIrreversible: Boolean): SystemResult<Unit>

    /** Cancels any pending write operation and releases Reader Mode. */
    suspend fun cancelWrite(): SystemResult<Unit>

    /** Checks compatibility of [request] against a live Android [Tag] without writing. */
    suspend fun dryRunCheck(tag: Tag, request: WriteRequest): SystemResult<WriteDryRunReport>
}
