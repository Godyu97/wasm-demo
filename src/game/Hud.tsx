import { useCallback, useRef, useState, type PointerEvent, type ReactNode } from "react";
import {
  ArrowLeft,
  ArrowRight,
  HandFist,
  ChevronsUp,
  CirclePause,
  Keyboard,
  Pause,
  Settings,
  Volume2,
  VolumeX,
  Zap,
} from "lucide-react";
import { type Session, type Mode, keyName } from "./session";
import { Instruments } from "./instruments";
import { Control as C, items, weapons } from "./simulation";
import { itemIcons, weaponIcons, weaponNames, itemNames } from "./weapons";
import { Panel } from "./menus";
export { Brand } from "./menus";

type Finger = { action: C; steer?: number };

function TouchControls({ session }: { session: Session }) {
  const t = session.label.bind(session);
  const { auto, mirror } = session.profile;
  const fingers = useRef(new Map<number, Finger>());
  const [pressed, setPressed] = useState(0);

  // Capture on the deck, not on an individual pedal. A thumb can change
  // pedals in one stroke while another finger keeps steering or attacking.
  function sync(deck: HTMLDivElement) {
    let held = 0;
    let axis: number | null = null;
    for (const finger of fingers.current.values()) {
      if (finger.steer != null) axis = finger.steer;
      else held |= finger.action;
    }
    session.setTouch(held, axis);
    deck.style.setProperty("--steer", String(axis ?? 0));
    setPressed(held | (axis ? (axis < 0 ? C.Left : C.Right) : 0));
  }
  function move(e: PointerEvent<HTMLDivElement>) {
    const finger = fingers.current.get(e.pointerId);
    if (!finger) return;
    if (finger.action === C.Left || finger.action === C.Right) {
      const bar = e.currentTarget.querySelector(".steering")!.getBoundingClientRect();
      const x = ((e.clientX - bar.left) / bar.width) * 2 - 1;
      finger.steer = Math.sign(x) * Math.min(1, Math.max(0, Math.abs(x) - 0.07) / 0.6);
    } else if (finger.action & (C.Gas | C.Brake | C.Nitro)) {
      const target = document
        .elementFromPoint(e.clientX, e.clientY)
        ?.closest<HTMLButtonElement>(".pedals button");
      if (target) finger.action = Number(target.dataset.action);
    }
    sync(e.currentTarget);
  }
  function end(e: PointerEvent<HTMLDivElement>) {
    if (fingers.current.delete(e.pointerId)) sync(e.currentTarget);
  }
  const control = (action: C, label: string, icon: ReactNode, className = "") => (
    <button
      data-action={action}
      aria-label={label}
      aria-pressed={!!(pressed & action)}
      className={className}
      onClick={(e) => {
        if (!e.detail) {
          session.input(action, true);
          session.input(action, false);
        }
      }}
    >
      {icon}
    </button>
  );
  return (
    <div
      className="touchControls"
      style={{ opacity: session.config.opacity / 100 }}
      data-auto={auto}
      data-mirror={mirror}
      onPointerDown={(e) => {
        const action = Number((e.target as Element).closest<HTMLButtonElement>("button")?.dataset.action);
        if (!action) return;
        e.preventDefault();
        e.currentTarget.setPointerCapture(e.pointerId);
        fingers.current.set(e.pointerId, { action });
        move(e);
      }}
      onPointerMove={move}
      onPointerUp={end}
      onPointerCancel={end}
      onLostPointerCapture={end}
    >
      <div className="steering">
        {control(C.Left, t("Steer left", "左转"), <ArrowLeft />)}
        {control(C.Right, t("Steer right", "右转"), <ArrowRight />)}
        <i />
      </div>
      <div className="pedals">
        {control(
          C.Brake,
          t("Brake", "刹车"),
          <>
            <CirclePause />
            {t("Brake", "刹车")}
          </>,
          "brakePedal",
        )}
        {control(C.Nitro, t("Nitro", "氮气"), <Zap fill="currentColor" />, "boostPedal")}
        {!auto &&
          control(
            C.Gas,
            t("Throttle", "油门"),
            <>
              <ChevronsUp />
              {t("Gas", "油门")}
            </>,
            "gasPedal",
          )}
      </div>
      {!session.sim.solo && session.sim.combatEnabled && (
        <>
          {control(
            C.StrikeLeft,
            t("Attack left", "左击"),
            <>
              <HandFist />
              {t("L", "左击")}
            </>,
            "punch leftPunch",
          )}
          {control(
            C.StrikeRight,
            t("Attack right", "右击"),
            <>
              {t("R", "右击")}
              <HandFist />
            </>,
            "punch rightPunch",
          )}
        </>
      )}
    </div>
  );
}

