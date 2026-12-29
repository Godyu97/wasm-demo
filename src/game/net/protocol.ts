import { Quaternion, Vector3 } from "three";
import type { Road } from "../simulation";

export const PROTOCOL_VERSION = 1;
export const FRAME_INPUT = 0x01;
export const FRAME_SNAPSHOT = 0x02;
export const INPUT_FRAME_BYTES = 18;
export const SNAPSHOT_FRAME_BYTES = 504;
export const PICKUP_BOX_COUNT = 36;
export const OIL_SLICK_COUNT = 8;
export const MAX_PLAYERS = 8;

export const ROOM_KEY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const ROOM_KEY_SET = new Set(ROOM_KEY_ALPHABET.split(""));
const CONTROL_CHAR_RE = /[\u0000-\u001F\u007F-\u009F]/g;

export const DEFAULT_WS_URL = "wss://fedora.local:3457/ws";

export interface HealthResponse {
  ok: boolean;
  protocolVersion: number;
  serverTimeMs: number;
  activeRooms: number;
  onlinePlayers: number;
  allowSoloStart: boolean;
  tls: boolean;
}

export interface PlayerProfile {
  nickname: string;
  paint: number;
  neon: number;
  tune: number;
  weapon: number;
}

export interface RoomSettings {
  track: number; // -1 (Random) or 0..6
  laps: number; // 1 | 2 | 3
  combatEnabled: boolean;
  aiFill: boolean;
  aiLevel: number; // 0..2
}

export type RoomPhase =
  | "lobby"
  | "loading"
  | "countdown"
  | "racing"
  | "finish_grace"
  | "results"
  | "closed";

export interface SlotInfo {
  slot: number;
  kind: "human" | "ai" | "empty";
  playerId: string | null;
  nickname: string;
  paint: number;
  neon: number;
  tune: number;
  weapon: number;
  ready: boolean;
  connected: boolean;
  aiControlled: boolean;
  offline: boolean;
  reconnectDeadlineMs: number | null;
  pingMs: number;
  isHost: boolean;
}

export interface StandingRow {
  rank: number;
  slot: number;
  kind: "human" | "ai" | "empty";
  nickname: string;
  paint: number;
  neon: number;
  offline: boolean;
  dnf: boolean;
  finishTime: number | null;
  gapSeconds: number | null;
  distance: number;
  bestLap: number | null;
  laps: number[];
  kos: number;
  clashes: number;
  peakSpeedKmh: number;
  gates: number;
  longestChain: number;
  cleanTurns: number;
  draftPasses: number;
  driftBoosts: number;
  nearMisses: number;
}

export interface RaceHighlights {
  fastestLap: { slot: number; nickname: string; time: number } | null;
  mostKos: { slot: number; nickname: string; kos: number } | null;
}

// Server -> Client JSON messages
export interface WelcomeMsg {
  type: "welcome";
  protocolVersion: number;
  roomKey: string;
  playerId: string;
  slot: number;
  sessionToken: string;
  serverTimeMs: number;
  reconnected: boolean;
}

export interface RoomStateMsg {
  type: "room_state";
  roomKey: string;
  phase: RoomPhase;
  hostSlot: number;
  raceId: number;
  allowSoloStart: boolean;
  settings: RoomSettings;
  slots: SlotInfo[];
  humanCount: number;
  serverTimeMs: number;
}

export interface HostChangedMsg {
  type: "host_changed";
  previousHostSlot: number;
  newHostSlot: number;
  newHostNickname: string;
  reason: "left" | "disconnected";
}

export interface RaceLoadingMsg {
  type: "race_loading";
  raceId: number;
  track: number;
  laps: number;
  combatEnabled: boolean;
  aiFill: boolean;
  aiLevel: number;
  gridOrder: number[];
  loadDeadlineMs: number;
  slots: SlotInfo[];
  serverTimeMs: number;
}

export interface RaceCountdownMsg {
  type: "race_countdown";
  raceId: number;
  count: number;
  goAtMs: number;
  serverTimeMs: number;
}

export interface RaceStartedMsg {
  type: "race_started";
  raceId: number;
  track: number;
  laps: number;
  combatEnabled: boolean;
  aiLevel: number;
  tickRate: number;
  snapshotRate: number;
  startedAtMs: number;
  serverTimeMs: number;
}

export interface FinishGraceMsg {
  type: "finish_grace";
  raceId: number;
  leaderSlot: number;
  leaderNickname: string;
  leaderFinishTime: number;
  graceSeconds: number;
  endsAtMs: number;
  serverTimeMs: number;
}

export interface RaceFinishedMsg {
  type: "race_finished";
  raceId: number;
  track: number;
  laps: number;
  returnLobbyAtMs: number;
  serverTimeMs: number;
  standings: StandingRow[];
  highlights: RaceHighlights;
}

