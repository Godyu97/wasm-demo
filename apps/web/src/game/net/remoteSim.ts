import { Quaternion, Vector3 } from "three";
import {
  BOX_START,
  Control,
  Field as F,
  HEADER,
  RIDERS,
  STRIDE,
  colors,
  names,
  paint as paintPalette,
  neon as neonPalette,
  type RaceStats,
  type RaceView,
  type Road,
} from "../types";
import {
  OIL_SLICK_COUNT,
  PICKUP_BOX_COUNT,
  reconstructWorldPose,
  type DecodedRider,
  type DecodedSnapshot,
  type RaceLoadingMsg,
  type SlotInfo,
} from "./protocol";

const INTERP_DELAY_SEC = 0.08; // ~80ms interpolation buffer
const SNAP_JUMP_SEC = 0.5; // >500ms jump -> hard snap & reset buffer
const MAX_SNAPSHOTS = 16;

interface BufferedSnapshot {
  snap: DecodedSnapshot;
  receivedAtMs: number;
}

export interface RemoteRaceInit {
  road: Road;
  gates: { s: number; x: number; radius: number }[];
  pickupAnchors: { s: number; x: number }[];
  trackId: number;
  laps: number;
  localSlot: number;
  combatEnabled: boolean;
  slots: SlotInfo[];
  gridOrder?: number[];
}

export class RemoteSimulation implements RaceView {
  readonly road: Road;
  readonly gates: { s: number; x: number; radius: number }[];
  readonly trackId: number;
  readonly solo = false;
  readonly isOnline = true;
  readonly combatEnabled: boolean;
  readonly localSlot: number;
  viewSlot: number;
  activeSlots: boolean[] = Array.from({ length: RIDERS }, () => false);
  slotPaint: string[] = [...colors];
  slotNeon: string[] = [...colors];
  slotNames: string[] = [...names];
  slotIsBot: boolean[] = Array.from({ length: RIDERS }, () => false);

  readonly now: Float32Array;
  readonly prev: Float32Array;
  alpha = 1;
  held = 0;
  pressed = 0;

  private readonly totalBoxes: number;
  private readonly pickupAnchors: { s: number; x: number }[];
  private readonly laps: number;
  private readonly buffer: BufferedSnapshot[] = [];
  private readonly pendingEvents = new Uint32Array(RIDERS);
  private readonly tmpPos = new Vector3();
  private readonly tmpQuat = new Quaternion();

  // Interpolation & smooth reconciliation clock
  private renderRaceTime = 0;
  private clockReady = false;
  private lastTickPerfMs = 0;
  private lastLocalAckSeq = 0;

  // Local rider error-damping offsets (in track coords) for smooth reconciliation
  private errS = 0;
  private errX = 0;
  private errH = 0;
  private predS = 0;
  private predX = 0;
  private predH = 0;
  private predYaw = 0;
  private predPitch = 0;
  private predSpeed = 0;
  private predLean = 0;
  private predInitialized = false;
  private steerAxis = 0;
  private gasAxis = 0;
  private brakeAxis = 0;

  // Local HUD/challenge telemetry from Section B
  private _draft = 0;
  private _driftCharge = 0;
  private _flow = 0;
  private _flowTier = 0;
  private _nemesis = -1;
  private _brakeNow = false;
  private _chain = 0;
  private _longestChain = 0;
  private _gates = 0;
  private _driftBoosts = 0;
  private _nearMisses = 0;
  private _clashes = 0;
  private _kos = 0;
  private _turnSpeed = 0;
  private _turnDistance = 0;
  private _draftPasses = 0;
  private _peakSpeedMs = 0;
  private _graceLeft = 0;
  private _lapTimes: number[] = [];
  private _lastLap = 1;
  private _lapStartTime = 0;

  constructor(init: RemoteRaceInit) {
    this.road = init.road;
    this.gates = init.gates;
    this.trackId = init.trackId;
    this.laps = init.laps;
    this.localSlot = init.localSlot;
    this.viewSlot = init.localSlot;
    this.combatEnabled = init.combatEnabled;
    this.pickupAnchors = init.pickupAnchors;
    this.totalBoxes = Math.min(PICKUP_BOX_COUNT, init.pickupAnchors.length);

    const size = BOX_START + this.totalBoxes * 4 + OIL_SLICK_COUNT * 3;
    this.now = new Float32Array(size);
    this.prev = new Float32Array(size);

    this.applySlots(init.slots);
    this.initGridPose(init.gridOrder);
  }

