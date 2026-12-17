import type { Camera } from "three";
import { Synth } from "./audio";
import { Control as C, Simulation, Field } from "./simulation";

export type Mode =
  "ready" | "tracks" | "garage" | "settings" | "racing" | "paused" | "controls" | "finished";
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

export const circuits = ["Pacific Coast", "Neo-Kowloon", "Orbital Spire"];
export const editions = ["Neon Dusk", "Megaway", "Circuit"];
export const paint = ["#fcee0a", "#f23a38", "#00bccd", "#e3e5f7", "#ac51fe", "#485363"];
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
    best: [0, 0, 0],
    lap: [0, 0, 0],
  };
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
      ["ready", "garage", "tracks"].includes(this.mode) ||
      (["controls", "settings"].includes(this.mode) && this.previous === "ready")
    );
  }
  save() {
    try {
      localStorage.setItem(storage, JSON.stringify(this.config));
    } catch {}
    this.refresh();
  }
  select(track: number) {
    this.config.track = track;
    this.sim.configure(track, this.config.weapon);
    this.save();
  }
  navigate(mode: Mode) {
    if (mode === "settings" || mode === "controls")
      this.previous = this.mode === "racing" ? "racing" : this.showroom ? "ready" : "paused";
    this.capture = -1;
    this.notice = "";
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
      const data = JSON.parse(localStorage.getItem(storage) || "null");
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
              data[k] <= ({ track: 2, body: 5, lights: 5, weapon: 3, quality: 3, opacity: 100 }[k] ?? 0),
        )
      )
        this.config = data;
    } catch {}
    this.sim.configure(this.config.track, this.config.weapon);
  }
  private refresh() {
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
  start() {
    this.sim.configure(this.config.track, this.config.weapon);
    this.history = [];
    this.resetView = true;
    this.sim.held = this.sim.pressed = 0;
    this.mode = "racing";
    this.refresh();
  }
  restart() {
    this.sim.reset();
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
    if (this.mode === "ready" && button === C.Gas) this.start();
    if (this.mode === "ready" && button === C.Switch) {
      this.config.weapon = (this.config.weapon + 1) % 4;
      this.save();
      return;
    }
    if (this.mode !== "racing") return;
    this.sim.pressed |= button;
    if (button !== C.Switch && button !== C.Use) this.sim.held |= button;
  }
  bind() {
    const key = (e: KeyboardEvent) => {
      const down = e.type === "keydown",
        index = this.config.bindings.indexOf(e.code),
        action = index >= 0 ? 1 << index : defaults.includes(e.code) ? 0 : keys[e.code];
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
          this.notice = "Key in use · choose another";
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
        if (this.mode === "ready" || this.mode === "finished") this.start();
        else if (this.mode === "paused" || this.mode === "controls") this.pause();
      }
      if (action) this.input(action, down);
    };
    const release = () => {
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
  tick(dt: number) {
    if (this.mode === "racing") {
      this.sim.step(dt);
      if (this.sound) this.synth?.update(this.sim);
      if (this.sim.now[0] >= this.history.length * 0.2) this.history.push(this.sim.value(Field.Speed));
      if (this.sim.now[4]) {
        const { track, best, lap } = this.config;
        best[track] = Math.min(best[track] || Infinity, this.sim.now[4]);
        lap[track] = Math.min(lap[track] || Infinity, ...this.sim.stats().laps);
        this.previous = "ready";
        this.mode = "finished";
        this.save();
      }
    }
  }
}
