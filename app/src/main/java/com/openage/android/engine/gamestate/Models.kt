package com.openage.android.engine.gamestate

import com.openage.android.engine.coord.Vec2

enum class TerrainType(
    val passable: Boolean,
    val moveCost: Float,
    val label: String,
    val genieTerrainId: Int
) {
    GRASS(true, 1.0f, "Grass", 0),
    MEADOW(true, 1.0f, "Meadow", 12),
    DIRT(true, 0.95f, "Dirt", 6),
    ROAD(true, 0.85f, "Road", 24),
    SAND(true, 1.1f, "Sand", 14),
    SHALLOWS(true, 1.35f, "Shallows", 4),
    WATER(false, Float.POSITIVE_INFINITY, "Water", 1)
}

enum class ResourceKind(val label: String) {
    WOOD("Wood"),
    FOOD("Food"),
    GOLD("Gold"),
    STONE("Stone")
}

enum class Faction(val id: Int, val label: String) {
    NEUTRAL(0, "Gaia"),
    PLAYER(1, "Kingdom of Valoria"),
    ENEMY(2, "Crimson Warband")
}

enum class EntityCategory {
    UNIT,
    BUILDING,
    RESOURCE
}

enum class EntityKind(
    val displayName: String,
    val category: EntityCategory,
    val maxHp: Float,
    val attack: Float,
    val attackRange: Float,
    val attackCooldown: Float,
    val moveSpeed: Float,
    val radius: Float,
    val footprint: Int,
    val sightRadius: Float,
    val woodCost: Int = 0,
    val foodCost: Int = 0,
    val goldCost: Int = 0,
    val stoneCost: Int = 0,
    val trainTime: Float = 0f,
    val popProvided: Int = 0,
    val popCost: Int = 0,
    val genieUnitId: Int = 0,
    val resourceKind: ResourceKind? = null,
    val initialResourceAmount: Int = 0
) {
    // Units
    VILLAGER(
        displayName = "Villager",
        category = EntityCategory.UNIT,
        maxHp = 40f,
        attack = 4f,
        attackRange = 0.8f,
        attackCooldown = 1.4f,
        moveSpeed = 2.45f,
        radius = 0.34f,
        footprint = 1,
        sightRadius = 5.5f,
        foodCost = 50,
        trainTime = 4.5f,
        popCost = 1,
        genieUnitId = 83
    ),
    SWORDSMAN(
        displayName = "Man-at-Arms",
        category = EntityCategory.UNIT,
        maxHp = 70f,
        attack = 10f,
        attackRange = 0.9f,
        attackCooldown = 1.15f,
        moveSpeed = 2.55f,
        radius = 0.36f,
        footprint = 1,
        sightRadius = 5.5f,
        foodCost = 60,
        goldCost = 20,
        trainTime = 5.5f,
        popCost = 1,
        genieUnitId = 75
    ),
    ARCHER(
        displayName = "Crossbowman",
        category = EntityCategory.UNIT,
        maxHp = 48f,
        attack = 8f,
        attackRange = 5.2f,
        attackCooldown = 1.35f,
        moveSpeed = 2.4f,
        radius = 0.34f,
        footprint = 1,
        sightRadius = 7.0f,
        woodCost = 25,
        goldCost = 45,
        trainTime = 6.0f,
        popCost = 1,
        genieUnitId = 24
    ),
    CAVALRY(
        displayName = "Scout Cavalry",
        category = EntityCategory.UNIT,
        maxHp = 95f,
        attack = 12f,
        attackRange = 1.0f,
        attackCooldown = 1.1f,
        moveSpeed = 3.55f,
        radius = 0.42f,
        footprint = 1,
        sightRadius = 7.5f,
        foodCost = 80,
        trainTime = 6.5f,
        popCost = 1,
        genieUnitId = 448
    ),
    HERO(
        displayName = "Hero",
        category = EntityCategory.UNIT,
        maxHp = 280f,
        attack = 22f,
        attackRange = 1.1f,
        attackCooldown = 0.95f,
        moveSpeed = 3.15f,
        radius = 0.44f,
        footprint = 1,
        sightRadius = 8.5f,
        popCost = 0,
        genieUnitId = 432
    ),

    // Buildings
    TOWN_CENTER(
        displayName = "Town Center",
        category = EntityCategory.BUILDING,
        maxHp = 1200f,
        attack = 8f,
        attackRange = 6.0f,
        attackCooldown = 1.6f,
        moveSpeed = 0f,
        radius = 1.4f,
        footprint = 3,
        sightRadius = 8.5f,
        woodCost = 275,
        stoneCost = 100,
        popProvided = 10,
        genieUnitId = 109
    ),
    HOUSE(
        displayName = "House",
        category = EntityCategory.BUILDING,
        maxHp = 350f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 0.85f,
        footprint = 2,
        sightRadius = 3.5f,
        woodCost = 30,
        popProvided = 5,
        genieUnitId = 70
    ),
    MILL(
        displayName = "Mill",
        category = EntityCategory.BUILDING,
        maxHp = 450f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 0.9f,
        footprint = 2,
        sightRadius = 4.0f,
        woodCost = 100,
        genieUnitId = 68
    ),
    BARRACKS(
        displayName = "Barracks",
        category = EntityCategory.BUILDING,
        maxHp = 750f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 1.25f,
        footprint = 3,
        sightRadius = 5.5f,
        woodCost = 175,
        genieUnitId = 12
    ),
    WATCH_TOWER(
        displayName = "Watch Tower",
        category = EntityCategory.BUILDING,
        maxHp = 600f,
        attack = 11f,
        attackRange = 6.8f,
        attackCooldown = 1.25f,
        moveSpeed = 0f,
        radius = 0.85f,
        footprint = 2,
        sightRadius = 8.5f,
        woodCost = 50,
        stoneCost = 125,
        genieUnitId = 79
    ),
    CASTLE(
        displayName = "Castle",
        category = EntityCategory.BUILDING,
        maxHp = 2400f,
        attack = 18f,
        attackRange = 7.8f,
        attackCooldown = 1.0f,
        moveSpeed = 0f,
        radius = 1.65f,
        footprint = 3,
        sightRadius = 10.0f,
        stoneCost = 350,
        popProvided = 20,
        genieUnitId = 82
    ),

    // Natural resources
    TREE(
        displayName = "Oak Forest",
        category = EntityCategory.RESOURCE,
        maxHp = 100f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 0.44f,
        footprint = 1,
        sightRadius = 0f,
        genieUnitId = 349,
        resourceKind = ResourceKind.WOOD,
        initialResourceAmount = 150
    ),
    BERRY_BUSH(
        displayName = "Forage Bush",
        category = EntityCategory.RESOURCE,
        maxHp = 100f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 0.42f,
        footprint = 1,
        sightRadius = 0f,
        genieUnitId = 59,
        resourceKind = ResourceKind.FOOD,
        initialResourceAmount = 175
    ),
    GOLD_MINE(
        displayName = "Gold Mine",
        category = EntityCategory.RESOURCE,
        maxHp = 100f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 0.56f,
        footprint = 1,
        sightRadius = 0f,
        genieUnitId = 66,
        resourceKind = ResourceKind.GOLD,
        initialResourceAmount = 450
    ),
    STONE_MINE(
        displayName = "Stone Quarry",
        category = EntityCategory.RESOURCE,
        maxHp = 100f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 0.56f,
        footprint = 1,
        sightRadius = 0f,
        genieUnitId = 102,
        resourceKind = ResourceKind.STONE,
        initialResourceAmount = 350
    )
}

