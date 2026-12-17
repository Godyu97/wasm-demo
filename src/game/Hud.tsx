import { useCallback, useState } from "react";
import {
  ArrowLeft,
  ArrowRight,
  ChevronsRight,
  CircleDashed,
  Cross,
  Droplet,
  Footprints,
  HandFist,
  Keyboard,
  Link as Chain,
  Pause,
  Wrench,
  Settings,
  Map as MapIcon,
  Radio,
  RotateCcw,
  Volume2,
  VolumeX,
  X,
  Zap,
} from "lucide-react";
import { type Session, type Mode, actions, circuits, editions, paint, neon } from "./session";
import { Instruments, raceTime } from "./instruments";
import { Control as C, items, weapons } from "./simulation";

function Bat() {
  return (
    <svg
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      <path d="M3 21 9 15C10 14 16 4 18 3c3-2 6 1 4 4-2 2-11 7-12 9l-6 6M2 20l3 3" />
    </svg>
  );
}
const weaponIcons = [HandFist, Footprints, Chain, Bat],
  itemIcons = [CircleDashed, Zap, Droplet, Radio, Cross];

function TouchControls({ session }: { session: Session }) {
  const controls = [
    { key: C.Left, name: "Steer left", icon: <ArrowLeft /> },
    { key: C.Right, name: "Steer right", icon: <ArrowRight /> },
    {
      key: C.StrikeLeft,
      name: "Attack left",
      icon: (
        <>
          <HandFist />L
        </>
      ),
    },
    {
      key: C.StrikeRight,
      name: "Attack right",
      icon: (
        <>
          R<HandFist />
        </>
      ),
    },
    { key: C.Brake, name: "Brake", icon: "Brake" },
    { key: C.Gas, name: "Throttle", icon: "Gas" },
    { key: C.Nitro, name: "Nitro", icon: <Zap /> },
  ];
  return (
    <div
      style={{ opacity: session.config.opacity / 100 }}
      className="touchControls absolute inset-0 pointer-events-none"
    >
      {controls.map((c) => (
        <button
          key={c.key}
          aria-label={c.name}
          onPointerDown={(e) => {
            e.currentTarget.setPointerCapture(e.pointerId);
            session.input(c.key, true);
          }}
          onLostPointerCapture={() => session.input(c.key, false)}
        >
          {c.icon}
        </button>
      ))}
    </div>
  );
}

