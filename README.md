# MotoRush — Neon Overdrive

Race seven rivals over three laps. Start with **Quick race** or hold **W**. Pick a route in **Track select**, then drag the bike in **Garage** to preview six paint finishes, six neon colors and four starting weapons. Steering controls your line relative to the circuit. Time your strikes as rivals draw alongside.

| Circuit | Length | Racing line |
| --- | ---: | --- |
| Pacific Coast · Neon Dusk | 2.57 km | Follow the chevrons around the cliffs. |
| Neo-Kowloon Megaway | 3.20 km | Brake before tight turns and tunnel entrances. |
| Orbital Spire Circuit | 3.80 km | Nitro over a crest extends the jump. Steering is reduced until touchdown. |

Pause to inspect the speed trace, peak speed, completed laps and knockdowns. A finishing blow with a weapon or EMP counts as a knockdown. Finishing a race saves the best lap and total time for that route. Settings, bike colors and loadout stay in this browser under `motorush.v1`. Private sessions without writable storage keep them in memory.

## Run locally

Use a current browser with WebGL 2, WebAssembly and Web Audio. Development was tested with Node 24, stable Rust, the wasm32 target and wasm-pack. Install dependencies once from the repository root.

```sh
pnpm install --frozen-lockfile
rustup target add wasm32-unknown-unknown
cargo install wasm-pack --locked
```

```sh
pnpm build:wasm && pnpm dev
```

