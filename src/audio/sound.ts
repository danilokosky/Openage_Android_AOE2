import type { SoundEvent } from '../engine/types';

class SoundEngine {
  private ctx: AudioContext | null = null;
  muted = false;
  private lastPlayed: Record<string, number> = {};

  private ensureContext(): AudioContext | null {
    if (this.muted || typeof window === 'undefined') return null;
    if (!this.ctx) {
      const AudioCtx = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      if (!AudioCtx) return null;
      this.ctx = new AudioCtx();
    }
    if (this.ctx.state === 'suspended') {
      this.ctx.resume().catch(() => {});
    }
    return this.ctx;
  }

  private playTone(
    freq: number,
    duration: number,
    type: OscillatorType,
    volume: number,
    endFreq?: number,
    delay = 0,
  ): void {
    const ctx = this.ensureContext();
    if (!ctx) return;

    const now = ctx.currentTime + delay;
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();

    osc.type = type;
    osc.frequency.setValueAtTime(freq, now);
    if (endFreq !== undefined) {
      osc.frequency.exponentialRampToValueAtTime(Math.max(20, endFreq), now + duration);
    }

    gain.gain.setValueAtTime(0.0001, now);
    gain.gain.linearRampToValueAtTime(volume, now + 0.012);
    gain.gain.exponentialRampToValueAtTime(0.0001, now + duration);

    osc.connect(gain);
    gain.connect(ctx.destination);
    osc.start(now);
    osc.stop(now + duration + 0.02);
  }

  play(event: SoundEvent): void {
    if (this.muted) return;
    const nowMs = performance.now();
    const cooldown = event === 'gather' || event === 'hit' ? 140 : 60;
    if (nowMs - (this.lastPlayed[event] ?? 0) < cooldown) return;
    this.lastPlayed[event] = nowMs;

    const pitch = 0.94 + Math.random() * 0.12;

    switch (event) {
      case 'select':
        this.playTone(520 * pitch, 0.07, 'triangle', 0.07, 680 * pitch);
        break;
      case 'move':
        this.playTone(210 * pitch, 0.09, 'sine', 0.09, 150 * pitch);
        this.playTone(320 * pitch, 0.06, 'triangle', 0.05, 290 * pitch, 0.03);
        break;
      case 'gather':
        this.playTone(170 * pitch, 0.055, 'square', 0.03, 95 * pitch);
        break;
      case 'sword':
        this.playTone(760 * pitch, 0.08, 'sawtooth', 0.05, 240 * pitch);
        break;
      case 'bow':
        this.playTone(460 * pitch, 0.09, 'triangle', 0.045, 210 * pitch);
        break;
      case 'hit':
        this.playTone(140 * pitch, 0.07, 'sawtooth', 0.045, 70 * pitch);
        break;
      case 'build_start':
        this.playTone(260, 0.08, 'triangle', 0.08, 330);
        this.playTone(390, 0.1, 'triangle', 0.07, 440, 0.07);
        break;
      case 'build_done':
        this.playTone(392, 0.14, 'triangle', 0.08);
        this.playTone(493.88, 0.14, 'triangle', 0.08, undefined, 0.09);
        this.playTone(587.33, 0.24, 'triangle', 0.09, undefined, 0.18);
        break;
      case 'train_done':
        this.playTone(330, 0.12, 'triangle', 0.07);
        this.playTone(440, 0.18, 'triangle', 0.08, undefined, 0.08);
        break;
      case 'death':
        this.playTone(180 * pitch, 0.18, 'sawtooth', 0.06, 65);
        break;
      case 'victory':
        this.playTone(392, 0.18, 'triangle', 0.1);
        this.playTone(493.88, 0.18, 'triangle', 0.1, undefined, 0.14);
        this.playTone(587.33, 0.22, 'triangle', 0.1, undefined, 0.28);
        this.playTone(783.99, 0.45, 'triangle', 0.12, undefined, 0.44);
        break;
      case 'defeat':
        this.playTone(311.13, 0.24, 'sawtooth', 0.08);
        this.playTone(277.18, 0.24, 'sawtooth', 0.08, undefined, 0.22);
        this.playTone(233.08, 0.48, 'sawtooth', 0.09, 196, 0.44);
        break;
      case 'error':
        this.playTone(185, 0.12, 'sawtooth', 0.06, 130);
        break;
    }
  }
}

export const soundEngine = new SoundEngine();
