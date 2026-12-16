import {
  BlobSource,
  Input,
  MATROSKA,
  MP4,
  QTFF,
  StreamTarget,
  WEBM,
} from "mediabunny";
import type { VideoStrategy } from "./video-codecs";

export type VideoJob = {
  file: File;
  quality: number;
  maxHeight: number;
  keepAudio: boolean;
};

export type VideoMessage =
  | { type: "strategy"; strategy: VideoStrategy }
  | { type: "progress"; percent: number }
  | { type: "done"; blob: Blob }
  | { type: "unsupported" }
  | { type: "error"; message: string };

export class VideoError extends Error {}

export function openVideo(file: Blob) {
  return new Input({
    source: new BlobSource(file),
    formats: [MP4, QTFF, WEBM, MATROSKA],
  });
}

export async function inspectVideo(input: Input, job: VideoJob) {
  const video = await input.getPrimaryVideoTrack();
  if (!video) throw new VideoError("文件中没有视频轨道，请选择视频文件。");

  // Sample packet metadata only: scanning a long recording would delay startup.
  const [width, height, averageBitrate, stats, audio] = await Promise.all([
    video.getDisplayWidth(),
    video.getDisplayHeight(),
    video.getAverageBitrate(),
    video.computePacketStats(90),
    job.keepAudio ? input.getPrimaryAudioTrack() : null,
  ]);
  if (!stats.packetCount || width < 2 || height < 2) {
    throw new VideoError("视频没有有效画面，请检查文件是否完整。");
  }
  const size = videoSize(width, height, job.maxHeight);
  const bitrate = videoBitrate(
    size.width * size.height,
    stats.averagePacketRate,
    averageBitrate || stats.averageBitrate,
    job.quality,
  );
  const sourceAudio = await audio?.getCodec();
  const preferWebM = sourceAudio === "opus" || sourceAudio === "vorbis";
  return { video, size, bitrate, audio, sourceAudio, preferWebM };
}

// Fit the displayed frame (including phone rotation) inside a landscape or portrait box.
export function videoSize(width: number, height: number, maxHeight: number) {
  const scale = maxHeight
    ? Math.min(
        1,
        maxHeight / Math.min(width, height),
        (maxHeight * 16) / 9 / Math.max(width, height),
      )
    : 1;
  // H.264 needs even dimensions. Never enlarge an odd-sized source.
  const even = (n: number) =>
    Math.max(2, Math.min(Math.floor(n / 2), Math.round((n * scale) / 2)) * 2);
  return { width: even(width), height: even(height) };
}

export function videoBitrate(
  pixels: number,
  fps: number,
  sourceBitrate: number,
  quality: number,
) {
  // Limit the budget by both the source and the resized frame. At 60%,
  // 1080p30 targets at most 3.73 Mbps and 720p30 at most 1.66 Mbps.
  const frameRate = Number.isFinite(fps) ? Math.min(60, Math.max(12, fps)) : 30;
  const budget = pixels * frameRate * 0.1;
  const rate = sourceBitrate > 0 ? Math.min(sourceBitrate, budget) : budget;
  return Math.max(32_000, Math.round((rate * quality) / 100));
}

// Keep completed chunks as browser-managed Blobs. MP4 and WebM both seek
// back to update headers, so simply concatenating the writes corrupts files.
export function videoTarget(mimeType: string) {
  const parts: Blob[] = [];
  let length = 0;
  const target = new StreamTarget(
    new WritableStream({
      write({ data, position }) {
        if (position === length) {
          parts.push(new Blob([data]));
          length += data.byteLength;
        } else {
          const file = new Blob(parts);
          parts.length = 0;
          parts.push(
            file.slice(0, position),
            new Blob([data]),
            file.slice(position + data.byteLength),
          );
          length = Math.max(length, position + data.byteLength);
        }
      },
    }),
    { chunked: true, chunkSize: 4 * 1024 * 1024 },
  );
  return { target, toBlob: () => new Blob(parts, { type: mimeType }) };
}
