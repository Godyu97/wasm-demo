import assert from "node:assert/strict";
import { test } from "node:test";
import {
  cups,
  cupRoutes,
  worldTourRoutes,
  routes,
  standings,
  readProfile,
  readTrace,
  reference,
  medalIndex,
} from "../apps/web/src/game/progress.ts";

test("Cup progress survives reload and ties use the last round's actual order", () => {
  const rounds = [
    [0, 1, 2, 3, 4, 5, 6, 7],
    [1, 0, 2, 3, 4, 5, 6, 7],
  ];
  const saved = JSON.stringify({ rounds, cupLevel: 2, laps: 3, zh: true, tune: 1, trial: [52, 0, 0] });
  const p = readProfile(saved, false, false);
  assert.equal(p.zh, true);
  assert.equal(p.cupLevel, 2);
  assert.equal(p.tune, 1);
  assert.equal(p.laps, 3);
  assert.deepEqual(p.trial, [52, 0, 0, 0, 0, 0, 0]);
  assert.equal(routes.length, 7);
  assert.deepEqual(cupRoutes, routes.slice(0, 3));
  assert.deepEqual(standings(p.rounds).slice(0, 2), [
    { id: 1, total: 27, last: 0 },
    { id: 0, total: 27, last: 1 },
  ]);
  assert.equal(standings([...rounds, rounds[0]])[0].total, 42);
});

test("A broken cup save is isolated from valid preferences and records", () => {
  const defaults = readProfile(null, true, true);
  assert.deepEqual(readProfile("{", true, true), defaults);
  const save = {
    rounds: [[1, 1, 2, 3, 4, 5, 6, 7]],
    zh: false,
    laps: 0,
    level: 5,
    medal: -1,
    single: [55, 0, 0],
  };
  const p = readProfile(JSON.stringify(save), true, true);
  assert.deepEqual(p, { ...defaults, zh: false, single: [55, 0, 0, 0, 0, 0, 0] });
});

test("World records and touch preferences recover independently", () => {
  const p = readProfile(
    JSON.stringify({
      trial: [53, 63, 67, -1, "bad", 65, 58],
      mirror: true,
      sensitivity: 2,
    }),
    false,
    true,
  );
  assert.deepEqual(p.trial, [53, 63, 67, 0, 0, 65, 58]);
  assert.equal(p.auto, true);
  assert.equal(p.mirror, true);
  assert.equal(p.sensitivity, 2);
  assert.equal(readProfile('{"sensitivity":-1}', false, true).sensitivity, 1);
});

test("Ghost playback interpolates both elapsed time and distance, even after a stop", () => {
  const samples = [
    [0, 0, 0, 0, 0],
    [80, 100, 10, 130, 0],
    [140, 100, 10, 0, 0],
    [200, 300, -10, 80, 30],
  ];
  const rows = readTrace(JSON.stringify(samples), 0.2, 3);
  assert.equal(reference(rows, 0, 40)(1), 50);
  assert.equal(reference(rows, 1, 200)(0), 170);
  assert.equal(reference(rows, 0, 170)(2), 0);
  assert.equal(reference(rows, 0, 300)(4), 30);
  assert.equal(reference(rows, 0, -1)(1), 0);
  assert.deepEqual(readTrace(JSON.stringify(samples), 0.2, 100), []);
  assert.deepEqual(readTrace(JSON.stringify(samples), 0.3, 3), []);
  samples[2][0] = 40;
  assert.deepEqual(readTrace(JSON.stringify(samples), 0.2, 3), []);
});

test("Time trial medals use the chosen circuit and include exact thresholds", () => {
  assert.equal(medalIndex(0, 0), -1);
  assert.equal(medalIndex(1, 42), 0);
  assert.equal(medalIndex(1, 42.01), 1);
  assert.equal(medalIndex(2, 64), 2);
  assert.equal(medalIndex(0, 49), -1);
  for (const [id, route] of routes.entries()) {
    route.medals.forEach((seconds, rank) => assert.equal(medalIndex(id, seconds), rank));
    assert.equal(medalIndex(id, route.medals[2] + 0.01), -1);
  }
});

test("World Tour Cup covers tracks 3..6 with persistent standings isolated from Neon Cup", () => {
  assert.equal(cups.length, 2);
  assert.deepEqual(cups[0].tracks, [0, 1, 2]);
  assert.deepEqual(cups[1].tracks, [3, 4, 5, 6]);
  assert.deepEqual(worldTourRoutes, routes.slice(3, 7));

  const neonRounds = [[0, 1, 2, 3, 4, 5, 6, 7]];
  const worldRounds = [
    [2, 0, 1, 3, 4, 5, 6, 7],
    [0, 2, 1, 3, 4, 5, 6, 7],
    [0, 1, 2, 3, 4, 5, 6, 7],
  ];
  const saved = JSON.stringify({
    cup: 1,
    worldCupLevel: 2,
    worldMedal: 1,
    rounds: neonRounds,
    worldRounds,
  });
  const p = readProfile(saved, true, false);
  assert.equal(p.cup, 1);
  assert.equal(p.worldCupLevel, 2);
  assert.equal(p.worldMedal, 1);
  assert.deepEqual(p.rounds, neonRounds);
  assert.deepEqual(p.worldRounds, worldRounds);
  assert.deepEqual(standings(p.worldRounds).slice(0, 3), [
    { id: 0, total: 42, last: 0 },
    { id: 2, total: 37, last: 2 },
    { id: 1, total: 32, last: 1 },
  ]);

  // A 5-round or malformed worldRounds save is rejected without losing valid Neon Cup state.
  const bad = readProfile(
    JSON.stringify({
      cup: 2,
      worldCupLevel: 9,
      worldMedal: -2,
      rounds: neonRounds,
      worldRounds: [...worldRounds, worldRounds[0], worldRounds[1]],
    }),
    false,
    false,
  );
  assert.equal(bad.cup, 0);
  assert.equal(bad.worldCupLevel, 0);
  assert.equal(bad.worldMedal, 0);
  assert.deepEqual(bad.rounds, neonRounds);
  assert.deepEqual(bad.worldRounds, []);
});
