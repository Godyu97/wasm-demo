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
  Play,
  Radio,
  RotateCcw,
  Volume2,
  VolumeX,
  X,
  Zap,
} from "lucide-react";
import type { Session, Mode } from "./session";
import { Instruments, raceTime } from "./instruments";
import { Control as C, items, weapons } from "./simulation";

const commands = [
  ["Throttle", "W", "↑"],
  ["Brake", "S", "↓"],
  ["Steer", "A D", "← →"],
  ["Nitro", "K", "Shift"],
  ["Attack left", "J", "Left click"],
  ["Attack right", "L", "Right click"],
  ["Switch weapon", "Q"],
  ["Use pickup", "E", "Space"],
  ["Sound", "M"],
  ["Pause", "Esc"],
];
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
    <div className="touchControls absolute inset-0 pointer-events-none">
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

function Overlay({ session, mode }: { session: Session; mode: Mode }) {
  const done = mode === "finished";
  const guide = mode === "controls";
  return (
    <div className="veil absolute inset-0 grid place-items-center pointer-events-auto">
      <div
        className="pit"
        role="dialog"
        aria-modal="true"
        aria-label={guide ? "Controls" : done ? "Race results" : "Paused"}
      >
        {!done && (
          <button aria-label="Close" className="close" onClick={() => session.pause()}>
            <X />
          </button>
        )}
        <div className="kicker">Pacific Coast</div>
        <h2>
          {guide
            ? "Controls"
            : done
              ? session.sim.now[1] === 1
                ? "Victory"
                : "Race complete"
              : "Paused"}
        </h2>
        {done && (
          <div className="result flex justify-between">
            <div>
              Position<strong>{session.sim.now[1]} / 8</strong>
            </div>
            <div>
              Time<strong>{raceTime(session.sim.now[4])}</strong>
            </div>
          </div>
        )}
        {guide && (
          <>
            <div className="commandGrid">
              {commands.map(([action, a, b]) => (
                <div key={action}>
                  <span>{action}</span>
                  <kbd>{a}</kbd>
                  {b && <kbd>{b}</kbd>}
                </div>
              ))}
            </div>
            <p>
              Race three laps. Lean into bends to hold your line. Pull alongside a rival to strike.
              Switch between fist, kick, chain and bat with Q.
            </p>
            <div className="legend flex flex-wrap">
              {items.slice(1).map((name, i) => {
                const Icon = itemIcons[i + 1];
                return (
                  <span key={name} className="inline-flex items-center gap-1">
                    <Icon size={16} />
                    {name}
                  </span>
                );
              })}
            </div>
            <p>
              Ride through a diamond to collect it. Use it to boost, drop oil, stun nearby rivals or
              repair your bike.
            </p>
          </>
        )}
        <div className="choices flex flex-col">
          {done ? (
            <button className="primaryAction" onClick={() => session.start()}>
              <RotateCcw /> Race again
            </button>
          ) : (
            <button className="primaryAction" onClick={() => session.pause()}>
              {session.previous === "ready" ? "Back to grid" : "Resume"}
              <Play fill="currentColor" />
            </button>
          )}
          {!done && !guide && (
            <button onClick={() => session.controls()}>
              <Keyboard />
              Controls
            </button>
          )}
          {!guide && (
            <button onClick={() => session.restart()}>
              <RotateCcw />
              {done ? "Return to grid" : "Restart race"}
            </button>
          )}
        </div>
      </div>
    </div>
  );
}

export function Brand() {
  return (
    <div className="wordmark absolute">
      <h1>
        <span className="slash" />
        MOTO<span>RUSH</span>
      </h1>
      <div>Pacific Coast</div>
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
      <Instruments session={session} onGear={onGear} />
      <Brand />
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
        <button aria-label="Pause" title="Pause (Esc)" onClick={() => session.pause()}>
          <Pause fill="currentColor" />
        </button>
      </div>
      <div className="equipment absolute flex pointer-events-auto">
        <button
          aria-label={"Switch weapon, " + weapons[weapon]}
          title="Switch weapon (Q)"
          onClick={(e) => {
            e.currentTarget.blur();
            session.input(C.Switch, true);
          }}
        >
          <Weapon />
          <b>{weapons[weapon]}</b>
          <kbd>Q</kbd>
        </button>
        <button
          aria-label={"Use pickup, " + items[item]}
          title="Use pickup (E)"
          disabled={!item}
          onClick={(e) => {
            e.currentTarget.blur();
            session.input(C.Use, true);
          }}
        >
          <Item />
          <b>{items[item]}</b>
          <kbd>E</kbd>
        </button>
      </div>
      {mode === "ready" && (
        <button
          className="start absolute pointer-events-auto"
          aria-label="Start race"
          onClick={() => session.start()}
        >
          <kbd>W</kbd>
          <span>Start race</span>
          <ChevronsRight />
        </button>
      )}
      {mode === "racing" && <TouchControls session={session} />}
      {mode !== "racing" && mode !== "ready" && <Overlay mode={mode} session={session} />}
    </div>
  );
}
