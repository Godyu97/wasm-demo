import type { Camera } from "three";
import { Pad } from "./gamepad";
import { Synth } from "./audio";
import { Control as C, Simulation, Field, HEADER, STRIDE, type RaceView } from "./simulation";
import {
  cups,
  routes,
  records,
  cupLaps,
  readProfile,
  readTrace,
  standings,
  type CupId,
  type EventType,
  type Sample,
} from "./progress";
import {
  defaultNickname,
  formatError,
  isValidRoomKey,
  normalizeRoomKey,
  sanitizeNickname,
  type DecodedSnapshot,
  type PlayerProfile,
  type RaceFinishedMsg,
  type RaceLoadingMsg,
  type RoomSettings,
  type RoomStateMsg,
  type ServerMessage,
} from "./net/protocol";
import {
  MotoNetClient,
  checkServerHealth,
  clearOnlineSession,
  readSavedOnlineSession,
  type ConnectionState,
  type HealthCheckResult,
} from "./net/client";
import { RemoteSimulation, createRemoteFromLoading } from "./net/remoteSim";

export type Mode =
  | "ready"
  | "cup"
  | "tracks"
  | "garage"
  | "settings"
  | "racing"
  | "paused"
  | "controls"
  | "finished"
  | "online_entry"
  | "lobby"
  | "online_loading"
  | "online_racing"
  | "online_paused"
  | "online_controls"
  | "online_settings"
  | "online_finished";

const keys: Record<string, C> = {
  KeyA: C.Left,
  ArrowLeft: C.Left,
  KeyD: C.Right,
  ArrowRight: C.Right,
  KeyW: C.Gas,
  ArrowUp: C.Gas,
  KeyS: C.Brake,
  ArrowDown: C.Brake,
  ShiftLeft: C.Nitro,
  ShiftRight: C.Nitro,
  KeyK: C.Nitro,
  KeyJ: C.StrikeLeft,
  KeyL: C.StrikeRight,
  KeyE: C.Use,
  Space: C.Use,
  KeyQ: C.Switch,
};

import { paint, neon } from "./types";
export { paint, neon };
export const actions = [
  "Left",
  "Right",
  "Throttle",
  "Brake",
  "Nitro",
  "Attack left",
  "Attack right",
  "Weapon",
  "Item",
];
const defaults = ["KeyA", "KeyD", "KeyW", "KeyS", "KeyK", "KeyJ", "KeyL", "KeyQ", "KeyE"];
const storage = "motorush.v1";
const profileKey = "motorush.series.v1";
const nicknameKey = "motorush.nickname.v1";
const ghostKey = (track: number) => "motorush.ghost.v1." + track;
function load(key: string) {
  try {
    return localStorage.getItem(key);
  } catch {
    return null;
  }
}
export const keyName = (s: string) => s.replace(/^Key|^Digit/, "").replace(/^Arrow/, "");
export const countdownDuration = 3;

export class Session {
  config = {
    track: 0,
    body: 0,
    lights: 0,
    weapon: 0,
    quality: matchMedia("(pointer:coarse)").matches ? 1 : 2,
    volume: [80, 40, 80],
    opacity: 80,
    bindings: [...defaults],
    best: records(),
    lap: records(),
  };
  readonly pad = new Pad();
  readonly touch = matchMedia("(pointer:coarse)").matches;
  readonly profile = readProfile(load(profileKey), navigator.language.startsWith("zh"), this.touch);
  event: EventType = "quick";
  selection: "quick" | "trial" = "quick";
  cupId: CupId = 0;
  round = 0;
  countdown = 0;
  armed = false;
  bestBefore = 0;
  newBest = false;
  newPaint = false;
  newBadge = false;
  ghost: Sample[] = [];
  private traces = new Map<number, Sample[]>();
  private sampleInterval = 50;
  private touchSteer: number | null = null;
  private touchHeld = 0;
  private driving = new Map<string, C>();
  private recording: Sample[] = [];

  // Online multiplayer state
  readonly net: MotoNetClient;
  private remoteSim: RemoteSimulation | null = null;
  stageVersion = 0;
  nickname: string;
  pendingRoomKey = "";
  onlineRoom: RoomStateMsg | null = null;
  onlineLoading: RaceLoadingMsg | null = null;
  onlineResults: RaceFinishedMsg | null = null;
  onlineSlot = 0;
  onlineRaceId = 0;
  onlineTrackId = 0;
  onlineGoAtMs = 0;
  onlineGraceEndsAtMs = 0;
  onlineGraceLeader = "";
  onlineReturnAtMs = 0;
  onlineReturnedVote = false;
  onlineCountdownActive = false;
  onlineError = "";
  onlineTlsError = false;
  onlineToast = "";
  onlineBusy = false;
  onlineConnState: ConnectionState = "idle";
  onlinePingMs = 0;
  onlineWeakNet = false;
  onlineHealth: HealthCheckResult | null = null;
  onlineChangedSettings: string[] = [];
  private toastTimer: ReturnType<typeof setTimeout> | null = null;
  private changedTimer: ReturnType<typeof setTimeout> | null = null;
  private loadFallbackTimer: ReturnType<typeof setTimeout> | null = null;
  private loadedAckRaceId = 0;
  private pendingLaunch = false;
  private wasLocalFinished = false;
  private onlineInputPressed = 0;

