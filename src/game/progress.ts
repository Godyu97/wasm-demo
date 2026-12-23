// Indices are the persistent save keys and the Rust track IDs. Append new
// routes here without changing the order of the original cup.
export const routes = [
  {
    en: "Pacific Coast",
    zh: "太平洋海岸",
    place: "California",
    tag: "Neon Dusk",
    color: "#ff7650",
    terrain: ["Cliffside sweepers", "海崖长弯"],
    board: "VOLT R7",
    medals: [39, 45, 56],
  },
  {
    en: "Neo-Kowloon",
    zh: "新九龙",
    place: "Hong Kong",
    tag: "Megaway",
    color: "#ff418a",
    terrain: ["Tunnel hairpins", "隧道急弯"],
    board: "NOVA",
    medals: [48, 55, 67],
  },
  {
    en: "Orbital Spire",
    zh: "轨道尖塔",
    place: "Low Orbit",
    tag: "Circuit",
    color: "#45dfff",
    terrain: ["Low-gravity jumps", "低重力飞跃"],
    board: "ORBITAL",
    medals: [56, 62, 72],
  },
  {
    en: "Mount Fuji",
    zh: "富士山",
    place: "Japan",
    tag: "First Light",
    color: "#ffa0bb",
    terrain: ["Uphill switchbacks", "樱林折返爬坡"],
    board: "FUJI",
    medals: [51, 59, 73],
  },
  {
    en: "Li River",
    zh: "桂林漓江",
    place: "Guilin",
    tag: "Jade Mist",
    color: "#73ffca",
    terrain: ["Riverside S-bends", "峰林连环 S 弯"],
    board: "LI RIVER",
    medals: [46, 54, 66],
  },
  {
    en: "The Bund",
    zh: "上海外滩",
    place: "Shanghai",
    tag: "After Dark",
    color: "#ff6bec",
    terrain: ["High-speed riverfront", "滨江高速直道"],
    board: "SHANGHAI",
    medals: [60, 69, 83],
  },
  {
    en: "Brooklyn Bridge",
    zh: "布鲁克林大桥",
    place: "New York",
    tag: "Golden Hour",
    color: "#ffc257",
    terrain: ["Bridge sprint & sharp exits", "飞越东河 · 桥头急弯"],
    board: "BROOKLYN",
    medals: [54, 62, 76],
  },
];

export const cupRoutes = routes.slice(0, 3);
export const worldTourRoutes = routes.slice(3, 7);

export type CupId = 0 | 1;
export const cups = [
  {
    id: 0 as CupId,
    key: "neon",
    en: "Neon Cup",
    zh: "霓虹杯",
    tracks: [0, 1, 2],
    rewardEn: "Solar gold",
    rewardZh: "日曜金",
  },
  {
    id: 1 as CupId,
    key: "world",
    en: "World Tour Cup",
    zh: "世界巡回杯",
    tracks: [3, 4, 5, 6],
    rewardEn: "Champion badge",
    rewardZh: "巡回冠军徽章",
  },
] as const;

export function records(data?: unknown): number[] {
  return routes.map((_, i) =>
    Array.isArray(data) && Number.isFinite(data[i]) && data[i] >= 0 ? data[i] : 0,
  );
}

export function isValidRounds(data: unknown, maxLength: number): data is number[][] {
  return (
    Array.isArray(data) &&
    data.length <= maxLength &&
    data.every(
      (row: unknown) =>
        Array.isArray(row) && row.length === 8 && points.every((_, i) => row.includes(i)),
    )
  );
}

export type EventType = "quick" | "cup" | "trial";
export const points = [15, 12, 10, 8, 6, 4, 2, 1];
export const cupLaps = 2;

// Store the finishing order of each completed round. Points and tie-breaks
// always derive from that list, including after a page reload.
export function standings(rounds: number[][]) {
  return points
    .map((_, id) => {
      const places = rounds.map((order) => order.indexOf(id));
      const total = places.reduce((sum, place) => sum + points[place], 0);
      return { id, total, last: places.at(-1) ?? id };
    })
    .sort((a, b) => b.total - a.total || a.last - b.last);
}

