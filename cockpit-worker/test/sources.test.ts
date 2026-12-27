import { describe, expect, it } from 'vitest';
import { loadAppUsage } from '../src/app-usage';
import { loadWorkerHealth } from '../src/cloudflare';
import {
  MAC_SETUP_ASSET, MAC_UPDATE_ASSET, SETUP_ASSET, UPDATE_ASSET, dailyIncreases, downloadKind, loadDownloads, takeSnapshot,
} from '../src/downloads';
import { errorLine, loadFeedback } from '../src/feedback';
import { makePeriod } from '../src/period';
import { loadSite } from '../src/site';
import { DAY, NOW, type TestEnv, addBotRequests, addPageView, addReport, addSession, addSnapshot, at, makeEnv } from './fixtures';

const OTHER = 'BananaShot-1.0.0-full.nupkg';

describe('download history', () => {
  it('uses the first snapshot day as the base line and counts the increase of each later day', () => {
    const rows = [
      { day: '2026-10-01', release_tag: 'v1.0.0', asset_name: SETUP_ASSET, download_count: 10, published_at: null },
      { day: '2026-10-02', release_tag: 'v1.0.0', asset_name: SETUP_ASSET, download_count: 14, published_at: null },
      { day: '2026-10-02', release_tag: 'v1.0.0', asset_name: OTHER, download_count: 1, published_at: null },
      { day: '2026-10-04', release_tag: 'v1.0.0', asset_name: SETUP_ASSET, download_count: 20, published_at: null },
      { day: '2026-10-04', release_tag: 'v1.1.0', asset_name: SETUP_ASSET, download_count: 3, published_at: null },
    ];
    const increases = dailyIncreases(rows);
    expect(increases.has('2026-10-01')).toBe(false);
    expect(increases.get('2026-10-02')).toEqual({ setup: 4, update: 0, other: 1 });
    // No snapshot on 10-03: 10-04 gets the downloads of both days. A new release counts from 0.
    expect(increases.get('2026-10-04')).toEqual({ setup: 9, update: 0, other: 0 });
  });

  it('counts the macOS installer as a setup download, as the Windows setup', () => {
    expect(downloadKind(SETUP_ASSET)).toBe('setup');
    expect(downloadKind(MAC_SETUP_ASSET)).toBe('setup');
    expect(downloadKind(OTHER)).toBe('other');
    const rows = [
      { day: '2026-10-01', release_tag: 'v1.4.0', asset_name: SETUP_ASSET, download_count: 10, published_at: null },
      { day: '2026-10-01', release_tag: 'v1.4.0', asset_name: MAC_SETUP_ASSET, download_count: 2, published_at: null },
      { day: '2026-10-02', release_tag: 'v1.4.0', asset_name: SETUP_ASSET, download_count: 13, published_at: null },
      { day: '2026-10-02', release_tag: 'v1.4.0', asset_name: MAC_SETUP_ASSET, download_count: 7, published_at: null },
    ];
    expect(dailyIncreases(rows).get('2026-10-02')).toEqual({ setup: 8, update: 0, other: 0 });
  });

  it('counts the installer copies for the app as updates, not as setup downloads', () => {
    const rows = [
      { day: '2026-10-01', release_tag: 'v2.1.0', asset_name: SETUP_ASSET, download_count: 10, published_at: null },
      { day: '2026-10-02', release_tag: 'v2.1.0', asset_name: SETUP_ASSET, download_count: 12, published_at: null },
      { day: '2026-10-02', release_tag: 'v2.1.0', asset_name: UPDATE_ASSET, download_count: 5, published_at: null },
      { day: '2026-10-02', release_tag: 'v2.1.0', asset_name: MAC_UPDATE_ASSET, download_count: 1, published_at: null },
      { day: '2026-10-02', release_tag: 'v2.1.0', asset_name: `${SETUP_ASSET}.sha256`, download_count: 3, published_at: null },
    ];
    expect(dailyIncreases(rows).get('2026-10-02')).toEqual({ setup: 2, update: 6, other: 3 });
  });

  it('never counts a negative increase', () => {
    const increases = dailyIncreases([
      { day: '2026-10-01', release_tag: 'v1', asset_name: SETUP_ASSET, download_count: 10, published_at: null },
      { day: '2026-10-02', release_tag: 'v1', asset_name: SETUP_ASSET, download_count: 8, published_at: null },
    ]);
    expect(increases.get('2026-10-02')).toEqual({ setup: 0, update: 0, other: 0 });
  });

  it('writes the totals of the app releases only, and updates the row of the same day', async () => {
    const env = makeEnv({ GITHUB_TOKEN: 'token' });
    let count = 5;
    const requests: Request[] = [];
    const fetcher = (async (input: RequestInfo, init?: RequestInit) => {
      requests.push(new Request(input, init));
      return Response.json([
        { tag_name: 'v1.0.0', draft: false, published_at: '2026-10-01T00:00:00Z', assets: [{ name: SETUP_ASSET, download_count: count }] },
        { tag_name: 'v1.1.0', draft: true, published_at: null, assets: [{ name: SETUP_ASSET, download_count: 1 }] },
        { tag_name: 'natives-2026-09', draft: false, published_at: '2026-09-26T00:00:00Z', assets: [{ name: 'ffmpeg.zip', download_count: 14 }] },
      ]);
    }) as typeof fetch;

    expect(await takeSnapshot(env, NOW, fetcher)).toBe(1);
    count = 7;
    await takeSnapshot(env, NOW + 3_600_000, fetcher);

    expect(env.cockpit.db.prepare('SELECT day, release_tag, download_count FROM download_snapshot').all()).toEqual([
      { day: '2026-10-06', release_tag: 'v1.0.0', download_count: 7 },
    ]);
    expect(requests[0].url).toBe('https://api.github.com/repos/owner/repo/releases?per_page=100');
    expect(requests[0].headers.get('authorization')).toBe('Bearer token');
    expect(env.cockpit.db.prepare('SELECT ok, message FROM job_status').get()).toEqual({ ok: 1, message: '1 release files' });
  });

  it('keeps the error of a failed snapshot for the page', async () => {
    const env = makeEnv();
    const fetcher = (async () => new Response('limit', { status: 403 })) as typeof fetch;
    await expect(takeSnapshot(env, NOW, fetcher)).rejects.toThrow('GitHub API returned 403');
    expect(env.cockpit.db.prepare('SELECT ok, message FROM job_status').get()).toEqual({ ok: 0, message: 'GitHub API returned 403' });
  });

  it('gives the daily and weekly series, the totals, and the releases', async () => {
    const env = makeEnv();
    addSnapshot(env, '2026-09-28', { [SETUP_ASSET]: 0 });
    addSnapshot(env, '2026-09-29', { [SETUP_ASSET]: 4 });
    addSnapshot(env, '2026-10-05', { [SETUP_ASSET]: 10, [OTHER]: 2 });
    addSnapshot(env, '2026-10-06', { [SETUP_ASSET]: 13, [OTHER]: 2 });

    const downloads = await loadDownloads(env, makePeriod(7, NOW));

    expect(downloads.trackingSince).toBe('2026-09-28');
    expect(downloads.daily.map(point => point.setup)).toEqual([null, null, null, null, null, 6, 3]);
    expect(downloads.total).toEqual({ setup: 9, prevSetup: 4, update: 0, other: 2 });
    expect(downloads.weekly.slice(-2)).toEqual([
      { date: '2026-09-28', setup: 4, update: 0, other: 0 },
      { date: '2026-10-05', setup: 9, update: 0, other: 2 },
    ]);
    expect(downloads.weekly[0]).toEqual({ date: '2026-07-20', setup: null, update: null, other: null });
    expect(downloads.releases).toEqual([{ tag: 'v1.0.0', publishedAt: '2026-09-01T00:00:00Z', setup: 13, update: 0, other: 2 }]);
  });

  it('keeps the new installer downloads of each hour and shows the hours with many of them', async () => {
    const env = makeEnv();
    let counts: Record<string, number> = { [SETUP_ASSET]: 10, [OTHER]: 1 };
    const fetcher = (async () => Response.json([{ tag_name: 'v1.0.0', draft: false, published_at: '2026-10-01T00:00:00Z',
      assets: Object.entries(counts).map(([name, download_count]) => ({ name, download_count })) }])) as typeof fetch;
    const snapshot = (hour: number, next: Record<string, number>, minute = 17) => {
      counts = next;
      return takeSnapshot(env, at('2026-10-06', hour) + minute * 60_000, fetcher);
    };

    await snapshot(5, { [SETUP_ASSET]: 10, [OTHER]: 1 }); // The first snapshot is the base line.
    await snapshot(6, { [SETUP_ASSET]: 11, [OTHER]: 9 });
    await snapshot(7, { [SETUP_ASSET]: 11, [OTHER]: 9 });
    await snapshot(8, { [SETUP_ASSET]: 21, [OTHER]: 9 });
    await snapshot(8, { [SETUP_ASSET]: 24, [UPDATE_ASSET]: 2, [OTHER]: 9 }, 40); // By hand, in the same hour.

    expect(env.cockpit.db.prepare('SELECT hour, asset_name, downloads FROM download_hour ORDER BY hour, asset_name').all()).toEqual([
      { hour: at('2026-10-06', 6), asset_name: SETUP_ASSET, downloads: 1 },
      { hour: at('2026-10-06', 8), asset_name: SETUP_ASSET, downloads: 13 },
      { hour: at('2026-10-06', 8), asset_name: UPDATE_ASSET, downloads: 2 },
    ]);
    const downloads = await loadDownloads(env, makePeriod(7, NOW));
    expect(downloads.busyHours).toEqual([{ hour: at('2026-10-06', 8), setup: 13, update: 2 }]);
  });
});

