package com.openage.android.engine.assets

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.LruCache
import com.openage.android.engine.gamestate.EntityKind
import com.openage.android.engine.gamestate.Faction
import com.openage.android.engine.gamestate.TerrainType
import java.io.File

data class RenderedSprite(
    val bitmap: Bitmap,
    val hotspotX: Int,
    val hotspotY: Int
)

/**
 * Runtime asset bridge connecting the installed Classic AoE2:DE ZIP pack directly to the
 * isometric renderer, Compose menus/HUD, localization store, and Wwise audio index.
 *
 * Automatically decodes `.sld` sprites (with faction playercolor tinting), `.dds` terrain tiles
 * and UI portraits/backgrounds, and `.png` HUD icons, with graceful fallback to null when assets
 * are not yet installed.
 */
class GenieAssetBridge(val assetsRootDir: File) {

    private val spriteCache: LruCache<String, RenderedSprite> =
        object : LruCache<String, RenderedSprite>(36 * 1024) {
            override fun sizeOf(key: String, value: RenderedSprite): Int =
                (value.bitmap.byteCount / 1024).coerceAtLeast(1)
        }

    private val bitmapCache: LruCache<String, Bitmap> =
        object : LruCache<String, Bitmap>(32 * 1024) {
            override fun sizeOf(key: String, value: Bitmap): Int =
                (value.byteCount / 1024).coerceAtLeast(1)
        }

    private val missingKeys = HashSet<String>()

    val localization = LocalizationStore()
    val wwiseIndex = WwisePackIndex()

    fun invalidate() {
        spriteCache.evictAll()
        bitmapCache.evictAll()
        missingKeys.clear()
        localization.clear()
        wwiseIndex.clear()
    }

    fun reloadMetadata() {
        localization.loadFromAssetsRoot(assetsRootDir)
        wwiseIndex.scanAssetsRoot(assetsRootDir)
    }

    fun resolveFile(relativePath: String): File? {
        val direct = File(assetsRootDir, relativePath)
        if (direct.isFile) return direct
        // Case-insensitive extension fallback (.dds vs .DDS)
        val parent = direct.parentFile ?: return null
        if (!parent.isDirectory) return null
        val targetName = direct.name
        return parent.listFiles()?.firstOrNull { it.name.equals(targetName, ignoreCase = true) }
    }

    fun getEntitySprite(
        kind: EntityKind,
        faction: Faction = Faction.PLAYER,
        heroSpriteSlug: String? = null,
        isMoving: Boolean = false,
        isAttacking: Boolean = false
    ): RenderedSprite? {
        val actionSuffix = when {
            isAttacking -> "attackA"
            isMoving -> "walkA"
            else -> "idleA"
        }
        val key = "sld_${heroSpriteSlug ?: kind.name}_${faction.id}_$actionSuffix"
        spriteCache.get(key)?.let { return it }
        if (missingKeys.contains(key)) return null

        val playerColor = when (faction) {
            Faction.PLAYER -> Color.rgb(44, 114, 224)
            Faction.ENEMY -> Color.rgb(208, 48, 42)
            Faction.NEUTRAL -> null
        }

        val candidates = buildSldCandidates(kind, heroSpriteSlug, actionSuffix)
        for (relPath in candidates) {
            val file = resolveFile(relPath) ?: continue
            val decoded = SldDecoder.decodeFile(file, targetFrameIndex = 0, playerColorArgb = playerColor)
            if (decoded != null) {
                val rendered = RenderedSprite(
                    bitmap = decoded.toAndroidBitmap(),
                    hotspotX = decoded.hotspotX,
                    hotspotY = decoded.hotspotY
                )
                spriteCache.put(key, rendered)
                return rendered
            }
        }

        // Legacy PNG sprite fallback
        val slug = kind.name.lowercase()
        val pngFallback = listOf(
            "sprites/$slug.png",
            "sprites/${kind.genieUnitId}.png",
            "graphics/$slug.png"
        ).firstNotNullOfOrNull { resolveFile(it) }

        if (pngFallback != null) {
            val bmp = BitmapFactory.decodeFile(pngFallback.absolutePath)
            if (bmp != null) {
                val rendered = RenderedSprite(bmp, bmp.width / 2, bmp.height)
                spriteCache.put(key, rendered)
                return rendered
            }
        }

        missingKeys.add(key)
        return null
    }

    fun getTerrainTexture(terrain: TerrainType): Bitmap? {
        val key = "terrain_${terrain.name}"
        bitmapCache.get(key)?.let { return it }
        if (missingKeys.contains(key)) return null

        val ddsName = when (terrain) {
            TerrainType.GRASS -> "g_grs.dds"
            TerrainType.MEADOW -> "g_gr2.dds"
            TerrainType.DIRT -> "g_des.dds"
            TerrainType.ROAD -> "g_rd1.dds"
            TerrainType.SAND -> "g_bch.dds"
            TerrainType.SHALLOWS -> "g_sha.dds"
            TerrainType.WATER -> "g_wtr.dds"
        }

        val candidates = listOf(
            "resources/_common/terrain/textures/2x/$ddsName",
            "resources/_common/terrain/textures/1x/$ddsName",
            "terrain/${terrain.name.lowercase()}.png"
        )

        for (relPath in candidates) {
            val file = resolveFile(relPath) ?: continue
            val bmp = decodeImageFile(file, maxDimension = 128)
            if (bmp != null) {
                bitmapCache.put(key, bmp)
                return bmp
            }
        }

        missingKeys.add(key)
        return null
    }

