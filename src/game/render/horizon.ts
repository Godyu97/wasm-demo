import * as T from "three";
import type { Artwork } from "./art";
import { random } from "./geometry";

export type AtmosphereProfile = {
  sunDir: [number, number, number];
  rimDir: [number, number, number];
  keyColor: number;
  keyIntensity: number;
  rimColor: number;
  rimIntensity: number;
  hemiSky: number;
  hemiGround: number;
  hemiIntensity: number;
  hazeColor: number;
  fogColor: number;
  fogDensity: number;
  zenith: number;
  envIntensity: number;
  asphaltTint: [number, number, number];
  wetness: number;
  railLeft: [number, number, number];
  railRight: [number, number, number];
  sunColor: [number, number, number];
  sunPower: number;
};

export const ATMOSPHERES: AtmosphereProfile[] = [
  // 0: Pacific Coast — coral dusk sun streak, warm wet asphalt, cyan/coral rail glint
  {
    sunDir: [-0.48, 0.126, -1],
    rimDir: [0.55, 0.56, 0.38],
    keyColor: 0xffad79,
    keyIntensity: 2.25,
    rimColor: 0x9abbff,
    rimIntensity: 1.5,
    hemiSky: 0xd8c5ff,
    hemiGround: 0x5c3b55,
    hemiIntensity: 1.15,
    hazeColor: 0x925177,
    fogColor: 0x925177,
    fogDensity: 0.0048,
    zenith: 0,
    envIntensity: 0.72,
    asphaltTint: [0.74, 0.72, 0.86],
    wetness: 1.0,
    railLeft: [0.01, 0.52, 0.92],
    railRight: [0.95, 0.24, 0.18],
    sunColor: [1.85, 0.46, 0.2],
    sunPower: 28,
  },
  // 1: Neo-Kowloon — rain-slick dark blue-hour puddles, vivid cyan/hot-pink neon
  {
    sunDir: [-0.35, 0.28, -0.88],
    rimDir: [0.62, 0.48, 0.32],
    keyColor: 0xff528d,
    keyIntensity: 1.95,
    rimColor: 0x56dcff,
    rimIntensity: 1.72,
    hemiSky: 0x5272b8,
    hemiGround: 0x1c1632,
    hemiIntensity: 1.02,
    hazeColor: 0x293963,
    fogColor: 0x233058,
    fogDensity: 0.0076,
    zenith: 0,
    envIntensity: 1.18,
    asphaltTint: [0.44, 0.58, 0.92],
    wetness: 1.32,
    railLeft: [0.02, 0.78, 1.0],
    railRight: [1.0, 0.04, 0.34],
    sunColor: [0.22, 0.48, 0.95],
    sunPower: 22,
  },
  // 2: Orbital Spire — metallic titanium deck, cool lunar rim, cyan/violet pulse grid
  {
    sunDir: [-0.54, 0.2, -1],
    rimDir: [0.58, 0.65, 0.25],
    keyColor: 0xbfefff,
    keyIntensity: 1.5,
    rimColor: 0xc68eff,
    rimIntensity: 1.68,
    hemiSky: 0x8fb8ff,
    hemiGround: 0x201e46,
    hemiIntensity: 1.08,
    hazeColor: 0x344186,
    fogColor: 0x2f3b7d,
    fogDensity: 0.0046,
    zenith: 0,
    envIntensity: 1.24,
    asphaltTint: [0.56, 0.68, 0.96],
    wetness: 1.05,
    railLeft: [0.06, 0.72, 1.0],
    railRight: [0.48, 0.22, 1.0],
    sunColor: [0.55, 0.78, 1.4],
    sunPower: 34,
  },
  // 3: Mount Fuji — sakura dawn warm tarmac, soft pink-gold sun sheen, NO neon rail glow
  {
    sunDir: [0.42, 0.18, -0.88],
    rimDir: [-0.48, 0.54, 0.44],
    keyColor: 0xffb89c,
    keyIntensity: 2.45,
    rimColor: 0x96c8ff,
    rimIntensity: 1.42,
    hemiSky: 0xffd8e2,
    hemiGround: 0x5a4654,
    hemiIntensity: 1.25,
    hazeColor: 0xb287a2,
    fogColor: 0x594d78,
    fogDensity: 0.0044,
    zenith: 0x4d74ba,
    envIntensity: 1.12,
    asphaltTint: [0.84, 0.76, 0.78],
    wetness: 0.62,
    railLeft: [0, 0, 0],
    railRight: [0, 0, 0],
    sunColor: [1.55, 0.78, 0.58],
    sunPower: 18,
  },
  // 4: Li River — jade-mist damp stone-asphalt, warm amber lantern pools, NO neon rail glow
  {
    sunDir: [0.28, 0.32, -0.9],
    rimDir: [-0.52, 0.58, 0.36],
    keyColor: 0xffedc3,
    keyIntensity: 2.2,
    rimColor: 0x7ef5de,
    rimIntensity: 1.44,
    hemiSky: 0xbcece2,
    hemiGround: 0x37544c,
    hemiIntensity: 1.22,
    hazeColor: 0x95c8bd,
    fogColor: 0x588b82,
    fogDensity: 0.0048,
    zenith: 0x398eb0,
    envIntensity: 1.1,
    asphaltTint: [0.64, 0.78, 0.73],
    wetness: 0.95,
    railLeft: [0.95, 0.44, 0.08],
    railRight: [0.95, 0.44, 0.08],
    sunColor: [1.1, 0.98, 0.72],
    sunPower: 20,
  },
  // 5: The Bund — mirror-wet night boulevard reflecting hot-pink & electric-cyan skyline glare
  {
    sunDir: [-0.32, 0.24, -0.92],
    rimDir: [0.56, 0.52, 0.38],
    keyColor: 0xff60b0,
    keyIntensity: 2.15,
    rimColor: 0x60ddff,
    rimIntensity: 1.7,
    hemiSky: 0x7682cc,
    hemiGround: 0x22183a,
    hemiIntensity: 1.06,
    hazeColor: 0x383576,
    fogColor: 0x383576,
    fogDensity: 0.0038,
    zenith: 0x091033,
    envIntensity: 1.25,
    asphaltTint: [0.46, 0.54, 0.84],
    wetness: 1.38,
    railLeft: [0.03, 0.78, 1.0],
    railRight: [1.0, 0.08, 0.44],
    sunColor: [0.95, 0.28, 0.65],
    sunPower: 24,
  },
  // 6: Brooklyn Bridge — golden-hour warm asphalt, amber sunset streak, NO neon rail glow
  {
    sunDir: [-0.56, 0.14, -0.82],
    rimDir: [0.48, 0.55, 0.42],
    keyColor: 0xffa24e,
    keyIntensity: 2.65,
    rimColor: 0x82bfff,
    rimIntensity: 1.48,
    hemiSky: 0xffd2a6,
    hemiGround: 0x5c3f34,
    hemiIntensity: 1.22,
    hazeColor: 0xc17a62,
    fogColor: 0xc17a62,
    fogDensity: 0.0034,
    zenith: 0x5b5470,
    envIntensity: 1.16,
    asphaltTint: [0.88, 0.76, 0.64],
    wetness: 0.78,
    railLeft: [0, 0, 0],
    railRight: [0, 0, 0],
    sunColor: [2.05, 0.88, 0.28],
    sunPower: 24,
  },
];

