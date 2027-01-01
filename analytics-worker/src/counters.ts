/**
 * The closed lists of counter keys (docs/analytics/design.md, "Counters" and "Levels"). The Worker refuses a summary
 * with another key, and an essential summary with a key that is not essential. A test checks both lists against
 * analytics-contract/v1/counter-keys.json.
 */
const TABS = ['projects', 'points', 'colors', 'crop_rotate', 'scoring', 'stats', 'export', 'thumbnail'];
const ENCODERS = ['software', 'nvenc', 'amf', 'qsv', 'videotoolbox'];
const EXPORT_RESULTS = ['started', 'completed', 'failed', 'cancelled', 'interrupted', 'run_s', 'video_s'];
const FAIL_REASONS = ['source_missing', 'output_write', 'process_start', 'ffmpeg_exit', 'other'];
// The author, 2027-01-01: the kind of the error of a failed export. Extended level, as the reasons. The app never sends
// the text of the error, a file name or a path.
export const EXPORT_ERROR_KINDS = [
  'disk', 'permission', 'memory', 'bad_video', 'encoder', 'access_lost', 'stopped', 'blocked', 'other',
];
const EXPORT_OPTIONS = ['scoreboard', 'comments', 'stats_card', 'favorites_only', 'idle_trim'];
const RESOLUTIONS = ['720', '1080', '1440', '2160', 'other'];
// A196: the detection runs. DETECT_ESSENTIAL_KEYS is the one place in the Worker that gives the level of a detection key.
// The keys have no hardware class: the detection runs on the CPU on all computers (the author, 2026-12-18).
const DETECT_RESULTS = ['started', 'completed', 'failed', 'cancelled', 'interrupted', 'run_s', 'video_s'];
const DETECT_FAIL_REASONS = ['no_message', 'script', 'other'];
// B-87 (the author, 2026-12-27): the kind of the error of a failed run, and the step in which it failed. Extended level,
// as the reasons. The app never sends the text of the error, a file name or a path.
export const DETECT_ERROR_KINDS = [
  'cpp_runtime', 'ort_load', 'tool_start', 'tool_blocked', 'bad_video', 'no_pictures', 'no_sound', 'no_models',
  'work_folder', 'memory', 'disk', 'range', 'other',
];
export const DETECT_ERROR_STEPS = ['start', 'media', 'audio', 'image', 'rallies', 'serve', 'deep'];
const DETECT_LENGTHS = ['lt15m', '15_45m', '45_90m', '90_150m', '150mp'];
// Detection steps (the author, 2026-12-18; docs/analytics/design.md, "Detection steps"): how each step of the detection
// works. Extended level only. A range "lo_hi" is [lo, hi); "0" and "100" are exact values.
export const DETECT_STEPS = ['earlier', 'notice', 'range', 'setup', 'progress', 'result', 'failed', 'no_points'];
export const DETECT_STEP_MEASURES = ['in', 'out', 'back', 's'];
export const DETECT_CHECK_LEVELS = ['ok', 'bad', 'unknown'];
export const DETECT_PASSES = ['media', 'audio', 'image', 'rallies', 'serve'];
export const DETECT_SHARE_RANGES = ['0', '0_10', '10_25', '25_50', '50_75', '75_100', '100'];
export const DETECT_RUN_WARNINGS = ['no_sound', 'no_court', 'few_courts', 'serve_failed'];
export const DETECT_ROWS_PER_HOUR = ['lt20', '20_40', '40_60', '60_80', '80p'];
export const DETECT_REVIEW_ACTIONS = [
  'accept', 'moved', 'deleted', 'added', 'restored_declined', 'restored_rule', 'restored_gap', 'gap_closed', 'dismissed',
];
export const DETECT_REVIEW_WARNINGS = ['side', 'end', 'ends_changed'];
export const DETECT_REVIEW_MINUTES = ['lt5', '5_15', '15_30', '30_60', '60p'];
export const DETECT_STEP_KEYS: readonly string[] = [
  ...DETECT_STEPS.flatMap(step => DETECT_STEP_MEASURES.map(measure => `detect_wiz_${measure}_${step}`)),
  ...DETECT_CHECK_LEVELS.map(level => `detect_wiz_mem_${level}`),
  ...DETECT_PASSES.map(pass => `detect_stage_s_${pass}`),
  'detect_resumed', 'detect_parts_multi', 'detect_format_mismatch',
  ...DETECT_SHARE_RANGES.flatMap(range => [`detect_court_${range}`, `detect_sure_${range}`]),
  ...DETECT_RUN_WARNINGS.map(warning => `detect_warn_${warning}`),
  'detect_res_review', 'detect_res_again', 'detect_res_left',
  ...DETECT_ROWS_PER_HOUR.map(range => `detect_rows_h_${range}`),
  'detect_rev_opened',
  ...DETECT_REVIEW_ACTIONS.map(action => `detect_rev_act_${action}`),
  ...DETECT_REVIEW_WARNINGS.map(warning => `detect_rev_warn_${warning}`),
  'detect_rev_server_answered', 'detect_rev_server_skipped',
  ...DETECT_REVIEW_MINUTES.map(range => `detect_rev_min_${range}`),
  ...DETECT_SHARE_RANGES.map(range => `detect_rev_left_${range}`),
];
const DETECT_KEYS = [
  ...DETECT_RESULTS.map(result => `detect_${result}`),
  'detect_rallies', 'detect_found_none',
  ...DETECT_FAIL_REASONS.map(reason => `detect_fail_${reason}`),
  ...DETECT_ERROR_KINDS.map(kind => `detect_err_${kind}`),
  ...DETECT_ERROR_STEPS.map(step => `detect_err_at_${step}`),
  ...DETECT_LENGTHS.map(length => `detect_len_${length}`),
  ...DETECT_STEP_KEYS,
];
// The user (2026-12-12): the essential level counts the runs started, completed and failed, so that the author sees
// how much people use the detection. Only schema version 5 (notice version 4) sends them there.
const DETECT_ESSENTIAL_RESULTS = ['started', 'completed', 'failed'];
// A198, the user (2026-12-15): the accuracy of each finished review of the detection, as ranges, on the essential
// level (docs/analytics/design.md, "Detection review accuracy"). The app adds 1 to the "done" key of the sport and the
// format, and to one range key of each measure. A range "lo_hi" is [lo, hi) in percent; "0" and "100" are exact values.
export const REVIEW_SPORTS = ['tennis', 'padel', 'beach_tennis', 'table_tennis'];
export const REVIEW_FORMATS = ['singles', 'doubles'];
/** The ranges of a share that is mostly high: `kept` (kept ÷ detected points) and `serve` (serve reads that match the score). */
export const REVIEW_HIGH_RANGES = [
  'lt50', '50_55', '55_60', '60_65', '65_70', '70_75', '75_80', '80_82', '82_84', '84_86', '86_88', '88_90', '90_92',
  '92_94', '94_96', '96_98', '98_100', '100',
];
/** The ranges of a share that is mostly low: `back`, `added` (÷ final points) and `bounds` (÷ kept points). */
export const REVIEW_LOW_RANGES = ['0', '0_1', '1_2', '2_3', '3_5', '5_7', '7_10', '10_15', '15_20', '20_30', '30p'];
export const REVIEW_HIGH_MEASURES = ['kept', 'serve'];
export const REVIEW_LOW_MEASURES = ['back', 'added', 'bounds'];
export const REVIEW_KEYS: readonly string[] = [
  ...REVIEW_SPORTS.flatMap(sport => REVIEW_FORMATS.map(format => `detect_rev_done_${sport}_${format}`)),
  ...REVIEW_HIGH_MEASURES.flatMap(measure => REVIEW_HIGH_RANGES.map(range => `detect_rev_${measure}_${range}`)),
  ...REVIEW_LOW_MEASURES.flatMap(measure => REVIEW_LOW_RANGES.map(range => `detect_rev_${measure}_${range}`)),
];
export const DETECT_ESSENTIAL_KEYS: ReadonlySet<string> = new Set([
  ...DETECT_ESSENTIAL_RESULTS.map(result => `detect_${result}`),
  ...REVIEW_KEYS,
]);
// The crash of the previous app session (B-67, docs/crashes/b-67-crash-evidence.md).
export const CRASH_KINDS = ['native', 'memory', 'freeze', 'unknown'];
export const CRASH_LIBRARIES = ['corevideo', 'graphics', 'mpv', 'ffmpeg', 'jvm', 'system', 'other'];
export const CRASH_ACTIVITIES = ['export', 'playback', 'sleep_wake', 'idle'];

export const ESSENTIAL_COUNTER_KEYS: ReadonlySet<string> = new Set([
  'unclean_exit', 'uncaught_error', 'session_n_1', 'session_n_2_5', 'session_n_6_20', 'session_n_21p',
  // The user count (the author, 2026-12-26): the first session of an install in a week or a month.
  'user_week', 'user_month',
  // B-103 (the user, 2026-12-28): the session that counts the 2nd, the 4th or the 8th day with use in a month.
  'user_month_d2', 'user_month_d4', 'user_month_d8',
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
  ...EXPORT_ERROR_KINDS.map(kind => `export_err_${kind}`),
  ...EXPORT_OPTIONS.map(option => `export_opt_${option}`),
  ...RESOLUTIONS.map(resolution => `export_res_${resolution}`),
  ...DETECT_KEYS,
]);

export const MAX_COUNTER_VALUE = 1_000_000;
