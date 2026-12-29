import * as T from "three";
import { Field as F, HEADER, STRIDE, RIDERS, Signal, type RaceView } from "../simulation";
import { radial, random } from "./geometry";
import type { racer } from "./rider";
import { uploadInstances } from "./uploads";

// Side is the side of contact, not the direction of the resulting impulse.
export function contact(sim: RaceView, i: number) {
  const base = HEADER + STRIDE * i;
  const flags = sim.now[base + F.Events];
  if (flags & (Signal.Crash | Signal.Wall | Signal.Hit)) {
    const wall = !!(flags & Signal.Wall);
    const side = wall ? Math.sign(sim.now[base + F.Offset]) : -sim.now[base + F.HitDirection];
    const speed = sim.now[base + F.Speed];
    const crash = !!(flags & Signal.Crash);
    const power = crash ? 1.3 : wall ? 0.52 + Math.min(0.52, speed / 115) : 0.83;
    return { side, power, wall, crash, strike: false };
  }
  if (flags & Signal.Strike)
    return { side: sim.now[base + F.Side], power: 0.48, wall: false, crash: false, strike: true };
  if (flags & (Signal.BumpLeft | Signal.BumpRight))
    return {
      side: flags & Signal.BumpLeft ? -1 : 1,
      power: 0.34,
      wall: false,
      crash: false,
      strike: false,
    };
}

export type Contact = ReturnType<typeof contact>;

const enum Kind {
  Spark,
  Chip,
  Gas,
  Smoke,
  Flash,
}

