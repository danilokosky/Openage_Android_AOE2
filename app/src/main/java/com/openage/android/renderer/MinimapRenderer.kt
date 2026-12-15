package com.openage.android.renderer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.openage.android.engine.coord.IsoCoords
import com.openage.android.engine.gamestate.EntityCategory
import com.openage.android.engine.gamestate.Faction
import com.openage.android.engine.gamestate.GameSimulation
import com.openage.android.engine.gamestate.TerrainType

/**
 * Renders the isometric diamond tactical minimap with cached terrain bitmap,
 * live unit/building markers, and camera focus indicator.
 */
class MinimapRenderer {
    private var terrainBitmap: Bitmap? = null
    private var cachedVersion: Int = -1
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun render(canvas: Canvas, sim: GameSimulation, width: Float, height: Float) {
        canvas.drawColor(Color.rgb(18, 14, 11))
        ensureTerrain(sim)

        val size = sim.mapSize.toFloat()
        val halfW = width * 0.5f
        val halfH = height * 0.5f

        terrainBitmap?.let { bmp ->
            canvas.drawBitmap(bmp, null, android.graphics.RectF(0f, 0f, width, height), null)
        }

        // Draw entities
        for (e in sim.entities) {
            val p = worldToMinimap(e.x, e.y, size, halfW, halfH)
            paint.style = Paint.Style.FILL
            paint.color = when {
                e.faction == Faction.PLAYER -> Color.rgb(74, 152, 255)
                e.faction == Faction.ENEMY -> Color.rgb(232, 74, 64)
                else -> Color.rgb(206, 178, 92)
            }
            val dotR = if (e.kind.category == EntityCategory.BUILDING) 3.2f else 2.1f
            canvas.drawCircle(p.first, p.second, dotR, paint)
        }

        // Camera indicator box
        val camWorld = IsoCoords.isoToWorld(sim.camera.x, sim.camera.y)
        val camPos = worldToMinimap(camWorld.x, camWorld.y, size, halfW, halfH)
        paint.style = Paint.Style.STROKE
        paint.color = Color.rgb(245, 224, 150)
        paint.strokeWidth = 1.6f
        val boxW = 24f / sim.camera.zoom
        val boxH = 14f / sim.camera.zoom
        canvas.drawRect(
            camPos.first - boxW * 0.5f,
            camPos.second - boxH * 0.5f,
            camPos.first + boxW * 0.5f,
            camPos.second + boxH * 0.5f,
            paint
        )
    }

    fun minimapTapToWorld(
        tapX: Float,
        tapY: Float,
        width: Float,
        height: Float,
        mapSize: Int
    ): Pair<Float, Float> {
        val nx = (tapX - width * 0.5f) / (width * 0.46f)
        val ny = (tapY - height * 0.06f) / (height * 0.88f)
        val wx = ((ny + nx) * 0.5f * mapSize).coerceIn(1f, mapSize - 2f)
        val wy = ((ny - nx) * 0.5f * mapSize).coerceIn(1f, mapSize - 2f)
        return wx to wy
    }

    private fun worldToMinimap(
        wx: Float,
        wy: Float,
        size: Float,
        halfW: Float,
        halfH: Float
    ): Pair<Float, Float> {
        val mx = halfW + ((wx - wy) / size) * (halfW * 0.92f)
        val my = (halfH * 0.12f) + ((wx + wy) / (size * 2f)) * (halfH * 1.76f)
        return mx to my
    }

    private fun ensureTerrain(sim: GameSimulation) {
        if (terrainBitmap != null && cachedVersion == sim.terrainVersion) return
        val w = 180
        val h = 110
        terrainBitmap?.recycle()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(18, 14, 11))

        val p = Paint()
        val size = sim.mapSize.toFloat()
        for (y in 0 until sim.mapSize) {
            for (x in 0 until sim.mapSize) {
                val t = sim.tiles[y * sim.mapSize + x].terrain
                p.color = when (t) {
                    TerrainType.WATER -> Color.rgb(34, 82, 126)
                    TerrainType.SHALLOWS -> Color.rgb(66, 126, 138)
                    TerrainType.SAND -> Color.rgb(168, 146, 98)
                    TerrainType.ROAD -> Color.rgb(144, 128, 96)
                    TerrainType.DIRT -> Color.rgb(122, 98, 68)
                    TerrainType.MEADOW -> Color.rgb(92, 126, 62)
                    TerrainType.GRASS -> Color.rgb(74, 112, 54)
                }
                val pos = worldToMinimap(x.toFloat(), y.toFloat(), size, w * 0.5f, h * 0.5f)
                c.drawRect(pos.first - 2f, pos.second - 1.5f, pos.first + 2f, pos.second + 1.5f, p)
            }
        }
        terrainBitmap = bmp
        cachedVersion = sim.terrainVersion
    }

    fun release() {
        terrainBitmap?.recycle()
        terrainBitmap = null
        cachedVersion = -1
    }
}
