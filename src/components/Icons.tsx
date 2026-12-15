import React from 'react';
import type { EntityKind, ResourceType } from '../engine/types';

export const OpenageCrownEmblem: React.FC<{ className?: string }> = ({ className = 'w-12 h-12' }) => (
  <svg viewBox="40 40 220 220" className={className} aria-hidden="true">
    <defs>
      <linearGradient id="oa-gold" x1="0" y1="0" x2="0" y2="1">
        <stop offset="0%" stopColor="#f3d27a" />
        <stop offset="55%" stopColor="#c89438" />
        <stop offset="100%" stopColor="#8b5e1a" />
      </linearGradient>
    </defs>
    <circle cx="150" cy="150" r="106" fill="#1b1510" stroke="url(#oa-gold)" strokeWidth="8" />
    <g fill="url(#oa-gold)">
      <rect x="136.5" y="84" width="27" height="62" rx="3" />
      <rect x="184.5" y="90" width="25" height="68" rx="3" />
      <rect x="90.5" y="90" width="25" height="68" rx="3" />
      <circle cx="150" cy="164" r="56" />
    </g>
    <path
      d="m115 170v-30s12.5-8.5 35-8.5 35 8.5 35 8.5v30c0 19.5-35 35-35 35s-35-15.5-35-35z"
      fill="#1b1510"
      stroke="#f3d27a"
      strokeWidth="4"
    />
  </svg>
);

export const ResourceIcon: React.FC<{ type: ResourceType | 'pop'; className?: string }> = ({
  type,
  className = 'w-4 h-4',
}) => {
  switch (type) {
    case 'wood':
      return (
        <svg viewBox="0 0 24 24" className={className} aria-hidden="true">
          <rect x="3" y="13" width="18" height="6" rx="2.5" fill="#9a5b2c" stroke="#2c180a" strokeWidth="1.6" />
          <rect x="5" y="7" width="14" height="6" rx="2.5" fill="#b8733d" stroke="#2c180a" strokeWidth="1.6" />
          <circle cx="6.5" cy="16" r="1.4" fill="#e5b887" />
          <circle cx="8" cy="10" r="1.3" fill="#e5b887" />
        </svg>
      );
    case 'food':
      return (
        <svg viewBox="0 0 24 24" className={className} aria-hidden="true">
          <path d="M12 4C8.5 4 5 7.5 5 12c0 4 3 7.5 7 7.5s7-3.5 7-7.5c0-4.5-3.5-8-7-8z" fill="#dc2626" stroke="#3b0a0a" strokeWidth="1.6" />
          <path d="M12 4c1-2 3-2.5 4.5-2" fill="none" stroke="#4ade80" strokeWidth="2" strokeLinecap="round" />
          <circle cx="9.5" cy="10" r="1.4" fill="#fca5a5" />
        </svg>
      );
    case 'gold':
      return (
        <svg viewBox="0 0 24 24" className={className} aria-hidden="true">
          <polygon points="5,18 9,8 15,8 19,18" fill="#eab308" stroke="#422006" strokeWidth="1.6" strokeLinejoin="round" />
          <polygon points="9,8 15,8 13.5,12 10.5,12" fill="#fef08a" />
        </svg>
      );
    case 'stone':
      return (
        <svg viewBox="0 0 24 24" className={className} aria-hidden="true">
          <polygon points="4,16 7,8 15,6 20,12 17,19 7,19" fill="#94a3b8" stroke="#1e293b" strokeWidth="1.6" strokeLinejoin="round" />
          <polygon points="7,8 15,6 13,12 6,13" fill="#cbd5e1" />
        </svg>
      );
    case 'pop':
      return (
        <svg viewBox="0 0 24 24" className={className} aria-hidden="true">
          <path d="M12 3L4 9v11h16V9l-8-6z" fill="#d4a373" stroke="#2c1a0c" strokeWidth="1.6" strokeLinejoin="round" />
          <path d="M3 10l9-7 9 7" fill="none" stroke="#b45309" strokeWidth="2.2" strokeLinecap="round" />
          <rect x="10" y="13" width="4" height="7" fill="#451a03" />
        </svg>
      );
  }
};

