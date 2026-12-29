import assert from "node:assert/strict";
import { existsSync } from "node:fs";
import { registerHooks } from "node:module";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import { Quaternion, Vector3 } from "three";

// Allow Node's native TS runner to resolve extensionless relative .ts imports used by Next.js.
registerHooks({
  resolve(specifier, context, nextResolve) {
    if (
      (specifier.startsWith("./") || specifier.startsWith("../")) &&
      !/\.[a-z]+$/i.test(specifier) &&
      context.parentURL
    ) {
      const candidate = new URL(specifier + ".ts", context.parentURL);
      if (existsSync(fileURLToPath(candidate))) {
        return { url: candidate.href, shortCircuit: true };
      }
    }
    return nextResolve(specifier, context);
  },
});

const {
  DEFAULT_WS_URL,
  FRAME_INPUT,
  FRAME_SNAPSHOT,
  INPUT_FRAME_BYTES,
  PROTOCOL_VERSION,
  SNAPSHOT_FRAME_BYTES,
  decodeSnapshotFrame,
  encodeInputFrame,
  formatError,
  isValidRoomKey,
  normalizeRoomKey,
  reconstructWorldPose,
  resolveServerUrls,
  sanitizeNickname,
} = await import("../apps/web/src/game/net/protocol.ts");
const { RemoteSimulation } = await import("../apps/web/src/game/net/remoteSim.ts");
const { Control, Field: F, HEADER, RIDERS, Road, STRIDE, Signal } = await import(
  "../apps/web/src/game/types.ts"
);

function makeStraightRoad(length = 1000, width = 7) {
  const count = 100;
  const table = new Float32Array(count * 7);
  for (let i = 0; i < count; i++) {
    const s = (i * length) / count;
    const p = i * 7;
    table[p] = 0; // cx
    table[p + 1] = 0; // cy
    table[p + 2] = -s; // cz (heading along -Z)
    table[p + 3] = 0; // tx
    table[p + 4] = -1; // tz
    table[p + 5] = 0; // pitch
    table[p + 6] = 0; // curvature
  }
  return new Road(table, length, width);
}

