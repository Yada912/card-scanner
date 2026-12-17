package io.github.yada912.cardscanner.model

import io.github.yada912.cardscanner.model.apdu.ApduCommand
import io.github.yada912.cardscanner.model.apdu.ApduResponse
import io.github.yada912.cardscanner.model.codec.CrcUtils
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.codec.NdefCodec
import io.github.yada912.cardscanner.model.codec.NdefPayloadBuilder
import io.github.yada912.cardscanner.model.export.CardExportCodec
import io.github.yada912.cardscanner.model.hce.PeerTransferProtocol
import io.github.yada912.cardscanner.model.hce.VirtualCardEngine
import io.github.yada912.cardscanner.model.registry.AidRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class VirtualCardEngineTest {

    private fun sampleNdefCard(writable: Boolean = false): NfcCard {
        val records = listOf(
            NdefPayloadBuilder.uri("https://yada912.github.io/card-scanner"),
            NdefPayloadBuilder.text("Virtual Badge #1", "en"),
        )
        return NfcCard(
            id = "virt-1",
            name = "Office Virtual NDEF",
            origin = CardOrigin.VIRTUAL_CARD,
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 1000L,
            technologies = listOf(NfcTechnology.ISO_DEP, NfcTechnology.NDEF),
            ndefRecords = records,
            rawNdefHex = HexCodec.encode(NdefCodec.encode(records)),
            virtualProfile = VirtualCardProfile(
                mode = VirtualCardMode.TYPE4_NDEF_TAG,
                aids = listOf(AidRegistry.AID_NDEF_TYPE4),
                emulateType4Ndef = true,
                allowRemoteNdefWrite = writable,
            ),
        )
    }

    @Test
    fun type4NdefFullSelectReadAndWriteFlow() {
        var updatedRecords: List<NdefRecordModel>? = null
        val engine = VirtualCardEngine(sampleNdefCard(writable = true)) { _, recs ->
            updatedRecords = recs
        }

        // 1. SELECT Type 4 NDEF AID
        val selAid = engine.processCommandApdu(
            ApduCommand.selectAid(HexCodec.decode(AidRegistry.AID_NDEF_TYPE4)).toBytes(),
        )
        assertEquals("9000", selAid.statusWordHex)

        // 2. SELECT CC E103 & READ CC
        assertEquals("9000", engine.processCommandApdu(ApduCommand.selectFile(HexCodec.decode("E103")).toBytes()).statusWordHex)
        val ccResp = ApduResponse.parse(
            engine.processCommandApdu(ApduCommand.readBinary(0, 15).toBytes()).responseBytes,
        )!!
        assertTrue(ccResp.isSuccess)
        assertEquals(15, ccResp.data.size)
        assertEquals(0x20, ccResp.data[2].toInt() and 0xFF) // mapping v2.0
        assertEquals(0x00, ccResp.data[14].toInt() and 0xFF) // writable

        // 3. SELECT NDEF E104 & chunked READ BINARY
        assertEquals("9000", engine.processCommandApdu(ApduCommand.selectFile(HexCodec.decode("E104")).toBytes()).statusWordHex)
        val lenResp = ApduResponse.parse(
            engine.processCommandApdu(ApduCommand.readBinary(0, 2).toBytes()).responseBytes,
        )!!
        val nlen = HexCodec.bigEndianBytesToInt(lenResp.data)
        assertTrue(nlen > 20)

        val chunk1 = ApduResponse.parse(engine.processCommandApdu(ApduCommand.readBinary(2, 16).toBytes()).responseBytes)!!
        val chunk2 = ApduResponse.parse(engine.processCommandApdu(ApduCommand.readBinary(18, nlen - 16).toBytes()).responseBytes)!!
        val fullNdef = chunk1.data + chunk2.data
        val decoded = NdefCodec.decode(fullNdef)
        assertEquals(2, decoded.size)
        assertEquals("Virtual Badge #1", (decoded[1].parsed as ParsedNdefPayload.Text).text)

        // 4. UPDATE BINARY flow (clear NLEN -> write body -> commit NLEN)
        val newRecords = listOf(NdefPayloadBuilder.text("Updated Over HCE", "en"))
        val newNdefBytes = NdefCodec.encode(newRecords)
        assertEquals("9000", engine.processCommandApdu(ApduCommand.updateBinary(0, byteArrayOf(0, 0)).toBytes()).statusWordHex)
        assertEquals("9000", engine.processCommandApdu(ApduCommand.updateBinary(2, newNdefBytes).toBytes()).statusWordHex)
        assertEquals(
            "9000",
            engine.processCommandApdu(ApduCommand.updateBinary(0, HexCodec.shortToBigEndianBytes(newNdefBytes.size)).toBytes()).statusWordHex,
        )
        assertNotNull(updatedRecords)
        assertEquals("Updated Over HCE", (updatedRecords!![0].parsed as ParsedNdefPayload.Text).text)
    }

    @Test
    fun type4ReadOnlyRejectsUpdateBinary() {
        val engine = VirtualCardEngine(sampleNdefCard(writable = false))
        engine.processCommandApdu(ApduCommand.selectAid(HexCodec.decode(AidRegistry.AID_NDEF_TYPE4)).toBytes())
        engine.processCommandApdu(ApduCommand.selectFile(HexCodec.decode("E104")).toBytes())
        val res = engine.processCommandApdu(ApduCommand.updateBinary(0, byteArrayOf(0, 0)).toBytes())
        assertEquals("6982", res.statusWordHex)
    }

    @Test
    fun customApduRulesSupportExactPrefixAndMaskWildcards() {
        val customCard = NfcCard(
            id = "custom-1",
            name = "Custom Access App",
            origin = CardOrigin.VIRTUAL_CARD,
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 1000L,
            virtualProfile = VirtualCardProfile(
                mode = VirtualCardMode.ISO_DEP_REPLAY,
                aids = listOf("F00102030405"),
                emulateType4Ndef = false,
                defaultSelectResponseHex = "6F029F009000",
                files = listOf(HceFile("0001", "CAFEBABE")),
                apduRules = listOf(
                    ApduRule("r1", "Exact Ping", ApduMatchMode.EXACT, "80CA000000", "DEADBEEF", "9000", priority = 1),
                    ApduRule("r2", "Mask Challenge", ApduMatchMode.MASK_HEX, "80AA????04????????", "11223344", "9000", priority = 2),
                    ApduRule("r3", "Prefix Cmd", ApduMatchMode.PREFIX, "80BB", "AA55", "9000", priority = 3),
                ),
            ),
        )
        val engine = VirtualCardEngine(customCard)

        val sel = engine.processCommandApdu(ApduCommand.selectAid(HexCodec.decode("F00102030405"), includeLe = false).toBytes())
        assertEquals("6F029F009000", HexCodec.encode(sel.responseBytes))

        val r1 = engine.processCommandApdu(HexCodec.decode("80CA000000"))
        assertEquals("DEADBEEF9000", HexCodec.encode(r1.responseBytes))

        val r2 = engine.processCommandApdu(HexCodec.decode("80AA123404AABBCCDD"))
        assertEquals("112233449000", HexCodec.encode(r2.responseBytes))

        val r3 = engine.processCommandApdu(HexCodec.decode("80BB9988"))
        assertEquals("AA559000", HexCodec.encode(r3.responseBytes))

        // Virtual ISO file read
        assertEquals("9000", engine.processCommandApdu(ApduCommand.selectFile(HexCodec.decode("0001")).toBytes()).statusWordHex)
        val fileRead = engine.processCommandApdu(ApduCommand.readBinary(0, 4).toBytes())
        assertEquals("CAFEBABE9000", HexCodec.encode(fileRead.responseBytes))
    }

    @Test
    fun peerTransferStreamsAndVerifiesFullCardExport() {
        val original = sampleNdefCard(writable = false).copy(notes = "Peer shared card with extra notes ".repeat(20))
        val peerProfile = VirtualCardProfile(
            mode = VirtualCardMode.PEER_TRANSFER,
            aids = listOf(PeerTransferProtocol.AID_HEX),
            emulateType4Ndef = false,
        )
        val engine = VirtualCardEngine(original.copy(virtualProfile = peerProfile))

        val sel = ApduResponse.parse(
            engine.processCommandApdu(ApduCommand.selectAid(HexCodec.decode(PeerTransferProtocol.AID_HEX)).toBytes()).responseBytes,
        )!!
        assertTrue(sel.isSuccess)
        val meta = PeerTransferProtocol.parseSelectMetadata(sel.data)!!
        assertEquals(PeerTransferProtocol.PROTOCOL_VERSION, meta.version)
        assertTrue(meta.isGzipped)

        val received = ByteArrayOutputStream()
        var chunkIdx = 0
        while (received.size() < meta.totalLength) {
            val chunkResp = ApduResponse.parse(
                engine.processCommandApdu(PeerTransferProtocol.buildReadChunkCommand(chunkIdx++)).responseBytes,
            )!!
            assertTrue("Chunk $chunkIdx failed: ${chunkResp.statusWordHex}", chunkResp.isSuccess)
            received.write(chunkResp.data)
        }
        val compressed = received.toByteArray()
        assertEquals(meta.totalLength, compressed.size)
        assertArrayEquals(meta.sha256, CrcUtils.sha256(compressed))

        val jsonText = PeerTransferProtocol.decompressPayload(compressed).toString(StandardCharsets.UTF_8)
        val imported = CardExportCodec.importCardJson(jsonText)
        assertTrue(imported.isSuccess)
        assertEquals(original.id, imported.getOrNull()!!.id)
        assertEquals(original.notes, imported.getOrNull()!!.notes)
    }
}
