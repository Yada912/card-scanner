package io.github.yada912.cardscanner.systemui

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.yada912.cardscanner.CardScannerApplication
import io.github.yada912.cardscanner.MainActivity

/**
 * Android Quick Settings Tile for instant access to E-Money balance check
 * or active HCE status without hunting for the launcher icon.
 */
class YanNfcQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val activeCard = runCatching {
            (application as? CardScannerApplication)?.system?.emulation?.activeCard?.value
        }.getOrNull()

        if (activeCard != null) {
            tile.state = Tile.STATE_ACTIVE
            tile.label = "HCE: ${activeCard.name.take(16)}"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = "Tap to manage"
            }
        } else {
            tile.state = Tile.STATE_INACTIVE
            tile.label = "Check E-Money"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = "YanNFC Multi Tool"
            }
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_TAB, "emoney")
            putExtra(MainActivity.EXTRA_AUTO_ACTION, "start_emoney")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                101,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
