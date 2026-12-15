import { dist, distSq } from './coords';
import { createEntity, generateSkirmishMap } from './mapgen';
import { buildCostField, computeFlowField, findNearestPassable, findPathAStar, IMPASSABLE_COST } from './pathfinding';
import type {
  CommandRipple,
  Difficulty,
  EditorTool,
  EngineMode,
  Entity,
  EntityKind,
  FactionId,
  FlowFieldData,
  GamePhase,
  HudSnapshot,
  MatchStats,
  Particle,
  Projectile,
  ResourceBank,
  ResourceCost,
  SoundEvent,
  TerrainType,
  Tile,
} from './types';
import { ENTITY_SPECS, MAP_SIZE } from './types';

const MAX_PARTICLES = 180;
const VILLAGER_CARRY_CAP = 12;

export class GameSimulation {
  readonly mapSize = MAP_SIZE;
  tiles: Tile[][] = [];
  entities: Entity[] = [];
  projectiles: Projectile[] = [];
  particles: Particle[] = [];
  ripples: CommandRipple[] = [];
  private particleCursor = 0;

  phase: GamePhase = 'title';
  mode: EngineMode = 'action';
  difficulty: Difficulty = 'standard';
  seed = 1453;

  resources: Record<1 | 2, ResourceBank> = {
    1: { wood: 260, food: 220, gold: 120, stone: 100 },
    2: { wood: 260, food: 220, gold: 120, stone: 100 },
  };

  stats: MatchStats = {
    elapsedSec: 0,
    resourcesGathered: 0,
    unitsTrained: 0,
    buildingsBuilt: 0,
    enemiesDefeated: 0,
  };

  showFlowField = false;
  flowField: FlowFieldData | null = null;
  costFieldDirty = true;
  terrainVersion = 1;
  private cachedCostField: Uint8Array = new Uint8Array(MAP_SIZE * MAP_SIZE);

  placingBuilding: EntityKind | null = null;
  editorTool: EditorTool = { type: 'terrain', terrain: 'grass' };

  statusBanner: string | null = null;
  private statusBannerTimer = 0;

  playerStart = { x: 10, y: 10 };
  enemyStart = { x: MAP_SIZE - 11, y: MAP_SIZE - 11 };

  private nextEntityId = 1;
  private nextProjectileId = 1;
  private aiDecisionTimer = 0;
  private aiWaveCount = 0;
  private millIncomeTimer = 0;
  private endDelayTimer = 0;
  private pendingOutcome: 'victory' | 'defeat' | null = null;

  hitstopTimer = 0;
  cameraTrauma = 0;

  onSound: ((ev: SoundEvent) => void) | null = null;

  constructor(seed = 1453, difficulty: Difficulty = 'standard') {
    for (let i = 0; i < MAX_PARTICLES; i++) {
      this.particles.push({
        active: false,
        x: 0,
        y: 0,
        z: 0,
        vx: 0,
        vy: 0,
        vz: 0,
        life: 0,
        maxLife: 1,
        size: 3,
        color: '#ffffff',
      });
    }
    this.reset(seed, difficulty, 'title');
  }

  reset(seed = this.seed, difficulty = this.difficulty, startPhase: GamePhase = 'playing'): void {
    this.seed = seed;
    this.difficulty = difficulty;
    this.phase = startPhase;
    this.mode = 'action';
    this.placingBuilding = null;
    this.statusBanner = null;
    this.statusBannerTimer = 0;
    this.projectiles = [];
    this.ripples = [];
    this.pendingOutcome = null;
    this.endDelayTimer = 0;
    this.hitstopTimer = 0;
    this.cameraTrauma = 0;
    this.aiDecisionTimer = 6; // gentle opening before AI begins expanding/probing
    this.aiWaveCount = 0;
    this.millIncomeTimer = 0;

    for (const p of this.particles) p.active = false;

    const generated = generateSkirmishMap(seed, this.mapSize);
    this.tiles = generated.tiles;
    this.entities = generated.entities;
    this.nextEntityId = generated.nextId;
    this.playerStart = generated.playerStart;
    this.enemyStart = generated.enemyStart;

    this.resources = {
      1: { wood: 260, food: 220, gold: 120, stone: 100 },
      2:
        difficulty === 'hard'
          ? { wood: 360, food: 320, gold: 200, stone: 150 }
          : { wood: 260, food: 220, gold: 120, stone: 100 },
    };

    this.stats = {
      elapsedSec: 0,
      resourcesGathered: 0,
      unitsTrained: 0,
      buildingsBuilt: 0,
      enemiesDefeated: 0,
    };

    this.costFieldDirty = true;
    this.terrainVersion++;
    this.ensureCostField();
    this.flowField = computeFlowField(
      this.cachedCostField,
      this.mapSize,
      this.enemyStart.x,
      this.enemyStart.y,
    );
  }

  emitSound(ev: SoundEvent): void {
    this.onSound?.(ev);
  }

  setStatusBanner(message: string, duration = 2.6): void {
    this.statusBanner = message;
    this.statusBannerTimer = duration;
  }

  ensureCostField(): Uint8Array {
    if (this.costFieldDirty) {
      this.cachedCostField = buildCostField(this.tiles, this.entities, this.mapSize);
      this.costFieldDirty = false;
    }
    return this.cachedCostField;
  }

  recomputeFlowField(goalX: number, goalY: number): void {
    const cost = this.ensureCostField();
    this.flowField = computeFlowField(cost, this.mapSize, goalX, goalY);
  }

  getPopulation(faction: 1 | 2): { used: number; cap: number } {
    let used = 0;
    let cap = 0;
    for (const e of this.entities) {
      if (e.faction !== faction || e.state === 'dying') continue;
      const spec = ENTITY_SPECS[e.kind];
      if (spec.popSpace < 0) {
        used += -spec.popSpace;
      } else if (spec.popSpace > 0 && e.builtProgress >= 1) {
        cap += spec.popSpace;
      }
      if (e.category === 'building' && e.trainQueue.length > 0) {
        used += e.trainQueue.length;
      }
    }
    return { used, cap: Math.min(50, cap) };
  }