describe('app usage', () => {
  it('counts the sessions with less than 1 minute of active time separately', async () => {
    const env = makeEnv();
    addSession(env, { receivedAt: at('2026-10-06'), activeS: 59, counters: { session_n_1: 1 } });
    addSession(env, { receivedAt: at('2026-10-06'), activeS: 0, counters: { session_n_2_5: 1 } });
    addSession(env, { receivedAt: at('2026-10-05'), activeS: 60, counters: { session_n_1: 1 } });

    const usage = await loadAppUsage(env, makePeriod(7, NOW), false);

    expect(usage.weekly.at(-1)).toMatchObject({ sessions: 3, first_sessions: 2, short_sessions: 2, short_first_sessions: 1 });
    expect(usage.weekly.at(-2)).toMatchObject({ sessions: 0, short_sessions: 0, short_first_sessions: 0 });
  });

  it('counts the sessions with more than 4 hours of active time separately', async () => {
    const env = makeEnv();
    addSession(env, { receivedAt: at('2026-10-06'), activeS: 14401, counters: { session_n_1: 1 } });
    addSession(env, { receivedAt: at('2026-10-05'), activeS: 14400 });

    const usage = await loadAppUsage(env, makePeriod(7, NOW), false);

    expect(usage.weekly.at(-1)).toMatchObject({ sessions: 2, long_sessions: 1, long_first_sessions: 1, active_s: 28801, long_active_s: 14401 });
    expect(usage.weekly.at(-2)).toMatchObject({ long_sessions: 0, long_first_sessions: 0, long_active_s: 0 });
  });

  it('counts the sessions of the period and of the previous period, without smoke and development rows', async () => {
    const env = makeEnv();
    addSession(env, { receivedAt: at('2026-10-06'), counters: { session_n_1: 1, unclean_exit: 1 } });
    addSession(env, { receivedAt: at('2026-10-05'), level: 'essential', counters: { session_n_2_5: 1 } });
    addSession(env, { receivedAt: at('2026-09-29'), counters: { session_n_1: 1 } });
    addSession(env, { receivedAt: at('2026-10-06'), version: 'synthetic-smoke' });
    addSession(env, { receivedAt: at('2026-10-06'), version: '1.0.1-SNAPSHOT' });

    const usage = await loadAppUsage(env, makePeriod(7, NOW), false);

    expect(usage.totals).toMatchObject({ sessions: 2, first_sessions: 1, extended_sessions: 1, unclean_exits: 1 });
    expect(usage.prevTotals).toMatchObject({ sessions: 1, first_sessions: 1 });
    expect(usage.daily.at(-1)).toMatchObject({ date: '2026-10-06', sessions: 1 });
    expect(usage.daily[0]).toMatchObject({ date: '2026-09-30', sessions: 0 });
    expect(usage.weekly.at(-1)).toMatchObject({ date: '2026-10-05', sessions: 2, active_s: 600 });
    expect(usage.weekly.at(-2)).toMatchObject({ date: '2026-09-28', sessions: 1, active_s: 300 });
    expect(usage.versions.map(row => row.version)).toEqual(['1.0.0']);

    const withDev = await loadAppUsage(env, makePeriod(7, NOW), true);
    expect(withDev.totals.sessions).toBe(3);
  });

  it('counts the features and the exports of the extended sessions only', async () => {
    const env = makeEnv();
    addSession(env, { receivedAt: at('2026-10-06'), counters: {
      tab_points: 1, point_added: 12, export_started_nvenc: 2, export_completed_nvenc: 1, export_failed_nvenc: 1,
      export_fail_ffmpeg_exit: 1, export_run_s_nvenc: 60, export_video_s_nvenc: 300,
      detect_started: 3, detect_completed: 2, detect_failed: 1, detect_run_s: 500, detect_video_s: 7000,
      detect_rallies: 140, detect_fail_script: 1,
    } });
    addSession(env, { receivedAt: at('2026-10-06'), counters: { tab_points: 1, point_added: 3 } });
    addSession(env, { receivedAt: at('2026-10-06'), level: 'essential', counters: { unclean_exit: 1, detect_started: 1 } });

    const usage = await loadAppUsage(env, makePeriod(7, NOW), false);

    expect(usage.counters.find(row => row.key === 'point_added')).toEqual({ key: 'point_added', sessions: 2, total: 15 });
    expect(usage.counters.some(row => row.key === 'unclean_exit')).toBe(false);
    expect(usage.encoders[0]).toEqual({ encoder: 'nvenc', started: 2, completed: 1, failed: 1, cancelled: 0, interrupted: 0, speed: 5 });
    // The table counts the extended sessions only (3 started), the daily totals all sessions (4)
    expect(usage.detection).toEqual({ started: 3, completed: 2, failed: 1, cancelled: 0, interrupted: 0, speed: 14 });
    expect(usage.totals).toMatchObject({ exports_started: 2, exports_completed: 1, exports_failed: 1, unclean_exits: 1 });
    // A196: the detection run counts come from all sessions, also the essential ones
    expect(usage.totals).toMatchObject({ detects_started: 4, detects_completed: 2, detects_failed: 1 });
    expect(usage.sessionShape).toMatchObject({ sessions: 3, extended_sessions: 2 });
  });

  it('counts the crash keys of all sessions and keeps them out of the feature counters (B-67)', async () => {
    const env = makeEnv();
    addSession(env, { receivedAt: at('2026-10-06'), level: 'essential', counters: {
      unclean_exit: 1, crash_native: 1, crash_lib_corevideo: 1, crash_at_sleep_wake: 1,
    } });
    addSession(env, { receivedAt: at('2026-10-06'), counters: {
      unclean_exit: 1, crash_native: 1, crash_lib_corevideo: 1, crash_at_playback: 1, point_added: 2,
    } });
    addSession(env, { receivedAt: at('2026-10-06'), counters: { unclean_exit: 1, crash_unknown: 1, crash_at_idle: 1 } });

    const usage = await loadAppUsage(env, makePeriod(7, NOW), false);

    expect(usage.crashes.slice(0, 2)).toEqual([
      { key: 'crash_lib_corevideo', sessions: 2 },
      { key: 'crash_native', sessions: 2 },
    ]);
    expect(usage.crashes.find(row => row.key === 'crash_at_sleep_wake')).toEqual({ key: 'crash_at_sleep_wake', sessions: 1 });
    expect(usage.crashes).toHaveLength(6);
    expect(usage.counters.some(row => row.key.startsWith('crash_'))).toBe(false);
  });
});

