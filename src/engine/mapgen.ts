import type { Entity, EntityKind, FactionId, Tile } from './types';
import { ENTITY_SPECS, MAP_SIZE } from './types';

export function mulberry32(seed: number): () => number {
  let a = seed >>> 0;
  return () => {
    a |= 0;
    a = (a + 0x6d2b79f5) | 0;
    let t = Math.imul(a ^ (a >>> 15), 1 | a);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

export function createEntity(
  id: number,
  kind: EntityKind,
  faction: FactionId,
  x: number,
  y: number,
  builtProgress = 1,
  variant = 0,
): Entity {
  const spec = ENTITY_SPECS[kind];
  const aiPolicy =
    kind === 'archer'
      ? 'kiter'
      : kind === 'cavalry'
        ? 'raider'
        : kind === 'swordsman'
          ? 'siege'
          : 'worker';

  return {
    id,
    kind,
    category: spec.category,
    faction,
    x,
    y,
    hp: Math.max(1, Math.round(spec.maxHp * Math.max(0.15, builtProgress))),
    maxHp: spec.maxHp,
    state: 'idle',
    facing: faction === 1 ? Math.PI * 0.25 : -Math.PI * 0.75,
    walkPhase: 0,
    selected: false,
    path: [],
    targetX: null,
    targetY: null,
    targetEntityId: null,
    patrolOrigin: null,
    carryType: null,
    carryAmount: 0,
    gatherTimer: 0,
    builtProgress,
    trainQueue: [],
    rallyPoint: null,
    attackTimer: 0,
    windupTimer: 0,
    hitFlashTimer: 0,
    deathTimer: 0,
    aiPolicy,
    resourceLeft: spec.resourceAmount ?? 0,
    resourceMax: spec.resourceAmount ?? 0,
    variant,
  };
}

export interface GeneratedMap {
  tiles: Tile[][];
  entities: Entity[];
  nextId: number;
  playerStart: { x: number; y: number };
  enemyStart: { x: number; y: number };
}

/**
 * Generate a balanced medieval river-valley skirmish map with two crossable fords,
 * starting Town Centers, villagers, scouts, berry groves, pine forests, gold veins, and stone quarries.
 */
export function generateSkirmishMap(seed: number, mapSize = MAP_SIZE): GeneratedMap {
  const rng = mulberry32(seed);
  const tiles: Tile[][] = [];

  for (let y = 0; y < mapSize; y++) {
    const row: Tile[] = [];
    for (let x = 0; x < mapSize; x++) {
      row.push({
        terrain: 'grass',
        elevation: 0,
        variation: rng(),
      });
    }
    tiles.push(row);
  }

  const playerStart = { x: 10, y: 10 };
  const enemyStart = { x: mapSize - 11, y: mapSize - 11 };

  // Carve a scenic meandering river dividing the valley diagonally with two broad stone/shallows fords
  const phase = rng() * Math.PI * 2;
  for (let y = 0; y < mapSize; y++) {
    for (let x = 0; x < mapSize; x++) {
      const diag = x + y - mapSize;
      const meander = Math.sin((x - y) * 0.16 + phase) * 2.4;
      const riverDist = Math.abs(diag - meander);

      if (riverDist < 1.65) {
        // Two wide walkable fords for tactical crossings
        const along = x - y;
        const nearNorthFord = Math.abs(along + 10) < 3.0;
        const nearSouthFord = Math.abs(along - 10) < 3.0;
        tiles[y][x].terrain = nearNorthFord || nearSouthFord ? 'shallows' : 'water';
        tiles[y][x].elevation = 0;
      } else if (riverDist < 2.6) {
        tiles[y][x].terrain = 'dirt';
      } else {
        // Gentle elevation hills near map corners and flanks
        const dPlayer = Math.hypot(x - playerStart.x, y - playerStart.y);
        const dEnemy = Math.hypot(x - enemyStart.x, y - enemyStart.y);
        if (dPlayer > 8 && dEnemy > 8 && riverDist > 5.5) {
          const hill = Math.sin(x * 0.23 + phase) * Math.cos(y * 0.23 - phase);
          if (hill > 0.45) {
            tiles[y][x].elevation = 1;
          }
        }
      }
    }
  }

  // Paint dirt plazas around both Town Centers & a worn trade road toward the fords
  const paintCircle = (cx: number, cy: number, r: number, terrain: Tile['terrain']) => {
    for (let y = Math.max(0, Math.floor(cy - r)); y <= Math.min(mapSize - 1, Math.ceil(cy + r)); y++) {
      for (let x = Math.max(0, Math.floor(cx - r)); x <= Math.min(mapSize - 1, Math.ceil(cx + r)); x++) {
        if (Math.hypot(x - cx, y - cy) <= r && tiles[y][x].terrain !== 'water') {
          tiles[y][x].terrain = terrain;
          tiles[y][x].elevation = 0;
        }
      }
    }
  };

  paintCircle(playerStart.x, playerStart.y, 4.2, 'dirt');
  paintCircle(enemyStart.x, enemyStart.y, 4.2, 'dirt');

  // Paint road connecting player plaza -> north ford -> enemy plaza
  const roadWaypoints = [
    playerStart,
    { x: Math.floor(mapSize * 0.36), y: Math.floor(mapSize * 0.6) },
    { x: Math.floor(mapSize * 0.5) - 5, y: Math.floor(mapSize * 0.5) + 5 },
    enemyStart,
  ];
  for (let i = 0; i < roadWaypoints.length - 1; i++) {
    const a = roadWaypoints[i];
    const b = roadWaypoints[i + 1];
    const steps = 40;
    for (let s = 0; s <= steps; s++) {
      const rx = Math.round(a.x + ((b.x - a.x) * s) / steps);
      const ry = Math.round(a.y + ((b.y - a.y) * s) / steps);
      if (rx >= 1 && ry >= 1 && rx < mapSize - 1 && ry < mapSize - 1) {
        if (tiles[ry][rx].terrain === 'grass' || tiles[ry][rx].terrain === 'dirt') {
          tiles[ry][rx].terrain = 'road';
        }
      }
    }
  }

  const entities: Entity[] = [];
  let nextId = 1;
  const occupied = new Set<string>();

  const markOccupied = (x: number, y: number, fp = 1) => {
    const half = Math.floor(fp / 2);
    const cx = Math.floor(x);
    const cy = Math.floor(y);
    for (let dy = -half; dy < fp - half; dy++) {
      for (let dx = -half; dx < fp - half; dx++) {
        occupied.add(`${cx + dx},${cy + dy}`);
      }
    }
  };

  const canPlaceResource = (x: number, y: number): boolean => {
    if (x < 1 || y < 1 || x >= mapSize - 1 || y >= mapSize - 1) return false;
    const t = tiles[y][x].terrain;
    if (t === 'water' || t === 'shallows' || t === 'road') return false;
    if (occupied.has(`${x},${y}`)) return false;
    if (Math.hypot(x - playerStart.x, y - playerStart.y) < 5.2) return false;
    if (Math.hypot(x - enemyStart.x, y - enemyStart.y) < 5.2) return false;
    return true;
  };

  const spawn = (kind: EntityKind, faction: FactionId, x: number, y: number, built = 1) => {
    const e = createEntity(nextId++, kind, faction, x, y, built, rng());
    entities.push(e);
    if (e.category === 'building' || e.category === 'resource') {
      markOccupied(x, y, ENTITY_SPECS[kind].footprint);
    }
    return e;
  };

  // Player 1 Starting Base (Blue)
  spawn('town_center', 1, playerStart.x + 0.5, playerStart.y + 0.5);
  spawn('house', 1, playerStart.x - 3.5, playerStart.y + 1.5);
  spawn('villager', 1, playerStart.x + 2.6, playerStart.y + 1.4);
  spawn('villager', 1, playerStart.x + 1.5, playerStart.y + 2.8);
  spawn('villager', 1, playerStart.x - 1.2, playerStart.y + 2.8);
  spawn('villager', 1, playerStart.x + 2.8, playerStart.y - 0.6);
  spawn('cavalry', 1, playerStart.x + 3.6, playerStart.y + 3.2);
  spawn('swordsman', 1, playerStart.x + 4.0, playerStart.y + 1.8);

  // Player 2 Starting Base (Crimson AI)
  spawn('town_center', 2, enemyStart.x + 0.5, enemyStart.y + 0.5);
  spawn('barracks', 2, enemyStart.x - 3.5, enemyStart.y - 1.5);
  spawn('watch_tower', 2, enemyStart.x - 5.5, enemyStart.y - 4.5);
  spawn('house', 2, enemyStart.x + 3.5, enemyStart.y - 1.5);
  spawn('villager', 2, enemyStart.x - 2.4, enemyStart.y + 1.4);
  spawn('villager', 2, enemyStart.x + 1.5, enemyStart.y - 2.6);
  spawn('swordsman', 2, enemyStart.x - 4.2, enemyStart.y - 3.2);
  spawn('archer', 2, enemyStart.x - 3.2, enemyStart.y - 4.2);

  // Guaranteed nearby starting resources for Player 1 & Player 2
  const addCluster = (cx: number, cy: number, kind: EntityKind, count: number, spread: number) => {
    let placed = 0;
    let attempts = 0;
    while (placed < count && attempts < count * 12) {
      attempts++;
      const ox = Math.round(cx + (rng() - 0.5) * spread * 2);
      const oy = Math.round(cy + (rng() - 0.5) * spread * 2);
      if (canPlaceResource(ox, oy)) {
        spawn(kind, 0, ox + 0.5, oy + 0.5);
        if (kind === 'tree') {
          tiles[oy][ox].terrain = 'forest_floor';
        }
        placed++;
      }
    }
  };

  // Player nearby economy clusters
  addCluster(playerStart.x + 6, playerStart.y - 3, 'berry_bush', 5, 2.2);
  addCluster(playerStart.x - 4, playerStart.y + 6, 'gold_mine', 4, 1.8);
  addCluster(playerStart.x + 5, playerStart.y + 6, 'stone_quarry', 3, 1.6);
  addCluster(playerStart.x - 6, playerStart.y - 5, 'tree', 18, 3.8);
  addCluster(playerStart.x + 1, playerStart.y - 7, 'tree', 12, 3.0);

  // Enemy nearby economy clusters
  addCluster(enemyStart.x - 6, enemyStart.y + 3, 'berry_bush', 5, 2.2);
  addCluster(enemyStart.x + 4, enemyStart.y - 6, 'gold_mine', 4, 1.8);
  addCluster(enemyStart.x - 5, enemyStart.y - 6, 'stone_quarry', 3, 1.6);
  addCluster(enemyStart.x + 6, enemyStart.y + 5, 'tree', 18, 3.8);

  // Contested central gold & stone mines near the river banks
  addCluster(Math.floor(mapSize * 0.28), Math.floor(mapSize * 0.72), 'gold_mine', 4, 2.0);
  addCluster(Math.floor(mapSize * 0.72), Math.floor(mapSize * 0.28), 'gold_mine', 4, 2.0);
  addCluster(Math.floor(mapSize * 0.24), Math.floor(mapSize * 0.62), 'stone_quarry', 3, 1.8);
  addCluster(Math.floor(mapSize * 0.76), Math.floor(mapSize * 0.38), 'stone_quarry', 3, 1.8);

  // Additional scenic pine woodlands around the map perimeter
  const groveCenters = [
    { x: 5, y: 22 },
    { x: 22, y: 5 },
    { x: mapSize - 6, y: 20 },
    { x: 20, y: mapSize - 6 },
    { x: 14, y: 26 },
    { x: 28, y: 14 },
  ];
  for (const g of groveCenters) {
    addCluster(g.x, g.y, 'tree', 14, 3.5);
  }

  return {
    tiles,
    entities,
    nextId,
    playerStart,
    enemyStart,
  };
}
