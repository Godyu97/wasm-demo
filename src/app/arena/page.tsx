"use client";
import { useRef, useEffect, useState } from "react";
import Link from "next/link";
import {
  ChevronLeft,
  Gem,
  Pause,
  Play,
  RotateCcw,
  Volume2,
  VolumeX,
  Wind,
  Orbit,
  Sun,
  Zap,
  Skull,
} from "lucide-react";
import { loadWasm } from "@/lib/wasm";
import type { play, Stats } from "./game";
import s from "./arena.module.css";

const skills = [
  { icon: Zap, title: "连锁", key: "J" },
  { icon: Wind, title: "闪现", key: "空格" },
  { icon: Orbit, title: "星环", key: "E" },
  { icon: Sun, title: "日蚀", key: "Q" },
];
export default function ArenaPage() {
  const host = useRef<HTMLDivElement>(null),
    controller = useRef<ReturnType<typeof play> | null>(null);
  const [stats, setStats] = useState<Stats>();
  const [audio, setAudio] = useState(false),
    [failed, setFailed] = useState(false);
  const [limit, setLimit] = useState(50);
  useEffect(() => {
    let gone = false;
    Promise.all([loadWasm(), import("./game")])
      .then(([wasm, game]) => {
        if (!gone && host.current) {
          setFailed(false);
          setAudio(false);
          setLimit(50);
          controller.current = game.play(host.current, wasm.Arena, setStats);
        }
      })
      .catch((error) => {
        console.error(error);
        if (!gone) setFailed(true);
      });
    return () => {
      gone = true;
      controller.current?.dispose();
      controller.current = null;
    };
  }, []);
  const paused = stats?.mode === "paused",
    dead = stats?.mode === "dead";
  function steer(e: React.PointerEvent<HTMLDivElement>) {
    const pad = e.currentTarget;
    if (!pad.hasPointerCapture(e.pointerId)) return;
    const rect = pad.getBoundingClientRect(),
      x = e.clientX - rect.left - rect.width / 2,
      z = e.clientY - rect.top - rect.height / 2;
    const ratio = Math.max(1, Math.hypot(x, z) / 32);
    pad.style.setProperty("--x", x / ratio + "px");
    pad.style.setProperty("--y", z / ratio + "px");
    controller.current?.move(x / ratio / 32, z / ratio / 32);
  }
  return (
    <main className={s.arena}>
      <div ref={host} className={s.screen} />
      <div className={s.shade} data-hurt={stats?.hurt} />
      <div className={s.tools}>
        <Link href="/lab">
          <ChevronLeft />
          Wasm Lab
        </Link>
        <button
          aria-label="音效"
          aria-pressed={audio}
          onClick={() => setAudio(!!controller.current?.audio())}
        >
          {audio ? <Volume2 /> : <VolumeX />}
        </button>
        <button aria-label="暂停" onClick={() => controller.current?.pause()}>
          <Pause />
        </button>
      </div>
      {stats && (
        <>
          <div className={s.health}>
            <span>
              <Gem />
            </span>
            <div>
              <b>绯晶术士</b>
              <em>{stats.hp} / 100</em>
              <div>
                <i style={{ width: stats.hp + "%" }} />
              </div>
            </div>
          </div>
          <div className={s.score}>
            <small>✦　{stats.district}　✦</small>
            <b>
              <Skull />
              {stats.kills}
            </b>
            {stats.combo > 1 && <strong>× {stats.combo} 连击</strong>}
          </div>
          <div className={s.metrics}>
            <div>
              <b>{stats.fps}</b> FPS <span>WASM</span>{" "}
              <b>{stats.ms.toFixed(3)}</b> ms
            </div>
            <label>
              魔物 {stats.live} /{" "}
              <select
                aria-label="魔物上限"
                value={limit}
                onChange={(e) => {
                  const n = +e.target.value;
                  setLimit(n);
                  controller.current?.density(n);
                  e.target.blur();
                }}
              >
                {[50, 200, 600, 1200].map((n) => (
                  <option key={n}>{n}</option>
                ))}
              </select>
            </label>
          </div>
          <div className={s.tips}>
            <div>
              <kbd>W A S D</kbd> 移动　 <kbd>拖动</kbd> 转向
            </div>
            <div>
              <kbd>左键 / J</kbd> 按住连发　 <kbd>Esc</kbd> 暂停
            </div>
          </div>
          <div
            className={s.pad}
            onPointerDown={(e) => {
              e.currentTarget.setPointerCapture(e.pointerId);
              steer(e);
            }}
            onPointerMove={steer}
            onLostPointerCapture={(e) => {
              e.currentTarget.removeAttribute("style");
              controller.current?.move(0, 0);
            }}
          />
          {stats.mode === "ready" && (
            <div className={s.hint}>移动或施法开始战斗</div>
          )}
          <div className={s.skills}>
            {skills.map(({ title, key, icon: Icon }, i) => (
              <button
                key={key}
                aria-label={title}
                onPointerDown={(e) => {
                  e.currentTarget.setPointerCapture(e.pointerId);
                  controller.current?.skill(1 << i, true);
                }}
                onLostPointerCapture={() =>
                  controller.current?.skill(1 << i, false)
                }
                onClick={(e) => {
                  if (e.detail === 0) {
                    controller.current?.skill(1 << i, true);
                    controller.current?.skill(1 << i, false);
                  }
                }}
              >
                <span data-cooling={i > 0 && stats.cool[i] > 0}>
                  {i > 0 && stats.cool[i] > 0 ? (
                    stats.cool[i].toFixed(1)
                  ) : (
                    <Icon />
                  )}
                </span>
                <div>
                  {title} <kbd>{key}</kbd>
                </div>
              </button>
            ))}
          </div>
        </>
      )}
      {(!stats || paused || dead) && (
        <div className={s.overlay}>
          <Gem />
          <h1>
            {failed
              ? "场景加载失败，请检查 WebGL 2 支持"
              : dead
                ? "战斗结束"
                : paused
                  ? "战斗暂停"
                  : "正在载入暮光之城…"}
          </h1>
          {stats && (
            <>
              <p>击败 {stats.kills} 只魔物 · 击杀可恢复生命</p>
              {paused && (
                <button onClick={() => controller.current?.pause()}>
                  <Play />
                  继续战斗
                </button>
              )}
              <button onClick={() => controller.current?.restart()}>
                <RotateCcw />
                重新开始
              </button>
            </>
          )}
          <Link href="/lab">返回实验室</Link>
        </div>
      )}
    </main>
  );
}
