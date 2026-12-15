package com.openage.android.engine.assets

import com.openage.android.engine.gamestate.MapBiome
import com.openage.android.engine.gamestate.TerrainType
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater

/**
 * Decoded terrain grid extracted from an official Genie `.aoe2scenario` / `.scx` binary file
 * (either standalone or embedded inside `cam2.aoe2campaign`..`cam5.aoe2campaign`).
 */
data class ParsedScenarioMap(
    val version: String,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val targetSize: Int,
    val terrains: Array<TerrainType>,
    val elevations: FloatArray,
    val dominantBiome: MapBiome
)

/**
 * Parsed metadata and terrain/object rules from an official AoE2:DE `.rms` Random Map Script
 * inside `resources/_common/drs/gamedata_x2/` (`.rms` files).
 */
data class RmsMapSpec(
    val fileName: String,
    val displayName: String,
    val baseTerrain: String,
    val biome: MapBiome,
    val hasWater: Boolean,
    val hasForest: Boolean,
    val hasElevatedHills: Boolean,
    val hasWalls: Boolean,
    val hasBoar: Boolean
)

data class CampaignScenarioEntry(
    val index: Int,
    val name: String,
    val fileName: String,
    val offset: Int,
    val size: Int
)

/**
 * Pure Kotlin binary loader for official AoE2:DE `.aoe2campaign`, `.aoe2scenario`, `.scx`,
 * and `.rms` Random Map Scripts from the installed asset pack.
 */
object ScenarioAndRmsLoader {

    /**
     * Reads the embedded scenario index table from an unencrypted `.aoe2campaign` archive.
     */
    fun listCampaignScenarios(campaignFile: File): List<CampaignScenarioEntry> {
        if (!campaignFile.isFile || !campaignFile.name.endsWith(".aoe2campaign", ignoreCase = true)) {
            return emptyList()
        }
        return runCatching {
            val headerLen = minOf(campaignFile.length(), 65536L).toInt()
            val bytes = ByteArray(headerLen)
            RandomAccessFile(campaignFile, "r").use { it.readFully(bytes) }
            parseCampaignScenarioEntries(bytes)
        }.getOrDefault(emptyList())
    }

    fun parseCampaignScenarioEntries(bytes: ByteArray): List<CampaignScenarioEntry> {
        if (bytes.size < 264) return emptyList()
        val version = String(bytes, 0, 4, Charsets.US_ASCII)
        if (!version.startsWith("1.") && !version.startsWith("2.")) return emptyList()

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val count = buf.getInt(260).coerceIn(0, 64)
        val entries = ArrayList<CampaignScenarioEntry>(count)
        var cursor = 264

        for (i in 0 until count) {
            if (cursor + 518 > bytes.size) break
            val size = buf.getInt(cursor)
            val offset = buf.getInt(cursor + 4)
            cursor += 8

            val sEnd = (cursor until (cursor + 255)).firstOrNull { bytes[it].toInt() == 0 } ?: (cursor + 255)
            val name = String(bytes, cursor, sEnd - cursor, Charsets.UTF_8).trim()
            cursor += 255

            val fEnd = (cursor until (cursor + 255)).firstOrNull { bytes[it].toInt() == 0 } ?: (cursor + 255)
            val fileName = String(bytes, cursor, fEnd - cursor, Charsets.UTF_8).trim()
            cursor += 255

            if (size > 64 && offset >= 264) {
                entries.add(CampaignScenarioEntry(i, name, fileName, offset, size))
            }
        }
        return entries
    }

