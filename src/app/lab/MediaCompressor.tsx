"use client";
import {
  useEffect,
  useMemo,
  useRef,
  useState,
  useSyncExternalStore,
} from "react";
import Image from "next/image";
import ExperimentArt from "@/components/ExperimentArt";
import {
  SlidersHorizontal,
  Minimize2,
  FileImage,
  FileVideo,
  Image as ImageIcon,
  Video,
  FileCheck,
  Timer,
  TrendingDown,
  Download,
  Upload,
  RefreshCw,
  X,
} from "lucide-react";
import { accept, compressImage, compressVideo, mediaType } from "./compress";
import type { VideoStrategy } from "./video-codecs";
import styles from "./compressor.module.css";

type ResultData = { blob: Blob; ms: number };
const preferences = {
  "prefer-hardware": "硬件优先",
  "prefer-software": "软件优先",
  "no-preference": "自动",
};
const codecNames = { avc: "H.264", vp8: "VP8", vp9: "VP9" };
function size(blob?: Blob) {
  if (!blob) return "—";
  return blob.size >= 1048576
    ? (blob.size / 1048576).toFixed(2) + " MB"
    : (blob.size / 1024).toFixed(1) + " KB";
}
// Next can keep state while disconnecting effects on navigation. Recreate
// the URL for a restored Blob instead of retaining a revoked download link.
function objectUrlStore(blob?: Blob) {
  let url: string | undefined;
  return {
    get: () => url,
    subscribe() {
      if (blob) url = URL.createObjectURL(blob);
      return () => {
        if (url) URL.revokeObjectURL(url);
        url = undefined;
      };
    },
  };
}
function useObjectUrl(blob?: Blob) {
  const store = useMemo(() => objectUrlStore(blob), [blob]);
  return useSyncExternalStore(store.subscribe, store.get, store.get);
}
function VideoPreview({ url, label }: { url: string; label: string }) {
  const [dimensions, setDimensions] = useState("");
  const [failed, setFailed] = useState(false);
  return (
    <figure className={styles.video}>
      {failed ? (
        <p>当前浏览器无法预览此视频</p>
      ) : (
        <video
          src={url}
          controls
          playsInline
          preload="metadata"
          aria-label={label}
          onLoadedMetadata={({ currentTarget }) => {
            setDimensions(
              currentTarget.videoWidth + " × " + currentTarget.videoHeight,
            );
          }}
          onError={() => setFailed(true)}
        />
      )}
      <figcaption>
        {label} {dimensions}
      </figcaption>
    </figure>
  );
}

