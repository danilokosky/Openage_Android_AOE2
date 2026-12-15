export type TerrainType = 'grass' | 'dirt' | 'water' | 'shallows' | 'road' | 'forest_floor';

export type ResourceType = 'wood' | 'food' | 'gold' | 'stone';

export type FactionId = 0 | 1 | 2; // 0 = Gaia (resources), 1 = Player (Blue), 2 = Enemy AI (Crimson)

export type GamePhase = 'title' | 'playing' | 'paused' | 'victory' | 'defeat';

export type EngineMode = 'action' | 'editor';

export type Difficulty = 'standard' | 'hard';

export type EntityKind =
  | 'town_center'
  | 'house'
  | 'mill'
  | 'barracks'
  | 'watch_tower'
  | 'villager'
  | 'swordsman'
  | 'archer'
  | 'cavalry'
  | 'tree'
  | 'berry_bush'
  | 'gold_mine'
  | 'stone_quarry';

export type EntityCategory = 'unit' | 'building' | 'resource';

export type UnitState =
  | 'idle'
  | 'moving'
  | 'gathering'
  | 'returning'
  | 'building'
  | 'attacking'
  | 'patrolling'
  | 'dying';

export type AIPolicy = 'raider' | 'kiter' | 'siege' | 'worker';

export interface Vec2 {
  x: number;
  y: number;
}

export interface ResourceCost {
  wood?: number;
  food?: number;
  gold?: number;
  stone?: number;
}

export interface ResourceBank {
  wood: number;
  food: number;
  gold: number;
  stone: number;
}

export interface EntitySpec {
  kind: EntityKind;
  name: string;
  category: EntityCategory;
  roleClue: string;
  maxHp: number;
  speed: number; // tiles/sec
  attack: number;
  armor: number;
  range: number; // tiles
  attackCooldown: number; // sec
  attackWindup: number; // sec
  sight: number; // tiles
  radius: number; // collision radius in tiles
  footprint: number; // tile size for buildings (1, 2, or 3)
  popSpace: number; // positive = provides housing, negative = consumes pop
  cost: ResourceCost;
  trainTime: number; // seconds to train or build
  isRanged?: boolean;
  resourceType?: ResourceType;
  resourceAmount?: number;
  hotkey?: string;
}

export interface TrainingItem {
  kind: EntityKind;
  remaining: number;
  total: number;
}

export interface Entity {
  id: number;
  kind: EntityKind;
  category: EntityCategory;
  faction: FactionId;
  x: number; // world tile coord (float)
  y: number;
  hp: number;
  maxHp: number;
  state: UnitState;
  facing: number; // radians in world space
  walkPhase: number; // synced to distance traveled
  selected: boolean;
  // Movement & Pathing
  path: Vec2[];
  targetX: number | null;
  targetY: number | null;
  targetEntityId: number | null;
  patrolOrigin: Vec2 | null;
  // Gathering
  carryType: ResourceType | null;
  carryAmount: number;
  gatherTimer: number;
  // Building
  builtProgress: number; // 0..1 (1 = complete)
  // Training queue (for buildings)
  trainQueue: TrainingItem[];
  rallyPoint: Vec2 | null;
  // Combat & Juice
  attackTimer: number;
  windupTimer: number;
  hitFlashTimer: number;
  deathTimer: number;
  aiPolicy: AIPolicy;
  // Resources (for Gaia nodes)
  resourceLeft: number;
  resourceMax: number;
  // Visual variation seed
  variant: number;
}

export interface Projectile {
  id: number;
  faction: FactionId;
  fromX: number;
  fromY: number;
  x: number;
  y: number;
  targetX: number;
  targetY: number;
  targetId: number;
  damage: number;
  progress: number; // 0..1
  duration: number;
  arcHeight: number;
}

export interface Particle {
  active: boolean;
  x: number;
  y: number;
  z: number;
  vx: number;
  vy: number;
  vz: number;
  life: number;
  maxLife: number;
  size: number;
  color: string;
}

export interface CommandRipple {
  x: number;
  y: number;
  color: string;
  age: number;
  maxAge: number;
}

export interface Tile {
  terrain: TerrainType;
  elevation: number; // 0, 1, 2
  variation: number; // 0..1 deterministic decoration seed
}

