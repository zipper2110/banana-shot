/*
 * The cockpit page (B-41). Loads /api/summary and draws each section.
 * A failed source shows its error in its own cards; the other sections still work.
 */
(function () {
  'use strict';

  const { format, shortDate } = window.Charts;
  const STORE_KEY = 'cockpit.view';

  const TABS = {
    projects: 'Projects', points: 'Points', colors: 'Colors', crop_rotate: 'Crop and rotate',
    scoring: 'Scoring', stats: 'Statistics', export: 'Export', thumbnail: 'Thumbnail',
  };
  const ACTIONS = {
    project_created: 'Project created', project_opened: 'Project opened', point_added: 'Point added',
    point_deleted: 'Point deleted', point_favorited: 'Point favorited', comment_added: 'Comment added',
    score_recorded: 'Score recorded', color_changed: 'Colors changed', crop_rotate_changed: 'Crop or rotation changed',
    help_opened: 'Help opened',
  };
  const FAILS = {
    export_fail_source_missing: 'Source video missing', export_fail_output_write: 'Cannot write the output file',
    export_fail_process_start: 'FFmpeg did not start', export_fail_ffmpeg_exit: 'FFmpeg stopped with an error',
    export_fail_other: 'Other',
  };
  const EXPORT_ERRORS = {
    export_err_disk: 'Disk full', export_err_permission: 'No permission', export_err_memory: 'Not enough memory',
    export_err_bad_video: 'Source video not readable', export_err_encoder: 'Encoder error',
    export_err_access_lost: 'File or disk not available', export_err_stopped: 'Stopped by the system or another app',
    export_err_blocked: 'Blocked by system security', export_err_other: 'Not known',
  };
  const OPTIONS = {
    export_opt_scoreboard: 'Scoreboard', export_opt_comments: 'Comments', export_opt_stats_card: 'Statistics card',
    export_opt_favorites_only: 'Favorites only', export_opt_idle_trim: 'Idle trim',
  };
  const RESOLUTIONS = {
    export_res_720: '720p', export_res_1080: '1080p', export_res_1440: '1440p', export_res_2160: '2160p (4K)', export_res_other: 'Other',
  };
  // A196: the detection runs.
  const DETECT_FAILS = {
    detect_fail_no_message: 'No message (the watchdog stopped it)', detect_fail_script: 'Error of the detection script',
    detect_fail_other: 'Other',
  };
  const DETECT_LENGTHS = {
    detect_len_lt15m: 'Under 15 min', detect_len_15_45m: '15–45 min', detect_len_45_90m: '45–90 min',
    detect_len_90_150m: '90–150 min', detect_len_150mp: '150 min or more',
  };
  const TOPICS = { problem: ['Problem', 2], idea: ['Idea', 1], question: ['Question', 3], other: ['Other', 4] };
  const ENCODERS = { software: 'CPU', nvenc: 'NVIDIA', amf: 'AMD', qsv: 'Intel', videotoolbox: 'Apple' };

  const DAY = 86400000;

  let view = loadView();
  /** The last day of the period as `YYYY-MM-DD`, or null for today. The page always opens on today. */
  let lastDay = null;
  let latest = null;
  let topicFilter = '';
  let reportLimit = 10;

  // ---------- Small helpers ----------

  function $(id) { return document.getElementById(id); }

  /** The origin has no user name or password, also when the address bar has them. fetch refuses such URLs. */
  function api(path) { return new URL(path, window.location.origin).href; }

  function h(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined && text !== null) node.textContent = text;
    return node;
  }

  function loadView() {
    try {
      const saved = JSON.parse(localStorage.getItem(STORE_KEY) || '{}');
      const groups = saved.groups && typeof saved.groups === 'object' ? saved.groups : {};
      return {
        days: [1, 7, 30, 90].includes(saved.days) ? saved.days : 30, dev: saved.dev === true,
        shortSessions: saved.shortSessions === true, longSessions: saved.longSessions === true, longHours: saved.longHours === true, groups,
      };
    } catch {
      return { days: 30, dev: false, shortSessions: false, longSessions: false, longHours: false, groups: {} };
    }
  }

  function saveView() {
    try { localStorage.setItem(STORE_KEY, JSON.stringify(view)); } catch { /* The view is a convenience only. */ }
  }

  function isoDate(time) { return new Date(time).toISOString().slice(0, 10); }

  function todayUtc() { return isoDate(Date.now()); }

  /** Sets the last day of the period. A day from today on means today. */
  function setLastDay(date) {
    lastDay = date && date < todayUtc() ? date : null;
    syncControls();
    load();
  }

  function stepPeriod(direction) {
    const current = Date.parse(`${lastDay || todayUtc()}T00:00:00Z`);
    setLastDay(isoDate(current + direction * view.days * DAY));
  }

  function percent(part, whole, digits = 0) {
    if (!whole) return '–';
    return `${(100 * part / whole).toFixed(digits)}%`;
  }

  function dateTime(time) {
    return new Date(time).toLocaleString('en-GB', { dateStyle: 'medium', timeStyle: 'short' });
  }

  function plural(count, one, many) {
    return `${format(count)} ${count === 1 ? one : many}`;
  }

  function ago(time) {
    const minutes = Math.round((Date.now() - time) / 60000);
    if (minutes < 1) return 'just now';
    if (minutes < 60) return `${minutes} min ago`;
    const hours = Math.round(minutes / 60);
    if (hours < 48) return `${hours} h ago`;
    return `${Math.round(hours / 24)} days ago`;
  }

  function monthName(date) { return new Date(`${date}T00:00:00Z`).toLocaleDateString('en-GB', { month: 'short', timeZone: 'UTC' }); }
  function monthTitle(date) { return new Date(`${date}T00:00:00Z`).toLocaleDateString('en-GB', { month: 'long', year: 'numeric', timeZone: 'UTC' }); }
  function weekTitle(date) { return `Week of ${shortDate(date)}`; }

  function sourceError(container, error) {
    const box = h('div', 'source-error');
    box.append(h('span', 'icon', '!'), h('span', '', error));
    container.replaceChildren(box);
  }

  function empty(container, text) {
    container.replaceChildren(h('div', 'empty', text || 'No data in this period.'));
  }

  /** Each target gets the error of the source, so that a failed source is visible where its numbers would be. */
  function failAll(ids, error) {
    for (const id of ids) sourceError($(id), error);
  }

  function ranked(container, rows, options = {}) {
    const visible = rows.filter(row => row.value > 0 || options.keepZero);
    if (!visible.length) return empty(container, options.emptyText);
    const max = options.max || Math.max(...visible.map(row => row.value));
    const list = h('div', 'ranked');
    for (const row of visible) {
      const item = h('div', 'ranked-row');
      const name = h('span', 'name', row.name);
      name.title = row.name;
      const bar = h('div', 'bar');
      const fill = h('span', row.cls || options.cls || '');
      fill.style.width = `${max ? Math.max(1, 100 * row.value / max) : 0}%`;
      bar.appendChild(fill);
      item.append(name, h('span', 'val', row.label ?? format(row.value)), bar);
      list.appendChild(item);
    }
    container.replaceChildren(list);
  }

  function table(container, headers, rows) {
    if (!rows.length) return empty(container);
    const wrap = h('div', 'table-wrap');
    const tableNode = h('table');
    const head = h('tr');
    for (const header of headers) head.appendChild(h('th', '', header));
    tableNode.appendChild(h('thead')).appendChild(head);
    const body = h('tbody');
    for (const row of rows) {
      const line = h('tr');
      for (const cell of row) {
        const td = h('td', cell && cell.bad ? 'bad' : '', cell && typeof cell === 'object' ? cell.text : cell);
        line.appendChild(td);
      }
      body.appendChild(line);
    }
    tableNode.appendChild(body);
    wrap.appendChild(tableNode);
    container.replaceChildren(wrap);
  }

  // ---------- Loading ----------

  async function load() {
    // Only the first load has a text: later the old numbers stay until the new ones come.
    if (!latest) $('updated').textContent = 'Loading…';
    try {
      const response = await fetch(api(`/api/summary?days=${view.days}${lastDay ? `&end=${lastDay}` : ''}${view.dev ? '&dev=1' : ''}`), { cache: 'no-store' });
      if (!response.ok) throw new Error(`The server returned ${response.status}.`);
      latest = await response.json();
      render(latest);
      // The small lines of the tiles come in the next frame. After that, the scroll works as usual.
      requestAnimationFrame(() => requestAnimationFrame(endFirstLoad));
    } catch (error) {
      endFirstLoad();
      // No numbers: the empty tiles must not look like a load that continues.
      if (!latest) $('kpis').replaceChildren();
      $('updated').hidden = false;
      $('updated').textContent = `Could not load the numbers: ${error.message}`;
    }
  }

  /** The styles of the first load (cockpit.css) stop. */
  function endFirstLoad() { document.documentElement.classList.remove('first-load'); }

  function syncControls() {
    for (const button of document.querySelectorAll('[data-days]')) {
      button.setAttribute('aria-pressed', String(Number(button.dataset.days) === view.days));
    }
    for (const button of document.querySelectorAll('[data-topic]')) {
      button.setAttribute('aria-pressed', String(button.dataset.topic === topicFilter));
    }
    $('dev').checked = view.dev;
    $('short-sessions').checked = view.shortSessions;
    $('long-sessions').checked = view.longSessions;
    $('long-hours').checked = view.longHours;
    const today = todayUtc();
    $('last-day').max = today;
    $('last-day').value = lastDay || today;
    $('later').disabled = !lastDay;
    $('to-today').hidden = !lastDay;
  }

  // ---------- Rendering ----------

  function render(data) {
    window.Charts.hideTooltip();
    // The controls name the period, and the footer names the time of the numbers.
    $('updated').hidden = true;
    // With one day, the cards show numbers (charts.js) and their titles have no "per day".
    document.body.classList.toggle('one-day-period', data.period.days === 1);
    renderAlerts(data);
    renderKpis(data);
    renderUsers(data);
    renderDownloads(data);
    renderSite(data);
    renderUsage(data);
    renderFeatures(data);
    renderExports(data);
    renderDetection(data);
    renderAccuracy(data);
    renderDetectSteps(data);
    renderErrors(data);
    renderFeedback(data);
    renderSources(data);
  }

  function renderAlerts(data) {
    const alerts = [];
    const add = (level, icon, title, text) => alerts.push({ level, icon, title, text });
    const notConfigured = section => !section.ok && section.error.startsWith('Not configured');

    for (const [name, section] of [['Downloads', data.downloads], ['App usage', data.app], ['User base', data.users], ['Feedback', data.feedback], ['Site', data.site], ['Workers', data.workers]]) {
      if (section.ok) continue;
      if (notConfigured(section)) {
        const same = alerts.find(alert => alert.text === section.error);
        if (same) same.title = `${same.title.slice(0, -1)} and ${name}:`;
        else add('info', 'i', `${name}:`, section.error);
      }
      else add('critical', '!', `${name} failed to load:`, section.error);
    }

    if (data.downloads.ok) {
      const snapshot = data.downloads.data.lastSnapshot;
      if (!snapshot) add('warning', '!', 'No download snapshot yet.', 'The hourly cron writes the first one. Or use "Take a download snapshot now" at the bottom.');
      else if (!snapshot.ok) add('critical', '!', 'The last download snapshot failed:', `${snapshot.message} (${ago(snapshot.ranAt)}).`);
      else if (Date.now() - snapshot.ranAt > 3 * 3600000) add('warning', '!', 'The download snapshot is old:', `the last one ran ${ago(snapshot.ranAt)}. Check the cron of the cockpit Worker.`);
    }

    if (data.users.ok) {
      const run = data.users.data.lastRun;
      if (run && !run.ok) add('critical', '!', 'The last copy of the daily session totals failed:', `${run.message} (${ago(run.ranAt)}). The all-time numbers can miss days after 90 days.`);
    }

    if (data.app.ok) {
      const totals = data.app.data.totals;
      if (totals.sessions >= 10) {
        const crashFree = 1 - totals.unclean_exits / totals.sessions;
        if (crashFree < 0.95) add('critical', '!', `Crash-free sessions are ${(crashFree * 100).toFixed(1)}%.`, 'See "Errors" and the versions table.');
        else if (crashFree < 0.98) add('warning', '!', `Crash-free sessions are ${(crashFree * 100).toFixed(1)}%.`, 'See "Errors".');
      }
      if (totals.uncaught_errors > 0) add('warning', '!', plural(totals.uncaught_errors, 'uncaught error', 'uncaught errors'), 'in this period. See "Errors".');
      if (totals.exports_started >= 5 && totals.exports_failed / totals.exports_started > 0.1) {
        add('warning', '!', `${percent(totals.exports_failed, totals.exports_started)} of the exports failed.`, 'See "Exports" for the reasons and the encoders.');
      }
    }

    if (data.feedback.ok) {
      const feedback = data.feedback.data;
      if (feedback.undelivered > 0) add('critical', '!', `${plural(feedback.undelivered, 'feedback report', 'feedback reports')} did not reach Telegram.`, 'Read them in "Latest reports".');
      if (feedback.byTopic.problem > 0) add('info', 'i', plural(feedback.byTopic.problem, 'problem report', 'problem reports'), 'in this period.');
    }

    if (data.workers.ok) {
      const errors = data.workers.data.scripts.reduce((sum, script) => sum + script.errors, 0);
      if (errors > 0) add('warning', '!', plural(errors, 'Worker exception', 'Worker exceptions'), 'in this period. See "Errors" → Workers.');
    }

    // No alert: the page shows no box (the author, 2026-12-24).
    const order = { critical: 0, warning: 1, info: 2 };
    alerts.sort((a, b) => order[a.level] - order[b.level]);
    $('alerts').replaceChildren(...alerts.map(alert => {
      const box = h('div', `alert ${alert.level}`);
      const icon = h('span', 'icon', alert.icon);
      icon.setAttribute('aria-label', alert.level);
      const text = h('div');
      text.append(h('b', '', alert.title), document.createTextNode(alert.text ? ` ${alert.text}` : ''));
      box.append(icon, text);
      return box;
    }));
  }

  function kpiTile(label, value, previous, spark, options = {}) {
    const tile = h('div', 'kpi');
    tile.appendChild(h('div', 'label', label));
    if (value === null || value === undefined) {
      tile.appendChild(h('div', 'value na', options.naText || 'No data'));
      tile.appendChild(h('div', 'delta', options.naHint || ''));
      return tile;
    }
    tile.appendChild(h('div', 'value', options.formatValue ? options.formatValue(value) : format(value)));
    const delta = h('div', 'delta');
    if (previous !== null && previous !== undefined) {
      const diff = value - previous;
      if (options.points) {
        delta.textContent = `${diff >= 0 ? '+' : ''}${(diff * 100).toFixed(1)} pts vs before`;
      } else if (previous === 0) {
        delta.textContent = value === 0 ? 'No change' : `+${format(value)} (none before)`;
      } else {
        delta.textContent = `${diff >= 0 ? '+' : ''}${Math.round(100 * diff / previous)}% vs before (${format(previous)})`;
      }
      const tiny = options.points ? Math.abs(diff) < 0.0005 : diff === 0;
      if (options.points && tiny) delta.textContent = 'No change vs before';
      if (!tiny) delta.classList.add(diff > 0 ? 'up' : 'down');
    } else {
      delta.textContent = options.hint || '';
    }
    tile.appendChild(delta);
    if (options.note) tile.appendChild(h('div', 'note', options.note));
    // One day has one point: no line to show.
    if (spark && spark.length > 1) {
      const box = h('div', 'spark');
      tile.appendChild(box);
      requestAnimationFrame(() => window.Charts.spark(box, spark, options.color || 1));
    }
    return tile;
  }

  function renderKpis(data) {
    const tiles = [];
    const site = data.site.ok ? data.site.data : null;
    tiles.push(kpiTile('Site visits', site ? site.totals.visits : null, site && site.prevTotals ? site.prevTotals.visits : null,
      site ? site.daily.map(day => day.visits) : null, { naText: 'Not available', naHint: 'See the note above.' }));

    const downloads = data.downloads.ok ? data.downloads.data : null;
    tiles.push(kpiTile('Setup downloads', downloads && downloads.trackingSince ? downloads.total.setup : null,
      downloads ? downloads.total.prevSetup : null, downloads ? downloads.daily.map(day => day.setup) : null,
      { naText: 'No history yet', naHint: 'Starts with the first snapshot.', color: 2,
        note: downloads && downloads.total.update ? `and ${format(downloads.total.update)} app updates` : '' }));

    const app = data.app.ok ? data.app.data : null;
    tiles.push(kpiTile('New installs', app ? app.totals.first_sessions : null, app ? app.prevTotals.first_sessions : null,
      app ? app.daily.map(day => day.first_sessions) : null, { color: 3 }));
    tiles.push(kpiTile('Sessions', app ? app.totals.sessions : null, app ? app.prevTotals.sessions : null,
      app ? app.daily.map(day => day.sessions) : null));

    // The detection runs of all sessions: the started runs, with the finished and the failed runs below.
    tiles.push(kpiTile('Detection runs', app ? app.totals.detects_started : null, app ? app.prevTotals.detects_started : null,
      app ? app.daily.map(day => day.detects_started) : null,
      { color: 5, note: app ? `${format(app.totals.detects_completed)} finished, ${format(app.totals.detects_failed)} failed` : '' }));

    const crashFree = totals => totals.sessions ? 1 - totals.unclean_exits / totals.sessions : null;
    tiles.push(kpiTile('Crash-free sessions', app ? crashFree(app.totals) : null, app ? crashFree(app.prevTotals) : null, null,
      { points: true, formatValue: value => `${(value * 100).toFixed(1)}%`, naText: 'No sessions', hint: '' }));

    const feedback = data.feedback.ok ? data.feedback.data : null;
    tiles.push(kpiTile('Feedback reports', feedback ? feedback.total : null, feedback ? feedback.prevTotal : null,
      feedback ? feedback.daily.map(day => day.problem + day.idea + day.question + day.other) : null, { color: 4 }));
    $('kpis').replaceChildren(...tiles);
  }

  /**
   * The user base. The statistics have no install ID: the first sessions give the installs, and the marks of the first
   * use in a week or a month give the users (since version 2.1.0). The other session numbers give sessions, not users.
   */
  function renderUsers(data) {
    if (!data.users.ok) return failAll(['users-stats', 'users-weekly', 'users-monthly', 'users-regularity'], data.users.error);
    const users = data.users.data;
    const total = users.total;
    $('users-note').textContent = users.since
      ? `From ${shortDate(users.since)} to the end of the period. One install is one first start of the app on a computer.`
      : 'No session yet.';
    const stats = h('div', 'stats');
    const stat = (label, value, cls) => {
      const item = h('div', `stat ${cls || ''}`);
      item.append(h('div', 'label', label), h('div', 'value', format(value)));
      return item;
    };
    stats.append(stat('Installs', total.session_n_1, 'main'), stat('Sessions', total.sessions, 'main'));
    $('users-stats').replaceChildren(stats);

    const series = [{ key: 'users', label: 'Users', color: 3 }];
    const nullLabel = users.usersSince ? 'Not counted yet' : 'No user count yet: it starts with version 2.1.0';
    window.Charts.columns($('users-weekly'), { data: users.weekly, series, nullLabel, formatTitle: weekTitle, label: 'Users per week' });
    window.Charts.columns($('users-monthly'), { data: users.monthly, series, nullLabel, formatTitle: monthTitle, formatX: monthName, label: 'Users per month' });
    const latest = (list, name) => list[list.length - 1].users === null ? '' : `${name}: ${plural(list[list.length - 1].users, 'user', 'users')}. `;
    const rule = 'A user is an install with 1 minute of active time.';
    const start = users.usersSince ? ` Counted since ${shortDate(users.usersSince)}.` : '';
    $('users-weekly-note').textContent = `${latest(users.weekly, 'Last week shown')}${rule} Monday to Sunday (UTC).${start}`;
    $('users-monthly-note').textContent = `${latest(users.monthly, 'Last month shown')}${rule} Calendar months (UTC).${start}`;
    renderRegularity(users);
  }

  /** B-103: the four groups of the days with use. The names and the day ranges are the decision of the user. */
  const REGULARITY_SERIES = [
    { key: 'randoms', label: 'Randoms', color: 5, days: '1 day' },
    { key: 'occasionals', label: 'Occasionals', color: 4, days: '2-3 days' },
    { key: 'regulars', label: 'Regulars', color: 1, days: '4-7 days' },
    { key: 'ultras', label: 'Ultras', color: 3, days: '8+ days' },
  ];

  /**
   * One stacked column for each month. A month that goes on is not complete: its users can still move to a higher group.
   * The note gives the count and the share of each group for the last month with numbers.
   */
  function renderRegularity(users) {
    const thisMonth = new Date().toISOString().slice(0, 7);
    const open = item => !item.complete || item.date.slice(0, 7) === thisMonth;
    const series = REGULARITY_SERIES.map(({ key, label, color }) => ({ key, label, color }));
    const title = date => {
      const item = users.regularity.find(month => month.date === date);
      return `${monthTitle(date)}${item && open(item) ? ' (not complete)' : ''}`;
    };
    const nullLabel = users.usersSince ? 'Not counted yet' : 'No count yet: it starts with version 2.1.0';
    window.Charts.columns($('users-regularity'), {
      data: users.regularity, series, nullLabel, share: true, formatTitle: title, formatX: monthName, label: 'Users per month by days with use',
    });
    $('users-regularity-help').textContent = `Days with use in a calendar month (UTC): ${REGULARITY_SERIES.map(s => `${s.label} ${s.days}`).join(', ')}. `
      + 'A day counts with 1 minute of active time.';
    const last = [...users.regularity].reverse().find(item => item.randoms !== null);
    if (!last) {
      $('users-regularity-note').textContent = users.usersSince ? '' : 'The numbers start with version 2.1.0.';
      return;
    }
    const sum = REGULARITY_SERIES.reduce((all, s) => all + last[s.key], 0);
    const parts = REGULARITY_SERIES.map(s => `${s.label} ${format(last[s.key])} (${percent(last[s.key], sum)})`).join(', ');
    const state = open(last) ? ' (not complete: the groups can still grow)' : '';
    $('users-regularity-note').textContent = `${monthTitle(last.date)}${state}: ${parts}. Counted since ${shortDate(users.usersSince)}.`;
  }

  function renderDownloads(data) {
    if (!data.downloads.ok) return failAll(['downloads-daily', 'downloads-weekly', 'busy-hours', 'releases'], data.downloads.error);
    const downloads = data.downloads.data;
    $('downloads-note').textContent = downloads.trackingSince
      ? `History since ${shortDate(downloads.trackingSince)}. The first snapshot day is the base line.`
      : 'The history starts with the first snapshot.';
    const series = [{ key: 'setup', label: 'Setup', color: 2 }, { key: 'update', label: 'App update', color: 4 }];
    window.Charts.columns($('downloads-daily'), { data: downloads.daily, series, nullLabel: 'No snapshot yet', gapLabel: 'No snapshot on this day: the next day has its downloads', label: 'Installer downloads per day' });
    window.Charts.columns($('downloads-weekly'), { data: downloads.weekly, series, nullLabel: 'No snapshot yet', formatTitle: weekTitle, label: 'Installer downloads per week' });
    table($('busy-hours'), ['Hour', 'Setup downloads', 'App updates'], downloads.busyHours.map(item => [
      new Date(item.hour).toLocaleString('en-GB', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }), format(item.setup), format(item.update),
    ]));
    if (!downloads.busyHours.length) empty($('busy-hours'), 'No hour with 4 or more installer downloads.');
    table($('releases'), ['Release', 'Published', 'Setup downloads', 'App updates', 'Other files'], downloads.releases.map(release => [
      release.tag, release.publishedAt ? release.publishedAt.slice(0, 10) : 'not published', format(release.setup), format(release.update), format(release.other),
    ]));
    if (!downloads.releases.length) empty($('releases'), 'No app release on GitHub yet.');
  }

  const COUNTRY_NAMES = (() => {
    try { return new Intl.DisplayNames(['en'], { type: 'region' }); } catch { return null; }
  })();
  const DEVICE_NAMES = { desktop: 'Computer', mobile: 'Phone', tablet: 'Tablet' };

  function countryName(code) {
    if (code === 'XX') return 'Unknown';
    if (code === 'T1') return 'Tor network';
    try { return (COUNTRY_NAMES && COUNTRY_NAMES.of(code)) || code; } catch { return code; }
  }

  function renderSite(data) {
    $('site-grid').hidden = !data.site.ok;
    $('bots-grid').hidden = !data.site.ok;
    if (!data.site.ok) {
      $('site-note').textContent = 'Own counter of the site.';
      return sourceError($('site-daily'), data.site.error);
    }
    const site = data.site.data;
    $('site-note').textContent = site.countingSince
      ? `Own counter of the site, exact. Counting since ${shortDate(site.countingSince)}.`
      : 'Own counter of the site, exact. No page view yet.';
    window.Charts.lines($('site-daily'), {
      data: site.daily, area: false, label: 'Visits and page views per day',
      series: [{ key: 'visits', label: 'Visits', color: 1 }, { key: 'pageViews', label: 'Page views', color: 2 }],
    });
    const toRows = (list, name = item => item.name) => list.map(item => ({ name: name(item.name), value: item.visits, label: plural(item.visits, 'visit', 'visits') }));
    ranked($('site-pages'), site.pages.map(item => ({ name: item.name, value: item.pageViews, label: plural(item.pageViews, 'view', 'views') })));
    ranked($('site-referrers'), toRows(site.referrers, name => name || '(direct)'));
    ranked($('site-countries'), toRows(site.countries, countryName));
    ranked($('site-devices'), toRows(site.devices, name => DEVICE_NAMES[name] || name));

    const bots = site.bots;
    $('bots-note').textContent = 'Page requests of bots and other programs. They are not in the visits and the page views. '
      + (bots.countingSince ? `${plural(bots.total, 'request', 'requests')} in the period. Counting since ${shortDate(bots.countingSince)}.` : 'No bot request yet.');
    const toRequests = list => list.map(item => ({ name: item.name, value: item.requests, label: plural(item.requests, 'request', 'requests') }));
    ranked($('bots'), toRequests(bots.byBot));
    ranked($('bot-pages'), toRequests(bots.pages));
  }

  const ATTRIBUTE_IDS = ['attr-sport', 'attr-theme', 'attr-accent'];
  const ATTRIBUTE_NAMES = {
    sport: { tennis: 'Tennis', padel: 'Padel', beach_tennis: 'Beach tennis', table_tennis: 'Table tennis' },
    theme: { dark: 'Dark', mid: 'Mid', light: 'Light' },
    accent: { default: 'Default', custom: 'Custom' },
  };
  const LANGUAGE_IDS = ['lang-os', 'lang-app', 'lang-os-of-english', 'lang-os-weekly', 'lang-app-weekly'];
  const LANGUAGE_NAMES = (() => { try { return new Intl.DisplayNames(['en'], { type: 'language' }); } catch { return null; } })();

  function languageName(code) {
    if (code === 'other') return 'Other';
    if (code === 'unknown') return 'Unknown';
    try { return (LANGUAGE_NAMES && LANGUAGE_NAMES.of(code)) || code; } catch { return code; }
  }

  /** B-11 E2: the language groups. The Worker sends only groups with at least 5 sessions. */
  function renderLanguages(app) {
    const languages = app.languages;
    const groupRows = groups => {
      const total = groups.reduce((sum, group) => sum + group.sessions, 0);
      return groups.map(group => ({ name: languageName(group.value), value: group.sessions, label: `${format(group.sessions)} · ${percent(group.sessions, total)}` }));
    };
    const emptyText = 'No language group with 5 or more sessions in this period.';
    ranked($('lang-os'), groupRows(languages.os), { emptyText });
    ranked($('lang-app'), groupRows(languages.app), { emptyText });
    ranked($('lang-os-of-english'), groupRows(languages.osOfEnglish), { emptyText });
    weeklyLanguages($('lang-os-weekly'), languages.os, languages.weeklyOs);
    weeklyLanguages($('lang-app-weekly'), languages.app, languages.weeklyApp);
  }

  /** Stacked columns: the 3 largest languages of the period, then "Other" (all other shown groups) and "Unknown". */
  function weeklyLanguages(container, periodGroups, weeklyGroups) {
    const top = periodGroups.map(group => group.value).filter(value => value !== 'other' && value !== 'unknown').slice(0, 3);
    const series = [
      ...top.map((value, index) => ({ key: value, label: languageName(value), color: index + 1 })),
      { key: 'other', label: 'Other', color: 4 },
      { key: 'unknown', label: 'Unknown', color: 5 },
    ];
    const data = weeklyGroups.map(week => {
      const item = { date: week.date, other: 0, unknown: 0 };
      for (const value of top) item[value] = 0;
      for (const group of week.groups) {
        const key = top.includes(group.value) || group.value === 'unknown' ? group.value : 'other';
        item[key] += group.sessions;
      }
      return item;
    });
    window.Charts.columns(container, { data, series, formatTitle: weekTitle, label: 'Sessions per week and language' });
  }

  /** B-44: the session attributes. Only the extended sessions of schema 3 and later have them. */
  function renderAttributes(app) {
    const total = app.sessionShape.attribute_sessions || 0;
    $('attributes-note').textContent = total
      ? `Settings and sports: ${format(total)} extended sessions of app versions that send them.`
      : '';
    for (const id of ATTRIBUTE_IDS) {
      const key = id.slice('attr-'.length);
      const names = ATTRIBUTE_NAMES[key];
      const rows = app.attributes.filter(row => row.key === key).map(row => {
        const name = key === 'sport' ? sportsName(row.value, names) : names[row.value] || row.value;
        return { name, value: row.sessions, label: `${format(row.sessions)} · ${percent(row.sessions, total)}` };
      });
      ranked($(id), rows, { max: total, emptyText: 'No sessions with this data in this period.' });
    }
  }

  /** A sport value is a JSON array, for example ["padel","tennis"]. An empty array is a session without a project. */
  function sportsName(value, names) {
    let sports;
    try { sports = JSON.parse(value); } catch { return value; }
    if (!Array.isArray(sports)) return value;
    return sports.length ? sports.map(sport => names[sport] || sport).join(' + ') : 'No project';
  }

  const SESSION_SERIES = [{ key: 'first_sessions', label: 'First sessions', color: 3 }, { key: 'returning', label: 'Returning sessions', color: 1 }];

  function withReturning(rows) { return rows.map(row => ({ ...row, returning: row.sessions - row.first_sessions })); }

  /** The number of complete weeks: the trend uses only these weeks. */
  function completeWeeks(data) {
    const complete = Math.min(data.period.end, data.generatedAt);
    return data.app.data.weekly.filter(week => Date.parse(week.date) + 7 * DAY <= complete).length;
  }

  /** The sessions with less than 1 minute or more than 4 hours of active time count only when their checkbox is on. */
  function renderWeeklySessions(data) {
    if (!data.app.ok) return;
    const shortOut = view.shortSessions ? 0 : 1, longOut = view.longSessions ? 0 : 1;
    const weekly = data.app.data.weekly.map(week => ({
      ...week,
      sessions: week.sessions - shortOut * week.short_sessions - longOut * week.long_sessions,
      first_sessions: week.first_sessions - shortOut * week.short_first_sessions - longOut * week.long_first_sessions,
    }));
    window.Charts.columns($('usage-weekly'), {
      data: withReturning(weekly), series: SESSION_SERIES, trendEnd: completeWeeks(data), formatTitle: weekTitle, label: 'Sessions per week',
    });
  }

  /** The time of the sessions with more than 4 hours of active time counts only when the checkbox of the chart is on. */
  function renderWeeklyHours(data) {
    if (!data.app.ok) return;
    window.Charts.columns($('usage-hours-weekly'), {
      data: data.app.data.weekly.map(week => ({ date: week.date, hours: (week.active_s - (view.longHours ? 0 : week.long_active_s)) / 3600 })),
      series: [{ key: 'hours', label: 'Active hours', color: 1 }], trendEnd: completeWeeks(data), formatTitle: weekTitle, label: 'Active hours per week',
    });
  }

  function renderUsage(data) {
    const ids = ['usage-daily', 'usage-weekly', 'usage-hours-weekly', 'usage-length', 'usage-number', 'usage-os', 'versions', ...ATTRIBUTE_IDS, ...LANGUAGE_IDS];
    if (!data.app.ok) return failAll(ids, data.app.error);
    const app = data.app.data;
    window.Charts.columns($('usage-daily'), { data: withReturning(app.daily), series: SESSION_SERIES, label: 'Sessions per day' });
    renderWeeklySessions(data);
    renderWeeklyHours(data);

    const shape = app.sessionShape;
    const total = shape.sessions || 0;
    $('active-note').textContent = total ? `Average ${format(shape.avg_active_min)} min. Total ${format(app.totals.active_s / 3600)} active hours.` : '';
    const share = value => ({ value: value || 0, label: `${format(value || 0)} · ${percent(value || 0, total)}` });
    ranked($('usage-length'), [
      { name: 'Under 1 min', ...share(shape.active_under_1_min) },
      { name: '1 to 10 min', ...share(shape.active_1_to_10_min) },
      { name: '10 to 60 min', ...share(shape.active_10_to_60_min) },
      { name: 'Over 60 min', ...share(shape.active_over_60_min) },
    ], { keepZero: true, max: total });
    ranked($('usage-number'), [
      { name: '1st session', ...share(shape.session_n_1), cls: 'c3' },
      { name: '2nd to 5th', ...share(shape.session_n_2_5) },
      { name: '6th to 20th', ...share(shape.session_n_6_20) },
      { name: '21st or later', ...share(shape.session_n_21p) },
    ], { keepZero: true, max: total });

    const os = h('div');
    const osList = h('div');
    const levels = h('div');
    os.append(osList, h('h3', '', 'Statistics level'), levels);
    os.children[1].className = 'hint';
    os.children[1].style.margin = '14px 0 8px';
    ranked(osList, app.osFamilies.map(item => ({ name: item.name, value: item.sessions, label: `${format(item.sessions)} · ${percent(item.sessions, total)}` })), { max: total });
    ranked(levels, [
      { name: 'Extended', value: shape.extended_sessions || 0, label: `${format(shape.extended_sessions || 0)} · ${percent(shape.extended_sessions || 0, total)}` },
      { name: 'Essential only', value: total - (shape.extended_sessions || 0), label: `${format(total - (shape.extended_sessions || 0))} · ${percent(total - (shape.extended_sessions || 0), total)}`, cls: 'c2' },
    ], { keepZero: true, max: total });
    $('usage-os').replaceChildren(os);
    renderAttributes(app);
    renderLanguages(app);

    table($('versions'), ['Version', 'Sessions', 'First sessions', 'Crashes', 'Crash-free', 'Uncaught errors', 'Last seen'], app.versions.map(row => {
      const crashFree = row.sessions ? 1 - row.unclean_exits / row.sessions : 1;
      return [
        row.version, format(row.sessions), format(row.first_sessions), format(row.unclean_exits),
        { text: `${(crashFree * 100).toFixed(1)}%`, bad: crashFree < 0.98 && row.sessions >= 10 },
        { text: format(row.uncaught_errors), bad: row.uncaught_errors > 0 },
        ago(row.last_seen),
      ];
    }));
  }

  function counterMap(app) {
    return new Map(app.counters.map(row => [row.key, row]));
  }

  function renderFeatures(data) {
    if (!data.app.ok) return failAll(['tabs', 'actions'], data.app.error);
    const app = data.app.data;
    const extended = app.sessionShape.extended_sessions || 0;
    const counters = counterMap(app);
    if (!extended) {
      empty($('tabs'), 'No extended sessions in this period.');
      return empty($('actions'), 'No extended sessions in this period.');
    }
    const minutes = seconds => seconds >= 3600 ? `${format(seconds / 3600)} h` : `${format(seconds / 60)} min`;
    ranked($('tabs'), Object.entries(TABS).map(([key, name]) => {
      const row = counters.get(`tab_${key}`);
      const time = counters.get(`tab_s_${key}`);
      const sessions = row ? row.sessions : 0;
      return { name, value: sessions, label: `${percent(sessions, extended)} · ${minutes(time ? time.total : 0)}` };
    }).sort((a, b) => b.value - a.value), { keepZero: true, max: extended });
    ranked($('actions'), Object.entries(ACTIONS).map(([key, name]) => {
      const row = counters.get(key);
      const sessions = row ? row.sessions : 0;
      return { name, value: sessions, label: `${percent(sessions, extended)} · ${format(row ? row.total : 0)}×` };
    }).sort((a, b) => b.value - a.value), { keepZero: true, max: extended, cls: 'c3' });
  }

  function renderExports(data) {
    const ids = ['exports-daily', 'encoders', 'export-fails', 'export-options', 'export-res'];
    if (!data.app.ok) return failAll(ids, data.app.error);
    const app = data.app.data;
    const counters = counterMap(app);
    window.Charts.columns($('exports-daily'), {
      data: app.daily.map(row => ({ ...row, other: Math.max(0, row.exports_started - row.exports_completed - row.exports_failed) })),
      series: [
        { key: 'exports_completed', label: 'Completed', color: 3 },
        { key: 'exports_failed', label: 'Failed', color: 2 },
        { key: 'other', label: 'Cancelled or open', color: 4 },
      ],
      label: 'Exports per day',
    });
    const used = app.encoders.filter(row => row.started > 0);
    table($('encoders'), ['Encoder', 'Started', 'Failed', 'Stopped', 'Success', 'Speed'], used.map(row => [
      ENCODERS[row.encoder] || row.encoder, format(row.started),
      { text: format(row.failed), bad: row.failed > 0 }, format(row.cancelled + row.interrupted),
      percent(row.completed, row.started), row.speed === null ? '–' : `${row.speed}×`,
    ]));
    if (!used.length) empty($('encoders'), 'No exports in this period.');
    const list = (labels, cls) => Object.entries(labels).map(([key, name]) => {
      const row = counters.get(key);
      return { name, value: row ? row.total : 0, cls };
    }).sort((a, b) => b.value - a.value);
    ranked($('export-fails'), list(FAILS, 'crit'), { emptyText: 'No failed exports.' });
    ranked($('export-errors'), list(EXPORT_ERRORS, 'crit'), { emptyText: 'No error kinds (only versions after 2.1.0 send them).' });
    ranked($('export-options'), list(OPTIONS, 'c1'), { emptyText: 'No exports in this period.' });
    ranked($('export-res'), list(RESOLUTIONS, 'c1'), { emptyText: 'No exports in this period.' });
  }

  /** A196: the detection runs: the run table, the results, the failure reasons, and the video lengths. */
  function renderDetection(data) {
    const ids = ['detects-daily', 'detect-runs', 'detect-results', 'detect-fails', 'detect-lengths'];
    if (!data.app.ok) return failAll(ids, data.app.error);
    const app = data.app.data;
    window.Charts.columns($('detects-daily'), {
      data: app.daily.map(row => ({ ...row, other: Math.max(0, row.detects_started - row.detects_completed - row.detects_failed) })),
      series: [
        { key: 'detects_completed', label: 'Completed', color: 3 },
        { key: 'detects_failed', label: 'Failed', color: 2 },
        { key: 'other', label: 'Stopped or open', color: 4 },
      ],
      label: 'Detection runs per day',
    });
    const counters = counterMap(app);
    const total = key => (counters.get(key) || { total: 0 }).total;
    const runs = app.detection || { started: 0, completed: 0, failed: 0, cancelled: 0, interrupted: 0, speed: null };
    table($('detect-runs'), ['Started', 'Failed', 'Stopped', 'Success', 'Speed'], runs.started > 0 ? [[
      format(runs.started), { text: format(runs.failed), bad: runs.failed > 0 }, format(runs.cancelled + runs.interrupted),
      percent(runs.completed, runs.started), runs.speed === null ? '–' : `${runs.speed}×`,
    ]] : []);
    if (!(runs.started > 0)) empty($('detect-runs'), 'No detection runs in this period.');
    const completed = runs.completed;
    const rallies = total('detect_rallies');
    ranked($('detect-results'), [
      { name: 'Completed runs', value: completed, cls: 'c3' },
      { name: 'Rallies found', value: rallies, label: `${format(rallies)} · ${completed ? Math.round(rallies / completed) : 0} per run`, cls: 'c1' },
      { name: 'Runs with no rally', value: total('detect_found_none'), cls: 'crit' },
    ], { keepZero: true, emptyText: 'No detection runs in this period.' });
    const list = (labels, cls) => Object.entries(labels).map(([key, name]) => ({ name, value: total(key), cls }))
      .sort((a, b) => b.value - a.value);
    ranked($('detect-fails'), list(DETECT_FAILS, 'crit'), { emptyText: 'No failed detection runs.' });
    ranked($('detect-lengths'), list(DETECT_LENGTHS, 'c1'), { emptyText: 'No detection runs in this period.' });
  }

  /**
   * A198: the accuracy of the finished detection reviews. The Worker gives only groups of at least 5 sessions: the
   * bars are in the order of the ranges, and a merged bar names its full range.
   */
  function renderAccuracy(data) {
    const measures = ['kept', 'serve', 'back', 'added', 'bounds'];
    const ids = ['acc-done', 'acc-means', ...measures.map(measure => `acc-${measure}`)];
    if (!data.app.ok) return failAll(ids, data.app.error);
    const accuracy = data.app.data.accuracy;
    const none = 'Fewer than 5 sessions with a finished review in this period.';
    if (!accuracy || !accuracy.sessions) {
      for (const id of ids) empty($(id), none);
      return;
    }
    const sports = { ...ATTRIBUTE_NAMES.sport, other: 'Other sports', all: 'All sports' };
    const formats = { singles: 'Singles', doubles: 'Doubles', all: 'All formats' };
    table($('acc-done'), ['Sport', 'Format', 'Reviews', 'Sessions'], [
      ...accuracy.done.map(cell => [sports[cell.sport] || cell.sport, formats[cell.format] || cell.format, format(cell.reviews), format(cell.sessions)]),
      ['All sports', 'All formats', format(accuracy.reviews), format(accuracy.sessions)],
    ]);
    const mean = value => value === null || value === undefined ? '–' : `${value}%`;
    table($('acc-means'), ['Sport', 'Sessions', 'Kept', 'Serve', 'Back', 'Added', 'Moved'], accuracy.means.map(row => [
      sports[row.sport] || row.sport, format(row.sessions), ...measures.map(measure => mean(row.means[measure])),
    ]));
    for (const { measure, bars } of accuracy.measures) {
      const reviews = bars.reduce((sum, bar) => sum + bar.reviews, 0);
      ranked($(`acc-${measure}`), bars.map(bar => ({
        name: bar.label, value: bar.reviews, label: `${format(bar.reviews)} · ${percent(bar.reviews, reviews)}`, cls: 'c1',
      })), { emptyText: none });
    }
  }

  /**
   * Detection steps (the author, 2026-12-18): the wizard funnel, the pass times, the run and review counts, and the
   * range bars (at least 5 sessions each), from the extended sessions.
   */
  function renderDetectSteps(data) {
    const ids = ['steps-wizard', 'steps-passes', 'steps-check', 'steps-warnings', 'steps-result', 'steps-court', 'steps-sure',
      'steps-rows', 'steps-review', 'steps-review-warnings', 'steps-review-time', 'steps-left'];
    if (!data.app.ok) return failAll(ids, data.app.error);
    const steps = data.app.data.detectSteps;
    if (!steps) {
      for (const id of ids) empty($(id));
      return;
    }
    const names = {
      earlier: 'Earlier run', notice: 'Notice', range: 'Match range', setup: 'Players and settings', progress: 'Progress',
      result: 'Result', failed: 'Failed', no_points: 'No points',
    };
    const rows = steps.wizard.filter(row => row.opened > 0 || row.left > 0);
    table($('steps-wizard'), ['Step', 'Opened', 'Left', 'Back', 'Time'], rows.map(row => [
      names[row.step] || row.step, format(row.opened), { text: format(row.left), bad: row.left > 0 },
      format(row.back), row.meanS === null ? '–' : `${row.meanS} s`,
    ]));
    if (!rows.length) empty($('steps-wizard'), 'No wizard steps in this period.');
    const passes = { media: 'Media', audio: 'Sound', image: 'Pictures', rallies: 'Rallies', serve: 'Serve' };
    ranked($('steps-passes'), Object.entries(passes).map(([key, name]) => {
      const value = steps.passSecondsPerHour[key];
      return { name, value: value || 0, label: value === null ? '–' : `${format(value)} s`, cls: 'c1' };
    }), { emptyText: 'No completed runs in this period.' });
    const levels = { ok: 'OK', bad: 'Below the minimum', unknown: 'Not known (the check did not end)' };
    ranked($('steps-check'), Object.entries(levels).map(([key, name]) => ({
      name, value: steps.checkLevels[key] || 0, cls: key === 'bad' ? 'crit' : 'c1',
    })), { emptyText: 'No run starts in this period.' });
    const per100 = value => steps.completed ? Math.round(100 * value / steps.completed) : 0;
    const warnings = {
      no_sound: 'A file with no sound', no_court: 'No court found', few_courts: 'Court at few rows', serve_failed: 'Serve step failed',
    };
    ranked($('steps-warnings'), [
      ...Object.entries(warnings).map(([key, name]) => ({ name, value: per100(steps.run.warnings[key] || 0), cls: 'crit' })),
      { name: 'Other format seen', value: per100(steps.run.formatMismatch), cls: 'crit' },
      { name: 'Continued after a stop', value: per100(steps.run.resumed), cls: 'c1' },
      { name: 'Several video files', value: per100(steps.run.partsMulti), cls: 'c1' },
    ], { emptyText: 'No completed runs in this period.' });
    ranked($('steps-result'), [
      { name: 'Opened the review', value: steps.result.review, cls: 'c3' },
      { name: 'Started again', value: steps.result.again, cls: 'c1' },
      { name: 'Left the Result page', value: steps.result.left, cls: 'crit' },
    ], { emptyText: 'No Result pages in this period.' });
    const bars = (id, list, emptyText) => {
      const all = list.reduce((sum, bar) => sum + bar.reviews, 0);
      ranked($(id), list.map(bar => ({ name: bar.label, value: bar.reviews, label: `${format(bar.reviews)} · ${percent(bar.reviews, all)}`, cls: 'c1' })),
        { emptyText });
    };
    const few = 'Fewer than 5 sessions in this period.';
    bars('steps-court', steps.ranges.court || [], few);
    bars('steps-sure', steps.ranges.sure || [], few);
    bars('steps-rows', steps.ranges.rowsPerHour || [], few);
    bars('steps-review-time', steps.ranges.reviewMinutes || [], few);
    bars('steps-left', steps.ranges.left || [], few);
    const opened = steps.review.opened;
    const perReview = value => opened ? (value / opened).toFixed(1) : '–';
    const actions = {
      accept: 'Accepted', moved: 'Start or end moved', deleted: 'Deleted', added: 'Added by hand',
      restored_declined: 'Possible point added', restored_rule: 'Removed point brought back', restored_gap: 'Added at a gap row',
      gap_closed: 'Row to check closed', dismissed: 'Warning dismissed',
    };
    ranked($('steps-review'), Object.entries(actions).map(([key, name]) => {
      const value = steps.review.actions[key] || 0;
      return { name, value, label: `${format(value)} · ${perReview(value)} per review`, cls: 'c1' };
    }), { emptyText: 'No reviews in this period.' });
    const reviewWarnings = { side: 'Serve side', end: 'Server end', ends_changed: 'Ends changed' };
    ranked($('steps-review-warnings'), [
      ...Object.entries(reviewWarnings).map(([key, name]) => ({ name, value: steps.review.warnings[key] || 0, cls: 'crit' })),
      { name: 'First server answered', value: steps.review.serverAnswered, cls: 'c3' },
      { name: 'First server skipped', value: steps.review.serverSkipped, cls: 'c1' },
    ], { emptyText: 'No reviews in this period.' });
  }

  /** B-67: the crash keys (`crash_<kind>`, `crash_lib_<library>`, `crash_at_<activity>`) as three ranked lists. */
  function renderCrashes(crashes) {
    const group = (prefix, exclude) => crashes
      .filter(row => row.key.startsWith(prefix) && !exclude.some(other => row.key.startsWith(other)))
      .map(row => ({ name: row.key.slice(prefix.length).replace('_', ' '), value: row.sessions, cls: 'crit' }));
    ranked($('crash-kinds'), group('crash_', ['crash_lib_', 'crash_at_']), { emptyText: 'No crash with a type in this period.' });
    ranked($('crash-libraries'), group('crash_lib_', []), { emptyText: 'No crash file in this period.' });
    ranked($('crash-activities'), group('crash_at_', []), { emptyText: 'No crash with an activity in this period.' });
  }

  function renderErrors(data) {
    if (data.app.ok) {
      window.Charts.columns($('errors-daily'), {
        data: data.app.data.daily, label: 'Errors per day',
        series: [
          { key: 'unclean_exits', label: 'Crashes', color: 2 },
          { key: 'uncaught_errors', label: 'Uncaught errors', color: 1 },
          { key: 'video_open_failed', label: 'Video open failed', color: 3 },
          { key: 'exports_failed', label: 'Export failed', color: 4 },
        ],
      });
      renderCrashes(data.app.data.crashes || []);
    } else {
      sourceError($('errors-daily'), data.app.error);
      for (const id of ['crash-kinds', 'crash-libraries', 'crash-activities']) sourceError($(id), data.app.error);
    }

    if (data.feedback.ok) {
      ranked($('top-errors'), data.feedback.data.topErrors.map(row => ({ name: row.error, value: row.reports, label: `${row.reports} reports`, cls: 'crit' })),
        { emptyText: 'No error in the reports of this period.' });
    } else {
      sourceError($('top-errors'), data.feedback.error);
    }

    if (data.workers.ok) {
      const workers = data.workers.data;
      const box = h('div');
      const tableBox = h('div');
      table(tableBox, ['Worker', 'Requests', 'Exceptions', 'Rate'], workers.scripts.map(row => [
        row.name, format(row.requests), { text: format(row.errors), bad: row.errors > 0 }, percent(row.errors, row.requests, 2),
      ]));
      box.appendChild(tableBox);
      if (workers.clampedToDays) box.appendChild(h('p', 'hint', `Only the last ${workers.clampedToDays} days: Cloudflare refused the long range.`));
      $('workers').replaceChildren(box);
    } else {
      sourceError($('workers'), data.workers.error);
    }
  }

  function renderFeedback(data) {
    const ids = ['feedback-daily', 'feedback-topics', 'reports'];
    if (!data.feedback.ok) return failAll(ids, data.feedback.error);
    const feedback = data.feedback.data;
    window.Charts.columns($('feedback-daily'), {
      data: feedback.daily, label: 'Feedback reports per day',
      series: Object.entries(TOPICS).map(([key, [label, color]]) => ({ key, label, color })),
    });
    ranked($('feedback-topics'), Object.entries(TOPICS).map(([key, [name, color]]) => ({
      name, value: feedback.byTopic[key] || 0, label: `${feedback.byTopic[key] || 0} · ${percent(feedback.byTopic[key] || 0, feedback.total)}`, cls: `c${color}`,
    })), { keepZero: true, max: feedback.total || 1 });
    renderReports();
  }

  function renderReports() {
    if (!latest || !latest.feedback.ok) return;
    const reports = latest.feedback.data.reports.filter(report => !topicFilter || report.topic === topicFilter);
    if (!reports.length) return empty($('reports'), 'No reports.');
    const cards = reports.slice(0, reportLimit).map(report => {
      const card = h('article', 'report');
      const head = h('div', 'report-head');
      const [topicName, color] = TOPICS[report.topic] || [report.topic, 4];
      const topic = h('span', 'tag');
      topic.append(h('i', `b${color}`), document.createTextNode(topicName));
      head.append(topic, h('span', '', dateTime(report.receivedAt)));
      // A report from the contact form of the website has no app version and no OS.
      if (report.fromSite) head.appendChild(h('span', 'tag', 'website'));
      else head.append(h('span', '', `v${report.version}`), h('span', '', report.os));
      if (report.hasLog) head.appendChild(h('span', 'tag', 'log'));
      if (report.hasEmail) head.appendChild(h('span', 'tag', 'email given'));
      if (!report.delivered) head.appendChild(h('span', 'tag warn', '⚠ not in Telegram'));
      head.appendChild(h('span', 'report-id', report.id));
      card.appendChild(head);
      card.appendChild(h('p', 'report-message', report.message + (report.truncated ? ' …' : '')));
      if (report.errorLine) card.appendChild(h('p', 'report-error', report.errorLine));
      return card;
    });
    if (reports.length > reportLimit) {
      const more = h('button', 'ghost', `Show ${reports.length - reportLimit} more`);
      more.type = 'button';
      more.addEventListener('click', () => { reportLimit = Infinity; renderReports(); });
      cards.push(more);
    }
    $('reports').replaceChildren(...cards);
  }

  function renderSources(data) {
    const items = [`Numbers of ${dateTime(data.generatedAt)}. The days are UTC days.${data.includeDev ? ' Development builds included.' : ''}`];
    if (data.downloads.ok) {
      const downloads = data.downloads.data;
      const snapshot = downloads.lastSnapshot;
      items.push(`Downloads: GitHub release totals, snapshot each hour. ${snapshot ? `Last snapshot ${ago(snapshot.ranAt)} (${snapshot.ok ? 'ok' : 'failed'}).` : 'No snapshot yet.'}`);
    }
    if (data.users.ok) {
      const run = data.users.data.lastRun;
      items.push(`User base: daily session totals, copied each hour from the analytics database to the cockpit database. They stay after the 90 days. ${run ? `Last copy ${ago(run.ranAt)} (${run.ok ? 'ok' : 'failed'}).` : 'No copy yet: all numbers come from the analytics database.'}`);
    }
    if (data.app.ok) {
      const retention = data.app.data.retention;
      items.push(`App usage: analytics Worker (D1), sessions are counted on the day of their first summary. Kept 90 days.${retention ? ` Last clean-up ${ago(retention.ranAt)}.` : ''}`);
    }
    items.push('Feedback: feedback Worker (D1). Kept 90 days. Email addresses are not shown.');
    items.push('Site: own counter of the site, daily totals in the D1 of the analytics Worker. Bots: the site Worker reports each HTML request, and the analytics Worker keeps only the requests of bots.');
    items.push('Workers: Cloudflare GraphQL Analytics API.');
    const list = h('ul');
    for (const item of items) list.appendChild(h('li', '', item));
    $('sources').replaceChildren(list);
  }

  // ---------- Events ----------

  for (const button of document.querySelectorAll('[data-days]')) {
    button.addEventListener('click', () => {
      view.days = Number(button.dataset.days);
      saveView();
      syncControls();
      load();
    });
  }
  for (const button of document.querySelectorAll('[data-topic]')) {
    button.addEventListener('click', () => {
      topicFilter = button.dataset.topic;
      reportLimit = 10;
      syncControls();
      renderReports();
    });
  }
  // The groups: closed at first, only the user base is open (index.html). The browser keeps what the user opened. A
  // chart in a closed group has no width: the ResizeObserver of charts.js draws it again when the group opens.
  for (const group of document.querySelectorAll('details.group')) {
    if (typeof view.groups[group.id] === 'boolean') group.open = view.groups[group.id];
    group.addEventListener('toggle', () => {
      view.groups[group.id] = group.open;
      saveView();
    });
  }
  $('dev').addEventListener('change', event => {
    view.dev = event.target.checked;
    saveView();
    load();
  });
  // The checkboxes of the week charts: the numbers are already here, so no new load is necessary.
  for (const [id, key, draw] of [
    ['short-sessions', 'shortSessions', renderWeeklySessions],
    ['long-sessions', 'longSessions', renderWeeklySessions],
    ['long-hours', 'longHours', renderWeeklyHours],
  ]) {
    $(id).addEventListener('change', event => {
      view[key] = event.target.checked;
      saveView();
      window.Charts.hideTooltip();
      if (latest) draw(latest);
    });
  }
  $('earlier').addEventListener('click', () => stepPeriod(-1));
  $('later').addEventListener('click', () => stepPeriod(1));
  $('to-today').addEventListener('click', () => setLastDay(null));
  $('last-day').addEventListener('change', event => {
    // An empty or partly typed date has no value: keep the period.
    if (event.target.value) setLastDay(event.target.value);
  });
  $('snapshot').addEventListener('click', async () => {
    const button = $('snapshot');
    button.disabled = true;
    try {
      const response = await fetch(api('/api/snapshot'), { method: 'POST' });
      const body = await response.json();
      button.textContent = response.ok ? `Snapshot done: ${body.files} files` : `Snapshot failed: ${body.error}`;
      await load();
    } catch (error) {
      button.textContent = `Snapshot failed: ${error.message}`;
    } finally {
      button.disabled = false;
    }
  });

  syncControls();
  load();
})();
