"use client";
import { Canvas, useFrame, useThree } from "@react-three/fiber";
import { PerspectiveCamera } from "@react-three/drei/core/PerspectiveCamera";
import { EffectComposer, ToneMapping, Bloom } from "@react-three/postprocessing";
import { ToneMappingMode } from "postprocessing";
import { PerspectiveCamera as Camera } from "three";
import { useEffect, useMemo, useRef } from "react";
import { buildScene } from "./render/scene";
import { Lens } from "./render/effects";
import type { Session } from "./session";

function Track({ session, ready }: { session: Session; ready: () => void }) {
  const scene = useThree((s) => s.scene),
    gl = useThree((s) => s.gl),
    setDpr = useThree((s) => s.setDpr);
  const stage = useRef<ReturnType<typeof buildScene> | null>(null);
  const lens = useMemo(() => new Lens(), []);
  const performanceWindow = useRef({
    elapsed: 0,
    count: 0,
    dpr: Math.min(1.35, window.devicePixelRatio),
    started: false,
  });
  useEffect(() => {
    const frame = requestAnimationFrame(() => {
      stage.current = buildScene(scene, gl, session, lens);
    });
    return () => {
      cancelAnimationFrame(frame);
      stage.current?.dispose();
      stage.current = null;
    };
  }, [session, gl, scene, lens]);
  useFrame(({ camera }, dt) => {
    if (!stage.current) return;
    stage.current.frame(camera as Camera, dt);
    const quality = performanceWindow.current;
    if (!quality.started) {
      quality.started = true;
      ready();
    }
    if (session.mode !== "racing") return;
    quality.elapsed += dt;
    quality.count++;
    if (quality.elapsed > 1.65) {
      const fps = quality.count / quality.elapsed;
      const next = Math.max(
        0.68,
        Math.min(window.devicePixelRatio, 1.35, quality.dpr + (fps < 54 ? -0.12 : fps > 66 ? 0.06 : 0)),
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
      <EffectComposer multisampling={0}>
        <primitive object={lens} />
        <Bloom
          mipmapBlur
          levels={5}
          radius={0.66}
          intensity={0.32}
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
