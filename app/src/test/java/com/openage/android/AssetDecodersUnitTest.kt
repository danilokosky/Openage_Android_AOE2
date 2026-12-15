package com.openage.android

import com.openage.android.engine.assets.CampaignCatalog
import com.openage.android.engine.assets.ClassicPackDefaults
import com.openage.android.engine.assets.DdsDecoder
import com.openage.android.engine.assets.DecodedAudioFormat
import com.openage.android.engine.assets.GenieDatLoader
import com.openage.android.engine.assets.GenieGraphicMeta
import com.openage.android.engine.assets.GoogleDriveUrlResolver
import com.openage.android.engine.assets.LocalizationStore
import com.openage.android.engine.assets.ScenarioAndRmsLoader
import com.openage.android.engine.assets.SldDecoder
import com.openage.android.engine.assets.SpriteDirectionMath
import com.openage.android.engine.assets.WwisePackIndex
import com.openage.android.engine.gamestate.ArchitectureSet
import com.openage.android.engine.gamestate.Entity
import com.openage.android.engine.gamestate.EntityKind
import com.openage.android.engine.gamestate.Faction
import com.openage.android.engine.gamestate.GameMode
import com.openage.android.engine.gamestate.GameSimulation
import com.openage.android.engine.gamestate.GameStatus
import com.openage.android.engine.gamestate.MapBiome
import com.openage.android.engine.gamestate.MapGenerator
import com.openage.android.engine.gamestate.TerrainType
import com.openage.android.engine.gamestate.UnitOrderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater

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
        assertEquals(MapBiome.HIGHLANDS, sim.biome)
        assertTrue("Expected grazing sheep or deer on Highlands map", sim.entities.any { it.kind == EntityKind.SHEEP || it.kind == EntityKind.DEER })

        // Verify Saladin uses Arabian Desert Oasis biome with Middle Eastern architecture
        val saladin = CampaignCatalog.classicCampaigns.first { it.id == "cam3" }
        sim.startCampaignMission(saladin.missions.first())
        assertEquals(MapBiome.DESERT_OASIS, sim.biome)
        assertEquals(ArchitectureSet.ORIE, sim.biome.primaryArch)
    }

    @Test
    fun sldDecoderHandlesMultiFrameDeltaAndShadowLayer() {
        // Build 2-frame SLDX: Frame 0 has MAIN (4x4 green) + SHADOW (4x4 shifted +4px right);
        // Frame 1 uses delta skip (flag0 = 0x80) to reuse Frame 0 MAIN block!
        val out = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
        out.put('S'.code.toByte()); out.put('L'.code.toByte()); out.put('D'.code.toByte()); out.put('X'.code.toByte())
        out.putShort(4) // version
        out.putShort(2) // frameCount = 2
        out.putShort(0) // unknown1
        out.putShort(16) // headerSize
        out.putShort(0); out.putShort(0)

        fun align4() {
            val rem = (out.position() - 16) and 3
            if (rem != 0) {
                repeat(4 - rem) { out.put(0) }
            }
        }

        // Frame 0: MAIN + SHADOW (0x01 | 0x02)
        out.putShort(12); out.putShort(8) // canvas W, H
        out.putShort(4); out.putShort(4) // hotspot
        out.put((0x01 or 0x02).toByte()); out.put(0); out.putShort(0)

        // Frame 0 MAIN layer (offset 0..4, 0..4): pure green 0x07E0
        out.putInt(4 + 10 + 2 + 2 + 8)
        out.putShort(0); out.putShort(0); out.putShort(4); out.putShort(4)
        out.put(0); out.put(0)
        out.putShort(1); out.put(0); out.put(1)
        out.putShort(0x07E0.toShort()); out.putShort(0x0000.toShort()); out.putInt(0)
        align4()

        // Frame 0 SHADOW layer (offset 4..8, 0..4): BC4 full shadow intensity 255
        out.putInt(4 + 10 + 2 + 2 + 8)
        out.putShort(4); out.putShort(0); out.putShort(8); out.putShort(4)
        out.put(0); out.put(0)
        out.putShort(1); out.put(0); out.put(1)
        out.put(0xFF.toByte()); out.put(0x00.toByte())
        out.put(0); out.put(0); out.put(0); out.put(0); out.put(0); out.put(0)
        align4()

        // Frame 1: MAIN only, flag0 = 0x80 (delta reuse), skip=1 draw=0
        out.putShort(12); out.putShort(8)
        out.putShort(4); out.putShort(4)
        out.put(0x01.toByte()); out.put(0); out.putShort(1)

        out.putInt(4 + 10 + 2 + 2)
        out.putShort(0); out.putShort(0); out.putShort(4); out.putShort(4)
        out.put(0x80.toByte()); out.put(0)
        out.putShort(1); out.put(1); out.put(0) // skip 1 block from Frame 0, draw 0
        align4()

        val batch = SldDecoder.decodeFrames(out.array(), setOf(0, 1), playerColorArgb = null, includeShadow = true)
        assertNotNull(batch)
        assertEquals(2, batch!!.totalFrameCount)

        val f0 = batch.frames[0]
        assertNotNull(f0)
        assertTrue("Frame 0 should composite BC4 shadow", f0!!.hasShadow)
        assertEquals("Union width of main(0..4) + shadow(4..8) should be 8", 8, f0.width)
        val shadowPx = f0.argbPixels[5] // inside shadow region x=5, y=0
        val shadowAlpha = (shadowPx ushr 24) and 0xFF
        assertTrue("Expected translucent shadow alpha > 40, got $shadowAlpha", shadowAlpha in 40..160)

        val f1 = batch.frames[1]
        assertNotNull(f1)
        val greenPx = f1!!.argbPixels[0]
        val g = (greenPx ushr 8) and 0xFF
        assertTrue("Frame 1 delta reuse should preserve green pixel (g=$g)", g > 200)
    }

    @Test
    fun spriteDirectionMathMapsIsometricCompassAndPreventsCavalrySpinning() {
        // AoE2:DE SLD starts at start_angle = 270 deg (East = +sx on screen) and steps clockwise:
        // Angle 0 = East (+1, -1), 2 = South (+1, +1), 4 = West (-1, +1), 6 = North (-1, -1)
        assertEquals(0, SpriteDirectionMath.worldFacingToAngleIndex(1f, -1f, 8))
        assertEquals(2, SpriteDirectionMath.worldFacingToAngleIndex(1f, 1f, 8))
        assertEquals(4, SpriteDirectionMath.worldFacingToAngleIndex(-1f, 1f, 8))
        assertEquals(6, SpriteDirectionMath.worldFacingToAngleIndex(-1f, -1f, 8))

        // 16-angle infantry (240 frames = 16 angles * 15 frames)
        val infPlan = SpriteDirectionMath.planSampledFrames(
            totalFrameCount = 240,
            isDirectionalUnit = true,
            isAnimatedProp = false,
            spriteNameHint = "u_inf_manatarms_walkA_x1.sld",
            maxAngles = 8,
            maxFramesPerAngle = 6
        )
        assertEquals(8, infPlan.angleCount)
        assertTrue(infPlan.isLooping)
        assertEquals(48, infPlan.allUniqueIndices().size)
        for ((k, anglePlan) in infPlan.angles.withIndex()) {
            val expectedStart = (k * 2) * 15
            assertTrue(
                "Infantry angle $k frames ${anglePlan.frameIndices} must stay inside [$expectedStart, ${expectedStart + 14}]",
                anglePlan.frameIndices.all { it in expectedStart until (expectedStart + 15) }
            )
            assertFalse(anglePlan.mirrorHorizontal)
        }

        // 32-angle cavalry WITH authoritative DAT metadata (960 frames = 32 angles * 30 frames)
        val cavMeta = GenieGraphicMeta(
            filenameStem = "u_cav_scout_walka_x1",
            frameCount = 30,
            angleCount = 32,
            frameRate = 0.03f,
            mirroringMode = 0
        )
        val cavDatPlan = SpriteDirectionMath.planSampledFrames(
            totalFrameCount = 960,
            isDirectionalUnit = true,
            isAnimatedProp = false,
            graphicMeta = cavMeta,
            spriteNameHint = "u_cav_scout_walkA_x1.sld",
            maxAngles = 8,
            maxFramesPerAngle = 8
        )
        assertEquals(8, cavDatPlan.angleCount)
        for ((k, anglePlan) in cavDatPlan.angles.withIndex()) {
            val rawAngle = k * 4 // 0, 4, 8, 12, 16, 20, 24, 28
            val expectedStart = rawAngle * 30
            assertTrue(
                "Cavalry DAT angle $k frames ${anglePlan.frameIndices} must stay inside [$expectedStart, ${expectedStart + 29}]",
                anglePlan.frameIndices.all { it in expectedStart until (expectedStart + 30) }
            )
        }

        // 32-angle cavalry WITHOUT DAT metadata (480 frames = 32 * 15) — heuristic must choose 32 angles, never 16 or 1!
        val cavHeuristicPlan = SpriteDirectionMath.planSampledFrames(
            totalFrameCount = 480,
            isDirectionalUnit = true,
            isAnimatedProp = false,
            graphicMeta = null,
            spriteNameHint = "u_cav_knight_walkA_x1.sld",
            maxAngles = 8,
            maxFramesPerAngle = 8
        )
        assertEquals(8, cavHeuristicPlan.angleCount)
        for ((k, anglePlan) in cavHeuristicPlan.angles.withIndex()) {
            val expectedStart = (k * 4) * 15
            assertTrue(
                "Cavalry heuristic angle $k frames ${anglePlan.frameIndices} must stay inside [$expectedStart, ${expectedStart + 14}]",
                anglePlan.frameIndices.all { it in expectedStart until (expectedStart + 15) }
            )
        }

        // 20-angle unit (300 frames = 20 * 15)
        val twentyAnglePlan = SpriteDirectionMath.planSampledFrames(
            totalFrameCount = 300,
            isDirectionalUnit = true,
            isAnimatedProp = false,
            spriteNameHint = "u_inf_custom_walkA_x1.sld",
            maxAngles = 8,
            maxFramesPerAngle = 6
        )
        assertEquals(8, twentyAnglePlan.angleCount)
        assertTrue(twentyAnglePlan.angles.first().frameIndices.all { it in 0 until 15 })

        // Mirrored half+1 sheet: 9 stored angles -> 16 full angles (135 frames = 9 * 15)
        val mirroredPlan = SpriteDirectionMath.planSampledFrames(
            totalFrameCount = 135,
            isDirectionalUnit = true,
            isAnimatedProp = false,
            spriteNameHint = "u_inf_mirrored_walkA_x1.sld",
            maxAngles = 8,
            maxFramesPerAngle = 6
        )
        assertEquals(8, mirroredPlan.angleCount)
        assertFalse("Angle 0 (East) should not be mirrored", mirroredPlan.angles[0].mirrorHorizontal)
        assertTrue("Angle 5 (rawAngle=10 >= 9) must be mirrored", mirroredPlan.angles[5].mirrorHorizontal)
        assertTrue("Mirrored angle 5 must sample sourceAngle=6 (90..104)", mirroredPlan.angles[5].frameIndices.all { it in 90 until 105 })

        // Odd non-divisible frame count (481 frames) must NEVER collapse to 1 direction and spin 360 degrees
        val oddPlan = SpriteDirectionMath.planSampledFrames(
            totalFrameCount = 481,
            isDirectionalUnit = true,
            isAnimatedProp = false,
            spriteNameHint = "u_cav_scout_walkA_x1.sld",
            maxAngles = 8,
            maxFramesPerAngle = 8
        )
        assertEquals(8, oddPlan.angleCount)
        assertTrue("Angle 0 must stay in first slice (0..14)", oddPlan.angles[0].frameIndices.all { it in 0 until 15 })
    }

    @Test
    fun sldDecoderHandlesSignedHotspotsNegativeOffsetDeltaAndHorizontalMirror() {
        // Frame 0: MAIN at offset (4, 0)..(8, 4) with pure blue BC1 block; negative canvas hotspot (-2, 6).
        // Frame 1: MAIN shifted LEFT to offset (0, 0)..(8, 4) (offX1 - prev.offX1 = -4 -> floorDiv4 = -1),
        // delta-reusing Frame 0's block into block index 1 (x=4..8) while skipping block 0 (out-of-bounds prev).
        val out = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
        out.put('S'.code.toByte()); out.put('L'.code.toByte()); out.put('D'.code.toByte()); out.put('X'.code.toByte())
        out.putShort(4) // version
        out.putShort(2) // frameCount
        out.putShort(0) // unknown1
        out.putShort(16) // headerSize
        out.putShort(0); out.putShort(0)

        fun align4() {
            val rem = (out.position() - 16) and 3
            if (rem != 0) repeat(4 - rem) { out.put(0) }
        }

        // Frame 0: canvas 8x4, hotspot (-2, 6)
        out.putShort(8); out.putShort(4)
        out.putShort((-2).toShort()); out.putShort(6)
        out.put(0x01.toByte()); out.put(0); out.putShort(0)

        // Frame 0 MAIN at (4, 0)..(8, 4), 1 BC1 block pure blue (0x001F)
        out.putInt(4 + 10 + 2 + 2 + 8)
        out.putShort(4); out.putShort(0); out.putShort(8); out.putShort(4)
        out.put(0); out.put(0)
        out.putShort(1); out.put(0); out.put(1)
        out.putShort(0x001F.toShort()); out.putShort(0x0000.toShort()); out.putInt(0)
        align4()

        // Frame 1: canvas 8x4, hotspot (-2, 6), MAIN shifted left to (0, 0)..(8, 4) with flag0=0x80
        out.putShort(8); out.putShort(4)
        out.putShort((-2).toShort()); out.putShort(6)
        out.put(0x01.toByte()); out.put(0); out.putShort(1)

        out.putInt(4 + 10 + 2 + 2)
        out.putShort(0); out.putShort(0); out.putShort(8); out.putShort(4)
        out.put(0x80.toByte()); out.put(0)
        out.putShort(1); out.put(2); out.put(0) // skip 2 blocks: block 0 -> prev(-1)=empty, block 1 -> prev(0)=blue
        align4()

        assertEquals(-1, SldDecoder.floorDiv4(-4))
        assertEquals(-1, SldDecoder.floorDiv4(-1))
        assertEquals(0, SldDecoder.floorDiv4(3))

        val batch = SldDecoder.decodeFrames(out.array(), setOf(0, 1), playerColorArgb = null, includeShadow = false)
        assertNotNull(batch)
        val f0 = batch!!.frames[0]!!
        // canvasHotX = -2, offX1 = 4 -> hotspotX = -6 (must stay negative, not unsigned 65530!)
        assertEquals(-6, f0.hotspotX)
        assertEquals(6, f0.hotspotY)

        val f1 = batch.frames[1]!!
        assertEquals(8, f1.width)
        assertEquals("Left block (x=0) should be transparent", 0, (f1.argbPixels[0] ushr 24) and 0xFF)
        val rightBlue = f1.argbPixels[4] and 0xFF
        assertTrue("Right block (x=4) should inherit blue block via floorDiv4(-4)=-1 (b=$rightBlue)", rightBlue > 200)

        // Verify horizontal mirroring flips pixel positions and hotspotX
        val mirrored = f1.mirrorHorizontal()
        assertEquals(f1.width - f1.hotspotX, mirrored.hotspotX)
        assertTrue("Mirrored left pixel (x=0) should now be blue", (mirrored.argbPixels[0] and 0xFF) > 200)
        assertEquals("Mirrored right pixel (x=7) should now be transparent", 0, (mirrored.argbPixels[7] ushr 24) and 0xFF)
    }

    @Test
    fun genieDatLoaderExtractsDe2GraphicsTableSequentialAndFallbackScanner() {
        fun writeDe2String(buf: ByteBuffer, value: String) {
            val bytes = value.toByteArray(Charsets.US_ASCII)
            buf.putShort(0x0A60.toShort())
            buf.putShort(bytes.size.toShort())
            buf.put(bytes)
        }

        fun writeDe2Graphic(
            buf: ByteBuffer,
            name: String,
            filename: String,
            frameCount: Int,
            angleCount: Int,
            frameRate: Float,
            mirroringMode: Int
        ) {
            writeDe2String(buf, name)
            writeDe2String(buf, filename)
            writeDe2String(buf, "") // particle_effect_name
            val fixedStart = buf.position()
            buf.put(ByteArray(48))
            buf.putShort(fixedStart + 18, 0) // delta_count
            buf.put(fixedStart + 26, 0) // attack_sound_used
            buf.putShort(fixedStart + 27, frameCount.toShort())
            buf.putShort(fixedStart + 29, angleCount.toShort())
            buf.putFloat(fixedStart + 35, frameRate)
            buf.put(fixedStart + 46, mirroringMode.toByte())
            buf.position(fixedStart + 48)
        }

        // Build minimal valid sequential AoE2:DE DAT binary:
        // VER 7.4 | 0 terrain_restrictions | 10 terrains | 0 player_colors | 0 sounds | 2 graphics
        val buf = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("VER 7.4\u0000".toByteArray(Charsets.US_ASCII))
        buf.putShort(0) // terrainRestrictionCount
        buf.putShort(10) // terrainCount
        buf.putShort(0) // playerColorCount
        buf.putShort(0) // soundCount
        buf.putShort(2) // graphicCount
        buf.putInt(1) // ptr[0] non-null
        buf.putInt(1) // ptr[1] non-null
        writeDe2Graphic(buf, "SCOUT_WALK", "u_cav_scout_walkA_x1", frameCount = 30, angleCount = 32, frameRate = 0.03f, mirroringMode = 0)
        writeDe2Graphic(buf, "MILITIA_WALK", "u_inf_militia_walkA", frameCount = 15, angleCount = 16, frameRate = 0.05f, mirroringMode = 0)
        buf.put("Britons\u0000Franks\u0000".toByteArray(Charsets.US_ASCII))

        val inflated = buf.array().copyOf(buf.position())

        // 1. Direct sequential parser verification
        val seq = GenieDatLoader.parseGraphicsSequential(inflated)
        assertEquals(32, seq["u_cav_scout_walka_x1"]?.angleCount)
        assertEquals(30, seq["u_cav_scout_walka_x1"]?.frameCount)
        assertEquals(16, seq["u_inf_militia_walka"]?.angleCount)

        // 2. Patch-resilient 0x0A60 scanner verification + compressed DAT lookup
        val scanned = GenieDatLoader.scanGraphicsByDe2Signature(inflated)
        assertEquals(32, scanned["u_cav_scout_walka_x1"]?.angleCount)
        assertEquals(30, scanned["u_cav_scout_walka_x1"]?.frameCount)
        assertEquals(16, scanned["u_inf_militia_walka"]?.angleCount)

        val summary = GenieDatLoader.parseCompressedDat(rawDeflate(inflated))
        assertNotNull(summary)
        val scoutMeta = summary!!.findGraphicMeta("resources/_common/drs/graphics/u_cav_scout_walkA_x1.sld")
        assertNotNull("Expected findGraphicMeta to match full relative SLD path", scoutMeta)
        assertEquals(32, scoutMeta!!.angleCount)
        assertEquals(30, scoutMeta.frameCount)

        // Also matches when DAT omits _x1 suffix
        val militiaMeta = summary.findGraphicMeta("resources/_common/drs/graphics/u_inf_militia_walkA_x1.sld")
        assertNotNull("Expected findGraphicMeta to match DAT entry without _x1 suffix", militiaMeta)
        assertEquals(16, militiaMeta!!.angleCount)
        assertEquals(15, militiaMeta.frameCount)
    }

    @Test
    fun scenarioAndRmsLoaderParsesDeflatedTerrainAndOfficialRmsScript() {
        // 1. Build a synthetic .aoe2scenario binary containing a 48x48 3-byte Genie terrain grid
        val dim = 48
        val payload = ByteBuffer.allocate(32 + 8 + dim * dim * 3).order(ByteOrder.LITTLE_ENDIAN)
        payload.position(32)
        payload.putInt(dim)
        payload.putInt(dim)
        for (y in 0 until dim) {
            for (x in 0 until dim) {
                val terrainId = if (x == 24) 1 else if (x > 30) 14 else 0 // water river + desert sand + grass
                val elev = if (y > 30) 4 else 0
                payload.put(terrainId.toByte())
                payload.put(elev.toByte())
                payload.put(0.toByte())
            }
        }
        val deflated = rawDeflate(payload.array())
        val scenario = ByteBuffer.allocate(8 + 12 + deflated.size).order(ByteOrder.LITTLE_ENDIAN)
        scenario.put("1.21".toByteArray(Charsets.US_ASCII))
        scenario.putInt(12) // header length
        scenario.put(ByteArray(12))
        scenario.put(deflated)

        val parsed = ScenarioAndRmsLoader.parseScenarioBinary(scenario.array(), targetSize = 48)
        assertNotNull("Expected synthetic .aoe2scenario to parse cleanly", parsed)
        assertEquals(48, parsed!!.sourceWidth)
        assertEquals(TerrainType.WATER, parsed.terrains[10 * 48 + 24])
        assertTrue("Expected elevated terrain preserved", parsed.elevations[35 * 48 + 10] > 0.5f)

        // 2. Parse an official-style Arena.rms script and generate a walled map with Boars
        val rmsText = """
            <LAND_GENERATION>
            base_terrain GRASS
            <ELEVATION_GENERATION>
            create_elevation 4 { base_terrain GRASS }
            <OBJECTS_GENERATION>
            create_object STONE_WALL {}
            create_object BOAR {}
        """.trimIndent()
        val rms = ScenarioAndRmsLoader.parseRmsText("Arena.rms", rmsText)
        assertTrue(rms.hasWalls)
        assertTrue(rms.hasBoar)
        assertTrue(rms.hasElevatedHills)

        val map = MapGenerator.generateFromRms(rms, seed = 4242L, size = 48)
        assertTrue("Expected Arena RMS to spawn stone walls", map.initialEntities.any { it.kind == EntityKind.STONE_WALL })
        assertTrue("Expected Arena RMS to spawn wild boars", map.initialEntities.any { it.kind == EntityKind.BOAR })
    }

    @Test
    fun genieDatLoaderInflatesAndParsesOfficialDatHeader() {
        val raw = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN)
        raw.put("VER 7.4\u0000".toByteArray(Charsets.US_ASCII))
        raw.putShort(8, 32)
        raw.putShort(10, 42)
        raw.position(32)
        raw.put("Britons\u0000Franks\u0000Saracens\u0000Mongols\u0000".toByteArray(Charsets.US_ASCII))

        val compressed = rawDeflate(raw.array())
        val summary = GenieDatLoader.parseCompressedDat(compressed)
        assertNotNull(summary)
        assertEquals("VER 7.4", summary!!.versionString)
        assertEquals(42, summary.terrainCount)
        assertTrue(summary.discoveredCivNames.contains("Britons"))
        assertTrue(summary.discoveredCivNames.contains("Saracens"))
        assertTrue(summary.discoveredCivNames.contains("Mongols"))
    }

    @Test
    fun wwiseDecoderConvertsImaAdpcmAndRemuxesOpusToPlayableAudio() {
        // 1. Synthetic IMA ADPCM WEM (format 0x0011, 1 ch, 22050 Hz, 1 block of 36 bytes)
        val adpcmData = ByteArray(36)
        val adpcmWem = ByteBuffer.allocate(12 + 8 + 18 + 8 + adpcmData.size).order(ByteOrder.LITTLE_ENDIAN)
        adpcmWem.put("RIFF".toByteArray())
        adpcmWem.putInt(adpcmWem.capacity() - 8)
        adpcmWem.put("WAVE".toByteArray())
        adpcmWem.put("fmt ".toByteArray())
        adpcmWem.putInt(18)
        adpcmWem.putShort(0x0011) // IMA ADPCM
        adpcmWem.putShort(1) // mono
        adpcmWem.putInt(22050)
        adpcmWem.putInt(11025)
        adpcmWem.putShort(36) // blockAlign
        adpcmWem.putShort(4) // bitsPerSample
        adpcmWem.putShort(0) // extra
        adpcmWem.put("data".toByteArray())
        adpcmWem.putInt(adpcmData.size)
        adpcmWem.put(adpcmData)

        val wwise = WwisePackIndex()
        val decodedWav = wwise.decodeWemBytes(1001L, adpcmWem.array())
        assertNotNull("Expected IMA ADPCM WEM to decode to PCM WAV", decodedWav)
        assertEquals(DecodedAudioFormat.WAV_PCM, decodedWav!!.format)
        assertEquals("RIFF", String(decodedWav.bytes, 0, 4))
        assertEquals(1, ByteBuffer.wrap(decodedWav.bytes).order(ByteOrder.LITTLE_ENDIAN).getShort(20).toInt())

        // 2. Synthetic Wwise Opus WEM (format 0x3041, 2 ch, 48000 Hz, 2 packets)
        val pkt1 = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val pkt2 = byteArrayOf(0x05, 0x06, 0x07, 0x08)
        val opusData = ByteBuffer.allocate(2 + pkt1.size + 2 + pkt2.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(pkt1.size.toShort()); put(pkt1)
            putShort(pkt2.size.toShort()); put(pkt2)
        }.array()
        val opusWem = ByteBuffer.allocate(12 + 8 + 24 + 8 + opusData.size).order(ByteOrder.LITTLE_ENDIAN)
        opusWem.put("RIFF".toByteArray())
        opusWem.putInt(opusWem.capacity() - 8)
        opusWem.put("WAVE".toByteArray())
        opusWem.put("fmt ".toByteArray())
        opusWem.putInt(24)
        opusWem.putShort(0x3041)
        opusWem.putShort(2) // stereo
        opusWem.putInt(48000)
        opusWem.putInt(0)
        opusWem.putShort(0)
        opusWem.putShort(0)
        opusWem.putShort(6)
        opusWem.put(ByteArray(6))
        opusWem.put("data".toByteArray())
        opusWem.putInt(opusData.size)
        opusWem.put(opusData)

        val decodedOpus = wwise.decodeWemBytes(2002L, opusWem.array())
        assertNotNull("Expected Wwise Opus WEM to remux to Ogg Opus", decodedOpus)
        assertEquals(DecodedAudioFormat.OGG_OPUS, decodedOpus!!.format)
        val oggAscii = String(decodedOpus.bytes, Charsets.ISO_8859_1)
        assertTrue(oggAscii.startsWith("OggS"))
        assertTrue(oggAscii.contains("OpusHead"))
        assertTrue(oggAscii.contains("OpusTags"))
    }

    @Test
    fun gameSimulationSupports4AgesBlacksmithMonkHealingAndSiegeDestruction() {
        val sim = GameSimulation(seed = 1453L)
        sim.reset(seed = 1453L, startMode = GameMode.SKIRMISH, mapBiome = MapBiome.HIGHLANDS)
        sim.playerResources.food = 3000
        sim.playerResources.gold = 2000
        sim.playerResources.wood = 2000

        // Advance through all 4 Classic Age of Kings ages
        assertEquals(1, sim.playerAge)
        assertTrue(sim.advanceAge(Faction.PLAYER))
        assertEquals(2, sim.playerAge)
        assertTrue(sim.advanceAge(Faction.PLAYER))
        assertEquals(3, sim.playerAge)
        assertTrue(sim.advanceAge(Faction.PLAYER))
        assertEquals(4, sim.playerAge)
        assertEquals("Idade Imperial", sim.ageNamePtBr())

        // Blacksmith research upgrade
        assertTrue(sim.researchBlacksmithUpgrade())
        assertEquals(1, sim.playerBlacksmithLevel)

        // Monk heals wounded ally
        val wounded = Entity(id = 9001, kind = EntityKind.SWORDSMAN, faction = Faction.PLAYER, x = 12f, y = 12f, hp = 30f, maxHp = 70f)
        val monk = Entity(id = 9002, kind = EntityKind.MONK, faction = Faction.PLAYER, x = 13.5f, y = 12f)
        sim.entities.add(wounded)
        sim.entities.add(monk)
        repeat(30) { sim.step(0.05f) }
        assertTrue("Expected Monk to heal wounded ally (hp=${wounded.hp})", wounded.hp > 30f)

        // Battering Ram destroys enemy house -> spawns RubbleEffect
        val enemyHouse = Entity(id = 9003, kind = EntityKind.HOUSE, faction = Faction.ENEMY, x = 20f, y = 20f, hp = 50f, maxHp = 350f)
        val ram = Entity(
            id = 9004,
            kind = EntityKind.BATTERING_RAM,
            faction = Faction.PLAYER,
            x = 20.8f,
            y = 20f,
            orderType = UnitOrderType.ATTACK,
            targetEntityId = 9003
        )
        sim.entities.add(enemyHouse)
        sim.entities.add(ram)
        repeat(10) { sim.step(0.05f) }
        assertTrue("Expected destroyed enemy house to leave RubbleEffect", sim.rubbles.any { it.kind == EntityKind.HOUSE })

        // Dying enemy soldier spawns CorpseEffect
        val doomedEnemy = Entity(id = 9005, kind = EntityKind.SWORDSMAN, faction = Faction.ENEMY, x = 22f, y = 22f, hp = 5f, maxHp = 70f)
        val knight = Entity(
            id = 9006,
            kind = EntityKind.CAVALRY,
            faction = Faction.PLAYER,
            x = 22.6f,
            y = 22f,
            orderType = UnitOrderType.ATTACK,
            targetEntityId = 9005
        )
        sim.entities.add(doomedEnemy)
        sim.entities.add(knight)
        repeat(10) { sim.step(0.05f) }
        assertTrue("Expected fallen soldier to leave CorpseEffect", sim.corpses.any { it.kind == EntityKind.SWORDSMAN })
    }

    private fun rawDeflate(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        deflater.setInput(input)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            if (n > 0) out.write(buf, 0, n)
        }
        deflater.end()
        return out.toByteArray()
    }
}
