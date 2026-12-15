/**
 * A198: the accuracy of the finished detection reviews (docs/analytics/design.md, "Detection review accuracy").
 *
 * Each finished review adds 1 to `detect_rev_done_<sport>_<format>` and to one range key of each measure. The Worker
 * reads the review keys of each session in the period, and gives the page only groups of at least
 * MIN_ACCURACY_SESSIONS sessions: a range with fewer sessions merges into its neighbours. The session IDs never go to
 * the page.
 */
export const MIN_ACCURACY_SESSIONS = 5;
export const REVIEW_SPORTS = ['tennis', 'padel', 'beach_tennis', 'table_tennis'] as const;
export const REVIEW_FORMATS = ['singles', 'doubles'] as const;
const HIGH_RANGES = [
  'lt50', '50_55', '55_60', '60_65', '65_70', '70_75', '75_80', '80_82', '82_84', '84_86', '86_88', '88_90', '90_92',
  '92_94', '94_96', '96_98', '98_100', '100',
];
const LOW_RANGES = ['0', '0_1', '1_2', '2_3', '3_5', '5_7', '7_10', '10_15', '15_20', '20_30', '30p'];
/** The measures in the order of the page, with their ranges in increasing order. */
export const MEASURES: Readonly<Record<string, readonly string[]>> = {
  kept: HIGH_RANGES, serve: HIGH_RANGES, back: LOW_RANGES, added: LOW_RANGES, bounds: LOW_RANGES,
};
/** The value of "30p" in a mean: the ranges stop at 30 %, so the mean uses 40 % for "30 % or more". */
const OPEN_TOP_VALUE = 40;

/** One review key of one session. `session` is only for the count of distinct sessions in the Worker. */
export interface ReviewRow { session: string; key: string; value: number }

/** One bar: one range, or neighbouring ranges merged so that the bar has at least 5 sessions. */
export interface AccuracyBar { label: string; ranges: string[]; reviews: number; sessions: number }

export interface AccuracyCell { sport: string; format: string; reviews: number; sessions: number }

/** The mean of each measure in percent, from the range midpoints. Null: no review with this measure. */
export interface AccuracyMean { sport: string; sessions: number; means: Record<string, number | null> }

export interface Accuracy {
  /** All finished reviews and their sessions. Both are 0 when fewer than 5 sessions have a finished review. */
  reviews: number;
  sessions: number;
  /** The finished reviews by sport and format. Format "all": the two formats merged; sport "other": small sports. */
  done: AccuracyCell[];
  measures: { measure: string; bars: AccuracyBar[] }[];
  /** The mean of each measure for each sport, "other" (the small sports together), and "all". */
  means: AccuracyMean[];
}

/** The bounds of a range in percent: [lo, hi), or the exact value for "0" and "100". */
export function rangeBounds(range: string): [number, number] {
  if (range === 'lt50') return [0, 50];
  if (range === '30p') return [30, 100];
  const parts = range.split('_').map(Number);
  return parts.length === 1 ? [parts[0], parts[0]] : [parts[0], parts[1]];
}

export function rangeMidpoint(range: string): number {
  if (range === '30p') return OPEN_TOP_VALUE;
  const [lo, hi] = rangeBounds(range);
  return (lo + hi) / 2;
}

export function rangeLabel(ranges: readonly string[]): string {
  if (ranges.length === 1) {
    const range = ranges[0];
    if (range === 'lt50') return 'under 50%';
    if (range === '30p') return '30% or more';
    const [lo, hi] = rangeBounds(range);
    return lo === hi ? `${lo}%` : `${lo}–${hi}%`;
  }
  return `${rangeBounds(ranges[0])[0]}–${rangeBounds(ranges[ranges.length - 1])[1]}%`;
}

export interface Group { reviews: number; sessions: Set<string> }

function emptyGroup(): Group {
  return { reviews: 0, sessions: new Set() };
}

