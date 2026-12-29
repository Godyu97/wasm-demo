import * as T from "three";
import type { Artwork } from "./art";
import { Road, type RaceView, Field, HEADER, STRIDE, RIDERS } from "../simulation";
import { Parts, TAU, Triangles, random, texture } from "./geometry";
import { skylineTower, sponsorBoard, flightRing, orbitalSpire } from "./architecture";
import { fallingPetals, landmarks } from "./landmarks";
import { finishLine } from "./finish";
import { asphalt } from "./asphalt";
import { uploadInstances } from "./uploads";

const white = new T.Color(0xffffff);
const dark = new T.Color(0x231c2c);
const grey = new T.Color(0x686677);
const red = new T.Color(0xdb2a16);
const amber = new T.Color(0x00f0ff);
const concrete = new T.Color(0xa6a0a0);

function palmTree(seed: number, mat: T.Material) {
  const rng = random(seed);
  const parts = new Triangles();
  const bend = (rng() - 0.5) * 3;
  const spine = (t: number, a = 0, r = 0) =>
    new T.Vector3(t * t * bend + r * Math.cos(a), 10 * t, t * 0.54 + r * Math.sin(a));
  for (let j = 0; j < 18; j++) {
    const r = 0.225 - j * 0.006;
    const color = new T.Color(j % 2 ? 0x372134 : 0x311c29);
    for (let i = 0; i < 7; i++) {
      const a = (i * TAU) / 7,
        b = a + TAU / 7;
      parts.quad(
        spine(j / 18, a, r),
        spine(j / 18, b, r),
        spine((j + 1) / 18, b, r * 0.9),
        spine((j + 1) / 18, a, r * 0.9),
        color,
      );
    }
  }
  const start = spine(1);
  for (let i = 0; i < 16; i++) {
    const a = i * 2.4,
      width = 0.38 + rng() * 0.19;
    const length = 2.3 + rng() * 1.65;
    const rise = 1.1 + (i / 15) * 3.4;
    const leaf = new T.Color(i < 5 ? 0x251d2b : i < 11 ? 0x182633 : 0x27332f);
    const p = (t: number, side = 0, fall = 0) => {
      const u = length * t;
      return new T.Vector3(
        start.x + Math.cos(a) * u + side * Math.sin(a),
        start.y + rise * t - 3.24 * t * t - fall,
        start.z + Math.sin(a) * u - side * Math.cos(a),
      );
    };
    for (let j = 0; j < 12; j++) {
      const t = j / 12,
        m = (j + 1) / 12;
      for (const side of [-1, 1]) {
        const w = side * width * Math.sin(m * Math.PI * 0.91);
        parts.quad(p(t), p(m), p(m, w * 0.42, 0.14), p(t, w * 0.38, 0.12), leaf);
        parts.triangle(p(t), p(m), p(m + 0.075, w * (rng() * 0.42 + 0.8), 0.42 + rng() * 0.28), leaf);
      }
    }
  }
  return parts.mesh(mat);
}

