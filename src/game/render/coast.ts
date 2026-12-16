import * as T from "three";
import { Road } from "../simulation";
import { Parts, TAU, Triangles, random, texture } from "./geometry";
import { finishLine } from "./finish";
import { asphalt } from "./asphalt";

const white = new T.Color(0xffffff);
const dark = new T.Color(0x231c2c);
const grey = new T.Color(0x686677);
const red = new T.Color(0xdb2a16);
const amber = new T.Color(0xffa617);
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
  const colors = [0x593948, 0x724143, 0x352635, 0x452f46, 0x68414a, 0x292032].map((c) => new T.Color(c));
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
      rock.quad(a[j], a[j + 1], b[j + 1], b[j], colors[Math.floor(rng() * colors.length)]);
    }
    a = b;
  }
  return rock.mesh(mat);
}

function city(road: Road, rng: () => number) {
  const shapes = new Triangles();
  const lights = new Triangles();
  for (let j = 0; j < 5; j++) {
    const anchor = road.point(258 + j * 510, -210);
    if (j === 0) anchor.set(-79, 0, -402);
    const base = new T.Color(0x392843);
    for (let i = 0; i < 75; i++) {
      const x = anchor.x + (rng() - 0.5) * 182,
        z = anchor.z + (rng() - 0.5) * 90;
      const w = 4 + rng() * 4,
        h = 4 + Math.pow(rng(), 2) * Math.max(4, 52 - Math.abs(x - anchor.x) * 0.7);
      const col = base.clone().multiplyScalar(0.52 + rng() * 0.54);
      for (let k = 0; k < 4; k++) {
        const side = (u: number, y: number) =>
          new T.Vector3(x + w * Math.cos(((k + u) * TAU) / 4), y, z + w * Math.sin(((k + u) * TAU) / 4));
        shapes.quad(side(0, 0), side(1, 0), side(1, h), side(0, h), col);
        for (let y = 4; y < h - 1; y += 3) {
          if (rng() < 0.45)
            lights.quad(side(0.12, y), side(0.78, y), side(0.78, y + 0.66), side(0.12, y + 0.66), amber);
        }
      }
      if (h > 42) {
        shapes.quad(
          new T.Vector3(x - 0.4, h, z),
          new T.Vector3(x + 0.4, h, z),
          new T.Vector3(x + 0.14, h + 8, z),
          new T.Vector3(x - 0.14, h + 8, z),
          base,
        );
      }
    }
  }
  const group = new T.Group();
  group.add(
    shapes.mesh(new T.MeshBasicMaterial({ vertexColors: true, side: T.DoubleSide })),
    lights.mesh(
      new T.MeshBasicMaterial({ vertexColors: true, side: T.DoubleSide, color: new T.Color(2, 1, 1) }),
    ),
  );
  return group;
}

function roadSign() {
  return texture(256, 256, (c) => {
    c.fillStyle = "#0b0b13";
    c.fillRect(0, 0, 256, 256);
    c.strokeStyle = "#ffb324";
    c.lineWidth = 7;
    c.strokeRect(4, 4, 248, 248);
    c.fillStyle = "#ffb310";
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

function lamp() {
  const p = new Parts();
  p.rod([0, 0, 0], [0, 8.3, 0], 0.146, 0x23263c, 0.085);
  p.rod([0, 0, 0], [0, 0.85, 0], 0.25, 0x343344, 0.19);
  p.rod([0, 8.27, 0], [-0.59, 8.92, 0], 0.087, 0x292a3c);
  p.rod([-0.58, 8.92, 0], [-2.86, 9.35, 0], 0.091, 0x25263b, 0.06);
  p.box([-3, 9.33, 0], [1.14, 0.18, 0.39], 0x252134, [0, 0, -0.08]);
  const group = new T.Group();
  group.add(p.mesh(new T.MeshLambertMaterial({ vertexColors: true })));
  const bulb = new T.Mesh(
    new T.BoxGeometry(0.99, 0.086, 0.33),
    new T.MeshBasicMaterial({ color: new T.Color(8, 4.4, 1.75) }),
  );
  bulb.position.set(-3, 9.22, 0);
  bulb.rotation.z = -0.08;
  group.add(bulb);
  return group;
}

export function coast(road: Road) {
  const root = new T.Group();
  const rng = random(433);
  const rockMat = new T.MeshLambertMaterial({
    side: T.DoubleSide,
    vertexColors: true,
    flatShading: true,
  });
  const strata = rockMat.clone();
  strata.onBeforeCompile = (shader) => {
    shader.vertexShader =
      "varying vec3 rockPoint;\n" +
      shader.vertexShader.replace(
        "#include <begin_vertex>",
        "#include <begin_vertex>\n rockPoint=position;",
      );
    shader.fragmentShader =
      "varying vec3 rockPoint;\n" +
      shader.fragmentShader.replace(
        "#include <color_fragment>",
        `
      #include <color_fragment>
      float u=rockPoint.x+rockPoint.z;
      float seam=rockPoint.y*1.74+u*.35+sin(u*.69)*.38+sin(rockPoint.x*1.8)*.21;
      float ridges=.77+.155*sin(seam)+.065*sin(seam*5.46+sin(u*4.7));
      diffuseColor.rgb*=ridges*(1.+.19*sin(u*.7+.11*rockPoint.y));
    `,
      );
  };
  const solid = new T.MeshLambertMaterial({ vertexColors: true, side: T.DoubleSide });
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
  const trees = Array.from({ length: 5 }, (_, i) => palmTree(91 + i * 655, rockMat));
  const pole = lamp();
  const segments = 24;
  const chunks: T.Group[] = [];
  const length = road.length / segments;
  const asphaltMat = asphalt();
  root.add(city(road, rng), finishLine(road));
  for (let i = 0; i < segments; i++) {
    const start = i * length,
      end = start + length;
    const chunk = new T.Group(),
      surface = new Triangles(),
      bars = new Triangles(),
      lit = new Triangles(),
      signs = new Triangles();
    const point = road.point.bind(road);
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
        const paint = j % 4 < 2 ? red : concrete;
        strip(8.05, 0.008, 8.5, 0.064, paint);
        strip(8.42, 0.0, 8.42, 0.24, grey);
        strip(8.42, 0.24, 8.85, 0.24, concrete);
        strip(8.85, 0.24, 8.85, -48, dark);
        if (side < 0) {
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
      chunk.add(lamp);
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
    for (let j = 0; j < 11; j++) {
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
      chunk.add(tree);
    }
    // Low coastal scrub silhouettes and roadside grasses.
    for (let j = 0; j < 76; j++) {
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
    chunk.add(
      surface.mesh(asphaltMat),
      bars.mesh(solid),
      lit.mesh(reflect),
      cliffs(road, start, end, rng, strata),
    );
    if (signs.pos.length) chunk.add(signs.mesh(signMat));
    root.add(chunk);
    chunks.push(chunk);
  }
  return {
    root,
    update(s: number) {
      for (let i = 0; i < chunks.length; i++) {
        const gap = road.delta(s, (i + 0.5) * length);
        chunks[i].visible = gap > -length * 0.7 && gap < length * 4.5;
      }
    },
  };
}