const vertexShader = `
varying vec3 point;
void main(){
  vec4 world = modelMatrix * vec4(position,1.);
  point = world.xyz;
  gl_Position = projectionMatrix * viewMatrix * world;
}`;
const noise = `
uniform sampler2D field;
uniform vec3 sun;
uniform float time;
varying vec3 point;
float n(vec2 p){return texture2D(field,p/256.).r;}
float fbm(vec2 p){
  mat2 m=mat2(1.86,-0.84,0.84,1.86);
  return n(p)*.5+n(m*p)*.25+n(m*m*p)*.14+n(m*m*m*p)*.07+n(m*m*m*m*p)*.04;
}`;

// Align the bright point of the panorama with the key light and ocean glint.
// Preserve the cloud values while shifting warm daylight towards coral dusk.
const sunset = `
uniform sampler2D panorama;
void main(){
  vec3 d=normalize(point-cameraPosition);
  float h=max(0.,d.y);
  float r=distance(sun,d);
  float glow=exp(-r*3.65);
  vec2 uv=vec2(.607+(atan(d.x,-d.z)-atan(sun.x,-sun.z))*.159155,
               .5+asin(h)*.31831);
  vec3 photo=texture2D(panorama,uv).rgb;
  float light=dot(photo,vec3(.56,.33,.11));
  vec3 c=mix(vec3(.032,.024,.16),vec3(.47,.081,.31),smoothstep(.14,.63,light));
  c=mix(c,vec3(1.51,.285,.15),smoothstep(.54,.95,light));
  c+=vec3(.012,.03,.23)*photo.b+vec3(.93,.15,.035)*glow+vec3(1.,.38,.08)*exp(-h*19.);
  c*=1.-.68*smoothstep(.21,.72,h);
  c+=vec3(1.6,.66,.19)*exp(-r*16.)+vec3(6.,5.,2.)*(1.-smoothstep(.051,.0525,r));
  for(int layer=0;layer<3;layer++){
    float k=float(layer);
    float ridge=fbm(normalize(d.xz)*(10.+3.*k)+vec2(25.*k,31.));
    float y=(ridge-.37)*(.42-k*.065)+.032-.017*k;
    y*=smoothstep(.09,.45,r)*.86+.14;
    vec3 mountains=mix(vec3(.44,.095,.21),vec3(.048,.027,.13),k*.49)+glow*vec3(.44,.095,.038);
    c=mix(c,mountains,1.-smoothstep(y-.001,y+.0004,d.y));
  }
  gl_FragColor=vec4(c,1.);
}`;
const city = `
void main(){
  vec3 d=normalize(point-cameraPosition);
  float haze=fbm(d.xz*vec2(4.,9.)/(abs(d.y)+.27)+time*.009);
  vec3 c=mix(vec3(.006,.012,.051),vec3(.08,.105,.34),haze*exp(-abs(d.y)*2.));
  c+=vec3(.47,.026,.12)*pow(1.-abs(d.y),10.);
  gl_FragColor=vec4(c,1.);
}`;
const orbit = `
uniform sampler2D moon;
void main(){
  vec3 d=normalize(point-cameraPosition);
  float h=abs(d.y);
  vec2 p=d.xy+vec2(1.6,-.49)*d.z;
  float dust=fbm(p*4.+fbm(p*14.)*.49);
  float veil=pow(1.-abs(dot(d,normalize(vec3(.34,1.,.2)))),6.);
  vec3 c=vec3(.009,.011,.052)+vec3(.23,.041,.41)*dust*dust*(veil*3.+.3);
  vec2 star=p*410.;
  c+=smoothstep(.975,1.,n(floor(star)+.5))*(1.-smoothstep(.0,.39,length(fract(star)-.5)))*1.35;
  vec3 axis=normalize(vec3(-.54,.195,-1.));
  vec3 right=normalize(cross(axis,vec3(0.,1.,0.)));
  vec2 xy=vec2(dot(d,right),dot(d,cross(right,axis)))/.244;
  float r=length(xy);
  if(dot(d,axis)>0.){
    c+=vec3(.21,.4,1.3)*exp(-abs(r-1.)*8.);
    if(r<1.){
      vec3 normal=vec3(xy,sqrt(1.-r*r));
      vec2 uv=vec2(.5+atan(normal.x,normal.z)*.159155,.5+asin(normal.y)*.31831);
      vec3 albedo=texture2D(moon,uv).rgb;
      float key=max(0.,dot(normal,normalize(vec3(.87,.51,.02))));
      vec3 surface=vec3(.023,.027,.105)+albedo*vec3(.46,.38,.8);
      surface+=albedo*vec3(2.5,3.3,5.)*key;
      surface+=vec3(.32,.65,1.6)*pow(1.-normal.z,3.)*(.22+key);
      c=mix(surface,c,smoothstep(.993,1.,r));
    }
  }
  c+=vec3(.035,.28,.69)*exp(-h*9.);
  gl_FragColor=vec4(c,1.);
}`;
const sea = `
void main(){
  vec3 d=normalize(point-cameraPosition);
  vec2 p=point.xz*vec2(.085,.83);
  float wave=n(p+time*.38)*.54+n(p*2.17-time*.31)*.3+n(p*5.4+time*.6)*.16;
  vec3 c=mix(vec3(.019,.036,.12),vec3(.39,.077,.2),(1.-smoothstep(.0,.19,-d.y+wave*.04)));
  c*=wave+.58;
  float r=length(normalize(d.xz)-normalize(sun.xz));
  float shine=max(0.,1.-r*3.7);
  c+=vec3(1.29,.34,.07)*pow(shine,3.)*(.2+smoothstep(.35,.69,wave)*2.);
  c+=vec3(2.,1.3,.55)*smoothstep(.46,.65,wave)*(1.-smoothstep(.0,.085,r));
  gl_FragColor=vec4(c,1.);
}`;

