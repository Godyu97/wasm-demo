import * as T from "three";
import type { Artwork } from "./art";
import { random, texture, TAU } from "./geometry";
import { ATMOSPHERES } from "./horizon";

// A tile covers the full carriageway. R = wear, G = roughness, B = road paint.
// The finer aggregate and its normals repeat independently of the markings.
function roadMask() {
  const rng = random(4523);
  const size = 512;
  const mask = texture(size, size, (ctx) => {
    const image = ctx.createImageData(size, size);
    const grid = Float32Array.from({ length: 64 * 64 }, () => rng());
    function noise(x: number, y: number, period: number) {
      const i = Math.floor(x),
        j = Math.floor(y);
      const at = (a: number, b: number) => grid[(b % period) * 64 + (a % period)];
      const u = T.MathUtils.smoothstep(x - i, 0, 1);
      const v = T.MathUtils.smoothstep(y - j, 0, 1);
      return T.MathUtils.lerp(
        T.MathUtils.lerp(at(i, j), at(i + 1, j), u),
        T.MathUtils.lerp(at(i, j + 1), at(i + 1, j + 1), u),
        v,
      );
    }
    for (let y = 0; y < size; y++) {
      const t = y / size;
      const drift = 0.012 * Math.sin(t * TAU);
      for (let x = 0; x < size; x++) {
        const s = x / size;
        const wet =
          noise(8 * s, 8 * t, 8) * 0.6 +
          noise(16 * s, 16 * t, 16) * 0.28 +
          noise(64 * s, 64 * t, 64) * 0.12;
        const tracks = Math.abs(Math.cos((s * 3 + drift) * TAU));
        const rubber = Math.exp(-((tracks - 0.6) ** 2) * 46);
        const scuff = rng() * 0.16 + 0.035 * Math.sin(x * 1.4) + 0.04 * Math.cos(x * 0.77);
        const edge = T.MathUtils.smoothstep(Math.min(s, 1 - s), 0, 0.12);
        const margin = Math.min(x, size - 1 - x);
        const stripe = Math.abs(margin - 24) <= 2 || (Math.abs(margin - 175) <= 2 && y % 256 < 89);
        const paint = stripe ? Math.min(1, 0.76 + rng() * 0.35) : 0;
        const gloss = T.MathUtils.smoothstep(wet + scuff * 0.32 + rubber * 0.08, 0.36, 0.74);
        const i = (y * size + x) * 4;
        image.data[i] = (0.66 - rubber * 0.21 - gloss * 0.14 + scuff) * (0.43 + edge * 0.57) * 255;
        image.data[i + 1] = 158 - gloss * 116 + scuff * 48 + paint * 24;
        image.data[i + 2] = paint * 255;
        image.data[i + 3] = 255;
      }
    }
    ctx.putImageData(image, 0, 0);
    // Three short shoulder marks give the eye a repeating distance cue.
    // Paint them into the road mask so they inherit the asphalt's shading.
    ctx.lineWidth = 6;
    ctx.strokeStyle = "#a794ed";
    for (const side of [-1, 1]) {
      const edge = side === 1 ? 0 : size;
      for (const y of [134, 154, 174]) {
        ctx.beginPath();
        ctx.moveTo(edge + side * 33, y);
        ctx.lineTo(edge + side * 44, y + 10);
        ctx.stroke();
      }
    }
    ctx.scale(size / 1024, size / 1024);
    ctx.strokeStyle = "#121d0066";
    for (let j = 0; j < 14; j++) {
      let x = rng() * 1024,
        y = rng() * 1024;
      ctx.lineWidth = 0.6 + rng() * 1.9;
      ctx.beginPath();
      ctx.moveTo(x, y);
      const angle = rng() * TAU;
      for (let k = 0; k < 32; k++) {
        x += Math.cos(angle) * 5 + rng() * 12 - 6;
        y += Math.sin(angle) * 5 + rng() * 10 - 5;
        ctx.lineTo(x, y);
      }
      ctx.stroke();
    }
  });
  mask.colorSpace = T.NoColorSpace;
  mask.wrapT = T.RepeatWrapping;
  mask.anisotropy = 8;
  return mask;
}