export interface ErrorMsg {
  type: "error";
  code: string;
  message: string;
}

export interface PongMsg {
  type: "pong";
  clientTimeMs: number;
  serverTimeMs: number;
}

export type ServerMessage =
  | WelcomeMsg
  | RoomStateMsg
  | HostChangedMsg
  | RaceLoadingMsg
  | RaceCountdownMsg
  | RaceStartedMsg
  | FinishGraceMsg
  | RaceFinishedMsg
  | ErrorMsg
  | PongMsg;

export interface DecodedRider {
  s: number;
  finish: number;
  events: number;
  x: number;
  height: number;
  yaw: number;
  pitch: number;
  lean: number;
  speed: number;
  vx: number;
  steer: number;
  slip: number;
  hp: number;
  stamina: number;
  nitro: number;
  weapon: number;
  item: number;
  boosting: number;
  active: boolean;
  drifting: boolean;
  attackSide: number;
  hitDir: number;
  lap: number;
  flowTier: number;
  phase: number;
  cooldown: number;
  crash: number;
  stun: number;
  shield: number;
  slide: number;
}

export interface DecodedPickup {
  kind: number;
  wait: number;
}

export interface DecodedOilSlick {
  s: number;
  x: number;
  life: number;
}

export interface DecodedSnapshot {
  raceFinished: boolean;
  finishGraceActive: boolean;
  combatEnabled: boolean;
  localSlot: number;
  position: number;
  serverTick: number;
  lastAckSeq: number;
  raceTime: number;
  graceLeft: number;
  raceId: number;
  // Section B: local challenge & HUD telemetry
  draft: number;
  driftCharge: number;
  flow: number;
  flowTier: number;
  nemesis: number;
  brakeNow: boolean;
  chain: number;
  gates: number;
  driftBoosts: number;
  nearMisses: number;
  clashes: number;
  kos: number;
  turnSpeed: number;
  turnDistance: number;
  draftPasses: number;
  // Sections C-E
  riders: DecodedRider[];
  pickups: DecodedPickup[];
  oilSlicks: DecodedOilSlick[];
}

export function normalizeRoomKey(raw: string): string {
  return raw
    .replace(/[\s\-_]+/g, "")
    .toUpperCase()
    .slice(0, 6);
}

export function isValidRoomKey(key: string): boolean {
  if (key.length !== 6) return false;
  for (let i = 0; i < 6; i++) {
    if (!ROOM_KEY_SET.has(key[i])) return false;
  }
  return true;
}

export function sanitizeNickname(raw: string): string {
  return raw.replace(CONTROL_CHAR_RE, "").trim().slice(0, 16);
}

export function defaultNickname(): string {
  const n = Math.floor(1000 + Math.random() * 9000);
  return `Rider-${n}`;
}

export function resolveServerUrls(opts?: {
  envUrl?: string;
  queryServer?: string;
}): { wsUrl: string; healthUrl: string; originUrl: string } {
  const candidate = (opts?.queryServer || opts?.envUrl || DEFAULT_WS_URL).trim();
  let wsUrl = candidate || DEFAULT_WS_URL;

  if (!/^(wss?|https?):\/\//i.test(wsUrl)) {
    wsUrl = "wss://" + wsUrl;
  }
  if (/^https:\/\//i.test(wsUrl)) {
    wsUrl = "wss://" + wsUrl.slice(8);
  } else if (/^http:\/\//i.test(wsUrl)) {
    wsUrl = "ws://" + wsUrl.slice(7);
  }

  try {
    const parsed = new URL(wsUrl);
    if (!parsed.pathname || parsed.pathname === "/") {
      parsed.pathname = "/ws";
    }
    wsUrl = parsed.toString();
    const httpProto = parsed.protocol === "wss:" ? "https:" : "http:";
    const originUrl = `${httpProto}//${parsed.host}`;
    const healthUrl = `${originUrl}/health`;
    return { wsUrl, healthUrl, originUrl };
  } catch {
    return {
      wsUrl: DEFAULT_WS_URL,
      healthUrl: "https://fedora.local:3457/health",
      originUrl: "https://fedora.local:3457",
    };
  }
}

export function encodeInputFrame(
  seq: number,
  clientTick: number,
  heldMask: number,
  pressedMask: number,
  steer: number,
  gas: number,
  brake: number,
): ArrayBuffer {
  const buf = new ArrayBuffer(INPUT_FRAME_BYTES);
  const v = new DataView(buf);
  v.setUint8(0, FRAME_INPUT);
  v.setUint8(1, 0);
  v.setUint16(2, heldMask & 0xffff, true);
  v.setUint32(4, seq >>> 0, true);
  v.setUint32(8, clientTick >>> 0, true);
  v.setUint16(12, pressedMask & 0xffff, true);
  v.setInt16(14, Math.round(Math.max(-1, Math.min(1, steer)) * 32767), true);
  v.setUint8(16, Math.round(Math.max(0, Math.min(1, gas)) * 255));
  v.setUint8(17, Math.round(Math.max(0, Math.min(1, brake)) * 255));
  return buf;
}