export const EntityIcon: React.FC<{ kind: EntityKind; className?: string }> = ({
  kind,
  className = 'w-6 h-6',
}) => {
  switch (kind) {
    case 'town_center':
      return (
        <svg viewBox="0 0 24 24" className={className} aria-hidden="true">
          <rect x="4" y="11" width="16" height="9" fill="#d6c5a7" stroke="#291d12" strokeWidth="1.5" />
          <polygon points="12,4 2,12 22,12" fill="#2563eb" stroke="#1e293b" strokeWidth="1.5" strokeLinejoin="round" />
          <rect x="10" y="14" width="4" height="6" fill="#451a03" />
        </svg>
      );
    case 'house':
      return (
        <svg viewBox="0 0 24 24" className={className} aria-hidden="true">
          <rect x="5" y="11" width="14" height="9" fill="#e2d4bc" stroke="#291d12" strokeWidth="1.5" />
          <polygon points="12,5 3,12 21,12" fill="#92400e" stroke="#291d12" strokeWidth="1.5" strokeLinejoin="round" />
          <rect x="10" y="14" width="4" height="6" fill="#5c3518" />
        </svg>
      );
    case 'mill':
      return (
        <svg viewBox="0 0 24 24" className={className} aria-hidden="true">
          <polygon points="8,20 10,8 14,8 16,20" fill="#d6c5a7" stroke="#291d12" strokeWidth="1.5" />
          <path d="M5 6l14 10M19 6L5 16" stroke="#f5e6c8" strokeWidth="2.2" strokeLinecap="round" />
          <circle cx="12" cy="11" r="2" fill="#7c2d12" />
        </svg>
      );
    case 'barracks':
      return (
        <svg viewBox="0 0 24 24" className={className} aria-hidden="true">
          <rect x="4" y="10" width="16" height="10" fill="#b5a692" stroke="#291d12" strokeWidth="1.5" />
          <polygon points="12,4 3,11 21,11" fill="#1d4ed8" stroke="#1e293b" strokeWidth="1.5" />
          <path d="M9 17l6-5M15 17l-6-5" stroke="#f8fafc" strokeWidth="1.8" strokeLinecap="round" />
        </svg>
      );
    case 'watch_tower':
      return (
        <svg viewBox="0 0 24 24" className={className} aria-hidden="true">
          <rect x="8" y="8" width="8" height="13" fill="#9ca3af" stroke="#1f2937" strokeWidth="1.5" />
          <path d="M6 8V4h3v2h2V4h2v2h2V4h3v4H6z" fill="#cbd5e1" stroke="#1f2937" strokeWidth="1.4" />
          <rect x="11" y="11" width="2" height="4" fill="#1f2937" />
        </svg>
      );
    case 'villager':
      return (
        <svg viewBox="0 0 24 24" className={className} aria-hidden="true">
          <circle cx="12" cy="7" r="3.2" fill="#f1c29b" stroke="#291d12" strokeWidth="1.4" />
          <path d="M7 20c0-4 2-7 5-7s5 3 5 7H7z" fill="#3b82f6" stroke="#1e293b" strokeWidth="1.5" />
          <path d="M16 14l4-5" stroke="#cbd5e1" strokeWidth="2" strokeLinecap="round" />
        </svg>
      );
    case 'swordsman':
      return (
        <svg viewBox="0 0 24 24" className={className} aria-hidden="true">
          <path d="M6 19l11-11" stroke="#e2e8f0" strokeWidth="2.6" strokeLinecap="round" />
          <path d="M13 6l5 5" stroke="#cbd5e1" strokeWidth="2.2" strokeLinecap="round" />
          <path d="M5 14l5 5" stroke="#d97706" strokeWidth="2.6" strokeLinecap="round" />
          <path d="M14 14l5-1v4c0 2.5-2.5 4-2.5 4S14 19.5 14 17v-3z" fill="#2563eb" stroke="#1e293b" strokeWidth="1.3" />
        </svg>
      );
    case 'archer':
      return (
        <svg viewBox="0 0 24 24" className={className} aria-hidden="true">
          <path d="M8 4c6 2 8 6 8 8s-2 6-8 8" fill="none" stroke="#b45309" strokeWidth="2.4" strokeLinecap="round" />
          <line x1="8" y1="4" x2="8" y2="20" stroke="#e5e7eb" strokeWidth="1.2" />
          <line x1="5" y1="12" x2="20" y2="12" stroke="#fef3c7" strokeWidth="1.8" />
          <polygon points="21,12 17,9.5 17,14.5" fill="#f59e0b" />
        </svg>
      );
    case 'cavalry':
      return (
        <svg viewBox="0 0 24 24" className={className} aria-hidden="true">
          <path d="M6 19v-6c0-3 3-6 7-7l4 2-2 4 3 3-2 4H6z" fill="#854d0e" stroke="#291d12" strokeWidth="1.5" strokeLinejoin="round" />
          <circle cx="13" cy="8.5" r="1" fill="#fef3c7" />
        </svg>
      );
    case 'tree':
      return (
        <svg viewBox="0 0 24 24" className={className} aria-hidden="true">
          <rect x="10.5" y="16" width="3" height="5" fill="#78350f" />
          <polygon points="12,3 5,14 19,14" fill="#2e6b34" stroke="#143318" strokeWidth="1.4" strokeLinejoin="round" />
          <polygon points="12,8 4,18 20,18" fill="#235728" stroke="#143318" strokeWidth="1.4" strokeLinejoin="round" />
        </svg>
      );
    case 'berry_bush':
      return <ResourceIcon type="food" className={className} />;
    case 'gold_mine':
      return <ResourceIcon type="gold" className={className} />;
    case 'stone_quarry':
      return <ResourceIcon type="stone" className={className} />;
  }
};

