package io.github.yada912.cardscanner.system.endpoints

import android.content.Intent
import io.github.yada912.cardscanner.model.AppReleaseInfo
import io.github.yada912.cardscanner.model.HardwareCapabilities
import io.github.yada912.cardscanner.model.NfcAdapterState
import io.github.yada912.cardscanner.model.SystemResult
import kotlinx.coroutines.flow.StateFlow

/**
 * Probes device NFC hardware, adapter status, HCE support, and OEM-specific
 * compatibility tips (including Infinix / XOS / MediaTek devices).
 */
interface NfcHardwareEndpoint {
    /** Latest inspected hardware capability snapshot. */
    val capabilities: StateFlow<HardwareCapabilities>

    /** Live NFC adapter power state updated via system broadcasts. */
    val adapterState: StateFlow<NfcAdapterState>

    /** Re-queries Android PackageManager, NfcAdapter, and CardEmulation state. */
    suspend fun refreshCapabilities(): SystemResult<HardwareCapabilities>

    /** Returns package version, SDK targets, privacy policy, and noncommercial license info. */
    fun getAppReleaseInfo(): AppReleaseInfo

    /** Returns an Intent that opens Android's NFC settings screen. */
    fun buildOpenNfcSettingsIntent(): Intent

    /** Returns an Intent that opens Android's Tap & Pay / Default Payment & HCE settings. */
    fun buildOpenHcePaymentSettingsIntent(): Intent

    /** Returns an Intent that opens battery optimization settings (useful for XOS/Infinix background HCE). */
    fun buildOpenBatteryOptimizationSettingsIntent(): Intent
}
