import * as T from "three";
import { random, texture, TAU } from "./geometry";

// A two-over, two-under weave. Each strand catches a narrow highlight.
export function twill() {
  const map = texture(128, 128, (c) => {
    c.fillStyle = "#616374";
    c.fillRect(0, 0, 128, 128);
    for (let y = 0; y < 128; y += 8) {
      for (let x = 0; x < 128; x += 8) {
        const warp = (x + y) % 32 < 16;
        const lobe = c.createLinearGradient(x, y, x + (warp ? 8 : 0), y + (warp ? 0 : 8));
        lobe.addColorStop(0, "#676978");
        lobe.addColorStop(0.48, warp ? "#eceffc" : "#9a9dac");
        lobe.addColorStop(1, "#727482");
        c.fillStyle = lobe;
        c.fillRect(x, y, 8, 8);
      }
    }
  });
  map.wrapS = map.wrapT = T.RepeatWrapping;
  map.repeat.set(5, 5);
  return map;
}

// Side panels use metre-space UVs. Mirror only the type on the far side so
// both the speed stripes and the lettering read correctly at any garage angle.
export function graphics(color: string, neon: string) {
  const gold = color === "#ff9c29";
  const map = texture(1024, 1536, (c) => {
    for (const side of [1, -1]) {
      c.save();
      c.translate(0, side === 1 ? 0 : 768);
      c.fillStyle = color;
      c.fillRect(0, 0, 1024, 768);
      const stripe = (fill: string, width: number, x: number, y: number, u: number, v: number) => {
        c.strokeStyle = fill;
        c.lineWidth = width;
        c.beginPath();
        c.moveTo(x, y);
        c.lineTo(u, v);
        c.stroke();
      };
      const black = "#0c1019";
      if (gold) {
        const foil = c.createLinearGradient(235, 0, 720, 640);
        ["#986526", "#ffd075", "#ff9c29", "#ffc24e", "#80522b"].forEach((v, i) => foil.addColorStop(i / 4, v));
        c.fillStyle = foil;
        c.fillRect(0, 0, 1024, 768);
        c.fillStyle = "#20192038";
        for (let y = 0; y < 16; y++) {
          for (let x = 0; x < 22; x++) c.fillRect(55*x + 27*(y%2), y*38, 26, 37);
        }
      }
      stripe(black, 119, -30, 245, 358, 32);
      stripe("#eef4f8", 12, -30, 317, 343, 112);
      stripe(black, 35, 212, 752, 377, 420);
      stripe(black, 17, 285, 732, 447, 410);
      stripe(black, 205, 273, 612, 1048, 205);
      stripe("#f6f7fa", 23, 414, 398, 1052, 62);
      stripe(black, 17, 646, 250, 1012, 57);
      stripe(black, 5, 178, 108, 344, 18);
      stripe("#fff", 6, 392, 582, 1024, 248);
      for (let j = 0; j < 8; j++) {
        stripe(black, 6, 119 + j * 14, 207 - j * 8, 130 + j * 14, 184 - j * 8);
        stripe(neon, 6, 852 + j * 12, 237 - j * 6, 860 + j * 12, 213 - j * 6);
      }
      stripe(neon, 9, 375, 472, 1027, 130);
      for (let i = 0; i < 7; i++) stripe(color, 8, 445 + i * 17, 501 - 9 * i, 463 + i * 17, 466 - 9 * i);
      c.save();
      c.translate(348, 404);
      c.scale(side, 1);
      c.textAlign = "center";
      c.fillStyle = "#eef5ff";
      c.font = "italic 900 18px Arial, sans-serif";
      c.fillText(gold ? "NEON CUP" : "MR SPORT", 0, 0);
      c.restore();
      c.save();
      c.translate(464, 279);
      c.rotate(-0.18);
      c.scale(side * 0.92, 1);
      c.fillStyle = black;
      c.textAlign = "center";
      c.font = "italic 1000 228px Arial, sans-serif";
      c.fillText("07", 0, 79);
      c.restore();
      c.save();
      c.translate(710, 358);
      c.rotate(-0.48);
      c.scale(side, 1);
      c.textAlign = "center";
      c.fillStyle = "#f5faff";
      c.font = "italic 900 60px Arial, sans-serif";
      c.fillText("VOLT", 0, 15);
      c.font = "bold 16px monospace";
      c.fillStyle = neon;
      c.fillText("R 7    R A C I N G", 0, 40);
      c.restore();
      c.restore();
    }
  });
  return new T.MeshPhysicalMaterial({
    map,
    roughness: gold ? 0.21 : 0.29,
    metalness: gold ? 0.66 : 0.21,
    clearcoat: 0.92,
    clearcoatRoughness: 0.15,
  });
}