export const FlowFieldIcon: React.FC<{ className?: string }> = ({ className = 'w-4 h-4' }) => (
  <svg viewBox="0 0 24 24" className={className} fill="none" stroke="currentColor" strokeWidth="2" aria-hidden="true">
    <path d="M4 12h12m0 0l-4-4m4 4l-4 4" strokeLinecap="round" strokeLinejoin="round" />
    <path d="M4 6h7M4 18h9" strokeLinecap="round" opacity="0.65" />
  </svg>
);

export const SoundIcon: React.FC<{ muted: boolean; className?: string }> = ({
  muted,
  className = 'w-4 h-4',
}) => (
  <svg viewBox="0 0 24 24" className={className} fill="none" stroke="currentColor" strokeWidth="2" aria-hidden="true">
    <polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5" fill="currentColor" opacity="0.25" />
    <polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5" strokeLinejoin="round" />
    {muted ? (
      <path d="M22 9l-6 6M16 9l6 6" strokeLinecap="round" />
    ) : (
      <path d="M15.5 8.5a5 5 0 010 7M19 5a9 9 0 010 14" strokeLinecap="round" />
    )}
  </svg>
);

export const PauseIcon: React.FC<{ className?: string }> = ({ className = 'w-4 h-4' }) => (
  <svg viewBox="0 0 24 24" className={className} fill="currentColor" aria-hidden="true">
    <rect x="6" y="4" width="4" height="16" rx="1" />
    <rect x="14" y="4" width="4" height="16" rx="1" />
  </svg>
);

export const RestartIcon: React.FC<{ className?: string }> = ({ className = 'w-4 h-4' }) => (
  <svg viewBox="0 0 24 24" className={className} fill="none" stroke="currentColor" strokeWidth="2" aria-hidden="true">
    <path d="M3 12a9 9 0 103-6.7L3 8" strokeLinecap="round" strokeLinejoin="round" />
    <path d="M3 3v5h5" strokeLinecap="round" strokeLinejoin="round" />
  </svg>
);
