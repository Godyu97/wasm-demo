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
    level: 0,
    laps: 1,
    tune: 0,
    cupLevel: 0,
    rounds: [] as number[][],
    medal: 0,
    wins: 0,
    single: [0, 0, 0],
    double: [0, 0, 0],
    trial: [0, 0, 0],
  };
  if (!raw) return profile;
  try {
    const data = JSON.parse(raw);
    for (const k of ["zh", "auto", "guide"] as const)
      if (typeof data[k] === "boolean") profile[k] = data[k];
    for (const k of ["level", "cupLevel", "tune", "laps", "medal", "wins"] as const) {
      const upper = { level: 2, cupLevel: 2, tune: 2, laps: 3, medal: 8, wins: 1e9 };
      if (Number.isInteger(data[k]) && data[k] >= (k === "laps" ? 1 : 0) && data[k] <= upper[k])
        profile[k] = data[k];
    }
    for (const k of ["single", "double", "trial"] as const)
      if (
        Array.isArray(data[k]) &&
        data[k].length === 3 &&
        data[k].every((v: number) => Number.isFinite(v) && v >= 0)
      )
        profile[k] = data[k];
    if (
      Array.isArray(data.rounds) &&
      data.rounds.length <= 3 &&
      data.rounds.every(
        (row: number[]) =>
          Array.isArray(row) && row.length === 8 && points.every((_, i) => row.includes(i)),
      )
    )
      profile.rounds = data.rounds;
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
export const targets = [
  [39, 45, 56],
  [48, 55, 67],
  [56, 62, 72],
];
export function medalIndex(track: number, time: number) {
  return time > 0 ? targets[track].findIndex((limit) => time <= limit) : -1;
}
