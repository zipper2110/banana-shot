import { describe, expect, it } from 'vitest';
import { makePeriod } from '../src/period';
import { REWRITE_DAYS, loadUserBase, monthGroups, saveAppDays } from '../src/user-base';
import { DAY, NOW, addSession, at, makeEnv } from './fixtures';

describe('user base', () => {
  it('copies the complete days only, for release builds and for all builds', async () => {
    const env = makeEnv();
    addSession(env, { receivedAt: at('2026-10-05'), counters: { session_n_1: 1 } });
    addSession(env, { receivedAt: at('2026-10-05'), version: '1.0.1-SNAPSHOT', counters: { session_n_2_5: 1 } });
    addSession(env, { receivedAt: at('2026-10-05'), version: 'synthetic-smoke', counters: { session_n_1: 1 } });
    addSession(env, { receivedAt: at('2026-10-06'), counters: { session_n_1: 1 } });

    expect(await saveAppDays(env, NOW)).toBe(2);

    expect(env.cockpit.db.prepare('SELECT day, dev, sessions, session_n_1, session_n_2_5 FROM app_daily ORDER BY dev').all()).toEqual([
      { day: '2026-10-05', dev: 0, sessions: 1, session_n_1: 1, session_n_2_5: 0 },
      { day: '2026-10-05', dev: 1, sessions: 2, session_n_1: 1, session_n_2_5: 1 },
    ]);
    expect(env.cockpit.db.prepare("SELECT ok, message FROM job_status WHERE name = 'app_daily'").get()).toEqual({ ok: 1, message: '2 day rows' });
  });

  it('writes the recent days again, and keeps the older days after the analytics Worker deletes their rows', async () => {
    const env = makeEnv();
    const oldDay = NOW - (REWRITE_DAYS + 5) * DAY;
    addSession(env, { receivedAt: oldDay, counters: { session_n_1: 1 } });
    addSession(env, { receivedAt: oldDay, counters: { session_n_1: 1 } });
    addSession(env, { receivedAt: at('2026-10-04'), counters: { session_n_1: 1 } });
    await saveAppDays(env, NOW);

    // The analytics Worker deletes one row of the old day. The recent day gets one more row.
    env.analytics.db.prepare('DELETE FROM analytics_session WHERE first_received_at = ? AND session_id = (SELECT MIN(session_id) FROM analytics_session WHERE first_received_at = ?)').run(oldDay, oldDay);
    addSession(env, { receivedAt: at('2026-10-04'), counters: { session_n_6_20: 1 } });
    await saveAppDays(env, NOW + 3_600_000);

    expect(env.cockpit.db.prepare('SELECT day, sessions FROM app_daily WHERE dev = 0 ORDER BY day').all()).toEqual([
      { day: new Date(oldDay).toISOString().slice(0, 10), sessions: 2 },
      { day: '2026-10-04', sessions: 2 },
    ]);
  });

  it('adds the saved days and the later days of the analytics database without a double count', async () => {
    const env = makeEnv();
    addSession(env, { receivedAt: at('2026-09-01'), counters: { session_n_1: 1 } });
    addSession(env, { receivedAt: at('2026-09-20'), counters: { session_n_21p: 1 } });
    await saveAppDays(env, at('2026-10-01'));
    // The analytics Worker deleted the row of 09-01. The saved days still have it.
    env.analytics.db.prepare('DELETE FROM analytics_session WHERE first_received_at = ?').run(at('2026-09-01'));
    addSession(env, { receivedAt: at('2026-10-02'), counters: { session_n_1: 1 } });
    addSession(env, { receivedAt: at('2026-10-06'), counters: { session_n_1: 1 } });
    addSession(env, { receivedAt: at('2026-10-06'), counters: { session_n_2_5: 1 } });

    const users = await loadUserBase(env, makePeriod(7, NOW), false);

    expect(users.since).toBe('2026-09-01');
    expect(users.savedThrough).toBe('2026-09-20');
    expect(users.total).toEqual({ sessions: 5, session_n_1: 3, session_n_2_5: 1, session_n_6_20: 0, session_n_21p: 1 });
    expect(users.lastRun?.ok).toBe(true);
  });

  it('counts up to the end of the period only', async () => {
    const env = makeEnv();
    addSession(env, { receivedAt: at('2026-09-01'), counters: { session_n_1: 1 } });
    addSession(env, { receivedAt: at('2026-10-05'), counters: { session_n_1: 1 } });
    await saveAppDays(env, NOW);

    const users = await loadUserBase(env, makePeriod(7, NOW, Date.parse('2026-09-30T00:00:00Z')), false);

    expect(users.total.session_n_1).toBe(1);
    expect(users.total.sessions).toBe(1);
  });

  it('uses the analytics database only before the first copy, and includes the development builds on request', async () => {
    const env = makeEnv();
    addSession(env, { receivedAt: at('2026-10-06'), counters: { session_n_1: 1 } });
    addSession(env, { receivedAt: at('2026-10-06'), version: '1.0.1-SNAPSHOT', counters: { session_n_1: 1 } });

    const users = await loadUserBase(env, makePeriod(1, NOW), false);
    expect(users.savedThrough).toBeNull();
    expect(users.lastRun).toBeNull();
    expect(users.total.session_n_1).toBe(1);
    expect((await loadUserBase(env, makePeriod(1, NOW), true)).total.session_n_1).toBe(2);
  });

  it('counts the users of each week and each month from the marks, also after the 90-day deletion', async () => {
    const env = makeEnv();
    // Monday 31 August: the week is in two months. The install comes back in September: a mark for the month only.
    addSession(env, { receivedAt: at('2026-08-31'), counters: { user_week: 1, user_month: 1 } });
    addSession(env, { receivedAt: at('2026-09-01'), counters: { user_month: 1 } });
    addSession(env, { receivedAt: at('2026-09-02'), counters: { session_n_2_5: 1 } });
    await saveAppDays(env, at('2026-09-10'));
    env.analytics.db.exec('DELETE FROM analytics_session');
    addSession(env, { receivedAt: at('2026-10-05'), counters: { user_week: 1, user_month: 1 } });
    addSession(env, { receivedAt: at('2026-10-06'), counters: { user_week: 1, user_month: 1 } });
    addSession(env, { receivedAt: at('2026-10-06'), version: '2.1.0-SNAPSHOT', counters: { user_week: 1, user_month: 1 } });

    const users = await loadUserBase(env, makePeriod(7, NOW), false);

    expect(users.usersSince).toBe('2026-08-31');
    expect(users.weekly).toHaveLength(12);
    expect(users.weekly.slice(-7)).toEqual([
      { date: '2026-08-24', users: null }, { date: '2026-08-31', users: 1 }, { date: '2026-09-07', users: 0 },
      { date: '2026-09-14', users: 0 }, { date: '2026-09-21', users: 0 }, { date: '2026-09-28', users: 0 }, { date: '2026-10-05', users: 2 },
    ]);
    expect(users.monthly).toHaveLength(12);
    expect(users.monthly[0]).toEqual({ date: '2025-11-01', users: null });
    expect(users.monthly.slice(-4)).toEqual([
      { date: '2026-07-01', users: null }, { date: '2026-08-01', users: 1 }, { date: '2026-09-01', users: 1 }, { date: '2026-10-01', users: 2 },
    ]);
    expect((await loadUserBase(env, makePeriod(7, NOW), true)).weekly.at(-1)).toEqual({ date: '2026-10-05', users: 3 });
  });

  it('B-103: gives the groups of the days with use for each month, also after the 90-day deletion', async () => {
    const env = makeEnv();
    // September: 4 users. One has 1 day, one 2 days, one 5 days, one 9 days.
    const september = (day: number) => at(`2026-09-${String(day).padStart(2, '0')}`);
    addSession(env, { receivedAt: september(1), counters: { user_month: 1 } });
    addSession(env, { receivedAt: september(2), counters: { user_month: 1 } });
    addSession(env, { receivedAt: september(3), counters: { user_month_d2: 1 } });
    addSession(env, { receivedAt: september(4), counters: { user_month: 1 } });
    addSession(env, { receivedAt: september(5), counters: { user_month_d2: 1 } });
    addSession(env, { receivedAt: september(7), counters: { user_month_d4: 1 } });
    addSession(env, { receivedAt: september(8), counters: { user_month: 1 } });
    addSession(env, { receivedAt: september(9), counters: { user_month_d2: 1 } });
    addSession(env, { receivedAt: september(11), counters: { user_month_d4: 1 } });
    addSession(env, { receivedAt: september(20), counters: { user_month_d8: 1 } });
    await saveAppDays(env, at('2026-10-02'));
    env.analytics.db.exec('DELETE FROM analytics_session');
    // October goes on: 2 users, one with 2 days
    addSession(env, { receivedAt: at('2026-10-01'), counters: { user_month: 1 } });
    addSession(env, { receivedAt: at('2026-10-02'), counters: { user_month: 1 } });
    addSession(env, { receivedAt: at('2026-10-05'), counters: { user_month_d2: 1 } });

    const { regularity, usersSince } = await loadUserBase(env, makePeriod(7, NOW), false);

    expect(usersSince).toBe('2026-09-01');
    expect(regularity).toHaveLength(12);
    expect(regularity.at(-3)).toEqual({ date: '2026-08-01', complete: true, randoms: null, occasionals: null, regulars: null, ultras: null });
    expect(regularity.at(-2)).toEqual({ date: '2026-09-01', complete: true, randoms: 1, occasionals: 1, regulars: 1, ultras: 1 });
    expect(regularity.at(-1)).toEqual({ date: '2026-10-01', complete: false, randoms: 1, occasionals: 1, regulars: 0, ultras: 0 });
  });

  it('B-103: a group is one milestone minus the next one, never below 0', () => {
    expect(monthGroups(10, 6, 3, 1)).toEqual({ randoms: 4, occasionals: 3, regulars: 2, ultras: 1 });
    // A lost answer of the server can count a mark two times: no group goes below 0
    expect(monthGroups(2, 3, 0, 0)).toEqual({ randoms: 0, occasionals: 3, regulars: 0, ultras: 0 });
  });

  it('has no user numbers before the first mark', async () => {
    const env = makeEnv();
    addSession(env, { receivedAt: at('2026-10-05'), counters: { session_n_1: 1 } });
    const users = await loadUserBase(env, makePeriod(7, NOW), false);
    expect(users.usersSince).toBeNull();
    expect([...users.weekly, ...users.monthly].every(item => item.users === null)).toBe(true);
  });

  it('keeps the error of a failed copy for the page', async () => {
    const env = makeEnv();
    env.ANALYTICS_DB = { prepare: () => { throw new Error('D1 is not available'); } } as unknown as D1Database;
    await expect(saveAppDays(env, NOW)).rejects.toThrow('D1 is not available');
    expect(env.cockpit.db.prepare("SELECT ok, message FROM job_status WHERE name = 'app_daily'").get()).toEqual({ ok: 0, message: 'D1 is not available' });
  });
});
