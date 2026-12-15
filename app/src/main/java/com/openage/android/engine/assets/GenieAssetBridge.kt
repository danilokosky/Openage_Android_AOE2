package com.openage.android.engine.assets

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.LruCache
import com.openage.android.engine.gamestate.ArchitectureSet
import com.openage.android.engine.gamestate.EntityCategory
import com.openage.android.engine.gamestate.EntityKind
import com.openage.android.engine.gamestate.Faction
import com.openage.android.engine.gamestate.MapBiome
import com.openage.android.engine.gamestate.ProjectileKind
import com.openage.android.engine.gamestate.TerrainType
import java.io.File
import kotlin.math.PI
import kotlin.math.atan2

data class RenderedSprite(
    val bitmap: Bitmap,
    val hotspotX: Int,
    val hotspotY: Int,
    val hasShadow: Boolean = false
)

enum class UnitAnimAction(val sldSuffix: String) {
    IDLE("idleA"),
    WALK("walkA"),
    ATTACK("attackA"),
    GATHER("taskA"),
    BUILD("taskA"),
    DEATH("deathA")
}

/**
 * Decoded animated or multi-variant SLD sprite sheet cached in memory.
 */
class SldAnimationSet(
    val angleCount: Int,
    val framesByAngle: List<List<RenderedSprite>>,
    val isLoopingAnimation: Boolean,
    val approxSizeKb: Int
) {
    fun pickFrame(
        facingX: Float,
        facingY: Float,
        frameCursor: Float,
        variantSeed: Int,
        clampToLast: Boolean = false
    ): RenderedSprite? {
        if (framesByAngle.isEmpty()) return null
        val angleIdx = if (angleCount > 1) {
            SpriteDirectionMath.worldFacingToAngleIndex(facingX, facingY, framesByAngle.size)
        } else {
            0
        }
        val frames = framesByAngle[angleIdx.coerceIn(0, framesByAngle.lastIndex)]
        if (frames.isEmpty()) return null
        val frameIdx = when {
            clampToLast -> frameCursor.toInt().coerceIn(0, frames.lastIndex)
            isLoopingAnimation -> {
                val raw = frameCursor.toInt()
                ((raw % frames.size) + frames.size) % frames.size
            }
            else -> ((variantSeed % frames.size) + frames.size) % frames.size
        }
        return frames[frameIdx]
    }
}

/**
 * Pure math helpers for AoE2:DE isometric sprite direction mapping (`start_angle = 270°` = South,
 * clockwise around the compass, `mirror_mode = 0`).
 */
object SpriteDirectionMath {
    fun worldFacingToAngleIndex(facingX: Float, facingY: Float, angleCount: Int): Int {
        if (angleCount <= 1) return 0
        val fx = if (facingX == 0f && facingY == 0f) 1f else facingX
        val fy = if (facingX == 0f && facingY == 0f) 1f else facingY
        val sx = (fx - fy).toDouble()
        val sy = (fx + fy).toDouble() * 0.5
        var rad = atan2(sy, sx) - (PI * 0.5)
        val twoPi = 2.0 * PI
        while (rad < 0.0) rad += twoPi
        while (rad >= twoPi) rad -= twoPi
        val idx = ((rad / twoPi) * angleCount + 0.5).toInt() % angleCount
        return if (idx < 0) idx + angleCount else idx
    }

    fun planSampledFrames(
        totalFrameCount: Int,
        isDirectionalUnit: Boolean,
        isAnimatedProp: Boolean,
        maxAngles: Int = 8,
        maxFramesPerAngle: Int = 6
    ): SamplePlan {
        if (totalFrameCount <= 1) {
            return SamplePlan(angleCount = 1, angleFrameIndices = listOf(listOf(0)), isLooping = false)
        }

        if (isDirectionalUnit) {
            val rawAngles = when {
                totalFrameCount >= 48 && totalFrameCount % 16 == 0 -> 16
                totalFrameCount >= 24 && totalFrameCount % 8 == 0 -> 8
                totalFrameCount == 16 -> 16
                totalFrameCount == 8 -> 8
                else -> 1
            }
            val rawFramesPerAngle = (totalFrameCount / rawAngles).coerceAtLeast(1)
            val angleStep = if (rawAngles > maxAngles) rawAngles / maxAngles else 1
            val outAngles = ArrayList<List<Int>>()

            var a = 0
            while (a < rawAngles) {
                val base = a * rawFramesPerAngle
                val picked = sampleRange(base, rawFramesPerAngle, maxFramesPerAngle)
                outAngles.add(picked)
                a += angleStep
            }
            return SamplePlan(
                angleCount = outAngles.size,
                angleFrameIndices = outAngles,
                isLooping = rawFramesPerAngle > 1
            )
        }

        if (isAnimatedProp) {
            val picked = sampleRange(0, totalFrameCount, 8)
            return SamplePlan(angleCount = 1, angleFrameIndices = listOf(picked), isLooping = picked.size > 1)
        }

        val variantCount = minOf(6, totalFrameCount)
        val variants = (0 until variantCount).toList()
        return SamplePlan(angleCount = 1, angleFrameIndices = listOf(variants), isLooping = false)
    }