export function readProfile(raw: string | null, zh: boolean, touch: boolean) {
  const profile = {
    zh,
    auto: touch,
    guide: true,
    mirror: false,
    sensitivity: 1,
    level: 0,
    laps: 1,
    tune: 0,
    cup: 0 as CupId,
    cupLevel: 0,
    worldCupLevel: 0,
    rounds: [] as number[][],
    worldRounds: [] as number[][],
    medal: 0,
    worldMedal: 0,
    wins: 0,
    single: records(),
    double: records(),
    trial: records(),
  };
  if (!raw) return profile;
  try {
    const data = JSON.parse(raw);
    for (const k of ["zh", "auto", "guide", "mirror"] as const)
      if (typeof data[k] === "boolean") profile[k] = data[k];
    for (const k of [
      "sensitivity",
      "level",
      "cup",
      "cupLevel",
      "worldCupLevel",
      "tune",
      "laps",
      "medal",
      "worldMedal",
      "wins",
    ] as const) {
      const upper = {
        sensitivity: 2,
        level: 2,
        cup: 1,
        cupLevel: 2,
        worldCupLevel: 2,
        tune: 2,
        laps: 3,
        medal: 8,
        worldMedal: 8,
        wins: 1e9,
      };
      if (Number.isInteger(data[k]) && data[k] >= (k === "laps" ? 1 : 0) && data[k] <= upper[k])
        profile[k] = data[k] as never;
    }
    for (const k of ["single", "double", "trial"] as const) profile[k] = records(data[k]);
    if (isValidRounds(data.rounds, cups[0].tracks.length)) profile.rounds = data.rounds;
    if (isValidRounds(data.worldRounds, cups[1].tracks.length)) profile.worldRounds = data.worldRounds;
  } catch {
    /* Ignore a damaged save without blocking play. */
  }
  return profile;
}

// Milliseconds, distance (cm), lateral offset (cm), lean (mrad), height (cm).
export type Sample = [number, number, number, number, number];
export function readTrace(raw: string | null, best: number, length: number): Sample[] {
  if (!raw || !best) return [];
  try {
    const rows: Sample[] = JSON.parse(raw);
    if (
      !Array.isArray(rows) ||
      rows.length < 2 ||
      rows.length > 12000 ||
      rows.some(
        (row, i) =>
          !Array.isArray(row) ||
          row.length !== 5 ||
          !row.every(Number.isFinite) ||
          row[0] < 0 ||
          row[1] < 0 ||
          Math.abs(row[2]) > 1000 ||
          Math.abs(row[3]) > 2000 ||
          Math.abs(row[4]) > 400 ||
          (i && (row[0] <= rows[i - 1][0] || row[1] < rows[i - 1][1])),
      )
    )
      return [];
    const last = rows.at(-1)!;
    if (rows[0][0] === 0 && last[0] === Math.round(best * 1000) && Math.abs(last[1] / 100 - length) < 1)
      return rows;
  } catch {
    /* Race without a ghost if the trace is missing or incomplete. */
  }
  return [];
}

// Look up either the pose at race time, or the reference time at our distance.
// Binary search also handles restarts and irregular presentation frame rates.
export function reference(rows: Sample[], axis: 0 | 1, target: number) {
  let low = 0,
    high = rows.length - 1;
  while (high - low > 1) {
    const mid = (low + high) >> 1;
    if (rows[mid][axis] < target) low = mid;
    else high = mid;
  }
  const a = rows[low],
    b = rows[high];
  const t = Math.max(0, Math.min(1, (target - a[axis]) / (b[axis] - a[axis] || 1)));
  return (field: number) => a[field] + (b[field] - a[field]) * t;
}

// Standing-start solo targets in seconds, gold through bronze.
export const targets = routes.map((route) => route.medals);
export function medalIndex(track: number, time: number) {
  return time > 0 ? targets[track].findIndex((limit) => time <= limit) : -1;
}
