import { useEffect, useState } from "react";
import {
  AlertTriangle,
  Bot,
  Check,
  ChevronsRight,
  Copy,
  Crown,
  ExternalLink,
  Flag,
  Gauge,
  Globe,
  Keyboard,
  Link2,
  LockKeyhole,
  LogOut,
  Play,
  RefreshCw,
  Settings,
  ShieldAlert,
  Shuffle,
  Swords,
  Timer,
  Trophy,
  UserX,
  Volume2,
  VolumeX,
  Wifi,
  WifiOff,
  X,
  Zap,
} from "lucide-react";
import { paint, neon, type Session } from "./session";
import { routes } from "./progress";
import { colors, weapons } from "./simulation";
import { weaponIcons, weaponNames } from "./weapons";
import { raceTime } from "./instruments";
import { isValidRoomKey, normalizeRoomKey, sanitizeNickname } from "./net/protocol";

const setups = (s: Session) =>
  s.profile.zh ? ["均衡", "抓地", "冲刺"] : ["Balanced", "Grip", "Sprint"];
const difficulty = (s: Session) =>
  s.profile.zh ? ["街头", "职业", "极限"] : ["Street", "Pro", "Elite"];

function pingTier(ms: number, connected: boolean): "good" | "warn" | "bad" | "off" {
  if (!connected) return "off";
  if (ms <= 0) return "good";
  if (ms < 85) return "good";
  if (ms <= 180) return "warn";
  return "bad";
}

function copyText(text: string): Promise<boolean> {
  if (typeof navigator !== "undefined" && navigator.clipboard?.writeText) {
    return navigator.clipboard
      .writeText(text)
      .then(() => true)
      .catch(() => fallbackCopy(text));
  }
  return Promise.resolve(fallbackCopy(text));
}

function fallbackCopy(text: string): boolean {
  try {
    const el = document.createElement("textarea");
    el.value = text;
    el.style.position = "fixed";
    el.style.opacity = "0";
    document.body.appendChild(el);
    el.select();
    const ok = document.execCommand("copy");
    document.body.removeChild(el);
    return ok;
  } catch {
    return false;
  }
}

