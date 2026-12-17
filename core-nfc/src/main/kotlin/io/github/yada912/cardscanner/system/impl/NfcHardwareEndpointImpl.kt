package io.github.yada912.cardscanner.system.impl

import android.content.Context
import android.content.Intent
import android.provider.Settings
import io.github.yada912.cardscanner.model.AppReleaseInfo
import io.github.yada912.cardscanner.model.HardwareCapabilities
import io.github.yada912.cardscanner.model.NfcAdapterState
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.system.endpoints.NfcHardwareEndpoint
import io.github.yada912.cardscanner.system.nfc.NfcHardwareInspector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class NfcHardwareEndpointImpl(
    @Suppress("UNUSED_PARAMETER") context: Context,
    private val inspector: NfcHardwareInspector,
    private val overrideCapabilities: HardwareCapabilities? = null,
) : NfcHardwareEndpoint {

    private val _capabilities = MutableStateFlow(overrideCapabilities ?: inspector.inspect())
    override val capabilities: StateFlow<HardwareCapabilities> = _capabilities.asStateFlow()

    private val _adapterState = MutableStateFlow(_capabilities.value.adapterState)
    override val adapterState: StateFlow<NfcAdapterState> = _adapterState.asStateFlow()

    override suspend fun refreshCapabilities(): SystemResult<HardwareCapabilities> {
        val updated = overrideCapabilities ?: inspector.inspect()
        _capabilities.value = updated
        _adapterState.value = updated.adapterState
        return SystemResult.success(updated)
    }

    override fun getAppReleaseInfo(): AppReleaseInfo = inspector.inspectAppReleaseInfo()

    internal fun onAdapterStateBroadcast(newState: NfcAdapterState) {
        _adapterState.value = newState
        val current = _capabilities.value
        _capabilities.value = current.copy(
            adapterState = newState,
            isNfcEnabled = newState == NfcAdapterState.ENABLED,
        )
    }

    override fun buildOpenNfcSettingsIntent(): Intent =
        Intent(Settings.ACTION_NFC_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    override fun buildOpenHcePaymentSettingsIntent(): Intent =
        Intent("android.settings.NFC_PAYMENT_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    override fun buildOpenBatteryOptimizationSettingsIntent(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