    fun getUiBitmap(relativePath: String, maxDimension: Int = 720): Bitmap? {
        val key = "ui_${relativePath}_$maxDimension"
        bitmapCache.get(key)?.let { return it }
        if (missingKeys.contains(key)) return null

        val file = resolveFile(relativePath)
        if (file == null) {
            missingKeys.add(key)
            return null
        }

        val bmp = decodeImageFile(file, maxDimension = maxDimension)
        if (bmp != null) {
            bitmapCache.put(key, bmp)
            return bmp
        }
        missingKeys.add(key)
        return null
    }

    fun getHudIconForEntity(kind: EntityKind): Bitmap? {
        val path = when (kind) {
            EntityKind.TOWN_CENTER -> "widgetui/textures/ingame/buildings/028_town_center.DDS"
            EntityKind.HOUSE -> "widgetui/textures/ingame/buildings/034_house.DDS"
            EntityKind.MILL -> "widgetui/textures/ingame/buildings/019_mill_1.DDS"
            EntityKind.BARRACKS -> "widgetui/textures/ingame/buildings/002_barracks_1.DDS"
            EntityKind.WATCH_TOWER -> "widgetui/textures/ingame/buildings/025_tower.DDS"
            EntityKind.CASTLE -> "widgetui/textures/ingame/buildings/007_castle.DDS"
            EntityKind.VILLAGER -> "widgetui/textures/ingame/units/015_50730.DDS"
            EntityKind.SWORDSMAN -> "widgetui/textures/ingame/units/010_50730.DDS"
            EntityKind.ARCHER -> "widgetui/textures/ingame/units/018_50730.DDS"
            EntityKind.CAVALRY -> "widgetui/textures/ingame/units/032_50730.DDS"
            EntityKind.HERO -> "widgetui/textures/ingame/units/001_50730.DDS"
            else -> return null
        }
        return getUiBitmap(path, maxDimension = 96)
    }

    private fun decodeImageFile(file: File, maxDimension: Int): Bitmap? {
        val ext = file.extension.lowercase()
        return if (ext == "dds") {
            DdsDecoder.decodeFile(file, maxDimension = maxDimension)?.toAndroidBitmap()
        } else {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            var sample = 1
            if (maxDimension > 0 && opts.outWidth > 0 && opts.outHeight > 0) {
                var maxSide = maxOf(opts.outWidth, opts.outHeight)
                while (maxSide / sample > maxDimension * 2) {
                    sample *= 2
                }
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
        }
    }

    private fun buildSldCandidates(
        kind: EntityKind,
        heroSpriteSlug: String?,
        actionSuffix: String
    ): List<String> {
        val base = "resources/_common/drs/graphics/"
        if (!heroSpriteSlug.isNullOrBlank()) {
            return listOf(
                "$base${heroSpriteSlug}_${actionSuffix}_x1.sld",
                "$base${heroSpriteSlug}_idleA_x1.sld",
                "${base}u_cav_knight_idleA_x1.sld"
            )
        }
        return when (kind) {
            EntityKind.VILLAGER -> listOf(
                "${base}u_vil_male_villager_${actionSuffix}_x1.sld",
                "${base}u_vil_male_villager_idleA_x1.sld"
            )
            EntityKind.SWORDSMAN -> listOf(
                "${base}u_inf_manatarms_${actionSuffix}_x1.sld",
                "${base}u_inf_manatarms_idleA_x1.sld"
            )
            EntityKind.ARCHER -> listOf(
                "${base}u_arc_crossbowman_${actionSuffix}_x1.sld",
                "${base}u_arc_crossbowman_idleA_x1.sld"
            )
            EntityKind.CAVALRY -> listOf(
                "${base}u_cav_knight_${actionSuffix}_x1.sld",
                "${base}u_cav_scout_${actionSuffix}_x1.sld",
                "${base}u_cav_knight_idleA_x1.sld"
            )
            EntityKind.HERO -> listOf(
                "${base}u_inf_hero_wallace_${actionSuffix}_x1.sld",
                "${base}u_inf_hero_wallace_idleA_x1.sld"
            )
            EntityKind.TOWN_CENTER -> listOf(
                "${base}b_west_town_center_age2_x1.sld",
                "${base}b_dark_town_center_age1_x1.sld"
            )
            EntityKind.HOUSE -> listOf(
                "${base}b_west_house_age2_x1.sld",
                "${base}b_dark_house_age1_x1.sld"
            )
            EntityKind.MILL -> listOf(
                "${base}b_west_mill_age2_x1.sld",
                "${base}b_dark_mill_age1_x1.sld"
            )
            EntityKind.BARRACKS -> listOf(
                "${base}b_west_barracks_age2_x1.sld",
                "${base}b_dark_barracks_age1_x1.sld"
            )
            EntityKind.WATCH_TOWER -> listOf(
                "${base}b_west_tower_age2_x1.sld",
                "${base}b_west_tower_age3_x1.sld"
            )
            EntityKind.CASTLE -> listOf(
                "${base}b_west_castle_age3_x1.sld"
            )
            EntityKind.TREE -> listOf(
                "${base}n_tree_oak_x1.sld"
            )
            EntityKind.BERRY_BUSH -> listOf(
                "${base}n_forage_bush_x1.sld"
            )
            EntityKind.GOLD_MINE -> listOf(
                "${base}n_mine_gold_x1.sld"
            )
            EntityKind.STONE_MINE -> listOf(
                "${base}n_mine_stone_x1.sld"
            )
        }
    }
}
