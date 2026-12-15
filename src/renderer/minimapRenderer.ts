import type { Camera } from '../engine/coords';
import { screenToWorld } from '../engine/coords';
import type { GameSimulation } from '../engine/simulation';
import type { TerrainType } from '../engine/types';

const MINIMAP_TERRAIN_COLORS: Record<TerrainType, string> = {
  grass: '#517334',
  forest_floor: '#324d20',
  dirt: '#8a6f48',
  road: '#a19378',
  shallows: '#4d8a9c',
  water: '#1e4c68',
};

interface MiniCache {
  canvas: HTMLCanvasElement;
  seed: number;
  version: number;
  w: number;
  h: number;
}

let miniCache: MiniCache | null = null;

function ensureMiniCache(sim: GameSimulation, w: number, h: number): HTMLCanvasElement {
  if (
    miniCache &&
    miniCache.seed === sim.seed &&
    miniCache.version === sim.terrainVersion &&
    miniCache.w === w &&
    miniCache.h === h
  ) {
    return miniCache.canvas;
  }

  const canvas = miniCache?.canvas ?? document.createElement('canvas');
  canvas.width = w;
  canvas.height = h;
  const ctx = canvas.getContext('2d')!;
  ctx.fillStyle = '#13100d';
  ctx.fillRect(0, 0, w, h);

  const mapSize = sim.mapSize;
  const centerX = w * 0.5;
  const padY = 8;
  const halfDiamondH = h * 0.5 - padY;
  const halfDiamondW = Math.min(w * 0.5 - 8, halfDiamondH * 2);

  const stepX = halfDiamondW / mapSize;
  const stepY = halfDiamondH / mapSize;

  for (let y = 0; y < mapSize; y++) {
    const row = sim.tiles[y];
    for (let x = 0; x < mapSize; x++) {
      const nx = (x + 0.5) / mapSize;
      const ny = (y + 0.5) / mapSize;
      const px = centerX + (nx - ny) * halfDiamondW;
      const py = padY + (nx + ny) * halfDiamondH;
      ctx.fillStyle = MINIMAP_TERRAIN_COLORS[row[x].terrain];
      ctx.fillRect(px - stepX * 1.15, py - stepY * 1.15, stepX * 2.35, stepY * 2.35);
    }
  }

  ctx.strokeStyle = '#8b6f47';
  ctx.lineWidth = 1.5;
  ctx.beginPath();
  ctx.moveTo(centerX, padY);
  ctx.lineTo(centerX + halfDiamondW, padY + halfDiamondH);
  ctx.lineTo(centerX, padY + halfDiamondH * 2);
  ctx.lineTo(centerX - halfDiamondW, padY + halfDiamondH);
  ctx.closePath();
  ctx.stroke();

  miniCache = { canvas, seed: sim.seed, version: sim.terrainVersion, w, h };
  return canvas;
}

/**
 * Render an isometric diamond minimap onto the HUD minimap canvas.
 */
export function renderMinimap(
  ctx: CanvasRenderingContext2D,
  sim: GameSimulation,
  camera: Camera,
  viewportWidth: number,
  viewportHeight: number,
): void {
  const w = ctx.canvas.width;
  const h = ctx.canvas.height;
  const bg = ensureMiniCache(sim, w, h);
  ctx.drawImage(bg, 0, 0);

  const mapSize = sim.mapSize;
  const centerX = w * 0.5;
  const padY = 8;
  const halfDiamondH = h * 0.5 - padY;
  const halfDiamondW = Math.min(w * 0.5 - 8, halfDiamondH * 2);

  const toMini = (wx: number, wy: number) => {
    const nx = wx / mapSize;
    const ny = wy / mapSize;
    return {
      x: centerX + (nx - ny) * halfDiamondW,
      y: padY + (nx + ny) * halfDiamondH,
    };
  };

  for (const e of sim.entities) {
    if (e.state === 'dying') continue;
    const p = toMini(e.x, e.y);
    if (e.category === 'resource') {
      if (e.kind === 'gold_mine') {
        ctx.fillStyle = '#facc15';
        ctx.fillRect(p.x - 1.5, p.y - 1.5, 3, 3);
      } else if (e.kind === 'stone_quarry') {
        ctx.fillStyle = '#cbd5e1';
        ctx.fillRect(p.x - 1.5, p.y - 1.5, 3, 3);
      } else if (e.kind === 'tree') {
        ctx.fillStyle = '#1f3a18';
        ctx.fillRect(p.x - 1, p.y - 1, 2.2, 2.2);
      }
      continue;
    }

    ctx.fillStyle = e.faction === 1 ? '#60a5fa' : '#f87171';
    const sz = e.category === 'building' ? 4.5 : 2.8;
    ctx.fillRect(p.x - sz * 0.5, p.y - sz * 0.5, sz, sz);
  }

  const corners = [
    screenToWorld(0, 0, camera, viewportWidth, viewportHeight),
    screenToWorld(viewportWidth, 0, camera, viewportWidth, viewportHeight),
    screenToWorld(viewportWidth, viewportHeight, camera, viewportWidth, viewportHeight),
    screenToWorld(0, viewportHeight, camera, viewportWidth, viewportHeight),
  ].map((c) => toMini(c.x, c.y));

  ctx.strokeStyle = '#fef9c3';
  ctx.lineWidth = 1.25;
  ctx.beginPath();
  ctx.moveTo(corners[0].x, corners[0].y);
  ctx.lineTo(corners[1].x, corners[1].y);
  ctx.lineTo(corners[2].x, corners[2].y);
  ctx.lineTo(corners[3].x, corners[3].y);
  ctx.closePath();
  ctx.stroke();
}

export function minimapToWorld(
  mx: number,
  my: number,
  canvasWidth: number,
  canvasHeight: number,
  mapSize: number,
): { x: number; y: number } {
  const centerX = canvasWidth * 0.5;
  const padY = 8;
  const halfDiamondH = canvasHeight * 0.5 - padY;
  const halfDiamondW = Math.min(canvasWidth * 0.5 - 8, halfDiamondH * 2);

  const u = (mx - centerX) / halfDiamondW;
  const v = (my - padY) / halfDiamondH;
  const nx = (u + v) * 0.5;
  const ny = (v - u) * 0.5;
  return {
    x: Math.max(0, Math.min(mapSize - 1, nx * mapSize)),
    y: Math.max(0, Math.min(mapSize - 1, ny * mapSize)),
  };
}
