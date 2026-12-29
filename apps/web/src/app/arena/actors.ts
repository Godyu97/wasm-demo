import * as T from "three";
import { mergeGeometries } from "three/addons/utils/BufferGeometryUtils.js";

export function heroine(scene: T.Scene) {
  const root = new T.Group();
  scene.add(root);
  const fabric = (color: number) =>
    new T.MeshStandardMaterial({ color, flatShading: true });
  const scarlet = fabric(0xca163c),
    dark = fabric(0x211831),
    gold = fabric(0xffc366),
    silver = fabric(0xc8c7f4),
    skin = fabric(0xffcfb3);
  const crystal = new T.MeshBasicMaterial({ color: 0x72fff7 });
  const oval = new T.SphereGeometry(1, 16, 12),
    shard = new T.OctahedronGeometry(),
    taper = new T.CylinderGeometry(0.63, 1, 1, 12);
  function shape(
    parent: T.Object3D,
    g: T.BufferGeometry,
    m: T.Material,
    x: number,
    y: number,
    z: number,
    w: number,
    h: number,
    d: number,
  ) {
    const o = new T.Mesh(g, m);
    o.position.set(x, y, z);
    o.scale.set(w, h, d);
    parent.add(o);
    return o;
  }
  const legs: T.Group[] = [],
    arms: T.Group[] = [];
  const torso = new T.Group();
  root.add(torso);
  shape(torso, oval, scarlet, 0, 1.24, 0, 0.244, 0.346, 0.16);
  shape(torso, taper, dark, 0, 0.93, 0, 0.36, 0.32, 0.27);
  shape(torso, taper, gold, 0, 0.78, 0, 0.37, 0.032, 0.28);
  shape(torso, taper, dark, 0, 1.13, 0, 0.236, 0.11, 0.17);
  shape(torso, oval, skin, 0, 1.73, 0, 0.225, 0.26, 0.227);
  shape(torso, oval, silver, 0, 1.825, 0.05, 0.267, 0.256, 0.249);
  shape(torso, oval, scarlet, 0, 1.515, 0, 0.31, 0.105, 0.25);
  for (const side of [-1, 1]) {
    const leg = new T.Group();
    leg.position.set(side * 0.129, 0.94, 0);
    legs.push(leg);
    root.add(leg);
    shape(leg, oval, dark, 0, -0.23, 0, 0.1, 0.306, 0.1);
    shape(leg, taper, dark, 0, -0.664, 0, 0.091, 0.46, 0.103);
    shape(leg, taper, gold, 0, -0.47, 0, 0.117, 0.036, 0.12);
    shape(leg, oval, dark, 0, -0.855, -0.065, 0.102, 0.085, 0.18);
    const arm = new T.Group();
    arm.position.set(side * 0.255, 1.425, 0);
    arm.rotation.z = side * 0.22;
    arms.push(arm);
    torso.add(arm);
    shape(arm, oval, scarlet, 0, -0.145, 0, 0.101, 0.229, 0.105);
    shape(arm, taper, dark, 0, -0.42, 0, 0.093, 0.29, 0.1);
    shape(arm, taper, gold, 0, -0.53, 0, 0.097, 0.05, 0.108);
    shape(arm, oval, dark, 0, -0.616, -0.03, 0.074, 0.1, 0.074);
    shape(torso, oval, dark, side * 0.092, 1.725, -0.213, 0.022, 0.043, 0.012);
    shape(
      torso,
      oval,
      silver,
      side * 0.215,
      1.71,
      -0.045,
      0.072,
      0.24,
      0.124,
    ).rotation.z = side * 0.15;
    shape(
      torso,
      shard,
      gold,
      side * 0.239,
      1.9,
      0.09,
      0.05,
      0.15,
      0.06,
    ).rotation.z = -side * 0.6;
    for (let i = 0; i < 4; i++) {
      const lock = shape(
        torso,
        shard,
        silver,
        side * (0.035 + i * 0.058),
        1.695,
        0.232 - i * 0.028,
        0.089,
        0.22 - i * 0.012,
        0.076,
      );
      lock.rotation.z = side * 0.23;
    }
    const tail = shape(
      torso,
      taper,
      scarlet,
      side * 0.156,
      0.91,
      0.238,
      0.202,
      0.96,
      0.063,
    );
    tail.rotation.x = -0.29;
    tail.rotation.z = side * 0.18;
    const trim = shape(tail, taper, gold, 0, -0.47, 0, 1.02, 0.04, 1.03);
    trim.rotation.y = 0.03;
  }
  shape(torso, shard, gold, 0, 1.35, 0.245, 0.107, 0.145, 0.048);
  shape(torso, shard, crystal, 0, 1.35, 0.272, 0.06, 0.096, 0.049);
  const scarf = shape(
    torso,
    shard,
    scarlet,
    0.34,
    1.44,
    0.355,
    0.58,
    0.092,
    0.086,
  );
  scarf.rotation.y = -0.48;
  const gems = Array.from({ length: 3 }, () =>
    shape(root, shard, crystal, 0, 0, 0, 0.052, 0.148, 0.052),
  );
  const shadow = shape(
    root,
    new T.CircleGeometry(1, 32),
    new T.MeshBasicMaterial({
      color: 0x100e28,
      transparent: true,
      opacity: 0.55,
    }),
    0,
    0.012,
    0,
    0.46,
    0.29,
    1,
  );
  shadow.rotation.x = -Math.PI / 2;
  return (t: number, angle: number, moving: boolean, attack: number) => {
    root.rotation.y = angle;
    const stride = moving ? Math.sin(t * 14) : 0;
    torso.position.y = 0.024 * Math.sin(t * 3) + Math.abs(stride) * 0.052;
    legs.forEach((leg, i) => {
      leg.rotation.x = stride * (i ? 1 : -1) * 0.7;
      arms[i].rotation.x = attack > 0.03 ? 1.43 : -leg.rotation.x * 0.75;
    });
    scarf.rotation.z = Math.sin(t * 6) * 0.16;
    gems.forEach((g, i) => {
      const a = t * 2 + i * 2.094;
      g.position.set(
        0.76 * Math.cos(a),
        1.28 + 0.22 * Math.sin(2 * a),
        0.76 * Math.sin(a),
      );
      g.rotation.z = 0.28 * Math.sin(a);
    });
  };
}

