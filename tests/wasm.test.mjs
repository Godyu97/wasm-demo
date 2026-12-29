import { readFileSync } from "node:fs";
import { test } from "node:test";
import assert from "node:assert/strict";
import { initSync, Race } from "../apps/web/src/generated/engine/rust_engine.js";

const bytes = readFileSync(new URL("../apps/web/src/generated/engine/rust_engine_bg.wasm", import.meta.url));
const { memory } = initSync({ module: bytes });
const HEADER = 8,
  RIDERS = 8,
  STRIDE = 32;

test("The web bindings alternate two stable, packed frame views", () => {
  const race = new Race();
  try {
    const length = race.state_size();
    const pointer = race.state_ptr();
    const views = [0, 1].map((i) => new Float32Array(memory.buffer, pointer + i * length * 4, length));
    const start = race.current();
    const initial = views[start];
    const track = new Float32Array(memory.buffer, race.track_ptr(), race.track_count() * 7);
    assert.equal(length, HEADER + STRIDE * RIDERS + initial[5] * 4 + RIDERS * 3);
    assert.equal(initial[0], 0);
    assert.equal(initial[1], 8);
    assert.equal(initial[3], 3);
    assert.deepEqual([...initial.slice(8, 11)], [...track.slice(0, 3)]);
    assert.equal(initial[HEADER + 13], 100);
    race.grid_weapon();
    assert.equal(initial[HEADER + 17], 1);
    assert.equal(initial[0], 0);
    assert.equal(race.advance(1 / 240, 4, 0), 0.5);
    assert.equal(race.current(), start);
    assert.equal(race.advance(1 / 240, 4, 0), 0);
    assert.notEqual(race.current(), start);
    assert.ok(views[race.current()][HEADER + 9] > 0);
    assert.equal(initial[HEADER + 9], 0);
    race.advance(1 / 120, 4, 0);
    assert.equal(race.current(), start);
    assert.ok(initial[HEADER + 9] > 0);
    for (let i = 0; i < 500; i++) race.advance(1 / 60, 4 | 16, 0);
    assert.equal(race.state_ptr(), pointer);
    assert.equal(memory.buffer, initial.buffer);
    assert.ok(initial.every(Number.isFinite));
    assert.ok(initial[HEADER + 15] < 100);
    for (let i = 0; i < RIDERS; i++) {
      const q = HEADER + i * STRIDE + 3;
      assert.ok(Math.abs(Math.hypot(...initial.slice(q, q + 4)) - 1) < 1e-5);
    }
    race.reset();
    assert.deepEqual(views[0], views[1]);
    assert.equal(initial[0], 0);
  } finally {
    race.free();
  }
});

test("A replay with steering and nitro can beat the seven rivals", () => {
  const race = new Race();
  try {
    const stride = race.state_size();
    const buffers = [0, 1].map(
      (i) => new Float32Array(memory.buffer, race.state_ptr() + i * stride * 4, stride),
    );
    let view = buffers[race.current()];
    for (let i = 0; i < 12000 && !view[4]; i++) {
      const offset = view[HEADER + 10];
      const steer = offset > 1 ? 1 : offset < -1 ? 2 : 0;
      const boost = view[HEADER + 15] > 50 ? 16 : 0;
      race.advance(1 / 60, 4 | 64 | steer | boost, 256);
      view = buffers[race.current()];
    }
    assert.ok(view[4] > 0, "Race never finished");
    assert.equal(view[HEADER + 29], 3);
    assert.equal(view[1], 1);
    const finishTime = view[4];
    race.advance(0.2, 4, 0);
    assert.equal(buffers[race.current()][4], finishTime);
  } finally {
    race.free();
  }
});

