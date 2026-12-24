package io.github.yada912.cardscanner.system.endpoints

import io.github.yada912.cardscanner.model.DiagnosticEvent
import io.github.yada912.cardscanner.model.DiagnosticSeverity
import io.github.yada912.cardscanner.model.SystemResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow

/**
 * Exposes structured system diagnostic events and generates JSON diagnostic
 * reports covering device capabilities, recent NFC sessions, and vault statistics.
 */
interface DiagnosticsEndpoint {
    val events: Flow<List<DiagnosticEvent>>
    val liveEvents: SharedFlow<DiagnosticEvent>

    fun log(
        severity: DiagnosticSeverity,
        component: String,
        message: String,
        details: Map<String, String> = emptyMap(),
    )

    suspend fun exportDiagnosticReport(
        includeVaultSummary: Boolean = true,
        redactSensitiveIds: Boolean = false,
    ): SystemResult<String>
    suspend fun clearDiagnostics(): SystemResult<Unit>
}
