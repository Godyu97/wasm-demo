import type { Camera } from "three";
import { Pad } from "./gamepad";
import { Synth } from "./audio";
import { Control as C, Simulation, Field, HEADER } from "./simulation";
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

export type Mode =
  "ready" | "cup" | "tracks" | "garage" | "settings" | "racing" | "paused" | "controls" | "finished";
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

export const paint = ["#fcee0a", "#f23a38", "#00bccd", "#e3e5f7", "#ac51fe", "#485363", "#ff9c29"];
export const neon = ["#00f0ff", "#ff2255", "#ffad25", "#ad75ff", "#acff50", "#fc42bf"];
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
  setTouch(held: number, axis: number | null) {
    if (this.mode !== "racing") return;
    this.pad.active = false;
    const tapped = held & ~this.touchHeld;
    if (tapped & C.Nitro && this.countdown > 0 && this.countdown <= 1) this.armed = true;
    this.sim.pressed |= tapped;
    this.touchHeld = held;
    this.touchSteer = axis;
  }
  private clearTouch() {
    this.touchSteer = null;
    this.touchHeld = 0;
  }
  private driving = new Map<string, C>();
  private recording: Sample[] = [];
  get track() {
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
      ["ready", "garage", "tracks", "cup"].includes(this.mode) ||
      (["controls", "settings"].includes(this.mode) && this.previous === "ready")
    );
  }
  changeProfile(changes: Partial<typeof this.profile>) {
    Object.assign(this.profile, changes);
    this.save();
  }
  save() {
    try {
      localStorage.setItem(profileKey, JSON.stringify(this.profile));
      localStorage.setItem(storage, JSON.stringify(this.config));
    } catch {}
    this.refresh();
  }
  select(track: number) {
    this.config.track = track;
    this.sim.configure(track, this.config.weapon);
    this.save();
  }
  tracks(event: "quick" | "trial") {
    this.selection = event;
    if (this.mode === "finished") this.sim.configure(this.config.track, this.config.weapon);
    this.navigate("tracks");
  }
  navigate(mode: Mode) {
    if (mode === "settings" || mode === "controls")
      this.previous = this.mode === "racing" ? "racing" : this.showroom ? "ready" : "paused";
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
    readonly sim: Simulation,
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
    this.sim.configure(this.config.track, this.config.weapon);
  }
  private refresh() {
    if (this.mode === "racing") {
      for (const control of this.driving.values()) this.sim.held |= control;
    }
    this.onChange(this.mode, this.sound);
    if (this.sound && this.mode === "racing" && !this.synth && window.AudioContext) {
      try {
        this.synth = new Synth();
      } catch {
        this.sound = false;
        this.onChange(this.mode, false);
      }
    }
    this.synth?.mix(this.config.volume);
    this.synth?.enable(this.sound && this.mode === "racing");
  }
  start(event: EventType = "quick") {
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
    this.sim.configure(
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
        readTrace(load(ghostKey(this.track)), this.bestBefore, this.sim.road.length))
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
    this.cupId = this.profile.cup;
    this.sim.configure(this.config.track, this.config.weapon);
    this.resetView = true;
    this.mode = "ready";
    this.refresh();
  }
  pause() {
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
    if (this.mode === "controls") this.pause();
    else if (this.mode !== "finished") this.navigate("controls");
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
    if (this.mode !== "racing") return;
    if (this.countdown > 0 && button === C.Nitro && this.countdown <= 1) this.armed = true;
    this.sim.pressed |= button;
    if (button !== C.Switch && button !== C.Use) this.sim.held |= button;
  }
  bind() {
    const key = (e: KeyboardEvent) => {
      const down = e.type === "keydown",
        index = this.config.bindings.indexOf(e.code),
        action = index >= 0 ? 1 << index : defaults.includes(e.code) ? 0 : keys[e.code];
      // A key can stay down across a pause, or be released while a menu
      // has focus. Only restore continuous driving inputs, never an attack.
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
      if (e.target instanceof HTMLInputElement && e.code !== "Escape") return;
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
      if (down && e.code === "Enter") {
        if (this.mode === "ready") this.start();
        else if (this.mode === "finished") this.continueRace();
        else if (this.mode === "tracks") this.start(this.selection);
        else if (this.mode === "cup") this.start("cup");
        else if (this.mode === "paused" || this.mode === "controls") this.pause();
      }
      if (down && action && action <= C.Nitro && (this.mode === "ready" || this.mode === "racing"))
        this.driving.set(e.code, action);
      if (action) this.input(action, down);
    };
    const release = () => {
      this.driving.clear();
      if (this.mode === "racing") this.pause();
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
      this.synth?.dispose();
    };
  }
  private lastCue = 0;
  private record() {
    const { now, road } = this.sim;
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
    const { sim, track, profile, records } = this;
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
    if (this.mode !== "racing") return;
    if (this.countdown > 0) {
      const left = this.countdown;
      this.countdown = Math.max(0, left - dt);
      const cue = Math.ceil(this.countdown);
      if (cue !== this.lastCue && this.sound) this.synth?.lights(cue);
      this.lastCue = cue;
      if (this.countdown > 0) return;
      dt -= left;
      if (this.armed) this.sim.pressed |= C.Launch;
    }
    const { pad, profile } = this;
    const axis = this.touchSteer ?? pad.steer;
    // Change the response at centre, always keep full lock available.
    const steer = axis * (1 + (profile.sensitivity - 1) * 0.42 * (1 - Math.abs(axis)));
    this.sim.axes(steer, pad.gas, pad.brake);
    this.sim.step(dt, profile.auto, pad.held | this.touchHeld);
    if (this.sound) this.synth?.update(this.sim);
    if (this.sim.now[0] >= this.history.length * 0.2) this.history.push(this.sim.value(Field.Speed));
    if (this.sim.solo) this.record();
    if (this.sim.now[4]) this.finish();
  }
}