test("Configured races retain their layout, finish all circuits and reset telemetry", () => {
  const race = new Race();
  try {
    const lengths = [2567.66, 3200, 3800, 3450, 3050, 4100, 3650];
    for (const id of [...lengths.keys(), 0]) {
      race.configure(id, 3);
      assert.equal(race.state_size(), 432);
      assert.equal(race.track_count(), 1536);
      const read = () =>
        new Float32Array(memory.buffer, race.state_ptr() + race.current() * 432 * 4, 432);
      const table = new Float32Array(memory.buffer, race.track_ptr(), 1536 * 7);
      assert.ok(table.every(Number.isFinite));
      let state = read();
      assert.ok(Math.abs(state[2] - lengths[id]) < 0.1);
      assert.equal(state[HEADER + 17], 3);
      for (let i = 0; i < 20000 && !state[4]; i++) {
        const x = state[HEADER + 10];
        race.advance(1 / 60, 4 | 16 | (x > 1 ? 1 : x < -1 ? 2 : 0), 0);
        state = read();
      }
      assert.ok(state[4] > 0);
      assert.ok(Math.abs(state[4] - race.lap_time(0) - race.lap_time(1) - race.lap_time(2)) < 0.001);
      assert.ok(race.top_speed() > 36);
      race.reset();
      assert.equal(race.lap_time(0), 0);
      assert.equal(race.knockdowns(), 0);
      assert.equal(read()[HEADER + 17], 3);
    }
  } finally {
    race.free();
  }
});

test("All world routes have reachable gates and count clean corners during a full lap", () => {
  const race = new Race();
  try {
    for (const id of [3, 4, 5, 6]) {
      race.configure(id, 0);
      race.contest(0, 1, true);
      const count = race.track_count();
      const track = new Float32Array(memory.buffer, race.track_ptr(), count * 7);
      const frames = [0, 1].map(
        (i) =>
          new Float32Array(
            memory.buffer,
            race.state_ptr() + i * race.state_size() * 4,
            race.state_size(),
          ),
      );
      let state = frames[race.current()],
        gate = 0,
        clean = 0;
      const firstTurn = race.turn_distance();
      assert.ok(firstTurn > 0 && race.turn_speed() !== 0);
      assert.equal(race.brake_now(), false);
      assert.equal(race.gate_count(), 10);
      for (let i = 0; i < 6000 && !state[4]; i++) {
        const [speed, distance, x, vx] = state.subarray(HEADER + 8, HEADER + 12);
        const curve = track[(Math.floor(((distance + 6) * count) / state[2]) % count) * 7 + 6];
        if (gate < 10 && distance >= race.gate_distance(gate)) gate++;
        const target =
          gate < 10 && race.gate_distance(gate) - distance <= 115
            ? race.gate_offset(gate)
            : Math.max(-2, Math.min(2, curve * 175));
        race.axes((target - x) * 0.52 - vx * 0.06 + curve * speed * speed * 0.013, 1, 0);
        race.advance(1 / 60, 0, i ? 0 : 512);
        state = frames[race.current()];
        if (state[HEADER + 24] & 65536) clean++;
      }
      assert.ok(state[4] > 0);
      assert.equal(race.gates(), 10);
      assert.equal(race.turn_speed(), 0);
      assert.ok(clean > 0 && clean <= race.turn_count());
      assert.equal(race.clean_turns(), clean);
      race.reset();
      assert.equal(race.clean_turns(), 0);
      assert.equal(race.turn_distance(), firstTurn);
    }
  } finally {
    race.free();
  }
});

test("A solo run can chain gates and cannot interact with grid riders", () => {
  const race = new Race();
  try {
    race.configure(0, 2);
    race.contest(1, 3, true);
    race.setup(1);
    const views = [0, 1].map(
      (i) =>
        new Float32Array(memory.buffer, race.state_ptr() + i * race.state_size() * 4, race.state_size()),
    );
    let s = views[race.current()];
    assert.equal(s[1], 1);
    assert.equal(s[3], 1);
    assert.equal(s[HEADER + 8], 0);
    assert.equal(race.gate_count(), 10);
    assert.equal(race.gate_radius().toFixed(1), "1.8");
    const rivalS = s[HEADER + STRIDE + 9];
    race.advance(1 / 60, 4, 512);
    assert.ok(views[race.current()][HEADER + 24] & 32768);
    let gate = 0,
      hits = 0;
    for (let i = 0; i < 6000 && !s[4]; i++) {
      s = views[race.current()];
      if (gate < race.gate_count() && s[HEADER + 9] >= race.gate_distance(gate)) gate++;
      const offset = race.gate_offset(gate) - s[HEADER + 10];
      race.axes(offset * 0.5 - s[HEADER + 11] * 0.08, 1, 0);
      race.advance(1 / 60, 32 | 64, 256);
      if (views[race.current()][HEADER + 24] & 4096) hits++;
    }
    assert.ok(s[4] > 0);
    assert.equal(s[HEADER + STRIDE + 9], rivalS);
    assert.equal(s[HEADER + 14], 100);
    assert.equal(s[HEADER + 20], 0);
    assert.equal(race.draft_passes(), 0);
    assert.equal(hits, race.gates());
    assert.ok(hits >= 6);
    assert.ok(race.longest_chain() >= 3);
    race.reset();
    assert.equal(race.gates(), 0);
    assert.equal(race.chain(), 0);
  } finally {
    race.free();
  }
});

