import * as T from "three";
import type { Road } from "../simulation";
import { Parts, random, TAU, texture, Triangles, type Vec } from "./geometry";
import type { Artwork } from "./art";
import type { skylineTower } from "./architecture";

type Place = (object: T.Object3D, s: number) => void;
const vermilion = 0xf33918,
  charcoal = 0x242234;

function torii() {
  const gate = new Parts();
  for (const d of [-1, 1]) {
    gate.rod([d * 9.6, -5, 0], [d * 9, 11, 0], 0.64, vermilion, 0.46, 12);
    gate.rod([d * 9.4, -2, 0], [d * 9.34, 1.7, 0], 0.72, charcoal);
    gate.box([d * 9, 10.2, 0], [2.1, 0.44, 1.6], charcoal);
    for (const y of [8.5, 9.9]) gate.box([d * 9.1, y, 0], [1.4, 0.24, 1.2], 0xffbd4d);
    gate.box([d * 10.5, 10.98, 0], [5.1, 0.65, 1.4], vermilion, [0, 0, d * 0.14]);
    gate.box([d * 10.5, 11.46, 0], [5.3, 0.36, 1.8], charcoal, [0, 0, d * 0.14]);
  }
  gate.box([0, 10.64, 0], [16.2, 0.65, 1.4], vermilion);
  gate.box([0, 11.12, 0], [16.2, 0.36, 1.8], charcoal);
  gate.box([0, 8, 0], [21.6, 0.48, 0.64], vermilion);
  gate.box([0, 9.28, 0], [1.3, 2.2, 0.5], 0xffbf44);
  gate.box([0, 9.28, 0], [1.15, 2.05, 0.56], charcoal);
  return gate;
}

// Crossed clusters keep the silhouette of individual flowers from any
// approach without rendering thousands of individual petals per tree.
function blossoms() {
  const map = texture(256, 256, (ctx) => {
    const rng = random(1208);
    for (let i = 0; i < 115; i++) {
      const a = rng() * TAU,
        r = 93 * Math.sqrt(rng());
      const cx = 128 + Math.cos(a) * r,
        cy = 128 + Math.sin(a) * r;
      const bright = 0.66 - cy * 0.0025 + rng() * 0.22;
      for (let j = 0; j < 55; j++) {
        const radius = rng() * 26,
          angle = rng() * TAU;
        ctx.fillStyle = `hsl(${335 + rng() * 17} 92% ${(bright + rng() * 0.36) * 100}%)`;
        ctx.beginPath();
        ctx.arc(cx + radius * Math.sin(angle), cy + radius * Math.cos(angle), 1.3 + rng() * 5.1, 0, TAU);
        ctx.fill();
      }
    }
  });
  return new T.MeshBasicMaterial({ map, alphaTest: 0.38, side: T.DoubleSide, vertexColors: true });
}

// Petals use world coordinates so their apparent speed comes from the bike.
export function fallingPetals(road: Road) {
  const rng = random(430);
  const positions = new Float32Array(3600 * 3);
  for (let i = 0; i < positions.length; i += 3) {
    road.point(rng() * road.length, rng() * 23 - 11.5).toArray(positions, i);
  }
  const time = { value: 0 };
  const geometry = new T.BufferGeometry();
  geometry.setAttribute("position", new T.BufferAttribute(positions, 3));
  const mesh = new T.Points(
    geometry,
    new T.ShaderMaterial({
      transparent: true,
      depthWrite: false,
      uniforms: { time },
      vertexShader: `
      uniform float time;
      varying float opacity;
      void main(){
        float phase=dot(position.xz, vec2(.34,.58));
        float age=fract(phase-time*(.12+.03*sin(phase)));
        vec3 p=position+vec3(sin(phase+time*2.)+age*2.,age*8.,.58*cos(phase+time));
        vec4 v=modelViewMatrix*vec4(p,1.);
        gl_Position=projectionMatrix*v;
        gl_PointSize=clamp(50./max(1.,-v.z),1.,5.);
        opacity=smoothstep(0.,.15,age)*smoothstep(1.,5.,-v.z)*(1.-smoothstep(12.,45.,-v.z));
      }`,
      fragmentShader: `
      varying float opacity;
      void main(){
        vec2 p=gl_PointCoord-.5;
        float a=1.-smoothstep(.25,.5,length(vec2(p.x*1.3,p.y+.3*p.x)));
        gl_FragColor=vec4(1.65,.68,.88,a*opacity);
      }`,
    }),
  );
  return { mesh, time };
}

