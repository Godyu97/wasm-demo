import { useEffect, useRef } from "react";
import {
  ChevronLeft,
  ChevronRight,
  Flag,
  CornerUpRight,
  Timer,
  Wifi,
  WifiOff,
  Zap,
  HeartPulse,
  Flame,
  RotateCw,
} from "lucide-react";
import {
  Field as F,
  HEADER,
  STRIDE,
  RIDERS,
  Signal,
  type RaceView,
  names,
  colors,
  weapons,
} from "./simulation";
import { drivetrain } from "./audio";
import { keyName, type Session } from "./session";
import { reference, routes } from "./progress";
import { weaponNames } from "./weapons";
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
          1
        </div>
        <strong data-id="speed">0</strong>
        <span>KM/H</span>
      </div>
    </div>
  );
}

export function Course({ sim, preview }: { sim: RaceView; preview?: boolean }) {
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
  if (preview)
    return (
      <svg viewBox={box.join(" ")} className="routeMap" aria-hidden="true">
        <path d={path + "Z"} fill="none" stroke="currentColor" strokeWidth="42" strokeLinejoin="round" />
        <circle
          cx={road.table[0]}
          cy={road.table[2]}
          r="64"
          fill="#fcee0a"
          stroke="#0b0e18"
          strokeWidth="20"
        />
      </svg>
    );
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
        {sim.gates.map((g, i) => (
          <circle key={i} cx={road.sample(g.s, 0)} cy={road.sample(g.s, 2)} r="12" fill="#00ffcd" />
        ))}
        <circle data-id="ghost" r="32" fill="#49ffff" stroke="#0d0c19" strokeWidth="8" opacity="0" />
        {!sim.solo &&
          Array.from({ length: RIDERS }, (_, i) => (
            <circle
              key={i}
              data-id={"r" + i}
              r="17"
              fill={sim.isOnline ? sim.slotPaint[i] : "#ff003c"}
              stroke="#0d0c19"
              strokeWidth="6"
              opacity={i === sim.viewSlot || !sim.activeSlots[i] ? "0" : "1"}
            />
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
  onGear: (weapon: number, item: number, pad: boolean) => void;
}) {
  const root = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const elements: Record<string, HTMLElement> = {};
    root.current!.querySelectorAll<HTMLElement>("[data-id]").forEach((el) => {
      elements[el.dataset.id!] = el;
    });
    const sim = session.sim,
      t = session.label.bind(session);
    const initBase = HEADER + sim.viewSlot * STRIDE;
    let lastLap = sim.now[initBase + F.Lap],
      lastPos = sim.now[1],
      until = 0,
      priority = 0;
    function reward(text: string, importance: number, duration = 1.15, kind = "") {
      if (sim.now[0] < until && importance < priority) return;
      priority = importance;
      until = sim.now[0] + duration;
      updateText(elements.reward, text);
      elements.reward.dataset.kind = kind;
    }
    const world = new Vector3();
    const tagX = new Float32Array(RIDERS),
      tagY = new Float32Array(RIDERS);
    let tagSize = 0;
    const measure = () => {
      const sample = elements.tag0 ?? elements.tag1;
      if (sample) tagSize = parseFloat(getComputedStyle(sample).fontSize);
    };
    measure();
    window.addEventListener("resize", measure);
    const ticks = Array.from({ length: 51 }, (_, n) => "1.63 .37 ".repeat(n) + "0 110");
    let lastWeapon = -1,
      lastItem = -1,
      lastPad = false;
    function update(camera: Camera) {
      const s = sim.now,
        road = sim.road;
      const view = sim.viewSlot;
      const viewBase = HEADER + view * STRIDE;
      const isSelf = view === sim.localSlot;
      const v = sim.value(F.Speed, view),
        { gear, rpm } = drivetrain(v);
      const time = s[0];
      const left = Math.ceil(session.countdown);
      const grid = left > 0;
      elements.startLights.hidden = !grid && time > 0.72;
      elements.startLights.dataset.phase = String(left);
      updateText(elements.count, left ? String(left) : t("GO", "出发"));
      const pad = session.pad.active,
        touch = session.touch && !pad;
      const nitro = pad ? "A" : touch ? "⚡" : keyName(session.config.bindings[4]);
      const throttle = pad ? "RT" : keyName(session.config.bindings[2]);
      updateText(
        elements.startTip,
        !left
          ? ""
          : session.armed
            ? t("Launch ready", "弹射就绪")
            : left > 1 && !session.profile.auto
              ? t(
                  "Hold " + (touch ? "gas" : throttle) + "  ·  tap " + nitro + " on 1",
                  "按住" + (touch ? "油门" : throttle) + "　倒数到 1 时按 " + nitro,
                )
              : t("Tap " + nitro + " on 1 for a boost", "倒数到 1 时按 " + nitro + " 弹射起步"),
      );
      const curPos = sim.isOnline ? sim.rankOf(view) : s[1];
      updateText(elements.pos, String(curPos));
      if (elements.posTotal) updateText(elements.posTotal, "/ " + sim.activeCount);
      updateText(elements.gates, sim.score + " / " + sim.gates.length * s[3]);
      fill(elements.progress, (100 * (s[viewBase + F.Distance] % road.length)) / road.length);
      updateText(elements.lap, String(s[viewBase + F.Lap]));
      updateText(elements.timer, raceTime(time));
      updateText(elements.speed, Math.round(v * 3.6).toString());
      updateText(elements.gear, gear.toString());
      elements.rev.setAttribute("stroke-dasharray", ticks[Math.floor(rpm * 50)]);
      elements.needle.setAttribute("transform", "rotate(" + (244 * rpm - 122) + " 125 124)");
      const hp = s[viewBase + F.Health];
      fill(elements.health, hp);
      fill(elements.stamina, s[viewBase + F.Stamina]);
      fill(elements.nitro, s[viewBase + F.Nitro]);
      elements.hurt.style.opacity = String(isSelf ? Math.max(0, 35 - hp) * 0.012 : 0);
      const weapon = s[viewBase + F.Weapon],
        item = s[viewBase + F.Item];
      if (weapon !== lastWeapon || item !== lastItem || pad !== lastPad) {
        if (lastWeapon !== -1 && weapon !== lastWeapon && isSelf && sim.combatEnabled) {
          elements.swap.textContent = (session.profile.zh ? weaponNames : weapons)[weapon];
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
        lastPad = pad;
        onGear(weapon, item, pad);
      }
      elements.speed.closest(".dash")!.classList.toggle("over", v * 3.6 > 200);
      const distance = s[viewBase + F.Distance];
      const px = road.sample(distance, 0),
        pz = road.sample(distance, 2);
      elements.player.setAttribute(
        "transform",
        "translate(" + px + " " + pz + ") rotate(" + (-road.yaw(distance) * 180) / Math.PI + ")",
      );
      const flags = isSelf ? s[viewBase + F.Events] : 0;
      const lap = s[viewBase + F.Lap];
      if (flags & Signal.Launch) reward(t("Perfect launch", "完美起步"), 5, 1.8);
      if (flags & Signal.Draft) reward(t("Draft boost", "尾流加速"), 2);
      if (flags & Signal.Pass) reward(t("Slingshot  +20 N₂O", "尾流超车  +20 N₂O"), 4);
      if (flags & Signal.Gate) reward(t("Boost gate", "加速门") + "  ×" + sim.chain, 4);
      if (flags & Signal.Apex) reward(t("Clean apex  +12 N₂O", "精准压弯  +12 N₂O"), 5);
      if (flags & Signal.DriftBoost) reward(t("DRIFT BOOST", "漂移涡轮"), 5, 1.35, "drift");
      if (flags & Signal.LandBoost) reward(t("Landing boost  +14 N₂O", "完美落地  +14 N₂O"), 5, 1.35, "drift");
      if (flags & Signal.NearMiss) reward(t("Near miss  +8 N₂O", "极速擦肩  +8 N₂O"), 4, 1.2, "nearmiss");
      if (flags & Signal.Clash) reward(t("PARRY CLASH!", "拼刀招架！"), 6, 1.35, "clash");
      if (flags & Signal.KoBounty) reward(t("KO BOUNTY  +35 N₂O", "击倒赏金  +35 N₂O"), 6, 1.6, "bounty");
      const turn = sim.turnSpeed,
        gapToTurn = sim.turnDistance;
      elements.turn.hidden =
        !isSelf ||
        !session.profile.guide ||
        time < 0.8 ||
        !turn ||
        !!s[viewBase + F.Crash] ||
        gapToTurn > Math.max(75, v * 2.15);
      if (!elements.turn.hidden) {
        const brake = sim.brakeNow;
        elements.turn.classList.toggle("brake", brake);
        elements.turn.classList.toggle("leftTurn", turn < 0);
        updateText(elements.advice, brake ? t("Brake", "刹车") : Math.ceil(gapToTurn / 5) * 5 + " m");
        updateText(elements.target, String(Math.round(Math.abs(turn) / 5) * 5));
      }
      if (flags & Signal.Strike) reward(t("Strike", "击中对手"), 3);
      if (isSelf && curPos < lastPos && !sim.solo)
        reward(curPos === 1 ? t("Race leader", "领跑") : t("Overtake", "超车"), 1, 0.75);
      if (isSelf && lap > lastLap) {
        const lapList = sim.stats().laps;
        const prevLapTime = lapList[lap - 2] ?? 0;
        reward(
          (lap === s[3] ? t("Final lap", "最后一圈") : t("Lap ", "第 ") + lap) +
            (prevLapTime > 0 ? "　" + raceTime(prevLapTime) : ""),
          6,
          2.2,
        );
      }
      lastLap = lap;
      lastPos = curPos;
      elements.reward.hidden = time < 0.72 || time > until;
      const draft = isSelf ? sim.draft : 0;
      elements.draft.hidden = draft <= 0 || sim.solo;
      fill(elements.charge, draft * 100);
      const driftCharge = isSelf ? Math.max(0, Math.min(1, sim.driftCharge)) : 0;
      elements.drift.hidden = grid || !!s[viewBase + F.Crash] || driftCharge <= 0.02;
      if (!elements.drift.hidden) {
        const tier = driftCharge >= 0.92 ? 3 : driftCharge >= 0.65 ? 2 : driftCharge >= 0.35 ? 1 : 0;
        elements.drift.dataset.tier = String(tier);
        fill(elements.driftFill, driftCharge * 100);
      }
      const flow = isSelf ? Math.max(0, Math.min(1, sim.flow)) : 0;
      elements.flow.hidden = grid || !!s[viewBase + F.Crash] || flow <= 0.02;
      if (!elements.flow.hidden) {
        const flowTier = sim.flowTier;
        elements.flow.dataset.tier = String(flowTier);
        fill(elements.flowFill, flow * 100);
        updateText(
          elements.flowLabel,
          flowTier >= 3
            ? t("OVERDRIVE", "超载")
            : flowTier === 2
              ? t("FLOW II", "心流 II")
              : flowTier === 1
                ? t("FLOW I", "心流 I")
                : t("FLOW", "心流"),
        );
      }
      // Online network ping & finish grace banner updates
      if (sim.isOnline && elements.netPing) {
        const ms = session.onlinePingMs;
        updateText(elements.netPing, ms > 0 ? `${ms} ms` : "…");
        const tier =
          session.onlineConnState === "reconnecting"
            ? "bad"
            : ms <= 0 || ms < 85
              ? "good"
              : ms <= 180
                ? "warn"
                : "bad";
        elements.netBadge.dataset.tier = tier;
        elements.netBadge.dataset.weak = String(
          session.onlineWeakNet || session.onlineConnState === "reconnecting",
        );
        if (elements.netWeak) {
          elements.netWeak.hidden =
            !session.onlineWeakNet && session.onlineConnState !== "reconnecting";
          updateText(
            elements.netWeak,
            session.onlineConnState === "reconnecting"
              ? t("RECONNECTING…", "断线重连中…")
              : t("WEAK NET", "弱网"),
          );
        }
      }
      if (sim.isOnline && elements.graceBanner) {
        const graceSec =
          sim.graceLeft > 0
            ? sim.graceLeft
            : session.onlineGraceEndsAtMs > 0
              ? Math.max(0, (session.onlineGraceEndsAtMs - session.net.estimatedServerTimeMs()) / 1000)
              : 0;
        elements.graceBanner.hidden = graceSec <= 0;
        if (graceSec > 0) {
          updateText(elements.graceTime, graceSec.toFixed(1) + " s");
        }
      }
      if (sim.solo && session.ghost.length) {
        const trace = session.ghost;
        const delta = time - reference(trace, 1, distance * 100)(0) / 1000;
        updateText(elements.split, (delta <= 0 ? "−" : "+") + Math.abs(delta).toFixed(3) + " s");
        elements.split.style.color = delta <= 0 ? "#4affcf" : "#ff9860";
        const ghostS = reference(trace, 0, time * 1000)(1) / 100;
        elements.ghost.setAttribute("opacity", "1");
        elements.ghost.setAttribute("cx", String(road.sample(ghostS, 0)));
        elements.ghost.setAttribute("cy", String(road.sample(ghostS, 2)));
      }
      let gap = Infinity,
        rival = -1,
        placed = 0;
      const width = window.innerWidth,
        height = window.innerHeight;
      for (let i = 0; !sim.solo && i < RIDERS; i++) {
        const dot = elements["r" + i];
        const tag = elements["tag" + i];
        if (i === view || !sim.activeSlots[i]) {
          if (dot) dot.setAttribute("opacity", "0");
          if (tag) tag.hidden = true;
          continue;
        }
        const n = HEADER + i * STRIDE;
        const d = s[n + F.Distance],
          ahead = road.delta(distance, d);
        const behind = curPos === 1;
        const diff = (d - distance) * (behind ? -1 : 1);
        if (diff >= 0 && diff < gap) {
          gap = diff;
          rival = i;
        }
        if (dot) {
          dot.setAttribute("opacity", "1");
          dot.setAttribute("cx", String(s[n + F.X]));
          dot.setAttribute("cy", String(s[n + F.Z]));
        }
        if (!tag) continue;
        if (grid || ahead < -0.3 || ahead > 15 || s[n + F.Crash] > 0 || (!sim.isOnline && s[n + F.Finish])) {
          tag.hidden = true;
          continue;
        }
        world.set(sim.value(F.X, i), sim.value(F.Y, i) + 1.99, sim.value(F.Z, i)).project(camera);
        // Stack nearby nameplates without reading layout during the frame.
        const x = (1 + world.x) * width * 0.5,
          top = (1 - world.y) * height * 0.5;
        const row = tagSize * 1.6 + 10;
        let y = top;
        for (let j = 0; j < placed; j++) {
          if (Math.abs(x - tagX[j]) < tagSize * 7 && Math.abs(y - tagY[j]) < row - 0.5) {
            y = tagY[j] - row;
            j = -1;
          }
        }
        tag.hidden = Math.abs(world.x) > 0.95 || y < height * 0.18 || top - y > row * 2.1;
        if (tag.hidden) continue;
        tagX[placed] = x;
        tagY[placed++] = y;
        tag.style.transform = `translate3d(${x}px,${y}px,0)`;
        tag.style.opacity = String(Math.min(1, (15 - ahead) * 0.75));
        const winding = sim.combatEnabled && s[n + F.Side] !== 0 && s[n + F.Phase] < 0;
        const isNemesis = isSelf && i === sim.nemesis;
        tag.classList.toggle("winding", winding);
        tag.classList.toggle("nemesis", isNemesis);
        elements["nem" + i].hidden = !isNemesis;
        if (elements["name" + i]) updateText(elements["name" + i], sim.slotNames[i] || names[i]);
        if (elements["bot" + i]) elements["bot" + i].hidden = !(sim.isOnline && sim.slotIsBot[i]);
        fill(elements["hp" + i], s[n + F.Health]);
        const dx = s[n + F.Offset] - s[viewBase + F.Offset];
        const canHit =
          isSelf &&
          sim.combatEnabled &&
          (dx / [2.1, 2.65, 3.75, 3.05][weapon]) ** 2 +
            ((ahead + (s[n + F.Speed] - v) * [0.08, 0.15, 0.24, 0.19][weapon]) / 2.65) ** 2 <
            1;
        const key = elements["strike" + i];
        key.hidden = !canHit || !!s[n + F.Shield] || s[viewBase + F.Stamina] < [12, 19, 32, 28][weapon];
        if (!key.hidden)
          updateText(
            key,
            pad
              ? dx > 0
                ? "RB"
                : "LB"
              : touch
                ? dx > 0
                  ? "R"
                  : "L"
                : keyName(session.config.bindings[dx > 0 ? 6 : 5]),
          );
        updateText(elements["rank" + i], String(sim.rankOf(i)));
      }
      if (!sim.solo && rival >= 0)
        updateText(
          elements.split,
          (sim.slotNames[rival] || names[rival]) +
            "  " +
            (curPos === 1 ? "−" : "+") +
            Math.round(gap) +
            " m",
        );
      const countdown = s[viewBase + F.Crash];
      const alert = grid
        ? ""
        : sim.isOnline && !isSelf
          ? ""
          : sim.isOnline && s[viewBase + F.Finish] > 0
            ? t("Finished · Auto-cruise", "已冲线 · 自动巡航")
            : countdown
              ? t("Remounting ", "重新上车 ") + Math.ceil(countdown)
              : s[viewBase + F.Slide]
                ? t("Oil slick", "打滑")
                : s[viewBase + F.Stun] > 0.26
                  ? t("EMP hit", "电磁干扰")
                  : s[viewBase + F.Shield] > 0
                    ? t("Shielded", "护盾")
                    : s[viewBase + F.Boost]
                      ? t("Nitro", "氮气加速")
                      : v < 4 && !session.profile.auto
                        ? touch
                          ? t("Hold gas", "按住油门")
                          : t("Hold " + throttle + " to accelerate", "按住 " + throttle + " 加速")
                        : "";
      updateText(elements.alert, alert);
      elements.alert.classList.toggle("burning", !!s[viewBase + F.Boost]);
      updateText(
        elements.cooldown,
        isSelf && sim.combatEnabled && s[viewBase + F.Cooldown] && item
          ? s[viewBase + F.Cooldown].toFixed(1)
          : "",
      );
    }
    const unsubscribe = session.subscribe(update);
    return () => {
      window.removeEventListener("resize", measure);
      unsubscribe();
    };
  }, [session, onGear]);
  const t = session.label.bind(session),
    sim = session.sim,
    solo = sim.solo;
  const spec = session.spectateInfo();
  return (
    <div ref={root} className="absolute inset-0 pointer-events-none">
      <div className="hurt absolute inset-0" data-id="hurt" />
      <div className="swap" data-id="swap" />
      <div className="startLights" data-id="startLights" data-phase="3">
        <span>
          {sim.isOnline
            ? t("ONLINE RACE", "在线对战") + "　/　" + t(routes[session.track].en, routes[session.track].zh)
            : session.event === "cup"
              ? session.cupSpec.en.toUpperCase() + "　/　0" + (session.round + 1)
              : t(routes[session.track].en, routes[session.track].zh)}
        </span>
        <strong data-id="count">3</strong>
        <div className="lightRail">
          <i />
          <i />
          <i />
        </div>
      </div>
      <b className="startTip" data-id="startTip" />
      {sim.isOnline && (
        <div className="onlineHudMeta">
          <div className="onlineNetBadge" data-id="netBadge" data-tier="good" data-weak="false">
            {session.onlineWeakNet || session.onlineConnState === "reconnecting" ? (
              <WifiOff size={14} />
            ) : (
              <Wifi size={14} />
            )}
            <span data-id="netPing">{session.onlinePingMs > 0 ? `${session.onlinePingMs} ms` : "…"}</span>
            <b hidden className="weakTag" data-id="netWeak" />
          </div>
        </div>
      )}
      {sim.isOnline && (
        <div hidden className="graceBanner" data-id="graceBanner">
          <span>
            {session.onlineGraceLeader
              ? t(
                  `${session.onlineGraceLeader} finished · DNF in`,
                  `${session.onlineGraceLeader} 已冲线 · 完赛倒计时`,
                )
              : t("FINISH GRACE", "完赛倒计时")}
          </span>
          <strong data-id="graceTime">15.0 s</strong>
        </div>
      )}
      {sim.isOnline && session.isLocalFinishedOnline && (
        <div className="spectateBar pointer-events-auto">
          {spec.canSpectate && (
            <button
              type="button"
              aria-label={t("Previous rider", "上一位车手")}
              onClick={() => session.cycleOnlineSpectate(-1)}
            >
              <ChevronLeft size={16} />
            </button>
          )}
          <span>
            {spec.isSelf
              ? t("FINISHED · YOUR BIKE", "已完赛 · 本人视角")
              : t("SPECTATING", "观战中") +
                ": " +
                spec.targetName +
                (spec.isBot ? " [BOT]" : "")}
          </span>
          {spec.canSpectate && (
            <button
              type="button"
              aria-label={t("Next rider", "下一位车手")}
              onClick={() => session.cycleOnlineSpectate(1)}
            >
              <ChevronRight size={16} />
            </button>
          )}
        </div>
      )}
      <div className="paceNote" data-id="turn" hidden>
        <CornerUpRight />
        <strong data-id="target" />
        <small>km/h</small>
        <b data-id="advice" />
      </div>
      <div className="skillToast" data-id="reward" hidden />
      <div className="flow" data-id="flow" data-tier="0" hidden>
        <b data-id="flowLabel">{t("FLOW", "心流")}</b>
        <span>
          <i data-id="flowFill" />
        </span>
      </div>
      <div className="drift" data-id="drift" data-tier="0" hidden>
        {t("Drift", "漂移")}
        <span>
          <i data-id="driftFill" />
        </span>
      </div>
      <div className="draft" data-id="draft" hidden>
        {t("Draft", "尾流")}
        <span>
          <i data-id="charge" />
        </span>
      </div>
      <div className="raceStats absolute">
        <div className="flex">
          <div hidden={solo}>
            <small>
              <Flag size={15} fill="currentColor" />
              {t("Position", "排名")}
            </small>
            <strong data-id="pos">{sim.activeCount}</strong>
            <i data-id="posTotal">/ {sim.activeCount}</i>
          </div>
          <div className="split" hidden={solo} />
          <div>
            <small>
              <RotateCw size={15} />
              {solo ? t("Time trial", "计时挑战") : t("Lap", "圈数")}
            </small>
            <strong data-id="lap">1</strong>
            <i>/ {sim.now[3]}</i>
          </div>
        </div>
        <div className="lapProgress">
          <i data-id="progress" />
        </div>
        <div className="lapTime flex items-center">
          <Timer size={17} />
          <span data-id="timer">00:00.000</span>
        </div>
        <div className="timing" data-id="split">
          {solo && !session.ghost.length ? t("Set a ghost", "刷新影子") : ""}
        </div>
      </div>
      <div className="gateCount">
        <Zap /> <span data-id="gates" />
      </div>
      <Course sim={sim} />
      {!solo &&
        Array.from({ length: RIDERS }, (_, i) => (
          <div hidden key={i} data-id={"tag" + i} className="rival absolute">
            <div>
              <b
                style={{ background: sim.isOnline ? sim.slotPaint[i] : colors[i] }}
                data-id={"rank" + i}
              >
                {i + 1}
              </b>
              <em data-id={"name" + i}>{sim.slotNames[i] || names[i]}</em>
              <span hidden className="botChip" data-id={"bot" + i}>
                BOT
              </span>
              <span hidden className="nemTag" data-id={"nem" + i}>
                {t("RIVAL", "宿敌")}
              </span>
              <kbd hidden data-id={"strike" + i} />
              <i data-id={"hp" + i} />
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