export function OnlineEntry({ s }: { s: Session }) {
  const t = s.label.bind(s);
  const [nick, setNick] = useState(s.nickname);
  const [roomInput, setRoomInput] = useState(s.pendingRoomKey);

  const normalizedKey = normalizeRoomKey(roomInput);
  const canJoin = isValidRoomKey(normalizedKey) && !s.onlineBusy;
  const health = s.onlineHealth;

  return (
    <div className="veil">
      <section className="pit onlineEntry" role="dialog" aria-label={t("Online Room", "在线对战")}>
        <button className="close" aria-label={t("Back", "返回")} onClick={() => s.pause()}>
          <X />
        </button>
        <small>MOTORUSH　//　ONLINE MULTIPLAYER</small>
        <h2>{t("Online Room", "在线对战")}</h2>

        <div className="onlineServerBar" data-ok={health?.ok ? "true" : "false"}>
          {health?.ok ? <Wifi size={15} /> : <WifiOff size={15} />}
          <span>
            {health?.ok
              ? t(
                  `Server online · ${health.data?.activeRooms ?? 0} rooms · ${health.data?.onlinePlayers ?? 0} players`,
                  `服务器在线 · ${health.data?.activeRooms ?? 0} 房间 · ${health.data?.onlinePlayers ?? 0} 在线`,
                )
              : health
                ? t("Server unreachable or TLS untrusted", "服务器未连接或证书未信任")
                : t("Checking server...", "正在检测服务器…")}
          </span>
          <button
            type="button"
            className="miniIconBtn"
            title={t("Retry server check", "重新检测服务器")}
            onClick={() => void s.probeOnlineHealth()}
          >
            <RefreshCw size={14} />
          </button>
        </div>

        {s.onlineTlsError && (
          <div className="onlineAlert tls">
            <ShieldAlert size={18} />
            <div>
              <strong>{t("Trust LAN TLS Certificate", "需要信任局域网 HTTPS 证书")}</strong>
              <p>
                {t(
                  "Your browser has not trusted this server's local certificate yet. Open the link below, click Advanced → Proceed, then come back and retry.",
                  "当前浏览器尚未信任本地服务器证书。请先点击下方链接并选择“高级 → 继续前往”，再返回点击重试。",
                )}
              </p>
              <a href={s.net.healthUrl} target="_blank" rel="noreferrer" className="tlsLink">
                {s.net.healthUrl} <ExternalLink size={13} />
              </a>
            </div>
          </div>
        )}

        {s.onlineError && (
          <div className="onlineAlert err" role="alert">
            <AlertTriangle size={17} />
            <span>{s.onlineError}</span>
          </div>
        )}

        <div className="onlineField">
          <label htmlFor="moto-nick">{t("Rider nickname (1–16 chars)", "车手昵称（1–16 字）")}</label>
          <input
            id="moto-nick"
            type="text"
            maxLength={16}
            value={nick}
            placeholder="Rider-4821"
            onChange={(e) => {
              setNick(e.target.value);
              const clean = sanitizeNickname(e.target.value);
              if (clean) s.setNickname(clean);
            }}
            onBlur={() => {
              const clean = sanitizeNickname(nick);
              if (clean) {
                setNick(clean);
                s.setNickname(clean);
              }
            }}
          />
        </div>

        <button
          className="primaryAction"
          disabled={s.onlineBusy}
          onClick={() => {
            const clean = sanitizeNickname(nick);
            if (clean) s.setNickname(clean);
            void s.createOnlineRoom();
          }}
        >
          <Globe />
          {s.onlineBusy ? t("Connecting...", "正在连接…") : t("Create Room", "创建房间")}
          <ChevronsRight />
        </button>

        <div className="onlineDivider">
          <span>{t("OR JOIN WITH ROOM KEY", "或输入 6 位房间号加入")}</span>
        </div>

        <div className="joinRow">
          <input
            type="text"
            className="roomKeyInput"
            aria-label={t("6-character Room Key", "6 位房间号")}
            placeholder="K7M2PX"
            maxLength={9}
            value={roomInput}
            onChange={(e) => {
              const next = normalizeRoomKey(e.target.value);
              setRoomInput(next);
              s.setPendingRoomKey(next);
            }}
            onKeyDown={(e) => {
              if (e.key === "Enter" && canJoin) {
                const clean = sanitizeNickname(nick);
                if (clean) s.setNickname(clean);
                void s.joinOnlineRoom(normalizedKey);
              }
            }}
          />
          <button
            className="joinBtn"
            disabled={!canJoin}
            onClick={() => {
              const clean = sanitizeNickname(nick);
              if (clean) s.setNickname(clean);
              void s.joinOnlineRoom(normalizedKey);
            }}
          >
            {t("Join Room", "加入房间")}
          </button>
        </div>

        <p className="onlineHint">
          {t(
            "2–8 players · No account needed · Share the 6-char Key or invite link to race together.",
            "支持 2–8 人同场竞速 · 无需登录 · 创建房间后分享 6 位房间号或邀请链接即可开跑。",
          )}
        </p>
      </section>
    </div>
  );
}

