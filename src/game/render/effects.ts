import * as T from "three";
import { BlendFunction, Effect, EffectAttribute } from "postprocessing";
import { Field as F, HEADER, STRIDE, BOX_START, RIDERS, type RaceView } from "../simulation";
import { texture } from "./geometry";
import { uploadInstances, uploadSpan } from "./uploads";

// Phase 4 Flow Tier visual palette: Tier 0-1 cyan, Tier 2 solar gold, Tier 3 OVERDRIVE magenta.
export const FLOW_EXHAUST_COLORS = ["#0985ff", "#0985ff", "#ffae1a", "#ff24c8"] as const;
export const FLOW_TAIL_COLORS = [0x19aaff, 0x19aaff, 0xffae1a, 0xff24c8] as const;
export const FLOW_FLAME_PALETTE = [
  { outer: [0.01, 1.06, 4.3], tip: [0.19, 0.018, 2.9], flare: [0.05, 0.7, 2.4] },
  { outer: [0.01, 1.06, 4.3], tip: [0.19, 0.018, 2.9], flare: [0.05, 0.7, 2.4] },
  { outer: [4.1, 2.35, 0.18], tip: [2.9, 0.65, 0.05], flare: [2.4, 1.45, 0.12] },
  { outer: [4.3, 0.25, 3.3], tip: [2.4, 0.08, 3.6], flare: [2.6, 0.2, 2.0] },
] as const;
const FLOW_LENS_TINTS = [
  [0.006, 0.19, 0.62],
  [0.006, 0.19, 0.62],
  [0.48, 0.28, 0.03],
  [0.54, 0.06, 0.42],
] as const;

export function flowExhaustColor(tier: number) {
  return FLOW_EXHAUST_COLORS[Math.min(3, Math.max(0, tier))];
}

export class Lens extends Effect {
  speed = new T.Uniform(0);
  nitro = new T.Uniform(0);
  burst = new T.Uniform(0);
  travel = new T.Uniform(0);
  blurScale = new T.Uniform(1);
  focus = new T.Uniform(new T.Vector2(0.5, 0.56));
  rider = new T.Uniform(new T.Vector2(0.5, 0.42));
  impact = new T.Uniform(new T.Vector3(0, 0, 1));
  flowTint = new T.Uniform(new T.Vector3(0.006, 0.19, 0.62));

  setFlowTier(tier: number) {
    const t = FLOW_LENS_TINTS[Math.min(3, Math.max(0, tier))];
    this.flowTint.value.set(t[0], t[1], t[2]);
  }

  reset() {
    this.speed.value = this.nitro.value = this.burst.value = this.travel.value = 0;
    this.focus.value.set(0.5, 0.56);
    this.rider.value.set(0.5, 0.42);
    this.impact.value.set(0, 0, 1);
    this.setFlowTier(0);
  }