  applySlots(slots: SlotInfo[]) {
    for (let i = 0; i < RIDERS; i++) {
      const info = slots[i];
      if (!info || info.kind === "empty") {
        this.activeSlots[i] = false;
        this.slotNames[i] = "";
        this.slotIsBot[i] = false;
        this.slotPaint[i] = colors[i];
        this.slotNeon[i] = colors[i];
      } else {
        this.activeSlots[i] = true;
        this.slotNames[i] = info.nickname || names[i];
        this.slotIsBot[i] = info.kind === "ai";
        if (info.kind === "human") {
          this.slotPaint[i] = paintPalette[info.paint] ?? colors[i];
          this.slotNeon[i] = neonPalette[info.neon] ?? colors[i];
        } else {
          this.slotPaint[i] = colors[i];
          this.slotNeon[i] = colors[i];
        }
      }
    }
  }

  private initGridPose(gridOrder?: number[]) {
    this.now[0] = 0;
    this.now[1] = 1;
    this.now[2] = this.road.length;
    this.now[3] = this.laps;
    this.now[4] = 0;
    this.now[5] = this.totalBoxes;
    this.now[6] = 0;
    this.now[7] = this.road.width;

    // Place static pickup box anchors in the state buffer
    for (let b = 0; b < this.totalBoxes; b++) {
      const n = BOX_START + b * 4;
      this.now[n] = this.pickupAnchors[b].s;
      this.now[n + 1] = this.pickupAnchors[b].x;
      this.now[n + 2] = this.combatEnabled ? (b % 4) + 1 : 0;
      this.now[n + 3] = this.combatEnabled ? 0 : 1;
    }

    // Place initial 2x4 staggered grid poses before first snapshot arrives (during loading/countdown)
    const order = gridOrder && gridOrder.length === RIDERS ? gridOrder : [0, 1, 2, 3, 4, 5, 6, 7];
    for (let pos = 0; pos < RIDERS; pos++) {
      const slot = order[pos];
      if (!this.activeSlots[slot]) continue;
      const row = Math.floor(pos / 2);
      const col = pos % 2;
      const s = Math.max(0, (3 - row) * 3.5);
      const x = col === 0 ? -1.6 : 1.6;
      this.writeRiderState(this.now, slot, {
        s,
        finish: 0,
        events: 0,
        x,
        height: 0,
        yaw: 0,
        pitch: 0,
        lean: 0,
        speed: 0,
        vx: 0,
        steer: 0,
        slip: 0,
        hp: 100,
        stamina: 100,
        nitro: 0,
        weapon: 0,
        item: 0,
        boosting: 0,
        active: true,
        drifting: false,
        attackSide: 0,
        hitDir: 0,
        lap: 1,
        flowTier: 0,
        phase: 0,
        cooldown: 0,
        crash: 0,
        stun: 0,
        shield: 0,
        slide: 0,
      });
    }
    this.prev.set(this.now);
    const lb = HEADER + this.localSlot * STRIDE;
    this.predS = this.now[lb + F.Distance];
    this.predX = this.now[lb + F.Offset];
    this.predH = 0;
    this.predInitialized = true;
  }

  get activeCount() {
    let n = 0;
    for (let i = 0; i < RIDERS; i++) if (this.activeSlots[i]) n++;
    return Math.max(1, n);
  }
  get graceLeft() {
    return this._graceLeft;
  }
  get turnSpeed() {
    return this._turnSpeed;
  }
  get turnDistance() {
    return this._turnDistance;
  }
  get brakeNow() {
    return this._brakeNow;
  }
  get draft() {
    return this._draft;
  }
  get chain() {
    return this._chain;
  }
  get score() {
    return this._gates;
  }
  get driftCharge() {
    return this._driftCharge;
  }
  get driftBoosts() {
    return this._driftBoosts;
  }
  get flow() {
    return this._flow;
  }
  get flowTier() {
    return this._flowTier;
  }
  get nearMisses() {
    return this._nearMisses;
  }
  get clashes() {
    return this._clashes;
  }
  get nemesis() {
    return this._nemesis;
  }
  get localFinished() {
    return this.now[HEADER + this.localSlot * STRIDE + F.Finish] > 0;
  }

  spectatableSlots(): number[] {
    const list: number[] = [];
    for (let i = 0; i < RIDERS; i++) {
      if (!this.activeSlots[i]) continue;
      if (i === this.localSlot || this.now[HEADER + i * STRIDE + F.Finish] === 0) {
        list.push(i);
      }
    }
    return list;
  }

