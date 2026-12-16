"use client";
import { useEffect, useRef, useState } from "react";
import * as T from "three";
import { OrbitControls } from "three/addons/controls/OrbitControls.js";
import {
  Box,
  Volleyball,
  Boxes,
  Orbit,
  RotateCcw,
  SlidersHorizontal,
  Mouse,
  Activity,
} from "lucide-react";
import { loadWasm } from "@/lib/wasm";

function sceneController(
  host: HTMLDivElement,
  wasm: Awaited<ReturnType<typeof loadWasm>>,
  count: (n: number) => void,
  fps: (n: number) => void,
) {
  const renderer = new T.WebGLRenderer({ antialias: true });
  renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
  renderer.shadowMap.enabled = true;
  renderer.shadowMap.type = T.PCFShadowMap;
  host.append(renderer.domElement);
  const scene = new T.Scene();
  scene.background = new T.Color(0xe5f1ee);
  scene.fog = new T.Fog(0xe5f1ee, 18, 42);
  const camera = new T.PerspectiveCamera(43, 1, 0.1, 150);
  camera.position.set(6.8, 6.5, 9);
  const controls = new OrbitControls(camera, renderer.domElement);
  controls.target.set(0, 1.6, 0);
  controls.maxPolarAngle = Math.PI * 0.49;
  controls.minDistance = 4;
  controls.maxDistance = 30;
  controls.enableDamping = true;
  controls.enablePan = false;
  const resize = new ResizeObserver(() => {
    const { clientWidth: w, clientHeight: h } = host;
    if (!w || !h) return;
    camera.aspect = w / h;
    camera.updateProjectionMatrix();
    renderer.setSize(w, h);
  });
  resize.observe(host);
  const sun = new T.DirectionalLight(0xfff8e8, 2.5);
  sun.position.set(-7, 12, 5);
  sun.castShadow = true;
  sun.shadow.mapSize.set(1024, 1024);
  Object.assign(sun.shadow.camera, {
    left: -12,
    right: 12,
    top: 12,
    bottom: -12,
  });
  sun.shadow.normalBias = 0.025;
  scene.add(sun, new T.HemisphereLight(0xffffff, 0xd0e9e8, 1.65));
  const floor = new T.Mesh(
    new T.PlaneGeometry(200, 200),
    new T.MeshStandardMaterial({ color: 0xd4e3e0 }),
  );
  floor.rotation.x = -Math.PI / 2;
  floor.receiveShadow = true;
  const grid = new T.GridHelper(100, 100, 0x9ebfb8, 0xb6cfca);
  grid.position.y = 0.012;
  grid.material.transparent = true;
  grid.material.opacity = 0.68;
  scene.add(floor, grid);
  const cube = new T.BoxGeometry(1, 1, 1);
  const ball = new T.SphereGeometry(0.55, 32, 24);
  const paints = [0x11ae86, 0xffb448, 0x5189f1, 0x885fda, 0xfe7957].map(
    (color) => new T.MeshStandardMaterial({ color, roughness: 0.34 }),
  );
  const meshes: T.Mesh[] = [];
  const world = new wasm.PhysicsWorld();
  function spawn(
    sphere: boolean,
    x = Math.random() * 4 - 2,
    y = 7,
    z = Math.random() * 4 - 2,
  ) {
    const mesh = new T.Mesh(
      sphere ? ball : cube,
      paints[meshes.length % paints.length],
    );
    if (sphere) world.add_sphere(x, y, z, 0.55);
    else world.add_box(x, y, z, 0.5, 0.5, 0.5);
    mesh.position.set(x, y, z);
    mesh.castShadow = mesh.receiveShadow = true;
    scene.add(mesh);
    meshes.push(mesh);
    count(meshes.length);
  }
  function batch() {
    for (let i = 0; i < 20; i++)
      spawn(
        Math.random() < 0.45,
        ((i % 4) - 1.5) * 1.4,
        6 + Math.random() * 2,
        (Math.floor(i / 4) - 2) * 1.4,
      );
  }
  // Stacked boxes give the first impact a visible vertical structure.
  for (let row = 0; row < 4; row++) {
    for (let col = 0; col < 4 - row; col++) {
      spawn(false, (col - (3 - row) / 2) * 1.04, 0.55 + row * 1.05, -1);
    }
  }
  for (let i = 0; i < 6; i++) {
    spawn(true, (i % 3 - 1) * 1.65, 2 + i * 0.4, 0.5 + Math.floor(i / 3) * 1.45);
  }
  let frame = 0,
    last = performance.now(),
    since = last,
    frames = 0,
    accumulator = 0;
  function render(now: number) {
    accumulator += Math.min(0.1, (now - last) / 1000);
    last = now;
    while (accumulator >= 1 / 60) {
      world.step(1 / 60);
      accumulator -= 1 / 60;
    }
    const transforms = world.get_transforms();
    meshes.forEach((mesh, i) => {
      mesh.position.fromArray(transforms, i * 7);
      mesh.quaternion.fromArray(transforms, i * 7 + 3);
    });
    controls.update();
    renderer.render(scene, camera);
    frames++;
    if (now - since >= 500) {
      fps(Math.round((frames * 1000) / (now - since)));
      frames = 0;
      since = now;
    }
    frame = requestAnimationFrame(render);
  }
  frame = requestAnimationFrame(render);
  return {
    spawn,
    batch,
    explode: () => world.apply_explosion(0, -0.6, 0, 16),
    gravity: (y: number) => world.set_gravity(y),
    reset() {
      world.reset();
      meshes.forEach((m) => scene.remove(m));
      meshes.length = 0;
      count(0);
    },
    dispose() {
      cancelAnimationFrame(frame);
      resize.disconnect();
      controls.dispose();
      world.free();
      cube.dispose();
      ball.dispose();
      paints.forEach((p) => p.dispose());
      floor.geometry.dispose();
      floor.material.dispose();
      grid.dispose();
      sun.shadow.dispose();
      scene.clear();
      renderer.dispose();
      renderer.domElement.remove();
    },
  };
}

