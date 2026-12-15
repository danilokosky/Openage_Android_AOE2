package com.openage.android.engine.assets

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Authoritative sprite animation metadata extracted directly from the AoE2:DE
 * `resources/_common/dat/empires2_x2_p1.dat` graphics table.
 */
data class GenieGraphicMeta(
    val filenameStem: String,
    val frameCount: Int,
    val angleCount: Int,
    val frameRate: Float,
    val mirroringMode: Int
)

data class GenieDatSummary(
    val versionString: String,
    val terrainCount: Int,
    val civCount: Int,
    val inflatedBytes: Int,
    val discoveredCivNames: List<String>,
    val graphicsByFilename: Map<String, GenieGraphicMeta> = emptyMap()
) {
    /**
     * Looks up authoritative AoE2:DE graphic metadata for a `.sld` filename or relative path.
     */
    fun findGraphicMeta(sldPathOrName: String): GenieGraphicMeta? {
        val fileName = sldPathOrName.substringAfterLast('/').substringAfterLast('\\')
        val stem = fileName.removeSuffix(".sld").removeSuffix(".SLD").lowercase()
        graphicsByFilename[stem]?.let { return it }
        // AoE2:DE DAT filenames sometimes omit the `_x1` / `_x2` resolution suffix
        val withoutRes = stem.removeSuffix("_x1").removeSuffix("_x2")
        return graphicsByFilename[withoutRes]
    }
}

/**
 * Pure Kotlin reader for the official AoE2:DE Genie database (`resources/_common/dat/empires2_x2_p1.dat`).
 *
 * Inflates the raw DEFLATE stream (`Inflater(true)`) and extracts:
 * 1. Version header, terrain/civ table counts, and canonical civilization names
 * 2. Authoritative `Graphic` animation table (`filename -> frameCount, angleCount, frameRate, mirroringMode`)
 *    so directional `.sld` animations (8, 16, 20, 32 angles + mirrored sheets) play with exact AoE2:DE timing
 *    and never spin across directions.
 */
object GenieDatLoader {

    private const val DE_STRING_MARKER = 0x0A60

    fun loadFromAssetsRoot(assetsRootDir: File): GenieDatSummary? {
        val datFile = File(assetsRootDir, "resources/_common/dat/empires2_x2_p1.dat")
        if (!datFile.isFile || datFile.length() < 64L || datFile.length() > 32 * 1024 * 1024L) {
            return null
        }
        return runCatching {
            parseCompressedDat(datFile.readBytes())
        }.getOrNull()
    }

    fun parseCompressedDat(compressedBytes: ByteArray): GenieDatSummary? {
        val inflated = ScenarioAndRmsLoader.inflateRawDeflate(
            source = compressedBytes,
            offset = 0,
            maxBytes = 28 * 1024 * 1024
        ) ?: return null
        return parseInflatedDat(inflated)
    }

    fun parseInflatedDat(inflated: ByteArray): GenieDatSummary? {
        if (inflated.size < 32) return null
        val versionEnd = (0 until 8).firstOrNull { inflated[it].toInt() == 0 } ?: 8
        val version = String(inflated, 0, versionEnd, Charsets.US_ASCII).trim()
        if (!version.startsWith("VER", ignoreCase = true)) return null

        val buf = ByteBuffer.wrap(inflated).order(ByteOrder.LITTLE_ENDIAN)
        val terrainRestrictions = buf.getShort(8).toInt() and 0xFFFF
        val terrainsUsed = buf.getShort(10).toInt() and 0xFFFF

        // Discover canonical Age of Kings civilization names present in the official DAT
        val knownCivs = listOf(
            "Britons", "Franks", "Goths", "Teutons", "Japanese", "Chinese", "Byzantines",
            "Persians", "Saracens", "Turks", "Vikings", "Mongols", "Celts"
        )
        val asciiScan = String(inflated, 0, minOf(inflated.size, 8 * 1024 * 1024), Charsets.ISO_8859_1)
        val foundCivs = knownCivs.filter { civ -> asciiScan.contains(civ) }

        // Parse exact Graphic animation metadata from the AoE2:DE graphics table.
        // Primary: strict sequential parser following openage's EmpiresDat DE2 layout.
        // Fallback: validated DE2 0x0A60 triple-string graphic record scanner (resilient across DE patches).
        val sequentialGraphics = runCatching { parseGraphicsSequential(inflated) }.getOrNull().orEmpty()
        val graphicsMap = if (sequentialGraphics.size >= 50) {
            sequentialGraphics
        } else {
            val scanned = scanGraphicsByDe2Signature(inflated)
            if (scanned.size > sequentialGraphics.size) scanned else sequentialGraphics
        }

        return GenieDatSummary(
            versionString = version,
            terrainCount = terrainsUsed.coerceAtLeast(terrainRestrictions),
            civCount = foundCivs.size.coerceAtLeast(13),
            inflatedBytes = inflated.size,
            discoveredCivNames = foundCivs,
            graphicsByFilename = graphicsMap
        )
    }

