package com.openage.android.engine.assets

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class GenieDatSummary(
    val versionString: String,
    val terrainCount: Int,
    val civCount: Int,
    val inflatedBytes: Int,
    val discoveredCivNames: List<String>
)

/**
 * Pure Kotlin reader for the official AoE2:DE Genie database (`resources/_common/dat/empires2_x2_p1.dat`).
 * Inflates the raw DEFLATE stream (`Inflater(true)`) and inspects version header, terrain/civ table
 * metadata, and official civilization names directly from the installed pack.
 */
object GenieDatLoader {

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
            maxBytes = 24 * 1024 * 1024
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

        return GenieDatSummary(
            versionString = version,
            terrainCount = terrainsUsed.coerceAtLeast(terrainRestrictions),
            civCount = foundCivs.size.coerceAtLeast(13),
            inflatedBytes = inflated.size,
            discoveredCivNames = foundCivs
        )
    }
}
