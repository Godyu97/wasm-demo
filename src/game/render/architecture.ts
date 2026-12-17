import * as T from "three";
import type { Artwork } from "./art";
import { Parts, TAU, texture } from "./geometry";

export function skylineTower(art: Artwork) {
  const facade = new T.MeshBasicMaterial({
    map: art.map("facades"),
    color: new T.Color(1.15, 1.3, 1.7),
  });
  // Choose one of four facades from the building's *position*. Instance IDs
  // are reassigned as towers are culled. Floors stay the same height.
  facade.onBeforeCompile = (shader) => {
    shader.vertexShader = shader.vertexShader.replace(
      "#include <uv_vertex>",
      `
      #include <uv_vertex>
      vec3 anchor=instanceMatrix[3].xyz;
      float column=mod(floor(anchor.x+anchor.z),4.);
      #ifdef SPIRE
        vMapUv.x=column*.25+uv.x;
      #else
        vMapUv.x=(column+normal.x+mix(.012,.988,uv.x))*.25;
      #endif
      vMapUv.y=uv.y*length(instanceMatrix[1].xyz)/60.+fract(anchor.y);
    `,
    );
  };
  return new T.Mesh(new T.BoxGeometry(), facade);
}

// Both meshes use the same unit-height coordinates and instance transform.
export function orbitalSpire(tower: ReturnType<typeof skylineTower>) {
  tower.material.defines = { ...tower.material.defines, SPIRE: 1 };
  tower.material.color.setRGB(0.52, 0.89, 1.2);
  const mast = new T.Group();
  const crown = new Parts();
  crown.rod([0, 0.5, 0], [0, 0.548, 0], 0.318, 0x2e385d, 0.119, 8);
  crown.rod([0, 0.538, 0], [0, 0.67, 0], 0.037, 0x404770, 0.011, 6);
  crown.rod([0, 0.66, 0], [0, 0.667, 0], 0.04, 0xff431a);
  for (const y of [0.27, 0.42, 0.497]) {
    const r = 0.35 + (0.5 - y) * 0.32;
    crown.rod([0, y - 0.014, 0], [0, y, 0], r, 0x272b46, r, 8);
    crown.rod([0, y, 0], [0, y + 0.003, 0], r, 0x35bfff, r, 8);
  }
  mast.add(
    new T.Mesh(new T.CylinderGeometry(0.3, 0.58, 1, 8), tower.material),
    crown.mesh(new T.MeshBasicMaterial({ vertexColors: true, color: new T.Color(1.9, 1.7, 2.1) })),
  );
  return mast;
}

export function sponsorBoard(id: number) {
  const face = texture(768, 256, (ctx) => {
    const color = ["#ff5b45", "#ff2880", "#32e7ff"][id];
    ctx.fillStyle = "#090c19";
    ctx.fillRect(0, 0, 768, 256);
    ctx.fillStyle = color;
    ctx.fillRect(0, 241, 768, 10);
    ctx.save();
    ctx.transform(1, 0, -0.34, 1, 64, 0);
    for (let j = 0; j < 3; j++) ctx.fillRect(30 + j * 53, 41, 36, 160);
    ctx.fillStyle = "#eef7ff";
    ctx.font = "900 117px Arial, sans-serif";
    ctx.fillText(["VOLT R7", "NOVA", "ORBITAL"][id], 210, 143, 462);
    ctx.font = "bold 30px monospace";
    ctx.fillStyle = color;
    ctx.fillText(
      ["P A C I F I C   /   0 1", "K O W L O O N   /   0 2", "S P I R E   /   0 3"][id],
      220,
      194,
    );
    ctx.restore();
    ctx.fillStyle = "#080c143b";
    for (let y = 0; y < 256; y += 4) ctx.fillRect(0, y, 768, 1);
  });
  const board = new T.Group();
  const frame = new Parts()
    .box([0, 0, -0.18], [12.25, 4.24, 0.35], 0x252639)
    .box([0, -5.7, -0.2], [0.7, 8, 0.4], 0x313349);
  board.add(
    frame.mesh(new T.MeshLambertMaterial({ vertexColors: true })),
    new T.Mesh(
      new T.PlaneGeometry(12, 4),
      new T.MeshBasicMaterial({ map: face, color: new T.Color(1.8, 1.8, 1.8) }),
    ),
  );
  return board;
}

export function flightRing() {
  const ring = new T.Group();
  const shell = new Parts().add(new T.TorusGeometry(13.7, 0.57, 8, 96), 0x262d54);
  const leds = new Parts().add(new T.TorusGeometry(13, 0.102, 6, 96), 0x67eaff);
  for (let j = 0; j < 48; j++) {
    const a = (j * TAU) / 48;
    const block = j % 6 === 0;
    const r = block ? 14.6 : 13.7;
    if (block)
      shell.box([13.9 * Math.sin(a), 13.9 * Math.cos(a), 0], [1.24, 2, 1.6], 0x48517a, [0, 0, -a]);
    leds.box(
      [r * Math.sin(a), r * Math.cos(a), 0.82],
      [block ? 1 : 1.35, block ? 0.28 : 0.09, 0.05],
      block ? 0xff5c26 : 0x4ca6ff,
      [0, 0, -a],
    );
  }
  ring.add(
    shell.mesh(new T.MeshStandardMaterial({ vertexColors: true, metalness: 0.56, roughness: 0.35 })),
    leds.mesh(new T.MeshBasicMaterial({ vertexColors: true, color: new T.Color(3, 2.4, 3.2) })),
  );
  return ring;
}