    /**
     * Exact sequential AoE2:DE binary parser walking from offset 0 through:
     * `terrain_restrictions -> player_colors -> sounds -> graphics`.
     */
    internal fun parseGraphicsSequential(data: ByteArray): Map<String, GenieGraphicMeta> {
        val result = HashMap<String, GenieGraphicMeta>(4096)
        var pos = 8 // skip versionstr[8]
        if (pos + 4 > data.size) return result

        val terrainRestrictionCount = u16(data, pos); pos += 2
        val terrainCount = u16(data, pos); pos += 2
        if (terrainRestrictionCount > 1000 || terrainCount > 2000) return result

        // float_ptr_terrain_tables + terrain_pass_graphics_ptrs
        pos += terrainRestrictionCount * 4
        pos += terrainRestrictionCount * 4
        // terrain_restrictions: each has float[terrainCount] + TerrainPassGraphic[terrainCount] (16 bytes each)
        pos += terrainRestrictionCount * terrainCount * 20
        if (pos + 2 > data.size) return result

        // player_colors: 9 x int32 = 36 bytes each
        val playerColorCount = u16(data, pos); pos += 2
        if (playerColorCount > 512) return result
        pos += playerColorCount * 36
        if (pos + 2 > data.size) return result

        // sounds
        val soundCount = u16(data, pos); pos += 2
        if (soundCount > 20000) return result
        for (s in 0 until soundCount) {
            if (pos + 12 > data.size) return result
            // sound_id(2), play_delay(2), file_count(2), cache_time(4), total_probability(2)
            val fileCount = u16(data, pos + 4)
            pos += 12
            if (fileCount > 512) return result
            for (fi in 0 until fileCount) {
                if (pos + 4 > data.size) return result
                val nameLen = u16(data, pos + 2)
                pos += 4 + nameLen + 10 // resource_id(4), probability(2), civ_id(2), icon_set(2)
                if (pos > data.size) return result
            }
        }

        // graphics
        if (pos + 2 > data.size) return result
        val graphicCount = u16(data, pos); pos += 2
        if (graphicCount <= 0 || graphicCount > 65000) return result
        if (pos + graphicCount * 4 > data.size) return result

        val ptrs = IntArray(graphicCount)
        for (i in 0 until graphicCount) {
            ptrs[i] = u32(data, pos)
            pos += 4
        }

        for (i in 0 until graphicCount) {
            if (ptrs[i] == 0) continue
            val parsed = parseSingleDe2Graphic(data, pos) ?: break
            val (meta, nextPos) = parsed
            pos = nextPos
            if (meta != null) {
                registerGraphicMeta(result, meta)
            }
        }
        return result
    }

    /**
     * Parses a single AoE2:DE `Graphic` struct at `startPos`, returning `(metaOrNull, nextOffset)`.
     */
    private fun parseSingleDe2Graphic(data: ByteArray, startPos: Int): Pair<GenieGraphicMeta?, Int>? {
        var pos = startPos
        // 1. name: marker(2), len(2), char[len]
        if (pos + 4 > data.size) return null
        val nameLen = u16(data, pos + 2)
        pos += 4
        if (nameLen > 256 || pos + nameLen > data.size) return null
        pos += nameLen

        // 2. filename: marker(2), len(2), char[len]
        if (pos + 4 > data.size) return null
        val fileLen = u16(data, pos + 2)
        pos += 4
        if (fileLen > 256 || pos + fileLen > data.size) return null
        val filename = String(data, pos, fileLen, Charsets.ISO_8859_1).trim('\u0000', ' ')
        pos += fileLen

        // 3. particle_effect_name: marker(2), len(2), char[len]
        if (pos + 4 > data.size) return null
        val particleLen = u16(data, pos + 2)
        pos += 4
        if (particleLen > 256 || pos + particleLen > data.size) return null
        pos += particleLen

        // Fixed fields after strings:
        // +0:  slp_id (4)
        // +4:  is_loaded (1), old_color_flag (1), layer (1), player_color_force_id (1),
        //      adapt_color (1), transparent_selection (1)
        // +10: coordinates int16[4] (8)
        // +18: delta_count uint16 (2)
        // +20: sound_id int16 (2)
        // +22: wwise_sound_id uint32 (4)
        // +26: attack_sound_used uint8 (1)
        // +27: frame_count uint16 (2)
        // +29: angle_count uint16 (2)
        // +31: speed_adjust float (4)
        // +35: frame_rate float (4)
        // +39: replay_delay float (4)
        // +43: sequence_type int8 (1)
        // +44: graphic_id int16 (2)
        // +46: mirroring_mode int8 (1)
        // +47: editor_flag int8 (1)
        // total = 48 bytes
        if (pos + 48 > data.size) return null
        val deltaCount = u16(data, pos + 18)
        val attackSoundUsed = data[pos + 26].toInt() and 0xFF
        val frameCount = u16(data, pos + 27)
        val angleCount = u16(data, pos + 29)
        val frameRate = f32(data, pos + 35)
        val mirroringMode = data[pos + 46].toInt()
        pos += 48

        if (deltaCount > 512) return null
        pos += deltaCount * 16
        if (attackSoundUsed != 0) {
            // DE2SoundProp: 3 * (delay(2) + sound_id(2) + wwise_sound(4)) = 24 bytes per angle
            pos += angleCount * 24
        }
        if (pos > data.size) return null

        val meta = buildValidatedMeta(filename, frameCount, angleCount, frameRate, mirroringMode)
        return Pair(meta, pos)
    }