  cycleSpectate(dir: 1 | -1 = 1) {
    const list = this.spectatableSlots();
    if (list.length <= 1) return;
    const idx = list.indexOf(this.viewSlot);
    const next = list[((idx < 0 ? 0 : idx) + dir + list.length) % list.length];
    this.viewSlot = next;
  }

  resetViewToLocal() {
    this.viewSlot = this.localSlot;
  }

  axes(steer: number, gas: number, brake: number) {
    this.steerAxis = steer;
    this.gasAxis = gas;
    this.brakeAxis = brake;
  }

  distanceTo(id: number) {
    const ref = this.viewSlot;
    return this.now[HEADER + id * STRIDE + F.Distance] - this.now[HEADER + ref * STRIDE + F.Distance];
  }

  finishGap(id: number) {
    const finish = this.now[HEADER + id * STRIDE + F.Finish];
    const refFinish = this.now[HEADER + this.localSlot * STRIDE + F.Finish];
    return finish && refFinish ? (finish - refFinish).toFixed(3) + " s" : null;
  }

  rankOf(slot: number) {
    const d = this.now[HEADER + slot * STRIDE + F.Distance];
    const f = this.now[HEADER + slot * STRIDE + F.Finish];
    let rank = 1;
    for (let j = 0; j < RIDERS; j++) {
      if (j === slot || !this.activeSlots[j]) continue;
      const jf = this.now[HEADER + j * STRIDE + F.Finish];
      const jd = this.now[HEADER + j * STRIDE + F.Distance];
      if ((jf || Infinity) < (f || Infinity) || ((jf || Infinity) === (f || Infinity) && jd > d)) rank++;
    }
    return rank;
  }

  order() {
    const read = (id: number, f: F) => this.now[HEADER + id * STRIDE + f];
    const slots: number[] = [];
    for (let i = 0; i < RIDERS; i++) if (this.activeSlots[i]) slots.push(i);
    return slots.sort(
      (a, b) =>
        (read(a, F.Finish) || Infinity) - (read(b, F.Finish) || Infinity) ||
        read(b, F.Distance) - read(a, F.Distance),
    );
  }

  stats(): RaceStats {
    return {
      laps: this._lapTimes.length ? [...this._lapTimes] : [this.now[0]],
      gates: this._gates,
      chain: this._longestChain,
      clean: 0,
      turns: 0,
      passes: this._draftPasses,
      peak: this._peakSpeedMs * 3.6,
      kos: this._kos,
      driftBoosts: this._driftBoosts,
      nearMisses: this._nearMisses,
      clashes: this._clashes,
    };
  }

