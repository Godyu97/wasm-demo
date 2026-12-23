"use client";
import * as T from "three";
import {
  BloomEffect,
  EffectComposer,
  EffectPass,
  RenderPass,
  ToneMappingEffect,
  ToneMappingMode,
} from "postprocessing";
import { useEffect, useMemo, useRef } from "react";
import { garage } from "./render/garage";
import { buildScene } from "./render/scene";
import { Lens } from "./render/effects";
import { Artwork } from "./render/art";
import type { Session } from "./session";

type Stage = {
  frame: (camera: T.PerspectiveCamera, dt: number) => void;
  setPaint?: (body: number, lights: number) => void;
  dispose: () => void;
};

type MotoStats = { fps: number; calls: number; triangles: number; dpr: number; tier: number };
declare global {
  interface Window {
    __motoStats?: MotoStats;
  }
}

const MAX_DPR = [0.85, 1, 1.35, 1.75];
const BLUR_SCALE = [0, 0.5, 1, 1];
const BLOOM_INTENSITY = [0.38, 0.46, 0.53, 0.58];
const BLOOM_RADIUS = [0.46, 0.56, 0.66, 0.72];

export default function Viewport({ session, ready }: { session: Session; ready: () => void }) {
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const art = useMemo(() => new Artwork(), []);
  const sessionRef = useRef(session);
  const readyRef = useRef(ready);
  const stageRef = useRef<{ stage: Stage; showroom: boolean; track: number } | null>(null);
  const pipeRef = useRef<{
    gl: T.WebGLRenderer;
    scene: T.Scene;
    lens: Lens;
    started: boolean;
  } | null>(null);

  useEffect(() => {
    sessionRef.current = session;
    readyRef.current = ready;
  });

  const { body, lights } = session.config;
  const track = session.track;
  const showroom = session.showroom;
  const raceTrack = showroom ? -1 : track;

  // Mount WebGLRenderer, Scene, Camera, and EffectComposer once (zero mid-race rebuilds).
  useEffect(() => {
    const canvas = canvasRef.current!;
    const host = canvas.parentElement ?? canvas;
    const gl = new T.WebGLRenderer({
      canvas,
      alpha: false,
      antialias: false,
      powerPreference: "high-performance",
    });
    gl.info.autoReset = false;
    const scene = new T.Scene();
    const camera = new T.PerspectiveCamera(54, 1, 0.08, 2300);
    const lens = new Lens();
    const bloom = new BloomEffect({
      mipmapBlur: true,
      levels: 4,
      radius: 0.66,
      intensity: 0.53,
      luminanceThreshold: 1.05,
      luminanceSmoothing: 0.36,
    });
    const toneMapping = new ToneMappingEffect({ mode: ToneMappingMode.ACES_FILMIC });
    const composer = new EffectComposer(gl, { frameBufferType: T.HalfFloatType, multisampling: 0 });
    composer.addPass(new RenderPass(scene, camera));
    composer.addPass(new EffectPass(camera, lens, bloom, toneMapping));

    const pipe = { gl, scene, lens, started: false };
    pipeRef.current = pipe;

    const size = { w: host.clientWidth || window.innerWidth, h: host.clientHeight || window.innerHeight };
    const perf = {
      elapsed: 0,
      count: 0,
      penalty: 0,
      dpr: Math.min(1.35, window.devicePixelRatio || 1),
      appliedDpr: -1,
      lastCap: -1,
      lastStill: false,
      slow: 0,
      fast: 0,
    };

    const resize = (w: number, h: number) => {
      if (w <= 0 || h <= 0) return;
      size.w = w;
      size.h = h;
      camera.aspect = w / h;
      camera.updateProjectionMatrix();
      composer.setSize(w, h, false);
    };
    gl.setPixelRatio(perf.dpr);
    perf.appliedDpr = perf.dpr;
    resize(size.w, size.h);

    const observer = new ResizeObserver((entries) => {
      const rect = entries[0]?.contentRect;
      if (rect) resize(Math.round(rect.width), Math.round(rect.height));
    });
    observer.observe(host);

    let raf = 0;
    let prev = performance.now();
    const tick = (now: number) => {
      raf = requestAnimationFrame(tick);
      const dt = Math.min((now - prev) / 1000, 0.1);
      prev = now;
      const s = sessionRef.current;
      s.pad.poll(s);
      const active = stageRef.current;
      if (!active || active.showroom !== s.showroom || (!s.showroom && active.track !== s.track)) return;

      const cap = s.config.quality;
      const still = s.showroom || s.mode === "finished";
      const tier = still ? cap : Math.max(0, cap - perf.penalty);
      const maxDpr = MAX_DPR[tier] ?? 1;
      const devDpr = window.devicePixelRatio || 1;
      if (cap !== perf.lastCap || still !== perf.lastStill) {
        perf.lastCap = cap;
        perf.lastStill = still;
        perf.dpr = Math.min(devDpr, maxDpr, perf.penalty && !still ? perf.dpr : Infinity);
      }
      if (perf.dpr !== perf.appliedDpr) {
        perf.appliedDpr = perf.dpr;
        gl.setPixelRatio(perf.dpr);
        composer.setSize(size.w, size.h, false);
      }
      const targetSamples = still && tier > 0 ? 4 : 0;
      if (composer.multisampling !== targetSamples) composer.multisampling = targetSamples;
      lens.blurScale.value = BLUR_SCALE[tier] ?? 1;
      bloom.intensity = BLOOM_INTENSITY[tier] ?? 0.53;
      bloom.mipmapBlurPass.radius = BLOOM_RADIUS[tier] ?? 0.66;
      s.quality(tier);

      if (!s.showroom) camera.clearViewOffset();
      const firstFrame = !pipe.started;
      active.stage.frame(camera, firstFrame ? 0 : dt);
      if (firstFrame) {
        pipe.started = true;
        gl.compile(scene, camera);
        composer.render(0);
        gl.info.reset();
        readyRef.current();
        return;
      }
      composer.render(dt);
      const calls = gl.info.render.calls;
      const triangles = gl.info.render.triangles;
      gl.info.reset();

      perf.elapsed += dt;
      perf.count++;
      if (perf.elapsed >= 1) {
        const fps = perf.count / perf.elapsed;
        window.__motoStats = { fps: Math.round(fps), calls, triangles, dpr: perf.dpr, tier };
        if (s.mode === "racing") {
          perf.slow = fps < 58 ? perf.slow + 1 : 0;
          perf.fast = fps >= 59 ? perf.fast + 1 : 0;
          if (perf.slow >= 2 && perf.dpr <= 0.69 && tier > 0) {
            perf.penalty = cap - tier + 1;
            perf.slow = 0;
          }
          if (perf.fast >= 6 && perf.penalty) {
            perf.penalty--;
            perf.fast = 0;
          }
          perf.dpr = Math.max(
            0.68,
            Math.min(devDpr, maxDpr, perf.dpr + (perf.slow >= 2 ? -0.1 : perf.fast >= 4 ? 0.05 : 0)),
          );
        }
        perf.count = perf.elapsed = 0;
      }
    };
    raf = requestAnimationFrame(tick);

    return () => {
      cancelAnimationFrame(raf);
      observer.disconnect();
      stageRef.current?.stage.dispose();
      stageRef.current = null;
      composer.dispose();
      lens.dispose();
      gl.dispose();
      pipeRef.current = null;
    };
  }, []);

  // Preload track artwork in background while browsing routes in showroom.
  useEffect(() => {
    if (showroom) void art.load(false, track);
  }, [art, showroom, track]);

  // Build garage or track stage only when showroom/route changes (never on paint swap).
  useEffect(() => {
    const pipe = pipeRef.current;
    if (!pipe) return;
    pipe.lens.reset();
    pipe.started = false;
    let cancelled = false;
    art.load(showroom, raceTrack).then(() => {
      if (cancelled || pipeRef.current !== pipe) return;
      const stage: Stage = showroom
        ? garage(pipe.scene, pipe.gl, session, art)
        : buildScene(pipe.scene, pipe.gl, session, pipe.lens, art);
      stageRef.current = { stage, showroom, track: raceTrack };
    });
    return () => {
      cancelled = true;
      stageRef.current?.stage.dispose();
      stageRef.current = null;
    };
  }, [session, showroom, raceTrack, art]);

  // Hot-swap garage bike paint/neon in-place without rebuilding environment or reflectors.
  useEffect(() => {
    if (showroom && stageRef.current?.showroom) stageRef.current.stage.setPaint?.(body, lights);
  }, [showroom, body, lights]);

  return <canvas ref={canvasRef} className="block w-full h-full" />;
}