  canAfford(faction: 1 | 2, cost: ResourceCost): boolean {
    const bank = this.resources[faction];
    return (
      bank.wood >= (cost.wood ?? 0) &&
      bank.food >= (cost.food ?? 0) &&
      bank.gold >= (cost.gold ?? 0) &&
      bank.stone >= (cost.stone ?? 0)
    );
  }

  spendResources(faction: 1 | 2, cost: ResourceCost): boolean {
    if (!this.canAfford(faction, cost)) return false;
    const bank = this.resources[faction];
    bank.wood -= cost.wood ?? 0;
    bank.food -= cost.food ?? 0;
    bank.gold -= cost.gold ?? 0;
    bank.stone -= cost.stone ?? 0;
    return true;
  }

  getEntityById(id: number | null): Entity | undefined {
    if (id === null) return undefined;
    return this.entities.find((e) => e.id === id && e.state !== 'dying');
  }

  getSelectedEntities(): Entity[] {
    return this.entities.filter((e) => e.selected && e.state !== 'dying');
  }

  clearSelection(): void {
    for (const e of this.entities) e.selected = false;
  }

  selectEntity(entityId: number, additive = false): void {
    if (!additive) this.clearSelection();
    const target = this.getEntityById(entityId);
    if (!target) return;
    target.selected = true;
    this.emitSound('select');
  }

  selectInWorldRect(minX: number, minY: number, maxX: number, maxY: number, additive = false): number {
    if (!additive) this.clearSelection();
    let count = 0;
    // Prefer player units first when box-selecting
    for (const e of this.entities) {
      if (e.state === 'dying' || e.faction !== 1 || e.category !== 'unit') continue;
      if (e.x >= minX && e.x <= maxX && e.y >= minY && e.y <= maxY) {
        e.selected = true;
        count++;
      }
    }
    if (count === 0) {
      for (const e of this.entities) {
        if (e.state === 'dying' || e.faction !== 1 || e.category !== 'building') continue;
        if (e.x >= minX && e.x <= maxX && e.y >= minY && e.y <= maxY) {
          e.selected = true;
          count++;
        }
      }
    }
    if (count > 0) this.emitSound('select');
    return count;
  }

  findEntityAt(wx: number, wy: number): Entity | null {
    let best: Entity | null = null;
    let bestDist = Infinity;
    for (const e of this.entities) {
      if (e.state === 'dying') continue;
      const spec = ENTITY_SPECS[e.kind];
      const hitRadius = Math.max(0.75, spec.radius * 1.15);
      const d = dist(wx, wy, e.x, e.y);
      if (d <= hitRadius && d < bestDist) {
        bestDist = d;
        best = e;
      }
    }
    return best;
  }

  canPlaceBuildingAt(kind: EntityKind, tx: number, ty: number): boolean {
    const spec = ENTITY_SPECS[kind];
    const fp = spec.footprint;
    const half = Math.floor(fp / 2);
    const cost = this.ensureCostField();

    for (let dy = -half; dy < fp - half; dy++) {
      for (let dx = -half; dx < fp - half; dx++) {
        const cx = tx + dx;
        const cy = ty + dy;
        if (cx < 1 || cy < 1 || cx >= this.mapSize - 1 || cy >= this.mapSize - 1) return false;
        const tile = this.tiles[cy][cx];
        if (tile.terrain === 'water' || tile.terrain === 'shallows') return false;
        if (cost[cy * this.mapSize + cx] === IMPASSABLE_COST) return false;
      }
    }
    return true;
  }

  placeBuildingFoundation(
    kind: EntityKind,
    tx: number,
    ty: number,
    faction: 1 | 2 = 1,
    assignBuilders?: Entity[],
  ): Entity | null {
    const spec = ENTITY_SPECS[kind];
    if (spec.category !== 'building') return null;

    if (!this.canPlaceBuildingAt(kind, tx, ty)) {
      if (faction === 1) {
        this.setStatusBanner('Cannot build here — terrain obstructed');
        this.emitSound('error');
      }
      return null;
    }

    if (!this.spendResources(faction, spec.cost)) {
      if (faction === 1) {
        this.setStatusBanner(`Insufficient resources for ${spec.name}`);
        this.emitSound('error');
      }
      return null;
    }

    const building = createEntity(this.nextEntityId++, kind, faction, tx + 0.5, ty + 0.5, 0.12);
    this.entities.push(building);
    this.costFieldDirty = true;

    const builders =
      assignBuilders ??
      this.getSelectedEntities().filter((e) => e.faction === faction && e.kind === 'villager');

    for (const v of builders) {
      this.assignBuildOrder(v, building);
    }

    if (faction === 1) {
      this.placingBuilding = null;
      this.ripples.push({ x: tx + 0.5, y: ty + 0.5, color: '#e6b84c', age: 0, maxAge: 0.75 });
      this.emitSound('build_start');
    }
    return building;
  }

  queueTrainUnit(buildingId: number, unitKind: EntityKind): boolean {
    const building = this.getEntityById(buildingId);
    if (!building || building.category !== 'building' || building.builtProgress < 1) return false;
    if (building.faction !== 1 && building.faction !== 2) return false;
    if (building.trainQueue.length >= 5) {
      if (building.faction === 1) {
        this.setStatusBanner('Training queue is full');
        this.emitSound('error');
      }
      return false;
    }

    const pop = this.getPopulation(building.faction);
    if (pop.used >= pop.cap) {
      if (building.faction === 1) {
        this.setStatusBanner('Population limit reached — build a House');
        this.emitSound('error');
      }
      return false;
    }

    const spec = ENTITY_SPECS[unitKind];
    if (!this.spendResources(building.faction, spec.cost)) {
      if (building.faction === 1) {
        this.setStatusBanner(`Insufficient resources for ${spec.name}`);
        this.emitSound('error');
      }
      return false;
    }

    building.trainQueue.push({
      kind: unitKind,
      remaining: spec.trainTime,
      total: spec.trainTime,
    });
    if (building.faction === 1) {
      this.emitSound('select');
    }
    return true;
  }