function cherry(seed: number, wood: T.Material, petals: T.Material) {
  const tree = new Parts(),
    flowers = new Parts(),
    rng = random(seed);
  tree.rod([0, -3.5, 0], [0.45, 3.5, 0], 0.48, 0x492f38, 0.24);
  for (let i = 0; i < 10; i++) {
    const a = i * 2.4,
      r = 1 + rng() * 2.5;
    const x = r * Math.sin(a),
      z = r * Math.cos(a),
      y = 8 - r * 0.94 + rng() * 1.9;
    tree.rod([0.44, 2.3 + rng(), 0], [x, y, z], 0.17, 0x583446, 0.068, 5);
    for (let j = 0; j < 3; j++) {
      const yaw = a + (j * Math.PI) / 3;
      flowers.add(
        new T.PlaneGeometry(5.2, 3.8).rotateX(rng() - 0.5).rotateY(yaw),
        [0xbc607e, 0xffc4d7, 0xffeef3][j],
        [x, y + j * 0.44, z],
      );
    }
  }
  return new T.Group().add(tree.mesh(wood), flowers.mesh(petals));
}

function karst(seed: number) {
  const rock = new Triangles(),
    rng = random(seed);
  const profile = [
    [-9, 31],
    [4, 25],
    [18, 17],
    [44, 14],
    [54, 11],
    [61, 7],
    [63, 0],
  ];
  const ridge = Array.from({ length: 33 }, (_, i) => {
    const angle = (i * TAU) / 32,
      flute = 0.84 + rng() * 0.32;
    return profile.map(([h, r]) => {
      const radius = r * flute * (0.88 + 0.24 * rng());
      return new T.Vector3(
        Math.cos(angle) * radius + h * 0.1,
        h + r * rng() * 0.36,
        Math.sin(angle) * radius,
      );
    });
  });
  ridge[32] = ridge[0];
  for (let i = 0; i < 32; i++) {
    for (let j = 0; j < profile.length - 1; j++) {
      const color = j === 0 || j >= 4 || rng() < 0.31 ? 0x51966c : 0xd6decf;
      rock.quad(
        ridge[i][j],
        ridge[i][j + 1],
        ridge[i + 1][j + 1],
        ridge[i + 1][j],
        new T.Color(color).multiplyScalar(0.58 + 0.48 * rng()),
        profile[j][0] / 16,
        i / 6,
        profile[j + 1][0] / 16,
        (i + 1) / 6,
      );
    }
  }
  return rock;
}

function riverLantern() {
  const post = new Parts();
  post.rod([0, -2, 0], [0, 5.6, 0], 0.12, 0x362031, 0.08);
  post.rod([-0.95, 5.3, 0], [0.95, 5.3, 0], 0.08, 0x492238);
  for (const x of [-0.68, 0.68]) {
    post.rod([x, 3.4, 0], [x, 5.3, 0], 0.06, 0xffb635);
    post.oval([x, 4.5, 0], [0.39, 0.54, 0.39], 0xff4514, undefined, 10);
    for (const y of [4, 5]) post.rod([x, y - 0.05, 0], [x, y + 0.05, 0], 0.22, 0xffb341);
  }
  return post;
}

