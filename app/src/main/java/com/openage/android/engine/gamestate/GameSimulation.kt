package com.openage.android.engine.gamestate

import com.openage.android.engine.assets.CampaignCatalog
import com.openage.android.engine.assets.CampaignMissionSpec
import com.openage.android.engine.assets.CampaignObjectiveType
import com.openage.android.engine.assets.RmsMapSpec
import com.openage.android.engine.assets.ScenarioAndRmsLoader
import com.openage.android.engine.coord.CameraState
import com.openage.android.engine.coord.IsoConstants
import com.openage.android.engine.coord.IsoCoords
import com.openage.android.engine.coord.Vec2
import com.openage.android.engine.curve.ContinuousFloatCurve
import com.openage.android.engine.pathfinding.FlowField
import com.openage.android.engine.pathfinding.FlowFieldPathfinder
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Pure Kotlin real-time strategy simulation engine for openage Android.
 * Supports all 4 Classic Age of Kings ages, real `.aoe2campaign` & `.rms` maps,
 * Blacksmith upgrades, Monk healing, Siege splash & building damage, death corpses,
 * destroyed building rubble, and ambient hawks.
 */
class GameSimulation(
    seed: Long = 1453L,
    val mapSize: Int = IsoConstants.MAP_SIZE
) {
    var tiles: Array<TileCell>
        private set
    val entities: MutableList<Entity> = mutableListOf()
    val projectiles: MutableList<Projectile> = mutableListOf()
    val corpses: MutableList<CorpseEffect> = mutableListOf()
    val rubbles: MutableList<RubbleEffect> = mutableListOf()
    val ambientBirds: MutableList<AmbientBird> = mutableListOf()
    val ripples: MutableList<GroundRipple> = mutableListOf()
    val floatingTexts: MutableList<FloatingText> = mutableListOf()

    val playerResources = ResourcePool(wood = 260, food = 260, gold = 160, stone = 150)
    val enemyResources = ResourcePool(wood = 240, food = 240, gold = 140, stone = 120)

    var playerAge: Int = 1
        private set
    var enemyAge: Int = 1
        private set
    var playerBlacksmithLevel: Int = 0
        private set
    var activeMapSourceLabel: String = MapBiome.HIGHLANDS.displayName
        private set

    val camera = CameraState()
    val pathfinder = FlowFieldPathfinder(mapSize)
    var activeFlowField: FlowField? = null
        private set

    var elapsedTime: Double = 0.0
        private set
    var status: GameStatus = GameStatus.TITLE
    var mode: GameMode = GameMode.SKIRMISH
    var paused: Boolean = false
    var showFlowField: Boolean = false
    var terrainVersion: Int = 1
        private set

    var pendingBuildKind: EntityKind? = null
    var editorBrush: EditorBrush = EditorBrush.GRASS
    var activeMission: CampaignMissionSpec? = null
        private set
    var biome: MapBiome = MapBiome.HIGHLANDS
        private set

    // Openage-inspired economy history curve (time-indexed total player wealth)
    val economyCurve = ContinuousFloatCurve(830f)

    var onSound: ((SoundEvent) -> Unit)? = null

    private var nextEntityId: Int = 1
    private var nextProjectileId: Int = 1
    private var aiDecisionTimer: Float = 0f
    private var economySampleTimer: Float = 0f

    init {
        val map = MapGenerator.generate(seed, mapSize, biome)
        tiles = map.tiles
        entities.addAll(map.initialEntities)
        nextEntityId = map.nextEntityId
        activeMapSourceLabel = map.sourceLabel
        spawnAmbientHawks(seed)
        centerCameraOnPlayerBase()
    }

    fun ageNamePtBr(age: Int = playerAge): String = when (age) {
        1 -> "Idade das Trevas"
        2 -> "Idade Feudal"
        3 -> "Idade dos Castelos"
        else -> "Idade Imperial"
    }

    fun nextAgeCost(currentAge: Int = playerAge): ResourcePool? = when (currentAge) {
        1 -> ResourcePool(wood = 0, food = 350, gold = 0, stone = 0)
        2 -> ResourcePool(wood = 0, food = 500, gold = 200, stone = 0)
        3 -> ResourcePool(wood = 0, food = 700, gold = 500, stone = 0)
        else -> null
    }

    fun blacksmithUpgradeCost(): ResourcePool? = when (playerBlacksmithLevel) {
        0 -> ResourcePool(wood = 0, food = 120, gold = 60, stone = 0)
        1 -> ResourcePool(wood = 0, food = 200, gold = 120, stone = 0)
        2 -> ResourcePool(wood = 0, food = 320, gold = 220, stone = 0)
        else -> null
    }

    fun advanceAge(faction: Faction = Faction.PLAYER): Boolean {
        val currentAge = if (faction == Faction.PLAYER) playerAge else enemyAge
        val cost = nextAgeCost(currentAge) ?: return false
        val pool = if (faction == Faction.PLAYER) playerResources else enemyResources
        if (!pool.canAffordCost(cost)) return false

        pool.spendCost(cost)
        val newAge = (currentAge + 1).coerceAtMost(4)
        if (faction == Faction.PLAYER) {
            playerAge = newAge
        } else {
            enemyAge = newAge
        }

        // Reinforce buildings and troops as civilization advances in era
        for (e in entities) {
            if (e.faction == faction && e.hp > 0f) {
                if (e.kind.category == EntityCategory.BUILDING) {
                    val bonus = e.kind.maxHp * 0.15f
                    e.maxHp += bonus
                    e.hp = (e.hp + bonus).coerceAtMost(e.maxHp)
                } else if (e.kind.category == EntityCategory.UNIT && e.kind != EntityKind.VILLAGER) {
                    e.maxHp += 10f
                    e.hp = (e.hp + 10f).coerceAtMost(e.maxHp)
                }
            }
        }

        if (faction == Faction.PLAYER) {
            val tc = entities.firstOrNull { it.faction == Faction.PLAYER && it.kind == EntityKind.TOWN_CENTER }
            floatingTexts.add(
                FloatingText(
                    x = tc?.x ?: 9f,
                    y = (tc?.y ?: 9f) - 1.2f,
                    text = "Era: ${ageNamePtBr(newAge)}!",
                    colorArgb = 0xFFFFD86B.toInt(),
                    maxAge = 2.0f
                )
            )
            onSound?.invoke(SoundEvent.AGE_UP)
        }
        return true
    }

    fun researchBlacksmithUpgrade(): Boolean {
        val cost = blacksmithUpgradeCost() ?: return false
        if (!playerResources.canAffordCost(cost)) return false
        playerResources.spendCost(cost)
        playerBlacksmithLevel++

        for (e in entities) {
            if (e.faction == Faction.PLAYER && e.kind.category == EntityCategory.UNIT && e.kind != EntityKind.VILLAGER) {
                e.maxHp += 15f
                e.hp = (e.hp + 15f).coerceAtMost(e.maxHp)
            }
        }

        val bs = entities.firstOrNull { it.faction == Faction.PLAYER && it.kind == EntityKind.BLACKSMITH }
        floatingTexts.add(
            FloatingText(
                x = bs?.x ?: 9f,
                y = (bs?.y ?: 9f) - 1.0f,
                text = "Forja Nível $playerBlacksmithLevel (+3 ATQ, +15 HP)",
                colorArgb = 0xFF9DE388.toInt(),
                maxAge = 1.8f
            )
        )
        onSound?.invoke(SoundEvent.AGE_UP)
        return true
    }

    fun reset(
        seed: Long = System.currentTimeMillis() and 0xFFFFL,
        startMode: GameMode = GameMode.SKIRMISH,
        mapBiome: MapBiome = MapBiome.HIGHLANDS,
        rmsSpec: RmsMapSpec? = null
    ) {
        val map = if (rmsSpec != null) {
            MapGenerator.generateFromRms(rmsSpec, seed, mapSize)
        } else {
            MapGenerator.generate(seed, mapSize, mapBiome)
        }
        applyGeneratedMap(map, seed, startMode)
    }

    private fun applyGeneratedMap(map: GeneratedMap, seed: Long, startMode: GameMode) {
        biome = map.biome
        activeMapSourceLabel = map.sourceLabel
        tiles = map.tiles
        entities.clear()
        entities.addAll(map.initialEntities)
        projectiles.clear()
        corpses.clear()
        rubbles.clear()
        ripples.clear()
        floatingTexts.clear()
        nextEntityId = map.nextEntityId
        nextProjectileId = 1
        activeFlowField = null
        elapsedTime = 0.0
        aiDecisionTimer = 0f
        economySampleTimer = 0f
        pendingBuildKind = null
        activeMission = null
        playerAge = 1
        enemyAge = 1
        playerBlacksmithLevel = 0
        mode = startMode
        paused = false
        status = GameStatus.PLAYING

        playerResources.wood = 260
        playerResources.food = 260
        playerResources.gold = 160
        playerResources.stone = 150

        enemyResources.wood = 240
        enemyResources.food = 240
        enemyResources.gold = 140
        enemyResources.stone = 120

        spawnAmbientHawks(seed)
        terrainVersion++
        centerCameraOnPlayerBase()
    }

    private fun spawnAmbientHawks(seed: Long) {
        ambientBirds.clear()
        val rng = DeterministicRng(seed xor 0x5A3CL)
        for (i in 0 until 4) {
            val angle = rng.nextFloat() * 6.283185f
            val speed = 1.6f + rng.nextFloat() * 0.9f
            ambientBirds.add(
                AmbientBird(
                    x = 5f + rng.nextFloat() * (mapSize - 10f),
                    y = 5f + rng.nextFloat() * (mapSize - 10f),
                    vx = kotlin.math.cos(angle) * speed,
                    vy = kotlin.math.sin(angle) * speed,
                    phase = rng.nextFloat() * 6.28f
                )
            )
        }
    }

    fun startCampaignMission(
        mission: CampaignMissionSpec,
        assetsRootDir: File? = null
    ) {
        val missionBiome = CampaignCatalog.biomeForCampaign(mission.campaignId)
        val parsedScenario = if (assetsRootDir != null) {
            val archivePath = CampaignCatalog.classicCampaigns
                .firstOrNull { it.id == mission.campaignId }
                ?.campaignArchivePath
            if (archivePath != null) {
                ScenarioAndRmsLoader.loadScenarioMapFromCampaign(
                    assetsRootDir = assetsRootDir,
                    campaignArchiveRelPath = archivePath,
                    missionZeroBasedIndex = (mission.missionNumber - 1).coerceAtLeast(0),
                    targetSize = mapSize
                )
            } else {
                null
            }
        } else {
            null
        }

        val map = if (parsedScenario != null) {
            MapGenerator.generateFromScenario(parsedScenario, mission.seed, biomeOverride = missionBiome)
        } else {
            MapGenerator.generate(mission.seed, mapSize, missionBiome)
        }
        applyGeneratedMap(map, mission.seed, GameMode.CAMPAIGN)
        activeMission = mission

        // Set authentic historical starting age for the campaign mission
        val startAge = when {
            mission.campaignId == "cam1" && mission.missionNumber <= 2 -> 1
            mission.campaignId == "cam1" && mission.missionNumber <= 5 -> 2
            mission.enemyStrength >= 3 -> 3
            else -> 2
        }
        playerAge = startAge
        enemyAge = startAge

        playerResources.wood = mission.startWood
        playerResources.food = mission.startFood
        playerResources.gold = mission.startGold
        playerResources.stone = mission.startStone

        val playerTc = entities.firstOrNull { it.faction == Faction.PLAYER && it.kind == EntityKind.TOWN_CENTER }
        val baseX = playerTc?.x ?: 9f
        val baseY = playerTc?.y ?: 9f

        // Spawn iconic campaign Hero
        val heroSpot = if (playerTc != null) findSpawnSpotNear(playerTc) else Vec2(baseX + 2f, baseY + 2f)
        val hero = Entity(
            id = nextEntityId++,
            kind = EntityKind.HERO,
            faction = Faction.PLAYER,
            x = heroSpot.x,
            y = heroSpot.y,
            customName = mission.heroName,
            heroSpriteSlug = mission.heroSpriteSlug,
            selected = true
        )
        entities.add(hero)

        // Spawn starting campaign army near base
        mission.startingArmy.forEachIndexed { idx, kind ->
            val ox = 2.4f + (idx % 3) * 0.9f
            val oy = 1.6f + (idx / 3) * 0.9f
            val tx = (baseX + ox).coerceIn(2f, mapSize - 3f)
            val ty = (baseY + oy).coerceIn(2f, mapSize - 3f)
            if (tiles[ty.toInt() * mapSize + tx.toInt()].terrain.passable) {
                entities.add(
                    Entity(
                        id = nextEntityId++,
                        kind = kind,
                        faction = Faction.PLAYER,
                        x = tx,
                        y = ty
                    )
                )
            }
        }

        // Scale enemy garrison by mission strength
        val enemyTc = entities.firstOrNull { it.faction == Faction.ENEMY && it.kind == EntityKind.TOWN_CENTER }
        if (enemyTc != null) {
            val extraGuards = (mission.enemyStrength * 2).coerceIn(0, 6)
            for (i in 0 until extraGuards) {
                val kind = when (i % 3) {
                    0 -> EntityKind.SWORDSMAN
                    1 -> EntityKind.ARCHER
                    else -> EntityKind.PIKEMAN
                }
                val spot = findSpawnSpotNear(enemyTc)
                entities.add(
                    Entity(
                        id = nextEntityId++,
                        kind = kind,
                        faction = Faction.ENEMY,
                        x = (spot.x + (i % 3) * 0.5f).coerceIn(2f, mapSize - 3f),
                        y = (spot.y + (i / 3) * 0.5f).coerceIn(2f, mapSize - 3f)
                    )
                )
            }
            if (mission.enemyStrength >= 3) {
                placeBuildingFoundation(
                    EntityKind.CASTLE,
                    (enemyTc.x - 4f).coerceIn(3f, mapSize - 4f),
                    (enemyTc.y - 2f).coerceIn(3f, mapSize - 4f),
                    faction = Faction.ENEMY,
                    instant = true
                )
            }
        }
        centerCameraOnPlayerBase()
    }

    fun centerCameraOnPlayerBase() {
        val tc = entities.firstOrNull { it.faction == Faction.PLAYER && it.kind == EntityKind.TOWN_CENTER }
        val targetX = tc?.x ?: 8.5f
        val targetY = tc?.y ?: 9.5f
        val iso = IsoCoords.worldToIso(targetX, targetY, elevationAt(targetX.toInt(), targetY.toInt()))
        camera.x = iso.x
        camera.y = iso.y
        camera.zoom = 1.05f
    }

    fun elevationAt(tx: Int, ty: Int): Float {
        val x = tx.coerceIn(0, mapSize - 1)
        val y = ty.coerceIn(0, mapSize - 1)
        return tiles[y * mapSize + x].elevation
    }

    fun populationUsed(faction: Faction): Int =
        entities.filter { it.faction == faction && it.kind.category == EntityCategory.UNIT }
            .sumOf { it.kind.popCost } +
            entities.filter { it.faction == faction && it.kind.category == EntityCategory.BUILDING }
                .sumOf { b -> b.trainQueue.sumOf { it.kind.popCost } }

    fun populationCap(faction: Faction): Int =
        entities.filter { it.faction == faction && it.kind.category == EntityCategory.BUILDING && it.isConstructed }
            .sumOf { it.kind.popProvided }
            .coerceAtMost(80)

    fun selectedEntities(): List<Entity> = entities.filter { it.selected }

    fun clearSelection() {
        for (e in entities) e.selected = false
    }

    fun selectSingleAt(wx: Float, wy: Float): Entity? {
        val picked = findEntityNear(wx, wy, 1.35f)
        clearSelection()
        if (picked != null) {
            picked.selected = true
            onSound?.invoke(SoundEvent.SELECT)
        }
        return picked
    }

    fun selectInWorldRect(minX: Float, minY: Float, maxX: Float, maxY: Float): Int {
        clearSelection()
        var count = 0
        for (e in entities) {
            if (e.faction == Faction.PLAYER && e.kind.category == EntityCategory.UNIT) {
                if (e.x in minX..maxX && e.y in minY..maxY) {
                    e.selected = true
                    count++
                }
            }
        }
        if (count == 0) {
            for (e in entities) {
                if (e.faction == Faction.PLAYER && e.kind.category == EntityCategory.BUILDING) {
                    if (e.x in minX..maxX && e.y in minY..maxY) {
                        e.selected = true
                        count++
                        break
                    }
                }
            }
        }
        if (count > 0) onSound?.invoke(SoundEvent.SELECT)
        return count
    }

    fun selectIdleVillager(): Entity? {
        val idle = entities.firstOrNull {
            it.faction == Faction.PLAYER &&
                it.kind == EntityKind.VILLAGER &&
                it.orderType == UnitOrderType.IDLE
        } ?: return null
        clearSelection()
        idle.selected = true
        val iso = IsoCoords.worldToIso(idle.x, idle.y, elevationAt(idle.x.toInt(), idle.y.toInt()))
        camera.x = iso.x
        camera.y = iso.y
        onSound?.invoke(SoundEvent.SELECT)
        return idle
    }

    fun findEntityNear(wx: Float, wy: Float, maxDist: Float): Entity? {
        var best: Entity? = null
        var bestDist = maxDist
        for (e in entities) {
            val d = hypot(e.x - wx, e.y - wy) - e.kind.radius * 0.65f
            if (d < bestDist) {
                bestDist = d
                best = e
            }
        }
        return best
    }

    fun issueSmartCommand(wx: Float, wy: Float) {
        val selected = selectedEntities().filter { it.faction == Faction.PLAYER }
        if (selected.isEmpty()) return

        val units = selected.filter { it.kind.category == EntityCategory.UNIT }
        val buildings = selected.filter { it.kind.category == EntityCategory.BUILDING }

        if (units.isEmpty() && buildings.isNotEmpty()) {
            for (b in buildings) {
                b.rallyX = wx.coerceIn(1f, mapSize - 2f)
                b.rallyY = wy.coerceIn(1f, mapSize - 2f)
            }
            ripples.add(GroundRipple(wx, wy, 0xFFE5B94E.toInt()))
            onSound?.invoke(SoundEvent.MOVE_ORDER)
            return
        }

        val targetEntity = findEntityNear(wx, wy, 1.3f)

        // Heal friendly wounded unit with selected Monks
        if (targetEntity != null &&
            targetEntity.faction == Faction.PLAYER &&
            targetEntity.kind.category == EntityCategory.UNIT &&
            targetEntity.hp < targetEntity.maxHp
        ) {
            val monks = units.filter { it.kind == EntityKind.MONK && it.id != targetEntity.id }
            if (monks.isNotEmpty()) {
                for (m in monks) {
                    m.orderType = UnitOrderType.HEAL
                    m.targetEntityId = targetEntity.id
                    m.waypoints.clear()
                }
                ripples.add(GroundRipple(targetEntity.x, targetEntity.y, 0xFF7BE88A.toInt()))
                onSound?.invoke(SoundEvent.MOVE_ORDER)
                return
            }
        }

        // Attack enemy
        if (targetEntity != null && targetEntity.faction == Faction.ENEMY) {
            val attackers = units.filter { it.kind != EntityKind.MONK }
            if (attackers.isNotEmpty()) {
                for (u in attackers) {
                    u.orderType = UnitOrderType.ATTACK
                    u.targetEntityId = targetEntity.id
                    u.waypoints.clear()
                }
                ripples.add(GroundRipple(targetEntity.x, targetEntity.y, 0xFFD94A38.toInt()))
                onSound?.invoke(SoundEvent.ATTACK_ORDER)
                return
            }
        }

        // Gather resource (villagers)
        if (targetEntity != null && targetEntity.kind.category == EntityCategory.RESOURCE) {
            var assigned = false
            for (u in units) {
                if (u.kind == EntityKind.VILLAGER) {
                    u.orderType = UnitOrderType.GATHER
                    u.targetEntityId = targetEntity.id
                    assignPath(u, targetEntity.x, targetEntity.y, targetEntity.id)
                    assigned = true
                }
            }
            if (assigned) {
                ripples.add(GroundRipple(targetEntity.x, targetEntity.y, 0xFF63C76B.toInt()))
                onSound?.invoke(SoundEvent.MOVE_ORDER)
                return
            }
        }

        // Assist unfinished building construction
        if (targetEntity != null && targetEntity.faction == Faction.PLAYER && !targetEntity.isConstructed) {
            var assigned = false
            for (u in units) {
                if (u.kind == EntityKind.VILLAGER) {
                    u.orderType = UnitOrderType.BUILD
                    u.targetEntityId = targetEntity.id
                    assignPath(u, targetEntity.x, targetEntity.y, targetEntity.id)
                    assigned = true
                }
            }
            if (assigned) {
                ripples.add(GroundRipple(targetEntity.x, targetEntity.y, 0xFFE5B94E.toInt()))
                onSound?.invoke(SoundEvent.MOVE_ORDER)
                return
            }
        }

        // Standard move command with formation spread + flow field update
        val clampedX = wx.coerceIn(1f, mapSize - 2f)
        val clampedY = wy.coerceIn(1f, mapSize - 2f)
        activeFlowField = pathfinder.computeFlowField(tiles, entities, clampedX.toInt(), clampedY.toInt())

        val cols = kotlin.math.ceil(kotlin.math.sqrt(units.size.toDouble())).toInt().coerceAtLeast(1)
        units.forEachIndexed { idx, u ->
            val row = idx / cols
            val col = idx % cols
            val ox = (col - (cols - 1) * 0.5f) * 0.95f
            val oy = (row - (units.size / cols) * 0.5f) * 0.95f
            val destX = (clampedX + ox).coerceIn(1f, mapSize - 2f)
            val destY = (clampedY + oy).coerceIn(1f, mapSize - 2f)
            u.orderType = UnitOrderType.MOVE
            u.targetEntityId = null
            u.targetX = destX
            u.targetY = destY
            assignPath(u, destX, destY)
        }
        ripples.add(GroundRipple(clampedX, clampedY, 0xFF72C97D.toInt()))
        onSound?.invoke(SoundEvent.MOVE_ORDER)
    }

    fun trainUnit(buildingId: Int, unitKind: EntityKind): Boolean {
        val building = entities.firstOrNull { it.id == buildingId && it.isConstructed } ?: return false
        val factionAge = if (building.faction == Faction.PLAYER) playerAge else enemyAge
        if (unitKind.minAge > factionAge) return false
        val pool = if (building.faction == Faction.PLAYER) playerResources else enemyResources
        if (!pool.canAfford(unitKind)) return false
        if (populationUsed(building.faction) + unitKind.popCost > populationCap(building.faction)) return false
        if (building.trainQueue.size >= 5) return false

        pool.spend(unitKind)
        building.trainQueue.addLast(TrainingItem(unitKind, unitKind.trainTime, unitKind.trainTime))
        return true
    }

    fun canPlaceBuilding(kind: EntityKind, tx: Int, ty: Int): Boolean {
        val half = kind.footprint / 2
        for (dy in -half..half) {
            for (dx in -half..half) {
                val x = tx + dx
                val y = ty + dy
                if (x !in 1 until mapSize - 1 || y !in 1 until mapSize - 1) return false
                val cell = tiles[y * mapSize + x]
                if (!cell.terrain.passable || cell.terrain == TerrainType.SHALLOWS) return false
            }
        }
        val wx = tx + 0.5f
        val wy = ty + 0.5f
        val minClearance = kind.radius + 0.55f
        return entities.none { hypot(it.x - wx, it.y - wy) < (it.kind.radius + minClearance) * 0.72f }
    }

    fun placeBuildingFoundation(
        kind: EntityKind,
        wx: Float,
        wy: Float,
        faction: Faction = Faction.PLAYER,
        instant: Boolean = false
    ): Entity? {
        val factionAge = if (faction == Faction.PLAYER) playerAge else enemyAge
        if (!instant && kind.minAge > factionAge) return null

        val tx = wx.toInt().coerceIn(2, mapSize - 3)
        val ty = wy.toInt().coerceIn(2, mapSize - 3)
        if (!canPlaceBuilding(kind, tx, ty)) return null

        val pool = if (faction == Faction.PLAYER) playerResources else enemyResources
        if (!instant && !pool.canAfford(kind)) return null
        if (!instant) pool.spend(kind)

        val foundation = Entity(
            id = nextEntityId++,
            kind = kind,
            faction = faction,
            x = tx + 0.5f,
            y = ty + 0.5f,
            hp = if (instant) kind.maxHp else kind.maxHp * 0.15f,
            maxHp = kind.maxHp,
            constructionProgress = if (instant) 1f else 0.08f,
            isConstructed = instant,
            rallyX = (tx + 2.5f).coerceIn(1f, mapSize - 2f),
            rallyY = (ty + 2.5f).coerceIn(1f, mapSize - 2f)
        )
        entities.add(foundation)

        if (!instant && faction == Faction.PLAYER) {
            val builders = selectedEntities().filter { it.faction == Faction.PLAYER && it.kind == EntityKind.VILLAGER }
                .ifEmpty {
                    listOfNotNull(
                        entities.filter { it.faction == Faction.PLAYER && it.kind == EntityKind.VILLAGER }
                            .minByOrNull { hypot(it.x - foundation.x, it.y - foundation.y) }
                    )
                }
            for (v in builders) {
                v.orderType = UnitOrderType.BUILD
                v.targetEntityId = foundation.id
                assignPath(v, foundation.x, foundation.y, foundation.id)
            }
            pendingBuildKind = null
            ripples.add(GroundRipple(foundation.x, foundation.y, 0xFFE5B94E.toInt()))
        }
        return foundation
    }

    fun applyEditorBrush(wx: Float, wy: Float) {
        val tx = wx.toInt().coerceIn(1, mapSize - 2)
        val ty = wy.toInt().coerceIn(1, mapSize - 2)
        val cell = tiles[ty * mapSize + tx]
        when (editorBrush) {
            EditorBrush.GRASS -> {
                cell.terrain = TerrainType.GRASS
                terrainVersion++
            }
            EditorBrush.ROAD -> {
                cell.terrain = TerrainType.ROAD
                terrainVersion++
            }
            EditorBrush.WATER -> {
                cell.terrain = TerrainType.WATER
                cell.elevation = 0f
                terrainVersion++
            }
            EditorBrush.RAISE_HILL -> {
                if (cell.terrain != TerrainType.WATER) {
                    cell.elevation = (cell.elevation + 0.6f).coerceAtMost(2.4f)
                    terrainVersion++
                }
            }
            EditorBrush.LOWER_HILL -> {
                cell.elevation = (cell.elevation - 0.6f).coerceAtLeast(0f)
                terrainVersion++
            }
            EditorBrush.PLACE_TREE -> spawnEditorEntity(EntityKind.TREE, Faction.NEUTRAL, tx + 0.5f, ty + 0.5f)
            EditorBrush.PLACE_GOLD -> spawnEditorEntity(EntityKind.GOLD_MINE, Faction.NEUTRAL, tx + 0.5f, ty + 0.5f)
            EditorBrush.PLACE_VILLAGER -> spawnEditorEntity(EntityKind.VILLAGER, Faction.PLAYER, tx + 0.5f, ty + 0.5f)
            EditorBrush.PLACE_SWORDSMAN -> spawnEditorEntity(EntityKind.SWORDSMAN, Faction.PLAYER, tx + 0.5f, ty + 0.5f)
            EditorBrush.PLACE_ENEMY -> spawnEditorEntity(EntityKind.SWORDSMAN, Faction.ENEMY, tx + 0.5f, ty + 0.5f)
        }
    }

    private fun spawnEditorEntity(kind: EntityKind, faction: Faction, wx: Float, wy: Float) {
        val cell = tiles[wy.toInt() * mapSize + wx.toInt()]
        if (!cell.terrain.passable) return
        if (entities.any { hypot(it.x - wx, it.y - wy) < 0.7f }) return
        entities.add(Entity(id = nextEntityId++, kind = kind, faction = faction, x = wx, y = wy))
    }

    fun step(dtRaw: Float) {
        if (status != GameStatus.PLAYING || paused) return
        val dt = dtRaw.coerceIn(0f, 0.08f)
        elapsedTime += dt

        // Update visual effects, death animations, rubble, and soaring hawks
        ripples.forEach { it.age += dt }
        ripples.removeAll { it.age >= it.maxAge }
        floatingTexts.forEach { it.age += dt }
        floatingTexts.removeAll { it.age >= it.maxAge }
        corpses.forEach { it.age += dt }
        corpses.removeAll { it.age >= it.maxAge }
        rubbles.forEach { it.age += dt }
        rubbles.removeAll { it.age >= it.maxAge }
        updateAmbientBirds(dt)

        val snapshot = entities.toList()
        for (entity in snapshot) {
            if (entity.hp <= 0f) continue
            if (entity.hitFlash > 0f) entity.hitFlash = (entity.hitFlash - dt * 3.5f).coerceAtLeast(0f)
            if (entity.attackTimer > 0f) entity.attackTimer = (entity.attackTimer - dt).coerceAtLeast(0f)

            when (entity.kind.category) {
                EntityCategory.UNIT -> updateUnit(entity, dt)
                EntityCategory.BUILDING -> updateBuilding(entity, dt)
                EntityCategory.RESOURCE -> Unit
            }
        }

        updateProjectiles(dt)
        separateOverlappingUnits(dt)

        // Spawn authentic death animations (`*_deathA_x1.sld`) and rubble (`*_rubble_x1.sld`) before cleanup
        val deadIter = entities.iterator()
        while (deadIter.hasNext()) {
            val e = deadIter.next()
            if (e.hp <= 0f) {
                if (e.kind.category == EntityCategory.UNIT) {
                    val ageTier = if (e.faction == Faction.ENEMY) enemyAge else playerAge
                    corpses.add(
                        CorpseEffect(
                            kind = e.kind,
                            faction = e.faction,
                            x = e.x,
                            y = e.y,
                            facingX = e.facingX,
                            facingY = e.facingY,
                            heroSpriteSlug = e.heroSpriteSlug,
                            ageTier = ageTier
                        )
                    )
                } else if (e.kind.category == EntityCategory.BUILDING) {
                    val arch = if (e.faction == Faction.ENEMY) biome.enemyArch else biome.primaryArch
                    rubbles.add(RubbleEffect(kind = e.kind, arch = arch, x = e.x, y = e.y))
                }
                deadIter.remove()
            } else if (e.kind.category == EntityCategory.RESOURCE && e.resourceLeft <= 0) {
                deadIter.remove()
            }
        }

        // Enemy AI commander (skirmish & campaign modes)
        if (mode == GameMode.SKIRMISH || mode == GameMode.CAMPAIGN) {
            aiDecisionTimer += dt
            if (aiDecisionTimer >= 2.2f) {
                aiDecisionTimer = 0f
                runEnemyAi()
            }
            checkVictoryDefeat()
        }

        economySampleTimer += dt
        if (economySampleTimer >= 1.5f) {
            economySampleTimer = 0f
            val totalWealth = (playerResources.wood + playerResources.food + playerResources.gold + playerResources.stone).toFloat()
            economyCurve.set(elapsedTime, totalWealth)
        }
    }

    private fun updateAmbientBirds(dt: Float) {
        for (bird in ambientBirds) {
            bird.phase += dt * 7.5f
            bird.x += bird.vx * dt
            bird.y += bird.vy * dt
            if (bird.x < 2f) {
                bird.x = 2f
                bird.vx = abs(bird.vx)
            } else if (bird.x > mapSize - 2f) {
                bird.x = mapSize - 2f
                bird.vx = -abs(bird.vx)
            }
            if (bird.y < 2f) {
                bird.y = 2f
                bird.vy = abs(bird.vy)
            } else if (bird.y > mapSize - 2f) {
                bird.y = mapSize - 2f
                bird.vy = -abs(bird.vy)
            }
        }
    }

    private fun updateUnit(unit: Entity, dt: Float) {
        when (unit.orderType) {
            UnitOrderType.IDLE -> {
                unit.animPhase += dt * 3.5f
                if (unit.kind == EntityKind.MONK) {
                    val woundedAlly = findClosestWoundedAlly(unit, unit.kind.sightRadius)
                    if (woundedAlly != null) {
                        unit.orderType = UnitOrderType.HEAL
                        unit.targetEntityId = woundedAlly.id
                    }
                } else if (unit.kind != EntityKind.VILLAGER) {
                    val nearbyEnemy = findClosestEnemy(unit, unit.kind.sightRadius)
                    if (nearbyEnemy != null) {
                        unit.orderType = UnitOrderType.ATTACK
                        unit.targetEntityId = nearbyEnemy.id
                    }
                }
            }

            UnitOrderType.MOVE -> {
                val arrived = followWaypoints(unit, dt)
                if (arrived) {
                    unit.orderType = UnitOrderType.IDLE
                }
            }

            UnitOrderType.HEAL -> {
                val ally = entities.firstOrNull {
                    it.id == unit.targetEntityId && it.hp > 0f && it.hp < it.maxHp
                }
                if (ally == null) {
                    unit.targetEntityId = null
                    unit.orderType = UnitOrderType.IDLE
                    return
                }
                val dist = hypot(ally.x - unit.x, ally.y - unit.y)
                if (dist > unit.kind.attackRange) {
                    if (unit.waypoints.isEmpty()) assignPath(unit, ally.x, ally.y, ally.id)
                    followWaypoints(unit, dt)
                } else {
                    unit.waypoints.clear()
                    unit.facingX = ally.x - unit.x
                    unit.facingY = ally.y - unit.y
                    unit.animPhase += dt * 5f
                    if (unit.attackTimer <= 0f) {
                        unit.attackTimer = unit.kind.attackCooldown
                        ally.hp = (ally.hp + 12f).coerceAtMost(ally.maxHp)
                        if (unit.faction == Faction.PLAYER) {
                            floatingTexts.add(FloatingText(ally.x, ally.y - 0.7f, "+12 HP", 0xFF7BE88A.toInt()))
                        }
                    }
                }
            }

            UnitOrderType.GATHER -> {
                val res = entities.firstOrNull { it.id == unit.targetEntityId && it.resourceLeft > 0 }
                if (res == null) {
                    val nextRes = entities
                        .filter { it.kind.category == EntityCategory.RESOURCE && it.resourceLeft > 0 && it.kind != EntityKind.FISH }
                        .minByOrNull { hypot(it.x - unit.x, it.y - unit.y) }
                    if (nextRes != null && hypot(nextRes.x - unit.x, nextRes.y - unit.y) < 10f) {
                        unit.targetEntityId = nextRes.id
                        assignPath(unit, nextRes.x, nextRes.y, nextRes.id)
                    } else {
                        unit.orderType = UnitOrderType.IDLE
                    }
                    return
                }

                val dist = hypot(res.x - unit.x, res.y - unit.y)
                val gatherReach = res.kind.radius + unit.kind.radius + if (res.kind == EntityKind.FISH) 1.4f else 0.55f
                if (dist > gatherReach) {
                    if (unit.waypoints.isEmpty()) assignPath(unit, res.x, res.y, res.id)
                    followWaypoints(unit, dt)
                } else {
                    unit.waypoints.clear()
                    unit.facingX = res.x - unit.x
                    unit.facingY = res.y - unit.y
                    unit.animPhase += dt * 7f
                    unit.gatherTimer += dt
                    if (unit.gatherTimer >= 0.85f) {
                        unit.gatherTimer = 0f
                        val take = minOf(5, res.resourceLeft)
                        res.resourceLeft -= take
                        unit.carryKind = res.kind.resourceKind
                        unit.carryAmount += take
                        if (unit.carryAmount >= 15 || res.resourceLeft <= 0) {
                            unit.orderType = UnitOrderType.RETURN_RESOURCE
                            val dropOff = findNearestDropOff(unit)
                            if (dropOff != null) {
                                assignPath(unit, dropOff.x, dropOff.y, dropOff.id)
                            }
                        }
                    }
                }
            }

            UnitOrderType.RETURN_RESOURCE -> {
                val dropOff = findNearestDropOff(unit)
                if (dropOff == null) {
                    unit.orderType = UnitOrderType.IDLE
                    return
                }
                val dist = hypot(dropOff.x - unit.x, dropOff.y - unit.y)
                if (dist > dropOff.kind.radius + unit.kind.radius + 0.7f) {
                    if (unit.waypoints.isEmpty()) assignPath(unit, dropOff.x, dropOff.y, dropOff.id)
                    followWaypoints(unit, dt)
                } else {
                    val kind = unit.carryKind
                    if (kind != null && unit.carryAmount > 0) {
                        val pool = if (unit.faction == Faction.PLAYER) playerResources else enemyResources
                        pool.add(kind, unit.carryAmount)
                        if (unit.faction == Faction.PLAYER) {
                            floatingTexts.add(
                                FloatingText(
                                    dropOff.x,
                                    dropOff.y - 0.8f,
                                    "+${unit.carryAmount} ${kind.label}",
                                    0xFFF0D27A.toInt()
                                )
                            )
                            onSound?.invoke(SoundEvent.DEPOSIT)
                        }
                    }
                    unit.carryAmount = 0
                    val res = entities.firstOrNull { it.id == unit.targetEntityId && it.resourceLeft > 0 }
                    if (res != null) {
                        unit.orderType = UnitOrderType.GATHER
                        assignPath(unit, res.x, res.y, res.id)
                    } else {
                        unit.orderType = UnitOrderType.IDLE
                    }
                }
            }

            UnitOrderType.BUILD -> {
                val site = entities.firstOrNull { it.id == unit.targetEntityId && !it.isConstructed }
                if (site == null) {
                    unit.orderType = UnitOrderType.IDLE
                    return
                }
                val dist = hypot(site.x - unit.x, site.y - unit.y)
                if (dist > site.kind.radius + unit.kind.radius + 0.75f) {
                    if (unit.waypoints.isEmpty()) assignPath(unit, site.x, site.y, site.id)
                    followWaypoints(unit, dt)
                } else {
                    unit.waypoints.clear()
                    unit.animPhase += dt * 8f
                    site.constructionProgress = (site.constructionProgress + dt * 0.24f).coerceAtMost(1f)
                    site.hp = (site.maxHp * (0.15f + 0.85f * site.constructionProgress)).coerceAtMost(site.maxHp)
                    if (site.constructionProgress >= 1f) {
                        site.isConstructed = true
                        site.hp = site.maxHp
                        unit.orderType = UnitOrderType.IDLE
                        if (site.faction == Faction.PLAYER) {
                            floatingTexts.add(
                                FloatingText(site.x, site.y - 1f, "${site.kind.displayName} Construída", 0xFF9DE388.toInt())
                            )
                            onSound?.invoke(SoundEvent.BUILD_COMPLETE)
                            if (site.kind == EntityKind.WONDER && mode == GameMode.SKIRMISH) {
                                status = GameStatus.VICTORY
                                onSound?.invoke(SoundEvent.VICTORY)
                            }
                        }
                    }
                }
            }

            UnitOrderType.ATTACK -> {
                val target = entities.firstOrNull { it.id == unit.targetEntityId && it.hp > 0f }
                if (target == null) {
                    unit.targetEntityId = null
                    unit.orderType = UnitOrderType.IDLE
                    return
                }
                val dist = hypot(target.x - unit.x, target.y - unit.y)
                val effectiveRange = unit.kind.attackRange + target.kind.radius
                if (dist > effectiveRange) {
                    if (unit.waypoints.isEmpty() || hypot(target.x - unit.targetX, target.y - unit.targetY) > 1.8f) {
                        unit.targetX = target.x
                        unit.targetY = target.y
                        assignPath(unit, target.x, target.y, target.id)
                    }
                    followWaypoints(unit, dt)
                } else {
                    unit.waypoints.clear()
                    unit.facingX = target.x - unit.x
                    unit.facingY = target.y - unit.y
                    if (unit.attackTimer <= 0f) {
                        unit.attackTimer = unit.kind.attackCooldown
                        unit.animPhase += 1.5f
                        val bonusAtk = if (unit.faction == Faction.PLAYER && unit.kind != EntityKind.VILLAGER) {
                            playerBlacksmithLevel * 3f
                        } else {
                            0f
                        }
                        when (unit.kind) {
                            EntityKind.ARCHER -> {
                                spawnProjectile(
                                    source = unit,
                                    target = target,
                                    damage = unit.kind.attack + bonusAtk,
                                    kind = if (playerAge >= 4 && unit.faction == Faction.PLAYER) ProjectileKind.FIRE_ARROW else ProjectileKind.ARROW
                                )
                                onSound?.invoke(SoundEvent.BOW_SHOT)
                            }
                            EntityKind.MANGONEL -> {
                                spawnProjectile(
                                    source = unit,
                                    target = target,
                                    damage = unit.kind.attack + bonusAtk,
                                    kind = ProjectileKind.BOULDER,
                                    duration = 0.72f,
                                    splashRadius = 1.7f,
                                    buildingMult = 1.6f
                                )
                                onSound?.invoke(SoundEvent.BOW_SHOT)
                            }
                            EntityKind.TREBUCHET -> {
                                spawnProjectile(
                                    source = unit,
                                    target = target,
                                    damage = unit.kind.attack + bonusAtk,
                                    kind = ProjectileKind.TREBUCHET_ROCK,
                                    duration = 0.95f,
                                    splashRadius = 2.0f,
                                    buildingMult = 2.6f
                                )
                                onSound?.invoke(SoundEvent.BOW_SHOT)
                            }
                            else -> {
                                var dmg = unit.kind.attack + bonusAtk
                                if (unit.kind == EntityKind.BATTERING_RAM && target.kind.category == EntityCategory.BUILDING) {
                                    dmg *= 3.0f
                                } else if (unit.kind == EntityKind.PIKEMAN && target.kind == EntityKind.CAVALRY) {
                                    dmg *= 2.0f
                                }
                                applyDamage(target, dmg)
                                onSound?.invoke(SoundEvent.SWORD_HIT)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun updateBuilding(building: Entity, dt: Float) {
        if (!building.isConstructed) return

        val head = building.trainQueue.firstOrNull()
        if (head != null) {
            head.remainingTime -= dt
            if (head.remainingTime <= 0f) {
                building.trainQueue.removeFirst()
                val spawnPos = findSpawnSpotNear(building)
                val bonusHp = if (building.faction == Faction.PLAYER && head.kind != EntityKind.VILLAGER) {
                    playerBlacksmithLevel * 15f
                } else {
                    0f
                }
                val unit = Entity(
                    id = nextEntityId++,
                    kind = head.kind,
                    faction = building.faction,
                    x = spawnPos.x,
                    y = spawnPos.y,
                    hp = head.kind.maxHp + bonusHp,
                    maxHp = head.kind.maxHp + bonusHp
                )
                entities.add(unit)
                if (hypot(building.rallyX - spawnPos.x, building.rallyY - spawnPos.y) > 0.75f) {
                    unit.orderType = UnitOrderType.MOVE
                    unit.targetX = building.rallyX
                    unit.targetY = building.rallyY
                    assignPath(unit, building.rallyX, building.rallyY)
                }
                if (building.faction == Faction.PLAYER) {
                    floatingTexts.add(
                        FloatingText(building.x, building.y - 1.1f, "${head.kind.displayName} Pronto", 0xFFD9C07A.toInt())
                    )
                    onSound?.invoke(SoundEvent.UNIT_READY)
                }
            }
        }

        // Defensive arrow fire (Town Center, Watch Tower & Castle)
        if (building.kind.attack > 0f && building.attackTimer <= 0f) {
            val enemy = findClosestEnemy(building, building.kind.attackRange)
            if (enemy != null) {
                building.attackTimer = building.kind.attackCooldown
                val arrowKind = if (building.kind == EntityKind.CASTLE) ProjectileKind.FIRE_ARROW else ProjectileKind.ARROW
                spawnProjectile(building, enemy, building.kind.attack, arrowKind)
                onSound?.invoke(SoundEvent.BOW_SHOT)
            }
        }
    }

    private fun spawnProjectile(
        source: Entity,
        target: Entity,
        damage: Float = source.kind.attack,
        kind: ProjectileKind = ProjectileKind.ARROW,
        duration: Float = 0.45f,
        splashRadius: Float = 0f,
        buildingMult: Float = 1f
    ) {
        projectiles.add(
            Projectile(
                id = nextProjectileId++,
                faction = source.faction,
                x = source.x,
                y = source.y,
                startX = source.x,
                startY = source.y,
                targetX = target.x,
                targetY = target.y,
                targetEntityId = target.id,
                damage = damage,
                duration = duration,
                kind = kind,
                splashRadius = splashRadius,
                buildingDamageMultiplier = buildingMult
            )
        )
    }

    private fun updateProjectiles(dt: Float) {
        val iter = projectiles.iterator()
        while (iter.hasNext()) {
            val p = iter.next()
            p.progress += dt / p.duration
            p.x = p.startX + (p.targetX - p.startX) * p.progress.coerceAtMost(1f)
            p.y = p.startY + (p.targetY - p.startY) * p.progress.coerceAtMost(1f)
            if (p.progress >= 1f) {
                if (p.splashRadius > 0f) {
                    for (e in entities) {
                        if (e.faction != Faction.NEUTRAL && e.faction != p.faction && e.hp > 0f) {
                            val d = hypot(e.x - p.targetX, e.y - p.targetY)
                            if (d <= p.splashRadius + e.kind.radius) {
                                val falloff = (1f - (d / (p.splashRadius + e.kind.radius + 0.5f)) * 0.45f).coerceIn(0.45f, 1f)
                                val mult = if (e.kind.category == EntityCategory.BUILDING) p.buildingDamageMultiplier else 1f
                                applyDamage(e, p.damage * falloff * mult)
                            }
                        }
                    }
                    ripples.add(GroundRipple(p.targetX, p.targetY, 0xFFFF8C32.toInt(), maxAge = 0.7f))
                } else {
                    val target = entities.firstOrNull { it.id == p.targetEntityId && it.hp > 0f }
                    if (target != null) {
                        val mult = if (target.kind.category == EntityCategory.BUILDING) p.buildingDamageMultiplier else 1f
                        applyDamage(target, p.damage * mult)
                    }
                }
                iter.remove()
            }
        }
    }

    private fun applyDamage(target: Entity, amount: Float) {
        target.hp = (target.hp - amount).coerceAtLeast(0f)
        target.hitFlash = 1f
    }

    private fun followWaypoints(unit: Entity, dt: Float): Boolean {
        val next = unit.waypoints.firstOrNull() ?: return true
        val dx = next.x - unit.x
        val dy = next.y - unit.y
        val dist = hypot(dx, dy)
        if (dist < 0.14f) {
            unit.waypoints.removeFirst()
            return unit.waypoints.isEmpty()
        }

        val tx = unit.x.toInt().coerceIn(0, mapSize - 1)
        val ty = unit.y.toInt().coerceIn(0, mapSize - 1)
        val terrainFactor = 1f / tiles[ty * mapSize + tx].terrain.moveCost.coerceAtLeast(0.8f)
        val step = minOf(dist, unit.kind.moveSpeed * terrainFactor * dt)
        unit.x = (unit.x + (dx / dist) * step).coerceIn(0.6f, mapSize - 1.6f)
        unit.y = (unit.y + (dy / dist) * step).coerceIn(0.6f, mapSize - 1.6f)
        unit.facingX = dx / dist
        unit.facingY = dy / dist
        unit.animPhase += dt * 9f
        return false
    }

    private fun separateOverlappingUnits(dt: Float) {
        val units = entities.filter { it.kind.category == EntityCategory.UNIT }
        for (i in units.indices) {
            val a = units[i]
            for (j in i + 1 until units.size) {
                val b = units[j]
                val dx = b.x - a.x
                val dy = b.y - a.y
                val minDist = a.kind.radius + b.kind.radius
                if (abs(dx) > minDist || abs(dy) > minDist) continue
                val dist = hypot(dx, dy)
                if (dist < minDist && dist > 0.001f) {
                    val push = (minDist - dist) * 0.5f * minOf(1f, dt * 8f)
                    val nx = dx / dist
                    val ny = dy / dist
                    tryMoveUnit(a, -nx * push, -ny * push)
                    tryMoveUnit(b, nx * push, ny * push)
                }
            }
        }
    }

    private fun tryMoveUnit(unit: Entity, dx: Float, dy: Float) {
        val nx = (unit.x + dx).coerceIn(0.6f, mapSize - 1.6f)
        val ny = (unit.y + dy).coerceIn(0.6f, mapSize - 1.6f)
        val cell = tiles[ny.toInt() * mapSize + nx.toInt()]
        if (cell.terrain.passable) {
            unit.x = nx
            unit.y = ny
        }
    }

    private fun assignPath(unit: Entity, gx: Float, gy: Float, ignoreTargetId: Int? = null) {
        val path = pathfinder.findPath(tiles, entities, unit.x, unit.y, gx, gy, ignoreTargetId)
        unit.waypoints.clear()
        for (p in path) unit.waypoints.addLast(p)
    }

    private fun findNearestDropOff(unit: Entity): Entity? {
        return entities
            .filter {
                it.faction == unit.faction &&
                    it.isConstructed &&
                    (it.kind == EntityKind.TOWN_CENTER ||
                        (it.kind == EntityKind.MILL && unit.carryKind == ResourceKind.FOOD) ||
                        (it.kind == EntityKind.LUMBER_CAMP && unit.carryKind == ResourceKind.WOOD) ||
                        (it.kind == EntityKind.MINING_CAMP &&
                            (unit.carryKind == ResourceKind.GOLD || unit.carryKind == ResourceKind.STONE)))
            }
            .minByOrNull { hypot(it.x - unit.x, it.y - unit.y) }
    }

    private fun findClosestEnemy(source: Entity, range: Float): Entity? {
        return entities
            .filter { it.faction != Faction.NEUTRAL && it.faction != source.faction && it.hp > 0f }
            .filter { hypot(it.x - source.x, it.y - source.y) <= range + it.kind.radius }
            .minByOrNull { hypot(it.x - source.x, it.y - source.y) }
    }

    private fun findClosestWoundedAlly(monk: Entity, range: Float): Entity? {
        return entities
            .filter {
                it.id != monk.id &&
                    it.faction == monk.faction &&
                    it.kind.category == EntityCategory.UNIT &&
                    it.hp > 0f &&
                    it.hp < it.maxHp
            }
            .filter { hypot(it.x - monk.x, it.y - monk.y) <= range }
            .minByOrNull { it.hp / it.maxHp }
    }

    private fun findSpawnSpotNear(building: Entity): Vec2 {
        val blocked = pathfinder.buildBlockedGrid(tiles, entities)
        val offsets = listOf(
            building.kind.radius + 0.8f to 0f,
            0f to building.kind.radius + 0.8f,
            -(building.kind.radius + 0.8f) to 0f,
            0f to -(building.kind.radius + 0.8f),
            building.kind.radius + 0.7f to building.kind.radius + 0.7f
        )
        for ((ox, oy) in offsets) {
            val tx = (building.x + ox).toInt().coerceIn(1, mapSize - 2)
            val ty = (building.y + oy).toInt().coerceIn(1, mapSize - 2)
            if (!blocked[ty * mapSize + tx]) {
                return Vec2(tx + 0.5f, ty + 0.5f)
            }
        }
        val (px, py) = pathfinder.findNearestPassable(building.x.toInt(), building.y.toInt(), blocked)
        return Vec2(px + 0.5f, py + 0.5f)
    }

    private fun runEnemyAi() {
        val enemyTc = entities.firstOrNull { it.faction == Faction.ENEMY && it.kind == EntityKind.TOWN_CENTER }
        val enemyBarracks = entities.firstOrNull { it.faction == Faction.ENEMY && it.kind == EntityKind.BARRACKS }

        // Enemy advances ages naturally when resources allow
        if (elapsedTime > 75.0 && enemyAge < 3) {
            advanceAge(Faction.ENEMY)
        }

        val idleVillagers = entities.filter {
            it.faction == Faction.ENEMY && it.kind == EntityKind.VILLAGER && it.orderType == UnitOrderType.IDLE
        }
        for (v in idleVillagers) {
            val res = entities.filter { it.kind.category == EntityCategory.RESOURCE && it.resourceLeft > 0 && it.kind != EntityKind.FISH }
                .minByOrNull { hypot(it.x - v.x, it.y - v.y) }
            if (res != null) {
                v.orderType = UnitOrderType.GATHER
                v.targetEntityId = res.id
                assignPath(v, res.x, res.y, res.id)
            }
        }

        val enemyVillagerCount = entities.count { it.faction == Faction.ENEMY && it.kind == EntityKind.VILLAGER }
        if (enemyTc != null && enemyVillagerCount < 4) {
            trainUnit(enemyTc.id, EntityKind.VILLAGER)
        }
        if (enemyBarracks != null && enemyBarracks.trainQueue.isEmpty()) {
            val nextSoldier = when {
                enemyAge >= 2 && elapsedTime.toInt() % 3 == 0 -> EntityKind.PIKEMAN
                elapsedTime.toInt() % 2 == 0 -> EntityKind.SWORDSMAN
                else -> EntityKind.ARCHER
            }
            trainUnit(enemyBarracks.id, nextSoldier)
        }

        val enemySoldiers = entities.filter {
            it.faction == Faction.ENEMY &&
                it.kind.category == EntityCategory.UNIT &&
                it.kind != EntityKind.VILLAGER &&
                it.kind != EntityKind.MONK &&
                it.orderType == UnitOrderType.IDLE
        }
        if (enemySoldiers.size >= 3) {
            val playerTarget = entities
                .filter { it.faction == Faction.PLAYER && it.hp > 0f }
                .minByOrNull { hypot(it.x - enemySoldiers.first().x, it.y - enemySoldiers.first().y) }
            if (playerTarget != null) {
                for (s in enemySoldiers) {
                    s.orderType = UnitOrderType.ATTACK
                    s.targetEntityId = playerTarget.id
                }
            }
        }
    }

    private fun checkVictoryDefeat() {
        val playerAlive = entities.any { it.faction == Faction.PLAYER }
        val enemyAlive = entities.any { it.faction == Faction.ENEMY }
        if (status != GameStatus.PLAYING) return

        val mission = activeMission
        if (mode == GameMode.CAMPAIGN && mission != null) {
            if (mission.objectiveType == CampaignObjectiveType.PROTECT_HERO_AND_CONQUER) {
                val heroAlive = entities.any { it.faction == Faction.PLAYER && it.kind == EntityKind.HERO }
                if (!heroAlive) {
                    status = GameStatus.DEFEAT
                    onSound?.invoke(SoundEvent.DEFEAT)
                    return
                }
            }

            val objectiveMet = when (mission.objectiveType) {
                CampaignObjectiveType.DESTROY_ALL_ENEMIES,
                CampaignObjectiveType.PROTECT_HERO_AND_CONQUER -> !enemyAlive
                CampaignObjectiveType.GATHER_RESOURCES ->
                    playerResources.food >= mission.objectiveTarget && playerResources.wood >= 400
                CampaignObjectiveType.TRAIN_ARMY -> {
                    val militaryCount = entities.count {
                        it.faction == Faction.PLAYER &&
                            it.kind.category == EntityCategory.UNIT &&
                            it.kind != EntityKind.VILLAGER
                    }
                    militaryCount >= mission.objectiveTarget || !enemyAlive
                }
                CampaignObjectiveType.BUILD_CASTLE_OR_TOWER -> {
                    val hasFort = entities.any {
                        it.faction == Faction.PLAYER &&
                            it.isConstructed &&
                            (it.kind == EntityKind.WATCH_TOWER || it.kind == EntityKind.CASTLE)
                    }
                    hasFort || !enemyAlive
                }
            }

            if (objectiveMet) {
                status = GameStatus.VICTORY
                onSound?.invoke(SoundEvent.VICTORY)
                return
            }
        }

        if (!enemyAlive) {
            status = GameStatus.VICTORY
            onSound?.invoke(SoundEvent.VICTORY)
        } else if (!playerAlive) {
            status = GameStatus.DEFEAT
            onSound?.invoke(SoundEvent.DEFEAT)
        }
    }
}