    private fun sampleRange(start: Int, length: Int, maxSamples: Int): List<Int> {
        if (length <= maxSamples) {
            return (0 until length).map { start + it }
        }
        val out = ArrayList<Int>(maxSamples)
        for (i in 0 until maxSamples) {
            val offset = ((i.toFloat() / maxSamples) * length).toInt().coerceIn(0, length - 1)
            out.add(start + offset)
        }
        return out.distinct()
    }
}

data class SamplePlan(
    val angleCount: Int,
    val angleFrameIndices: List<List<Int>>,
    val isLooping: Boolean
) {
    fun allUniqueIndices(): Set<Int> {
        val set = LinkedHashSet<Int>()
        for (list in angleFrameIndices) {
            set.addAll(list)
        }
        return set
    }
}

/**
 * Runtime asset bridge connecting 100% of the installed Classic AoE2:DE pack directly to the
 * isometric renderer, Compose menus/HUD, localization store, Genie DAT database, official RMS
 * map scripts, and Wwise `.pck` audio index.
 */
class GenieAssetBridge(val assetsRootDir: File) {

    private val animCache: LruCache<String, SldAnimationSet> =
        object : LruCache<String, SldAnimationSet>(64 * 1024) {
            override fun sizeOf(key: String, value: SldAnimationSet): Int =
                value.approxSizeKb.coerceAtLeast(1)
        }

    private val bitmapCache: LruCache<String, Bitmap> =
        object : LruCache<String, Bitmap>(40 * 1024) {
            override fun sizeOf(key: String, value: Bitmap): Int =
                (value.byteCount / 1024).coerceAtLeast(1)
        }

    private val missingKeys = HashSet<String>()

    val localization = LocalizationStore()
    val wwiseIndex = WwisePackIndex()

    @Volatile
    var genieDat: GenieDatSummary? = null
        private set

    @Volatile
    var installedRmsMaps: List<RmsMapSpec> = emptyList()
        private set

    fun invalidate() {
        animCache.evictAll()
        bitmapCache.evictAll()
        missingKeys.clear()
        localization.clear()
        wwiseIndex.clear()
        genieDat = null
        installedRmsMaps = emptyList()
    }

    fun reloadMetadata() {
        localization.loadFromAssetsRoot(assetsRootDir)
        wwiseIndex.scanAssetsRoot(assetsRootDir)
        genieDat = GenieDatLoader.loadFromAssetsRoot(assetsRootDir)
        installedRmsMaps = ScenarioAndRmsLoader.discoverOfficialRmsMaps(assetsRootDir)
    }

    fun resolveFile(relativePath: String): File? {
        val direct = File(assetsRootDir, relativePath)
        if (direct.isFile) return direct
        val parent = direct.parentFile ?: return null
        if (!parent.isDirectory) return null
        val targetName = direct.name
        return parent.listFiles()?.firstOrNull { it.name.equals(targetName, ignoreCase = true) }
    }

    /**
     * Returns the animated, direction-aware, age-tiered `.sld` frame for any unit, fauna,
     * building, death animation, or prop.
     */
    fun getEntitySpriteFrame(
        kind: EntityKind,
        faction: Faction = Faction.PLAYER,
        entityId: Int = 0,
        heroSpriteSlug: String? = null,
        action: UnitAnimAction = UnitAnimAction.IDLE,
        facingX: Float = 1f,
        facingY: Float = 1f,
        frameCursor: Float = 0f,
        isConstructed: Boolean = true,
        biome: MapBiome = MapBiome.HIGHLANDS,
        arch: ArchitectureSet = ArchitectureSet.WEST,
        age: Int = 2
    ): RenderedSprite? {
        val clampedAge = age.coerceIn(1, 4)
        val treeSpeciesIdx = if (kind == EntityKind.TREE) ((entityId % 4) + 4) % 4 else 0
        val archKey = if (kind.category == EntityCategory.BUILDING || kind == EntityKind.MONK) {
            if (!isConstructed) "found" else "${arch.sldPrefix}_a$clampedAge"
        } else {
            "a$clampedAge"
        }
        val cacheKey = "anim_${heroSpriteSlug ?: kind.name}_${faction.id}_${action.name}_${archKey}_${biome.name}_$treeSpeciesIdx"

        val animSet = animCache.get(cacheKey) ?: loadAnimationSet(
            cacheKey = cacheKey,
            kind = kind,
            faction = faction,
            heroSpriteSlug = heroSpriteSlug,
            action = action,
            isConstructed = isConstructed,
            biome = biome,
            arch = arch,
            age = clampedAge,
            treeSpeciesIdx = treeSpeciesIdx
        ) ?: return null

        return animSet.pickFrame(
            facingX = facingX,
            facingY = facingY,
            frameCursor = frameCursor,
            variantSeed = entityId,
            clampToLast = action == UnitAnimAction.DEATH
        )
    }