export default function MediaCompressor({ active }: { active: boolean }) {
  const input = useRef<HTMLInputElement>(null);
  const previews = useRef<HTMLDivElement>(null);
  const task = useRef<AbortController | null>(null);
  const [file, setFile] = useState<File>();
  const [result, setResult] = useState<ResultData>();
  const [mode, setMode] = useState<"image" | "video">("image");
  const [settings, setSettings] = useState({
    image: { quality: 80, limit: 0 },
    video: { quality: 60, limit: 1080 },
  });
  const [keepAudio, setKeepAudio] = useState(true);
  const [drag, setDrag] = useState(false);
  const [progress, setProgress] = useState<number>();
  const [strategy, setStrategy] = useState<VideoStrategy | "realtime">();
  const realtime = strategy === "realtime";
  const [error, setError] = useState("");
  const original = useObjectUrl(file);
  const compressed = useObjectUrl(result?.blob);
  const busy = progress !== undefined;
  const video = mode === "video";
  const { quality, limit } = settings[mode];
  const format = !video
    ? "JPEG"
    : !result
      ? "自动 · MP4 / WebM"
      : result.blob.type === "video/mp4"
        ? "MP4"
        : "WebM";
  useEffect(() => () => task.current?.abort(), []);
  useEffect(() => {
    if (!active || busy)
      previews.current?.querySelectorAll("video").forEach((v) => v.pause());
  }, [active, busy]);

  function reset() {
    setError("");
    setResult(undefined);
  }
  function select(next?: File) {
    if (busy) return;
    if (next) {
      const kind = mediaType(next);
      if (!kind || !next.size) {
        setError(
          !next.size
            ? "文件为空，请重新选择。"
            : "请选择 PNG、JPEG、WebP 图片或 MP4、MOV、WebM、MKV 视频。",
        );
        return;
      }
      setMode(kind);
    }
    reset();
    setFile(next);
  }
  function change(options: Partial<typeof settings.image>) {
    setSettings({ ...settings, [mode]: { ...settings[mode], ...options } });
    reset();
  }
  async function compress() {
    if (!file || busy) return;
    const controller = new AbortController();
    task.current = controller;
    setStrategy(undefined);
    setProgress(0);
    setError("");
    try {
      const { blob, ms } = video
        ? await compressVideo(
            { file, quality, maxHeight: limit, keepAudio },
            controller.signal,
            setProgress,
            setStrategy,
          )
        : await compressImage(file, quality, limit);
      if (!controller.signal.aborted) {
        setResult({ blob, ms });
      }
    } catch (e) {
      if (!controller.signal.aborted)
        setError(e instanceof Error ? e.message : String(e));
    } finally {
      task.current = null;
      setProgress(undefined);
    }
  }
  const savings =
    result && file ? 100 * (1 - result.blob.size / file.size) : null;
  const stats = [
    {
      icon: video ? FileVideo : FileImage,
      label: "原始大小",
      value: size(file),
    },
    { icon: FileCheck, label: "压缩后大小", value: size(result?.blob) },
    {
      icon: TrendingDown,
      label: savings !== null && savings < 0 ? "体积增加" : "体积减少",
      value: savings === null ? "—" : Math.abs(savings).toFixed(1) + "%",
    },
    {
      icon: Timer,
      label: video ? "压缩耗时" : "Wasm 耗时",
      value: !result
        ? "—"
        : video
          ? (result.ms / 1000).toFixed(2) + " s"
          : result.ms.toFixed(1) + " ms",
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
            if (e.dataTransfer.files.length) select(e.dataTransfer.files[0]);
          }}
        >
          <input
            ref={input}
            type="file"
            accept={accept}
            hidden
            onChange={(e) => {
              if (e.target.files?.length) select(e.target.files[0]);
              e.target.value = "";
            }}
          />
          {!file ? (
            <button
              className={"drop " + (drag ? "drag" : "")}
              onClick={() => input.current?.click()}
            >
              <ExperimentArt
                kind={mode === "image" ? "photo" : "video"}
                className="art"
                sizes="112px"
              />
              <strong>拖拽图片或视频到这里</strong>
              <span className={styles.formats}>
                <span>
                  <ImageIcon />
                  PNG、JPEG、WebP
                </span>
                <span>
                  <Video />
                  MP4、MOV、WebM、MKV
                </span>
              </span>
              <b className="choose">
                <Upload />
                选择文件
              </b>
            </button>
          ) : (
            <>
              <div className="flex items-center gap-3">
                <strong className="truncate flex-1">{file.name}</strong>
                <button disabled={busy} onClick={() => input.current?.click()}>
                  <RefreshCw />
                  更换文件
                </button>
                <button
                  aria-label={video ? "移除视频" : "移除图片"}
                  disabled={busy}
                  onClick={() => select()}
                >
                  <X />
                </button>
              </div>
              <div
                className="previews"
                ref={previews}
                onPlay={(event) => {
                  previews.current?.querySelectorAll("video").forEach((v) => {
                    if (v !== event.target) v.pause();
                  });
                }}
              >
                {[original, compressed].map(
                  (url, i) =>
                    url &&
                    (video ? (
                      <VideoPreview
                        key={url}
                        url={url}
                        label={i ? "压缩后" : "原视频"}
                      />
                    ) : (
                      <figure key={url}>
                        <Image
                          unoptimized
                          fill
                          src={url}
                          alt={i ? "压缩图" : "原图"}
                          className="object-contain"
                        />
                        <figcaption>{i ? "压缩后" : "原图"}</figcaption>
                      </figure>
                    )),
                )}
              </div>
            </>
          )}
          {error && <p role="alert">{error}</p>}
        </section>
        <section className="panel settings">
          <h2>
            <SlidersHorizontal />
            {file ? (video ? "视频压缩设置" : "图片压缩设置") : "压缩设置"}
            {!file && (
              <span className={styles.modes}>
                <button aria-pressed={!video} onClick={() => setMode("image")}>
                  <ImageIcon />
                  图片
                </button>
                <button aria-pressed={video} onClick={() => setMode("video")}>
                  <Video />
                  视频
                </button>
              </span>
            )}
          </h2>
          <fieldset disabled={busy}>
            <label htmlFor="quality">
              {video ? "视频画质" : "压缩质量"}
              <output>{quality}%</output>
            </label>
            <input
              id="quality"
              type="range"
              min="10"
              max="100"
              value={quality}
              style={{ backgroundSize: (quality - 10) / 0.9 + "% 100%" }}
              onChange={(e) => change({ quality: +e.target.value })}
            />
            <div className="hints">
              <span>更小体积</span>
              <span>更高画质</span>
            </div>
            <div className="font-medium">
              {video ? "分辨率上限" : "最大宽度"}
            </div>
            <div className="choices">
              {(video ? [0, 1080, 720] : [0, 1920, 1280]).map((w) => (
                <button
                  key={w}
                  aria-pressed={limit === w}
                  onClick={() => change({ limit: w })}
                >
                  {w ? w + (video ? "p" : "px") : "原尺寸"}
                </button>
              ))}
            </div>
            {video && (
              <label className={styles.sound}>
                保留声音
                <input
                  type="checkbox"
                  checked={keepAudio}
                  onChange={(e) => {
                    setKeepAudio(e.target.checked);
                    reset();
                  }}
                />
              </label>
            )}
            <div className="format">
              输出格式
              <b>
                {format}
                {video &&
                  result &&
                  strategy &&
                  strategy !== "realtime" &&
                  ` · ${codecNames[strategy.codec]}`}
              </b>
            </div>
            {video && (busy || result) && strategy && (
              <small className={styles.strategy}>
                {strategy === "realtime"
                  ? "兼容模式 · 实时压缩"
                  : `解码 ${preferences[strategy.decode]} · 编码 ${preferences[strategy.encode]}`}
              </small>
            )}
          </fieldset>
          {busy && video ? (
            <div className={styles.progress}>
              <label htmlFor="video-progress" role="status">
                {progress === 0 ? "正在准备…" : "正在压缩…"} {progress}%
              </label>
              <progress id="video-progress" value={progress} max="100" />
              {realtime && <small>切到后台会暂停，返回后继续</small>}
              <button onClick={() => task.current?.abort()}>
                <X />
                取消压缩
              </button>
            </div>
          ) : result ? (
            <a
              className="primary"
              href={compressed}
              download={
                (file?.name.replace(/\.[^.]+$/, "") || mode) +
                "-compressed." +
                (video ? format.toLowerCase() : "jpg")
              }
            >
              <Download />
              下载 {format}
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
