import type { Camera } from '../engine/coords';
import { ELEVATION_STEP, TILE_HEIGHT, TILE_WIDTH, worldToIso, worldToScreen } from '../engine/coords';
import { IMPASSABLE_COST } from '../engine/pathfinding';
import type { GameSimulation } from '../engine/simulation';
import type { Entity, TerrainType } from '../engine/types';
import { ENTITY_SPECS } from '../engine/types';

export interface DragBox {
  startX: number;
  startY: number;
  curX: number;
  curY: number;
}

export interface HoverWorld {
  wx: number;
  wy: number;
  tx: number;
  ty: number;
}

const TERRAIN_PALETTE: Record<TerrainType, [string, string, string]> = {
  grass: ['#5c823b', '#547835', '#648b41'],
  forest_floor: ['#46662d', '#3f5e27', '#4d6f32'],
  dirt: ['#9a7e54', '#8f734b', '#a3875c'],
  road: ['#a89b82', '#9d9078', '#b1a58d'],
  shallows: ['#4e8999', '#488191', '#5693a3'],
  water: ['#265c7a', '#215370', '#2b6584'],
};

const FACTION_COLORS = {
  0: { main: '#78716c', light: '#a8a29e', dark: '#44403c' },
  1: { main: '#2563eb', light: '#60a5fa', dark: '#1e3a8a' },
  2: { main: '#dc2626', light: '#f87171', dark: '#7f1d1d' },
} as const;

interface TerrainCache {
  canvas: HTMLCanvasElement;
  seed: number;
  version: number;
  offsetX: number;
  offsetY: number;
}

let terrainCache: TerrainCache | null = null;

function ensureTerrainCache(sim: GameSimulation): TerrainCache {
  if (
    terrainCache &&
    terrainCache.seed === sim.seed &&
    terrainCache.version === sim.terrainVersion
  ) {
    return terrainCache;
  }

  const mapSize = sim.mapSize;
  const totalW = mapSize * TILE_WIDTH + TILE_WIDTH * 2;
  const totalH = mapSize * TILE_HEIGHT + TILE_HEIGHT * 3 + ELEVATION_STEP * 3;
  const offsetX = totalW * 0.5;
  const offsetY = TILE_HEIGHT + ELEVATION_STEP * 2;

  const canvas = terrainCache?.canvas ?? document.createElement('canvas');
  canvas.width = totalW;
  canvas.height = totalH;
  const cctx = canvas.getContext('2d', { willReadFrequently: true })!;
  cctx.clearRect(0, 0, totalW, totalH);

  const halfW = TILE_WIDTH * 0.5;
  const halfH = TILE_HEIGHT * 0.5;

  for (let y = 0; y < mapSize; y++) {
    const row = sim.tiles[y];
    for (let x = 0; x < mapSize; x++) {
      const tile = row[x];
      const iso = worldToIso(x + 0.5, y + 0.5, tile.elevation);
      const px = iso.x + offsetX;
      const py = iso.y + offsetY;

      const variants = TERRAIN_PALETTE[tile.terrain];
      const vIdx = tile.variation < 0.34 ? 0 : tile.variation < 0.67 ? 1 : 2;
      const baseColor = variants[vIdx];

      if (tile.elevation > 0) {
        const cliffH = tile.elevation * ELEVATION_STEP;
        cctx.fillStyle = '#5c4b36';
        cctx.beginPath();
        cctx.moveTo(px - halfW, py);
        cctx.lineTo(px, py + halfH);
        cctx.lineTo(px, py + halfH + cliffH);
        cctx.lineTo(px - halfW, py + cliffH);
        cctx.closePath();
        cctx.fill();

        cctx.fillStyle = '#473928';
        cctx.beginPath();
        cctx.moveTo(px + halfW, py);
        cctx.lineTo(px, py + halfH);
        cctx.lineTo(px, py + halfH + cliffH);
        cctx.lineTo(px + halfW, py + cliffH);
        cctx.closePath();
        cctx.fill();
      }

      cctx.fillStyle = baseColor;
      cctx.beginPath();
      cctx.moveTo(px, py - halfH);
      cctx.lineTo(px + halfW + 0.6, py);
      cctx.lineTo(px, py + halfH + 0.6);
      cctx.lineTo(px - halfW - 0.6, py);
      cctx.closePath();
      cctx.fill();

      cctx.strokeStyle =
        tile.terrain === 'water'
          ? 'rgba(18, 45, 65, 0.25)'
          : tile.elevation > 0
            ? 'rgba(255, 245, 210, 0.16)'
            : 'rgba(20, 28, 12, 0.11)';
      cctx.lineWidth = 1;
      cctx.stroke();

      if (tile.terrain === 'grass' && tile.variation > 0.72) {
        cctx.fillStyle = 'rgba(130, 170, 76, 0.45)';
        cctx.fillRect(px - 4, py - 2, 2, 3);
        cctx.fillRect(px + 5, py + 1, 2, 2.5);
      } else if (tile.terrain === 'road' && tile.variation > 0.55) {
        cctx.fillStyle = 'rgba(116, 102, 82, 0.38)';
        cctx.beginPath();
        cctx.arc(px + (tile.variation - 0.7) * 14, py, 2, 0, Math.PI * 2);
        cctx.fill();
      }
    }
  }

  terrainCache = {
    canvas,
    seed: sim.seed,
    version: sim.terrainVersion,
    offsetX,
    offsetY,
  };
  return terrainCache;
}