export function Lobby({ s }: { s: Session }) {
  const t = s.label.bind(s);
  const room = s.onlineRoom;
  const [copied, setCopied] = useState<"" | "key" | "link">("");
  const [nickEdit, setNickEdit] = useState(s.nickname);
  const changedKeys = s.onlineChangedSettings;

  if (!room) return null;

  const me = room.slots[s.onlineSlot];
  const isHost = room.hostSlot === s.onlineSlot;
  const { settings } = room;
  const minHumans = room.allowSoloStart ? 1 : 2;
  const unreadyGuests = room.slots.filter(
    (sl) => sl.kind === "human" && !sl.isHost && sl.connected && !sl.ready,
  );
  const canStart = isHost && room.humanCount >= minHumans && unreadyGuests.length === 0;
  const pTier = pingTier(s.onlinePingMs, s.onlineConnState === "connected");
  const inviteUrl =
    typeof window !== "undefined"
      ? `${window.location.origin}/moto?room=${room.roomKey}`
      : `/moto?room=${room.roomKey}`;

  const flashCopy = (kind: "key" | "link", value: string) => {
    void copyText(value).then((ok) => {
      if (!ok) return;
      setCopied(kind);
      setTimeout(() => setCopied(""), 2000);
    });
  };

  return (
    <div className="veil lobbyVeil">
      <section className="pit wide lobbyPanel" role="dialog" aria-label={t("Room Lobby", "对战大厅")}>
        {/* Top info bar */}
        <header className="lobbyHeader">
          <div className="lobbyKeyBlock">
            <small>{t("ROOM KEY", "房间号")}</small>
            <div className="lobbyKeyRow">
              <strong className="roomKeyCode" data-testid="room-key">
                {room.roomKey}
              </strong>
              <button
                type="button"
                className="chipBtn"
                onClick={() => flashCopy("key", room.roomKey)}
              >
                {copied === "key" ? <Check size={14} /> : <Copy size={14} />}
                {copied === "key" ? t("Copied", "已复制") : t("Copy Key", "复制房号")}
              </button>
              <button
                type="button"
                className="chipBtn"
                onClick={() => flashCopy("link", inviteUrl)}
              >
                {copied === "link" ? <Check size={14} /> : <Link2 size={14} />}
                {copied === "link" ? t("Link Copied", "链接已复制") : t("Invite Link", "复制链接")}
              </button>
            </div>
          </div>

          <div className="lobbyMeta">
            <span className="lobbyCount">
              {room.humanCount} / 8 {t("PLAYERS", "人")}
            </span>
            <span className={"pingBadge " + pTier} title={t("Network latency", "网络延迟")}>
              <i />
              {s.onlinePingMs > 0 ? `${s.onlinePingMs} ms` : "…"}
            </span>
            <button
              type="button"
              className="chipBtn dangerBtn"
              onClick={() => s.leaveOnlineRoom(false)}
            >
              <LogOut size={14} />
              {t("Leave", "退出")}
            </button>
          </div>
        </header>

        {s.onlineToast && (
          <div className="lobbyToast" role="status">
            {s.onlineToast}
          </div>
        )}

        <div className="lobbyGrid">
          {/* Left: 8-Slot Roster */}
          <div className="lobbyRoster">
            <div className="sectionHead">
              <span>{t("GRID ROSTER (8 SLOTS)", "车手席位（8 席）")}</span>
              <small>
                {settings.aiFill
                  ? t("AI Fill ON", "AI 补位已开启")
                  : t("Humans only", "仅限真人")}
              </small>
            </div>
            <div className="slotList">
              {room.slots.map((slot) => {
                const isMe = slot.slot === s.onlineSlot;
                const WeaponIcon = weaponIcons[slot.weapon] ?? weaponIcons[0];
                const swatch =
                  slot.kind === "human"
                    ? paint[slot.paint] ?? colors[slot.slot]
                    : colors[slot.slot];
                return (
                  <div
                    key={slot.slot}
                    className={
                      "slotRow " +
                      slot.kind +
                      (isMe ? " isMe" : "") +
                      (!slot.connected && slot.kind === "human" ? " disconnected" : "")
                    }
                  >
                    <span className="slotSwatch" style={{ background: swatch }} />
                    <span className="slotNum">0{slot.slot + 1}</span>

                    {slot.kind === "empty" ? (
                      <span className="slotEmpty">{t("Waiting for player…", "等待加入…")}</span>
                    ) : (
                      <>
                        <div className="slotIdentity">
                          <strong>
                            {slot.isHost && <Crown size={14} className="hostCrown" />}
                            {slot.nickname}
                            {isMe && <em className="youTag">{t("YOU", "你")}</em>}
                            {slot.kind === "ai" && (
                              <em className="botTag">
                                <Bot size={12} /> BOT
                              </em>
                            )}
                          </strong>
                          <span className="slotLoadout">
                            <WeaponIcon size={12} />
                            {setups(s)[slot.tune]} ·{" "}
                            {s.profile.zh ? weaponNames[slot.weapon] : weapons[slot.weapon]}
                          </span>
                        </div>

                        <div className="slotStatus">
                          {slot.kind === "human" && (
                            <>
                              <span className={"slotPing " + pingTier(slot.pingMs, slot.connected)}>
                                {slot.connected
                                  ? slot.pingMs > 0
                                    ? `${slot.pingMs}ms`
                                    : "--"
                                  : t("OFFLINE", "断线")}
                              </span>
                              <span
                                className={
                                  "readyPill " +
                                  (slot.isHost ? "host" : slot.ready ? "ready" : "wait")
                                }
                              >
                                {slot.isHost
                                  ? t("HOST", "房主")
                                  : slot.ready
                                    ? t("READY", "已准备")
                                    : t("WAIT", "未准备")}
                              </span>
                              {isHost && !isMe && (
                                <button
                                  type="button"
                                  className="kickBtn"
                                  title={t("Kick player", "移出房间")}
                                  aria-label={t("Kick " + slot.nickname, "移出 " + slot.nickname)}
                                  onClick={() => s.kickOnlinePlayer(slot.slot)}
                                >
                                  <UserX size={14} />
                                </button>
                              )}
                            </>
                          )}
                        </div>
                      </>
                    )}
                  </div>
                );
              })}
            </div>
          </div>

          {/* Right: Room Settings + Quick Garage */}
          <div className="lobbyConfig">
            <div className="configCard">
              <div className="sectionHead">
                <span>{t("RACE SETTINGS", "比赛规则")}</span>
                <small>{isHost ? t("Host editable", "房主可调") : t("Host controlled", "房主配置")}</small>
              </div>

              {/* Track selector */}
              <div className={"settingBlock" + (changedKeys.includes("track") ? " flash" : "")}>
                <label>{t("Circuit", "赛道选择")}</label>
                <div className="trackChipGrid">
                  <button
                    type="button"
                    disabled={!isHost}
                    aria-pressed={settings.track === -1}
                    onClick={() => s.updateOnlineSettings({ track: -1 })}
                  >
                    <Shuffle size={13} />
                    {t("Random", "随机赛道")}
                  </button>
                  {routes.map((r, idx) => (
                    <button
                      key={r.en}
                      type="button"
                      disabled={!isHost}
                      aria-pressed={settings.track === idx}
                      onClick={() => s.updateOnlineSettings({ track: idx })}
                    >
                      <i className="trackDot" style={{ background: r.color }} />
                      {t(r.en, r.zh)}
                    </button>
                  ))}
                </div>
                {settings.track >= 0 && routes[settings.track] && (
                  <p className="trackSubInfo">
                    {routes[settings.track].place} ·{" "}
                    {t(routes[settings.track].terrain[0], routes[settings.track].terrain[1])}
                  </p>
                )}
              </div>

              {/* Laps + Mode */}
              <div className="settingTwoCol">
                <div className={"settingBlock" + (changedKeys.includes("laps") ? " flash" : "")}>
                  <label>{t("Laps", "比赛圈数")}</label>
                  <div className="row compact">
                    {[1, 2, 3].map((n) => (
                      <button
                        key={n}
                        type="button"
                        disabled={!isHost}
                        aria-pressed={settings.laps === n}
                        onClick={() => s.updateOnlineSettings({ laps: n })}
                      >
                        {n} {t(n === 1 ? "Lap" : "Laps", "圈")}
                      </button>
                    ))}
                  </div>
                </div>

                <div className={"settingBlock" + (changedKeys.includes("combat") ? " flash" : "")}>
                  <label>{t("Mode", "对战模式")}</label>
                  <div className="row compact">
                    <button
                      type="button"
                      disabled={!isHost}
                      aria-pressed={settings.combatEnabled}
                      onClick={() => s.updateOnlineSettings({ combatEnabled: true })}
                    >
                      <Swords size={13} />
                      {t("Combat", "战斗竞速")}
                    </button>
                    <button
                      type="button"
                      disabled={!isHost}
                      aria-pressed={!settings.combatEnabled}
                      onClick={() => s.updateOnlineSettings({ combatEnabled: false })}
                    >
                      <Flag size={13} />
                      {t("Pure Race", "纯净竞速")}
                    </button>
                  </div>
                </div>
              </div>

              {/* AI Fill + Difficulty */}
              <div className={"settingBlock" + (changedKeys.includes("ai") ? " flash" : "")}>
                <div className="aiHeader">
                  <label>{t("AI Bot Fill (to 8 riders)", "AI 补位（补满 8 车）")}</label>
                  <button
                    type="button"
                    className="miniToggle"
                    role="switch"
                    aria-checked={settings.aiFill}
                    disabled={!isHost}
                    onClick={() => s.updateOnlineSettings({ aiFill: !settings.aiFill })}
                  >
                    {settings.aiFill ? t("ON", "开") : t("OFF", "关")}
                  </button>
                </div>
                {settings.aiFill && (
                  <div className="row compact">
                    {difficulty(s).map((name, lvl) => (
                      <button
                        key={name}
                        type="button"
                        disabled={!isHost}
                        aria-pressed={settings.aiLevel === lvl}
                        onClick={() => s.updateOnlineSettings({ aiLevel: lvl })}
                      >
                        {name}
                      </button>
                    ))}
                  </div>
                )}
              </div>
            </div>

            {/* Inline Quick Garage */}
            <div className="configCard">
              <div className="sectionHead">
                <span>{t("QUICK GARAGE", "车库快捷配置")}</span>
                <small>{t("Syncs live", "即时同步")}</small>
              </div>

              <div className="quickNickRow">
                <input
                  type="text"
                  maxLength={16}
                  value={nickEdit}
                  aria-label={t("Nickname", "昵称")}
                  onChange={(e) => setNickEdit(e.target.value)}
                  onBlur={() => {
                    const clean = sanitizeNickname(nickEdit);
                    if (clean && clean !== s.nickname) {
                      setNickEdit(clean);
                      s.updateOnlineProfile({ nickname: clean });
                    }
                  }}
                  onKeyDown={(e) => {
                    if (e.key === "Enter") {
                      const clean = sanitizeNickname(nickEdit);
                      if (clean) {
                        setNickEdit(clean);
                        s.updateOnlineProfile({ nickname: clean });
                      }
                      e.currentTarget.blur();
                    }
                  }}
                />
              </div>

              <div className="swatchGroup">
                <span>{t("Paint", "涂装")}</span>
                <div className="row swatches compact">
                  {paint.map((hex, i) => {
                    const locked = i === 6 && !s.unlocked;
                    return (
                      <button
                        key={hex}
                        type="button"
                        disabled={locked}
                        aria-label={"paint " + hex}
                        style={{ background: hex }}
                        aria-pressed={s.config.body === i}
                        onClick={() => s.updateOnlineProfile({ paint: i })}
                      >
                        {locked && <LockKeyhole size={12} />}
                      </button>
                    );
                  })}
                </div>
              </div>

              <div className="swatchGroup">
                <span>{t("Neon", "灯带")}</span>
                <div className="row swatches compact">
                  {neon.map((hex, i) => (
                    <button
                      key={hex}
                      type="button"
                      aria-label={"neon " + hex}
                      style={{ background: hex }}
                      aria-pressed={s.config.lights === i}
                      onClick={() => s.updateOnlineProfile({ neon: i })}
                    />
                  ))}
                </div>
              </div>

              <div className="settingTwoCol">
                <div>
                  <span className="miniLabel">{t("Tune", "调校")}</span>
                  <div className="row compact">
                    {setups(s).map((name, i) => (
                      <button
                        key={name}
                        type="button"
                        aria-pressed={s.profile.tune === i}
                        onClick={() => s.updateOnlineProfile({ tune: i })}
                      >
                        {name}
                      </button>
                    ))}
                  </div>
                </div>
                <div>
                  <span className="miniLabel">{t("Weapon", "起始武器")}</span>
                  <div className="row compact">
                    {weaponIcons.map((Icon, i) => (
                      <button
                        key={i}
                        type="button"
                        title={s.profile.zh ? weaponNames[i] : weapons[i]}
                        aria-pressed={s.config.weapon === i}
                        onClick={() => s.updateOnlineProfile({ weapon: i })}
                      >
                        <Icon size={14} />
                      </button>
                    ))}
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>

        {/* Footer actions */}
        <footer className="lobbyFooter">
          {isHost ? (
            <>
              <span className="lobbyStatusNote">
                {room.humanCount < minHumans
                  ? t(
                      "Invite at least 1 more player to start the race.",
                      "至少需要 2 名真人玩家才能开赛，分享房号邀请好友吧！",
                    )
                  : unreadyGuests.length > 0
                    ? t(
                        `Waiting for ${unreadyGuests.length} player(s) to ready up…`,
                        `还有 ${unreadyGuests.length} 位玩家尚未准备…`,
                      )
                    : t("All riders ready — hit Start Race!", "全员就绪，可以发车！")}
              </span>
              <button
                type="button"
                className="primaryAction startRaceBtn"
                disabled={!canStart}
                onClick={() => s.startOnlineRace()}
              >
                <Play size={18} />
                {t("Start Race", "开始比赛")}
                <ChevronsRight />
              </button>
            </>
          ) : (
            <>
              <span className="lobbyStatusNote">
                {me?.ready
                  ? t("Ready! Waiting for host to start the race…", "已准备，等待房主开始比赛…")
                  : t("Check your bike & click Ready when set.", "确认配置后点击“准备”等待发车。")}
              </span>
              <button
                type="button"
                className={(me?.ready ? "" : "primaryAction ") + "startRaceBtn"}
                onClick={() => s.toggleOnlineReady()}
              >
                <Check size={18} />
                {me?.ready ? t("Cancel Ready", "取消准备") : t("Ready", "准备")}
              </button>
            </>
          )}
        </footer>
      </section>
    </div>
  );
}

