import * as T from "three";
import type { Artwork } from "./art";
import { RoomEnvironment } from "three/addons/environments/RoomEnvironment.js";
import { Reflector } from "three/addons/objects/Reflector.js";
import { Session, paint, neon } from "../session";
import { finishes, motorcycle } from "./motorcycle";
import { graphics } from "./livery";
import { Parts, random, radial, texture, disposeTree } from "./geometry";
import type { Road } from "../simulation";

function courseTube(road: Road) {
  const points = Array.from({ length: 192 }, (_, i) => road.point((i * road.length) / 192));
  const box = new T.Box3().setFromPoints(points),
    mid = box.getCenter(new T.Vector3()),
    scale = 2.4 / box.getSize(new T.Vector3()).length();
  const path = new T.CatmullRomCurve3(
    points.map((p) => p.sub(mid).multiplyScalar(scale)),
    true,
  );
  return new T.TubeGeometry(path, 384, 0.012, 6, true);
}

export function garage(scene: T.Scene, gl: T.WebGLRenderer, s: Session, art: Artwork) {
  const rng = random(211),
    c = s.config;
  const room = new RoomEnvironment(),
    gen = new T.PMREMGenerator(gl),
    env = gen.fromScene(room);
  room.dispose();
  gen.dispose();
  scene.environment = env.texture;
  scene.environmentIntensity = 0.48;
  scene.background = new T.Color(0x121632);
  scene.fog = new T.FogExp2(0x091026, 0.048);
  const mats = finishes();
  let activeBody = c.body,
    activeLights = c.lights;
  const bike = motorcycle(0, mats, paint[activeBody], neon[activeLights]);
  bike.flames.visible = false;
  bike.root.rotation.y = 2.22;
  // Index painted, neon, and printed livery meshes once so setPaint hot-swaps in-place.
  const initBodyCol = new T.Color(paint[activeBody]);
  const initNeonCol = new T.Color(neon[activeLights]);
  const paintVerts: { attr: T.BufferAttribute; indices: number[] }[] = [];
  const neonVerts: { attr: T.BufferAttribute; indices: number[] }[] = [];
  let liveryMesh: T.Mesh | null = null;
  bike.root.traverse((obj) => {
    if (!(obj instanceof T.Mesh)) return;
    const mat = obj.material;
    if (mat === mats.paint || mat === mats.frame) {
      const col = obj.geometry.getAttribute("color");
      if (col instanceof T.BufferAttribute) {
        const indices: number[] = [];
        for (let i = 0; i < col.count; i++) {
          if (
            Math.abs(col.getX(i) - initBodyCol.r) +
              Math.abs(col.getY(i) - initBodyCol.g) +
              Math.abs(col.getZ(i) - initBodyCol.b) <
            0.015
          )
            indices.push(i);
        }
        if (indices.length) paintVerts.push({ attr: col, indices });
      }
    } else if (mat === mats.led) {
      const col = obj.geometry.getAttribute("color");
      if (col instanceof T.BufferAttribute) {
        const indices: number[] = [];
        for (let i = 0; i < col.count; i++) {
          if (
            Math.abs(col.getX(i) - initNeonCol.r) +
              Math.abs(col.getY(i) - initNeonCol.g) +
              Math.abs(col.getZ(i) - initNeonCol.b) <
            0.015
          )
            indices.push(i);
        }
        if (indices.length) neonVerts.push({ attr: col, indices });
      }
    } else if (mat instanceof T.MeshPhysicalMaterial && !mat.vertexColors && mat.map) {
      liveryMesh = obj;
    }
  });
  // Contact patches stay under the wheels when the turntable rotates.
  const patch = new T.MeshBasicMaterial({
    map: radial("#000000"), transparent: true, opacity: 0.94, depthWrite: false,
  });
  for (const z of [-0.79, 0.79]) {
    const shadow = new T.Mesh(new T.PlaneGeometry(0.61, 0.92), patch);
    shadow.rotation.x = -Math.PI / 2;
    shadow.position.set(0, 0.009, z);
    bike.root.add(shadow);
  }
  const washMat = new T.MeshBasicMaterial({
    map: radial("#ffffff"),
    color: new T.Color(neon[activeLights]),
    transparent: true,
    opacity: 0.24,
    depthWrite: false,
    blending: T.AdditiveBlending,
  });
  const wash = new T.Mesh(new T.PlaneGeometry(1.65, 2.2), washMat);
  wash.rotation.x = -Math.PI / 2;
  wash.position.y = 0.015;
  bike.root.add(wash);
  const swapCol = new T.Color();
  function setPaint(bodyIndex: number, lightsIndex: number) {
    if (bodyIndex === activeBody && lightsIndex === activeLights) return;
    activeBody = bodyIndex;
    activeLights = lightsIndex;
    const bodyHex = paint[bodyIndex],
      neonHex = neon[lightsIndex];
    swapCol.set(bodyHex);
    for (const { attr, indices } of paintVerts) {
      for (let i = 0; i < indices.length; i++) attr.setXYZ(indices[i], swapCol.r, swapCol.g, swapCol.b);
      attr.needsUpdate = true;
    }
    swapCol.set(neonHex);
    for (const { attr, indices } of neonVerts) {
      for (let i = 0; i < indices.length; i++) attr.setXYZ(indices[i], swapCol.r, swapCol.g, swapCol.b);
      attr.needsUpdate = true;
    }
    washMat.color.copy(swapCol);
    if (liveryMesh) {
      const prev = liveryMesh.material as T.MeshPhysicalMaterial;
      liveryMesh.material = graphics(bodyHex, neonHex);
      prev.map?.dispose();
      prev.dispose();
    }
  }
  const reducedMotion = matchMedia("(prefers-reduced-motion: reduce)");
  const beams = new Parts(),
    cyan = new Parts(),
    red = new Parts();
  const ice = 0x23eeff,
    pink = 0xff175c;
  for (let i = -4; i <= 4; i++) {
    const x = i * 3.6 - 0.56;
    beams.box([x, 3, -6], [0.22, 7, 0.62], 0x19202a).box([x, 4, 0], [0.32, 0.45, 13], 0x343b56);
    cyan.box([x + 0.15, 2, -5.67], [0.016, 4, 0.042], ice);
    for (let j = 0; j < 5; j++) beams.box([x, 0.35 + j * 0.76, -5.7], [0.29, 0.04, 0.25], 0x424355);
    for (let j = 0; j < 4; j++)
      red.box([x + 0.45 + j * 0.13, 0.42, -5], [0.055, 0.3, 0.05], pink, [0, 0, -0.38]);
  }
  for (const [x, d] of [[-3.42, 1], [2.31, -1]]) {
    for (let i = 0; i < 2; i++) {
      const foot = x + d * (0.4 + 0.18 * i);
      const top = foot + d * 1.24;
      beams.rod([foot, 0.2, -4.29], [top, 4, -4.29], 0.075, 0x12172a, 0.075, 6);
      (d > 0 ? cyan : red).rod([foot, 0.2, -4.2], [top, 4, -4.2], 0.019, d > 0 ? ice : pink);
    }
  }
  for (const y of [0.21, 0.32, 3.48, 3.66, 3.9]) {
    beams.rod([-13, y, -5.42], [13, y, -5.42], 0.054, 0x374556);
  }
  for (let i = 0; i < 13; i++) {
    const z = -5 + i * 0.8;
    beams.box([0, 4.2, z], [24, 0.17, 0.29], 0x252e40);
    if (i % 3 === 0) cyan.box([0, 4.09, z], [10, 0.05, 0.12], 0xbbfaff);
  }
  for (const x of [-7, -4, 4, 7]) {
    beams.box([x, 1.7, -3], [0.95, 5, 0.9], 0x202332);
    red.box([x, 1.74, -2.54], [0.07, 3.1, 0.025], pink);
    for (let j = 0; j < 9; j++) beams.box([x, 0.25 + j * 0.32, -2.52], [1, 0.038, 0.16], 0x454860);
  }
  beams.box([3.08, 1.9, -4.92], [3.7, 4.2, 0.18], 0x171c29);
  for (let i = 0; i < 13; i++) beams.box([3.08, 0.32 + i * 0.29, -4.79], [3.7, 0.02, 0.08], 0x131626);
  red.box([3.08, 0.22, -4.65], [3.6, 0.025, 0.04], pink);
  cyan.box([-0.55, 0.5, -4.9], [2, 0.04, 0.04], ice);
  const sign = texture(1024, 1024, (g) => {
    g.fillStyle = "#758198";
    g.font = "italic 900 680px Arial";
    g.fillText("07", 100, 705);
    g.font = "bold 50px monospace";
    g.fillStyle = "#65e6fa";
    g.fillText("B A Y   /   M R - 0 7", 161, 822);
    for (let i = 0; i < 120; i++) g.clearRect(0, rng() * 1024, 1024, 1 + rng() * 3);
  });
  const panel = new T.Mesh(
    new T.PlaneGeometry(1.66, 1.66),
    new T.MeshBasicMaterial({ map: sign, transparent: true, opacity: 0.52 }),
  );
  panel.position.set(2.26, 1.85, -4.65);
  const harbour = new T.Mesh(
    new T.PlaneGeometry(26, 13),
    new T.MeshBasicMaterial({ map: art.map("harbour"), fog: false, color: 0xb5c7e4 }),
  );
  harbour.position.set(1.9, 2.75, -15);
  const rain = new T.BufferGeometry();
  const dropsData = new Float32Array(1600 * 6);
  for (let i = 0; i < dropsData.length; i += 6) {
    const x = rng() * 22 - 11,
      y = rng() * 9,
      z = -6 - rng() * 3;
    dropsData.set([x, y, z, x + 0.017, y + 0.16, z], i);
  }
  rain.setAttribute("position", new T.BufferAttribute(dropsData, 3));
  const drops = new T.LineSegments(
    rain,
    new T.LineBasicMaterial({ color: 0x93daff, transparent: true, opacity: 0.12 }),
  );
  const floor = new Reflector(new T.PlaneGeometry(40, 40), {
    textureWidth: 768,
    textureHeight: 512,
    color: 0x535971,
  });
  floor.rotation.x = -Math.PI / 2;
  floor.position.y = -0.007;
  const mat = floor.material as T.ShaderMaterial;
  const concrete = art.map("concrete");
  const grain = art.map("concrete-normal");
  mat.uniforms.concrete = { value: concrete };
  mat.uniforms.grain = { value: grain };
  mat.vertexShader =
    "varying vec2 slab;\n" +
    mat.vertexShader.replace("void main() {", "void main() { slab=position.xy/3.6;");
  mat.fragmentShader = `
    varying vec2 slab;
    uniform sampler2D concrete, grain;
    uniform sampler2D tDiffuse;
    varying vec4 vUv;
    void main(){
      float wear=texture2D(concrete,slab).g;
      vec2 slope=texture2D(grain,slab).xy-.5;
      vec2 p=vUv.xy/vUv.w + slope*vec2(.045,.32);
      float gloss=clamp(.63-wear*2.5,.06,.54);
      vec3 mirror=texture2D(tDiffuse,p).rgb;
      vec3 floorColor=vec3(.17,.225,.32)*wear*wear*7.;
      gl_FragColor=vec4(mirror*gloss+floorColor,1.);
      #include <tonemapping_fragment>
      #include <colorspace_fragment>
    }`;
  const lit = new T.MeshBasicMaterial({ vertexColors: true, color: new T.Color(1.7, 1.7, 1.7) });
  for (let i = 0; i < 60; i++) {
    const a = (i * Math.PI) / 30;
    for (const r of [1.54, 1.63])
      (i % 15 < 3 ? red : cyan).box(
        [r * Math.sin(a), 0.002, r * Math.cos(a)],
        [i % 15 < 3 ? 0.1 : 0.15, 0.004, r === 1.54 ? 0.012 : 0.024],
        i % 15 < 3 ? pink : ice,
        [0, a, 0],
      );
  }
  for (let i = -6; i <= 6; i++)
    beams
      .box([i * 1.8, -0.005, 0], [0.012, 0.005, 18], 0x252a35)
      .box([0, -0.005, i * 1.8], [22, 0.005, 0.012], 0x252a35);
  scene.add(
    floor,
    panel,
    drops,
    beams.mesh(new T.MeshStandardMaterial({ vertexColors: true, metalness: 0.55, roughness: 0.4 })),
    harbour,
    cyan.mesh(lit),
    red.mesh(lit),
    bike.root,
  );
  for (const [x, y, z, col, p] of [
    [-1.85, 2.0, -1.45, ice, 15],
    [1.7, 1.35, -1.4, pink, 17],
    [0.5, 3.1, 1.6, 0xf3f6ff, 10],
  ]) {
    const light = new T.PointLight(col, p, 8);
    light.position.set(x, y, z);
    scene.add(light);
  }
  let road = s.sim.road;
  const map = new T.Group();
  const outline = new T.Mesh(
    courseTube(road),
    new T.MeshBasicMaterial({ color: new T.Color(0.1, 4, 5) }),
  );
  map.add(outline);
  const city = new Parts();
  for (let i = 0; i < 150; i++) {
    const h = rng() * 0.32;
    city.box([rng() * 1.8 - 0.9, h / 2 - 0.2, rng() * 1.8 - 0.9], [0.055, h, 0.055], ice);
  }
  map.add(
    city.mesh(
      new T.MeshBasicMaterial({ color: ice, wireframe: true, transparent: true, opacity: 0.12 }),
    ),
  );
  map.position.y = 0.8;
  scene.add(map);
  const rack = new T.Group();
  const stand = new Parts();
  stand.box([0, 0, 0], [1.3, 1.7, 0.13], 0x131e34);
  for (let i = 0; i < 9; i++) stand.box([0, i * 0.17 - 0.69, 0.08], [1.19, 0.023, 0.06], 0x356182);
  stand.rod([0.2, -0.49, 0.16], [0.39, 0.49, 0.16], 0.034, 0xf39f28, 0.084);
  for (let i = 0; i < 17; i++)
    stand.add(
      new T.TorusGeometry(0.048, 0.01, 6, 10),
      0xc8e1fa,
      [-0.29, 0.56 - i * 0.068, 0.15],
      [0, i % 2, 0],
    );
  rack.add(stand.mesh(new T.MeshStandardMaterial({ vertexColors: true })));
  rack.position.set(-2.3, 1.15, -2.9);
  scene.add(rack);
  const destination = new T.Vector3();
  let horizontal = 0,
    vertical = 0;
  let t = 0;
  return {
    setPaint,
    frame(camera: T.PerspectiveCamera, dt: number) {
      if (!reducedMotion.matches) t += dt;
      drops.position.y = -((t * 4) % 4);
      const tracks = s.mode === "tracks",
        detail = s.mode === "garage",
        mobile = camera.aspect < 0.8;
      rack.visible = detail;
      bike.root.visible = !tracks;
      if (tracks && road !== s.sim.road) {
        road = s.sim.road;
        outline.geometry.dispose();
        outline.geometry = courseTube(road);
      }
      map.visible = tracks;
      map.rotation.y = t * 0.15;
      map.scale.setScalar(camera.aspect < 1.35 ? .8 : .91);
      const angle = 2.22 + s.angle + (detail ? 0 : 0.14 * Math.sin(t * 0.29));
      bike.root.rotation.y = angle;
      wash.material.opacity = 0.32 + 0.055 * Math.cos(t * 2.45);
      bike.chassis.position.y = 0.002 * Math.sin(38 * t);
      camera.fov = 34;
      const radius = mobile ? 4.16 / camera.aspect : Math.max(3.67, 6.23 / camera.aspect);
      const k = 1 - Math.exp(-dt * 7);
      camera.position.lerp(
        destination.set(0, tracks ? 3.6 : detail ? 1.48 : 0.975, radius * (detail ? 1.18 : 1)),
        t > 0 ? k : 1,
      );
      camera.lookAt(0, 0.69, 0);
      horizontal = T.MathUtils.lerp(
        horizontal,
        mobile ? 0 : tracks ? -260 : detail ? -205 : -170,
        t > 0 ? k : 1,
      );
      vertical = T.MathUtils.lerp(vertical, tracks ? 151 : mobile ? (detail ? 303 : 142) : 10, t > 0 ? k : 1);
      camera.setViewOffset(
        1000 * camera.aspect,
        1000,
        horizontal * camera.aspect,
        vertical,
        1000 * camera.aspect,
        1000,
      );
    },
    dispose() {
      scene.environment = null;
      scene.background = null;
      scene.fog = null;
      concrete.dispose();
      grain.dispose();
      floor.dispose();
      env.dispose();
      disposeTree(scene);
      scene.clear();
    },
  };
}