describe('app usage attributes', () => {
  it('counts each attribute value of the extended sessions, and each combination of sports', async () => {
    const env = makeEnv();
    addSession(env, { receivedAt: at('2026-10-06'), attributes: { theme: 'dark', accent: 'default', language: 'en', sport: ['tennis'] } });
    addSession(env, { receivedAt: at('2026-10-06'), attributes: { theme: 'dark', accent: 'custom', language: 'en', sport: ['tennis', 'padel'] } });
    addSession(env, { receivedAt: at('2026-10-05'), attributes: { theme: 'light', language: 'en', sport: ['tennis'] } });
    addSession(env, { receivedAt: at('2026-10-05'), attributes: { theme: 'mid', sport: [] } });
    addSession(env, { receivedAt: at('2026-10-06') });
    addSession(env, { receivedAt: at('2026-10-06'), level: 'essential' });
    addSession(env, { receivedAt: at('2026-10-06'), version: 'synthetic-smoke', attributes: { theme: 'dark' } });
    addSession(env, { receivedAt: at('2026-09-29'), attributes: { theme: 'dark' } });

    const usage = await loadAppUsage(env, makePeriod(7, NOW), false);

    const values = (key: string) => usage.attributes.filter(row => row.key === key).map(row => [row.value, row.sessions]);
    expect(values('theme')).toEqual([['dark', 2], ['light', 1], ['mid', 1]]);
    expect(values('accent')).toEqual(expect.arrayContaining([['default', 1], ['custom', 1]]));
    expect(values('language')).toEqual([]);
    expect(values('sport')).toEqual(expect.arrayContaining([['["tennis"]', 2], ['["tennis","padel"]', 1], ['[]', 1]]));
    expect(values('sport')).toHaveLength(3);
    expect(usage.sessionShape).toMatchObject({ sessions: 6, extended_sessions: 5, attribute_sessions: 4 });
  });
});

