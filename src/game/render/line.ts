import * as T from "three";
import type { Session } from "../session";
import { Field as F, HEADER, STRIDE, Signal, type RaceView } from "../simulation";
import { reference } from "../progress";
import { Parts, Triangles } from "./geometry";
import { uploadInstances } from "./uploads";
import type { racer } from "./rider";

function gateArchGeometry() {
  const frame = new Parts();
  const dark = 0x1b2030,
    steel = 0x5c6d82;
  for (const d of [-1, 1]) {
    // Swept angled side pylon + base footing + outer wing fin
    frame.box([d * 2.18, 0.14, 0], [0.46, 0.28, 0.62], dark);
    frame.rod([d * 2.18, 0.16, 0], [d * 2.02, 2.75, 0], 0.14, dark, 0.11, 6);
    frame.rod([d * 2.02, 2.75, 0], [d * 1.15, 3.42, 0], 0.12, steel, 0.1, 6);
    frame.box([d * 2.34, 1.55, 0], [0.16, 1.25, 0.28], steel, [0, 0, d * 0.08]);
  }
  // Top chevron header beam
  frame.rod([-1.18, 3.4, 0], [0, 3.74, 0], 0.11, dark, 0.12, 6);
  frame.rod([1.18, 3.4, 0], [0, 3.74, 0], 0.11, dark, 0.12, 6);
  const tmp = new T.MeshBasicMaterial();
  const geo = frame.mesh(tmp).geometry;
  tmp.dispose();
  return geo;
}

function gateStripGeometry() {
  const glow = new Parts();
  const c = 0xffffff;
  for (const d of [-1, 1]) {
    // Inner luminous strip along each pylon + shoulder bar
    glow.rod([d * 2.0, 0.2, 0], [d * 1.86, 2.66, 0], 0.052, c, 0.048, 6);
    glow.rod([d * 1.86, 2.66, 0], [d * 1.08, 3.24, 0], 0.052, c, 0.048, 6);
    // Double chevron fins at the apex
    glow.rod([d * 0.92, 3.28, 0], [0, 3.56, 0], 0.056, c, 0.056, 6);
    glow.rod([d * 0.62, 2.94, 0], [0, 3.18, 0], 0.042, c, 0.042, 6);
    // Side energy notches
    for (let j = 0; j < 4; j++) {
      glow.box([d * 2.24, 0.62 + j * 0.48, 0], [0.06, 0.16, 0.16], c);
    }
  }
  const tmp = new T.MeshBasicMaterial();
  const geo = glow.mesh(tmp).geometry;
  tmp.dispose();
  return geo;
}