  issueRightClickOrder(wx: number, wy: number): void {
    const selected = this.getSelectedEntities().filter((e) => e.faction === 1);
    if (selected.length === 0) return;

    const target = this.findEntityAt(wx, wy);

    // If a player building is selected, set its rally point
    const buildings = selected.filter((e) => e.category === 'building');
    const units = selected.filter((e) => e.category === 'unit');
    if (buildings.length > 0 && units.length === 0) {
      for (const b of buildings) {
        b.rallyPoint = { x: wx, y: wy };
      }
      this.ripples.push({ x: wx, y: wy, color: '#63b3ed', age: 0, maxAge: 0.65 });
      this.emitSound('move');
      return;
    }

    if (units.length === 0) return;

    // Attack enemy
    if (target && target.faction === 2) {
      for (const u of units) {
        u.state = 'attacking';
        u.targetEntityId = target.id;
        u.targetX = target.x;
        u.targetY = target.y;
        this.computeUnitPath(u, target.x, target.y, target.id);
      }
      this.ripples.push({ x: target.x, y: target.y, color: '#ef4444', age: 0, maxAge: 0.7 });
      this.emitSound('move');
      return;
    }

    // Gather Gaia resource (villagers)
    if (target && target.category === 'resource' && target.resourceLeft > 0) {
      const villagers = units.filter((u) => u.kind === 'villager');
      const others = units.filter((u) => u.kind !== 'villager');
      for (const v of villagers) {
        v.state = 'gathering';
        v.targetEntityId = target.id;
        this.computeUnitPath(v, target.x, target.y, target.id);
      }
      if (others.length > 0) {
        this.issueMoveGroup(others, target.x, target.y);
      }
      this.ripples.push({ x: target.x, y: target.y, color: '#f59e0b', age: 0, maxAge: 0.7 });
      this.emitSound('move');
      return;
    }

    // Help construct incomplete friendly building or drop off resources
    if (target && target.faction === 1 && target.category === 'building') {
      const villagers = units.filter((u) => u.kind === 'villager');
      if (target.builtProgress < 1 && villagers.length > 0) {
        for (const v of villagers) {
          this.assignBuildOrder(v, target);
        }
        this.ripples.push({ x: target.x, y: target.y, color: '#e6b84c', age: 0, maxAge: 0.7 });
        this.emitSound('build_start');
        return;
      }
      if (
        (target.kind === 'town_center' || target.kind === 'mill') &&
        villagers.some((v) => v.carryAmount > 0)
      ) {
        for (const v of villagers) {
          if (v.carryAmount > 0) {
            v.state = 'returning';
            v.targetEntityId = target.id;
            this.computeUnitPath(v, target.x, target.y, target.id);
          }
        }
        this.ripples.push({ x: target.x, y: target.y, color: '#10b981', age: 0, maxAge: 0.65 });
        this.emitSound('move');
        return;
      }
    }

    // Standard terrain move with formation spread & flow field update
    this.issueMoveGroup(units, wx, wy);
    this.recomputeFlowField(wx, wy);
    this.ripples.push({ x: wx, y: wy, color: '#4ade80', age: 0, maxAge: 0.65 });
    this.emitSound('move');
  }

  issueMoveGroup(units: Entity[], wx: number, wy: number): void {
    const count = units.length;
    const cols = Math.ceil(Math.sqrt(count));
    const spacing = 0.85;
    for (let i = 0; i < count; i++) {
      const u = units[i];
      const row = Math.floor(i / cols);
      const col = i % cols;
      const offsetX = count > 1 ? (col - (cols - 1) * 0.5) * spacing : 0;
      const offsetY = count > 1 ? (row - (Math.ceil(count / cols) - 1) * 0.5) * spacing : 0;
      const gx = Math.max(0.5, Math.min(this.mapSize - 0.5, wx + offsetX));
      const gy = Math.max(0.5, Math.min(this.mapSize - 0.5, wy + offsetY));
      u.state = 'moving';
      u.targetEntityId = null;
      u.targetX = gx;
      u.targetY = gy;
      this.computeUnitPath(u, gx, gy);
    }
  }

  stopSelectedUnits(): void {
    for (const u of this.getSelectedEntities()) {
      if (u.faction === 1 && u.category === 'unit') {
        u.state = 'idle';
        u.path = [];
        u.targetEntityId = null;
        u.targetX = null;
        u.targetY = null;
      }
    }
  }

  issuePatrolSelected(): void {
    const units = this.getSelectedEntities().filter((e) => e.faction === 1 && e.category === 'unit');
    if (units.length === 0) return;
    for (const u of units) {
      u.patrolOrigin = { x: u.x, y: u.y };
      u.state = 'patrolling';
      const gx = this.enemyStart.x - 4;
      const gy = this.enemyStart.y - 4;
      u.targetX = gx;
      u.targetY = gy;
      this.computeUnitPath(u, gx, gy);
    }
    this.ripples.push({
      x: this.enemyStart.x - 4,
      y: this.enemyStart.y - 4,
      color: '#f97316',
      age: 0,
      maxAge: 0.8,
    });
    this.emitSound('move');
  }

  private assignBuildOrder(villager: Entity, building: Entity): void {
    villager.state = 'building';
    villager.targetEntityId = building.id;
    this.computeUnitPath(villager, building.x, building.y, building.id);
  }

