package com.openage.android

import com.openage.android.engine.assets.CampaignCatalog
import com.openage.android.engine.assets.ClassicPackDefaults
import com.openage.android.engine.assets.DdsDecoder
import com.openage.android.engine.assets.GoogleDriveUrlResolver
import com.openage.android.engine.assets.LocalizationStore
import com.openage.android.engine.assets.SldDecoder
import com.openage.android.engine.assets.WwisePackIndex
import com.openage.android.engine.gamestate.EntityKind
import com.openage.android.engine.gamestate.Faction
import com.openage.android.engine.gamestate.GameMode
import com.openage.android.engine.gamestate.GameSimulation
import com.openage.android.engine.gamestate.GameStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AssetDecodersUnitTest {

    @Test
    fun ddsDecoderDecodesSyntheticDxt1Block() {
        // 4x4 DXT1 texture filled with pure red (RGB565: 0xF800)
        val buf = ByteBuffer.allocate(128 + 8).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(0, 0x20534444) // "DDS "
        buf.putInt(4, 124) // header size
        buf.putInt(12, 4) // height
        buf.putInt(16, 4) // width
        buf.putInt(80, 0x04) // DDPF_FOURCC
        buf.putInt(84, 0x31545844) // "DXT1"

        // BC1 block: c0 = 0xF800 (red), c1 = 0x001F (blue), all 16 pixels index 0 (c0)
        buf.putShort(128, 0xF800.toShort())
        buf.putShort(130, 0x001F.toShort())
        buf.putInt(132, 0x00000000)

        val decoded = DdsDecoder.decode(buf.array(), maxDimension = 128)
        assertNotNull(decoded)
        assertEquals(4, decoded!!.width)
        assertEquals(4, decoded.height)
        assertEquals(16, decoded.argbPixels.size)
        val px = decoded.argbPixels[0]
        assertEquals(255, (px ushr 24) and 0xFF)
        assertEquals(255, (px ushr 16) and 0xFF)
        assertEquals(0, (px ushr 8) and 0xFF)
        assertEquals(0, px and 0xFF)
    }

    @Test
    fun sldDecoderDecodesBc1MainAndPlayerColorMask() {
        // Build minimal SLDX file with 1 frame (4x4), MAIN (BC1) + PLAYERCOLOR (BC4)
        val out = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN)
        // File header (16 bytes)
        out.put('S'.code.toByte())
        out.put('L'.code.toByte())
        out.put('D'.code.toByte())
        out.put('X'.code.toByte())
        out.putShort(4) // version
        out.putShort(1) // frameCount
        out.putShort(0) // unknown1
        out.putShort(16) // headerSize
        out.putShort(0) // unknown3
        out.putShort(0) // pad to 16

        // Frame header (12 bytes) at offset 16
        out.putShort(4) // canvas width
        out.putShort(4) // canvas height
        out.putShort(2) // hotspotX
        out.putShort(3) // hotspotY
        out.put((0x01 or 0x10).toByte()) // MAIN + PLAYERCOLOR
        out.put(0) // unknown
        out.putShort(0) // frame index

        // MAIN layer at offset 28: length(4) + graphicsHeader(10) + cmdCount(2) + cmd(2) + 1 BC1 block(8) = 26 bytes -> pad to 28
        val mainLength = 4 + 10 + 2 + 2 + 8
        out.putInt(mainLength)
        out.putShort(0) // offX1
        out.putShort(0) // offY1
        out.putShort(4) // offX2
        out.putShort(4) // offY2
        out.put(0) // flag0
        out.put(0) // flag1
        out.putShort(1) // cmdCount
        out.put(0) // skip 0
        out.put(1) // draw 1 block
        // BC1 block: white (0xFFFF)
        out.putShort(0xFFFF.toShort())
        out.putShort(0x0000.toShort())
        out.putInt(0)
        // Pad 2 bytes so offset relative to headerSize(16) is multiple of 4 (28+26=54, 54-16=38 -> +2=40)
        out.putShort(0)

        // PLAYERCOLOR layer at offset 56: length(4) + maskHeader(2) + cmdCount(2) + cmd(2) + 1 BC4 block(8) = 18 bytes
        val pcLength = 4 + 2 + 2 + 2 + 8
        out.putInt(pcLength)
        out.put(0) // flag0
        out.put(0) // flag1
        out.putShort(1) // cmdCount
        out.put(0) // skip 0
        out.put(1) // draw 1 block
        // BC4 block: a0 = 255, a1 = 0, all 16 pixels index 0 (full 255 playercolor mask)
        out.put(0xFF.toByte())
        out.put(0x00.toByte())
        out.put(0); out.put(0); out.put(0)
        out.put(0); out.put(0); out.put(0)

        val blueTint = 0xFF2266EE.toInt()
        val frame = SldDecoder.decode(out.array(), targetFrameIndex = 0, playerColorArgb = blueTint)
        assertNotNull(frame)
        assertEquals(4, frame!!.width)
        assertEquals(4, frame.height)
        assertEquals(2, frame.hotspotX)
        assertEquals(3, frame.hotspotY)

        // Pixel should now be strongly blue-tinted instead of pure white
        val px = frame.argbPixels[0]
        val r = (px ushr 16) and 0xFF
        val b = px and 0xFF
        assertTrue("Expected blue channel > red channel after playercolor tint (r=$r, b=$b)", b > r + 80)
    }

    @Test
    fun localizationStoreParsesPtBrKeyValueFormat() {
        val store = LocalizationStore()
        val sample = """
            // Comentário oficial
            10001 "William Wallace"
            10002 "Centro da Cidade"
            10003 "Linha 1\nLinha 2"
        """.trimIndent()

        val count = store.parseText(sample)
        assertEquals(3, count)
        assertEquals("William Wallace", store.get(10001, "fallback"))
        assertEquals("Centro da Cidade", store.get(10002, "fallback"))
        assertEquals("Linha 1\nLinha 2", store.get(10003, "fallback"))
        assertEquals("fallback", store.get(99999, "fallback"))
    }

    @Test
    fun wwisePackIndexParsesAkpkHeaderAndStreamEntry() {
        val buf = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN)
        buf.put('A'.code.toByte()); buf.put('K'.code.toByte()); buf.put('P'.code.toByte()); buf.put('K'.code.toByte())
        buf.putInt(4, 60) // header size
        buf.putInt(8, 1) // little endian flag
        buf.putInt(12, 4) // langMapSize
        buf.putInt(16, 4) // bankTableSize (count = 2)
        buf.putInt(20, 24) // streamTableSize (count=1 + 20 bytes)
        buf.putInt(24, 0)
        // langMap @ 28 (4 bytes)
        buf.putInt(28, 0)
        // bankTable @ 32 (4 bytes)
        buf.putInt(32, 2)
        // streamTable @ 36
        buf.putInt(36, 1) // 1 stream
        buf.putInt(40, 123456) // id
        buf.putInt(44, 1) // blockAlign
        buf.putInt(48, 2048) // size
        buf.putInt(52, 64) // offset
        buf.putInt(56, 0) // lang

        val index = WwisePackIndex()
        val summary = index.parsePackHeader(buf.array())
        assertEquals(1, summary.packCount)
        assertEquals(2, summary.soundbankCount)
        assertEquals(1, summary.streamCount)
    }

    @Test
    fun googleDriveUrlResolverHandlesShareLinksAndConfirmationForm() {
        val fileId = GoogleDriveUrlResolver.extractDriveFileId(ClassicPackDefaults.SHARE_URL)
        assertEquals(ClassicPackDefaults.FILE_ID, fileId)

        val direct = GoogleDriveUrlResolver.toDirectDownloadUrl(ClassicPackDefaults.SHARE_URL)
        assertTrue(direct.contains("drive.usercontent.google.com/download"))
        assertTrue(direct.contains("id=${ClassicPackDefaults.FILE_ID}"))
        assertTrue(direct.contains("confirm=t"))

        val fakeHtml = """
            <html><body>
            <form id="download-form" action="https://drive.usercontent.google.com/download" method="get">
              <input type="hidden" name="id" value="1tZ_cvSekEqoAvZxerm5-eb7KbGKWyF4p">
              <input type="hidden" name="export" value="download">
              <input type="hidden" name="confirm" value="t">
              <input type="hidden" name="uuid" value="abc-123">
            </form>
            </body></html>
        """.trimIndent()
        val confirmed = GoogleDriveUrlResolver.extractConfirmedUrlFromHtml(fakeHtml, fileId)
        assertNotNull(confirmed)
        assertTrue(confirmed!!.contains("uuid=abc-123"))
        assertTrue(confirmed.contains("confirm=t"))
    }

    @Test
    fun classicCampaignCatalogAndSimulationMissionWork() {
        assertEquals(5, CampaignCatalog.classicCampaigns.size)
        val wallace = CampaignCatalog.classicCampaigns.first()
        assertEquals("cam1", wallace.id)
        assertEquals(7, wallace.missions.size)

        val sim = GameSimulation(seed = 1453L)
        val firstMission = wallace.missions.first()
        sim.startCampaignMission(firstMission)

        assertEquals(GameMode.CAMPAIGN, sim.mode)
        assertEquals(GameStatus.PLAYING, sim.status)
        val hero = sim.entities.firstOrNull { it.faction == Faction.PLAYER && it.kind == EntityKind.HERO }
        assertNotNull("Expected campaign Hero to spawn", hero)
        assertEquals("William Wallace", hero!!.customName)
    }
}
