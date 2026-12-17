import init, { Race } from "@/engine/rust_engine";
import { Quaternion, Vector3 } from "three";

export const RIDERS = 8,
  STRIDE = 32,
  HEADER = 8,
  BOX_START = HEADER + RIDERS * STRIDE;
export const enum Field {
  X,
  Y,
  Z,
  Qx,
  Qy,
  Qz,
  Qw,
  Lean,
  Speed,
  Distance,
  Offset,
  Lateral,
  Slip,
  Health,
  Stamina,
  Nitro,
  Boost,
  Weapon,
  Side,
  Phase,
  Item,
  Cooldown,
  Crash,
  Stun,
  Events,
  HitDirection,
  Shield,
  Steering,
  Slide,
  Lap,
  Finish,
  Pitch,
}
export const enum Signal {
  Hit = 1,
  Crash = 2,
  Wall = 4,
  Strike = 8,
  Collect = 16,
  Shock = 32,
  Repair = 64,
  Oil = 128,
  Swing = 256,
  Boost = 512,
  BumpLeft = 1024,
  BumpRight = 2048,
}
export const enum Control {
  Left = 1,
  Right = 2,
  Gas = 4,
  Brake = 8,
  Nitro = 16,
  StrikeLeft = 32,
  StrikeRight = 64,
  Switch = 128,
  Use = 256,
}
export const weapons = ["Fist", "Kick", "Chain", "Bat"];
export const items = ["Empty", "Nitro", "Oil slick", "EMP", "Repair"];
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

export class Road {
  constructor(
    readonly table: Float32Array,
    readonly length: number,
    readonly width: number,
  ) {}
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
  yaw(s: number) {
    return Math.atan2(-this.sample(s, 3), -this.sample(s, 4));
  }
}

let engine: ReturnType<typeof init> | undefined;
export async function openRace() {
  engine ??= init().catch((e) => {
    engine = undefined;
    throw e;
  });
  const { memory } = await engine;
  return new Simulation(new Race(), memory);
}

// Two alternating slices of linear WASM memory. No per-frame state serialization.
export class Simulation {
  private views: Float32Array[];
  private a = new Quaternion();
  private b = new Quaternion();
  road: Road;
  now: Float32Array;
  prev: Float32Array;
  alpha = 0;
  held = 0;
  pressed = 0;
  constructor(
    private race: Race,
    private memory: WebAssembly.Memory,
  ) {
    this.views = this.buffers();
    this.now = this.views[race.current()];
    this.prev = this.views[1 - race.current()];
    this.road = this.track();
  }
  private buffers() {
    const n = this.race.state_size(),
      p = this.race.state_ptr();
    return [
      new Float32Array(this.memory.buffer, p, n),
      new Float32Array(this.memory.buffer, p + n * 4, n),
    ];
  }
  private track() {
    return new Road(
      new Float32Array(this.memory.buffer, this.race.track_ptr(), this.race.track_count() * 7),
      this.now[2],
      this.now[7],
    );
  }
  configure(track: number, weapon: number) {
    this.race.configure(track, weapon);
    this.views = this.buffers();
    this.held = this.pressed = 0;
    this.step(0);
    this.road = this.track();
  }
  stats() {
    return {
      laps: [0, 1, 2].map((i) => this.race.lap_time(i)),
      peak: this.race.top_speed() * 3.6,
      kos: this.race.knockdowns(),
    };
  }
  dispose() {
    this.race.free();
  }
  cycleWeapon() {
    this.race.grid_weapon();
  }
  reset() {
    this.race.reset();
    this.held = this.pressed = 0;
    this.step(0);
  }
  step(dt: number) {
    this.alpha = this.race.advance(dt, this.held, this.pressed);
    this.pressed = 0;
    const current = this.race.current();
    if (this.now.buffer !== this.memory.buffer) {
      this.views = this.buffers();
      this.now = this.views[current];
      this.road = this.track();
    }
    this.prev = this.views[1 - current];
    this.now = this.views[current];
  }
  value(field: Field, index = 0) {
    const n = HEADER + index * STRIDE + field;
    return this.prev[n] + (this.now[n] - this.prev[n]) * this.alpha;
  }
  pose(index: number, pos: Vector3, rot: Quaternion) {
    pos.set(this.value(Field.X, index), this.value(Field.Y, index), this.value(Field.Z, index));
    const n = HEADER + index * STRIDE + Field.Qx;
    rot.slerpQuaternions(this.a.fromArray(this.prev, n), this.b.fromArray(this.now, n), this.alpha);
  }
}
