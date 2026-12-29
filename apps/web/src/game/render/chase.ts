import * as T from "three";
import { Field as F, HEADER, STRIDE, Signal, type RaceView } from "../simulation";
import type { Contact } from "./impact";
import type { Lens } from "./effects";

const { clamp, damp, smoothstep } = T.MathUtils;

export function chaseCamera(sim: RaceView, lens: Lens) {
  const { road } = sim;
  const target = new T.Vector3();
  const screen = new T.Vector3(),
    dolly = new T.Vector3();
  const motion = window.matchMedia("(prefers-reduced-motion: reduce)");
  let bank = 0,
    pan = 0,
    lag = 0,
    drive = 0,
    boost = 0,
    launch = 0,
    brakeZoom = 0,
    driftShift = 0,
    surge = 0;
  let kick = 0,
    side = 0,
    age = 0,
    landing = 0,
    flightPeak = 0,
    crash = 0;

  function reset() {
    bank = pan = lag = drive = boost = launch = brakeZoom = driftShift = surge = 0;
    kick = side = age = landing = flightPeak = crash = 0;
    lens.reset();
  }

  function update(
    camera: T.PerspectiveCamera,
    dt: number,
    time: number,
    hit: Contact,
    events: number,
    countdown: number,
  ) {
    const slot = sim.viewSlot;
    const base = HEADER + slot * STRIDE;
    const s = sim.value(F.Distance, slot);
    const v = sim.value(F.Speed, slot);
    const offset = sim.value(F.Offset, slot);
    const lean = sim.value(F.Lean, slot);
    const slip = sim.value(F.Slip, slot);
    const steer = sim.value(F.Steering, slot);
    const lateral = sim.value(F.Lateral, slot);
    const flight = Math.max(0, sim.value(F.Y, slot) - road.sample(s, 1));
    const portrait = Math.max(0, 1.3 - camera.aspect);
    const motionScale = motion.matches ? 0.2 : 1;
    const pace = smoothstep(v, 9, 81);
    const wrecked = sim.now[base + F.Crash] > 0;
    const throttle = wrecked ? 0 : sim.now[base + F.Boost];
    const braking = !wrecked && sim.now[base + F.Pitch] < -0.025 ? 1 : 0;
    drive = damp(drive, pace, 6, dt);
    crash = damp(crash, wrecked ? 1 : 0, 6, dt);
    brakeZoom = damp(brakeZoom, braking, braking ? 12 : 6, dt);
    if (events & Signal.Boost) launch = 1 - boost;
    if (events & Signal.LandBoost) surge = Math.max(surge, 0.85);
    if (events & Signal.KoBounty) surge = Math.max(surge, 1.15);
    boost = damp(boost, throttle, throttle ? 14 : 6, dt);
    launch *= Math.exp(-dt * 5.6);
    surge *= Math.exp(-dt * 4.5);
    const punch = launch * smoothstep(boost, 0, 0.65);
    age += dt;
    if (hit && hit.power >= kick * Math.exp(-age * 8.8)) {
      age = 0;
      kick = hit.power;
      side = hit.side;
    }
    const shock = kick * Math.exp(-age * 8.8);
    const recoil = motionScale * shock;
    const jolt = Math.cos(age * 38);
    landing *= Math.exp(-dt * 10);
    if (flight > 0.1) flightPeak = Math.max(flight, flightPeak);
    const touchdown = flightPeak && flight < 0.005 ? Math.min(1, Math.sqrt(flightPeak / 2)) : 0;
    if (touchdown) {
      landing = touchdown;
      flightPeak = 0;
    }

    // Preview the bend in arc-length space, including across the lap seam.
    // Pan before the bike leans, then let the horizon settle more slowly.
    const preview = 7 + v * 0.21;
    const curve = 0.6 * road.sample(s + preview, 6) + 0.4 * road.sample(s + preview * 1.8, 6);
    const turn = clamp((curve * v * v) / 44, -1, 1);
    const groundBlend = 1 - smoothstep(flight, 0, 0.9);
    const roadBank = road.bank(sim.trackId, s) * groundBlend;
    const bankLift = offset * Math.sin(roadBank);
    pan = damp(pan, turn, 9, dt);
    bank = damp(bank, clamp(lean * 0.18 + roadBank * 0.42 - turn * 0.076, -0.25, 0.25), 5.6, dt);
    lag = damp(lag, offset, 9, dt);
    const driftTarget =
      !wrecked && slip > 0.32
        ? clamp(-lateral * 0.085 - steer * slip * 0.78, -1.15, 1.15) * smoothstep(slip, 0.32, 0.72)
        : 0;
    driftShift = damp(driftShift, driftTarget, 7.5, dt);
    const arc = motionScale * (1 - crash);
    const rush = drive * motionScale;
    const jet = boost * motionScale;
    const sway = clamp((lag - offset) * 0.54 - lean * 0.54 + pan * 0.42 + driftShift, -1.35, 1.35);
    const x = clamp(offset + sway * arc + recoil * side * jolt * 0.34, -road.width, road.width);
    const distance =
      4.76 -
      rush * 0.53 +
      jet * 0.32 +
      punch * motionScale * 0.54 +
      surge * motionScale * 0.48 -
      brakeZoom * motionScale * 0.42 +
      portrait * 1.36 +
      crash * 2.3 -
      recoil * 0.26 * jolt;
    const bounce = Math.sin(time * 37) * 0.008 + Math.sin(time * 62) * 0.005;
    const height =
      2.19 -
      0.41 * rush -
      0.16 * jet +
      portrait * 0.16 +
      crash * 0.83 +
      bounce * (rush + jet) -
      recoil * Math.sin(age * 56) * 0.17 -
      landing * 0.28 * motionScale;
    road.point(s - distance, x, height + flight * 0.9 + bankLift, camera.position);
    const aim = offset * 0.89 + arc * (pan * 1.6 - lean * 0.68 - driftShift * 0.28);
    road.point(s + 11 + v * 0.09, aim, -0.23 + flight * 0.68 + crash * 0.5 + bankLift, target);
    camera.fov =
      64 +
      6 * drive +
      7.5 * rush +
      6.5 * jet +
      6.5 * punch * motionScale +
      surge * motionScale * 5.8 -
      brakeZoom * motionScale * 2.6 +
      portrait * 9 -
      recoil * 5 -
      crash * 4;
    if (countdown > 0 && !motion.matches) {
      // Sweep from a low three-quarter view into the exact racing camera.
      const blend = smoothstep(countdown, 0.45, 3);
      const angle = blend * 1.27;
      road.point(s - 3.85 * Math.cos(angle), offset - 3.85 * Math.sin(angle), 1.11 + bankLift, dolly);
      camera.position.lerp(dolly, blend);
      road.point(s + 0.3, offset + 0.07, 0.94 + bankLift, dolly);
      target.lerp(dolly, 1 - (1 - blend) ** 4);
      camera.fov -= 17 * blend;
    }
    camera.updateProjectionMatrix();
    camera.lookAt(target);
    camera.rotateZ(arc * bank + recoil * side * 0.062 * jolt);
    camera.updateMatrixWorld();

    // Steer the optic flow down the road, keeping the rider and vanishing point sharp.
    road.point(s + 27, offset * 0.73, flight * 0.55 + bankLift, screen).project(camera);
    lens.focus.value.set(
      0.5 + clamp(screen.x * 0.45, -0.16, 0.16),
      0.5 + clamp(screen.y * 0.5, -0.1, 0.16),
    );
    screen.set(sim.value(F.X, slot), sim.value(F.Y, slot) + 0.82 + bankLift, sim.value(F.Z, slot)).project(camera);
    lens.rider.value.set(0.5 + screen.x * 0.5, 0.5 + screen.y * 0.5);
    lens.speed.value = (rush + 0.27 * smoothstep(v, 12, 43) * motionScale) * (1 - crash);
    lens.nitro.value = boost;
    lens.burst.value = Math.min(1.4, (punch + surge * 0.55) * motionScale);
    lens.impact.value.set(shock, side, motionScale);
    lens.travel.value = s;
    return touchdown;
  }

  // Finish on the actual bike and pose from the final tick. A slow camera
  // move continues independently while the clock and all physics stay frozen.
  function podium(camera: T.PerspectiveCamera, elapsed: number, wide: boolean) {
    const slot = sim.localSlot;
    const s = sim.value(F.Distance, slot);
    const x = sim.value(F.Offset, slot);
    const side = x < 0 ? 1 : -1;
    const angle = 0.92 + (motion.matches ? 0 : 0.27 * Math.sin(elapsed * 0.28));
    const radius = wide ? Math.max(4.12, 6.75 / camera.aspect) : Math.max(3.7, 5.9 / camera.aspect);
    const bankLift = x * Math.sin(road.bank(sim.trackId, s));
    road.point(
      s + radius * Math.cos(angle),
      x + side * radius * Math.sin(angle),
      1.15 + bankLift,
      camera.position,
    );
    target.set(sim.value(F.X, slot), sim.value(F.Y, slot) + 0.88 + bankLift, sim.value(F.Z, slot));
    camera.fov = 45;
    camera.lookAt(target);
    const width = 1000 * camera.aspect;
    camera.setViewOffset(width, 1000, width * (wide ? -0.27 : -0.21), 0, width, 1000);
    camera.updateMatrixWorld();
    lens.reset();
  }
  return { reset, update, podium };
}
