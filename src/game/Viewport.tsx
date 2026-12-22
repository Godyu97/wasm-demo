"use client";
import { Canvas, useFrame, useThree } from "@react-three/fiber/legacy";
import { PerspectiveCamera } from "@react-three/drei/core/PerspectiveCamera";
import { EffectComposer, ToneMapping, Bloom } from "@react-three/postprocessing";
import { ToneMappingMode } from "postprocessing";
import { PerspectiveCamera as Camera } from "three";
import { useEffect, useMemo, useRef, useState } from "react";
import { garage } from "./render/garage";
import { buildScene } from "./render/scene";
import { Lens } from "./render/effects";
import { Artwork } from "./render/art";
import type { Session } from "./session";

function Track({ session, ready }: { session: Session; ready: () => void }) {
  const scene = useThree((s) => s.scene),
    gl = useThree((s) => s.gl),
    setDpr = useThree((s) => s.setDpr);
  const stage = useRef<ReturnType<typeof buildScene> | null>(null);
  const lens = useMemo(() => new Lens(), []);
  const art = useMemo(() => new Artwork(), []);
  const { body, lights, quality: cap } = session.config,
    track = session.track,
    showroom = session.showroom,
    raceTrack = showroom ? -1 : track;
  const [penalty, setPenalty] = useState(0);
  const still = showroom || session.mode === "finished";
  const tier = still ? cap : Math.max(0, cap - penalty);
  const maxDpr = [0.85, 1, 1.35, 1.75][tier];
  const performanceWindow = useRef({
    elapsed: 0,
    count: 0,
    dpr: Math.min(1.35, window.devicePixelRatio),
    started: false,
    slow: 0,
    fast: 0,
  });
  useEffect(() => {
    const monitor = performanceWindow.current;
    monitor.dpr = Math.min(window.devicePixelRatio, maxDpr, penalty && !still ? monitor.dpr : Infinity);
    setDpr(monitor.dpr);
  }, [maxDpr, penalty, setDpr, still]);
  useEffect(() => {
    const prior = gl.info.autoReset;
    Object.assign(gl.info, { autoReset: false });
    return () => {
      Object.assign(gl.info, { autoReset: prior });
    };
  }, [gl]);
  // Keep the showroom, lighting and reflections alive while browsing routes.
  useEffect(() => {
    if (showroom) void art.load(false, track);
  }, [art, showroom, track]);
  useEffect(() => {
    lens.reset();
    performanceWindow.current.started = false;

    let cancelled = false;
    art.load(showroom, raceTrack).then(() => {
      if (cancelled) return;
      stage.current = showroom
        ? garage(scene, gl, session, art)
        : buildScene(scene, gl, session, lens, art);
    });
    return () => {
      cancelled = true;
      stage.current?.dispose();
      stage.current = null;
    };
  }, [session, gl, scene, lens, showroom, raceTrack, body, lights, art]);
  useFrame(({ camera }, dt) => {
    session.pad.poll(session);
    if (!stage.current || session.showroom !== showroom || session.track !== track) return;
    gl.domElement.setAttribute("data-calls", String(gl.info.render.calls));
    gl.info.reset();
    session.quality(tier);
    if (!showroom) (camera as Camera).clearViewOffset();
    stage.current.frame(camera as Camera, performanceWindow.current.started ? dt : 0);
    const quality = performanceWindow.current;
    if (!quality.started) {
      quality.started = true;
      gl.compile(scene, camera);
      ready();
      return;
    }
    if (session.mode !== "racing") return;
    quality.elapsed += dt;
    quality.count++;
    if (quality.elapsed > 1) {
      const fps = quality.count / quality.elapsed;
      quality.slow = fps < 58 ? quality.slow + 1 : 0;
      quality.fast = fps >= 59 ? quality.fast + 1 : 0;
      if (quality.slow >= 2 && quality.dpr <= 0.69 && tier > 0) {
        setPenalty(cap - tier + 1);
        quality.slow = 0;
      }
      if (quality.fast >= 6 && penalty) {
        setPenalty(penalty - 1);
        quality.fast = 0;
      }
      const next = Math.max(
        0.68,
        Math.min(
          window.devicePixelRatio,
          maxDpr,
          quality.dpr + (quality.slow >= 2 ? -0.1 : quality.fast >= 4 ? 0.05 : 0),
        ),
      );
      if (next !== quality.dpr) {
        quality.dpr = next;
        setDpr(next);
      }
      quality.count = quality.elapsed = 0;
    }
  });
  return (
    <>
      <PerspectiveCamera makeDefault fov={54} near={0.08} far={2300} />
      <EffectComposer multisampling={still && tier > 0 ? 4 : 0}>
        <primitive object={lens} />
        <Bloom
          mipmapBlur
          levels={2 + tier}
          radius={0.66}
          intensity={0.53}
          luminanceThreshold={1.05}
          luminanceSmoothing={0.36}
        />
        <ToneMapping mode={ToneMappingMode.ACES_FILMIC} />
      </EffectComposer>
    </>
  );
}

export default function Viewport({ session, ready }: { session: Session; ready: () => void }) {
  return (
    <Canvas gl={{ alpha: false, antialias: false, powerPreference: "high-performance" }} dpr={[1, 1.35]}>
      <Track session={session} ready={ready} />
    </Canvas>
  );
}
