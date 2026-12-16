import * as T from "three";

function texture(
  w: number,
  h: number,
  paint: (c: CanvasRenderingContext2D) => void,
) {
  const canvas = document.createElement("canvas");
  canvas.width = w;
  canvas.height = h;
  paint(canvas.getContext("2d")!);
  const tex = new T.CanvasTexture(canvas);
  tex.colorSpace = T.SRGBColorSpace;
  return tex;
}

function panorama() {
  return texture(4096, 1024, (c) => {
    const sky = c.createLinearGradient(0, 0, 0, 530);
    ["#070b2a", "#15215d", "#51468e", "#d47ea4", "#ffae89"].forEach(
      (color, i) => sky.addColorStop(i / 4, color),
    );
    c.fillStyle = sky;
    c.fillRect(0, 0, 4096, 1024);
    for (let i = 0; i < 3000; i++) {
      c.fillStyle = "rgba(255,247,218," + Math.random() + ")";
      c.fillRect(
        Math.random() * 4096,
        Math.random() * 420,
        Math.random() * 2.5,
        2,
      );
    }
    const x = 2140,
      y = 361;
    const glow = c.createRadialGradient(x, y, 58, x, y, 240);
    glow.addColorStop(0, "#ffebbeaa");
    glow.addColorStop(1, "#ff9b9000");
    c.fillStyle = glow;
    c.fillRect(x - 240, y - 240, 480, 480);
    c.fillStyle = "#fff4d9";
    c.beginPath();
    c.ellipse(x, y, 51, 60, 0, 0, Math.PI * 2);
    c.fill();
    for (let i = 0; i < 210; i++) {
      const cx = Math.random() * 4096,
        cy = 280 + Math.random() * 190;
      c.fillStyle = i % 2 ? "#f4aabe24" : "#4f36702b";
      c.beginPath();
      c.ellipse(
        cx,
        cy,
        15 + Math.random() * 125,
        1 + Math.random() * 6,
        -0.04,
        0,
        7,
      );
      c.fill();
    }
    for (let layer = 0; layer < 3; layer++) {
      const base = 490 + layer * 36;
      for (let i = 0; i < 4096;) {
        const w = 8 + Math.random() * 32,
          h = 20 + Math.random() * 85,
          roof = Math.random() > 0.72 ? w * 1.9 : 6;
        c.fillStyle = ["#865789", "#583f76", "#332e5c"][layer];
        c.fillRect(i, base - h, w + 1, h + 200);
        c.beginPath();
        c.moveTo(i, base - h);
        c.lineTo(i + w / 2, base - h - roof);
        c.lineTo(i + w, base - h);
        c.fill();
        for (let a = 3; a < w - 3; a += 6)
          for (let b = 6; b < h; b += 10) {
            c.fillStyle = Math.random() < 0.3 ? "#ffcc93aa" : "#261f4d55";
            c.fillRect(i + a, base - h + b, 2, 5);
          }
        i += w;
      }
    }
  });
}
function paving() {
  return texture(1024, 1024, (c) => {
    for (let x = 0; x < 1024; x += 128)
      for (let y = 0; y < 1024; y += 128) {
        c.fillStyle = "#23203e";
        c.fillRect(x, y, 128, 128);
        c.fillStyle = `hsl(237 23% ${29 + Math.random() * 6}%)`;
        c.fillRect(x + 1, y + 1, 126, 126);
        c.strokeStyle = "#9581ad55";
        c.strokeRect(x + 3, y + 3, 122, 122);
      }
    for (let i = 0; i < 90000; i++) {
      c.fillStyle = Math.random() > 0.5 ? "#ffffff09" : "#0000000a";
      c.fillRect(Math.random() * 1024, Math.random() * 1024, 3, 2);
    }
    c.strokeStyle = "#d09b77";
    c.lineWidth = 2;
    for (const d of [8, 16, 23]) c.strokeRect(d, d, 1024 - 2 * d, 1024 - 2 * d);
    c.translate(512, 512);
    for (const r of [350, 360, 406, 411]) {
      c.beginPath();
      c.arc(0, 0, r, 0, 7);
      c.stroke();
    }
    for (let i = 0; i < 24; i++) {
      c.rotate(Math.PI / 12);
      c.beginPath();
      c.moveTo(0, 405);
      c.lineTo(-10, 383);
      c.lineTo(0, 361);
      c.lineTo(10, 383);
      c.closePath();
      c.stroke();
      if (i % 3 === 0) {
        c.beginPath();
        c.moveTo(0, 350);
        c.lineTo(116, 0);
        c.lineTo(-116, 0);
        c.closePath();
        c.stroke();
      }
    }
  });
}

