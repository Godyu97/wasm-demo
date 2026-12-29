import * as T from "three";
import type { Artwork } from "./art";
import { Session, paint, neon } from "../session";
import { HEADER, STRIDE, colors, RIDERS, Field as F } from "../simulation";
import { Parts, fleet, disposeTree } from "./geometry";
import { horizon } from "./horizon";
import { coast } from "./coast";
import { finishes } from "./motorcycle";
import { racer } from "./rider";
import { Lens, flowExhaustColor, pickups, ribbons, skidMarks, slipstream } from "./effects";
import { racingLine, paceBike } from "./line";
import { chaseCamera } from "./chase";
import { contact, particles, type Contact } from "./impact";
import { uploadInstances } from "./uploads";

export function buildScene(
  scene: T.Scene,
  gl: T.WebGLRenderer,
  session: Session,
  lens: Lens,
  art: Artwork,
) {
  const sim = session.sim,
    road = sim.road;
  const hero = sim.localSlot;
  const sky = horizon(scene, gl, session.track, art),
    world = coast(road, session.track, art),
    mats = finishes(art);
  const slotPaint = (i: number) =>
    sim.isOnline ? sim.slotPaint[i] : i === 0 ? paint[session.config.body] : colors[i];
  const slotNeon = (i: number) =>
    sim.isOnline ? sim.slotNeon[i] : i === 0 ? neon[session.config.lights] : colors[i];
  const bikes = Array.from({ length: sim.solo ? 2 : RIDERS }, (_, i) =>
    i === hero
      ? racer(i, mats, slotPaint(i), slotNeon(i), true)
      : racer(i, mats, "#00aaff", "#00aaff", false, slotPaint(i)),
  );
  const nodes = bikes.map((b) => b.root);
  const trails = ribbons();
  const skids = skidMarks();
  const wind = slipstream(lens);
  scene.add(trails.mesh, skids.mesh, wind);
  const fx = particles(),
    items = pickups(sim);
  scene.add(world.root, items.root, fx.root, ...nodes);
  const line = racingLine(sim);
  scene.add(line.group);
  const ghost = sim.solo ? paceBike(session, bikes[1]) : null;
  if (ghost) scene.add(ghost.mesh);
  items.root.visible = !sim.solo && sim.combatEnabled;
  const nonHeroNodes: T.Group[] = [];
  const nonHeroPaints: string[] = [];
  const nonHeroNeons: string[] = [];
  if (!sim.solo) {
    for (let i = 0; i < bikes.length; i++) {
      if (i === hero) continue;
      nonHeroNodes.push(nodes[i]);
      nonHeroPaints.push(slotPaint(i));
      nonHeroNeons.push(slotNeon(i));
    }
  }
  const sync = sim.solo ? null : fleet(scene, nonHeroNodes, nonHeroPaints, nonHeroNeons, mats.led);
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
  const landscape = matchMedia("(min-width: 1100px) and (min-aspect-ratio: 4/3)");
  let podiumTime = 0;
  let time = 0,
    lastTime = 0;

  function frame(camera: T.PerspectiveCamera, delta: number) {
    const dt = Math.min(delta, 0.25),
      racing = session.isWorldLive;
    session.tick(dt);
    // Use simulated time for the wheels, particles and camera. The presentation
    // also stops during a heavy hit, even on displays above 120 Hz.
    const elapsed = sim.prev[0] + (sim.now[0] - sim.prev[0]) * sim.alpha;
    if (session.resetView) {
      time = lastTime = podiumTime = 0;
      chase.reset();
      fx.reset();
      trails.reset();
      skids.reset();
      session.resetView = false;
    }
    const step = racing ? Math.max(0, elapsed - lastTime) : 0;
    lastTime = elapsed;
    time += step;
    const state = sim.now;
    const view = sim.viewSlot;
    const s = sim.value(F.Distance, view);
    for (let i = 0; i < bikes.length; i++)
      hits[i] = racing && sim.activeSlots[i] ? contact(sim, i) : undefined;
    const touchdown = chase.update(
      camera,
      step,
      time,
      hits[view],
      racing ? state[HEADER + view * STRIDE + F.Events] : 0,
      session.countdown,
    );
    const podium =
      (session.mode === "finished" || session.mode === "online_finished") && landscape.matches;
    if (podium) {
      podiumTime += dt;
      chase.podium(camera, podiumTime, !sim.solo);
    }
    items.root.visible = !sim.solo && sim.combatEnabled && !podium;
    line.group.visible = !podium;
    world.gantry.visible = !podium;
    wind.visible = lens.speed.value > 0.25 || lens.nitro.value > 0.01;
    wind.count = 42 + 30 * session.tier;
    lens.blurScale.value = [0, 0.5, 1, 1][session.tier] ?? 1;
    const heroFlowTier = sim.flowTier;
    lens.setFlowTier(heroFlowTier);
    const heroExhaustColor = flowExhaustColor(heroFlowTier);
    distant.count = 0;
    for (let i = 0; i < bikes.length; i++) {
      const isView = i === view;
      const isHero = i === hero;
      const inactive = !sim.activeSlots[i];
      if (
        inactive ||
        (!isView && (sim.solo || podium || (!sim.isOnline && state[HEADER + STRIDE * i + F.Finish])))
      ) {
        nodes[i].visible = false;
        continue;
      }
      const d = road.delta(s, state[HEADER + STRIDE * i + F.Distance]);
      const cutoff = 42 + session.tier * 22;
      if (!isView && d >= cutoff && d < 210) {
        sim.pose(i, nodes[i].position, nodes[i].quaternion);
        const rDist = sim.value(F.Distance, i);
        const rOff = sim.value(F.Offset, i);
        const rBank = road.bank(sim.trackId, rDist);
        nodes[i].position.y += rOff * Math.sin(rBank);
        nodes[i].updateMatrix();
        distant.setMatrixAt(distant.count++, nodes[i].matrix);
      }
      nodes[i].visible = isView || (d >= -3.65 && d < cutoff);
      if (nodes[i].visible)
        bikes[i].update(sim, step, time, isView ? lens.burst.value : 0, isView ? touchdown : 0);
      if (isHero && podium && !isView) nodes[i].visible = true;
    }
    uploadInstances(distant);
    for (let i = 0; i < bikes.length; i++) {
      const isView = i === view;
      const b = bikes[i],
        base = HEADER + i * STRIDE,
        w = state[base + F.Weapon],
        side = state[base + F.Side];
      b.contact.visible = session.tier > 0 || isView;
      for (let j = 0; j < 2; j++) {
        trails.feed(
          3 * i + j,
          b.exhaust.children[j],
          0,
          0,
          0,
          isView ? 0.19 : 0.1,
          i === hero ? heroExhaustColor : slotPaint(i),
          nodes[i].visible && b.exhaust.visible && (isView || session.tier > 0),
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
    skids.update(sim, bikes, time);
    sync?.();
    if (podium && ghost) ghost.mesh.visible = false;
    else ghost?.update(elapsed, s);
    line.update(s, session.profile.guide, step);
    sky.update(camera, time);
    world.update(s, session.tier, time, sim);
    if (!sim.solo) items.update(time);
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
