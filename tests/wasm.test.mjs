import { readFileSync } from "node:fs";
import { test } from "node:test";
import assert from "node:assert/strict";
import { initSync, Race } from "../src/engine/rust_engine.js";

const bytes = readFileSync(new URL("../src/engine/rust_engine_bg.wasm", import.meta.url));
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
    for (const id of [0, 1, 2, 0]) {
      race.configure(id, 3);
      assert.equal(race.state_size(), 432);
      assert.equal(race.track_count(), 1536);
      const read = () =>
        new Float32Array(memory.buffer, race.state_ptr() + race.current() * 432 * 4, 432);
      const table = new Float32Array(memory.buffer, race.track_ptr(), 1536 * 7);
      assert.ok(table.every(Number.isFinite));
      let state = read();
      assert.ok(Math.abs(state[2] - [2567.66, 3200, 3800][id]) < 0.1);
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