function buildSnapshotBytes({
  raceId = 1,
  serverTick = 120,
  raceTime = 1.0,
  localSlot = 2,
  position = 1,
  lastAckSeq = 5,
  graceLeft = 0,
  combatEnabled = true,
  riders = [],
} = {}) {
  const buf = new ArrayBuffer(SNAPSHOT_FRAME_BYTES);
  const v = new DataView(buf);
  v.setUint8(0, FRAME_SNAPSHOT);
  v.setUint8(1, (combatEnabled ? 4 : 0) | (graceLeft > 0 ? 2 : 0));
  v.setUint8(2, localSlot);
  v.setUint8(3, position);
  v.setUint32(4, serverTick, true);
  v.setUint32(8, lastAckSeq, true);
  v.setFloat32(12, raceTime, true);
  v.setFloat32(16, graceLeft, true);
  v.setUint16(20, raceId, true);

  // Section B
  v.setUint8(24, 128); // draft ~0.502
  v.setUint8(25, 255); // driftCharge 1.0
  v.setUint8(26, 204); // flow ~0.8
  v.setUint8(27, 2); // flowTier
  v.setInt8(28, 5); // nemesis slot 5
  v.setUint8(29, 1); // brakeNow
  v.setUint16(30, 4, true); // chain
  v.setUint16(32, 9, true); // gates
  v.setUint16(34, 3, true); // driftBoosts
  v.setUint16(36, 2, true); // nearMisses
  v.setUint16(38, 1, true); // clashes
  v.setUint16(40, 2, true); // kos
  v.setInt16(42, -1450, true); // turnSpeed -145.0 km/h
  v.setUint16(44, 625, true); // turnDistance 62.5m
  v.setUint16(46, 3, true); // draftPasses

  // Section C: 8 riders
  for (let i = 0; i < RIDERS; i++) {
    const r = riders[i];
    if (!r) continue;
    const base = 48 + i * 40;
    v.setFloat32(base, r.s ?? 0, true);
    v.setFloat32(base + 4, r.finish ?? 0, true);
    v.setUint32(base + 8, r.events ?? 0, true);
    v.setInt16(base + 12, Math.round((r.x ?? 0) * 256), true);
    v.setUint16(base + 14, Math.round((r.height ?? 0) * 256), true);
    v.setInt16(base + 16, Math.round((r.yaw ?? 0) * 4096), true);
    v.setInt16(base + 18, Math.round((r.pitch ?? 0) * 4096), true);
    v.setInt16(base + 20, Math.round((r.lean ?? 0) * 4096), true);
    v.setUint16(base + 22, Math.round((r.speed ?? 0) * 256), true);
    v.setInt16(base + 24, Math.round((r.vx ?? 0) * 256), true);
    v.setInt16(base + 26, Math.round((r.steer ?? 0) * 4096), true);
    v.setUint8(base + 28, Math.round((r.slip ?? 0) * 255));
    v.setUint8(base + 29, Math.round(((r.hp ?? 100) / 100) * 255));
    v.setUint8(base + 30, Math.round(((r.stamina ?? 100) / 100) * 255));
    v.setUint8(base + 31, Math.round(((r.nitro ?? 50) / 100) * 255));
    const packedState =
      ((r.weapon ?? 0) & 3) |
      (((r.item ?? 0) & 7) << 2) |
      ((r.boosting ? 1 : 0) << 5) |
      ((r.active ? 1 : 0) << 6) |
      ((r.drifting ? 1 : 0) << 7);
    const encS2 = (val) => (val > 0 ? 1 : val < 0 ? 2 : 0);
    const packedSideHit =
      encS2(r.attackSide ?? 0) |
      (encS2(r.hitDir ?? 0) << 2) |
      (((r.lap ?? 1) & 3) << 4) |
      (((r.flowTier ?? 0) & 3) << 6);
    v.setUint8(base + 32, packedState);
    v.setUint8(base + 33, packedSideHit);
    v.setInt8(base + 34, Math.round((r.phase ?? 0) * 60));
    v.setUint8(base + 35, Math.round((r.cooldown ?? 0) * 50));
    v.setUint8(base + 36, Math.round((r.crash ?? 0) * 50));
    v.setUint8(base + 37, Math.round((r.stun ?? 0) * 100));
    v.setUint8(base + 38, Math.round((r.shield ?? 0) * 50));
    v.setUint8(base + 39, Math.round((r.slide ?? 0) * 50));
  }

  // Section D: Box 0 is Turbo active, Box 1 is Oil respawning
  v.setUint8(368, 1);
  v.setUint8(369, 0);
  v.setUint8(370, 2);
  v.setUint8(371, 100); // 2.0s wait

  // Section E: Oil slick 0
  v.setFloat32(440, 250.5, true);
  v.setInt16(444, Math.round(-1.5 * 256), true);
  v.setUint16(446, Math.round(4.0 * 256), true);

  return buf;
}

test("Room Key normalization, validation, nickname sanitization, and URL resolution", () => {
  assert.equal(normalizeRoomKey(" k7m-2px "), "K7M2PX");
  assert.equal(isValidRoomKey("K7M2PX"), true);
  assert.equal(isValidRoomKey("O1IL00"), false); // ambiguous chars excluded
  assert.equal(isValidRoomKey("ABC"), false);

  assert.equal(sanitizeNickname("  \u0007Neon\nAce  "), "NeonAce");
  assert.equal(sanitizeNickname("12345678901234567890").length, 16);

  // Default URL points to fedora.local:3457
  const def = resolveServerUrls({});
  assert.equal(def.wsUrl, DEFAULT_WS_URL);
  assert.equal(def.healthUrl, "https://fedora.local:3457/health");

  // HTTPS -> WSS normalization & ?server= override
  const over = resolveServerUrls({
    envUrl: "ws://127.0.0.1:3457/ws",
    queryServer: "https://192.168.100.157:3457",
  });
  assert.equal(over.wsUrl, "wss://192.168.100.157:3457/ws");
  assert.equal(over.healthUrl, "https://192.168.100.157:3457/health");

  // HTTP -> WS normalization
  const plain = resolveServerUrls({ queryServer: "http://127.0.0.1:3457" });
  assert.equal(plain.wsUrl, "ws://127.0.0.1:3457/ws");
  assert.equal(plain.healthUrl, "http://127.0.0.1:3457/health");

  // Bilingual error messages
  assert.ok(formatError("ROOM_FULL", false).includes("8"));
  assert.ok(formatError("ROOM_FULL", true).includes("8"));
  assert.equal(PROTOCOL_VERSION, 1);
});

