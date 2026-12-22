import * as T from "three";
import { Parts, TAU, type Vec } from "./geometry";
import { graphics } from "./livery";

// Loft a continuous shell along the bike's spine. Each section gives the
// longitudinal position, bottom, top and half-width in metres.
function shell(sections: number[][], roundness = 0.68) {
  const ring = 24;
  const points = [],
    uv = [],
    index = [];
  const curve = (v: number) => Math.sign(v) * Math.abs(v) ** roundness;
  for (let j = 0; j < sections.length; j++) {
    const [z, low, high, width] = sections[j];
    for (let k = 0; k < ring; k++) {
      const a = (TAU * k) / ring;
      points.push(width * curve(Math.cos(a)), (low + high + (high - low) * curve(Math.sin(a))) / 2, z);
      uv.push(k / ring, j / (sections.length - 1));
      const i = j * ring + k,
        next = j * ring + ((k + 1) % ring);
      if (j) index.push(i - ring, next - ring, i, i, next - ring, next);
    }
  }
  const back = (sections.length - 1) * ring;
  for (let k = 2; k < ring; k++) index.push(0, k, k - 1, back, back + k - 1, back + k);
  const shape = new T.BufferGeometry();
  shape.setAttribute("position", new T.Float32BufferAttribute(points, 3));
  shape.setAttribute("uv", new T.Float32BufferAttribute(uv, 2));
  shape.setIndex(index);
  shape.computeVertexNormals();
  return shape;
}

function cowl(side: number, distance: number, depth: number, path: number[][], printed = false) {
  const shape = new T.Shape(path.map(([z, y]) => new T.Vector2(-z, y)));
  const geo = new T.ExtrudeGeometry(shape, {
    depth,
    bevelSize: 0.009,
    bevelThickness: 0.011,
    bevelSegments: 3,
  })
    .rotateY(Math.PI / 2)
    .translate(side * distance - depth / 2, 0, 0);
  if (printed) {
    const { position, uv } = geo.attributes;
    for (let i = 0; i < uv.count; i++) {
      const u = (position.getZ(i) + 0.88) / 1.024;
      const v = (1.2 - position.getY(i)) / 1.536;
      uv.setXY(i, u, (side < 0 ? 1 : 0.5) - v);
    }
  }
  return geo;
}

