import React from 'react';
import type { GamePhase, MatchStats } from '../engine/types';
import { OpenageCrownEmblem } from './Icons';

interface StatusModalProps {
  phase: Exclude<GamePhase, 'title' | 'playing'>;
  stats: MatchStats;
  onResume: () => void;
  onRestart: () => void;
  onReturnTitle: () => void;
}

function formatDuration(sec: number): string {
  const m = Math.floor(sec / 60);
  const s = Math.floor(sec % 60);
  return `${m}m ${String(s).padStart(2, '0')}s`;
}

export const StatusModal: React.FC<StatusModalProps> = ({
  phase,
  stats,
  onResume,
  onRestart,
  onReturnTitle,
}) => {
  const title =
    phase === 'paused'
      ? 'Game Paused'
      : phase === 'victory'
        ? 'Victory Achieved'
        : 'Settlement Fallen';

  const subtitle =
    phase === 'paused'
      ? 'Simulation frozen. Resume command or restart the valley skirmish.'
      : phase === 'victory'
        ? 'The Crimson stronghold has been defeated and the valley is yours.'
        : 'Your Town Center and forces have been overwhelmed.';

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label={title}
      className="fixed inset-0 z-30 flex items-center justify-center bg-black/70 px-4"
    >
      <div className="wood-frame border-2 rounded max-w-md w-full p-6 text-[#f2e8d5] space-y-5">
        <div className="flex items-center gap-3.5">
          <OpenageCrownEmblem className="w-11 h-11 shrink-0" />
          <div>
            <h2
              className="text-2xl font-bold text-[#f6e7c8]"
              style={{ fontFamily: 'var(--font-display)' }}
            >
              {title}
            </h2>
            <p className="text-xs text-[#cbb893] mt-0.5">{subtitle}</p>
          </div>
        </div>

        {/* Tabular Match Stats */}
        <div className="grid grid-cols-3 gap-2.5">
          <div className="bg-[#14100c] border border-[#56422c] rounded-sm p-3 text-center">
            <div className="text-[11px] text-[#b8a27a]">Duration</div>
            <div className="text-base font-mono font-semibold text-[#f5ead4] tabular-nums mt-0.5">
              {formatDuration(stats.elapsedSec)}
            </div>
          </div>
          <div className="bg-[#14100c] border border-[#56422c] rounded-sm p-3 text-center">
            <div className="text-[11px] text-[#b8a27a]">Gathered</div>
            <div className="text-base font-mono font-semibold text-[#f5ead4] tabular-nums mt-0.5">
              {Math.round(stats.resourcesGathered)}
            </div>
          </div>
          <div className="bg-[#14100c] border border-[#56422c] rounded-sm p-3 text-center">
            <div className="text-[11px] text-[#b8a27a]">Defeated</div>
            <div className="text-base font-mono font-semibold text-[#f5ead4] tabular-nums mt-0.5">
              {stats.enemiesDefeated}
            </div>
          </div>
        </div>

        {/* Actions */}
        <div className="flex flex-wrap items-center justify-end gap-2.5 pt-1">
          <button
            type="button"
            onClick={onReturnTitle}
            className="px-4 py-2 rounded-sm border border-[#6b5336] bg-[#1a140f] hover:bg-[#2a2018] text-xs font-semibold text-[#e6d7bb] cursor-pointer"
          >
            Title Screen
          </button>

          {phase === 'paused' ? (
            <>
              <button
                type="button"
                onClick={onRestart}
                className="px-4 py-2 rounded-sm border border-[#6b5336] bg-[#241c15] hover:bg-[#34281e] text-xs font-semibold text-[#f2e8d5] cursor-pointer"
              >
                Restart
              </button>
              <button
                type="button"
                onClick={onResume}
                className="px-5 py-2 rounded-sm border border-[#e7c174] bg-[#c59036] hover:bg-[#d6a042] text-xs font-bold text-[#17110b] cursor-pointer"
              >
                Resume
              </button>
            </>
          ) : (
            <button
              type="button"
              data-start="true"
              onClick={onRestart}
              className="px-6 py-2 rounded-sm border border-[#e7c174] bg-[#c59036] hover:bg-[#d6a042] text-xs font-bold text-[#17110b] cursor-pointer"
            >
              Play Again
            </button>
          )}
        </div>
      </div>
    </div>
  );
};
