import { useEffect, useRef, useState } from "react";
import {
  ArrowRight,
  ArrowLeft,
  Mountain,
  CornerUpRight,
  Check,
  ChevronRight,
  ChevronsRight,
  Flag,
  Gauge,
  Globe,
  LockKeyhole,
  Map,
  Medal,
  RotateCcw,
  Timer,
  Trophy,
  Wrench,
  X,
  Zap,
} from "lucide-react";
import { actions, keyName, paint, neon, type Session } from "./session";
import { Course, raceTime } from "./instruments";
import { colors, names, weapons } from "./simulation";
import { cups, routes, medalIndex, points, standings, targets } from "./progress";
import { weaponIcons, weaponNames } from "./weapons";
import {
  Lobby,
  OnlineEntry,
  OnlineLoading,
  OnlinePause,
  OnlineResults,
} from "./onlineMenus";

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

const setups = (s: Session) => (s.profile.zh ? ["均衡", "抓地", "冲刺"] : ["Balanced", "Grip", "Sprint"]);
const difficulty = (s: Session) => (s.profile.zh ? ["街头", "职业", "极限"] : ["Street", "Pro", "Elite"]);

const lapLabel = (s: Session, n: number) => s.label(n + (n === 1 ? " lap" : " laps"), n + " 圈");
const time = (seconds: number) => (seconds ? raceTime(seconds) : "—");

function Home({ s }: { s: Session }) {
  const { config: c, profile: p } = s;
  const t = s.label.bind(s);
  const spec = cups[p.cup];
  const activeRounds = s.cupRounds(p.cup).length;
  const activeOngoing = activeRounds > 0 && activeRounds < spec.tracks.length;
  const otherId = p.cup === 1 ? 0 : 1;
  const otherRounds = s.cupRounds(otherId).length;
  const otherOngoing = otherRounds > 0 && otherRounds < cups[otherId].tracks.length;
  const cupHint = activeOngoing
    ? (p.cup === 1 ? "WT " : "GP ") + "0" + (activeRounds + 1)
    : otherOngoing
      ? (otherId === 1 ? "WT " : "GP ") + "0" + (otherRounds + 1)
      : t("2 CUPS", "双杯赛");
  const buttons = [
    [t("Quick race", "快速比赛"), Flag, () => s.start(), ""],
    [t("Online Room", "在线对战"), Globe, () => void s.openOnlineEntry(), t("2–8P", "联机")],
    [t("Grand Prix", "锦标赛"), Trophy, () => s.navigate("cup"), cupHint],
    [t("Time trial", "计时挑战"), Timer, () => s.tracks("trial"), ""],
    [t("Garage", "车库"), Wrench, () => s.navigate("garage"), ""],
  ] as const;
  return (
    <>
      <div className="homePanel">
        <Brand />
        <div className="navStack">
          {buttons.map(([name, Icon, fn, hint], i) => (
            <button key={name} onClick={fn} className={i === 0 ? "primaryAction" : ""}>
              <Icon />
              {name}
              {i === 0 ? (
                <ChevronsRight className="goArrow" />
              ) : hint ? (
                <small>{hint}</small>
              ) : (
                <ChevronRight className="routeArrow" />
              )}
            </button>
          ))}
        </div>
      </div>
      <button className="sector" onClick={() => s.tracks("quick")}>
        <span className="homePhoto">
          <Landscape id={c.track} />
          <Course sim={s.sim} preview />
        </span>
        <span>
          <small>
            {t("Track select", "选择赛道")}　0{c.track + 1} / 0{routes.length}
          </small>
          {t(routes[c.track].en, routes[c.track].zh)}
        </span>
        <ChevronRight />
      </button>
      <button className="model" onClick={() => s.navigate("garage")}>
        <span className="modelBadge" style={{ color: paint[c.body] }} />
        <span>
          <small>
            {setups(s)[p.tune]}
            {"　//　"}07
          </small>
          VOLT <b>R7</b>
        </span>
      </button>
    </>
  );
}