    /**
     * Decodes directional `.sld` projectile sprites (`p_arrow_x1.sld`, `p_arrow_fire_x1.sld`,
     * `p_mangonel_fire_x1.sld`, `p_rock_fire_x1.sld`).
     */
    fun getProjectileSprite(
        kind: ProjectileKind,
        dx: Float,
        dy: Float,
        frameCursor: Float
    ): RenderedSprite? {
        val cacheKey = "proj_${kind.name}"
        val animSet = animCache.get(cacheKey) ?: run {
            if (missingKeys.contains(cacheKey)) return null
            val base = "resources/_common/drs/graphics/"
            val candidates = when (kind) {
                ProjectileKind.ARROW -> listOf("${base}p_arrow_x1.sld")
                ProjectileKind.FIRE_ARROW -> listOf("${base}p_arrow_fire_x1.sld", "${base}p_arrow_x1.sld")
                ProjectileKind.BOULDER -> listOf("${base}p_mangonel_fire_x1.sld", "${base}p_rock_fire_x1.sld")
                ProjectileKind.TREBUCHET_ROCK -> listOf("${base}p_rock_fire_x1.sld", "${base}p_mangonel_fire_x1.sld")
            }
            loadRawSldAnimSet(
                cacheKey = cacheKey,
                candidates = candidates,
                playerColor = null,
                isDirectionalUnit = kind == ProjectileKind.ARROW || kind == ProjectileKind.FIRE_ARROW,
                isAnimatedProp = kind == ProjectileKind.BOULDER || kind == ProjectileKind.TREBUCHET_ROCK,
                includeShadow = false,
                maxFramesPerAngle = 4
            )
        } ?: return null

        return animSet.pickFrame(dx, dy, frameCursor, variantSeed = 0)
    }

    /**
     * Decodes destroyed building rubble sprites (`*_rubble_x1.sld`).
     */
    fun getRubbleSprite(kind: EntityKind, arch: ArchitectureSet): RenderedSprite? {
        val cacheKey = "rubble_${arch.sldPrefix}_${kind.name}"
        val animSet = animCache.get(cacheKey) ?: run {
            if (missingKeys.contains(cacheKey)) return null
            val base = "resources/_common/drs/graphics/"
            val p = arch.sldPrefix
            val candidates = when (kind) {
                EntityKind.TOWN_CENTER -> listOf("${base}${p}_town_center_age2_rubble_x1.sld", "${base}b_west_town_center_age2_rubble_x1.sld")
                EntityKind.BARRACKS, EntityKind.ARCHERY_RANGE -> listOf("${base}${p}_barracks_age2_rubble_x1.sld", "${base}b_west_barracks_age2_rubble_x1.sld")
                EntityKind.MILL, EntityKind.LUMBER_CAMP, EntityKind.MINING_CAMP -> listOf("${base}${p}_mill_age2_rubble_x1.sld", "${base}b_west_mill_age2_rubble_x1.sld")
                EntityKind.STABLE, EntityKind.CASTLE, EntityKind.SIEGE_WORKSHOP -> listOf("${base}${p}_stable_age3_rubble_x1.sld", "${base}b_west_stable_age3_rubble_x1.sld")
                else -> listOf("${base}${p}_house_age2_rubble_x1.sld", "${base}b_west_house_age2_rubble_x1.sld")
            }
            loadRawSldAnimSet(
                cacheKey = cacheKey,
                candidates = candidates,
                playerColor = null,
                isDirectionalUnit = false,
                isAnimatedProp = false,
                includeShadow = true,
                maxFramesPerAngle = 1
            )
        } ?: return null

        return animSet.pickFrame(1f, 1f, 0f, variantSeed = 0)
    }

    /**
     * Decodes soaring ambient hawks (`a_bird_hawk_flyA_x1.sld`) circling overhead.
     */
    fun getHawkFrame(vx: Float, vy: Float, frameCursor: Float): RenderedSprite? {
        val cacheKey = "ambient_hawk"
        val animSet = animCache.get(cacheKey) ?: run {
            if (missingKeys.contains(cacheKey)) return null
            loadRawSldAnimSet(
                cacheKey = cacheKey,
                candidates = listOf(
                    "resources/_common/drs/graphics/a_bird_hawk_flyA_x1.sld",
                    "resources/_common/drs/graphics/a_bird_falcon_flyA_x1.sld"
                ),
                playerColor = null,
                isDirectionalUnit = true,
                isAnimatedProp = false,
                includeShadow = false,
                maxFramesPerAngle = 5
            )
        } ?: return null

        return animSet.pickFrame(vx, vy, frameCursor, variantSeed = 0)
    }

    private fun loadRawSldAnimSet(
        cacheKey: String,
        candidates: List<String>,
        playerColor: Int?,
        isDirectionalUnit: Boolean,
        isAnimatedProp: Boolean,
        includeShadow: Boolean,
        maxFramesPerAngle: Int
    ): SldAnimationSet? {
        for (relPath in candidates) {
            val file = resolveFile(relPath) ?: continue
            val totalFrames = SldDecoder.peekFrameCount(file)
            if (totalFrames <= 0) continue
            val plan = SpriteDirectionMath.planSampledFrames(
                totalFrameCount = totalFrames,
                isDirectionalUnit = isDirectionalUnit,
                isAnimatedProp = isAnimatedProp,
                maxAngles = 8,
                maxFramesPerAngle = maxFramesPerAngle
            )
            val batch = SldDecoder.decodeFramesFile(
                file = file,
                targetIndices = plan.allUniqueIndices(),
                playerColorArgb = playerColor,
                includeShadow = includeShadow
            ) ?: continue

            var totalKb = 0
            val renderedAngles = ArrayList<List<RenderedSprite>>(plan.angleFrameIndices.size)
            for (angleList in plan.angleFrameIndices) {
                val frameList = ArrayList<RenderedSprite>(angleList.size)
                for (idx in angleList) {
                    val decoded = batch.frames[idx] ?: continue
                    val bmp = decoded.toAndroidBitmap()
                    totalKb += (bmp.byteCount / 1024).coerceAtLeast(1)
                    frameList.add(RenderedSprite(bmp, decoded.hotspotX, decoded.hotspotY, decoded.hasShadow))
                }
                if (frameList.isNotEmpty()) renderedAngles.add(frameList)
            }
            if (renderedAngles.isNotEmpty()) {
                val set = SldAnimationSet(renderedAngles.size, renderedAngles, plan.isLooping, totalKb.coerceAtLeast(1))
                animCache.put(cacheKey, set)
                return set
            }
        }
        missingKeys.add(cacheKey)
        return null
    }

