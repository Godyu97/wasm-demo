import type { Session } from "./session";
import { Control as C } from "./simulation";

// Button indices follow the browser's standard gamepad mapping. Read once
// per rendered frame. Keep analog axes separate from keyboard/touch holds.
export class Pad {
  private last = 0;
  private connected = false;
  active = false;
  private available = true;
  held = 0;
  steer = 0;
  gas = 0;
  brake = 0;
  poll(s: Session) {
    if (!this.available || !navigator.getGamepads) return;
    let pad: Gamepad | null | undefined;
    try {
      pad = navigator.getGamepads().find((p) => p?.mapping === "standard" && p.connected);
    } catch {
      this.available = false;
    }
    if (!pad) {
      if (this.connected) {
        this.steer = this.gas = this.brake = 0;
        if (this.active && s.mode === "racing") s.pause();
      }
      this.last = this.held = 0;
      this.connected = this.active = false;
      return;
    }
    this.connected = true;
    const buttons = pad.buttons;
    let bits = 0;
    for (let i = 0; i < 16; i++) if (buttons[i]?.pressed) bits |= 1 << i;
    const tapped = bits & ~this.last;
    this.last = bits;
    const axis = pad.axes[0] || 0;
    const steer = (Math.sign(axis) * Math.max(0, Math.abs(axis) - 0.14)) / 0.86;
    const trigger = (i: number) => (buttons[i]?.value > 0.05 ? buttons[i].value : 0);
    const throttle = trigger(7),
      brake = trigger(6);
    if (bits || steer || throttle || brake) this.active = true;
    this.held = 0;
    if (s.mode === "racing") {
      if (tapped & (1 << 9)) {
        s.pause();
        return;
      }
      this.steer = steer;
      this.gas = throttle;
      this.brake = brake;
      if (bits & 1) this.held |= C.Nitro;
      if (bits & (1 << 4)) this.held |= C.StrikeLeft;
      if (bits & (1 << 5)) this.held |= C.StrikeRight;
      if (bits & (1 << 14)) this.held |= C.Left;
      if (bits & (1 << 15)) this.held |= C.Right;
      if (tapped & 1 && s.countdown > 0 && s.countdown <= 1) s.armed = true;
      if (tapped & 4) s.sim.pressed |= C.Use;
      if (tapped & 8) s.sim.pressed |= C.Switch;
      return;
    }
    if (!tapped) return;
    if (tapped & 2) {
      if (s.mode === "finished") s.restart();
      else s.pause();
      return;
    }
    if (tapped & (1 << 9) && s.mode === "paused") {
      s.pause();
      return;
    }
    const menu = Array.from(
      document.querySelectorAll<HTMLButtonElement>(".rush .hud button:not([disabled]):not(.close)"),
    );
    const index = menu.findIndex((b) => b === document.activeElement);
    if (tapped & 1) {
      (menu[index] ?? menu.find((b) => b.classList.contains("primaryAction")) ?? menu[0])?.click();
    } else if (tapped & 0xf000 && menu.length) {
      const dir = tapped & 0x5000 ? -1 : 1;
      menu[index < 0 ? 0 : (index + dir + menu.length) % menu.length].focus({
        focusVisible: true,
      } as FocusOptions);
    }
  }
}
