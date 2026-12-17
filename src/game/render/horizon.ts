import * as T from "three";
import { random } from "./geometry";

const sun = new T.Vector3(-0.31, 0.105, -1).normalize();
const vertexShader = `
varying vec3 point;
void main(){
  vec4 world = modelMatrix * vec4(position,1.);
  point = world.xyz;
  gl_Position = projectionMatrix * viewMatrix * world;
}`;
// Mipmapped lattice noise leaves thin, continuous cloud edges at the horizon.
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
const sky = `
void main(){
  vec3 d=normalize(point-cameraPosition);
  float h=max(0.,d.y);
  float r=distance(sun,d);
  float glow=exp(-r*3.65);
  vec3 c=mix(vec3(1.58,.285,.093),vec3(.39,.085,.245),smoothstep(.0,.22,h));
  c=mix(c,vec3(.045,.085,.28),smoothstep(.145,.443,h));
  c=mix(c,vec3(.009,.019,.087),smoothstep(.52,.95,h));
  c+=vec3(1.4,.55,.075)*glow+vec3(.79,.36,.072)*exp(-h*21.);
  vec2 p=d.xz/(h+.075)*vec2(1.85,4.3)+vec2(time*.014,6.4);
  float clouds=fbm(p+fbm(p*.6)*1.9);
  float cover=smoothstep(.45,.61,clouds)*smoothstep(.02,.19,h);
  vec3 body=mix(vec3(.79,.16,.145),vec3(.075,.048,.17),smoothstep(.05,.49,h));
  vec3 rim=vec3(2.,.57,.19)*(.4+1.4*glow);
  c=mix(c,mix(rim,body,smoothstep(.465,.62,clouds)),cover*.91);
  float haze=fbm(d.xz/(h+.04)*vec2(2.,11.)+time*.007);
  c+=vec3(1.,.41,.21)*smoothstep(.52,.71,haze)*(.15+glow)*.76;
  c+=vec3(3.,1.7,.35)*exp(-r*19.);
  c+=vec3(9.,8.,4.)*(1.-smoothstep(.059,.0605,r));
  // The silhouettes are evaluated on the unit circle so the skyline closes.
  for(int layer=0;layer<3;layer++){
    float k=float(layer);
    float ridge=fbm(normalize(d.xz)*(10.+3.*k)+vec2(25.*k,31.));
    float y=(ridge-.37)*(.42-k*.065)+.032-.017*k;
    y*=smoothstep(.09,.45,r)*.86+.14;
    vec3 mountains=mix(vec3(.54,.17,.18),vec3(.10,.049,.14),k*.46)+glow*vec3(.65,.29,.095);
    c=mix(c,mountains,1.-smoothstep(y-.001,y+.0004,d.y));
  }
  gl_FragColor=vec4(c,1.);
}`;
const sea = `
void main(){
  vec3 d=normalize(point-cameraPosition);
  vec2 p=point.xz*vec2(.085,.83);
  float wave=n(p+time*.38)*.54+n(p*2.17-time*.31)*.3+n(p*5.4+time*.6)*.16;
  vec3 c=mix(vec3(.034,.046,.15),vec3(.58,.166,.225),(1.-smoothstep(.0,.19,-d.y+wave*.04)));
  c*=wave+.58;
  float r=length(normalize(d.xz)-normalize(sun.xz));
  float shine=max(0.,1.-r*3.7);
  c+=vec3(2.,.52,.06)*pow(shine,3.)*(.2+smoothstep(.35,.69,wave)*2.);
  c+=vec3(3.,1.8,.55)*smoothstep(.46,.65,wave)*(1.-smoothstep(.0,.09,r));
  gl_FragColor=vec4(c,1.);
}`;

export function horizon(scene: T.Scene, gl: T.WebGLRenderer, id: number) {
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
  const uniforms = { field: { value: field }, sun: { value: sun }, time: { value: 0 } };
  const skyColor =
    id === 2
      ? "min(vec3(.95),vec3(.07,.09,.24)+vec3(.25,.08,.41)*clouds+vec3(.15,.65,.91)*pow(1.-abs(d.y),12.)+step(.996,n(d.xz*680.)))"
      : id
        ? "min(vec3(.5),c*vec3(.045,.09,.32))"
        : "min(vec3(1.),c*vec3(.71,.17,1.6)+vec3(.01,.02,.068))";
  const dome = new T.Mesh(
    new T.SphereGeometry(1850, 48, 24),
    new T.ShaderMaterial({
      uniforms,
      side: T.BackSide,
      depthWrite: false,
      vertexShader,
      fragmentShader: noise + sky.replace("vec4(c,1.)", "vec4(" + skyColor + ",1.)"),
    }),
  );
  dome.renderOrder = 100;
  const backdrop = new T.Scene();
  backdrop.add(dome);
  const gen = new T.PMREMGenerator(gl);
  const reflection = gen.fromScene(backdrop, 0.03, 0.1, 2500, { size: 128 });
  gen.dispose();
  scene.environment = reflection.texture;
  scene.environmentIntensity = 0.57;
  const ocean = new T.Mesh(
    new T.CircleGeometry(1600, 64),
    new T.ShaderMaterial({
      uniforms,
      vertexShader,
      fragmentShader: noise + sea.replace("vec4(c,1.)", "vec4(min(vec3(1.),c*vec3(.55,.16,1.4)),1.)"),
    }),
  );
  ocean.rotation.x = -Math.PI / 2;
  ocean.renderOrder = 90;
  const key = new T.DirectionalLight(0xfb81b0, 1.75);
  key.position.set(-0.58, 0.48, -0.76);
  const rim = new T.DirectionalLight(0xa5bfff, 1.38);
  rim.position.set(0.53, 0.6, 0.35);
  scene.add(dome, ocean, key, rim, new T.HemisphereLight(0xffded5, 0x865580, 1.12));
  scene.fog = new T.FogExp2(id ? 0x192348 : 0x653869, 0.005);
  return {
    update(camera: T.Camera, time: number) {
      ocean.visible = id === 0;
      key.intensity = id === 2 && Math.sin(time * 1.76) > 0.996 ? 7 : 1.75;
      if (scene.fog instanceof T.FogExp2)
        scene.fog.density = 0.005 * Math.exp(-camera.position.y * 0.003);
      dome.position.copy(camera.position);
      ocean.position.set(camera.position.x, 0, camera.position.z);
      uniforms.time.value = time;
    },
    dispose() {
      field.dispose();
      reflection.dispose();
      scene.environment = null;
    },
  };
}
