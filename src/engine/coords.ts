import type { Vec2 } from './types';

// Classic 2:1 isometric tile diamond dimensions (matching Genie Engine proportions)
export const TILE_WIDTH = 64;
export const TILE_HEIGHT = 32;
export const ELEVATION_STEP = 10;

export interface Camera {
  x: number; // world-projected screen X of viewport center
  y: number; // world-projected screen Y of viewport center
  zoom: number; // 0.65 .. 1.65
}

/**
 * Convert world tile coordinates (x, y) to unzoomed isometric pixel coordinates.
 */
export function worldToIso(wx: number, wy: number, elevation = 0): Vec2 {
  return {
    x: (wx - wy) * (TILE_WIDTH * 0.5),
    y: (wx + wy) * (TILE_HEIGHT * 0.5) - elevation * ELEVATION_STEP,
  };
}

/**
 * Convert unzoomed isometric pixel coordinates (on elevation 0 plane) back to world tile coordinates.
 */
export function isoToWorld(ix: number, iy: number): Vec2 {
  const halfW = TILE_WIDTH * 0.5;
  const halfH = TILE_HEIGHT * 0.5;
  return {
    x: (ix / halfW + iy / halfH) * 0.5,
    y: (iy / halfH - ix / halfW) * 0.5,
  };
}

/**
 * Project world tile coordinates to canvas CSS pixel coordinates.
 */
export function worldToScreen(
  wx: number,
  wy: number,
  camera: Camera,
  viewportWidth: number,
  viewportHeight: number,
  elevation = 0,
): Vec2 {
  const iso = worldToIso(wx, wy, elevation);
  return {
    x: (iso.x - camera.x) * camera.zoom + viewportWidth * 0.5,
    y: (iso.y - camera.y) * camera.zoom + viewportHeight * 0.5,
  };
}

/**
 * Convert canvas CSS pixel coordinates to world tile coordinates.
 */
export function screenToWorld(
  sx: number,
  sy: number,
  camera: Camera,
  viewportWidth: number,
  viewportHeight: number,
): Vec2 {
  const ix = (sx - viewportWidth * 0.5) / camera.zoom + camera.x;
  const iy = (sy - viewportHeight * 0.5) / camera.zoom + camera.y;
  return isoToWorld(ix, iy);
}

/**
 * Clamp camera position so the isometric diamond map never scrolls off-screen.
 */
export function clampCamera(camera: Camera, mapSize: number): void {
  const maxIsoX = mapSize * TILE_WIDTH * 0.48;
  const minIsoY = TILE_HEIGHT * 1.5;
  const maxIsoY = mapSize * TILE_HEIGHT - TILE_HEIGHT * 1.5;
  camera.x = Math.max(-maxIsoX, Math.min(maxIsoX, camera.x));
  camera.y = Math.max(minIsoY, Math.min(maxIsoY, camera.y));
  camera.zoom = Math.max(0.65, Math.min(1.65, camera.zoom));
}

export function distSq(ax: number, ay: number, bx: number, by: number): number {
  const dx = ax - bx;
  const dy = ay - by;
  return dx * dx + dy * dy;
}

export function dist(ax: number, ay: number, bx: number, by: number): number {
  return Math.hypot(ax - bx, ay - by);
}