  get sim(): RaceView {
    return this.remoteSim ?? this.localSim;
  }

  get isOnlineMode() {
    return (
      this.mode === "online_entry" ||
      this.mode === "lobby" ||
      this.mode === "online_loading" ||
      this.mode === "online_racing" ||
      this.mode === "online_paused" ||
      this.mode === "online_controls" ||
      this.mode === "online_settings" ||
      this.mode === "online_finished"
    );
  }

  get isOnlineRace() {
    return (
      this.mode === "online_loading" ||
      this.mode === "online_racing" ||
      this.mode === "online_paused" ||
      this.mode === "online_controls" ||
      this.mode === "online_settings" ||
      this.mode === "online_finished"
    );
  }

  get isWorldLive() {
    return (
      this.mode === "racing" ||
      this.mode === "online_racing" ||
      this.mode === "online_paused" ||
      this.mode === "online_controls" ||
      this.mode === "online_settings"
    );
  }

  get isSpectating() {
    return !!this.remoteSim && this.remoteSim.viewSlot !== this.remoteSim.localSlot;
  }

  get isLocalFinishedOnline() {
    return !!this.remoteSim && this.remoteSim.localFinished;
  }

  setTouch(held: number, axis: number | null) {
    if (this.mode !== "racing" && this.mode !== "online_racing") return;
    this.pad.active = false;
    const tapped = held & ~this.touchHeld;
    if (tapped & C.Nitro && this.countdown > 0 && this.countdown <= 1) {
      this.armed = true;
      if (this.mode === "online_racing") this.pendingLaunch = true;
    }
    if (this.mode === "online_racing") this.onlineInputPressed |= tapped;
    else this.sim.pressed |= tapped;
    this.touchHeld = held;
    this.touchSteer = axis;
  }
  private clearTouch() {
    this.touchSteer = null;
    this.touchHeld = 0;
  }
  get track() {
    if (this.isOnlineRace) return this.onlineTrackId;
    return !this.showroom && this.event === "cup"
      ? (cups[this.cupId].tracks[this.round] ?? this.config.track)
      : this.config.track;
  }
  get activeCup(): CupId {
    return this.showroom ? this.profile.cup : this.cupId;
  }
  get cupSpec() {
    return cups[this.activeCup];
  }
  cupRounds(id: CupId = this.activeCup) {
    return id === 1 ? this.profile.worldRounds : this.profile.rounds;
  }
  get unlocked() {
    return this.profile.medal > 0 && this.profile.medal <= 3;
  }
  get worldUnlocked() {
    return this.profile.worldMedal > 0 && this.profile.worldMedal <= 3;
  }
  get records() {
    if (this.event === "trial") return this.profile.trial;
    return [this.profile.single, this.profile.double, this.config.best][this.sim.now[3] - 1];
  }
  label(en: string, zh: string) {
    return this.profile.zh ? zh : en;
  }
  capture = -1;
  notice = "";
  rotate(dx: number) {
    this.angle += dx * 0.012;
  }
  quality(tier: number) {
    this.tier = tier;
  }
  tier = 2;
  angle = 0;
  history: number[] = [];
  get showroom() {
    return (
      ["ready", "garage", "tracks", "cup", "online_entry", "lobby"].includes(this.mode) ||
      (["controls", "settings"].includes(this.mode) && this.previous === "ready")
    );
  }
  changeProfile(changes: Partial<typeof this.profile>) {
    Object.assign(this.profile, changes);
    this.save();
  }
  save() {
    this.localSim.slotPaint[0] = paint[this.config.body];
    this.localSim.slotNeon[0] = neon[this.config.lights];
    try {
      localStorage.setItem(profileKey, JSON.stringify(this.profile));
      localStorage.setItem(storage, JSON.stringify(this.config));
    } catch {}
    this.refresh();
  }
  setNickname(raw: string) {
    const clean = sanitizeNickname(raw);
    this.nickname = clean;
    try {
      if (clean) localStorage.setItem(nicknameKey, clean);
    } catch {}
    this.refresh();
  }
  setPendingRoomKey(raw: string) {
    this.pendingRoomKey = normalizeRoomKey(raw);
  }
  onlineProfile(): PlayerProfile {
    const clean = sanitizeNickname(this.nickname) || defaultNickname();
    if (!this.nickname) this.setNickname(clean);
    return {
      nickname: clean,
      paint: this.config.body,
      neon: this.config.lights,
      tune: this.profile.tune,
      weapon: this.config.weapon,
    };
  }
  select(track: number) {
    this.config.track = track;
    this.localSim.configure(track, this.config.weapon);
    this.save();
  }
  tracks(event: "quick" | "trial") {
    this.selection = event;
    if (this.mode === "finished") this.localSim.configure(this.config.track, this.config.weapon);
    this.navigate("tracks");
  }
  navigate(mode: Mode) {
    if (mode === "settings" || mode === "controls") {
      this.previous = this.mode === "racing" ? "racing" : this.showroom ? "ready" : "paused";
    } else if (mode === "online_settings" || mode === "online_controls") {
      this.previous = this.mode === "online_racing" ? "online_racing" : "online_paused";
    }
    this.capture = -1;
    this.notice = "";
    this.clearTouch();
    this.sim.held = this.sim.pressed = 0;
    this.mode = mode;
    this.refresh();
  }
  rebind(i: number) {
    this.capture = i;
    this.notice = "";
    this.refresh();
  }
  restore() {
    this.config.bindings = [...defaults];
    this.capture = -1;
    this.notice = "";
    this.save();
  }