  private computeUnitPath(unit: Entity, gx: number, gy: number, ignoreEntityId?: number): void {
    const cost =
      ignoreEntityId !== undefined
        ? buildCostField(this.tiles, this.entities, this.mapSize, ignoreEntityId)
        : this.ensureCostField();
    unit.path = findPathAStar(cost, this.mapSize, unit.x, unit.y, gx, gy);
  }

  /**
   * Editor Mode tool application (painting terrain or spawning/erasing entities).
   */
  applyEditorTool(wx: number, wy: number): void {
    const tx = Math.floor(wx);
    const ty = Math.floor(wy);
    if (tx < 0 || ty < 0 || tx >= this.mapSize || ty >= this.mapSize) return;

    const tool = this.editorTool;
    if (tool.type === 'terrain') {
      this.paintTerrain(tx, ty, tool.terrain);
    } else if (tool.type === 'erase') {
      const target = this.findEntityAt(wx, wy);
      if (target) {
        this.entities = this.entities.filter((e) => e.id !== target.id);
        this.costFieldDirty = true;
      }
    } else if (tool.type === 'spawn') {
      const spec = ENTITY_SPECS[tool.kind];
      if (spec.category === 'building' && !this.canPlaceBuildingAt(tool.kind, tx, ty)) {
        return;
      }
      if (this.tiles[ty][tx].terrain === 'water') return;
      const created = createEntity(
        this.nextEntityId++,
        tool.kind,
        tool.faction,
        tx + 0.5,
        ty + 0.5,
        1,
        Math.random(),
      );
      this.entities.push(created);
      this.costFieldDirty = true;
      this.emitSound('build_start');
    }
  }

  paintTerrain(tx: number, ty: number, terrain: TerrainType): void {
    if (tx < 0 || ty < 0 || tx >= this.mapSize || ty >= this.mapSize) return;
    this.tiles[ty][tx].terrain = terrain;
    if (terrain === 'water' || terrain === 'shallows') {
      this.tiles[ty][tx].elevation = 0;
    }
    this.costFieldDirty = true;
    this.terrainVersion++;
  }

  spawnParticles(
    x: number,
    y: number,
    z: number,
    color: string,
    count: number,
    spread = 1.6,
  ): void {
    for (let i = 0; i < count; i++) {
      const p = this.particles[this.particleCursor];
      this.particleCursor = (this.particleCursor + 1) % MAX_PARTICLES;
      const angle = Math.random() * Math.PI * 2;
      const spd = (0.3 + Math.random() * 0.8) * spread;
      p.active = true;
      p.x = x;
      p.y = y;
      p.z = z;
      p.vx = Math.cos(angle) * spd;
      p.vy = Math.sin(angle) * spd;
      p.vz = 1.4 + Math.random() * 2.0;
      p.life = 0;
      p.maxLife = 0.35 + Math.random() * 0.35;
      p.size = 2.2 + Math.random() * 2.4;
      p.color = color;
    }
  }

  /**
   * Advance the simulation by rawDt seconds (clamped to <= 0.05s).
   */
  step(rawDt: number): void {
    const dt = Math.min(Math.max(rawDt, 0), 0.05);

    // Visual effects always tick in real dt
    this.cameraTrauma = Math.max(0, this.cameraTrauma - dt * 2.2);
    if (this.statusBannerTimer > 0) {
      this.statusBannerTimer -= dt;
      if (this.statusBannerTimer <= 0) this.statusBanner = null;
    }

    for (const r of this.ripples) r.age += dt;
    this.ripples = this.ripples.filter((r) => r.age < r.maxAge);

    for (const p of this.particles) {
      if (!p.active) continue;
      p.life += dt;
      if (p.life >= p.maxLife) {
        p.active = false;
        continue;
      }
      p.x += p.vx * dt;
      p.y += p.vy * dt;
      p.z = Math.max(0, p.z + p.vz * dt);
      p.vz -= 7.5 * dt;
    }

    if (this.phase !== 'playing') return;

    // Hitstop freeze for heavy combat feedback
    if (this.hitstopTimer > 0) {
      this.hitstopTimer = Math.max(0, this.hitstopTimer - dt);
      return;
    }

    // Delayed outcome transition so defeat/victory beat lands cleanly
    if (this.pendingOutcome) {
      this.endDelayTimer -= dt;
      if (this.endDelayTimer <= 0) {
        this.phase = this.pendingOutcome;
        this.emitSound(this.pendingOutcome);
        this.pendingOutcome = null;
      }
      return;
    }

    this.stats.elapsedSec += dt;

    // Passive mill farm food income (each completed mill adds +3 food every 4 seconds)
    this.millIncomeTimer += dt;
    if (this.millIncomeTimer >= 4.0) {
      this.millIncomeTimer -= 4.0;
      for (const e of this.entities) {
        if (e.kind === 'mill' && e.builtProgress >= 1 && e.state !== 'dying') {
          if (e.faction === 1 || e.faction === 2) {
            this.resources[e.faction].food += 4;
            if (e.faction === 1) this.stats.resourcesGathered += 4;
          }
        }
      }
    }

    // Update entities
    for (const e of this.entities) {
      if (e.hitFlashTimer > 0) e.hitFlashTimer = Math.max(0, e.hitFlashTimer - dt);
      if (e.attackTimer > 0) e.attackTimer = Math.max(0, e.attackTimer - dt);

      if (e.state === 'dying') {
        e.deathTimer += dt;
        continue;
      }

      if (e.category === 'building') {
        this.updateBuilding(e, dt);
      } else if (e.category === 'unit') {
        this.updateUnit(e, dt);
      }
    }

    // Soft unit separation so units never stack onto one pixel
    this.resolveUnitSeparation(dt);

    // Update projectiles
    this.updateProjectiles(dt);

    // Clean up finished dying entities & depleted resources
    const beforeLen = this.entities.length;
    this.entities = this.entities.filter((e) => {
      if (e.state === 'dying' && e.deathTimer >= 0.45) return false;
      if (e.category === 'resource' && e.resourceLeft <= 0) return false;
      return true;
    });
    if (this.entities.length !== beforeLen) {
      this.costFieldDirty = true;
    }

    // Enemy AI commander (only active in Action Mode)
    if (this.mode === 'action') {
      this.updateEnemyAI(dt);
      this.checkWinLoss();
    }
  }

