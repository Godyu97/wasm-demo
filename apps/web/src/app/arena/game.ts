"use client";
import * as T from "three";
import type { Arena } from "@/generated/lab/rust_wasm";
import { heroine, swarm } from "./actors";
import { landscape } from "./world";

export type Mode = "ready" | "playing" | "paused" | "dead";
export type Stats = {
  district: string;
  hp: number;
  kills: number;
  combo: number;
  fps: number;
  ms: number;
  live: number;
  cool: number[];
  mode: Mode;
  hurt: boolean;
};
export function play(
  host: HTMLDivElement,
  World: typeof Arena,
  notify: (stats: Stats) => void,
) {
  const renderer = new T.WebGLRenderer({
    antialias: true,
    powerPreference: "high-performance",
  });
  const canvas = renderer.domElement;
  host.append(canvas);
  const scene = new T.Scene(),
    camera = new T.PerspectiveCamera(56, 1, 0.1, 300);
  const resize = new ResizeObserver(() => {
    const w = host.clientWidth,
      h = host.clientHeight;
    if (!w || !h) return;
    renderer.setPixelRatio(Math.min(1.6, devicePixelRatio));
    renderer.setSize(w, h);
    camera.aspect = w / h;
    camera.updateProjectionMatrix();
  });
  resize.observe(host);
  let game = new World(),
    limit = 50;
  game.population(limit);
  const city = landscape(scene),
    hero = heroine(scene),
    crowd = swarm(scene);
  const ring = new T.Mesh(
    new T.RingGeometry(0.97, 1, 128),
    new T.MeshBasicMaterial({
      color: 0xffae48,
      side: T.DoubleSide,
      transparent: true,
      blending: T.AdditiveBlending,
      depthWrite: false,
    }),
  );
  ring.rotation.x = -Math.PI / 2;
  ring.position.y = 0.15;
  ring.visible = false;
  scene.add(ring);
  const glyphPoints: T.Vector3[] = [];
  for (let i = 0; i < 48; i++) {
    const a = (i * Math.PI) / 24;
    const point = (r: number, offset = 0) =>
      new T.Vector3(Math.cos(a + offset) * r, 0, Math.sin(a + offset) * r);
    glyphPoints.push(
      point(1),
      point(0.98, i % 4 === 0 ? 0.38 : 0.07),
      point(0.94),
      point(i % 4 === 0 ? 0.76 : 0.88),
    );
    if (i % 8 === 0)
      glyphPoints.push(point(0.83), point(0.83, (Math.PI * 2) / 3));
  }
  const glyph = new T.LineSegments(
    new T.BufferGeometry().setFromPoints(glyphPoints),
    new T.LineBasicMaterial({
      transparent: true,
      depthWrite: false,
      blending: T.AdditiveBlending,
    }),
  );
  glyph.position.y = 0.06;
  scene.add(glyph);
  const lines = new T.BufferGeometry();
  const pos = new T.BufferAttribute(new Float32Array(1200 * 8 * 6), 3);
  lines.setAttribute("position", pos);
  const rays = new T.LineSegments(
    lines,
    new T.LineBasicMaterial({
      color: 0xffce73,
      blending: T.AdditiveBlending,
      transparent: true,
    }),
  );
  rays.frustumCulled = false;
  scene.add(rays);
  let mode: Mode = "ready",
    angle = 0,
    pitch = 0.24,
    face = 0,
    t = 0,
    anim = 0,
    held = 0,
    queue = 0;
  let joyX = 0,
    joyZ = 0;
  const keys = new Set<string>();
  function clear() {
    keys.clear();
    held = queue = joyX = joyZ = 0;
  }
  function begin() {
    if (mode === "ready") mode = "playing";
  }
  function pause() {
    clear();
    since = performance.now();
    elapsed = frames = 0;
    if (mode === "playing" || mode === "ready") mode = "paused";
    else if (mode === "paused") mode = "playing";
  }
  function skill(mask: number, down: boolean) {
    if (mode === "paused" || mode === "dead") return;
    if (down) {
      begin();
      held |= mask;
      queue |= mask;
    } else held &= ~mask;
  }
  const bindings: Record<string, number> = {
    KeyJ: 1,
    Space: 2,
    ShiftLeft: 2,
    KeyE: 4,
    KeyQ: 8,
  };
  const listeners = new AbortController(),
    opts = { signal: listeners.signal };
  window.addEventListener(
    "keydown",
    (e) => {
      if (
        e.target instanceof HTMLSelectElement ||
        e.metaKey ||
        e.ctrlKey ||
        e.altKey
      )
        return;
      if (e.code === "Escape" && !e.repeat) {
        pause();
        return;
      }
      if (
        !bindings[e.code] &&
        !["KeyW", "KeyA", "KeyS", "KeyD", "ArrowLeft", "ArrowRight"].includes(
          e.code,
        )
      )
        return;
      e.preventDefault();
      if (e.repeat || mode === "paused" || mode === "dead") return;
      begin();
      keys.add(e.code);
      if (bindings[e.code]) skill(bindings[e.code], true);
    },
    opts,
  );
  window.addEventListener(
    "keyup",
    (e) => {
      keys.delete(e.code);
      if (bindings[e.code]) skill(bindings[e.code], false);
    },
    opts,
  );
  window.addEventListener(
    "blur",
    () => {
      if (mode === "playing") pause();
      clear();
    },
    opts,
  );
  let px = 0,
    py = 0;
  canvas.oncontextmenu = (e) => e.preventDefault();
  canvas.onpointerdown = (e) => {
    canvas.setPointerCapture(e.pointerId);
    px = e.clientX;
    py = e.clientY;
    if (e.button === 0 && e.pointerType === "mouse") skill(1, true);
  };
  canvas.onpointermove = (e) => {
    if (!canvas.hasPointerCapture(e.pointerId)) return;
    angle -= (e.clientX - px) * 0.006;
    pitch = T.MathUtils.clamp(pitch + (e.clientY - py) * 0.003, 0.06, 0.86);
    px = e.clientX;
    py = e.clientY;
  };
  canvas.onlostpointercapture = () => skill(1, false);
  let sound: AudioContext | undefined;
  function tone(freq: number) {
    if (!sound) return;
    const osc = sound.createOscillator(),
      gain = sound.createGain(),
      now = sound.currentTime;
    osc.type = "triangle";
    osc.frequency.setValueAtTime(freq, now);
    osc.frequency.exponentialRampToValueAtTime(freq * 0.14, now + 0.18);
    gain.gain.setValueAtTime(0.16, now);
    gain.gain.exponentialRampToValueAtTime(0.001, now + 0.21);
    osc.connect(gain).connect(sound.destination);
    osc.start();
    osc.stop(now + 0.22);
  }
  let last = performance.now(),
    since = last,
    frames = 0,
    elapsed = 0,
    fps = 0,
    ms = 0,
    update = 0,
    previousHp = 100;
  let wave = 0,
    radius = 0,
    shake = 0,
    damage = 0;
  function frame(now: number) {
    const dt = Math.min(0.075, Math.max(0, (now - last) / 1000));
    last = now;
    anim = requestAnimationFrame(frame);
    if ((mode === "paused" || mode === "dead") && update === -1) return;
    const active = mode === "playing";
    if (mode !== "paused") t += dt;
    const axis = (a: string, b: string) =>
      Number(keys.has(a)) - Number(keys.has(b));
    angle += axis("ArrowLeft", "ArrowRight") * dt * 2.9;
    const x = axis("KeyD", "KeyA") + joyX,
      z = axis("KeyS", "KeyW") + joyZ;
    const sin = Math.sin(angle),
      cos = Math.cos(angle),
      dx = x * cos + z * sin,
      dz = z * cos - x * sin;
    const start = performance.now();
    const state = game.tick(active ? dt : 0, dx, dz, held | queue, angle);
    elapsed += performance.now() - start;
    frames++;
    queue = 0;
    if (now - since >= 500) {
      fps = Math.round((frames * 1000) / (now - since));
      ms = elapsed / frames;
      since = now;
      frames = elapsed = 0;
    }
    if (state[2] <= 0) {
      mode = "dead";
      clear();
    }
    damage = Math.max(0, damage - dt);
    shake = Math.max(0, shake - dt);
    if (state[2] < previousHp) {
      damage = 0.25;
      shake = 0.13;
    }
    previousHp = state[2];
    const fired = state[5];
    if (fired) {
      tone(fired & 8 ? 125 : fired & 4 ? 205 : 560);
      if (fired & 14) {
        radius = fired & 8 ? 34 : fired & 4 ? 15 : 5;
        wave = 1;
        shake = radius > 10 ? 0.25 : 0.1;
        ring.material.color.setHex(radius === 34 ? 0xff296a : 0xffb350);
      }
    }
    glyph.visible = wave > 0;
    if (wave > 0) {
      glyph.material.color.copy(ring.material.color);
      glyph.material.opacity = wave;
      glyph.rotation.y = t * 2;
      glyph.scale.setScalar((radius > 20 ? 5 : 3) * (1.2 - wave * 0.5));
      wave = Math.max(0, wave - dt * 1.8);
      ring.visible = true;
      ring.scale.setScalar(radius * (1 - wave * wave));
      ring.material.opacity = wave;
    } else ring.visible = false;
    let v = 0,
      live = 0,
      nearest = Infinity;
    const moving = Math.hypot(dx, dz) > 0.01;
    if (moving) face = Math.atan2(-dx, -dz);
    else if (!active) face = angle;
    for (let i = 12; i < state.length; i += 4) {
      if (state[i + 3] === 0) live++;
      const hit = state[i + 2];
      if (hit <= 0) continue;
      const a = state[i],
        b = state[i + 1],
        d = a * a + b * b;
      if (d < nearest && !moving) {
        nearest = d;
        face = Math.atan2(-a, -b);
      }
      if (state[8] > 0.015) {
        for (let j = 0; j < 3; j++) {
          pos.setXYZ(v++, 0, 1.35 + j * 0.025, 0);
          pos.setXYZ(v++, a, 1.1, b);
        }
      }
      for (let j = 0; j < 5; j++) {
        const ang = i + j * 1.257,
          r = 1.2 - hit * 9;
        pos.setXYZ(
          v++,
          a + Math.sin(ang) * r,
          1 + r * (j % 3),
          b + Math.cos(ang) * r,
        );
        pos.setXYZ(
          v++,
          a + Math.sin(ang) * (r + 0.35),
          1 + (r + 0.35) * (j % 3),
          b + Math.cos(ang) * (r + 0.35),
        );
      }
    }
    lines.setDrawRange(0, v);
    pos.needsUpdate = true;
    const dist = camera.aspect < 1 ? 7.5 : 5.4;
    const horiz = dist * Math.cos(pitch);
    camera.position.set(
      sin * horiz,
      1.25 + dist * Math.sin(pitch) + 0.48,
      cos * horiz,
    );
    // Clip objects that would stand between the camera and the caster.
    const near = Math.min(dist - 1.82, camera.position.y * 1.15);
    if (camera.near !== near) {
      camera.near = near;
      camera.updateProjectionMatrix();
    }
    camera.lookAt(0, 1.25, 0);
    camera.rotateX(0.09);
    camera.position.x += (Math.random() - 0.5) * shake;
    const district = city(state[0], state[1], t, camera);
    hero(t, face, moving, state[8]);
    crowd(state, t, camera);
    renderer.render(scene, camera);

    const stopped = mode === "paused" || mode === "dead";
    if (now >= update || stopped) {
      notify({
        district,
        hp: Math.ceil(state[2]),
        kills: state[3],
        combo: state[4],
        fps,
        ms,
        live,
        cool: Array.from(state.slice(8, 12)),
        mode,
        hurt: damage > 0,
      });
      update = stopped ? -1 : now + 65;
    }
  }
  anim = requestAnimationFrame(frame);
  return {
    skill,
    pause,
    audio() {
      if (sound) {
        void sound.close();
        sound = undefined;
        return false;
      }
      sound = new AudioContext();
      return true;
    },
    move(x: number, z: number) {
      begin();
      joyX = x;
      joyZ = z;
    },
    density(n: number) {
      limit = n;
      game.population(n);
    },
    restart() {
      game.free();
      game = new World();
      game.population(limit);
      mode = "ready";
      face = angle = wave = damage = shake = 0;
      pitch = 0.24;
      clear();
    },
    dispose() {
      cancelAnimationFrame(anim);
      resize.disconnect();
      listeners.abort();
      void sound?.close();
      game.free();
      const resources = new Set<{ dispose(): void }>();
      scene.traverse((o) => {
        if (o instanceof T.InstancedMesh) resources.add(o);
        if (
          o instanceof T.Mesh ||
          o instanceof T.Sprite ||
          o instanceof T.Points ||
          o instanceof T.LineSegments
        ) {
          resources.add(o.geometry);
          resources.add(o.material);
          if (o.material.map) resources.add(o.material.map);
        }
      });
      resources.forEach((o) => o.dispose());
      renderer.dispose();
      canvas.remove();
    },
  };
}
