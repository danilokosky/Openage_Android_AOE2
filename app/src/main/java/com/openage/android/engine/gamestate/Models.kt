package com.openage.android.engine.gamestate

import com.openage.android.engine.coord.Vec2

enum class MapBiome(
    val displayName: String,
    val primaryArch: ArchitectureSet,
    val enemyArch: ArchitectureSet
) {
    HIGHLANDS("Terras Altas da Escócia", ArchitectureSet.WEST, ArchitectureSet.WEST),
    RIVER_FORTRESS("Vale do Loire", ArchitectureSet.WEST, ArchitectureSet.WEST),
    DESERT_OASIS("Deserto da Arábia", ArchitectureSet.ORIE, ArchitectureSet.WEST),
    STEPPES("Estepes da Mongólia", ArchitectureSet.ASIA, ArchitectureSet.EAST),
    ALPINE_VALLEY("Sacro Império", ArchitectureSet.EAST, ArchitectureSet.WEST)
}

enum class ArchitectureSet(
    val sldPrefix: String,
    val hudPanelFolder: String
) {
    WEST("b_west", "WEST"),
    EAST("b_east", "SLAV"),
    ORIE("b_orie", "ORIE"),
    ASIA("b_asia", "ASIA")
}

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
    val initialResourceAmount: Int = 0,
    val minAge: Int = 1
) {
    // Units
    VILLAGER(
        displayName = "Aldeão",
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
        displayName = "Infantaria",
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
    PIKEMAN(
        displayName = "Piqueiro",
        category = EntityCategory.UNIT,
        maxHp = 65f,
        attack = 7f,
        attackRange = 0.95f,
        attackCooldown = 1.2f,
        moveSpeed = 2.55f,
        radius = 0.35f,
        footprint = 1,
        sightRadius = 5.5f,
        woodCost = 25,
        foodCost = 35,
        trainTime = 4.8f,
        popCost = 1,
        genieUnitId = 358,
        minAge = 2
    ),
    ARCHER(
        displayName = "Arqueiro",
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
        genieUnitId = 24,
        minAge = 2
    ),
    CAVALRY(
        displayName = "Cavalaria",
        category = EntityCategory.UNIT,
        maxHp = 105f,
        attack = 12f,
        attackRange = 1.0f,
        attackCooldown = 1.1f,
        moveSpeed = 3.55f,
        radius = 0.42f,
        footprint = 1,
        sightRadius = 7.5f,
        foodCost = 75,
        goldCost = 45,
        trainTime = 6.5f,
        popCost = 1,
        genieUnitId = 448,
        minAge = 2
    ),
    MONK(
        displayName = "Monge",
        category = EntityCategory.UNIT,
        maxHp = 45f,
        attack = 0f,
        attackRange = 4.8f,
        attackCooldown = 1.1f,
        moveSpeed = 2.0f,
        radius = 0.34f,
        footprint = 1,
        sightRadius = 7.5f,
        goldCost = 100,
        trainTime = 7.5f,
        popCost = 1,
        genieUnitId = 125,
        minAge = 3
    ),
    BATTERING_RAM(
        displayName = "Aríete",
        category = EntityCategory.UNIT,
        maxHp = 220f,
        attack = 24f,
        attackRange = 1.05f,
        attackCooldown = 2.1f,
        moveSpeed = 1.75f,
        radius = 0.56f,
        footprint = 1,
        sightRadius = 5.0f,
        woodCost = 160,
        goldCost = 75,
        trainTime = 8.0f,
        popCost = 1,
        genieUnitId = 35,
        minAge = 3
    ),
    MANGONEL(
        displayName = "Catapulta",
        category = EntityCategory.UNIT,
        maxHp = 95f,
        attack = 36f,
        attackRange = 6.8f,
        attackCooldown = 3.2f,
        moveSpeed = 1.65f,
        radius = 0.56f,
        footprint = 1,
        sightRadius = 8.5f,
        woodCost = 160,
        goldCost = 135,
        trainTime = 9.0f,
        popCost = 1,
        genieUnitId = 280,
        minAge = 3
    ),
    TREBUCHET(
        displayName = "Trabuco",
        category = EntityCategory.UNIT,
        maxHp = 180f,
        attack = 75f,
        attackRange = 10.5f,
        attackCooldown = 4.2f,
        moveSpeed = 1.25f,
        radius = 0.66f,
        footprint = 1,
        sightRadius = 11.5f,
        woodCost = 200,
        goldCost = 200,
        trainTime = 11.0f,
        popCost = 2,
        genieUnitId = 42,
        minAge = 4
    ),
    HERO(
        displayName = "Herói",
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
        displayName = "Centro da Cidade",
        category = EntityCategory.BUILDING,
        maxHp = 1400f,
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
        displayName = "Casa",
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
        displayName = "Moinho",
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
    LUMBER_CAMP(
        displayName = "Madeireira",
        category = EntityCategory.BUILDING,
        maxHp = 420f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 0.88f,
        footprint = 2,
        sightRadius = 4.5f,
        woodCost = 100,
        genieUnitId = 562
    ),
    MINING_CAMP(
        displayName = "Mineração",
        category = EntityCategory.BUILDING,
        maxHp = 420f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 0.88f,
        footprint = 2,
        sightRadius = 4.5f,
        woodCost = 100,
        genieUnitId = 584
    ),
    BARRACKS(
        displayName = "Quartel",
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
    ARCHERY_RANGE(
        displayName = "Campo de Arqueiros",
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
        genieUnitId = 87,
        minAge = 2
    ),
    STABLE(
        displayName = "Estábulo",
        category = EntityCategory.BUILDING,
        maxHp = 800f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 1.25f,
        footprint = 3,
        sightRadius = 5.5f,
        woodCost = 175,
        genieUnitId = 101,
        minAge = 2
    ),
    BLACKSMITH(
        displayName = "Ferreiro",
        category = EntityCategory.BUILDING,
        maxHp = 720f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 1.15f,
        footprint = 3,
        sightRadius = 5.0f,
        woodCost = 150,
        genieUnitId = 103,
        minAge = 2
    ),
    MONASTERY(
        displayName = "Monastério",
        category = EntityCategory.BUILDING,
        maxHp = 780f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 1.22f,
        footprint = 3,
        sightRadius = 6.0f,
        woodCost = 175,
        genieUnitId = 104,
        minAge = 3
    ),
    SIEGE_WORKSHOP(
        displayName = "Oficina de Cerco",
        category = EntityCategory.BUILDING,
        maxHp = 850f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 1.3f,
        footprint = 3,
        sightRadius = 5.5f,
        woodCost = 200,
        genieUnitId = 49,
        minAge = 3
    ),
    STONE_WALL(
        displayName = "Muralha",
        category = EntityCategory.BUILDING,
        maxHp = 900f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 0.52f,
        footprint = 1,
        sightRadius = 3.5f,
        stoneCost = 10,
        genieUnitId = 117
    ),
    WATCH_TOWER(
        displayName = "Torre de Vigia",
        category = EntityCategory.BUILDING,
        maxHp = 650f,
        attack = 11f,
        attackRange = 6.8f,
        attackCooldown = 1.25f,
        moveSpeed = 0f,
        radius = 0.85f,
        footprint = 2,
        sightRadius = 8.5f,
        woodCost = 50,
        stoneCost = 125,
        genieUnitId = 79,
        minAge = 2
    ),
    CASTLE(
        displayName = "Castelo",
        category = EntityCategory.BUILDING,
        maxHp = 2600f,
        attack = 18f,
        attackRange = 7.8f,
        attackCooldown = 1.0f,
        moveSpeed = 0f,
        radius = 1.65f,
        footprint = 3,
        sightRadius = 10.0f,
        stoneCost = 350,
        popProvided = 20,
        genieUnitId = 82,
        minAge = 3
    ),
    WONDER(
        displayName = "Maravilha",
        category = EntityCategory.BUILDING,
        maxHp = 4000f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 1.85f,
        footprint = 3,
        sightRadius = 9.0f,
        woodCost = 500,
        goldCost = 500,
        stoneCost = 500,
        popProvided = 10,
        genieUnitId = 276,
        minAge = 4
    ),

    // Natural resources & Gaia fauna
    TREE(
        displayName = "Floresta",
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
        displayName = "Arbusto de Frutas",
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
    SHEEP(
        displayName = "Ovelha",
        category = EntityCategory.RESOURCE,
        maxHp = 25f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 0.34f,
        footprint = 1,
        sightRadius = 0f,
        genieUnitId = 594,
        resourceKind = ResourceKind.FOOD,
        initialResourceAmount = 100
    ),
    DEER(
        displayName = "Cervo",
        category = EntityCategory.RESOURCE,
        maxHp = 25f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 0.36f,
        footprint = 1,
        sightRadius = 0f,
        genieUnitId = 65,
        resourceKind = ResourceKind.FOOD,
        initialResourceAmount = 140
    ),
    BOAR(
        displayName = "Javali Selvagem",
        category = EntityCategory.RESOURCE,
        maxHp = 75f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 0.38f,
        footprint = 1,
        sightRadius = 0f,
        genieUnitId = 48,
        resourceKind = ResourceKind.FOOD,
        initialResourceAmount = 340
    ),
    FISH(
        displayName = "Cardume de Peixes",
        category = EntityCategory.RESOURCE,
        maxHp = 50f,
        attack = 0f,
        attackRange = 0f,
        attackCooldown = 0f,
        moveSpeed = 0f,
        radius = 0.38f,
        footprint = 1,
        sightRadius = 0f,
        genieUnitId = 455,
        resourceKind = ResourceKind.FOOD,
        initialResourceAmount = 225
    ),
    GOLD_MINE(
        displayName = "Mina de Ouro",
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
        displayName = "Pedreira",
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
    ATTACK,
    HEAL
}

enum class ProjectileKind {
    ARROW,
    FIRE_ARROW,
    BOULDER,
    TREBUCHET_ROCK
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

    fun canAffordCost(cost: ResourcePool): Boolean =
        wood >= cost.wood &&
            food >= cost.food &&
            gold >= cost.gold &&
            stone >= cost.stone

    fun spend(kind: EntityKind) {
        wood -= kind.woodCost
        food -= kind.foodCost
        gold -= kind.goldCost
        stone -= kind.stoneCost
    }

    fun spendCost(cost: ResourcePool) {
        wood -= cost.wood
        food -= cost.food
        gold -= cost.gold
        stone -= cost.stone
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
    val duration: Float = 0.45f,
    val kind: ProjectileKind = ProjectileKind.ARROW,
    val splashRadius: Float = 0f,
    val buildingDamageMultiplier: Float = 1f
)

data class CorpseEffect(
    val kind: EntityKind,
    val faction: Faction,
    val x: Float,
    val y: Float,
    val facingX: Float,
    val facingY: Float,
    val heroSpriteSlug: String? = null,
    val ageTier: Int = 2,
    var age: Float = 0f,
    val maxAge: Float = 6.0f
)

data class RubbleEffect(
    val kind: EntityKind,
    val arch: ArchitectureSet,
    val x: Float,
    val y: Float,
    var age: Float = 0f,
    val maxAge: Float = 28.0f
)

data class AmbientBird(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var phase: Float = 0f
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
    AGE_UP,
    VICTORY,
    DEFEAT
}
