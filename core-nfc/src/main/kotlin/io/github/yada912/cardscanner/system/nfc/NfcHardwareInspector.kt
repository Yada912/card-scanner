package io.github.yada912.cardscanner.system.nfc

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.nfc.NfcManager
import android.nfc.cardemulation.CardEmulation
import android.os.Build
import io.github.yada912.cardscanner.model.AppReleaseInfo
import io.github.yada912.cardscanner.model.HardwareCapabilities
import io.github.yada912.cardscanner.model.NfcAdapterState
import io.github.yada912.cardscanner.model.OemGuidance
import io.github.yada912.cardscanner.system.hce.CardScannerHceService

class NfcHardwareInspector(private val context: Context) {

    fun getNfcAdapter(): NfcAdapter? {
        val mgr = context.getSystemService(Context.NFC_SERVICE) as? NfcManager
        return mgr?.defaultAdapter ?: NfcAdapter.getDefaultAdapter(context)
    }

    fun inspect(): HardwareCapabilities {
        val pm = context.packageManager
        val adapter = getNfcAdapter()

        val hasNfcFeature = pm.hasSystemFeature(PackageManager.FEATURE_NFC) || adapter != null
        val isEnabled = adapter?.isEnabled == true
        val adapterState = when {
            adapter == null -> NfcAdapterState.UNSUPPORTED
            isEnabled -> NfcAdapterState.ENABLED
            else -> NfcAdapterState.DISABLED
        }

        val supportsHce = pm.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)
        val supportsHceF = pm.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION_NFCF)
        val supportsUicc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            pm.hasSystemFeature(PackageManager.FEATURE_NFC_OFF_HOST_CARD_EMULATION_UICC)
        } else {
            pm.hasSystemFeature("android.hardware.nfc.uicc")
        }
        val supportsEse = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            pm.hasSystemFeature(PackageManager.FEATURE_NFC_OFF_HOST_CARD_EMULATION_ESE)
        } else {
            pm.hasSystemFeature("android.hardware.nfc.ese")
        }
        val supportsMifareFeature = pm.hasSystemFeature("com.nxp.mifare")

        val hceSelectionMode = if (adapter != null && supportsHce) {
            runCatching {
                val ce = CardEmulation.getInstance(adapter)
                when (ce.getSelectionModeForCategory(CardEmulation.CATEGORY_OTHER)) {
                    CardEmulation.SELECTION_MODE_PREFER_DEFAULT -> "PREFER_DEFAULT"
                    CardEmulation.SELECTION_MODE_ALWAYS_ASK -> "ALWAYS_ASK"
                    CardEmulation.SELECTION_MODE_ASK_IF_CONFLICT -> "ASK_IF_CONFLICT"
                    else -> "UNKNOWN"
                }
            }.getOrDefault("UNAVAILABLE")
        } else {
            "UNSUPPORTED"
        }

        val manufacturer = Build.MANUFACTURER.orEmpty()
        val model = Build.MODEL.orEmpty()
        val product = Build.PRODUCT.orEmpty()

        val oemGuidance = buildOemGuidance(manufacturer, model, supportsMifareFeature)
        val mifareNote = if (supportsMifareFeature) {
            "Device advertises NXP MIFARE Classic hardware support (com.nxp.mifare)."
        } else {
            "com.nxp.mifare feature not advertised; MIFARE Classic read/write may only work on NXP/compatible controllers and falls back cleanly if unsupported."
        }

        return HardwareCapabilities(
            deviceManufacturer = manufacturer,
            deviceModel = model,
            deviceProduct = product,
            androidVersionRelease = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            hasNfcHardware = hasNfcFeature,
            isNfcEnabled = isEnabled,
            adapterState = adapterState,
            supportsHceIsoDep = supportsHce && adapter != null,
            supportsHceF = supportsHceF,
            supportsOffHostUicc = supportsUicc,
            supportsOffHostEse = supportsEse,
            supportsMifareClassicFeature = supportsMifareFeature,
            mifareClassicNote = mifareNote,
            hceSelectionModeOther = hceSelectionMode,
            supportsReaderMode = adapter != null,
            oemGuidance = oemGuidance,
        )
    }

    fun isDefaultServiceForCategoryOther(): Boolean {
        val adapter = getNfcAdapter() ?: return false
        return runCatching {
            val ce = CardEmulation.getInstance(adapter)
            ce.isDefaultServiceForCategory(
                ComponentName(context, CardScannerHceService::class.java),
                CardEmulation.CATEGORY_OTHER,
            )
        }.getOrDefault(false)
    }

    fun inspectAppReleaseInfo(): AppReleaseInfo {
        val pkg = context.packageName
        val pm = context.packageManager
        val pkgInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    pkg,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
            }
        }.getOrNull()

        val appInfo = pkgInfo?.applicationInfo
        val versionCode = when {
            pkgInfo == null -> 1L
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> pkgInfo.longVersionCode
            else -> {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }
        }
        val isDebug = ((appInfo?.flags ?: 0) and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val hasInternet = pkgInfo?.requestedPermissions?.any {
            it == Manifest.permission.INTERNET
        } == true

        return AppReleaseInfo(
            packageName = pkg,
            versionName = pkgInfo?.versionName ?: "0.1.0",
            versionCode = versionCode,
            isDebugBuild = isDebug,
            minSdk = appInfo?.minSdkVersion ?: 26,
            targetSdk = appInfo?.targetSdkVersion ?: 35,
            hasInternetPermission = hasInternet,
        )
    }

    private fun buildOemGuidance(
        manufacturer: String,
        model: String,
        supportsMifareFeature: Boolean,
    ): OemGuidance {
        val mLower = manufacturer.lowercase()
        val modelLower = model.lowercase()
        val isTranssion = mLower.contains("infinix") ||
            mLower.contains("tecno") ||
            mLower.contains("itel") ||
            modelLower.contains("x6812") // Infinix Hot 11S NFC (X6812B)

        val tips = mutableListOf<String>()
        if (isTranssion) {
            tips += "Infinix/Transsion XOS detected: disable Battery Saver / Phone Master background restrictions for reliable HCE card emulation."
            tips += "Using 350 ms ReaderMode presence-check delay for MediaTek NFC controller stability."
            tips += "Ensure NFC & 'Default payment / Tap & pay' routing are enabled in System Settings."
        }
        if (!supportsMifareFeature) {
            tips += "If MIFARE Classic sectors report HARDWARE_UNSUPPORTED, use NDEF, ISO-DEP, or NTAG/Ultralight tags."
        }
        tips += "Stock Android HCE emulates ISO-DEP (ISO 14443-4) APDUs by AID with a system-assigned random UID; static hardware UID spoofing requires dedicated hardware."

        return OemGuidance(
            isInfinixOrTranssion = isTranssion,
            suggestedReaderPresenceCheckDelayMs = if (isTranssion) 350 else 250,
            tips = tips,
        )
    }

    companion object {
        fun mapAdapterState(androidState: Int): NfcAdapterState = when (androidState) {
            NfcAdapter.STATE_OFF -> NfcAdapterState.DISABLED
            NfcAdapter.STATE_TURNING_ON -> NfcAdapterState.TURNING_ON
            NfcAdapter.STATE_ON -> NfcAdapterState.ENABLED
            NfcAdapter.STATE_TURNING_OFF -> NfcAdapterState.TURNING_OFF
            else -> NfcAdapterState.DISABLED
        }
    }
}
