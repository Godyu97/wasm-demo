type Codec = "avc" | "vp8" | "vp9";
export type CodecFailure = "decoder" | "encoder" | "audio";

export type VideoStrategy = {
  codec: Codec;
  decode: HardwareAcceleration;
  encode: HardwareAcceleration;
};

type Probe = (preference: HardwareAcceleration) => Promise<boolean>;
type VideoCodecs = {
  preferWebM: boolean;
  canDecode: Probe;
  canEncode: (
    codec: Codec,
    preference: HardwareAcceleration,
  ) => Promise<boolean>;
  transcode: (strategy: VideoStrategy) => Promise<Blob | CodecFailure>;
};

const fallback = ["prefer-software", "no-preference"] as const;

async function probe(
  check: Probe,
  preferences: readonly HardwareAcceleration[],
) {
  for (const preference of preferences) {
    try {
      if (await check(preference)) return preference;
    } catch {
      // Browsers can reject an unsupported configuration instead of returning false.
    }
  }
}

export async function tryVideoCodecs({
  preferWebM,
  canDecode,
  canEncode,
  transcode,
}: VideoCodecs) {
  const codecs: Codec[] = preferWebM
    ? ["vp8", "vp9", "avc"]
    : ["avc", "vp8", "vp9"];
  const encoders = (preferences: readonly HardwareAcceleration[]) =>
    Promise.all(
      codecs.map(async (codec) => ({
        codec,
        encode: await probe((hint) => canEncode(codec, hint), preferences),
      })),
    );

  // Hardware takes priority across codecs. Within a tier prefer copying the audio.
  const [initial, accelerated] = await Promise.all([
    probe(canDecode, ["prefer-hardware", ...fallback]),
    encoders(["prefer-hardware"]),
  ]);
  let decode = initial;
  if (!decode) return null;
  const incompatibleAudio = new Set<string>();
  for (const hardware of [true, false]) {
    const options = hardware ? accelerated : await encoders(fallback);
    for (const { codec, encode } of options) {
      const format = codec === "avc" ? "mp4" : "webm";
      if (!encode || incompatibleAudio.has(format)) continue;
      // A successful probe does not guarantee that configure/encode/decode
      // will work. Keep the other end of the pipeline when one side fails.
      let result = await transcode({ codec, decode, encode });
      if (result === "decoder" && decode === "prefer-hardware") {
        decode = await probe(canDecode, fallback);
        if (!decode) return null;
        result = await transcode({ codec, decode, encode });
      }
      if (result === "decoder") return null;
      if (result === "audio") incompatibleAudio.add(format);
      else if (result !== "encoder") return result;
    }
  }
  return null;
}
