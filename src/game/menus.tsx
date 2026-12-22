import { useState } from "react";
import {
  ArrowRight,
  Check,
  ChevronRight,
  ChevronsRight,
  Flag,
  Gauge,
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
import { circuits, editions, actions, keyName, paint, neon, type Session } from "./session";
import { Course, raceTime } from "./instruments";
import { colors, names, weapons } from "./simulation";
import { medalIndex, points, standings, targets } from "./progress";
import { weaponIcons, weaponNames } from "./weapons";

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

const setups = (s: Session) =>
  s.profile.zh ? ["均衡", "抓地", "冲刺"] : ["Balanced", "Grip", "Sprint"];
const difficulty = (s: Session) =>
  s.profile.zh ? ["街头", "职业", "极限"] : ["Street", "Pro", "Elite"];
const tracks = (s: Session) => (s.profile.zh ? ["太平洋海岸", "新九龙", "轨道尖塔"] : circuits);
const lapLabel = (s: Session, n: number) => s.label(n + (n === 1 ? " lap" : " laps"), n + " 圈");
const time = (seconds: number) => (seconds ? raceTime(seconds) : "—");

function Home({ s }: { s: Session }) {
  const { config: c, profile: p } = s;
  const t = s.label.bind(s);
  const round = p.rounds.length;
  const ongoing = round > 0 && round < 3;
  const buttons = [
    [t("Quick race", "快速比赛"), Flag, () => s.start(), ""],
    [
      t("Neon Cup", "霓虹杯"),
      Trophy,
      () => s.navigate("cup"),
      ongoing ? t("Resume", "继续") + " 0" + (round + 1) : "GP",
    ],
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
        <Course sim={s.sim} preview />
        <span>
          <small>
            {t("Track select", "选择赛道")}　/　{lapLabel(s, p.laps)}
          </small>
          {tracks(s)[c.track]}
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

function TrackMenu({ s }: { s: Session }) {
  const { profile: p, config: c } = s,
    t = s.label.bind(s);
  const trial = s.selection === "trial";
  const best = trial ? p.trial : [p.single, p.double, c.best][p.laps - 1];
  return (
    <>
      {tracks(s).map((name, i) => (
        <button
          key={name}
          className="circuitChoice"
          aria-pressed={i === c.track}
          onClick={() => s.select(i)}
        >
          <b>0{i + 1}</b> {name}
          <span>{editions[i]}</span>
        </button>
      ))}
      <p className="specRow">
        <Map />
        {(s.sim.road.length / 1000).toFixed(2)} KM
        <span>
          {p.zh
            ? ["连续弯道", "城市发夹弯", "腾空飞跃"][c.track]
            : ["Flowing bends", "Tight hairpins", "Low gravity"][c.track]}
        </span>
      </p>
      {trial ? (
        <>
          <Targets s={s} seconds={best[c.track]} />
          <p>
            {t(
              "One solo lap. Your fastest run returns as a ghost. No rivals or items.",
              "单人飞驰一圈，挑战自己的最佳影子。没有对手和道具。",
            )}
          </p>
        </>
      ) : (
        <>
          <div className="row">
            {[1, 2, 3].map((n) => (
              <button
                key={n}
                aria-pressed={p.laps === n}
                onClick={() => {
                  s.changeProfile({ laps: n });
                }}
              >
                {lapLabel(s, n)}
              </button>
            ))}
          </div>
          <Difficulty s={s} />
        </>
      )}
      <p className="specRow">
        <Timer />
        {t("Best time", "最佳成绩")}
        <span>{time(best[c.track])}</span>
      </p>
      {!trial && (
        <p className="specRow">
          <Flag />
          {t("Best lap", "最快单圈")}
          <span>{time(c.lap[c.track])}</span>
        </p>
      )}
      <button className="primaryAction" onClick={() => s.start(s.selection)}>
        {trial ? t("Start time trial", "开始计时") : t("Quick race", "快速比赛")} <ChevronsRight />
      </button>
    </>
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
              "出拳快，适合贴身缠斗",
              "消耗较低，击退力强",
              "攻击范围最远，出手较慢",
              "单次伤害最高，能击退对手",
            ][c.weapon]
          : [
              "Fast recovery at close range",
              "Strong push with low stamina cost",
              "Longest reach, slow wind-up",
              "Heavy damage and knockback",
            ][c.weapon]}
      </p>
      <p className="specRow">
        <Medal />
        {s.unlocked
          ? t("Solar gold unlocked", "已解锁日曜金")
          : t("Finish top 3 in Neon Cup to unlock Solar gold", "霓虹杯总排名前三解锁日曜金")}
      </p>

      <button className="primaryAction" onClick={() => s.start()}>
        {t("Quick race", "快速比赛")} <ChevronsRight />
      </button>
    </>
  );
}

function Classification({ s, cup }: { s: Session; cup: boolean }) {
  const t = s.label.bind(s);
  const rows = cup
    ? standings(s.profile.rounds)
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
  const completed = p.rounds.length === 3 ? 0 : p.rounds.length;
  const [reset, setReset] = useState(false);
  return (
    <>
      <div className="twoCols">
        <div>
          <p>
            {t(
              "Three circuits, two laps each. The highest total wins. Ties go to the better finish in the last round.",
              "三站比赛，每站两圈。总积分最高者夺冠，平分时以最后一站的名次决定胜负。",
            )}
          </p>
          {tracks(s).map((name, i) => (
            <div key={name} className={"roundRow " + (completed === i ? "current" : "")}>
              {i < completed ? <Check /> : <Flag />} {name}
              <span>{i < completed ? "P" + (p.rounds[i].indexOf(0) + 1) : "0" + (i + 1)}</span>
            </div>
          ))}
          {completed ? (
            <p>
              {t("Difficulty", "难度")} · {difficulty(s)[p.cupLevel]}
            </p>
          ) : (
            <Difficulty s={s} />
          )}
          <p className="specRow">
            <Trophy />
            {s.unlocked
              ? t("Solar gold unlocked", "已解锁日曜金")
              : t("Podium reward · Solar gold", "总分前三奖励 · 日曜金")}
          </p>
          {(p.medal > 0 || p.wins > 0) && (
            <p className="specRow">
              <Medal />
              {t("Best cup finish", "最佳总排名")} {p.medal ? "P" + p.medal : "—"}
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
            s.changeProfile({ rounds: [] });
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
    settings = s.mode === "settings";
  return (
    <>
      {settings && (
        <>
          {(["auto", "guide"] as const).map((k) => (
            <button
              key={k}
              className="toggle"
              role="switch"
              aria-checked={p[k]}
              onClick={() => {
                s.changeProfile({ [k]: !p[k] });
              }}
            >
              {k === "auto" ? t("Auto throttle", "自动油门") : t("Racing line", "弯道引导线")}
              <b>{p[k] ? t("ON", "开") : t("OFF", "关")}</b>
            </button>
          ))}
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
              "Follow the arrows. When they turn orange, brake before the bend and lean in.",
              "沿箭头入弯，变橙色时先刹车，再向弯内压车。",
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
              "Strike alongside a rival. Collect diamonds for nitro, oil, EMP or repair.",
              "与对手并排时出击。拾取菱形道具获得氮气、油渍、电磁脉冲或修复。",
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
    trial = s.sim.solo;
  const final = cup && done && s.profile.rounds.length === 3;
  const rank = final ? standings(s.profile.rounds).findIndex((r) => r.id === 0) + 1 : s.sim.now[1];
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
          {s.newPaint && <p className="pb">{t("Unlocked · Solar gold", "解锁涂装 · 日曜金")}</p>}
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
  const done = m === "finished",
    cup = s.event === "cup",
    rounds = s.profile.rounds.length;
  const final = cup && rounds === 3;
  const title = {
    garage: t("Garage", "车库"),
    settings: t("Settings", "设置"),
    controls: t("Controls", "操作指南"),
    tracks: s.selection === "trial" ? t("Time trial", "计时挑战") : t("Track select", "选择赛道"),
    paused: t("Paused", "比赛暂停"),
    cup: t("Neon Cup", "霓虹杯"),
    racing: "",
    finished: final
      ? standings(s.profile.rounds)[0].id === 0
        ? t("Cup champion", "霓虹杯总冠军")
        : t("Final standings", "锦标赛总排名")
      : !s.sim.solo && s.sim.now[1] === 1
        ? t("Victory", "本站冠军")
        : t("Race complete", "完赛"),
  }[m];
  const wide = (done && !s.sim.solo) || (m === "cup" && rounds > 0 && rounds < 3);
  const side = m === "garage" || m === "tracks";
  return (
    <div className={side ? "sidePanel" : "veil"}>
      {m === "garage" && (
        <div className="rotateTip">
          <RotateCcw />
          {t("Drag to rotate", "拖动车身旋转视角")}
        </div>
      )}
      <section key={m} className={"pit" + (wide ? " wide" : "")} role="dialog" aria-label={title}>
        {!done && (
          <button className="close" aria-label={t("Back", "返回")} onClick={() => s.pause()}>
            <X />
          </button>
        )}
        <small>
          {cup && (done || m === "paused") ? "NEON CUP　/　0" + (s.round + 1) : "MOTORUSH"}
          {"　//　"}
          {m === "cup" ? "GRAND PRIX" : circuits[s.track]}
        </small>
        <h2>{title}</h2>
        {m === "tracks" && <TrackMenu s={s} />}
        {m === "garage" && <Garage s={s} />}
        {m === "cup" && <Cup s={s} />}
        {(m === "settings" || m === "controls") && <SettingsPanel s={s} />}
        {(done || m === "paused") && <RaceSummary s={s} />}
      </section>
    </div>
  );
}
