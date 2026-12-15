import React from 'react';
import type {
  EditorTool,
  EntityKind,
  HudSnapshot,
  ResourceCost,
  TerrainType,
} from '../engine/types';
import { ENTITY_SPECS } from '../engine/types';
import { EntityIcon } from './Icons';

interface BottomDockProps {
  hud: HudSnapshot;
  minimapCanvasRef: React.RefObject<HTMLCanvasElement | null>;
  onStartPlaceBuilding: (kind: EntityKind) => void;
  onCancelPlacement: () => void;
  onTrainUnit: (buildingId: number, kind: EntityKind) => void;
  onStopUnits: () => void;
  onPatrolUnits: () => void;
  onSelectSingle: (entityId: number) => void;
  onSetEditorTool: (tool: EditorTool) => void;
  onMinimapPointer: (e: React.MouseEvent<HTMLCanvasElement>) => void;
}

function formatCost(cost: ResourceCost): string {
  const parts: string[] = [];
  if (cost.wood) parts.push(`${cost.wood}W`);
  if (cost.food) parts.push(`${cost.food}F`);
  if (cost.gold) parts.push(`${cost.gold}G`);
  if (cost.stone) parts.push(`${cost.stone}S`);
  return parts.join(' ');
}

function canAffordCost(hud: HudSnapshot, cost: ResourceCost): boolean {
  return (
    hud.resources.wood >= (cost.wood ?? 0) &&
    hud.resources.food >= (cost.food ?? 0) &&
    hud.resources.gold >= (cost.gold ?? 0) &&
    hud.resources.stone >= (cost.stone ?? 0)
  );
}

const EDITOR_TERRAINS: Array<{ terrain: TerrainType; label: string; swatch: string }> = [
  { terrain: 'grass', label: 'Grass', swatch: '#5c823b' },
  { terrain: 'dirt', label: 'Dirt', swatch: '#9a7e54' },
  { terrain: 'road', label: 'Road', swatch: '#a89b82' },
  { terrain: 'shallows', label: 'Ford', swatch: '#4e8999' },
  { terrain: 'water', label: 'Water', swatch: '#265c7a' },
];

const EDITOR_SPAWNS: Array<{ kind: EntityKind; faction: 0 | 1 | 2; label: string }> = [
  { kind: 'tree', faction: 0, label: 'Pine' },
  { kind: 'gold_mine', faction: 0, label: 'Gold' },
  { kind: 'villager', faction: 1, label: 'Blue Vil' },
  { kind: 'swordsman', faction: 1, label: 'Blue Inf' },
  { kind: 'archer', faction: 2, label: 'Red Bow' },
  { kind: 'watch_tower', faction: 1, label: 'Tower' },
];

