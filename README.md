# MotoRush — Pacific Coast

A three-lap browser race on a 2.57 km coastal circuit. The player and seven AI riders enter the first turn at 130 km/h. Hold **W** to start accelerating. Take the inside line, use short bursts of nitro, and time attacks as rivals draw alongside.

## Run locally

Use a current browser with WebGL 2, WebAssembly and Web Audio. Development was tested with Node 24, stable Rust, the wasm32 target and wasm-pack. Install dependencies once from the repository root.

```sh
npm install
rustup target add wasm32-unknown-unknown
cargo install wasm-pack --locked
```

The repository also includes a pnpm lockfile for reproducible installs with `pnpm install --frozen-lockfile`. Use one package manager for dependency installation.

```sh
npm run build:wasm && npm run dev
```

Open [localhost:3456](http://localhost:3456) or the local URL printed by Next.js. Rebuild the WASM module after changing the Rust sources. The generated bindings and binary are included in `src/engine`, so a frontend-only session can start with `npm run dev`.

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

On touchscreens, tap **Start race**, then hold **Gas**. The circular controls support simultaneous steering, throttle and attacks. Tap the weapon and item slots to switch or use them. Sound starts on user interaction.

The red bar shows health, amber shows stamina, and blue shows nitro. A crash briefly dismounts the rider before automatic recovery. Attacks cost stamina, which recovers between swings. Shift your weight into corners to counter outward drift. Input follows the local track direction, so you control the line while the bike follows the circuit.

| Pickup | Effect |
| --- | --- |
| Cyan bolt | A timed boost and extra nitro |
| Orange drop | An oil slick that reduces traction for the next rival |
| Purple pulse | An EMP that stuns nearby rivals |
| Green cross | Repairs damage and briefly shields the rider |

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
│   │   ├── page.tsx        Game entry point and client lifetime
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
│   │   ├── simulation.ts   Typed memory views and pose interpolation
│   │   ├── session.ts      Controls and race lifecycle
│   │   ├── audio.ts        Oscillators, filters, noise and effects
│   │   ├── Viewport.tsx    React Three Fiber canvas and post-processing
│   │   ├── Hud.tsx         Menus, loadout and controls
│   │   ├── instruments.tsx Map, tags, telemetry and gauges
│   │   ├── game.css        Responsive HUD styling
│   │   └── render/
│   │       ├── scene.ts    Chase camera, effects and animation clock
│   │       ├── geometry.ts Mesh batching and resource disposal
│   │       ├── horizon.ts  Sky, water and environment lighting
│   │       ├── coast.ts    Track mesh, cliffs, palms, skyline and barriers
│   │       ├── finish.ts   Finish gantry and painted checkers
│   │       ├── asphalt.ts  Road wear, normal and roughness maps
│   │       ├── motorcycle.ts
│   │       ├── rider.ts    Helmet and articulated rider
│   │       └── effects.ts  Particles, pickups and camera effects
│   ├── components/         Existing lab components
│   ├── lib/                Existing lab loader
│   └── wasm/               Existing lab WASM module
├── tests/wasm.test.mjs
├── docs/wasm-lab.md
├── public/                 Existing lab artwork
└── rust-wasm/              Existing lab Rust crate
```

## Simulation and rendering

The Rust engine advances in 1/120 s steps. A single call to `Race.advance` supplies elapsed seconds, held inputs and newly pressed inputs. It latches short presses across sub-tick frames, limits catch-up to 250 ms, and returns a fractional tick for interpolation. The game pauses when the page loses focus.

The two alternating snapshots live in WASM linear memory. `state_ptr()` returns a byte offset, `state_size()` counts floats **per snapshot**, and `current()` selects the newest view. Both views remain valid across resets. The client rebinds them if memory grows and releases the Rust instance when the page unmounts.

| Float offsets in each snapshot | Values |
| --- | --- |
| 0–7 | Time, position, circuit length, total laps, finish time, pickup count, hit-stop, road half-width |
| 8–263 | Eight 32-float bike records in player-first order |
| 264–407 | Thirty-six pickup records with distance, lateral offset, kind and respawn timer |
| 408–431 | Eight oil records with distance, lateral offset and remaining lifetime |

The bike field order is defined in `Field` in `src/game/simulation.ts` and written by `Race::write_state`. World positions use metres, speeds use metres per second, rotations use XYZW quaternions and timers use seconds. The renderer interpolates positions, slerps rotations, and uses discrete events from the newest snapshot. The road, AI, minimap and camera share the same table of 1,536 samples.

All in-race models, maps, scenery and audio are generated locally. The HUD uses Tailwind, locally bundled Barlow fonts and Lucide icons. The post-processing chain uses ACES filmic tone mapping, multiscale bloom, a vignette, radial speed blur and impact color separation. The canvas adjusts its internal resolution under load. The DOM HUD stays at display resolution.

## Verification

```sh
npm run test:engine
npm run build:wasm
npm run test:wasm
npm run lint
npm run build
npm start
```

The tests cover fixed-step consistency, short inputs, attack timing, hit-stop, items, recovery, contiguous memory views, unit quaternions and a winning race replay. Frame rate depends on screen resolution, browser refresh rate and GPU. The 120 Hz simulation rate is independent of the display rate.

The previous lab and arena remain available at [the lab](http://localhost:3456/lab) and [the arena](http://localhost:3456/arena). Use `npm run build:lab` to rebuild their separate module. See [WASM lab documentation](docs/wasm-lab.md).
