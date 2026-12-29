import * as T from "three";
import type { Artwork } from "./art";
import { twill, brakeDisc, tread, exhaustFlame } from "./livery";
import { bodywork } from "./bodywork";
import { colors } from "../simulation";
import { Parts, TAU, Vec, random, texture, radial } from "./geometry";

const ink = 0x10121b,
  gunmetal = 0x393746,
  alloy = 0xb0aaba,
  steel = 0x706d79,
  gold = 0xe3912f;
const cross: Vec = [0, Math.PI / 2, 0];

export function finishes(art?: Artwork) {
  const matte = (roughness: number, metalness: number) =>
    new T.MeshStandardMaterial({ vertexColors: true, roughness, metalness });
  const leather = matte(0.57, 0.02);
  if (art) {
    leather.normalMap = art.map("leather-normal");
    leather.normalScale.setScalar(0.42);
  }
  const frame = matte(0.298, 0.78);
  const paint = new T.MeshPhysicalMaterial({
    vertexColors: true,
    roughness: 0.28,
    metalness: 0.26,
    clearcoat: 0.92,
    clearcoatRoughness: 0.15,
  });
  const led = new T.MeshBasicMaterial({ vertexColors: true, color: new T.Color(4.2, 2.6, 2.8) });
  const carbon = twill();
  const weave = carbon.clone();
  weave.colorSpace = T.NoColorSpace;
  const trim = new T.MeshPhysicalMaterial({
    map: carbon,
    vertexColors: true,
    roughness: 0.43,
    metalness: 0.29,
    roughnessMap: weave,
    clearcoat: 0.5,
    clearcoatRoughness: 0.28,
  });
  const shadow = new T.MeshBasicMaterial({
    map: radial("#000000"),
    transparent: true,
    opacity: 1,
    depthWrite: false,
  });
  const flare = new T.SpriteMaterial({
    map: radial("#ff2110"),
    color: new T.Color(1.3, 0.33, 0.19),
    depthWrite: false,
    blending: T.AdditiveBlending,
    transparent: true,
  });
  return {
    leather,
    frame,
    paint,
    led,
    trim,
    shadow,
    flare,
    tire: tread(),
    rotor: brakeDisc(),
    flame: exhaustFlame(),
  };
}
export type Finishes = ReturnType<typeof finishes>;

function wheel(rear: boolean, high: boolean, color: string, mat: Finishes) {
  const metal = new Parts();
  const w = rear ? 0.151 : 0.102;
  const segments = high ? 72 : 20;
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
  const group = new T.Group();
  const rubber = new T.LatheGeometry(profile, segments).rotateZ(Math.PI / 2);
  group.add(new T.Mesh(rubber, mat.tire));
  const discs = new Parts();
  for (const side of [-1, 1]) {
    const x = side * w * 0.89;
    metal.add(new T.TorusGeometry(0.229, 0.016, 8, segments), gunmetal, [x, 0, 0], cross);
    metal.add(new T.TorusGeometry(0.239, 0.004, 6, segments), color, [x + side * 0.013, 0, 0], cross);
    const radius = rear ? 0.137 : 0.187;
    const axle = side * (rear ? 0.124 : 0.104);
    if (high) discs.add(new T.RingGeometry(radius * 0.68, radius, segments), alloy, [axle, 0, 0], cross);
    for (let i = 0; i < 6; i++) {
      const a = (i * TAU) / 6;
      const polar = (width: number, r: number, angle = a): Vec => [
        width,
        r * Math.sin(angle),
        r * Math.cos(angle),
      ];
      const yoke = polar(x * 0.54, 0.135, a + 0.18);
      metal.rod(polar(x * 0.35, 0.025), yoke, 0.024, gunmetal, 0.015, 6);
      for (const spread of [-0.15, 0.15]) {
        metal.rod(yoke, polar(x, 0.23, a + 0.18 + spread), 0.014, steel, 0.009, 6);
      }
      if (!high) continue;
      metal.rod(polar(axle, 0.032), polar(axle, radius * 0.72, a + 0.24), 0.019, ink, 0.014, 6);
      metal.rod(
        polar(axle, radius * 0.7, a + 0.24),
        polar(axle + side * 0.009, radius * 0.7, a + 0.24),
        0.01,
        gold,
        0.01,
        8,
      );
    }
    metal.add(new T.TorusGeometry(radius * 0.68, 0.008, 6, segments), gunmetal, [axle, 0, 0], cross);
  }
  metal.rod([-w - 0.05, 0, 0], [w + 0.05, 0, 0], 0.056, steel, 0.056, 14);
  if (high) group.add(discs.mesh(mat.rotor));
  group.add(metal.mesh(mat.frame));
  group.position.set(0, 0.36, rear ? 0.79 : -0.79);
  return group;
}