export function tread() {
  const rng = random(77);
  const map = texture(2048, 512, (c) => {
    const base = c.createLinearGradient(0, 0, 0, 512);
    for (const [stop, color] of [
      [0, "#14151b"],
      [0.18, "#24242a"],
      [0.5, "#303037"],
      [0.82, "#24242a"],
      [1, "#14151b"],
    ] as const)
      base.addColorStop(stop, color);
    c.fillStyle = base;
    c.fillRect(0, 0, 2048, 512);
    for (let i = 0; i < 16000; i++) {
      c.fillStyle = rng() > 0.5 ? "#00000030" : "#ffffff12";
      c.fillRect(2048 * rng(), 512 * rng(), rng() * 3, 1.3);
    }
    for (const side of [-1, 1]) {
      c.save();
      if (side === -1) {
        c.translate(2048, 512);
        c.rotate(Math.PI);
      }
      c.fillStyle = "#474850";
      for (const y of [429, 433, 502]) c.fillRect(0, y, 2048, 2);
      for (let i = 0; i < 4; i++) {
        c.fillStyle = "#d6d5c5";
        c.font = "italic 900 41px Arial, sans-serif";
        c.fillText("VOLT", 24 + i * 512, 481);
        c.fillStyle = "#f3bf31";
        c.fillRect(154 + i * 512, 463, 50, 9);
        c.fillStyle = "#929397";
        c.font = "bold 26px monospace";
        c.fillText("MR  /  RACING", 231 + i * 512, 478);
      }
      for (let j = -1; j < 32; j++) {
        const x = j * 64;
        c.beginPath();
        c.moveTo(x, 272);
        c.bezierCurveTo(x + 14, 334, x + 51, 315, x + 68, 403);
        c.lineWidth = 11;
        c.strokeStyle = "#494a52";
        c.stroke();
        c.lineWidth = 8;
        c.strokeStyle = "#0c0e13";
        c.stroke();
      }
      c.restore();
    }
  });
  return new T.MeshStandardMaterial({ map, bumpMap: map, bumpScale: 0.044, roughness: 0.64 });
}

export function brakeDisc() {
  const rng = random(71);
  const map = texture(512, 512, (c) => {
    c.translate(256, 256);
    c.fillStyle = "#989ba5";
    c.fillRect(-256, -256, 512, 512);
    for (let i = 0; i < 250; i++) {
      c.strokeStyle = rng() < 0.5 ? "#fbffff55" : "#25273355";
      c.beginPath();
      c.arc(0, 0, 156 + rng() * 100, 0, TAU);
      c.stroke();
    }
    c.globalCompositeOperation = "destination-out";
    for (let i = 0; i < 36; i++) {
      c.rotate(TAU / 36);
      for (let j = 0; j < 3; j++) {
        c.beginPath();
        c.arc(191 + j * 24, j * 12, 7.5, 0, TAU);
        c.fill();
      }
    }
  });
  return new T.MeshStandardMaterial({
    map,
    alphaTest: 0.48,
    side: T.DoubleSide,
    roughness: 0.32,
    metalness: 0.74,
  });
}

// Face the ribbon across the exhaust axis in view space. This keeps the
// white core and translucent sheath visible even when a bike leans hard.
export function exhaustFlame() {
  return new T.ShaderMaterial({
    uniforms: {
      uOuter: { value: new T.Vector3(0.01, 1.06, 4.3) },
      uTip: { value: new T.Vector3(0.19, 0.018, 2.9) },
      uFlare: { value: new T.Vector3(0.05, 0.7, 2.4) },
    },
    transparent: true,
    depthWrite: false,
    blending: T.AdditiveBlending,
    side: T.DoubleSide,
    forceSinglePass: true,
    vertexShader: `
      varying vec2 plume;
      varying float pulse;
      void main(){
        mat4 jet=modelViewMatrix;
        #ifdef USE_INSTANCING
          jet=jet*instanceMatrix;
        #endif
        vec4 nozzle=jet[3];
        vec4 tip=nozzle+jet[2];
        vec2 axis=tip.xy*nozzle.z-nozzle.xy*tip.z;
        vec2 across=normalize(vec2(-axis.y,axis.x)+vec2(.00001,0.));
        vec4 eye=mix(nozzle,tip,uv.y);
        eye.xy+=across*position.x*(.49+.21*uv.y);
        gl_Position=projectionMatrix*eye;
        plume=uv;
        pulse=length(jet[2].xyz)*18.;
      }`,
    fragmentShader: `
      uniform vec3 uOuter, uTip, uFlare;
      varying vec2 plume;
      varying float pulse;
      void main(){
        float t=plume.y;
        float x=plume.x*2.-1.;
        float wobble=sin(43.*t+pulse)*.024+sin(93.*t-pulse)*.013;
        float d=abs(x+wobble*t);
        float flare=1.-smoothstep(.0,.32,t);
        float diamonds=.75+.25*cos(t*34.-pulse*.24);
        float core=1.-smoothstep(.045,.29*diamonds+.07,d/(1.05-.76*t));
        float halo=exp(-d*d*6.);
        vec3 c=mix(uOuter,uTip,smoothstep(.09,.72,t))*halo;
        c+=vec3(2.2,3.6,4.)*core*(flare+.72*diamonds*(1.-t));
        c+=uFlare*flare*exp(-3.*d*d);
        float nozzle=1.-smoothstep(.24,.86,d/(.5+.62*smoothstep(0.,.2,t)));
        gl_FragColor=vec4(c,nozzle*(1.-smoothstep(.045,1.,t))*smoothstep(0.,.046,t));
      }`,
  });
}
