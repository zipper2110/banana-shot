import type { Env } from './env';
import { HOUR, type Period, dataStart, dates, isoDate, parseDate, weekOf, weeks } from './period';

export const SETUP_ASSET = 'BananaShot-win-Setup.exe';
/** The macOS installer of the release workflow (B-13). It counts as a setup download, as the Windows setup. */
export const MAC_SETUP_ASSET = 'BananaShot-osx-Setup.pkg';
/**
 * The copies of the installers for "Update and restart" (B-90, from 2.1.0): release/version-policy.json gives their
 * URLs to the app. Thus an update of the app is not a setup download. In older releases, the setup count has both.
 */
export const UPDATE_ASSET = 'BananaShot-win-Update.exe';
export const MAC_UPDATE_ASSET = 'BananaShot-osx-Update.pkg';

export type DownloadKind = 'setup' | 'update' | 'other';
const KINDS = new Map<string, DownloadKind>([
  [SETUP_ASSET, 'setup'], [MAC_SETUP_ASSET, 'setup'], [UPDATE_ASSET, 'update'], [MAC_UPDATE_ASSET, 'update'],
]);

/** The installer of each system is a setup download, and its copy for the app is an update. All other files are "other". */
export function downloadKind(name: string): DownloadKind {
  return KINDS.get(name) ?? 'other';
}
export const SNAPSHOT_JOB = 'download_snapshot';

interface GithubRelease {
  tag_name: string;
  draft: boolean;
  published_at: string | null;
  assets: { name: string; download_count: number }[];
}

interface SnapshotRow {
  day: string;
  release_tag: string;
  asset_name: string;
  download_count: number;
  published_at: string | null;
}

/** Only the releases of the app (decision 4): no drafts, and no native dependency releases. */
export function isAppRelease(release: GithubRelease): boolean {
  return !release.draft && !release.tag_name.startsWith('natives-');
}

/** Reads the totals from GitHub and writes them for the current UTC day. Returns the number of rows. */
export async function takeSnapshot(env: Env, now: number, fetcher: typeof fetch = fetch): Promise<number> {
  try {
    const releases = await fetchReleases(env, fetcher);
    const day = isoDate(now);
    const hourStatements = await hourIncreases(env, releases.filter(isAppRelease), now);
    const statements = releases.filter(isAppRelease).flatMap(release => release.assets.map(asset =>
      env.COCKPIT_DB.prepare('INSERT INTO download_snapshot (day,release_tag,asset_name,download_count,published_at,taken_at) VALUES (?,?,?,?,?,?) '
        + 'ON CONFLICT(day,release_tag,asset_name) DO UPDATE SET download_count=excluded.download_count, published_at=excluded.published_at, taken_at=excluded.taken_at')
        .bind(day, release.tag_name, asset.name, asset.download_count, release.published_at, now)));
    if (statements.length) await env.COCKPIT_DB.batch([...hourStatements, ...statements]);
    await writeStatus(env, now, true, `${statements.length} release files`);
    return statements.length;
  } catch (error) {
    await writeStatus(env, now, false, error instanceof Error ? error.message : String(error));
    throw error;
  }
}

/**
 * The statements that add the new installer downloads since the last snapshot to the current hour. A file that is new
 * counts from 0. The first snapshot of all is the base line and adds nothing.
 */
async function hourIncreases(env: Env, releases: GithubRelease[], now: number): Promise<D1PreparedStatement[]> {
  const { results } = await env.COCKPIT_DB.prepare('SELECT release_tag, asset_name, download_count FROM download_snapshot '
    + 'WHERE day = (SELECT MAX(day) FROM download_snapshot)').all<{ release_tag: string; asset_name: string; download_count: number }>();
  if (!results.length) return [];
  const previous = new Map(results.map(row => [fileKey(row.release_tag, row.asset_name), row.download_count]));
  const hour = Math.floor(now / HOUR) * HOUR;
  return releases.flatMap(release => release.assets
    .filter(asset => downloadKind(asset.name) !== 'other')
    .map(asset => ({ name: asset.name, increase: asset.download_count - (previous.get(fileKey(release.tag_name, asset.name)) ?? 0) }))
    .filter(asset => asset.increase > 0)
    .map(asset => env.COCKPIT_DB.prepare('INSERT INTO download_hour (hour,release_tag,asset_name,downloads) VALUES (?,?,?,?) '
      + 'ON CONFLICT(hour,release_tag,asset_name) DO UPDATE SET downloads=downloads+excluded.downloads')
      .bind(hour, release.tag_name, asset.name, asset.increase)));
}