  mode: Mode = "ready";
  previous: Mode = "ready";
  sound = true;
  synth?: Synth;
  hud?: (camera: Camera) => void;
  subscribe(listener: (camera: Camera) => void) {
    this.hud = listener;
    return () => {
      this.hud = undefined;
    };
  }
  resetView = true;

  constructor(
    private readonly localSim: Simulation,
    private onChange: (mode: Mode, sound: boolean) => void,
  ) {
    try {
      const data = JSON.parse(load(storage) || "null");
      if (data) {
        data.best = records(data.best);
        data.lap = records(data.lap);
      }
      if (
        data &&
        Object.entries(this.config).every(([k, v]) =>
          Array.isArray(v)
            ? Array.isArray(data[k]) &&
              data[k].length === v.length &&
              v.every((x, i) =>
                typeof x === "number"
                  ? Number.isFinite(data[k][i]) && data[k][i] >= 0
                  : typeof data[k][i] === "string",
              )
            : Number.isInteger(data[k]) &&
              data[k] >= 0 &&
              data[k] <=
                ({
                  track: routes.length - 1,
                  body: this.unlocked ? 6 : 5,
                  lights: 5,
                  weapon: 3,
                  quality: 3,
                  opacity: 100,
                }[k] ?? 0),
        )
      )
        this.config = data;
    } catch {}
    this.cupId = this.profile.cup;
    this.localSim.slotPaint[0] = paint[this.config.body];
    this.localSim.slotNeon[0] = neon[this.config.lights];
    this.localSim.configure(this.config.track, this.config.weapon);

    const savedNick = sanitizeNickname(load(nicknameKey) || "");
    this.nickname = savedNick || defaultNickname();
    if (!savedNick) {
      try {
        localStorage.setItem(nicknameKey, this.nickname);
      } catch {}
    }

    const params =
      typeof window !== "undefined" ? new URLSearchParams(window.location.search) : null;
    const serverOverride = params?.get("server") || undefined;
    const roomParam = params?.get("room");
    if (roomParam) {
      this.pendingRoomKey = normalizeRoomKey(roomParam);
    }

    this.net = new MotoNetClient(
      {
        onStateChange: (state, reason) => this.handleNetState(state, reason),
        onMessage: (msg) => this.handleServerMessage(msg),
        onSnapshot: (snap, at) => this.handleSnapshot(snap, at),
        onPingUpdate: (pingMs, weakNetwork) => {
          this.onlinePingMs = pingMs;
          this.onlineWeakNet = weakNetwork;
          if (this.mode === "lobby" || this.mode === "online_entry") this.refresh();
        },
      },
      serverOverride,
    );
  }

  // Triggered once after mount to handle auto-reconnect or ?room=<KEY> invite links
  checkInitialOnlineFlow() {
    const saved = readSavedOnlineSession();
    if (saved) {
      this.onlineBusy = true;
      this.onlineError = "";
      this.onlineTlsError = false;
      this.mode = "online_entry";
      this.pendingRoomKey = saved.roomKey;
      this.refresh();
      this.net.setServerUrl(saved.wsUrl);
      this.net
        .connect()
        .then(() => {
          this.net.reconnectRoom(saved.roomKey, saved.sessionToken);
        })
        .catch(() => {
          clearOnlineSession();
          this.onlineBusy = false;
          if (this.pendingRoomKey && isValidRoomKey(this.pendingRoomKey)) {
            void this.joinOnlineRoom(this.pendingRoomKey);
          } else {
            this.mode = "ready";
            this.refresh();
          }
        });
      return;
    }

    if (this.pendingRoomKey && isValidRoomKey(this.pendingRoomKey)) {
      this.openOnlineEntry();
      void this.joinOnlineRoom(this.pendingRoomKey);
    }
  }

  private showToast(msg: string, ms = 3200) {
    this.onlineToast = msg;
    if (this.toastTimer) clearTimeout(this.toastTimer);
    this.toastTimer = setTimeout(() => {
      this.onlineToast = "";
      this.refresh();
    }, ms);
    this.refresh();
  }

  async openOnlineEntry() {
    this.onlineError = "";
    this.onlineTlsError = false;
    this.onlineBusy = false;
    this.mode = "online_entry";
    this.refresh();
    void this.probeOnlineHealth();
  }

  async probeOnlineHealth(): Promise<HealthCheckResult> {
    const res = await checkServerHealth(this.net.healthUrl);
    this.onlineHealth = res;
    if (!res.ok && res.tlsError) {
      this.onlineTlsError = true;
    } else if (res.ok) {
      this.onlineTlsError = false;
    }
    this.refresh();
    return res;
  }

  private async ensureConnected(): Promise<boolean> {
    this.onlineError = "";
    this.onlineTlsError = false;
    this.onlineBusy = true;
    this.refresh();
    try {
      await this.net.connect();
      return true;
    } catch {
      const health = await checkServerHealth(this.net.healthUrl, 3000);
      this.onlineHealth = health;
      this.onlineBusy = false;
      this.onlineTlsError = !!health.tlsError;
      this.onlineError = health.tlsError
        ? this.label(
            "TLS certificate not trusted yet. Open the server health page once and trust the certificate, then retry.",
            "当前浏览器尚未信任联机服务器证书，请先打开健康检查页信任证书后再重试。",
          )
        : formatError("CONNECTION_FAILED", this.profile.zh);
      this.refresh();
      return false;
    }
  }