export function motorcycle(
  index: number,
  mat: Finishes,
  paint = colors[index],
  neon = "#00f0ff",
  high = index === 0,
) {
  const color = paint;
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
  // Engine, frame triangle and radiator.
  frame.box([0, 0.46, -0.09], [0.49, 0.49, 0.63], gunmetal, [0.15, 0, 0], 0.09);
  frame.rod([-0.275, 0.436, -0.03], [0.275, 0.436, -0.03], 0.182, gunmetal, 0.182, 32);
  for (let j = 0; j < 8; j++)
    frame.box([0, 0.49 + j * 0.033, -0.391], [0.47, 0.014, 0.17], ink, [0.2, 0, 0]);
  bodywork(chassis, fairing, carbon, frame, light, color, neon, high);
  // Curved carbon hugger, leaving the fork clear of the sidewalls.
  carbon.add(
    new T.TorusGeometry(0.375, 0.027, 16, 40, 1.94)
      .rotateZ(0.49)
      .rotateY(Math.PI / 2)
      .scale(4.75, 1, 1),
    gunmetal,
    [0, 0.36, -0.79],
  );
  frame.rod([-0.493, 1.086, -0.574], [0.493, 1.086, -0.574], 0.02, gunmetal);
  for (const d of [-1, 1]) {
    const x = (n: number) => d * n;
    frame.rod([x(0.204), 0.36, 0.79], [x(0.204), 0.515, 0.003], 0.057, steel, 0.085, 6);
    frame.rod([x(0.185), 0.36, 0.79], [x(0.193), 0.69, 0.12], 0.031, gunmetal, 0.053, 6);
    frame.rod([x(0.198), 0.36, 0.79], [x(0.23), 0.36, 0.79], 0.041, ink);
    frame.rod([x(0.15), 0.352, -0.79], [x(0.15), 1.086, -0.59], 0.039, gold);
    frame.rod([x(0.145), 0.352, -0.79], [x(0.145), 0.633, -0.72], 0.049, steel);
    frame.rod([x(0.215), 0.47, 0.08], [x(0.17), 0.94, -0.445], 0.056, alloy, 0.08);
    frame.rod([x(0.19), 0.56, 0.21], [x(0.17), 0.966, 0.674], 0.038, gunmetal);
    frame.rod([x(0.158), 0.57, 0.46], [x(0.158), 0.916, 0.316], 0.047, steel);
    frame.rod([x(0.215), 0.317, 0.244], [x(0.431), 0.317, 0.244], 0.027, steel);
    if (high) {
      for (let j = 0; j < 7; j++) {
        frame.add(
          new T.TorusGeometry(0.064, 0.012, 5, 9),
          0xe58525,
          [x(0.158), 0.59 + j * 0.038, 0.45 - j * 0.017],
          [1.17, 0, 0],
        );
      }
    }
    // Twin upswept exhaust cans with rolled rims and recessed baffles.
    const pipe = (a: number, b: number, r: number, tint: number, r2 = r, parts = frame) => {
      parts.rod(
        [x(0.277 + a * 0.093), 0.244 + a * 0.39, a],
        [x(0.277 + b * 0.093), 0.244 + b * 0.39, b],
        r,
        tint,
        r2,
        high ? 32 : 12,
      );
    };
    pipe(0.025, 0.47, 0.05, gunmetal, 0.063);
    pipe(0.46, 0.54, 0.066, alloy, 0.112);
    pipe(0.54, 0.935, 0.115, 0x3a404e, 0.118, carbon);
    pipe(0.55, 0.585, 0.119, alloy);
    pipe(0.856, 0.883, 0.122, alloy);
    pipe(0.924, 0.98, 0.123, alloy, 0.102);
    pipe(0.978, 0.991, 0.091, ink, 0.091);
    pipe(0.99, 0.999, 0.068, steel);
    pipe(0.996, 1.005, 0.056, 0x060509);
    light.rod([x(0.37), 0.634, 1.004], [x(0.37), 0.639, 1.01], 0.036, 0xff4508);
    frame.rod([x(0.337), 1.087, -0.574], [x(0.51), 1.087, -0.574], 0.031, ink);
    frame.rod([x(0.343), 1.065, -0.61], [x(0.505), 1.044, -0.657], 0.008, steel);
    frame.rod([x(0.303), 1.048, -0.705], [x(0.394), 1.175, -0.71], 0.024, gunmetal, 0.012);
    if (high) {
      // Heat-affected titanium welds, exhaust hanger and crankcase cover.
      pipe(0.406, 0.432, 0.064, 0x9b6b42);
      pipe(0.432, 0.464, 0.064, 0x55527a);
      pipe(0.599, 0.607, 0.117, steel);
      pipe(0.834, 0.842, 0.119, steel);
      frame.rod([x(0.321), 0.51, 0.704], [x(0.183), 0.87, 0.598], 0.019, gunmetal, 0.03, 6);
      frame.rod([x(0.271), 0.432, -0.03], [x(0.29), 0.432, -0.03], 0.128, ink, 0.114, 32);
      frame.rod([x(0.287), 0.432, -0.03], [x(0.301), 0.432, -0.03], 0.091, 0x715438, 0.078, 24);
      frame.add(new T.TorusGeometry(0.128, 0.006, 6, 32), steel, [x(0.277), 0.432, -0.03], cross);
      frame.add(new T.TorusGeometry(0.057, 0.004, 6, 24), ink, [x(0.301), 0.432, -0.03], cross);
      frame.rod([x(0.268), 0.432, 0.133], [x(0.331), 0.38, 0.265], 0.043, gunmetal, 0.032, 8);
      frame.rod([x(0.319), 0.379, 0.264], [x(0.339), 0.379, 0.264], 0.019, alloy, 0.018, 6);
      // Axle fastener, caliper, hydraulic line and anodised fork clamps.
      carbon.rod([x(0.105), 0.726, -0.842], [x(0.121), 0.603, -0.758], 0.021, gunmetal, 0.037, 6);
      frame.rod([x(0.15), 0.36, -0.79], [x(0.197), 0.36, -0.79], 0.043, gunmetal, 0.038, 12);
      frame.rod([x(0.195), 0.36, -0.79], [x(0.203), 0.36, -0.79], 0.023, alloy, 0.021, 6);
      frame.rod([x(0.202), 0.36, -0.79], [x(0.205), 0.36, -0.79], 0.013, ink, 0.013, 6);
      frame.box([x(0.118), 0.383, -0.632], [0.093, 0.15, 0.072], 0xe33116, [-0.26, 0, 0], 0.02);
      for (const h of [-0.039, 0, 0.039])
        frame.rod([x(0.161), 0.386 + h, -0.632], [x(0.169), 0.386 + h, -0.632], 0.014, 0xb52614);
      frame.rod([x(0.155), 0.45, -0.627], [x(0.186), 0.91, -0.595], 0.007, ink);
      for (const t of [0.375, 0.435, 0.728]) {
        const clamp = (p: number): Vec => [x(0.149), 0.352 + p * 0.734, -0.79 + p * 0.2];
        frame.rod(clamp(t), clamp(t + 0.032), 0.0495, t === 0.375 ? alloy : ink);
      }
      for (let j = 0; j < 8; j++) {
        const a = (j * TAU) / 8;
        const y = 0.432 + 0.151 * Math.sin(a),
          z = -0.03 + 0.151 * Math.cos(a);
        frame.rod([x(0.274), y, z], [x(0.288), y, z], 0.009, alloy, 0.009, 6);
      }
    }
    frame.rod([x(0.388), 1.172, -0.71], [x(0.52), 1.223, -0.704], 0.016, ink);
    carbon.oval([x(0.547), 1.235, -0.709], [0.098, 0.046, 0.042], ink, [0, x(-0.31), x(0.19)]);
  }
  chassis.add(
    frame.mesh(mat.frame),
    carbon.mesh(mat.trim),
    fairing.mesh(mat.paint),
    light.mesh(mat.led),
  );
  // Mount the illuminated rim on the rotating wheel so it follows steering.
  for (const wheel of [back, front]) {
    const accent = new Parts();
    for (const d of [-1, 1]) {
      const x = d * (wheel === front ? 0.107 : 0.151);
      accent.add(new T.TorusGeometry(0.225, 0.0036, 5, high ? 64 : 24), neon, [x, 0, 0], cross);
    }
    wheel.add(accent.mesh(mat.led));
  }
  const flameMat = high ? mat.flame.clone() : mat.flame;
  const flames = new T.Group();
  for (const d of [-1, 1]) {
    const jet = new T.Group();
    jet.position.set(d * 0.37, 0.64, 1.01);
    jet.rotation.set(0.068, d * 0.059, 0);
    jet.add(new T.Mesh(new T.PlaneGeometry(), flameMat));
    flames.add(jet);
  }
  chassis.add(flames);
  const glow = new T.Sprite(high ? mat.flare.clone() : mat.flare);
  glow.position.set(0, 0.976, 1.065);
  glow.scale.set(0.67, 0.28, 1);
  chassis.add(glow);
  let heat: T.MeshBasicMaterial | null = null;
  if (high) {
    const tips = new Parts();
    for (const d of [-1, 1]) {
      tips.rod([d * 0.37, 0.634, 1.003], [d * 0.37, 0.641, 1.014], 0.044, 0xffffff, 0.034, 16);
    }
    heat = new T.MeshBasicMaterial({
      color: new T.Color(0.9, 0.14, 0.03),
      transparent: true,
      opacity: 0.16,
      blending: T.AdditiveBlending,
      depthWrite: false,
    });
    chassis.add(tips.mesh(heat));
  }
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
  const tail = high ? new T.PointLight(0xff1910, 0.85, 2.1) : null;
  if (tail) {
    const lamp = new T.SpotLight(0xffeed3, 49, 25, 0.43, 0.68, 1);
    lamp.position.set(0, 1.04, -0.99);
    lamp.target.position.set(0, 0.03, -9);
    chassis.add(lamp, lamp.target);
    tail.position.set(0, 0.37, 1.56);
    chassis.add(tail);
  }
  return { root, chassis, front, back, glow, flames, flameMat, contact, tail, heat };
}

// A mapped, tapered shell gives the jacket a continuous print over the spine.
export function jacket(index: number, mat: Finishes, color: string, hero = index === 0) {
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
      panel("#f3eee3", [0, 116], [103, 55], [116, 70], [0, 138]);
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
    c.font = "italic 1000 146px Arial, sans-serif";
    c.fillText(hero ? "07" : String(index + 10), 0, 261);
    c.fillStyle = color;
    c.font = "italic 900 38px Arial, sans-serif";
    c.fillText("VOLT", 0, 302);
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
  leather.userData.jersey = true;
  return new T.Mesh(geo, leather);
}
