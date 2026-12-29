import init, { Race } from "@/generated/engine/rust_engine";
import { Quaternion, Vector3 } from "three";
import {
  BOX_START,
  Control,
  Field,
  HEADER,
  RIDERS,
  Road,
  STRIDE,
  Signal,
  bankAngle,
  colors,
  items,
  names,
  weapons,
  type RaceStats,
  type RaceView,
} from "./types";

export {
  BOX_START,
  Control,
  Field,
  HEADER,
  RIDERS,
  Road,
  STRIDE,
  Signal,
  bankAngle,
  colors,
  items,
  names,
  weapons,
  type RaceStats,
  type RaceView,
};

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
export class Simulation implements RaceView {
  private views: Float32Array[];
  private a = new Quaternion();
  private b = new Quaternion();
  road: Road;
  now: Float32Array;
  prev: Float32Array;
  alpha = 0;
  held = 0;
  pressed = 0;
  readonly isOnline = false;
  readonly combatEnabled = true;
  readonly localSlot = 0;
  viewSlot = 0;
  readonly graceLeft = 0;
  activeSlots = Array.from({ length: RIDERS }, () => true);
  slotPaint = [...colors];
  slotNeon = [...colors];
  slotNames = [...names];
  slotIsBot = Array.from({ length: RIDERS }, (_, i) => i > 0);
  get activeCount() {
    return this.solo ? 1 : this.activeSlots.reduce((n, on) => n + (on ? 1 : 0), 0);
  }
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
    const ref = this.viewSlot;
    return this.now[HEADER + id * STRIDE + Field.Distance] - this.now[HEADER + ref * STRIDE + Field.Distance];
  }
  finishGap(id: number) {
    const finish = this.now[HEADER + id * STRIDE + Field.Finish];
    return finish ? (finish - this.now[4]).toFixed(3) + " s" : null;
  }
  rankOf(slot: number) {
    const d = this.now[HEADER + slot * STRIDE + Field.Distance];
    const f = this.now[HEADER + slot * STRIDE + Field.Finish];
    let rank = 1;
    for (let j = 0; j < RIDERS; j++) {
      if (j === slot || !this.activeSlots[j]) continue;
      const jf = this.now[HEADER + j * STRIDE + Field.Finish];
      const jd = this.now[HEADER + j * STRIDE + Field.Distance];
      if ((jf || Infinity) < (f || Infinity) || ((jf || Infinity) === (f || Infinity) && jd > d)) rank++;
    }
    return rank;
  }
  order() {
    const read = (id: number, f: Field) => this.now[HEADER + id * STRIDE + f];
    return names
      .map((_, i) => i)
      .filter((i) => this.activeSlots[i])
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
    this.activeSlots = Array.from({ length: RIDERS }, (_, i) => !solo || i === 0);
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
  value(field: Field, index = this.viewSlot) {
    const n = HEADER + index * STRIDE + field;
    return this.prev[n] + (this.now[n] - this.prev[n]) * this.alpha;
  }
  pose(index: number, pos: Vector3, rot: Quaternion) {
    pos.set(this.value(Field.X, index), this.value(Field.Y, index), this.value(Field.Z, index));
    const n = HEADER + index * STRIDE + Field.Qx;
    rot.slerpQuaternions(this.a.fromArray(this.prev, n), this.b.fromArray(this.now, n), this.alpha);
  }
}
