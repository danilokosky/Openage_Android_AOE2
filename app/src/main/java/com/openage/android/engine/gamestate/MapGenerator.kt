package com.openage.android.engine.gamestate

import com.openage.android.engine.assets.ParsedScenarioMap
import com.openage.android.engine.assets.RmsMapSpec
import com.openage.android.engine.coord.IsoConstants
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Deterministic map generator creating distinct historical AoE2:DE battlefields per biome,
 * real `.aoe2campaign` / `.aoe2scenario` binary terrain grids, and official `.rms` Random Map Scripts.
 */
class DeterministicRng(private var state: Long) {
    fun nextFloat(): Float {
        state = (state * 6364136223846793005L + 1442695040888963407L)
        val bits = ((state ushr 40) and 0xFFFFFFL).toInt()
        return bits / 16777216f
    }

    fun nextInt(bound: Int): Int = (nextFloat() * bound).toInt().coerceIn(0, bound - 1)
}

data class GeneratedMap(
    val size: Int,
    val biome: MapBiome,
    val tiles: Array<TileCell>,
    val initialEntities: MutableList<Entity>,
    val nextEntityId: Int,
    val sourceLabel: String = biome.displayName
)

object MapGenerator {

    /**
     * Generates a playable battlefield directly from an official `.aoe2campaign` / `.aoe2scenario`
     * binary terrain and elevation grid extracted by `ScenarioAndRmsLoader`.
     */
    fun generateFromScenario(
        parsed: ParsedScenarioMap,
        seed: Long = 1453L,
        biomeOverride: MapBiome? = null
    ): GeneratedMap {
        val size = parsed.targetSize
        val biome = biomeOverride ?: parsed.dominantBiome
        val rng = DeterministicRng(seed)
        val tiles = Array(size * size) { index ->
            val x = index % size
            val y = index / size
            TileCell(
                x = x,
                y = y,
                terrain = parsed.terrains[index],
                elevation = parsed.elevations[index],
                variant = rng.nextInt(4)
            )
        }
        val (entities, nextId) = populateSettlementsAndResources(
            tiles = tiles,
            size = size,
            biome = biome,
            rng = rng,
            addWalls = false,
            addBoar = true,
            extraForest = true
        )
        return GeneratedMap(
            size = size,
            biome = biome,
            tiles = tiles,
            initialEntities = entities,
            nextEntityId = nextId,
            sourceLabel = "${parsed.sourceWidth}×${parsed.sourceHeight} (.aoe2campaign)"
        )
    }

    /**
     * Generates a skirmish map driven by an official `.rms` Random Map Script parsed from
     * `resources/_common/drs/gamedata_x2/` (`.rms` files).
     */
    fun generateFromRms(
        rms: RmsMapSpec,
        seed: Long = 1453L,
        size: Int = IsoConstants.MAP_SIZE
    ): GeneratedMap {
        val rng = DeterministicRng(seed)
        val tiles = Array(size * size) { index ->
            val x = index % size
            val y = index / size
            buildTile(
                x = x,
                y = y,
                size = size,
                biome = rms.biome,
                rng = rng,
                allowWater = rms.hasWater,
                allowHills = rms.hasElevatedHills
            )
        }
        carveConnectingRoad(tiles, size, rms.biome, allowWater = rms.hasWater)
        val (entities, nextId) = populateSettlementsAndResources(
            tiles = tiles,
            size = size,
            biome = rms.biome,
            rng = rng,
            addWalls = rms.hasWalls,
            addBoar = rms.hasBoar,
            extraForest = rms.hasForest
        )
        return GeneratedMap(
            size = size,
            biome = rms.biome,
            tiles = tiles,
            initialEntities = entities,
            nextEntityId = nextId,
            sourceLabel = "${rms.displayName} (${rms.fileName})"
        )
    }

    fun generate(
        seed: Long = 1453L,
        size: Int = IsoConstants.MAP_SIZE,
        biome: MapBiome = MapBiome.HIGHLANDS
    ): GeneratedMap {
        val rng = DeterministicRng(seed)
        val tiles = Array(size * size) { index ->
            val x = index % size
            val y = index / size
            buildTile(x, y, size, biome, rng, allowWater = true, allowHills = true)
        }
        carveConnectingRoad(tiles, size, biome, allowWater = true)
        val (entities, nextId) = populateSettlementsAndResources(
            tiles = tiles,
            size = size,
            biome = biome,
            rng = rng,
            addWalls = false,
            addBoar = true,
            extraForest = true
        )
        return GeneratedMap(size, biome, tiles, entities, nextId, biome.displayName)
    }