describe('app usage languages', () => {
  const add = (env: TestEnv, count: number, values: Parameters<typeof addSession>[1]) => {
    for (let i = 0; i < count; i++) addSession(env, values);
  };

  it('counts the languages of all levels, puts small languages into "other", and hides small groups', async () => {
    const env = makeEnv();
    const day = at('2026-10-06');
    add(env, 6, { receivedAt: day, level: 'essential', attributes: { language: 'en', os_language: 'en' } });
    add(env, 3, { receivedAt: day, level: 'extended', attributes: { theme: 'dark', language: 'en', os_language: 'es' } });
    add(env, 3, { receivedAt: day, level: 'essential', attributes: { language: 'es', os_language: 'es' } });
    add(env, 3, { receivedAt: day, level: 'essential', attributes: { language: 'en', os_language: 'de' } });
    add(env, 2, { receivedAt: day, level: 'essential', attributes: { language: 'en', os_language: 'fr' } });
    add(env, 5, { receivedAt: day, level: 'extended', attributes: { theme: 'dark', language: 'en' } });
    add(env, 2, { receivedAt: day, level: 'essential' });
    add(env, 9, { receivedAt: day, version: 'synthetic-smoke', level: 'essential', attributes: { language: 'en', os_language: 'ja' } });

    const usage = await loadAppUsage(env, makePeriod(7, NOW), false);
    const pairs = (groups: { value: string; sessions: number }[]) => groups.map(group => [group.value, group.sessions]);

    // de (3) and fr (2) are rare: they show only as "other". 'unknown' has 5 + 2 sessions.
    expect(pairs(usage.languages.os)).toEqual([['unknown', 7], ['en', 6], ['es', 6], ['other', 5]]);
    // es has 3 sessions: it goes into "other", and "other" has fewer than 5 sessions, so it does not show.
    expect(pairs(usage.languages.app)).toEqual([['en', 19]]);
    expect(pairs(usage.languages.osOfEnglish)).toEqual([['other', 8], ['en', 6], ['unknown', 5]]);
    const week = usage.languages.weeklyOs.find(item => item.date === '2026-10-05');
    expect(pairs(week!.groups)).toEqual(pairs(usage.languages.os));
    expect(usage.languages.weeklyOs).toHaveLength(12);
  });

  it('never gives a group with fewer than 5 sessions, also for each week', async () => {
    const env = makeEnv();
    const codes = ['en', 'es', 'de', 'fr', 'pt', 'it', 'ru', 'ja', 'zh', 'other'];
    for (let index = 0; index < 120; index++) {
      const os = codes[(index * 7) % codes.length];
      addSession(env, {
        receivedAt: at('2026-10-06') - (index % 40) * DAY, level: index % 3 ? 'essential' : 'extended',
        version: index % 2 ? '1.2.0' : '1.1.0',
        attributes: index % 11 ? { language: index % 4 ? 'en' : 'es', os_language: os } : { language: 'en' },
      });
    }

    const usage = await loadAppUsage(env, makePeriod(30, NOW), false);
    const all = [
      usage.languages.os, usage.languages.app, usage.languages.osOfEnglish,
      ...usage.languages.weeklyOs.map(week => week.groups), ...usage.languages.weeklyApp.map(week => week.groups),
    ].flat();
    expect(all.length).toBeGreaterThan(0);
    expect(all.every(group => group.sessions >= 5)).toBe(true);
  });

  it('gives no language groups for a small user base', async () => {
    const env = makeEnv();
    add(env, 4, { receivedAt: at('2026-10-06'), level: 'essential', attributes: { language: 'en', os_language: 'es' } });
    const usage = await loadAppUsage(env, makePeriod(7, NOW), false);
    expect(usage.languages.os).toEqual([]);
    expect(usage.languages.app).toEqual([]);
  });
});