  private updateBuilding(b: Entity, dt: number): void {
    if (b.builtProgress < 1) return;

    // Training queue
    if (b.trainQueue.length > 0) {
      const current = b.trainQueue[0];
      current.remaining -= dt;
      if (current.remaining <= 0) {
        b.trainQueue.shift();
        const cost = this.ensureCostField();
        const spawnSpot = findNearestPassable(cost, this.mapSize, b.x + 1.8, b.y + 1.8, 5);
        const unit = createEntity(
          this.nextEntityId++,
          current.kind,
          b.faction,
          spawnSpot.x,
          spawnSpot.y,
          1,
          Math.random(),
        );
        this.entities.push(unit);
        if (b.rallyPoint) {
          unit.state = 'moving';
          unit.targetX = b.rallyPoint.x;
          unit.targetY = b.rallyPoint.y;
          this.computeUnitPath(unit, b.rallyPoint.x, b.rallyPoint.y);
        }
        if (b.faction === 1) {
          this.stats.unitsTrained++;
          this.emitSound('train_done');
        }
      }
    }

    // Defensive tower / Town Center arrow fire
    const spec = ENTITY_SPECS[b.kind];
    if (spec.attack > 0 && b.attackTimer <= 0) {
      const enemy = this.findNearestHostile(b, spec.range);
      if (enemy) {
        b.attackTimer = spec.attackCooldown;
        this.fireProjectile(b, enemy, spec.attack);
      }
    }
  }