export function OnlineLoading({ s }: { s: Session }) {
  const t = s.label.bind(s);
  const info = s.onlineLoading;
  const route = routes[info?.track ?? s.onlineTrackId] ?? routes[0];
  return (
    <div className="veil">
      <section className="pit onlineLoading" role="status" aria-label={t("Loading race", "正在加载比赛")}>
        <small>ONLINE RACE　//　SYNCING GRID</small>
        <h2>{t(route.en, route.zh)}</h2>
        <p>
          {info ? `${info.laps} ${t(info.laps === 1 ? "Lap" : "Laps", "圈")}` : ""} ·{" "}
          {info?.combatEnabled ? t("Standard Combat", "标准战斗竞速") : t("Pure Racing", "纯净竞速")}
        </p>
        <div className="loadingStrip" style={{ margin: "18px auto" }} />
        <p className="onlineHint">
          {t("Loading circuit & waiting for all riders…", "正在加载赛道并等待所有车手就绪…")}
        </p>
      </section>
    </div>
  );
}

export function OnlinePause({ s }: { s: Session }) {
  const t = s.label.bind(s);
  const [confirmLeave, setConfirmLeave] = useState(false);

  return (
    <div className="veil onlinePauseVeil">
      <section className="pit onlinePause" role="dialog" aria-label={t("Online Menu", "在线菜单")}>
        <button className="close" aria-label={t("Resume", "继续驾驶")} onClick={() => s.pause()}>
          <X />
        </button>
        <small className="liveNotice">
          <Wifi size={13} /> {t("LIVE RACE CONTINUES", "比赛仍在实时进行中")}
        </small>
        <h2>{t("Online Menu", "在线菜单")}</h2>

        <button className="primaryAction" onClick={() => s.pause()}>
          {t("Resume Driving", "继续驾驶")}
        </button>
        <button onClick={() => s.toggleSound()}>
          {s.sound ? <Volume2 size={17} /> : <VolumeX size={17} />}
          {s.sound ? t("Sound: ON", "声音：开") : t("Sound: OFF", "声音：关")}
        </button>
        <button onClick={() => s.navigate("online_controls")}>
          <Keyboard size={17} />
          {t("Controls", "操作指南")}
        </button>
        <button onClick={() => s.navigate("online_settings")}>
          <Settings size={17} />
          {t("Settings", "设置")}
        </button>
        <button
          className={confirmLeave ? "dangerConfirm" : "dangerBtn"}
          onClick={() => {
            if (!confirmLeave) {
              setConfirmLeave(true);
              return;
            }
            s.leaveOnlineRoom(true);
          }}
        >
          <LogOut size={17} />
          {confirmLeave
            ? t("Confirm Leave Room", "确认离开房间")
            : t("Leave Room", "退出比赛 / 离开房间")}
        </button>
      </section>
    </div>
  );
}

