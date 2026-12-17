import { useEffect, useRef } from "react";
import { Flag, Timer, Zap, HeartPulse, Flame, RotateCw } from "lucide-react";
import { Field as F, HEADER, STRIDE, RIDERS, Simulation, Signal, names, colors } from "./simulation";
import { drivetrain } from "./audio";
import type { Session } from "./session";
import type { Camera } from "three";
import { Vector3 } from "three";

export function raceTime(time: number) {
  const minutes = Math.floor(time / 60)
    .toString()
    .padStart(2, "0");
  const seconds = Math.floor(time % 60)
    .toString()
    .padStart(2, "0");
  return (
    minutes +
    ":" +
    seconds +
    "." +
    Math.floor((time * 1000) % 1000)
      .toString()
      .padStart(3, "0")
  );
}

function dialPoint(t: number, r: number) {
  const angle = ((148 + 244 * t) * Math.PI) / 180;
  return [125 + Math.cos(angle) * r, 124 + Math.sin(angle) * r];
}
function Dial() {
  return (
    <div className="tach relative">
      <svg viewBox="0 0 250 204" className="dial" aria-label="Engine RPM">
        <defs>
          <radialGradient id="gauge">
            <stop offset="0%" stopColor="#090911" stopOpacity=".82" />
            <stop offset="82%" stopColor="#0e0d17" stopOpacity=".7" />
            <stop offset="100%" stopColor="#131320" stopOpacity="0" />
          </radialGradient>
          <linearGradient id="rev">
            <stop offset="12%" stopColor="#00f0ff" />
            <stop offset="48%" stopColor="#00f0ff" />
            <stop offset="72%" stopColor="#ffb539" />
            <stop offset="100%" stopColor="#ff4717" />
          </linearGradient>
        </defs>
        <ellipse cx="125" cy="124" rx="125" ry="122" fill="url(#gauge)" />
        <path
          d="M 26.6 185.5 A 116 116 0 1 1 223.4 185.5"
          fill="none"
          stroke="#ffffff56"
          strokeWidth="1.2"
        />
        <path
          d="M 35.1 180.2 A 106 106 0 1 1 214.9 180.2"
          fill="none"
          stroke="#ffffff45"
          strokeWidth="10"
          strokeDasharray="1.63 .37"
          pathLength="100"
        />
        <path
          data-id="rev"
          d="M 35.1 180.2 A 106 106 0 1 1 214.9 180.2"
          fill="none"
          stroke="url(#rev)"
          strokeWidth="10"
          strokeDasharray="1.63 .37"
          pathLength="100"
        />
        {Array.from({ length: 49 }, (_, i) => {
          const [x1, y1] = dialPoint(i / 48, 97),
            [x2, y2] = dialPoint(i / 48, i % 4 === 0 ? 89 : 94);
          const [x, y] = dialPoint(i / 48, 78);
          return (
            <g key={i} fill={i >= 40 ? "#ff6028" : "#c5faff"}>
              <line
                x1={x1}
                y1={y1}
                x2={x2}
                y2={y2}
                stroke={i >= 40 ? "#ff6028" : "#c5faff"}
                strokeOpacity={i % 4 === 0 ? 1 : 0.58}
                strokeWidth={i % 4 === 0 ? 2 : 1}
              />
              {i % 4 === 0 && (
                <text x={x} y={y + 4} textAnchor="middle" fontWeight="800" fontSize="13">
                  {i / 4}
                </text>
              )}
            </g>
          );
        })}
        <path
          data-id="needle"
          d="M 125 3 L 129 15 L 125 38 L 121 15 Z"
          fill="#ff551c"
          stroke="#ff9b35"
          strokeWidth=".65"
        />
      </svg>
      <div className="tachText flex flex-col items-center absolute">
        <div data-id="gear" className="gear">
          3
        </div>
        <strong data-id="speed">130</strong>
        <span>KM/H</span>
      </div>
    </div>
  );
}