    private fun populateSettlementsAndResources(
        tiles: Array<TileCell>,
        size: Int,
        biome: MapBiome,
        rng: DeterministicRng,
        addWalls: Boolean,
        addBoar: Boolean,
        extraForest: Boolean
    ): Pair<MutableList<Entity>, Int> {
        val entities = mutableListOf<Entity>()
        var nextId = 1
        fun spawn(
            kind: EntityKind,
            faction: Faction,
            x: Float,
            y: Float,
            fx: Float = 1f,
            fy: Float = 1f
        ): Entity {
            val e = Entity(
                id = nextId++,
                kind = kind,
                faction = faction,
                x = x,
                y = y,
                facingX = fx,
                facingY = fy,
                rallyX = if (faction == Faction.PLAYER) x + 2.5f else x - 2.5f,
                rallyY = if (faction == Faction.PLAYER) y + 2.5f else y - 2.5f
            )
            entities.add(e)
            return e
        }

        // Player starting settlement (northwest)
        val pCx = 9.0f
        val pCy = 9.5f
        flattenArea(tiles, size, pCx.toInt(), pCy.toInt(), 5)
        spawn(EntityKind.TOWN_CENTER, Faction.PLAYER, pCx, pCy)
        spawn(EntityKind.HOUSE, Faction.PLAYER, pCx - 3.6f, pCy + 2.2f)
        spawn(EntityKind.HOUSE, Faction.PLAYER, pCx - 3.8f, pCy - 1.6f)
        spawn(EntityKind.MILL, Faction.PLAYER, pCx + 4.4f, pCy - 3.6f)

        // Starting villagers & scout facing naturally around the town center
        spawn(EntityKind.VILLAGER, Faction.PLAYER, pCx + 2.3f, pCy + 1.2f, fx = 0.8f, fy = 0.6f)
        spawn(EntityKind.VILLAGER, Faction.PLAYER, pCx + 1.1f, pCy + 2.7f, fx = -0.3f, fy = 0.9f)
        spawn(EntityKind.VILLAGER, Faction.PLAYER, pCx - 1.5f, pCy + 2.6f, fx = 0.7f, fy = -0.5f)
        spawn(EntityKind.CAVALRY, Faction.PLAYER, pCx + 3.4f, pCy - 0.8f, fx = 1f, fy = 0.8f)

        // Arena / Fortress RMS wall perimeter around player base
        if (addWalls) {
            placeBaseWallArc(entities, tiles, size, pCx, pCy, Faction.PLAYER) { nextId++ }
        }

        // Starting resources & live grazing fauna near player village
        spawnCluster(entities, tiles, size, pCx - 4.5f, pCy - 4.0f, 6, EntityKind.TREE, rng) { nextId++ }
        spawnCluster(entities, tiles, size, pCx + 5.5f, pCy - 4.2f, 4, EntityKind.BERRY_BUSH, rng) { nextId++ }
        spawnCluster(entities, tiles, size, pCx + 1.5f, pCy + 4.8f, 3, EntityKind.SHEEP, rng) { nextId++ }
        spawnCluster(entities, tiles, size, pCx - 4.2f, pCy + 5.5f, 3, EntityKind.GOLD_MINE, rng) { nextId++ }
        spawnCluster(entities, tiles, size, pCx + 5.0f, pCy + 5.5f, 2, EntityKind.STONE_MINE, rng) { nextId++ }
        if (addBoar) {
            spawnCluster(entities, tiles, size, pCx + 6.5f, pCy + 2.0f, 1, EntityKind.BOAR, rng) { nextId++ }
        }

        // Enemy settlement (southeast)
        val eCx = size - 9.5f
        val eCy = size - 10.0f
        flattenArea(tiles, size, eCx.toInt(), eCy.toInt(), 5)
        spawn(EntityKind.TOWN_CENTER, Faction.ENEMY, eCx, eCy)
        spawn(EntityKind.HOUSE, Faction.ENEMY, eCx + 3.4f, eCy - 1.8f)
        spawn(EntityKind.BARRACKS, Faction.ENEMY, eCx - 4.0f, eCy - 2.0f)
        spawn(EntityKind.WATCH_TOWER, Faction.ENEMY, eCx - 5.6f, eCy - 4.6f)
        spawn(EntityKind.VILLAGER, Faction.ENEMY, eCx - 2.2f, eCy + 1.8f, fx = -0.8f, fy = -0.5f)
        spawn(EntityKind.VILLAGER, Faction.ENEMY, eCx + 2.2f, eCy - 1.8f, fx = -0.4f, fy = 0.8f)
        spawn(EntityKind.SWORDSMAN, Faction.ENEMY, eCx - 3.6f, eCy - 3.6f, fx = -1f, fy = -1f)
        spawn(EntityKind.ARCHER, Faction.ENEMY, eCx - 2.4f, eCy - 4.2f, fx = -1f, fy = -0.7f)

        if (addWalls) {
            placeBaseWallArc(entities, tiles, size, eCx, eCy, Faction.ENEMY) { nextId++ }
        }

        // Enemy local resources
        spawnCluster(entities, tiles, size, eCx + 4.2f, eCy + 3.6f, 6, EntityKind.TREE, rng) { nextId++ }
        spawnCluster(entities, tiles, size, eCx + 3.5f, eCy - 5.5f, 3, EntityKind.GOLD_MINE, rng) { nextId++ }
        if (addBoar) {
            spawnCluster(entities, tiles, size, eCx - 6.5f, eCy - 1.5f, 1, EntityKind.BOAR, rng) { nextId++ }
        }

        // Contested central gold/stone & roaming deer herds
        spawnCluster(entities, tiles, size, size * 0.5f - 6.5f, size * 0.5f + 5.5f, 4, EntityKind.GOLD_MINE, rng) { nextId++ }
        spawnCluster(entities, tiles, size, size * 0.5f + 6.5f, size * 0.5f - 5.5f, 3, EntityKind.STONE_MINE, rng) { nextId++ }
        spawnCluster(entities, tiles, size, size * 0.36f, size * 0.44f, 3, EntityKind.DEER, rng) { nextId++ }
        spawnCluster(entities, tiles, size, size * 0.66f, size * 0.58f, 3, EntityKind.DEER, rng) { nextId++ }

        // Spawn shoals of fish in water tiles (using official a_fish_dorado_x1.sld)
        spawnFishInWater(entities, tiles, size, maxCount = 6, rng = rng) { nextId++ }

        // Biome-specific woodland groves & palm oases
        val groveCenters = when (biome) {
            MapBiome.DESERT_OASIS -> listOf(
                size * 0.5f - 4.5f to size * 0.5f - 4.5f,
                size * 0.5f + 4.5f to size * 0.5f + 4.5f,
                15f to 5f,
                6f to 22f,
                34f to 16f,
                22f to 36f
            )
            MapBiome.STEPPES -> listOf(
                14f to 5f,
                5f to 25f,
                35f to 14f,
                24f to 36f
            )
            else -> listOf(
                16f to 5f,
                5f to 22f,
                26f to 10f,
                13f to 31f,
                34f to 18f,
                22f to 36f,
                36f to 6f,
                6f to 35f
            )
        }
        val baseTrees = when (biome) {
            MapBiome.STEPPES -> 5
            MapBiome.DESERT_OASIS -> 6
            else -> 8
        }
        val treesPerGrove = if (extraForest) baseTrees else (baseTrees / 2).coerceAtLeast(3)
        for ((gx, gy) in groveCenters) {
            spawnCluster(entities, tiles, size, gx, gy, treesPerGrove, EntityKind.TREE, rng) { nextId++ }
        }

        return entities to nextId
    }