  private updateUnit(u: Entity, dt: number): void {
    const spec = ENTITY_SPECS[u.kind];

    // Process attack windup
    if (u.windupTimer > 0) {
      u.windupTimer -= dt;
      if (u.windupTimer <= 0) {
        const target = this.getEntityById(u.targetEntityId);
        if (target && dist(u.x, u.y, target.x, target.y) <= spec.range + ENTITY_SPECS[target.kind].radius + 0.6) {
          if (spec.isRanged) {
            this.fireProjectile(u, target, spec.attack);
          } else {
            this.applyDamage(u, target, spec.attack);
            if (u.faction === 1 || target.faction === 1) this.emitSound('sword');
          }
        }
      }
      return;
    }

    if (u.state === 'moving' || u.state === 'patrolling') {
      // Auto-engage hostiles along patrol route
      if (u.state === 'patrolling' || (u.faction === 2 && u.kind !== 'villager')) {
        const hostile = this.findNearestHostile(u, spec.sight);
        if (hostile) {
          u.state = 'attacking';
          u.targetEntityId = hostile.id;
          return;
        }
      }

      const arrived = this.advanceAlongPath(u, spec.speed, dt);
      if (arrived) {
        if (u.state === 'patrolling' && u.patrolOrigin && u.targetX !== null && u.targetY !== null) {
          const next = { x: u.patrolOrigin.x, y: u.patrolOrigin.y };
          u.patrolOrigin = { x: u.targetX, y: u.targetY };
          u.targetX = next.x;
          u.targetY = next.y;
          this.computeUnitPath(u, next.x, next.y);
        } else {
          u.state = 'idle';
          u.targetX = null;
          u.targetY = null;
        }
      }
      return;
    }

    if (u.state === 'gathering') {
      let node = this.getEntityById(u.targetEntityId);
      if (!node || node.resourceLeft <= 0) {
        // Auto-seek nearest same-type resource within 7 tiles
        node = this.findNearestResource(u.x, u.y, u.carryType ?? undefined, 7);
        if (!node) {
          if (u.carryAmount > 0) {
            this.sendVillagerToDropOff(u);
          } else {
            u.state = 'idle';
          }
          return;
        }
        u.targetEntityId = node.id;
        this.computeUnitPath(u, node.x, node.y, node.id);
      }

      const d = dist(u.x, u.y, node.x, node.y);
      if (d > ENTITY_SPECS[node.kind].radius + 0.75) {
        if (u.path.length === 0) this.computeUnitPath(u, node.x, node.y, node.id);
        this.advanceAlongPath(u, spec.speed, dt);
      } else {
        u.path = [];
        u.facing = Math.atan2(node.y - u.y, node.x - u.x);
        u.gatherTimer += dt;
        const rType = ENTITY_SPECS[node.kind].resourceType!;
        if (u.carryType !== rType) {
          u.carryType = rType;
          u.carryAmount = 0;
        }
        if (u.gatherTimer >= 0.75) {
          u.gatherTimer -= 0.75;
          const taken = Math.min(2, node.resourceLeft, VILLAGER_CARRY_CAP - u.carryAmount);
          node.resourceLeft -= taken;
          u.carryAmount += taken;
          const chipColor =
            rType === 'wood' ? '#8b5a2b' : rType === 'gold' ? '#fbbf24' : rType === 'stone' ? '#cbd5e1' : '#f43f5e';
          this.spawnParticles(node.x, node.y, 0.5, chipColor, 4, 1.1);
          if (u.faction === 1) this.emitSound('gather');

          if (u.carryAmount >= VILLAGER_CARRY_CAP || node.resourceLeft <= 0) {
            this.sendVillagerToDropOff(u);
          }
        }
      }
      return;
    }

    if (u.state === 'returning') {
      const dropOff = this.getEntityById(u.targetEntityId) ?? this.findNearestDropOff(u);
      if (!dropOff) {
        u.state = 'idle';
        return;
      }
      u.targetEntityId = dropOff.id;
      const d = dist(u.x, u.y, dropOff.x, dropOff.y);
      if (d > ENTITY_SPECS[dropOff.kind].radius + 0.85) {
        if (u.path.length === 0) this.computeUnitPath(u, dropOff.x, dropOff.y, dropOff.id);
        this.advanceAlongPath(u, spec.speed, dt);
      } else {
        if (u.carryType && u.carryAmount > 0 && (u.faction === 1 || u.faction === 2)) {
          this.resources[u.faction][u.carryType] += u.carryAmount;
          if (u.faction === 1) this.stats.resourcesGathered += u.carryAmount;
          u.carryAmount = 0;
        }
        // Automatically resume gathering nearest matching resource
        const nextNode = this.findNearestResource(u.x, u.y, u.carryType ?? undefined, 14);
        if (nextNode) {
          u.state = 'gathering';
          u.targetEntityId = nextNode.id;
          this.computeUnitPath(u, nextNode.x, nextNode.y, nextNode.id);
        } else {
          u.state = 'idle';
        }
      }
      return;
    }

    if (u.state === 'building') {
      const building = this.getEntityById(u.targetEntityId);
      if (!building || building.builtProgress >= 1) {
        u.state = 'idle';
        u.targetEntityId = null;
        return;
      }
      const bSpec = ENTITY_SPECS[building.kind];
      const d = dist(u.x, u.y, building.x, building.y);
      if (d > bSpec.radius + 0.9) {
        if (u.path.length === 0) this.computeUnitPath(u, building.x, building.y, building.id);
        this.advanceAlongPath(u, spec.speed, dt);
      } else {
        u.path = [];
        u.facing = Math.atan2(building.y - u.y, building.x - u.x);
        const rate = dt / Math.max(2, bSpec.trainTime);
        building.builtProgress = Math.min(1, building.builtProgress + rate);
        building.hp = Math.min(building.maxHp, Math.round(building.hp + building.maxHp * rate));
        if (Math.random() < dt * 4) {
          this.spawnParticles(building.x, building.y, 0.4, '#d6c3a1', 3, 1.0);
        }
        if (building.builtProgress >= 1) {
          building.hp = building.maxHp;
          u.state = 'idle';
          u.targetEntityId = null;
          if (building.faction === 1) {
            this.stats.buildingsBuilt++;
            this.emitSound('build_done');
          }
        }
      }
      return;
    }

    if (u.state === 'attacking') {
      let target = this.getEntityById(u.targetEntityId);
      if (!target) {
        target = this.findNearestHostile(u, spec.sight) ?? undefined;
        if (!target) {
          u.state = 'idle';
          u.targetEntityId = null;
          return;
        }
        u.targetEntityId = target.id;
      }

      const targetRadius = ENTITY_SPECS[target.kind].radius;
      const d = dist(u.x, u.y, target.x, target.y);

      // Distinct kiter AI policy for enemy archers: back off slightly if melee enemy closes in
      if (u.faction === 2 && u.aiPolicy === 'kiter' && d < 2.4 && u.attackTimer > 0.35) {
        const dx = u.x - target.x;
        const dy = u.y - target.y;
        const len = Math.max(0.01, Math.hypot(dx, dy));
        const nx = u.x + (dx / len) * spec.speed * dt * 0.85;
        const ny = u.y + (dy / len) * spec.speed * dt * 0.85;
        if (this.isWalkablePoint(nx, ny)) {
          u.x = nx;
          u.y = ny;
          u.walkPhase += spec.speed * dt * 2.5;
        }
        return;
      }

      if (d > spec.range + targetRadius) {
        if (u.path.length === 0 || (u.targetX !== null && dist(u.targetX, u.targetY!, target.x, target.y) > 1.5)) {
          u.targetX = target.x;
          u.targetY = target.y;
          this.computeUnitPath(u, target.x, target.y, target.id);
        }
        this.advanceAlongPath(u, spec.speed, dt);
      } else {
        u.path = [];
        u.facing = Math.atan2(target.y - u.y, target.x - u.x);
        if (u.attackTimer <= 0) {
          u.attackTimer = spec.attackCooldown;
          u.windupTimer = spec.attackWindup;
        }
      }
      return;
    }

    // Idle military units auto-defend against nearby threats
    if (u.state === 'idle' && u.kind !== 'villager') {
      const threat = this.findNearestHostile(u, spec.sight * 0.85);
      if (threat) {
        u.state = 'attacking';
        u.targetEntityId = threat.id;
      }
    }
  }

  private advanceAlongPath(u: Entity, speed: number, dt: number): boolean {
    if (u.path.length === 0) return true;
    const wp = u.path[0];
    const dx = wp.x - u.x;
    const dy = wp.y - u.y;
    const d = Math.hypot(dx, dy);
    const stepDist = speed * dt;

    if (d <= stepDist || d < 0.06) {
      u.x = wp.x;
      u.y = wp.y;
      u.walkPhase += d * 3.2;
      u.path.shift();
      return u.path.length === 0;
    }

    const nx = u.x + (dx / d) * stepDist;
    const ny = u.y + (dy / d) * stepDist;
    u.x = Math.max(0.4, Math.min(this.mapSize - 0.4, nx));
    u.y = Math.max(0.4, Math.min(this.mapSize - 0.4, ny));
    u.facing = Math.atan2(dy, dx);
    u.walkPhase += stepDist * 3.2;
    return false;
  }

