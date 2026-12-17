package io.github.yada912.cardscanner.system

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import io.github.yada912.cardscanner.model.DiagnosticSeverity
import io.github.yada912.cardscanner.model.ErrorCode
import io.github.yada912.cardscanner.model.HardwareCapabilities
import io.github.yada912.cardscanner.model.NfcAdapterState
import io.github.yada912.cardscanner.model.codec.NdefPayloadBuilder
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class HardwareWriteDiagnosticsTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ShadowBuild.setManufacturer("Infinix")
        ShadowBuild.setModel("Infinix X6812B")
    }

    @Test
    fun hardwareInspectorDetectsInfinixHot11sGuidanceAndSettingsIntents() = runTest {
        val system = CardScannerSystem.createForTesting(context)
        val caps = system.hardware.refreshCapabilities().getOrNull()!!
        assertEquals("Infinix", caps.deviceManufacturer)
        assertTrue(caps.oemGuidance.isInfinixOrTranssion)
        assertEquals(350, caps.oemGuidance.suggestedReaderPresenceCheckDelayMs)
        assertTrue(caps.oemGuidance.tips.any { it.contains("Infinix") })

        assertEquals(Settings.ACTION_NFC_SETTINGS, system.hardware.buildOpenNfcSettingsIntent().action)
        assertEquals("android.settings.NFC_PAYMENT_SETTINGS", system.hardware.buildOpenHcePaymentSettingsIntent().action)
    }

    @Test
    fun writeSafetyBlocksUnconfirmedReadOnlyAndDisabledAdapter() = runTest {
        val nfcOffCaps = HardwareCapabilities(
            deviceManufacturer = "Infinix",
            deviceModel = "Infinix X6812B",
            deviceProduct = "X6812B",
            androidVersionRelease = "11",
            sdkInt = 30,
            hasNfcHardware = true,
            isNfcEnabled = false,
            adapterState = NfcAdapterState.DISABLED,
            supportsHceIsoDep = true,
            supportsHceF = false,
            supportsOffHostUicc = false,
            supportsOffHostEse = false,
            supportsMifareClassicFeature = true,
            mifareClassicNote = "OK",
            hceSelectionModeOther = "PREFER_DEFAULT",
        )
        val system = CardScannerSystem.createForTesting(context, overrideCapabilities = nfcOffCaps)

        val lockRejected = system.write.armMakeReadOnly(confirmIrreversible = false)
        assertEquals(ErrorCode.UNSAFE_OPERATION_BLOCKED, lockRejected.errorOrNull()?.code)

        val disabledRejected = system.write.armWriteNdefRecords(listOf(NdefPayloadBuilder.text("Test")))
        assertEquals(ErrorCode.NFC_DISABLED, disabledRejected.errorOrNull()?.code)

        val scanDisabled = system.scan.startScan()
        assertEquals(ErrorCode.NFC_DISABLED, scanDisabled.errorOrNull()?.code)

        val appInfo = system.appInfo
        assertEquals(appInfo, system.hardware.getAppReleaseInfo())
        assertEquals("PolyForm-Noncommercial-1.0.0", appInfo.licenseSpdx)
        assertEquals(false, appInfo.hasInternetPermission)
        assertTrue(appInfo.privacyPolicyUrl.endsWith("PRIVACY_POLICY.md"))

        system.diagnostics.log(DiagnosticSeverity.INFO, "TestSuite", "Verified safety blocks")
        val report = system.diagnostics.exportDiagnosticReport().getOrNull()!!
        assertTrue(report.contains("Verified safety blocks"))
        assertTrue(report.contains("Infinix X6812B"))
        assertTrue(report.contains("PolyForm-Noncommercial-1.0.0"))
    }
}