export function renderIsometricWorld(
  ctx: CanvasRenderingContext2D,
  sim: GameSimulation,
  camera: Camera,
  width: number,
  height: number,
  timeSec: number,
  dragBox: DragBox | null,
  hoverWorld: HoverWorld | null,
): void {
  // Deep earthy backdrop outside the diamond map
  ctx.fillStyle = '#14110e';
  ctx.fillRect(0, 0, width, height);

  const shakeMag = sim.cameraTrauma * sim.cameraTrauma * 9;
  const shakeX = shakeMag > 0.1 ? Math.sin(timeSec * 57) * shakeMag : 0;
  const shakeY = shakeMag > 0.1 ? Math.cos(timeSec * 49) * shakeMag : 0;

  ctx.save();
  ctx.translate(shakeX, shakeY);

  const z = camera.zoom;
  const halfW = TILE_WIDTH * 0.5 * z;
  const halfH = TILE_HEIGHT * 0.5 * z;
  const mapSize = sim.mapSize;

  // 1. Clipped single-blit of cached isometric terrain layer (only copies visible viewport pixels)
  const cache = ensureTerrainCache(sim);
  const fullDrawX = (-cache.offsetX - camera.x) * z + width * 0.5;
  const fullDrawY = (-cache.offsetY - camera.y) * z + height * 0.5;

  const srcX = Math.max(0, Math.floor((0 - fullDrawX) / z));
  const srcY = Math.max(0, Math.floor((0 - fullDrawY) / z));
  const srcRight = Math.min(cache.canvas.width, Math.ceil((width - fullDrawX) / z));
  const srcBottom = Math.min(cache.canvas.height, Math.ceil((height - fullDrawY) / z));
  const srcW = srcRight - srcX;
  const srcH = srcBottom - srcY;

  if (srcW > 0 && srcH > 0) {
    const dstX = fullDrawX + srcX * z;
    const dstY = fullDrawY + srcY * z;
    ctx.drawImage(cache.canvas, srcX, srcY, srcW, srcH, dstX, dstY, srcW * z, srcH * z);
  }

  // Subtle animated shimmer lines on visible water/shallows tiles
  ctx.lineWidth = Math.max(1, 1.2 * z);
  for (let y = 0; y < mapSize; y++) {
    const row = sim.tiles[y];
    for (let x = 0; x < mapSize; x++) {
      const t = row[x].terrain;
      if (t !== 'water' && t !== 'shallows') continue;
      if ((x + y) % 2 !== 0) continue;
      const pos = worldToScreen(x + 0.5, y + 0.5, camera, width, height, 0);
      if (pos.x < -30 || pos.x > width + 30 || pos.y < -20 || pos.y > height + 20) continue;
      const wave = Math.sin(timeSec * 2.2 + x * 0.9 + y * 0.7) * 2.5 * z;
      ctx.strokeStyle =
        t === 'shallows' ? 'rgba(218, 245, 255, 0.36)' : 'rgba(155, 214, 240, 0.25)';
      ctx.beginPath();
      ctx.moveTo(pos.x - 8 * z + wave, pos.y - 1 * z);
      ctx.lineTo(pos.x + 7 * z + wave, pos.y - 1 * z);
      ctx.stroke();
    }
  }

  // 2. Optional Flow Field & Cost Grid Overlay (F4)
  if (sim.showFlowField && sim.flowField) {
    const ff = sim.flowField;
    for (let y = 0; y < mapSize; y++) {
      for (let x = 0; x < mapSize; x++) {
        const elev = sim.tiles[y][x].elevation;
        const pos = worldToScreen(x + 0.5, y + 0.5, camera, width, height, elev);
        if (pos.x + halfW < 0 || pos.x - halfW > width || pos.y + halfH < 0 || pos.y - halfH > height) {
          continue;
        }
        const idx = y * mapSize + x;
        const c = ff.cost[idx];
        const d = ff.integration[idx];

        ctx.beginPath();
        ctx.moveTo(pos.x, pos.y - halfH);
        ctx.lineTo(pos.x + halfW, pos.y);
        ctx.lineTo(pos.x, pos.y + halfH);
        ctx.lineTo(pos.x - halfW, pos.y);
        ctx.closePath();

        if (c === IMPASSABLE_COST) {
          ctx.fillStyle = 'rgba(220, 38, 38, 0.28)';
          ctx.fill();
        } else if (d < 65535) {
          const ratio = Math.min(1, d / 900);
          ctx.fillStyle = `rgba(${Math.round(40 + ratio * 180)}, ${Math.round(210 - ratio * 130)}, 80, 0.16)`;
          ctx.fill();

          const fx = ff.flowX[idx];
          const fy = ff.flowY[idx];
          if (fx !== 0 || fy !== 0) {
            const targetScreen = worldToScreen(
              x + 0.5 + fx * 0.36,
              y + 0.5 + fy * 0.36,
              camera,
              width,
              height,
              elev,
            );
            ctx.strokeStyle = 'rgba(254, 240, 138, 0.78)';
            ctx.lineWidth = Math.max(1, 1.35 * z);
            ctx.beginPath();
            ctx.moveTo(pos.x, pos.y);
            ctx.lineTo(targetScreen.x, targetScreen.y);
            ctx.stroke();

            ctx.fillStyle = 'rgba(254, 240, 138, 0.9)';
            ctx.beginPath();
            ctx.arc(targetScreen.x, targetScreen.y, 1.8 * z, 0, Math.PI * 2);
            ctx.fill();
          }
        }
        ctx.strokeStyle = 'rgba(255, 255, 255, 0.12)';
        ctx.lineWidth = 0.8;
        ctx.stroke();
      }
    }
  }

  // 3. Command ground ripples
  for (const r of sim.ripples) {
    const t = r.age / r.maxAge;
    const elev = getElevationAt(sim, r.x, r.y);
    const pos = worldToScreen(r.x, r.y, camera, width, height, elev);
    ctx.save();
    ctx.globalAlpha = Math.max(0, 1 - t);
    ctx.strokeStyle = r.color;
    ctx.lineWidth = 2.2 * z;
    ctx.beginPath();
    ctx.ellipse(pos.x, pos.y, (8 + t * 24) * z, (4 + t * 12) * z, 0, 0, Math.PI * 2);
    ctx.stroke();
    ctx.restore();
  }

  // 4. Placement Ghost or Editor Hover Highlight
  if (sim.phase === 'playing' && hoverWorld) {
    if (sim.placingBuilding) {
      const spec = ENTITY_SPECS[sim.placingBuilding];
      const valid = sim.canPlaceBuildingAt(sim.placingBuilding, hoverWorld.tx, hoverWorld.ty);
      const fp = spec.footprint;
      const half = Math.floor(fp / 2);
      for (let dy = -half; dy < fp - half; dy++) {
        for (let dx = -half; dx < fp - half; dx++) {
          const cx = hoverWorld.tx + dx;
          const cy = hoverWorld.ty + dy;
          if (cx < 0 || cy < 0 || cx >= mapSize || cy >= mapSize) continue;
          const elev = sim.tiles[cy][cx].elevation;
          const pos = worldToScreen(cx + 0.5, cy + 0.5, camera, width, height, elev);
          ctx.fillStyle = valid ? 'rgba(34, 197, 94, 0.42)' : 'rgba(239, 68, 68, 0.45)';
          ctx.strokeStyle = valid ? '#4ade80' : '#f87171';
          ctx.lineWidth = 1.6;
          ctx.beginPath();
          ctx.moveTo(pos.x, pos.y - halfH);
          ctx.lineTo(pos.x + halfW, pos.y);
          ctx.lineTo(pos.x, pos.y + halfH);
          ctx.lineTo(pos.x - halfW, pos.y);
          ctx.closePath();
          ctx.fill();
          ctx.stroke();
        }
      }
    } else if (sim.mode === 'editor') {
      const { tx, ty } = hoverWorld;
      if (tx >= 0 && ty >= 0 && tx < mapSize && ty < mapSize) {
        const elev = sim.tiles[ty][tx].elevation;
        const pos = worldToScreen(tx + 0.5, ty + 0.5, camera, width, height, elev);
        ctx.strokeStyle = '#facc15';
        ctx.lineWidth = 2;
        ctx.beginPath();
        ctx.moveTo(pos.x, pos.y - halfH);
        ctx.lineTo(pos.x + halfW, pos.y);
        ctx.lineTo(pos.x, pos.y + halfH);
        ctx.lineTo(pos.x - halfW, pos.y);
        ctx.closePath();
        ctx.stroke();
      }
    }
  }

  // 5. Depth-sorted entities (x + y painter's algorithm)
  const sorted = [...sim.entities].sort((a, b) => a.x + a.y - (b.x + b.y));
  for (const e of sorted) {
    const elev = getElevationAt(sim, e.x, e.y);
    const pos = worldToScreen(e.x, e.y, camera, width, height, elev);
    if (pos.x < -120 || pos.x > width + 120 || pos.y < -140 || pos.y > height + 140) continue;

    ctx.save();
    if (e.state === 'dying') {
      const fade = Math.max(0, 1 - e.deathTimer / 0.45);
      ctx.globalAlpha = fade;
      ctx.translate(pos.x, pos.y);
      ctx.rotate((1 - fade) * (e.faction === 1 ? -0.9 : 0.9));
      ctx.translate(-pos.x, -pos.y);
    }

    if (e.selected) {
      const spec = ENTITY_SPECS[e.kind];
      const rx = spec.radius * 32 * z;
      const ry = spec.radius * 16 * z;
      ctx.strokeStyle = e.faction === 1 ? '#fef08a' : e.faction === 2 ? '#f87171' : '#e2e8f0';
      ctx.lineWidth = Math.max(1.5, 2.2 * z);
      ctx.beginPath();
      ctx.ellipse(pos.x, pos.y + 2 * z, rx, ry, 0, 0, Math.PI * 2);
      ctx.stroke();

      if (e.category === 'building' && e.rallyPoint && e.faction === 1) {
        const rp = worldToScreen(
          e.rallyPoint.x,
          e.rallyPoint.y,
          camera,
          width,
          height,
          getElevationAt(sim, e.rallyPoint.x, e.rallyPoint.y),
        );
        ctx.save();
        ctx.setLineDash([5 * z, 4 * z]);
        ctx.strokeStyle = 'rgba(254, 240, 138, 0.7)';
        ctx.lineWidth = 1.5;
        ctx.beginPath();
        ctx.moveTo(pos.x, pos.y);
        ctx.lineTo(rp.x, rp.y);
        ctx.stroke();
        ctx.setLineDash([]);
        ctx.fillStyle = '#3b82f6';
        ctx.fillRect(rp.x, rp.y - 16 * z, 10 * z, 6 * z);
        ctx.strokeStyle = '#f8fafc';
        ctx.beginPath();
        ctx.moveTo(rp.x, rp.y);
        ctx.lineTo(rp.x, rp.y - 16 * z);
        ctx.stroke();
        ctx.restore();
      }
    }

    if (e.category === 'resource') {
      drawResource(ctx, e, pos.x, pos.y, z, timeSec);
    } else if (e.category === 'building') {
      drawBuilding(ctx, e, pos.x, pos.y, z, timeSec);
    } else {
      drawUnit(ctx, e, pos.x, pos.y, z);
    }

    if (e.category !== 'resource' && e.state !== 'dying' && (e.selected || e.hp < e.maxHp || e.builtProgress < 1)) {
      const barW = (e.category === 'building' ? 54 : 28) * z;
      const barH = Math.max(3, 4.5 * z);
      const yOffset = (e.category === 'building' ? 58 : 30) * z;
      const ratio = Math.max(0, Math.min(1, e.hp / e.maxHp));
      ctx.fillStyle = 'rgba(15, 12, 10, 0.85)';
      ctx.fillRect(pos.x - barW * 0.5 - 1, pos.y - yOffset - 1, barW + 2, barH + 2);
      ctx.fillStyle = ratio > 0.5 ? '#22c55e' : ratio > 0.25 ? '#eab308' : '#ef4444';
      ctx.fillRect(pos.x - barW * 0.5, pos.y - yOffset, barW * ratio, barH);
    }

    ctx.restore();
  }

  // 6. Projectiles
  for (const proj of sim.projectiles) {
    const elev = getElevationAt(sim, proj.x, proj.y);
    const pos = worldToScreen(proj.x, proj.y, camera, width, height, elev);
    const arcZ = Math.sin(Math.min(1, proj.progress) * Math.PI) * proj.arcHeight * 24 * z;
    const prevX = proj.fromX + (proj.targetX - proj.fromX) * Math.max(0, proj.progress - 0.08);
    const prevY = proj.fromY + (proj.targetY - proj.fromY) * Math.max(0, proj.progress - 0.08);
    const prevPos = worldToScreen(prevX, prevY, camera, width, height, elev);
    const prevArcZ = Math.sin(Math.max(0, proj.progress - 0.08) * Math.PI) * proj.arcHeight * 24 * z;

    ctx.strokeStyle = '#fef3c7';
    ctx.lineWidth = Math.max(1.5, 2 * z);
    ctx.beginPath();
    ctx.moveTo(prevPos.x, prevPos.y - prevArcZ);
    ctx.lineTo(pos.x, pos.y - arcZ);
    ctx.stroke();

    ctx.fillStyle = '#f59e0b';
    ctx.beginPath();
    ctx.arc(pos.x, pos.y - arcZ, 2 * z, 0, Math.PI * 2);
    ctx.fill();
  }

  // 7. Pooled particles
  for (const p of sim.particles) {
    if (!p.active) continue;
    const alpha = Math.max(0, 1 - p.life / p.maxLife);
    const pos = worldToScreen(p.x, p.y, camera, width, height, getElevationAt(sim, p.x, p.y));
    ctx.fillStyle = p.color;
    ctx.globalAlpha = alpha;
    ctx.fillRect(pos.x - p.size * 0.5 * z, pos.y - p.z * 14 * z, p.size * z, p.size * z);
  }
  ctx.globalAlpha = 1;

  ctx.restore();

  // 8. Drag selection box
  if (dragBox) {
    const bx = Math.min(dragBox.startX, dragBox.curX);
    const by = Math.min(dragBox.startY, dragBox.curY);
    const bw = Math.abs(dragBox.curX - dragBox.startX);
    const bh = Math.abs(dragBox.curY - dragBox.startY);
    if (bw > 4 || bh > 4) {
      ctx.fillStyle = 'rgba(250, 204, 21, 0.14)';
      ctx.strokeStyle = '#facc15';
      ctx.lineWidth = 1.5;
      ctx.fillRect(bx, by, bw, bh);
      ctx.strokeRect(bx, by, bw, bh);
    }
  }
}

