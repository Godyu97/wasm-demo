import * as T from "three";
import type { Artwork } from "./art";
import { random } from "./geometry";

const sun = new T.Vector3(-0.48, 0.126, -1).normalize();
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

const lighting = [
  // Key, rim, mist, density, intensity, zenith
  [0xffad79, 0x9abbff, 0x925177, 0.005, 2.2, 0],
  [0xff528d, 0x60daff, 0x293963, 0.008, 1.9, 0],
  [0xb6efff, 0xc48fff, 0x344186, 0.005, 1.35, 0],
  [0xffab94, 0x93c5ff, 0xb287a2, 0.0046, 2.35, 0x4d74ba],
  [0xffedc3, 0x80ffed, 0x95c8bd, 0.005, 2.15, 0x398eb0],
  [0xff60b0, 0x67dcff, 0x383576, 0.0038, 2.1, 0x091033],
  [0xffa24e, 0x82bfff, 0xc17a62, 0.0035, 2.65, 0x5b5470],
];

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
  const [keyColor, rimColor, fogColor, density, intensity, zenith] = lighting[id];
  const backdropMap = id === 1 ? null : art.map(world ? "worlds" : id === 0 ? "sunset" : "moon");
  const uniforms = {
    tile: { value: new T.Vector2(((id - 3) % 2) * 0.5, id < 5 ? 0.5 : 0) },
    hazeColor: { value: new T.Color(fogColor) },
    skyColor: { value: new T.Color(zenith) },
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
  scene.environmentIntensity = id === 0 ? 0.65 : 1.15;
  const ocean = new T.Mesh(
    new T.CircleGeometry(1600, 64),
    new T.ShaderMaterial({ uniforms, vertexShader, fragmentShader: noise + (world ? river : sea) }),
  );
  ocean.rotation.x = -Math.PI / 2;
  ocean.renderOrder = 90;
  ocean.visible = id === 0 || world;
  const key = new T.DirectionalLight(keyColor, intensity);
  key.position.copy(sun);
  const rim = new T.DirectionalLight(rimColor, 1.56);
  rim.position.set(0.53, 0.6, 0.35);
  scene.add(dome, ocean, key, rim, new T.HemisphereLight(0xc3d4ff, 0x574063, 1.16));
  // Match distant bridges and trees to the hills below the bright sky.
  const horizonColor = id === 3 ? 0x594d78 : id === 4 ? 0x588b82 : fogColor;
  const fog = new T.FogExp2(horizonColor, density);
  scene.fog = fog;
  return {
    update(camera: T.Camera, time: number) {
      key.intensity = id === 2 && Math.sin(time * 1.76) > 0.996 ? 3 : intensity;
      fog.density = density * Math.exp(-camera.position.y * 0.003);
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