  pushSnapshot(snap: DecodedSnapshot, receivedAtMs = performance.now()) {
    // Discard out-of-order older ticks
    const last = this.buffer.at(-1);
    if (last && snap.serverTick < last.snap.serverTick) return;

    // Accumulate events for one-shot consumption on next step()
    for (let i = 0; i < RIDERS; i++) {
      this.pendingEvents[i] |= snap.riders[i].events;
      this.activeSlots[i] = snap.riders[i].active;
    }

    // Update local challenge/HUD block
    this._draft = snap.draft;
    this._driftCharge = snap.driftCharge;
    this._flow = snap.flow;
    this._flowTier = snap.flowTier;
    this._nemesis = snap.nemesis;
    this._brakeNow = snap.brakeNow;
    this._chain = snap.chain;
    if (snap.chain > this._longestChain) this._longestChain = snap.chain;
    this._gates = snap.gates;
    this._driftBoosts = snap.driftBoosts;
    this._nearMisses = snap.nearMisses;
    this._clashes = snap.clashes;
    this._kos = snap.kos;
    this._turnSpeed = snap.turnSpeed;
    this._turnDistance = snap.turnDistance;
    this._draftPasses = snap.draftPasses;
    this._graceLeft = snap.graceLeft;

    const localRider = snap.riders[this.localSlot];
    if (localRider) {
      if (localRider.speed > this._peakSpeedMs) this._peakSpeedMs = localRider.speed;
      if (localRider.lap > this._lastLap) {
        this._lapTimes.push(Math.max(0.01, snap.raceTime - this._lapStartTime));
        this._lapStartTime = snap.raceTime;
        this._lastLap = localRider.lap;
      }
      if (localRider.finish > 0 && this._lapTimes.length < this.laps) {
        this._lapTimes.push(Math.max(0.01, localRider.finish - this._lapStartTime));
      }
    }

    // Detect large timestamp jump (>500ms) -> hard snap & clear buffer (PRD 5.6)
    const timeJump =
      last &&
      (snap.raceTime - last.snap.raceTime > SNAP_JUMP_SEC ||
        receivedAtMs - last.receivedAtMs > SNAP_JUMP_SEC * 1000);
    if (timeJump) {
      this.buffer.length = 0;
      this.clockReady = false;
      this.errS = this.errX = this.errH = 0;
    }

    this.buffer.push({ snap, receivedAtMs });
    if (this.buffer.length > MAX_SNAPSHOTS) this.buffer.shift();

    // Smooth reconciliation for local rider
    if (localRider && localRider.active) {
      if (!this.predInitialized || timeJump || snap.lastAckSeq < this.lastLocalAckSeq) {
        this.predS = localRider.s;
        this.predX = localRider.x;
        this.predH = localRider.height;
        this.predYaw = localRider.yaw;
        this.predPitch = localRider.pitch;
        this.predSpeed = localRider.speed;
        this.predLean = localRider.lean;
        this.errS = this.errX = this.errH = 0;
        this.predInitialized = true;
      } else {
        // Compute current displayed local position vs authoritative snapshot
        const ds = localRider.s - this.predS;
        const dx = localRider.x - this.predX;
        const dh = localRider.height - this.predH;
        // Large desync -> snap immediately; small delta -> absorb into damped offset
        if (Math.abs(ds) > 10 || Math.abs(dx) > 3.2 || Math.abs(dh) > 3.0) {
          this.errS = this.errX = this.errH = 0;
        } else {
          this.errS = this.predS + this.errS - localRider.s;
          this.errX = this.predX + this.errX - localRider.x;
          this.errH = this.predH + this.errH - localRider.height;
        }
        this.predS = localRider.s;
        this.predX = localRider.x;
        this.predH = localRider.height;
        this.predYaw = localRider.yaw;
        this.predPitch = localRider.pitch;
        this.predSpeed = localRider.speed;
        this.predLean = localRider.lean;
      }
      this.lastLocalAckSeq = snap.lastAckSeq;
    }

    if (!this.clockReady) {
      this.renderRaceTime = Math.max(0, snap.raceTime - INTERP_DELAY_SEC);
      this.clockReady = true;
      this.lastTickPerfMs = receivedAtMs;
    }
  }

