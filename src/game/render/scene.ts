import * as T from "three";
import type { Artwork } from "./art";
import { Session, paint, neon } from "../session";
import { HEADER, STRIDE, colors, RIDERS, Field as F } from "../simulation";
import { Parts, fleet, disposeTree } from "./geometry";
import { horizon } from "./horizon";
import { coast } from "./coast";
import { finishes } from "./motorcycle";
import { racer } from "./rider";
import { Lens, pickups, ribbons, slipstream } from "./effects";
import { chaseCamera } from "./chase";
import { contact, particles, type Contact } from "./impact";

export function buildScene(
  scene: T.Scene,
  gl: T.WebGLRenderer,
  session: Session,
  lens: Lens,
  art: Artwork,
) {
  const sim = session.sim,
    road = sim.road;
  const sky = horizon(scene, gl, session.config.track, art),
    world = coast(road, session.config.track, art),
    mats = finishes(art);
  const bikes = Array.from({ length: RIDERS }, (_, i) =>
    i ? racer(i, mats) : racer(i, mats, paint[session.config.body], neon[session.config.lights]),
  );
  const nodes = bikes.map((b) => b.root);
  const trails = ribbons();
  const wind = slipstream(lens);
  scene.add(trails.mesh, wind);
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
  const chase = chaseCamera(sim, lens);
  const hits = new Array<Contact>(RIDERS);
  let time = 0,
    lastTime = 0;

  function frame(camera: T.PerspectiveCamera, delta: number) {
    const dt = Math.min(delta, 0.25),
      racing = session.mode === "racing";
    session.tick(dt);
    // Use simulated time for the wheels, particles and camera. The presentation
    // also stops during a heavy hit, even on displays above 120 Hz.
    const elapsed = sim.prev[0] + (sim.now[0] - sim.prev[0]) * sim.alpha;
    if (session.resetView) {
      time = lastTime = 0;
      chase.reset();
      fx.reset();
      trails.reset();
      session.resetView = false;
    }
    const step = racing ? Math.max(0, elapsed - lastTime) : 0;
    lastTime = elapsed;
    time += step;
    const state = sim.now;
    const s = sim.value(F.Distance);
    for (let i = 0; i < RIDERS; i++) hits[i] = racing ? contact(sim, i) : undefined;
    const touchdown = chase.update(camera, step, time, hits[0], racing ? state[HEADER + F.Events] : 0);
    wind.visible = lens.speed.value > 0.25 || lens.nitro.value > 0.01;
    wind.count = 42 + 30 * session.tier;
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
      if (nodes[i].visible) bikes[i].update(sim, step, time, i ? 0 : lens.burst.value);
    }
    distant.instanceMatrix.needsUpdate = true;
    for (let i = 0; i < RIDERS; i++) {
      const b = bikes[i],
        base = HEADER + i * STRIDE,
        w = state[base + F.Weapon],
        side = state[base + F.Side];
      b.contact.visible = session.tier > 0 || !i;
      for (let j = 0; j < 2; j++) {
        trails.feed(
          3 * i + j,
          b.exhaust.children[j],
          0,
          0,
          0,
          i ? 0.1 : 0.19,
          i ? colors[i] : "#0985ff",
          nodes[i].visible && b.exhaust.visible && (!i || session.tier > 0),
          step,
        );
      }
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
    fx.update(sim, bikes, hits, camera, step, session.tier, touchdown);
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
