import { FILTER } from './app-usage';
import type { Env } from './env';
import { DAY, type Period, dataStart, isoDate, months, startOfDay, weekOf, weeks } from './period';

export const APP_DAYS_JOB = 'app_daily';

/**
 * Each run writes the totals of the complete days again for the last 60 days. A session row never moves to another
 * day (`first_received_at` does not change), and the analytics Worker deletes no row of these days yet (90 days after
 * the last summary). An older day is written only when it has no row yet: then the deletions cannot make its totals
 * smaller.
 */
export const REWRITE_DAYS = 60;

/**
 * The analytics data has no install ID (docs/analytics/design.md). Each install sends exactly one session with
 * `session_n_1`, so the sum of these sessions is the number of installs that started the app. The other buckets
 * count sessions, not installs.
 *
 * Since version 2.1.0, the first session of an install in a UTC week or month with 1 minute of active time also has the
 * mark `user_week` or `user_month`. The sum of the marks in the days of a week or a month is the number of users.
 *
 * B-103: the session that counts the 2nd, the 4th or the 8th day with use of an install in a UTC month also has the mark
 * `user_month_d2`, `user_month_d4` or `user_month_d8`. A group of a month is one milestone minus the next one.
 */
export interface DayTotals { sessions: number; session_n_1: number; session_n_2_5: number; session_n_6_20: number; session_n_21p: number }

interface DayRow extends DayTotals {
  day: string; user_week: number; user_month: number; user_month_d2: number; user_month_d4: number; user_month_d8: number;
}

const BUCKETS = `COUNT(*) AS sessions,
  SUM(json_extract(counters, '$.session_n_1') IS NOT NULL) AS session_n_1,
  SUM(json_extract(counters, '$.session_n_2_5') IS NOT NULL) AS session_n_2_5,
  SUM(json_extract(counters, '$.session_n_6_20') IS NOT NULL) AS session_n_6_20,
  SUM(json_extract(counters, '$.session_n_21p') IS NOT NULL) AS session_n_21p,
  SUM(json_extract(counters, '$.user_week') IS NOT NULL) AS user_week,
  SUM(json_extract(counters, '$.user_month') IS NOT NULL) AS user_month,
  SUM(json_extract(counters, '$.user_month_d2') IS NOT NULL) AS user_month_d2,
  SUM(json_extract(counters, '$.user_month_d4') IS NOT NULL) AS user_month_d4,
  SUM(json_extract(counters, '$.user_month_d8') IS NOT NULL) AS user_month_d8`;

const LIVE_DAYS = `SELECT date(first_received_at / 1000, 'unixepoch') AS day, ${BUCKETS}
FROM analytics_session WHERE ${FILTER} AND first_received_at >= ? AND first_received_at < ? GROUP BY day ORDER BY day`;

const STORED_DAYS = `SELECT day, sessions, session_n_1, session_n_2_5, session_n_6_20, session_n_21p, user_week, user_month,
  user_month_d2, user_month_d4, user_month_d8
FROM app_daily WHERE dev = ? AND day >= ? ORDER BY day`;

const COLUMNS = 'day,dev,sessions,session_n_1,session_n_2_5,session_n_6_20,session_n_21p,user_week,user_month,'
  + 'user_month_d2,user_month_d4,user_month_d8,taken_at';
const VALUES = 'VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)';
const REWRITE = `INSERT INTO app_daily (${COLUMNS}) ${VALUES} ON CONFLICT(day,dev) DO UPDATE SET sessions=excluded.sessions, `
  + 'session_n_1=excluded.session_n_1, session_n_2_5=excluded.session_n_2_5, session_n_6_20=excluded.session_n_6_20, '
  + 'session_n_21p=excluded.session_n_21p, user_week=excluded.user_week, user_month=excluded.user_month, '
  + 'user_month_d2=excluded.user_month_d2, user_month_d4=excluded.user_month_d4, user_month_d8=excluded.user_month_d8, '
  + 'taken_at=excluded.taken_at';
const KEEP = `INSERT INTO app_daily (${COLUMNS}) ${VALUES} ON CONFLICT(day,dev) DO NOTHING`;

const ZERO: DayTotals = { sessions: 0, session_n_1: 0, session_n_2_5: 0, session_n_6_20: 0, session_n_21p: 0 };

/** Copies the totals of each complete UTC day from DATA_START on from the analytics database. Returns the number of days. */
export async function saveAppDays(env: Env, now: number): Promise<number> {
  try {
    const today = startOfDay(now);
    const rewriteFrom = isoDate(today - REWRITE_DAYS * DAY);
    const statements: D1PreparedStatement[] = [];
    for (const dev of [0, 1]) {
      const { results } = await env.ANALYTICS_DB.prepare(LIVE_DAYS).bind(dev, dataStart(env.DATA_START), today).all<DayRow>();
      for (const row of results) {
        statements.push(env.COCKPIT_DB.prepare(row.day >= rewriteFrom ? REWRITE : KEEP).bind(
          row.day, dev, row.sessions, row.session_n_1, row.session_n_2_5, row.session_n_6_20, row.session_n_21p,
          row.user_week, row.user_month, row.user_month_d2, row.user_month_d4, row.user_month_d8, now));
      }
    }
    if (statements.length) await env.COCKPIT_DB.batch(statements);
    await writeStatus(env, now, true, `${statements.length} day rows`);
    return statements.length;
  } catch (error) {
    await writeStatus(env, now, false, error instanceof Error ? error.message : String(error));
    throw error;
  }
}

