package com.openage.android.engine.assets

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.openage.android.engine.gamestate.EntityKind
import com.openage.android.engine.gamestate.TerrainType
import java.io.File

/**
 * Runtime texture bridge mapping openage/Genie entity and terrain IDs
 * to decoded Android Bitmaps extracted from the user's official Steam copy.
 * Automatically falls back to null when no external sprite is present so the
 * procedural isometric renderer remains 100% playable before/after asset setup.
 */
class GenieAssetBridge(private val assetsRootDir: File) {

    private val bitmapCache: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    private val missingKeys = HashSet<String>()

    fun invalidate() {
        bitmapCache.evictAll()
        missingKeys.clear()
    }

    fun getEntitySprite(kind: EntityKind): Bitmap? {
        val key = "unit_${kind.genieUnitId}"
        bitmapCache.get(key)?.let { return it }
        if (missingKeys.contains(key)) return null

        val slug = kind.name.lowercase()
        val candidates = listOf(
            File(assetsRootDir, "sprites/$slug.png"),
            File(assetsRootDir, "sprites/${kind.genieUnitId}.png"),
            File(assetsRootDir, "graphics/$slug.png"),
            File(assetsRootDir, "graphics/${kind.genieUnitId}.png")
        )

        val file = candidates.firstOrNull { it.isFile }
        if (file == null) {
            missingKeys.add(key)
            return null
        }

        val decoded = BitmapFactory.decodeFile(file.absolutePath)
        if (decoded != null) {
            bitmapCache.put(key, decoded)
            return decoded
        }
        missingKeys.add(key)
        return null
    }

    fun getTerrainTexture(terrain: TerrainType): Bitmap? {
        val key = "terrain_${terrain.genieTerrainId}"
        bitmapCache.get(key)?.let { return it }
        if (missingKeys.contains(key)) return null

        val slug = terrain.name.lowercase()
        val candidates = listOf(
            File(assetsRootDir, "terrain/$slug.png"),
            File(assetsRootDir, "terrain/${terrain.genieTerrainId}.png")
        )

        val file = candidates.firstOrNull { it.isFile }
        if (file == null) {
            missingKeys.add(key)
            return null
        }

        val decoded = BitmapFactory.decodeFile(file.absolutePath)
        if (decoded != null) {
            bitmapCache.put(key, decoded)
            return decoded
        }
        missingKeys.add(key)
        return null
    }
}