  async createOnlineRoom() {
    const cleanNick = sanitizeNickname(this.nickname);
    if (!cleanNick) {
      this.onlineError = this.label("Please enter a nickname (1–16 chars).", "请输入 1–16 字昵称。");
      this.refresh();
      return;
    }
    this.setNickname(cleanNick);
    if (!(await this.ensureConnected())) return;
    this.net.createRoom(this.onlineProfile());
  }

  async joinOnlineRoom(rawKey: string) {
    const key = normalizeRoomKey(rawKey);
    this.pendingRoomKey = key;
    if (!isValidRoomKey(key)) {
      this.onlineError = formatError("INVALID_ROOM_KEY", this.profile.zh);
      this.refresh();
      return;
    }
    const cleanNick = sanitizeNickname(this.nickname);
    if (!cleanNick) {
      this.onlineError = this.label("Please enter a nickname (1–16 chars).", "请输入 1–16 字昵称。");
      this.refresh();
      return;
    }
    this.setNickname(cleanNick);
    if (!(await this.ensureConnected())) return;
    this.net.joinRoom(key, this.onlineProfile());
  }

  leaveOnlineRoom(goHome = false) {
    this.clearLoadFallback();
    this.net.leaveRoom();
    this.remoteSim = null;
    this.onlineRoom = null;
    this.onlineLoading = null;
    this.onlineResults = null;
    this.onlineGraceEndsAtMs = 0;
    this.onlineGraceLeader = "";
    this.onlineGoAtMs = 0;
    this.onlineCountdownActive = false;
    this.onlineBusy = false;
    this.onlineError = "";
    this.pendingRoomKey = "";
    this.stageVersion++;
    this.localSim.configure(this.config.track, this.config.weapon);
    this.resetView = true;
    this.mode = goHome ? "ready" : "online_entry";
    if (typeof window !== "undefined" && window.location.search.includes("room=")) {
      const url = new URL(window.location.href);
      url.searchParams.delete("room");
      window.history.replaceState({}, "", url.toString());
    }
    this.refresh();
  }

  updateOnlineProfile(changes: Partial<PlayerProfile>) {
    if (changes.nickname !== undefined) this.setNickname(changes.nickname);
    if (changes.paint !== undefined) this.config.body = changes.paint;
    if (changes.neon !== undefined) this.config.lights = changes.neon;
    if (changes.weapon !== undefined) this.config.weapon = changes.weapon;
    if (changes.tune !== undefined) this.profile.tune = changes.tune;
    this.save();
    if (this.mode === "lobby") {
      this.net.updateProfile(changes);
    }
  }

  updateOnlineSettings(settings: Partial<RoomSettings>) {
    if (this.mode === "lobby") {
      this.net.updateSettings(settings);
    }
  }

  toggleOnlineReady() {
    if (this.mode !== "lobby" || !this.onlineRoom) return;
    const me = this.onlineRoom.slots[this.onlineSlot];
    if (!me || me.isHost) return;
    this.net.setReady(!me.ready);
  }

  kickOnlinePlayer(slot: number) {
    if (this.mode === "lobby") this.net.kickPlayer(slot);
  }

  startOnlineRace() {
    if (this.mode !== "lobby") return;
    this.onlineError = "";
    this.net.startRace();
  }

  returnOnlineLobby() {
    if (this.mode !== "online_finished") return;
    this.onlineReturnedVote = true;
    this.net.returnLobby();
    this.refresh();
  }

  cycleOnlineSpectate(dir: 1 | -1) {
    if (!this.remoteSim || !this.remoteSim.localFinished) return;
    this.remoteSim.cycleSpectate(dir);
    this.refresh();
  }

  spectateInfo(): { canSpectate: boolean; targetName: string; isSelf: boolean; isBot: boolean } {
    if (!this.remoteSim || !this.remoteSim.localFinished) {
      return { canSpectate: false, targetName: "", isSelf: true, isBot: false };
    }
    const list = this.remoteSim.spectatableSlots();
    const view = this.remoteSim.viewSlot;
    return {
      canSpectate: list.length > 1,
      targetName: this.remoteSim.slotNames[view] || "",
      isSelf: view === this.remoteSim.localSlot,
      isBot: this.remoteSim.slotIsBot[view],
    };
  }

  notifyStageLoaded() {
    if (this.mode === "online_loading" && this.onlineRaceId > 0 && this.loadedAckRaceId !== this.onlineRaceId) {
      this.loadedAckRaceId = this.onlineRaceId;
      this.clearLoadFallback();
      this.net.clientLoaded(this.onlineRaceId);
    }
  }

  private clearLoadFallback() {
    if (this.loadFallbackTimer) {
      clearTimeout(this.loadFallbackTimer);
      this.loadFallbackTimer = null;
    }
  }

  private handleNetState(state: ConnectionState, reason?: string) {
    this.onlineConnState = state;
    if (state === "error" && reason === "SESSION_EXPIRED") {
      this.remoteSim = null;
      this.onlineRoom = null;
      this.onlineLoading = null;
      this.onlineResults = null;
      this.onlineBusy = false;
      this.onlineError = formatError("SESSION_EXPIRED", this.profile.zh);
      this.mode = "online_entry";
      this.stageVersion++;
    }
    this.refresh();
  }