describe('feedback', () => {
  it('lists the reports without the email address and groups the errors by their first line', async () => {
    const env = makeEnv();
    addReport(env, { receivedAt: at('2026-10-06'), email: 'user@example.test', error: 'Export failed\n\nffmpeg exited with code 1', delivered: false });
    addReport(env, { receivedAt: at('2026-10-05'), error: '\nExport failed\nother details' });
    addReport(env, { receivedAt: at('2026-10-04'), topic: 'idea', message: 'x'.repeat(700) });
    addReport(env, { receivedAt: at('2026-09-29'), topic: 'question' });
    addReport(env, { receivedAt: at('2026-10-06'), version: 'synthetic-smoke' });

    const feedback = await loadFeedback(env, makePeriod(7, NOW), false);

    expect(feedback.total).toBe(3);
    expect(feedback.prevTotal).toBe(1);
    expect(feedback.undelivered).toBe(1);
    expect(feedback.byTopic).toEqual({ problem: 2, idea: 1, question: 0, other: 0 });
    expect(feedback.topErrors).toEqual([{ error: 'Export failed', reports: 2 }]);
    expect(feedback.reports[0]).toMatchObject({ hasEmail: true, errorLine: 'Export failed', delivered: false });
    expect(JSON.stringify(feedback)).not.toContain('user@example.test');
    expect(feedback.reports[2]).toMatchObject({ truncated: true });
    expect(feedback.reports[2].message).toHaveLength(600);
  });

  it('counts the reports of the site form and marks them', async () => {
    const env = makeEnv();
    addReport(env, { receivedAt: at('2026-10-06'), version: 'website', topic: 'question' });
    addReport(env, { receivedAt: at('2026-10-05') });

    const feedback = await loadFeedback(env, makePeriod(7, NOW), false);

    expect(feedback.byTopic).toMatchObject({ problem: 1, question: 1 });
    expect(feedback.reports.map(report => report.fromSite)).toEqual([true, false]);
  });

  it('takes the first line with text as the error line', () => {
    expect(errorLine('\n  \n Title \nmore')).toBe('Title');
  });
});