export const BottomDock: React.FC<BottomDockProps> = ({
  hud,
  minimapCanvasRef,
  onStartPlaceBuilding,
  onCancelPlacement,
  onTrainUnit,
  onStopUnits,
  onPatrolUnits,
  onSelectSingle,
  onSetEditorTool,
  onMinimapPointer,
}) => {
  const selected = hud.selectedEntities;
  const primary = selected.length > 0 ? selected[0] : null;
  const hasPlayerVillager = selected.some((e) => e.faction === 1 && e.kind === 'villager');
  const hasPlayerMilitary = selected.some(
    (e) => e.faction === 1 && e.category === 'unit' && e.kind !== 'villager',
  );
  const selectedPlayerBuilding =
    selected.length === 1 && primary && primary.faction === 1 && primary.category === 'building'
      ? primary
      : null;

  return (
    <div className="pointer-events-auto w-full wood-frame border-t h-[146px] px-2 sm:px-2.5 py-2 flex items-stretch gap-2 sm:gap-2.5 overflow-hidden">
      {/* LEFT PANEL: Actions Grid / Editor Palette (echoing ActionsGrid.qml) */}
      <div className="w-[215px] sm:w-[320px] md:w-[348px] shrink-0 bg-[#17120e] border border-[#5c462e] rounded-sm px-2 py-1.5 flex flex-col justify-between">
        {hud.mode === 'editor' ? (
          <div className="h-full flex flex-col justify-between gap-1">
            <div className="flex items-center justify-between text-[11px] font-semibold text-[#d2be98]">
              <span className="truncate">Scenario Editor Palette</span>
              <button
                type="button"
                tabIndex={-1}
                onClick={(e) => {
                  e.currentTarget.blur();
                  onSetEditorTool({ type: 'erase' });
                }}
                className={`px-2 py-0.5 rounded-sm border text-[10px] cursor-pointer shrink-0 ${
                  hud.editorTool.type === 'erase'
                    ? 'bg-[#dc2626] border-[#fca5a5] text-white'
                    : 'bg-[#241c15] border-[#5c462e] text-[#e5d5b7] hover:bg-[#33271d]'
                }`}
              >
                Erase
              </button>
            </div>

            <div className="grid grid-cols-5 gap-1">
              {EDITOR_TERRAINS.map((t) => {
                const active =
                  hud.editorTool.type === 'terrain' && hud.editorTool.terrain === t.terrain;
                return (
                  <button
                    key={t.terrain}
                    type="button"
                    tabIndex={-1}
                    onClick={(e) => {
                      e.currentTarget.blur();
                      onSetEditorTool({ type: 'terrain', terrain: t.terrain });
                    }}
                    className={`flex flex-col items-center justify-center py-1 px-0.5 rounded-sm border text-[10px] font-medium cursor-pointer transition-colors ${
                      active
                        ? 'bg-[#b78532] border-[#f3d27a] text-[#17110b] font-bold'
                        : 'bg-[#211a14] border-[#4f3c28] text-[#e5d5b7] hover:bg-[#2d231b]'
                    }`}
                  >
                    <span
                      className="w-4 h-2 rounded-[2px] border border-black/40 mb-0.5"
                      style={{ backgroundColor: t.swatch }}
                    />
                    <span className="truncate max-w-full">{t.label}</span>
                  </button>
                );
              })}
            </div>

            <div className="grid grid-cols-6 gap-1">
              {EDITOR_SPAWNS.map((s) => {
                const active =
                  hud.editorTool.type === 'spawn' &&
                  hud.editorTool.kind === s.kind &&
                  hud.editorTool.faction === s.faction;
                return (
                  <button
                    key={`${s.kind}-${s.faction}`}
                    type="button"
                    tabIndex={-1}
                    onClick={(e) => {
                      e.currentTarget.blur();
                      onSetEditorTool({ type: 'spawn', kind: s.kind, faction: s.faction });
                    }}
                    className={`flex flex-col items-center justify-center py-1 rounded-sm border text-[10px] cursor-pointer transition-colors ${
                      active
                        ? 'bg-[#b78532] border-[#f3d27a] text-[#17110b] font-bold'
                        : 'bg-[#211a14] border-[#4f3c28] text-[#e5d5b7] hover:bg-[#2d231b]'
                    }`}
                  >
                    <EntityIcon kind={s.kind} className="w-4 h-4" />
                    <span className="truncate max-w-full px-0.5">{s.label}</span>
                  </button>
                );
              })}
            </div>
          </div>
        ) : (
          <div className="h-full flex flex-col justify-between">
            <div className="flex items-center justify-between text-[11px] font-semibold text-[#d2be98]">
              <span>
                {hud.placingBuilding
                  ? `Place ${ENTITY_SPECS[hud.placingBuilding].name} (Click Terrain)`
                  : hasPlayerVillager
                    ? 'Construct Buildings'
                    : selectedPlayerBuilding
                      ? `Train at ${selectedPlayerBuilding.name}`
                      : hasPlayerMilitary
                        ? 'Unit Orders'
                        : 'Commands'}
              </span>
              {hud.placingBuilding && (
                <button
                  type="button"
                  tabIndex={-1}
                  onClick={(e) => {
                    e.currentTarget.blur();
                    onCancelPlacement();
                  }}
                  className="text-[11px] text-[#fca5a5] hover:underline cursor-pointer"
                >
                  Cancel [Esc]
                </button>
              )}
            </div>

            <div className="grid grid-cols-4 gap-1.5 flex-1 items-center mt-1">
              {hasPlayerVillager &&
                (['house', 'mill', 'barracks', 'watch_tower'] as EntityKind[]).map((bKind) => {
                  const spec = ENTITY_SPECS[bKind];
                  const affordable = canAffordCost(hud, spec.cost);
                  const active = hud.placingBuilding === bKind;
                  return (
                    <button
                      key={bKind}
                      type="button"
                      tabIndex={-1}
                      disabled={!affordable}
                      title={`${spec.name} (${formatCost(spec.cost)}) — ${spec.roleClue}`}
                      onClick={(e) => {
                        e.currentTarget.blur();
                        onStartPlaceBuilding(bKind);
                      }}
                      className={`h-[84px] flex flex-col items-center justify-between p-1.5 rounded-sm border text-center transition-colors ${
                        active
                          ? 'bg-[#b78532] border-[#f3d27a] text-[#17110b]'
                          : affordable
                            ? 'bg-[#241c15] border-[#5f4931] text-[#f2e6cf] hover:bg-[#34281e] cursor-pointer'
                            : 'bg-[#1a1511] border-[#3a2d20] text-[#7a6b58] opacity-60 cursor-not-allowed'
                      }`}
                    >
                      <div className="w-full flex items-center justify-between text-[10px] font-mono leading-none">
                        <span className="opacity-75">[{spec.hotkey}]</span>
                        <span className="truncate">{formatCost(spec.cost)}</span>
                      </div>
                      <EntityIcon kind={bKind} className="w-7 h-7" />
                      <span className="text-[11px] font-semibold leading-tight truncate w-full">
                        {spec.name}
                      </span>
                    </button>
                  );
                })}

              {!hasPlayerVillager &&
                selectedPlayerBuilding?.kind === 'town_center' &&
                selectedPlayerBuilding.builtProgress >= 1 && (
                  <button
                    type="button"
                    tabIndex={-1}
                    disabled={!canAffordCost(hud, ENTITY_SPECS.villager.cost)}
                    title={`Train Villager (${formatCost(ENTITY_SPECS.villager.cost)}) — ${ENTITY_SPECS.villager.roleClue}`}
                    onClick={(e) => {
                      e.currentTarget.blur();
                      onTrainUnit(selectedPlayerBuilding.id, 'villager');
                    }}
                    className={`col-span-2 h-[84px] flex flex-col items-center justify-between p-1.5 rounded-sm border transition-colors ${
                      canAffordCost(hud, ENTITY_SPECS.villager.cost)
                        ? 'bg-[#241c15] border-[#5f4931] text-[#f2e6cf] hover:bg-[#34281e] cursor-pointer'
                        : 'bg-[#1a1511] border-[#3a2d20] text-[#7a6b58] opacity-60 cursor-not-allowed'
                    }`}
                  >
                    <div className="w-full flex items-center justify-between text-[10px] font-mono">
                      <span>[V]</span>
                      <span>{formatCost(ENTITY_SPECS.villager.cost)}</span>
                    </div>
                    <EntityIcon kind="villager" className="w-7 h-7" />
                    <span className="text-xs font-semibold">Train Villager</span>
                  </button>
                )}

              {!hasPlayerVillager &&
                selectedPlayerBuilding?.kind === 'barracks' &&
                selectedPlayerBuilding.builtProgress >= 1 &&
                (['swordsman', 'archer', 'cavalry'] as EntityKind[]).map((uKind) => {
                  const spec = ENTITY_SPECS[uKind];
                  const affordable = canAffordCost(hud, spec.cost);
                  return (
                    <button
                      key={uKind}
                      type="button"
                      tabIndex={-1}
                      disabled={!affordable}
                      title={`Train ${spec.name} (${formatCost(spec.cost)}) — ${spec.roleClue}`}
                      onClick={(e) => {
                        e.currentTarget.blur();
                        onTrainUnit(selectedPlayerBuilding.id, uKind);
                      }}
                      className={`h-[84px] flex flex-col items-center justify-between p-1.5 rounded-sm border transition-colors ${
                        affordable
                          ? 'bg-[#241c15] border-[#5f4931] text-[#f2e6cf] hover:bg-[#34281e] cursor-pointer'
                          : 'bg-[#1a1511] border-[#3a2d20] text-[#7a6b58] opacity-60 cursor-not-allowed'
                      }`}
                    >
                      <div className="w-full flex items-center justify-between text-[10px] font-mono">
                        <span>[{spec.hotkey}]</span>
                        <span>{formatCost(spec.cost)}</span>
                      </div>
                      <EntityIcon kind={uKind} className="w-7 h-7" />
                      <span className="text-[11px] font-semibold truncate w-full text-center">
                        {spec.name}
                      </span>
                    </button>
                  );
                })}

              {!hasPlayerVillager && !selectedPlayerBuilding && hasPlayerMilitary && (
                <>
                  <button
                    type="button"
                    tabIndex={-1}
                    onClick={(e) => {
                      e.currentTarget.blur();
                      onPatrolUnits();
                    }}
                    className="col-span-2 h-[84px] flex flex-col items-center justify-center gap-1 p-2 rounded-sm border border-[#5f4931] bg-[#241c15] hover:bg-[#34281e] text-[#f2e6cf] cursor-pointer"
                  >
                    <span className="text-[10px] font-mono text-[#cbb893]">[A]</span>
                    <span className="text-xs font-semibold">Attack-Patrol</span>
                    <span className="text-[10px] text-[#b8a27a]">Advance to enemy</span>
                  </button>
                  <button
                    type="button"
                    tabIndex={-1}
                    onClick={(e) => {
                      e.currentTarget.blur();
                      onStopUnits();
                    }}
                    className="col-span-2 h-[84px] flex flex-col items-center justify-center gap-1 p-2 rounded-sm border border-[#5f4931] bg-[#241c15] hover:bg-[#34281e] text-[#f2e6cf] cursor-pointer"
                  >
                    <span className="text-[10px] font-mono text-[#cbb893]">[S]</span>
                    <span className="text-xs font-semibold">Hold Position</span>
                    <span className="text-[10px] text-[#b8a27a]">Cancel orders</span>
                  </button>
                </>
              )}

              {!hasPlayerVillager && !selectedPlayerBuilding && !hasPlayerMilitary && (
                <div className="col-span-4 text-xs text-[#9c8a6e] px-2 leading-relaxed">
                  Select a Villager to construct buildings, your Town Center or Barracks to train troops, or drag-select an army to march.
                </div>
              )}
            </div>
          </div>
        )}
      </div>

      {/* CENTER PANEL: Parchment Selection Inspector (echoing Paper.qml & IngameHud.qml) */}
      <div className="flex-1 min-w-0 parchment-panel border border-[#6e5638] rounded-sm px-4 py-2.5 text-[#231912] flex flex-col justify-between overflow-hidden">
        {selected.length === 0 ? (
          <div className="h-full flex flex-col justify-between">
            <div className="flex items-center justify-between gap-2">
              <h2
                className="text-sm font-bold tracking-wide text-[#2a1d12]"
                style={{ fontFamily: 'var(--font-display)' }}
              >
                Skirmish Objective
              </h2>
              <span className="text-xs font-medium text-[#5e4730]">
                Destroy the Crimson Town Center &amp; Forces
              </span>
            </div>

            <div className="grid grid-cols-2 gap-4 my-auto">
              <div>
                <div className="flex justify-between text-xs font-semibold mb-1">
                  <span className="text-[#1d4ed8]">Your Town Center</span>
                  <span className="font-mono tabular-nums">
                    {Math.round(hud.playerTcHpRatio * 100)}%
                  </span>
                </div>
                <div className="h-2.5 bg-[#c5b394] rounded-xs overflow-hidden border border-[#8e7654]">
                  <div
                    className="h-full bg-[#2563eb]"
                    style={{ width: `${Math.round(hud.playerTcHpRatio * 100)}%` }}
                  />
                </div>
              </div>
              <div>
                <div className="flex justify-between text-xs font-semibold mb-1">
                  <span className="text-[#b91c1c]">Enemy Town Center</span>
                  <span className="font-mono tabular-nums">
                    {Math.round(hud.enemyTcHpRatio * 100)}%
                  </span>
                </div>
                <div className="h-2.5 bg-[#c5b394] rounded-xs overflow-hidden border border-[#8e7654]">
                  <div
                    className="h-full bg-[#dc2626]"
                    style={{ width: `${Math.round(hud.enemyTcHpRatio * 100)}%` }}
                  />
                </div>
              </div>
            </div>

            <div className="text-[11px] text-[#5e4730] flex items-center gap-3 truncate">
              <span>Units Trained: {hud.stats.unitsTrained}</span>
              <span aria-hidden="true">·</span>
              <span>Enemies Defeated: {hud.stats.enemiesDefeated}</span>
              <span aria-hidden="true">·</span>
              <span>Gathered: {hud.stats.resourcesGathered}</span>
            </div>
          </div>
        ) : selected.length === 1 && primary ? (
          <div className="h-full flex items-center gap-4">
            <div className="w-16 h-16 shrink-0 rounded-sm bg-[#d5c3a1] border-2 border-[#7c613e] flex items-center justify-center">
              <EntityIcon kind={primary.kind} className="w-11 h-11" />
            </div>

            <div className="flex-1 min-w-0 space-y-1.5">
              <div className="flex items-baseline justify-between gap-2">
                <div className="flex items-baseline gap-2 min-w-0">
                  <h2
                    className="text-base font-bold text-[#1f160e] truncate"
                    style={{ fontFamily: 'var(--font-display)' }}
                  >
                    {primary.name}
                  </h2>
                  <span className="text-xs text-[#5f4931] whitespace-nowrap">
                    {primary.faction === 1
                      ? 'Player 1'
                      : primary.faction === 2
                        ? 'Crimson AI'
                        : 'Gaia Resource'}
                  </span>
                </div>
                <span className="text-xs font-mono font-semibold text-[#3f2e1e] tabular-nums whitespace-nowrap">
                  {primary.category === 'resource'
                    ? `${primary.resourceLeft} / ${primary.resourceMax}`
                    : `HP ${primary.hp} / ${primary.maxHp}`}
                </span>
              </div>

              {/* Health or Resource Bar */}
              <div className="h-2.5 bg-[#c5b394] rounded-xs overflow-hidden border border-[#8e7654] max-w-sm">
                <div
                  className={
                    primary.category === 'resource'
                      ? 'h-full bg-[#b45309]'
                      : primary.hp / primary.maxHp > 0.45
                        ? 'h-full bg-[#15803d]'
                        : 'h-full bg-[#b91c1c]'
                  }
                  style={{
                    width: `${Math.round(
                      primary.category === 'resource'
                        ? (primary.resourceLeft / Math.max(1, primary.resourceMax)) * 100
                        : (primary.hp / Math.max(1, primary.maxHp)) * 100,
                    )}%`,
                  }}
                />
              </div>

              {/* Attributes & Role / Training Queue */}
              <div className="flex flex-wrap items-center gap-x-3 gap-y-0.5 text-xs text-[#4b3824]">
                {primary.category !== 'resource' && (
                  <>
                    <span>Atk {ENTITY_SPECS[primary.kind].attack}</span>
                    <span aria-hidden="true">·</span>
                    <span>Armor {ENTITY_SPECS[primary.kind].armor}</span>
                    {ENTITY_SPECS[primary.kind].range > 1.5 && (
                      <>
                        <span aria-hidden="true">·</span>
                        <span>Range {ENTITY_SPECS[primary.kind].range}</span>
                      </>
                    )}
                    {primary.carryAmount > 0 && primary.carryType && (
                      <>
                        <span aria-hidden="true">·</span>
                        <span className="font-semibold">
                          Carrying {primary.carryAmount} {primary.carryType}
                        </span>
                      </>
                    )}
                    {primary.builtProgress < 1 && (
                      <>
                        <span aria-hidden="true">·</span>
                        <span className="font-semibold">
                          Constructing {Math.round(primary.builtProgress * 100)}%
                        </span>
                      </>
                    )}
                  </>
                )}
                {primary.category === 'resource' && (
                  <span>{ENTITY_SPECS[primary.kind].roleClue} — right-click with Villagers</span>
                )}
              </div>

              {primary.trainQueue.length > 0 && (
                <div className="flex items-center gap-2 pt-0.5">
                  <span className="text-[11px] font-semibold text-[#3f2e1e] whitespace-nowrap">
                    Training {ENTITY_SPECS[primary.trainQueue[0].kind].name} (
                    {primary.trainQueue.length} queued)
                  </span>
                  <div className="flex-1 max-w-[160px] h-2 bg-[#c5b394] border border-[#8e7654] rounded-xs overflow-hidden">
                    <div
                      className="h-full bg-[#b78532]"
                      style={{
                        width: `${Math.round(
                          (1 - primary.trainQueue[0].remaining / primary.trainQueue[0].total) * 100,
                        )}%`,
                      }}
                    />
                  </div>
                </div>
              )}
            </div>
          </div>
        ) : (
          <div className="h-full flex flex-col justify-between">
            <div className="flex items-center justify-between text-xs font-semibold text-[#2a1d12]">
              <span>Selected Group ({selected.length} units)</span>
              <span className="text-[#5e4730]">Click an icon to focus</span>
            </div>
            <div className="flex flex-wrap gap-1.5 overflow-y-auto max-h-[84px] py-1">
              {selected.slice(0, 14).map((e) => (
                <button
                  key={e.id}
                  type="button"
                  tabIndex={-1}
                  onClick={(ev) => {
                    ev.currentTarget.blur();
                    onSelectSingle(e.id);
                  }}
                  title={`${e.name} — HP ${e.hp}/${e.maxHp}`}
                  aria-label={`Select ${e.name} ${e.id}`}
                  className="w-11 h-11 rounded-sm bg-[#d5c3a1] border border-[#7c613e] hover:border-[#2563eb] flex flex-col items-center justify-between p-1 cursor-pointer"
                >
                  <EntityIcon kind={e.kind} className="w-6 h-6" />
                  <div className="w-full h-1.5 bg-[#a89575] rounded-xs overflow-hidden">
                    <div
                      className="h-full bg-[#15803d]"
                      style={{ width: `${Math.round((e.hp / e.maxHp) * 100)}%` }}
                    />
                  </div>
                </button>
              ))}
            </div>
          </div>
        )}
      </div>

      {/* RIGHT PANEL: Interactive Isometric Minimap */}
      <div className="hidden md:flex w-[204px] lg:w-[232px] shrink-0 bg-[#13100d] border border-[#6b5336] rounded-sm overflow-hidden items-center justify-center">
        <canvas
          ref={minimapCanvasRef}
          width={228}
          height={120}
          data-testid="minimap-canvas"
          onMouseDown={onMinimapPointer}
          onMouseMove={(e) => {
            if (e.buttons === 1) onMinimapPointer(e);
          }}
          className="w-full h-full cursor-crosshair block"
          aria-label="Interactive tactical minimap"
        />
      </div>
    </div>
  );
};
