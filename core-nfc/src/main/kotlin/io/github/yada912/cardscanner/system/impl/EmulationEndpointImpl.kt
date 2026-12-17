package io.github.yada912.cardscanner.system.impl

import io.github.yada912.cardscanner.model.ApduLogEntry
import io.github.yada912.cardscanner.model.CardOrigin
import io.github.yada912.cardscanner.model.DiagnosticSeverity
import io.github.yada912.cardscanner.model.EmulationAssessment
import io.github.yada912.cardscanner.model.EmulationSlot
import io.github.yada912.cardscanner.model.EmulationState
import io.github.yada912.cardscanner.model.ErrorCode
import io.github.yada912.cardscanner.model.NdefRecordModel
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.VirtualCardMode
import io.github.yada912.cardscanner.model.VirtualCardProfile
import io.github.yada912.cardscanner.model.VirtualCardSpec
import io.github.yada912.cardscanner.model.VirtualCloneMode
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.codec.NdefCodec
import io.github.yada912.cardscanner.model.hce.PeerTransferProtocol
import io.github.yada912.cardscanner.model.hce.VirtualCardEngine
import io.github.yada912.cardscanner.model.registry.AidRegistry
import io.github.yada912.cardscanner.model.validation.CardValidator
import io.github.yada912.cardscanner.model.validation.EmulationAssessor
import io.github.yada912.cardscanner.system.endpoints.DiagnosticsEndpoint
import io.github.yada912.cardscanner.system.endpoints.EmulationEndpoint
import io.github.yada912.cardscanner.system.endpoints.NfcHardwareEndpoint
import io.github.yada912.cardscanner.system.hce.HceRegistrationManager
import io.github.yada912.cardscanner.system.nfc.NfcActivityBridge
import io.github.yada912.cardscanner.system.storage.CardStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