function cliffs(road: Road, start: number, end: number, rng: () => number, mat: T.Material) {
  const rock = new Triangles();
  const colors = [0x577dce, 0x7393de, 0x7598e8, 0x6789e6, 0x5b78de, 0x5a78d1].map((c) => new T.Color(c));
  // Irregular strata, with a low shelf so the edge never exposes the ocean.
  const levels = [
    [-1, 8.6],
    [1, 10],
    [5, 13],
    [11, 15],
    [17, 21],
    [24, 26],
    [39, 45],
    [0, 58],
  ];
  const section = (s: number) => {
    const rng = random(92 + Math.round(road.wrap(s) * 3047));
    const t = (road.wrap(s) * TAU) / road.length;
    const high = 0.62 + Math.cos(t * 9 + 1.5) * 0.37 + Math.sin(t * 27) * 0.18;
    const scale = road.sample(s, 6) > 0.011 ? 0.72 : 1;
    return levels.map(([y, x], i) => {
      const edge = i === 0;
      return road.point(
        s + (edge ? 0 : (rng() - 0.5) * 5),
        edge ? x : 9 + (x - 9 + rng() * 4) * scale,
        edge ? -2 : y * high + Math.min(i * 1.7, 6) * rng(),
      );
    });
  };
  let a = section(start);
  for (let s = start; s < end; s += 5) {
    const b = section(Math.min(s + 5, end));
    for (let j = 0; j < a.length - 1; j++) {
      // Mix height with distance up the shelf so near-horizontal rock
      // faces retain detail and neighbouring chunks meet at the same UV.
      const tint = colors[Math.floor(rng() * colors.length)];
      const put = (row: T.Vector3[], k: number, u: number) =>
        rock.push(row[k], tint, u / 10, row[k].y * 0.061 + levels[k][1] * 0.074);
      const next = Math.min(s + 5, end);
      put(a, j, s);
      put(a, j + 1, s);
      put(b, j + 1, next);
      put(b, j + 1, next);
      put(b, j, next);
      put(a, j, s);
    }
    a = b;
  }
  return rock.mesh(mat);
}

// Place coastal districts on low islands outside the closed circuit.
function bay(tower: T.Mesh) {
  const rng = random(94);
  const land = new Parts();
  const islands = [
    [-82, -312],
    [320, -573],
    [767, -203],
    [547, 437],
    [-182, 199],
  ];
  const buildings = new T.InstancedMesh(tower.geometry, tower.material, islands.length * 36);
  const shape = new T.Object3D();
  let count = 0;
  for (const [x, z] of islands) {
    land.oval([x, -2, z], [106, 6, 66], 0x2e223a, undefined, 28);
    for (let i = 0; i < 36; i++) {
      const u = ((i % 12) - 5.5) * 13.6,
        v = (Math.floor(i / 12) - 1) * 15;
      const h = 7 + (rng() ** 2 * 61 + 8) * (1 - Math.abs(u) / 86);
      shape.position.set(x + u + rng() * 2, h / 2, z + v + rng() * 3);
      shape.scale.set(8 + rng() * 4, h, 10 + rng() * 3);
      shape.updateMatrix();
      buildings.setMatrixAt(count++, shape.matrix);
    }
  }
  const group = new T.Group();
  group.add(buildings, land.mesh(new T.MeshLambertMaterial({ vertexColors: true })));
  return group;
}

function roadSign() {
  return texture(256, 256, (c) => {
    c.fillStyle = "#0b0b13";
    c.fillRect(0, 0, 256, 256);
    c.strokeStyle = "#16fbff";
    c.lineWidth = 7;
    c.strokeRect(4, 4, 248, 248);
    c.fillStyle = "#00f0ff";
    c.beginPath();
    c.moveTo(24, 16);
    c.lineTo(121, 16);
    c.lineTo(232, 128);
    c.lineTo(121, 240);
    c.lineTo(24, 240);
    c.lineTo(130, 128);
    c.fill();
  });
}

function lamp(mat: T.Material) {
  const p = new Parts();
  p.rod([0, 0, 0], [0, 8.3, 0], 0.146, 0x23263c, 0.085);
  p.rod([0, 0, 0], [0, 0.85, 0], 0.25, 0x343344, 0.19);
  p.rod([0, 8.27, 0], [-0.59, 8.92, 0], 0.087, 0x292a3c);
  p.rod([-0.58, 8.92, 0], [-2.86, 9.35, 0], 0.091, 0x25263b, 0.06);
  p.box([-3, 9.33, 0], [1.14, 0.18, 0.39], 0x252134, [0, 0, -0.08]);
  const group = new T.Group();
  group.add(p.mesh(mat));
  const bulb = new T.Mesh(
    new T.BoxGeometry(0.99, 0.086, 0.33),
    new T.MeshBasicMaterial({ color: new T.Color(8, 4.4, 1.75) }),
  );
  bulb.position.set(-3, 9.22, 0);
  bulb.rotation.z = -0.08;
  group.add(bulb);
  return group;
}