  private handleServerMessage(msg: ServerMessage) {
    switch (msg.type) {
      case "welcome": {
        this.onlineBusy = false;
        this.onlineError = "";
        this.onlineSlot = msg.slot;
        this.pendingRoomKey = msg.roomKey;
        if (msg.reconnected) {
          this.showToast(this.label("Reconnected to room!", "已重新连接房间！"));
        }
        break;
      }
      case "room_state": {
        this.onlineBusy = false;
        const prevSettings = this.onlineRoom?.settings;
        if (prevSettings && msg.phase === "lobby") {
          const diffs: string[] = [];
          if (prevSettings.track !== msg.settings.track) diffs.push("track");
          if (prevSettings.laps !== msg.settings.laps) diffs.push("laps");
          if (prevSettings.combatEnabled !== msg.settings.combatEnabled) diffs.push("combat");
          if (
            prevSettings.aiFill !== msg.settings.aiFill ||
            prevSettings.aiLevel !== msg.settings.aiLevel
          )
            diffs.push("ai");
          if (diffs.length) {
            this.onlineChangedSettings = diffs;
            if (this.changedTimer) clearTimeout(this.changedTimer);
            this.changedTimer = setTimeout(() => {
              this.onlineChangedSettings = [];
              this.refresh();
            }, 1600);
          }
        }
        this.onlineRoom = msg;
        if (this.remoteSim) {
          this.remoteSim.applySlots(msg.slots);
        }
        if (msg.phase === "lobby") {
          const wasInRace = this.isOnlineRace;
          this.clearLoadFallback();
          this.remoteSim = null;
          this.onlineLoading = null;
          this.onlineResults = null;
          this.onlineGraceEndsAtMs = 0;
          this.onlineGraceLeader = "";
          this.onlineGoAtMs = 0;
          this.onlineCountdownActive = false;
          this.onlineReturnedVote = false;
          if (wasInRace) {
            this.stageVersion++;
            this.localSim.configure(this.config.track, this.config.weapon);
            this.resetView = true;
          }
          this.mode = "lobby";
          this.refresh();
        } else {
          this.refresh();
        }
        break;
      }
      case "host_changed": {
        this.showToast(
          this.label(
            `Host transferred to ${msg.newHostNickname}`,
            `房主已变更为 ${msg.newHostNickname}`,
          ),
        );
        break;
      }
      case "race_loading": {
        this.onlineLoading = msg;
        this.onlineRaceId = msg.raceId;
        this.onlineTrackId = msg.track;
        this.onlineResults = null;
        this.onlineGraceEndsAtMs = 0;
        this.onlineGraceLeader = "";
        this.onlineGoAtMs = 0;
        this.onlineCountdownActive = false;
        this.onlineReturnedVote = false;
        this.armed = false;
        this.pendingLaunch = false;
        this.wasLocalFinished = false;
        this.onlineInputPressed = 0;
        this.history = [];
        this.loadedAckRaceId = 0;
        this.net.resetInputSequence();

        // Configure local WASM sim for this track so we have exact Road, gates & pickup box anchors
        this.localSim.configure(
          msg.track,
          this.config.weapon,
          msg.aiLevel,
          msg.laps,
          false,
          this.profile.tune,
        );
        this.remoteSim = createRemoteFromLoading(this.localSim, msg, this.onlineSlot);
        this.stageVersion++;
        this.resetView = true;
        this.mode = "online_loading";
        this.clearLoadFallback();
        // Safety fallback: ensure client_loaded is always sent even if WebGL takes extra time
        this.loadFallbackTimer = setTimeout(() => this.notifyStageLoaded(), 1500);
        this.refresh();
        break;
      }
      case "race_countdown": {
        if (msg.raceId !== this.onlineRaceId) return;
        this.onlineGoAtMs = msg.goAtMs;
        this.onlineCountdownActive = true;
        this.countdown = Math.max(0.05, (msg.goAtMs - this.net.estimatedServerTimeMs()) / 1000);
        if (this.mode === "online_loading") {
          this.mode = "online_racing";
          this.refresh();
        }
        if (this.sound) this.synth?.lights(msg.count);
        break;
      }
      case "race_started": {
        if (msg.raceId !== this.onlineRaceId) return;
        this.onlineCountdownActive = false;
        this.countdown = 0;
        if (this.mode === "online_loading") {
          this.mode = "online_racing";
          this.refresh();
        }
        if (this.sound) this.synth?.lights(0);
        break;
      }
      case "finish_grace": {
        if (msg.raceId !== this.onlineRaceId) return;
        this.onlineGraceEndsAtMs = msg.endsAtMs;
        this.onlineGraceLeader = msg.leaderNickname;
        this.refresh();
        break;
      }
      case "race_finished": {
        if (msg.raceId !== this.onlineRaceId) return;
        this.onlineResults = msg;
        this.onlineReturnAtMs = msg.returnLobbyAtMs;
        this.onlineReturnedVote = false;
        this.onlineGraceEndsAtMs = 0;
        this.onlineCountdownActive = false;
        this.countdown = 0;
        this.remoteSim?.resetViewToLocal();
        this.mode = "online_finished";
        this.refresh();
        const myRow = msg.standings.find((r) => r.slot === this.onlineSlot);
        if (this.sound) this.synth?.finish(myRow?.rank === 1);
        break;
      }
      case "error": {
        this.onlineBusy = false;
        const text = formatError(msg.code, this.profile.zh, msg.message);
        if (msg.code === "KICKED" || msg.code === "ROOM_CLOSED" || msg.code === "SESSION_EXPIRED") {
          this.clearLoadFallback();
          this.remoteSim = null;
          this.onlineRoom = null;
          this.onlineLoading = null;
          this.onlineResults = null;
          this.onlineError = text;
          this.stageVersion++;
          this.mode = "online_entry";
          this.net.disconnect(true);
          this.refresh();
        } else if (this.mode === "lobby") {
          this.showToast(text, 3800);
        } else {
          this.onlineError = text;
          this.refresh();
        }
        break;
      }
    }
  }

