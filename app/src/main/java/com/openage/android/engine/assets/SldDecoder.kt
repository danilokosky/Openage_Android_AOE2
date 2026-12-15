package com.openage.android.engine.assets

import android.graphics.Bitmap
import java.io.File
import java.io.RandomAccessFile

/**
 * Decoded AoE2:DE SLD sprite frame including hotspot coordinates relative to the cropped canvas
 * and optional composited BC4 shadow layer.
 */
data class DecodedSldFrame(
    val width: Int,
    val height: Int,
    val hotspotX: Int,
    val hotspotY: Int,
    val frameCount: Int,
    val argbPixels: IntArray,
    val hasShadow: Boolean = false
) {
    fun toAndroidBitmap(): Bitmap =
        Bitmap.createBitmap(argbPixels, width, height, Bitmap.Config.ARGB_8888)

    /**
     * Returns a horizontally mirrored copy of this frame with adjusted hotspotX (for mirrored Genie angles).
     */
    fun mirrorHorizontal(): DecodedSldFrame {
        val mirrored = IntArray(width * height)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                mirrored[row + (width - 1 - x)] = argbPixels[row + x]
            }
        }
        return DecodedSldFrame(
            width = width,
            height = height,
            hotspotX = width - hotspotX,
            hotspotY = hotspotY,
            frameCount = frameCount,
            argbPixels = mirrored,
            hasShadow = hasShadow
        )
    }
}

/**
 * Batch of decoded SLD frames extracted in a single sequential pass (preserving inter-frame delta compression).
 */
data class DecodedSldBatch(
    val totalFrameCount: Int,
    val frames: Map<Int, DecodedSldFrame>
)

/**
 * Pure Kotlin AoE2:DE SLD v4 sprite decoder ported directly from openage's SLD specification
 * (`openage/convert/value_object/read/media/sld.pyx` & `doc/media/sld-files.md`).
 *
 * Uses flat contiguous `IntArray` block storage (eliminating hundreds of thousands of per-block
 * heap allocations on large 32-angle cavalry SLD sheets) and exact signed int16 hotspots,
 * ceiling block strides, and `Math.floorDiv` negative offset deltas.
 */
object SldDecoder {
    private const val LAYER_MAIN = 0x01
    private const val LAYER_SHADOW = 0x02
    private const val LAYER_OUTLINE = 0x04
    private const val LAYER_DAMAGE = 0x08
    private const val LAYER_PLAYERCOLOR = 0x10

    private class DecodedLayerBlocks(
        val width: Int,
        val height: Int,
        val wBlocks: Int,
        val hBlocks: Int,
        val offsetX: Int,
        val offsetY: Int,
        val hotspotX: Int,
        val hotspotY: Int,
        // Flat contiguous buffer: block `b` occupies indices `[b * 16 .. b * 16 + 15]`
        val blockPixels: IntArray
    )

    fun peekFrameCount(file: File): Int {
        if (!file.isFile || file.length() < 16L) return 0
        return runCatching {
            val header = ByteArray(16)
            RandomAccessFile(file, "r").use { raf ->
                if (raf.read(header) < 16) return 0
            }
            peekFrameCount(header)
        }.getOrDefault(0)
    }

    fun peekFrameCount(data: ByteArray): Int {
        if (data.size < 16) return 0
        if (data[0] != 'S'.code.toByte() ||
            data[1] != 'L'.code.toByte() ||
            data[2] != 'D'.code.toByte() ||
            data[3] != 'X'.code.toByte()
        ) {
            return 0
        }
        return u16(data, 6)
    }

    fun decodeFile(
        file: File,
        targetFrameIndex: Int = 0,
        playerColorArgb: Int? = null,
        includeShadow: Boolean = true
    ): DecodedSldFrame? {
        if (!file.isFile || file.length() < 16L) return null
        return try {
            decode(file.readBytes(), targetFrameIndex, playerColorArgb, includeShadow)
        } catch (_: Exception) {
            null
        }
    }