function getElevationAt(sim: GameSimulation, wx: number, wy: number): number {
  const tx = Math.max(0, Math.min(sim.mapSize - 1, Math.floor(wx)));
  const ty = Math.max(0, Math.min(sim.mapSize - 1, Math.floor(wy)));
  return sim.tiles[ty][tx].elevation;
}

function drawResource(
  ctx: CanvasRenderingContext2D,
  e: Entity,
  sx: number,
  sy: number,
  z: number,
  timeSec: number,
): void {
  const scale = 0.65 + 0.35 * (e.resourceLeft / Math.max(1, e.resourceMax));

  ctx.fillStyle = 'rgba(15, 18, 12, 0.32)';
  ctx.beginPath();
  ctx.ellipse(sx + 4 * z, sy + 3 * z, 15 * z * scale, 7.5 * z * scale, 0, 0, Math.PI * 2);
  ctx.fill();

  if (e.kind === 'tree') {
    const sway = Math.sin(timeSec * 1.8 + e.variant * 12) * 1.6 * z;
    ctx.fillStyle = '#5c3d24';
    ctx.fillRect(sx - 2.6 * z, sy - 10 * z * scale, 5.2 * z, 12 * z * scale);

    const tiers = [
      { y: -9, w: 16, h: 15, c: '#234a26' },
      { y: -18, w: 13, h: 14, c: '#2c5b2f' },
      { y: -26, w: 9, h: 12, c: '#386f3a' },
    ];
    for (const t of tiers) {
      ctx.fillStyle = t.c;
      ctx.beginPath();
      ctx.moveTo(sx + sway, sy + (t.y - t.h) * z * scale);
      ctx.lineTo(sx + t.w * z * scale, sy + t.y * z * scale);
      ctx.lineTo(sx - t.w * z * scale, sy + t.y * z * scale);
      ctx.closePath();
      ctx.fill();
    }
    return;
  }

  if (e.kind === 'berry_bush') {
    ctx.fillStyle = '#2d5a27';
    ctx.beginPath();
    ctx.arc(sx - 5 * z, sy - 4 * z, 8 * z * scale, 0, Math.PI * 2);
    ctx.arc(sx + 5 * z, sy - 3 * z, 7.5 * z * scale, 0, Math.PI * 2);
    ctx.arc(sx, sy - 9 * z, 8.5 * z * scale, 0, Math.PI * 2);
    ctx.fill();

    ctx.fillStyle = '#e11d48';
    const berries = [
      [-5, -7],
      [4, -6],
      [0, -11],
      [-2, -3],
      [6, -2],
    ];
    for (const [bx, by] of berries) {
      ctx.beginPath();
      ctx.arc(sx + bx * z * scale, sy + by * z * scale, 1.9 * z, 0, Math.PI * 2);
      ctx.fill();
    }
    return;
  }

  if (e.kind === 'gold_mine' || e.kind === 'stone_quarry') {
    const isGold = e.kind === 'gold_mine';
    const baseRock = isGold ? '#6c5a38' : '#73787e';
    const lightRock = isGold ? '#8d7548' : '#9aa0a6';
    const gleam = isGold ? '#fbbf24' : '#cbd5e1';

    ctx.fillStyle = baseRock;
    ctx.beginPath();
    ctx.moveTo(sx - 16 * z * scale, sy + 2 * z);
    ctx.lineTo(sx - 9 * z * scale, sy - 13 * z * scale);
    ctx.lineTo(sx + 4 * z * scale, sy - 15 * z * scale);
    ctx.lineTo(sx + 16 * z * scale, sy);
    ctx.lineTo(sx + 6 * z * scale, sy + 6 * z * scale);
    ctx.closePath();
    ctx.fill();

    ctx.fillStyle = lightRock;
    ctx.beginPath();
    ctx.moveTo(sx - 9 * z * scale, sy - 13 * z * scale);
    ctx.lineTo(sx + 4 * z * scale, sy - 15 * z * scale);
    ctx.lineTo(sx + 1 * z * scale, sy - 3 * z * scale);
    ctx.lineTo(sx - 12 * z * scale, sy - 2 * z * scale);
    ctx.closePath();
    ctx.fill();

    ctx.fillStyle = gleam;
    ctx.fillRect(sx - 6 * z * scale, sy - 10 * z * scale, 5 * z * scale, 3 * z * scale);
    ctx.fillRect(sx + 3 * z * scale, sy - 6 * z * scale, 5 * z * scale, 3 * z * scale);
    ctx.fillRect(sx - 2 * z * scale, sy - 2 * z * scale, 4 * z * scale, 2.5 * z * scale);
  }
}