const decodeSigned2 = (code: number) => (code === 1 ? 1 : code === 2 ? -1 : 0);

export function decodeSnapshotFrame(input: ArrayBuffer | Uint8Array): DecodedSnapshot | null {
  const bytes =
    input instanceof Uint8Array
      ? new DataView(input.buffer, input.byteOffset, input.byteLength)
      : new DataView(input);
  if (bytes.byteLength !== SNAPSHOT_FRAME_BYTES) return null;
  if (bytes.getUint8(0) !== FRAME_SNAPSHOT) return null;

  const flags = bytes.getUint8(1);
  const localSlot = bytes.getUint8(2) & 0x07;
  const position = bytes.getUint8(3);
  const serverTick = bytes.getUint32(4, true);
  const lastAckSeq = bytes.getUint32(8, true);
  const raceTime = bytes.getFloat32(12, true);
  const graceLeft = bytes.getFloat32(16, true);
  const raceId = bytes.getUint16(20, true);

  // Section B (24..48)
  const draft = bytes.getUint8(24) / 255;
  const driftCharge = bytes.getUint8(25) / 255;
  const flow = bytes.getUint8(26) / 255;
  const flowTier = bytes.getUint8(27);
  const nemesis = bytes.getInt8(28);
  const brakeNow = bytes.getUint8(29) !== 0;
  const chain = bytes.getUint16(30, true);
  const gates = bytes.getUint16(32, true);
  const driftBoosts = bytes.getUint16(34, true);
  const nearMisses = bytes.getUint16(36, true);
  const clashes = bytes.getUint16(38, true);
  const kos = bytes.getUint16(40, true);
  const turnSpeed = bytes.getInt16(42, true) * 0.1;
  const turnDistance = bytes.getUint16(44, true) * 0.1;
  const draftPasses = bytes.getUint16(46, true);

  // Section C: 8 riders (48..368)
  const riders: DecodedRider[] = new Array(MAX_PLAYERS);
  for (let i = 0; i < MAX_PLAYERS; i++) {
    const base = 48 + i * 40;
    const packedState = bytes.getUint8(base + 32);
    const packedSideHit = bytes.getUint8(base + 33);
    riders[i] = {
      s: bytes.getFloat32(base, true),
      finish: bytes.getFloat32(base + 4, true),
      events: bytes.getUint32(base + 8, true),
      x: bytes.getInt16(base + 12, true) / 256,
      height: bytes.getUint16(base + 14, true) / 256,
      yaw: bytes.getInt16(base + 16, true) / 4096,
      pitch: bytes.getInt16(base + 18, true) / 4096,
      lean: bytes.getInt16(base + 20, true) / 4096,
      speed: bytes.getUint16(base + 22, true) / 256,
      vx: bytes.getInt16(base + 24, true) / 256,
      steer: bytes.getInt16(base + 26, true) / 4096,
      slip: bytes.getUint8(base + 28) / 255,
      hp: bytes.getUint8(base + 29) * (100 / 255),
      stamina: bytes.getUint8(base + 30) * (100 / 255),
      nitro: bytes.getUint8(base + 31) * (100 / 255),
      weapon: packedState & 0x03,
      item: (packedState >> 2) & 0x07,
      boosting: (packedState >> 5) & 1,
      active: ((packedState >> 6) & 1) === 1,
      drifting: ((packedState >> 7) & 1) === 1,
      attackSide: decodeSigned2(packedSideHit & 0x03),
      hitDir: decodeSigned2((packedSideHit >> 2) & 0x03),
      lap: Math.max(1, (packedSideHit >> 4) & 0x03),
      flowTier: (packedSideHit >> 6) & 0x03,
      phase: bytes.getInt8(base + 34) / 60,
      cooldown: bytes.getUint8(base + 35) / 50,
      crash: bytes.getUint8(base + 36) / 50,
      stun: bytes.getUint8(base + 37) / 100,
      shield: bytes.getUint8(base + 38) / 50,
      slide: bytes.getUint8(base + 39) / 50,
    };
  }

  // Section D: 36 pickup boxes (368..440)
  const pickups: DecodedPickup[] = new Array(PICKUP_BOX_COUNT);
  for (let b = 0; b < PICKUP_BOX_COUNT; b++) {
    const base = 368 + b * 2;
    pickups[b] = {
      kind: bytes.getUint8(base),
      wait: bytes.getUint8(base + 1) / 50,
    };
  }

  // Section E: 8 oil slicks (440..504)
  const oilSlicks: DecodedOilSlick[] = new Array(OIL_SLICK_COUNT);
  for (let i = 0; i < OIL_SLICK_COUNT; i++) {
    const base = 440 + i * 8;
    oilSlicks[i] = {
      s: bytes.getFloat32(base, true),
      x: bytes.getInt16(base + 4, true) / 256,
      life: bytes.getUint16(base + 6, true) / 256,
    };
  }

  return {
    raceFinished: (flags & 1) !== 0,
    finishGraceActive: (flags & 2) !== 0,
    combatEnabled: (flags & 4) !== 0,
    localSlot,
    position,
    serverTick,
    lastAckSeq,
    raceTime,
    graceLeft,
    raceId,
    draft,
    driftCharge,
    flow,
    flowTier,
    nemesis,
    brakeNow,
    chain,
    gates,
    driftBoosts,
    nearMisses,
    clashes,
    kos,
    turnSpeed,
    turnDistance,
    draftPasses,
    riders,
    pickups,
    oilSlicks,
  };
}

