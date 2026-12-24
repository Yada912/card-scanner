package io.github.yada912.cardscanner.system.endpoints

import android.content.Intent
import io.github.yada912.cardscanner.model.EMoneyEvent
import io.github.yada912.cardscanner.model.EMoneyIssuer
import io.github.yada912.cardscanner.model.EMoneySessionState
import io.github.yada912.cardscanner.model.EMoneySnapshot
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.TopUpAppInfo
import io.github.yada912.cardscanner.model.validation.CardSignatureMatch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

data class ResolvedTopUpApp(
    val info: TopUpAppInfo,
    val isInstalled: Boolean,
    val launchIntent: Intent?,
    val playStoreIntent: Intent,
)

/**
 * Dedicated strictly READ-ONLY e-money balance checking pipeline:
 * - Reads supported regional e-money balances & public transaction logs
 * - Records local balance history snapshots with automatic deltas & expense tags
 * - Matches tapped cards against user-labeled Vault cards by signature
 * - Resolves installed official bank/transit/e-wallet refill apps
 */
interface EMoneyEndpoint {
    val sessionState: StateFlow<EMoneySessionState>
    val events: SharedFlow<EMoneyEvent>
    val lastCheckedCard: StateFlow<NfcCard?>
    val lastSignatureMatches: StateFlow<List<CardSignatureMatch>>

    fun observeEMoneyCards(): Flow<List<NfcCard>>
    fun observeBalanceHistory(signatureKey: String? = null, limit: Int = 50): Flow<List<EMoneySnapshot>>

    suspend fun startBalanceCheck(
        continuous: Boolean = true,
        autoSaveToVault: Boolean = true,
    ): SystemResult<Unit>

    suspend fun stopBalanceCheck(): SystemResult<Unit>

    suspend fun setLowBalanceThreshold(
        cardId: String,
        thresholdMinorUnits: Long?,
    ): SystemResult<NfcCard>

    suspend fun labelEMoneyCard(
        cardId: String,
        customName: String,
    ): SystemResult<NfcCard>

    fun resolveTopUpApps(
        issuer: EMoneyIssuer,
        preferredPackage: String? = null,
        customPackages: Map<String, String> = emptyMap(),
    ): List<ResolvedTopUpApp>

    suspend fun updateSnapshotMeta(
        snapshotId: Long,
        note: String?,
        category: String?,
    ): SystemResult<Unit>

    suspend fun exportExpensesCsv(signatureKey: String? = null): SystemResult<String>
    suspend fun exportExpensesMarkdown(signatureKey: String? = null): SystemResult<String>

    suspend fun exportBalanceReceiptText(
        cardId: String,
        includeFullCardNumber: Boolean = false,
    ): SystemResult<String>

    suspend fun clearBalanceHistory(signatureKey: String? = null): SystemResult<Unit>
}