  private handleSnapshot(snap: DecodedSnapshot, receivedAtMs: number) {
    if (!this.remoteSim || snap.raceId !== this.onlineRaceId) return;
    this.remoteSim.pushSnapshot(snap, receivedAtMs);
  }

  private refresh() {
    if (this.mode === "racing" || this.mode === "online_racing") {
      for (const control of this.driving.values()) this.sim.held |= control;
    }
    this.onChange(this.mode, this.sound);
    const audioActive = this.sound && this.isWorldLive;
    if (audioActive && !this.synth && window.AudioContext) {
      try {
        this.synth = new Synth();
      } catch {
        this.sound = false;
        this.onChange(this.mode, false);
      }
    }
    this.synth?.mix(this.config.volume);
    this.synth?.enable(audioActive);
  }

  start(event: EventType = "quick") {
    this.remoteSim = null;
    const { config, profile } = this;
    this.event = event;
    if (event === "cup") {
      this.cupId = profile.cup;
      const spec = cups[this.cupId];
      if (this.cupRounds(this.cupId).length === spec.tracks.length) {
        if (this.cupId === 1) profile.worldRounds = [];
        else profile.rounds = [];
      }
      const rounds = this.cupRounds(this.cupId);
      if (!rounds.length) {
        if (this.cupId === 1) profile.worldCupLevel = profile.level;
        else profile.cupLevel = profile.level;
      }
      this.round = rounds.length;
    }
    this.clearTouch();
    this.mode = "racing";
    const trial = event === "trial";
    const cupLevel = this.cupId === 1 ? profile.worldCupLevel : profile.cupLevel;
    this.localSim.configure(
      this.track,
      config.weapon,
      event === "cup" ? cupLevel : profile.level,
      event === "cup" ? cupLaps : profile.laps,
      trial,
      profile.tune,
    );
    this.bestBefore = this.records[this.track];
    this.newBest = this.newPaint = this.newBadge = this.armed = false;
    this.ghost = trial
      ? (this.traces.get(this.track) ??
        readTrace(load(ghostKey(this.track)), this.bestBefore, this.localSim.road.length))
      : [];
    this.recording = [[0, 0, 0, 0, 0]];
    this.sampleInterval = 50;
    this.countdown = countdownDuration;
    this.lastCue = 0;
    this.history = [];
    this.resetView = true;
    this.refresh();
  }
  continueRace() {
    if (
      this.event === "cup" &&
      this.mode === "finished" &&
      this.cupRounds(this.cupId).length === cups[this.cupId].tracks.length
    )
      this.restart();
    else this.start(this.event);
  }
  restart() {
    if (this.isOnlineMode) {
      this.leaveOnlineRoom(true);
      return;
    }
    this.cupId = this.profile.cup;
    this.localSim.configure(this.config.track, this.config.weapon);
    this.resetView = true;
    this.mode = "ready";
    this.refresh();
  }
  pause() {
    // Online modes NEVER pause the world — toggle translucent overlay only!
    if (this.mode === "online_settings" || this.mode === "online_controls") {
      this.navigate(this.previous === "online_racing" ? "online_racing" : "online_paused");
      return;
    }
    if (this.mode === "online_paused") {
      this.mode = "online_racing";
      this.refresh();
      return;
    }
    if (this.mode === "online_racing") {
      this.clearTouch();
      this.sim.held = this.sim.pressed = 0;
      this.previous = "online_racing";
      this.mode = "online_paused";
      this.refresh();
      return;
    }
    if (this.mode === "online_loading" || this.mode === "online_finished" || this.mode === "lobby") {
      return;
    }
    if (this.mode === "online_entry") {
      this.net.disconnect(false);
      this.navigate("ready");
      return;
    }

    if (this.mode === "settings" || this.mode === "controls") {
      this.navigate(this.previous);
      return;
    }
    if (this.showroom) {
      this.navigate("ready");
      return;
    }
    if (this.mode === "paused") {
      this.mode = "racing";
      this.refresh();
      return;
    }
    if (this.mode === "finished") return;
    this.clearTouch();
    this.sim.held = this.sim.pressed = 0;
    this.previous = this.mode;
    this.mode = "paused";
    this.refresh();
  }
  controls() {
    if (this.mode === "online_controls") this.pause();
    else if (this.mode === "online_racing" || this.mode === "online_paused")
      this.navigate("online_controls");
    else if (this.mode === "controls") this.pause();
    else if (this.mode !== "finished" && this.mode !== "online_finished" && this.mode !== "online_loading")
      this.navigate("controls");
  }
  toggleSound() {
    this.sound = !this.sound;
    this.refresh();
  }
  input(button: C, down: boolean) {
    if (!down) {
      this.sim.held &= ~button;
      return;
    }
    this.pad.active = false;
    if (this.mode === "ready" && button === C.Gas) this.start();
    if (this.mode === "ready" && button === C.Switch) {
      this.config.weapon = (this.config.weapon + 1) % 4;
      this.save();
      return;
    }
    if (this.mode !== "racing" && this.mode !== "online_racing") return;
    if (this.countdown > 0 && button === C.Nitro && this.countdown <= 1) {
      this.armed = true;
      if (this.mode === "online_racing") this.pendingLaunch = true;
    }
    if (this.mode === "online_racing") {
      this.onlineInputPressed |= button;
    } else {
      this.sim.pressed |= button;
    }
    if (button !== C.Switch && button !== C.Use) this.sim.held |= button;
  }
  bind() {
    const key = (e: KeyboardEvent) => {
      const down = e.type === "keydown",
        index = this.config.bindings.indexOf(e.code),
        action = index >= 0 ? 1 << index : defaults.includes(e.code) ? 0 : keys[e.code];
      if (!down && this.driving.has(e.code)) {
        const held = this.driving.get(e.code)!;
        this.driving.delete(e.code);
        if (![...this.driving.values()].includes(held)) this.input(held, false);
        return;
      }
      if (this.capture >= 0) {
        e.preventDefault();
        if (!down || e.repeat) return;
        if (e.code === "Escape") this.rebind(-1);
        else if (
          ["Enter", "KeyH", "KeyP", "KeyM", "Tab"].includes(e.code) ||
          e.ctrlKey ||
          e.altKey ||
          e.metaKey ||
          (index >= 0 && index !== this.capture) ||
          (index < 0 && !defaults.includes(e.code) && keys[e.code] && keys[e.code] !== 1 << this.capture)
        ) {
          this.notice = this.label("Key in use · choose another", "按键已被占用");
          this.refresh();
        } else {
          this.config.bindings[this.capture] = e.code;
          this.capture = -1;
          this.notice = "";
          this.save();
        }
        return;
      }
      if (
        (e.target instanceof HTMLInputElement ||
          e.target instanceof HTMLTextAreaElement ||
          e.target instanceof HTMLSelectElement) &&
        e.code !== "Escape"
      )
        return;
      if (e.metaKey || e.ctrlKey || e.altKey) return;
      if (
        e.target instanceof HTMLButtonElement &&
        ["Space", "Enter"].includes(e.code) &&
        document.activeElement?.matches(":focus-visible")
      )
        return;
      if (action || e.code === "Enter" || e.code === "ArrowUp") e.preventDefault();
      if (e.repeat) return;
      if (down && (e.code === "Escape" || e.code === "KeyP")) this.pause();
      if (down && e.code === "KeyM") this.toggleSound();
      if (down && e.code === "KeyH") this.controls();
      // Spectate prev/next with [ / ] or Left/Right once finished in online race
      if (down && this.mode === "online_racing" && this.isLocalFinishedOnline) {
        if (e.code === "BracketLeft" || e.code === "ArrowLeft" || e.code === "KeyA") {
          this.cycleOnlineSpectate(-1);
          return;
        }
        if (e.code === "BracketRight" || e.code === "ArrowRight" || e.code === "KeyD") {
          this.cycleOnlineSpectate(1);
          return;
        }
      }
      if (down && e.code === "Enter") {
        if (this.mode === "ready") this.start();
        else if (this.mode === "finished") this.continueRace();
        else if (this.mode === "tracks") this.start(this.selection);
        else if (this.mode === "cup") this.start("cup");
        else if (
          this.mode === "paused" ||
          this.mode === "controls" ||
          this.mode === "online_paused" ||
          this.mode === "online_controls"
        )
          this.pause();
      }
      if (
        down &&
        action &&
        action <= C.Nitro &&
        (this.mode === "ready" || this.mode === "racing" || this.mode === "online_racing")
      )
        this.driving.set(e.code, action);
      if (action) this.input(action, down);
    };
    const release = () => {
      this.driving.clear();
      // Single-player pauses on blur/hide; online racing NEVER pauses the world!
      if (this.mode === "racing") this.pause();
      else if (this.mode === "online_racing") {
        this.clearTouch();
        this.sim.held = 0;
      }
    };
    const hidden = () => {
      if (document.hidden) release();
    };
    const up = (e: PointerEvent) => {
      if (e.pointerType === "mouse") this.input(e.button === 2 ? C.StrikeRight : C.StrikeLeft, false);
    };
    window.addEventListener("keydown", key);
    window.addEventListener("keyup", key);
    window.addEventListener("pointerup", up);
    window.addEventListener("blur", release);
    document.addEventListener("visibilitychange", hidden);
    return () => {
      window.removeEventListener("keydown", key);
      window.removeEventListener("keyup", key);
      window.removeEventListener("pointerup", up);
      window.removeEventListener("blur", release);
      document.removeEventListener("visibilitychange", hidden);
      this.clearLoadFallback();
      if (this.toastTimer) clearTimeout(this.toastTimer);
      if (this.changedTimer) clearTimeout(this.changedTimer);
      this.net.disconnect(false);
      this.synth?.dispose();
    };
  }
  private lastCue = 0;
  private record() {
    const { now, road } = this.localSim;
    const t = Math.round(now[0] * 1000),
      last = this.recording.at(-1)!;
    if (t <= last[0] || (!now[4] && t - last[0] < this.sampleInterval)) return;
    if (this.recording.length >= 12000) {
      this.recording = this.recording.filter((_, i) => i % 2 === 0);
      this.sampleInterval *= 2;
    }
    const distance = now[HEADER + Field.Distance];
    this.recording.push([
      t,
      Math.round(distance * 100),
      Math.round(now[HEADER + Field.Offset] * 100),
      Math.round(now[HEADER + Field.Lean] * 1000),
      Math.round((now[HEADER + Field.Y] - road.sample(distance, 1)) * 100),
    ]);
  }
  private finish() {
    const { localSim: sim, track, profile, records } = this;
    const time = sim.now[4];
    this.newBest = !this.bestBefore || time < this.bestBefore;
    if (this.newBest) records[track] = time;
    if (this.event === "trial") {
      if (this.newBest) {
        this.traces.set(track, this.recording);
        try {
          localStorage.setItem(ghostKey(track), JSON.stringify(this.recording));
        } catch {}
      }
    } else {
      this.config.lap[track] = Math.min(this.config.lap[track] || Infinity, ...sim.stats().laps);
      if (sim.now[1] === 1) profile.wins++;
      if (this.event === "cup") {
        const spec = cups[this.cupId];
        const rounds = this.cupRounds(this.cupId);
        rounds.push(sim.order());
        if (rounds.length === spec.tracks.length) {
          const rank = standings(rounds).findIndex((r) => r.id === 0) + 1;
          if (this.cupId === 1) {
            this.newBadge = !this.worldUnlocked && rank <= 3;
            profile.worldMedal = Math.min(profile.worldMedal || Infinity, rank);
          } else {
            this.newPaint = !this.unlocked && rank <= 3;
            profile.medal = Math.min(profile.medal || Infinity, rank);
          }
        }
      }
    }
    this.previous = "ready";
    this.mode = "finished";
    this.save();
    if (this.sound) this.synth?.finish(sim.now[1] === 1);
  }
  tick(dt: number) {
    // Online race tick (runs even while online pause/controls/settings overlay is open!)
    if (this.remoteSim && this.isWorldLive && this.mode !== "racing") {
      if (this.onlineCountdownActive && this.onlineGoAtMs > 0) {
        this.countdown = Math.max(0, (this.onlineGoAtMs - this.net.estimatedServerTimeMs()) / 1000);
      }
      const { pad, profile } = this;
      const canDrive = this.mode === "online_racing" && !this.remoteSim.localFinished;
      const axis = canDrive ? (this.touchSteer ?? pad.steer) : 0;
      const steer = axis * (1 + (profile.sensitivity - 1) * 0.42 * (1 - Math.abs(axis)));
      const heldMask = canDrive
        ? this.remoteSim.held | pad.held | this.touchHeld | (profile.auto ? C.Gas : 0)
        : 0;
      const pressedMask = canDrive ? this.onlineInputPressed | (this.pendingLaunch ? C.Launch : 0) : 0;
      const gasAxis = canDrive ? pad.gas : 0;
      const brakeAxis = canDrive ? pad.brake : 0;

      if (this.net.sendInput(heldMask, pressedMask, steer, gasAxis, brakeAxis)) {
        this.onlineInputPressed = 0;
        this.pendingLaunch = false;
      }

      this.remoteSim.axes(steer, gasAxis, brakeAxis);
      this.remoteSim.step(dt, canDrive && profile.auto, canDrive ? pad.held | this.touchHeld : 0);
      if (this.sound) this.synth?.update(this.remoteSim);

      const localBase = HEADER + this.remoteSim.localSlot * STRIDE;
      if (this.remoteSim.now[0] >= this.history.length * 0.2) {
        this.history.push(this.remoteSim.now[localBase + Field.Speed]);
      }
      if (!this.wasLocalFinished && this.remoteSim.localFinished) {
        this.wasLocalFinished = true;
        this.refresh();
      }
      return;
    }

    // Single-player tick (100% original behavior)
    if (this.mode !== "racing") return;
    if (this.countdown > 0) {
      const left = this.countdown;
      this.countdown = Math.max(0, left - dt);
      const cue = Math.ceil(this.countdown);
      if (cue !== this.lastCue && this.sound) this.synth?.lights(cue);
      this.lastCue = cue;
      if (this.countdown > 0) return;
      dt -= left;
      if (this.armed) this.localSim.pressed |= C.Launch;
    }
    const { pad, profile } = this;
    const axis = this.touchSteer ?? pad.steer;
    // Change the response at centre, always keep full lock available.
    const steer = axis * (1 + (profile.sensitivity - 1) * 0.42 * (1 - Math.abs(axis)));
    this.localSim.axes(steer, pad.gas, pad.brake);
    this.localSim.step(dt, profile.auto, pad.held | this.touchHeld);
    if (this.sound) this.synth?.update(this.localSim);
    if (this.localSim.now[0] >= this.history.length * 0.2)
      this.history.push(this.localSim.value(Field.Speed));
    if (this.localSim.solo) this.record();
    if (this.localSim.now[4]) this.finish();
  }
}