function drawIsoBox(
  ctx: CanvasRenderingContext2D,
  sx: number,
  sy: number,
  w: number,
  d: number,
  h: number,
  topColor: string,
  leftColor: string,
  rightColor: string,
): void {
  ctx.fillStyle = leftColor;
  ctx.beginPath();
  ctx.moveTo(sx - w, sy);
  ctx.lineTo(sx, sy + d);
  ctx.lineTo(sx, sy + d - h);
  ctx.lineTo(sx - w, sy - h);
  ctx.closePath();
  ctx.fill();

  ctx.fillStyle = rightColor;
  ctx.beginPath();
  ctx.moveTo(sx + w, sy);
  ctx.lineTo(sx, sy + d);
  ctx.lineTo(sx, sy + d - h);
  ctx.lineTo(sx + w, sy - h);
  ctx.closePath();
  ctx.fill();

  ctx.fillStyle = topColor;
  ctx.beginPath();
  ctx.moveTo(sx, sy - d - h);
  ctx.lineTo(sx + w, sy - h);
  ctx.lineTo(sx, sy + d - h);
  ctx.lineTo(sx - w, sy - h);
  ctx.closePath();
  ctx.fill();
}

function drawBuilding(
  ctx: CanvasRenderingContext2D,
  e: Entity,
  sx: number,
  sy: number,
  z: number,
  timeSec: number,
): void {
  const colors = FACTION_COLORS[e.faction];
  const flash = e.hitFlashTimer > 0;
  const spec = ENTITY_SPECS[e.kind];
  const fp = spec.footprint;
  const baseW = fp * 22 * z;
  const baseD = fp * 11 * z;

  ctx.fillStyle = 'rgba(15, 12, 8, 0.35)';
  ctx.beginPath();
  ctx.moveTo(sx, sy - baseD * 1.05);
  ctx.lineTo(sx + baseW * 1.08, sy + 2 * z);
  ctx.lineTo(sx, sy + baseD * 1.12);
  ctx.lineTo(sx - baseW * 1.05, sy + 2 * z);
  ctx.closePath();
  ctx.fill();

  if (e.builtProgress < 1) {
    const h = (8 + 26 * e.builtProgress) * z;
    drawIsoBox(ctx, sx, sy, baseW * 0.82, baseD * 0.82, h, '#c9ab78', '#8c693e', '#6f512c');
    ctx.strokeStyle = '#d6be96';
    ctx.lineWidth = Math.max(1.2, 1.8 * z);
    ctx.beginPath();
    ctx.moveTo(sx - baseW * 0.7, sy);
    ctx.lineTo(sx - baseW * 0.7, sy - h - 10 * z);
    ctx.moveTo(sx + baseW * 0.7, sy);
    ctx.lineTo(sx + baseW * 0.7, sy - h - 10 * z);
    ctx.moveTo(sx - baseW * 0.7, sy - h * 0.6);
    ctx.lineTo(sx + baseW * 0.7, sy - h * 0.6);
    ctx.stroke();
    return;
  }

  const wallLight = flash ? '#ffffff' : '#dfd2ba';
  const wallDark = flash ? '#f1f5f9' : '#baa88c';
  const roofMain = flash ? '#ffffff' : colors.main;
  const roofDark = flash ? '#e2e8f0' : colors.dark;

  if (e.kind === 'town_center') {
    drawIsoBox(ctx, sx, sy, 52 * z, 26 * z, 10 * z, '#b9aa92', '#8c7e6a', '#6f6353');
    drawIsoBox(ctx, sx, sy - 10 * z, 30 * z, 15 * z, 28 * z, '#e6dac5', wallLight, wallDark);
    ctx.fillStyle = roofMain;
    ctx.beginPath();
    ctx.moveTo(sx, sy - 56 * z);
    ctx.lineTo(sx - 34 * z, sy - 36 * z);
    ctx.lineTo(sx, sy - 22 * z);
    ctx.closePath();
    ctx.fill();

    ctx.fillStyle = roofDark;
    ctx.beginPath();
    ctx.moveTo(sx, sy - 56 * z);
    ctx.lineTo(sx + 34 * z, sy - 36 * z);
    ctx.lineTo(sx, sy - 22 * z);
    ctx.closePath();
    ctx.fill();

    const wave = Math.sin(timeSec * 5 + e.id) * 2.5 * z;
    ctx.strokeStyle = '#3f2e1e';
    ctx.lineWidth = Math.max(1.5, 2 * z);
    ctx.beginPath();
    ctx.moveTo(sx, sy - 54 * z);
    ctx.lineTo(sx, sy - 74 * z);
    ctx.stroke();

    ctx.fillStyle = colors.light;
    ctx.beginPath();
    ctx.moveTo(sx, sy - 73 * z);
    ctx.lineTo(sx + 16 * z, sy - 69 * z + wave);
    ctx.lineTo(sx, sy - 64 * z);
    ctx.closePath();
    ctx.fill();
    return;
  }

  if (e.kind === 'house') {
    drawIsoBox(ctx, sx, sy, 26 * z, 13 * z, 18 * z, '#e3d7c3', wallLight, wallDark);
    ctx.fillStyle = '#7c4a26';
    ctx.beginPath();
    ctx.moveTo(sx, sy - 35 * z);
    ctx.lineTo(sx - 29 * z, sy - 17 * z);
    ctx.lineTo(sx, sy - 4 * z);
    ctx.closePath();
    ctx.fill();

    ctx.fillStyle = '#5c3518';
    ctx.beginPath();
    ctx.moveTo(sx, sy - 35 * z);
    ctx.lineTo(sx + 29 * z, sy - 17 * z);
    ctx.lineTo(sx, sy - 4 * z);
    ctx.closePath();
    ctx.fill();

    ctx.fillStyle = roofMain;
    ctx.fillRect(sx - 3 * z, sy - 30 * z, 6 * z, 5 * z);
    return;
  }

  if (e.kind === 'mill') {
    drawIsoBox(ctx, sx, sy, 24 * z, 12 * z, 26 * z, '#dfd2bc', wallLight, wallDark);
    ctx.fillStyle = roofMain;
    ctx.beginPath();
    ctx.moveTo(sx, sy - 45 * z);
    ctx.lineTo(sx - 26 * z, sy - 25 * z);
    ctx.lineTo(sx + 26 * z, sy - 25 * z);
    ctx.closePath();
    ctx.fill();

    const hubX = sx - 13 * z;
    const hubY = sy - 22 * z;
    const angle = timeSec * 1.4 + e.id;
    ctx.strokeStyle = '#f5e6c8';
    ctx.lineWidth = Math.max(1.8, 2.5 * z);
    for (let i = 0; i < 4; i++) {
      const a = angle + (i * Math.PI) / 2;
      ctx.beginPath();
      ctx.moveTo(hubX, hubY);
      ctx.lineTo(hubX + Math.cos(a) * 18 * z, hubY + Math.sin(a) * 18 * z);
      ctx.stroke();
    }
    return;
  }

  if (e.kind === 'barracks') {
    drawIsoBox(ctx, sx, sy, 34 * z, 17 * z, 22 * z, '#c5b8a1', '#a69882', '#877a66');
    ctx.fillStyle = roofMain;
    ctx.beginPath();
    ctx.moveTo(sx, sy - 42 * z);
    ctx.lineTo(sx - 35 * z, sy - 22 * z);
    ctx.lineTo(sx, sy - 6 * z);
    ctx.closePath();
    ctx.fill();

    ctx.fillStyle = roofDark;
    ctx.beginPath();
    ctx.moveTo(sx, sy - 42 * z);
    ctx.lineTo(sx + 35 * z, sy - 22 * z);
    ctx.lineTo(sx, sy - 6 * z);
    ctx.closePath();
    ctx.fill();

    ctx.fillStyle = colors.light;
    ctx.beginPath();
    ctx.arc(sx - 12 * z, sy - 9 * z, 5 * z, 0, Math.PI * 2);
    ctx.fill();
    return;
  }

  if (e.kind === 'watch_tower') {
    drawIsoBox(ctx, sx, sy, 15 * z, 7.5 * z, 44 * z, '#b5aba0', '#968c82', '#756c63');
    drawIsoBox(ctx, sx, sy - 42 * z, 18 * z, 9 * z, 8 * z, '#cfc5b8', '#a89f94', '#857d73');
    ctx.fillStyle = roofMain;
    ctx.fillRect(sx - 3 * z, sy - 35 * z, 6 * z, 14 * z);
  }
}

