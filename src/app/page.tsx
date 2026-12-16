"use client";
import { useState, useEffect } from "react";
import dynamic from "next/dynamic";
import Link from "next/link";
import { Gamepad2, Box, Image as ImageIcon, ShieldCheck } from "lucide-react";
import ImageCompressor from "@/components/ImageCompressor";
import { loadWasm } from "@/lib/wasm";
const PhysicsDemo = dynamic(() => import("@/components/PhysicsDemo"), {
  ssr: false,
  loading: () => <p>正在加载 3D 场景…</p>,
});

export default function Home() {
  const [physics, setPhysics] = useState(false);
  const [status, setStatus] = useState("加载中");
  function connect() {
    loadWasm().then(
      () => setStatus("已就绪"),
      () => setStatus("加载失败"),
    );
  }
  useEffect(connect, []);
  return (
    <>
      <header>
        <div className="wrap top">
          <div className="brand">
            <span />
            Wasm Lab
          </div>
          <nav aria-label="演示模块">
            <button aria-pressed={!physics} onClick={() => setPhysics(false)}>
              <ImageIcon />
              图片压缩
            </button>
            <button aria-pressed={physics} onClick={() => setPhysics(true)}>
              <Box />
              3D 物理
            </button>
            <Link href="/arena">
              <Gamepad2 />
              魔法战场
            </Link>
          </nav>
          <div className="status" role="status">
            <i className={status === "已就绪" ? "ready" : ""} />
            Wasm {status}
            {status === "加载失败" && <button onClick={connect}>重试</button>}
          </div>
        </div>
      </header>
      <main className="wrap">
        <div className="intro">
          <div>
            <h1>{physics ? "3D 物理演示" : "图片压缩"}</h1>
            <p>
              {physics
                ? "通过 Rapier3D 实时模拟刚体碰撞，探索重力与冲量的作用。"
                : "使用 Rust 与 WebAssembly 在浏览器中快速压缩图片。"}
            </p>
          </div>
          {!physics && (
            <span className="privacy">
              <ShieldCheck />
              本地处理，图片不会上传
            </span>
          )}
        </div>
        <div hidden={physics}>
          <ImageCompressor />
        </div>
        {physics && <PhysicsDemo />}
      </main>
    </>
  );
}
