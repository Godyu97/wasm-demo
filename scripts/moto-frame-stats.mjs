// Read existing SurfaceFlinger presentation timestamps. No root, APK changes,
// global latency reset or profiling code in the render loop.
import { execFileSync } from "node:child_process";
import { setTimeout as sleep } from "node:timers/promises";

const [device, duration = "60"] = process.argv.slice(2);
const seconds = Number(duration);
if (!device || !Number.isFinite(seconds) || seconds <= 0) {
  throw new Error("Usage: pnpm profile:moto:android <adb-serial> [seconds]");
}
const surface = (args) => execFileSync("adb", ["-s", device, "shell", "dumpsys SurfaceFlinger " + args], {
  encoding: "utf8",
  timeout: 5000,
});
const layer = surface("--list").split("\n")
  .map((s) => s.replace(/^RequestedLayerState\{/, "").split(" parent=")[0].trim())
  .map((s) => s.match(/^[\w .:/-]*SurfaceView\[dev\.wasmdemo\.lab\/[^\]'\n]+\](?:\(BLAST\))?#\d+/)?.[0])
  .filter(Boolean)
  .sort((a, b) => Number(b.includes("(BLAST)")) - Number(a.includes("(BLAST)")))[0];
if (!layer) throw new Error("Open a Moto race before measuring the game SurfaceView.");

function read() {
  const [period, ...rows] = surface("--latency '" + layer + "'").trim().split("\n");
  const times = rows.map((row) => Number(row.trim().split(/\s+/)[1]))
    .filter((t) => t > 0 && t < 9e18).sort((a, b) => a - b);
  if (!Number(period) || !times.length) throw new Error("No presentation timestamps. Check the surface and device support.");
  return { period: Number(period), times };
}

const initial = read();
let last = initial.times.at(-1);
const intervals = [];
const start = performance.now();
while (performance.now() - start < seconds * 1000) {
  await sleep(Math.min(500, seconds * 1000 - (performance.now() - start)));
  const { times, period } = read();
  if (Math.abs(period - initial.period) > initial.period * 0.01) throw new Error("Refresh rate changed during the run.");
  if (times[0] > last) throw new Error("Lost frames between polls. Repeat with a stable ADB connection.");
  for (const t of times) {
    if (t <= last) continue;
    intervals.push((t - last) / 1e6);
    last = t;
  }
}
if (!intervals.length) throw new Error("No new frames. Resume the race and retry.");
intervals.sort((a, b) => a - b);
const n = intervals.length;
const percentile = (p) => +intervals[Math.ceil(n * p) - 1].toFixed(2);
console.table({
  frames: n,
  refreshHz: +(1e9 / initial.period).toFixed(2),
  fps: +(n * 1000 / intervals.reduce((a, b) => a + b)).toFixed(2),
  p50Ms: percentile(.5),
  p95Ms: percentile(.95),
  p99Ms: percentile(.99),
  maxMs: percentile(1),
  overOneAndHalfPeriods: intervals.filter((t) => t > initial.period * 1.5e-6).length,
});
