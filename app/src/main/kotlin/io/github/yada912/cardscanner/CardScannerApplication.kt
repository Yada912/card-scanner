package io.github.yada912.cardscanner

import android.app.Application
import io.github.yada912.cardscanner.system.CardScannerSystem

/**
 * Headless Application shell exposing [CardScannerSystem].
 */
class CardScannerApplication : Application() {
    val system: CardScannerSystem by lazy {
        CardScannerSystem.getInstance(this)
    }
}