  constructor() {
    super(
      "ChaseLens",
      `
      uniform float speed, nitro, burst, blurScale;
      uniform vec2 focus, rider;
      uniform vec3 impact, flowTint;
      void mainImage(const in vec4 inputColor,const in vec2 uv,out vec4 outputColor){
        vec2 edge = uv - .5;
        vec2 ray = uv - focus;
        float dist = dot(edge,edge);
        float rim = smoothstep(.07,.33,dist);
        float clear = smoothstep(.08,.22,length((uv-rider)*vec2(aspect, .81)));
        float flow = smoothstep(.017,.24,dot(ray,ray)) * clear;
        float amount = speed*.031 + nitro*impact.z*.032 + burst*.058;
        vec3 c = inputColor.rgb;
        if (blurScale >= .01 && flow*amount > .001) {
          // A short, tapered shutter increasingly stretches peripheral highlights.
          vec2 trail = ray * amount * flow * .2 * blurScale;
          float jitter = fract(52.982*fract(dot(gl_FragCoord.xy,vec2(.06711,.00584))));
          if (blurScale < .75) {
            c *= .34;
            c += texture2D(inputBuffer,uv-trail*(.5+jitter)).rgb*.38;
            c += texture2D(inputBuffer,uv-trail*(1.8+jitter)).rgb*.28;
          } else {
            c *= .26;
            for(int i=0; i<5; i++){
              c += texture2D(inputBuffer,uv-trail*(float(i)+jitter)).rgb*(.208-.03*float(i));
            }
          }
        }
        c *= 1. - smoothstep(.075,.59,dist)*.59;
        if(nitro > .002 || burst > .002) {
          float side = smoothstep(.22,.52,abs(edge.x));
          float wave = 1.-smoothstep(0.,.125,abs(length(ray)-(.74-.64*burst)));
          c += flowTint * ((.17*rim+.25*side)*nitro + burst*(rim+wave*clear)*.65);
          c *= 1. + vec3(-.055,.036,.15)*nitro*flow;
        }
        if (impact.x > .008) {
          float hit = impact.x * smoothstep(.0,.46,dist+.45*impact.y*edge.x);
          vec2 shift = (edge + vec2(impact.y*.25,0.))*hit*impact.z*.026;
          float split = smoothstep(.0,.4,hit)*impact.z*.78;
          c.r = mix(c.r,texture2D(inputBuffer,uv+shift).r,split);
          c.b = mix(c.b,texture2D(inputBuffer,uv-shift).b,split);
          c += vec3(1.,.085,.018) * hit*hit * (.82 + .58*rim);
        }
        outputColor=vec4(c,inputColor.a);
      }`,
      { attributes: EffectAttribute.CONVOLUTION, blendFunction: BlendFunction.NORMAL },
    );
    this.uniforms.set("speed", this.speed);
    this.uniforms.set("nitro", this.nitro);
    this.uniforms.set("burst", this.burst);
    this.uniforms.set("blurScale", this.blurScale);
    this.uniforms.set("focus", this.focus);
    this.uniforms.set("rider", this.rider);
    this.uniforms.set("impact", this.impact);
    this.uniforms.set("flowTint", this.flowTint);
  }
}

// Long, sparse glints pass the lens at different depths. Distance controls
// their phase, so pausing or braking stops the flow without running a CSS clock.
export function slipstream(lens: Lens) {
  const material = new T.ShaderMaterial({
    uniforms: {
      travel: lens.travel,
      speed: lens.speed,
      nitro: lens.nitro,
      burst: lens.burst,
      focus: lens.focus,
      impact: lens.impact,
    },
    transparent: true,
    depthTest: false,
    depthWrite: false,
    blending: T.AdditiveBlending,
    vertexShader: `
      uniform float travel, speed, nitro, burst;
      uniform vec2 focus;
      uniform vec3 impact;
      varying vec2 line;
      varying vec3 light;
      void main(){
        float id = float(gl_InstanceID);
        float phase = fract(id*.618034);
        float seed = fract(id*.4142136+.17);
        float t = fract(travel*(.027+.027*seed) + phase);
        float angle = id*2.399963 + .24*sin(id*3.71);
        vec2 dir = vec2(cos(angle),sin(angle));
        vec2 side = vec2(-dir.y,dir.x);
        float jet = nitro*impact.z;
        float energy = smoothstep(.25,1.22,speed)*.28 + .65*jet + .74*burst;
        float len = (.026 + energy*.18)*(.3+seed);
        float radius = .235 + .60*t*t + uv.x*len;
        float width = (.0006+.0026*phase*phase)*(.65+jet)*radius;
        vec2 point = focus + dir*radius + side*position.y*width;
        gl_Position = vec4(point*2.-1.,0.,1.);
        line = uv;
        vec3 tint = mix(vec3(.19,.49,1.), vec3(.72,1.,1.),seed);
        float gain = smoothstep(.23,.44,radius)*(.34+abs(dir.x))*(.32+phase);
        light = tint*gain*energy*1.66;
      }`,
    fragmentShader: `
      varying vec2 line;
      varying vec3 light;
      void main(){
        float feather = 1.-abs(line.y*2.-1.);
        float taper = smoothstep(.0,.82,line.x)*(1.-smoothstep(.82,1.,line.x));
        gl_FragColor=vec4(light,taper*feather);
      }`,
  });
  const streaks = new T.InstancedMesh(new T.PlaneGeometry(), material, 132);
  streaks.frustumCulled = false;
  streaks.renderOrder = 200;
  return streaks;
}