function fileKey(tag: string, name: string): string {
  return `${tag}\u0000${name}`;
}

async function fetchReleases(env: Env, fetcher: typeof fetch): Promise<GithubRelease[]> {
  const headers: Record<string, string> = {
    accept: 'application/vnd.github+json',
    'user-agent': 'bananashot-cockpit',
    'x-github-api-version': '2022-11-28',
  };
  if (env.GITHUB_TOKEN) headers.authorization = `Bearer ${env.GITHUB_TOKEN}`;
  const response = await fetcher(`https://api.github.com/repos/${env.GITHUB_REPO}/releases?per_page=100`, { headers });
  if (!response.ok) throw new Error(`GitHub API returned ${response.status}`);
  return await response.json() as GithubRelease[];
}

async function writeStatus(env: Env, now: number, ok: boolean, message: string) {
  await env.COCKPIT_DB.prepare('INSERT INTO job_status (name,ran_at,ok,message) VALUES (?,?,?,?) '
    + 'ON CONFLICT(name) DO UPDATE SET ran_at=excluded.ran_at, ok=excluded.ok, message=excluded.message')
    .bind(SNAPSHOT_JOB, now, ok ? 1 : 0, message.slice(0, 500)).run();
}

type Counts = Record<DownloadKind, number>;

export interface DownloadPoint { date: string; setup: number | null; update: number | null; other: number | null }

/** One hour with many downloads: the start of the hour, and its installer downloads. */
export interface BusyHour { hour: number; setup: number; update: number }

/** The page shows an hour from this number of installer downloads on. A normal day has 0 to 5. */
export const BUSY_HOUR = 4;
const BUSY_HOURS = 10;

export interface Downloads {
  trackingSince: string | null;
  lastSnapshot: { ranAt: number; ok: boolean; message: string } | null;
  total: { setup: number; prevSetup: number; update: number; other: number };
  daily: DownloadPoint[];
  weekly: DownloadPoint[];
  releases: { tag: string; publishedAt: string | null; setup: number; update: number; other: number }[];
  /** The hours of the period with [BUSY_HOUR] or more installer downloads, the largest first. */
  busyHours: BusyHour[];
}

/**
 * The downloads of each snapshot day: the increase of each file since the previous snapshot day (decision 3).
 * A file that is new in a snapshot counts from 0. The first snapshot day is the base line and has no value.
 * A day without a snapshot has no value; the next snapshot day gets its downloads.
 */
export function dailyIncreases(rows: SnapshotRow[]): Map<string, Counts> {
  const byDay = new Map<string, Map<string, SnapshotRow>>();
  for (const row of rows) {
    const day = byDay.get(row.day) ?? new Map<string, SnapshotRow>();
    day.set(fileKey(row.release_tag, row.asset_name), row);
    byDay.set(row.day, day);
  }
  const result = new Map<string, Counts>();
  let previous: Map<string, SnapshotRow> | null = null;
  for (const day of [...byDay.keys()].sort()) {
    const current = byDay.get(day)!;
    if (previous) {
      const value: Counts = { setup: 0, update: 0, other: 0 };
      for (const [key, row] of current) {
        const increase = Math.max(0, row.download_count - (previous.get(key)?.download_count ?? 0));
        value[downloadKind(row.asset_name)] += increase;
      }
      result.set(day, value);
    }
    previous = current;
  }
  return result;
}

