package io.github.yada912.cardscanner.system.hce

import android.nfc.cardemulation.HostApduService
import android.os.Bundle
import io.github.yada912.cardscanner.model.apdu.ApduResponse
import io.github.yada912.cardscanner.model.apdu.Iso7816Constants
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.system.CardScannerSystem

/**
 * Android Host Card Emulation (HCE) service handling ISO-DEP APDUs.
 *
 * Delegates synchronously to the in-memory [VirtualCardEngine] held by [CardScannerSystem]
 * with zero blocking I/O on the binder thread; logs and NDEF remote updates are persisted asynchronously.
 */
class CardScannerHceService : HostApduService() {

    override fun processCommandApdu(commandApdu: ByteArray?, extras: Bundle?): ByteArray {
        if (commandApdu == null || commandApdu.isEmpty()) {
            return ApduResponse.status(Iso7816Constants.SW_WRONG_LENGTH)
        }

        val system = CardScannerSystem.getInstance(applicationContext)
        val engine = system.activeVirtualEngineRef.get()
        if (engine == null) {
            val sw = ApduResponse.status(Iso7816Constants.SW_FILE_OR_APP_NOT_FOUND)
            system.recordApduExchangeAsync(
                cardId = null,
                cardName = null,
                commandHex = HexCodec.encode(commandApdu),
                responseHex = "",
                statusWord = "6A82",
                matchedRuleName = "no_active_virtual_card",
                durationMicros = 0L,
            )
            return sw
        }

        val t0 = System.nanoTime()
        val result = engine.processCommandApdu(commandApdu)
        val elapsedMicros = (System.nanoTime() - t0) / 1000L

        val respBodyHex = if (result.responseBytes.size >= 2) {
            HexCodec.encode(result.responseBytes.copyOfRange(0, result.responseBytes.size - 2))
        } else {
            HexCodec.encode(result.responseBytes)
        }

        system.recordApduExchangeAsync(
            cardId = engine.card.id,
            cardName = engine.card.name,
            commandHex = HexCodec.encode(commandApdu),
            responseHex = respBodyHex,
            statusWord = result.statusWordHex,
            matchedRuleName = result.matchedRuleName,
            durationMicros = elapsedMicros,
        )

        return result.responseBytes
    }

    override fun onDeactivated(reason: Int) {
        val system = CardScannerSystem.getInstance(applicationContext)
        system.activeVirtualEngineRef.get()?.onDeactivated(reason)
        system.notifyHceDeactivatedAsync(reason)
    }
}