    private fun placeBaseWallArc(
        entities: MutableList<Entity>,
        tiles: Array<TileCell>,
        size: Int,
        cx: Float,
        cy: Float,
        faction: Faction,
        nextId: () -> Int
    ) {
        val dir = if (faction == Faction.PLAYER) 1 else -1
        for (i in -4..4) {
            // Leave a central gate opening
            if (i in -1..1) continue
            val wx = (cx + dir * 6f + i * 0.6f).toInt().coerceIn(2, size - 3)
            val wy = (cy + dir * 6f - i * 0.6f).toInt().coerceIn(2, size - 3)
            val cell = tiles[wy * size + wx]
            if (!cell.terrain.passable || cell.terrain == TerrainType.SHALLOWS) continue
            val x = wx + 0.5f
            val y = wy + 0.5f
            if (entities.any { hypot(it.x - x, it.y - y) < 0.9f }) continue
            entities.add(
                Entity(
                    id = nextId(),
                    kind = EntityKind.STONE_WALL,
                    faction = faction,
                    x = x,
                    y = y
                )
            )
        }
    }

    private fun spawnFishInWater(
        entities: MutableList<Entity>,
        tiles: Array<TileCell>,
        size: Int,
        maxCount: Int,
        rng: DeterministicRng,
        nextId: () -> Int
    ) {
        val waterCells = tiles.filter { it.terrain == TerrainType.WATER && it.x in 2 until size - 2 && it.y in 2 until size - 2 }
        if (waterCells.isEmpty()) return
        var placed = 0
        var attempts = 0
        while (placed < maxCount && attempts < maxCount * 10) {
            attempts++
            val cell = waterCells[rng.nextInt(waterCells.size)]
            val wx = cell.x + 0.5f
            val wy = cell.y + 0.5f
            if (entities.any { hypot(it.x - wx, it.y - wy) < 2.4f }) continue
            entities.add(
                Entity(
                    id = nextId(),
                    kind = EntityKind.FISH,
                    faction = Faction.NEUTRAL,
                    x = wx,
                    y = wy
                )
            )
            placed++
        }
    }

