package com.openage.android.engine.gamestate

import com.openage.android.engine.coord.IsoConstants
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Deterministic map generator creating an Arabia/Highland-inspired isometric battlefield
 * with a central river, twin stone shallows fords, rolling hills, forest groves,
 * and balanced starting towns for both factions.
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
    val tiles: Array<TileCell>,
    val initialEntities: MutableList<Entity>,
    val nextEntityId: Int
)

object MapGenerator {
    fun generate(seed: Long = 1453L, size: Int = IsoConstants.MAP_SIZE): GeneratedMap {
        val rng = DeterministicRng(seed)
        val tiles = Array(size * size) { index ->
            val x = index % size
            val y = index / size
            val tile = buildTile(x, y, size, rng)
            tile
        }

        val entities = mutableListOf<Entity>()
        var nextId = 1
        fun spawn(kind: EntityKind, faction: Faction, x: Float, y: Float): Entity {
            val e = Entity(
                id = nextId++,
                kind = kind,
                faction = faction,
                x = x,
                y = y,
                rallyX = if (faction == Faction.PLAYER) x + 2.5f else x - 2.5f,
                rallyY = if (faction == Faction.PLAYER) y + 2.5f else y - 2.5f
            )
            entities.add(e)
            return e
        }

        // Player starting settlement (northwest valley)
        val pCx = 8.5f
        val pCy = 9.5f
        flattenArea(tiles, size, pCx.toInt(), pCy.toInt(), 5)
        spawn(EntityKind.TOWN_CENTER, Faction.PLAYER, pCx, pCy)
        spawn(EntityKind.HOUSE, Faction.PLAYER, pCx - 3.5f, pCy + 2.0f)
        spawn(EntityKind.VILLAGER, Faction.PLAYER, pCx + 2.4f, pCy + 1.4f)
        spawn(EntityKind.VILLAGER, Faction.PLAYER, pCx + 1.4f, pCy + 2.6f)
        spawn(EntityKind.VILLAGER, Faction.PLAYER, pCx - 1.6f, pCy + 2.7f)
        spawn(EntityKind.CAVALRY, Faction.PLAYER, pCx + 3.2f, pCy - 1.2f)

        // Starting resources near player TC
        spawnCluster(entities, tiles, size, pCx - 4f, pCy - 3f, 5, EntityKind.TREE, rng) { nextId++ }
        spawnCluster(entities, tiles, size, pCx + 5f, pCy - 4f, 4, EntityKind.BERRY_BUSH, rng) { nextId++ }
        spawnCluster(entities, tiles, size, pCx - 4f, pCy + 5.5f, 3, EntityKind.GOLD_MINE, rng) { nextId++ }
        spawnCluster(entities, tiles, size, pCx + 4.5f, pCy + 5.5f, 2, EntityKind.STONE_MINE, rng) { nextId++ }

        // Enemy settlement (southeast highlands)
        val eCx = size - 9.5f
        val eCy = size - 10.5f
        flattenArea(tiles, size, eCx.toInt(), eCy.toInt(), 5)
        spawn(EntityKind.TOWN_CENTER, Faction.ENEMY, eCx, eCy)
        spawn(EntityKind.BARRACKS, Faction.ENEMY, eCx - 4.0f, eCy - 2.0f)
        spawn(EntityKind.WATCH_TOWER, Faction.ENEMY, eCx - 5.5f, eCy - 4.5f)
        spawn(EntityKind.VILLAGER, Faction.ENEMY, eCx - 2.2f, eCy + 1.8f)
        spawn(EntityKind.VILLAGER, Faction.ENEMY, eCx + 2.2f, eCy - 1.8f)
        spawn(EntityKind.SWORDSMAN, Faction.ENEMY, eCx - 3.6f, eCy - 3.6f)
        spawn(EntityKind.ARCHER, Faction.ENEMY, eCx - 2.4f, eCy - 4.2f)

        // Enemy local resources
        spawnCluster(entities, tiles, size, eCx + 4f, eCy + 3.5f, 5, EntityKind.TREE, rng) { nextId++ }
        spawnCluster(entities, tiles, size, eCx + 3.5f, eCy - 5.5f, 3, EntityKind.GOLD_MINE, rng) { nextId++ }

        // Contested central gold/stone & ambient forests
        spawnCluster(entities, tiles, size, size * 0.5f - 6f, size * 0.5f + 5f, 4, EntityKind.GOLD_MINE, rng) { nextId++ }
        spawnCluster(entities, tiles, size, size * 0.5f + 6f, size * 0.5f - 5f, 3, EntityKind.STONE_MINE, rng) { nextId++ }

        // Decorative woodland groves away from bases and river
        val groveCenters = listOf(
            16f to 5f,
            5f to 22f,
            26f to 10f,
            13f to 31f,
            34f to 18f,
            22f to 36f
        )
        for ((gx, gy) in groveCenters) {
            spawnCluster(entities, tiles, size, gx, gy, 7, EntityKind.TREE, rng) { nextId++ }
        }

        return GeneratedMap(size, tiles, entities, nextId)
    }