export interface FlowFieldData {
  width: number;
  height: number;
  goalX: number;
  goalY: number;
  cost: Uint8Array;
  integration: Uint16Array;
  flowX: Float32Array;
  flowY: Float32Array;
}

export interface MatchStats {
  elapsedSec: number;
  resourcesGathered: number;
  unitsTrained: number;
  buildingsBuilt: number;
  enemiesDefeated: number;
}

export type EditorTool =
  | { type: 'terrain'; terrain: TerrainType }
  | { type: 'spawn'; kind: EntityKind; faction: FactionId }
  | { type: 'erase' };

export type SoundEvent =
  | 'select'
  | 'move'
  | 'gather'
  | 'sword'
  | 'bow'
  | 'build_start'
  | 'build_done'
  | 'train_done'
  | 'hit'
  | 'death'
  | 'victory'
  | 'defeat'
  | 'error';

export interface HudSnapshot {
  phase: GamePhase;
  mode: EngineMode;
  difficulty: Difficulty;
  seed: number;
  resources: ResourceBank;
  popUsed: number;
  popCap: number;
  elapsedSec: number;
  showFlowField: boolean;
  placingBuilding: EntityKind | null;
  editorTool: EditorTool;
  selectedEntities: Array<{
    id: number;
    kind: EntityKind;
    name: string;
    category: EntityCategory;
    faction: FactionId;
    hp: number;
    maxHp: number;
    state: UnitState;
    carryType: ResourceType | null;
    carryAmount: number;
    builtProgress: number;
    resourceLeft: number;
    resourceMax: number;
    trainQueue: TrainingItem[];
  }>;
  statusBanner: string | null;
  stats: MatchStats;
  enemyTcHpRatio: number;
  playerTcHpRatio: number;
}

export const MAP_SIZE = 44;