function Difficulty({ s }: { s: Session }) {
  return (
    <>
      <p>{s.label("Rival difficulty", "对手难度")}</p>
      <div className="row">
        {difficulty(s).map((name, i) => (
          <button
            key={name}
            aria-pressed={i === s.profile.level}
            onClick={() => {
              s.changeProfile({ level: i });
            }}
          >
            {name}
          </button>
        ))}
      </div>
    </>
  );
}

function Targets({ s, seconds }: { s: Session; seconds: number }) {
  const best = medalIndex(s.track, seconds);
  return (
    <div className="targets">
      {targets[s.track].map((limit, i) => (
        <div key={i} className={best === i ? "earned" : ""}>
          <Medal />
          <span>
            {(s.profile.zh ? ["金牌", "银牌", "铜牌"] : ["Gold", "Silver", "Bronze"])[i]}
            <b>{limit} s</b>
          </span>
        </div>
      ))}
    </div>
  );
}

function Landscape({ id }: { id: number }) {
  return (
    <span aria-hidden className="landscape" data-route={id}>
      <i />
    </span>
  );
}

function TrackMenu({ s }: { s: Session }) {
  const { profile: p, config: c, sim } = s,
    t = s.label.bind(s);
  const trial = s.selection === "trial";
  const best = trial ? p.trial : [p.single, p.double, c.best][p.laps - 1];
  const id = c.track,
    r = routes[id],
    title = trial ? t("Time trial", "计时挑战") : t("Track select", "选择赛道");
  const elevation = sim.road.table.filter((_, i) => i % 7 === 1);
  const rise = Math.round(Math.max(...elevation) - Math.min(...elevation));
  const list = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const strip = list.current!;
    const card = strip.children[id] as HTMLElement;
    strip.scrollTo({ left: card.offsetLeft - (strip.clientWidth - card.offsetWidth) / 2 });
  }, [id]);
  return (
    <section className="destinations" role="dialog" aria-label={title}>
      <div className="vista" key={id}>
        <Landscape id={id} />
      </div>
      <header>
        <button className="close" aria-label={t("Back", "返回")} onClick={() => s.pause()}>
          <ArrowLeft />
        </button>
        {title}
        <Course sim={sim} preview />
        <span>
          0{id + 1}　/　0{routes.length}
        </span>
      </header>
      <div className="location" key={r.en}>
        <small style={{ color: r.color }}>
          {r.place}　 /　 {r.tag}
        </small>
        <h2>{t(r.en, r.zh)}</h2>
        <div>
          <Map /> {(sim.road.length / 1000).toFixed(2)} km
          <Mountain /> {t("Relief", "落差")} {rise} m<span>{t(r.terrain[0], r.terrain[1])}</span>
        </div>
      </div>
      <div className="routeStrip" ref={list}>
        {routes.map((route, i) => (
          <button
            key={route.en}
            className="circuitChoice"
            aria-pressed={i === id}
            onClick={() => s.select(i)}
          >
            <Landscape id={i} />
            <b>0{i + 1}</b>
            {i === id && <Check />}
            <strong>{t(route.en, route.zh)}</strong>
          </button>
        ))}
      </div>
      <footer>
        {trial ? (
          <div className="trialSetup">
            <p>{t("One solo lap against your fastest ghost", "单人计时一圈，挑战自己的最快影子")}</p>
            <Targets s={s} seconds={best[id]} />
          </div>
        ) : (
          <>
            <div className="eventOption">
              <p>{t("Race distance", "比赛圈数")}</p>
              <div className="row">
                {[1, 2, 3].map((n) => (
                  <button
                    key={n}
                    aria-pressed={p.laps === n}
                    onClick={() => s.changeProfile({ laps: n })}
                  >
                    {lapLabel(s, n)}
                  </button>
                ))}
              </div>
            </div>
            <div className="eventOption">
              <Difficulty s={s} />
            </div>
          </>
        )}
        <div className="localTime">
          <p>
            {t("Best time", "最佳成绩")} <span>{time(best[id])}</span>
          </p>
          {!trial && (
            <p>
              {t("Best lap", "最快单圈")} <span>{time(c.lap[id])}</span>
            </p>
          )}
        </div>
        <button className="primaryAction" onClick={() => s.start(s.selection)}>
          {trial ? t("Start time trial", "开始计时") : t("Quick race", "快速比赛")} <ChevronsRight />
        </button>
      </footer>
    </section>
  );
}

