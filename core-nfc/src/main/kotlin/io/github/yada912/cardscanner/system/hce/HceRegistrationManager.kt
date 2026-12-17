package io.github.yada912.cardscanner.system.hce

import android.content.ComponentName
import android.content.Context
import android.nfc.cardemulation.CardEmulation
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.system.nfc.NfcHardwareInspector

class HceRegistrationManager(
    private val context: Context,
    private val hardwareInspector: NfcHardwareInspector,
) {
    private val serviceComponent: ComponentName by lazy {
        ComponentName(context, CardScannerHceService::class.java)
    }

    fun registerDynamicAids(aidsHex: List<String>): Boolean {
        val adapter = hardwareInspector.getNfcAdapter() ?: return false
        val validAids = aidsHex
            .map { HexCodec.normalize(it) }
            .filter { HexCodec.isValidHex(it) && it.length in 10..32 }
            .distinct()
        if (validAids.isEmpty()) return false

        return runCatching {
            val ce = CardEmulation.getInstance(adapter)
            ce.registerAidsForService(serviceComponent, CardEmulation.CATEGORY_OTHER, validAids)
        }.getOrDefault(false)
    }

    fun removeDynamicAids(): Boolean {
        val adapter = hardwareInspector.getNfcAdapter() ?: return false
        return runCatching {
            val ce = CardEmulation.getInstance(adapter)
            ce.removeAidsForService(serviceComponent, CardEmulation.CATEGORY_OTHER)
        }.getOrDefault(false)
    }

    fun getRegisteredAids(): List<String> {
        val adapter = hardwareInspector.getNfcAdapter() ?: return emptyList()
        return runCatching {
            val ce = CardEmulation.getInstance(adapter)
            ce.getAidsForService(serviceComponent, CardEmulation.CATEGORY_OTHER).orEmpty()
        }.getOrDefault(emptyList())
    }
}