    fun decode(
        data: ByteArray,
        targetFrameIndex: Int = 0,
        playerColorArgb: Int? = null,
        includeShadow: Boolean = true
    ): DecodedSldFrame? {
        val total = peekFrameCount(data)
        if (total <= 0) return null
        val clamped = targetFrameIndex.coerceIn(0, total - 1)
        val batch = decodeFrames(data, setOf(clamped), playerColorArgb, includeShadow) ?: return null
        return batch.frames[clamped]
    }

    fun decodeFramesFile(
        file: File,
        targetIndices: Set<Int>,
        playerColorArgb: Int? = null,
        includeShadow: Boolean = true
    ): DecodedSldBatch? {
        if (!file.isFile || file.length() < 16L || targetIndices.isEmpty()) return null
        return try {
            decodeFrames(file.readBytes(), targetIndices, playerColorArgb, includeShadow)
        } catch (_: Exception) {
            null
        }
    }

    fun decodeFrames(
        data: ByteArray,
        targetIndices: Set<Int>,
        playerColorArgb: Int? = null,
        includeShadow: Boolean = true
    ): DecodedSldBatch? {
        if (data.size < 16 || targetIndices.isEmpty()) return null
        if (data[0] != 'S'.code.toByte() ||
            data[1] != 'L'.code.toByte() ||
            data[2] != 'D'.code.toByte() ||
            data[3] != 'X'.code.toByte()
        ) {
            return null
        }

        val frameCount = u16(data, 6)
        val headerSize = u16(data, 10).coerceAtLeast(16)
        if (frameCount <= 0 || headerSize >= data.size) return null

        val validTargets = targetIndices.filter { it in 0 until frameCount }.toHashSet()
        if (validTargets.isEmpty()) return null
        val maxTarget = validTargets.maxOrNull() ?: return null

        var currentOffset = headerSize
        var prevMain: DecodedLayerBlocks? = null
        var prevShadow: DecodedLayerBlocks? = null
        var prevPlayerColor: DecodedLayerBlocks? = null

        val outFrames = LinkedHashMap<Int, DecodedSldFrame>(validTargets.size)
        val layerFlags = intArrayOf(
            LAYER_MAIN,
            LAYER_SHADOW,
            LAYER_OUTLINE,
            LAYER_DAMAGE,
            LAYER_PLAYERCOLOR
        )
        val bc1Palette = IntArray(4)
        val bc4Table = IntArray(8)

        for (i in 0..maxTarget) {
            if (currentOffset + 12 > data.size) break

            val canvasHotX = s16(data, currentOffset + 4)
            val canvasHotY = s16(data, currentOffset + 6)
            val frameType = data[currentOffset + 8].toInt() and 0xFF
            val frameIndex = u16(data, currentOffset + 10)
            currentOffset += 12

            var mainW = 0
            var mainH = 0
            var mainHotX = 0
            var mainHotY = 0
            var mainOffX = 0
            var mainOffY = 0

            var currentMain: DecodedLayerBlocks? = null
            var currentShadow: DecodedLayerBlocks? = null
            var currentPc: DecodedLayerBlocks? = null

            for (layerFlag in layerFlags) {
                if ((frameType and layerFlag) == 0) continue
                if (currentOffset + 4 > data.size) return DecodedSldBatch(frameCount, outFrames)

                val startOffset = currentOffset
                val layerLength = u32(data, currentOffset)
                if (layerLength < 4 || startOffset + layerLength > data.size) {
                    return DecodedSldBatch(frameCount, outFrames)
                }
                currentOffset += 4

                when (layerFlag) {
                    LAYER_MAIN -> {
                        if (currentOffset + 12 <= data.size) {
                            val offX1 = u16(data, currentOffset)
                            val offY1 = u16(data, currentOffset + 2)
                            val offX2 = u16(data, currentOffset + 4)
                            val offY2 = u16(data, currentOffset + 6)
                            val flag0 = data[currentOffset + 8].toInt() and 0xFF
                            currentOffset += 10

                            mainW = (offX2 - offX1).coerceAtLeast(0)
                            mainH = (offY2 - offY1).coerceAtLeast(0)
                            mainHotX = canvasHotX - offX1
                            mainHotY = canvasHotY - offY1
                            mainOffX = offX1
                            mainOffY = offY1

                            val cmdCount = u16(data, currentOffset)
                            val cmdOffset = currentOffset + 2
                            val dataOffset = cmdOffset + cmdCount * 2
                            val prev = if ((flag0 and 0x80) != 0 && (frameIndex > 0 || i > 0)) prevMain else null

                            currentMain = decodeLayer(
                                data = data,
                                width = mainW,
                                height = mainH,
                                offsetX = offX1,
                                offsetY = offY1,
                                hotspotX = mainHotX,
                                hotspotY = mainHotY,
                                cmdCount = cmdCount,
                                cmdOffset = cmdOffset,
                                dataOffset = dataOffset,
                                isBc4 = false,
                                previous = prev,
                                bc1Palette = bc1Palette,
                                bc4Table = bc4Table
                            )
                            prevMain = currentMain
                        }
                    }

                    LAYER_SHADOW -> {
                        if (includeShadow && currentOffset + 12 <= data.size) {
                            val offX1 = u16(data, currentOffset)
                            val offY1 = u16(data, currentOffset + 2)
                            val offX2 = u16(data, currentOffset + 4)
                            val offY2 = u16(data, currentOffset + 6)
                            val flag0 = data[currentOffset + 8].toInt() and 0xFF
                            currentOffset += 10

                            val shadowW = (offX2 - offX1).coerceAtLeast(0)
                            val shadowH = (offY2 - offY1).coerceAtLeast(0)
                            val shadowHotX = canvasHotX - offX1
                            val shadowHotY = canvasHotY - offY1

                            val cmdCount = u16(data, currentOffset)
                            val cmdOffset = currentOffset + 2
                            val dataOffset = cmdOffset + cmdCount * 2
                            val prev = if ((flag0 and 0x80) != 0 && (frameIndex > 0 || i > 0)) prevShadow else null

                            currentShadow = decodeLayer(
                                data = data,
                                width = shadowW,
                                height = shadowH,
                                offsetX = offX1,
                                offsetY = offY1,
                                hotspotX = shadowHotX,
                                hotspotY = shadowHotY,
                                cmdCount = cmdCount,
                                cmdOffset = cmdOffset,
                                dataOffset = dataOffset,
                                isBc4 = true,
                                previous = prev,
                                bc1Palette = bc1Palette,
                                bc4Table = bc4Table
                            )
                            prevShadow = currentShadow
                        }
                    }

                    LAYER_OUTLINE, LAYER_DAMAGE -> {
                        // Skip non-composited layers quickly while preserving 4-byte alignment
                    }

                    LAYER_PLAYERCOLOR -> {
                        if (playerColorArgb != null && mainW > 0 && mainH > 0 && currentOffset + 4 <= data.size) {
                            val flag0 = data[currentOffset].toInt() and 0xFF
                            currentOffset += 2
                            val cmdCount = u16(data, currentOffset)
                            val cmdOffset = currentOffset + 2
                            val dataOffset = cmdOffset + cmdCount * 2
                            val prev = if ((flag0 and 0x80) != 0 && (frameIndex > 0 || i > 0)) prevPlayerColor else null

                            currentPc = decodeLayer(
                                data = data,
                                width = mainW,
                                height = mainH,
                                offsetX = mainOffX,
                                offsetY = mainOffY,
                                hotspotX = mainHotX,
                                hotspotY = mainHotY,
                                cmdCount = cmdCount,
                                cmdOffset = cmdOffset,
                                dataOffset = dataOffset,
                                isBc4 = true,
                                previous = prev,
                                bc1Palette = bc1Palette,
                                bc4Table = bc4Table
                            )
                            prevPlayerColor = currentPc
                        }
                    }
                }

                currentOffset = startOffset + layerLength
                val rem = (currentOffset - headerSize) and 3
                if (rem != 0) currentOffset += (4 - rem)
            }

            if (i in validTargets && currentMain != null && currentMain.width > 0 && currentMain.height > 0) {
                composeFrame(
                    mainLayer = currentMain,
                    shadowLayer = if (includeShadow) currentShadow else null,
                    playerColorLayer = currentPc,
                    playerColorArgb = playerColorArgb,
                    canvasHotX = canvasHotX,
                    canvasHotY = canvasHotY,
                    frameCount = frameCount
                )?.let { outFrames[i] = it }
            }
        }

        return DecodedSldBatch(frameCount, outFrames)
    }

