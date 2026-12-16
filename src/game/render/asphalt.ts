import * as T from "three";
import { random, texture } from "./geometry";

export function asphalt() {
  const rng = random(4523);
  const size = 1024,
    count = size * size;
  const heights = new Float32Array(count);
  const normal = new Uint8Array(count * 4),
    rough = new Uint8Array(count * 4);
  const diffuse = texture(size, size, (ctx) => {
    const image = ctx.createImageData(size, size);
    for (let i = 0; i < count; i++) {
      const x = i % size,
        y = Math.floor(i / size);
      const grain = rng() + rng() + rng() - 1.5;
      const groove =
        Math.sin(x * 5.61) * Math.sin(x * 2.19) * 3 + Math.sin(x * 0.16 + Math.sin(y * 0.01)) * 1.5;
      const tires = Math.cos(((x - size / 2) * Math.PI) / 163) ** 6;
      const wear = 5 * Math.sin(x * 0.019) * Math.sin(y * 0.024) + groove - tires * 6;
      const grit = grain * 32 + (rng() < 0.025 ? 28 : 0);
      const light = 48 + grit + wear;
      heights[i] = grit + groove;
      image.data.set([light - 4, light - 1, light + 9, 255], i * 4);
      rough.fill(Math.min(255, 175 + grit * 1.4 + wear * 2), i * 4, i * 4 + 4);
    }
    ctx.putImageData(image, 0, 0);
    for (let j = 0; j < 1200; j++) {
      ctx.fillStyle = rng() > 0.5 ? "#0b0b1a25" : "#b89c9d22";
      ctx.fillRect(rng() * size, rng() * size, rng() * 2 + 0.25, rng() * 110);
    }
    for (let j = 0; j < 8; j++) {
      let x = rng() * size,
        y = rng() * size;
      ctx.lineWidth = 0.5 + rng() * 2;
      ctx.strokeStyle = "#13121bac";
      ctx.beginPath();
      ctx.moveTo(x, y);
      const angle = rng() * 3;
      for (let k = 0; k < 42; k++) {
        x += Math.cos(angle) * 5 + rng() * 12 - 6;
        y += Math.sin(angle) * 5 + rng() * 10 - 5;
        ctx.lineTo(x, y);
      }
      ctx.stroke();
    }
    // Road paint is in the albedo so its edges mipmap along the racing line.
    ctx.fillStyle = "#ffca52";
    ctx.fillRect(44, 0, 11, size);
    ctx.fillStyle = "#f8efe6";
    ctx.fillRect(size - 55, 0, 11, size);
    for (const x of [351, 673]) {
      ctx.fillRect(x - 6, 25, 12, 177);
      ctx.fillRect(x - 6, 537, 12, 177);
    }
    for (let j = 0; j < 7500; j++) {
      ctx.fillStyle = "#22223146";
      ctx.fillRect(rng() * size, rng() * size, rng() * 2, rng() * 4);
    }
    const shadow = ctx.createLinearGradient(0, 0, size, 0);
    shadow.addColorStop(0, "#0e0c1dcc");
    shadow.addColorStop(0.12, "#110f1900");
    shadow.addColorStop(0.89, "#110f1900");
    shadow.addColorStop(1, "#0e0c1ddd");
    ctx.fillStyle = shadow;
    ctx.fillRect(0, 0, size, size);
  });
  for (let i = 0; i < count; i++) {
    const dx = heights[(i + 1) % count] - heights[i],
      dy = heights[(i + size) % count] - heights[i];
    normal.set([128 + dx, 128 + dy, 246, 255], 4 * i);
  }
  const map = (data: Uint8Array) => {
    const tex = new T.DataTexture(data, size, size);
    tex.needsUpdate = tex.generateMipmaps = true;
    tex.minFilter = T.LinearMipMapLinearFilter;
    tex.magFilter = T.LinearFilter;
    tex.anisotropy = 4;
    return tex;
  };
  const normalMap = map(normal),
    roughnessMap = map(rough);
  for (const t of [normalMap, roughnessMap, diffuse]) {
    t.wrapT = T.RepeatWrapping;
    t.needsUpdate = true;
  }
  diffuse.anisotropy = 8;
  const material = new T.MeshStandardMaterial({
    map: diffuse,
    normalMap,
    roughnessMap,
    normalScale: new T.Vector2(0.48, 0.48),
    roughness: 0.94,
    metalness: 0.11,
  });
  material.onBeforeCompile = (shader) => {
    shader.fragmentShader = shader.fragmentShader.replace(
      "#include <opaque_fragment>",
      `
      vec3 viewDir=inverseTransformDirection(normalize(vViewPosition),viewMatrix);
      float streak = max(0.,dot(normalize(viewDir.xz),normalize(vec2(.31,1.))));
      float reflection=pow(streak,18.)*pow(max(0.,1.-viewDir.y),3.);
      outgoingLight+=vec3(.86,.27,.075)*reflection*pow(1.-roughnessFactor*.7,2.);
      #include <opaque_fragment>`,
    );
  };
  return material;
}
