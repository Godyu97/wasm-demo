import * as T from "three";
import { BlendFunction, Effect, EffectAttribute } from "postprocessing";
import { Field as F, HEADER, STRIDE, BOX_START, RIDERS, Signal, Simulation } from "../simulation";
import { radial, texture } from "./geometry";

export class Lens extends Effect {
  reset() {
    this.speed.value = this.shock.value = 0;
  }
  speed = new T.Uniform(0);
  shock = new T.Uniform(0);
  constructor() {
    super(
      "ChaseLens",
      `
      uniform float speed;
      uniform float shock;
      void mainImage(const in vec4 inputColor,const in vec2 uv,out vec4 outputColor){
        vec2 edge=uv-vec2(.5,.56);
        float dist=dot(edge,edge);
        vec3 c=inputColor.rgb;
        if(speed>.01 && dist>.045){
          vec2 stepUV=edge*dist*speed*.029;
          for(int i=1;i<5;i++)c+=texture2D(inputBuffer,uv-stepUV*float(i)).rgb;
          c*=.2;
        }
        if(shock>.01){
          vec2 shift=edge*shock*.028;
          c.r=texture2D(inputBuffer,uv+shift).r;
          c.b=texture2D(inputBuffer,uv-shift).b;
        }
        c*=1.-smoothstep(.075,.59,dist)*.59;
        outputColor=vec4(c,inputColor.a);
      }`,
      { attributes: EffectAttribute.CONVOLUTION, blendFunction: BlendFunction.NORMAL },
    );
    this.uniforms.set("speed", this.speed);
    this.uniforms.set("shock", this.shock);
  }
}

function insignia(kind: number) {
  const color = ["", "#10eaff", "#ffac2b", "#bf71ff", "#37fc94"][kind];
  const tex = texture(128, 128, (c) => {
    c.fillStyle = "#141428";
    c.strokeStyle = color;
    c.lineWidth = 8;
    c.beginPath();
    c.moveTo(64, 5);
    c.lineTo(123, 64);
    c.lineTo(64, 123);
    c.lineTo(5, 64);
    c.closePath();
    c.fill();
    c.stroke();
    c.fillStyle = color;
    c.lineWidth = 6;
    if (kind === 1) {
      c.beginPath();
      c.moveTo(72, 22);
      c.lineTo(40, 68);
      c.lineTo(60, 68);
      c.lineTo(53, 104);
      c.lineTo(87, 56);
      c.lineTo(66, 56);
      c.fill();
    } else if (kind === 2) {
      c.beginPath();
      c.moveTo(64, 26);
      c.bezierCurveTo(39, 61, 30, 92, 64, 92);
      c.bezierCurveTo(98, 92, 89, 61, 64, 26);
      c.fill();
    } else if (kind === 3) {
      for (const r of [10, 24]) {
        c.beginPath();
        c.arc(64, 64, r, 0, Math.PI * 2);
        c.stroke();
      }
    } else {
      c.fillRect(56, 35, 16, 58);
      c.fillRect(35, 56, 58, 16);
    }
  });
  return new T.SpriteMaterial({ map: tex, color: new T.Color(2, 2, 2), depthWrite: false });
}

export function pickups(sim: Simulation) {
  const root = new T.Group();
  const types = Array.from({ length: 4 }, (_, i) => insignia(i + 1));
  const total = sim.now[5];
  const boxes = Array.from({ length: total }, (_, i) => {
    const n = BOX_START + i * 4;
    const sprite = new T.Sprite(types[sim.now[n + 2] - 1]);
    sim.road.point(sim.now[n], sim.now[n + 1], 0, sprite.position);
    root.add(sprite);
    return sprite;
  });
  const oilMat = new T.MeshStandardMaterial({ roughness: 0.07, metalness: 0.62, color: 0x100e19 });
  const oil = new T.InstancedMesh(new T.CircleGeometry(1, 16).rotateX(-Math.PI / 2), oilMat, RIDERS);
  const slick = new T.Object3D();
  slick.scale.set(1.63, 1, 2.24);
  oil.frustumCulled = false;
  root.add(oil);
  return {
    root,
    update(time: number) {
      const current = sim.now,
        s = sim.value(F.Distance);
      for (let i = 0; i < total; i++) {
        const n = BOX_START + 4 * i,
          sprite = boxes[i],
          d = sim.road.delta(s, current[n]);
        sprite.visible = d < 175 && d > -2 && current[n + 3] === 0;
        if (sprite.visible) {
          sprite.position.y = sim.road.sample(current[n], 1) + 1.26 + Math.sin(time * 3 + i) * 0.14;
          sprite.scale.setScalar(1.38 + Math.sin(time * 4 + i) * 0.09);
        }
      }
      oil.count = 0;
      for (let i = 0; i < RIDERS; i++) {
        const n = BOX_START + total * 4 + i * 3;
        if (current[n + 2] <= 0) continue;
        sim.road.point(current[n], current[n + 1], 0.038, slick.position);
        slick.rotation.set(sim.road.sample(current[n], 5), sim.road.yaw(current[n]), 0, "YXZ");
        slick.updateMatrix();
        oil.setMatrixAt(oil.count++, slick.matrix);
      }
      oil.instanceMatrix.needsUpdate = true;
    },
  };
}

