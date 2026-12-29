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
import { RaceResolution } from "./render/resolution";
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
  const stageVersion = session.stageVersion;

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
    const resolution = new RaceResolution();
    resolution.configure(sessionRef.current.config.quality, window.devicePixelRatio || 1, sessionRef.current.showroom);
    let elapsed = 0, count = 0;
    let frozen = false;
    let guide = sessionRef.current.profile.guide;
    let dirty = true;

    const invalidate = () => { dirty = true; };
    canvas.addEventListener("webglcontextrestored", invalidate);
    const resize = (w: number, h: number) => {
      if (w <= 0 || h <= 0) return;
      dirty = true;
      size.w = w;
      size.h = h;
      camera.aspect = w / h;
      camera.updateProjectionMatrix();
      composer.setSize(w, h, false);
    };
    gl.setPixelRatio(resolution.dpr);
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
      const interval = (now - prev) / 1000;
      const dt = Math.min(interval, 0.1);
      prev = now;
      const s = sessionRef.current;
      s.pad.poll(s);
      const active = stageRef.current;
      if (!active || active.showroom !== s.showroom || (!s.showroom && active.track !== s.track)) return;

      const still = s.showroom || s.mode === "finished" || s.mode === "online_finished";
      const paused = !still && !s.isWorldLive;
      const changed = resolution.configure(s.config.quality, window.devicePixelRatio || 1, still);
      if (guide !== s.profile.guide) {
        guide = s.profile.guide;
        dirty = true;
      }
      // Keep polling the pad and advancing the rAF clock while paused, but
      // redraw the frozen frame only for a changed view, stage or setting.
      if (paused && frozen && !dirty && !changed && pipe.started && !s.resetView) return;
      if (changed || !pipe.started || frozen !== paused || dirty || (!still && s.resetView)) {
        elapsed = count = 0;
        resolution.resetSamples();
      }
      frozen = paused;
      dirty = false;
      const { tier, dpr } = resolution;
      if (dpr !== gl.getPixelRatio()) {
        gl.setPixelRatio(dpr);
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
        s.notifyStageLoaded();
        return;
      }
      composer.render(dt);
      const calls = gl.info.render.calls;
      const triangles = gl.info.render.triangles;
      gl.info.reset();

      if (paused) return;
      elapsed += interval;
      count++;
      if (elapsed >= 1) {
        const fps = count / elapsed;
        window.__motoStats = { fps: Math.round(fps), calls, triangles, dpr, tier };
        if (s.isWorldLive) resolution.sample(fps);
        count = elapsed = 0;
      }
    };
    raf = requestAnimationFrame(tick);

    return () => {
      cancelAnimationFrame(raf);
      canvas.removeEventListener("webglcontextrestored", invalidate);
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
  }, [session, showroom, raceTrack, stageVersion, art]);

  // Hot-swap garage bike paint/neon in-place without rebuilding environment or reflectors.
  useEffect(() => {
    if (showroom && stageRef.current?.showroom) stageRef.current.stage.setPaint?.(body, lights);
  }, [showroom, body, lights]);

  return <canvas ref={canvasRef} className="block w-full h-full" />;
}