export function reconstructWorldPose(
  road: Road,
  s: number,
  x: number,
  height: number,
  yaw: number,
  pitch: number,
  outPos: Vector3,
  outQuat: Quaternion,
) {
  const cx = road.sample(s, 0);
  const cy = road.sample(s, 1);
  const cz = road.sample(s, 2);
  const tx = road.sample(s, 3);
  const tz = road.sample(s, 4);
  const roadPitch = road.sample(s, 5);
  outPos.set(cx - tz * x, cy + height, cz + tx * x);
  const hy = (Math.atan2(-tx, -tz) + yaw) * 0.5;
  const hp = (roadPitch + pitch) * 0.5;
  const sy = Math.sin(hy);
  const cy_ = Math.cos(hy);
  const sx = Math.sin(hp);
  const cx_ = Math.cos(hp);
  outQuat.set(cy_ * sx, sy * cx_, -sy * sx, cy_ * cx_);
}

const ERROR_TEXT: Record<string, [string, string]> = {
  PROTOCOL_MISMATCH: [
    "Client version updated — please reload the page.",
    "客户端版本已更新，请刷新页面。",
  ],
  INVALID_ROOM_KEY: [
    "Invalid Room Key. Enter 6 letters/digits (no 0/O/1/I/L).",
    "房间号格式无效，请输入 6 位有效字母数字。",
  ],
  ROOM_NOT_FOUND: ["Room does not exist or has closed.", "房间不存在或已关闭。"],
  ROOM_FULL: ["Room is full (max 8 players).", "房间已满（最多 8 人）。"],
  RACE_IN_PROGRESS: [
    "Race is already in progress — wait for it to return to lobby.",
    "比赛进行中，请等待本局结束返回大厅。",
  ],
  NOT_IN_ROOM: ["You are not currently in a room.", "当前未加入任何房间。"],
  ALREADY_IN_ROOM: ["Already in a room.", "已在房间中。"],
  NOT_HOST: ["Only the room host can do that.", "只有房主可以执行该操作。"],
  NOT_ENOUGH_PLAYERS: [
    "Need at least 2 human players to start.",
    "至少需要 2 名真人玩家才能开赛。",
  ],
  PLAYERS_NOT_READY: [
    "Waiting for all players to ready up.",
    "仍有玩家尚未准备。",
  ],
  INVALID_STATE: ["Action not available in the current phase.", "当前阶段无法执行此操作。"],
  INVALID_SETTINGS: ["Invalid room settings.", "房间配置参数无效。"],
  INVALID_PROFILE: ["Invalid nickname or bike settings.", "昵称或车辆配置无效。"],
  INVALID_SLOT: ["Cannot kick that slot.", "无法移出该席位。"],
  SESSION_EXPIRED: [
    "Reconnect window expired (30s). Please join again.",
    "重连窗口已过期（30 秒），请重新加入房间。",
  ],
  KICKED: ["You were removed from the room by the host.", "你已被房主移出房间。"],
  ROOM_CLOSED: ["Room closed due to inactivity.", "房间因闲置超时已关闭。"],
  RATE_LIMITED: ["Too many requests — please slow down.", "操作过于频繁，请稍后再试。"],
  INVALID_MESSAGE: ["Protocol error — invalid message.", "通信消息格式错误。"],
  CONNECTION_FAILED: [
    "Cannot reach the online race server.",
    "无法连接到在线对战服务器。",
  ],
};

export function formatError(code: string, zh: boolean, fallback?: string): string {
  const entry = ERROR_TEXT[code];
  if (entry) return zh ? entry[1] : entry[0];
  return fallback || (zh ? `连接错误 (${code})` : `Server error (${code})`);
}