    /**
     * Extracts and parses a real `.aoe2scenario` map embedded inside a `.aoe2campaign` archive.
     */
    fun loadScenarioMapFromCampaign(
        assetsRootDir: File,
        campaignArchiveRelPath: String,
        missionZeroBasedIndex: Int,
        targetSize: Int = 48
    ): ParsedScenarioMap? {
        val archiveFile = File(assetsRootDir, campaignArchiveRelPath)
        val entries = listCampaignScenarios(archiveFile)
        val entry = entries.getOrNull(missionZeroBasedIndex) ?: return null
        if (entry.size > 12 * 1024 * 1024 || entry.offset.toLong() + entry.size > archiveFile.length()) {
            return null
        }

        return runCatching {
            val rawScenario = ByteArray(entry.size)
            RandomAccessFile(archiveFile, "r").use { raf ->
                raf.seek(entry.offset.toLong())
                raf.readFully(rawScenario)
            }
            parseScenarioBinary(rawScenario, targetSize)
        }.getOrNull()
    }

    /**
     * Parses a standalone `.aoe2scenario` or `.scx` file on disk.
     */
    fun loadScenarioFile(file: File, targetSize: Int = 48): ParsedScenarioMap? {
        if (!file.isFile || file.length() < 32L || file.length() > 16 * 1024 * 1024L) return null
        return runCatching { parseScenarioBinary(file.readBytes(), targetSize) }.getOrNull()
    }

    /**
     * Inflates a Genie `.aoe2scenario` / `.scx` binary and extracts its real map dimensions,
     * Genie terrain IDs, and elevation grid, resampling cleanly onto `targetSize x targetSize`.
     */
    fun parseScenarioBinary(rawBytes: ByteArray, targetSize: Int = 48): ParsedScenarioMap? {
        if (rawBytes.size < 24) return null
        val version = String(rawBytes, 0, 4, Charsets.US_ASCII)
        if (!version[0].isDigit() || version[1] != '.') return null

        val buf = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN)
        val headerLength = buf.getInt(4)
        val compressedStart = 8 + headerLength
        if (headerLength < 0 || compressedStart >= rawBytes.size - 8) return null

        val inflated = inflateRawDeflate(rawBytes, compressedStart, maxBytes = 12 * 1024 * 1024)
            ?: return null

        val extracted = locateTerrainGrid(inflated) ?: return null
        val srcW = extracted.width
        val srcH = extracted.height

        // Resample source scenario map (typically 72..240) to playable grid while preserving terrain structure
        val outTerrains = Array(targetSize * targetSize) { TerrainType.GRASS }
        val outElevations = FloatArray(targetSize * targetSize)
        var desertCount = 0
        var waterCount = 0
        var snowOrRockCount = 0

        for (ty in 0 until targetSize) {
            val sy = ((ty.toFloat() / targetSize) * srcH).toInt().coerceIn(0, srcH - 1)
            for (tx in 0 until targetSize) {
                val sx = ((tx.toFloat() / targetSize) * srcW).toInt().coerceIn(0, srcW - 1)
                val srcIdx = sy * srcW + sx
                val genieId = extracted.terrainIds[srcIdx]
                val mapped = mapGenieTerrainId(genieId)
                outTerrains[ty * targetSize + tx] = mapped
                val rawElev = extracted.elevations[srcIdx].coerceIn(0, 7)
                outElevations[ty * targetSize + tx] = (rawElev * 0.35f).coerceIn(0f, 1.9f)

                if (genieId == 14 || genieId == 6 || genieId == 11 || genieId == 41 || genieId == 42) desertCount++
                if (mapped == TerrainType.WATER) waterCount++
                if (genieId == 32 || genieId == 33 || genieId == 34 || genieId == 40) snowOrRockCount++
            }
        }

        val total = (targetSize * targetSize).toFloat()
        val biome = when {
            desertCount / total > 0.38f -> MapBiome.DESERT_OASIS
            snowOrRockCount / total > 0.20f -> MapBiome.ALPINE_VALLEY
            waterCount / total > 0.14f -> MapBiome.RIVER_FORTRESS
            else -> MapBiome.HIGHLANDS
        }

