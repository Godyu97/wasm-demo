import { Quaternion, Vector3 } from "three";

export const RIDERS = 8,
  STRIDE = 32,
  HEADER = 8,
  BOX_START = HEADER + RIDERS * STRIDE;

export const Field = {
  X: 0,
  Y: 1,
  Z: 2,
  Qx: 3,
  Qy: 4,
  Qz: 5,
  Qw: 6,
  Lean: 7,
  Speed: 8,
  Distance: 9,
  Offset: 10,
  Lateral: 11,
  Slip: 12,
  Health: 13,
  Stamina: 14,
  Nitro: 15,
  Boost: 16,
  Weapon: 17,
  Side: 18,
  Phase: 19,
  Item: 20,
  Cooldown: 21,
  Crash: 22,
  Stun: 23,
  Events: 24,
  HitDirection: 25,
  Shield: 26,
  Steering: 27,
  Slide: 28,
  Lap: 29,
  Finish: 30,
  Pitch: 31,
} as const;
export type Field = number;

export const Signal = {
  Hit: 1,
  Crash: 2,
  Wall: 4,
  Strike: 8,
  Collect: 16,
  Shock: 32,
  Repair: 64,
  Oil: 128,
  Swing: 256,
  Boost: 512,
  BumpLeft: 1024,
  BumpRight: 2048,
  Gate: 4096,
  Draft: 8192,
  Pass: 16384,
  Launch: 32768,
  Apex: 65536,
  DriftBoost: 131072,
  Shift: 262144,
  LandBoost: 524288,
  NearMiss: 1048576,
  Clash: 2097152,
  KoBounty: 4194304,
} as const;
export type Signal = number;

export const Control = {
  Left: 1,
  Right: 2,
  Gas: 4,
  Brake: 8,
  Nitro: 16,
  StrikeLeft: 32,
  StrikeRight: 64,
  Switch: 128,
  Use: 256,
  Launch: 512,
} as const;
export type Control = number;

export const weapons = ["Fist", "Kick", "Chain", "Bat"];
export const items = ["Empty", "Turbo", "Oil slick", "EMP", "Repair"];
export const names = ["Rider", "Viper", "Blaze", "Nova", "Ghost", "Havoc", "Jinx", "Rook"];
export const colors = [
  "#ff2420",
  "#00aaff",
  "#ffb10b",
  "#c555ff",
  "#e5f6ff",
  "#83fa2e",
  "#ff285c",
  "#13fadb",
];
export const paint = ["#fcee0a", "#f23a38", "#00bccd", "#e3e5f7", "#ac51fe", "#485363", "#ff9c29"];
export const neon = ["#00f0ff", "#ff2255", "#ffad25", "#ad75ff", "#acff50", "#fc42bf"];

const BANK_GAIN = [16, 12, 20, 15, 14, 13, 11];
export function bankAngle(trackId: number, curve: number) {
  const gain = BANK_GAIN[Math.min(6, Math.max(0, trackId))];
  return Math.max(-0.22, Math.min(0.22, -curve * gain));
}

export class Road {
  readonly table: Float32Array;
  readonly length: number;
  readonly width: number;
  constructor(table: Float32Array, length: number, width: number) {
    this.table = table;
    this.length = length;
    this.width = width;
  }
  get count() {
    return this.table.length / 7;
  }
  wrap(s: number) {
    return ((s % this.length) + this.length) % this.length;
  }
  delta(a: number, b: number) {
    return this.wrap(b - a + this.length * 0.5) - this.length * 0.5;
  }
  sample(s: number, axis: number) {
    const v = (this.wrap(s) * this.count) / this.length;
    const i = Math.floor(v),
      t = v - i;
    const a = this.table[i * 7 + axis],
      b = this.table[((i + 1) % this.count) * 7 + axis];
    return a + (b - a) * t;
  }
  point(s: number, x = 0, y = 0, out = new Vector3()) {
    return out.set(
      this.sample(s, 0) - x * this.sample(s, 4),
      this.sample(s, 1) + y,
      this.sample(s, 2) + x * this.sample(s, 3),
    );
  }
  bank(trackId: number, s: number) {
    return bankAngle(trackId, this.sample(s, 6));
  }
  bankedPoint(trackId: number, s: number, x = 0, y = 0, out = new Vector3()) {
    const b = this.bank(trackId, s);
    const cb = Math.cos(b),
      sb = Math.sin(b);
    return this.point(s, x * cb - y * sb, x * sb + y * cb, out);
  }
  yaw(s: number) {
    return Math.atan2(-this.sample(s, 3), -this.sample(s, 4));
  }
}

export interface RaceStats {
  laps: number[];
  gates: number;
  chain: number;
  clean: number;
  turns: number;
  passes: number;
  peak: number;
  kos: number;
  driftBoosts: number;
  nearMisses: number;
  clashes: number;
}

export interface RaceView {
  readonly road: Road;
  readonly now: Float32Array;
  readonly prev: Float32Array;
  readonly alpha: number;
  readonly solo: boolean;
  readonly trackId: number;
  readonly gates: { s: number; x: number; radius: number }[];
  readonly isOnline: boolean;
  readonly combatEnabled: boolean;
  readonly localSlot: number;
  viewSlot: number;
  readonly activeSlots: boolean[];
  readonly activeCount: number;
  readonly slotPaint: string[];
  readonly slotNeon: string[];
  readonly slotNames: string[];
  readonly slotIsBot: boolean[];
  readonly graceLeft: number;
  held: number;
  pressed: number;
  readonly turnSpeed: number;
  readonly turnDistance: number;
  readonly brakeNow: boolean;
  readonly draft: number;
  readonly chain: number;
  readonly score: number;
  readonly driftCharge: number;
  readonly driftBoosts: number;
  readonly flow: number;
  readonly flowTier: number;
  readonly nearMisses: number;
  readonly clashes: number;
  readonly nemesis: number;
  distanceTo(id: number): number;
  finishGap(id: number): string | null;
  order(): number[];
  rankOf(slot: number): number;
  axes(steer: number, gas: number, brake: number): void;
  stats(): RaceStats;
  step(dt: number, auto?: boolean, pad?: number): void;
  value(field: Field, index?: number): number;
  pose(index: number, pos: Vector3, rot: Quaternion): void;
}
