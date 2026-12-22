import { useCallback, useState } from "react";
import {
  ArrowLeft,
  ArrowRight,
  HandFist,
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

function TouchControls({ session }: { session: Session }) {
  const t = session.label.bind(session);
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
    { key: C.Brake, name: "Brake", icon: t("Brake", "刹车") },
    { key: C.Gas, name: "Throttle", icon: t("Gas", "油门") },
    { key: C.Nitro, name: "Nitro", icon: <Zap /> },
  ];
  return (
    <div
      style={{ opacity: session.config.opacity / 100 }}
      data-auto={session.profile.auto}
      className="touchControls absolute inset-0 pointer-events-none"
    >
      {controls.map((c) => (
        <button
          key={c.key}
          aria-label={c.name}
          data-action={c.key}
          hidden={
            (session.profile.auto && c.key === C.Gas) ||
            (session.sim.solo && (c.key === C.StrikeLeft || c.key === C.StrikeRight))
          }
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
  return (
    <div
      lang={p.zh ? "zh-CN" : "en"}
      data-mode={mode}
      className="hud absolute inset-0 pointer-events-none"
    >
      <div className="shading absolute inset-0" />
      {mode !== "racing" && <Panel s={session} />}
      {(mode === "ready" || mode === "racing") && (
        <>
          {mode === "racing" && <Instruments session={session} onGear={onGear} />}
          <div className="tools absolute flex pointer-events-auto">
            {mode === "ready" && (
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
            {mode === "racing" && (
              <button
                aria-label={t("Pause", "暂停")}
                title="Pause (Esc)"
                onClick={() => session.pause()}
              >
                <Pause fill="currentColor" />
              </button>
            )}
          </div>
          {mode === "racing" && !session.sim.solo && (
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
        </>
      )}
      {mode === "racing" && <TouchControls session={session} />}
    </div>
  );
}
