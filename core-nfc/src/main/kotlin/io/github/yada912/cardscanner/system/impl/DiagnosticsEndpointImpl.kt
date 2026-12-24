package io.github.yada912.cardscanner.system.impl

import io.github.yada912.cardscanner.model.AppReleaseInfo
import io.github.yada912.cardscanner.model.DiagnosticEvent
import io.github.yada912.cardscanner.model.DiagnosticSeverity
import io.github.yada912.cardscanner.model.HardwareCapabilities
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.system.endpoints.DiagnosticsEndpoint
import io.github.yada912.cardscanner.system.storage.CardStorage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class DiagnosticReportPayload(
    val generatedAtEpochMs: Long,
    val appInfo: AppReleaseInfo,
    val capabilities: HardwareCapabilities,
    val activeEmulationCardId: String?,
    val vaultStats: io.github.yada912.cardscanner.model.VaultStats?,
    val recentEvents: List<DiagnosticEvent>,
)

class DiagnosticsEndpointImpl(
    private val storage: CardStorage,
    private val capabilitiesProvider: () -> HardwareCapabilities,
    private val appInfoProvider: () -> AppReleaseInfo,
) : DiagnosticsEndpoint {

    private val json = Json {
        encodeDefaults = true
        prettyPrint = true
    }

    private val _liveEvents = MutableSharedFlow<DiagnosticEvent>(extraBufferCapacity = 64)
    override val liveEvents: SharedFlow<DiagnosticEvent> = _liveEvents.asSharedFlow()

    override val events: Flow<List<DiagnosticEvent>> = storage.observeDiagnosticEvents(200)

    override fun log(
        severity: DiagnosticSeverity,
        component: String,
        message: String,
        details: Map<String, String>,
    ) {
        val persisted = storage.appendDiagnosticEvent(
            DiagnosticEvent(
                timestampEpochMs = System.currentTimeMillis(),
                severity = severity,
                component = component,
                message = message,
                details = details,
            ),
        )
        _liveEvents.tryEmit(persisted)
    }

    private val sensitiveKeys = setOf("uid", "sigKey", "cardId", "cardNumber", "pan")
    private val hexOrDigitRunRegex = Regex("\\b[0-9A-Fa-f]{8,}\\b|\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b")

    private fun redactValue(raw: String): String =
        if (raw.length <= 4) "****" else "${raw.take(2)}****${raw.takeLast(2)}"

    override suspend fun exportDiagnosticReport(
        includeVaultSummary: Boolean,
        redactSensitiveIds: Boolean,
    ): SystemResult<String> {
        val rawRecent = storage.observeDiagnosticEvents(100).firstOrNull().orEmpty()
        val recent = if (!redactSensitiveIds) {
            rawRecent
        } else {
            rawRecent.map { ev ->
                val redactedDetails = ev.details.mapValues { (k, v) ->
                    if (k in sensitiveKeys) redactValue(v) else v.replace(hexOrDigitRunRegex) { redactValue(it.value) }
                }
                val redactedMsg = ev.message.replace(hexOrDigitRunRegex) { redactValue(it.value) }
                ev.copy(message = redactedMsg, details = redactedDetails)
            }
        }
        val activeId = storage.getActiveEmulationCardId()?.let {
            if (redactSensitiveIds) redactValue(it) else it
        }
        val report = DiagnosticReportPayload(
            generatedAtEpochMs = System.currentTimeMillis(),
            appInfo = appInfoProvider(),
            capabilities = capabilitiesProvider(),
            activeEmulationCardId = activeId,
            vaultStats = if (includeVaultSummary) storage.getVaultStats() else null,
            recentEvents = recent,
        )
        return SystemResult.success(json.encodeToString(report))
    }

    override suspend fun clearDiagnostics(): SystemResult<Unit> {
        storage.clearDiagnosticEvents()
        return SystemResult.success(Unit)
    }
}
