import type { Camera } from "three";
import { Synth } from "./audio";
import { Control as C, Simulation } from "./simulation";

export type Mode = "ready" | "racing" | "paused" | "controls" | "finished";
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

export class Session {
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
  ) {}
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
    this.synth?.enable(this.sound && this.mode === "racing");
  }
  start() {
    if (this.mode === "finished") this.restart();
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
    if (this.mode === "controls" || this.mode === "paused") {
      this.mode = this.previous;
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
    if (this.mode === "finished") return;
    if (this.mode === "controls") {
      this.pause();
      return;
    }
    if (this.mode !== "paused") this.previous = this.mode;
    this.sim.held = this.sim.pressed = 0;
    this.mode = "controls";
    this.refresh();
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
    if (this.mode === "ready" && button !== C.Switch) this.start();
    if (this.mode === "ready" && button === C.Switch) {
      this.sim.cycleWeapon();
      return;
    }
    if (this.mode !== "racing") return;
    this.sim.pressed |= button;
    if (button !== C.Switch && button !== C.Use) this.sim.held |= button;
  }
  bind() {
    const key = (e: KeyboardEvent) => {
      const down = e.type === "keydown",
        action = keys[e.code];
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
      if (this.sim.now[4]) {
        this.mode = "finished";
        this.refresh();
      }
    }
  }
}
