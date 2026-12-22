import * as T from "three";
import type { Session } from "../session";
import { Field as F, type Simulation } from "../simulation";
import { reference } from "../progress";
import { Parts, Triangles, texture } from "./geometry";
import type { racer } from "./rider";

// A single mesh follows the elevation and curvature of the road. Distance is
// stored in the UVs so the shader can look ahead across the lap seam.
export function racingLine(sim: Simulation) {
  const { road, gates } = sim;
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
    return road.point((i * road.length) / road.count, x + side * 0.55, 0.046);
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
  group.add(guide);

  const portal = texture(768, 512, (c) => {
    c.shadowColor = "#00ffd9";
    c.lineJoin = "round";
    for (const side of [1, -1]) {
      c.save();
      c.translate(384, 0);
      c.scale(side, 1);
      const gradient = c.createLinearGradient(0, 86, 0, 512);
      gradient.addColorStop(0, "#04fee500");
      gradient.addColorStop(1, "#15fedf58");
      c.fillStyle = gradient;
      c.fillRect(0, 86, 279, 426);
      c.shadowBlur = 19;
      for (const w of [18, 6]) {
        c.strokeStyle = w === 6 ? "#edfffa" : "#00e8c2";
        c.lineWidth = w;
        c.beginPath();
        c.moveTo(278, 512);
        c.lineTo(278, 149);
        c.lineTo(218, 89);
        c.lineTo(82, 89);
        c.stroke();
      }
      c.fillStyle = "#90fff2";
      for (let j = 0; j < 5; j++) c.fillRect(298, 405 + j * 23, 13, 11);
      c.restore();
    }
    for (const y of [63, 96]) {
      c.beginPath();
      c.moveTo(335, y + 12);
      c.lineTo(384, y - 12);
      c.lineTo(433, y + 12);
      c.lineWidth = 15;
      c.strokeStyle = "#fff";
      c.stroke();
    }
  });
  const mat = new T.MeshBasicMaterial({
    map: portal,
    transparent: true,
    opacity: 0.94,
    depthWrite: false,
    fog: false,
    color: new T.Color(1.2, 2.3, 2.1),
  });
  const posts = gates.map(({ s, x, radius }) => {
    const mesh = new T.Mesh(new T.PlaneGeometry((radius * 768) / 278, 3.52), mat);
    road.point(s, x, 1.72, mesh.position);
    mesh.rotation.y = road.yaw(s);
    group.add(mesh);
    return mesh;
  });
  const pads = new Triangles(),
    mint = new T.Color(0.03, 2.7, 2);
  for (const { s, x, radius } of gates) {
    for (let j = 0; j < 4; j++) {
      const a = s - 0.55 - j * 1.88;
      for (const dir of [-1, 1]) {
        const tip = x + dir * (radius - 0.2);
        pads.quad(
          road.point(a, x, 0.065),
          road.point(a - 0.83, tip, 0.065),
          road.point(a - 1.26, tip, 0.065),
          road.point(a - 0.43, x, 0.065),
          mint,
        );
      }
    }
  }
  group.add(pads.mesh(new T.MeshBasicMaterial({ vertexColors: true, side: T.DoubleSide })));
  return {
    group,
    update(distance: number, enabled: boolean) {
      guide.visible = enabled;
      originM.value = distance;
      velocity.value = sim.value(F.Speed);
      posts.forEach((mesh, i) => {
        const d = road.delta(distance, gates[i].s);
        mesh.visible = d > -0.5 && d < 180;
      });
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
      road.point(d, x, ref(4) / 100, mesh.position);
      mesh.rotation.set(road.sample(d, 5), road.yaw(d), ref(3) / 1000, "YXZ");
      material.uniforms.fade.value = T.MathUtils.smoothstep(delta, 0.65, 2);
    },
  };
}
