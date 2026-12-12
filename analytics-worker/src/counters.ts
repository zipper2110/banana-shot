/**
 * The closed lists of counter keys (docs/analytics/design.md, "Counters" and "Levels"). The Worker refuses a summary
 * with another key, and an essential summary with a key that is not essential. A test checks both lists against
 * analytics-contract/v1/counter-keys.json.
 */
const TABS = ['projects', 'points', 'colors', 'crop_rotate', 'scoring', 'stats', 'export', 'thumbnail'];
const ENCODERS = ['software', 'nvenc', 'amf', 'qsv', 'videotoolbox'];
const EXPORT_RESULTS = ['started', 'completed', 'failed', 'cancelled', 'interrupted', 'run_s', 'video_s'];
const FAIL_REASONS = ['source_missing', 'output_write', 'process_start', 'ffmpeg_exit', 'other'];
const EXPORT_OPTIONS = ['scoreboard', 'comments', 'stats_card', 'favorites_only', 'idle_trim'];
const RESOLUTIONS = ['720', '1080', '1440', '2160', 'other'];
// A196: the detection runs. DETECT_ESSENTIAL_KEYS is the one place in the Worker that gives the level of a detection key.
const DETECT_HARDWARE = ['gpu', 'cpu'];
const DETECT_RESULTS = ['started', 'completed', 'failed', 'cancelled', 'interrupted', 'run_s', 'video_s'];
const DETECT_FAIL_REASONS = ['no_message', 'script', 'other'];
const DETECT_LENGTHS = ['lt15m', '15_45m', '45_90m', '90_150m', '150mp'];
const DETECT_KEYS = [
  ...DETECT_RESULTS.flatMap(result => DETECT_HARDWARE.map(hardware => `detect_${result}_${hardware}`)),
  'detect_rallies', 'detect_found_none', 'detect_cpu_fallback',
  ...DETECT_FAIL_REASONS.map(reason => `detect_fail_${reason}`),
  ...DETECT_LENGTHS.map(length => `detect_len_${length}`),
];
// The user (2026-12-12): the essential level counts the runs started, completed and failed of each hardware class, so
// that the author sees how much people use the detection. Only schema version 5 (notice version 4) sends them there.
const DETECT_ESSENTIAL_RESULTS = ['started', 'completed', 'failed'];
export const DETECT_ESSENTIAL_KEYS: ReadonlySet<string> = new Set(
  DETECT_ESSENTIAL_RESULTS.flatMap(result => DETECT_HARDWARE.map(hardware => `detect_${result}_${hardware}`)),
);
// The crash of the previous app session (B-67, docs/crashes/b-67-crash-evidence.md).
export const CRASH_KINDS = ['native', 'memory', 'freeze', 'unknown'];
export const CRASH_LIBRARIES = ['corevideo', 'graphics', 'mpv', 'ffmpeg', 'jvm', 'system', 'other'];
export const CRASH_ACTIVITIES = ['export', 'playback', 'sleep_wake', 'idle'];

export const ESSENTIAL_COUNTER_KEYS: ReadonlySet<string> = new Set([
  'unclean_exit', 'uncaught_error', 'session_n_1', 'session_n_2_5', 'session_n_6_20', 'session_n_21p',
  ...CRASH_KINDS.map(kind => `crash_${kind}`),
  ...CRASH_LIBRARIES.map(library => `crash_lib_${library}`),
  ...CRASH_ACTIVITIES.map(activity => `crash_at_${activity}`),
  ...DETECT_ESSENTIAL_KEYS,
]);

/** The essential keys of schema versions 2 to 4: no detection key (A196). */
export const ESSENTIAL_COUNTER_KEYS_BEFORE_5: ReadonlySet<string> = new Set(
  [...ESSENTIAL_COUNTER_KEYS].filter(key => !DETECT_ESSENTIAL_KEYS.has(key)),
);

export const COUNTER_KEYS: ReadonlySet<string> = new Set([
  ...ESSENTIAL_COUNTER_KEYS,
  ...TABS.map(tab => `tab_${tab}`),
  ...TABS.map(tab => `tab_s_${tab}`),
  'project_created', 'project_opened', 'video_open_failed', 'point_added', 'point_deleted', 'point_favorited',
  'comment_added', 'score_recorded', 'color_changed', 'crop_rotate_changed', 'help_opened',
  ...EXPORT_RESULTS.flatMap(result => ENCODERS.map(encoder => `export_${result}_${encoder}`)),
  ...FAIL_REASONS.map(reason => `export_fail_${reason}`),
  ...EXPORT_OPTIONS.map(option => `export_opt_${option}`),
  ...RESOLUTIONS.map(resolution => `export_res_${resolution}`),
  ...DETECT_KEYS,
]);

export const MAX_COUNTER_VALUE = 1_000_000;