test("A standing-start cup race stops after exactly two laps on every route", () => {
  const race = new Race();
  try {
    for (let id = 0; id < 3; id++) {
      race.configure(id, 3);
      race.contest(id, 2, false);
      race.setup(id);
      const read = () =>
        new Float32Array(
          memory.buffer,
          race.state_ptr() + race.current() * race.state_size() * 4,
          race.state_size(),
        );
      let state = read();
      assert.equal(state[3], 2);
      assert.equal(state[1], 8);
      for (let i = 0; i < 1800 && !state[4]; i++) {
        race.axes(-state[HEADER + 10] * 0.45, 1, 0);
        race.advance(0.125, 16, 256);
        state = read();
      }
      assert.ok(state[4] > 0);
      assert.ok(Math.abs(state[4] - race.lap_time(0) - race.lap_time(1)) < 0.001);
      assert.equal(race.lap_time(2), 0);
      assert.ok(state.every(Number.isFinite));
      assert.ok(state[1] >= 1 && state[1] <= RIDERS);
      assert.ok(race.gates() <= 20);
    }
  } finally {
    race.free();
  }
});

test("Drift-boost requires intentional drift, ignores passive cruise, and resets cleanly", () => {
  const race = new Race();
  try {
    // Passive W-only cruise across Track 0 must never auto-farm drift boosts.
    race.configure(0, 0);
    race.contest(0, 1, true);
    assert.equal(race.drift_charge(), 0);
    assert.equal(race.drift_boosts(), 0);
    let maxPassiveSlip = 0;
    for (let i = 0; i < 6000; i++) {
      race.advance(1 / 60, 4, 0);
      const state = new Float32Array(
        memory.buffer,
        race.state_ptr() + race.current() * race.state_size() * 4,
        race.state_size(),
      );
      maxPassiveSlip = Math.max(maxPassiveSlip, state[HEADER + 12]);
      if (state[4] > 0) break;
    }
    assert.equal(race.drift_boosts(), 0);
    assert.ok(maxPassiveSlip <= 0.25, `passive slip=${maxPassiveSlip}`);

    // Intentional brake-tap + steer drift on Track 2 charges and fires DRIFT_BOOST on release.
    race.configure(2, 0);
    race.contest(0, 1, true);
    for (let i = 0; i < 210; i++) {
      race.axes(0, 1, 0);
      race.advance(1 / 60, 0, 0);
    }
    let maxCharge = 0;
    let sawEvent = false;
    for (let i = 0; i < 120; i++) {
      const state = new Float32Array(
        memory.buffer,
        race.state_ptr() + race.current() * race.state_size() * 4,
        race.state_size(),
      );
      const brake = i < 8 ? 0.7 : 0;
      const steer = i < 75 ? (state[HEADER + 10] > 4.5 ? -0.35 : 0.75) : 0;
      race.axes(steer, 1, brake);
      race.advance(1 / 60, 0, 0);
      maxCharge = Math.max(maxCharge, race.drift_charge());
      const next = new Float32Array(
        memory.buffer,
        race.state_ptr() + race.current() * race.state_size() * 4,
        race.state_size(),
      );
      if (next[HEADER + 24] & 131072) sawEvent = true;
    }
    assert.ok(maxCharge >= 0.35, `drift charge=${maxCharge}`);
    assert.ok(sawEvent && race.drift_boosts() >= 1);
    race.reset();
    assert.equal(race.drift_charge(), 0);
    assert.equal(race.drift_boosts(), 0);
  } finally {
    race.free();
  }
});

