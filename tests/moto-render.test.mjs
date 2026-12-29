import assert from "node:assert/strict";
import { test } from "node:test";
import { BufferAttribute, InstancedMesh, Color } from "three";
import { uploadInstances, uploadSpan } from "../apps/web/src/game/render/uploads.ts";
import { RaceResolution } from "../apps/web/src/game/render/resolution.ts";

test("skids upload exactly the occupied quads, including a ring wrap and reset", () => {
  let total = 0;
  for (const width of [3, 4, 1]) {
    const attribute = new BufferAttribute(new Float32Array(512 * 4 * width), width);
    uploadSpan(attribute, 0, 0);
    assert.equal(attribute.version, 0);
    uploadSpan(attribute, 511 * 4, 12);
    assert.deepEqual(attribute.updateRanges, [
      { start: 511 * 4 * width, count: 4 * width },
      { start: 0, count: 8 * width },
    ]);
    for (const { count } of attribute.updateRanges) total += count * 4;
    attribute.clearUpdateRanges();
    uploadSpan(attribute, 0, attribute.count);
    uploadSpan(attribute, 4, 4);
    assert.equal(attribute.updateRanges[0].count, attribute.array.length);
  }
  assert.equal(total, 3 * 128);
});

test("instance uploads follow the latest live prefix of both attributes", () => {
  const batch = new InstancedMesh(undefined, undefined, 512);
  batch.setColorAt(0, new Color());
  for (const n of [0, 11, 5, 512]) {
    batch.count = n;
    uploadInstances(batch);
    for (const attr of [batch.instanceMatrix, batch.instanceColor]) {
      assert.deepEqual(attr.updateRanges, n ? [{ start: 0, count: n * attr.itemSize }] : []);
    }
  }
});

test("near 60 Hz each resize requires new samples and an isolated hitch does not lower quality", () => {
  const r = new RaceResolution();
  r.configure(2, 1, false);
  for (const fps of [57, 60, 57, 58, 57]) r.sample(fps);
  assert.equal(r.dpr, 1);
  r.sample(57);
  assert.equal(r.dpr, 0.9);
  r.sample(57);
  assert.equal(r.dpr, 0.9);
  for (let i = 0; i < 6; i++) r.sample(60);
  const recovered = r.dpr;
  assert.equal(recovered, 1);
  r.sample(56);
  r.sample(56);
  for (let i = 0; i < 6; i++) r.sample(60);
  assert.equal(r.dpr, 0.9);
  r.sample(60);
  r.sample(60);
  assert.equal(r.dpr, recovered);
});

test("sustained load respects the existing floor, recovery restores effects, still frames do not count", () => {
  const r = new RaceResolution();
  r.configure(2, 1, false);
  for (let i = 0; i < 20; i++) r.sample(30);
  assert.equal(r.dpr, 0.68);
  assert.equal(r.tier, 0);
  for (let i = 0; i < 16; i++) r.sample(60);
  assert.equal(r.tier, 2);
  r.configure(2, 2, true);
  for (let i = 0; i < 20; i++) r.sample(30);
  assert.equal(r.dpr, 1.35);
  assert.equal(r.tier, 2);
});

test("a rejected upshift rolls back promptly and a pause clears the feedback window", () => {
  const r = new RaceResolution();
  r.configure(2, 1, false);
  r.sample(43);
  assert.equal(r.dpr, 1);
  r.sample(43);
  assert.equal(r.dpr, 0.9);
  for (let i = 0; i < 6; i++) r.sample(60);
  assert.equal(r.dpr, 1);
  r.sample(43);
  assert.equal(r.dpr, 0.9);
  r.resetSamples();
  r.sample(43);
  assert.equal(r.dpr, 0.9);
});