export function landscape(scene: T.Scene) {
  const sky = new T.Mesh(
    new T.SphereGeometry(200, 96, 48),
    new T.MeshBasicMaterial({ map: panorama(), side: T.BackSide, fog: false }),
  );
  const skyMap = sky.material.map!;
  skyMap.repeat.y = 2.35;
  skyMap.offset.y = -0.675;
  sky.scale.x = -1;
  sky.rotation.y = -Math.PI / 2;
  scene.add(sky);
  scene.fog = new T.FogExp2(0x9f78b0, 0.026);
  scene.add(new T.HemisphereLight(0xffeaff, 0xb89ce0, 1.85));
  const key = new T.DirectionalLight(0xffc699, 2.2);
  key.position.set(-6, 9, -6);
  scene.add(key);
  const map = paving();
  map.wrapS = map.wrapT = T.RepeatWrapping;
  map.repeat.set(12, 12);
  map.anisotropy = 8;
  const floor = new T.Mesh(
    new T.PlaneGeometry(192, 192),
    new T.MeshBasicMaterial({ map }),
  );
  floor.rotation.x = -Math.PI / 2;
  scene.add(floor);
  const district = new T.Group();
  scene.add(district);
  const stone = new T.MeshStandardMaterial({ color: 0x343154 });
  const brass = new T.MeshStandardMaterial({ color: 0xd7a45c, metalness: 0.3 });
  const flame = new T.MeshBasicMaterial({ color: 0xffda88 });
  const gem = new T.MeshBasicMaterial({ color: 0x86ffff });
  const geo = new T.BoxGeometry(),
    prism = new T.OctahedronGeometry();
  const halo = texture(128, 128, (c) => {
    const g = c.createRadialGradient(64, 64, 0, 64, 64, 64);
    g.addColorStop(0, "#fff3cb");
    g.addColorStop(0.24, "#ffa12f88");
    g.addColorStop(1, "#ff462000");
    c.fillStyle = g;
    c.fillRect(0, 0, 128, 128);
  });
  const glow = new T.SpriteMaterial({
    map: halo,
    blending: T.AdditiveBlending,
    depthWrite: false,
  });
  const blossom = new T.MeshStandardMaterial({
    color: 0xed79ac,
    flatShading: true,
  });
  const lilac = new T.MeshStandardMaterial({
    color: 0xb94795,
    flatShading: true,
  });
  const leaves = new T.DodecahedronGeometry();
  const batches = new Map<T.Material, T.InstancedMesh>();
  for (const material of [blossom, lilac, stone, flame, gem, brass]) {
    const geometry =
      material === gem
        ? prism
        : material === blossom || material === lilac
          ? leaves
          : geo;
    const batch = new T.InstancedMesh(geometry, material, 768);
    batch.frustumCulled = false;
    batches.set(material, batch);
    district.add(batch);
  }
  const lights = Array.from({ length: 100 }, () => {
    const light = new T.Sprite(glow);
    light.scale.setScalar(4);
    district.add(light);
    return light;
  });
  const zone = (i: number, j: number) => (((i - j) % 3) + 3) % 3;
  const tmp = new T.Object3D();
  function part(
    mat: T.Material,
    x: number,
    y: number,
    z: number,
    w: number,
    h: number,
    d: number,
  ) {
    tmp.position.set(x, y, z);
    tmp.scale.set(w, h, d);
    tmp.updateMatrix();
    const batch = batches.get(mat)!;
    batch.setMatrixAt(batch.count++, tmp.matrix);
  }
  // Recycle district geometry only when crossing a tile boundary.
  let tileX = Infinity,
    tileZ = Infinity;
  function populate(cx: number, cz: number) {
    tileX = cx;
    tileZ = cz;
    let lamps = 0;
    batches.forEach((b) => (b.count = 0));
    for (let i = -2; i <= 2; i++)
      for (let j = -2; j <= 2; j++) {
        const x = 32 * i,
          z = 32 * j - 16;
        const kind = zone(i + cx, j + cz);
        for (const sign of [-1, 1]) {
          const a = x + sign * 8;
          if (kind === 1) {
            for (let n = 0; n < 3; n++) {
              const tx = a + sign * n * 2.4,
                tz = z + n * 4;
              part(stone, tx, 2.5, tz, 0.58, 5, 0.58);
              for (let k = 0; k < 7; k++) {
                const p = k * 2.4;
                part(
                  k % 2 ? blossom : lilac,
                  tx + Math.cos(p) * 2,
                  4.3 + k * 0.31,
                  tz + Math.sin(p) * 2,
                  2.6,
                  1.55,
                  2.25,
                );
              }
            }
          } else if (kind === 2) {
            for (let k = 0; k < 4; k++) {
              const top = 5 + k * 3;
              part(
                stone,
                a + sign * k * 1.9,
                top / 2,
                z + k * 1.7,
                1.65,
                top,
                1.65,
              );
              part(
                gem,
                a + sign * k * 1.9,
                top + 2.6,
                z + k * 1.7,
                0.85,
                2.35,
                0.85,
              );
              part(brass, a + sign * k * 1.9, top, z + k * 1.7, 2, 0.28, 2);
            }
          } else {
            part(stone, a, 6, z, 1.5, 12, 1.6);
            for (const h of [0.4, 1.2, 7.6, 9, 11.6]) {
              part(brass, a, h, z, 2, 0.18, 2);
              part(stone, a, h + 0.28, z, 1.9, 0.4, 1.9);
            }
            part(flame, a, 4.4, z + 0.82, 0.26, 5.2, 0.06);
            part(gem, a, 13.8, z, 0.55, 1.4, 0.55);
          }
          for (const k of [-1, 1]) {
            const lx = a + sign * 1.9,
              lz = z + 6 * k;
            part(stone, lx, 1.15, lz, 0.28, 2.3, 0.28);
            part(brass, lx, 2.35, lz, 0.8, 0.14, 0.8);
            part(flame, lx, 2.9, lz, 0.48, 1, 0.48);
            part(brass, lx, 3.45, lz, 0.78, 0.15, 0.78);
            const light = lights[lamps++];
            light.position.set(lx, 2.9, lz + 0.3);
          }
        }
        if (kind !== 0) continue;
        part(stone, x, 8.55, z, 16, 1, 1.4);
        part(brass, x, 8, z, 16, 0.14, 1.55);
        part(brass, x, 9.12, z, 16, 0.17, 1.55);
        part(gem, x, 7.9, z + 0.9, 0.65, 1.35, 0.65);
      }
    batches.forEach((b) => (b.instanceMatrix.needsUpdate = true));
  }
  const dust = new T.BufferGeometry();
  const points = Array.from(
    { length: 3000 },
    (_, i) => Math.random() * (i % 3 === 1 ? 12 : 58) - (i % 3 === 1 ? 0 : 29),
  );
  dust.setAttribute("position", new T.Float32BufferAttribute(points, 3));
  const fireflies = new T.Points(
    dust,
    new T.PointsMaterial({
      color: 0xffd58d,
      size: 0.055,
      transparent: true,
      opacity: 0.85,
    }),
  );
  scene.add(fireflies);
  return (x: number, z: number, t: number, camera: T.Camera) => {
    const cx = Math.round(x / 32),
      cz = Math.round(z / 32);
    if (cx !== tileX || cz !== tileZ) populate(cx, cz);
    sky.position.copy(camera.position);
    floor.position.set(
      Math.round(x / 16) * 16 - x,
      0,
      Math.round(z / 16) * 16 - z,
    );
    district.position.set(
      Math.round(x / 32) * 32 - x,
      0,
      Math.round(z / 32) * 32 - z,
    );
    for (const light of lights) {
      const lx = light.position.x + district.position.x,
        lz = light.position.z + district.position.z;
      light.visible = lx * lx + lz * lz < 900;
    }
    fireflies.position.y = Math.sin(t * 0.9) * 0.65;
    return ["暮光之城", "绯樱庭院", "星晶高塔"][zone(cx, cz)];
  };
}
