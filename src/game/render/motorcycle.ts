import * as T from "three";
import { colors } from "../simulation";
import { Parts, TAU, Vec, random, texture, radial } from "./geometry";

const ink = 0x10121b,
  tire = 0x15141d,
  gunmetal = 0x393746,
  alloy = 0xb0aaba,
  steel = 0x706d79,
  gold = 0xe3912f;
const cross: Vec = [0, Math.PI / 2, 0];

export function finishes() {
  const carbon = texture(128, 128, (c) => {
    c.fillStyle = "#90909d";
    c.fillRect(0, 0, 128, 128);
    for (let i = 0; i < 32; i++)
      for (let j = 0; j < 32; j++) {
        c.fillStyle = (i + j) % 2 === 0 ? "#88838c" : "#e1dee3";
        c.fillRect(i * 4, j * 4, 3, 4);
      }
  });
  carbon.wrapS = carbon.wrapT = T.RepeatWrapping;
  carbon.repeat.set(3, 3);
  const matte = (roughness: number, metalness: number) =>
    new T.MeshStandardMaterial({ vertexColors: true, roughness, metalness });
  const leather = matte(0.67, 0.09);
  const frame = matte(0.34, 0.72);
  const paint = matte(0.235, 0.45);
  const led = new T.MeshBasicMaterial({ vertexColors: true, color: new T.Color(4.8, 2.8, 2.4) });
  const trim = matte(0.42, 0.34);
  trim.map = carbon;
  const shadow = new T.MeshBasicMaterial({
    map: radial("#000000"),
    transparent: true,
    opacity: 1,
    depthWrite: false,
  });
  const flare = new T.SpriteMaterial({
    map: radial("#ff2110"),
    color: new T.Color(2, 0.45, 0.35),
    depthWrite: false,
    blending: T.AdditiveBlending,
    transparent: true,
  });
  return { leather, frame, paint, led, trim, shadow, flare };
}
export type Finishes = ReturnType<typeof finishes>;

function wheel(rear: boolean, high: boolean, color: string, mat: Finishes) {
  const rubber = new Parts(),
    metal = new Parts();
  const w = rear ? 0.151 : 0.102;
  const segments = high ? 48 : 20;
  const path = [
    [-0.87, 0.221],
    [-1, 0.28],
    [-0.94, 0.317],
    [-0.68, 0.348],
    [-0.32, 0.358],
    [0.32, 0.358],
    [0.68, 0.348],
    [0.94, 0.317],
    [1, 0.28],
    [0.87, 0.221],
  ];
  const profile = path.map(([x, y]) => new T.Vector2(y, x * w));
  rubber.add(new T.LatheGeometry(profile, segments).rotateZ(Math.PI / 2), tire);
  if (high) {
    for (let i = 0; i < 32; i++) {
      const a = (i * TAU) / 32;
      for (const side of [-1, 1]) {
        rubber.rod(
          [side * w * 0.26, Math.sin(a) * 0.359, Math.cos(a) * 0.359],
          [side * w * 0.77, Math.sin(a + 0.136) * 0.345, Math.cos(a + 0.136) * 0.345],
          0.005,
          0x08080d,
          0.008,
          4,
        );
      }
    }
  }
  metal.add(new T.CylinderGeometry(0.244, 0.244, w * 1.6, segments).rotateZ(Math.PI / 2), ink);
  for (const side of [-1, 1]) {
    const x = side * w * 0.94;
    metal.add(new T.TorusGeometry(0.231, 0.012, 6, segments), color, [x, 0, 0], cross);
    metal.add(new T.TorusGeometry(0.175, 0.018, 6, segments), steel, [x, 0, 0], cross);
    for (let i = 0; i < 9; i++) {
      const a = (i * TAU) / 9;
      metal.rod([x, 0, 0], [x, 0.226 * Math.sin(a), 0.226 * Math.cos(a)], 0.023, gunmetal, 0.014, 5);
      if (high)
        metal.rod(
          [x, 0.133 * Math.sin(a), 0.133 * Math.cos(a)],
          [x, 0.223 * Math.sin(a + 0.28), 0.223 * Math.cos(a + 0.28)],
          0.009,
          alloy,
          0.007,
          5,
        );
    }
  }
  metal.rod([-w - 0.047, 0, 0], [w + 0.047, 0, 0], 0.064, alloy);
  const group = new T.Group();
  group.add(rubber.mesh(mat.leather), metal.mesh(mat.frame));
  group.position.set(0, 0.36, rear ? 0.79 : -0.79);
  return group;
}