export function coast(road: Road, id: number, art: Artwork) {
  const root = new T.Group();
  const rng = random(433);
  const rockMat = new T.MeshLambertMaterial({
    side: T.DoubleSide,
    vertexColors: true,
    flatShading: true,
  });
  const strata =
    id === 0
      ? new T.MeshStandardMaterial({
          vertexColors: true,
          side: T.DoubleSide,
          map: art.map("cliff"),
          normalMap: art.map("cliff-normal"),
          normalScale: new T.Vector2(0.84, 0.84),
          roughness: 0.86,
        })
      : null;
  const solid = new T.MeshStandardMaterial({
    vertexColors: true,
    side: T.DoubleSide,
    roughness: 0.45,
    metalness: 0.35,
  });
  const signMat = new T.MeshBasicMaterial({
    map: roadSign(),
    side: T.DoubleSide,
    color: new T.Color(1.65, 1.45, 1.3),
  });
  const reflect = new T.MeshBasicMaterial({
    vertexColors: true,
    side: T.DoubleSide,
    color: new T.Color(3.2, 1.8, 1.4),
  });
  const trees = Array.from({ length: id ? 0 : 5 }, (_, i) => palmTree(91 + i * 655, rockMat));
  const pole = lamp(solid);
  const segments = 24;
  const chunks: T.Group[] = [];
  const length = road.length / segments;
  const edge = road.width + 0.9;
  const {
    material: asphaltMat,
    reflection,
    playerS,
    bikeLightPos,
    bikeLightAttr,
  } = asphalt(id, art, road.length, edge * 2);
  const rain = new T.InstancedMesh(
    new T.BoxGeometry(0.014, 0.92, 0.014),
    new T.MeshBasicMaterial({ color: 0x79c8ff, transparent: true, opacity: 0.46, depthWrite: false }),
    1000,
  );
  // Fade near the chase camera so a single drop can't obscure the rider.
  rain.material.onBeforeCompile = (shader) => {
    shader.fragmentShader = shader.fragmentShader.replace(
      "#include <opaque_fragment>",
      "diffuseColor.a *= smoothstep(2., 6., 1. / gl_FragCoord.w);\n#include <opaque_fragment>",
    );
  };
  const matrix = new T.Matrix4();
  for (let i = 0; i < 1000; i++)
    rain.setMatrixAt(i, matrix.makeTranslation(rng() * 48 - 24, rng() * 26, rng() * 48 - 24));
  if (id === 2) root.add(rain);
  const petals = id === 3 ? fallingPetals(road) : null;
  if (petals) root.add(petals.mesh);
  const gantry = finishLine(road);
  root.add(gantry);
  const groups = new Map<T.BufferGeometry, { source: T.Mesh; entries: { s: number; m: T.Matrix4 }[] }>();
  function add(obj: T.Object3D, s: number) {
    obj.updateMatrixWorld();
    obj.traverse((o) => {
      if (o instanceof T.Mesh) {
        if (!groups.has(o.geometry)) groups.set(o.geometry, { source: o, entries: [] });
        groups.get(o.geometry)!.entries.push({ s, m: o.matrixWorld.clone() });
      }
    });
  }
  const building = skylineTower(art);
  if (!id) root.add(bay(building));
  if (id >= 3) landmarks(road, id, building, add, art);
  const tower = id === 2 ? orbitalSpire(building) : building;
  const board = sponsorBoard(id);
  const arch = new Parts().box([0, 8, 0], [22, 1, 8], 0x18182b);
  for (const d of [-1, 1]) arch.box([d * 10, 4, 0], [1, 8, 8], 0x131827);
  const tunnel = arch.mesh(solid),
    bar = new T.Mesh(
      new T.BoxGeometry(18, 0.12, 0.24),
      new T.MeshBasicMaterial({ color: new T.Color(0.1, 3, 5) }),
    );
  if (id === 2) {
    const hoop = flightRing();
    for (let s = 68; s < road.length; s += 92) {
      road.point(s, 0, 3, hoop.position);
      hoop.rotation.set(road.sample(s, 5), road.yaw(s), 0, "YXZ");
      add(hoop, s);
    }
  }
  for (let s = 10; s < road.length; s += 8) {
    if (id === 1 && s % 800 > 565) {
      for (const ob of [tunnel, bar]) {
        road.point(s, 0, ob === bar ? 7.3 : 0, ob.position);
        ob.rotation.set(road.sample(s, 5), road.yaw(s), 0, "YXZ");
        add(ob, s);
      }
    }
    if (s % 184 === 138) {
      road.point(s, -14.5, 4.7, board.position);
      board.rotation.y = road.yaw(s) + 0.7;
      add(board, s);
    }
    if ((id === 1 || id === 2) && s % (id === 1 ? 16 : 48) === 10)
      for (const d of [-1, 1]) {
        if (id === 2 && d < 0 && (s < 275 || s > road.length - 135)) continue;
        const h = id === 2 ? 96 + rng() * 115 : 32 + rng() * 69;
        road.point(
          s,
          d * (id === 1 ? 23 + rng() * 15 : 58 + rng() * 48),
          h * 0.25 - (id === 2 ? 68 : 13),
          tower.position,
        );
        const width = 11 + rng() * 5;
        tower.scale.set(width, h, width);
        tower.rotation.y = road.yaw(s);
        add(tower, s);
      }
  }
  const surface = new Triangles(),
    bars = new Triangles(),
    lit = new Triangles(),
    signs = new Triangles();
  const railColor =
    id === 3
      ? new T.Color(0.95, 0.85, 0.88)
      : id === 4
        ? new T.Color(1.6, 0.82, 0.25)
        : id === 6
          ? new T.Color(1.35, 0.84, 0.42)
          : new T.Color(0.02, 2, 3);
  const rail = new T.Mesh(
    new T.BoxGeometry(1, 1, 1),
    new T.MeshBasicMaterial({ color: railColor }),
  );
  const boundaries = [0];
  for (let i = 0; i < segments; i++) {
    const start = i * length,
      end = start + length;
    const chunk = new T.Group();
    const point = (s: number, x: number, y = 0) => road.bankedPoint(id, s, (x * edge) / 8.5, y);
    for (let j = 0; j < 64; j++) {
      const a = start + (j * length) / 64,
        b = a + length / 64;
      surface.quad(
        point(a, -8.5),
        point(a, 8.5),
        point(b, 8.5),
        point(b, -8.5),
        white,
        0,
        (a / length) * 5,
        1,
        (b / length) * 5,
      );
      for (const side of [-1, 1]) {
        const strip = (x: number, y: number, x1: number, y1: number, color: T.Color) => {
          bars.quad(
            point(a, x * side, y),
            point(a, x1 * side, y1),
            point(b, x1 * side, y1),
            point(b, x * side, y),
            color,
          );
        };
        const mid = (a + b) / 2;
        rail.position.copy(point(mid, side * 8.4, 0.86));
        rail.rotation.set(road.sample(mid, 5), road.yaw(mid), road.bank(id, mid), "YXZ");
        rail.scale.set(0.1, 0.045, (b - a) * 1.25);
        add(rail, a);
        const paint = j % 4 < 2 ? red : concrete;
        strip(8.05, 0.008, 8.5, 0.064, paint);
        strip(8.42, 0.0, 8.42, 0.24, grey);
        strip(8.42, 0.24, 8.85, 0.24, concrete);
        strip(8.85, 0.24, 8.85, id >= 3 ? -1.8 : -48, dark);
        if (id >= 3) {
          strip(8.85, -1.8, 0, -1.8, dark);
        } else if (side < 0) {
          strip(8.8, -0.05, 12.8, -0.45, dark);
          strip(12.8, -0.45, 15.2, -5.8, grey);
          strip(15.2, -5.8, 19.2, -42, dark);
        }
        strip(8.39, 0.42, 8.33, 0.59, grey);
        strip(8.33, 0.59, 8.43, 0.71, concrete);
        strip(8.43, 0.71, 8.33, 0.83, grey);
        strip(8.33, 0.83, 8.5, 0.89, white);
        if (j % 2 === 0) {
          bars.quad(
            point(a, side * 8.5, 0.2),
            point(a + 0.13, side * 8.5, 0.2),
            point(a + 0.13, side * 8.5, 0.87),
            point(a, side * 8.5, 0.87),
            dark,
          );
        }
        if (j % 5 === 0) {
          lit.quad(
            point(a, side * 8.27, 0.59),
            point(a + 0.33, side * 8.27, 0.59),
            point(a + 0.33, side * 8.27, 0.77),
            point(a, side * 8.27, 0.77),
            side < 0 ? amber : red,
          );
        }
      }
    }
    for (let j = 0; j < 3; j++) {
      const s = start + 16 + (j * length) / 3;
      const lamp = pole.clone();
      lamp.position.copy(point(s, 8.94));
      lamp.rotation.y = road.yaw(s);
      add(lamp, s);
      const turn = road.sample(s + 15, 6);
      if (Math.abs(turn) > 0.006 || (i === 0 && j === 1)) {
        const side = turn < 0 ? 1 : -1;
        for (let k = 0; k < 3; k++) {
          const d = s + k * 9;
          const x = side * 8.85;
          const at = (w: number, y: number) => point(d + w * 0.42, x + w * side, y);
          signs.quad(at(0.68, 1.24), at(-0.68, 1.24), at(-0.68, 2.87), at(0.68, 2.87), white);
          bars.quad(at(0.075, 0.3), at(-0.075, 0.3), at(-0.075, 1.7), at(0.075, 1.7), grey);
        }
      }
    }
    for (let j = 0; j < (id ? 0 : 11); j++) {
      const s = start + (length * (j + rng() * 0.73)) / 11;
      const side = j % 3 === 0 ? 1 : -1;
      if (side === -1 && rng() < 0.31 && i !== 0) continue;
      const tree = trees[j % trees.length].clone();
      tree.position.copy(point(s, side * (9.2 + rng() * 2.9), -0.7));
      tree.rotation.y = rng() * TAU;
      tree.scale.setScalar(0.56 + rng() * 0.86);
      if (i === 0 && side < 0 && s > 21 && s < 51) continue;
      if (i === 0 && side === 1 && s < 35) tree.position.x += 3.6;
      if (i === 0 && side === 1 && s > 35) tree.scale.multiplyScalar(0.76);
      if (i === 0 && side === -1 && s < 21) {
        tree.position.copy(point(17, -10, -0.4));
        tree.rotation.y = -1.4;
        tree.scale.setScalar(0.65);
      }
      add(tree, s);
    }
    // Low coastal scrub silhouettes and roadside grasses.
    for (let j = 0; j < (id ? 0 : 76); j++) {
      const s = start + rng() * length,
        side = j % 6 === 0 ? -1 : 1;
      const x = side * (9 + rng() * (side < 0 ? 2.5 : 6)),
        h = (0.4 + rng() * 1.85) * (side < 0 ? 0.71 : 1);
      for (let k = 0; k < 9; k++) {
        const angle = k * 2.4;
        const spread = 0.42 + rng() * 0.86;
        const dx = spread * Math.cos(angle);
        const dz = spread * Math.sin(angle);
        const top = h * (0.5 + rng() * 0.68);
        const base = rng() * 0.22;
        const shade = new T.Color(k % 3 === 0 ? 0x323043 : 0x2a253a);
        bars.triangle(
          point(s - base, x + base, -0.32),
          point(s + base, x - base, -0.32),
          point(s + dz, x + dx, top),
          shade,
        );
      }
    }
    boundaries.push(bars.pos.length / 3);
    if (strata) chunk.add(cliffs(road, start, end, rng, strata));
    root.add(chunk);
    chunks.push(chunk);
  }
  // Repeat the first sections in the index only. A single draw range
  // can cross the finish line without submitting the entire circuit.
  const verge = bars.mesh(solid);
  const total = boundaries[segments];
  const index = new Uint32Array(total + boundaries[7]);
  for (let i = 0; i < index.length; i++) index[i] = i % total;
  verge.geometry.setIndex(new T.BufferAttribute(index, 1));
  // Let opaque bikes and scenery write depth before shading the road.
  const pavement = surface.mesh(asphaltMat);
  pavement.renderOrder = 1;
  root.add(pavement, verge, lit.mesh(reflect), signs.mesh(signMat));
  const instances = Array.from(groups.values(), ({ source, entries }) => {
    const batch = new T.InstancedMesh(source.geometry, source.material, entries.length);
    batch.frustumCulled = false;
    root.add(batch);
    return { batch, entries };
  });
  let last = -999;
  return {
    root,
    gantry,
    dispose() {},
    update(s: number, tier: number, time: number, sim: RaceView) {
      reflection.value = tier;
      playerS.value = road.wrap(s);
      if (petals) {
        petals.mesh.visible = tier > 0;
        petals.time.value = time;
      }
      if (id === 2) {
        rain.count = 250 * (tier + 1);
        road.point(s + 9, 0, -((time * 21) % 12), rain.position);
      }
      const posArr = bikeLightPos.value;
      const attrArr = bikeLightAttr.value;
      const view = sim.viewSlot;
      const onlyView = sim.solo || tier === 0;
      let lights = 0;
      for (let i = 0; i < RIDERS; i++) {
        if (onlyView && i !== view) continue;
        if (!sim.activeSlots[i]) continue;
        const base = HEADER + i * STRIDE;
        if (!sim.isOnline && sim.now[base + Field.Finish]) continue;
        const dist = sim.value(Field.Distance, i);
        const deltaS = road.delta(s, dist);
        if (deltaS < -35 || deltaS > 165) continue;
        const offset = sim.value(Field.Offset, i);
        const u = 0.5 + (0.5 * offset) / edge;
        const height = Math.max(0, sim.value(Field.Y, i) - road.sample(dist, 1));
        const boost = sim.now[base + Field.Boost];
        const crash = sim.now[base + Field.Crash] > 0 ? 1 : 0;
        const brake =
          sim.now[base + Field.Pitch] < -0.025 ||
          sim.prev[base + Field.Speed] - sim.now[base + Field.Speed] > 0.12
            ? 1
            : 0;
        const headlightStrength = crash ? 0.15 : i === view ? 1 : 0.72;
        // Height and crash attenuation are constant across every road pixel.
        const fade = Math.exp(-height * 0.45);
        const contact = Math.exp(-height * 1.45) * (1 - 0.45 * crash);
        posArr[lights].set(u, deltaS, fade, contact);
        attrArr[lights].set(boost, brake, 1 - 0.65 * crash, headlightStrength);
        lights++;
      }
      // A negative fade terminates the compacted list, including zero lights.
      if (lights < RIDERS) posArr[lights].z = -1;
      if (Math.abs(last - s) < 12) return;
      last = s;
      const first = Math.floor(road.wrap(s - length) / length);
      const end = first + 7;
      verge.geometry.setDrawRange(
        boundaries[first],
        boundaries[end % segments] + (end >= segments ? total : 0) - boundaries[first],
      );
      for (const { batch, entries } of instances) {
        let n = 0;
        for (const e of entries) {
          const d = road.delta(s, e.s);
          if (d > -65 && d < 530) batch.setMatrixAt(n++, e.m);
        }
        batch.count = n;
        uploadInstances(batch);
      }
      for (let i = 0; i < chunks.length; i++) {
        const gap = road.delta(s, (i + 0.5) * length);
        chunks[i].visible = gap > -length * 0.7 && gap < length * 4.5;
      }
    },
  };
}