class EmulationEndpointImpl(
    private val storage: CardStorage,
    private val hardware: NfcHardwareEndpoint,
    private val hceRegistrationManager: HceRegistrationManager,
    private val activityBridge: NfcActivityBridge,
    private val diagnostics: DiagnosticsEndpoint,
    private val scope: CoroutineScope,
    internal val activeEngineRef: AtomicReference<VirtualCardEngine?>,
) : EmulationEndpoint {

    private val _emulationState = MutableStateFlow(EmulationState.INACTIVE)
    override val emulationState: StateFlow<EmulationState> = _emulationState.asStateFlow()

    private val _activeCard = MutableStateFlow<NfcCard?>(null)
    override val activeCard: StateFlow<NfcCard?> = _activeCard.asStateFlow()

    override val apduLogs: Flow<List<ApduLogEntry>> = storage.observeApduLogs(200)

    private val _liveApduStream = MutableSharedFlow<ApduLogEntry>(extraBufferCapacity = 64)
    override val liveApduStream: SharedFlow<ApduLogEntry> = _liveApduStream.asSharedFlow()

    override val slots: Flow<List<EmulationSlot>> = storage.observeSlots()

    init {
        val persistedId = storage.getActiveEmulationCardId()
        if (persistedId != null) {
            val card = storage.getCard(persistedId)
            if (card != null && EmulationAssessor.assess(card, hardware.capabilities.value).canActivateHce) {
                loadEngineFor(card, persistSelection = false)
            } else {
                storage.setActiveEmulationCardId(null)
            }
        }
    }

    override suspend fun assessEmulationSupport(cardId: String): SystemResult<EmulationAssessment> {
        val card = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        return SystemResult.success(EmulationAssessor.assess(card, hardware.capabilities.value))
    }

    override suspend fun createVirtualCard(spec: VirtualCardSpec): SystemResult<NfcCard> {
        if (spec.name.isBlank()) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Virtual card name must not be blank")
        }
        val now = System.currentTimeMillis()
        val rawNdefHex = if (spec.ndefRecords.isNotEmpty()) {
            val encoded = runCatching { NdefCodec.encode(spec.ndefRecords) }.getOrElse {
                return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Failed to encode NDEF records: ${it.message}")
            }
            HexCodec.encode(encoded)
        } else {
            null
        }
        val profile = VirtualCardProfile(
            mode = spec.mode,
            aids = spec.aids.map { HexCodec.normalize(it) }.distinct(),
            emulateType4Ndef = spec.mode == VirtualCardMode.TYPE4_NDEF_TAG ||
                spec.mode == VirtualCardMode.HYBRID_NDEF_AND_APDU,
            allowRemoteNdefWrite = spec.allowRemoteNdefWrite,
            defaultSelectResponseHex = spec.defaultSelectResponseHex,
            files = spec.files,
            apduRules = spec.apduRules,
        )
        val techs = buildList {
            add(NfcTechnology.ISO_DEP)
            if (spec.ndefRecords.isNotEmpty() || profile.emulateType4Ndef) add(NfcTechnology.NDEF)
        }
        val card = NfcCard(
            id = UUID.randomUUID().toString(),
            name = spec.name.trim(),
            origin = CardOrigin.VIRTUAL_CARD,
            category = spec.category,
            notes = spec.notes,
            tags = spec.tags.distinct(),
            customFields = spec.customFields,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            technologies = techs,
            ndefRecords = spec.ndefRecords,
            rawNdefHex = rawNdefHex,
            virtualProfile = profile,
        )
        val validation = CardValidator.validateCard(card)
        if (!validation.isValid) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, validation.issues.first().message)
        }
        val saved = storage.upsertCard(card, revisionReason = null)
        diagnostics.log(DiagnosticSeverity.INFO, "Emulation", "Created virtual card '${saved.name}'", mapOf("cardId" to saved.id))
        return SystemResult.success(saved)
    }

    override suspend fun cloneCardAsVirtual(
        sourceCardId: String,
        name: String?,
        cloneMode: VirtualCloneMode,
    ): SystemResult<NfcCard> {
        val source = storage.getCard(sourceCardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Source card '$sourceCardId' not found")

        val defaultProfile = VirtualCardEngine.defaultProfileFor(source)
        val chosenProfile = when (cloneMode) {
            VirtualCloneMode.AUTO -> defaultProfile
            VirtualCloneMode.TYPE4_NDEF_FROM_CARD -> VirtualCardProfile(
                mode = VirtualCardMode.TYPE4_NDEF_TAG,
                aids = listOf(AidRegistry.AID_NDEF_TYPE4),
                emulateType4Ndef = true,
                allowRemoteNdefWrite = false,
            )
            VirtualCloneMode.ISO_DEP_REPLAY_FROM_CARD -> defaultProfile.copy(
                mode = VirtualCardMode.ISO_DEP_REPLAY,
                emulateType4Ndef = false,
            )
            VirtualCloneMode.HYBRID -> defaultProfile.copy(
                mode = VirtualCardMode.HYBRID_NDEF_AND_APDU,
                emulateType4Ndef = true,
            )
        }

        val now = System.currentTimeMillis()
        val techs = buildList {
            add(NfcTechnology.ISO_DEP)
            if (chosenProfile.emulateType4Ndef || source.ndefRecords.isNotEmpty()) add(NfcTechnology.NDEF)
        }

        val cloned = source.copy(
            id = UUID.randomUUID().toString(),
            name = name?.takeIf { it.isNotBlank() } ?: "${source.name} (Virtual)",
            origin = CardOrigin.CLONED,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            lastUsedAtEpochMs = null,
            usageCount = 0,
            technologies = techs,
            virtualProfile = chosenProfile,
            sourceCardId = source.id,
        )
        val saved = storage.upsertCard(cloned, revisionReason = null)
        diagnostics.log(
            DiagnosticSeverity.INFO,
            "Emulation",
            "Cloned '${source.name}' into virtual card '${saved.name}'",
            mapOf("sourceCardId" to source.id, "clonedCardId" to saved.id),
        )
        return SystemResult.success(saved)
    }

    override suspend fun updateVirtualProfile(
        cardId: String,
        profile: VirtualCardProfile,
    ): SystemResult<NfcCard> {
        val existing = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        val updated = existing.copy(
            virtualProfile = profile,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        val validation = CardValidator.validateCard(updated)
        if (!validation.isValid) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, validation.issues.first().message)
        }
        val saved = storage.upsertCard(updated, revisionReason = "update_virtual_profile")
        if (_activeCard.value?.id == saved.id) {
            loadEngineFor(saved, persistSelection = false)
        }
        return SystemResult.success(saved)
    }

    override suspend fun activateVirtualCard(cardId: String): SystemResult<NfcCard> {
        val card = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        val caps = hardware.capabilities.value
        if (!caps.supportsHceIsoDep) {
            _emulationState.value = EmulationState.HCE_UNAVAILABLE
            return SystemResult.failure(
                ErrorCode.HCE_UNSUPPORTED,
                "Device does not support Android Host Card Emulation (HCE)",
            )
        }
        val assessment = EmulationAssessor.assess(card, caps)
        if (!assessment.canActivateHce) {
            return SystemResult.failure(
                ErrorCode.EMULATION_UNSUPPORTED_FOR_CARD,
                assessment.limitations.firstOrNull() ?: "Card cannot be emulated via HCE",
            )
        }

        val now = System.currentTimeMillis()
        val withUsage = storage.upsertCard(
            card.copy(
                lastUsedAtEpochMs = now,
                usageCount = card.usageCount + 1,
            ),
            revisionReason = null,
        )
        loadEngineFor(withUsage, persistSelection = true)
        diagnostics.log(
            DiagnosticSeverity.INFO,
            "Emulation",
            "Activated HCE virtual card '${withUsage.name}'",
            mapOf("cardId" to withUsage.id, "aids" to assessment.supportedAids.joinToString(",")),
        )
        return SystemResult.success(withUsage)
    }

    override suspend fun deactivateEmulation(): SystemResult<Unit> {
        activeEngineRef.set(null)
        _activeCard.value = null
        _emulationState.value = EmulationState.INACTIVE
        storage.setActiveEmulationCardId(null)
        hceRegistrationManager.removeDynamicAids()
        activityBridge.setHcePreferred(false)
        diagnostics.log(DiagnosticSeverity.INFO, "Emulation", "Deactivated virtual card emulation")
        return SystemResult.success(Unit)
    }

    override suspend fun assignSlot(slotIndex: Int, cardId: String?, label: String?): SystemResult<EmulationSlot> {
        if (slotIndex !in 0..9) {
            return SystemResult.failure(ErrorCode.SLOT_INVALID, "Slot index must be between 0 and 9")
        }
        if (cardId != null && storage.getCard(cardId) == null) {
            return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        }
        val slot = storage.assignSlot(slotIndex, cardId, label, System.currentTimeMillis())
        return SystemResult.success(slot)
    }

    override suspend fun activateSlot(slotIndex: Int): SystemResult<NfcCard> {
        if (slotIndex !in 0..9) {
            return SystemResult.failure(ErrorCode.SLOT_INVALID, "Slot index must be between 0 and 9")
        }
        val slot = storage.listSlots().firstOrNull { it.slotIndex == slotIndex }
        val cardId = slot?.cardId
            ?: return SystemResult.failure(ErrorCode.SLOT_INVALID, "Slot $slotIndex has no assigned card")
        return activateVirtualCard(cardId)
    }

    override suspend fun startPeerShareBroadcast(cardId: String): SystemResult<NfcCard> {
        val card = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        val caps = hardware.capabilities.value
        if (!caps.supportsHceIsoDep) {
            _emulationState.value = EmulationState.HCE_UNAVAILABLE
            return SystemResult.failure(ErrorCode.HCE_UNSUPPORTED, "Device does not support Android HCE")
        }

        val peerCard = card.copy(
            virtualProfile = VirtualCardProfile(
                mode = VirtualCardMode.PEER_TRANSFER,
                aids = listOf(PeerTransferProtocol.AID_HEX),
                emulateType4Ndef = false,
            ),
        )
        loadEngineFor(peerCard, persistSelection = false)
        diagnostics.log(
            DiagnosticSeverity.INFO,
            "Emulation",
            "Started Peer-Transfer broadcast for '${card.name}'",
            mapOf("cardId" to card.id),
        )
        return SystemResult.success(peerCard)
    }

    override suspend fun clearApduLogs(cardId: String?): SystemResult<Unit> {
        storage.clearApduLogs(cardId)
        return SystemResult.success(Unit)
    }

    internal fun onCardUpdatedInVault(updated: NfcCard) {
        if (_activeCard.value?.id == updated.id &&
            EmulationAssessor.assess(updated, hardware.capabilities.value).canActivateHce
        ) {
            loadEngineFor(updated, persistSelection = false)
        }
    }

    internal fun recordApduExchange(entry: ApduLogEntry) {
        val persisted = storage.appendApduLog(entry)
        _liveApduStream.tryEmit(persisted)
        if (_emulationState.value == EmulationState.ACTIVE_READY ||
            _emulationState.value == EmulationState.DEACTIVATED
        ) {
            _emulationState.value = EmulationState.ENGAGED_WITH_READER
        }
    }

    internal fun onDeactivated(@Suppress("UNUSED_PARAMETER") reason: Int) {
        if (_activeCard.value != null) {
            _emulationState.value = EmulationState.ACTIVE_READY
        } else {
            _emulationState.value = EmulationState.INACTIVE
        }
    }

    private fun loadEngineFor(card: NfcCard, persistSelection: Boolean) {
        val engine = VirtualCardEngine(card) { newRawNdefBytes, newRecords ->
            scope.launch {
                handleRemoteNdefUpdate(card.id, newRawNdefBytes, newRecords)
            }
        }
        activeEngineRef.set(engine)
        _activeCard.value = card
        _emulationState.value = EmulationState.ACTIVE_READY
        if (persistSelection) {
            storage.setActiveEmulationCardId(card.id)
        }
        val aids = (card.virtualProfile?.aids.orEmpty() +
            if (card.ndefRecords.isNotEmpty()) listOf(AidRegistry.AID_NDEF_TYPE4) else emptyList())
            .distinct()
        if (aids.isNotEmpty()) {
            hceRegistrationManager.registerDynamicAids(aids)
        }
        activityBridge.setHcePreferred(true)
    }

    private fun handleRemoteNdefUpdate(
        cardId: String,
        newRawBytes: ByteArray,
        newRecords: List<NdefRecordModel>,
    ) {
        val latest = storage.getCard(cardId) ?: return
        val updated = latest.copy(
            ndefRecords = newRecords,
            rawNdefHex = HexCodec.encode(newRawBytes),
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        val saved = storage.upsertCard(updated, revisionReason = "remote_hce_ndef_write")
        if (_activeCard.value?.id == saved.id) {
            loadEngineFor(saved, persistSelection = false)
        }
    }
}