    private fun buildTile(
        x: Int,
        y: Int,
        size: Int,
        biome: MapBiome,
        rng: DeterministicRng,
        allowWater: Boolean = true,
        allowHills: Boolean = true
    ): TileCell {
        val nx = x.toFloat() / size
        val ny = y.toFloat() / size
        val hillNoise = if (allowHills) {
            (sin(nx * 7.8f + 0.5f) * cos(ny * 7.2f - 0.3f) +
                sin((nx + ny) * 5.2f) * 0.45f) * 0.5f
        } else {
            0f
        }

        val terrain: TerrainType
        val elevation: Float

        when (biome) {
            MapBiome.DESERT_OASIS -> {
                val distCenter = hypot(x - size * 0.5f, y - size * 0.5f)
                when {
                    allowWater && distCenter < 3.4f -> {
                        terrain = TerrainType.WATER
                        elevation = 0f
                    }
                    allowWater && distCenter < 4.7f -> {
                        terrain = TerrainType.SHALLOWS
                        elevation = 0f
                    }
                    distCenter < 6.5f -> {
                        terrain = TerrainType.SAND
                        elevation = 0f
                    }
                    hillNoise > 0.30f -> {
                        terrain = TerrainType.DIRT
                        elevation = 1.25f
                    }
                    hillNoise > 0.08f -> {
                        terrain = TerrainType.MEADOW
                        elevation = 0.55f
                    }
                    else -> {
                        terrain = TerrainType.GRASS
                        elevation = 0f
                    }
                }
            }

            MapBiome.STEPPES -> {
                val pondDist = hypot(x - size * 0.72f, y - size * 0.28f)
                when {
                    allowWater && pondDist < 2.8f -> {
                        terrain = TerrainType.WATER
                        elevation = 0f
                    }
                    allowWater && pondDist < 4.0f -> {
                        terrain = TerrainType.SAND
                        elevation = 0f
                    }
                    hillNoise > 0.36f -> {
                        terrain = TerrainType.DIRT
                        elevation = 1.1f
                    }
                    hillNoise > 0.08f -> {
                        terrain = TerrainType.MEADOW
                        elevation = 0.45f
                    }
                    else -> {
                        terrain = TerrainType.GRASS
                        elevation = 0f
                    }
                }
            }

            MapBiome.ALPINE_VALLEY -> {
                val streamCenter = (size - 1 - x) + sin(x * 0.22f) * 3.0f
                val distStream = abs(y - streamCenter)
                val crossing = hypot(x - size * 0.50f, y - size * 0.50f) < 3.6f ||
                    hypot(x - size * 0.28f, y - size * 0.70f) < 3.0f
                when {
                    allowWater && distStream < 1.35f && crossing -> {
                        terrain = TerrainType.SHALLOWS
                        elevation = 0f
                    }
                    allowWater && distStream < 1.35f -> {
                        terrain = TerrainType.WATER
                        elevation = 0f
                    }
                    allowWater && distStream < 2.35f -> {
                        terrain = TerrainType.SAND
                        elevation = 0f
                    }
                    hillNoise > 0.30f -> {
                        terrain = TerrainType.DIRT
                        elevation = 1.55f
                    }
                    hillNoise > 0.10f -> {
                        terrain = TerrainType.MEADOW
                        elevation = 0.8f
                    }
                    else -> {
                        terrain = TerrainType.GRASS
                        elevation = 0f
                    }
                }
            }

            MapBiome.RIVER_FORTRESS, MapBiome.HIGHLANDS -> {
                val riverCenter = (size - 1 - x) + sin(x * 0.24f) * 2.4f
                val distToRiver = abs(y - riverCenter)
                val riverHalfW = if (biome == MapBiome.RIVER_FORTRESS) 2.0f else 1.45f
                val ford1 = hypot(x - size * 0.34f, y - size * 0.64f) < 3.1f
                val ford2 = hypot(x - size * 0.68f, y - size * 0.32f) < 3.1f
                when {
                    allowWater && distToRiver < riverHalfW && (ford1 || ford2) -> {
                        terrain = TerrainType.SHALLOWS
                        elevation = 0f
                    }
                    allowWater && distToRiver < riverHalfW -> {
                        terrain = TerrainType.WATER
                        elevation = 0f
                    }
                    allowWater && distToRiver < riverHalfW + 1.25f -> {
                        terrain = TerrainType.SAND
                        elevation = 0f
                    }
                    ford1 || ford2 -> {
                        terrain = TerrainType.ROAD
                        elevation = 0f
                    }
                    hillNoise > 0.34f -> {
                        terrain = TerrainType.DIRT
                        elevation = 1.3f
                    }
                    hillNoise > 0.10f -> {
                        terrain = TerrainType.MEADOW
                        elevation = 0.6f
                    }
                    else -> {
                        terrain = TerrainType.GRASS
                        elevation = 0f
                    }
                }
            }
        }

        return TileCell(
            x = x,
            y = y,
            terrain = terrain,
            elevation = elevation,
            variant = rng.nextInt(4)
        )
    }

