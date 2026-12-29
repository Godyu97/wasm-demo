# MotoRush — Neon Overdrive

Hold **W** to start a quick race against seven rivals. Tap **K** when the countdown shows **1** for a launch boost. Follow the turquoise arrows and brake when they turn orange. Each of the ten gates per lap repairs the bike and adds nitro. Consecutive gates extend the boost. Follow a rival closely until the draft meter fills, then pull out and pass them within 2.4 seconds to earn another boost.

| Event | How to play |
| --- | --- |
| Quick race | Start with one lap on Street difficulty. Open **Track select** to choose one to three laps and Street, Pro or Elite rivals. |
| Neon Cup | Race two laps each on Pacific Coast, Neo-Kowloon and Orbital Spire. Points from first to eighth are 15, 12, 10, 8, 6, 4, 2 and 1. The most recent finish breaks ties. Resume between rounds at the same difficulty. A top-three overall finish unlocks Solar gold paint. |
| Time trial | Run one solo lap without rivals or pickups. Aim for bronze, silver or gold. Your best run becomes a ghost on the next attempt. The live gap compares elapsed times at the same distance. |

Drag the bike in **Garage** to preview the paint and lights. Choose a starting weapon and a setup. **Grip** improves braking and cornering, **Sprint** favors straight-line speed and **Balanced** combines both. Use the language button at the top right to switch between English and Simplified Chinese.

| Circuit | Length | Racing line |
| --- | ---: | --- |
| Pacific Coast · Neon Dusk | 2.57 km | Follow the chevrons around the cliffs. |
| Neo-Kowloon Megaway | 3.20 km | Brake before tight turns and tunnel entrances. |
| Orbital Spire Circuit | 3.80 km | Nitro over a crest extends the jump. Steering is reduced until touchdown. |
| Mount Fuji · First Light | 3.45 km | Set up early for the uphill switchbacks between the torii gates. |
| Li River · Jade Mist | 3.05 km | Ease off the throttle and change direction smoothly through linked S-bends. |
| The Bund · After Dark | 4.10 km | Build speed under the illuminated bridge cables, then brake for the chicane. |
| Brooklyn Bridge · Golden Hour | 3.65 km | Carry speed across the river and move inside before the bridge exit. |

Quick races and time trials support all seven tracks. The four world routes are fictional closed courses inspired by real landscapes. The garage card opens a gallery with route shapes, distances, elevation ranges and personal records. Existing three-track saves keep their original indices.

The corner display gives direction, suggested speed in km/h and distance to the apex. Red signals that braking should begin based on current speed and bike setup. Lean toward the inside at close to the suggested speed to earn 12 nitro. Each scored bend counts once per lap. The pause and results screens show how many you hit.

Pause to inspect the speed trace, peak speed, completed laps, gates, passes and knockdowns. A finishing blow with a weapon or EMP counts as a knockdown. The browser keeps the original settings and three-lap records in `motorush.v1`, progress and other records in `motorush.series.v1`, and each circuit's ghost in `motorush.ghost.v1.<trackId>`. If storage is unavailable the game keeps progress in memory for this session.

## Android

Open [apps/android/](apps/android/) in Android Studio or run `apps/android/gradlew -p apps/android assembleDebug` (also available as `pnpm android:debug`) after installing the [Rust targets and Android tools](docs/android.md). Rust Arcade includes image and video compression, a Rapier sandbox, Arena and MotoRush. The Android build generates native libraries and Kotlin bindings without Node.js.

## Run locally

Use a current browser with WebGL 2, WebAssembly and Web Audio. Run commands from the repository root with Node 24 and pnpm 12.14.0. Both WASM modules are checked in, so frontend-only development needs just two commands.

```sh
pnpm install --frozen-lockfile
pnpm dev
```

