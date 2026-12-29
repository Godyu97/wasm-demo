import { readFileSync } from "node:fs";
import { createHash } from "node:crypto";
import { test } from "node:test";
import assert from "node:assert/strict";
import { initSync, compress_image, Arena, PhysicsWorld } from "../apps/web/src/generated/lab/rust_wasm.js";

const read = (name) => readFileSync(new URL(name, import.meta.url));
initSync({ module: read("../apps/web/src/generated/lab/rust_wasm_bg.wasm") });

test("lab JPEG output matches the Android fixtures", () => {
  for (const line of read("media/jpeg.sha256").toString().trim().split("\n")) {
    const [digest, file] = line.split(" ");
    const jpg = compress_image(read("media/" + file), 80, 48);
    assert.equal(createHash("sha256").update(jpg).digest("hex"), digest);
  }
  assert.throws(() => compress_image(new Uint8Array(8), 80, 0), /PNG、JPEG 或 WebP/);
});

test("lab and arena keep their state layouts and lifecycle", () => {
  const arena = new Arena();
  const world = new PhysicsWorld();
  try {
    arena.population(50);
    const data = arena.tick(1 / 60, 0, 0, 4, 0);
    assert.equal(data.length, 212);
    assert.ok(data[3] >= 9);
    world.add_sphere(0, 2, 0, 0.5);
    world.step(0.05);
    assert.ok(world.get_transforms()[1] < 2);
    world.reset();
    assert.equal(world.get_transforms().length, 0);
  } finally {
    arena.free();
    world.free();
  }
});
