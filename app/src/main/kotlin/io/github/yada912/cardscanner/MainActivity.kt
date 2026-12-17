package io.github.yada912.cardscanner

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import io.github.yada912.cardscanner.model.DiagnosticSeverity
import io.github.yada912.cardscanner.system.CardScannerSystem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Barebones headless host Activity wiring NFC lifecycle events and incoming deep-link /
 * NFC intents directly to [CardScannerSystem].
 *
 * TODO(ui): Attach UI/UX screens (Jetpack Compose, Fragments, or Views) here and bind
 * them to the 7 endpoints on [system]: hardware, scan, write, emulation, vault,
 * transfer, and diagnostics. See docs/SYSTEM_ENDPOINTS.md for full API contracts.
 */
class MainActivity : Activity() {

    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val system: CardScannerSystem
        get() = (application as CardScannerApplication).system

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Intentionally headless (no UI/UX setContentView) per project phase scope.
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        system.activityBridge.onActivityResumed(this)
    }

    override fun onPause() {
        system.activityBridge.onActivityPaused(this)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onDestroy() {
        activityScope.cancel()
        super.onDestroy()
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        system.activityBridge.onNewIntent(intent)

        val dataUri = intent.data
        if (intent.action == Intent.ACTION_VIEW && dataUri != null) {
            val rawUri = dataUri.toString()
            activityScope.launch {
                val res = if (rawUri.startsWith("cardscanner://")) {
                    system.transfer.importFromCompactUri(rawUri)
                } else {
                    system.transfer.importFromUri(dataUri)
                }
                res.onFailure { err ->
                    system.diagnostics.log(
                        DiagnosticSeverity.WARN,
                        "MainActivity",
                        "Failed importing incoming URI: ${err.message}",
                    )
                }
            }
        }
    }
}