function Garage({ s }: { s: Session }) {
  const c = s.config,
    t = s.label.bind(s);
  return (
    <>
      {(
        [
          ["body", paint],
          ["lights", neon],
        ] as const
      ).map(([k, palette]) => (
        <div key={k}>
          <p>{k === "body" ? t("Fairing paint", "车身涂装") : t("Neon strips", "灯带颜色")}</p>
          <div className="row swatches">
            {palette.map((v, i) => {
              const locked = k === "body" && i === 6 && !s.unlocked;
              return (
                <button
                  key={v}
                  aria-label={i === 6 ? t("Solar gold", "日曜金") : k + " " + v}
                  style={{ background: v }}
                  disabled={locked}
                  aria-pressed={c[k] === i}
                  onClick={() => {
                    c[k] = i;
                    s.save();
                  }}
                >
                  {locked && <LockKeyhole />}
                </button>
              );
            })}
          </div>
        </div>
      ))}
      <p>{t("Bike setup", "车辆调校")}</p>
      <div className="row">
        {setups(s).map((name, i) => (
          <button
            key={name}
            aria-pressed={s.profile.tune === i}
            onClick={() => s.changeProfile({ tune: i })}
          >
            {name}
          </button>
        ))}
      </div>
      <p className="tuneInfo">
        {s.profile.zh
          ? ["适合各种路况，转向和极速兼顾", "刹车更强，压弯更稳，极速降低", "直道更快，过弯需提前刹车"][
              s.profile.tune
            ]
          : [
              "Balanced steering and speed",
              "Stronger brakes and corner grip, less top speed",
              "More speed on straights, brake earlier",
            ][s.profile.tune]}
      </p>
      <p>{t("Starting weapon", "起始武器")}</p>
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
            {s.profile.zh ? weaponNames[i] : weapons[i]}
          </button>
        ))}
      </div>
      <p>
        {s.profile.zh
          ? [
              "贴身快速直拳，可招架对手挥击触发拼刀反制",
              "强力侧向推踢，可将对手猛撞护栏触发击倒",
              "最远攻击距离，抽断对手涡轮并造成甩尾失控",
              "重型破甲一击，粉碎护盾并附带巨额击退",
            ][c.weapon]
          : [
              "Fast close-range jab — counters enemy swings with a Parry Clash",
              "Heavy lateral shove to slam rivals into guardrails",
              "Longest reach whip that strips turbo and forces a skid wobble",
              "Heavy armor-breaker that shatters shields with massive knockback",
            ][c.weapon]}
      </p>
      <p className="specRow">
        <Medal />
        {s.unlocked
          ? t("Solar gold unlocked", "已解锁日曜金")
          : t("Finish top 3 in Neon Cup to unlock Solar gold", "霓虹杯总排名前三解锁日曜金")}
      </p>
      {s.worldUnlocked && (
        <p className="specRow badgeEarned">
          <Trophy />
          {t("World Tour Champion badge earned", "已获得世界巡回冠军徽章")}
        </p>
      )}

      <button className="primaryAction" onClick={() => s.start()}>
        {t("Quick race", "快速比赛")} <ChevronsRight />
      </button>
    </>
  );
}

function Classification({ s, cup }: { s: Session; cup: boolean }) {
  const t = s.label.bind(s);
  const rows = cup
    ? standings(s.cupRounds())
    : s.sim.order().map((id, last) => ({ id, last, total: 0 }));
  return (
    <div className="ranking">
      <small>
        {cup ? t("Cup standings", "锦标赛积分") : t("Race standings", "比赛名次")}
        <span>{cup ? t("Round　 /　Total", "本站　 /　总分") : t("Vs you", "与你的差距")}</span>
      </small>
      {rows.map(({ id, last, total }, i) => {
        const gap = Math.abs(Math.round(s.sim.distanceTo(id)));
        return (
          <div key={id} className={id === 0 ? "you" : ""}>
            <b>{i + 1}</b>
            <i style={{ background: id ? colors[id] : paint[s.config.body] }} />
            {id ? names[id] : t("You", "你")}
            {cup ? (
              <>
                <span>+{points[last]}</span>
                <strong>{total}</strong>
              </>
            ) : (
              <span>{id === 0 ? time(s.sim.now[4]) : (s.sim.finishGap(id) ?? "+" + gap + " m")}</span>
            )}
          </div>
        );
      })}
    </div>
  );
}