describe('site numbers', () => {
  it('reads the exact page views and visits of the own counter', async () => {
    const env = makeEnv();
    addPageView(env, { date: '2026-09-20', views: 50, visits: 40 });
    addPageView(env, { date: '2026-09-29', views: 3, visits: 2 });
    addPageView(env, { date: '2026-10-05', path: '/download/', referrer: 'www.google.com', country: 'DE', views: 4, visits: 4 });
    addPageView(env, { date: '2026-10-06', referrer: '', device: 'mobile', views: 5, visits: 5 });
    addPageView(env, { date: '2026-10-06', path: '/download/', referrer: 'banana-shot-editor.app', views: 3, visits: 0 });

    const site = await loadSite(env, makePeriod(7, NOW));

    expect(site.countingSince).toBe('2026-09-20');
    expect(site.totals).toEqual({ visits: 9, pageViews: 12 });
    // The previous 7 days: 09-23 to 09-29.
    expect(site.prevTotals).toEqual({ visits: 2, pageViews: 3 });
    expect(site.daily).toHaveLength(7);
    expect(site.daily.at(-1)).toEqual({ date: '2026-10-06', visits: 5, pageViews: 8 });
    expect(site.daily[0]).toEqual({ date: '2026-09-30', visits: 0, pageViews: 0 });
    expect(site.pages).toEqual([{ name: '/download/', visits: 4, pageViews: 7 }, { name: '/', visits: 5, pageViews: 5 }]);
    // A page view inside the site is not a visit, so its referrer is not in the list.
    expect(site.referrers).toEqual([{ name: '', visits: 5, pageViews: 5 }, { name: 'www.google.com', visits: 4, pageViews: 4 }]);
    expect(site.countries.map(row => row.name)).toEqual(['XX', 'DE']);
    expect(site.devices).toEqual([{ name: 'mobile', visits: 5, pageViews: 5 }, { name: 'desktop', visits: 4, pageViews: 7 }]);
  });

  it('has zeros and no start day before the first page view', async () => {
    const site = await loadSite(makeEnv(), makePeriod(30, NOW));
    expect(site.countingSince).toBeNull();
    expect(site.totals).toEqual({ visits: 0, pageViews: 0 });
    expect(site.prevTotals).toEqual({ visits: 0, pageViews: 0 });
    expect(site.daily).toHaveLength(30);
    expect(site.bots).toEqual({ countingSince: null, total: 0, byBot: [], pages: [] });
  });

  it('reads the bot requests separately', async () => {
    const env = makeEnv();
    addPageView(env, { date: '2026-10-06', views: 5, visits: 5 });
    addBotRequests(env, { date: '2026-09-01', bot: 'Googlebot', requests: 100 });
    addBotRequests(env, { date: '2026-10-05', bot: 'Googlebot', requests: 7 });
    addBotRequests(env, { date: '2026-10-06', bot: 'Googlebot', path: '/download/', requests: 2 });
    addBotRequests(env, { date: '2026-10-06', bot: 'Script', path: '/404', requests: 12 });

    const site = await loadSite(env, makePeriod(7, NOW));

    expect(site.totals).toEqual({ visits: 5, pageViews: 5 });
    expect(site.bots).toEqual({
      countingSince: '2026-09-01',
      total: 21,
      byBot: [{ name: 'Script', requests: 12 }, { name: 'Googlebot', requests: 9 }],
      pages: [{ name: '/404', requests: 12 }, { name: '/', requests: 7 }, { name: '/download/', requests: 2 }],
    });
  });
});

