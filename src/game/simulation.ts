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
  Gate = 4096,
  Draft = 8192,
  Pass = 16384,
  Launch = 32768,
  Apex = 65536,
  DriftBoost = 131072,
  Shift = 262144,
  LandBoost = 524288,
  NearMiss = 1048576,
  Clash = 2097152,
  KoBounty = 4194304,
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
  Launch = 512,
}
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

const BANK_GAIN = [16, 12, 20, 15, 14, 13, 11];
export function bankAngle(trackId: number, curve: number) {
  const gain = BANK_GAIN[Math.min(6, Math.max(0, trackId))];
  return Math.max(-0.22, Math.min(0.22, -curve * gain));
}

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
  solo = false;
  trackId = 0;
  gates: { s: number; x: number; radius: number }[] = [];
  get turnSpeed() {
    return this.race.turn_speed();
  }
  get turnDistance() {
    return this.race.turn_distance();
  }
  get brakeNow() {
    return this.race.brake_now();
  }
  get draft() {
    return this.race.draft();
  }
  get chain() {
    return this.race.chain();
  }
  get score() {
    return this.race.gates();
  }
  get driftCharge() {
    return this.race.drift_charge();
  }
  get driftBoosts() {
    return this.race.drift_boosts();
  }
  get flow() {
    return this.race.flow();
  }
  get flowTier() {
    return this.race.flow_tier();
  }
  get nearMisses() {
    return this.race.near_misses();
  }
  get clashes() {
    return this.race.clashes();
  }
  get nemesis() {
    return this.race.nemesis();
  }
  distanceTo(id: number) {
    return this.now[HEADER + id * STRIDE + Field.Distance] - this.now[HEADER + Field.Distance];
  }
  finishGap(id: number) {
    const finish = this.now[HEADER + id * STRIDE + Field.Finish];
    return finish ? (finish - this.now[4]).toFixed(3) + " s" : null;
  }
  order() {
    const read = (id: number, f: Field) => this.now[HEADER + id * STRIDE + f];
    return names
      .map((_, i) => i)
      .sort(
        (a, b) =>
          (read(a, Field.Finish) || Infinity) - (read(b, Field.Finish) || Infinity) ||
          read(b, Field.Distance) - read(a, Field.Distance),
      );
  }
  axes(steer: number, gas: number, brake: number) {
    this.race.axes(steer, gas, brake);
  }
  configure(track: number, weapon: number, level = 0, laps = 1, solo = false, tune = 0) {
    this.trackId = track;
    this.race.configure(track, weapon);
    this.solo = solo;
    this.race.setup(tune);
    this.race.contest(level, laps, solo);
    this.gates = Array.from({ length: this.race.gate_count() }, (_, i) => ({
      s: this.race.gate_distance(i),
      x: this.race.gate_offset(i),
      radius: this.race.gate_radius(),
    }));
    this.views = this.buffers();
    this.held = this.pressed = 0;
    this.step(0);
    this.road = this.track();
  }
  stats() {
    return {
      laps: Array.from({ length: this.now[3] }, (_, i) => this.race.lap_time(i)),
      gates: this.score,
      chain: this.race.longest_chain(),
      clean: this.race.clean_turns(),
      turns: this.race.turn_count() * this.now[3],
      passes: this.race.draft_passes(),
      peak: this.race.top_speed() * 3.6,
      kos: this.race.knockdowns(),
      driftBoosts: this.driftBoosts,
      nearMisses: this.nearMisses,
      clashes: this.clashes,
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
  step(dt: number, auto = false, pad = 0) {
    this.alpha = this.race.advance(dt, this.held | pad | (auto ? Control.Gas : 0), this.pressed);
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