export default function Hud({ session, mode, sound }: { session: Session; mode: Mode; sound: boolean }) {
  const [{ weapon, item, pad }, setLoadout] = useState({ weapon: 0, item: 0, pad: false });
  const onGear = useCallback(
    (weapon: number, item: number, pad: boolean) => setLoadout({ weapon, item, pad }),
    [],
  );
  const { profile: p } = session,
    t = session.label.bind(session);
  const Weapon = weaponIcons[weapon],
    Item = itemIcons[item];
  const racingHud =
    mode === "racing" ||
    mode === "online_racing" ||
    mode === "online_paused" ||
    mode === "online_controls" ||
    mode === "online_settings";
  const activeDriving = mode === "racing" || mode === "online_racing";
  const showTools =
    mode === "ready" ||
    mode === "racing" ||
    mode === "online_racing" ||
    mode === "online_entry" ||
    mode === "lobby";
  const showLang = mode === "ready" || mode === "online_entry" || mode === "lobby";
  const showGear =
    activeDriving &&
    !session.sim.solo &&
    session.sim.combatEnabled &&
    !session.isLocalFinishedOnline;
  return (
    <div
      lang={p.zh ? "zh-CN" : "en"}
      data-mode={mode}
      data-mirror={p.mirror}
      data-auto={p.auto}
      className="hud absolute inset-0 pointer-events-none"
    >
      <div className="shading absolute inset-0" />
      {racingHud && <Instruments session={session} onGear={onGear} />}
      {!activeDriving && <Panel s={session} />}
      {showTools && (
        <div className="tools absolute flex pointer-events-auto">
          {showLang && (
            <button
              aria-label={t("中文", "English")}
              title={t("简体中文", "English")}
              onClick={() => session.changeProfile({ zh: !p.zh })}
            >
              {t("中", "EN")}
            </button>
          )}
          <button
            aria-label={sound ? t("Mute sound", "静音") : t("Enable sound", "开启声音")}
            title="Sound (M)"
            aria-pressed={sound}
            onClick={(e) => {
              e.currentTarget.blur();
              session.toggleSound();
            }}
          >
            {sound ? <Volume2 /> : <VolumeX />}
          </button>
          <button
            aria-label={t("Controls", "操作指南")}
            title={t("Controls (H)", "操作指南 (H)")}
            onClick={() => session.controls()}
          >
            <Keyboard />
          </button>
          {mode === "ready" && (
            <button
              aria-label={t("Settings", "设置")}
              title={t("Settings", "设置")}
              onClick={() => session.navigate("settings")}
            >
              <Settings />
            </button>
          )}
          {activeDriving && (
            <button aria-label={t("Pause", "暂停")} title="Pause (Esc)" onClick={() => session.pause()}>
              <Pause fill="currentColor" />
            </button>
          )}
        </div>
      )}
      {showGear && (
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
            <b>{p.zh ? weaponNames[weapon] : weapons[weapon]}</b>
            <kbd>{pad ? "Y" : keyName(session.config.bindings[7])}</kbd>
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
            <b>{p.zh ? itemNames[item] : items[item]}</b>
            <kbd>{pad ? "X" : keyName(session.config.bindings[8])}</kbd>
          </button>
        </div>
      )}
      {activeDriving && !session.isLocalFinishedOnline && <TouchControls session={session} />}
    </div>
  );
}
