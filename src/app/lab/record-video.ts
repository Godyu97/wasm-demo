import {
  Conversion,
  type Input,
  Mp4OutputFormat,
  Output,
  WebMOutputFormat,
} from "mediabunny";
import {
  inspectVideo,
  openVideo,
  videoTarget,
  VideoError,
  type VideoJob,
} from "./video";

type Info = Awaited<ReturnType<typeof inspectVideo>>;
type Capture = { stream: MediaStream; draw?: () => void; stop?: () => void };

// Prefer a video-only recording plus the original encoded audio. This also
// works when the browser can play AAC but doesn't provide an AAC encoder.
function recordingFormat({ audio, sourceAudio, preferWebM }: Info) {
  const mp4 = "video/mp4;codecs=avc1";
  const webm = "video/webm;codecs=vp8";
  const supports = (type: string) => MediaRecorder.isTypeSupported(type);
  if ((!audio || sourceAudio === "aac") && supports(mp4)) {
    return { mimeType: mp4, copyAudio: !!audio };
  }
  if ((!audio || preferWebM) && supports(webm)) {
    return { mimeType: webm, copyAudio: !!audio };
  }
  const mimeType = [
    mp4 + ",mp4a.40.2",
    webm + ",opus",
    "video/mp4",
    "video/webm",
  ].find(supports);
  if (!mimeType) throw new VideoError("当前浏览器没有可用的视频编码器。");
  return { mimeType, copyAudio: false };
}

function resizedStream(
  video: HTMLVideoElement,
  { width, height }: Info["size"],
) {
  const canvas = document.createElement("canvas");
  canvas.width = width;
  canvas.height = height;
  const ctx = canvas.getContext("2d", { alpha: false });
  if (!ctx)
    throw new VideoError("浏览器无法创建视频画布，请降低分辨率后重试。");
  let frame = 0;
  const draw = () => {
    ctx.drawImage(video, 0, 0, width, height);
    frame = video.requestVideoFrameCallback(draw);
  };
  return {
    stream: canvas.captureStream(),
    draw,
    stop: () => video.cancelVideoFrameCallback(frame),
  };
}

async function record(
  video: HTMLVideoElement,
  info: Info,
  { mimeType, copyAudio }: ReturnType<typeof recordingFormat>,
  signal: AbortSignal,
  onProgress: (percent: number) => void,
) {
  const captureAudio = info.audio && !copyAudio;
  const sameSize =
    info.size.width === video.videoWidth &&
    info.size.height === video.videoHeight;
  const source = video as HTMLVideoElement & {
    captureStream?: () => MediaStream;
    mozCaptureStream?: () => MediaStream;
  };
  // When possible let the browser feed frames directly to the recorder.
  const native =
    sameSize || captureAudio
      ? (source.captureStream?.() ?? source.mozCaptureStream?.())
      : undefined;
  const track = sameSize && native?.getVideoTracks()[0];
  const events = new AbortController();
  try {
    const capture: Capture = track
      ? { stream: new MediaStream([track]) }
      : resizedStream(video, info.size);
    const { stream } = capture;
    events.signal.addEventListener("abort", () => {
      capture.stop?.();
      stream.getTracks().forEach((track) => track.stop());
    });
    if (captureAudio) {
      const audio = native?.getAudioTracks()[0];
      if (!audio)
        throw new VideoError(
          "无法保留这段音频，可取消勾选「保留声音」后重试。",
        );
      stream.addTrack(audio);
    }
    const recorder = new MediaRecorder(stream, {
      mimeType,
      videoBitsPerSecond: info.bitrate,
      audioBitsPerSecond: 128_000,
    });
    events.signal.addEventListener("abort", () => {
      if (recorder.state !== "inactive") recorder.stop();
    });
    const chunks: Blob[] = [];
    return await new Promise<Blob>((resolve, reject) => {
      const fail = () =>
        reject(
          new VideoError("浏览器无法压缩此视频，请降低分辨率或更换文件。"),
        );
      signal.addEventListener("abort", () => reject(signal.reason), {
        once: true,
      });
      recorder.onerror = fail;
      recorder.ondataavailable = ({ data }) => {
        if (data.size) chunks.push(data);
      };
      recorder.onstop = () => {
        if (!video.ended || !chunks.length) return fail();
        resolve(new Blob(chunks, { type: mimeType }));
      };
      video.onerror = fail;
      video.onended = () => {
        if (recorder.state !== "inactive") recorder.stop();
      };
      video.ontimeupdate = () => {
        if (Number.isFinite(video.duration) && video.duration > 0) {
          onProgress(Math.floor((video.currentTime / video.duration) * 99));
        }
      };
      // Frame callbacks may stop when a tab is hidden. Pause the media clock
      // and the recording together to avoid frozen video or audio drift.
      const syncPlayback = () => {
        if (document.hidden) {
          video.pause();
          if (recorder.state === "recording") recorder.pause();
        } else if (!video.ended) {
          if (recorder.state === "paused") recorder.resume();
          video.play().catch(() => {
            if (!document.hidden) fail();
          });
        }
      };
      document.addEventListener("visibilitychange", syncPlayback, {
        signal: events.signal,
      });
      video.onplaying = () => {
        if (recorder.state !== "inactive") return;
        try {
          recorder.start(1000);
          capture.draw?.();
        } catch {
          fail();
        }
      };
      syncPlayback();
    });
  } finally {
    events.abort();
    video.ontimeupdate = null;
    video.onplaying = null;
    video.pause();
    native?.getTracks().forEach((track) => track.stop());
  }
}

