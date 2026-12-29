import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import {
  cpSync,
  existsSync,
  mkdtempSync,
  readdirSync,
  readFileSync,
  rmSync,
  writeFileSync,
} from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";

test("shared assets sync from source, detect drift without writing and preserve other files", (t) => {
  const root = mkdtempSync(join(tmpdir(), "wasm-demo-assets-"));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  for (const dir of ["assets", "scripts"]) {
    cpSync(new URL(`../${dir}`, import.meta.url), join(root, dir), { recursive: true });
  }
  function run(args = [], expectedStatus = 0) {
    const result = spawnSync(process.execPath, ["scripts/sync-assets.mjs", ...args], {
      cwd: root,
      encoding: "utf8",
    });
    assert.equal(result.status, expectedStatus, result.stderr);
    return result.stderr;
  }

  const web = join(root, "apps/web/public");
  const android = join(root, "apps/android/app/src/main");
  run(["--web"]);
  assert.ok(!existsSync(android));
  run(["--vectors"]);
  run(["--vectors", "--check"]);
  assert.match(run(["--check"], 1), /missing .*assets\/asphalt\.webp/);
  run();
  run(["--check"]);
  for (const name of readdirSync(join(root, "assets/svg"))) {
    if (!/^art_.*\.svg$/.test(name)) continue;
    const source = readFileSync(join(root, "assets/svg", name));
    assert.deepEqual(readFileSync(join(web, "art", name)), source);
    const xml = `apps/android/app/src/main/res/drawable/${name.replace(/\.svg$/, ".xml")}`;
    const committed = readFileSync(new URL(`../${xml}`, import.meta.url));
    assert.deepEqual(readFileSync(join(root, xml)), committed);
  }
  for (const name of readdirSync(join(root, "assets/moto"))) {
    if (!name.endsWith(".webp")) continue;
    const source = readFileSync(join(root, "assets/moto", name));
    assert.deepEqual(readFileSync(join(web, "moto", name)), source);
    assert.deepEqual(readFileSync(join(android, "assets", name)), source);
  }

  const texture = join(android, "assets/asphalt.webp");
  const other = join(android, "res/drawable/arcade.xml");
  const obsolete = join(web, "moto/obsolete.webp");
  writeFileSync(texture, "modified copy");
  writeFileSync(other, "native icon");
  writeFileSync(obsolete, "old texture");
  const errors = run(["--check"], 1);
  assert.match(errors, /out of sync .*asphalt\.webp/);
  assert.match(errors, /obsolete .*obsolete\.webp/);
  assert.equal(readFileSync(texture, "utf8"), "modified copy");
  assert.ok(existsSync(obsolete));
  run();
  run(["--check"]);
  assert.deepEqual(readFileSync(texture), readFileSync(join(root, "assets/moto/asphalt.webp")));
  assert.equal(readFileSync(other, "utf8"), "native icon");
  assert.ok(!existsSync(obsolete));
});