const PICKUP_COLORS = [
  new T.Color(0xffffff),
  new T.Color("#10eaff"), // 1: Turbo (cyan)
  new T.Color("#ffac2b"), // 2: Oil (amber)
  new T.Color("#bf71ff"), // 3: EMP (violet)
  new T.Color("#37fc94"), // 4: Repair (emerald)
];

function facetedCoreGeometry() {
  const geo = new T.OctahedronGeometry(0.46, 0).toNonIndexed();
  geo.computeVertexNormals();
  const norm = geo.getAttribute("normal");
  const rgb = new Float32Array(norm.count * 3);
  for (let i = 0; i < norm.count; i++) {
    const shade = 0.56 + 0.44 * (norm.getY(i) * 0.5 + 0.5) + 0.1 * Math.abs(norm.getX(i));
    rgb[i * 3] = rgb[i * 3 + 1] = rgb[i * 3 + 2] = Math.min(1, shade);
  }
  geo.setAttribute("color", new T.BufferAttribute(rgb, 3));
  return geo;
}

export function pickups(sim: RaceView) {
  const root = new T.Group();
  const total = sim.now[5];
  const capacity = Math.max(1, total);
  const coreMat = new T.MeshBasicMaterial({
    color: new T.Color(2, 2, 2),
    vertexColors: true,
  });
  const haloMat = new T.MeshBasicMaterial({
    color: new T.Color(2.2, 2.2, 2.2),
    transparent: true,
    opacity: 0.78,
    blending: T.AdditiveBlending,
    depthWrite: false,
  });
  const core = new T.InstancedMesh(facetedCoreGeometry(), coreMat, capacity);
  const halo = new T.InstancedMesh(new T.TorusGeometry(0.68, 0.045, 8, 28), haloMat, capacity);
  core.frustumCulled = halo.frustumCulled = false;
  core.count = halo.count = 0;
  core.setColorAt(0, PICKUP_COLORS[1]);
  halo.setColorAt(0, PICKUP_COLORS[1]);
  root.add(core, halo);
  const anchors = Array.from({ length: total }, (_, i) => {
    const n = BOX_START + i * 4;
    return sim.road.bankedPoint(sim.trackId, sim.now[n], sim.now[n + 1], 0);
  });
  const dummy = new T.Object3D();
  const oilMat = new T.MeshStandardMaterial({ roughness: 0.07, metalness: 0.62, color: 0x100e19 });
  const oil = new T.InstancedMesh(new T.CircleGeometry(1, 16).rotateX(-Math.PI / 2), oilMat, RIDERS);
  const slick = new T.Object3D();
  slick.scale.set(1.63, 1, 2.24);
  oil.frustumCulled = false;
  root.add(oil);
  return {
    root,
    update(time: number) {
      const current = sim.now,
        s = sim.value(F.Distance, sim.viewSlot);
      let count = 0;
      for (let i = 0; i < total; i++) {
        const n = BOX_START + 4 * i,
          d = sim.road.delta(s, current[n]);
        if (d >= 175 || d <= -2 || current[n + 3] !== 0) continue;
        const anchor = anchors[i];
        const y = anchor.y + 1.24 + Math.sin(time * 3 + i) * 0.14;
        const pulse = 1 + Math.sin(time * 4 + i) * 0.08;
        const kind = current[n + 2];
        const col = PICKUP_COLORS[kind] ?? PICKUP_COLORS[1];
        dummy.position.set(anchor.x, y, anchor.z);
        dummy.rotation.set(0.18, -time * 2.6 + i, 0.12);
        dummy.scale.set(0.84 * pulse, 1.32 * pulse, 0.84 * pulse);
        dummy.updateMatrix();
        core.setMatrixAt(count, dummy.matrix);
        core.setColorAt(count, col);
        dummy.rotation.set(Math.PI * 0.36 + Math.sin(time * 2 + i) * 0.24, time * 2.2 + i, 0);
        dummy.scale.setScalar(pulse);
        dummy.updateMatrix();
        halo.setMatrixAt(count, dummy.matrix);
        halo.setColorAt(count, col);
        count++;
      }
      core.count = halo.count = count;
      uploadInstances(core);
      uploadInstances(halo);
      oil.count = 0;
      for (let i = 0; i < RIDERS; i++) {
        const n = BOX_START + total * 4 + i * 3;
        if (current[n + 2] <= 0) continue;
        sim.road.bankedPoint(sim.trackId, current[n], current[n + 1], 0.038, slick.position);
        slick.rotation.set(
          sim.road.sample(current[n], 5),
          sim.road.yaw(current[n]),
          sim.road.bank(sim.trackId, current[n]),
          "YXZ",
        );
        slick.updateMatrix();
        oil.setMatrixAt(oil.count++, slick.matrix);
      }
      uploadInstances(oil);
    },
  };
}