enum class UnitOrderType {
    IDLE,
    MOVE,
    GATHER,
    RETURN_RESOURCE,
    BUILD,
    ATTACK
}

data class ResourcePool(
    var wood: Int = 250,
    var food: Int = 250,
    var gold: Int = 150,
    var stone: Int = 150
) {
    fun canAfford(kind: EntityKind): Boolean =
        wood >= kind.woodCost &&
            food >= kind.foodCost &&
            gold >= kind.goldCost &&
            stone >= kind.stoneCost

    fun spend(kind: EntityKind) {
        wood -= kind.woodCost
        food -= kind.foodCost
        gold -= kind.goldCost
        stone -= kind.stoneCost
    }

    fun add(kind: ResourceKind, amount: Int) {
        when (kind) {
            ResourceKind.WOOD -> wood += amount
            ResourceKind.FOOD -> food += amount
            ResourceKind.GOLD -> gold += amount
            ResourceKind.STONE -> stone += amount
        }
    }

    fun snapshot(): ResourcePool = copy()
}

data class TileCell(
    val x: Int,
    val y: Int,
    var terrain: TerrainType,
    var elevation: Float = 0f,
    var variant: Int = 0
)

data class TrainingItem(
    val kind: EntityKind,
    var remainingTime: Float,
    val totalTime: Float
)

