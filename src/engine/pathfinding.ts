import type { Entity, FlowFieldData, Tile, Vec2 } from './types';
import { ENTITY_SPECS } from './types';

export const IMPASSABLE_COST = 255;

const DIRS_8: ReadonlyArray<[number, number, number]> = [
  [1, 0, 10],
  [-1, 0, 10],
  [0, 1, 10],
  [0, -1, 10],
  [1, 1, 14],
  [-1, 1, 14],
  [1, -1, 14],
  [-1, -1, 14],
];

/**
 * Build a tile cost field (inspired by libopenage/pathfinding/cost_field).
 * Water = 255 (impassable), road = 1, grass/dirt = 2, shallows = 4, buildings/trees = 255.
 */
export function buildCostField(
  tiles: Tile[][],
  entities: Entity[],
  mapSize: number,
  ignoreEntityId?: number,
): Uint8Array {
  const cost = new Uint8Array(mapSize * mapSize);
  for (let y = 0; y < mapSize; y++) {
    const row = tiles[y];
    for (let x = 0; x < mapSize; x++) {
      const t = row[x].terrain;
      let c = 2;
      if (t === 'water') c = IMPASSABLE_COST;
      else if (t === 'road') c = 1;
      else if (t === 'shallows') c = 4;
      else if (t === 'forest_floor') c = 3;
      cost[y * mapSize + x] = c;
    }
  }

  for (const e of entities) {
    if (e.state === 'dying' || e.id === ignoreEntityId) continue;
    if (e.category === 'building') {
      const fp = ENTITY_SPECS[e.kind].footprint;
      const half = Math.floor(fp / 2);
      const cx = Math.floor(e.x);
      const cy = Math.floor(e.y);
      for (let dy = -half; dy < fp - half; dy++) {
        for (let dx = -half; dx < fp - half; dx++) {
          const tx = cx + dx;
          const ty = cy + dy;
          if (tx >= 0 && ty >= 0 && tx < mapSize && ty < mapSize) {
            cost[ty * mapSize + tx] = IMPASSABLE_COST;
          }
        }
      }
    } else if (e.category === 'resource' && e.resourceLeft > 0) {
      const tx = Math.floor(e.x);
      const ty = Math.floor(e.y);
      if (tx >= 0 && ty >= 0 && tx < mapSize && ty < mapSize) {
        cost[ty * mapSize + tx] = IMPASSABLE_COST;
      }
    }
  }

  return cost;
}

/**
 * Compute Dijkstra integration field and normalized flow vectors toward (goalX, goalY),
 * replicating libopenage/pathfinding/integration_field & flow_field.
 */
export function computeFlowField(
  cost: Uint8Array,
  mapSize: number,
  rawGoalX: number,
  rawGoalY: number,
): FlowFieldData {
  const passable = findNearestPassable(cost, mapSize, rawGoalX, rawGoalY, 8);
  const goalX = Math.max(0, Math.min(mapSize - 1, Math.floor(passable.x)));
  const goalY = Math.max(0, Math.min(mapSize - 1, Math.floor(passable.y)));
  const total = mapSize * mapSize;
  const integration = new Uint16Array(total);
  integration.fill(65535);
  const flowX = new Float32Array(total);
  const flowY = new Float32Array(total);

  const startIdx = goalY * mapSize + goalX;
  integration[startIdx] = 0;

  // Bucketed / circular queue Dijkstra (fast, zero-dependency, deterministic)
  const queue: number[] = [startIdx];
  let head = 0;

  while (head < queue.length) {
    const idx = queue[head++];
    const cx = idx % mapSize;
    const cy = (idx - cx) / mapSize;
    const baseDist = integration[idx];

    for (let d = 0; d < 4; d++) {
      const nx = cx + DIRS_8[d][0];
      const ny = cy + DIRS_8[d][1];
      if (nx < 0 || ny < 0 || nx >= mapSize || ny >= mapSize) continue;
      const nIdx = ny * mapSize + nx;
      const tileCost = cost[nIdx];
      if (tileCost === IMPASSABLE_COST) continue;
      const nextDist = baseDist + tileCost * 10;
      if (nextDist < integration[nIdx]) {
        integration[nIdx] = nextDist;
        queue.push(nIdx);
      }
    }
  }

  for (let y = 0; y < mapSize; y++) {
    for (let x = 0; x < mapSize; x++) {
      const idx = y * mapSize + x;
      if (cost[idx] === IMPASSABLE_COST || integration[idx] === 65535) continue;
      if (x === goalX && y === goalY) continue;

      let bestDist = integration[idx];
      let bestDx = 0;
      let bestDy = 0;

      for (const [dx, dy] of DIRS_8) {
        const nx = x + dx;
        const ny = y + dy;
        if (nx < 0 || ny < 0 || nx >= mapSize || ny >= mapSize) continue;
        // Prevent cutting corners diagonally through impassable walls
        if (dx !== 0 && dy !== 0) {
          if (
            cost[y * mapSize + nx] === IMPASSABLE_COST ||
            cost[ny * mapSize + x] === IMPASSABLE_COST
          ) {
            continue;
          }
        }
        const nd = integration[ny * mapSize + nx];
        if (nd < bestDist) {
          bestDist = nd;
          bestDx = dx;
          bestDy = dy;
        }
      }

      const len = Math.hypot(bestDx, bestDy);
      if (len > 0) {
        flowX[idx] = bestDx / len;
        flowY[idx] = bestDy / len;
      }
    }
  }

  return {
    width: mapSize,
    height: mapSize,
    goalX,
    goalY,
    cost,
    integration,
    flowX,
    flowY,
  };
}