export function bodywork(
  chassis: T.Group,
  paint: Parts,
  trim: Parts,
  metal: Parts,
  leds: Parts,
  color: string,
  neon: string,
  high: boolean,
) {
  const black = 0x151923,
    graphite = 0x353945;
  // Tapered nose, recessed light housing and upper fairing.
  trim.add(
    shell([
      [-1.164, 0.922, 0.951, 0.103],
      [-1.11, 0.885, 0.996, 0.217],
      [-0.976, 0.85, 1.055, 0.283],
      [-0.79, 0.83, 1.09, 0.324],
      [-0.65, 0.86, 1.08, 0.319],
    ]),
    black,
  );
  paint.add(
    shell([
      [-1.177, 0.958, 0.975, 0.089],
      [-1.13, 0.954, 1.009, 0.189],
      [-1.04, 0.97, 1.067, 0.265],
      [-0.915, 1.012, 1.129, 0.313],
      [-0.796, 1.051, 1.171, 0.331],
      [-0.705, 1.018, 1.154, 0.331],
      [-0.563, 0.999, 1.12, 0.29],
    ]),
    color,
  );
  // A single glossy bubble with a smoked top lip.
  paint.add(
    shell(
      [
        [-1.041, 1.025, 1.073, 0.093],
        [-0.94, 1.073, 1.126, 0.171],
        [-0.81, 1.136, 1.236, 0.202],
        [-0.71, 1.192, 1.315, 0.205],
        [-0.595, 1.256, 1.37, 0.18],
        [-0.564, 1.298, 1.374, 0.15],
      ],
      1,
    ),
    0x182338,
  );
  // Tank, seat and raised tail.
  paint.add(
    shell(
      [
        [-0.619, 0.845, 1.055, 0.17],
        [-0.526, 0.828, 1.156, 0.284],
        [-0.394, 0.815, 1.214, 0.338],
        [-0.227, 0.809, 1.2, 0.345],
        [-0.126, 0.831, 1.152, 0.318],
        [0.002, 0.855, 1.037, 0.214],
        [0.073, 0.902, 0.977, 0.155],
      ],
      0.82,
    ),
    color,
  );
  trim.add(
    shell([
      [-0.03, 0.854, 0.992, 0.214],
      [0.105, 0.84, 0.957, 0.219],
      [0.29, 0.836, 0.97, 0.24],
      [0.468, 0.894, 1.044, 0.234],
      [0.648, 0.948, 1.086, 0.179],
    ]),
    black,
  );
  paint.add(
    shell([
      [0.34, 0.837, 0.921, 0.213],
      [0.525, 0.91, 1.02, 0.279],
      [0.725, 0.959, 1.083, 0.277],
      [0.882, 1.005, 1.124, 0.238],
      [1.051, 1.032, 1.113, 0.149],
    ]),
    color,
  );
  trim.add(
    shell([
      [0.43, 0.78, 0.889, 0.17],
      [0.68, 0.81, 0.976, 0.237],
      [0.922, 0.91, 1.038, 0.26],
      [1.021, 0.945, 1.064, 0.22],
      [1.036, 0.954, 1.057, 0.164],
    ]),
    graphite,
  );

  const print = new Parts();
  for (const d of [-1, 1]) {
    const at = (x: number, y: number, z: number): Vec => [d * x, y, z];
    const side = cowl(
      d,
      0.303,
      0.073,
      [
        [-0.846, 1.028],
        [-0.717, 1.155],
        [-0.47, 1.083],
        [-0.067, 0.992],
        [0.095, 0.915],
        [-0.049, 0.768],
        [-0.237, 0.67],
        [-0.504, 0.468],
        [-0.586, 0.56],
        [-0.533, 0.743],
        [-0.628, 0.886],
        [-0.791, 0.937],
      ],
      high,
    );
    if (high) print.add(side, 0xffffff);
    else paint.add(side, color);
    trim.add(
      cowl(d, 0.284, 0.077, [
        [-0.591, 0.783],
        [-0.04, 0.795],
        [0.074, 0.743],
        [-0.232, 0.388],
        [-0.45, 0.297],
        [-0.546, 0.412],
      ]),
      graphite,
    );
    paint.add(
      cowl(d, 0.273, 0.062, [
        [-0.516, 0.522],
        [-0.447, 0.362],
        [-0.063, 0.251],
        [0.313, 0.226],
        [0.206, 0.175],
        [-0.319, 0.171],
        [-0.508, 0.266],
        [-0.582, 0.453],
      ]),
      color,
    );
    trim.add(
      cowl(d, 0.292, 0.044, [
        [-0.571, 0.533],
        [-0.467, 0.432],
        [-0.249, 0.339],
        [0.15, 0.29],
        [-0.131, 0.233],
        [-0.496, 0.314],
      ]),
      black,
    );
    // Split eyebrow running lights follow the taper of the nose.
    const brow: Vec[] = [
      at(0.073, 0.931, -1.165),
      at(0.176, 0.938, -1.139),
      at(0.239, 0.961, -1.082),
      at(0.286, 0.996, -0.99),
      at(0.314, 1.025, -0.897),
    ];
    for (let i = 1; i < brow.length; i++) {
      leds.rod(brow[i - 1], brow[i], i === 2 ? 0.016 : 0.012, 0xc6faff, 0.01);
    }
    trim.add(
      cowl(d, 0.265, 0.036, [
        [-1.068, 0.872],
        [-0.913, 0.881],
        [-0.702, 0.932],
        [-0.829, 0.861],
        [-0.989, 0.837],
      ]),
      black,
    );
    leds.rod(at(0.251, 0.86, -1.057), at(0.303, 0.905, -0.759), 0.006, neon);
    leds.rod(at(0.35, 0.724, -0.29), at(0.354, 0.823, -0.1), 0.005, neon);
    leds.rod(at(0.26, 0.94, 0.566), at(0.249, 1.017, 0.876), 0.007, neon);
    for (let k = 0; k < 2; k++)
      leds.rod(
        at(0.015, 0.959 + k * 0.042, 1.049),
        at(0.206, 1.001 + k * 0.042, 1.034),
        0.013,
        0xff1710,
        0.009,
      );
    if (!high) continue;
    // Carbon winglets and the inset cooling slit follow the headlight line.
    trim.add(cowl(d, 0.312, 0.115, [
      [-1.017, 0.869], [-0.812, 0.882], [-0.686, 0.922], [-0.855, 0.822],
      [-0.957, 0.816],
    ]), black);
    paint.rod(at(0.375, 0.849, -1.004), at(0.375, 0.88, -0.811), 0.008, color);
    leds.rod(at(0.376, 0.864, -0.92), at(0.376, 0.88, -0.811), 0.004, neon);
    for (let k = 0; k < 3; k++) {
      const x = 0.362 - k * 0.025;
      trim.rod(at(x, 0.886, -0.85), at(x, 0.908, -0.74), 0.007, graphite);
    }
    metal.rod(at(0.134, 0.9, -1.063), at(0.134, 0.9, -1.141), 0.04, graphite, 0.032, 16);
    metal.rod(at(0.134, 0.9, -1.142), at(0.134, 0.9, -1.148), 0.023, 0x395473, 0.023, 12);
    // Reflective pinstripes break up the solid tail silhouette.
    trim.rod(at(0.269, 1.017, 0.595), at(0.243, 1.077, 0.871), 0.014, black);
    paint.rod(at(0.273, 1.038, 0.595), at(0.239, 1.092, 0.869), 0.006, 0xbfd1f9);
    for (const [y, z] of [
      [1.104, -0.696],
      [0.94, -0.729],
      [0.898, 0.025],
      [0.575, -0.552],
    ]) {
      metal.rod(at(0.345, y, z), at(0.356, y, z), 0.012, 0x858595);
      metal.rod(at(0.356, y, z), at(0.358, y, z), 0.006, black, 0.006, 6);
    }
    for (let k = 0; k < 4; k++) {
      const z = -0.362 + k * 0.056;
      trim.rod(
        at(0.338, 0.425 + k * 0.003, z),
        at(0.34, 0.543 + k * 0.035, z + 0.089),
        0.017,
        black,
        0.021,
        6,
      );
      metal.rod(at(0.354, 0.43 + k * 0.003, z), at(0.356, 0.54 + k * 0.035, z + 0.089), 0.003, 0x959ca6);
    }
  }
  if (high) chassis.add(print.mesh(graphics(color, neon)));
}
