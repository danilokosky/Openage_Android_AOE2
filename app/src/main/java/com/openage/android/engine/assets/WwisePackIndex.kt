package com.openage.android.engine.assets

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class WwisePackSummary(
    val packCount: Int,
    val soundbankCount: Int,
    val streamCount: Int,
    val pcmPlayableCount: Int,
    val opusPlayableCount: Int = 0
)

data class WwiseStreamEntry(
    val packFile: File,
    val id: Long,
    val offset: Long,
    val size: Int,
    val languageId: Int
)

enum class DecodedAudioFormat {
    WAV_PCM,
    OGG_OPUS
}

data class DecodedWwiseAudio(
    val streamId: Long,
    val format: DecodedAudioFormat,
    val bytes: ByteArray,
    val sampleRate: Int,
    val channels: Int
)

/**
 * Pure Kotlin Wwise AKPK (`.pck`) archive parser, SoundBank (`BKHD`/`DIDX`/`DATA`) scanner,
 * and `.wem` audio decoder supporting:
 * - Standard PCM (`0x0001`) WAV
 * - Wwise / IMA ADPCM (`0x0011`, `0x8311`, `0xFFFE`) decoded to standard 16-bit PCM WAV
 * - Wwise Opus (`0x3039`, `0x3040`, `0x3041`) remuxed into standard Ogg Opus playable natively on Android
 */
class WwisePackIndex {
    private val streams = ArrayList<WwiseStreamEntry>()
    private val bankEntries = ArrayList<WwiseStreamEntry>()
    private var indexedPacks = 0
    private var indexedSoundbanks = 0
    private var pcmCount = 0
    private var opusCount = 0

    val summary: WwisePackSummary
        get() = WwisePackSummary(
            packCount = indexedPacks,
            soundbankCount = indexedSoundbanks,
            streamCount = streams.size,
            pcmPlayableCount = pcmCount,
            opusPlayableCount = opusCount
        )

    fun allStreams(): List<WwiseStreamEntry> = streams.toList()
    fun allSoundbanks(): List<WwiseStreamEntry> = bankEntries.toList()