function addTo(group: Group, other: Group) {
  group.reviews += other.reviews;
  for (const session of other.sessions) group.sessions.add(session);
}

/**
 * The bars of one measure. From the lowest range up, the ranges with reviews join one bar until it has at least 5
 * sessions. A last bar with fewer sessions joins the bar before it. With fewer than 5 sessions in all, no bar.
 */
export function mergeRanges(ranges: readonly string[], byRange: ReadonlyMap<string, Group>): AccuracyBar[] {
  const closed: { ranges: string[]; group: Group }[] = [];
  let open: { ranges: string[]; group: Group } | null = null;
  for (const range of ranges) {
    const group = byRange.get(range);
    if (!group || group.reviews === 0) continue;
    open ??= { ranges: [], group: emptyGroup() };
    open.ranges.push(range);
    addTo(open.group, group);
    if (open.group.sessions.size >= MIN_ACCURACY_SESSIONS) {
      closed.push(open);
      open = null;
    }
  }
  if (open && closed.length) {
    const last = closed[closed.length - 1];
    last.ranges.push(...open.ranges);
    addTo(last.group, open.group);
  }
  return closed.map(bar => ({
    label: rangeLabel(bar.ranges), ranges: bar.ranges, reviews: bar.group.reviews, sessions: bar.group.sessions.size,
  }));
}

const DONE_PREFIX = 'detect_rev_done_';

function parseDone(key: string): { sport: string; format: string } | null {
  if (!key.startsWith(DONE_PREFIX)) return null;
  const rest = key.slice(DONE_PREFIX.length);
  for (const format of REVIEW_FORMATS) {
    if (rest.endsWith(`_${format}`)) return { sport: rest.slice(0, -format.length - 1), format };
  }
  return null;
}

function parseMeasure(key: string): { measure: string; range: string } | null {
  for (const [measure, ranges] of Object.entries(MEASURES)) {
    const prefix = `detect_rev_${measure}_`;
    if (key.startsWith(prefix) && ranges.includes(key.slice(prefix.length))) return { measure, range: key.slice(prefix.length) };
  }
  return null;
}

/**
 * The finished reviews by sport and format. A sport with a format of fewer than 5 sessions shows its two formats as one
 * row ("all"). The sports with fewer than 5 sessions show as one row "other", if that row has 5 sessions.
 */
function doneCells(cells: Map<string, Map<string, Group>>): AccuracyCell[] {
  const result: AccuracyCell[] = [];
  const other = emptyGroup();
  for (const sport of REVIEW_SPORTS) {
    const formats = cells.get(sport);
    if (!formats) continue;
    const used = REVIEW_FORMATS.flatMap(format => {
      const group = formats.get(format);
      return group && group.reviews > 0 ? [{ format, group }] : [];
    });
    if (used.every(({ group }) => group.sessions.size >= MIN_ACCURACY_SESSIONS)) {
      for (const { format, group } of used) result.push({ sport, format, reviews: group.reviews, sessions: group.sessions.size });
      continue;
    }
    const all = emptyGroup();
    for (const { group } of used) addTo(all, group);
    if (all.sessions.size >= MIN_ACCURACY_SESSIONS) result.push({ sport, format: 'all', reviews: all.reviews, sessions: all.sessions.size });
    else addTo(other, all);
  }
  if (other.sessions.size >= MIN_ACCURACY_SESSIONS) {
    result.push({ sport: 'other', format: 'all', reviews: other.reviews, sessions: other.sessions.size });
  }
  return result;
}

/** The weighted mean of each measure over the given sessions, from the range midpoints, with one decimal. */
function meansOf(sessions: readonly string[], measures: Map<string, Map<string, Map<string, number>>>): Record<string, number | null> {
  const result: Record<string, number | null> = {};
  for (const measure of Object.keys(MEASURES)) {
    let sum = 0, count = 0;
    for (const session of sessions) {
      for (const [range, reviews] of measures.get(session)?.get(measure) ?? []) {
        sum += rangeMidpoint(range) * reviews;
        count += reviews;
      }
    }
    result[measure] = count ? Math.round(10 * sum / count) / 10 : null;
  }
  return result;
}

