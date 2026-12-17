package io.github.yada912.cardscanner.system.impl

import android.nfc.Tag
import io.github.yada912.cardscanner.model.DiagnosticSeverity
import io.github.yada912.cardscanner.model.ErrorCode
import io.github.yada912.cardscanner.model.NdefRecordModel
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.WriteDryRunReport
import io.github.yada912.cardscanner.model.WriteEvent
import io.github.yada912.cardscanner.model.WriteMode
import io.github.yada912.cardscanner.model.WriteOptions
import io.github.yada912.cardscanner.model.WriteRequest
import io.github.yada912.cardscanner.model.WriteSessionState
import io.github.yada912.cardscanner.system.endpoints.DiagnosticsEndpoint
import io.github.yada912.cardscanner.system.endpoints.NfcHardwareEndpoint
import io.github.yada912.cardscanner.system.endpoints.WriteEndpoint
import io.github.yada912.cardscanner.system.nfc.NfcActivityBridge
import io.github.yada912.cardscanner.system.nfc.TagWriterEngine
import io.github.yada912.cardscanner.system.storage.CardStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class WriteEndpointImpl(
    private val storage: CardStorage,
    private val hardware: NfcHardwareEndpoint,
    private val writerEngine: TagWriterEngine,
    private val activityBridge: NfcActivityBridge,
    private val diagnostics: DiagnosticsEndpoint,
    private val scope: CoroutineScope,
) : WriteEndpoint {

    private val _sessionState = MutableStateFlow(WriteSessionState.IDLE)
    override val sessionState: StateFlow<WriteSessionState> = _sessionState.asStateFlow()

    private val _events = MutableSharedFlow<WriteEvent>(extraBufferCapacity = 16)
    override val events: SharedFlow<WriteEvent> = _events.asSharedFlow()

    @Volatile
    private var pendingRequest: WriteRequest? = null

    override suspend fun armWrite(request: WriteRequest): SystemResult<Unit> {
        if (request.mode == WriteMode.MAKE_NDEF_READ_ONLY && !request.options.confirmIrreversibleReadOnly) {
            return SystemResult.failure(
                ErrorCode.UNSAFE_OPERATION_BLOCKED,
                "confirmIrreversibleReadOnly must be true to permanently lock a tag read-only",
            )
        }
        if (request.sourceCardId != null && storage.getCard(request.sourceCardId!!) == null) {
            return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Source card '${request.sourceCardId}' not found")
        }
        val caps = hardware.capabilities.value
        if (!caps.hasNfcHardware) {
            return SystemResult.failure(ErrorCode.NFC_UNSUPPORTED, "Device does not have NFC hardware")
        }
        if (!caps.isNfcEnabled) {
            return SystemResult.failure(ErrorCode.NFC_DISABLED, "NFC adapter is turned off")
        }

        pendingRequest = request
        _sessionState.value = WriteSessionState.ARMED_WAITING_FOR_TAG
        _events.emit(WriteEvent.ReadyForTag(request.mode))
        activityBridge.setMode(
            NfcActivityBridge.ActiveMode.READER_WRITE,
            caps.oemGuidance.suggestedReaderPresenceCheckDelayMs,
        )
        diagnostics.log(DiagnosticSeverity.INFO, "Write", "Armed write operation: ${request.mode}")
        return SystemResult.success(Unit)
    }

    override suspend fun armCloneToPhysicalTag(sourceCardId: String, options: WriteOptions): SystemResult<Unit> {
        val card = storage.getCard(sourceCardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Source card '$sourceCardId' not found")
        val mode = when {
            card.ndefRecords.isNotEmpty() || !card.rawNdefHex.isNullOrBlank() -> WriteMode.NDEF_FROM_CARD_OR_RECORDS
            card.mifareUltralight != null -> WriteMode.MIFARE_ULTRALIGHT_PAGES
            card.mifareClassic != null -> WriteMode.MIFARE_CLASSIC_BLOCKS
            card.nfcV != null -> WriteMode.NFC_V_BLOCKS
            else -> return SystemResult.failure(
                ErrorCode.VALIDATION_FAILED,
                "Source card '${card.name}' has no writable NDEF, Ultralight, MIFARE Classic, or NFC-V payload",
            )
        }
        return armWrite(WriteRequest(mode = mode, sourceCardId = sourceCardId, options = options))
    }

    override suspend fun armWriteNdefRecords(records: List<NdefRecordModel>, options: WriteOptions): SystemResult<Unit> =
        armWrite(WriteRequest(mode = WriteMode.NDEF_FROM_CARD_OR_RECORDS, ndefRecords = records, options = options))

    override suspend fun armEraseTag(options: WriteOptions): SystemResult<Unit> =
        armWrite(WriteRequest(mode = WriteMode.ERASE_NDEF_BLANK, options = options))

    override suspend fun armMakeReadOnly(confirmIrreversible: Boolean): SystemResult<Unit> =
        armWrite(
            WriteRequest(
                mode = WriteMode.MAKE_NDEF_READ_ONLY,
                options = WriteOptions(confirmIrreversibleReadOnly = confirmIrreversible),
            ),
        )

    override suspend fun cancelWrite(): SystemResult<Unit> {
        pendingRequest = null
        _sessionState.value = WriteSessionState.IDLE
        activityBridge.setMode(NfcActivityBridge.ActiveMode.IDLE_HCE_PREFERRED)
        return SystemResult.success(Unit)
    }

    override suspend fun dryRunCheck(tag: Tag, request: WriteRequest): SystemResult<WriteDryRunReport> {
        val source: NfcCard? = request.sourceCardId?.let { storage.getCard(it) }
        if (request.sourceCardId != null && source == null) {
            return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Source card '${request.sourceCardId}' not found")
        }
        return writerEngine.dryRunCheck(tag, request, source)
    }

    internal fun onTagDiscovered(tag: Tag): Boolean {
        val req = pendingRequest ?: return false
        if (_sessionState.value != WriteSessionState.ARMED_WAITING_FOR_TAG) return false

        pendingRequest = null
        _sessionState.value = WriteSessionState.WRITING_TAG

        scope.launch(Dispatchers.IO) {
            val source = req.sourceCardId?.let { storage.getCard(it) }
            val keys = storage.listMifareKeys().map { it.keyHex }
            val result = writerEngine.writeTag(tag, req, source, keys)
            when (result) {
                is SystemResult.Success -> {
                    _events.emit(WriteEvent.Completed(result.data))
                    diagnostics.log(
                        DiagnosticSeverity.INFO,
                        "Write",
                        "Completed ${req.mode} (${result.data.bytesOrBlocksWritten} units, verified=${result.data.verified})",
                    )
                }
                is SystemResult.Failure -> {
                    _events.emit(WriteEvent.Failed(result.error))
                    diagnostics.log(DiagnosticSeverity.WARN, "Write", "Write failed: ${result.error.message}")
                }
            }
            _sessionState.value = WriteSessionState.IDLE
            activityBridge.setMode(NfcActivityBridge.ActiveMode.IDLE_HCE_PREFERRED)
        }
        return true
    }
}
