/**
 * Detection steps (the author, 2026-12-18; docs/analytics/design.md, "Detection steps"): how each step of the
 * detection works, from the extended sessions only. The counts come from the totals of the counter keys. The range
 * keys (one count for each run or review) give the page only bars of at least MIN_ACCURACY_SESSIONS sessions, as the
 * accuracy bars (`mergeRanges`). The session IDs never go to the page.
 */
import { type AccuracyBar, type Group, type ReviewRow, mergeRanges } from './accuracy';

export const STEPS = ['earlier', 'notice', 'range', 'setup', 'progress', 'result', 'failed', 'no_points'] as const;
export const CHECK_LEVELS = ['ok', 'bad', 'unknown'] as const;
export const PASSES = ['media', 'audio', 'image', 'rallies', 'serve'] as const;
export const RUN_WARNINGS = ['no_sound', 'no_court', 'few_courts', 'serve_failed'] as const;
export const REVIEW_ACTIONS = [
  'accept', 'moved', 'deleted', 'added', 'restored_declined', 'restored_rule', 'restored_gap', 'gap_closed', 'dismissed',
] as const;
export const REVIEW_WARNINGS = ['side', 'end', 'ends_changed'] as const;
const SHARE_RANGES = ['0', '0_10', '10_25', '25_50', '50_75', '75_100', '100'];
/** The range measures, with the key prefix and the ranges in increasing order. */
export const STEP_RANGES: Readonly<Record<string, { prefix: string; ranges: readonly string[] }>> = {
  court: { prefix: 'detect_court_', ranges: SHARE_RANGES },
  sure: { prefix: 'detect_sure_', ranges: SHARE_RANGES },
  rowsPerHour: { prefix: 'detect_rows_h_', ranges: ['lt20', '20_40', '40_60', '60_80', '80p'] },
  reviewMinutes: { prefix: 'detect_rev_min_', ranges: ['lt5', '5_15', '15_30', '30_60', '60p'] },
  left: { prefix: 'detect_rev_left_', ranges: SHARE_RANGES },
};

/** The range keys of the extended sessions, one row for each key of each session. Only `detectSteps` reads them. */
export const STEP_RANGE_PATTERNS = Object.values(STEP_RANGES).map(measure => `${measure.prefix.replace(/_/g, '\\_')}%`);

export interface StepRow { step: string; opened: number; left: number; back: number; meanS: number | null }

export interface DetectSteps {
  /** The completed runs of the extended sessions: the base of the run numbers. */
  completed: number;
  wizard: StepRow[];
  /** The computer check level at the run start. */
  checkLevels: Record<string, number>;
  /** The seconds of each pass for one hour of video, or null with no video length. */
  passSecondsPerHour: Record<string, number | null>;
  run: { resumed: number; partsMulti: number; formatMismatch: number; warnings: Record<string, number> };
  result: { review: number; again: number; left: number };
  review: {
    opened: number; actions: Record<string, number>; warnings: Record<string, number>;
    serverAnswered: number; serverSkipped: number;
  };
  /** The bars of each range measure (at least 5 sessions each). */
  ranges: Record<string, AccuracyBar[]>;
}

export function detectSteps(counters: readonly { key: string; total: number }[], rangeRows: readonly ReviewRow[]): DetectSteps {
  const total = new Map(counters.map(row => [row.key, row.total]));
  const value = (key: string) => total.get(key) ?? 0;
  const record = (keys: readonly string[], prefix: string) => Object.fromEntries(keys.map(key => [key, value(`${prefix}${key}`)]));
  const videoS = value('detect_video_s');
  return {
    completed: value('detect_completed'),
    wizard: STEPS.map(step => {
      const opened = value(`detect_wiz_in_${step}`);
      const seconds = value(`detect_wiz_s_${step}`);
      return {
        step, opened, left: value(`detect_wiz_out_${step}`), back: value(`detect_wiz_back_${step}`),
        meanS: opened > 0 ? Math.round(seconds / opened) : null,
      };
    }),
    checkLevels: record(CHECK_LEVELS, 'detect_wiz_mem_'),
    passSecondsPerHour: Object.fromEntries(PASSES.map(pass => [
      pass, videoS > 0 ? Math.round(3600 * value(`detect_stage_s_${pass}`) / videoS) : null,
    ])),
    run: {
      resumed: value('detect_resumed'), partsMulti: value('detect_parts_multi'),
      formatMismatch: value('detect_format_mismatch'), warnings: record(RUN_WARNINGS, 'detect_warn_'),
    },
    result: { review: value('detect_res_review'), again: value('detect_res_again'), left: value('detect_res_left') },
    review: {
      opened: value('detect_rev_opened'),
      actions: record(REVIEW_ACTIONS, 'detect_rev_act_'),
      warnings: record(REVIEW_WARNINGS, 'detect_rev_warn_'),
      serverAnswered: value('detect_rev_server_answered'), serverSkipped: value('detect_rev_server_skipped'),
    },
    ranges: rangeBars(rangeRows),
  };
}

function rangeBars(rows: readonly ReviewRow[]): Record<string, AccuracyBar[]> {
  return Object.fromEntries(Object.entries(STEP_RANGES).map(([measure, { prefix, ranges }]) => {
    const byRange = new Map<string, Group>();
    for (const row of rows) {
      if (!row.key.startsWith(prefix)) continue;
      const range = row.key.slice(prefix.length);
      if (!ranges.includes(range)) continue;
      const group = byRange.get(range) ?? { reviews: 0, sessions: new Set<string>() };
      group.reviews += row.value;
      group.sessions.add(row.session);
      byRange.set(range, group);
    }
    return [measure, mergeRanges(ranges, byRange).map(bar => ({ ...bar, label: stepRangeLabel(measure, bar.ranges) }))];
  }));
}

/** The label of a bar: a share in percent, rows per hour, or minutes. */
export function stepRangeLabel(measure: string, ranges: readonly string[]): string {
  const unit = measure === 'rowsPerHour' ? ' rows/h' : measure === 'reviewMinutes' ? ' min' : '%';
  const bounds = (range: string): [number, number | null] => {
    if (range.startsWith('lt')) return [0, Number(range.slice(2))];
    if (range.endsWith('p')) return [Number(range.slice(0, -1)), null];
    const parts = range.split('_').map(Number);
    return parts.length === 1 ? [parts[0], parts[0]] : [parts[0], parts[1]];
  };
  const [lo] = bounds(ranges[0]);
  const [first, firstHi] = bounds(ranges[0]);
  const [, hi] = bounds(ranges[ranges.length - 1]);
  if (ranges.length === 1 && first === firstHi) return `${first}${unit}`;
  if (hi === null) return `${lo}${unit} or more`;
  if (ranges[0].startsWith('lt') && ranges.length === 1) return `under ${hi}${unit}`;
  return `${lo}–${hi}${unit}`;
}