function Cup({ s }: { s: Session }) {
  const t = s.label.bind(s),
    p = s.profile;
  const spec = cups[p.cup];
  const rounds = s.cupRounds(p.cup);
  const totalRounds = spec.tracks.length;
  const completed = rounds.length === totalRounds ? 0 : rounds.length;
  const cupLevel = p.cup === 1 ? p.worldCupLevel : p.cupLevel;
  const cupMedal = p.cup === 1 ? p.worldMedal : p.medal;
  const cupUnlocked = p.cup === 1 ? s.worldUnlocked : s.unlocked;
  const [reset, setReset] = useState(false);
  return (
    <>
      <div className="row cupTabs" role="tablist" aria-label={t("Select cup", "选择杯赛")}>
        {cups.map((item) => {
          const doneCount = s.cupRounds(item.id).length;
          const inProg = doneCount > 0 && doneCount < item.tracks.length;
          return (
            <button
              key={item.key}
              role="tab"
              aria-selected={p.cup === item.id}
              onClick={() => {
                setReset(false);
                s.changeProfile({ cup: item.id });
              }}
            >
              <span>{t(item.en, item.zh)}</span>
              <small>
                {item.tracks.length} {t("Rounds", "站")}
                {inProg ? " · 0" + (doneCount + 1) : ""}
              </small>
            </button>
          );
        })}
      </div>
      <div className="twoCols">
        <div>
          <p>
            {p.cup === 1
              ? t(
                  "Four global circuits, two laps each. The highest total wins. Ties go to the better finish in the last round.",
                  "四站世界赛道，每站两圈。总积分最高者夺冠，平分时以最后一站的名次决定胜负。",
                )
              : t(
                  "Three circuits, two laps each. The highest total wins. Ties go to the better finish in the last round.",
                  "三站比赛，每站两圈。总积分最高者夺冠，平分时以最后一站的名次决定胜负。",
                )}
          </p>
          {spec.tracks.map((trackId, i) => {
            const { en, zh } = routes[trackId];
            return (
              <div key={en} className={"roundRow " + (completed === i ? "current" : "")}>
                {i < completed ? <Check /> : <Flag />} {t(en, zh)}
                <span>{i < completed ? "P" + (rounds[i].indexOf(0) + 1) : "0" + (i + 1)}</span>
              </div>
            );
          })}
          {completed ? (
            <p>
              {t("Difficulty", "难度")} · {difficulty(s)[cupLevel]}
            </p>
          ) : (
            <Difficulty s={s} />
          )}
          <p className={"specRow" + (cupUnlocked ? " badgeEarned" : "")}>
            <Trophy />
            {cupUnlocked
              ? t(spec.rewardEn + " unlocked", "已解锁" + spec.rewardZh)
              : t("Podium reward · " + spec.rewardEn, "总分前三奖励 · " + spec.rewardZh)}
          </p>
          {(cupMedal > 0 || p.wins > 0) && (
            <p className="specRow">
              <Medal />
              {t("Best cup finish", "最佳总排名")} {cupMedal ? "P" + cupMedal : "—"}
              <span>
                {t("Race wins", "累计分站胜场")} {p.wins}
              </span>
            </p>
          )}
        </div>
        {completed > 0 && <Classification s={s} cup />}
      </div>
      <button className="primaryAction" onClick={() => s.start("cup")}>
        {completed ? t("Continue cup", "继续锦标赛") : t("Start cup", "开始锦标赛")} <ArrowRight />
      </button>
      {completed > 0 && (
        <button
          onClick={() => {
            if (!reset) return setReset(true);
            s.changeProfile(p.cup === 1 ? { worldRounds: [] } : { rounds: [] });
            setReset(false);
          }}
        >
          {reset
            ? t("Confirm · clear current standings", "确认清空本届积分")
            : t("Restart cup", "重新开赛")}
        </button>
      )}
    </>
  );
}

