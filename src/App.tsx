import React, { useCallback, useEffect, useRef, useState } from 'react';
import { soundEngine } from './audio/sound';
import { BottomDock } from './components/BottomDock';
import { StatusModal } from './components/StatusModal';
import { TitleScreen } from './components/TitleScreen';
import { TopBar } from './components/TopBar';
import type { Camera } from './engine/coords';
import { clampCamera, screenToWorld, worldToIso } from './engine/coords';
import { GameSimulation } from './engine/simulation';
import type { Difficulty, EditorTool, EntityKind, HudSnapshot } from './engine/types';
import type { DragBox, HoverWorld } from './renderer/isometricRenderer';
import { renderIsometricWorld } from './renderer/isometricRenderer';
import { minimapToWorld, renderMinimap } from './renderer/minimapRenderer';

function syncBodyState(phase: HudSnapshot['phase']): void {
  const mapped = phase === 'victory' || phase === 'defeat' ? 'gameover' : phase;
  document.body.dataset.state = mapped;
}

export const App: React.FC = () => {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const minimapCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const simRef = useRef<GameSimulation | null>(null);

  if (!simRef.current) {
    const params = new URLSearchParams(window.location.search);
    const autoStart = params.get('autostart') === '1';
    const sim = new GameSimulation(1453, 'standard');
    sim.phase = autoStart ? 'playing' : 'title';
    sim.onSound = (ev) => soundEngine.play(ev);
    simRef.current = sim;
  }

  const cameraRef = useRef<Camera>({ x: 0, y: 500, zoom: 1.0 });
  const viewportRef = useRef({ width: window.innerWidth, height: window.innerHeight });
  const keysRef = useRef<Set<string>>(new Set());
  const dragBoxRef = useRef<DragBox | null>(null);
  const hoverRef = useRef<HoverWorld | null>(null);
  const paintingRef = useRef(false);

  const [hud, setHud] = useState<HudSnapshot>(() => simRef.current!.getHudSnapshot());
  const [muted, setMuted] = useState(false);

  const pushHud = useCallback(() => {
    const sim = simRef.current;
    if (!sim) return;
    syncBodyState(sim.phase);
    setHud(sim.getHudSnapshot());
  }, []);

  const centerCameraOn = useCallback((wx: number, wy: number) => {
    const iso = worldToIso(wx, wy, 0);
    cameraRef.current.x = iso.x;
    cameraRef.current.y = iso.y + 18;
    clampCamera(cameraRef.current, simRef.current!.mapSize);
  }, []);

  const startGame = useCallback(
    (editorMode = false) => {
      const sim = simRef.current!;
      if (document.activeElement instanceof HTMLElement) {
        document.activeElement.blur();
      }
      keysRef.current.clear();
      dragBoxRef.current = null;
      sim.reset(sim.seed, sim.difficulty, 'playing');
      sim.mode = editorMode ? 'editor' : 'action';
      cameraRef.current.zoom = 1.08;
      centerCameraOn(sim.playerStart.x + 2.8, sim.playerStart.y + 2.8);
      // Pre-select the player's Town Center in Action Mode so immediate training affordance is clear
      if (!editorMode) {
        const tc = sim.entities.find((e) => e.faction === 1 && e.kind === 'town_center');
        if (tc) tc.selected = true;
      }
      pushHud();
      canvasRef.current?.focus();
    },
    [centerCameraOn, pushHud],
  );

  // Sync body state & initial camera on mount
  useEffect(() => {
    const sim = simRef.current!;
    syncBodyState(sim.phase);
    cameraRef.current.zoom = 1.08;
    centerCameraOn(sim.playerStart.x + 2.8, sim.playerStart.y + 2.8);
  }, [centerCameraOn]);

  // Isolated 60 FPS Canvas & Simulation Loop (mounted once, zero React re-render coupling)
  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d', { alpha: false, willReadFrequently: true });
    if (!ctx) return;

    const resize = () => {
      const rect = canvas.getBoundingClientRect();
      const dpr = Math.min(window.devicePixelRatio || 1, 1.5);
      const w = Math.max(1, Math.floor(rect.width));
      const h = Math.max(1, Math.floor(rect.height));
      viewportRef.current = { width: w, height: h };
      if (canvas.width !== Math.floor(w * dpr) || canvas.height !== Math.floor(h * dpr)) {
        canvas.width = Math.floor(w * dpr);
        canvas.height = Math.floor(h * dpr);
      }
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    };

    resize();
    const ro = new ResizeObserver(resize);
    ro.observe(canvas);

    let rafId = 0;
    let timeoutId: number | null = null;
    let cancelled = false;
    let lastTime = performance.now();
    let elapsedTotal = 0;
    let hudSyncAccum = 0;

    const scheduleNext = (frameMs: number) => {
      if (cancelled) return;
      if (frameMs > 8) {
        // Yield briefly on CPU-only software renderers so input & compositor never starve
        timeoutId = window.setTimeout(() => {
          timeoutId = null;
          if (!cancelled) rafId = requestAnimationFrame(frame);
        }, 20);
      } else {
        rafId = requestAnimationFrame(frame);
      }
    };

    const frame = (now: number) => {
      if (cancelled) return;
      const frameStart = performance.now();
      const rawDt = Math.min((now - lastTime) / 1000, 0.05);
      lastTime = now;
      elapsedTotal += rawDt;

      const sim = simRef.current!;
      const cam = cameraRef.current;
      const { width, height } = viewportRef.current;

      if (sim.phase === 'title') {
        const centerIso = worldToIso(sim.mapSize * 0.44, sim.mapSize * 0.44, 0);
        cam.x = centerIso.x + Math.sin(elapsedTotal * 0.18) * 320;
        cam.y = centerIso.y + Math.cos(elapsedTotal * 0.14) * 180;
        cam.zoom = 0.96;
        clampCamera(cam, sim.mapSize);
      } else if (sim.phase === 'playing') {
        const panSpeed = (560 / cam.zoom) * rawDt;
        const keys = keysRef.current;
        if (keys.has('ArrowLeft') || keys.has('KeyA')) cam.x -= panSpeed;
        if (keys.has('ArrowRight') || keys.has('KeyD')) cam.x += panSpeed;
        if (keys.has('ArrowUp') || keys.has('KeyW')) cam.y -= panSpeed;
        if (keys.has('ArrowDown') || keys.has('KeyS')) cam.y += panSpeed;
        clampCamera(cam, sim.mapSize);

        const prevPhase = sim.phase;
        sim.step(rawDt);
        if (sim.phase !== prevPhase) {
          syncBodyState(sim.phase);
          setHud(sim.getHudSnapshot());
        }
      }

      renderIsometricWorld(
        ctx,
        sim,
        cam,
        width,
        height,
        elapsedTotal,
        dragBoxRef.current,
        hoverRef.current,
      );

      const miniCanvas = minimapCanvasRef.current;
      if (miniCanvas && sim.phase !== 'title') {
        const mCtx = miniCanvas.getContext('2d');
        if (mCtx) {
          renderMinimap(mCtx, sim, cam, width, height);
        }
      }

      hudSyncAccum += rawDt;
      if (hudSyncAccum >= 0.125 && sim.phase === 'playing') {
        hudSyncAccum = 0;
        setHud(sim.getHudSnapshot());
      }

      const frameMs = performance.now() - frameStart;
      scheduleNext(frameMs);
    };

    rafId = requestAnimationFrame(frame);
    return () => {
      cancelled = true;
      cancelAnimationFrame(rafId);
      if (timeoutId !== null) window.clearTimeout(timeoutId);
      ro.disconnect();
    };
  }, []);

  // Keyboard bindings & focus-loss key cleanup
  useEffect(() => {
    const clearHeld = () => {
      keysRef.current.clear();
      dragBoxRef.current = null;
      paintingRef.current = false;
    };

    const onKeyDown = (e: KeyboardEvent) => {
      const sim = simRef.current!;

      if (sim.phase === 'title') {
        if (e.code === 'Enter' || e.code === 'Space') {
          e.preventDefault();
          startGame(false);
        }
        return;
      }

      if (e.code === 'Escape') {
        e.preventDefault();
        if (sim.placingBuilding) {
          sim.placingBuilding = null;
          pushHud();
          return;
        }
        if (sim.phase === 'playing') {
          sim.phase = 'paused';
          clearHeld();
          pushHud();
        } else if (sim.phase === 'paused') {
          sim.phase = 'playing';
          pushHud();
        }
        return;
      }

      if (e.code === 'KeyP' && (sim.phase === 'playing' || sim.phase === 'paused')) {
        e.preventDefault();
        sim.phase = sim.phase === 'playing' ? 'paused' : 'playing';
        if (sim.phase === 'paused') clearHeld();
        pushHud();
        return;
      }

      if (e.code === 'F4') {
        e.preventDefault();
        sim.showFlowField = !sim.showFlowField;
        pushHud();
        return;
      }

      if (e.code === 'KeyM') {
        soundEngine.muted = !soundEngine.muted;
        setMuted(soundEngine.muted);
        return;
      }

      if (sim.phase !== 'playing') return;

      // Track camera pan keys (arrows always pan; WASD pan unless a contextual build/train hotkey takes priority)
      const selected = sim.getSelectedEntities();
      const hasVillager = selected.some((u) => u.faction === 1 && u.kind === 'villager');
      const singleBuilding =
        selected.length === 1 && selected[0].faction === 1 && selected[0].category === 'building'
          ? selected[0]
          : null;
      const hasMilitary = selected.some(
        (u) => u.faction === 1 && u.category === 'unit' && u.kind !== 'villager',
      );

      if (sim.mode === 'action' && !e.repeat) {
        if (hasVillager) {
          if (e.code === 'KeyQ') {
            sim.placingBuilding = 'house';
            pushHud();
            return;
          }
          if (e.code === 'KeyW') {
            sim.placingBuilding = 'mill';
            pushHud();
            return;
          }
          if (e.code === 'KeyE') {
            sim.placingBuilding = 'barracks';
            pushHud();
            return;
          }
          if (e.code === 'KeyR') {
            sim.placingBuilding = 'watch_tower';
            pushHud();
            return;
          }
        } else if (singleBuilding?.kind === 'town_center' && e.code === 'KeyV') {
          sim.queueTrainUnit(singleBuilding.id, 'villager');
          pushHud();
          return;
        } else if (singleBuilding?.kind === 'barracks') {
          if (e.code === 'KeyQ') {
            sim.queueTrainUnit(singleBuilding.id, 'swordsman');
            pushHud();
            return;
          }
          if (e.code === 'KeyW') {
            sim.queueTrainUnit(singleBuilding.id, 'archer');
            pushHud();
            return;
          }
          if (e.code === 'KeyE') {
            sim.queueTrainUnit(singleBuilding.id, 'cavalry');
            pushHud();
            return;
          }
        } else if (hasMilitary) {
          if (e.code === 'KeyA' && !keysRef.current.has('KeyA')) {
            sim.issuePatrolSelected();
            pushHud();
            return;
          }
          if (e.code === 'KeyS' && !keysRef.current.has('KeyS')) {
            sim.stopSelectedUnits();
            pushHud();
            return;
          }
        }

        if (e.code === 'KeyR' && !hasVillager) {
          startGame(false);
          return;
        }
      }

      keysRef.current.add(e.code);
    };

    const onKeyUp = (e: KeyboardEvent) => {
      keysRef.current.delete(e.code);
    };

    window.addEventListener('keydown', onKeyDown);
    window.addEventListener('keyup', onKeyUp);
    window.addEventListener('blur', clearHeld);
    document.addEventListener('visibilitychange', clearHeld);

    return () => {
      window.removeEventListener('keydown', onKeyDown);
      window.removeEventListener('keyup', onKeyUp);
      window.removeEventListener('blur', clearHeld);
      document.removeEventListener('visibilitychange', clearHeld);
    };
  }, [pushHud, startGame]);

  // Pointer helpers for the main isometric canvas
  const getCanvasPoint = (e: React.MouseEvent<HTMLCanvasElement>) => {
    const rect = e.currentTarget.getBoundingClientRect();
    return { x: e.clientX - rect.left, y: e.clientY - rect.top };
  };

  const handleCanvasMouseDown = (e: React.MouseEvent<HTMLCanvasElement>) => {
    const sim = simRef.current!;
    if (sim.phase !== 'playing') return;

    const pt = getCanvasPoint(e);
    const { width, height } = viewportRef.current;
    const world = screenToWorld(pt.x, pt.y, cameraRef.current, width, height);

    if (e.button === 2) {
      // Right-click
      if (sim.placingBuilding) {
        sim.placingBuilding = null;
        pushHud();
        return;
      }
      if (sim.mode === 'action') {
        sim.issueRightClickOrder(world.x, world.y);
        pushHud();
      }
      return;
    }

    if (e.button !== 0) return;

    // Editor Mode painting / spawning
    if (sim.mode === 'editor') {
      sim.applyEditorTool(world.x, world.y);
      paintingRef.current = sim.editorTool.type === 'terrain';
      pushHud();
      return;
    }

    // Building placement
    if (sim.placingBuilding) {
      sim.placeBuildingFoundation(sim.placingBuilding, Math.floor(world.x), Math.floor(world.y), 1);
      pushHud();
      return;
    }

    // Start drag-select box
    dragBoxRef.current = { startX: pt.x, startY: pt.y, curX: pt.x, curY: pt.y };
  };

  const handleCanvasMouseMove = (e: React.MouseEvent<HTMLCanvasElement>) => {
    const sim = simRef.current!;
    const pt = getCanvasPoint(e);
    const { width, height } = viewportRef.current;
    const world = screenToWorld(pt.x, pt.y, cameraRef.current, width, height);
    hoverRef.current = {
      wx: world.x,
      wy: world.y,
      tx: Math.floor(world.x),
      ty: Math.floor(world.y),
    };

    if (paintingRef.current && sim.mode === 'editor' && sim.phase === 'playing') {
      sim.applyEditorTool(world.x, world.y);
      return;
    }

    if (dragBoxRef.current) {
      dragBoxRef.current.curX = pt.x;
      dragBoxRef.current.curY = pt.y;
    }
  };

  const handleCanvasMouseUp = (e: React.MouseEvent<HTMLCanvasElement>) => {
    paintingRef.current = false;
    const sim = simRef.current!;
    if (e.button !== 0 || !dragBoxRef.current) return;

    const box = dragBoxRef.current;
    dragBoxRef.current = null;
    const { width, height } = viewportRef.current;
    const dx = Math.abs(box.curX - box.startX);
    const dy = Math.abs(box.curY - box.startY);

    if (dx < 8 && dy < 8) {
      // Single click selection
      const world = screenToWorld(box.curX, box.curY, cameraRef.current, width, height);
      const hit = sim.findEntityAt(world.x, world.y);
      if (hit) {
        sim.selectEntity(hit.id, e.shiftKey);
      } else if (!e.shiftKey) {
        sim.clearSelection();
      }
    } else {
      // Box selection across projected screen bounds
      const minSx = Math.min(box.startX, box.curX);
      const maxSx = Math.max(box.startX, box.curX);
      const minSy = Math.min(box.startY, box.curY);
      const maxSy = Math.max(box.startY, box.curY);
      const corners = [
        screenToWorld(minSx, minSy, cameraRef.current, width, height),
        screenToWorld(maxSx, minSy, cameraRef.current, width, height),
        screenToWorld(maxSx, maxSy, cameraRef.current, width, height),
        screenToWorld(minSx, maxSy, cameraRef.current, width, height),
      ];
      const minWx = Math.min(...corners.map((c) => c.x));
      const maxWx = Math.max(...corners.map((c) => c.x));
      const minWy = Math.min(...corners.map((c) => c.y));
      const maxWy = Math.max(...corners.map((c) => c.y));
      sim.selectInWorldRect(minWx, minWy, maxWx, maxWy, e.shiftKey);
    }

    pushHud();
  };

  const handleWheel = (e: React.WheelEvent<HTMLCanvasElement>) => {
    const sim = simRef.current!;
    if (sim.phase !== 'playing') return;
    const delta = e.deltaY > 0 ? -0.09 : 0.09;
    cameraRef.current.zoom += delta;
    clampCamera(cameraRef.current, sim.mapSize);
  };

  const handleMinimapPointer = (e: React.MouseEvent<HTMLCanvasElement>) => {
    const rect = e.currentTarget.getBoundingClientRect();
    const mx = ((e.clientX - rect.left) / rect.width) * e.currentTarget.width;
    const my = ((e.clientY - rect.top) / rect.height) * e.currentTarget.height;
    const target = minimapToWorld(
      mx,
      my,
      e.currentTarget.width,
      e.currentTarget.height,
      simRef.current!.mapSize,
    );
    centerCameraOn(target.x, target.y);
  };

  const handleDifficultyChange = (d: Difficulty) => {
    const sim = simRef.current!;
    sim.reset(sim.seed, d, 'title');
    pushHud();
  };

  const handleSeedChange = (seed: number) => {
    const sim = simRef.current!;
    sim.reset(seed, sim.difficulty, 'title');
    pushHud();
  };

  const handleToggleMode = () => {
    const sim = simRef.current!;
    sim.mode = sim.mode === 'action' ? 'editor' : 'action';
    sim.placingBuilding = null;
    pushHud();
  };

  const handleToggleFlowField = () => {
    const sim = simRef.current!;
    sim.showFlowField = !sim.showFlowField;
    pushHud();
  };

  const handleToggleMute = () => {
    soundEngine.muted = !soundEngine.muted;
    setMuted(soundEngine.muted);
  };

  const handleStartPlaceBuilding = (kind: EntityKind) => {
    const sim = simRef.current!;
    sim.placingBuilding = sim.placingBuilding === kind ? null : kind;
    pushHud();
  };

  const handleTrainUnit = (buildingId: number, kind: EntityKind) => {
    simRef.current!.queueTrainUnit(buildingId, kind);
    pushHud();
  };

  const handleSetEditorTool = (tool: EditorTool) => {
    simRef.current!.editorTool = tool;
    pushHud();
  };

  return (
    <div className="relative w-screen h-screen overflow-hidden bg-[#14110e]">
      {/* Isolated Full-Viewport Isometric Canvas */}
      <canvas
        ref={canvasRef}
        tabIndex={0}
        data-testid="game-canvas"
        onMouseDown={handleCanvasMouseDown}
        onMouseMove={handleCanvasMouseMove}
        onMouseUp={handleCanvasMouseUp}
        onMouseLeave={() => {
          paintingRef.current = false;
          hoverRef.current = null;
        }}
        onWheel={handleWheel}
        onContextMenu={(e) => e.preventDefault()}
        className="block w-full h-full outline-none cursor-default"
      />

      {/* Title Screen Overlay */}
      {hud.phase === 'title' && (
        <TitleScreen
          difficulty={hud.difficulty}
          seed={hud.seed}
          onDifficultyChange={handleDifficultyChange}
          onSeedChange={handleSeedChange}
          onStartSkirmish={() => startGame(false)}
          onStartEditor={() => startGame(true)}
        />
      )}

      {/* Active Playing HUD (pointer-events: none wrapper so >=82% canvas stays directly interactive) */}
      {hud.phase !== 'title' && (
        <div className="fixed inset-0 z-10 pointer-events-none flex flex-col justify-between">
          <TopBar
            resources={hud.resources}
            popUsed={hud.popUsed}
            popCap={hud.popCap}
            elapsedSec={hud.elapsedSec}
            mode={hud.mode}
            showFlowField={hud.showFlowField}
            muted={muted}
            onToggleMode={handleToggleMode}
            onToggleFlowField={handleToggleFlowField}
            onToggleMute={handleToggleMute}
            onPause={() => {
              simRef.current!.phase = 'paused';
              pushHud();
            }}
            onRestart={() => startGame(hud.mode === 'editor')}
          />

          {/* Transient non-blocking event/error banner */}
          {hud.statusBanner && (
            <div className="mx-auto mt-2 px-4 py-1.5 rounded-sm bg-[#1c150f]/95 border border-[#c59036] text-xs font-semibold text-[#fce9bd] shadow-lg">
              {hud.statusBanner}
            </div>
          )}

          <div className="flex-1" />

          <BottomDock
            hud={hud}
            minimapCanvasRef={minimapCanvasRef}
            onStartPlaceBuilding={handleStartPlaceBuilding}
            onCancelPlacement={() => {
              simRef.current!.placingBuilding = null;
              pushHud();
            }}
            onTrainUnit={handleTrainUnit}
            onStopUnits={() => {
              simRef.current!.stopSelectedUnits();
              pushHud();
            }}
            onPatrolUnits={() => {
              simRef.current!.issuePatrolSelected();
              pushHud();
            }}
            onSelectSingle={(id) => {
              simRef.current!.selectEntity(id, false);
              pushHud();
            }}
            onSetEditorTool={handleSetEditorTool}
            onMinimapPointer={handleMinimapPointer}
          />
        </div>
      )}

      {/* Pause / Victory / Defeat Modal */}
      {(hud.phase === 'paused' || hud.phase === 'victory' || hud.phase === 'defeat') && (
        <StatusModal
          phase={hud.phase}
          stats={hud.stats}
          onResume={() => {
            simRef.current!.phase = 'playing';
            pushHud();
            canvasRef.current?.focus();
          }}
          onRestart={() => startGame(false)}
          onReturnTitle={() => {
            const sim = simRef.current!;
            sim.reset(sim.seed, sim.difficulty, 'title');
            pushHud();
          }}
        />
      )}
    </div>
  );
};

export default App;
