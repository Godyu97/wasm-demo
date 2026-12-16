"use client";
import { useEffect, useRef, useState } from "react";
import Image from "next/image";
import {
  SlidersHorizontal,
  Minimize2,
  FileImage,
  FileCheck,
  Timer,
  TrendingDown,
  Download,
  Upload,
  RefreshCw,
  X,
} from "lucide-react";
import { loadWasm } from "@/lib/wasm";

type ResultData = { blob: Blob; ms: number; url: string };
function size(blob?: Blob) {
  if (!blob) return "—";
  return blob.size >= 1048576
    ? (blob.size / 1048576).toFixed(2) + " MB"
    : (blob.size / 1024).toFixed(1) + " KB";
}
function useCleanup(url?: string) {
  useEffect(
    () => () => {
      if (url) URL.revokeObjectURL(url);
    },
    [url],
  );
}
export default function ImageCompressor() {
  const input = useRef<HTMLInputElement>(null);
  const [file, setFile] = useState<File>();
  const [result, setResult] = useState<ResultData>();
  const [quality, setQuality] = useState(80);
  const [width, setWidth] = useState(0);
  const [drag, setDrag] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [original, setOriginal] = useState("");
  const compressed = result?.url;
  useCleanup(original);
  useCleanup(compressed);
  function select(next?: File) {
    if (busy) return;
    setError("");
    setResult(undefined);
    if (
      next &&
      !["image/png", "image/jpeg", "image/webp"].includes(next.type)
    ) {
      setError("请选择 PNG、JPEG 或 WebP 文件");
      return;
    }
    setOriginal(next ? URL.createObjectURL(next) : "");
    setFile(next);
  }
  async function compress() {
    if (!file || busy) return;
    setBusy(true);
    setError("");
    try {
      const [wasm, buffer] = await Promise.all([
        loadWasm(),
        file.arrayBuffer(),
      ]);
      const data = new Uint8Array(buffer);
      const start = performance.now();
      const bytes = wasm.compress_image(data, quality, width);
      const ms = performance.now() - start;
      const blob = new Blob([new Uint8Array(bytes)], { type: "image/jpeg" });
      setResult({ blob, ms, url: URL.createObjectURL(blob) });
    } catch (e) {
      setError(String(e));
    } finally {
      setBusy(false);
    }
  }
  const savings =
    result && file ? 100 * (1 - result.blob.size / file.size) : null;
  const stats = [
    { icon: FileImage, label: "原始大小", value: size(file) },
    { icon: FileCheck, label: "压缩后大小", value: size(result?.blob) },
    {
      icon: TrendingDown,
      label: savings !== null && savings < 0 ? "体积增加" : "体积减少",
      value: savings === null ? "—" : Math.abs(savings).toFixed(1) + "%",
    },
    {
      icon: Timer,
      label: "Wasm 耗时",
      value: result ? result.ms.toFixed(1) + " ms" : "—",
    },
  ];
  return (
    <>
      <div className="workspace">
        <section
          className="panel upload"
          onDragOver={(e) => {
            e.preventDefault();
            setDrag(true);
          }}
          onDragLeave={() => setDrag(false)}
          onDrop={(e) => {
            e.preventDefault();
            setDrag(false);
            select(e.dataTransfer.files[0]);
          }}
        >
          <input
            ref={input}
            type="file"
            accept="image/jpeg,image/png,image/webp"
            hidden
            onChange={(e) => {
              select(e.target.files?.[0]);
              e.target.value = "";
            }}
          />
          {!file ? (
            <button
              className={"drop " + (drag ? "drag" : "")}
              onClick={() => input.current?.click()}
            >
              <span className="art" />
              <strong>拖拽图片到这里</strong>
              <span>支持 PNG、JPEG、WebP 格式</span>
              <b className="choose">
                <Upload />
                选择图片
              </b>
            </button>
          ) : (
            <>
              <div className="flex items-center gap-3">
                <strong className="truncate flex-1">{file.name}</strong>
                <button disabled={busy} onClick={() => input.current?.click()}>
                  <RefreshCw />
                  更换图片
                </button>
                <button
                  aria-label="移除图片"
                  disabled={busy}
                  onClick={() => select()}
                >
                  <X />
                </button>
              </div>
              <div className="previews">
                {[original, compressed].map(
                  (url, i) =>
                    url && (
                      <figure key={i}>
                        <Image
                          unoptimized
                          fill
                          src={url}
                          alt={i ? "压缩图" : "原图"}
                          className="object-contain"
                        />
                        <figcaption>{i ? "压缩后" : "原图"}</figcaption>
                      </figure>
                    ),
                )}
              </div>
            </>
          )}
          {error && <p role="alert">{error}</p>}
        </section>
        <section className="panel settings">
          <h2>
            <SlidersHorizontal />
            压缩设置
          </h2>
          <fieldset disabled={busy}>
            <label htmlFor="quality">
              压缩质量<output>{quality}%</output>
            </label>
            <input
              id="quality"
              type="range"
              min="10"
              max="100"
              value={quality}
              style={{ backgroundSize: (quality - 10) / 0.9 + "% 100%" }}
              onChange={(e) => {
                setQuality(+e.target.value);
                setResult(undefined);
              }}
            />
            <div className="hints">
              <span>更小体积</span>
              <span>更高画质</span>
            </div>
            <div className="font-medium">最大宽度</div>
            <div className="choices">
              {[0, 1920, 1280].map((w) => (
                <button
                  key={w}
                  aria-pressed={width === w}
                  onClick={() => {
                    setWidth(w);
                    setResult(undefined);
                  }}
                >
                  {w ? w + "px" : "原尺寸"}
                </button>
              ))}
            </div>
            <div className="format">
              输出格式 <b>JPEG</b>
            </div>
          </fieldset>
          {result ? (
            <a
              className="primary"
              href={compressed}
              download={
                (file?.name.replace(/\.[^.]+$/, "") || "image") +
                "-compressed.jpg"
              }
            >
              <Download />
              下载 JPEG
            </a>
          ) : (
            <button
              className="primary"
              disabled={!file || busy}
              onClick={compress}
            >
              <Minimize2 />
              {busy ? "压缩中…" : "开始压缩"}
            </button>
          )}
        </section>
      </div>
      <section className="panel stats" aria-live="polite">
        {stats.map(({ icon: Icon, label, value }) => (
          <div key={label}>
            <span>
              <Icon />
            </span>
            <div>
              {label}
              <strong>{value}</strong>
            </div>
          </div>
        ))}
      </section>
    </>
  );
}
