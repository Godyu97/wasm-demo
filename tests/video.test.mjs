import assert from "node:assert/strict";
import { test } from "node:test";
import {
  EncodedPacket,
  EncodedPacketSink,
  EncodedVideoPacketSource,
  Mp4OutputFormat,
  Output,
  WebMOutputFormat,
} from "mediabunny";
import {
  openVideo,
  videoBitrate,
  videoSize,
  videoTarget,
} from "../apps/web/src/app/lab/video.ts";
import { tryVideoCodecs } from "../apps/web/src/app/lab/video-codecs.ts";

const hardware = "prefer-hardware";
const software = "prefer-software";

for (const decode of [hardware, software]) {
  for (const encode of [hardware, software]) {
    test(`Video independently selects ${decode} decoding and ${encode} encoding`, async () => {
      const blob = new Blob();
      const output = await tryVideoCodecs({
        preferWebM: false,
        canDecode: async (hint) => hint === decode || hint === software,
        canEncode: async (codec, hint) =>
          hint === software || (hint === encode && codec === "vp9"),
        transcode: async (strategy) => {
          // Hardware VP9 should win over software H.264, despite the MP4 preference.
          assert.deepEqual(strategy, {
            codec: encode === hardware ? "vp9" : "avc",
            decode,
            encode,
          });
          return blob;
        },
      });
      assert.equal(output, blob);
    });
  }
}

test("A failed decoder or encoder only downgrades that side", async () => {
  for (const failure of ["decoder", "encoder"]) {
    const attempts = [];
    const blob = new Blob();
    const output = await tryVideoCodecs({
      preferWebM: false,
      canDecode: async () => true,
      canEncode: async (codec) => codec === "avc",
      transcode: async ({ decode, encode }) => {
        attempts.push([decode, encode]);
        return attempts.length === 1 ? failure : blob;
      },
    });
    assert.equal(output, blob);
    assert.deepEqual(attempts, [
      [hardware, hardware],
      failure === "decoder" ? [software, hardware] : [hardware, software],
    ]);
  }
});

test("Unsupported hints can fall back to browser defaults and retain audio", async () => {
  const codecs = [];
  const blob = new Blob();
  const output = await tryVideoCodecs({
    preferWebM: true,
    canDecode: async (hint) => {
      if (hint !== "no-preference") throw new TypeError("Unsupported hint");
      return true;
    },
    canEncode: async (_, hint) => hint === "no-preference",
    transcode: async ({ codec, decode, encode }) => {
      assert.equal(decode, "no-preference");
      assert.equal(encode, "no-preference");
      codecs.push(codec);
      return codec === "avc" ? blob : "audio";
    },
  });
  assert.equal(output, blob);
  assert.deepEqual(codecs, ["vp8", "avc"]);
});

test("Exhausted WebCodecs options signal the real-time fallback", async () => {
  const attempts = [];
  const output = await tryVideoCodecs({
    preferWebM: false,
    canDecode: async () => true,
    canEncode: async (codec) => codec === "avc",
    transcode: async ({ encode }) => {
      attempts.push(encode);
      return "encoder";
    },
  });
  assert.equal(output, null);
  assert.deepEqual(attempts, [hardware, software]);
});

test("Video limits fit portrait, landscape and square frames without upscaling", () => {
  assert.deepEqual(videoSize(3840, 2160, 1080), { width: 1920, height: 1080 });
  assert.deepEqual(videoSize(1080, 1920, 720), { width: 720, height: 1280 });
  assert.deepEqual(videoSize(1200, 1200, 720), { width: 720, height: 720 });
  assert.deepEqual(videoSize(640, 480, 1080), { width: 640, height: 480 });
  assert.deepEqual(videoSize(319, 239, 0), { width: 318, height: 238 });
});

test("Bitrate accounts for source bitrate, target resolution and user quality", () => {
  const pixels = 1920 * 1080;
  const standard = videoBitrate(pixels, 30, 10_000_000, 60);
  assert.ok(videoBitrate(pixels, 30, 10_000_000, 80) > standard);
  assert.ok(videoBitrate(1280 * 720, 30, 10_000_000, 60) < standard);
  assert.equal(videoBitrate(pixels, 30, 800_000, 60), 480_000);
  assert.equal(videoBitrate(pixels, Infinity, 0, 60), standard);
});

for (const format of [
  new Mp4OutputFormat({ fastStart: false }),
  new WebMOutputFormat(),
]) {
  test(`${format.mimeType} header rewrites preserve packets across output chunks`, async () => {
    const { target, toBlob } = videoTarget(format.mimeType);
    const output = new Output({ format, target });
    const source = new EncodedVideoPacketSource("vp8");
    output.addVideoTrack(source);
    await output.start();
    // Synthetic packets exercise the container writer without a browser or a codec.
    const data = new Uint8Array(1024 * 1024);
    const decoderConfig = { codec: "vp8", codedWidth: 640, codedHeight: 360 };
    for (let i = 0; i < 6; i++) {
      data[data.length - 1] = i + 1;
      await source.add(new EncodedPacket(data.slice(), "key", i, 1), {
        decoderConfig,
      });
    }
    await output.finalize();

    const blob = toBlob();
    assert.equal(blob.type, format.mimeType);
    const input = openVideo(blob);
    try {
      const track = await input.getPrimaryVideoTrack();
      assert.equal(await input.computeDuration(), 6);
      const markers = [];
      for await (const packet of new EncodedPacketSink(track).packets()) {
        markers.push(packet.data.at(-1));
      }
      assert.deepEqual(markers, [1, 2, 3, 4, 5, 6]);
    } finally {
      input.dispose();
    }
  });
}
