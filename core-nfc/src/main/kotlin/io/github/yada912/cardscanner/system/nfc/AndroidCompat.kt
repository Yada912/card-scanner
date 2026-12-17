package io.github.yada912.cardscanner.system.nfc

import android.app.PendingIntent
import android.content.Intent
import android.nfc.Tag
import android.os.Build

internal object AndroidCompat {

    fun extractTag(intent: Intent?): Tag? {
        if (intent == null) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(android.nfc.NfcAdapter.EXTRA_TAG, Tag::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(android.nfc.NfcAdapter.EXTRA_TAG)
        }
    }

    fun pendingIntentMutableFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
}