    private fun composeFrame(
        mainLayer: DecodedLayerBlocks,
        shadowLayer: DecodedLayerBlocks?,
        playerColorLayer: DecodedLayerBlocks?,
        playerColorArgb: Int?,
        canvasHotX: Int,
        canvasHotY: Int,
        frameCount: Int
    ): DecodedSldFrame? {
        val mainPixels = blocksToArgb(mainLayer)

        // Composite faction playercolor tint using the BC4 playercolor mask
        if (playerColorArgb != null && playerColorLayer != null &&
            playerColorLayer.width == mainLayer.width &&
            playerColorLayer.height == mainLayer.height
        ) {
            val maskPixels = blocksToArgb(playerColorLayer)
            val tintR = (playerColorArgb ushr 16) and 0xFF
            val tintG = (playerColorArgb ushr 8) and 0xFF
            val tintB = playerColorArgb and 0xFF

            for (idx in mainPixels.indices) {
                val mainPx = mainPixels[idx]
                val mainA = (mainPx ushr 24) and 0xFF
                if (mainA == 0) continue

                val maskStrength = maskPixels[idx] and 0xFF
                if (maskStrength <= 4) continue

                val mr = (mainPx ushr 16) and 0xFF
                val mg = (mainPx ushr 8) and 0xFF
                val mb = mainPx and 0xFF

                val lum = (mr * 77 + mg * 150 + mb * 29) ushr 8
                val shade = (lum / 180f).coerceIn(0.28f, 1.25f)
                val targetR = (tintR * shade).toInt().coerceIn(0, 255)
                val targetG = (tintG * shade).toInt().coerceIn(0, 255)
                val targetB = (tintB * shade).toInt().coerceIn(0, 255)

                val blend = maskStrength / 255f
                val inv = 1f - blend
                val outR = (mr * inv + targetR * blend).toInt().coerceIn(0, 255)
                val outG = (mg * inv + targetG * blend).toInt().coerceIn(0, 255)
                val outB = (mb * inv + targetB * blend).toInt().coerceIn(0, 255)
                mainPixels[idx] = (mainA shl 24) or (outR shl 16) or (outG shl 8) or outB
            }
        }

        // Fast path when no valid shadow layer exists
        if (shadowLayer == null || shadowLayer.width <= 0 || shadowLayer.height <= 0) {
            return DecodedSldFrame(
                width = mainLayer.width,
                height = mainLayer.height,
                hotspotX = mainLayer.hotspotX,
                hotspotY = mainLayer.hotspotY,
                frameCount = frameCount,
                argbPixels = mainPixels,
                hasShadow = false
            )
        }

        // Compute union bounds of MAIN and SHADOW layers on the SLD canvas
        val minX = minOf(mainLayer.offsetX, shadowLayer.offsetX)
        val minY = minOf(mainLayer.offsetY, shadowLayer.offsetY)
        val maxX = maxOf(mainLayer.offsetX + mainLayer.width, shadowLayer.offsetX + shadowLayer.width)
        val maxY = maxOf(mainLayer.offsetY + mainLayer.height, shadowLayer.offsetY + shadowLayer.height)
        val unionW = (maxX - minX).coerceAtLeast(1)
        val unionH = (maxY - minY).coerceAtLeast(1)

        if (unionW > 1024 || unionH > 1024) {
            return DecodedSldFrame(
                width = mainLayer.width,
                height = mainLayer.height,
                hotspotX = mainLayer.hotspotX,
                hotspotY = mainLayer.hotspotY,
                frameCount = frameCount,
                argbPixels = mainPixels,
                hasShadow = false
            )
        }

        val out = IntArray(unionW * unionH)

        // 1. Blit BC4 ground shadow layer underneath
        val shadowPixels = blocksToArgb(shadowLayer)
        val sOffX = shadowLayer.offsetX - minX
        val sOffY = shadowLayer.offsetY - minY
        for (sy in 0 until shadowLayer.height) {
            val dstRow = (sOffY + sy) * unionW + sOffX
            val srcRow = sy * shadowLayer.width
            for (sx in 0 until shadowLayer.width) {
                val intensity = shadowPixels[srcRow + sx] and 0xFF
                if (intensity > 4) {
                    val alpha = ((intensity * 116) / 255).coerceIn(0, 130)
                    out[dstRow + sx] = (alpha shl 24) or 0x000A0806
                }
            }
        }

        // 2. Alpha-composite MAIN sprite over shadow
        val mOffX = mainLayer.offsetX - minX
        val mOffY = mainLayer.offsetY - minY
        for (my in 0 until mainLayer.height) {
            val dstRow = (mOffY + my) * unionW + mOffX
            val srcRow = my * mainLayer.width
            for (mx in 0 until mainLayer.width) {
                val srcPx = mainPixels[srcRow + mx]
                val srcA = (srcPx ushr 24) and 0xFF
                if (srcA == 0) continue
                if (srcA == 255) {
                    out[dstRow + mx] = srcPx
                } else {
                    val dstPx = out[dstRow + mx]
                    val dstA = (dstPx ushr 24) and 0xFF
                    if (dstA == 0) {
                        out[dstRow + mx] = srcPx
                    } else {
                        val invA = 255 - srcA
                        val outA = srcA + ((dstA * invA) ushr 8)
                        val outR = (((srcPx ushr 16) and 0xFF) * srcA + ((dstPx ushr 16) and 0xFF) * invA) ushr 8
                        val outG = (((srcPx ushr 8) and 0xFF) * srcA + ((dstPx ushr 8) and 0xFF) * invA) ushr 8
                        val outB = ((srcPx and 0xFF) * srcA + (dstPx and 0xFF) * invA) ushr 8
                        out[dstRow + mx] = (outA.coerceIn(0, 255) shl 24) or
                            (outR.coerceIn(0, 255) shl 16) or
                            (outG.coerceIn(0, 255) shl 8) or
                            outB.coerceIn(0, 255)
                    }
                }
            }
        }

        return DecodedSldFrame(
            width = unionW,
            height = unionH,
            hotspotX = canvasHotX - minX,
            hotspotY = canvasHotY - minY,
            frameCount = frameCount,
            argbPixels = out,
            hasShadow = true
        )
    }