  private resolveUnitSeparation(dt: number): void {
    const units = this.entities.filter((e) => e.category === 'unit' && e.state !== 'dying');
    for (let i = 0; i < units.length; i++) {
      const a = units[i];
      const ra = ENTITY_SPECS[a.kind].radius;
      for (let j = i + 1; j < units.length; j++) {
        const b = units[j];
        const minDist = ra + ENTITY_SPECS[b.kind].radius;
        const dx = b.x - a.x;
        const dy = b.y - a.y;
        const dSq = dx * dx + dy * dy;
        if (dSq > 0.0001 && dSq < minDist * minDist) {
          const d = Math.sqrt(dSq);
          const push = (minDist - d) * 3.5 * dt;
          const px = (dx / d) * push;
          const py = (dy / d) * push;
          if (this.isWalkablePoint(a.x - px, a.y - py)) {
            a.x -= px;
            a.y -= py;
          }
          if (this.isWalkablePoint(b.x + px, b.y + py)) {
            b.x += px;
            b.y += py;
          }
        }
      }
    }
  }

  private isWalkablePoint(x: number, y: number): boolean {
    const tx = Math.floor(x);
    const ty = Math.floor(y);
    if (tx < 0 || ty < 0 || tx >= this.mapSize || ty >= this.mapSize) return false;
    return this.tiles[ty][tx].terrain !== 'water';
  }

  private fireProjectile(attacker: Entity, target: Entity, damage: number): void {
    const d = Math.max(0.5, dist(attacker.x, attacker.y, target.x, target.y));
    this.projectiles.push({
      id: this.nextProjectileId++,
      faction: attacker.faction,
      fromX: attacker.x,
      fromY: attacker.y,
      x: attacker.x,
      y: attacker.y,
      targetX: target.x,
      targetY: target.y,
      targetId: target.id,
      damage,
      progress: 0,
      duration: Math.max(0.18, d / 11.5),
      arcHeight: Math.min(2.2, d * 0.28),
    });
    if (attacker.faction === 1 || target.faction === 1) {
      this.emitSound('bow');
    }
  }

  private updateProjectiles(dt: number): void {
    const remaining: Projectile[] = [];
    for (const proj of this.projectiles) {
      proj.progress += dt / proj.duration;
      const target = this.getEntityById(proj.targetId);
      if (target) {
        proj.targetX = target.x;
        proj.targetY = target.y;
      }
      proj.x = proj.fromX + (proj.targetX - proj.fromX) * Math.min(1, proj.progress);
      proj.y = proj.fromY + (proj.targetY - proj.fromY) * Math.min(1, proj.progress);

      if (proj.progress >= 1) {
        if (target) {
          this.applyDamage(null, target, proj.damage, proj.faction);
        }
      } else {
        remaining.push(proj);
      }
    }
    this.projectiles = remaining;
  }

  private applyDamage(
    attacker: Entity | null,
    target: Entity,
    rawDamage: number,
    attackerFaction?: FactionId,
  ): void {
    if (target.state === 'dying') return;
    const armor = ENTITY_SPECS[target.kind].armor;
    const bonusVsBuilding =
      attacker && attacker.kind === 'swordsman' && target.category === 'building' ? 6 : 0;
    const dmg = Math.max(1, rawDamage + bonusVsBuilding - armor);
    target.hp = Math.max(0, target.hp - dmg);
    target.hitFlashTimer = 0.08;

    this.spawnParticles(
      target.x,
      target.y,
      0.5,
      target.category === 'building' ? '#d4a373' : '#ef4444',
      target.category === 'building' ? 7 : 5,
      1.5,
    );

    if (target.hp <= 0) {
      target.state = 'dying';
      target.deathTimer = 0;
      target.selected = false;
      this.costFieldDirty = true;
      const isHeavy = target.category === 'building';
      if (isHeavy) {
        this.hitstopTimer = 0.05;
        this.cameraTrauma = Math.min(1, this.cameraTrauma + 0.55);
        this.spawnParticles(target.x, target.y, 0.8, '#f59e0b', 22, 2.8);
      } else {
        this.spawnParticles(target.x, target.y, 0.4, '#dc2626', 12, 1.9);
      }
      if (target.faction === 2 && (attacker?.faction === 1 || attackerFaction === 1)) {
        this.stats.enemiesDefeated++;
      }
      this.emitSound('death');
    } else if (target.faction === 1 || attacker?.faction === 1) {
      this.emitSound('hit');
    }
  }

  private sendVillagerToDropOff(v: Entity): void {
    const dropOff = this.findNearestDropOff(v);
    if (!dropOff) {
      v.state = 'idle';
      return;
    }
    v.state = 'returning';
    v.targetEntityId = dropOff.id;
    this.computeUnitPath(v, dropOff.x, dropOff.y, dropOff.id);
  }

  private findNearestDropOff(u: Entity): Entity | undefined {
    let best: Entity | undefined;
    let bestD = Infinity;
    for (const e of this.entities) {
      if (e.state === 'dying' || e.faction !== u.faction || e.builtProgress < 1) continue;
      if (e.kind !== 'town_center' && e.kind !== 'mill') continue;
      const d = distSq(u.x, u.y, e.x, e.y);
      if (d < bestD) {
        bestD = d;
        best = e;
      }
    }
    return best;
  }

  private findNearestResource(
    x: number,
    y: number,
    resourceType?: string,
    maxDist = 15,
  ): Entity | undefined {
    let best: Entity | undefined;
    let bestD = maxDist * maxDist;
    for (const e of this.entities) {
      if (e.category !== 'resource' || e.resourceLeft <= 0) continue;
      if (resourceType && ENTITY_SPECS[e.kind].resourceType !== resourceType) continue;
      const d = distSq(x, y, e.x, e.y);
      if (d < bestD) {
        bestD = d;
        best = e;
      }
    }
    return best;
  }

  private findNearestHostile(source: Entity, range: number): Entity | null {
    const hostileFaction: FactionId = source.faction === 1 ? 2 : 1;
    let best: Entity | null = null;
    let bestD = Infinity;
    for (const e of this.entities) {
      if (e.state === 'dying' || e.faction !== hostileFaction) continue;
      const d = dist(source.x, source.y, e.x, e.y) - ENTITY_SPECS[e.kind].radius;
      if (d <= range && d < bestD) {
        bestD = d;
        best = e;
      }
    }
    return best;
  }