// A single dynamic strip buffer for both exhausts and the weapon arcs.
export function ribbons() {
  const count = RIDERS * 3,
    steps = 16;
  const geo = new T.BufferGeometry(),
    xyz = new T.BufferAttribute(new Float32Array(count * steps * 6), 3),
    rgb = new T.BufferAttribute(new Float32Array(count * steps * 6), 3);
  const indices: number[] = [];
  for (let j = 0; j < count; j++)
    for (let i = 1; i < steps; i++) {
      const v = (j * steps + i) * 2;
      indices.push(v - 2, v - 1, v, v, v - 1, v + 1);
    }
  geo.setAttribute("position", xyz);
  geo.setAttribute("color", rgb);
  const uv = new T.BufferAttribute(new Float32Array(count * steps * 4), 2);
  for (let i = 0; i < uv.count; i++) uv.setXY(i, i % 2, 0.5);
  geo.setAttribute("uv", uv);
  geo.setIndex(indices);
  const mesh = new T.Mesh(
    geo,
    new T.MeshBasicMaterial({
      vertexColors: true,
      map: texture(64, 2, (ctx) => {
        const glow = ctx.createLinearGradient(0, 0, 64, 0);
        glow.addColorStop(0, "#ffffff00");
        glow.addColorStop(0.34, "#ffffff32");
        glow.addColorStop(0.5, "#fff");
        glow.addColorStop(0.66, "#ffffff32");
        glow.addColorStop(1, "#ffffff00");
        ctx.fillStyle = glow;
        ctx.fillRect(0, 0, 64, 2);
      }),
      blending: T.AdditiveBlending,
      depthWrite: false,
      transparent: true,
      side: T.DoubleSide,
      forceSinglePass: true,
    }),
  );
  mesh.frustumCulled = false;
  const offset = new T.Vector3();
  const ages = new Float32Array(count);
  const previous = Array.from({ length: count }, () => new T.Vector3());
  const delta = new T.Vector3();
  const shade = new T.Color();
  const widthAxis = new T.Vector3();
  let firstDirty = count, endDirty = 0;
  function feed(
    j: number,
    target: T.Object3D,
    x: number,
    y: number,
    z: number,
    width: number,
    color: string,
    on: boolean,
    dt: number,
    anchor?: T.Vector3,
  ) {
    const start = j * steps * 6;
    if (dt <= 0 || (!on && !ages[j])) return;
    firstDirty = Math.min(firstDirty, j);
    endDirty = Math.max(endDirty, j + 1);
    if (anchor) {
      // A swing stays relative to the rider, unlike the exhaust wake.
      delta.subVectors(anchor, previous[j]);
      previous[j].copy(anchor);
      if (ages[j])
        for (let k = start; k < start + steps * 6; k += 3) {
          xyz.array[k] += delta.x;
          xyz.array[k + 1] += delta.y;
          xyz.array[k + 2] += delta.z;
        }
    }
    offset.set(x, y, z);
    target.localToWorld(offset);
    const fresh = !ages[j];
    ages[j] = on ? 1 : Math.max(0, ages[j] - dt * 6);
    if (!ages[j]) {
      rgb.array.fill(0, start, start + steps * 6);
      return;
    }
    if (anchor) widthAxis.set(0, 1, 0);
    else widthAxis.setFromMatrixColumn(target.matrixWorld, 0).normalize();
    if (!fresh) xyz.array.copyWithin(start + 6, start, start + 6 * (steps - 1));
    for (let k = 0; k < (fresh ? steps : 1); k++) {
      for (let i = 0; i < 2; i++) {
        const half = width * (i - 0.5);
        xyz.setXYZ(
          (j * steps + k) * 2 + i,
          offset.x + widthAxis.x * half,
          offset.y + widthAxis.y * half,
          offset.z + widthAxis.z * half,
        );
      }
    }
    shade.set(color);
    for (let k = 0; k < steps; k++) {
      const index = (j * steps + k) * 2;
      const d = Math.hypot(
        xyz.getX(index) - offset.x,
        xyz.getY(index) - offset.y,
        xyz.getZ(index) - offset.z,
      );
      const strength = anchor ? 3 * (1 - k / steps) : 1.24 * Math.max(0, 1 - d / 4.6);
      const a = Math.max(0, 1 - d / 6) * strength * ages[j];
      for (const i of [index, index + 1]) rgb.setXYZ(i, shade.r * a, shade.g * a, shade.b * a);
      if (d > 8) for (const i of [index, index + 1]) xyz.setXYZ(i, offset.x, offset.y, offset.z);
    }
  }
  return {
    mesh,
    feed,
    reset() {
      ages.fill(0);
      rgb.array.fill(0);
      xyz.array.fill(0);
      firstDirty = 0;
      endDirty = count;
    },
    flush() {
      if (endDirty <= firstDirty) return;
      const first = firstDirty * steps * 2;
      const vertices = (endDirty - firstDirty) * steps * 2;
      uploadSpan(xyz, first, vertices);
      uploadSpan(rgb, first, vertices);
      firstDirty = count;
      endDirty = 0;
    },
  };
}