// Rebuild duration and seek indexes missing from MediaRecorder fragments.
// The original audio and recorded frames are copied without another encode.
async function mux(
  recording: Blob,
  originalAudio: Input | null,
  expectAudio: boolean,
  duration: number,
  signal: AbortSignal,
) {
  const input = openVideo(recording);
  const format = recording.type.startsWith("video/mp4")
    ? new Mp4OutputFormat({ fastStart: false })
    : new WebMOutputFormat();
  const { target, toBlob } = videoTarget(format.mimeType);
  const output = new Output({ format, target });
  try {
    const options = {
      output,
      composable: true,
      tracks: "primary",
      copy: { mode: "forced", shiftTolerance: Infinity },
      showWarnings: false,
    } as const;
    // Native capture may emit duplicate frames after the last presentation time.
    const trim =
      Number.isFinite(duration) && duration > 0 ? { end: duration } : undefined;
    const conversions = [await Conversion.init({ input, ...options, trim })];
    if (originalAudio) {
      conversions.push(
        await Conversion.init({
          input: originalAudio,
          ...options,
          video: { discard: true },
        }),
      );
    }
    const tracks = conversions.flatMap((c) => c.utilizedTracks);
    if (!tracks.some((track) => track.isVideoTrack()))
      throw new VideoError("未能录制画面，请尝试降低分辨率。");
    if (expectAudio && !tracks.some((track) => track.isAudioTrack()))
      throw new VideoError("无法保留这段音频，可取消勾选「保留声音」后重试。");
    await output.start();
    for (let until = 5; ; until += 5) {
      signal.throwIfAborted();
      await Promise.all(conversions.map((c) => c.execute({ until })));
      if (conversions.every((c) => c.state === "done")) break;
    }
    await output.finalize();
    return toBlob();
  } finally {
    input.dispose();
  }
}

export async function recordVideo(
  job: VideoJob,
  signal: AbortSignal,
  onProgress: (percent: number) => void,
) {
  const video = document.createElement("video");
  if (
    typeof MediaRecorder === "undefined" ||
    !HTMLCanvasElement.prototype.captureStream ||
    !video.requestVideoFrameCallback
  ) {
    throw new VideoError(
      "此浏览器不支持视频压缩，请使用新版 Chrome、Edge 或 Safari。",
    );
  }
  const input = openVideo(job.file);
  const url = URL.createObjectURL(job.file);
  try {
    video.muted = true;
    video.playsInline = true;
    video.preload = "auto";
    const [info] = await Promise.all([
      inspectVideo(input, job),
      new Promise<void>((resolve, reject) => {
        signal.addEventListener("abort", () => reject(signal.reason), {
          once: true,
        });
        video.onloadeddata = () => resolve();
        video.onerror = () =>
          reject(
            new VideoError("浏览器无法播放此视频，请检查文件格式和编码。"),
          );
        video.src = url;
      }),
    ]);
    signal.throwIfAborted();
    const format = recordingFormat(info);
    const recording = await record(video, info, format, signal, onProgress);
    return await mux(
      recording,
      format.copyAudio ? input : null,
      !!info.audio,
      video.duration,
      signal,
    );
  } catch (error) {
    if (error instanceof VideoError || signal.aborted) throw error;
    throw new VideoError("视频压缩失败，请检查文件或降低分辨率后重试。");
  } finally {
    video.removeAttribute("src");
    video.load();
    URL.revokeObjectURL(url);
    input.dispose();
  }
}