// Bake the faceted bodies and their horns into one instanced mesh per material.
export function swarm(scene: T.Scene) {
  function piece(
    g: T.BufferGeometry,
    x: number,
    y: number,
    z: number,
    w: number,
    h: number,
    d: number,
    angle = 0,
  ) {
    const p = g.index ? g.toNonIndexed() : g;
    return p.scale(w, h, d).rotateZ(angle).translate(x, y, z);
  }
  const parts = [
    piece(new T.DodecahedronGeometry(), 0, 0, 0, 0.5, 0.51, 0.42),
    piece(new T.OctahedronGeometry(), 0, -0.42, 0, 0.36, 0.5, 0.3),
  ];
  const eyes = [];
  for (const s of [-1, 1]) {
    parts.push(
      piece(
        new T.ConeGeometry(1, 1, 5),
        s * 0.41,
        0.48,
        0,
        0.156,
        0.72,
        0.156,
        -s * 0.48,
      ),
    );
    parts.push(
      piece(
        new T.OctahedronGeometry(),
        s * 0.54,
        -0.075,
        0,
        0.15,
        0.48,
        0.16,
        -s * 0.68,
      ),
    );
    eyes.push(
      piece(
        new T.OctahedronGeometry(),
        s * 0.165,
        0.02,
        0.39,
        0.16,
        0.069,
        0.056,
        s * 0.34,
      ),
    );
  }
  const body = new T.InstancedMesh(
    mergeGeometries(parts),
    new T.MeshStandardMaterial({ color: 0xffffff, flatShading: true }),
    1200,
  );
  const face = new T.InstancedMesh(
    mergeGeometries(eyes),
    new T.MeshBasicMaterial({ color: 0xff3979, fog: false }),
    1200,
  );
  const ground = new T.InstancedMesh(
    new T.CircleGeometry(0.57, 12).rotateX(-Math.PI / 2),
    new T.MeshBasicMaterial({
      color: 0x080620,
      transparent: true,
      opacity: 0.42,
    }),
    1200,
  );
  const all = [body, face, ground];
  scene.add(...all);
  all.forEach((o) => {
    o.frustumCulled = false;
    o.instanceMatrix.setUsage(T.DynamicDrawUsage);
  });
  const obj = new T.Object3D(),
    color = new T.Color();
  const frustum = new T.Frustum(),
    projection = new T.Matrix4(),
    bounds = new T.Sphere(new T.Vector3(), 1.4);
  return (state: Float32Array, t: number, camera: T.Camera) => {
    camera.updateMatrixWorld();
    frustum.setFromProjectionMatrix(
      projection.multiplyMatrices(
        camera.projectionMatrix,
        camera.matrixWorldInverse,
      ),
    );
    let n = 0;
    for (let i = 12; i < state.length; i += 4) {
      const x = state[i],
        z = state[i + 1],
        hit = state[i + 2],
        wait = state[i + 3];
      if (wait > 0 && hit === 0) continue;
      bounds.center.set(x, 1, z);
      if (!frustum.intersectsSphere(bounds)) continue;
      const scale = wait > 0 ? hit * 8 : 1;
      obj.position.set(x, 0.014, z);
      obj.rotation.y = 0;
      obj.scale.setScalar(scale);
      obj.updateMatrix();
      ground.setMatrixAt(n, obj.matrix);
      obj.position.y = 1.09 + 0.14 * Math.sin(t * 3 + i);
      obj.rotation.y = Math.atan2(-x, -z);
      obj.updateMatrix();
      body.setMatrixAt(n, obj.matrix);
      face.setMatrixAt(n, obj.matrix);
      body.setColorAt(
        n,
        color.setHex(hit > 0 ? 0xffd7bc : i % 12 ? 0x29193e : 0x50235b),
      );
      n++;
    }
    all.forEach((o) => {
      o.count = n;
      o.instanceMatrix.needsUpdate = true;
    });
    if (body.instanceColor) body.instanceColor.needsUpdate = true;
  };
}