Open [localhost:3456](http://localhost:3456) or the local URL printed by Next.js. Rebuild the WASM module after changing the Rust sources. The generated bindings and binary are included in `src/engine`, so a frontend-only session can start with `pnpm dev`.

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

On touchscreens, tap **Quick race**, then hold **Gas**. The circular controls support simultaneous steering, throttle and attacks. Tap the weapon and item slots to switch or use them. Sound starts on user interaction.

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
.
├── package.json
├── pnpm-lock.yaml
├── pnpm-workspace.yaml
├── next.config.ts
├── tsconfig.json
├── eslint.config.mjs
├── AGENTS.md
├── README.md
├── rust-engine/
│   ├── Cargo.toml
│   ├── Cargo.lock
│   └── src/
│       ├── lib.rs          Race clock, contacts, ranking and WASM ABI
│       ├── track.rs        Closed Catmull–Rom circuit, distance and curvature
│       ├── physics.rs      Steering, suspension pitch, tire slip and nitro
│       ├── combat.rs       Move timing, directional hitboxes and damage
│       ├── items.rs        Collectibles, oil and area effects
│       ├── ai.rs           Passing, avoidance, attacks and pacing
│       └── tests.rs        Native simulation tests
├── src/
│   ├── app/
│   │   ├── page.tsx        Page metadata and game entry point
│   │   ├── layout.tsx
│   │   ├── globals.css
│   │   ├── icon.svg
│   │   ├── lab/            Existing WASM lab at /lab
│   │   └── arena/          Existing arena at /arena
│   ├── engine/             wasm-pack web output
│   │   ├── package.json
│   │   ├── rust_engine.js
│   │   ├── rust_engine.d.ts
│   │   ├── rust_engine_bg.wasm
│   │   └── rust_engine_bg.wasm.d.ts
│   ├── game/
│   │   ├── Game.tsx        Client lifecycle and pointer input
│   │   ├── simulation.ts   Typed memory views and pose interpolation
│   │   ├── session.ts      Controls and race lifecycle
│   │   ├── audio.ts        Oscillators, filters, noise and effects
│   │   ├── Viewport.tsx    React Three Fiber canvas and post-processing
│   │   ├── Hud.tsx         Menus, loadout and controls
│   │   ├── instruments.tsx Map, tags, telemetry and gauges
│   │   ├── game.css        Responsive HUD styling
│   │   └── render/
│   │       ├── scene.ts    Race scene and animation clock
│   │       ├── chase.ts    Bend preview, bank, boost and landing response
│   │       ├── art.ts      Stage texture loading, decoded image cache and fallbacks
│   │       ├── garage.ts   Showroom and holographic circuit preview
│   │       ├── geometry.ts Mesh batching and resource disposal
│   │       ├── horizon.ts  Sky, water and environment lighting
│   │       ├── coast.ts    Track mesh, cliffs, palms, skyline and barriers
│   │       ├── architecture.ts Facades, towers, signs and flight rings
│   │       ├── finish.ts   Finish gantry and painted checkers
│   │       ├── asphalt.ts  Road wear, normal and roughness maps
│   │       ├── bodywork.ts Fairings, windscreen, lighting and tail
│   │       ├── livery.ts   Paint graphics, carbon weave, tire and brake textures
│   │       ├── motorcycle.ts
│   │       ├── rider.ts    Helmet and articulated rider
│   │       ├── impact.ts   Contact flashes, sparks, debris and tire spray
│   │       └── effects.ts  Lens effects, airflow, pickups and trails
│   ├── components/         Existing lab components
│   ├── lib/                Existing lab loader
│   └── wasm/               Existing lab WASM module
├── tests/wasm.test.mjs
├── docs/moto-art.md       Art direction, asset credits and generation prompts
├── docs/wasm-lab.md
├── public/moto/            Local WebP textures for the garage and races
└── rust-wasm/              Existing lab Rust crate
```

## Simulation and rendering

The Rust engine advances in 1/120 s steps. A single call to `Race.advance` supplies elapsed seconds, held inputs and newly pressed inputs. It latches short presses across sub-tick frames, limits catch-up to 250 ms, and returns a fractional tick for interpolation. The game pauses when the page loses focus.

Call `Race.configure(trackId, weaponId)` before a race. Track IDs follow the table above starting at zero. Rebind both views and the road table after changing circuits. `reset()` preserves the configured track and weapon. Read `lap_time(index)` in seconds (zero-based), `top_speed()` in m/s and `knockdowns()` for telemetry.

The two alternating snapshots live in WASM linear memory. `state_ptr()` returns a byte offset, `state_size()` counts floats **per snapshot**, and `current()` selects the newest view. Both views remain valid across resets. The client rebinds them if memory grows and releases the Rust instance when the page unmounts.

| Float offsets in each snapshot | Values |
| --- | --- |
| 0–7 | Time, position, circuit length, total laps, finish time, pickup count, hit-stop, road half-width |
| 8–263 | Eight 32-float bike records in player-first order |
| 264–407 | Thirty-six pickup records with distance, lateral offset, kind and respawn timer |
| 408–431 | Eight oil records with distance, lateral offset and remaining lifetime |

The bike field order is defined in `Field` in `src/game/simulation.ts` and written by `Race::write_state`. World positions use metres, speeds use metres per second, rotations use XYZW quaternions and timers use seconds. The renderer interpolates positions, slerps rotations, and uses discrete events from the newest snapshot. The road, AI, minimap and camera share the same table of 1,536 samples.

The event mask includes `BumpLeft` (1024) and `BumpRight` (2048). They indicate the contact side on each bike when riders close at speed. Sustained contact emits once per pair until the riders separate. These cosmetic events leave health and hit-stop unchanged.

The bikes and circuits combine procedural geometry and Canvas graphics with locally bundled WebP textures. The garage preloads the selected circuit. See the [art direction, sources and prompts](docs/moto-art.md) for details. Audio is synthesized in the browser. The HUD uses Tailwind, locally bundled Barlow fonts and Lucide icons. The post-processing chain uses ACES filmic tone mapping, multiscale bloom, a vignette, radial speed blur and impact color separation. The canvas adjusts its internal resolution under load. The DOM HUD stays at display resolution.

## Verification

```sh
pnpm test:engine
pnpm build:wasm
pnpm test:wasm
pnpm lint
pnpm build
pnpm start
```

The tests cover fixed-step consistency, short inputs, attack timing, hit-stop, items, recovery, contiguous memory views, unit quaternions and a winning race replay. Frame rate depends on screen resolution, browser refresh rate and GPU. The 120 Hz simulation rate is independent of the display rate.

The previous lab and arena remain available at [the lab](http://localhost:3456/lab) and [the arena](http://localhost:3456/arena). Use `pnpm build:lab` to rebuild their separate module. See [WASM lab documentation](docs/wasm-lab.md).

### Browser measurements before the texture update

Production build, headless Chrome with ANGLE Vulkan on Intel UHD 770 (RPL-S), 1920 × 1080 CSS viewport, device scale 1, High ceiling and adaptive quality. Each run held W, K and L from the start, warmed up for five seconds and sampled animation frames for 60 seconds. The last column is the internal canvas width at the end of the sample. The HUD remained at viewport resolution.

| Route | Mean FPS | P95 frame interval | Draw calls per frame | End width |
| --- | ---: | ---: | ---: | ---: |
| Pacific Coast | 55.0 | 28.4 ms | 56–93 | 1305 px |
| Neo-Kowloon | 55.1 | 26.6 ms | 46–80 | 1920 px |
| Orbital Spire | 56.4 | 21.7 ms | 41–81 | 1305 px |

These initial runs preceded the final road geometry culling and jump tuning. A second 60-second Orbital Spire run after those changes measured 56.8 FPS, 20.4 ms P95, 44–76 calls and a final width of 1401 px. The observed draw counts met the sub-100 budget. Sustained 60 FPS remains a target. Mobile touch layouts were exercised in Chrome emulation. Physical phones and high-refresh discrete GPUs still need measurements.

To repeat the sample, launch the production build, select a route and hold the controls above. Inspect the WebGL renderer to confirm hardware acceleration. Run the following in the browser console and return focus to the game before the five-second warmup ends.

```js
setTimeout(async () => {
  const canvas = document.querySelector("canvas");
  const intervals = [], calls = [];
  const start = performance.now();
  let last = start;
  while (last - start < 60000) {
    await new Promise(resolve => requestAnimationFrame(resolve));
    const now = performance.now();
    intervals.push(now - last);
    calls.push(Number(canvas.dataset.calls));
    last = now;
  }
  intervals.sort((a, b) => a - b);
  console.table({
    fps: intervals.length * 1000 / (last - start),
    p95: intervals[Math.floor(intervals.length * 0.95)],
    minCalls: Math.min(...calls), maxCalls: Math.max(...calls),
    width: canvas.width
  });
}, 5000);
```
