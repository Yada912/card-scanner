package io.github.yada912.cardscanner.system

import android.content.Context
import android.content.pm.PackageManager
import android.nfc.cardemulation.HostApduService
import androidx.test.core.app.ApplicationProvider
import io.github.yada912.cardscanner.model.ApduMatchMode
import io.github.yada912.cardscanner.model.ApduRule
import io.github.yada912.cardscanner.model.CardCategory
import io.github.yada912.cardscanner.model.EmulationState
import io.github.yada912.cardscanner.model.HardwareCapabilities
import io.github.yada912.cardscanner.model.NfcAdapterState
import io.github.yada912.cardscanner.model.ParsedNdefPayload
import io.github.yada912.cardscanner.model.VirtualCardMode
import io.github.yada912.cardscanner.model.VirtualCardSpec
import io.github.yada912.cardscanner.model.VirtualCloneMode
import io.github.yada912.cardscanner.model.apdu.ApduCommand
import io.github.yada912.cardscanner.model.apdu.ApduResponse
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.codec.NdefCodec
import io.github.yada912.cardscanner.model.codec.NdefPayloadBuilder
import io.github.yada912.cardscanner.model.export.CardExportCodec
import io.github.yada912.cardscanner.model.hce.PeerTransferProtocol
import io.github.yada912.cardscanner.model.registry.AidRegistry
import io.github.yada912.cardscanner.system.hce.CardScannerHceService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmulationAndHceServiceTest {

    private lateinit var context: Context
    private lateinit var system: CardScannerSystem
    private lateinit var hceService: CardScannerHceService

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        Shadows.shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_NFC, true)
        Shadows.shadowOf(context.packageManager)
            .setSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION, true)

        val caps = HardwareCapabilities(
            deviceManufacturer = "Infinix",
            deviceModel = "Infinix X6812B",
            deviceProduct = "X6812B",
            androidVersionRelease = "11",
            sdkInt = 30,
            hasNfcHardware = true,
            isNfcEnabled = true,
            adapterState = NfcAdapterState.ENABLED,
            supportsHceIsoDep = true,
            supportsHceF = false,
            supportsOffHostUicc = false,
            supportsOffHostEse = false,
            supportsMifareClassicFeature = true,
            mifareClassicNote = "Supported",
            hceSelectionModeOther = "PREFER_DEFAULT",
        )
        system = CardScannerSystem.createForTesting(
            context = context,
            overrideCapabilities = caps,
            installAsSingletonForHceService = true,
        )
        hceService = Robolectric.setupService(CardScannerHceService::class.java)
    }

    @Test
    fun createActivateAndDriveRealHceServiceWithType4NdefAndCustomRules() = runTest {
        val virtual = system.emulation.createVirtualCard(
            VirtualCardSpec(
                name = "Hybrid Access + NDEF",
                category = CardCategory.ACCESS_BADGE,
                mode = VirtualCardMode.HYBRID_NDEF_AND_APDU,
                aids = listOf(AidRegistry.AID_NDEF_TYPE4, "F01234567890"),
                ndefRecords = listOf(NdefPayloadBuilder.text("Door Pass #7")),
                apduRules = listOf(
                    ApduRule("auth", "Gate Auth", ApduMatchMode.EXACT, "8050000000", "AABBCCDD", "9000"),
                ),
            ),
        ).getOrNull()!!

        system.emulation.assignSlot(1, virtual.id, "Front Gate")
        val activated = system.emulation.activateSlot(1)
        assertTrue(activated.isSuccess)
        assertEquals(EmulationState.ACTIVE_READY, system.emulation.emulationState.value)

        // Drive real HostApduService.processCommandApdu for Type 4 NDEF
        val selNdef = hceService.processCommandApdu(
            ApduCommand.selectAid(HexCodec.decode(AidRegistry.AID_NDEF_TYPE4)).toBytes(),
            null,
        )
        assertEquals("9000", ApduResponse.parse(selNdef)!!.statusWordHex)

        hceService.processCommandApdu(ApduCommand.selectFile(HexCodec.decode("E104")).toBytes(), null)
        val nlenResp = ApduResponse.parse(
            hceService.processCommandApdu(ApduCommand.readBinary(0, 2).toBytes(), null),
        )!!
        val nlen = HexCodec.bigEndianBytesToInt(nlenResp.data)
        val ndefBody = ApduResponse.parse(
            hceService.processCommandApdu(ApduCommand.readBinary(2, nlen).toBytes(), null),
        )!!
        val decoded = NdefCodec.decode(ndefBody.data)
        assertEquals("Door Pass #7", (decoded[0].parsed as ParsedNdefPayload.Text).text)

        // Drive custom APDU rule through HCE service
        val customResp = hceService.processCommandApdu(HexCodec.decode("8050000000"), null)
        assertEquals("AABBCCDD9000", HexCodec.encode(customResp))

        hceService.onDeactivated(HostApduService.DEACTIVATION_LINK_LOSS)
        delay(100)
        val logs = system.emulation.apduLogs.first()
        assertTrue(logs.size >= 4)

        // Deactivating returns 6A82
        system.emulation.deactivateEmulation()
        assertEquals(EmulationState.INACTIVE, system.emulation.emulationState.value)
        val afterDeactivate = hceService.processCommandApdu(
            ApduCommand.selectAid(HexCodec.decode(AidRegistry.AID_NDEF_TYPE4)).toBytes(),
            null,
        )
        assertEquals("6A82", ApduResponse.parse(afterDeactivate)!!.statusWordHex)
    }

    @Test
    fun cloneDraftAndPeerShareBroadcastOverHceService() = runTest {
        val draft = system.vault.createDraftCard(
            name = "Wi-Fi Tag",
            ndefRecords = listOf(NdefPayloadBuilder.wifi("GuestWiFi", networkKey = "pass1234")),
        ).getOrNull()!!

        val cloned = system.emulation.cloneCardAsVirtual(
            draft.id,
            name = "Virtual Wi-Fi",
            cloneMode = VirtualCloneMode.TYPE4_NDEF_FROM_CARD,
        ).getOrNull()!!

        assertTrue(system.emulation.startPeerShareBroadcast(cloned.id).isSuccess)

        val sel = ApduResponse.parse(
            hceService.processCommandApdu(
                ApduCommand.selectAid(HexCodec.decode(PeerTransferProtocol.AID_HEX)).toBytes(),
                null,
            ),
        )!!
        assertTrue(sel.isSuccess)
        val meta = PeerTransferProtocol.parseSelectMetadata(sel.data)
        assertNotNull(meta)

        val buf = ByteArrayOutputStream()
        var idx = 0
        while (buf.size() < meta!!.totalLength) {
            val chunk = ApduResponse.parse(
                hceService.processCommandApdu(PeerTransferProtocol.buildReadChunkCommand(idx++), null),
            )!!
            assertTrue(chunk.isSuccess)
            buf.write(chunk.data)
        }
        val json = PeerTransferProtocol.decompressPayload(buf.toByteArray()).toString(StandardCharsets.UTF_8)
        val receivedCard = CardExportCodec.importCardJson(json).getOrNull()!!
        assertEquals("Virtual Wi-Fi", receivedCard.name)
    }
}