    fun clear() {
        streams.clear()
        bankEntries.clear()
        indexedPacks = 0
        indexedSoundbanks = 0
        pcmCount = 0
        opusCount = 0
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
            var bCursor = bankTableStart + 4
            for (i in 0 until bankCount) {
                if (bCursor + 20 > bytes.size) break
                val id = buf.getInt(bCursor).toLong() and 0xFFFFFFFFL
                val blockAlign = buf.getInt(bCursor + 4).coerceAtLeast(1)
                val fileSize = buf.getInt(bCursor + 8).coerceAtLeast(0)
                val offsetBlocks = buf.getInt(bCursor + 12).toLong() and 0xFFFFFFFFL
                val langId = buf.getInt(bCursor + 16)
                bCursor += 20
                val byteOffset = offsetBlocks * blockAlign.toLong()
                if (fileSize > 64 && byteOffset >= 0L) {
                    bankEntries.add(WwiseStreamEntry(packFile, id, byteOffset, fileSize, langId))
                }
            }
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
     * Scans indexed `.pck` streams & soundbanks and decodes playable `.wem` clips (PCM, ADPCM, Opus)
     * up to the requested limits for real in-game SFX & music playback.
     */
    fun extractPlayableAudioClips(
        maxSfx: Int = 14,
        maxMusic: Int = 3
    ): Pair<List<DecodedWwiseAudio>, List<DecodedWwiseAudio>> {
        val sfxClips = ArrayList<DecodedWwiseAudio>()
        val musicClips = ArrayList<DecodedWwiseAudio>()

        // 1. Scan direct streams (prioritize short SFX + longer ambient/music streams)
        val sampledStreams = streams.take(400)
        for (entry in sampledStreams) {
            if (sfxClips.size >= maxSfx && musicClips.size >= maxMusic) break
            val isMusicCandidate = entry.size in 140_000..6_000_000
            val isSfxCandidate = entry.size in 1_500..139_999
            if (isMusicCandidate && musicClips.size >= maxMusic) continue
            if (isSfxCandidate && sfxClips.size >= maxSfx) continue
            if (!isMusicCandidate && !isSfxCandidate) continue

            val raw = readEntryBytes(entry) ?: continue
            val decoded = decodeWemBytes(entry.id, raw) ?: continue
            if (isMusicCandidate) {
                musicClips.add(decoded)
            } else {
                sfxClips.add(decoded)
            }
        }

        // 2. Scan embedded DIDX/DATA `.wem` files inside SoundBanks if more SFX are needed
        if (sfxClips.size < maxSfx) {
            for (bank in bankEntries.take(24)) {
                if (sfxClips.size >= maxSfx) break
                if (bank.size > 10 * 1024 * 1024) continue
                val bankBytes = readEntryBytes(bank) ?: continue
                val embedded = extractEmbeddedWemsFromBank(bankBytes, maxCount = maxSfx - sfxClips.size)
                for ((wemId, wemBytes) in embedded) {
                    if (sfxClips.size >= maxSfx) break
                    val decoded = decodeWemBytes(wemId, wemBytes) ?: continue
                    sfxClips.add(decoded)
                }
            }
        }

        return sfxClips to musicClips
    }

    /**
     * Decodes a raw `.wem` RIFF WAVE buffer into Android-playable WAV PCM or Ogg Opus.
     */
    fun decodeWemBytes(streamId: Long, raw: ByteArray): DecodedWwiseAudio? {
        if (raw.size < 44) return null
        if (raw[0] != 'R'.code.toByte() || raw[1] != 'I'.code.toByte() ||
            raw[2] != 'F'.code.toByte() || raw[3] != 'F'.code.toByte() ||
            raw[8] != 'W'.code.toByte() || raw[9] != 'A'.code.toByte() ||
            raw[10] != 'V'.code.toByte() || raw[11] != 'E'.code.toByte()
        ) {
            return null
        }

        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var formatTag = -1
        var channels = 1
        var sampleRate = 44100
        var blockAlign = 0
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        while (pos + 8 <= raw.size) {
            val tag = String(raw, pos, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(pos + 4).coerceAtLeast(0)
            val chunkDataStart = pos + 8
            if (chunkDataStart + chunkSize > raw.size) break

            when (tag) {
                "fmt " -> if (chunkSize >= 16) {
                    formatTag = buf.getShort(chunkDataStart).toInt() and 0xFFFF
                    channels = (buf.getShort(chunkDataStart + 2).toInt() and 0xFFFF).coerceIn(1, 2)
                    sampleRate = buf.getInt(chunkDataStart + 4).coerceIn(8000, 96000)
                    blockAlign = buf.getShort(chunkDataStart + 12).toInt() and 0xFFFF
                    bitsPerSample = buf.getShort(chunkDataStart + 14).toInt() and 0xFFFF
                }
                "data" -> {
                    dataOffset = chunkDataStart
                    dataSize = chunkSize
                }
            }
            pos = chunkDataStart + chunkSize + (chunkSize and 1)
        }

        if (dataOffset < 0 || dataSize <= 0) return null

        return when (formatTag) {
            // Standard PCM WAV
            0x0001 -> {
                pcmCount++
                val wav = buildStandardPcmWav(
                    pcmData = raw.copyOfRange(dataOffset, dataOffset + dataSize),
                    sampleRate = sampleRate,
                    channels = channels,
                    bitsPerSample = bitsPerSample.coerceIn(8, 16)
                )
                DecodedWwiseAudio(streamId, DecodedAudioFormat.WAV_PCM, wav, sampleRate, channels)
            }

            // IMA ADPCM / Wwise ADPCM
            0x0011, 0x8311, 0xFFFE -> {
                val pcm = decodeImaAdpcm(raw, dataOffset, dataSize, channels, blockAlign)
                if (pcm.isNotEmpty()) {
                    pcmCount++
                    val wav = buildStandardPcmWav(pcm, sampleRate, channels, 16)
                    DecodedWwiseAudio(streamId, DecodedAudioFormat.WAV_PCM, wav, sampleRate, channels)
                } else {
                    null
                }
            }

            // Wwise Opus -> remux into standard Ogg Opus container
            0x3039, 0x3040, 0x3041 -> {
                val oggOpus = remuxWwiseOpusToOgg(raw, dataOffset, dataSize, channels, sampleRate)
                if (oggOpus != null) {
                    opusCount++
                    DecodedWwiseAudio(streamId, DecodedAudioFormat.OGG_OPUS, oggOpus, 48000, channels)
                } else {
                    null
                }
            }

            else -> null
        }
    }

    fun readPcmWavIfSupported(entry: WwiseStreamEntry): ByteArray? {
        val raw = readEntryBytes(entry) ?: return null
        val decoded = decodeWemBytes(entry.id, raw) ?: return null
        return if (decoded.format == DecodedAudioFormat.WAV_PCM) decoded.bytes else null
    }

    private fun readEntryBytes(entry: WwiseStreamEntry): ByteArray? {
        if (!entry.packFile.isFile || entry.size < 44 || entry.size > 10 * 1024 * 1024) return null
        return runCatching {
            RandomAccessFile(entry.packFile, "r").use { raf ->
                if (entry.offset + entry.size > raf.length()) return null
                val bytes = ByteArray(entry.size)
                raf.seek(entry.offset)
                raf.readFully(bytes)
                bytes
            }
        }.getOrNull()
    }

    private fun extractEmbeddedWemsFromBank(bank: ByteArray, maxCount: Int): List<Pair<Long, ByteArray>> {
        if (bank.size < 32) return emptyList()
        if (bank[0] != 'B'.code.toByte() || bank[1] != 'K'.code.toByte() ||
            bank[2] != 'H'.code.toByte() || bank[3] != 'D'.code.toByte()
        ) {
            return emptyList()
        }
        val buf = ByteBuffer.wrap(bank).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 0
        val entries = ArrayList<Triple<Long, Int, Int>>()
        var dataSectionStart = -1

        while (pos + 8 <= bank.size) {
            val tag = String(bank, pos, 4, Charsets.US_ASCII)
            val len = buf.getInt(pos + 4).coerceAtLeast(0)
            val bodyStart = pos + 8
            if (bodyStart + len > bank.size) break
            when (tag) {
                "DIDX" -> {
                    var c = bodyStart
                    while (c + 12 <= bodyStart + len) {
                        val id = buf.getInt(c).toLong() and 0xFFFFFFFFL
                        val relOff = buf.getInt(c + 4)
                        val sz = buf.getInt(c + 8)
                        if (relOff >= 0 && sz > 44) {
                            entries.add(Triple(id, relOff, sz))
                        }
                        c += 12
                    }
                }
                "DATA" -> {
                    dataSectionStart = bodyStart
                }
            }
            pos = bodyStart + len
        }

        if (dataSectionStart < 0 || entries.isEmpty()) return emptyList()
        val out = ArrayList<Pair<Long, ByteArray>>()
        for ((id, relOff, sz) in entries) {
            if (out.size >= maxCount) break
            val absStart = dataSectionStart + relOff
            if (absStart + sz <= bank.size) {
                out.add(id to bank.copyOfRange(absStart, absStart + sz))
            }
        }
        return out
    }

    private fun buildStandardPcmWav(
        pcmData: ByteArray,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ): ByteArray {
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val out = ByteBuffer.allocate(44 + pcmData.size).order(ByteOrder.LITTLE_ENDIAN)
        out.put('R'.code.toByte()); out.put('I'.code.toByte()); out.put('F'.code.toByte()); out.put('F'.code.toByte())
        out.putInt(36 + pcmData.size)
        out.put('W'.code.toByte()); out.put('A'.code.toByte()); out.put('V'.code.toByte()); out.put('E'.code.toByte())
        out.put('f'.code.toByte()); out.put('m'.code.toByte()); out.put('t'.code.toByte()); out.put(' '.code.toByte())
        out.putInt(16)
        out.putShort(1) // PCM
        out.putShort(channels.toShort())
        out.putInt(sampleRate)
        out.putInt(byteRate)
        out.putShort(blockAlign.toShort())
        out.putShort(bitsPerSample.toShort())
        out.put('d'.code.toByte()); out.put('a'.code.toByte()); out.put('t'.code.toByte()); out.put('a'.code.toByte())
        out.putInt(pcmData.size)
        out.put(pcmData)
        return out.array()
    }

    private fun decodeImaAdpcm(
        raw: ByteArray,
        offset: Int,
        length: Int,
        channels: Int,
        blockAlignRaw: Int
    ): ByteArray {
        val blockAlign = if (blockAlignRaw >= 4 * channels) blockAlignRaw else 36 * channels
        val out = ByteArrayOutputStream(length * 4)
        var pos = offset
        val end = offset + length

        while (pos + 4 * channels <= end) {
            val blockEnd = minOf(pos + blockAlign, end)
            val predictors = IntArray(channels)
            val stepIndices = IntArray(channels)
            for (ch in 0 until channels) {
                val pLo = raw[pos].toInt() and 0xFF
                val pHi = raw[pos + 1].toInt()
                predictors[ch] = (pHi shl 8) or pLo
                stepIndices[ch] = (raw[pos + 2].toInt() and 0xFF).coerceIn(0, 88)
                pos += 4
                writeShortLe(out, predictors[ch])
            }

            while (pos < blockEnd) {
                for (ch in 0 until channels) {
                    if (pos >= blockEnd) break
                    val b = raw[pos++].toInt() and 0xFF
                    for (nibbleShift in intArrayOf(0, 4)) {
                        val nibble = (b ushr nibbleShift) and 0x0F
                        val step = IMA_STEP_TABLE[stepIndices[ch]]
                        var diff = step ushr 3
                        if ((nibble and 1) != 0) diff += step ushr 2
                        if ((nibble and 2) != 0) diff += step ushr 1
                        if ((nibble and 4) != 0) diff += step
                        var pred = predictors[ch] + if ((nibble and 8) != 0) -diff else diff
                        pred = pred.coerceIn(-32768, 32767)
                        predictors[ch] = pred
                        stepIndices[ch] = (stepIndices[ch] + IMA_INDEX_TABLE[nibble]).coerceIn(0, 88)
                        writeShortLe(out, pred)
                    }
                }
            }
        }
        return out.toByteArray()
    }

    private fun remuxWwiseOpusToOgg(
        raw: ByteArray,
        dataOffset: Int,
        dataSize: Int,
        channels: Int,
        sampleRate: Int
    ): ByteArray? {
        // Wwise Opus data consists of length-prefixed Opus packets (2-byte LE packetSize + payload)
        val packets = ArrayList<ByteArray>()
        var pos = dataOffset
        val end = dataOffset + dataSize
        while (pos + 2 <= end && packets.size < 4096) {
            val pktLen = (raw[pos].toInt() and 0xFF) or ((raw[pos + 1].toInt() and 0xFF) shl 8)
            pos += 2
            if (pktLen <= 0 || pktLen > 1275 || pos + pktLen > end) break
            packets.add(raw.copyOfRange(pos, pos + pktLen))
            pos += pktLen
        }
        if (packets.size < 2) return null

        val out = ByteArrayOutputStream(dataSize + 2048)
        val serial = 0x4F504147 // "OPAG"
        var pageSeq = 0

        // Page 0: OpusHead (BOS)
        val opusHead = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("OpusHead".toByteArray(Charsets.US_ASCII))
            put(1) // version
            put(channels.coerceIn(1, 2).toByte())
            putShort(312) // pre-skip
            putInt(sampleRate)
            putShort(0) // output gain
            put(0) // channel mapping family
        }.array()
        writeOggPage(out, 0x02, 0L, serial, pageSeq++, listOf(opusHead))

        // Page 1: OpusTags
        val vendor = "openage".toByteArray(Charsets.US_ASCII)
        val opusTags = ByteBuffer.allocate(8 + 4 + vendor.size + 4).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("OpusTags".toByteArray(Charsets.US_ASCII))
            putInt(vendor.size)
            put(vendor)
            putInt(0)
        }.array()
        writeOggPage(out, 0x00, 0L, serial, pageSeq++, listOf(opusTags))

        // Audio pages (960 samples per 20ms frame at 48kHz)
        var granule = 0L
        var idx = 0
        while (idx < packets.size) {
            val batchEnd = minOf(idx + 12, packets.size)
            val batch = packets.subList(idx, batchEnd)
            granule += batch.size * 960L
            val flags = if (batchEnd >= packets.size) 0x04 else 0x00
            writeOggPage(out, flags, granule, serial, pageSeq++, batch)
            idx = batchEnd
        }

        return out.toByteArray()
    }

