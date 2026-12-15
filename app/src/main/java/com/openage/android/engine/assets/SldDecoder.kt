package com.openage.android.engine.assets

import android.graphics.Bitmap
import java.io.File

/**
 * Decoded AoE2:DE SLD sprite frame including hotspot coordinates relative to the cropped layer.
 */
data class DecodedSldFrame(
    val width: Int,
    val height: Int,
    val hotspotX: Int,
    val hotspotY: Int,
    val frameCount: Int,
    val argbPixels: IntArray
) {
    fun toAndroidBitmap(): Bitmap =
        Bitmap.createBitmap(argbPixels, width, height, Bitmap.Config.ARGB_8888)
}

/**
 * Pure Kotlin AoE2:DE SLD v4 sprite decoder ported directly from openage's SLD specification
 * (`openage/convert/value_object/read/media/sld.pyx`).
 *
 * Supports:
 * - SLDX header & variable header_size
 * - Frame headers with canvas dimensions & hotspots
 * - MAIN (BC1) layer, SHADOW (BC4) layer, PLAYERCOLOR (BC4) mask layer
 * - Inter-frame delta block reuse (`flag0 & 0x80`)
 * - Real-time faction playercolor tinting over the main sprite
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
        val offsetX: Int,
        val offsetY: Int,
        val hotspotX: Int,
        val hotspotY: Int,
        val blocks: Array<IntArray> // each block is 16 ARGB pixels (BC1) or 16 intensity bytes 0..255 (BC4)
    )

    fun decodeFile(
        file: File,
        targetFrameIndex: Int = 0,
        playerColorArgb: Int? = null
    ): DecodedSldFrame? {
        if (!file.isFile || file.length() < 16L) return null
        return runCatching { decode(file.readBytes(), targetFrameIndex, playerColorArgb) }.getOrNull()
    }

    fun decode(
        data: ByteArray,
        targetFrameIndex: Int = 0,
        playerColorArgb: Int? = null
    ): DecodedSldFrame? {
        if (data.size < 16) return null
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

        val clampedTarget = targetFrameIndex.coerceIn(0, frameCount - 1)

        var currentOffset = headerSize
        var prevMain: DecodedLayerBlocks? = null
        var prevPlayerColor: DecodedLayerBlocks? = null

        var targetMain: DecodedLayerBlocks? = null
        var targetPlayerColor: DecodedLayerBlocks? = null

        for (i in 0 until frameCount) {
            if (currentOffset + 12 > data.size) break

            val canvasHotX = u16(data, currentOffset + 4)
            val canvasHotY = u16(data, currentOffset + 6)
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
            var currentPc: DecodedLayerBlocks? = null

            val layerFlags = intArrayOf(
                LAYER_MAIN,
                LAYER_SHADOW,
                LAYER_OUTLINE,
                LAYER_DAMAGE,
                LAYER_PLAYERCOLOR
            )

            for (layerFlag in layerFlags) {
                if ((frameType and layerFlag) == 0) continue
                if (currentOffset + 4 > data.size) return null

                val startOffset = currentOffset
                val layerLength = u32(data, currentOffset)
                currentOffset += 4

                when (layerFlag) {
                    LAYER_MAIN -> {
                        if (currentOffset + 12 > data.size) return null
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
                        val prev = if ((flag0 and 0x80) != 0 && frameIndex > 0) prevMain else null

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
                            previous = prev
                        )
                        prevMain = currentMain
                    }

                    LAYER_SHADOW, LAYER_OUTLINE, LAYER_DAMAGE -> {
                        // Skip non-composited layers quickly while preserving offset alignment
                    }

                    LAYER_PLAYERCOLOR -> {
                        if (playerColorArgb != null && mainW > 0 && mainH > 0 && currentOffset + 4 <= data.size) {
                            val flag0 = data[currentOffset].toInt() and 0xFF
                            currentOffset += 2
                            val cmdCount = u16(data, currentOffset)
                            val cmdOffset = currentOffset + 2
                            val dataOffset = cmdOffset + cmdCount * 2
                            val prev = if ((flag0 and 0x80) != 0 && frameIndex > 0) prevPlayerColor else null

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
                                previous = prev
                            )
                            prevPlayerColor = currentPc
                        }
                    }
                }

                currentOffset = startOffset + layerLength
                val rem = (currentOffset - headerSize) and 3
                if (rem != 0) currentOffset += (4 - rem)
            }

            if (i == clampedTarget) {
                targetMain = currentMain
                targetPlayerColor = currentPc
                break
            }
        }

        val mainLayer = targetMain ?: return null
        if (mainLayer.width <= 0 || mainLayer.height <= 0) return null

        val pixels = blocksToArgb(mainLayer)

        // Composite faction playercolor tint using the BC4 playercolor mask
        if (playerColorArgb != null && targetPlayerColor != null &&
            targetPlayerColor.width == mainLayer.width &&
            targetPlayerColor.height == mainLayer.height
        ) {
            val maskPixels = blocksToArgb(targetPlayerColor)
            val tintR = (playerColorArgb ushr 16) and 0xFF
            val tintG = (playerColorArgb ushr 8) and 0xFF
            val tintB = playerColorArgb and 0xFF

            for (idx in pixels.indices) {
                val mainPx = pixels[idx]
                val mainA = (mainPx ushr 24) and 0xFF
                if (mainA == 0) continue

                val maskStrength = maskPixels[idx] and 0xFF
                if (maskStrength <= 4) continue

                val mr = (mainPx ushr 16) and 0xFF
                val mg = (mainPx ushr 8) and 0xFF
                val mb = mainPx and 0xFF

                // Preserve luminance detail from main sprite while tinting with faction color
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
                pixels[idx] = (mainA shl 24) or (outR shl 16) or (outG shl 8) or outB
            }
        }

        return DecodedSldFrame(
            width = mainLayer.width,
            height = mainLayer.height,
            hotspotX = mainLayer.hotspotX,
            hotspotY = mainLayer.hotspotY,
            frameCount = frameCount,
            argbPixels = pixels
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
        previous: DecodedLayerBlocks?
    ): DecodedLayerBlocks {
        val wBlocks = (width + 3) / 4
        val hBlocks = (height + 3) / 4
        val totalBlocks = (wBlocks * hBlocks).coerceAtLeast(0)
        val transparentBlock = IntArray(16)
        val blocks = Array(totalBlocks) { transparentBlock }

        var cOff = cmdOffset
        var dOff = dataOffset
        var blockIdx = 0

        for (c in 0 until cmdCount) {
            if (cOff + 2 > data.size) break
            val skipCount = data[cOff].toInt() and 0xFF
            val drawCount = data[cOff + 1].toInt() and 0xFF
            cOff += 2

            for (s in 0 until skipCount) {
                if (blockIdx >= totalBlocks) break
                if (previous != null) {
                    val prevIdx = mapPreviousBlockIndex(
                        width,
                        previous.width,
                        previous.height,
                        offsetX,
                        offsetY,
                        previous.offsetX,
                        previous.offsetY,
                        blockIdx
                    )
                    if (prevIdx in previous.blocks.indices) {
                        blocks[blockIdx] = previous.blocks[prevIdx]
                    }
                }
                blockIdx++
            }

            for (d in 0 until drawCount) {
                if (blockIdx >= totalBlocks || dOff + 8 > data.size) break
                blocks[blockIdx] = if (isBc4) {
                    decompressBc4Block(data, dOff)
                } else {
                    decompressBc1Block(data, dOff)
                }
                dOff += 8
                blockIdx++
            }
        }

        return DecodedLayerBlocks(
            width = width,
            height = height,
            offsetX = offsetX,
            offsetY = offsetY,
            hotspotX = hotspotX,
            hotspotY = hotspotY,
            blocks = blocks
        )
    }

    private fun decompressBc1Block(data: ByteArray, offset: Int): IntArray {
        val c0 = u16(data, offset)
        val c1 = u16(data, offset + 2)
        val palette = IntArray(4)
        DdsDecoder.fillBc1Palette(c0, c1, palette, allowAlpha = true)

        val block = IntArray(16)
        var outIdx = 0
        for (row in 0 until 4) {
            var b = data[offset + 4 + row].toInt() and 0xFF
            for (col in 0 until 4) {
                block[outIdx++] = palette[b and 0x3]
                b = b ushr 2
            }
        }
        return block
    }

    private fun decompressBc4Block(data: ByteArray, offset: Int): IntArray {
        val a0 = data[offset].toInt() and 0xFF
        val a1 = data[offset + 1].toInt() and 0xFF
        val table = IntArray(8)
        DdsDecoder.fillBc4Table(a0, a1, table)

        val block = IntArray(16)
        var outIdx = 0
        var pos = offset + 2
        for (half in 0 until 2) {
            var indices = (data[pos].toInt() and 0xFF) or
                ((data[pos + 1].toInt() and 0xFF) shl 8) or
                ((data[pos + 2].toInt() and 0xFF) shl 16)
            for (i in 0 until 8) {
                block[outIdx++] = table[indices and 0x7]
                indices = indices ushr 3
            }
            pos += 3
        }
        return block
    }

    private fun mapPreviousBlockIndex(
        width1: Int,
        width2: Int,
        height2: Int,
        offset1X: Int,
        offset1Y: Int,
        offset2X: Int,
        offset2Y: Int,
        blockIdx1: Int
    ): Int {
        val w1Blocks = width1 / 4
        val w2Blocks = width2 / 4
        val h2Blocks = height2 / 4
        if (w1Blocks <= 0 || w2Blocks <= 0 || h2Blocks <= 0) return -1

        val b1x = blockIdx1 % w1Blocks
        val b1y = blockIdx1 / w1Blocks
        val diffX = (offset1X - offset2X) / 4
        val diffY = (offset1Y - offset2Y) / 4
        val b2x = b1x + diffX
        val b2y = b1y + diffY
        if (b2x < 0 || b2x >= w2Blocks || b2y < 0 || b2y >= h2Blocks) return -1
        return b2x + b2y * w2Blocks
    }

    private fun blocksToArgb(layer: DecodedLayerBlocks): IntArray {
        val w = layer.width
        val h = layer.height
        val out = IntArray(w * h)
        var imgX = 0
        var imgY = 0
        for (block in layer.blocks) {
            var idx = 0
            for (by in 0 until 4) {
                val y = imgY + by
                if (y >= h) {
                    idx += 4
                    continue
                }
                val row = y * w
                for (bx in 0 until 4) {
                    val x = imgX + bx
                    if (x < w) {
                        out[row + x] = block[idx]
                    }
                    idx++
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

    private fun u16(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)

    private fun u32(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)
}
