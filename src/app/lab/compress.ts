import { loadWasm } from "@/lib/wasm";
import type { VideoJob, VideoMessage } from "./video";
import type { VideoStrategy } from "./video-codecs";

const images = [
  "image/png",
  "image/jpeg",
  "image/webp",
  ".png",
  ".jpeg",
  ".jpg",
  ".webp",
];
const videos = [
  "video/mp4",
  "video/x-m4v",
  "video/quicktime",
  "video/webm",
  "video/x-matroska",
  ".mp4",
  ".m4v",
  ".mov",
  ".webm",
  ".mkv",
];
export const accept = [...images, ...videos].join(",");

export function mediaType(file: File) {
  const extension = file.name.slice(file.name.lastIndexOf(".")).toLowerCase();
  const matches = (types: string[]) =>
    types.includes(file.type) || types.includes(extension);
  if (matches(images)) return "image";
  if (matches(videos)) return "video";
}

export async function compressImage(
  file: File,
  quality: number,
  width: number,
) {
  const [wasm, buffer] = await Promise.all([loadWasm(), file.arrayBuffer()]);
  const start = performance.now();
  const bytes = wasm.compress_image(new Uint8Array(buffer), quality, width);
  const ms = performance.now() - start;
  return {
    blob: new Blob([new Uint8Array(bytes)], { type: "image/jpeg" }),
    ms,
  };
}

export async function compressVideo(
  job: VideoJob,
  signal: AbortSignal,
  onProgress: (percent: number) => void,
  onStrategy: (strategy: VideoStrategy | "realtime") => void,
) {
  signal.throwIfAborted();
  const start = performance.now();
  let blob: Blob | null = null;
  if (
    typeof VideoEncoder !== "undefined" &&
    typeof VideoDecoder !== "undefined" &&
    typeof Worker !== "undefined"
  ) {
    blob = await runVideoWorker(job, signal, onProgress, onStrategy);
  }
  if (!blob) {
    signal.throwIfAborted();
    onProgress(0);
    onStrategy("realtime");
    const { recordVideo } = await import("./record-video");
    signal.throwIfAborted();
    blob = await recordVideo(job, signal, onProgress);
  }
  return { blob, ms: performance.now() - start };
}

async function runVideoWorker(
  job: VideoJob,
  signal: AbortSignal,
  onProgress: (percent: number) => void,
  onStrategy: (strategy: VideoStrategy) => void,
) {
  let worker: Worker;
  try {
    worker = new Worker(new URL("./video.worker.ts", import.meta.url), {
      type: "module",
    });
  } catch {
    // Module workers may be unavailable even when the main thread has WebCodecs.
    return null;
  }
  const events = new AbortController();
  try {
    return await new Promise<Blob | null>((resolve, reject) => {
      signal.addEventListener("abort", () => reject(signal.reason), {
        signal: events.signal,
      });
      worker.onerror = worker.onmessageerror = () => resolve(null);
      worker.onmessage = ({ data }: MessageEvent<VideoMessage>) => {
        if (data.type === "strategy") {
          onProgress(0);
          onStrategy(data.strategy);
        } else if (data.type === "progress") onProgress(data.percent);
        else if (data.type === "done") resolve(data.blob);
        else if (data.type === "unsupported") resolve(null);
        else reject(new Error(data.message));
      };
      worker.postMessage(job);
    });
  } finally {
    events.abort();
    worker.terminate();
  }
}