async function writeStatus(env: Env, now: number, ok: boolean, message: string) {
  await env.COCKPIT_DB.prepare('INSERT INTO job_status (name,ran_at,ok,message) VALUES (?,?,?,?) '
    + 'ON CONFLICT(name) DO UPDATE SET ran_at=excluded.ran_at, ok=excluded.ok, message=excluded.message')
    .bind(APP_DAYS_JOB, now, ok ? 1 : 0, message.slice(0, 500)).run();
}

/** The users of one week (`date`: its Monday) or one month (`date`: its first day). Null before the first mark. */
export interface UserCount { date: string; users: number | null }

/**
 * B-103: the users of one month (`date`: its first day) by the number of days with use: randoms 1 day, occasionals 2 or 3
 * days, regulars 4 to 7 days, ultras 8 days or more. Null before the first mark. [complete] is false while the month goes
 * on (or is after the end of the period): a user can still move to a higher group.
 */
export interface MonthGroups {
  date: string; complete: boolean;
  randoms: number | null; occasionals: number | null; regulars: number | null; ultras: number | null;
}

/** The groups of a month from the sums of its marks. A group is one milestone minus the next one, never below 0. */
export function monthGroups(d1: number, d2: number, d4: number, d8: number) {
  return {
    randoms: Math.max(0, d1 - d2),
    occasionals: Math.max(0, d2 - d4),
    regulars: Math.max(0, d4 - d8),
    ultras: Math.max(0, d8),
  };
}

export interface UserBase {
  /** The first day with sessions, or null. */
  since: string | null;
  /** The last day in the cockpit database. The days after it come from the analytics database. */
  savedThrough: string | null;
  lastRun: { ranAt: number; ok: boolean; message: string } | null;
  /** From the first day to the end of the period. */
  total: DayTotals;
  /** The first day with a user mark, or null. The week and the month of this day have only a part of the users. */
  usersSince: string | null;
  /** The last 12 weeks and months. The last one ends with the period, so it is not complete before its last day. */
  weekly: UserCount[];
  monthly: UserCount[];
  /** The same 12 months as [monthly], by the number of days with use (B-103). */
  regularity: MonthGroups[];
}

/**
 * The all-time totals up to the end of the period: the saved days, and the days after the last saved day from the
 * analytics database. Thus the numbers are correct also when the cron did not run yet.
 */
export async function loadUserBase(env: Env, period: Period, includeDev: boolean): Promise<UserBase> {
  const dev = includeDev ? 1 : 0;
  // Never a day before DATA_START. The table can still have older rows from before the variable.
  const floor = dataStart(env.DATA_START);
  const [stored, status] = await Promise.all([
    env.COCKPIT_DB.prepare(STORED_DAYS).bind(dev, isoDate(floor)).all<DayRow>(),
    env.COCKPIT_DB.prepare('SELECT ran_at, ok, message FROM job_status WHERE name = ?').bind(APP_DAYS_JOB)
      .first<{ ran_at: number; ok: number; message: string }>(),
  ]);
  const savedThrough = stored.results.length ? stored.results[stored.results.length - 1].day : null;
  const liveFrom = Math.max(savedThrough ? Date.parse(`${savedThrough}T00:00:00Z`) + DAY : 0, floor);
  const live = liveFrom < period.end
    ? (await env.ANALYTICS_DB.prepare(LIVE_DAYS).bind(dev, liveFrom, period.end).all<DayRow>()).results
    : [];

  const endDate = isoDate(period.end);
  const rows = [...stored.results, ...live].filter(row => row.day < endDate);
  const total = { ...ZERO };
  for (const row of rows) {
    for (const key of Object.keys(ZERO) as (keyof DayTotals)[]) total[key] += row[key] ?? 0;
  }

  const usersSince = rows.find(row => row.user_week > 0 || row.user_month > 0)?.day ?? null;
  type Mark = 'user_week' | 'user_month' | 'user_month_d2' | 'user_month_d4' | 'user_month_d8';
  const count = (keys: string[], keyOf: (day: string) => string, mark: Mark) => {
    const users = new Map<string, number | null>(keys.map(key => [key, usersSince !== null && key >= keyOf(usersSince) ? 0 : null]));
    for (const row of rows) {
      const key = keyOf(row.day);
      const value = users.get(key);
      if (value !== null && value !== undefined) users.set(key, value + (row[mark] ?? 0));
    }
    return users;
  };
  const weekly = count(weeks(period), weekOf, 'user_week');
  const monthly = count(months(period), day => day.slice(0, 7), 'user_month');
  const milestones = (mark: Mark) => count(months(period), day => day.slice(0, 7), mark);
  const [d1, d2, d4, d8] = (['user_month', 'user_month_d2', 'user_month_d4', 'user_month_d8'] as const).map(milestones);
  const regularity: MonthGroups[] = months(period).map(month => {
    const [year, number] = month.split('-').map(Number);
    const complete = Date.UTC(year, number, 1) <= period.end;
    const first = d1.get(month);
    if (first === null || first === undefined) {
      return { date: `${month}-01`, complete, randoms: null, occasionals: null, regulars: null, ultras: null };
    }
    return { date: `${month}-01`, complete, ...monthGroups(first, d2.get(month) ?? 0, d4.get(month) ?? 0, d8.get(month) ?? 0) };
  });

  return {
    since: rows.find(row => row.sessions > 0)?.day ?? null,
    savedThrough,
    lastRun: status ? { ranAt: status.ran_at, ok: status.ok === 1, message: status.message } : null,
    total,
    usersSince,
    weekly: [...weekly].map(([date, users]) => ({ date, users })),
    monthly: [...monthly].map(([month, users]) => ({ date: `${month}-01`, users })),
    regularity,
  };
}
