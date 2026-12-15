package com.openage.android.engine.coord

import kotlin.math.abs

/**
 * Tile geometry constants mirroring openage's 2:1 diamond isometric projection
 * (libopenage/coord/tile.h and phys.h).
 */
object IsoConstants {
    const val TILE_WIDTH = 64f
    const val TILE_HEIGHT = 32f
    const val ELEVATION_STEP = 14f
    const val MAP_SIZE = 44
}

data class Vec2(val x: Float, val y: Float)

data class CameraState(
    var x: Float = 0f,
    var y: Float = 0f,
    var zoom: Float = 1.0f
)

object IsoCoords {
    fun worldToIso(wx: Float, wy: Float, elevation: Float = 0f): Vec2 {
        val ix = (wx - wy) * (IsoConstants.TILE_WIDTH * 0.5f)
        val iy = (wx + wy) * (IsoConstants.TILE_HEIGHT * 0.5f) - elevation * IsoConstants.ELEVATION_STEP
        return Vec2(ix, iy)
    }

    fun isoToWorld(ix: Float, iy: Float): Vec2 {
        val halfW = IsoConstants.TILE_WIDTH * 0.5f
        val halfH = IsoConstants.TILE_HEIGHT * 0.5f
        val wx = (ix / halfW + iy / halfH) * 0.5f
        val wy = (iy / halfH - ix / halfW) * 0.5f
        return Vec2(wx, wy)
    }

    fun worldToScreen(
        wx: Float,
        wy: Float,
        elevation: Float,
        camera: CameraState,
        viewportWidth: Float,
        viewportHeight: Float
    ): Vec2 {
        val iso = worldToIso(wx, wy, elevation)
        val sx = (iso.x - camera.x) * camera.zoom + viewportWidth * 0.5f
        val sy = (iso.y - camera.y) * camera.zoom + viewportHeight * 0.5f
        return Vec2(sx, sy)
    }

    fun screenToWorld(
        sx: Float,
        sy: Float,
        camera: CameraState,
        viewportWidth: Float,
        viewportHeight: Float,
        elevationAt: ((Int, Int) -> Float)? = null
    ): Vec2 {
        val ix = (sx - viewportWidth * 0.5f) / camera.zoom + camera.x
        val iy = (sy - viewportHeight * 0.5f) / camera.zoom + camera.y
        var world = isoToWorld(ix, iy)

        // Two-pass elevation refinement for accurate picking on raised hills.
        if (elevationAt != null) {
            repeat(2) {
                val tx = world.x.toInt().coerceIn(0, IsoConstants.MAP_SIZE - 1)
                val ty = world.y.toInt().coerceIn(0, IsoConstants.MAP_SIZE - 1)
                val elev = elevationAt(tx, ty)
                val adjustedIy = iy + elev * IsoConstants.ELEVATION_STEP
                world = isoToWorld(ix, adjustedIy)
            }
        }
        return world
    }

    fun clampCamera(camera: CameraState, mapSize: Int = IsoConstants.MAP_SIZE) {
        val minIsoX = -(mapSize * IsoConstants.TILE_WIDTH * 0.52f)
        val maxIsoX = mapSize * IsoConstants.TILE_WIDTH * 0.52f
        val minIsoY = -IsoConstants.TILE_HEIGHT * 4f
        val maxIsoY = mapSize * IsoConstants.TILE_HEIGHT + IsoConstants.TILE_HEIGHT * 4f

        camera.x = camera.x.coerceIn(minIsoX, maxIsoX)
        camera.y = camera.y.coerceIn(minIsoY, maxIsoY)
        camera.zoom = camera.zoom.coerceIn(0.55f, 2.2f)
    }

    fun chebyshevDistance(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        return maxOf(abs(x1 - x2), abs(y1 - y2))
    }
}