describe('Cloudflare numbers', () => {
  // A pasted token often ends with a line break.
  const configured = { CF_API_TOKEN: 'abcdefghijklmnopqrstuvwxyz0123456789ABCD\r\n', CF_ACCOUNT_ID: 'account1', WORKER_SCRIPTS: 'bananashot-analytics, bad name' };
  const noGroups = () => Response.json({ data: { viewer: { accounts: [{ groups: [] }] } } });

  it('refuses a token with an invalid format before it calls Cloudflare', async () => {
    const fetcher = (async () => { throw new Error('must not be called'); }) as typeof fetch;
    await expect(loadWorkerHealth(makeEnv({ ...configured, CF_API_TOKEN: 'x' }), makePeriod(7, NOW), fetcher)).rejects.toThrow('CF_API_TOKEN has an invalid format (1 characters)');
  });

  it('tells that the source is not configured', async () => {
    await expect(loadWorkerHealth(makeEnv(), makePeriod(7, NOW))).rejects.toThrow('Not configured');
  });

  it('falls back to 30 days when Cloudflare refuses the long range', async () => {
    let calls = 0;
    const fetcher = (async () => {
      calls++;
      if (calls === 1) return Response.json({ data: null, errors: [{ message: 'time range is too large' }] });
      return noGroups();
    }) as typeof fetch;

    const health = await loadWorkerHealth(makeEnv(configured), makePeriod(90, NOW), fetcher);

    expect(health.clampedToDays).toBe(30);
  });

  it('tries a lost connection once more, and tells the time of the failure', async () => {
    let calls = 0;
    const lost = (async () => { calls++; throw new Error('Network connection lost.'); }) as typeof fetch;
    await expect(loadWorkerHealth(makeEnv(configured), makePeriod(7, NOW), lost)).rejects.toThrow(/Network connection lost\. \(after \d+\.\d s, try 2\)/);
    expect(calls).toBe(2);

    calls = 0;
    const flaky = (async () => {
      calls++;
      if (calls === 1) throw new Error('Network connection lost.');
      return noGroups();
    }) as typeof fetch;
    expect((await loadWorkerHealth(makeEnv(configured), makePeriod(7, NOW), flaky)).scripts).toEqual([{ name: 'bananashot-analytics', requests: 0, errors: 0 }]);
  });

  it('shows the error text of a refused request', async () => {
    const refused = (async () => Response.json({ success: false, errors: [{ code: 9106, message: 'Authentication failed (status: 400)' }] }, { status: 400 })) as typeof fetch;
    await expect(loadWorkerHealth(makeEnv(configured), makePeriod(7, NOW), refused)).rejects.toThrow('Cloudflare API returned 400: Authentication failed (status: 400)');
  });

  it('sums the Worker requests and errors, and ignores invalid script names', async () => {
    const bodies: string[] = [];
    const fetcher = (async (_input: RequestInfo, init?: RequestInit) => {
      bodies.push(String(init?.body));
      return Response.json({ data: { viewer: { accounts: [{ groups: [
        { sum: { requests: 10, errors: 1 }, dimensions: { date: '2026-10-06', scriptName: 'bananashot-analytics' } },
        { sum: { requests: 5, errors: 0 }, dimensions: { date: '2026-10-05', scriptName: 'bananashot-analytics' } },
      ] }] } } });
    }) as typeof fetch;

    const health = await loadWorkerHealth(makeEnv(configured), makePeriod(7, NOW), fetcher);

    expect(health.scripts).toEqual([{ name: 'bananashot-analytics', requests: 15, errors: 1 }]);
    expect(health.daily.at(-1)).toEqual({ date: '2026-10-06', requests: 10, errors: 1 });
    expect(bodies[0]).not.toContain('bad name');
  });
});