// One atlas holds the four distant views. Only project the hero landmark
// towards the start straight. Blend into layered ridges around the back so
// the same mountain or tower never follows the rider through a turn.
const panorama = `
uniform sampler2D panorama;
uniform vec2 tile;
uniform vec3 hazeColor;
uniform vec3 skyColor;
vec3 vista(vec3 d){
  float angle=atan(d.x,-d.z)+.22;
  float h=asin(clamp(d.y,-1.,1.));
  vec2 uv=vec2(.5+angle*.49, .218+h*1.34);
  vec3 photo=texture2D(panorama,tile+.5*clamp(uv,.014,.986)).rgb;
  float clouds=fbm(d.xz/(abs(d.y)+.21)*2.5+time*.007);
  vec3 c=mix(hazeColor,skyColor,smoothstep(-.06,.48,d.y+.14*clouds));
  c*=.79+.46*clouds;
  for(int i=0;i<3;i++){
    float k=float(i);
    float a=fbm(normalize(d.xz)*vec2(6.+k*4.,10.)+21.*k);
    float y=(a-.29)*(.46-.08*k)-k*.022;
    vec3 ridge=mix(hazeColor*.67,skyColor*.18,k*.45);
    c=mix(c,ridge,1.-smoothstep(y-.001,y+.002,d.y));
  }
  float w=(1.-smoothstep(.64,1.,abs(angle)))*(1.-smoothstep(.82,.98,uv.y));
  return mix(c,photo*1.24,w);
}`;
const worldSky =
  panorama +
  `
void main(){
  gl_FragColor=vec4(vista(normalize(point-cameraPosition)),1.);
}`;
const river =
  panorama +
  `
void main(){
  vec3 d=normalize(point-cameraPosition);
  vec2 p=point.xz*vec2(.042,.41);
  float ripple=n(p+time*.29)*.65+n(p*2.66-time*.38)*.35;
  d.y=-d.y+(ripple-.5)*.14;
  vec3 c=vista(normalize(d));
  gl_FragColor=vec4(mix(c*(.36+ripple*.53),skyColor*.33,smoothstep(.05,.35,d.y)),1.);
}`;