export function OnlineResults({ s }: { s: Session }) {
  const t = s.label.bind(s);
  const res = s.onlineResults;
  const [returnSecs, setReturnSecs] = useState(20);

  useEffect(() => {
    if (!res) return;
    const update = () => {
      const left = Math.max(
        0,
        Math.ceil((res.returnLobbyAtMs - s.net.estimatedServerTimeMs()) / 1000),
      );
      setReturnSecs(left);
    };
    update();
    const timer = setInterval(update, 500);
    return () => clearInterval(timer);
  }, [res, s]);

  if (!res) return null;

  const me = res.standings.find((r) => r.slot === s.onlineSlot);
  const isHost = s.onlineRoom?.hostSlot === s.onlineSlot;
  const route = routes[res.track] ?? routes[0];
  const splits = s.history
    .map((v, i, all) => [(400 * i) / Math.max(1, all.length - 1), 59 - v * 0.68].join(","))
    .join(" ");

  return (
    <div className="veil">
      <section className="pit wide onlineResults" role="dialog" aria-label={t("Race Results", "比赛结算")}>
        <small>
          ONLINE RESULTS　//　{t(route.en, route.zh)}
        </small>
        <h2>
          {me?.rank === 1
            ? t("Victory!", "冠军！")
            : me?.dnf
              ? t("Finished · DNF", "本局结束 · 未完赛")
              : t(`Finished P${me?.rank ?? "-"}`, `完赛 · 第 ${me?.rank ?? "-"} 名`)}
        </h2>

        {/* Highlights */}
        {(res.highlights.fastestLap || res.highlights.mostKos) && (
          <div className="highlightRow">
            {res.highlights.fastestLap && (
              <div className="highlightChip lap">
                <Timer size={15} />
                <span>{t("Fastest Lap", "最快单圈")}</span>
                <strong>{res.highlights.fastestLap.nickname}</strong>
                <b>{raceTime(res.highlights.fastestLap.time)}</b>
              </div>
            )}
            {res.highlights.mostKos && (
              <div className="highlightChip ko">
                <Trophy size={15} />
                <span>{t("Most KOs", "最多击倒")}</span>
                <strong>{res.highlights.mostKos.nickname}</strong>
                <b>{res.highlights.mostKos.kos} KO</b>
              </div>
            )}
          </div>
        )}

        <div className="twoCols onlineResCols">
          {/* Personal telemetry */}
          <div>
            <div className="summary">
              <strong>
                P{me?.rank ?? "-"} / {res.standings.length}
              </strong>
              <strong>
                {me?.dnf || me?.finishTime == null ? "DNF" : raceTime(me.finishTime)}
              </strong>
            </div>

            {s.history.length > 1 && (
              <svg className="trace" viewBox="0 0 400 60" preserveAspectRatio="none">
                <polyline fill="none" stroke="currentColor" strokeWidth="2" points={splits} />
              </svg>
            )}

            {me && (
              <>
                <p className="specRow">
                  <Gauge />
                  {t("Top speed", "最高时速")}
                  <span>{Math.round(me.peakSpeedKmh)} KM/H</span>
                </p>
                <p className="specRow">
                  <Zap />
                  {t("Boost gates", "加速门")}
                  <span>
                    {me.gates} (×{me.longestChain})
                  </span>
                </p>
                <p className="specRow">
                  <ChevronsRight />
                  {t("Draft passes", "尾流超车")}
                  <span>{me.draftPasses}</span>
                </p>
                <p className="specRow">
                  <Swords />
                  {t("KOs / Parry clashes", "击倒 / 拼刀")}
                  <span>
                    {me.kos} KO · {me.clashes}
                  </span>
                </p>
                {me.driftBoosts > 0 && (
                  <p className="specRow">
                    <Zap />
                    {t("Drift boosts", "漂移涡轮")}
                    <span>×{me.driftBoosts}</span>
                  </p>
                )}
                {me.laps.length > 0 && (
                  <p className="lapList">
                    {me.laps.map((lv, idx) => (
                      <span key={idx}>
                        L{idx + 1} {raceTime(lv)}
                      </span>
                    ))}
                  </p>
                )}
              </>
            )}
          </div>

          {/* 8-slot standings table */}
          <div className="ranking onlineStandingList">
            <small>
              {t("Final standings", "最终排名")}
              <span>{t("Time / Best / KO", "成绩 / 最快圈 / 击倒")}</span>
            </small>
            {res.standings.map((row) => {
              const isMe = row.slot === s.onlineSlot;
              const swatch =
                row.kind === "human" ? paint[row.paint] ?? colors[row.slot] : colors[row.slot];
              const timeStr = row.dnf
                ? "DNF"
                : row.rank === 1 && row.finishTime != null
                  ? raceTime(row.finishTime)
                  : row.gapSeconds != null
                    ? `+${row.gapSeconds.toFixed(3)} s`
                    : row.finishTime != null
                      ? raceTime(row.finishTime)
                      : "DNF";
              return (
                <div key={row.slot} className={"onlineRow" + (isMe ? " you" : "")}>
                  <b>{row.rank}</b>
                  <i style={{ background: swatch }} />
                  <span className="rowName">
                    {row.nickname}
                    {row.kind === "ai" && <em className="miniTag">BOT</em>}
                    {row.offline && <em className="miniTag off">{t("OFF", "离线")}</em>}
                  </span>
                  <span className="rowTime">{timeStr}</span>
                  <span className="rowBest">{row.bestLap != null ? raceTime(row.bestLap) : "—"}</span>
                  <strong className="rowKo">{row.kos}</strong>
                </div>
              );
            })}
          </div>
        </div>

        <div className="onlineResultsFooter">
          <button
            className="primaryAction"
            disabled={!isHost && s.onlineReturnedVote}
            onClick={() => s.returnOnlineLobby()}
          >
            {!isHost && s.onlineReturnedVote
              ? t(`Waiting for lobby (${returnSecs}s)`, `等待返回大厅 (${returnSecs}s)`)
              : t(`Return to Lobby (${returnSecs}s)`, `返回大厅 (${returnSecs}s)`)}
          </button>
          <button className="dangerBtn" onClick={() => s.leaveOnlineRoom(true)}>
            <LogOut size={16} />
            {t("Leave Room", "离开房间")}
          </button>
        </div>
      </section>
    </div>
  );
}