export function particles() {
  const root = new T.Group();
  const capacity = 512;
  const rnd = random(831);
  const metal = new T.InstancedMesh(new T.OctahedronGeometry(), new T.MeshBasicMaterial(), capacity);
  const mist = new T.InstancedMesh(
    new T.PlaneGeometry(),
    new T.MeshBasicMaterial({
      map: radial("#bec9e0"),
      transparent: true,
      opacity: 0.38,
      depthWrite: false,
    }),
    capacity,
  );
  const flare = new T.InstancedMesh(
    new T.PlaneGeometry(),
    new T.MeshBasicMaterial({
      map: radial("#fff1c0"),
      transparent: true,
      depthWrite: false,
      blending: T.AdditiveBlending,
    }),
    capacity,
  );
  const batches = [metal, mist, flare];
  for (const mesh of batches) {
    mesh.frustumCulled = false;
    mesh.setColorAt(0, new T.Color());
    mesh.instanceColor!.setUsage(T.DynamicDrawUsage);
    mesh.instanceMatrix.setUsage(T.DynamicDrawUsage);
  }
  const ring = new T.Mesh(
    new T.RingGeometry(0.93, 1, 80),
    new T.MeshBasicMaterial({
      color: 0x9bf9ff,
      side: T.DoubleSide,
      transparent: true,
      depthWrite: false,
      blending: T.AdditiveBlending,
    }),
  );
  ring.rotation.x = -Math.PI / 2;
  root.add(...batches, ring);
  const pool = Array.from({ length: capacity }, () => ({
    p: new T.Vector3(),
    velocity: new T.Vector3(),
    shade: new T.Color(),
    ttl: 0,
    life: 0,
    size: 0,
    ground: 0,
    type: Kind.Spark,
  }));
  const ob = new T.Object3D();
  const origin = new T.Vector3();
  const direction = new T.Vector3();
  const forward = new T.Vector3();
  const rail = new T.Quaternion();
  const railAngles = new T.Euler(0, 0, 0, "YXZ");
  const axis = new T.Vector3(0, 0, 1);
  const tint = new T.Color();
  const mistRate = new Float32Array(RIDERS);
  const trailRate = new Float32Array(RIDERS);
  const scrape = new Float32Array(RIDERS);
  let cursor = 0,
    wave = 0;

  function spawn(type: Kind, life: number, size: number) {
    const p = pool[cursor++ % capacity];
    p.type = type;
    p.p.copy(origin);
    p.velocity.set(0, 0, 0);
    p.ttl = p.life = life;
    p.size = size;
    return p;
  }

  function spark(bike: T.Group, speed: number, side: number, power: number, wall: boolean) {
    const p = spawn(Kind.Spark, 0.12 + rnd() * 0.26, (0.006 + rnd() * 0.013) * (0.72 + power * 0.36));
    const across = wall ? -side * (1 + rnd() * 11) : (rnd() - 0.5) * 18;
    // Carry part of the bike's momentum, so the shower fans out behind the contact.
    p.velocity
      .set(across, rnd() * 10 - 3, 2 - speed * (0.51 + rnd() * 0.48))
      .applyQuaternion(wall ? rail : bike.quaternion);
    p.ground = bike.position.y + 0.035;
    p.shade.setRGB(5.9 + rnd() * 3.1, 0.5 + rnd() * 2.5, rnd() * 0.23);
  }

  function burst(bike: T.Group, speed: number, hit: NonNullable<Contact>, tier: number) {
    const { side, power, wall, crash, strike } = hit;
    if (!wall) {
      origin.set(side * (strike ? 1.04 : 0.49), 0.94, strike ? -0.24 : 0.19);
      bike.localToWorld(origin);
    }
    const flash = spawn(Kind.Flash, 0.125, power * 1.82);
    flash.shade.setRGB(4.4, 1.02, 0.07);
    flash.velocity
      .set(wall ? -side * 1.4 : 0, 0, -speed * 0.85)
      .applyQuaternion(wall ? rail : bike.quaternion);
    const amount = Math.round((21 + tier * 12) * power);
    for (let j = 0; j < amount; j++) spark(bike, speed, side, power, wall);
    if (crash) {
      for (let j = 0; j < 7 * (tier + 1); j++) {
        const p = spawn(Kind.Chip, 0.38 + rnd() * 0.44, 0.03 + rnd() * 0.053);
        p.shade.setHex(rnd() > 0.4 ? 0x333341 : 0xd1492c);
        p.velocity
          .set((rnd() - 0.5) * 11, 1 + rnd() * 6, -speed * (0.51 + rnd() * 0.48))
          .applyQuaternion(bike.quaternion);
        p.ground = bike.position.y + p.size;
      }
    }
  }

  function spray(at: T.Group, speed: number, force = 0) {
    origin.set((rnd() - 0.5) * 0.2, 0.13, 0.94);
    at.localToWorld(origin);
    const p = spawn(Kind.Smoke, 0.46, 0.7 + rnd() * 0.46);
    p.velocity
      .set((rnd() - 0.5) * (3 + force * 12), rnd() * 1.6, -speed * (0.24 + force * 0.48))
      .applyQuaternion(at.quaternion);
  }

  function emit(
    sim: RaceView,
    bike: ReturnType<typeof racer>,
    i: number,
    hit: Contact,
    dt: number,
    tier: number,
    touchdown: number,
  ) {
    const base = HEADER + STRIDE * i;
    const speed = sim.now[base + F.Speed];
    const lean = sim.now[base + F.Lean];
    const slip = sim.now[base + F.Slip];
    const events = sim.now[base + F.Events];
    const at = bike.root;
    const grounded = bike.contact.position.y > -0.06;
    if (touchdown > 0.3) {
      for (let j = 0; j < 4 + tier * 3; j++) {
        spray(at, speed, touchdown);
        spark(at, speed, 0, touchdown * 0.4, false);
      }
    }
    if (events & Signal.LandBoost) {
      origin.set(0, 0.18, 0.6);
      at.localToWorld(origin);
      const flash = spawn(Kind.Flash, 0.16, 2.0);
      flash.shade.setRGB(1.8, 4.9, 5.6);
      flash.velocity.set(0, 0.3, -speed * 0.8).applyQuaternion(at.quaternion);
      const ringCount = 10 + tier * 5;
      for (let j = 0; j < ringCount; j++) {
        const a = (j / ringCount) * Math.PI * 2;
        const p = spawn(Kind.Spark, 0.18 + rnd() * 0.22, 0.009 + rnd() * 0.01);
        p.velocity
          .set(Math.cos(a) * (4 + rnd() * 5), 1.6 + rnd() * 3.5, Math.sin(a) * 3 - speed * 0.65)
          .applyQuaternion(at.quaternion);
        p.ground = at.position.y + 0.035;
        p.shade.setRGB(1.5 + rnd() * 3.5, 4.4 + rnd() * 1.4, 5.2);
        if (j % 2 === 0) spray(at, speed, 0.7);
      }
    }
    if (events & Signal.Clash) {
      origin.set((sim.now[base + F.Side] || 1) * 0.65, 0.92, 0);
      at.localToWorld(origin);
      const flash = spawn(Kind.Flash, 0.14, 2.25);
      flash.shade.setRGB(6.2, 5.5, 2.9);
      flash.velocity.set(0, 0.2, -speed * 0.85).applyQuaternion(at.quaternion);
      for (let j = 0; j < 14 + tier * 8; j++) {
        const p = spawn(Kind.Spark, 0.14 + rnd() * 0.24, 0.008 + rnd() * 0.012);
        p.velocity
          .set((rnd() - 0.5) * 20, 2 + rnd() * 9, -speed * (0.48 + rnd() * 0.42))
          .applyQuaternion(at.quaternion);
        p.ground = at.position.y + 0.035;
        p.shade.setRGB(6.5, 5.6 + rnd() * 1.2, 2.8 + rnd() * 1.8);
      }
    }
    if (events & Signal.Shift) {
      for (const nozzle of bike.exhaust.children) {
        nozzle.getWorldPosition(origin);
        const pop = spawn(Kind.Flash, 0.075, 0.58);
        pop.shade.setRGB(4.8, 2.4, 0.65);
        pop.velocity.set(0, 0, 2 - speed * 0.85).applyQuaternion(at.quaternion);
        for (let j = 0; j < 2 + tier; j++) {
          const p = spawn(Kind.Gas, 0.065 + rnd() * 0.04, 0.006 + rnd() * 0.007);
          p.velocity
            .set((rnd() - 0.5) * 5, (rnd() - 0.5) * 3.5, 5 - speed * 0.35)
            .applyQuaternion(at.quaternion);
          p.shade.setRGB(5.2, 2.1 + rnd() * 1.4, 0.45);
        }
      }
    }
    if (events & Signal.Shock) {
      ring.position.copy(at.position);
      ring.position.y += 0.6;
      wave = 0.48;
    }
    // Accumulate fractional particles across frames, including at high refresh rates.
    trailRate[i] += dt * (27 + tier * 13);
    const samples = Math.min(4, Math.floor(trailRate[i]));
    trailRate[i] %= 1;
    if (hit?.wall) scrape[i] = 0.16;
    if (scrape[i] > 0) {
      // A rebounding bike yaws away from the road tangent. Keep the emitter
      // on the barrier, and throw the sparks back into the lane.
      const s = sim.value(F.Distance, i);
      const side = Math.sign(sim.now[base + F.Offset]);
      const road = sim.road;
      road.bankedPoint(sim.trackId, s, side * (road.width + 0.55), 0.75, origin);
      rail.setFromEuler(railAngles.set(road.sample(s, 5), road.yaw(s), road.bank(sim.trackId, s)));
      if (Math.abs(sim.now[base + F.Offset]) < road.width - 0.53) scrape[i] = 0;
      else for (let j = 0; j < samples * 3; j++) spark(at, speed, side, 0.7, true);
      scrape[i] -= dt;
    }
    if (hit) burst(at, speed, hit, tier);
    for (let j = 0; j < samples; j++) {
      // Titanium knee-down sparks at extreme grounded lean (|lean| > 0.68).
      if (grounded && !sim.now[base + F.Crash] && Math.abs(lean) > 0.68 && speed > 18) {
        const inside = -Math.sign(lean);
        origin.set(inside * 0.46, 0.12, 0.04);
        at.localToWorld(origin);
        const p = spawn(Kind.Spark, 0.11 + rnd() * 0.2, 0.006 + rnd() * 0.009);
        p.velocity
          .set(inside * (1.2 + rnd() * 4.5), 0.6 + rnd() * 3.8, 2 - speed * (0.46 + rnd() * 0.42))
          .applyQuaternion(at.quaternion);
        p.ground = at.position.y + 0.03;
        p.shade.setRGB(6.4 + rnd() * 2.2, 5.1 + rnd() * 1.4, 2.4 + rnd() * 1.6);
      }
      if (bike.exhaust.visible && (i === sim.viewSlot || tier > 0)) {
        for (const nozzle of bike.exhaust.children) {
          nozzle.getWorldPosition(origin);
          const p = spawn(Kind.Gas, 0.054 + rnd() * 0.031, 0.004 + rnd() * 0.007);
          p.velocity
            .set((rnd() - 0.5) * 6, (rnd() - 0.5) * 4, 4 - speed * rnd() * 0.42)
            .applyQuaternion(at.quaternion);
          p.shade.setRGB(0.19, rnd() + 1.1, 4);
        }
      }
    }
    if (
      grounded &&
      (slip > 0.41 || sim.now[base + F.Crash] || (i === sim.viewSlot && sim.now[base + F.Pitch] < -0.07))
    ) {
      mistRate[i] += dt * (22 + tier * 9);
      while (mistRate[i] >= 1) {
        mistRate[i]--;
        spray(at, speed);
      }
    }
  }

  return {
    root,
    reset() {
      for (const p of pool) p.ttl = 0;
      mistRate.fill(0);
      trailRate.fill(0);
      scrape.fill(0);
      wave = cursor = 0;
    },
    update(
      sim: RaceView,
      bikes: ReturnType<typeof racer>[],
      hits: Contact[],
      camera: T.Camera,
      dt: number,
      tier: number,
      touchdown: number,
    ) {
      const view = sim.viewSlot;
      for (let i = 0; i < bikes.length; i++) {
        if (bikes[i].root.visible && (dt || hits[i]))
          emit(sim, bikes[i], i, hits[i], dt, tier, i === view ? touchdown : 0);
      }
      wave = Math.max(0, wave - dt);
      ring.visible = wave > 0;
      ring.scale.setScalar(17 * (1 - wave / 0.48));
      ring.material.opacity = wave * 2;
      for (const mesh of batches) mesh.count = 0;
      const viewBike = bikes[view] ?? bikes[0];
      forward.set(0, 0, -sim.value(F.Speed, view)).applyQuaternion(viewBike.root.quaternion);
      for (const p of pool) {
        if (p.ttl <= 0) continue;
        p.ttl -= dt;
        if (p.ttl <= 0) continue;
        const remaining = p.ttl / p.life;
        const size = p.size;
        p.p.addScaledVector(p.velocity, dt);
        if (p.type === Kind.Spark || p.type === Kind.Chip) {
          p.velocity.y -= dt * 22;
          if (p.p.y < p.ground && p.velocity.y < 0) {
            p.p.y = p.ground;
            p.velocity.y *= -0.39;
            p.velocity.multiplyScalar(0.84);
          }
        }
        // Never draw a billboard or a shard through the lens.
        if (p.p.distanceToSquared(camera.position) < 1.4) continue;
        ob.position.copy(p.p);
        let batch: T.InstancedMesh = metal;
        if (p.type === Kind.Smoke) {
          batch = mist;
          ob.quaternion.copy(camera.quaternion);
          ob.scale.setScalar(size * (0.31 + 1.65 * (1 - remaining)));
          tint.setScalar(remaining);
        } else if (p.type === Kind.Flash) {
          batch = flare;
          ob.quaternion.copy(camera.quaternion);
          ob.scale.set(size * (1.58 - remaining * 0.4), size * 0.66, 1);
          tint.copy(p.shade).multiplyScalar(remaining * remaining);
        } else if (p.type === Kind.Chip) {
          ob.rotation.set(p.ttl * 16, p.velocity.x, p.ttl * 21);
          ob.scale.set(size, size * 0.42, size * 1.43).multiplyScalar(Math.min(1, remaining * 4));
          tint.copy(p.shade);
        } else {
          // Stretch hot flecks in the direction of their apparent motion.
          direction.subVectors(p.velocity, forward);
          const length = Math.min(0.33, direction.length() * 0.009 + 0.04);
          ob.quaternion.setFromUnitVectors(axis, direction.normalize());
          ob.scale.set(size, size, length).multiplyScalar(Math.min(1, remaining * 2.6));
          tint.copy(p.shade).multiplyScalar(remaining);
        }
        ob.updateMatrix();
        batch.setColorAt(batch.count, tint);
        batch.setMatrixAt(batch.count++, ob.matrix);
      }
      for (const mesh of batches) {
        mesh.visible = mesh.count > 0;
        if (!mesh.visible) continue;
        uploadInstances(mesh);
      }
    },
  };
}