test("Six-speed upshifts and jump landing boosts emit events within the 432-float ABI", () => {
  const race = new Race();
  try {
    assert.equal(race.state_size(), 432);
    assert.equal(race.track_count(), 1536);

    // Tune 1 (Grip) reaches 200 km/h cleanly in < 10s while emitting SHIFT (1 << 18).
    race.configure(5, 0);
    race.contest(0, 1, true);
    race.setup(1);
    let shifts = 0;
    let t200 = null;
    for (let i = 1; i <= 900; i++) {
      const cur = new Float32Array(
        memory.buffer,
        race.state_ptr() + race.current() * 432 * 4,
        432,
      );
      race.axes(-cur[HEADER + 10] * 0.25, 1, 0);
      race.advance(1 / 60, 0, 0);
      const next = new Float32Array(
        memory.buffer,
        race.state_ptr() + race.current() * 432 * 4,
        432,
      );
      if (next[HEADER + 24] & (1 << 18)) shifts++;
      if (t200 === null && next[HEADER + 8] * 3.6 >= 200) t200 = i / 60;
    }
    assert.ok(shifts >= 4, `shifts=${shifts}`);
    assert.ok(t200 !== null && t200 < 10, `grip 0-200=${t200}`);

    // Clean jump landings on Orbital Spire (2), Fuji (3), and Brooklyn (6) emit LAND_BOOST (1 << 19).
    for (const id of [2, 3, 6]) {
      race.configure(id, 0);
      race.contest(0, 1, true);
      let landBoosts = 0;
      for (let i = 0; i < 6000; i++) {
        const cur = new Float32Array(
          memory.buffer,
          race.state_ptr() + race.current() * 432 * 4,
          432,
        );
        if (cur[4] > 0) break;
        const x = cur[HEADER + 10];
        race.advance(1 / 60, 4 | 16 | (x > 1 ? 1 : x < -1 ? 2 : 0), 0);
        const next = new Float32Array(
          memory.buffer,
          race.state_ptr() + race.current() * 432 * 4,
          432,
        );
        if (next[HEADER + 24] & (1 << 19)) landBoosts++;
      }
      assert.ok(landBoosts >= 1, `track ${id} landBoosts=${landBoosts}`);
    }
  } finally {
    race.free();
  }
});

test("Phase 4 exports (flow, flow_tier, near_misses, clashes, nemesis) work and reset cleanly", () => {
  const race = new Race();
  try {
    race.configure(0, 0);
    race.contest(0, 1, false);
    assert.equal(race.state_size(), 432);
    assert.equal(race.track_count(), 1536);
    assert.equal(race.flow(), 0);
    assert.equal(race.flow_tier(), 0);
    assert.equal(race.near_misses(), 0);
    assert.equal(race.clashes(), 0);
    assert.equal(race.nemesis(), -1);

    // Launch + racing through the pack builds Flow and registers near misses.
    const count = race.track_count();
    const track = new Float32Array(memory.buffer, race.track_ptr(), count * 7);
    let peakFlow = 0;
    let peakTier = 0;
    for (let i = 0; i < 1800; i++) {
      const cur = new Float32Array(
        memory.buffer,
        race.state_ptr() + race.current() * 432 * 4,
        432,
      );
      if (cur[4] > 0) break;
      const [speed, dist, x, vx] = cur.subarray(HEADER + 8, HEADER + 12);
      const curve = track[(Math.floor(((dist + 6) * count) / cur[2]) % count) * 7 + 6];
      const target = Math.max(-2.4, Math.min(2.4, curve * 175));
      race.axes((target - x) * 0.5 - vx * 0.06 + curve * speed * speed * 0.013, 1, 0);
      race.advance(1 / 60, cur[HEADER + 15] > 45 ? 16 : 0, i === 0 ? 512 : 0);
      peakFlow = Math.max(peakFlow, race.flow());
      peakTier = Math.max(peakTier, race.flow_tier());
    }
    assert.ok(peakFlow >= 0.28, `peakFlow=${peakFlow}`);
    assert.ok(peakTier >= 1, `peakTier=${peakTier}`);
    assert.ok(race.near_misses() >= 1, `near_misses=${race.near_misses()}`);

    race.reset();
    assert.equal(race.flow(), 0);
    assert.equal(race.flow_tier(), 0);
    assert.equal(race.near_misses(), 0);
    assert.equal(race.clashes(), 0);
    assert.equal(race.nemesis(), -1);
  } finally {
    race.free();
  }
});