    private fun decodeLayer(
        data: ByteArray,
        width: Int,
        height: Int,
        offsetX: Int,
        offsetY: Int,
        hotspotX: Int,
        hotspotY: Int,
        cmdCount: Int,
        cmdOffset: Int,
        dataOffset: Int,
        isBc4: Boolean,
        previous: DecodedLayerBlocks?,
        bc1Palette: IntArray,
        bc4Table: IntArray
    ): DecodedLayerBlocks {
        val wBlocks = (width + 3) / 4
        val hBlocks = (height + 3) / 4
        val totalBlocks = (wBlocks * hBlocks).coerceAtLeast(0)
        val blockPixels = IntArray(totalBlocks * 16)

        var cOff = cmdOffset
        var dOff = dataOffset
        var blockIdx = 0

        for (c in 0 until cmdCount) {
            if (cOff + 2 > data.size) break
            val skipCount = data[cOff].toInt() and 0xFF
            val drawCount = data[cOff + 1].toInt() and 0xFF
            cOff += 2

            if (previous != null && skipCount > 0) {
                val prevW = previous.wBlocks
                val prevH = previous.hBlocks
                val prevPixels = previous.blockPixels
                val diffX = floorDiv4(offsetX - previous.offsetX)
                val diffY = floorDiv4(offsetY - previous.offsetY)

                for (s in 0 until skipCount) {
                    if (blockIdx >= totalBlocks) break
                    if (wBlocks > 0 && prevW > 0 && prevH > 0) {
                        val b1x = blockIdx % wBlocks
                        val b1y = blockIdx / wBlocks
                        val b2x = b1x + diffX
                        val b2y = b1y + diffY
                        if (b2x in 0 until prevW && b2y in 0 until prevH) {
                            val prevIdx = b2x + b2y * prevW
                            System.arraycopy(prevPixels, prevIdx * 16, blockPixels, blockIdx * 16, 16)
                        }
                    }
                    blockIdx++
                }
            } else {
                blockIdx = (blockIdx + skipCount).coerceAtMost(totalBlocks)
            }

            for (d in 0 until drawCount) {
                if (blockIdx >= totalBlocks || dOff + 8 > data.size) break
                val dstBase = blockIdx * 16
                if (isBc4) {
                    decompressBc4BlockInto(data, dOff, blockPixels, dstBase, bc4Table)
                } else {
                    decompressBc1BlockInto(data, dOff, blockPixels, dstBase, bc1Palette)
                }
                dOff += 8
                blockIdx++
            }
        }

        return DecodedLayerBlocks(
            width = width,
            height = height,
            wBlocks = wBlocks,
            hBlocks = hBlocks,
            offsetX = offsetX,
            offsetY = offsetY,
            hotspotX = hotspotX,
            hotspotY = hotspotY,
            blockPixels = blockPixels
        )
    }