function SettingsPanel({ s }: { s: Session }) {
  const c = s.config,
    p = s.profile,
    t = s.label.bind(s),
    settings = s.mode === "settings" || s.mode === "online_settings";
  return (
    <>
      {settings && (
        <>
          {(["auto", "guide", "mirror"] as const).map((k) => (
            <button
              key={k}
              className="toggle"
              role="switch"
              aria-checked={p[k]}
              onClick={() => {
                s.changeProfile({ [k]: !p[k] });
              }}
            >
              {k === "auto"
                ? t("Auto throttle", "自动油门")
                : k === "guide"
                  ? t("Racing line & brake cues", "引导线与刹车提示")
                  : t("Left-handed controls", "左手油门 · 右手转向")}
              <b>{p[k] ? t("ON", "开") : t("OFF", "关")}</b>
            </button>
          ))}
          <p>{t("Stick & touch sensitivity", "摇杆与滑动转向灵敏度")}</p>
          <div className="row">
            {(p.zh ? ["细腻", "标准", "灵敏"] : ["Smooth", "Standard", "Quick"]).map((label, i) => (
              <button
                key={label}
                aria-pressed={p.sensitivity === i}
                onClick={() => s.changeProfile({ sensitivity: i })}
              >
                {label}
              </button>
            ))}
          </div>
          <p>{t("Graphics", "画质")}</p>
          <div className="row">
            {(p.zh ? ["低", "中", "高", "极致"] : ["Low", "Medium", "High", "Overdrive"]).map((v, i) => (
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
          {(p.zh
            ? ["引擎", "音乐", "音效", "触控透明度"]
            : ["Engine", "Music", "Effects", "Touch opacity"]
          ).map((v, i) => (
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
      {!settings && (
        <div className="drivingTips">
          {s.touch && (
            <p>
              <CornerUpRight />
              {t(
                "Slide across the arrows to steer. Stay near the centre for fine adjustments. Slide between pedals without lifting.",
                "按住方向区左右滑，靠近中间可微调。油门、刹车和氮气之间可直接滑动切换。",
              )}
            </p>
          )}
          <p>
            <Zap />
            {t(
              "Tap nitro on 1 for a launch boost. Steer through turquoise gates to boost and repair.",
              "倒计时到 1 时按氮气弹射起步。穿过青色门可以加速、修车。",
            )}
          </p>
          <p>
            <Gauge />
            {t(
              "Brake on the red cue. Lean through the inside near the suggested speed to earn 12 nitro.",
              "看到红色提示时刹车，接近建议速度贴内线压弯，获得 12 点氮气。",
            )}
          </p>
          <p>
            <ChevronsRight />
            {t(
              "Follow close behind a rival until the draft fills. Pull alongside and pass for extra nitro.",
              "贴在对手后方积蓄尾流，蓄满后变道超车，额外补充氮气。",
            )}
          </p>
          <p>
            <Flag />
            {t(
              "Strike alongside a rival. Collect diamonds for turbo, oil, EMP or repair.",
              "与对手并排时出击。拾取菱形道具获得涡轮、油渍、电磁脉冲或修复。",
            )}
          </p>
        </div>
      )}
      {!settings && (
        <p>
          {t(
            "Gamepad · Steer with the left stick. RT accelerates, LT brakes, A boosts, LB/RB strike, X uses items, Y switches weapons. Press Start to pause.",
            "手柄 · 左摇杆转向，RT 油门，LT 刹车，A 氮气，LB 和 RB 攻击，X 使用道具，Y 换武器，Start 暂停。",
          )}
        </p>
      )}
      <p>
        {t("Keyboard", "键盘")}　/　{s.notice || t("Select to remap", "点击重新绑定")}
      </p>
      <div className="binds">
        {actions.map((a, i) => (
          <button key={a} onClick={() => s.rebind(i)}>
            {p.zh
              ? ["左转", "右转", "油门", "刹车", "氮气", "左侧攻击", "右侧攻击", "切换武器", "使用道具"][
                  i
                ]
              : a}
            <kbd>{s.capture === i ? "…" : keyName(c.bindings[i])}</kbd>
          </button>
        ))}
        <button onClick={() => s.restore()}>{t("Reset keys", "重置按键")}</button>
      </div>
      <p>{t("Mouse L / R · Strike　 Esc · Pause　 M · Audio", "鼠标左右键攻击　 Esc 暂停　 M 静音")}</p>
      <button className="primaryAction" onClick={() => s.pause()}>
        {t("Done", "完成")}
      </button>
    </>
  );
}

function RaceSummary({ s }: { s: Session }) {
  const t = s.label.bind(s),
    stats = s.sim.stats(),
    done = s.mode === "finished";
  const cup = s.event === "cup",
    trial = s.sim.solo,
    spec = s.cupSpec,
    rounds = s.cupRounds();
  const final = cup && done && rounds.length === spec.tracks.length;
  const rank = final ? standings(rounds).findIndex((r) => r.id === 0) + 1 : s.sim.now[1];
  const splits = s.history
    .map((v, i, all) => [(400 * i) / Math.max(1, all.length - 1), 59 - v * 0.68].join(","))
    .join(" ");
  return (
    <>
      <div className="twoCols">
        <div>
          <div className="summary">
            {trial ? <Timer /> : <strong>P{rank} / 8</strong>}
            <strong>{raceTime(s.sim.now[0])}</strong>
          </div>
          {done && s.newBest && (
            <p className="pb">
              {t("Personal best", "个人最佳")}
              {s.bestBefore > 0 && "　−" + (s.bestBefore - s.sim.now[4]).toFixed(3) + " s"}
            </p>
          )}
          <svg className="trace" viewBox="0 0 400 60" preserveAspectRatio="none">
            <polyline fill="none" stroke="currentColor" strokeWidth="2" points={splits} />
          </svg>
          <p className="specRow">
            <Gauge />
            {t("Top speed", "最高时速")}
            <span>{Math.round(stats.peak)} KM/H</span>
          </p>
          <p className="specRow">
            <Zap />
            {t("Boost gates", "加速门")}
            <span>
              {stats.gates} / {s.sim.gates.length * stats.laps.length}
            </span>
          </p>
          <p className="specRow">
            <ChevronsRight />
            {t("Best chain", "最高连击")}
            <span>×{stats.chain}</span>
          </p>
          <p className="specRow">
            <CornerUpRight />
            {t("Clean apexes", "精准压弯")}
            <span>
              {stats.clean} / {stats.turns}
            </span>
          </p>
          {!trial && (
            <p>
              {t("Draft passes", "尾流超车")}　{stats.passes}　 /　 {stats.kos} KO
            </p>
          )}
          {trial && <Targets s={s} seconds={s.sim.now[4]} />}
          {trial && (
            <p>
              {t("Previous best", "上次最佳")}　{time(s.bestBefore)}
            </p>
          )}
          {stats.laps.length > 1 && (
            <p>
              {stats.laps.map((v, i) => (
                <span key={i}>
                  L{i + 1} {time(v)}　{" "}
                </span>
              ))}
            </p>
          )}
          {stats.driftBoosts > 0 && (
            <p className="specRow">
              <Zap />
              {t("Drift boosts", "漂移涡轮")}
              <span>×{stats.driftBoosts}</span>
            </p>
          )}
          {stats.nearMisses > 0 && (
            <p className="specRow">
              <ChevronsRight />
              {t("Near misses", "极速擦肩")}
              <span>×{stats.nearMisses}</span>
            </p>
          )}
          {stats.clashes > 0 && (
            <p className="specRow">
              <Flag />
              {t("Parry clashes", "拼刀招架")}
              <span>×{stats.clashes}</span>
            </p>
          )}
          {s.newPaint && <p className="pb">{t("Unlocked · Solar gold", "解锁涂装 · 日曜金")}</p>}
          {s.newBadge && (
            <p className="pb">{t("Unlocked · World Tour Champion badge", "解锁徽章 · 巡回冠军徽章")}</p>
          )}
        </div>
        {done && !trial && <Classification s={s} cup={cup} />}
      </div>
      {!done && (
        <button className="primaryAction" onClick={() => s.pause()}>
          {t("Resume", "继续比赛")}
        </button>
      )}
      {!final && (
        <button className={done ? "primaryAction" : ""} onClick={() => s.continueRace()}>
          {done && cup ? <ArrowRight /> : <RotateCcw />}
          {!done
            ? t("Restart race", "重新比赛")
            : cup
              ? t("Next round", "下一站")
              : t("Race again", "再来一局")}
        </button>
      )}
      {!done && <button onClick={() => s.navigate("settings")}>{t("Settings", "设置")}</button>}
      {done && !cup && (
        <button onClick={() => s.tracks(trial ? "trial" : "quick")}>
          {t("Track select", "选择赛道")}
        </button>
      )}
      <button className={final ? "primaryAction" : ""} onClick={() => s.restart()}>
        {t("Main menu", "主菜单")}
      </button>
    </>
  );
}

export function Panel({ s }: { s: Session }) {
  const m = s.mode,
    t = s.label.bind(s);
  if (m === "ready") return <Home s={s} />;
  if (m === "tracks") return <TrackMenu s={s} />;
  if (m === "online_entry") return <OnlineEntry s={s} />;
  if (m === "lobby") return <Lobby s={s} />;
  if (m === "online_loading") return <OnlineLoading s={s} />;
  if (m === "online_paused") return <OnlinePause s={s} />;
  if (m === "online_finished") return <OnlineResults s={s} />;
  const done = m === "finished",
    cup = s.event === "cup",
    spec = s.cupSpec,
    rounds = s.cupRounds();
  const final = cup && rounds.length === spec.tracks.length;
  const title: Record<string, string> = {
    garage: t("Garage", "车库"),
    settings: t("Settings", "设置"),
    online_settings: t("Settings", "设置"),
    controls: t("Controls", "操作指南"),
    online_controls: t("Controls", "操作指南"),
    paused: t("Paused", "比赛暂停"),
    cup: t(spec.en, spec.zh),
    racing: "",
    online_racing: "",
    finished: final
      ? standings(rounds)[0].id === 0
        ? t(spec.en + " champion", spec.zh + "总冠军")
        : t("Final standings", "锦标赛总排名")
      : !s.sim.solo && s.sim.now[1] === 1
        ? t("Victory", "本站冠军")
        : t("Race complete", "完赛"),
  };
  const heading = title[m] ?? "";
  const wide = (done && !s.sim.solo) || (m === "cup" && rounds.length > 0 && rounds.length < spec.tracks.length);
  const side = m === "garage";
  return (
    <div className={side ? "sidePanel" : "veil"}>
      {m === "garage" && (
        <div className="rotateTip">
          <RotateCcw />
          {t("Drag to rotate", "拖动车身旋转视角")}
        </div>
      )}
      <section key={m} className={"pit" + (wide ? " wide" : "")} role="dialog" aria-label={heading}>
        {!done && (
          <button className="close" aria-label={t("Back", "返回")} onClick={() => s.pause()}>
            <X />
          </button>
        )}
        <small>
          {cup && (done || m === "paused") ? spec.en.toUpperCase() + "　/　0" + (s.round + 1) : "MOTORUSH"}
          {"　//　"}
          {m === "cup" ? "GRAND PRIX" : t(routes[s.track].en, routes[s.track].zh)}
        </small>
        <h2>{heading}</h2>
        {m === "garage" && <Garage s={s} />}
        {m === "cup" && <Cup s={s} />}
        {(m === "settings" || m === "controls" || m === "online_settings" || m === "online_controls") && (
          <SettingsPanel s={s} />
        )}
        {(done || m === "paused") && <RaceSummary s={s} />}
      </section>
    </div>
  );
}
