import * as T from "three";
import { Session } from "../session";
import { HEADER, STRIDE, RIDERS, Field as F, Signal } from "../simulation";
import { disposeTree } from "./geometry";
import { horizon } from "./horizon";
import { coast } from "./coast";
import { finishes } from "./motorcycle";
import { racer } from "./rider";
import { Lens, particles, pickups } from "./effects";

export function buildScene(scene: T.Scene, gl: T.WebGLRenderer, session: Session, lens: Lens) {
  const sim = session.sim,
    road = sim.road;
  const sky = horizon(scene, gl),
    world = coast(road),
    mats = finishes();
  const bikes = Array.from({ length: RIDERS }, (_, i) => racer(i, mats));
  const nodes = bikes.map((b) => b.root);
  const fx = particles(),
    items = pickups(sim);
  scene.add(world.root, items.root, fx.root, ...nodes);
  const target = new T.Vector3(),
    eye = new T.Vector3();
  let time = 0,
    lastTime = 0,
    kick = 0,
    dir = 1,
    boostLag = 0,
    lag = 0,
    roll = 0;

  function frame(camera: T.PerspectiveCamera, delta: number) {
    const dt = Math.min(delta, 0.25),
      racing = session.mode === "racing";
    session.tick(dt);
    // Use simulated time for the wheels, particles and camera. The presentation
    // also stops during a heavy hit, even on displays above 120 Hz.
    const elapsed = sim.prev[0] + (sim.now[0] - sim.prev[0]) * sim.alpha;
    const step = racing ? Math.max(0, elapsed - lastTime) : 0;
    lastTime = elapsed;
    const reset = session.resetView;
    if (reset) {
      time = kick = boostLag = lag = roll = 0;
      fx.reset();
      session.resetView = false;
    }
    time += session.mode === "ready" ? dt : step;
    const state = sim.now;
    const s = sim.value(F.Distance),
      speed = sim.value(F.Speed),
      offset = sim.value(F.Offset);
    const lean = sim.value(F.Lean),
      events = state[HEADER + F.Events];
    if (racing && events & (Signal.Hit | Signal.Strike | Signal.Wall | Signal.Crash)) {
      kick = events & Signal.Crash ? 1.7 : events & Signal.Strike ? 0.52 : 1;
      dir = state[HEADER + F.HitDirection] || state[HEADER + F.Side] || 1;
    }
    kick *= Math.exp(-step * 6.5);
    lag = T.MathUtils.damp(lag, offset, 10, step);
    roll = T.MathUtils.damp(roll, lean, 7, step);
    boostLag = T.MathUtils.damp(boostLag, state[HEADER + F.Boost], 4.4, step);
    lens.speed.value = racing ? Math.max(0, (speed - 37) / 105) + boostLag * 0.64 : 0;
    lens.shock.value = kick;
    const portrait = Math.max(0, 1.3 - camera.aspect);
    camera.fov = 50 + Math.min(8, speed * 0.101) + boostLag * 7 + portrait * 16;
    camera.updateProjectionMatrix();
    const distance = 5.14 + boostLag * 0.51 + portrait * 1.28;
    const camX =
      T.MathUtils.lerp(offset, lag, 0.57) - lean * 0.51 + kick * dir * 0.21 * Math.sin(time * 60);
    const camY =
      2.27 + Math.sin(time * 2.8) * 0.01 + kick * Math.sin(time * 83) * 0.112 + portrait * 0.15;
    road.point(s - distance, camX, camY, eye);
    const look = 11.5 + speed * 0.07;
    road.point(s + look, offset * 0.87 + lean * 0.74, -0.22, target);
    camera.position.copy(eye);
    camera.lookAt(target);
    camera.rotateZ(-roll * 0.12 + kick * dir * 0.024);
    for (let i = 0; i < RIDERS; i++) {
      const d = road.delta(s, state[HEADER + STRIDE * i + F.Distance]);
      nodes[i].visible = i === 0 || (d >= -3.65 && d < 210);
      if (nodes[i].visible) bikes[i].update(sim, step, time);
    }
    sky.update(camera, time);
    world.update(s);
    items.update(time);
    fx.update(sim, nodes, camera, step);
    camera.updateMatrixWorld();
    session.hud?.(camera);
  }
  return {
    frame,
    dispose() {
      sky.dispose();
      disposeTree(scene);
      scene.clear();
    },
  };
}
