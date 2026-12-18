import { describe, expect, it } from 'vitest';
import { loadAppUsage } from '../src/app-usage';
import { detectSteps, stepRangeLabel } from '../src/detect-steps';
import { makePeriod } from '../src/period';
import { NOW, addSession, at, makeEnv } from './fixtures';

describe('detection steps (the author, 2026-12-18)', () => {
  it('gives the wizard funnel, the pass times per hour, and the review actions from the extended sessions', async () => {
    const env = makeEnv();
    addSession(env, { receivedAt: at('2026-10-06'), counters: {
      detect_completed: 2, detect_video_s: 7200, detect_stage_s_image: 1200, detect_stage_s_serve: 300,
      detect_wiz_in_range: 4, detect_wiz_s_range: 100, detect_wiz_out_range: 1, detect_wiz_back_setup: 2,
      detect_wiz_mem_bad: 1, detect_warn_no_sound: 1, detect_res_review: 2, detect_res_left: 1,
      detect_rev_opened: 3, detect_rev_act_accept: 40, detect_rev_act_restored_rule: 2, detect_rev_server_skipped: 1,
    } });
    addSession(env, { receivedAt: at('2026-10-06'), level: 'essential', counters: { detect_completed: 1 } });

    const steps = (await loadAppUsage(env, makePeriod(7, NOW), false)).detectSteps;

    expect(steps.completed).toBe(2);
    expect(steps.wizard.find(row => row.step === 'range')).toEqual({ step: 'range', opened: 4, left: 1, back: 0, meanS: 25 });
    expect(steps.wizard.find(row => row.step === 'setup')).toMatchObject({ back: 2, meanS: null });
    expect(steps.passSecondsPerHour).toMatchObject({ image: 600, serve: 150, media: 0 });
    expect(steps.checkLevels).toEqual({ ok: 0, bad: 1, unknown: 0 });
    expect(steps.run.warnings.no_sound).toBe(1);
    expect(steps.result).toEqual({ review: 2, again: 0, left: 1 });
    expect(steps.review).toMatchObject({ opened: 3, serverAnswered: 0, serverSkipped: 1 });
    expect(steps.review.actions).toMatchObject({ accept: 40, restored_rule: 2 });
  });

  it('shows a range bar only with at least 5 sessions, and only from the extended sessions', async () => {
    const env = makeEnv();
    for (let i = 0; i < 4; i++) addSession(env, { receivedAt: at('2026-10-06'), counters: { detect_court_0_10: 1 } });
    addSession(env, { receivedAt: at('2026-10-06'), counters: { detect_court_75_100: 2 } });
    addSession(env, { receivedAt: at('2026-10-06'), level: 'essential', counters: {} });
    for (let i = 0; i < 4; i++) addSession(env, { receivedAt: at('2026-10-06'), counters: { detect_rev_min_lt5: 1 } });

    const steps = (await loadAppUsage(env, makePeriod(7, NOW), false)).detectSteps;

    // 4 sessions in 0–10 % join the next range with a session: one bar of 5 sessions
    expect(steps.ranges.court).toEqual([{ label: '0–100%', ranges: ['0_10', '75_100'], reviews: 6, sessions: 5 }]);
    // 4 sessions only: no bar
    expect(steps.ranges.reviewMinutes).toEqual([]);
    expect(steps.ranges.sure).toEqual([]);
  });

  it('has no numbers with no data', () => {
    const steps = detectSteps([], []);
    expect(steps.completed).toBe(0);
    expect(steps.passSecondsPerHour.image).toBeNull();
    expect(steps.wizard.every(row => row.meanS === null)).toBe(true);
  });

  it('labels the ranges with their unit', () => {
    expect(stepRangeLabel('court', ['0'])).toBe('0%');
    expect(stepRangeLabel('court', ['10_25', '25_50'])).toBe('10–50%');
    expect(stepRangeLabel('rowsPerHour', ['lt20'])).toBe('under 20 rows/h');
    expect(stepRangeLabel('rowsPerHour', ['60_80', '80p'])).toBe('60 rows/h or more');
    expect(stepRangeLabel('reviewMinutes', ['5_15'])).toBe('5–15 min');
    expect(stepRangeLabel('left', ['75_100', '100'])).toBe('75–100%');
  });
});
