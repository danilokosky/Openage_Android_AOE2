package com.openage.android.engine.assets

import android.graphics.Bitmap
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure JVM decoded ARGB image buffer produced by [DdsDecoder] and [SldDecoder].
 */
data class DecodedRgbaImage(
    val width: Int,
    val height: Int,
    val argbPixels: IntArray
) {
    fun downsample(maxDimension: Int): DecodedRgbaImage {
        if (maxDimension <= 0 || (width <= maxDimension && height <= maxDimension)) {
            return this
        }
        val scale = maxDimension.toFloat() / maxOf(width, height).toFloat()
        val dstW = (width * scale).toInt().coerceAtLeast(1)
        val dstH = (height * scale).toInt().coerceAtLeast(1)
        val out = IntArray(dstW * dstH)
        for (y in 0 until dstH) {
            val srcY = ((y.toLong() * height) / dstH).toInt().coerceIn(0, height - 1)
            val srcRow = srcY * width
            val dstRow = y * dstW
            for (x in 0 until dstW) {
                val srcX = ((x.toLong() * width) / dstW).toInt().coerceIn(0, width - 1)
                out[dstRow + x] = argbPixels[srcRow + srcX]
            }
        }
        return DecodedRgbaImage(dstW, dstH, out)
    }

    fun toAndroidBitmap(): Bitmap =
        Bitmap.createBitmap(argbPixels, width, height, Bitmap.Config.ARGB_8888)
}

/**
 * Pure Kotlin DirectDraw Surface (.dds) texture decoder supporting AoE2:DE terrain tiles,
 * menu backgrounds, campaign portraits, and building/unit HUD icons.
 *
 * Supports: DXT1 (BC1), DXT3 (BC2), DXT5 (BC3), DX10 extended headers, and uncompressed RGBA/BGRA.
 */
object DdsDecoder {
    private const val DDS_MAGIC = 0x20534444 // "DDS "
    private const val FOURCC_DXT1 = 0x31545844 // "DXT1"
    private const val FOURCC_DXT3 = 0x33545844 // "DXT3"
    private const val FOURCC_DXT5 = 0x35545844 // "DXT5"
    private const val FOURCC_DX10 = 0x30315844 // "DX10"

    private const val DDPF_FOURCC = 0x00000004
    private const val DDPF_RGB = 0x00000040

    fun decodeFile(file: File, maxDimension: Int = 1024): DecodedRgbaImage? {
        if (!file.isFile || file.length() < 128L) return null
        return runCatching { decode(file.readBytes(), maxDimension) }.getOrNull()
    }

