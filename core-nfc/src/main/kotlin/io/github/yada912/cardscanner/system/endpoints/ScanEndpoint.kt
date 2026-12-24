package io.github.yada912.cardscanner.system.endpoints

import io.github.yada912.cardscanner.model.ApduExchange
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.ScanEvent
import io.github.yada912.cardscanner.model.ScanHistoryEntry
import io.github.yada912.cardscanner.model.ScanSessionConfig
import io.github.yada912.cardscanner.model.ScanSessionState
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.validation.CardSignatureMatch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Controls NFC card/device reading sessions, raw interactive transceive sessions,
 * and scan history observation.
 */
interface ScanEndpoint {
    val sessionState: StateFlow<ScanSessionState>
    val events: SharedFlow<ScanEvent>
    val lastScannedCard: StateFlow<NfcCard?>
    val lastSignatureMatches: StateFlow<List<CardSignatureMatch>>

    /** Arms NFC Reader Mode to read any tapped physical tag or HCE device. */
    suspend fun startScan(config: ScanSessionConfig = ScanSessionConfig()): SystemResult<Unit>

    /** Stops scanning and restores idle HCE preferred-service routing if active. */
    suspend fun stopScan(): SystemResult<Unit>

    /** Arms Reader Mode to hold the next tapped tag open for interactive raw APDU / frame transceive. */
    suspend fun openRawTagSession(timeoutMs: Int = 5000): SystemResult<Unit>

    /** Sends a hex command to the currently held raw tag session. */
    suspend fun transceiveRaw(
        technology: NfcTechnology,
        commandHex: String,
    ): SystemResult<ApduExchange>

    /** Closes any open raw tag session and releases reader mode. */
    suspend fun closeRawTagSession(): SystemResult<Unit>

    /** Observes recent scan attempts persisted in the SQLite vault. */
    fun observeScanHistory(limit: Int = 50): Flow<List<ScanHistoryEntry>>

    /** Clears recorded scan history entries. */
    suspend fun clearScanHistory(): SystemResult<Unit>

    /** Saves the most recent raw scan as a separate Vault card (e.g. cloned fob sharing a UID). */
    suspend fun saveLastScanAsSeparateCopy(customName: String): SystemResult<NfcCard>
}