        return ParsedScenarioMap(
            version = version,
            sourceWidth = srcW,
            sourceHeight = srcH,
            targetSize = targetSize,
            terrains = outTerrains,
            elevations = outElevations,
            dominantBiome = biome
        )
    }

    /**
     * Lists and parses official `.rms` Random Map Scripts inside `resources/_common/drs/gamedata_x2/`.
     */
    fun discoverOfficialRmsMaps(assetsRootDir: File): List<RmsMapSpec> {
        val rmsDir = File(assetsRootDir, "resources/_common/drs/gamedata_x2")
        if (!rmsDir.isDirectory) return emptyList()
        val priorityOrder = listOf(
            "Arabia.rms",
            "Black_Forest.rms",
            "Highland.rms",
            "Arena.rms",
            "Oasis.rms",
            "Rivers.rms",
            "Gold_Rush.rms",
            "Steppe.rms",
            "Coastal.rms",
            "Baltic.rms",
            "Alpine_Lakes.rms",
            "Arabian Desert.rms"
        )
        val files = rmsDir.listFiles { f -> f.isFile && f.extension.equals("rms", ignoreCase = true) }
            ?.sortedWith(
                compareBy<File>(
                    { f ->
                        val idx = priorityOrder.indexOfFirst { it.equals(f.name, ignoreCase = true) }
                        if (idx >= 0) idx else Int.MAX_VALUE
                    },
                    { it.name.lowercase() }
                )
            )
            ?: return emptyList()

        return files.take(24).mapNotNull { file ->
            runCatching { parseRmsText(file.name, file.readText(Charsets.UTF_8)) }.getOrNull()
        }
    }

    fun parseRmsText(fileName: String, content: String): RmsMapSpec {
        val upper = content.uppercase()
        val baseRegex = Regex("""BASE_TERRAIN\s+([A-Z0-9_]+)""")
        val baseTerrain = baseRegex.find(upper)?.groupValues?.getOrNull(1) ?: "GRASS"
        val hasWater = upper.contains("WATER") || upper.contains("RIVER") || upper.contains("SHALLOW") || upper.contains("OASIS")
        val hasForest = upper.contains("FOREST") || upper.contains("PINE") || upper.contains("PALM")
        val hasHills = upper.contains("CREATE_ELEVATION")
        val hasWalls = upper.contains("STONE_WALL") || upper.contains("PALISADE_WALL") || fileName.contains("Arena", ignoreCase = true)
        val hasBoar = upper.contains("BOAR") || upper.contains("JAVELINA") || upper.contains("ELEPHANT")

        val biome = when {
            baseTerrain.contains("DESERT") || baseTerrain.contains("DIRT") || fileName.contains("Arabia", ignoreCase = true) || fileName.contains("Oasis", ignoreCase = true) ->
                MapBiome.DESERT_OASIS
            baseTerrain.contains("SNOW") || baseTerrain.contains("ICE") || fileName.contains("Alpine", ignoreCase = true) || fileName.contains("Black_Forest", ignoreCase = true) ->
                MapBiome.ALPINE_VALLEY
            fileName.contains("Steppe", ignoreCase = true) || baseTerrain.contains("SAVANNAH") ->
                MapBiome.STEPPES
            fileName.contains("River", ignoreCase = true) || fileName.contains("Coastal", ignoreCase = true) || fileName.contains("Baltic", ignoreCase = true) ->
                MapBiome.RIVER_FORTRESS
            else -> MapBiome.HIGHLANDS
        }

        val cleanName = fileName.removeSuffix(".rms").replace('_', ' ')
        return RmsMapSpec(
            fileName = fileName,
            displayName = cleanName,
            baseTerrain = baseTerrain,
            biome = biome,
            hasWater = hasWater,
            hasForest = hasForest,
            hasElevatedHills = hasHills,
            hasWalls = hasWalls,
            hasBoar = hasBoar
        )
    }

    private class RawTerrainGrid(
        val width: Int,
        val height: Int,
        val terrainIds: IntArray,
        val elevations: IntArray
    )

    /**
     * Locates the Genie scenario map block inside the decompressed scenario payload.
     * Supports both classic 3-byte tiles (`terrain:u8, elev:u8, unused:u8`) and AoE2:DE
     * extended tiles (`terrain:u8, elev:u8, unused:u8, layer:i16, ...` — 5 or 7 bytes per tile).
     */
    private fun locateTerrainGrid(data: ByteArray): RawTerrainGrid? {
        if (data.size < 256) return null
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val validMapDims = setOf(48, 60, 72, 84, 96, 108, 120, 144, 168, 200, 220, 240, 256)

        // Scan 4-byte aligned offsets for (width == height) followed by plausible Genie tile bytes
        val scanLimit = (data.size - 24).coerceAtMost(2_500_000)
        var offset = 0
        while (offset <= scanLimit) {
            val w = buf.getInt(offset)
            val h = buf.getInt(offset + 4)
            if (w == h && w in validMapDims) {
                val tileCount = w * h
                // Try DE 7-byte, DE 5-byte, and Classic 3-byte tile strides
                for (stride in intArrayOf(3, 5, 7)) {
                    val gridStart = offset + 8
                    val gridBytes = tileCount * stride
                    if (gridStart + gridBytes > data.size) continue

                    if (looksLikeValidTerrainGrid(data, gridStart, tileCount, stride)) {
                        val terrains = IntArray(tileCount)
                        val elevs = IntArray(tileCount)
                        var p = gridStart
                        for (i in 0 until tileCount) {
                            terrains[i] = data[p].toInt() and 0xFF
                            elevs[i] = data[p + 1].toInt() and 0xFF
                            p += stride
                        }
                        return RawTerrainGrid(w, h, terrains, elevs)
                    }
                }
            }
            offset += 1
        }
        return null
    }

    private fun looksLikeValidTerrainGrid(
        data: ByteArray,
        start: Int,
        tileCount: Int,
        stride: Int
    ): Boolean {
        val sampleCount = minOf(tileCount, 256)
        val step = (tileCount / sampleCount).coerceAtLeast(1)
        var validTiles = 0
        var distinctTerrains = HashSet<Int>()
        for (s in 0 until sampleCount) {
            val idx = s * step
            val p = start + idx * stride
            val terrainId = data[p].toInt() and 0xFF
            val elev = data[p + 1].toInt() and 0xFF
            val unused = data[p + 2].toInt() and 0xFF
            if (terrainId <= 115 && elev <= 16 && unused == 0) {
                validTiles++
                distinctTerrains.add(terrainId)
            }
        }
        return validTiles >= (sampleCount * 0.92f).toInt() && distinctTerrains.size in 1..24
    }

    private fun mapGenieTerrainId(id: Int): TerrainType = when (id) {
        1, 22, 23, 57, 58, 59, 95, 96 -> TerrainType.WATER
        4, 54 -> TerrainType.SHALLOWS
        2, 37, 51, 52, 53, 79, 80, 107 -> TerrainType.SAND
        24, 25, 38, 39, 43, 75, 78 -> TerrainType.ROAD
        3, 6, 11, 14, 41, 42, 46, 76 -> TerrainType.DIRT
        5, 9, 10, 12, 13, 17, 18, 19, 20, 21, 32, 34, 48, 49, 50, 71, 88, 89 -> TerrainType.MEADOW
        else -> TerrainType.GRASS
    }

    fun inflateRawDeflate(source: ByteArray, offset: Int, maxBytes: Int): ByteArray? {
        if (offset < 0 || offset >= source.size) return null
        return runCatching {
            val inflater = Inflater(true)
            try {
                inflater.setInput(source, offset, source.size - offset)
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16384)
                while (!inflater.finished() && out.size() < maxBytes) {
                    val n = inflater.inflate(buf)
                    if (n > 0) {
                        out.write(buf, 0, n)
                    } else if (inflater.needsInput() || inflater.needsDictionary()) {
                        break
                    }
                }
                val result = out.toByteArray()
                if (result.size > 32) result else null
            } finally {
                inflater.end()
            }
        }.getOrNull()
    }
}