    fun decode(bytes: ByteArray, maxDimension: Int = 1024): DecodedRgbaImage? {
        if (bytes.size < 128) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (buf.getInt(0) != DDS_MAGIC) return null

        val headerSize = buf.getInt(4)
        if (headerSize != 124) return null

        val height = buf.getInt(12)
        val width = buf.getInt(16)
        if (width <= 0 || height <= 0 || width > 8192 || height > 8192) return null

        val pfFlags = buf.getInt(80)
        val fourCc = buf.getInt(84)
        val rgbBitCount = buf.getInt(88)
        val rMask = buf.getInt(92)
        val gMask = buf.getInt(96)
        val bMask = buf.getInt(100)
        val aMask = buf.getInt(104)

        var dataOffset = 128
        var format = PixelEncoding.UNSUPPORTED

        if ((pfFlags and DDPF_FOURCC) != 0) {
            when (fourCc) {
                FOURCC_DXT1 -> format = PixelEncoding.BC1
                FOURCC_DXT3 -> format = PixelEncoding.BC2
                FOURCC_DXT5 -> format = PixelEncoding.BC3
                FOURCC_DX10 -> {
                    if (bytes.size < 148) return null
                    val dxgiFormat = buf.getInt(128)
                    dataOffset = 148
                    format = when (dxgiFormat) {
                        70, 71, 72 -> PixelEncoding.BC1
                        73, 74, 75 -> PixelEncoding.BC2
                        76, 77, 78 -> PixelEncoding.BC3
                        87, 88, 90, 91 -> PixelEncoding.BGRA8
                        28, 29 -> PixelEncoding.RGBA8
                        else -> PixelEncoding.UNSUPPORTED
                    }
                }
            }
        } else if ((pfFlags and DDPF_RGB) != 0) {
            format = when (rgbBitCount) {
                32 -> PixelEncoding.UNCOMPRESSED_32
                24 -> PixelEncoding.UNCOMPRESSED_24
                else -> PixelEncoding.UNSUPPORTED
            }
        }

        val pixels = when (format) {
            PixelEncoding.BC1 -> decodeBc1(bytes, dataOffset, width, height)
            PixelEncoding.BC2 -> decodeBc2(bytes, dataOffset, width, height)
            PixelEncoding.BC3 -> decodeBc3(bytes, dataOffset, width, height)
            PixelEncoding.RGBA8 -> decodeUncompressedRgba(bytes, dataOffset, width, height, swapRb = false)
            PixelEncoding.BGRA8 -> decodeUncompressedRgba(bytes, dataOffset, width, height, swapRb = true)
            PixelEncoding.UNCOMPRESSED_32 -> decodeMasked32(bytes, dataOffset, width, height, rMask, gMask, bMask, aMask)
            PixelEncoding.UNCOMPRESSED_24 -> decodeUncompressed24(bytes, dataOffset, width, height, rMask, bMask)
            PixelEncoding.UNSUPPORTED -> return null
        } ?: return null

        val raw = DecodedRgbaImage(width, height, pixels)
        return if (maxDimension > 0) raw.downsample(maxDimension) else raw
    }

    private enum class PixelEncoding {
        BC1, BC2, BC3, RGBA8, BGRA8, UNCOMPRESSED_32, UNCOMPRESSED_24, UNSUPPORTED
    }

    private fun decodeBc1(data: ByteArray, offset: Int, width: Int, height: Int): IntArray? {
        val blocksX = (width + 3) / 4
        val blocksY = (height + 3) / 4
        val needed = offset + blocksX * blocksY * 8
        if (data.size < needed) return null

        val out = IntArray(width * height)
        val palette = IntArray(4)
        var pos = offset

        for (by in 0 until blocksY) {
            for (bx in 0 until blocksX) {
                val c0 = u16(data, pos)
                val c1 = u16(data, pos + 2)
                val bits = u32(data, pos + 4)
                pos += 8

                fillBc1Palette(c0, c1, palette, allowAlpha = true)
                var shift = 0
                for (py in 0 until 4) {
                    val y = by * 4 + py
                    if (y >= height) {
                        shift += 8
                        continue
                    }
                    val row = y * width
                    for (px in 0 until 4) {
                        val x = bx * 4 + px
                        val idx = (bits ushr shift) and 0x3
                        shift += 2
                        if (x < width) {
                            out[row + x] = palette[idx]
                        }
                    }
                }
            }
        }
        return out
    }

    private fun decodeBc2(data: ByteArray, offset: Int, width: Int, height: Int): IntArray? {
        val blocksX = (width + 3) / 4
        val blocksY = (height + 3) / 4
        val needed = offset + blocksX * blocksY * 16
        if (data.size < needed) return null

        val out = IntArray(width * height)
        val palette = IntArray(4)
        var pos = offset

        for (by in 0 until blocksY) {
            for (bx in 0 until blocksX) {
                val alphaPos = pos
                val c0 = u16(data, pos + 8)
                val c1 = u16(data, pos + 10)
                val bits = u32(data, pos + 12)
                pos += 16

                fillBc1Palette(c0, c1, palette, allowAlpha = false)
                var colorShift = 0
                for (py in 0 until 4) {
                    val y = by * 4 + py
                    val alphaRow = u16(data, alphaPos + py * 2)
                    if (y >= height) {
                        colorShift += 8
                        continue
                    }
                    val row = y * width
                    for (px in 0 until 4) {
                        val x = bx * 4 + px
                        val idx = (bits ushr colorShift) and 0x3
                        colorShift += 2
                        if (x < width) {
                            val a4 = (alphaRow ushr (px * 4)) and 0xF
                            val a8 = (a4 shl 4) or a4
                            out[row + x] = (a8 shl 24) or (palette[idx] and 0x00FFFFFF)
                        }
                    }
                }
            }
        }
        return out
    }