  step(dt: number, auto = false, pad = 0) {
    this.prev.set(this.now);
    this.alpha = 1;
    const latestEntry = this.buffer.at(-1);
    if (!latestEntry) {
      this.pressed = 0;
      return;
    }

    const latest = latestEntry.snap;
    const nowPerf = performance.now();
    const frameDt = Math.max(0, Math.min(dt, 0.1));
    this.lastTickPerfMs = nowPerf;

    // Advance interpolation clock toward (latest.raceTime - INTERP_DELAY_SEC)
    const elapsedSinceLatest = Math.min(0.15, Math.max(0, (nowPerf - latestEntry.receivedAtMs) / 1000));
    const targetTime = Math.max(0, latest.raceTime + elapsedSinceLatest - INTERP_DELAY_SEC);
    const drift = targetTime - this.renderRaceTime;
    if (Math.abs(drift) > SNAP_JUMP_SEC) {
      this.renderRaceTime = targetTime;
    } else {
      // Gentle catch-up rate so remote riders move smoothly without jitter
      this.renderRaceTime += frameDt * (1 + Math.max(-0.15, Math.min(0.15, drift * 2.5)));
    }

    // Find bracketing snapshots A <= renderRaceTime <= B
    let idxB = this.buffer.length - 1;
    for (let i = 0; i < this.buffer.length; i++) {
      if (this.buffer[i].snap.raceTime >= this.renderRaceTime) {
        idxB = i;
        break;
      }
    }
    const idxA = Math.max(0, idxB - 1);
    const snapA = this.buffer[idxA].snap;
    const snapB = this.buffer[idxB].snap;
    const span = snapB.raceTime - snapA.raceTime;
    const t = span > 1e-4 ? Math.max(0, Math.min(1, (this.renderRaceTime - snapA.raceTime) / span)) : 1;

    // Header fields
    this.now[0] = latest.raceTime + elapsedSinceLatest;
    this.now[1] = this.viewSlot === this.localSlot ? latest.position : this.rankOf(this.viewSlot);
    this.now[2] = this.road.length;
    this.now[3] = this.laps;
    this.now[4] = latest.riders[this.localSlot]?.finish ?? 0;
    this.now[5] = this.totalBoxes;
    this.now[6] = 0;
    this.now[7] = this.road.width;

    // Lightweight forward prediction for local rider between 30Hz snapshots + exponential error damping
    const localAuth = latest.riders[this.localSlot];
    if (localAuth && localAuth.active && this.predInitialized) {
      const damping = Math.exp(-frameDt * 14);
      this.errS *= damping;
      this.errX *= damping;
      this.errH *= damping;
      if (Math.abs(this.errS) < 0.002) this.errS = 0;
      if (Math.abs(this.errX) < 0.002) this.errX = 0;
      if (Math.abs(this.errH) < 0.002) this.errH = 0;

      // Extrapolate local bike smoothly from latest snapshot using its velocity + input steering hint
      const heldAll = this.held | pad | (auto ? Control.Gas : 0);
      const steerInput =
        this.steerAxis || ((heldAll & Control.Right ? 1 : 0) - (heldAll & Control.Left ? 1 : 0));
      if (localAuth.crash <= 0 && localAuth.finish <= 0 && elapsedSinceLatest < 0.12) {
        this.predS += this.predSpeed * frameDt;
        const latRate = localAuth.vx + steerInput * 1.4 * Math.min(1, this.predSpeed / 25);
        this.predX = Math.max(
          -this.road.width + 0.4,
          Math.min(this.road.width - 0.4, this.predX + latRate * frameDt * 0.45),
        );
        this.predLean += (localAuth.lean - this.predLean) * Math.min(1, frameDt * 18);
      }
    }

    // Write all 8 riders into state buffer
    for (let i = 0; i < RIDERS; i++) {
      const a = snapA.riders[i];
      const b = snapB.riders[i];
      const latestR = latest.riders[i];
      const events = this.pendingEvents[i];
      this.pendingEvents[i] = 0;

      if (!latestR.active) {
        this.now[HEADER + i * STRIDE + F.Events] = 0;
        continue;
      }

      if (i === this.localSlot && this.predInitialized) {
        // Local rider uses smoothly reconciled predicted pose
        const displayS = Math.max(0, this.predS + this.errS);
        const displayX = Math.max(
          -this.road.width - 0.5,
          Math.min(this.road.width + 0.5, this.predX + this.errX),
        );
        const displayH = Math.max(0, this.predH + this.errH);
        this.writeRiderState(this.now, i, {
          ...latestR,
          s: displayS,
          x: displayX,
          height: displayH,
          lean: this.predLean,
          events,
        });
      } else {
        // Remote riders use interpolated track coordinates from ~80ms buffer
        const interp: DecodedRider = {
          s: a.s + (b.s - a.s) * t,
          finish: b.finish,
          events,
          x: a.x + (b.x - a.x) * t,
          height: a.height + (b.height - a.height) * t,
          yaw: a.yaw + (b.yaw - a.yaw) * t,
          pitch: a.pitch + (b.pitch - a.pitch) * t,
          lean: a.lean + (b.lean - a.lean) * t,
          speed: a.speed + (b.speed - a.speed) * t,
          vx: a.vx + (b.vx - a.vx) * t,
          steer: a.steer + (b.steer - a.steer) * t,
          slip: a.slip + (b.slip - a.slip) * t,
          hp: a.hp + (b.hp - a.hp) * t,
          stamina: a.stamina + (b.stamina - a.stamina) * t,
          nitro: a.nitro + (b.nitro - a.nitro) * t,
          weapon: b.weapon,
          item: b.item,
          boosting: b.boosting,
          active: b.active,
          drifting: b.drifting,
          attackSide: b.attackSide,
          hitDir: b.hitDir,
          lap: b.lap,
          flowTier: b.flowTier,
          phase: b.phase,
          cooldown: b.cooldown,
          crash: b.crash,
          stun: b.stun,
          shield: b.shield,
          slide: b.slide,
        };
        this.writeRiderState(this.now, i, interp);
      }
    }

    // Write pickup boxes
    for (let b = 0; b < this.totalBoxes; b++) {
      const n = BOX_START + b * 4;
      const box = latest.pickups[b];
      this.now[n] = this.pickupAnchors[b].s;
      this.now[n + 1] = this.pickupAnchors[b].x;
      this.now[n + 2] = box ? box.kind : 0;
      this.now[n + 3] = box && box.kind > 0 ? box.wait : 1;
    }

    // Write oil slicks
    for (let i = 0; i < OIL_SLICK_COUNT; i++) {
      const n = BOX_START + this.totalBoxes * 4 + i * 3;
      const slick = latest.oilSlicks[i];
      this.now[n] = slick ? slick.s : 0;
      this.now[n + 1] = slick ? slick.x : 0;
      this.now[n + 2] = slick ? slick.life : 0;
    }

    // Auto-switch spectate target if currently spectating someone who just finished
    if (this.viewSlot !== this.localSlot && this.now[HEADER + this.viewSlot * STRIDE + F.Finish] > 0) {
      const unfinished = this.spectatableSlots().find(
        (s) => s !== this.localSlot && this.now[HEADER + s * STRIDE + F.Finish] === 0,
      );
      if (unfinished !== undefined) this.viewSlot = unfinished;
    }

    // Keep rank header synced for viewed slot
    this.now[1] = this.rankOf(this.viewSlot);
    this.pressed = 0;
  }