// A single mesh follows the elevation, banking and curvature of the road. Distance is
// stored in the UVs so the shader can look ahead across the lap seam.
export function racingLine(sim: RaceView) {
  const { road, gates, trackId } = sim;
  const group = new T.Group(),
    track = new Triangles();
  const originM = { value: 0 },
    velocity = { value: 0 };
  const paint = new T.ShaderMaterial({
    transparent: true,
    depthWrite: false,
    uniforms: { originM, velocity, lengthM: { value: road.length } },
    vertexShader: `
      attribute vec3 color;
      varying vec2 lane;
      varying float stress;
      void main(){
        lane = uv;
        stress = color.r;
        gl_Position = projectionMatrix * modelViewMatrix * vec4(position,1.);
      }`,
    fragmentShader: `
      uniform float originM, lengthM, velocity;
      varying vec2 lane;
      varying float stress;
      void main(){
        float d = mod(lane.y - originM + 4., lengthM) - 4.;
        if(d < 2. || d > 118.) discard;
        float warning = smoothstep(29.,57.,stress * velocity * velocity);
        float x = abs(lane.x*2.-1.);
        float grid = fract(lane.y*.175 + x*.125);
        float mark = smoothstep(.06,.1,grid) * (1.-smoothstep(.235,.3,grid));
        float fade = smoothstep(2.,9.,d)*(1.-smoothstep(62.,118.,d));
        float a = (.075+mark*.8)*(1.-smoothstep(.62,1.,x))*fade;
        gl_FragColor = vec4(mix(vec3(.03,1.5,1.4),vec3(2.,.29,.035),warning),a);
      }`,
  });
  function line(s: number) {
    let x = T.MathUtils.clamp(road.sample(s + 12, 6) * 180, -2.6, 2.6);
    for (const gate of gates) {
      const gap = road.delta(s, gate.s);
      const weight = 1 - T.MathUtils.smoothstep(Math.abs(gap), 7, gap > 0 ? 91 : 62);
      x = T.MathUtils.lerp(x, gate.x, weight);
    }
    return x;
  }
  const offsets = Array.from({ length: road.count }, (_, i) => line((i * road.length) / road.count));
  const edge = (i: number, side: number) => {
    let x = 0;
    for (let k = -9; k <= 9; k++) x += offsets[(i + k + road.count) % road.count] / 19;
    return road.bankedPoint(trackId, (i * road.length) / road.count, x + side * 0.55, 0.046);
  };
  for (let i = 0; i < road.count; i++) {
    const a = (i * road.length) / road.count,
      b = ((i + 1) * road.length) / road.count;
    const stress = Math.max(...[0, 10, 20, 30].map((d) => Math.abs(road.sample(a + d, 6))));
    track.quad(
      edge(i, -1),
      edge(i, 1),
      edge(i + 1, 1),
      edge(i + 1, -1),
      new T.Color(stress, 0, 0),
      0,
      a,
      1,
      b,
    );
  }
  const guide = track.mesh(paint);
  const step = road.length / road.count;
  const span = Math.ceil(118 / step) + 1;
  group.add(guide);

  // 3D Instanced Boost Gates: 2 draw calls total (metallic chevron arch + emissive strips).
  const capacity = Math.max(1, gates.length);
  const archMat = new T.MeshStandardMaterial({
    vertexColors: true,
    roughness: 0.34,
    metalness: 0.72,
  });
  const stripMat = new T.MeshBasicMaterial({
    color: new T.Color(1.4, 2.8, 2.5),
    transparent: true,
    opacity: 0.92,
    blending: T.AdditiveBlending,
    depthWrite: false,
  });
  const archMesh = new T.InstancedMesh(gateArchGeometry(), archMat, capacity);
  const stripMesh = new T.InstancedMesh(gateStripGeometry(), stripMat, capacity);
  archMesh.frustumCulled = stripMesh.frustumCulled = false;
  archMesh.count = stripMesh.count = 0;
  const baseGlow = new T.Color(0.28, 1.0, 0.92);
  const surgeGlow = new T.Color(2.6, 3.0, 2.9);
  const curGlow = new T.Color();
  stripMesh.setColorAt(0, baseGlow);
  group.add(archMesh, stripMesh);

  const gatePos = gates.map(({ s, x }) => road.bankedPoint(trackId, s, x, 0));
  const gateRot = gates.map(
    ({ s }) => new T.Euler(road.sample(s, 5), road.yaw(s), road.bank(trackId, s), "YXZ"),
  );
  const gateWidth = gates.map(({ radius }) => Math.max(0.75, radius / 2.05));
  const pulse = new Float32Array(gates.length);
  const prevDelta = new Float32Array(gates.length).fill(999);
  const dummy = new T.Object3D();

  const pads = new Triangles(),
    mint = new T.Color(0.03, 2.7, 2);
  for (const { s, x, radius } of gates) {
    for (let j = 0; j < 4; j++) {
      const a = s - 0.55 - j * 1.88;
      for (const dir of [-1, 1]) {
        const tip = x + dir * (radius - 0.2);
        pads.quad(
          road.bankedPoint(trackId, a, x, 0.065),
          road.bankedPoint(trackId, a - 0.83, tip, 0.065),
          road.bankedPoint(trackId, a - 1.26, tip, 0.065),
          road.bankedPoint(trackId, a - 0.43, x, 0.065),
          mint,
        );
      }
    }
  }
  group.add(pads.mesh(new T.MeshBasicMaterial({ vertexColors: true, side: T.DoubleSide })));

  return {
    group,
    update(distance: number, enabled: boolean, dt = 0.016) {
      guide.visible = enabled;
      if (enabled) {
        // The shader only paints the next 118 m. A range can't wrap, so let
        // the shader handle the short stretch straddling the finish line.
        const start = Math.floor(road.wrap(distance) / step);
        if (start + span <= road.count) guide.geometry.setDrawRange(start * 6, span * 6);
        else guide.geometry.setDrawRange(0, road.count * 6);
      }
      const view = sim.viewSlot;
      originM.value = distance;
      velocity.value = sim.value(F.Speed, view);
      const hitGate = !!(sim.now[HEADER + view * STRIDE + F.Events] & Signal.Gate);
      const playerX = sim.value(F.Offset, view);
      let count = 0;
      for (let i = 0; i < gates.length; i++) {
        const g = gates[i];
        const d = road.delta(distance, g.s);
        if (
          (prevDelta[i] > 0 && prevDelta[i] < 18 && d <= 0 && Math.abs(playerX - g.x) < g.radius + 1.5) ||
          (hitGate && Math.abs(d) < 7)
        ) {
          pulse[i] = 1;
        }
        prevDelta[i] = d;
        if (pulse[i] > 0) pulse[i] = Math.max(0, pulse[i] - dt * 2.1);
        const p = pulse[i];
        if (d <= -10 || d >= 185) continue;
        dummy.position.copy(gatePos[i]);
        dummy.rotation.copy(gateRot[i]);
        const w = gateWidth[i];
        dummy.scale.set(w, 1, 1);
        dummy.updateMatrix();
        archMesh.setMatrixAt(count, dummy.matrix);
        // Expand and surge-fade emissive strips when crossed
        const expand = p > 0 ? 1 + (1 - p) * 0.52 : 1;
        dummy.scale.set(w * expand, expand, 1 + p * 0.6);
        dummy.updateMatrix();
        stripMesh.setMatrixAt(count, dummy.matrix);
        if (p > 0) {
          curGlow.copy(baseGlow).lerp(surgeGlow, p).multiplyScalar(0.3 + 0.7 * p);
        } else {
          curGlow.copy(baseGlow);
        }
        stripMesh.setColorAt(count, curGlow);
        count++;
      }
      archMesh.count = stripMesh.count = count;
      uploadInstances(archMesh);
      uploadInstances(stripMesh);
    },
  };
}