function Course({ sim }: { sim: Simulation }) {
  const { road } = sim;
  let path = "";
  for (let i = 0; i < road.count; i += 5) {
    const p = i * 7;
    path += (i === 0 ? "M" : "L") + road.table[p].toFixed(1) + " " + road.table[p + 2].toFixed(1) + " ";
  }
  const x = road.table.filter((_, i) => i % 7 === 0),
    z = road.table.filter((_, i) => i % 7 === 2);
  const box = [
    Math.min(...x) - 70,
    Math.min(...z) - 70,
    Math.max(...x) - Math.min(...x) + 140,
    Math.max(...z) - Math.min(...z) + 140,
  ];
  return (
    <svg viewBox={box.join(" ")} className="minimap" aria-label="Circuit map">
      <g>
        <path d={path + "Z"} fill="none" stroke="#10101acc" strokeWidth="47" strokeLinejoin="round" />
        <path
          d={path + "Z"}
          fill="none"
          stroke="#c5faff"
          strokeOpacity=".89"
          strokeWidth="20"
          strokeLinejoin="round"
        />
        {names.slice(1).map((name, i) => (
          <circle key={name} data-id={"r" + i} r="17" fill="#ff003c" stroke="#0d0c19" strokeWidth="6" />
        ))}
        <path
          data-id="player"
          d="M0 -60 43 39 0 23 -43 39Z"
          fill="#fcee0a"
          stroke="#151526"
          strokeWidth="10"
          strokeLinejoin="round"
        />
      </g>
    </svg>
  );
}

function fill(node: HTMLElement, amount: number) {
  node.style.transform = "scaleX(" + Math.max(0, amount * 0.01) + ")";
}
function updateText(node: HTMLElement, value: string) {
  if (node.textContent !== value) node.textContent = value;
}