    private fun decodeBc3(data: ByteArray, offset: Int, width: Int, height: Int): IntArray? {
        val blocksX = (width + 3) / 4
        val blocksY = (height + 3) / 4
        val needed = offset + blocksX * blocksY * 16
        if (data.size < needed) return null

        val out = IntArray(width * height)
        val palette = IntArray(4)
        val alphaTable = IntArray(8)
        var pos = offset

        for (by in 0 until blocksY) {
            for (bx in 0 until blocksX) {
                val a0 = data[pos].toInt() and 0xFF
                val a1 = data[pos + 1].toInt() and 0xFF
                fillBc4Table(a0, a1, alphaTable)

                val alphaBitsLow = (data[pos + 2].toInt() and 0xFF) or
                    ((data[pos + 3].toInt() and 0xFF) shl 8) or
                    ((data[pos + 4].toInt() and 0xFF) shl 16)
                val alphaBitsHigh = (data[pos + 5].toInt() and 0xFF) or
                    ((data[pos + 6].toInt() and 0xFF) shl 8) or
                    ((data[pos + 7].toInt() and 0xFF) shl 16)

                val c0 = u16(data, pos + 8)
                val c1 = u16(data, pos + 10)
                val colorBits = u32(data, pos + 12)
                pos += 16

                fillBc1Palette(c0, c1, palette, allowAlpha = false)

                var pixelIdx = 0
                for (py in 0 until 4) {
                    val y = by * 4 + py
                    val row = y * width
                    for (px in 0 until 4) {
                        val x = bx * 4 + px
                        val aIdx = if (pixelIdx < 8) {
                            (alphaBitsLow ushr (pixelIdx * 3)) and 0x7
                        } else {
                            (alphaBitsHigh ushr ((pixelIdx - 8) * 3)) and 0x7
                        }
                        val cIdx = (colorBits ushr (pixelIdx * 2)) and 0x3
                        pixelIdx++
                        if (x < width && y < height) {
                            out[row + x] = (alphaTable[aIdx] shl 24) or (palette[cIdx] and 0x00FFFFFF)
                        }
                    }
                }
            }
        }
        return out
    }

    private fun decodeUncompressedRgba(
        data: ByteArray,
        offset: Int,
        width: Int,
        height: Int,
        swapRb: Boolean
    ): IntArray? {
        val count = width * height
        if (data.size < offset + count * 4) return null
        val out = IntArray(count)
        var pos = offset
        for (i in 0 until count) {
            val c0 = data[pos].toInt() and 0xFF
            val c1 = data[pos + 1].toInt() and 0xFF
            val c2 = data[pos + 2].toInt() and 0xFF
            val c3 = data[pos + 3].toInt() and 0xFF
            pos += 4
            out[i] = if (swapRb) {
                (c3 shl 24) or (c2 shl 16) or (c1 shl 8) or c0
            } else {
                (c3 shl 24) or (c0 shl 16) or (c1 shl 8) or c2
            }
        }
        return out
    }