// Suspend two sets of cables from the towers, sampled in track coordinates
// so the vertical hangers meet the deck even on a grade.
function bridge(road: Road, place: Place, solid: T.Material, glow: T.Material) {
  const stone = new Parts(),
    amber = new Parts();
  for (const d of [-1, 1]) {
    const x = d * 11;
    stone.box([x, 0, 0], [3.8, 58, 6], 0x967457);
    for (const y of [1, 14, 23, 28.5]) stone.box([x, y, 0], [4.6, 0.8, 6.8], 0xeaa768);
    for (const z of [-2.7, 2.7]) {
      for (let j = 0; j < 10; j++) {
        const a = (j + 0.5) * 0.104;
        stone.box(
          [d * (12 * Math.cos(a) - 2), 13 + 12 * Math.sin(a), z],
          [1.95, 1.23, 1.06],
          j % 2 ? 0xc39465 : 0xffc58c,
          [0, 0, d * a],
        );
      }
      amber.box([d * 9, 8, z], [0.12, 14, 0.21], 0xff9b31);
    }
    stone.box([d * 6, 24.3, 0], [12, 4, 5.3], 0x8c6650);
    stone.box([d * 7.8, 20.5, 0], [5, 4.5, 5.3], 0x946953);
    stone.box([d * 6, 26.5, 0], [12, 0.65, 6.6], 0xd4a476);
  }
  const pier = new T.Group();
  pier.add(stone.mesh(solid), amber.mesh(glow));
  for (const s of [80, 440]) {
    road.point(s, 0, 0, pier.position);
    place(pier, s);
  }
  for (const d of [-1, 1]) {
    const at = (s: number, y: number): Vec => road.point(s, 9.8 * d, y).toArray();
    const height = (s: number) =>
      s < 80 ? 27 + (s - 80) * 0.14 : s > 440 ? 27 - (s - 440) * 0.14 : 4 + 23 * ((s - 260) / 180) ** 2;
    for (let start = -80; start < 600; start += 80) {
      const rope = new Parts(),
        markers = new Parts();
      for (let s = start; s < Math.min(start + 80, 600); s += 8) {
        const joint = at(s, height(s));
        rope.rod(joint, at(s + 8, height(s + 8)), 0.26, 0x462b2b, 0.26, 6);
        rope.rod(joint, at(s, -0.5), 0.066, 0x3a2731, 0.066, 5);
        markers.box(joint, [0.5, 0.52, 0.52], 0xffbc4b);
      }
      place(rope.mesh(solid), start + 48);
      place(markers.mesh(glow), start + 48);
    }
  }
}