export const ENTITY_SPECS: Record<EntityKind, EntitySpec> = {
  town_center: {
    kind: 'town_center',
    name: 'Town Center',
    category: 'building',
    roleClue: 'Trains Villagers · Resource Drop-off · +5 Pop',
    maxHp: 1200,
    speed: 0,
    attack: 8,
    armor: 4,
    range: 5.5,
    attackCooldown: 1.6,
    attackWindup: 0.2,
    sight: 8,
    radius: 1.4,
    footprint: 3,
    popSpace: 5,
    cost: { wood: 275, stone: 100 },
    trainTime: 22,
    isRanged: true,
  },
  house: {
    kind: 'house',
    name: 'House',
    category: 'building',
    roleClue: 'Supports +5 Population',
    maxHp: 350,
    speed: 0,
    attack: 0,
    armor: 1,
    range: 0,
    attackCooldown: 0,
    attackWindup: 0,
    sight: 4,
    radius: 0.9,
    footprint: 2,
    popSpace: 5,
    cost: { wood: 30 },
    trainTime: 7,
    hotkey: 'Q',
  },
  mill: {
    kind: 'mill',
    name: 'Mill',
    category: 'building',
    roleClue: 'Drop-off for Food, Wood & Gold · Generates Food',
    maxHp: 450,
    speed: 0,
    attack: 0,
    armor: 1,
    range: 0,
    attackCooldown: 0,
    attackWindup: 0,
    sight: 5,
    radius: 0.95,
    footprint: 2,
    popSpace: 0,
    cost: { wood: 85 },
    trainTime: 10,
    hotkey: 'W',
  },
  barracks: {
    kind: 'barracks',
    name: 'Barracks',
    category: 'building',
    roleClue: 'Trains Swordsmen, Archers & Scouts',
    maxHp: 650,
    speed: 0,
    attack: 0,
    armor: 2,
    range: 0,
    attackCooldown: 0,
    attackWindup: 0,
    sight: 5,
    radius: 1.05,
    footprint: 2,
    popSpace: 0,
    cost: { wood: 140 },
    trainTime: 13,
    hotkey: 'E',
  },
  watch_tower: {
    kind: 'watch_tower',
    name: 'Watch Tower',
    category: 'building',
    roleClue: 'Defensive Arrow Tower · Long Range',
    maxHp: 520,
    speed: 0,
    attack: 12,
    armor: 3,
    range: 6.5,
    attackCooldown: 1.35,
    attackWindup: 0.25,
    sight: 8,
    radius: 0.65,
    footprint: 1,
    popSpace: 0,
    cost: { wood: 45, stone: 85 },
    trainTime: 11,
    isRanged: true,
    hotkey: 'R',
  },
  villager: {
    kind: 'villager',
    name: 'Villager',
    category: 'unit',
    roleClue: 'Gathers Resources · Constructs Buildings',
    maxHp: 45,
    speed: 2.35,
    attack: 4,
    armor: 0,
    range: 0.9,
    attackCooldown: 1.4,
    attackWindup: 0.3,
    sight: 5,
    radius: 0.32,
    footprint: 1,
    popSpace: -1,
    cost: { food: 50 },
    trainTime: 5,
    hotkey: 'V',
  },
  swordsman: {
    kind: 'swordsman',
    name: 'Man-at-Arms',
    category: 'unit',
    roleClue: 'Armored Melee Infantry · Strong vs Buildings',
    maxHp: 95,
    speed: 2.55,
    attack: 12,
    armor: 2,
    range: 0.95,
    attackCooldown: 1.15,
    attackWindup: 0.28,
    sight: 6,
    radius: 0.35,
    footprint: 1,
    popSpace: -1,
    cost: { food: 60, gold: 20 },
    trainTime: 6,
    hotkey: 'Q',
  },
  archer: {
    kind: 'archer',
    name: 'Longbowman',
    category: 'unit',
    roleClue: 'Ranged Archer · High DPS from Distance',
    maxHp: 60,
    speed: 2.65,
    attack: 10,
    armor: 0,
    range: 5.2,
    attackCooldown: 1.25,
    attackWindup: 0.35,
    sight: 7,
    radius: 0.32,
    footprint: 1,
    popSpace: -1,
    cost: { wood: 35, gold: 40 },
    trainTime: 6.5,
    isRanged: true,
    hotkey: 'W',
  },
  cavalry: {
    kind: 'cavalry',
    name: 'Scout Knight',
    category: 'unit',
    roleClue: 'Fast Heavy Cavalry · Flanks Archers',
    maxHp: 135,
    speed: 3.7,
    attack: 15,
    armor: 3,
    range: 1.05,
    attackCooldown: 1.2,
    attackWindup: 0.25,
    sight: 8,
    radius: 0.42,
    footprint: 1,
    popSpace: -1,
    cost: { food: 75, gold: 55 },
    trainTime: 8,
    hotkey: 'E',
  },
  tree: {
    kind: 'tree',
    name: 'Pine Forest',
    category: 'resource',
    roleClue: 'Harvestable Wood',
    maxHp: 100,
    speed: 0,
    attack: 0,
    armor: 0,
    range: 0,
    attackCooldown: 0,
    attackWindup: 0,
    sight: 0,
    radius: 0.38,
    footprint: 1,
    popSpace: 0,
    cost: {},
    trainTime: 0,
    resourceType: 'wood',
    resourceAmount: 180,
  },
  berry_bush: {
    kind: 'berry_bush',
    name: 'Forage Bush',
    category: 'resource',
    roleClue: 'Harvestable Food',
    maxHp: 100,
    speed: 0,
    attack: 0,
    armor: 0,
    range: 0,
    attackCooldown: 0,
    attackWindup: 0,
    sight: 0,
    radius: 0.38,
    footprint: 1,
    popSpace: 0,
    cost: {},
    trainTime: 0,
    resourceType: 'food',
    resourceAmount: 220,
  },
  gold_mine: {
    kind: 'gold_mine',
    name: 'Gold Vein',
    category: 'resource',
    roleClue: 'Harvestable Gold',
    maxHp: 100,
    speed: 0,
    attack: 0,
    armor: 0,
    range: 0,
    attackCooldown: 0,
    attackWindup: 0,
    sight: 0,
    radius: 0.48,
    footprint: 1,
    popSpace: 0,
    cost: {},
    trainTime: 0,
    resourceType: 'gold',
    resourceAmount: 600,
  },
  stone_quarry: {
    kind: 'stone_quarry',
    name: 'Stone Quarry',
    category: 'resource',
    roleClue: 'Harvestable Stone',
    maxHp: 100,
    speed: 0,
    attack: 0,
    armor: 0,
    range: 0,
    attackCooldown: 0,
    attackWindup: 0,
    sight: 0,
    radius: 0.48,
    footprint: 1,
    popSpace: 0,
    cost: {},
    trainTime: 0,
    resourceType: 'stone',
    resourceAmount: 450,
  },
};