export function motorcycle(index: number, mat: Finishes, paint = colors[index], neon = "#00f0ff") {
  const color = paint,
    high = index === 0;
  const root = new T.Group(),
    chassis = new T.Group();
  root.add(chassis);
  const back = wheel(true, high, color, mat),
    front = wheel(false, high, color, mat);
  chassis.add(back, front);
  const frame = new Parts(),
    carbon = new Parts(),
    fairing = new Parts(),
    light = new Parts();
  // Engine, frame triangle, radiator, saddle and sculpted fuel tank.
  frame.box([0, 0.46, -0.09], [0.49, 0.49, 0.63], gunmetal, [0.15, 0, 0], 0.09);
  frame.rod([-0.275, 0.436, -0.03], [0.275, 0.436, -0.03], 0.182, steel, 0.182, 16);
  for (let j = 0; j < 8; j++)
    frame.box([0, 0.49 + j * 0.033, -0.391], [0.47, 0.014, 0.17], ink, [0.2, 0, 0]);
  fairing.oval([0, 0.94, -0.26], [0.345, 0.25, 0.43], color, [0.13, 0, 0], 24);
  carbon.oval([0, 0.92, 0.194], [0.283, 0.108, 0.429], ink, [-0.042, 0, 0]);
  carbon.box([0, 0.89, 0.55], [0.456, 0.16, 0.74], ink, [-0.24, 0, 0], 0.06);
  carbon.box([0, 0.73, 0.69], [0.325, 0.045, 0.54], gunmetal, [-0.26, 0, 0], 0.02);
  carbon.oval([0, 0.725, -0.79], [0.129, 0.067, 0.328], gunmetal);
  fairing.box([0, 1.035, 0.736], [0.47, 0.117, 0.46], color, [-0.143, 0, 0], 0.05);
  function panel(
    target: Parts,
    x: number,
    depth: number,
    points: number[][],
    tint: T.ColorRepresentation,
  ) {
    const shape = new T.Shape(points.map(([z, y]) => new T.Vector2(-z, y)));
    target.add(
      new T.ExtrudeGeometry(shape, {
        depth,
        bevelSize: 0.012,
        bevelThickness: 0.012,
        bevelSegments: 2,
      }).rotateY(Math.PI / 2),
      tint,
      [x - depth / 2, 0, 0],
    );
  }
  panel(
    carbon,
    0,
    0.55,
    [
      [-1.11, 0.92],
      [-0.83, 1.15],
      [-0.58, 1.13],
      [-0.74, 0.88],
    ],
    ink,
  );
  panel(
    fairing,
    0,
    0.58,
    [
      [-1.13, 0.99],
      [-0.86, 1.16],
      [-0.58, 1.14],
      [-0.68, 1.05],
    ],
    color,
  );
  carbon.oval([0, 1.199, -0.721], [0.267, 0.202, 0.091], gunmetal, [0.54, 0, 0]);
  frame.rod([-0.507, 1.032, -0.583], [0.507, 1.032, -0.583], 0.024, ink);
  for (const d of [-1, 1]) {
    const x = (n: number) => d * n;
    frame.rod([x(0.204), 0.36, 0.79], [x(0.204), 0.515, 0.003], 0.057, steel, 0.085, 6);
    frame.rod([x(0.185), 0.36, 0.79], [x(0.193), 0.69, 0.12], 0.031, gunmetal, 0.053, 6);
    frame.rod([x(0.198), 0.36, 0.79], [x(0.23), 0.36, 0.79], 0.041, ink);
    frame.rod([x(0.15), 0.352, -0.79], [x(0.15), 1.086, -0.59], 0.039, gold);
    frame.rod([x(0.145), 0.352, -0.79], [x(0.145), 0.633, -0.72], 0.049, steel);
    frame.rod([x(0.215), 0.47, 0.08], [x(0.17), 0.94, -0.445], 0.056, alloy, 0.08);
    frame.rod([x(0.19), 0.56, 0.21], [x(0.17), 0.966, 0.674], 0.038, gunmetal);
    frame.rod([x(0.158), 0.57, 0.46], [x(0.158), 0.916, 0.316], 0.047, gold);
    frame.rod([x(0.215), 0.317, 0.244], [x(0.431), 0.317, 0.244], 0.027, steel);
    if (high) {
      for (let j = 0; j < 7; j++) {
        frame.add(
          new T.TorusGeometry(0.064, 0.012, 5, 9),
          color,
          [x(0.158), 0.59 + j * 0.038, 0.45 - j * 0.017],
          [1.17, 0, 0],
        );
      }
    }
    // Twin upswept exhaust cans with rolled rims and recessed baffles.
    const pipe = (a: number, b: number, r: number, tint: number, r2 = r) => {
      frame.rod(
        [x(0.277 + a * 0.093), 0.244 + a * 0.39, a],
        [x(0.277 + b * 0.093), 0.244 + b * 0.39, b],
        r,
        tint,
        r2,
        high ? 16 : 9,
      );
    };
    pipe(0.025, 0.47, 0.05, gunmetal, 0.063);
    pipe(0.46, 0.54, 0.066, alloy, 0.112);
    pipe(0.54, 0.935, 0.115, gunmetal, 0.118);
    pipe(0.55, 0.585, 0.119, alloy);
    pipe(0.856, 0.883, 0.122, alloy);
    pipe(0.924, 0.98, 0.123, alloy, 0.102);
    pipe(0.978, 0.991, 0.091, ink, 0.091);
    pipe(0.99, 0.999, 0.068, steel);
    pipe(0.996, 1.005, 0.056, 0x060509);
    light.rod([x(0.37), 0.634, 1.004], [x(0.37), 0.639, 1.01], 0.036, 0xff4508);
    // Tail unit with nested LED strips and indicators.
    fairing.box(
      [x(0.224), 0.958, 0.645],
      [0.128, 0.185, 0.76],
      color,
      [-0.285, x(-0.075), x(0.22)],
      0.047,
    );
    carbon.box([x(0.143), 0.969, 0.892], [0.29, 0.14, 0.224], ink, [-0.17, 0, x(0.22)], 0.031);
    for (let k = 0; k < 2; k++) {
      light.box([x(0.135), 0.96 + k * 0.046, 1.014], [0.249, 0.027, 0.025], 0xff1210, [0, 0, x(0.227)]);
    }
    light.box([x(0.301), 0.89, 0.825], [0.074, 0.026, 0.046], 0xee4c08);
    panel(
      fairing,
      x(0.29),
      0.057,
      [
        [-0.77, 1.01],
        [-0.53, 1.13],
        [-0.06, 0.97],
        [0.08, 0.81],
        [-0.32, 0.83],
        [-0.56, 0.68],
      ],
      color,
    );
    panel(
      carbon,
      x(0.295),
      0.062,
      [
        [-0.57, 0.68],
        [-0.3, 0.82],
        [0.06, 0.79],
        [-0.21, 0.5],
        [-0.54, 0.36],
      ],
      ink,
    );
    panel(
      fairing,
      x(0.28),
      0.068,
      [
        [-0.59, 0.62],
        [-0.49, 0.37],
        [0.23, 0.23],
        [-0.12, 0.235],
        [-0.51, 0.28],
      ],
      color,
    );
    panel(
      carbon,
      x(0.322),
      0.01,
      [
        [-0.64, 0.97],
        [-0.54, 1.04],
        [-0.19, 0.96],
        [-0.29, 0.91],
      ],
      ink,
    );
    for (let a = 0; a < 4; a++)
      frame.rod(
        [x(0.34), 0.665 + a * 0.028, -0.49 + a * 0.038],
        [x(0.34), 0.48 + a * 0.03, -0.37 + a * 0.038],
        0.012,
        steel,
      );
    light.rod([x(0.34), 0.89, -0.44], [x(0.34), 0.83, -0.12], 0.009, neon);
    light.rod([x(0.29), 0.981, -1.1], [x(0.31), 1.036, -0.765], 0.011, neon);
    carbon.box([x(0.279), 0.513, -0.19], [0.09, 0.17, 0.474], ink, [-0.16, 0, 0], 0.04);
    frame.rod([x(0.336), 1.05, -0.644], [x(0.52), 1.223, -0.704], 0.016, ink);
    carbon.oval([x(0.547), 1.235, -0.709], [0.114, 0.059, 0.047], ink, [0, x(-0.31), x(0.19)]);
    light.box([x(0.176), 1.026, -0.999], [0.245, 0.065, 0.043], 0xe2ffff, [0, x(0.2), x(0.25)]);
  }
  chassis.add(
    frame.mesh(mat.frame),
    carbon.mesh(mat.trim),
    fairing.mesh(mat.paint),
    light.mesh(mat.led),
  );
  const accent = new Parts();
  for (const d of [-1, 1]) {
    accent.rod([d * 0.36, 0.78, -0.49], [d * 0.364, 0.69, -0.12], 0.009, neon);
    accent.rod([d * 0.338, 0.95, 0.48], [d * 0.32, 1, 0.79], 0.012, neon);
    for (const z of [-0.79, 0.79])
      accent.add(new T.TorusGeometry(0.26, 0.006, 6, 48), neon, [d * 0.135, 0.36, z], cross);
  }
  chassis.add(accent.mesh(new T.MeshBasicMaterial({ vertexColors: true, color: new T.Color(4, 4, 4) })));
  const flames = new T.Group();
  for (const d of [-1, 1]) {
    const jet = new T.Group();
    jet.position.set(d * 0.37, 0.64, 1.01);
    jet.rotation.x = 0.14;
    for (let j = 0; j < 1; j++) {
      const plume = new T.Mesh(
        new T.ConeGeometry(j ? 0.044 : 0.074, 1, 9, 1, true).rotateX(Math.PI / 2),
        new T.MeshBasicMaterial({
          color: j ? new T.Color(1.55, 4, 8) : new T.Color(0.04, 0.48, 3),
          transparent: true,
          opacity: j ? 0.9 : 0.57,
          depthWrite: false,
          blending: T.AdditiveBlending,
          side: T.DoubleSide,
          forceSinglePass: true,
        }),
      );
      plume.position.z = 0.5;
      jet.add(plume);
    }
    flames.add(jet);
  }
  chassis.add(flames);
  const glow = new T.Sprite(mat.flare);
  glow.position.set(0, 0.976, 1.065);
  glow.scale.set(0.835, 0.39, 1);
  chassis.add(glow);
  const shadow = new T.Mesh(new T.PlaneGeometry(2.16, 4.1), mat.shadow);
  shadow.rotation.x = -Math.PI / 2;
  shadow.position.y = 0.047;
  const rearShadow = shadow.clone();
  rearShadow.position.set(0.02, 0.031, 0.87);
  rearShadow.scale.set(0.44, 0.47, 1);
  const streak = shadow.clone();
  streak.position.set(0.32, 0.025, 1.03);
  streak.scale.set(0.86, 1.48, 1);
  streak.rotation.z = 0.3;
  const contact = new T.Group();
  contact.add(shadow, rearShadow, streak);
  root.add(contact);
  if (high) {
    const lamp = new T.SpotLight(0xffeed3, 49, 25, 0.43, 0.68, 1);
    lamp.position.set(0, 1.04, -0.99);
    lamp.target.position.set(0, 0.03, -9);
    chassis.add(lamp, lamp.target);
    const tail = new T.PointLight(0xff1910, 0.85, 2.1);
    tail.position.set(0, 0.37, 1.56);
    chassis.add(tail);
  }
  return { root, chassis, front, back, glow, flames, contact };
}