    private fun buildTile(x: Int, y: Int, size: Int, rng: DeterministicRng): TileCell {
        val nx = x.toFloat() / size
        val ny = y.toFloat() / size

        // Diagonal winding river separating northwest and southeast
        val riverCenter = (size - 1 - x) + sin(x * 0.24f) * 2.4f
        val distToRiver = abs(y - riverCenter)

        // Two stone shallows fords across the river
        val ford1 = hypot(x - size * 0.34f, y - size * 0.64f) < 2.9f
        val ford2 = hypot(x - size * 0.68f, y - size * 0.32f) < 2.9f

        val hillNoise =
            (sin(nx * 9.5f + 0.6f) * cos(ny * 8.5f - 0.4f) +
                sin((nx + ny) * 6.0f) * 0.5f) * 0.5f

        val terrain: TerrainType
        val elevation: Float

        when {
            distToRiver < 1.85f && (ford1 || ford2) -> {
                terrain = TerrainType.SHALLOWS
                elevation = 0f
            }
            distToRiver < 1.85f -> {
                terrain = TerrainType.WATER
                elevation = 0f
            }
            distToRiver < 3.1f -> {
                terrain = TerrainType.SAND
                elevation = 0f
            }
            ford1 || ford2 -> {
                terrain = TerrainType.ROAD
                elevation = 0f
            }
            hillNoise > 0.38f -> {
                terrain = TerrainType.DIRT
                elevation = 1.6f
            }
            hillNoise > 0.14f -> {
                terrain = TerrainType.MEADOW
                elevation = 0.8f
            }
            else -> {
                terrain = TerrainType.GRASS
                elevation = 0f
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

    private fun flattenArea(tiles: Array<TileCell>, size: Int, cx: Int, cy: Int, radius: Int) {
        for (dy in -radius..radius) {
            for (dx in -radius..radius) {
                val tx = cx + dx
                val ty = cy + dy
                if (tx in 0 until size && ty in 0 until size) {
                    if (hypot(dx.toFloat(), dy.toFloat()) <= radius) {
                        val cell = tiles[ty * size + tx]
                        cell.terrain = if (hypot(dx.toFloat(), dy.toFloat()) < 2.5f) TerrainType.DIRT else TerrainType.GRASS
                        cell.elevation = 0f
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
            val ox = (rng.nextFloat() - 0.5f) * 3.8f
            val oy = (rng.nextFloat() - 0.5f) * 3.8f
            val tx = (cx + ox).toInt().coerceIn(2, size - 3)
            val ty = (cy + oy).toInt().coerceIn(2, size - 3)
            val cell = tiles[ty * size + tx]
            if (!cell.terrain.passable || cell.terrain == TerrainType.SHALLOWS) continue

            val wx = tx + 0.5f
            val wy = ty + 0.5f
            val overlaps = entities.any { hypot(it.x - wx, it.y - wy) < 1.15f }
            if (overlaps) continue

            entities.add(
                Entity(
                    id = nextId(),
                    kind = kind,
                    faction = Faction.NEUTRAL,
                    x = wx,
                    y = wy
                )
            )
            placed++
        }
    }
}