export function Instruments({
  session,
  onGear,
}: {
  session: Session;
  onGear: (weapon: number, item: number) => void;
}) {
  const root = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const elements: Record<string, HTMLElement> = {};
    root.current!.querySelectorAll<HTMLElement>("[data-id]").forEach((el) => {
      elements[el.dataset.id!] = el;
    });
    const sim = session.sim;
    const world = new Vector3();
    const ticks = Array.from({ length: 51 }, (_, n) => "1.63 .37 ".repeat(n) + "0 110");
    let flash = 0,
      lastWeapon = -1,
      lastItem = -1,
      lastTick = -1;
    function update(camera: Camera) {
      const s = sim.now,
        road = sim.road;
      const v = sim.value(F.Speed),
        { gear, rpm } = drivetrain(v);
      const flags = s[HEADER + F.Events];
      const time = s[0];
      if (lastTick !== time && flags & Signal.Hit) flash = time + 0.15;
      if (time === 0) flash = 0;
      lastTick = time;
      updateText(elements.pos, String(s[1]));
      updateText(elements.lap, String(s[HEADER + F.Lap]));
      updateText(elements.timer, raceTime(time));
      updateText(elements.speed, Math.round(v * 3.6).toString());
      updateText(elements.gear, gear.toString());
      elements.rev.setAttribute("stroke-dasharray", ticks[Math.floor(rpm * 50)]);
      elements.needle.setAttribute("transform", "rotate(" + (244 * rpm - 122) + " 125 124)");
      const hp = s[HEADER + F.Health];
      fill(elements.health, hp);
      fill(elements.stamina, s[HEADER + F.Stamina]);
      fill(elements.nitro, s[HEADER + F.Nitro]);
      elements.hurt.style.opacity = String(
        s[HEADER + F.Boost] ? 1 : Math.max(0, flash - time) * 6 + Math.max(0, 35 - hp) * 0.015,
      );
      const weapon = s[HEADER + F.Weapon],
        item = s[HEADER + F.Item];
      if (weapon !== lastWeapon || item !== lastItem) {
        if (lastWeapon !== -1 && weapon !== lastWeapon) {
          elements.swap.textContent = ["FIST", "KICK", "CHAIN", "BAT"][weapon];
          elements.swap.animate(
            [
              { opacity: 1, transform: "translateY(8px)" },
              { opacity: 0, transform: "translateY(-12px)" },
            ],
            530,
          );
        }
        lastItem = item;
        lastWeapon = weapon;
        onGear(weapon, item);
      }
      elements.speed.closest(".dash")!.classList.toggle("over", v * 3.6 > 200);
      elements.hurt.classList.toggle("boosting", !!s[HEADER + F.Boost]);
      root.current?.classList.toggle("glitch", flash > time);
      const distance = s[HEADER + F.Distance];
      const px = road.sample(distance, 0),
        pz = road.sample(distance, 2);
      elements.player.setAttribute(
        "transform",
        "translate(" + px + " " + pz + ") rotate(" + (-road.yaw(distance) * 180) / Math.PI + ")",
      );
      for (let i = 1; i < RIDERS; i++) {
        const n = HEADER + i * STRIDE;
        const d = s[n + F.Distance],
          ahead = road.delta(distance, d);
        const dot = elements["r" + (i - 1)];
        dot.setAttribute("cx", String(s[n + F.X]));
        dot.setAttribute("cy", String(s[n + F.Z]));
        const tag = elements["tag" + i];
        if (ahead < -0.2 || ahead > 11.5 || s[n + F.Crash] > 0) {
          tag.hidden = true;
          continue;
        }
        world.set(sim.value(F.X, i), sim.value(F.Y, i) + 1.99, sim.value(F.Z, i)).project(camera);
        tag.hidden = Math.abs(world.x) > 0.95 || Math.abs(world.y) > 0.93;
        tag.style.left = 50 + world.x * 50 + "%";
        tag.style.top = 50 - world.y * 50 + "%";
        tag.style.opacity = String(Math.min(1, (11.5 - ahead) * 0.75));
        let rank = 1;
        for (let j = 0; j < RIDERS; j++) if (s[HEADER + j * STRIDE + F.Distance] > d) rank++;
        updateText(elements["rank" + i], String(rank));
      }
      const countdown = s[HEADER + F.Crash];
      updateText(
        elements.alert,
        countdown
          ? "Remounting in " + Math.ceil(countdown)
          : s[HEADER + F.Slide]
            ? "Oil slick"
            : s[HEADER + F.Shield] > 0
              ? "Shielded"
              : s[HEADER + F.Stun] > 0.26
                ? "EMP hit"
                : s[HEADER + F.Boost]
                  ? "Nitro"
                  : "",
      );
      updateText(
        elements.cooldown,
        s[HEADER + F.Cooldown] && item ? s[HEADER + F.Cooldown].toFixed(1) : "",
      );
    }
    return session.subscribe(update);
  }, [session, onGear]);
  return (
    <div ref={root} className="absolute inset-0 pointer-events-none">
      <div className="hurt absolute inset-0" data-id="hurt" />
      <div className="swap" data-id="swap" />
      <div className="raceStats absolute">
        <div className="flex">
          <div>
            <small>
              <Flag size={15} fill="currentColor" />
              Position
            </small>
            <strong data-id="pos">8</strong>
            <i>/ 8</i>
          </div>
          <div className="split" />
          <div>
            <small>
              <RotateCw size={15} />
              Lap
            </small>
            <strong data-id="lap">1</strong>
            <i>/ 3</i>
          </div>
        </div>
        <div className="lapTime flex items-center">
          <Timer size={17} />
          <span data-id="timer">00:00.000</span>
        </div>
      </div>
      <Course sim={session.sim} />
      {names.slice(1).map((name, j) => (
        <div hidden key={name} data-id={"tag" + (j + 1)} className="rival absolute">
          <div>
            <b style={{ background: colors[j + 1] }} data-id={"rank" + (j + 1)}>
              {7 - j}
            </b>
            <em>{name}</em>
          </div>
        </div>
      ))}
      <div className="vitals absolute flex flex-col">
        <div className="statRow life">
          <HeartPulse />
          <div className="meterTrack">
            <div data-id="health" />
          </div>
        </div>
        <div className="statRow stamina">
          <Flame />
          <div className="meterTrack">
            <div data-id="stamina" />
          </div>
        </div>
      </div>
      <div className="dash absolute">
        <Dial />
        <div className="statRow nitro">
          <Zap fill="currentColor" />
          <div className="meterTrack">
            <div data-id="nitro" />
          </div>
          <span>N₂O</span>
        </div>
      </div>
      <div data-id="alert" className="alert absolute" />
      <div data-id="cooldown" className="cooldown absolute" />
    </div>
  );
}