export function horizon(scene: T.Scene, gl: T.WebGLRenderer, id: number, art: Artwork) {
  const rng = random(951);
  const field = new T.DataTexture(
    Uint8Array.from({ length: 65536 }, () => rng() * 256),
    256,
    256,
    T.RedFormat,
  );
  field.wrapS = field.wrapT = T.RepeatWrapping;
  field.magFilter = T.LinearFilter;
  field.minFilter = T.LinearMipMapLinearFilter;
  field.generateMipmaps = field.needsUpdate = true;
  const world = id >= 3;
  const atm = ATMOSPHERES[id] ?? ATMOSPHERES[0];
  const sun = new T.Vector3(...atm.sunDir).normalize();
  const backdropMap = id === 1 ? null : art.map(world ? "worlds" : id === 0 ? "sunset" : "moon");
  const uniforms = {
    tile: { value: new T.Vector2(((id - 3) % 2) * 0.5, id < 5 ? 0.5 : 0) },
    hazeColor: { value: new T.Color(atm.hazeColor) },
    skyColor: { value: new T.Color(atm.zenith) },
    field: { value: field },
    sun: { value: sun },
    time: { value: 0 },
    [id === 2 ? "moon" : "panorama"]: { value: backdropMap },
  };
  const dome = new T.Mesh(
    new T.SphereGeometry(1850, 48, 24),
    new T.ShaderMaterial({
      uniforms,
      side: T.BackSide,
      depthWrite: false,
      vertexShader,
      fragmentShader: noise + (world ? worldSky : [sunset, city, orbit][id]),
    }),
  );
  dome.renderOrder = 100;
  const backdrop = new T.Scene();
  backdrop.add(dome);
  const gen = new T.PMREMGenerator(gl);
  const reflection = gen.fromScene(backdrop, 0.03, 0.1, 2500, { size: 128 });
  gen.dispose();
  scene.environment = reflection.texture;
  scene.environmentIntensity = atm.envIntensity;
  const ocean = new T.Mesh(
    new T.CircleGeometry(1600, 64),
    new T.ShaderMaterial({ uniforms, vertexShader, fragmentShader: noise + (world ? river : sea) }),
  );
  ocean.rotation.x = -Math.PI / 2;
  ocean.renderOrder = 90;
  ocean.visible = id === 0 || world;
  const key = new T.DirectionalLight(atm.keyColor, atm.keyIntensity);
  key.position.copy(sun);
  const rim = new T.DirectionalLight(atm.rimColor, atm.rimIntensity);
  rim.position.set(...atm.rimDir);
  const hemi = new T.HemisphereLight(atm.hemiSky, atm.hemiGround, atm.hemiIntensity);
  scene.add(dome, ocean, key, rim, hemi);
  const fog = new T.FogExp2(atm.fogColor, atm.fogDensity);
  scene.fog = fog;
  return {
    update(camera: T.Camera, time: number) {
      key.intensity = id === 2 && Math.sin(time * 1.76) > 0.996 ? 3 : atm.keyIntensity;
      fog.density = atm.fogDensity * Math.exp(-camera.position.y * 0.003);
      dome.position.copy(camera.position);
      ocean.position.set(camera.position.x, 0, camera.position.z);
      uniforms.time.value = time;
    },
    dispose() {
      field.dispose();
      backdropMap?.dispose();
      reflection.dispose();
      scene.environment = null;
      scene.fog = null;
    },
  };
}