  private writeRiderState(buf: Float32Array, slot: number, r: DecodedRider) {
    const base = HEADER + slot * STRIDE;
    reconstructWorldPose(this.road, r.s, r.x, r.height, r.yaw, r.pitch, this.tmpPos, this.tmpQuat);
    buf[base + F.X] = this.tmpPos.x;
    buf[base + F.Y] = this.tmpPos.y;
    buf[base + F.Z] = this.tmpPos.z;
    buf[base + F.Qx] = this.tmpQuat.x;
    buf[base + F.Qy] = this.tmpQuat.y;
    buf[base + F.Qz] = this.tmpQuat.z;
    buf[base + F.Qw] = this.tmpQuat.w;
    buf[base + F.Lean] = r.lean;
    buf[base + F.Speed] = r.speed;
    buf[base + F.Distance] = r.s;
    buf[base + F.Offset] = r.x;
    buf[base + F.Lateral] = r.vx;
    buf[base + F.Slip] = r.slip;
    buf[base + F.Health] = r.hp;
    buf[base + F.Stamina] = r.stamina;
    buf[base + F.Nitro] = r.nitro;
    buf[base + F.Boost] = r.boosting;
    buf[base + F.Weapon] = r.weapon;
    buf[base + F.Side] = r.attackSide;
    buf[base + F.Phase] = r.phase;
    buf[base + F.Item] = r.item;
    buf[base + F.Cooldown] = r.cooldown;
    buf[base + F.Crash] = r.crash;
    buf[base + F.Stun] = r.stun;
    buf[base + F.Events] = r.events;
    buf[base + F.HitDirection] = r.hitDir;
    buf[base + F.Shield] = r.shield;
    buf[base + F.Steering] = r.steer;
    buf[base + F.Slide] = r.slide;
    buf[base + F.Lap] = r.lap;
    buf[base + F.Finish] = r.finish;
    buf[base + F.Pitch] = r.pitch;
  }

  value(field: F, index = this.viewSlot) {
    return this.now[HEADER + index * STRIDE + field];
  }

  pose(index: number, pos: Vector3, rot: Quaternion) {
    const base = HEADER + index * STRIDE;
    pos.set(this.now[base + F.X], this.now[base + F.Y], this.now[base + F.Z]);
    rot.set(
      this.now[base + F.Qx],
      this.now[base + F.Qy],
      this.now[base + F.Qz],
      this.now[base + F.Qw],
    );
  }
}

export function extractPickupAnchors(sim: { now: Float32Array }): { s: number; x: number }[] {
  const total = Math.min(PICKUP_BOX_COUNT, Math.max(0, Math.round(sim.now[5])));
  const anchors: { s: number; x: number }[] = [];
  for (let i = 0; i < total; i++) {
    const n = BOX_START + i * 4;
    anchors.push({ s: sim.now[n], x: sim.now[n + 1] });
  }
  return anchors;
}

export function createRemoteFromLoading(
  localSim: { road: Road; gates: { s: number; x: number; radius: number }[]; now: Float32Array },
  msg: RaceLoadingMsg,
  localSlot: number,
): RemoteSimulation {
  return new RemoteSimulation({
    road: localSim.road,
    gates: localSim.gates,
    pickupAnchors: extractPickupAnchors(localSim),
    trackId: msg.track,
    laps: msg.laps,
    localSlot,
    combatEnabled: msg.combatEnabled,
    slots: msg.slots,
    gridOrder: msg.gridOrder,
  });
}
