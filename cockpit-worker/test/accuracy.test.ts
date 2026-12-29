import { describe, expect, it } from 'vitest';
import { type Group, type ReviewRow, accuracyOf, mergeRanges, rangeLabel, rangeMidpoint } from '../src/accuracy';
import { loadAppUsage } from '../src/app-usage';
import { makePeriod } from '../src/period';
import { NOW, addSession, at, makeEnv } from './fixtures';

const RANGES = ['88_90', '90_92', '92_94', '94_96', '96_98'];

function group(reviews: number, ...sessions: string[]): Group {
  return { reviews, sessions: new Set(sessions) };
}

/** One finished review of one session: the done key and one range key of the kept points. */
function review(session: string, sport: string, format: string, kept: string): ReviewRow[] {
  return [
    { session, key: `detect_rev_done_${sport}_${format}`, value: 1 },
    { session, key: `detect_rev_kept_${kept}`, value: 1 },
  ];
}

describe('ranges (A198)', () => {
  it('labels a range and a merged range, and gives the midpoint for the mean', () => {
    expect(rangeLabel(['lt50'])).toBe('under 50%');
    expect(rangeLabel(['90_92'])).toBe('90–92%');
    expect(rangeLabel(['100'])).toBe('100%');
    expect(rangeLabel(['0'])).toBe('0%');
    expect(rangeLabel(['30p'])).toBe('30% or more');
    expect(rangeLabel(['88_90', '90_92'])).toBe('88–92%');
    expect(rangeLabel(['98_100', '100'])).toBe('98–100%');
    expect(rangeMidpoint('lt50')).toBe(25);
    expect(rangeMidpoint('90_92')).toBe(91);
    expect(rangeMidpoint('100')).toBe(100);
    expect(rangeMidpoint('0')).toBe(0);
    expect(rangeMidpoint('30p')).toBe(40);
  });

  it('keeps each range with 5 sessions as its own bar', () => {
    const bars = mergeRanges(RANGES, new Map([
      ['90_92', group(6, 'a', 'b', 'c', 'd', 'e')],
      ['94_96', group(5, 'f', 'g', 'h', 'i', 'j')],
    ]));
    expect(bars).toEqual([
      { label: '90–92%', ranges: ['90_92'], reviews: 6, sessions: 5 },
      { label: '94–96%', ranges: ['94_96'], reviews: 5, sessions: 5 },
    ]);
  });

  it('merges a small range into the next one, and a small last range into the bar before it', () => {
    const bars = mergeRanges(RANGES, new Map([
      ['88_90', group(2, 'a', 'b')],
      ['90_92', group(3, 'c', 'd', 'e')],
      ['92_94', group(5, 'f', 'g', 'h', 'i', 'j')],
      ['96_98', group(1, 'k')],
    ]));
    expect(bars).toEqual([
      { label: '88–92%', ranges: ['88_90', '90_92'], reviews: 5, sessions: 5 },
      { label: '92–98%', ranges: ['92_94', '96_98'], reviews: 6, sessions: 6 },
    ]);
  });

  it('counts a session in two ranges once', () => {
    const bars = mergeRanges(RANGES, new Map([
      ['90_92', group(3, 'a', 'b', 'c')],
      ['92_94', group(2, 'a', 'b')],
      ['94_96', group(2, 'd', 'e')],
    ]));
    expect(bars).toEqual([{ label: '90–96%', ranges: ['90_92', '92_94', '94_96'], reviews: 7, sessions: 5 }]);
  });

  it('gives no bar with fewer than 5 sessions in all', () => {
    expect(mergeRanges(RANGES, new Map([['90_92', group(9, 'a', 'b', 'c', 'd')]]))).toEqual([]);
  });
});

describe('accuracy of the finished reviews (A198)', () => {
  it('gives nothing with fewer than 5 sessions', () => {
    const rows = ['a', 'b', 'c', 'd'].flatMap(session => review(session, 'tennis', 'singles', '90_92'));
    expect(accuracyOf(rows)).toEqual({ reviews: 0, sessions: 0, done: [], measures: [], means: [] });
  });

  it('merges the small cells, and gives a mean only for the sessions of one sport', () => {
    const rows: ReviewRow[] = [
      ...['t1', 't2', 't3', 't4', 't5', 't6'].flatMap(session => review(session, 'tennis', 'singles', '90_92')),
      ...review('t7', 'tennis', 'doubles', '80_82'),
      ...['p1', 'p2'].flatMap(session => review(session, 'padel', 'doubles', '70_75')),
      // A session with reviews of two sports counts in the cells of both sports, and only in the mean of all sports.
      ...review('m1', 'tennis', 'singles', 'lt50'),
      ...review('m1', 'padel', 'doubles', 'lt50'),
      { session: 't1', key: 'detect_rev_back_0', value: 1 },
      { session: 'x', key: 'detect_rev_kept_91', value: 1 },
    ];
    const accuracy = accuracyOf(rows);
    expect(accuracy.reviews).toBe(11);
    expect(accuracy.sessions).toBe(10);
    // Tennis doubles has 1 session, so tennis shows as one row. Padel has 3 sessions: "other" also has only 3.
    expect(accuracy.done).toEqual([{ sport: 'tennis', format: 'all', reviews: 8, sessions: 8 }]);
    // 7 single-sport tennis sessions: 6 at 91 and 1 at 81.
    expect(accuracy.means[0]).toEqual({ sport: 'tennis', sessions: 7, means: { kept: 89.6, serve: null, back: 0, added: null, bounds: null } });
    expect(accuracy.means.map(row => row.sport)).toEqual(['tennis', 'all']);
    expect(accuracy.means[1].sessions).toBe(10);
    const kept = accuracy.measures.find(row => row.measure === 'kept')!.bars;
    expect(kept.map(bar => bar.sessions).every(sessions => sessions >= 5)).toBe(true);
    expect(kept.reduce((sum, bar) => sum + bar.reviews, 0)).toBe(11);
    expect(accuracy.measures.find(row => row.measure === 'back')!.bars).toEqual([]);
  });

  it('reads the review keys of the essential and extended sessions, and gives the page no session ID', async () => {
    const env = makeEnv();
    for (let i = 0; i < 5; i++) {
      addSession(env, { receivedAt: at('2026-10-06'), level: i % 2 ? 'essential' : 'extended', counters: {
        detect_rev_done_padel_doubles: 2, detect_rev_kept_96_98: 2, detect_rev_serve_100: 2, detect_rev_back_0: 2,
        detect_rev_added_1_2: 2, detect_rev_bounds_3_5: 2, point_added: 4,
      } });
    }
    const usage = await loadAppUsage(env, makePeriod(7, NOW), false);
    expect(usage.accuracy.reviews).toBe(10);
    expect(usage.accuracy.done).toEqual([{ sport: 'padel', format: 'doubles', reviews: 10, sessions: 5 }]);
    expect(usage.accuracy.means[0]).toEqual({ sport: 'padel', sessions: 5, means: { kept: 97, serve: 100, back: 0, added: 1.5, bounds: 4 } });
    expect(JSON.stringify(usage.accuracy)).not.toContain('session-');
  });
});
