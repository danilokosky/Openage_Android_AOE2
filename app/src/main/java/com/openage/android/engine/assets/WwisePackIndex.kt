package com.openage.android.engine.assets

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class WwisePackSummary(
    val packCount: Int,
    val soundbankCount: Int,
    val streamCount: Int,
    val pcmPlayableCount: Int
)

data class WwiseStreamEntry(
    val packFile: File,
    val id: Long,
    val offset: Long,
    val size: Int,
    val languageId: Int
)

/**
 * Pure Kotlin Wwise AKPK (.pck) archive parser and indexer for AoE2:DE `wwise/` audio packs.
 * Indexes soundbanks and `.wem` audio streams and extracts standard RIFF/PCM streams when available
 * without failing on Wwise-Vorbis proprietary streams.
 */
class WwisePackIndex {
    private val streams = ArrayList<WwiseStreamEntry>()
    private var indexedPacks = 0
    private var indexedSoundbanks = 0
    private var pcmCount = 0

    val summary: WwisePackSummary
        get() = WwisePackSummary(
            packCount = indexedPacks,
            soundbankCount = indexedSoundbanks,
            streamCount = streams.size,
            pcmPlayableCount = pcmCount
        )

    fun clear() {
        streams.clear()
        indexedPacks = 0
        indexedSoundbanks = 0
        pcmCount = 0
    }

    fun scanAssetsRoot(assetsRootDir: File): WwisePackSummary {
        clear()
        val wwiseDir = File(assetsRootDir, "wwise")
        if (!wwiseDir.isDirectory) return summary

        val packs = wwiseDir.walkTopDown()
            .filter { it.isFile && it.extension.equals("pck", ignoreCase = true) }
            .sortedBy { it.path }
            .toList()

        for (pack in packs) {
            runCatching { parsePackFile(pack) }
        }
        return summary
    }

    fun parsePackHeader(bytes: ByteArray, packFile: File = File("memory.pck")): WwisePackSummary {
        if (bytes.size < 28) return summary
        if (bytes[0] != 'A'.code.toByte() ||
            bytes[1] != 'K'.code.toByte() ||
            bytes[2] != 'P'.code.toByte() ||
            bytes[3] != 'K'.code.toByte()
        ) {
            return summary
        }

        val leCheck = ByteBuffer.wrap(bytes, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int
        val order = if (leCheck == 1) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        val buf = ByteBuffer.wrap(bytes).order(order)

        val headerSize = buf.getInt(4)
        val langMapSize = buf.getInt(12)
        val bankTableSize = buf.getInt(16)
        val streamTableSize = buf.getInt(20)

        if (headerSize <= 0 || langMapSize < 0 || bankTableSize < 0 || streamTableSize < 0) {
            return summary
        }

        indexedPacks++

        val bankTableStart = 28 + langMapSize
        if (bankTableStart + 4 <= bytes.size && bankTableSize >= 4) {
            val bankCount = buf.getInt(bankTableStart).coerceIn(0, 200_000)
            indexedSoundbanks += bankCount
        }

        val streamTableStart = bankTableStart + bankTableSize
        if (streamTableStart + 4 <= bytes.size && streamTableSize >= 4) {
            val streamCount = buf.getInt(streamTableStart).coerceIn(0, 500_000)
            var cursor = streamTableStart + 4
            for (i in 0 until streamCount) {
                if (cursor + 20 > bytes.size) break
                val id = buf.getInt(cursor).toLong() and 0xFFFFFFFFL
                val blockAlign = buf.getInt(cursor + 4).coerceAtLeast(1)
                val fileSize = buf.getInt(cursor + 8).coerceAtLeast(0)
                val offsetBlocks = buf.getInt(cursor + 12).toLong() and 0xFFFFFFFFL
                val langId = buf.getInt(cursor + 16)
                cursor += 20

                val byteOffset = offsetBlocks * blockAlign.toLong()
                if (fileSize > 0 && byteOffset >= 0L) {
                    streams.add(
                        WwiseStreamEntry(
                            packFile = packFile,
                            id = id,
                            offset = byteOffset,
                            size = fileSize,
                            languageId = langId
                        )
                    )
                }
            }
        }
        return summary
    }

    /**
     * Attempts to read a RIFF PCM 16-bit WAV payload from a Wwise stream entry if present.
     * Returns null for Wwise-Vorbis (`0xFFFF`) or unsupported codec tags so caller falls back cleanly.
     */
    fun readPcmWavIfSupported(entry: WwiseStreamEntry): ByteArray? {
        if (!entry.packFile.isFile || entry.size < 44 || entry.size > 4 * 1024 * 1024) return null
        return runCatching {
            RandomAccessFile(entry.packFile, "r").use { raf ->
                if (entry.offset + entry.size > raf.length()) return null
                val header = ByteArray(44)
                raf.seek(entry.offset)
                raf.readFully(header)
                // Check RIFF....WAVE and PCM formatTag == 1
                if (header[0] != 'R'.code.toByte() || header[1] != 'I'.code.toByte() ||
                    header[2] != 'F'.code.toByte() || header[3] != 'F'.code.toByte() ||
                    header[8] != 'W'.code.toByte() || header[9] != 'A'.code.toByte() ||
                    header[10] != 'V'.code.toByte() || header[11] != 'E'.code.toByte()
                ) {
                    return null
                }
                val formatTag = (header[20].toInt() and 0xFF) or ((header[21].toInt() and 0xFF) shl 8)
                if (formatTag != 1) return null

                val full = ByteArray(entry.size)
                raf.seek(entry.offset)
                raf.readFully(full)
                full
            }
        }.getOrNull()
    }

    private fun parsePackFile(packFile: File) {
        if (packFile.length() < 28L) return
        RandomAccessFile(packFile, "r").use { raf ->
            val prefix = ByteArray(28)
            raf.readFully(prefix)
            if (prefix[0] != 'A'.code.toByte() ||
                prefix[1] != 'K'.code.toByte() ||
                prefix[2] != 'P'.code.toByte() ||
                prefix[3] != 'K'.code.toByte()
            ) {
                return
            }
            val leCheck = ByteBuffer.wrap(prefix, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val order = if (leCheck == 1) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
            val buf = ByteBuffer.wrap(prefix).order(order)
            val totalHeaderBytes = (8 + buf.getInt(4)).coerceAtMost(8 * 1024 * 1024)
            if (totalHeaderBytes < 28 || totalHeaderBytes > raf.length()) return

            val headerBytes = ByteArray(totalHeaderBytes)
            raf.seek(0L)
            raf.readFully(headerBytes)
            parsePackHeader(headerBytes, packFile)
        }
    }
}