export function Brand() {
  return (
    <div className="wordmark">
      <h1>
        MOTO<span>RUSH</span>
      </h1>
      <div>NEON OVERDRIVE</div>
    </div>
  );
}
const keyName = (s: string) => s.replace(/^Key|^Digit/, "");
function Panel({ s }: { s: Session }) {
  const c = s.config,
    m = s.mode,
    stats = s.sim.stats(),
    done = m === "finished";
  const back = () => s.pause();
  const start = () => s.start();
  const buttons = [
    ["Quick race", ChevronsRight, start],
    ["Track select", MapIcon, () => s.navigate("tracks")],
    ["Garage", Wrench, () => s.navigate("garage")],
    ["Settings", Settings, () => s.navigate("settings")],
  ] as const;
  if (m === "ready")
    return (
      <>
        <div className="homePanel">
          <Brand />
          <div className="navStack">
            {buttons.map(([name, Icon, fn], i) => (
              <button key={name} onClick={fn} className={i === 0 ? "primaryAction" : ""}>
                <Icon />
                {name}
                <small>{i ? "0" + (i + 1) : "ENTER ↵"}</small>
              </button>
            ))}
          </div>
        </div>
        <button className="sector" onClick={() => s.navigate("tracks")}>
          <MapIcon />
          <span>
            <small>SELECTED CIRCUIT / 0{c.track + 1}</small>
            {circuits[c.track]} · {editions[c.track]}
          </span>
          <ChevronsRight />
        </button>
        <div className="model">
          <small>MR–07 // STREET CLASS</small>VOLT <b>R7</b>
        </div>
      </>
    );
  const settings = m === "settings",
    controls = m === "controls",
    garage = m === "garage",
    tracks = m === "tracks";
  const title = garage
    ? "Garage"
    : tracks
      ? "Track select"
      : settings
        ? "Settings"
        : controls
          ? "Controls"
          : done
            ? s.sim.now[1] === 1
              ? "Victory"
              : "Race complete"
            : "Paused";
  return (
    <div className={garage || tracks ? "sidePanel" : "veil"}>
      <section className="pit" role="dialog" aria-label={title}>
        {!done && (
          <button className="close" aria-label="Back" onClick={back}>
            <X />
          </button>
        )}
        <small>MOTORUSH // {circuits[c.track]}</small>
        <h2>{title}</h2>
        {tracks && (
          <>
            {circuits.map((name, i) => (
              <button key={name} aria-pressed={i === c.track} onClick={() => s.select(i)}>
                0{i + 1} / {name} · {editions[i]}
              </button>
            ))}
            <p>
              {(s.sim.road.length / 1000).toFixed(2)} KM ·{" "}
              {["FLOWING", "TECHNICAL", "HIGH SPEED"][c.track]} · 3 LAPS
            </p>
            <p>
              Best race　{c.best[c.track] ? raceTime(c.best[c.track]) : "—"}
              <br />
              Best lap　 {c.lap[c.track] ? raceTime(c.lap[c.track]) : "—"}
            </p>
          </>
        )}
        {garage && (
          <>
            {(
              [
                ["body", paint],
                ["lights", neon],
              ] as const
            ).map(([k, palette]) => (
              <div key={k}>
                <p>{k === "body" ? "Fairing paint" : "Neon strips"}</p>
                <div className="row">
                  {palette.map((v, i) => (
                    <button
                      key={v}
                      aria-label={k + " " + v}
                      style={{ background: v }}
                      aria-pressed={c[k] === i}
                      onClick={() => {
                        c[k] = i;
                        s.save();
                      }}
                    />
                  ))}
                </div>
              </div>
            ))}
            <p>Starting weapon</p>
            <div className="row">
              {weaponIcons.map((Icon, i) => (
                <button
                  key={i}
                  aria-pressed={c.weapon === i}
                  onClick={() => {
                    c.weapon = i;
                    s.save();
                  }}
                >
                  <Icon />
                  {weapons[i]}
                </button>
              ))}
            </div>
            <p>Drag bike to rotate 360°</p>
          </>
        )}
        {(tracks || garage) && (
          <button className="primaryAction" onClick={start}>
            Quick race <ChevronsRight />
          </button>
        )}
        {settings && (
          <>
            <p>Graphics</p>
            <div className="row">
              {["Low", "Medium", "High", "Overdrive"].map((v, i) => (
                <button
                  key={v}
                  aria-pressed={c.quality === i}
                  onClick={() => {
                    c.quality = i;
                    s.save();
                  }}
                >
                  {v}
                </button>
              ))}
            </div>
            {["Engine", "Music", "Effects", "Touch opacity"].map((v, i) => (
              <label key={v}>
                {v}
                <input
                  type="range"
                  min={i === 3 ? 20 : 0}
                  value={i === 3 ? c.opacity : c.volume[i]}
                  onChange={(e) => {
                    if (i === 3) c.opacity = +e.target.value;
                    else c.volume[i] = +e.target.value;
                    s.save();
                  }}
                />
                {i === 3 ? c.opacity : c.volume[i]}%
              </label>
            ))}
          </>
        )}
        {(settings || controls) && (
          <>
            <p>Keyboard　/　{s.notice || "Select to remap"}</p>
            <div className="binds">
              {actions.map((a, i) => (
                <button key={a} onClick={() => s.rebind(i)}>
                  {a}
                  <kbd>{s.capture === i ? "…" : keyName(c.bindings[i])}</kbd>
                </button>
              ))}
              <button onClick={() => s.restore()}>Reset keys</button>
            </div>
            <p>
              Mouse L / R · Strike　 Esc · Pause　 M · Audio
              <br />
              Collect diamonds for nitro, oil, EMP or repair.
            </p>
            <button className="primaryAction" onClick={back}>
              Done
            </button>
          </>
        )}
        {(done || m === "paused") && (
          <>
            <div className="summary">
              <strong>P{s.sim.now[1]} / 8</strong>
              <strong>{raceTime(s.sim.now[0])}</strong>
            </div>
            <svg className="trace" viewBox="0 0 400 60" preserveAspectRatio="none">
              <polyline
                fill="none"
                stroke="currentColor"
                strokeWidth="2"
                points={s.history
                  .map((v, i) =>
                    [(400 * i) / Math.max(1, s.history.length - 1), 59 - v * 0.68].join(","),
                  )
                  .join(" ")}
              />
            </svg>
            <p>
              Peak {Math.round(stats.peak)} KM/H　 /　 {stats.kos} KOs
            </p>
            <p>
              {stats.laps.map((t, i) => (
                <span key={i}>
                  L{i + 1} {t ? raceTime(t) : "—"}　{" "}
                </span>
              ))}
            </p>
            {!done && (
              <button className="primaryAction" onClick={back}>
                Resume
              </button>
            )}
            <button className={done ? "primaryAction" : ""} onClick={start}>
              <RotateCcw />
              {done ? "Race again" : "Restart race"}
            </button>
            <button onClick={() => s.navigate(done ? "tracks" : "settings")}>
              {done ? "Track select" : "Settings"}
            </button>
            <button onClick={() => s.restart()}>Main menu</button>
          </>
        )}
      </section>
    </div>
  );
}
export default function Hud({ session, mode, sound }: { session: Session; mode: Mode; sound: boolean }) {
  const [loadout, setLoadout] = useState([0, 0]);
  const onGear = useCallback((w: number, i: number) => setLoadout([w, i]), []);
  const [weapon, item] = loadout;
  const Weapon = weaponIcons[weapon],
    Item = itemIcons[item];
  return (
    <div data-mode={mode} className="hud absolute inset-0 pointer-events-none">
      <div className="shading absolute inset-0" />
      {mode !== "racing" && <Panel s={session} />}
      {(mode === "ready" || mode === "racing") && (
        <>
          {mode === "racing" && <Instruments session={session} onGear={onGear} />}
          <div className="tools absolute flex pointer-events-auto">
            <button
              aria-label={sound ? "Mute sound" : "Enable sound"}
              title="Sound (M)"
              aria-pressed={sound}
              onClick={(e) => {
                e.currentTarget.blur();
                session.toggleSound();
              }}
            >
              {sound ? <Volume2 /> : <VolumeX />}
            </button>
            <button aria-label="Controls" title="Controls (H)" onClick={() => session.controls()}>
              <Keyboard />
            </button>
            {mode === "racing" && (
              <button aria-label="Pause" title="Pause (Esc)" onClick={() => session.pause()}>
                <Pause fill="currentColor" />
              </button>
            )}
          </div>
          {mode === "racing" && (
            <div className="equipment absolute flex pointer-events-auto">
              <button
                aria-label={"Switch weapon, " + weapons[weapon]}
                title="Switch weapon"
                onClick={(e) => {
                  e.currentTarget.blur();
                  session.input(C.Switch, true);
                }}
              >
                <Weapon />
                <b>{weapons[weapon]}</b>
                <kbd>{keyName(session.config.bindings[7])}</kbd>
              </button>
              <button
                aria-label={"Use pickup, " + items[item]}
                title="Use pickup"
                disabled={!item}
                onClick={(e) => {
                  e.currentTarget.blur();
                  session.input(C.Use, true);
                }}
              >
                <Item />
                <b>{items[item]}</b>
                <kbd>{keyName(session.config.bindings[8])}</kbd>
              </button>
            </div>
          )}
        </>
      )}
      {mode === "racing" && <TouchControls session={session} />}
    </div>
  );
}