export function particles() {
  const root = new T.Group(),
    count = 384;
  const spatter = new T.InstancedMesh(new T.BoxGeometry(), new T.MeshBasicMaterial(), count);
  const mist = new T.InstancedMesh(
    new T.PlaneGeometry(),
    new T.MeshBasicMaterial({ map: radial("#bebdcc"), transparent: true, depthWrite: false }),
    count,
  );
  spatter.frustumCulled = mist.frustumCulled = false;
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
  ring.visible = false;
  root.add(spatter, mist, ring);
  const pool = Array.from({ length: count }, () => ({
    p: new T.Vector3(),
    velocity: new T.Vector3(),
    ttl: 0,
    size: 0,
    type: 0,
    shade: new T.Color(),
  }));
  const ob = new T.Object3D(),
    color = new T.Color();
  let cursor = 0,
    wave = 0;
  // 0 sparks, 1 debris, 2 exhaust flame, 3 tire smoke
  function emit(type: number, at: T.Object3D, x: number, y: number, z: number) {
    const p = pool[cursor++ % count];
    p.type = type;
    p.p.set(x, y, z).applyQuaternion(at.quaternion).add(at.position);
    const rand = Math.random;
    p.velocity.set((rand() - 0.5) * 9, rand() * 6, rand() * 10 - 4);
    p.ttl = rand() * 0.32 + 0.21;
    p.size = rand() * 0.047 + 0.02;
    p.shade.setRGB(5, rand() * 2.5 + 0.6, 0.12);
    if (type === 1) {
      p.shade.setHex(rand() > 0.5 ? 0x2c2632 : 0xce3020);
      p.size *= 2.2;
      p.ttl += 0.4;
    }
    if (type === 2) {
      p.ttl = 0.021 + rand() * 0.031;
      p.velocity.set((rand() - 0.5) * 1.68, rand() * 0.66, 3);
      p.shade.setRGB(0.09, rand() * 3 + 1, 5);
      p.size = 0.009 + rand() * 0.023;
    }
    if (type === 3) {
      p.ttl = 0.62;
      p.velocity.y *= 0.35;
      p.velocity.x *= 0.43;
    }
    p.velocity.applyQuaternion(at.quaternion);
  }
  return {
    root,
    reset() {
      for (const p of pool) p.ttl = 0;
      wave = 0;
    },
    update(sim: Simulation, bikes: T.Group[], camera: T.Camera, dt: number, tier: number) {
      for (let i = 0; i < RIDERS && dt > 0; i++) {
        const b = bikes[i];
        if (!b.visible) continue;
        const n = HEADER + STRIDE * i,
          flags = sim.now[n + F.Events];
        if (flags & Signal.Shock) {
          ring.position.copy(b.position);
          ring.position.y += 0.6;
          wave = 0.48;
        }
        if (flags & (Signal.Hit | Signal.Wall | Signal.Strike | Signal.Crash)) {
          for (let j = 0; j < 6 * (tier + 1); j++) emit(0, b, 0, 0.87, 0);
          if (flags & Signal.Crash) for (let j = 0; j < 8 * (tier + 1); j++) emit(1, b, 0, 0.83, 0);
        }
        if (Math.abs(sim.now[n + F.Lean]) > 0.8 && sim.now[n + F.Slip] > 0.55)
          emit(0, b, Math.sign(-sim.now[n + F.Lean]) * 0.38, 0.04, 0);
        if (sim.now[n + F.Boost]) for (const x of [-0.37, 0.37]) emit(2, b, x, 0.644, 1.08);
        if (
          sim.now[n + F.Slip] > 0.41 ||
          sim.now[n + F.Crash] ||
          (i === 0 && sim.now[n + F.Pitch] < -0.07)
        )
          emit(3, b, 0, 0.17, 0.96);
      }
      wave = Math.max(0, wave - dt);
      ring.visible = wave > 0;
      ring.scale.setScalar(17 * (1 - wave / 0.48));
      ring.material.opacity = wave * 2;
      let sparks = 0,
        smoke = 0;
      for (const p of pool) {
        if (p.ttl <= 0) continue;
        p.ttl -= dt;
        p.p.addScaledVector(p.velocity, dt);
        ob.position.copy(p.p);
        if (p.type === 3) {
          ob.quaternion.copy(camera.quaternion);
          ob.scale.setScalar(1.61 - p.ttl * 2);
          mist.setColorAt(smoke, color.setScalar(Math.max(0, p.ttl)));
          ob.updateMatrix();
          mist.setMatrixAt(smoke++, ob.matrix);
        } else {
          p.velocity.y -= dt * 17;
          ob.rotation.set(p.type === 2 ? 0 : p.ttl * 10, p.type === 2 ? 0 : p.velocity.x, p.ttl * 8);
          const size = p.size * Math.min(1, Math.max(0, p.ttl * 20));
          ob.scale.set(size, size, size * (p.type === 1 ? 1.5 : 5));
          spatter.setColorAt(sparks, p.shade);
          ob.updateMatrix();
          spatter.setMatrixAt(sparks++, ob.matrix);
        }
      }
      mist.count = smoke;
      spatter.count = sparks;
      for (const m of [mist, spatter]) {
        m.instanceMatrix.needsUpdate = true;
        if (m.instanceColor) m.instanceColor.needsUpdate = true;
      }
    },
  };
}