/**
 * Find the nearest passable tile to (gx, gy) if the target tile itself is blocked.
 */
export function findNearestPassable(
  cost: Uint8Array,
  mapSize: number,
  gx: number,
  gy: number,
  maxRadius = 6,
): Vec2 {
  const cx = Math.max(0, Math.min(mapSize - 1, Math.floor(gx)));
  const cy = Math.max(0, Math.min(mapSize - 1, Math.floor(gy)));
  if (cost[cy * mapSize + cx] !== IMPASSABLE_COST) {
    return { x: cx + 0.5, y: cy + 0.5 };
  }

  for (let r = 1; r <= maxRadius; r++) {
    let best: Vec2 | null = null;
    let bestDist = Infinity;
    for (let dy = -r; dy <= r; dy++) {
      for (let dx = -r; dx <= r; dx++) {
        if (Math.abs(dx) !== r && Math.abs(dy) !== r) continue;
        const nx = cx + dx;
        const ny = cy + dy;
        if (nx < 0 || ny < 0 || nx >= mapSize || ny >= mapSize) continue;
        if (cost[ny * mapSize + nx] !== IMPASSABLE_COST) {
          const d = Math.hypot(nx + 0.5 - gx, ny + 0.5 - gy);
          if (d < bestDist) {
            bestDist = d;
            best = { x: nx + 0.5, y: ny + 0.5 };
          }
        }
      }
    }
    if (best) return best;
  }
  return { x: cx + 0.5, y: cy + 0.5 };
}

/**
 * A* waypoint pathfinder over the tile cost field with diagonal corner protection.
 */
export function findPathAStar(
  cost: Uint8Array,
  mapSize: number,
  startX: number,
  startY: number,
  goalX: number,
  goalY: number,
): Vec2[] {
  const sx = Math.max(0, Math.min(mapSize - 1, Math.floor(startX)));
  const sy = Math.max(0, Math.min(mapSize - 1, Math.floor(startY)));

  const resolvedGoal = findNearestPassable(cost, mapSize, goalX, goalY);
  const gx = Math.floor(resolvedGoal.x);
  const gy = Math.floor(resolvedGoal.y);

  if (sx === gx && sy === gy) {
    return [{ x: resolvedGoal.x, y: resolvedGoal.y }];
  }

  const total = mapSize * mapSize;
  const gScore = new Int32Array(total);
  gScore.fill(1_000_000);
  const fScore = new Int32Array(total);
  fScore.fill(1_000_000);
  const cameFrom = new Int32Array(total);
  cameFrom.fill(-1);
  const closed = new Uint8Array(total);
  const inOpen = new Uint8Array(total);

  const startIdx = sy * mapSize + sx;
  const goalIdx = gy * mapSize + gx;
  gScore[startIdx] = 0;
  fScore[startIdx] = (Math.abs(gx - sx) + Math.abs(gy - sy)) * 10;

  const open: number[] = [startIdx];
  inOpen[startIdx] = 1;

  let iterations = 0;
  const maxIterations = total * 2;

  while (open.length > 0 && iterations < maxIterations) {
    iterations++;
    // Pop lowest fScore
    let bestPos = 0;
    let bestF = fScore[open[0]];
    for (let i = 1; i < open.length; i++) {
      const f = fScore[open[i]];
      if (f < bestF) {
        bestF = f;
        bestPos = i;
      }
    }
    const current = open[bestPos];
    open[bestPos] = open[open.length - 1];
    open.pop();
    inOpen[current] = 0;

    if (current === goalIdx) {
      const path: Vec2[] = [];
      let cur = current;
      while (cur !== -1 && cur !== startIdx) {
        const px = cur % mapSize;
        const py = (cur - px) / mapSize;
        path.push({ x: px + 0.5, y: py + 0.5 });
        cur = cameFrom[cur];
      }
      path.reverse();
      // Preserve sub-tile precision on final waypoint if passable
      if (path.length > 0 && cost[goalIdx] !== IMPASSABLE_COST) {
        const clampedX = Math.max(0.5, Math.min(mapSize - 0.5, goalX));
        const clampedY = Math.max(0.5, Math.min(mapSize - 0.5, goalY));
        if (Math.floor(clampedX) === gx && Math.floor(clampedY) === gy) {
          path[path.length - 1] = { x: clampedX, y: clampedY };
        }
      }
      return path;
    }

    closed[current] = 1;
    const cx = current % mapSize;
    const cy = (current - cx) / mapSize;

    for (const [dx, dy, moveCost] of DIRS_8) {
      const nx = cx + dx;
      const ny = cy + dy;
      if (nx < 0 || ny < 0 || nx >= mapSize || ny >= mapSize) continue;
      const nIdx = ny * mapSize + nx;
      if (closed[nIdx]) continue;

      const tileCost = cost[nIdx];
      if (tileCost === IMPASSABLE_COST && nIdx !== goalIdx) continue;

      if (dx !== 0 && dy !== 0) {
        if (
          cost[cy * mapSize + nx] === IMPASSABLE_COST ||
          cost[ny * mapSize + cx] === IMPASSABLE_COST
        ) {
          continue;
        }
      }

      const tentativeG = gScore[current] + moveCost * (tileCost === IMPASSABLE_COST ? 2 : tileCost);
      if (tentativeG < gScore[nIdx]) {
        cameFrom[nIdx] = current;
        gScore[nIdx] = tentativeG;
        const h = Math.max(Math.abs(gx - nx), Math.abs(gy - ny)) * 10;
        fScore[nIdx] = tentativeG + h;
        if (!inOpen[nIdx]) {
          open.push(nIdx);
          inOpen[nIdx] = 1;
        }
      }
    }
  }

  return [];
}