    private fun decodeMasked32(
        data: ByteArray,
        offset: Int,
        width: Int,
        height: Int,
        rMask: Int,
        gMask: Int,
        bMask: Int,
        aMask: Int
    ): IntArray? {
        val count = width * height
        if (data.size < offset + count * 4) return null
        val rShift = maskShift(rMask)
        val gShift = maskShift(gMask)
        val bShift = maskShift(bMask)
        val aShift = maskShift(aMask)
        val out = IntArray(count)
        var pos = offset
        for (i in 0 until count) {
            val px = u32(data, pos)
            pos += 4
            val r = if (rMask != 0) ((px and rMask) ushr rShift) and 0xFF else 0
            val g = if (gMask != 0) ((px and gMask) ushr gShift) and 0xFF else 0
            val b = if (bMask != 0) ((px and bMask) ushr bShift) and 0xFF else 0
            val a = if (aMask != 0) ((px and aMask) ushr aShift) and 0xFF else 0xFF
            out[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        return out
    }

    private fun decodeUncompressed24(
        data: ByteArray,
        offset: Int,
        width: Int,
        height: Int,
        rMask: Int,
        bMask: Int
    ): IntArray? {
        val count = width * height
        if (data.size < offset + count * 3) return null
        val bgr = (rMask == 0x00FF0000 && bMask == 0x000000FF) || (rMask == 0 && bMask == 0)
        val out = IntArray(count)
        var pos = offset
        for (i in 0 until count) {
            val c0 = data[pos].toInt() and 0xFF
            val c1 = data[pos + 1].toInt() and 0xFF
            val c2 = data[pos + 2].toInt() and 0xFF
            pos += 3
            out[i] = if (bgr) {
                (0xFF shl 24) or (c2 shl 16) or (c1 shl 8) or c0
            } else {
                (0xFF shl 24) or (c0 shl 16) or (c1 shl 8) or c2
            }
        }
        return out
    }

    internal fun fillBc1Palette(c0: Int, c1: Int, out: IntArray, allowAlpha: Boolean) {
        val r0 = (((c0 ushr 11) and 0x1F) * 255 + 15) / 31
        val g0 = (((c0 ushr 5) and 0x3F) * 255 + 31) / 63
        val b0 = ((c0 and 0x1F) * 255 + 15) / 31

        val r1 = (((c1 ushr 11) and 0x1F) * 255 + 15) / 31
        val g1 = (((c1 ushr 5) and 0x3F) * 255 + 31) / 63
        val b1 = ((c1 and 0x1F) * 255 + 15) / 31

        out[0] = (0xFF shl 24) or (r0 shl 16) or (g0 shl 8) or b0
        out[1] = (0xFF shl 24) or (r1 shl 16) or (g1 shl 8) or b1

        if (c0 > c1 || !allowAlpha) {
            val r2 = (2 * r0 + r1 + 1) / 3
            val g2 = (2 * g0 + g1 + 1) / 3
            val b2 = (2 * b0 + b1 + 1) / 3
            val r3 = (r0 + 2 * r1 + 1) / 3
            val g3 = (g0 + 2 * g1 + 1) / 3
            val b3 = (b0 + 2 * b1 + 1) / 3
            out[2] = (0xFF shl 24) or (r2 shl 16) or (g2 shl 8) or b2
            out[3] = (0xFF shl 24) or (r3 shl 16) or (g3 shl 8) or b3
        } else {
            val r2 = (r0 + r1) / 2
            val g2 = (g0 + g1) / 2
            val b2 = (b0 + b1) / 2
            out[2] = (0xFF shl 24) or (r2 shl 16) or (g2 shl 8) or b2
            out[3] = 0x00000000
        }
    }

    internal fun fillBc4Table(a0: Int, a1: Int, out: IntArray) {
        out[0] = a0
        out[1] = a1
        if (a0 > a1) {
            out[2] = (6 * a0 + 1 * a1) / 7
            out[3] = (5 * a0 + 2 * a1) / 7
            out[4] = (4 * a0 + 3 * a1) / 7
            out[5] = (3 * a0 + 4 * a1) / 7
            out[6] = (2 * a0 + 5 * a1) / 7
            out[7] = (1 * a0 + 6 * a1) / 7
        } else {
            out[2] = (4 * a0 + 1 * a1) / 5
            out[3] = (3 * a0 + 2 * a1) / 5
            out[4] = (2 * a0 + 3 * a1) / 5
            out[5] = (1 * a0 + 4 * a1) / 5
            out[6] = 0
            out[7] = 255
        }
    }

    private fun maskShift(mask: Int): Int {
        if (mask == 0) return 0
        var m = mask
        var shift = 0
        while ((m and 1) == 0 && shift < 32) {
            m = m ushr 1
            shift++
        }
        return shift
    }

    private fun u16(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)

    private fun u32(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)
}