function drawUnit(
  ctx: CanvasRenderingContext2D,
  e: Entity,
  sx: number,
  sy: number,
  z: number,
): void {
  const colors = FACTION_COLORS[e.faction];
  const flash = e.hitFlashTimer > 0;
  const isMoving = e.path.length > 0;
  const bob = isMoving ? Math.abs(Math.sin(e.walkPhase)) * 3.5 * z : 0;
  const attackLunge = e.windupTimer > 0 ? 3.5 * z : 0;
  const faceSign = Math.cos(e.facing - Math.PI * 0.25) >= 0 ? 1 : -1;

  ctx.fillStyle = 'rgba(15, 12, 8, 0.36)';
  ctx.beginPath();
  ctx.ellipse(sx, sy + 2 * z, (e.kind === 'cavalry' ? 13 : 8) * z, (e.kind === 'cavalry' ? 6.5 : 4) * z, 0, 0, Math.PI * 2);
  ctx.fill();

  const bx = sx + faceSign * attackLunge;
  const by = sy - bob;

  if (e.kind === 'cavalry') {
    ctx.fillStyle = flash ? '#ffffff' : '#6b4423';
    ctx.beginPath();
    ctx.ellipse(bx, by - 9 * z, 11 * z, 6 * z, 0, 0, Math.PI * 2);
    ctx.fill();
    ctx.beginPath();
    ctx.moveTo(bx + faceSign * 6 * z, by - 11 * z);
    ctx.lineTo(bx + faceSign * 14 * z, by - 18 * z);
    ctx.lineTo(bx + faceSign * 11 * z, by - 7 * z);
    ctx.closePath();
    ctx.fill();

    ctx.strokeStyle = '#4a2e16';
    ctx.lineWidth = Math.max(1.5, 2.2 * z);
    const legSwing = isMoving ? Math.sin(e.walkPhase) * 4 * z : 0;
    ctx.beginPath();
    ctx.moveTo(bx - 5 * z, by - 5 * z);
    ctx.lineTo(bx - 5 * z - legSwing, by + 1 * z);
    ctx.moveTo(bx + 5 * z, by - 5 * z);
    ctx.lineTo(bx + 5 * z + legSwing, by + 1 * z);
    ctx.stroke();

    ctx.fillStyle = flash ? '#ffffff' : colors.main;
    ctx.fillRect(bx - 4 * z, by - 22 * z, 8 * z, 10 * z);
    ctx.fillStyle = '#cbd5e1';
    ctx.beginPath();
    ctx.arc(bx, by - 25 * z, 4 * z, 0, Math.PI * 2);
    ctx.fill();
    ctx.strokeStyle = '#e2e8f0';
    ctx.lineWidth = Math.max(1.5, 2 * z);
    ctx.beginPath();
    ctx.moveTo(bx + faceSign * 3 * z, by - 17 * z);
    ctx.lineTo(bx + faceSign * 18 * z, by - 25 * z);
    ctx.stroke();
    return;
  }

  ctx.fillStyle = flash ? '#ffffff' : colors.main;
  ctx.beginPath();
  ctx.roundRect(bx - 4.5 * z, by - 16 * z, 9 * z, 12 * z, 2.5 * z);
  ctx.fill();

  ctx.strokeStyle = '#292524';
  ctx.lineWidth = Math.max(1.4, 2 * z);
  const stride = isMoving ? Math.sin(e.walkPhase) * 3 * z : 0;
  ctx.beginPath();
  ctx.moveTo(bx - 2 * z, by - 4 * z);
  ctx.lineTo(bx - 2 * z - stride, by + 1 * z);
  ctx.moveTo(bx + 2 * z, by - 4 * z);
  ctx.lineTo(bx + 2 * z + stride, by + 1 * z);
  ctx.stroke();

  ctx.fillStyle = e.kind === 'swordsman' ? '#cbd5e1' : '#f1c29b';
  ctx.beginPath();
  ctx.arc(bx, by - 19.5 * z, 3.8 * z, 0, Math.PI * 2);
  ctx.fill();

  if (e.kind === 'swordsman') {
    ctx.fillStyle = colors.light;
    ctx.beginPath();
    ctx.arc(bx - faceSign * 4.5 * z, by - 11 * z, 4.2 * z, 0, Math.PI * 2);
    ctx.fill();
    ctx.strokeStyle = '#e2e8f0';
    ctx.lineWidth = Math.max(1.5, 2.2 * z);
    ctx.beginPath();
    ctx.moveTo(bx + faceSign * 4 * z, by - 11 * z);
    ctx.lineTo(bx + faceSign * 11 * z, by - 21 * z);
    ctx.stroke();
  } else if (e.kind === 'archer') {
    ctx.fillStyle = colors.dark;
    ctx.beginPath();
    ctx.arc(bx, by - 21 * z, 3.6 * z, Math.PI, Math.PI * 2);
    ctx.fill();
    ctx.strokeStyle = '#b45309';
    ctx.lineWidth = Math.max(1.4, 1.9 * z);
    ctx.beginPath();
    ctx.arc(bx + faceSign * 5 * z, by - 12 * z, 6.5 * z, -Math.PI * 0.45, Math.PI * 0.45, faceSign < 0);
    ctx.stroke();
  } else if (e.kind === 'villager') {
    if (e.carryAmount > 0 && e.carryType) {
      ctx.fillStyle =
        e.carryType === 'wood'
          ? '#92400e'
          : e.carryType === 'gold'
            ? '#fbbf24'
            : e.carryType === 'stone'
              ? '#cbd5e1'
              : '#f43f5e';
      ctx.beginPath();
      ctx.arc(bx + faceSign * 5 * z, by - 12 * z, 3.2 * z, 0, Math.PI * 2);
      ctx.fill();
    } else {
      ctx.strokeStyle = '#a8a29e';
      ctx.lineWidth = Math.max(1.2, 1.6 * z);
      ctx.beginPath();
      ctx.moveTo(bx + faceSign * 4 * z, by - 9 * z);
      ctx.lineTo(bx + faceSign * 9 * z, by - 16 * z);
      ctx.stroke();
    }
  }
}