// A mapped, tapered shell gives the jacket a continuous print over the spine.
export function jacket(index: number, mat: Finishes) {
  const color = colors[index];
  const rng = random(index + 3);
  const map = texture(512, 384, (c) => {
    c.fillStyle = "#1a1924";
    c.fillRect(0, 0, 512, 384);
    c.fillStyle = color;
    c.fillRect(0, 0, 512, 101);
    for (const d of [-1, 1]) {
      c.save();
      c.translate(256, 0);
      c.scale(d, 1);
      const panel = (fill: string, ...points: [number, number][]) => {
        c.fillStyle = fill;
        c.beginPath();
        for (const p of points) c.lineTo(...p);
        c.closePath();
        c.fill();
      };
      panel(color, [55, 95], [125, 85], [134, 355], [58, 320], [92, 235]);
      panel("#f3eee3", [0, 122], [103, 61], [116, 76], [0, 147]);
      panel("#100f19", [0, 32], [43, 0], [114, 53], [0, 125]);
      panel("#11121d", [97, 125], [154, 100], [118, 274], [77, 309]);
      panel("#ece2dd", [28, 308], [79, 277], [76, 297], [28, 322]);
      panel("#100f19", [0, 336], [104, 308], [140, 384], [0, 384]);
      c.restore();
    }
    c.fillStyle = "#faffff";
    c.textAlign = "center";
    c.save();
    c.translate(254, 0);
    c.scale(0.58, 1);
    c.font = "italic 1000 127px Arial, sans-serif";
    c.fillText(index === 0 ? "07" : String(index + 10), 0, 261);
    c.restore();
    for (let i = 0; i < 5500; i++) {
      c.fillStyle = rng() > 0.5 ? "#ffffff0d" : "#00000018";
      c.fillRect(rng() * 512, rng() * 384, 1, 2);
    }
  });
  const segments = 32;
  const rings = [
    [0, 0.198, 0.132],
    [0.043, 0.221, 0.154],
    [0.12, 0.213, 0.149],
    [0.19, 0.206, 0.144],
    [0.33, 0.246, 0.177],
    [0.47, 0.296, 0.171],
    [0.52, 0.274, 0.159],
    [0.587, 0.154, 0.119],
  ];
  const pos = [],
    uv = [],
    indices = [];
  for (let i = 0; i < rings.length; i++)
    for (let j = 0; j <= segments; j++) {
      const [h, x, z] = rings[i],
        a = TAU * (j / segments - 0.5);
      pos.push(Math.sin(a) * x, h, Math.cos(a) * z);
      uv.push(j / segments, h / 0.587);
      if (i * j) {
        const b = i * (segments + 1) + j;
        indices.push(b - segments - 2, b - segments - 1, b, b, b - 1, b - segments - 2);
      }
    }
  const geo = new T.BufferGeometry();
  geo.setAttribute("position", new T.Float32BufferAttribute(pos, 3));
  geo.setAttribute("uv", new T.Float32BufferAttribute(uv, 2));
  geo.setIndex(indices);
  geo.computeVertexNormals();
  const leather = mat.leather.clone();
  leather.vertexColors = false;
  leather.map = map;
  return new T.Mesh(geo, leather);
}