    private fun loadAnimationSet(
        cacheKey: String,
        kind: EntityKind,
        faction: Faction,
        heroSpriteSlug: String?,
        action: UnitAnimAction,
        isConstructed: Boolean,
        biome: MapBiome,
        arch: ArchitectureSet,
        age: Int,
        treeSpeciesIdx: Int
    ): SldAnimationSet? {
        if (missingKeys.contains(cacheKey)) return null

        val playerColor = when (faction) {
            Faction.PLAYER -> Color.rgb(44, 114, 224)
            Faction.ENEMY -> Color.rgb(208, 48, 42)
            Faction.NEUTRAL -> null
        }

        val isDirectionalUnit = kind.category == EntityCategory.UNIT ||
            kind == EntityKind.SHEEP ||
            kind == EntityKind.DEER ||
            kind == EntityKind.BOAR
        val isAnimatedProp = (kind == EntityKind.MILL && isConstructed) || kind == EntityKind.FISH

        val candidates = buildSldCandidates(
            kind = kind,
            heroSpriteSlug = heroSpriteSlug,
            action = action,
            isConstructed = isConstructed,
            biome = biome,
            arch = arch,
            age = age,
            treeSpeciesIdx = treeSpeciesIdx
        )

        for (relPath in candidates) {
            val file = resolveFile(relPath) ?: continue
            val totalFrames = SldDecoder.peekFrameCount(file)
            if (totalFrames <= 0) continue

            val plan = SpriteDirectionMath.planSampledFrames(
                totalFrameCount = totalFrames,
                isDirectionalUnit = isDirectionalUnit,
                isAnimatedProp = isAnimatedProp,
                maxAngles = 8,
                maxFramesPerAngle = if (action == UnitAnimAction.IDLE) 5 else 6
            )
            val batch = SldDecoder.decodeFramesFile(
                file = file,
                targetIndices = plan.allUniqueIndices(),
                playerColorArgb = playerColor,
                includeShadow = true
            ) ?: continue

            var totalKb = 0
            val renderedAngles = ArrayList<List<RenderedSprite>>(plan.angleFrameIndices.size)
            for (angleList in plan.angleFrameIndices) {
                val frameList = ArrayList<RenderedSprite>(angleList.size)
                for (idx in angleList) {
                    val decoded = batch.frames[idx] ?: continue
                    val bmp = decoded.toAndroidBitmap()
                    totalKb += (bmp.byteCount / 1024).coerceAtLeast(1)
                    frameList.add(
                        RenderedSprite(
                            bitmap = bmp,
                            hotspotX = decoded.hotspotX,
                            hotspotY = decoded.hotspotY,
                            hasShadow = decoded.hasShadow
                        )
                    )
                }
                if (frameList.isNotEmpty()) {
                    renderedAngles.add(frameList)
                }
            }

            if (renderedAngles.isNotEmpty()) {
                val set = SldAnimationSet(
                    angleCount = renderedAngles.size,
                    framesByAngle = renderedAngles,
                    isLoopingAnimation = plan.isLooping,
                    approxSizeKb = totalKb.coerceAtLeast(1)
                )
                animCache.put(cacheKey, set)
                return set
            }
        }

        missingKeys.add(cacheKey)
        return null
    }