// A single dynamic strip buffer for tail lights, rims and weapon arcs.
export function ribbons() {
  const count = RIDERS * 3,
    steps = 16;
  const geo = new T.BufferGeometry(),
    xyz = new T.BufferAttribute(new Float32Array(count * steps * 6), 3),
    rgb = new T.BufferAttribute(new Float32Array(count * steps * 6), 3);
  const indices: number[] = [];
  for (let j = 0; j < count; j++)
    for (let i = 1; i < steps; i++) {
      const v = (j * steps + i) * 2;
      indices.push(v - 2, v - 1, v, v, v - 1, v + 1);
    }
  geo.setAttribute("position", xyz);
  geo.setAttribute("color", rgb);
  geo.setIndex(indices);
  const mesh = new T.Mesh(
    geo,
    new T.MeshBasicMaterial({
      vertexColors: true,
      blending: T.AdditiveBlending,
      depthWrite: false,
      transparent: true,
      side: T.DoubleSide,
      forceSinglePass: true,
    }),
  );
  mesh.frustumCulled = false;
  const offset = new T.Vector3();
  const ages = new Float32Array(count);
  const previous = Array.from({ length: count }, () => new T.Vector3());
  const delta = new T.Vector3();
  const shade = new T.Color();
  function feed(
    j: number,
    target: T.Object3D,
    x: number,
    y: number,
    z: number,
    width: number,
    color: string,
    on: boolean,
    dt: number,
    anchor?: T.Vector3,
  ) {
    const start = j * steps * 6;
    if (!on && !ages[j]) return;
    if (anchor) {
      // A swing stays relative to the rider, unlike the exhaust wake.
      delta.subVectors(anchor, previous[j]);
      previous[j].copy(anchor);
      if (ages[j])
        for (let k = start; k < start + steps * 6; k += 3) {
          xyz.array[k] += delta.x;
          xyz.array[k + 1] += delta.y;
          xyz.array[k + 2] += delta.z;
        }
    }
    offset.set(x, y, z);
    target.localToWorld(offset);
    if (!on) ages[j] = Math.max(0, ages[j] - dt * 6);
    else ages[j] = 1;
    if (!ages[j]) {
      rgb.array.fill(0, start, start + steps * 6);
      return;
    }
    if (dt > 0) {
      xyz.array.copyWithin(start + 6, start, start + 6 * (steps - 1));
      for (let i = 0; i < 2; i++)
        xyz.setXYZ(j * steps * 2 + i, offset.x, offset.y + width * i, offset.z);
    }
    shade.set(color);
    for (let k = 0; k < steps; k++) {
      const index = (j * steps + k) * 2;
      const d = Math.hypot(
        xyz.getX(index) - offset.x,
        xyz.getY(index) - offset.y,
        xyz.getZ(index) - offset.z,
      );
      const a = Math.max(0, 1 - d / 6) * (1 - k / steps) * ages[j] * 2;
      for (const i of [index, index + 1]) rgb.setXYZ(i, shade.r * a, shade.g * a, shade.b * a);
      if (d > 8) for (const i of [index, index + 1]) xyz.setXYZ(i, offset.x, offset.y, offset.z);
    }
  }
  return {
    mesh,
    feed,
    reset() {
      ages.fill(0);
      rgb.array.fill(0);
      xyz.array.fill(0);
    },
    flush() {
      xyz.needsUpdate = rgb.needsUpdate = true;
    },
  };
}