data class Entity(
    val id: Int,
    val kind: EntityKind,
    val faction: Faction,
    var x: Float,
    var y: Float,
    var hp: Float = kind.maxHp,
    var maxHp: Float = kind.maxHp,
    var facingX: Float = 1f,
    var facingY: Float = 1f,
    var selected: Boolean = false,
    var orderType: UnitOrderType = UnitOrderType.IDLE,
    var targetX: Float = x,
    var targetY: Float = y,
    var targetEntityId: Int? = null,
    val waypoints: ArrayDeque<Vec2> = ArrayDeque(),
    var attackTimer: Float = 0f,
    var gatherTimer: Float = 0f,
    var carryKind: ResourceKind? = null,
    var carryAmount: Int = 0,
    var resourceLeft: Int = kind.initialResourceAmount,
    var constructionProgress: Float = 1f,
    var isConstructed: Boolean = true,
    val trainQueue: ArrayDeque<TrainingItem> = ArrayDeque(),
    var rallyX: Float = x + 2.2f,
    var rallyY: Float = y + 2.2f,
    var animPhase: Float = 0f,
    var hitFlash: Float = 0f,
    var customName: String? = null,
    var heroSpriteSlug: String? = null
)

data class Projectile(
    val id: Int,
    val faction: Faction,
    var x: Float,
    var y: Float,
    val startX: Float,
    val startY: Float,
    val targetX: Float,
    val targetY: Float,
    val targetEntityId: Int,
    val damage: Float,
    var progress: Float = 0f,
    val duration: Float = 0.45f
)

data class GroundRipple(
    val x: Float,
    val y: Float,
    val colorArgb: Int,
    var age: Float = 0f,
    val maxAge: Float = 0.55f
)

data class FloatingText(
    val x: Float,
    val y: Float,
    val text: String,
    val colorArgb: Int,
    var age: Float = 0f,
    val maxAge: Float = 1.1f
)

enum class GameStatus {
    TITLE,
    PLAYING,
    VICTORY,
    DEFEAT
}

enum class GameMode {
    SKIRMISH,
    CAMPAIGN,
    EDITOR
}

enum class EditorBrush {
    GRASS,
    ROAD,
    WATER,
    RAISE_HILL,
    LOWER_HILL,
    PLACE_TREE,
    PLACE_GOLD,
    PLACE_VILLAGER,
    PLACE_SWORDSMAN,
    PLACE_ENEMY
}

enum class SoundEvent {
    SELECT,
    MOVE_ORDER,
    ATTACK_ORDER,
    BOW_SHOT,
    SWORD_HIT,
    BUILD_COMPLETE,
    UNIT_READY,
    DEPOSIT,
    VICTORY,
    DEFEAT
}
