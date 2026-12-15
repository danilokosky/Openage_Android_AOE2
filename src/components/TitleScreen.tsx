import React from 'react';
import type { Difficulty } from '../engine/types';
import { OpenageCrownEmblem } from './Icons';

interface TitleScreenProps {
  difficulty: Difficulty;
  seed: number;
  onDifficultyChange: (d: Difficulty) => void;
  onSeedChange: (seed: number) => void;
  onStartSkirmish: () => void;
  onStartEditor: () => void;
}

const PRESET_SEEDS = [
  { seed: 1453, label: 'River Fords' },
  { seed: 1066, label: 'Highland Pass' },
  { seed: 1215, label: 'Timber Basin' },
];

export const TitleScreen: React.FC<TitleScreenProps> = ({
  difficulty,
  seed,
  onDifficultyChange,
  onSeedChange,
  onStartSkirmish,
  onStartEditor,
}) => {
  return (
    <div className="fixed inset-0 z-20 pointer-events-none flex flex-col justify-between">
      {/* Left-third calm dark vignette scrim so the live panning isometric world remains clear on the right */}
      <div
        className="absolute inset-0 pointer-events-none"
        style={{
          background:
            'linear-gradient(90deg, rgba(16, 12, 9, 0.94) 0%, rgba(18, 14, 10, 0.82) 34%, rgba(18, 14, 10, 0.18) 64%, rgba(16, 12, 9, 0.08) 100%)',
        }}
      />

      <div className="relative z-10 flex-1 flex items-center px-8 sm:px-14 lg:px-20">
        <div className="pointer-events-auto max-w-md w-full space-y-7">
          {/* Custom SVG Crest + Display Wordmark Lockup */}
          <div className="flex items-center gap-4">
            <OpenageCrownEmblem className="w-16 h-16 shrink-0 drop-shadow-lg" />
            <div>
              <h1
                className="text-4xl sm:text-5xl font-bold tracking-wide text-[#f6e7c8] leading-none"
                style={{ fontFamily: 'var(--font-display)' }}
              >
                openage
              </h1>
              <p className="mt-1.5 text-sm text-[#cbb893] tracking-wide">
                Isometric Genie-Engine RTS Sandbox
              </p>
            </div>
          </div>

          {/* Match Configuration: Difficulty & Map Seed */}
          <div className="space-y-4 pt-1">
            <div>
              <div className="text-xs font-semibold text-[#b8a27a] mb-2">
                Skirmish Difficulty
              </div>
              <div className="inline-flex rounded border border-[#6b5336] bg-[#1a140f] p-1 gap-1">
                {(['standard', 'hard'] as const).map((lvl) => (
                  <button
                    key={lvl}
                    type="button"
                    onClick={() => onDifficultyChange(lvl)}
                    className={`px-4 py-1.5 text-xs font-semibold rounded-sm transition-colors cursor-pointer whitespace-nowrap ${
                      difficulty === lvl
                        ? 'bg-[#b78532] text-[#17110b]'
                        : 'text-[#d9c7a3] hover:bg-[#2a2119]'
                    }`}
                  >
                    {lvl === 'standard' ? 'Standard' : 'Hard'}
                  </button>
                ))}
              </div>
            </div>

            <div>
              <div className="text-xs font-semibold text-[#b8a27a] mb-2">
                Valley Map
              </div>
              <div className="inline-flex flex-wrap rounded border border-[#6b5336] bg-[#1a140f] p-1 gap-1">
                {PRESET_SEEDS.map((item) => (
                  <button
                    key={item.seed}
                    type="button"
                    onClick={() => onSeedChange(item.seed)}
                    className={`px-3 py-1.5 text-xs font-medium rounded-sm transition-colors cursor-pointer whitespace-nowrap ${
                      seed === item.seed
                        ? 'bg-[#b78532] text-[#17110b] font-semibold'
                        : 'text-[#d9c7a3] hover:bg-[#2a2119]'
                    }`}
                  >
                    {item.label}
                  </button>
                ))}
              </div>
            </div>
          </div>

          {/* Primary & Secondary CTAs */}
          <div className="flex flex-wrap items-center gap-3 pt-2">
            <button
              type="button"
              data-start="true"
              onClick={onStartSkirmish}
              className="px-7 py-3 rounded border border-[#e7c174] bg-[#c59036] hover:bg-[#d6a042] active:translate-y-[1px] text-[#16100a] font-bold text-sm tracking-wide transition-colors cursor-pointer shadow-lg whitespace-nowrap focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#f3d27a]"
            >
              Play Skirmish
            </button>
            <button
              type="button"
              onClick={onStartEditor}
              className="px-5 py-3 rounded border border-[#6b5336] bg-[#211a14] hover:bg-[#2e241c] text-[#ecdcc0] font-semibold text-sm transition-colors cursor-pointer whitespace-nowrap focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#f3d27a]"
            >
              Map Editor
            </button>
          </div>
        </div>
      </div>

      {/* Flat borderless bottom control hint */}
      <div className="relative z-10 px-8 sm:px-14 lg:px-20 pb-5 text-xs text-[#cbb893]/90 hud-text-shadow">
        Left-Click / Drag Select · Right-Click Move, Gather &amp; Attack · WASD / Arrows Pan · Scroll Zoom · F4 Flow Field · Esc Pause
      </div>
    </div>
  );
};