    private fun decompressBc1BlockInto(
        data: ByteArray,
        offset: Int,
        dst: IntArray,
        dstBase: Int,
        palette: IntArray
    ) {
        val c0 = u16(data, offset)
        val c1 = u16(data, offset + 2)
        DdsDecoder.fillBc1Palette(c0, c1, palette, allowAlpha = true)

        var outIdx = dstBase
        for (row in 0 until 4) {
            var b = data[offset + 4 + row].toInt() and 0xFF
            for (col in 0 until 4) {
                dst[outIdx++] = palette[b and 0x3]
                b = b ushr 2
            }
        }
    }

    private fun decompressBc4BlockInto(
        data: ByteArray,
        offset: Int,
        dst: IntArray,
        dstBase: Int,
        table: IntArray
    ) {
        val a0 = data[offset].toInt() and 0xFF
        val a1 = data[offset + 1].toInt() and 0xFF
        DdsDecoder.fillBc4Table(a0, a1, table)

        var outIdx = dstBase
        var pos = offset + 2
        for (half in 0 until 2) {
            var indices = (data[pos].toInt() and 0xFF) or
                ((data[pos + 1].toInt() and 0xFF) shl 8) or
                ((data[pos + 2].toInt() and 0xFF) shl 16)
            for (i in 0 until 8) {
                dst[outIdx++] = table[indices and 0x7]
                indices = indices ushr 3
            }
            pos += 3
        }
    }

    private fun blocksToArgb(layer: DecodedLayerBlocks): IntArray {
        val w = layer.width
        val h = layer.height
        val out = IntArray(w * h)
        val pixels = layer.blockPixels
        val totalBlocks = layer.wBlocks * layer.hBlocks
        var imgX = 0
        var imgY = 0
        for (b in 0 until totalBlocks) {
            var srcIdx = b * 16
            for (by in 0 until 4) {
                val y = imgY + by
                if (y >= h) {
                    srcIdx += 4
                    continue
                }
                val row = y * w
                for (bx in 0 until 4) {
                    val x = imgX + bx
                    if (x < w) {
                        out[row + x] = pixels[srcIdx]
                    }
                    srcIdx++
                }
            }
            imgX += 4
            if (imgX >= w) {
                imgX = 0
                imgY += 4
            }
        }
        return out
    }

    internal fun floorDiv4(value: Int): Int = value shr 2

    private fun s16(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)).toShort().toInt()

    private fun u16(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)

    private fun u32(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)
}