export function landmarks(
  road: Road,
  id: number,
  tower: ReturnType<typeof skylineTower>,
  place: Place,
  art: Artwork,
) {
  const rng = random(932 + id);
  const solid = new T.MeshStandardMaterial({
    vertexColors: true,
    side: T.DoubleSide,
    roughness: 0.45,
    metalness: 0.35,
  });
  const glow = new T.MeshBasicMaterial({ vertexColors: true, color: new T.Color(2.6, 1.9, 1.9) });
  function put(mesh: T.Object3D, s: number, x: number, y = 0, scale = 1, yaw = road.yaw(s)) {
    road.point(s, x, y, mesh.position);
    mesh.rotation.y = yaw;
    mesh.scale.setScalar(scale);
    place(mesh, s);
  }
  const support = new Parts()
    .box([0, -75, 0], [5, 148, 3.6], 0x534e61)
    .box([0, -2.3, 0], [15, 2, 4.5], 0x373647)
    .mesh(solid);
  for (let s = 22; s < road.length; s += 46) put(support, s, 0);
  if (id === 3) {
    const arch = torii().mesh(solid);
    const petals = blossoms();
    const trees = [cherry(94, solid, petals), cherry(534, solid, petals)];
    const rocks = new Parts().oval([0, -10, 0], [8, 10.2, 11], 0x544851).mesh(solid);
    for (const start of [60, 565, 1020, 2130, 3160])
      for (let i = 0; i < 3; i++) put(arch, start + i * 23, 0);
    for (let s = 12; s < road.length; s += 11) {
      const d = rng() < 0.5 ? 1 : -1;
      if (Math.sin(s * 0.009) * d < -0.63) continue;
      const x = d * (12 + rng() * 2.7);
      put(rocks, s, x, -0.3);
      put(trees[Number(d > 0)], s, x, -0.3, 0.74 + rng() * 0.65, rng() * TAU);
    }
  } else if (id === 4) {
    const lantern = riverLantern().mesh(glow);
    const limestone = new T.MeshStandardMaterial({
      map: art.map("cliff"),
      normalMap: art.map("cliff-normal"),
      color: new T.Color(1.6, 2.7, 2.1),
      vertexColors: true,
      roughness: 0.95,
    });
    const peaks = [karst(712).mesh(limestone), karst(876).mesh(limestone)];
    for (let s = 19; s < road.length; s += 29) {
      for (const d of [-1, 1]) put(lantern, s, d * 9.5);
    }
    for (let s = 158; s < road.length; s += 53) {
      const d = rng() < 0.5 ? 1 : -1;
      // Place tall stacks on the outside of turns, clear of nearby roads.
      if (d * road.sample(s, 6) > 0.004) continue;
      const x = (76 + rng() * 64) * d;
      const p = road.point(s, x);
      let clear = true;
      for (let j = 0; j < road.count && clear; j += 6)
        clear = Math.hypot(p.x - road.table[7 * j], p.z - road.table[7 * j + 2]) > 49;
      if (clear) put(peaks[Number(d > 0)], s, x, -p.y, 0.64 + rng() * 0.65, rng() * TAU);
    }
  } else {
    const bund = id === 5;
    if (!bund) bridge(road, place, solid, glow);
    const tint = bund ? 0xff328e : 0xffb751;
    tower.material.color.setRGB(...((bund ? [1.45, 1.3, 2.25] : [2.7, 1.84, 1.3]) as Vec));
    const crown = new Parts()
      .box([0, 0, 0], [1.01, 0.022, 1.01], tint)
      .box([0.47, -0.49, 0.504], [0.025, 0.98, 0.01], bund ? 0x17eeff : 0xff9344)
      .mesh(glow);
    for (let s = 0; s < road.length; s += 20) {
      if (!bund && (s < 620 || s > road.length - 115)) continue;
      for (const side of [-1, 1]) {
        if (bund && side < 0 && (s < 1100 || s > 2900)) continue;
        const h = 28 + rng() ** 2 * 108,
          w = 12 + rng() * 7;
        road.point(s, side * (25 + rng() * 26), h / 2 - 22, tower.position);
        tower.scale.set(w, h, w);
        tower.rotation.y = road.yaw(s);
        place(tower, s);
        crown.position.copy(tower.position);
        crown.position.y += h / 2;
        crown.rotation.copy(tower.rotation);
        crown.scale.set(w, 6, w);
        place(crown, s);
      }
    }
    if (bund) {
      const portal = new Parts(),
        stripes = new Parts();
      for (const d of [-1, 1]) {
        portal.rod([d * 14, -34, 0], [d * 6, 34, 0], 1.55, 0x505779, 0.9, 6);
        stripes.rod([d * 14, -34, 1.5], [d * 6, 34, 1], 0.18, tint);
      }
      portal.box([0, 33, 0], [14, 2.3, 2.8], 0x393e61);
      const span = new T.Group();
      span.add(portal.mesh(solid), stripes.mesh(glow));
      for (const s of [108, 262, 3070, 3240, 3410]) {
        put(span, s, 0);
        const cables = new Parts();
        for (const d of [-1, 1])
          for (let i = 0; i < 8; i++) {
            const h = 14 + i * 2.6;
            const top = road.point(s, d * (10 - h * 0.118), h);
            for (const z of [-1, 1]) {
              const foot = road.point(s + z * (12 + i * 7), d * 11, 1);
              cables.rod(top.toArray(), foot.toArray(), 0.072, i % 2 ? 0xff3887 : 0x42cfff, 0.072, 5);
            }
          }
        place(cables.mesh(glow), s);
      }
    }
  }
}