export async function loadDownloads(env: Env, period: Period): Promise<Downloads> {
  const { results: rows } = await env.COCKPIT_DB.prepare(
    'SELECT day, release_tag, asset_name, download_count, published_at FROM download_snapshot ORDER BY day').all<SnapshotRow>();
  const status = await env.COCKPIT_DB.prepare('SELECT ran_at, ok, message FROM job_status WHERE name = ?')
    .bind(SNAPSHOT_JOB).first<{ ran_at: number; ok: number; message: string }>();
  // Never a download before DATA_START. The last snapshot before it is the base line of the first day.
  const floorDate = isoDate(dataStart(env.DATA_START));
  const increases = new Map([...dailyIncreases(rows)].filter(([date]) => date >= floorDate));
  const baseRows = rows.filter(row => row.day < floorDate);
  const baseDay = baseRows.length ? baseRows[baseRows.length - 1].day : null;
  const base = new Map(baseRows.filter(row => row.day === baseDay)
    .map(row => [fileKey(row.release_tag, row.asset_name), row.download_count]));

  const daily = dates(period.start, period.end).map(date => point(date, increases.get(date)));
  const weekly = weeks(period).map(week => point(week, undefined));
  const weekIndex = new Map(weekly.map((item, index) => [item.date, index]));
  for (const [date, value] of increases) {
    const item = weekly[weekIndex.get(weekOf(date)) ?? -1];
    if (!item) continue;
    item.setup = (item.setup ?? 0) + value.setup;
    item.update = (item.update ?? 0) + value.update;
    item.other = (item.other ?? 0) + value.other;
  }

  let setup = 0, prevSetup = 0, update = 0, other = 0;
  for (const [date, value] of increases) {
    const time = parseDate(date);
    if (time >= period.start && time < period.end) { setup += value.setup; update += value.update; other += value.other; }
    else if (time >= period.prevStart && time < period.start) prevSetup += value.setup;
  }

  const lastDay = rows.length ? rows[rows.length - 1].day : null;
  const releases = new Map<string, Downloads['releases'][number]>();
  for (const row of rows.filter(row => row.day === lastDay && row.day >= floorDate)) {
    const release = releases.get(row.release_tag) ?? { tag: row.release_tag, publishedAt: row.published_at, setup: 0, update: 0, other: 0 };
    const count = Math.max(0, row.download_count - (base.get(fileKey(row.release_tag, row.asset_name)) ?? 0));
    release[downloadKind(row.asset_name)] += count;
    releases.set(row.release_tag, release);
  }

  return {
    trackingSince: lastDay && lastDay >= floorDate ? (rows[0].day > floorDate ? rows[0].day : floorDate) : null,
    lastSnapshot: status ? { ranAt: status.ran_at, ok: status.ok === 1, message: status.message } : null,
    total: { setup, prevSetup, update, other },
    daily,
    weekly,
    releases: [...releases.values()].sort((a, b) => (b.publishedAt ?? '').localeCompare(a.publishedAt ?? '')),
    busyHours: await loadBusyHours(env, period),
  };
}

async function loadBusyHours(env: Env, period: Period): Promise<BusyHour[]> {
  const start = Math.max(period.start, dataStart(env.DATA_START));
  const { results } = await env.COCKPIT_DB.prepare('SELECT hour, asset_name, downloads FROM download_hour WHERE hour >= ? AND hour < ?')
    .bind(start, period.end).all<{ hour: number; asset_name: string; downloads: number }>();
  const hours = new Map<number, BusyHour>();
  for (const row of results) {
    const kind = downloadKind(row.asset_name);
    if (kind === 'other') continue;
    const item = hours.get(row.hour) ?? { hour: row.hour, setup: 0, update: 0 };
    item[kind] += row.downloads;
    hours.set(row.hour, item);
  }
  const all = (item: BusyHour) => item.setup + item.update;
  return [...hours.values()].filter(item => all(item) >= BUSY_HOUR)
    .sort((a, b) => all(b) - all(a) || b.hour - a.hour).slice(0, BUSY_HOURS);
}

function point(date: string, value: Counts | undefined): DownloadPoint {
  return { date, setup: value?.setup ?? null, update: value?.update ?? null, other: value?.other ?? null };
}