    fun getTerrainTexture(terrain: TerrainType, biome: MapBiome = MapBiome.HIGHLANDS): Bitmap? {
        val key = "terrain_${biome.name}_${terrain.name}"
        bitmapCache.get(key)?.let { return it }
        if (missingKeys.contains(key)) return null

        val ddsCandidates = terrainDdsCandidates(terrain, biome)
        for (ddsName in ddsCandidates) {
            val paths = listOf(
                "resources/_common/terrain/textures/2x/$ddsName",
                "resources/_common/terrain/textures/1x/$ddsName"
            )
            for (relPath in paths) {
                val file = resolveFile(relPath) ?: continue
                val bmp = decodeImageFile(file, maxDimension = 512)
                if (bmp != null) {
                    bitmapCache.put(key, bmp)
                    return bmp
                }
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

    /**
     * Loads civilization-themed HUD panels (`WEST`, `ORIE`, `ASIA`, `SLAV`) with `WEST` fallback.
     */
    fun getHudPanelBitmap(arch: ArchitectureSet, panelFileName: String, maxDimension: Int = 1024): Bitmap? {
        return getUiBitmap("widgetui/textures/ingame/panels/${arch.hudPanelFolder}/$panelFileName", maxDimension)
            ?: getUiBitmap("widgetui/textures/ingame/panels/WEST/$panelFileName", maxDimension)
    }

    /**
     * Loads official Age emblem (`age-1.png`..`age-4.png`) from the installed pack.
     */
    fun getAgeIcon(age: Int): Bitmap? {
        val clamped = age.coerceIn(1, 4)
        return getUiBitmap("widgetui/textures/ingame/icons/age-$clamped.png", maxDimension = 64)
    }

    fun getHudIconForEntity(kind: EntityKind): Bitmap? {
        val path = when (kind) {
            EntityKind.TOWN_CENTER -> "widgetui/textures/ingame/buildings/028_town_center.DDS"
            EntityKind.HOUSE -> "widgetui/textures/ingame/buildings/034_house.DDS"
            EntityKind.MILL -> "widgetui/textures/ingame/buildings/019_mill_1.DDS"
            EntityKind.LUMBER_CAMP -> "widgetui/textures/ingame/buildings/040_lumber_camp.DDS"
            EntityKind.MINING_CAMP -> "widgetui/textures/ingame/buildings/039_mining_camp.DDS"
            EntityKind.BARRACKS -> "widgetui/textures/ingame/buildings/002_barracks_1.DDS"
            EntityKind.ARCHERY_RANGE -> "widgetui/textures/ingame/buildings/000_archery_range_1.DDS"
            EntityKind.STABLE -> "widgetui/textures/ingame/buildings/023_stable_1.DDS"
            EntityKind.BLACKSMITH -> "widgetui/textures/ingame/buildings/004_blacksmith_1.DDS"
            EntityKind.MONASTERY -> "widgetui/textures/ingame/buildings/010_monastery_1.DDS"
            EntityKind.SIEGE_WORKSHOP -> "widgetui/textures/ingame/buildings/022_siege_workshop_2.DDS"
            EntityKind.STONE_WALL -> "widgetui/textures/ingame/buildings/031_stone_wall.DDS"
            EntityKind.WATCH_TOWER -> "widgetui/textures/ingame/buildings/025_tower.DDS"
            EntityKind.CASTLE -> "widgetui/textures/ingame/buildings/007_castle.DDS"
            EntityKind.WONDER -> "widgetui/textures/ingame/buildings/037_wonder.DDS"
            EntityKind.VILLAGER -> "widgetui/textures/ingame/units/015_50730.DDS"
            EntityKind.SWORDSMAN -> "widgetui/textures/ingame/units/010_50730.DDS"
            EntityKind.PIKEMAN -> "widgetui/textures/ingame/units/016_50730.DDS"
            EntityKind.ARCHER -> "widgetui/textures/ingame/units/018_50730.DDS"
            EntityKind.CAVALRY -> "widgetui/textures/ingame/units/032_50730.DDS"
            EntityKind.MONK -> "widgetui/textures/ingame/units/033_50730.DDS"
            EntityKind.BATTERING_RAM -> "widgetui/textures/ingame/units/029_50730.DDS"
            EntityKind.MANGONEL -> "widgetui/textures/ingame/units/027_50730.DDS"
            EntityKind.TREBUCHET -> "widgetui/textures/ingame/units/030_50730.DDS"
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
                val maxSide = maxOf(opts.outWidth, opts.outHeight)
                while (maxSide / sample > maxDimension * 2) {
                    sample *= 2
                }
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
        }
    }

    private fun terrainDdsCandidates(terrain: TerrainType, biome: MapBiome): List<String> = when (biome) {
        MapBiome.HIGHLANDS -> when (terrain) {
            TerrainType.GRASS -> listOf("g_grs.dds")
            TerrainType.MEADOW -> listOf("g_gr2.dds", "g_grs.dds")
            TerrainType.DIRT -> listOf("g_gr3.dds", "g_for.dds", "g_des.dds")
            TerrainType.ROAD -> listOf("g_rd1.dds", "g_gravel_default.dds")
            TerrainType.SAND -> listOf("g_bch.dds", "g_ds2.dds")
            TerrainType.SHALLOWS -> listOf("g_sha.dds", "g_sh2.dds")
            TerrainType.WATER -> listOf("g_wtr.dds", "g_wt2.dds")
        }
        MapBiome.RIVER_FORTRESS -> when (terrain) {
            TerrainType.GRASS -> listOf("g_grs.dds")
            TerrainType.MEADOW -> listOf("g_gr5.dds", "g_gr2.dds")
            TerrainType.DIRT -> listOf("g_gravel_default.dds", "g_gr3.dds")
            TerrainType.ROAD -> listOf("g_rd2.dds", "g_rd1.dds")
            TerrainType.SAND -> listOf("g_bch.dds")
            TerrainType.SHALLOWS -> listOf("g_sha.dds")
            TerrainType.WATER -> listOf("g_wtr.dds")
        }
        MapBiome.DESERT_OASIS -> when (terrain) {
            TerrainType.GRASS -> listOf("g_des.dds", "g_ds2.dds")
            TerrainType.MEADOW -> listOf("g_ds2.dds", "g_ds3.dds")
            TerrainType.DIRT -> listOf("g_ds3.dds", "g_ds4.dds", "g_des.dds")
            TerrainType.ROAD -> listOf("g_rd1.dds", "g_bch.dds")
            TerrainType.SAND -> listOf("g_bch.dds", "g_snd.dds", "g_des.dds")
            TerrainType.SHALLOWS -> listOf("g_sha.dds")
            TerrainType.WATER -> listOf("g_wt2.dds", "g_wtr.dds")
        }
        MapBiome.STEPPES -> when (terrain) {
            TerrainType.GRASS -> listOf("g_gr3.dds", "g_gr2.dds", "g_grs.dds")
            TerrainType.MEADOW -> listOf("g_ds4.dds", "g_gr6.dds", "g_gr2.dds")
            TerrainType.DIRT -> listOf("g_ds2.dds", "g_des.dds")
            TerrainType.ROAD -> listOf("g_gravel_default.dds", "g_rd1.dds")
            TerrainType.SAND -> listOf("g_bch.dds", "g_ds2.dds")
            TerrainType.SHALLOWS -> listOf("g_sha.dds")
            TerrainType.WATER -> listOf("g_wtr.dds")
        }
        MapBiome.ALPINE_VALLEY -> when (terrain) {
            TerrainType.GRASS -> listOf("g_gr2.dds", "g_grs.dds")
            TerrainType.MEADOW -> listOf("g_grs.dds", "g_gr4.dds")
            TerrainType.DIRT -> listOf("g_rck.dds", "g_gravel_default.dds", "g_gr3.dds")
            TerrainType.ROAD -> listOf("g_rd1.dds", "g_rd2.dds")
            TerrainType.SAND -> listOf("g_gravel_default.dds", "g_bch.dds")
            TerrainType.SHALLOWS -> listOf("g_sha.dds")
            TerrainType.WATER -> listOf("g_wtr.dds")
        }
    }

    private fun buildSldCandidates(
        kind: EntityKind,
        heroSpriteSlug: String?,
        action: UnitAnimAction,
        isConstructed: Boolean,
        biome: MapBiome,
        arch: ArchitectureSet,
        age: Int,
        treeSpeciesIdx: Int
    ): List<String> {
        val base = "resources/_common/drs/graphics/"
        val actionSuffix = action.sldSuffix

        if (!heroSpriteSlug.isNullOrBlank()) {
            return listOf(
                "$base${heroSpriteSlug}_${actionSuffix}_x1.sld",
                "$base${heroSpriteSlug}_attackA_x1.sld",
                "$base${heroSpriteSlug}_walkA_x1.sld",
                "$base${heroSpriteSlug}_idleA_x1.sld",
                "${base}u_cav_knight_${actionSuffix}_x1.sld",
                "${base}u_cav_knight_idleA_x1.sld"
            )
        }

        if (kind.category == EntityCategory.BUILDING && !isConstructed) {
            val foundation = when (kind) {
                EntityKind.TOWN_CENTER -> "b_misc_foundation_town_center_x1.sld"
                EntityKind.HOUSE -> "b_misc_foundation_house_x1.sld"
                EntityKind.MILL, EntityKind.LUMBER_CAMP, EntityKind.MINING_CAMP -> "b_misc_foundation_mill_x1.sld"
                EntityKind.BARRACKS, EntityKind.ARCHERY_RANGE, EntityKind.STABLE -> "b_misc_foundation_barracks_x1.sld"
                EntityKind.WATCH_TOWER -> "b_misc_foundation_tower_x1.sld"
                EntityKind.CASTLE, EntityKind.WONDER -> "b_misc_foundation_castle_x1.sld"
                else -> "b_misc_foundation_2x2_x1.sld"
            }
            return listOf("$base$foundation", "${base}b_misc_foundation_2x2_x1.sld")
        }

        val p = arch.sldPrefix
        return when (kind) {
            EntityKind.VILLAGER -> when (action) {
                UnitAnimAction.DEATH -> listOf(
                    "${base}u_vil_male_villager_deathA_x1.sld",
                    "${base}u_inf_militia_deathA_x1.sld"
                )
                UnitAnimAction.BUILD -> listOf(
                    "${base}u_vil_male_builder_taskA_x1.sld",
                    "${base}u_vil_male_villager_attackA_x1.sld",
                    "${base}u_vil_male_villager_idleA_x1.sld"
                )
                UnitAnimAction.GATHER -> listOf(
                    "${base}u_vil_male_lumberjack_attackA_x1.sld",
                    "${base}u_vil_male_forager_taskA_x1.sld",
                    "${base}u_vil_male_villager_attackA_x1.sld"
                )
                else -> listOf(
                    "${base}u_vil_male_villager_${actionSuffix}_x1.sld",
                    "${base}u_vil_male_villager_idleA_x1.sld"
                )
            }
            EntityKind.SWORDSMAN -> {
                val tier = when (age) {
                    1 -> "u_inf_militia"
                    2 -> "u_inf_manatarms"
                    3 -> "u_inf_twohandedswordsman"
                    else -> "u_inf_champion"
                }
                listOf(
                    "${base}${tier}_${actionSuffix}_x1.sld",
                    "${base}u_inf_manatarms_${actionSuffix}_x1.sld",
                    "${base}u_inf_militia_${actionSuffix}_x1.sld",
                    "${base}${tier}_idleA_x1.sld",
                    "${base}u_inf_manatarms_idleA_x1.sld"
                )
            }
            EntityKind.PIKEMAN -> {
                val tier = if (age >= 3) "u_inf_pikeman" else "u_inf_spearman"
                listOf(
                    "${base}${tier}_${actionSuffix}_x1.sld",
                    "${base}u_inf_pikeman_${actionSuffix}_x1.sld",
                    "${base}u_inf_spearman_${actionSuffix}_x1.sld",
                    "${base}${tier}_idleA_x1.sld"
                )
            }
            EntityKind.ARCHER -> {
                val tier = if (age >= 3) "u_arc_crossbowman" else "u_arc_archer"
                listOf(
                    "${base}${tier}_${actionSuffix}_x1.sld",
                    "${base}u_arc_crossbowman_${actionSuffix}_x1.sld",
                    "${base}u_arc_archer_${actionSuffix}_x1.sld",
                    "${base}${tier}_idleA_x1.sld"
                )
            }
            EntityKind.CAVALRY -> {
                val tier = when (age) {
                    1, 2 -> "u_cav_scout"
                    3 -> "u_cav_knight"
                    else -> "u_cav_paladin"
                }
                listOf(
                    "${base}${tier}_${actionSuffix}_x1.sld",
                    "${base}u_cav_knight_${actionSuffix}_x1.sld",
                    "${base}u_cav_scout_${actionSuffix}_x1.sld",
                    "${base}${tier}_idleA_x1.sld"
                )
            }
            EntityKind.MONK -> {
                val monkSlug = when (arch) {
                    ArchitectureSet.ORIE -> "u_monk_orie"
                    ArchitectureSet.ASIA -> "u_monk_asia"
                    else -> "u_monk_west"
                }
                listOf(
                    "${base}${monkSlug}_${actionSuffix}_x1.sld",
                    "${base}u_monk_west_${actionSuffix}_x1.sld",
                    "${base}${monkSlug}_idleA_x1.sld",
                    "${base}u_monk_west_idleA_x1.sld"
                )
            }
            EntityKind.BATTERING_RAM -> listOf(
                "${base}u_sie_battering_ram_${actionSuffix}_x1.sld",
                "${base}u_sie_battering_ram_walkA_x1.sld",
                "${base}u_sie_battering_ram_idleA_x1.sld"
            )
            EntityKind.MANGONEL -> listOf(
                "${base}u_sie_mangonel_${actionSuffix}_x1.sld",
                "${base}u_sie_mangonel_attackA_x1.sld",
                "${base}u_sie_mangonel_idleA_x1.sld"
            )
            EntityKind.TREBUCHET -> listOf(
                "${base}u_sie_mounted_trebuchet_${actionSuffix}_x1.sld",
                "${base}u_sie_mounted_trebuchet_attackA_x1.sld",
                "${base}u_sie_mounted_trebuchet_idleA_x1.sld"
            )
            EntityKind.HERO -> listOf(
                "${base}u_inf_hero_wallace_${actionSuffix}_x1.sld",
                "${base}u_inf_hero_wallace_idleA_x1.sld"
            )

            // 4-Age Buildings
            EntityKind.TOWN_CENTER -> when (age) {
                1 -> listOf("${base}b_dark_town_center_age1_x1.sld", "${base}${p}_town_center_age2_x1.sld")
                2 -> listOf("${base}${p}_town_center_age2_x1.sld", "${base}b_west_town_center_age2_x1.sld")
                3 -> listOf("${base}${p}_town_center_age3_x1.sld", "${base}${p}_town_center_age2_x1.sld")
                else -> listOf("${base}${p}_town_center_age4_x1.sld", "${base}${p}_town_center_age3_x1.sld")
            }
            EntityKind.HOUSE -> when (age) {
                1 -> listOf("${base}b_dark_house_age1_x1.sld", "${base}${p}_house_age2_x1.sld")
                2 -> listOf("${base}${p}_house_age2_x1.sld", "${base}b_west_house_age2_x1.sld")
                else -> listOf("${base}${p}_house_age3_x1.sld", "${base}${p}_house_age2_x1.sld")
            }
            EntityKind.MILL -> when (age) {
                1 -> listOf("${base}b_dark_mill_age1_x1.sld", "${base}${p}_mill_age2_x1.sld")
                2 -> listOf("${base}${p}_mill_age2_x1.sld", "${base}b_west_mill_age2_x1.sld")
                else -> listOf("${base}${p}_mill_age3_x1.sld", "${base}${p}_mill_age2_x1.sld")
            }
            EntityKind.LUMBER_CAMP -> listOf(
                "${base}${p}_lumber_camp_age2_x1.sld",
                "${base}b_dark_lumber_camp_age1_x1.sld",
                "${base}b_west_lumber_camp_age2_x1.sld"
            )
            EntityKind.MINING_CAMP -> listOf(
                "${base}${p}_mining_camp_age2_x1.sld",
                "${base}b_dark_mining_camp_age1_x1.sld",
                "${base}b_west_mining_camp_age2_x1.sld"
            )
            EntityKind.BARRACKS -> when (age) {
                1 -> listOf("${base}b_dark_barracks_age1_x1.sld", "${base}${p}_barracks_age2_x1.sld")
                2 -> listOf("${base}${p}_barracks_age2_x1.sld", "${base}b_west_barracks_age2_x1.sld")
                else -> listOf("${base}${p}_barracks_age3_x1.sld", "${base}${p}_barracks_age2_x1.sld")
            }
            EntityKind.ARCHERY_RANGE -> {
                val tier = if (age >= 3) 3 else 2
                listOf(
                    "${base}${p}_archery_range_age${tier}_x1.sld",
                    "${base}${p}_archery_range_age2_x1.sld",
                    "${base}b_west_archery_range_age2_x1.sld"
                )
            }
            EntityKind.STABLE -> {
                val tier = if (age >= 3) 3 else 2
                listOf(
                    "${base}${p}_stable_age${tier}_x1.sld",
                    "${base}${p}_stable_age2_x1.sld",
                    "${base}b_west_stable_age2_x1.sld"
                )
            }
            EntityKind.BLACKSMITH -> {
                val tier = if (age >= 3) 3 else 2
                listOf(
                    "${base}${p}_blacksmith_age${tier}_x1.sld",
                    "${base}${p}_blacksmith_age2_x1.sld",
                    "${base}b_west_blacksmith_age2_x1.sld"
                )
            }
            EntityKind.MONASTERY -> listOf(
                "${base}${p}_monastery_age3_x1.sld",
                "${base}b_west_monastery_age3_x1.sld"
            )
            EntityKind.SIEGE_WORKSHOP -> listOf(
                "${base}${p}_siege_workshop_age3_x1.sld",
                "${base}b_west_siege_workshop_age3_x1.sld"
            )
            EntityKind.STONE_WALL -> when (age) {
                1 -> listOf("${base}b_dark_wall_palisade_x1.sld", "${base}${p}_wall_stone_x1.sld")
                4 -> listOf("${base}${p}_wall_fortified_x1.sld", "${base}${p}_wall_stone_x1.sld", "${base}b_west_wall_stone_x1.sld")
                else -> listOf("${base}${p}_wall_stone_x1.sld", "${base}b_west_wall_stone_x1.sld")
            }
            EntityKind.WATCH_TOWER -> {
                val tier = age.coerceIn(2, 4)
                listOf(
                    "${base}${p}_tower_age${tier}_x1.sld",
                    "${base}${p}_tower_age3_x1.sld",
                    "${base}${p}_tower_age2_x1.sld",
                    "${base}b_west_tower_age2_x1.sld"
                )
            }
            EntityKind.CASTLE -> listOf(
                "${base}${p}_castle_age3_x1.sld",
                "${base}b_west_castle_age3_x1.sld"
            )
            EntityKind.WONDER -> when (arch) {
                ArchitectureSet.ORIE -> listOf(
                    "${base}b_orie_wonder_turks_x1.sld",
                    "${base}b_west_wonder_britons_x1.sld"
                )
                ArchitectureSet.ASIA -> listOf(
                    "${base}b_asia_wonder_chinese_x1.sld",
                    "${base}b_west_wonder_britons_x1.sld"
                )
                else -> listOf(
                    "${base}b_west_wonder_britons_x1.sld",
                    "${base}b_orie_wonder_turks_x1.sld"
                )
            }

            // Nature & Gaia Fauna
            EntityKind.TREE -> {
                val species = when (biome) {
                    MapBiome.HIGHLANDS -> listOf("n_tree_oak_x1.sld", "n_tree_spruce_x1.sld", "n_tree_pine_x1.sld", "n_tree_green_oak_x1.sld")
                    MapBiome.RIVER_FORTRESS -> listOf("n_tree_oak_x1.sld", "n_tree_green_oak_x1.sld", "n_tree_birch_x1.sld", "n_tree_willow_x1.sld")
                    MapBiome.DESERT_OASIS -> listOf("n_tree_palm_x1.sld", "n_tree_wax_palm_x1.sld", "n_tree_cypress_decorative_x1.sld", "n_tree_palm_x1.sld")
                    MapBiome.STEPPES -> listOf("n_tree_pine_x1.sld", "n_tree_birch_x1.sld", "n_tree_spruce_x1.sld", "n_tree_oak_x1.sld")
                    MapBiome.ALPINE_VALLEY -> listOf("n_tree_spruce_x1.sld", "n_tree_pine_x1.sld", "n_tree_italian_pine_x1.sld", "n_tree_oak_x1.sld")
                }
                val primary = species[treeSpeciesIdx % species.size]
                listOf("$base$primary", "${base}n_tree_oak_x1.sld")
            }
            EntityKind.BERRY_BUSH -> listOf(
                "${base}n_forage_bush_x1.sld",
                "${base}n_forage_fruit_x1.sld"
            )
            EntityKind.SHEEP -> listOf(
                "${base}a_herd_sheep_idleA_x1.sld",
                "${base}a_herd_sheep_walkA_x1.sld"
            )
            EntityKind.DEER -> listOf(
                "${base}a_hunt_deer_idleA_x1.sld",
                "${base}a_hunt_deer_walkA_x1.sld"
            )
            EntityKind.BOAR -> listOf(
                "${base}a_hunt_boar_idleA_x1.sld",
                "${base}a_hunt_boar_walkA_x1.sld"
            )
            EntityKind.FISH -> listOf(
                "${base}a_fish_dorado_x1.sld",
                "${base}a_fish_perch_x1.sld"
            )
            EntityKind.GOLD_MINE -> listOf(
                "${base}n_mine_gold_x1.sld",
                "${base}n_mine_gold_66_x1.sld"
            )
            EntityKind.STONE_MINE -> listOf(
                "${base}n_mine_stone_x1.sld"
            )
        }
    }
}