// Pooled GPU-fading skid-mark quad buffer (1 draw call, zero textures).
export function skidMarks() {
  const capacity = 512;
  const geo = new T.BufferGeometry();
  const pos = new T.BufferAttribute(new Float32Array(capacity * 4 * 3), 3);
  const col = new T.BufferAttribute(new Float32Array(capacity * 4 * 4), 4);
  const birth = new T.BufferAttribute(new Float32Array(capacity * 4).fill(-99), 1);
  const uv = new T.BufferAttribute(new Float32Array(capacity * 4 * 2), 2);
  pos.setUsage(T.DynamicDrawUsage);
  col.setUsage(T.DynamicDrawUsage);
  birth.setUsage(T.DynamicDrawUsage);
  const indices = new Uint16Array(capacity * 6);
  for (let i = 0; i < capacity; i++) {
    const v = i * 4;
    indices[i * 6] = v;
    indices[i * 6 + 1] = v + 1;
    indices[i * 6 + 2] = v + 2;
    indices[i * 6 + 3] = v + 2;
    indices[i * 6 + 4] = v + 1;
    indices[i * 6 + 5] = v + 3;
    uv.setXY(v, 0, 0);
    uv.setXY(v + 1, 1, 0);
    uv.setXY(v + 2, 0, 1);
    uv.setXY(v + 3, 1, 1);
  }
  geo.setAttribute("position", pos);
  geo.setAttribute("aColor", col);
  geo.setAttribute("aBirth", birth);
  geo.setAttribute("uv", uv);
  geo.setIndex(new T.BufferAttribute(indices, 1));

  const uTime = { value: 0 };
  const mat = new T.ShaderMaterial({
    uniforms: { uTime },
    transparent: true,
    depthWrite: false,
    side: T.DoubleSide,
    polygonOffset: true,
    polygonOffsetFactor: -2,
    polygonOffsetUnits: -2,
    vertexShader: `
      attribute vec4 aColor;
      attribute float aBirth;
      uniform float uTime;
      varying vec4 vCol;
      varying float vEdge;
      void main() {
        float age = uTime - aBirth;
        float fade = clamp(1.0 - age / 9.0, 0.0, 1.0);
        vCol = vec4(aColor.rgb, aColor.a * fade * fade);
        vEdge = abs(uv.x * 2.0 - 1.0);
        gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
      }`,
    fragmentShader: `
      varying vec4 vCol;
      varying float vEdge;
      void main() {
        float feather = 1.0 - smoothstep(0.62, 1.0, vEdge);
        float a = vCol.a * feather;
        if (a < 0.01) discard;
        gl_FragColor = vec4(vCol.rgb, a);
      }`,
  });
  const mesh = new T.Mesh(geo, mat);
  mesh.frustumCulled = false;
  mesh.renderOrder = 5;

  const prev = Array.from({ length: RIDERS }, () => new T.Vector3());
  const prevRight = Array.from({ length: RIDERS }, () => new T.Vector3(1, 0, 0));
  const cur = new T.Vector3();
  const curRight = new T.Vector3();
  const active = new Uint8Array(RIDERS);
  let cursor = 0;

  return {
    mesh,
    reset() {
      active.fill(0);
      birth.array.fill(-99);
      birth.clearUpdateRanges();
      uploadSpan(birth, 0, birth.count);
      cursor = 0;
    },
    update(sim: RaceView, visible: { root: T.Object3D }[], time: number) {
      uTime.value = time;
      const s = sim.now;
      const start = cursor;
      for (let i = 0; i < visible.length; i++) {
        if (!visible[i].root.visible) {
          active[i] = 0;
          continue;
        }
        const base = HEADER + i * STRIDE;
        const speed = s[base + F.Speed];
        const slip = s[base + F.Slip];
        const crash = s[base + F.Crash];
        const finish = s[base + F.Finish];
        const dist = sim.value(F.Distance, i);
        const offset = sim.value(F.Offset, i);
        const flight = Math.max(0, sim.value(F.Y, i) - sim.road.sample(dist, 1));
        const braking = !crash && s[base + F.Pitch] < -0.04;
        const skidding = !finish && flight < 0.08 && speed > 8 && (slip > 0.35 || braking);
        if (!skidding) {
          active[i] = 0;
          continue;
        }
        const rearS = dist - 0.72;
        sim.road.bankedPoint(sim.trackId, rearS, offset, 0.032, cur);
        const b = sim.road.bank(sim.trackId, rearS);
        const cb = Math.cos(b),
          sb = Math.sin(b);
        const tx = sim.road.sample(rearS, 3),
          tz = sim.road.sample(rearS, 4);
        curRight.set(-tz * cb, sb, tx * cb);

        if (!active[i]) {
          prev[i].copy(cur);
          prevRight[i].copy(curRight);
          active[i] = 1;
          continue;
        }
        const segSq = prev[i].distanceToSquared(cur);
        if (segSq < 0.06) continue;
        if (segSq > 36) {
          prev[i].copy(cur);
          prevRight[i].copy(curRight);
          continue;
        }

        const slot = cursor++ % capacity;
        const v0 = slot * 4;
        const halfW = 0.13 + Math.min(0.11, slip * 0.14);
        const p = prev[i],
          pr = prevRight[i];
        pos.setXYZ(v0, p.x - pr.x * halfW, p.y - pr.y * halfW, p.z - pr.z * halfW);
        pos.setXYZ(v0 + 1, p.x + pr.x * halfW, p.y + pr.y * halfW, p.z + pr.z * halfW);
        pos.setXYZ(v0 + 2, cur.x - curRight.x * halfW, cur.y - curRight.y * halfW, cur.z - curRight.z * halfW);
        pos.setXYZ(v0 + 3, cur.x + curRight.x * halfW, cur.y + curRight.y * halfW, cur.z + curRight.z * halfW);

        // Dark charred rubber with subtle glowing amber-orange drift-burn edge tint when slip > 0.55.
        const heat = T.MathUtils.smoothstep(slip, 0.55, 0.85);
        const alpha = T.MathUtils.clamp(0.42 + slip * 0.45 + (braking ? 0.2 : 0), 0.35, 0.82);
        const r = 0.035 + heat * 0.62;
        const g = 0.032 + heat * 0.2;
        const bl = 0.042 - heat * 0.02;
        for (let k = 0; k < 4; k++) {
          col.setXYZW(v0 + k, r, g, bl, alpha);
          birth.setX(v0 + k, time);
        }
        prev[i].copy(cur);
        prevRight[i].copy(curRight);
      }
      if (cursor !== start) {
        const first = (start % capacity) * 4;
        const vertices = (cursor - start) * 4;
        uploadSpan(pos, first, vertices);
        uploadSpan(col, first, vertices);
        uploadSpan(birth, first, vertices);
      }
    },
  };
}
