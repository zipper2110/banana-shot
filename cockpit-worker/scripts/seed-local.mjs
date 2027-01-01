// Fills the LOCAL D1 databases of `wrangler dev` with made-up data, so that the page has something to show.
// Never use it with --remote. Run: npm run dev:seed
import { execFileSync } from 'node:child_process';
import { mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const DAY = 86_400_000;
const HOUR = 3_600_000;
const today = Math.floor(Date.now() / DAY) * DAY;
const releaseDay = today - 40 * DAY;
const wrangler = join('node_modules', '.bin', process.platform === 'win32' ? 'wrangler.cmd' : 'wrangler');
const dir = join('.wrangler', 'seed');
mkdirSync(dir, { recursive: true });

let seed = 7;
function random() {
  seed = (seed * 16807) % 2147483647;
  return (seed - 1) / 2147483646;
}
const pick = list => list[Math.floor(random() * list.length)];
const chance = p => random() < p;
const int = (min, max) => min + Math.floor(random() * (max - min + 1));
const quote = value => value === null ? 'NULL' : `'${String(value).replaceAll("'", "''")}'`;

function run(database, file) {
  execFileSync(wrangler, ['d1', 'execute', database, '--local', '--file', file], { stdio: ['ignore', 'ignore', 'inherit'], shell: process.platform === 'win32' });
}

for (const database of ['bananashot-analytics', 'bananashot-feedback', 'bananashot-cockpit']) {
  execFileSync(wrangler, ['d1', 'migrations', 'apply', database, '--local'], { stdio: 'inherit', shell: process.platform === 'win32' });
}

// ---------- Analytics sessions ----------

const sessions = ['DELETE FROM analytics_session;'];
let id = 0;
// The user count: a made-up install for each session. The marks start 75 days ago. Few installs use the app often, and
// many only on some days, so the groups of B-103 (days with use in a month) all have users.
const installs = 120;
const countedPeriods = new Set();
const daysOfUse = new Map();
for (let day = today - 89 * DAY; day <= today; day += DAY) {
  const sinceRelease = (day - releaseDay) / DAY;
  const base = sinceRelease < 0 ? 0.3 : Math.min(26, 3 + sinceRelease * 0.6);
  const weekend = [0, 6].includes(new Date(day).getUTCDay()) ? 1.5 : 1;
  const count = Math.max(0, Math.round(base * weekend * (0.7 + random() * 0.6)));
  for (let index = 0; index < count; index++) {
    id++;
    const received = day + int(6, 22) * HOUR;
    const version = sinceRelease < 0 ? '1.0.0-SNAPSHOT'
      : day > today - 7 * DAY && chance(0.6) ? '1.2.0'
      : day > today - 14 * DAY && chance(0.7) ? '1.0.1' : chance(0.04) ? '1.1.0-SNAPSHOT' : '1.0.0';
    const level = chance(0.78) ? 'extended' : 'essential';
    const first = chance(sinceRelease < 7 ? 0.5 : 0.22);
    const counters = {};
    counters[first ? 'session_n_1' : pick(['session_n_2_5', 'session_n_2_5', 'session_n_6_20', 'session_n_21p'])] = 1;
    if (chance(version === '1.0.0' ? 0.04 : 0.015)) {
      counters.unclean_exit = 1;
      // B-67: the type, the library, and the activity of the crash.
      const kind = pick(['native', 'native', 'native', 'freeze', 'unknown']);
      counters[`crash_${kind}`] = 1;
      if (kind === 'native') counters[`crash_lib_${pick(['corevideo', 'corevideo', 'graphics', 'mpv', 'jvm'])}`] = 1;
      counters[`crash_at_${pick(['playback', 'sleep_wake', 'export', 'idle'])}`] = 1;
    }
    if (chance(0.02)) counters.uncaught_error = int(1, 2);
    // Some sessions have more than 4 hours: the week charts can leave them out.
    const active = chance(0.03) ? int(14401, 40000) : Math.round(Math.exp(random() * 8.6));
    if (active >= 60 && day >= today - 75 * DAY) {
      const install = Math.ceil(installs * random() ** 2.2) || 1;
      const date = new Date(day);
      const week = day - ((date.getUTCDay() + 6) % 7) * DAY;
      for (const [key, period] of [['user_week', week], ['user_month', date.toISOString().slice(0, 7)]]) {
        const counted = `${install}|${key}|${period}`;
        if (!countedPeriods.has(counted)) { countedPeriods.add(counted); counters[key] = 1; }
      }
      // B-103: the session that counts the 2nd, 4th or 8th day of the install in the month has the mark of the milestone.
      const monthKey = `${install}|${date.toISOString().slice(0, 7)}`;
      const days = daysOfUse.get(monthKey) ?? new Set();
      if (!days.has(day)) {
        days.add(day);
        daysOfUse.set(monthKey, days);
        if ([2, 4, 8].includes(days.size)) counters[`user_month_d${days.size}`] = 1;
      }
    }
    if (level === 'extended') {
      counters.tab_projects = 1;
      counters.tab_s_projects = int(5, 60);
      if (chance(first ? 0.6 : 0.4)) counters.project_created = 1;
      if (chance(0.7)) counters.project_opened = int(1, 3);
      if (chance(0.85)) { counters.tab_points = int(1, 3); counters.tab_s_points = Math.round(active * 0.5); counters.point_added = int(1, 80); }
      if (chance(0.3)) counters.point_deleted = int(1, 6);
      if (chance(0.35)) counters.point_favorited = int(1, 12);
      if (chance(0.2)) counters.comment_added = int(1, 5);
      if (chance(0.55)) { counters.tab_scoring = 1; counters.tab_s_scoring = Math.round(active * 0.3); counters.score_recorded = int(5, 120); }
      if (chance(0.25)) { counters.tab_colors = 1; counters.tab_s_colors = int(20, 300); counters.color_changed = int(1, 8); }
      if (chance(0.15)) { counters.tab_crop_rotate = 1; counters.tab_s_crop_rotate = int(10, 200); counters.crop_rotate_changed = int(1, 3); }
      if (chance(0.3)) { counters.tab_stats = 1; counters.tab_s_stats = int(10, 200); }
      if (chance(0.12)) counters.help_opened = 1;
      if (chance(0.03)) counters.video_open_failed = 1;
      if (chance(0.4)) {
        counters.tab_export = 1;
        counters.tab_s_export = int(20, 400);
        const encoder = pick(['nvenc', 'nvenc', 'software', 'qsv', 'amf']);
        const started = int(1, 2);
        counters[`export_started_${encoder}`] = started;
        const failed = chance(encoder === 'amf' ? 0.25 : 0.06) ? 1 : 0;
        const cancelled = !failed && chance(0.08) ? 1 : 0;
        const completed = started - failed - cancelled;
        if (completed > 0) {
          counters[`export_completed_${encoder}`] = completed;
          const video = completed * int(900, 3600);
          counters[`export_video_s_${encoder}`] = video;
          counters[`export_run_s_${encoder}`] = Math.round(video / (encoder === 'software' ? 1.4 : 4.5));
        }
        if (failed) {
          counters[`export_failed_${encoder}`] = 1;
          const reason = pick(['export_fail_ffmpeg_exit', 'export_fail_ffmpeg_exit', 'export_fail_output_write', 'export_fail_source_missing', 'export_fail_other']);
          counters[reason] = 1;
          if (reason === 'export_fail_ffmpeg_exit') counters[pick(['export_err_disk', 'export_err_encoder', 'export_err_other'])] = 1;
        }
        if (cancelled) counters[`export_cancelled_${encoder}`] = 1;
        if (chance(0.85)) counters.export_opt_scoreboard = started;
        if (chance(0.5)) counters.export_opt_idle_trim = started;
        if (chance(0.3)) counters.export_opt_favorites_only = started;
        if (chance(0.2)) counters.export_opt_stats_card = started;
        if (chance(0.15)) counters.export_opt_comments = started;
        counters[pick(['export_res_1080', 'export_res_1080', 'export_res_1080', 'export_res_720', 'export_res_2160', 'export_res_1440'])] = started;
      }
    }
    // A198: the finished detection reviews of the newest version (essential and extended), one range key of each measure.
    if (version === '1.2.0' && chance(0.3)) {
      const reviews = int(1, 2);
      // The detection runs for the "Detection runs" tile: each review had a finished run, and some runs failed.
      counters.detect_started = reviews + (chance(0.2) ? 1 : 0);
      counters.detect_completed = reviews;
      if (counters.detect_started > reviews && chance(0.5)) counters.detect_failed = 1;
      counters[`detect_rev_done_${pick(['tennis', 'tennis', 'tennis', 'padel', 'padel', 'beach_tennis'])}_${pick(['singles', 'singles', 'doubles'])}`] = reviews;
      counters[`detect_rev_kept_${pick(['lt50', '80_82', '86_88', '88_90', '90_92', '90_92', '92_94', '92_94', '94_96', '96_98'])}`] = reviews;
      if (chance(0.8)) counters[`detect_rev_serve_${pick(['75_80', '90_92', '94_96', '96_98', '98_100', '100', '100'])}`] = reviews;
      counters[`detect_rev_back_${pick(['0', '0', '0_1', '1_2', '2_3', '5_7'])}`] = reviews;
      counters[`detect_rev_added_${pick(['0', '0_1', '1_2', '2_3', '3_5', '3_5', '7_10', '30p'])}`] = reviews;
      counters[`detect_rev_bounds_${pick(['0', '1_2', '3_5', '5_7', '7_10', '10_15', '20_30'])}`] = reviews;
    }
    // B-44: version 1.0.1 sends schema 3 with the session attributes (extended level only).
    // B-11 E2: version 1.2.0 sends schema 4 with the language attributes also on the essential level.
    const schema = version === '1.0.0' || version === '1.0.0-SNAPSHOT' ? 2 : version === '1.2.0' ? 4 : 3;
    const attributes = {};
    if (schema >= 3 && level === 'extended') {
      attributes.theme = pick(['dark', 'dark', 'dark', 'mid', 'light']);
      attributes.accent = chance(0.2) ? 'custom' : 'default';
      attributes.language = 'en';
      attributes.sport = counters.project_created || counters.project_opened
        ? pick([['tennis'], ['tennis'], ['tennis'], ['padel'], ['tennis', 'padel']])
        : [];
    }
    if (schema === 4) {
      attributes.os_language = pick(['en', 'en', 'en', 'en', 'es', 'es', 'de', 'fr', 'pt', 'it', 'ru', 'nl', 'other']);
      attributes.language = attributes.os_language === 'es' && chance(0.7) ? 'es' : 'en';
    }
    sessions.push(`INSERT INTO analytics_session (session_id, first_received_at, last_received_at, schema_version, notice_version, level, app_version, os_family, snapshot, final, duration_s, active_s, counters, attributes) VALUES (${quote(`seed-${id}`)}, ${received}, ${received + HOUR}, ${schema}, ${schema - 1}, ${quote(level)}, ${quote(version)}, ${quote(chance(0.97) ? 'windows' : 'other')}, 3, 1, ${active + int(0, 1800)}, ${active}, ${quote(JSON.stringify(counters))}, ${quote(JSON.stringify(attributes))});`);
  }
}
// The page views of the site (own counter of the site, table site_daily).
sessions.push('DELETE FROM site_daily;');
for (let day = today - 120 * DAY; day <= today; day += DAY) {
  const date = new Date(day).toISOString().slice(0, 10);
  const rows = new Map();
  for (let view = int(5, 40); view > 0; view--) {
    const path = pick(['/', '/', '/', '/download/', '/download/', '/faq/', '/pricing/', '/changelog/', '/privacy/', '/contact/', '/404']);
    const external = chance(0.55);
    const referrer = external ? pick(['', '', 'www.google.com', 'www.reddit.com', 't.me', 'github.com']) : 'banana-shot-editor.app';
    const key = [date, path, referrer, pick(['DE', 'DE', 'RU', 'US', 'ES', 'XX']), chance(0.7) ? 'desktop' : 'mobile'];
    const row = rows.get(key.join('|')) ?? { key, views: 0, visits: 0 };
    row.views++;
    if (external) row.visits++;
    rows.set(key.join('|'), row);
  }
  for (const { key, views, visits } of rows.values()) {
    sessions.push(`INSERT INTO site_daily (date, path, referrer, country, device, views, visits) VALUES (${key.map(quote).join(', ')}, ${views}, ${visits});`);
  }
}
// The bot requests of the site (table site_bot_daily).
sessions.push('DELETE FROM site_bot_daily;');
for (let day = today - 120 * DAY; day <= today; day += DAY) {
  const date = new Date(day).toISOString().slice(0, 10);
  const rows = new Map();
  for (let request = int(10, 80); request > 0; request--) {
    const key = [date, pick(['Googlebot', 'Googlebot', 'Bingbot', 'OpenAI', 'Anthropic', 'SEO crawler', 'Script', 'Script', 'Telegram']),
      pick(['/', '/', '/download/', '/faq/', '/404', '/404', '/404'])].join('|');
    rows.set(key, (rows.get(key) ?? 0) + 1);
  }
  for (const [key, requests] of rows) sessions.push(`INSERT INTO site_bot_daily (date, bot, path, requests) VALUES (${key.split('|').map(quote).join(', ')}, ${requests});`);
}
sessions.push(`INSERT OR REPLACE INTO analytics_retention_status (id, ran_at, deleted_count, oldest_received_at) VALUES (1, ${today + 3 * HOUR}, 0, ${today - 89 * DAY});`);
writeFileSync(join(dir, 'analytics.sql'), sessions.join('\n'));
run('bananashot-analytics', join(dir, 'analytics.sql'));

// ---------- Feedback ----------

const messages = {
  problem: ['The export stops at 87% every time.', 'The video is black in the preview after I rotate it.', 'The app did not start after the update.', 'Scoreboard shows the wrong set after a tiebreak.'],
  idea: ['Please add padel scoring.', 'A keyboard shortcut to jump to the next point would be great.', 'Can the scoreboard show player photos?', 'Export straight to YouTube, please!'],
  question: ['Does it work on a Mac?', 'How do I undo a deleted point?', 'Can I use a GoPro video with 4K 60 fps?'],
  other: ['Love the app, thanks!', 'Great tool for our club.'],
};
const errors = ['Export failed\n\nffmpeg exited with code 1', 'Export failed\n\nffmpeg exited with code -22', 'Cannot open the video\n\nNo video stream', 'Autosave failed\n\nAccessDeniedException'];
const reports = ['DELETE FROM feedback_report;'];
for (let index = 0; index < 34; index++) {
  const topic = pick(['problem', 'problem', 'idea', 'idea', 'question', 'other']);
  const received = releaseDay + Math.floor(random() * (today + DAY - releaseDay));
  const error = topic === 'problem' && chance(0.6) ? pick(errors) : null;
  reports.push(`INSERT INTO feedback_report (report_id, received_at, topic, message, email, app_version, os_name, os_version, java_version, error, has_log, delivered) VALUES (${quote(`00000000-0000-4000-8000-${String(index).padStart(12, '0')}`)}, ${received}, ${quote(topic)}, ${quote(pick(messages[topic]))}, ${chance(0.4) ? quote('someone@example.test') : 'NULL'}, ${quote(chance(0.5) ? '1.0.1' : '1.0.0')}, 'Windows 11', '10.0.26100', '25.0.1', ${quote(error)}, ${error ? 1 : 0}, ${index === 3 ? 0 : 1});`);
}
writeFileSync(join(dir, 'feedback.sql'), reports.join('\n'));
run('bananashot-feedback', join(dir, 'feedback.sql'));

// ---------- Download snapshots ----------

const snapshots = ['DELETE FROM download_snapshot;', 'DELETE FROM job_status;', 'DELETE FROM app_daily;', 'DELETE FROM download_hour;'];
let setup = 0, other = 0;
for (let day = releaseDay - DAY; day <= today; day += DAY) {
  const sinceRelease = (day - releaseDay) / DAY;
  if (sinceRelease >= 0) {
    setup += Math.round((sinceRelease < 3 ? 25 : 8 + sinceRelease * 0.4) * (0.6 + random() * 0.8));
    other += chance(0.3) ? 1 : 0;
  }
  if (sinceRelease === 17) continue; // A missed day: the next day gets both days.
  const date = new Date(day).toISOString().slice(0, 10);
  snapshots.push(`INSERT INTO download_snapshot (day, release_tag, asset_name, download_count, published_at, taken_at) VALUES ('${date}', 'v1.0.0', 'BananaShot-win-Setup.exe', ${setup}, '${new Date(releaseDay).toISOString()}', ${day + 23 * HOUR});`);
  snapshots.push(`INSERT INTO download_snapshot (day, release_tag, asset_name, download_count, published_at, taken_at) VALUES ('${date}', 'v1.0.0', 'BananaShot-1.0.0-full.nupkg', ${other}, '${new Date(releaseDay).toISOString()}', ${day + 23 * HOUR});`);
}
// B-90: the app updates of a newer release, and the installer downloads for each hour (one hour with a burst).
for (let day = today - 6 * DAY; day <= today; day += DAY) {
  const date = new Date(day).toISOString().slice(0, 10);
  const updates = 6 * (7 - (today - day) / DAY);
  snapshots.push(`INSERT INTO download_snapshot (day, release_tag, asset_name, download_count, published_at, taken_at) VALUES ('${date}', 'v1.1.0', 'BananaShot-win-Update.exe', ${updates}, '${new Date(today - 6 * DAY).toISOString()}', ${day + 23 * HOUR});`);
}
for (const [hour, name, downloads] of [[today - 2 * DAY + 14 * HOUR, 'BananaShot-win-Setup.exe', 11], [today - 5 * DAY + 9 * HOUR, 'BananaShot-win-Update.exe', 4],
  [today - 5 * DAY + 9 * HOUR, 'BananaShot-win-Setup.exe', 1], [today - 4 * DAY + 18 * HOUR, 'BananaShot-win-Setup.exe', 2]]) {
  snapshots.push(`INSERT INTO download_hour (hour, release_tag, asset_name, downloads) VALUES (${hour}, 'v1.1.0', '${name}', ${downloads});`);
}
snapshots.push(`INSERT INTO job_status (name, ran_at, ok, message) VALUES ('download_snapshot', ${Date.now() - 20 * 60000}, 1, '2 release files');`);
writeFileSync(join(dir, 'cockpit.sql'), snapshots.join('\n'));
run('bananashot-cockpit', join(dir, 'cockpit.sql'));

console.log(`Seeded ${id} sessions, the site page views, 34 reports, and the download snapshots.`);