    /**
     * Patch-resilient fallback scanner: locates AoE2:DE `Graphic` records directly by their
     * unmistakable triple-0x0A60 debug string header (`name`, `filename`, `particle_effect_name`)
     * followed by validated `frame_count`, `angle_count`, and `frame_rate` fields.
     */
    internal fun scanGraphicsByDe2Signature(data: ByteArray): Map<String, GenieGraphicMeta> {
        val result = HashMap<String, GenieGraphicMeta>(4096)
        val limit = data.size - 64
        var i = 16
        while (i < limit) {
            // Look for filename debug marker 0x0A60 (little-endian: 0x60, 0x0A)
            if (data[i] == 0x60.toByte() && data[i + 1] == 0x0A.toByte()) {
                val fileLen = u16(data, i + 2)
                if (fileLen in 6..96 && i + 4 + fileLen + 52 <= data.size) {
                    val afterFile = i + 4 + fileLen
                    // Must be immediately followed by particle_effect_name marker 0x0A60
                    if (data[afterFile] == 0x60.toByte() && data[afterFile + 1] == 0x0A.toByte()) {
                        val particleLen = u16(data, afterFile + 2)
                        val fixedStart = afterFile + 4 + particleLen
                        if (particleLen <= 128 && fixedStart + 48 <= data.size && isLikelyGraphicFilename(data, i + 4, fileLen)) {
                            val filename = String(data, i + 4, fileLen, Charsets.ISO_8859_1)
                            val frameCount = u16(data, fixedStart + 27)
                            val angleCount = u16(data, fixedStart + 29)
                            val frameRate = f32(data, fixedStart + 35)
                            val mirroringMode = data[fixedStart + 46].toInt()
                            val meta = buildValidatedMeta(filename, frameCount, angleCount, frameRate, mirroringMode)
                            if (meta != null) {
                                registerGraphicMeta(result, meta)
                                i = fixedStart + 48
                                continue
                            }
                        }
                    }
                }
            }
            i++
        }
        return result
    }

    private fun isLikelyGraphicFilename(data: ByteArray, offset: Int, len: Int): Boolean {
        if (len < 6) return false
        val c0 = data[offset].toInt() and 0xFF
        val c1 = data[offset + 1].toInt() and 0xFF
        // Standard AoE2:DE sprite prefixes: u_, b_, n_, a_, p_, e_, x_
        val validPrefix = (c1 == '_'.code) && (
            c0 == 'u'.code || c0 == 'b'.code || c0 == 'n'.code ||
                c0 == 'a'.code || c0 == 'p'.code || c0 == 'e'.code ||
                c0 == 'U'.code || c0 == 'B'.code || c0 == 'N'.code ||
                c0 == 'A'.code || c0 == 'P'.code
            )
        if (!validPrefix) return false
        for (k in 0 until len) {
            val ch = data[offset + k].toInt() and 0xFF
            val ok = (ch in 'a'.code..'z'.code) ||
                (ch in 'A'.code..'Z'.code) ||
                (ch in '0'.code..'9'.code) ||
                ch == '_'.code || ch == '-'.code || ch == '.'.code
            if (!ok) return false
        }
        return true
    }

    private fun buildValidatedMeta(
        filename: String,
        frameCount: Int,
        angleCount: Int,
        frameRate: Float,
        mirroringMode: Int
    ): GenieGraphicMeta? {
        if (filename.length < 3) return null
        if (frameCount <= 0 || frameCount > 512) return null
        if (angleCount <= 0 || angleCount > 64) return null
        if (frameRate.isNaN() || frameRate.isInfinite() || frameRate < 0f || frameRate > 60f) return null
        if (mirroringMode < 0 || mirroringMode > 32) return null

        val stem = filename.removeSuffix(".sld").removeSuffix(".SLD").lowercase()
        return GenieGraphicMeta(
            filenameStem = stem,
            frameCount = frameCount,
            angleCount = angleCount,
            frameRate = if (frameRate in 0.005f..2.0f) frameRate else 0.05f,
            mirroringMode = mirroringMode
        )
    }

    private fun registerGraphicMeta(map: MutableMap<String, GenieGraphicMeta>, meta: GenieGraphicMeta) {
        map.putIfAbsent(meta.filenameStem, meta)
        val withoutRes = meta.filenameStem.removeSuffix("_x1").removeSuffix("_x2")
        if (withoutRes != meta.filenameStem) {
            map.putIfAbsent(withoutRes, meta)
        }
    }

    private fun u16(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)

    private fun u32(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)

    private fun f32(data: ByteArray, offset: Int): Float =
        java.lang.Float.intBitsToFloat(u32(data, offset))
}
