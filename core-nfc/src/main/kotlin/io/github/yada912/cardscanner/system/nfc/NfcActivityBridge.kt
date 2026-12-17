package io.github.yada912.cardscanner.system.nfc

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.cardemulation.CardEmulation
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import io.github.yada912.cardscanner.model.NfcAdapterState
import io.github.yada912.cardscanner.system.hce.CardScannerHceService
import java.lang.ref.WeakReference

/**
 * Coordinates foreground Android Activity lifecycle with NFC Reader Mode,
 * HCE preferred-service routing, and NFC adapter state broadcasts.
 *
 * UI/Activity layers simply call [onActivityResumed], [onActivityPaused], and [onNewIntent]
 * (or attach [lifecycleObserver]) without dealing with NfcAdapter flags directly.
 */
class NfcActivityBridge(
    private val context: Context,
    private val hardwareInspector: NfcHardwareInspector,
    private val onTagDiscovered: (Tag) -> Unit,
    private val onAdapterStateChanged: (NfcAdapterState) -> Unit,
) {
    enum class ActiveMode {
        IDLE_HCE_PREFERRED,
        READER_SCAN,
        READER_WRITE,
        READER_RAW,
    }

    private var activityRef: WeakReference<Activity>? = null
    private var currentMode: ActiveMode = ActiveMode.IDLE_HCE_PREFERRED
    private var presenceDelayMs: Int = 350
    private var muteSound: Boolean = false
    private var hcePreferredEnabled: Boolean = false
    private var receiverRegistered: Boolean = false

    private val adapterStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == NfcAdapter.ACTION_ADAPTER_STATE_CHANGED) {
                val state = intent.getIntExtra(NfcAdapter.EXTRA_ADAPTER_STATE, NfcAdapter.STATE_OFF)
                onAdapterStateChanged(NfcHardwareInspector.mapAdapterState(state))
            }
        }
    }

    private val readerCallback = NfcAdapter.ReaderCallback { tag ->
        if (tag != null) onTagDiscovered(tag)
    }

    fun attach(activity: Activity): DefaultLifecycleObserver = object : DefaultLifecycleObserver {
        override fun onResume(owner: LifecycleOwner) = onActivityResumed(activity)
        override fun onPause(owner: LifecycleOwner) = onActivityPaused(activity)
    }

    fun onActivityResumed(activity: Activity) {
        activityRef = WeakReference(activity)
        registerAdapterReceiver()
        reapplyModeOn(activity)
    }

    fun onActivityPaused(activity: Activity) {
        disableReaderMode(activity)
        unsetPreferredService(activity)
        unregisterAdapterReceiver()
        if (activityRef?.get() === activity) {
            activityRef = null
        }
    }

    fun onNewIntent(intent: Intent?) {
        val tag = AndroidCompat.extractTag(intent)
        if (tag != null) {
            onTagDiscovered(tag)
        }
    }

    fun hasAttachedActivity(): Boolean = activityRef?.get() != null

    fun setHcePreferred(enabled: Boolean) {
        hcePreferredEnabled = enabled
        activityRef?.get()?.let { reapplyModeOn(it) }
    }

    fun setMode(mode: ActiveMode, presenceCheckDelayMs: Int = 350, muteReaderSound: Boolean = false) {
        currentMode = mode
        presenceDelayMs = presenceCheckDelayMs
        muteSound = muteReaderSound
        activityRef?.get()?.let { reapplyModeOn(it) }
    }

    private fun reapplyModeOn(activity: Activity) {
        val adapter = hardwareInspector.getNfcAdapter() ?: return
        if (!adapter.isEnabled) return

        when (currentMode) {
            ActiveMode.IDLE_HCE_PREFERRED -> {
                disableReaderMode(activity)
                if (hcePreferredEnabled) {
                    runCatching {
                        val ce = CardEmulation.getInstance(adapter)
                        ce.setPreferredService(activity, ComponentName(context, CardScannerHceService::class.java))
                    }
                } else {
                    unsetPreferredService(activity)
                }
            }
            ActiveMode.READER_SCAN, ActiveMode.READER_WRITE, ActiveMode.READER_RAW -> {
                unsetPreferredService(activity)
                var flags = NfcAdapter.FLAG_READER_NFC_A or
                    NfcAdapter.FLAG_READER_NFC_B or
                    NfcAdapter.FLAG_READER_NFC_F or
                    NfcAdapter.FLAG_READER_NFC_V or
                    NfcAdapter.FLAG_READER_NFC_BARCODE
                if (muteSound) {
                    flags = flags or NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS
                }
                val extras = Bundle().apply {
                    putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, presenceDelayMs)
                }
                runCatching {
                    adapter.enableReaderMode(activity, readerCallback, flags, extras)
                }
            }
        }
    }

    private fun disableReaderMode(activity: Activity) {
        val adapter = hardwareInspector.getNfcAdapter() ?: return
        runCatching { adapter.disableReaderMode(activity) }
    }

    private fun unsetPreferredService(activity: Activity) {
        val adapter = hardwareInspector.getNfcAdapter() ?: return
        runCatching { CardEmulation.getInstance(adapter).unsetPreferredService(activity) }
    }

    private fun registerAdapterReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED)
        ContextCompat.registerReceiver(context, adapterStateReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true
    }

    private fun unregisterAdapterReceiver() {
        if (!receiverRegistered) return
        runCatching { context.unregisterReceiver(adapterStateReceiver) }
        receiverRegistered = false
    }
}
