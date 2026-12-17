package io.github.yada912.cardscanner.system.endpoints

import io.github.yada912.cardscanner.model.ApduLogEntry
import io.github.yada912.cardscanner.model.EmulationAssessment
import io.github.yada912.cardscanner.model.EmulationSlot
import io.github.yada912.cardscanner.model.EmulationState
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.VirtualCardProfile
import io.github.yada912.cardscanner.model.VirtualCardSpec
import io.github.yada912.cardscanner.model.VirtualCloneMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Manages virtual card generation, cloning physical cards into HCE virtual profiles,
 * activating/deactivating Host Card Emulation, quick-switch slots, Peer-Transfer
 * broadcasting, and live APDU exchange logging.
 */
interface EmulationEndpoint {
    val emulationState: StateFlow<EmulationState>
    val activeCard: StateFlow<NfcCard?>
    val apduLogs: Flow<List<ApduLogEntry>>
    val liveApduStream: SharedFlow<ApduLogEntry>
    val slots: Flow<List<EmulationSlot>>

    /** Evaluates whether [cardId] can be emulated via stock Android HCE and lists any hardware limits. */
    suspend fun assessEmulationSupport(cardId: String): SystemResult<EmulationAssessment>

    /** Generates a brand-new virtual card from [spec] and saves it to the vault. */
    suspend fun createVirtualCard(spec: VirtualCardSpec): SystemResult<NfcCard>

    /** Clones an existing stored card into a virtual HCE-ready card entry. */
    suspend fun cloneCardAsVirtual(
        sourceCardId: String,
        name: String? = null,
        cloneMode: VirtualCloneMode = VirtualCloneMode.AUTO,
    ): SystemResult<NfcCard>

    /** Updates the virtual HCE profile (AIDs, APDU rules, remote write permission, etc.) of [cardId]. */
    suspend fun updateVirtualProfile(
        cardId: String,
        profile: VirtualCardProfile,
    ): SystemResult<NfcCard>

    /** Loads [cardId] into the live HCE engine and registers its dynamic AIDs with Android. */
    suspend fun activateVirtualCard(cardId: String): SystemResult<NfcCard>

    /** Deactivates HCE emulation (any unselected AID returns 6A82 / file not found). */
    suspend fun deactivateEmulation(): SystemResult<Unit>

    /** Assigns a card to a persistent quick-switch slot index (0..9). */
    suspend fun assignSlot(slotIndex: Int, cardId: String?, label: String? = null): SystemResult<EmulationSlot>

    /** Activates whichever card is assigned to [slotIndex]. */
    suspend fun activateSlot(slotIndex: Int): SystemResult<NfcCard>

    /** Temporarily configures HCE to stream [cardId] over CardScanner Peer-Transfer (AID F04341524453434E). */
    suspend fun startPeerShareBroadcast(cardId: String): SystemResult<NfcCard>

    /** Clears stored APDU logs (all logs if [cardId] is null, or for a single card). */
    suspend fun clearApduLogs(cardId: String? = null): SystemResult<Unit>
}
