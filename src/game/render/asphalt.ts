import * as T from "three";
import { random, texture } from "./geometry";

export function asphalt(id: number) {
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
      const wet = Math.min(
        1,
        Math.max(
          0,
          0.6 +
            Math.sin(x * 0.017 + Math.cos(y * 0.023)) * Math.cos(y * 0.012 + x * 0.004) +
            grain * 0.12,
        ),
      );
      rough.set([0, 150 - wet * 125, 50 + wet * 160, 255], i * 4);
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
    roughness: 0.8,
    metalnessMap: roughnessMap,
    transparent: id === 2,
    opacity: id === 2 ? 0.86 : 1,
    metalness: 0.85,
  });
  const reflection = { value: 2 };
  const lights = new T.DataTexture(new Uint8Array(128 * 32 * 4), 32, 128);
  lights.magFilter = lights.minFilter = T.LinearFilter;
  const origin = { value: 0 };
  material.onBeforeCompile = (shader) => {
    shader.uniforms.tier = reflection;
    shader.uniforms.roadLights = { value: lights };
    shader.uniforms.origin = origin;
    shader.fragmentShader =
      "uniform float tier,origin;uniform sampler2D roadLights;\n" +
      shader.fragmentShader.replace(
        "#include <opaque_fragment>",
        `
      vec3 viewDir=inverseTransformDirection(normalize(vViewPosition),viewMatrix);
      float streak = max(0.,dot(normalize(viewDir.xz),normalize(vec2(.31,1.))));
      float reflection=pow(streak,18.)*pow(max(0.,1.-viewDir.y),3.);
      vec2 p=vMapUv;float u=p.x+.05*normal.x;
      float glow=pow(1.-roughnessFactor,3.)*(.24+.76*pow(abs(sin(p.y*1.85)),4.));
      float along=mod(p.y-origin,120.)/3.;
      if(tier>1.5&&along>0.&&along<1.){
        vec3 lightField=texture2D(roadLights,vec2(u,along)).rgb;
        outgoingLight*=1.-lightField.g;
        outgoingLight+=vec3(lightField.r,0.,lightField.b)*glow*1.7;
      }
      outgoingLight+=min(1.,tier)*glow*(vec3(.01,.64,.97)*exp(-8.*abs(u-.18))+vec3(.93,.02,.24)*exp(-9.*abs(u-.85)))+vec3(.38,.03,.2)*reflection;
      ${id === 2 ? "outgoingLight+=vec3(.02,.2,.35)*(.35+step(.96,fract(p.y*4.)));" : ""}
      #include <opaque_fragment>`,
      );
  };
  return { material, lights, reflection, origin };
}