// Bake the posed rider into one translucent silhouette. It only samples the
// previous record and never enters the physics or collision lists.
export function paceBike(s: Session, model: ReturnType<typeof racer>) {
  model.update(s.sim, 0, 0);
  model.root.position.set(0, 0, 0);
  model.root.quaternion.identity();
  model.root.updateMatrixWorld(true);
  const parts = new Parts();
  model.chassis.traverseVisible((node) => {
    if (node instanceof T.Mesh)
      parts.add(node.geometry.clone().applyMatrix4(node.matrixWorld), 0xffffff);
  });
  const material = new T.ShaderMaterial({
    transparent: true,
    depthWrite: false,
    uniforms: { fade: { value: 1 } },
    vertexShader: `
      varying float rim;
      void main(){
        vec4 p = modelViewMatrix*vec4(position,1.);
        rim = pow(1.-abs(dot(normalize(normalMatrix*normal),normalize(-p.xyz))),2.);
        gl_Position = projectionMatrix*p;
      }`,
    fragmentShader: `
      varying float rim;
      uniform float fade;
      void main(){
        float stripe = .5+.5*sin(gl_FragCoord.y*1.85);
        gl_FragColor=vec4(vec3(.17,1.9,2.7)*(.38+rim),fade*(.06+.075*stripe+.28*rim));
      }`,
  });
  const mesh = parts.mesh(material);
  return {
    mesh,
    update(time: number, distance: number) {
      mesh.visible = false;
      if (!s.ghost.length || time > s.bestBefore) return;
      const ref = reference(s.ghost, 0, time * 1000);
      const d = ref(1) / 100,
        x = ref(2) / 100;
      const gap = d - distance;
      if (gap < -2 || gap > 160) return;
      const delta = Math.hypot(gap, x - s.sim.value(F.Offset));
      if (delta < 0.65) return;
      mesh.visible = true;
      const road = s.sim.road;
      const flight = ref(4) / 100;
      const groundBlend = 1 - T.MathUtils.smoothstep(flight, 0, 0.9);
      const bank = road.bank(s.sim.trackId, d) * groundBlend;
      road.bankedPoint(s.sim.trackId, d, x, flight, mesh.position);
      mesh.rotation.set(road.sample(d, 5), road.yaw(d), ref(3) / 1000 + bank * 0.55, "YXZ");
      material.uniforms.fade.value = T.MathUtils.smoothstep(delta, 0.65, 2);
    },
  };
}
