import {
  canEncodeVideo,
  Conversion,
  Input,
  Mp4OutputFormat,
  Output,
  Quality,
  VideoSampleSink,
  VideoSampleSource,
  WebMOutputFormat,
} from "mediabunny";
import {
  VideoError,
  inspectVideo,
  openVideo,
  videoTarget,
  type VideoJob,
  type VideoMessage,
} from "./video";
import {
  tryVideoCodecs,
  type CodecFailure,
  type VideoStrategy,
} from "./video-codecs";

function send(message: VideoMessage) {
  self.postMessage(message);
}

async function compress(input: Input, job: VideoJob) {
  if (
    typeof VideoEncoder === "undefined" ||
    typeof VideoDecoder === "undefined"
  ) {
    return null;
  }
  const { video, audio, size, bitrate, sourceAudio, preferWebM } =
    await inspectVideo(input, job);
  const config = await video.getDecoderConfig();
  if (!config) return null;

  const [first, duration, width, height, rotation, flip, aspect] =
    await Promise.all([
      input.getFirstTimestamp(audio ? [video, audio] : [video]),
      video.getDurationFromMetadata().then((d) => d ?? video.computeDuration()),
      video.getCodedWidth(),
      video.getCodedHeight(),
      video.getRotation(),
      video.getFlip(),
      video.getPixelAspectRatio(),
    ]);
  const start = Math.max(0, first);
  const quality = new Quality({ bitrate });
  // MP4 can preserve a phone's rotation as metadata. Probe the dimensions
  // the encoder will actually receive, which can differ from the display size.
  const sameSize =
    rotation % 180 === 0
      ? width === size.width && height === size.height
      : width === size.height && height === size.width;
  const direct = (codec: VideoStrategy["codec"]) =>
    sameSize &&
    aspect.num === aspect.den &&
    (codec === "avc" || (!rotation && !flip));

  return tryVideoCodecs({
    preferWebM,
    canDecode: async (hardwareAcceleration) => {
      const support = await VideoDecoder.isConfigSupported({
        ...config,
        hardwareAcceleration,
      });
      return support.supported === true;
    },
    canEncode: (codec, hardwareAcceleration) =>
      canEncodeVideo(codec, {
        ...(direct(codec) ? { width, height } : size),
        quality,
        hardwareAcceleration,
      }),
    transcode,
  });

  async function transcode(
    strategy: VideoStrategy,
  ): Promise<Blob | CodecFailure> {
    const { codec, decode, encode } = strategy;
    const mp4 = codec === "avc";
    const format = mp4
      ? new Mp4OutputFormat({ fastStart: false })
      : new WebMOutputFormat();
    const { target, toBlob } = videoTarget(format.mimeType);
    const output = new Output({ format, target });
    // Conversion shares one preference between both ends. Configure them separately.
    const sink = new VideoSampleSink(video, { hardwareAcceleration: decode });
    const source = new VideoSampleSource({
      codec,
      quality,
      hardwareAcceleration: encode,
      sizeChangeBehavior: "contain",
      transform: direct(codec) ? undefined : { ...size, fit: "contain" },
    });
    output.addVideoTrack(
      source,
      direct(codec) && mp4 ? { rotation, flip } : {},
    );
    let sound: Conversion | undefined;
    let stage: "audio" | "encoder" = "audio";
    try {
      if (audio) {
        const audioCodec = mp4
          ? "aac"
          : sourceAudio === "vorbis"
            ? "vorbis"
            : "opus";
        sound = await Conversion.init({
          input,
          output,
          composable: true,
          tracks: "primary",
          trim: { start },
          video: { discard: true },
          audio: {
            codec: audioCodec,
            quality:
              sourceAudio === audioCodec
                ? undefined
                : new Quality({ bitrate: 128_000 }),
          },
          // Copy compatible audio packets, including encoder pre-roll.
          copy: { shiftTolerance: Infinity },
          showWarnings: false,
        });
        if (!sound.isValid || !sound.utilizedTracks.includes(audio))
          return "audio";
      }

      send({ type: "strategy", strategy });
      stage = "encoder";
      await output.start();
      const failure = await writeFrames(sink, source, sound, start, duration);
      if (failure) return failure;
      await output.finalize();
      return toBlob();
    } catch {
      return stage;
    } finally {
      // A retry must start with a fresh encoder, timeline and output file.
      if (output.state !== "finalized") {
        await sound?.cancel();
        await output.cancel();
      }
    }
  }
}

async function writeFrames(
  sink: VideoSampleSink,
  source: VideoSampleSource,
  sound: Conversion | undefined,
  start: number,
  duration: number,
): Promise<CodecFailure | undefined> {
  let last = 0;
  let audioUntil = 0;
  let hasFrames = false;
  let stage: CodecFailure = "decoder";
  try {
    for await (const sample of sink.samples(start)) {
      const end = sample.timestamp + sample.duration - start;
      try {
        // Use the same time origin as the audio track. Clip pre-roll at zero.
        if (end < 0 || (end === 0 && sample.duration > 0)) continue;
        if (sample.timestamp < start) sample.setDuration(end);
        if (start || sample.timestamp < 0)
          sample.setTimestamp(Math.max(0, sample.timestamp - start));
        stage = "encoder";
        await source.add(sample);
        hasFrames = true;
      } finally {
        sample.close();
      }
      // Keep the tracks interleaved without buffering an entire soundtrack.
      if (sound && end >= audioUntil) {
        stage = "audio";
        audioUntil = end + 1;
        await sound.execute({ until: audioUntil });
      }
      const percent = Math.min(
        99,
        Math.floor((100 * end) / (duration - start)),
      );
      if (percent > last) {
        last = percent;
        send({ type: "progress", percent });
      }
      stage = "decoder";
    }
    if (!hasFrames) return "decoder";
    stage = "encoder";
    source.close();
    stage = "audio";
    await sound?.execute();
  } catch {
    return stage;
  }
}

self.onmessage = async ({ data }: MessageEvent<VideoJob>) => {
  const input = openVideo(data.file);
  try {
    const blob = await compress(input, data);
    send(blob ? { type: "done", blob } : { type: "unsupported" });
  } catch (error) {
    send({
      type: "error",
      message:
        error instanceof VideoError
          ? error.message
          : "视频处理失败，请检查文件是否完整，或降低分辨率后重试。",
    });
  } finally {
    input.dispose();
  }
};