    private fun carveConnectingRoad(
        tiles: Array<TileCell>,
        size: Int,
        biome: MapBiome,
        allowWater: Boolean = true
    ) {
        val steps = size
        for (i in 0 until steps) {
            val t = i.toFloat() / steps
            val rx = (9f + (size - 18f) * t + sin(t * 6.28f) * 2.2f).toInt().coerceIn(2, size - 3)
            val ry = (10f + (size - 20f) * t - cos(t * 6.28f) * 1.4f).toInt().coerceIn(2, size - 3)
            val cell = tiles[ry * size + rx]
            if (cell.terrain != TerrainType.WATER && cell.terrain != TerrainType.SHALLOWS) {
                cell.terrain = TerrainType.ROAD
                cell.elevation = (cell.elevation * 0.45f)
            }
        }
        if (allowWater && biome == MapBiome.DESERT_OASIS) {
            for (y in 0 until size) {
                for (x in 0 until size) {
                    if (hypot(x - size * 0.5f, y - size * 0.5f) < 3.4f) {
                        tiles[y * size + x].terrain = TerrainType.WATER
                        tiles[y * size + x].elevation = 0f
                    }
                }
            }
        }
    }

    private fun flattenArea(tiles: Array<TileCell>, size: Int, cx: Int, cy: Int, radius: Int) {
        for (dy in -radius..radius) {
            for (dx in -radius..radius) {
                val tx = cx + dx
                val ty = cy + dy
                if (tx in 0 until size && ty in 0 until size) {
                    val d = hypot(dx.toFloat(), dy.toFloat())
                    if (d <= radius) {
                        val cell = tiles[ty * size + tx]
                        if (cell.terrain == TerrainType.WATER || cell.terrain == TerrainType.SHALLOWS || cell.terrain == TerrainType.DIRT) {
                            cell.terrain = TerrainType.GRASS
                        }
                        if (d < radius - 1.2f) {
                            cell.elevation = 0f
                        } else {
                            cell.elevation *= 0.4f
                        }
                    }
                }
            }
        }
    }

    private fun spawnCluster(
        entities: MutableList<Entity>,
        tiles: Array<TileCell>,
        size: Int,
        cx: Float,
        cy: Float,
        count: Int,
        kind: EntityKind,
        rng: DeterministicRng,
        nextId: () -> Int
    ) {
        var placed = 0
        var attempts = 0
        while (placed < count && attempts < count * 8) {
            attempts++
            val ox = (rng.nextFloat() - 0.5f) * 4.2f
            val oy = (rng.nextFloat() - 0.5f) * 4.2f
            val tx = (cx + ox).toInt().coerceIn(2, size - 3)
            val ty = (cy + oy).toInt().coerceIn(2, size - 3)
            val cell = tiles[ty * size + tx]
            if (!cell.terrain.passable || cell.terrain == TerrainType.SHALLOWS) continue

            val wx = tx + 0.5f
            val wy = ty + 0.5f
            val overlaps = entities.any { hypot(it.x - wx, it.y - wy) < 1.15f }
            if (overlaps) continue

            val angle = rng.nextFloat() * 6.283185f
            entities.add(
                Entity(
                    id = nextId(),
                    kind = kind,
                    faction = Faction.NEUTRAL,
                    x = wx,
                    y = wy,
                    facingX = cos(angle),
                    facingY = sin(angle)
                )
            )
            placed++
        }
    }
}