  /**
   * Enemy AI commander: assigns idle villagers, trains balanced compositions, and launches
   * escalating multi-archetype raids (raider cavalry, kiter archers, siege swordsmen).
   */
  private updateEnemyAI(dt: number): void {
    this.aiDecisionTimer -= dt;
    if (this.aiDecisionTimer > 0) return;
    this.aiDecisionTimer = this.difficulty === 'hard' ? 4.0 : 6.0;

    // 1. Keep enemy villagers gathering
    for (const e of this.entities) {
      if (e.faction === 2 && e.kind === 'villager' && e.state === 'idle') {
        const res = this.findNearestResource(e.x, e.y, undefined, 16);
        if (res) {
          e.state = 'gathering';
          e.targetEntityId = res.id;
          this.computeUnitPath(e, res.x, res.y, res.id);
        }
      }
    }

    // 2. Train units from enemy Town Center & Barracks
    const enemyTc = this.entities.find((e) => e.faction === 2 && e.kind === 'town_center' && e.state !== 'dying');
    const enemyBarracks = this.entities.find(
      (e) => e.faction === 2 && e.kind === 'barracks' && e.state !== 'dying' && e.builtProgress >= 1,
    );

    const enemyVillagers = this.entities.filter((e) => e.faction === 2 && e.kind === 'villager' && e.state !== 'dying');
    if (enemyTc && enemyVillagers.length < 4 && enemyTc.trainQueue.length === 0) {
      this.queueTrainUnit(enemyTc.id, 'villager');
    }

    if (enemyBarracks && enemyBarracks.trainQueue.length < 2) {
      const choices: EntityKind[] = ['swordsman', 'archer', 'cavalry'];
      const pick = choices[this.aiWaveCount % choices.length];
      this.queueTrainUnit(enemyBarracks.id, pick);
    }

    // 3. Launch coordinated raids once enough military units are ready (after 35s opening grace)
    if (this.stats.elapsedSec < 35) return;

    const enemyMilitary = this.entities.filter(
      (e) =>
        e.faction === 2 &&
        e.category === 'unit' &&
        e.kind !== 'villager' &&
        e.state === 'idle',
    );
    const waveSize = this.difficulty === 'hard' ? 3 : 4;
    if (enemyMilitary.length >= waveSize) {
      this.aiWaveCount++;
      const playerTarget =
        this.entities.find((e) => e.faction === 1 && e.kind === 'town_center' && e.state !== 'dying') ??
        this.entities.find((e) => e.faction === 1 && e.state !== 'dying');
      if (playerTarget) {
        for (const unit of enemyMilitary) {
          // Siege swordsmen target buildings directly; raiders & kiters engage units/economy
          let chosenTarget = playerTarget;
          if (unit.aiPolicy === 'raider') {
            const vill = this.entities.find((e) => e.faction === 1 && e.kind === 'villager' && e.state !== 'dying');
            if (vill) chosenTarget = vill;
          }
          unit.state = 'attacking';
          unit.targetEntityId = chosenTarget.id;
          this.computeUnitPath(unit, chosenTarget.x, chosenTarget.y, chosenTarget.id);
        }
        this.setStatusBanner('Enemy raiding party spotted crossing the river!', 3.2);
      }
    }
  }

  private checkWinLoss(): void {
    const enemyTc = this.entities.find((e) => e.faction === 2 && e.kind === 'town_center' && e.state !== 'dying');
    const enemyUnits = this.entities.some((e) => e.faction === 2 && e.category === 'unit' && e.state !== 'dying');
    if (!enemyTc && !enemyUnits) {
      this.pendingOutcome = 'victory';
      this.endDelayTimer = 0.5;
      return;
    }

    const playerTc = this.entities.find((e) => e.faction === 1 && e.kind === 'town_center' && e.state !== 'dying');
    const playerUnits = this.entities.some((e) => e.faction === 1 && e.category === 'unit' && e.state !== 'dying');
    if (!playerTc && !playerUnits) {
      this.pendingOutcome = 'defeat';
      this.endDelayTimer = 0.5;
    }
  }

  getHudSnapshot(): HudSnapshot {
    const pop = this.getPopulation(1);
    const selected = this.getSelectedEntities();
    const enemyTc = this.entities.find((e) => e.faction === 2 && e.kind === 'town_center' && e.state !== 'dying');
    const playerTc = this.entities.find((e) => e.faction === 1 && e.kind === 'town_center' && e.state !== 'dying');

    return {
      phase: this.phase,
      mode: this.mode,
      difficulty: this.difficulty,
      seed: this.seed,
      resources: { ...this.resources[1] },
      popUsed: pop.used,
      popCap: pop.cap,
      elapsedSec: Math.floor(this.stats.elapsedSec),
      showFlowField: this.showFlowField,
      placingBuilding: this.placingBuilding,
      editorTool: this.editorTool,
      selectedEntities: selected.map((e) => ({
        id: e.id,
        kind: e.kind,
        name: ENTITY_SPECS[e.kind].name,
        category: e.category,
        faction: e.faction,
        hp: e.hp,
        maxHp: e.maxHp,
        state: e.state,
        carryType: e.carryType,
        carryAmount: e.carryAmount,
        builtProgress: e.builtProgress,
        resourceLeft: e.resourceLeft,
        resourceMax: e.resourceMax,
        trainQueue: e.trainQueue.map((item) => ({ ...item })),
      })),
      statusBanner: this.statusBanner,
      stats: { ...this.stats },
      enemyTcHpRatio: enemyTc ? enemyTc.hp / enemyTc.maxHp : 0,
      playerTcHpRatio: playerTc ? playerTc.hp / playerTc.maxHp : 0,
    };
  }
}