export function accuracyOf(rows: readonly ReviewRow[]): Accuracy {
  const doneBySport = new Map<string, Map<string, Group>>();
  const sportsOfSession = new Map<string, Set<string>>();
  const ranges = new Map<string, Map<string, Group>>();
  const measuresOfSession = new Map<string, Map<string, Map<string, number>>>();
  const total = emptyGroup();
  for (const row of rows) {
    if (!(row.value > 0)) continue;
    const done = parseDone(row.key);
    if (done && (REVIEW_SPORTS as readonly string[]).includes(done.sport)) {
      const formats = doneBySport.get(done.sport) ?? new Map<string, Group>();
      doneBySport.set(done.sport, formats);
      const group = formats.get(done.format) ?? emptyGroup();
      formats.set(done.format, group);
      group.reviews += row.value;
      group.sessions.add(row.session);
      total.reviews += row.value;
      total.sessions.add(row.session);
      const sports = sportsOfSession.get(row.session) ?? new Set<string>();
      sports.add(done.sport);
      sportsOfSession.set(row.session, sports);
      continue;
    }
    const measured = parseMeasure(row.key);
    if (!measured) continue;
    const byRange = ranges.get(measured.measure) ?? new Map<string, Group>();
    ranges.set(measured.measure, byRange);
    const group = byRange.get(measured.range) ?? emptyGroup();
    byRange.set(measured.range, group);
    group.reviews += row.value;
    group.sessions.add(row.session);
    const ofSession = measuresOfSession.get(row.session) ?? new Map<string, Map<string, number>>();
    measuresOfSession.set(row.session, ofSession);
    const ofMeasure = ofSession.get(measured.measure) ?? new Map<string, number>();
    ofSession.set(measured.measure, ofMeasure);
    ofMeasure.set(measured.range, (ofMeasure.get(measured.range) ?? 0) + row.value);
  }
  if (total.sessions.size < MIN_ACCURACY_SESSIONS) return { reviews: 0, sessions: 0, done: [], measures: [], means: [] };

  // The mean of a sport uses only the sessions with reviews of that one sport, so that each range belongs to it. The
  // sessions with reviews of two or more sports count only in "all".
  const sessionsOfSport = new Map<string, string[]>();
  for (const [session, sports] of sportsOfSession) {
    if (sports.size !== 1) continue;
    const sport = [...sports][0];
    sessionsOfSport.set(sport, [...(sessionsOfSport.get(sport) ?? []), session]);
  }
  const meanRows: AccuracyMean[] = [];
  const otherSessions: string[] = [];
  for (const sport of REVIEW_SPORTS) {
    const sessions = sessionsOfSport.get(sport) ?? [];
    if (sessions.length >= MIN_ACCURACY_SESSIONS) meanRows.push({ sport, sessions: sessions.length, means: meansOf(sessions, measuresOfSession) });
    else otherSessions.push(...sessions);
  }
  if (otherSessions.length >= MIN_ACCURACY_SESSIONS) {
    meanRows.push({ sport: 'other', sessions: otherSessions.length, means: meansOf(otherSessions, measuresOfSession) });
  }
  const allSessions = [...total.sessions];
  meanRows.push({ sport: 'all', sessions: allSessions.length, means: meansOf(allSessions, measuresOfSession) });

  return {
    reviews: total.reviews,
    sessions: total.sessions.size,
    done: doneCells(doneBySport),
    measures: Object.entries(MEASURES).map(([measure, list]) => ({ measure, bars: mergeRanges(list, ranges.get(measure) ?? new Map()) })),
    means: meanRows,
  };
}
