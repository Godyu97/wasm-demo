import * as T from "three";
import { Session, paint, neon } from "../session";
import { HEADER, STRIDE, colors, RIDERS, Field as F, Signal } from "../simulation";
import { Parts, fleet, disposeTree } from "./geometry";
import { horizon } from "./horizon";
import { coast } from "./coast";
import { finishes } from "./motorcycle";
import { racer } from "./rider";
import { Lens, particles, pickups, ribbons } from "./effects";

export function buildScene(scene: T.Scene, gl: T.WebGLRenderer, session: Session, lens: Lens) {
  const sim = session.sim,
    road = sim.road;
  const sky = horizon(scene, gl, session.config.track),
    world = coast(road, session.config.track),
    mats = finishes();
  const bikes = Array.from({ length: RIDERS }, (_, i) =>
    i ? racer(i, mats) : racer(i, mats, paint[session.config.body], neon[session.config.lights]),
  );
  const nodes = bikes.map((b) => b.root);
  const trails = ribbons();
  scene.add(trails.mesh);
  const fx = particles(),
    items = pickups(sim);
  scene.add(world.root, items.root, fx.root, ...nodes);
  const sync = fleet(scene, nodes.slice(1), colors);
  const proxy = new Parts()
    .box([0, 0.69, 0], [0.62, 0.65, 1.8], 0x343343)
    .oval([0, 1.14, 0], [0.33, 0.48, 0.5], 0x6b7285)
    .oval([0, 1.56, -0.27], [0.21, 0.22, 0.21], 0x9ca3af);
  for (const z of [-0.74, 0.74]) proxy.rod([-0.11, 0.36, z], [0.11, 0.36, z], 0.35, 0x191926);
  const distant = new T.InstancedMesh(proxy.mesh(mats.leather).geometry, mats.leather, RIDERS);
  distant.frustumCulled = false;
  scene.add(distant);
  const target = new T.Vector3(),
    eye = new T.Vector3();
  let flightBefore = 0,
    time = 0,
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
      flightBefore = time = kick = boostLag = lag = roll = 0;
      fx.reset();
      trails.reset();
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
    camera.fov = 65 + Math.min(12, speed * 0.15) + boostLag * 8 + portrait * 9;
    camera.updateProjectionMatrix();
    const distance = 5.14 + boostLag * 0.51 + portrait * 1.28;
    const camX =
      T.MathUtils.lerp(offset, lag, 0.57) - lean * 0.51 + kick * dir * 0.21 * Math.sin(time * 60);
    const camY =
      2.27 + Math.sin(time * 2.8) * 0.01 + kick * Math.sin(time * 83) * 0.112 + portrait * 0.15;
    road.point(s - distance, camX, camY, eye);
    const look = 11.5 + speed * 0.07;
    road.point(s + look, offset * 0.87 + lean * 0.74, -0.22, target);
    const flight = Math.max(0, sim.value(F.Y) - road.sample(s, 1));
    if (flight > 0.1) flightBefore = flight;
    if (step && flightBefore > 0 && flight < 0.005) {
      kick = 0.48;
      flightBefore = 0;
    }
    eye.y += flight;
    target.y += flight;
    camera.position.copy(eye);
    camera.lookAt(target);
    camera.rotateZ(-roll * 0.12 + kick * dir * 0.024);
    distant.count = 0;
    for (let i = 0; i < RIDERS; i++) {
      const d = road.delta(s, state[HEADER + STRIDE * i + F.Distance]);
      const cutoff = 42 + session.tier * 22;
      if (i && d >= cutoff && d < 210) {
        sim.pose(i, nodes[i].position, nodes[i].quaternion);
        nodes[i].updateMatrix();
        distant.setMatrixAt(distant.count++, nodes[i].matrix);
      }
      nodes[i].visible = i === 0 || (d >= -3.65 && d < cutoff);
      if (nodes[i].visible) bikes[i].update(sim, step, time);
    }
    distant.instanceMatrix.needsUpdate = true;
    for (let i = 0; i < RIDERS; i++) {
      const b = bikes[i],
        base = HEADER + i * STRIDE,
        w = state[base + F.Weapon],
        side = state[base + F.Side];
      const active = nodes[i].visible && (state[base + F.Boost] > 0 || state[base + F.Speed] > 53);
      b.contact.visible = session.tier > 0 || !i;
      trails.feed(
        3 * i,
        b.chassis,
        0,
        0.95,
        1,
        0.065,
        i ? colors[i] : neon[session.config.lights],
        active,
        step,
      );
      trails.feed(
        3 * i + 1,
        b.chassis,
        0,
        0.25,
        0.96,
        0.05,
        "#00cfff",
        active && session.tier > 0,
        step,
      );
      trails.feed(
        3 * i + 2,
        b.tip(side, w),
        0,
        w > 1 ? 1 : w ? -0.32 : -0.064,
        w > 1 ? 0 : w ? 0.38 : -0.43,
        0.14,
        "#ffbe38",
        nodes[i].visible && !!side && state[base + F.Phase] >= 0 && state[base + F.Phase] < 1.3,
        step,
        nodes[i].position,
      );
    }
    trails.flush();
    sync();
    sky.update(camera, time);
    world.update(s, session.tier, time, sim);
    items.update(time);
    fx.update(sim, nodes, camera, step, session.tier);
    camera.updateMatrixWorld();
    session.hud?.(camera);
  }
  return {
    frame,
    dispose() {
      sky.dispose();
      world.dispose();
      disposeTree(scene);
      scene.clear();
    },
  };
}