test("Binary InputFrame encodes exact 18-byte little-endian layout", () => {
  const buf = encodeInputFrame(42, 99, Control.Gas | Control.Nitro, Control.StrikeLeft, -0.5, 1.0, 0.25);
  assert.equal(buf.byteLength, INPUT_FRAME_BYTES);
  const v = new DataView(buf);
  assert.equal(v.getUint8(0), FRAME_INPUT);
  assert.equal(v.getUint8(1), 0);
  assert.equal(v.getUint16(2, true), Control.Gas | Control.Nitro);
  assert.equal(v.getUint32(4, true), 42);
  assert.equal(v.getUint32(8, true), 99);
  assert.equal(v.getUint16(12, true), Control.StrikeLeft);
  assert.equal(v.getInt16(14, true), Math.round(-0.5 * 32767));
  assert.equal(v.getUint8(16), 255);
  assert.equal(v.getUint8(17), 64);
});

test("Binary SnapshotFrame decodes all 504 bytes across Sections A-E", () => {
  const buf = buildSnapshotBytes({
    raceId: 7,
    serverTick: 240,
    raceTime: 2.0,
    localSlot: 3,
    position: 2,
    lastAckSeq: 19,
    graceLeft: 12.5,
    riders: [
      { active: true, s: 120.5, x: -1.5, speed: 50, hp: 80, weapon: 2, item: 3, boosting: 1, attackSide: -1, hitDir: 1, lap: 2, events: Signal.Clash },
      { active: false },
      { active: false },
      { active: true, s: 115.0, x: 1.25, height: 0.5, speed: 55, hp: 100, stamina: 75, nitro: 60, lap: 2 },
    ],
  });
  const snap = decodeSnapshotFrame(buf);
  assert.ok(snap);
  assert.equal(snap.raceId, 7);
  assert.equal(snap.serverTick, 240);
  assert.equal(snap.localSlot, 3);
  assert.equal(snap.position, 2);
  assert.equal(snap.lastAckSeq, 19);
  assert.equal(snap.graceLeft, 12.5);
  assert.equal(snap.finishGraceActive, true);
  assert.equal(snap.combatEnabled, true);
  assert.equal(snap.flowTier, 2);
  assert.equal(snap.nemesis, 5);
  assert.equal(snap.brakeNow, true);
  assert.equal(snap.chain, 4);
  assert.equal(snap.gates, 9);
  assert.ok(Math.abs(snap.turnSpeed - -145) < 0.01);
  assert.ok(Math.abs(snap.turnDistance - 62.5) < 0.01);

  assert.equal(snap.riders[0].active, true);
  assert.equal(snap.riders[0].weapon, 2);
  assert.equal(snap.riders[0].item, 3);
  assert.equal(snap.riders[0].boosting, 1);
  assert.equal(snap.riders[0].attackSide, -1);
  assert.equal(snap.riders[0].hitDir, 1);
  assert.equal(snap.riders[0].lap, 2);
  assert.equal(snap.riders[0].events, Signal.Clash);
  assert.equal(snap.riders[1].active, false);
  assert.equal(snap.riders[3].active, true);
  assert.ok(Math.abs(snap.riders[3].x - 1.25) < 0.01);
  assert.ok(Math.abs(snap.riders[3].height - 0.5) < 0.01);

  assert.equal(snap.pickups[0].kind, 1);
  assert.equal(snap.pickups[0].wait, 0);
  assert.equal(snap.pickups[1].kind, 2);
  assert.ok(Math.abs(snap.pickups[1].wait - 2.0) < 0.05);

  assert.ok(Math.abs(snap.oilSlicks[0].s - 250.5) < 0.01);
  assert.ok(Math.abs(snap.oilSlicks[0].x - -1.5) < 0.01);
  assert.ok(Math.abs(snap.oilSlicks[0].life - 4.0) < 0.01);

  // Reject wrong length or wrong frame type
  assert.equal(decodeSnapshotFrame(new ArrayBuffer(100)), null);
  const bad = new Uint8Array(buf.slice(0));
  bad[0] = 0x99;
  assert.equal(decodeSnapshotFrame(bad), null);
});