Open the [module menu](http://127.0.0.1:3456/) or go directly to [MotoRush](http://127.0.0.1:3456/moto). The root scripts forward Web commands to `@wasm-demo/web`. Put Next.js environment files in `apps/web/`.

For Rust changes, install stable Rust and the WebAssembly tools once, then rebuild the affected modules.

```sh
rustup target add wasm32-unknown-unknown
cargo install wasm-pack --locked
pnpm build:wasm  # crates/engine → apps/web/src/generated/engine
pnpm build:lab   # crates/core + crates/bindings-wasm → apps/web/src/generated/lab
```

Commit the regenerated binaries, JavaScript and type declarations with the source changes. The two wasm-pack commands use separate Cargo profiles. Their output paths are relative to the crate directories.

For multiplayer, `pnpm gen:tls:moto` generates local certificates in `crates/server/certs/`. Run `pnpm dev:server` for the WebSocket server or `pnpm build:server` for the release binary. See [multiplayer setup](docs/moto-multiplayer-protocol.md#6-tls--lan-deployment-httpsfedoralocal3457).

## Controls

| Action | Input |
| --- | --- |
| Accelerate / brake | W / S or ↑ / ↓ |
| Steer and lean | A / D or ← / → |
| Attack left / right | J / L or left / right mouse button |
| Switch between fist, kick, chain and bat | Q |
| Hold nitro | K or Shift |
| Use the equipped pickup | E or Space |
| Pause or resume | Escape or P |
| Open controls / toggle sound | H / M |
| Start or race again | Enter or the on-screen button |

Touchscreens start with automatic throttle. Tap the lightning bolt on **1** to launch. Slide a thumb across the arrows to steer, staying near the centre for small corrections. Slide your other thumb between pedals to change actions without lifting. Tap the weapon and item slots to switch or use them. **Settings** offers mirrored controls, three steering sensitivity levels, manual throttle and an option to hide the racing line and brake cues.

On a standard gamepad, use the D-pad to move through buttons, **A** to select and **B** to go back. Steer with the left stick, accelerate with **RT** and brake with **LT**. **A** boosts, **LB** and **RB** attack, **X** uses the pickup and **Y** switches weapons. Press **Start** to pause or resume.

The red bar shows health, amber shows stamina, and blue shows nitro. A crash briefly dismounts the rider before automatic recovery. Attacks cost stamina, which recovers between swings. Shift your weight into corners to counter outward drift. Input follows the local track direction, so you control the line while the bike follows the circuit.

| Pickup | Effect |
| --- | --- |
| Cyan bolt | A timed boost and extra nitro |
| Orange drop | An oil slick that reduces traction for the next rival |
| Purple pulse | An EMP that stuns nearby rivals |
| Green cross | Repairs damage and briefly shields the rider |

## Settings

Select any driving or combat action to capture a key. Escape cancels recording. Reset keys restores the table above. Adjust engine, music and effects independently. Audio begins with a user gesture. Touch opacity ranges from 20% to 100%.

| Graphics ceiling | Pixel ratio cap | Bloom levels | Road lighting |
| --- | ---: | ---: | --- |
| Low | 0.85 | 2 | Environment and player contact shadow |
| Medium | 1.00 | 3 | Neon streaks and rider shadows |
| High | 1.35 | 4 | Local light and shadow texture |
| Overdrive | 1.75 | 5 | Longer reflections, denser rain and sparks |

The default is High on desktop and Medium for coarse pointers. Sustained slow frames lower internal resolution first, then effect quality. The selected ceiling is restored gradually as frame times recover. The HUD stays at display resolution.

The chase camera looks into corners and banks with the rider. Nitro widens the view, brightens the twin exhausts and lights the road. The operating system's reduced motion preference softens the camera movement, blur and impact effects.

## Project structure

```text
wasm-demo/
├── apps/
│   ├── web/                     @wasm-demo/web · Next.js App Router
│   │   ├── src/
│   │   │   ├── app/             Module menu, /moto, /lab and /arena
│   │   │   ├── components/      Shared UI and physics demo
│   │   │   ├── game/            Input, race lifecycle, HUD, audio and progression
│   │   │   │   ├── net/         WebSocket client, protocol and remote simulation
│   │   │   │   └── render/      Three.js scenes, bikes, tracks and effects
│   │   │   ├── generated/       wasm-pack output for engine/ and lab/
│   │   │   └── lib/wasm.ts      Lazy loader for Lab and Arena
│   │   ├── public/              Web-only files and synchronized artwork
│   │   ├── next.config.ts
│   │   ├── tsconfig.json
│   │   ├── eslint.config.mjs
│   │   └── package.json         Web dependencies and Next.js scripts
│   └── android/                  Kotlin, Compose, OpenGL ES and Gradle Wrapper
├── crates/
│   ├── core/                    lab-core · image compression, physics and Arena
│   ├── engine/                  rust-engine · 120 Hz racing simulation and WASM API
│   ├── server/                  rust-server · authoritative multiplayer and TLS
│   ├── bindings-wasm/           rust-wasm · browser bindings for lab-core
│   └── bindings-android/        rust-android · UniFFI bindings and generator
├── assets/
│   ├── svg/                     Shared illustrations
│   └── moto/                    WebP textures and route atlases
├── scripts/                     Asset sync, local certificates and profiling
├── tests/                       Node tests and shared media fixtures
├── docs/                        Platform guides, art credits, protocol and benchmarks
├── openspec/                    Specs and changes
├── .agents/                     Project skills
├── AGENTS.md
├── Cargo.toml                   Cargo workspace, shared dependencies and profiles
├── Cargo.lock
├── package.json                 Root development, build and test commands
├── pnpm-workspace.yaml
└── pnpm-lock.yaml
```

### Shared assets

Edit the originals in [assets/svg/](assets/svg/) and [assets/moto/](assets/moto/). Run `pnpm sync:assets`, then `pnpm sync:assets:check` to compare the platform copies with their sources without writing files.

| Source | Web destination | Android destination |
| --- | --- | --- |
| `assets/svg/art_*.svg` | `apps/web/public/art/` | VectorDrawable XML in `apps/android/app/src/main/res/drawable/` |
| `assets/moto/*.webp` | `apps/web/public/moto/` | `apps/android/app/src/main/assets/` |

Commit the generated Android XML with SVG changes so Android Studio can build without Node.js. Git ignores the byte-for-byte copies. Web development and production builds refresh the Web files, and Gradle syncs textures before native builds. The Web URLs remain `/art/…` and `/moto/…`. Keep platform-specific files such as `apps/web/public/lab.svg` outside the managed file patterns.

## Simulation and rendering

The Rust engine advances in 1/120 s steps. A single call to `Race.advance` supplies elapsed seconds, held inputs and newly pressed inputs. It latches short presses across sub-tick frames, limits catch-up to 250 ms, and returns a fractional tick for interpolation. The game pauses when the page loses focus.

Call `Race.configure(trackId, weaponId)`, `setup(tune)` and `contest(level, laps, solo)` before a race. Track IDs follow the table above starting at zero. A fresh instance using only `configure` supports the original rolling start. `contest` selects a standing start and forces solo races to one lap. `axes(steer, throttle, brake)` accepts signed steering and unsigned trigger values. Rebind both views and the road table after changing circuits. `reset()` keeps the race rules, setup, track and weapon. Read `lap_time(index)` in seconds (zero-based), `top_speed()` in m/s and `knockdowns()` for telemetry.

The two alternating snapshots live in WASM linear memory. `state_ptr()` returns a byte offset, `state_size()` counts floats **per snapshot**, and `current()` selects the newest view. Both views remain valid across resets. The client rebinds them if memory grows and releases the Rust instance when the page unmounts.

| Float offsets in each snapshot | Values |
| --- | --- |
| 0–7 | Time, position, circuit length, total laps, finish time, pickup count, hit-stop, road half-width |
| 8–263 | Eight 32-float bike records in player-first order |
| 264–407 | Thirty-six pickup records with distance, lateral offset, kind and respawn timer |
| 408–431 | Eight oil records with distance, lateral offset and remaining lifetime |

The bike field order is defined by `Field` in `apps/web/src/game/types.ts` and written by `Race::write_state`. World positions use metres, speeds use metres per second, rotations use XYZW quaternions and timers use seconds. The renderer interpolates positions, slerps rotations, and uses discrete events from the newest snapshot. The road, AI, minimap and camera share the same table of 1,536 samples.

The event mask includes `BumpLeft` (1024) and `BumpRight` (2048). They indicate the contact side on each bike when riders close at speed. Sustained contact emits once per pair until the riders separate. These cosmetic events leave health and hit-stop unchanged.

`Gate` (4096), `Draft` (8192), `Pass` (16384), `Launch` (32768) and `Apex` (65536) trigger the HUD and audio cues. The line, map and gate visuals read gate locations from the Rust course definitions. `turn_speed()` gives a signed km/h target (negative left, positive right, zero when clear). `turn_distance()` reports metres and `brake_now()` includes reaction time. `turn_count()` gives the number of scored bends per lap and `clean_turns()` counts successes across the race.

The bikes and circuits combine procedural geometry and Canvas graphics with locally bundled WebP textures. The garage preloads the selected circuit. See the [art direction, sources and prompts](docs/moto-art.md) for details. Audio is synthesized in the browser. The HUD uses Tailwind, locally bundled Barlow fonts and Lucide icons. The post-processing chain uses ACES filmic tone mapping, multiscale bloom, a vignette, radial speed blur and impact color separation. The canvas adjusts its internal resolution under load. The DOM HUD stays at display resolution.

## Verification

```sh
cargo test --workspace --locked
pnpm build:wasm
pnpm build:lab
pnpm sync:assets
pnpm sync:assets:check
pnpm test:moto
pnpm lint
pnpm build
pnpm start
```

The tests cover fixed-step consistency, short inputs, attack timing, hit-stop, items, recovery, contiguous memory views, unit quaternions and a winning race replay. They also check standing starts, analog inputs, vehicle setups, gate chains, drafting, solo and cup rules, save recovery, scoring, medals and ghost interpolation. The 120 Hz simulation rate is independent of the display rate.

`pnpm test:moto` runs all Node tests in `tests/*.test.mjs`, including online racing, partial GPU uploads, asset sync, Lab and video. For focused checks, use `pnpm test:engine`, `pnpm test:server`, `pnpm test:wasm` or `pnpm test:lab`. Run `pnpm test:android` for native unit tests and lint. See [Moto measurements](docs/moto-performance.md) for the comparison and [Android verification](docs/android.md#摩托竞速回归检查) for the device checks.

The previous lab and arena remain available at [the lab](http://127.0.0.1:3456/lab) and [the arena](http://127.0.0.1:3456/arena). Use `pnpm build:lab` to rebuild their separate module. See [WASM lab documentation](docs/wasm-lab.md).

### Browser measurements before the texture update

Production build, headless Chrome with ANGLE Vulkan on Intel UHD 770 (RPL-S), 1920 × 1080 CSS viewport, device scale 1, High ceiling and adaptive quality. Each run held W, K and L from the start, warmed up for five seconds and sampled animation frames for 60 seconds. The last column is the internal canvas width at the end of the sample. The HUD remained at viewport resolution.

| Route | Mean FPS | P95 frame interval | Draw calls per frame | End width |
| --- | ---: | ---: | ---: | ---: |
| Pacific Coast | 55.0 | 28.4 ms | 56–93 | 1305 px |
| Neo-Kowloon | 55.1 | 26.6 ms | 46–80 | 1920 px |
| Orbital Spire | 56.4 | 21.7 ms | 41–81 | 1305 px |

These initial runs preceded the final road geometry culling and jump tuning. A second 60-second Orbital Spire run after those changes measured 56.8 FPS, 20.4 ms P95, 44–76 calls and a final width of 1401 px. The observed draw counts met the sub-100 budget. Sustained 60 FPS remains a target. Mobile touch layouts were exercised in Chrome emulation. Physical phones and high-refresh discrete GPUs still need measurements.

### Measuring a race

Launch the production build, select three laps and check the WebGL renderer for hardware acceleration. Run the following in the browser console, return focus to the game and hold W, K and L before the five-second warmup ends. Compare runs with matching internal resolution and quality. Callback intervals include browser scheduling. Draw calls are sampled about once per second.

```js
setTimeout(async () => {
  const canvas = document.querySelector(".rush canvas");
  const intervals = [], calls = [], widths = new Set(), tiers = new Set();
  let previous = window.__motoStats, changes = 0, width = canvas.width;
  const nextFrame = () => new Promise(resolve => requestAnimationFrame(resolve));
  let stamp = await nextFrame();
  const start = performance.now();
  let last = start, pixels = 0, rafOver25ms = 0;
  while (last - start < 60000) {
    const next = await nextFrame();
    const now = performance.now();
    intervals.push(now - last);
    if (next - stamp > 25) rafOver25ms++;
    stamp = next;
    pixels += canvas.width * canvas.height;
    if (width !== canvas.width) changes++;
    width = canvas.width;
    widths.add(width);
    const stats = window.__motoStats;
    if (stats && stats !== previous) {
      previous = stats;
      calls.push(stats.calls);
      tiers.add(stats.tier);
    }
    last = now;
  }
  intervals.sort((a, b) => a - b);
  console.table({
    fps: intervals.length * 1000 / (last - start),
    p95: intervals[Math.ceil(intervals.length * 0.95) - 1],
    p99: intervals[Math.ceil(intervals.length * 0.99) - 1],
    over25ms: intervals.filter(t => t > 25).length,
    rafOver25ms, frames: intervals.length, meanPixels: Math.round(pixels / intervals.length),
    minCalls: calls.length ? Math.min(...calls) : null,
    maxCalls: calls.length ? Math.max(...calls) : null,
    widths: [...widths].join(", "), tiers: [...tiers].join(", "), changes
  });
}, 5000);
```