export function asphalt(id: number, art: Artwork, roadLength: number, roadWidth: number) {
  const atm = ATMOSPHERES[id] ?? ATMOSPHERES[0];
  const sunDir = new T.Vector3(...atm.sunDir).normalize();
  const material = new T.MeshStandardMaterial({
    map: art.map("asphalt", 4, 6),
    normalMap: art.map("asphalt-normal", 4, 6),
    normalScale: new T.Vector2(0.32, 0.32),
    roughnessMap: roadMask(),
    roughness: id === 1 || id === 5 ? 0.78 : id === 3 ? 0.96 : 0.92,
    metalness: id === 2 ? 0.42 : id === 6 ? 0.08 : 0,
  });
  const reflection = { value: 2 };
  const playerS = { value: 0 };
  const bikeLightPos = { value: Array.from({ length: 8 }, () => new T.Vector4(0.5, 0, 0, 0)) };
  const bikeLightAttr = { value: Array.from({ length: 8 }, () => new T.Vector4(0, 0, 0, 0)) };
  material.onBeforeCompile = (shader) => {
    shader.uniforms.tier = reflection;
    shader.uniforms.route = { value: id };
    shader.uniforms.roadLength = { value: roadLength };
    shader.uniforms.roadWidth = { value: roadWidth };
    shader.uniforms.playerS = playerS;
    shader.uniforms.bikeLightPos = bikeLightPos;
    shader.uniforms.bikeLightAttr = bikeLightAttr;
    shader.uniforms.asphaltTint = { value: new T.Vector3(...atm.asphaltTint) };
    shader.uniforms.wetness = { value: atm.wetness };
    shader.uniforms.railLeftColor = { value: new T.Vector3(...atm.railLeft) };
    shader.uniforms.railRightColor = { value: new T.Vector3(...atm.railRight) };
    shader.uniforms.sunDir = { value: sunDir };
    shader.uniforms.sunColor = { value: new T.Vector3(...atm.sunColor) };
    shader.uniforms.sunPower = { value: atm.sunPower };
    shader.fragmentShader =
      `uniform float tier,route,roadLength,roadWidth,playerS,wetness,sunPower;
      uniform vec3 asphaltTint,railLeftColor,railRightColor,sunDir,sunColor;
      uniform vec4 bikeLightPos[8];
      uniform vec4 bikeLightAttr[8];\n` +
      shader.fragmentShader
        .replace(
          "#include <map_fragment>",
          `
          #include <map_fragment>
          vec2 p=vRoughnessMapUv;
          vec3 mask=texture2D(roughnessMap,p).rgb;
          diffuseColor.rgb*=asphaltTint*mask.r;
          vec3 stripe=p.x<.1 ? vec3(1.,.57,.04) : vec3(.85,.86,.94);
          diffuseColor.rgb=mix(diffuseColor.rgb,stripe,mask.b);
          if(route==6.){
            float joint=step(.968,fract(p.y*(roadLength/120.)/18.));
            diffuseColor.rgb=mix(diffuseColor.rgb,vec3(.24,.23,.26),joint*.65);
          }
        `,
        )
        .replace(
          "#include <roughnessmap_fragment>",
          "float roughnessFactor = clamp(roughness * mix(mask.g, mask.g * .68, clamp(wetness - 1., 0., .5)), .06, 1.);",
        )
        .replace(
          "#include <opaque_fragment>",
          `
          vec3 viewDir=inverseTransformDirection(normalize(vViewPosition),viewMatrix);
          float u=p.x+.075*normal.x;
          float gloss=pow(1.-roughnessFactor,2.5)*wetness;
          float fragS=p.y*(roadLength/120.);
          float fragDeltaS=mod(fragS-playerS+roadLength*.5,roadLength)-roadLength*.5;
          float shadowAcc=0.;
          vec3 lightAcc=vec3(0.);
          for(int i=0;i<8;i++){
            vec4 bPos=bikeLightPos[i];
            if(bPos.w<.5) continue;
            if(i>0 && tier<.5) continue;
            float dz=fragDeltaS-bPos.y;
            float dxRaw=(p.x-bPos.x)*roadWidth;
            if(dz<-16. || dz>34. || abs(dxRaw)>7.5) continue;
            float dx=(u-bPos.x)*roadWidth;
            vec4 bAttr=bikeLightAttr[i];
            float hFade=exp(-bPos.z*.45);
            float alive=1.-.65*bAttr.z;
            float ao=exp(-(dxRaw*dxRaw*2.3+dz*dz*.52))*exp(-bPos.z*1.45)*(1.-.45*bAttr.z);
            shadowAcc=max(shadowAcc,ao*.64);
            if(dz>-.4 && dz<34.){
              float fwd=smoothstep(-.3,1.35,dz);
              float fz=max(dz,0.);
              float coneW=.5+fz*.145;
              float lat=dx/coneW;
              float core=exp(-lat*lat*3.8)*exp(-fz*.095);
              float spill=exp(-lat*lat*1.15)*exp(-fz*.052);
              float head=fwd*(core*.98+spill*.34)*bAttr.w*hFade;
              lightAcc+=vec3(1.,.92,.78)*head*(.26+.92*gloss);
            }
            if(dz<.5 && dz>-16.){
              float back=smoothstep(.4,-.7,dz);
              float bz=max(-dz-.55,0.);
              float brakeGain=1.+bAttr.y*1.45;
              float tailDecay=mix(.27,.15,bAttr.y);
              float streakW=.4+bz*.065;
              float tailCore=exp(-(dx*dx)/(streakW*streakW))*exp(-bz*tailDecay);
              float tailSpec=exp(-(dx*dx)*1.95)*exp(-bz*(tailDecay*.68))*gloss;
              float tail=back*(tailCore*.36+tailSpec*1.42)*brakeGain*hFade*alive;
              lightAcc+=vec3(1.,.035,.045)*tail;
            }
            if(bAttr.x>.01 && dz>-9. && dz<2.2){
              float uGlow=exp(-(dx*dx*1.35+(dz+1.05)*(dz+1.05)*.22))*bAttr.x*hFade;
              float trail=smoothstep(.6,-1.2,dz)*exp(-(dx*dx*2.5+max(-dz-.8,0.)*.44))*bAttr.x*hFade;
              vec3 nitroCol=mix(vec3(.04,.88,1.),vec3(1.,.78,.22),smoothstep(.25,.85,uGlow));
              lightAcc+=nitroCol*(uGlow*(.45+1.3*gloss)+trail*(.3+1.15*gloss));
            }
          }
          outgoingLight*=1.-shadowAcc;
          outgoingLight+=lightAcc;
          float breakup=.48+.52*pow(abs(sin(p.y*4.71+normal.x*12.)),3.);
          float shoulderPulse=route==4. ? (.18+.82*pow(.5+.5*cos((fragS-19.)*6.283185/29.),4.)) : breakup;
          vec3 left=railLeftColor*exp(-12.*abs(u-.135));
          vec3 right=railRightColor*exp(-13.*abs(u-.86));
          outgoingLight+=min(1.,tier)*gloss*(left+right)*shoulderPulse*1.65;
          float streak=dot(normalize(viewDir.xz),normalize(-sunDir.xz));
          outgoingLight+=sunColor*pow(max(0.,streak),sunPower)*pow(1.-abs(viewDir.y),3.)*gloss;
          if(route==2.){
            vec3 gridCol=mix(vec3(.02,.18,.34),vec3(.18,.08,.36),step(.5,fract(p.y*.5)));
            outgoingLight+=gridCol*(.14+step(.978,fract(p.y*4.))*.95);
          } else if(route==6.){
            float deckJoint=step(.968,fract(fragS/18.));
            outgoingLight+=vec3(.32,.22,.11)*deckJoint*gloss*.8;
          }
          #include <opaque_fragment>`,
        );
  };
  return { material, reflection, playerS, bikeLightPos, bikeLightAttr };
}