test("World pose reconstruction maps track coordinates cleanly", () => {
  const road = makeStraightRoad();
  const pos = new Vector3();
  const quat = new Quaternion();
  reconstructWorldPose(road, 100, 2.0, 0.5, 0, 0, pos, quat);
  // Along -Z (tx=0, tz=-1): worldX = cx - tz*x = +2, worldY = 0.5, worldZ = -100
  assert.ok(Math.abs(pos.x - 2.0) < 1e-4);
  assert.ok(Math.abs(pos.y - 0.5) < 1e-4);
  assert.ok(Math.abs(pos.z - -100.0) < 1e-4);
  assert.ok(Math.abs(quat.w - 1.0) < 1e-4);
});

test("RemoteSimulation supports arbitrary localSlot, active slot hiding, one-shot events, and spectate cycling", () => {
  const road = makeStraightRoad();
  const slots = Array.from({ length: RIDERS }, (_, i) => ({
    slot: i,
    kind: i === 2 || i === 5 ? "human" : i === 7 ? "ai" : "empty",
    playerId: i === 2 || i === 5 ? `p${i}` : null,
    nickname: i === 2 ? "Alice" : i === 5 ? "Bob" : i === 7 ? "Rook" : "",
    paint: i === 2 ? 1 : 3,
    neon: i === 2 ? 2 : 4,
    tune: 0,
    weapon: 0,
    ready: true,
    connected: true,
    aiControlled: i === 7,
    offline: false,
    reconnectDeadlineMs: null,
    pingMs: 22,
    isHost: i === 2,
  }));

  const sim = new RemoteSimulation({
    road,
    gates: [],
    pickupAnchors: Array.from({ length: 36 }, (_, i) => ({ s: i * 25, x: 0 })),
    trackId: 0,
    laps: 2,
    localSlot: 2,
    combatEnabled: true,
    slots,
  });

  assert.equal(sim.localSlot, 2);
  assert.equal(sim.viewSlot, 2);
  assert.equal(sim.activeCount, 3);
  assert.equal(sim.activeSlots[0], false);
  assert.equal(sim.activeSlots[2], true);
  assert.equal(sim.slotNames[2], "Alice");
  assert.equal(sim.slotNames[5], "Bob");
  assert.equal(sim.slotIsBot[7], true);

  // Push two snapshots and verify one-shot event consumption & active slot updates
  const snap1 = decodeSnapshotFrame(
    buildSnapshotBytes({
      serverTick: 120,
      raceTime: 1.0,
      localSlot: 2,
      position: 2,
      riders: [
        null,
        null,
        { active: true, s: 100, x: -1.0, speed: 40, events: Signal.Gate },
        null,
        null,
        { active: true, s: 120, x: 1.0, speed: 42 },
        null,
        { active: true, s: 90, x: 0, speed: 35 },
      ],
    }),
  );
  sim.pushSnapshot(snap1, 1000);
  sim.step(0.016);
  // First step pulses Signal.Gate once
  assert.equal(sim.now[HEADER + 2 * STRIDE + F.Events] & Signal.Gate, Signal.Gate);
  // Second step without new snapshot clears one-shot event
  sim.step(0.016);
  assert.equal(sim.now[HEADER + 2 * STRIDE + F.Events], 0);

  // Mark local slot 2 as finished -> test post-finish spectate cycling across unfinished slots (5, 7)
  const snap2 = decodeSnapshotFrame(
    buildSnapshotBytes({
      serverTick: 240,
      raceTime: 2.0,
      localSlot: 2,
      position: 1,
      graceLeft: 14.5,
      riders: [
        null,
        null,
        { active: true, s: 2000, finish: 62.5, speed: 20 },
        null,
        null,
        { active: true, s: 1850, finish: 0, speed: 45 },
        null,
        { active: true, s: 1700, finish: 0, speed: 40 },
      ],
    }),
  );
  sim.pushSnapshot(snap2, 2000);
  sim.step(0.016);
  assert.equal(sim.localFinished, true);
  assert.equal(sim.graceLeft, 14.5);
  assert.deepEqual(sim.spectatableSlots(), [2, 5, 7]);
  sim.cycleSpectate(1);
  assert.equal(sim.viewSlot, 5);
  sim.cycleSpectate(1);
  assert.equal(sim.viewSlot, 7);
  sim.cycleSpectate(1);
  assert.equal(sim.viewSlot, 2);
});
