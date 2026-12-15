import React from 'react';
import type { EngineMode, ResourceBank } from '../engine/types';
import { FlowFieldIcon, PauseIcon, ResourceIcon, RestartIcon, SoundIcon } from './Icons';

interface TopBarProps {
  resources: ResourceBank;
  popUsed: number;
  popCap: number;
  elapsedSec: number;
  mode: EngineMode;
  showFlowField: boolean;
  muted: boolean;
  onToggleMode: () => void;
  onToggleFlowField: () => void;
  onToggleMute: () => void;
  onPause: () => void;
  onRestart: () => void;
}

function formatClock(sec: number): string {
  const m = Math.floor(sec / 60);
  const s = sec % 60;
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
}

export const TopBar: React.FC<TopBarProps> = ({
  resources,
  popUsed,
  popCap,
  elapsedSec,
  mode,
  showFlowField,
  muted,
  onToggleMode,
  onToggleFlowField,
  onToggleMute,
  onPause,
  onRestart,
}) => {
  const popCapped = popUsed >= popCap;

  return (
    <div className="pointer-events-auto w-full wood-frame border-b px-3 sm:px-4 h-11 flex items-center justify-between gap-3">
      {/* Left: Resource & Population Counters */}
      <div className="flex items-center gap-2 sm:gap-4 min-w-0 overflow-x-auto">
        {(
          [
            { key: 'wood', label: 'Wood', val: resources.wood },
            { key: 'food', label: 'Food', val: resources.food },
            { key: 'gold', label: 'Gold', val: resources.gold },
            { key: 'stone', label: 'Stone', val: resources.stone },
          ] as const
        ).map((item) => (
          <div
            key={item.key}
            title={item.label}
            className="flex items-center gap-1.5 bg-[#120e0b] border border-[#4a3926] rounded-sm px-2 py-1 shrink-0"
          >
            <ResourceIcon type={item.key} className="w-4 h-4 shrink-0" />
            <span className="text-xs font-mono font-semibold text-[#f5ead4] tabular-nums min-w-[2.4rem] text-right">
              {Math.round(item.val)}
            </span>
          </div>
        ))}

        <div
          title={popCapped ? 'Population limit reached — build a House' : 'Population'}
          className={`flex items-center gap-1.5 rounded-sm px-2 py-1 border shrink-0 ${
            popCapped
              ? 'bg-[#451a03] border-[#f59e0b] text-[#fde68a]'
              : 'bg-[#120e0b] border-[#4a3926] text-[#f5ead4]'
          }`}
        >
          <ResourceIcon type="pop" className="w-4 h-4 shrink-0" />
          <span className="text-xs font-mono font-semibold tabular-nums whitespace-nowrap">
            {popUsed}/{popCap}
          </span>
        </div>
      </div>

      {/* Center: Mode Switcher & Match Clock */}
      <div className="hidden md:flex items-center gap-3 shrink-0">
        <button
          type="button"
          tabIndex={-1}
          onClick={(e) => {
            e.currentTarget.blur();
            onToggleMode();
          }}
          className={`px-3 py-1 text-xs font-semibold rounded-sm border transition-colors cursor-pointer whitespace-nowrap ${
            mode === 'editor'
              ? 'bg-[#b78532] border-[#f3d27a] text-[#17110b]'
              : 'bg-[#17120e] border-[#6b5336] text-[#eadbc0] hover:bg-[#2a2018]'
          }`}
          aria-label={mode === 'action' ? 'Switch to Editor Mode' : 'Switch to Action Mode'}
        >
          {mode === 'action' ? 'Action Mode' : 'Editor Mode'}
        </button>

        <span
          className="text-xs font-mono font-medium text-[#cbb893] tabular-nums"
          aria-label="Match time"
        >
          {formatClock(elapsedSec)}
        </span>
      </div>

      {/* Right: Utility Square Icon Buttons */}
      <div className="flex items-center gap-1.5 shrink-0">
        <button
          type="button"
          tabIndex={-1}
          onClick={(e) => {
            e.currentTarget.blur();
            onToggleMode();
          }}
          className="md:hidden px-2 py-1 text-xs font-semibold rounded-sm border border-[#6b5336] bg-[#17120e] text-[#eadbc0] whitespace-nowrap cursor-pointer"
          aria-label={mode === 'action' ? 'Switch to Editor Mode' : 'Switch to Action Mode'}
        >
          {mode === 'action' ? 'Editor' : 'Play'}
        </button>

        <button
          type="button"
          tabIndex={-1}
          onClick={(e) => {
            e.currentTarget.blur();
            onToggleFlowField();
          }}
          title="Toggle Flow Field Overlay [F4]"
          aria-label="Toggle Flow Field Overlay"
          aria-pressed={showFlowField}
          className={`w-8 h-8 flex items-center justify-center rounded-sm border transition-colors cursor-pointer ${
            showFlowField
              ? 'bg-[#b78532] border-[#f3d27a] text-[#16100a]'
              : 'bg-[#17120e] border-[#5b462e] text-[#e5d5b7] hover:bg-[#2c2219]'
          }`}
        >
          <FlowFieldIcon className="w-4 h-4" />
        </button>

        <button
          type="button"
          tabIndex={-1}
          onClick={(e) => {
            e.currentTarget.blur();
            onToggleMute();
          }}
          title={muted ? 'Unmute Sound [M]' : 'Mute Sound [M]'}
          aria-label={muted ? 'Unmute Sound' : 'Mute Sound'}
          aria-pressed={muted}
          className="w-8 h-8 flex items-center justify-center rounded-sm border border-[#5b462e] bg-[#17120e] hover:bg-[#2c2219] text-[#e5d5b7] transition-colors cursor-pointer"
        >
          <SoundIcon muted={muted} className="w-4 h-4" />
        </button>

        <button
          type="button"
          tabIndex={-1}
          onClick={(e) => {
            e.currentTarget.blur();
            onPause();
          }}
          title="Pause Game [P / Esc]"
          aria-label="Pause Game"
          className="w-8 h-8 flex items-center justify-center rounded-sm border border-[#5b462e] bg-[#17120e] hover:bg-[#2c2219] text-[#e5d5b7] transition-colors cursor-pointer"
        >
          <PauseIcon className="w-4 h-4" />
        </button>

        <button
          type="button"
          tabIndex={-1}
          onClick={(e) => {
            e.currentTarget.blur();
            onRestart();
          }}
          title="Restart Match [R]"
          aria-label="Restart Match"
          className="w-8 h-8 flex items-center justify-center rounded-sm border border-[#5b462e] bg-[#17120e] hover:bg-[#2c2219] text-[#e5d5b7] transition-colors cursor-pointer"
        >
          <RestartIcon className="w-4 h-4" />
        </button>
      </div>
    </div>
  );
};