    private fun writeOggPage(
        out: ByteArrayOutputStream,
        headerType: Int,
        granulePos: Long,
        serial: Int,
        pageSeq: Int,
        packets: List<ByteArray>
    ) {
        val lacing = ByteArrayOutputStream()
        val body = ByteArrayOutputStream()
        for (pkt in packets) {
            var remaining = pkt.size
            while (remaining >= 255) {
                lacing.write(255)
                remaining -= 255
            }
            lacing.write(remaining)
            body.write(pkt)
        }
        val laceBytes = lacing.toByteArray()
        val bodyBytes = body.toByteArray()
        val page = ByteBuffer.allocate(27 + laceBytes.size + bodyBytes.size).order(ByteOrder.LITTLE_ENDIAN)
        page.put("OggS".toByteArray(Charsets.US_ASCII))
        page.put(0)
        page.put(headerType.toByte())
        page.putLong(granulePos)
        page.putInt(serial)
        page.putInt(pageSeq)
        page.putInt(0) // CRC placeholder
        page.put(laceBytes.size.toByte())
        page.put(laceBytes)
        page.put(bodyBytes)

        val arr = page.array()
        val crc = oggCrc32(arr)
        arr[22] = (crc and 0xFF).toByte()
        arr[23] = ((crc ushr 8) and 0xFF).toByte()
        arr[24] = ((crc ushr 16) and 0xFF).toByte()
        arr[25] = ((crc ushr 24) and 0xFF).toByte()
        out.write(arr)
    }

    private fun oggCrc32(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            val idx = ((crc ushr 24) xor (b.toInt() and 0xFF)) and 0xFF
            crc = (crc shl 8) xor OGG_CRC_TABLE[idx]
        }
        return crc
    }

    private fun writeShortLe(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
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

    companion object {
        private val IMA_INDEX_TABLE = intArrayOf(
            -1, -1, -1, -1, 2, 4, 6, 8,
            -1, -1, -1, -1, 2, 4, 6, 8
        )

        private val IMA_STEP_TABLE = intArrayOf(
            7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31,
            34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143,
            157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544, 598, 658,
            724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024,
            3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899,
            15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767
        )

        private val OGG_CRC_TABLE = IntArray(256) { i ->
            var r = i shl 24
            for (bit in 0 until 8) {
                r = if ((r and 0x80000000.toInt()) != 0) {
                    (r shl 1) xor 0x04C11DB7
                } else {
                    r shl 1
                }
            }
            r
        }
    }
}