export default function PhysicsDemo() {
  const host = useRef<HTMLDivElement>(null);
  const api = useRef<ReturnType<typeof sceneController> | null>(null);
  const [gravity, setGravity] = useState(-9.81);
  const [count, setCount] = useState(0);
  const [fps, setFps] = useState(0);
  const [error, setError] = useState("");
  const [ready, setReady] = useState(false);
  useEffect(() => {
    let disposed = false;
    loadWasm()
      .then((wasm) => {
        if (disposed || !host.current) return;
        api.current = sceneController(host.current, wasm, setCount, setFps);
        setReady(true);
      })
      .catch(() => {
        if (!disposed)
          setError("无法初始化场景，请检查 WebGL 2 和 Wasm 支持。");
      });
    return () => {
      disposed = true;
      api.current?.dispose();
      api.current = null;
    };
  }, []);
  return (
    <div className="workspace">
      <section className="panel viewport">
        <div className="absolute inset-0" ref={host} />
        <div className="meter">
          <Box />
          {count} 个刚体 <Activity />
          {fps} FPS
        </div>
        {error && (
          <p className="absolute inset-x-4 top-1/2" role="alert">
            {error}
          </p>
        )}
        <div className="guide">
          <Mouse />
          拖动旋转 · 滚轮缩放
        </div>
      </section>
      <section className="panel settings">
        <h2>
          <SlidersHorizontal />
          场景控制
        </h2>
        <fieldset disabled={!ready}>
          <div className="actions">
            <button onClick={() => api.current?.spawn(false)}>
              <Box />
              生成立方体
            </button>
            <button onClick={() => api.current?.spawn(true)}>
              <Volleyball />
              生成球体
            </button>
            <button aria-label="批量掉落" onClick={() => api.current?.batch()}>
              <Boxes />
              批量掉落 ×20
            </button>
            <button onClick={() => api.current?.explode()}>
              <Orbit />
              中心爆炸
            </button>
          </div>
          <label htmlFor="gravity">
            重力<output>{gravity} m/s²</output>
          </label>
          <input
            id="gravity"
            type="range"
            min="-25"
            max="0"
            step=".01"
            value={gravity}
            style={{ backgroundSize: (gravity + 25) * 4 + "% 100%" }}
            onChange={(e) => {
              setGravity(+e.target.value);
              api.current?.gravity(+e.target.value);
            }}
          />
          <div className="hints">
            <span>强重力</span>
            <span>零重力</span>
          </div>
        </fieldset>
        <button
          disabled={!ready}
          className="primary"
          onClick={() => api.current?.reset()}
        >
          <RotateCcw />
          重置场景
        </button>
      </section>
    </div>
  );
}
