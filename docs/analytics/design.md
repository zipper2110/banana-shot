# Usage analytics design

Status: approved, 2026-10-01. Revised the same day after a review. Revised
on 2026-10-06: two levels, see "Levels". This
design replaces the 2026-08-29 spec and the 2026-09-03 plan. Commit `29710b6` deleted them. Get them from `29710b6^` if
necessary.

## Decisions

- The app sends a **session summary**, not a stream of events. The summary is
  a set of counters for the current app session.
- The app sends the summary to our Cloudflare Worker. The Worker keeps one
  row for each session in D1.
- The analytics answer three questions:
  1. Which tabs and features do users use?
  2. How many exports start, complete, fail, or get cancelled? With which
     encoder? How fast are they?
  3. How long are sessions? Which app versions and OS families are in use?
- Analytics ship in the first release (B-9).
- Since 2026-10-06, the statistics have two levels. The essential level is
  on by default, and the user can turn it off. Only the user can turn on the
  extended level. See "Levels".

## Levels

Decided on 2026-10-06 by the author. Before, all analytics were opt-in. With
opt-in only, the author cannot see if anyone uses the app. Thus the author
cannot decide the direction of the app.

| Level | When | Counters |
|---|---|---|
| `essential` | On by default, from the app start. The user can turn it off. | `unclean_exit`, `uncaught_error`, `session_n_<bucket>`, the marks of the user count `user_week` and `user_month` (since 2.1.0), the crash keys (`crash_*`, B-67), the detection run counts `detect_started`, `detect_completed`, `detect_failed` (A196, schema 5), the review accuracy keys `detect_rev_*` (A198, schema 5), and the attributes `language` and `os_language` (since schema 4, B-11 E2) |
| `extended` | Only when the user selects it. It needs the essential level. | All counter keys, and the attributes (see "Attributes") |
| (off) | Only when the user turns off the essential level. | Nothing is sent. |

- Both levels send `duration_s` and `active_s`. They are the session length.
- The essential level answers "Does anyone use the app?" and "Is the new
  version stable?": sessions, first sessions (`session_n_1`), returning
  sessions, active time, app versions, OS families, and crashes.
  `queries/usage.sql` shows this for each week.
- The extended level answers the three questions of "Decisions".
- Legal basis: legitimate interest (GDPR Article 6(1)(f)) for the essential
  level, consent for the extended level. The essential level contains no
  feature use, so that it stays a minimum. The assessment is in
  `docs/analytics/legitimate-interest.md`.
- The off switch is the answer to the right to object (GDPR Article 21).
  First, the essential level had no switch. The author changed this on
  2026-10-06 after a review of the legal risk (B-9 decision 26).
- The consent dialog at the first start offers "Essential only" and "Send
  extended". Closing the dialog or Escape means "Essential only". The dialog
  tells that More → Privacy can turn off all statistics. It has no "Off"
  button, so that the default stays essential.
- More → Privacy has two switches: "Send essential statistics" (on by
  default) and "Send extended statistics". When the essential switch is off,
  the extended switch is off and disabled.
- Decided on 2026-10-11 by the author: each time the user turns off the
  essential switch, the app asks to keep the statistics on ("A small
  favor", the same look as the request for the scoreboard credit line). Both
  requests show the photo of the author (`design/author/README.md`). The
  buttons are "Keep them on" and "Turn them off". Escape and the close button
  turn the statistics off, so the objection of the user stays one click. The
  app asks only when the user turns the switch off. It does not ask again
  later while the statistics stay off. The scoreboard credit request asks only
  once.
- The app records the stored choice `UNDECIDED`, `OFF`, `ESSENTIAL`, or
  `EXTENDED`. `UNDECIDED` and a choice for another notice version send the
  essential level, and the app asks again. An unknown stored value (for example
  `ENABLED` of a test build before 2026-10-06) is `UNDECIDED`.
- A session has one level at a time. The user can change it while the
  session runs:
  - To extended: the session counts the extended keys from the change.
    Earlier actions of the session are not counted.
  - To essential: the session deletes the extended counters at once. The
    next summary contains only the essential keys. It replaces the row of the
    session on the server, so the extended counts of this session go away.
  - A change of the level is a change for the timer, so the next timer tick
    sends a summary.
  - To off: the session stops at once without a send and deletes its
    counters. The open-session flag is cleared, and the shutdown hook is
    removed. The rows that the server already has stay until the 90 days end.
    After a restart, the app sends nothing.
  - From off to a level: a new session starts, with a new session ID and the
    next session number.
- The session tracks the current tab and the window state also at the
  essential level. Thus the tab time is correct after a change to extended.
- The notice version stays 1. No public release had notice version 1 with
  the old opt-in text.
- Changed on 2026-10-09 (B-44): the notice version is 2, because the
  attributes are a new type of data. The app asks each user again. Schema 2
  summaries must have notice version 1, and schema 3 summaries must have
  notice version 2.
- Changed on 2026-10-19 (B-11 E2): the notice version is 3, because the
  essential level now sends the app language and the Windows display
  language. The app asks each user again. Schema 4 summaries must have
  notice version 3. A user who turned off the statistics sees no change.
- Changed on 2026-12-12 (A196, the decision of the author): the notice
  version is 4, because the essential level now sends the number of runs of
  the automatic point detection (started, completed, failed; GPU or CPU).
  This is the one feature use on the essential level. The reason: the
  detection is the new feature of the first release, and the author must see
  how much people use it and if it works on their computers; the opt-in
  extended level alone shows few, untypical users. The app asks each user
  again. Schema 5 summaries must have notice version 4. An essential summary
  of schema 2 to 4 cannot have a detection key.
- Changed on 2026-12-15 (A198, the decision of the author): the essential
  level also sends the accuracy of each finished detection review, as ranges
  (see "Detection review accuracy"). Schema 5 and notice version 4 were not
  deployed and were in no released app, so the keys go into the same
  versions. This widens the feature use on the essential level a second
  time, for the same feature. The reason and the balance are in
  `legitimate-interest.md`, "Update for the detection accuracy".

- Changed on 2026-12-26 (the decision of the author): the essential level
  also sends the marks `user_week` and `user_month` (see "User count"). The
  schema version stays 5 and the notice version stays 4, as for the crash
  keys (B-67): the marks tell the same type of data as `session_n_<bucket>`,
  how often this install uses the app. A new notice version also moves each
  user with the extended level back to essential until a new choice.

## What stays from the first attempt

| Part | Status |
|---|---|
| `Analytics.record(AnalyticsEvent)` as the only API for features | Keep. |
| `AnalyticsPreferences`: consent choice and notice version | Keep. Add the session count and the open-session flag. |
| `AnalyticsController`: on/off switch, `DisabledAnalytics` by default | Keep. `close()` at app shutdown keeps the consent choice (fixed 2026-10-01). Since 2026-10-06: `start()` and `choose(level)`, no `disable()`. See "Levels". |
| `AnalyticsBuildConfig`: endpoint, privacy URL, notice version from system properties | Keep. Change the endpoint path. |
| `AnalyticsConsentDialog`, `PrivacyPage` | Keep. Change the dialog text and the "Collected" text. |
| `JdkAnalyticsTransport` | Keep. Add the 410 stop, a send with a time limit at exit, and the system proxy. |
| `analytics-worker`: kill switch, 90-day deletion, D1 | Keep. Replace the event table and the validation. |
| `AnalyticsBuffer`, `AnalyticsEnvelope`, sequence numbers, event batches | Remove. |
| `analytics-contract/v1` fixtures | Replace with summary fixtures. |

No build ever sent events, and the Worker and D1 are not deployed. Thus we
do not need compatibility with the old contract. Replace migration `0001`
and the v1 fixtures in place.

## Session

- A session starts at the app start, in each build with the three analytics
  properties. The level comes from the saved choice (see "Levels").
- The session ID is a random UUID v4. It stays only in memory.
- A session ends at exit. A change of the level does not end the session.
  App shutdown never changes the choice.
- `duration_s` is process time while analytics is enabled. Use a monotonic
  clock. The app clamps it to 7 days.
- `active_s` is the part of `duration_s` while the main window is the active
  window and somebody uses the app. An app that is minimized or in the
  background does not add active time.
- Somebody uses the app until 2 minutes after the last activity
  (`AttendedClock.IDLE_LIMIT`). An activity is a key, a click, a wheel turn,
  a mouse move, a return to the app, or the playback of a video. A playback
  counts for its full time, because a user can watch a match with no input.
  An export or a detection run is not an activity. The app keeps no data
  about the inputs, and it sends only the sum of the time.
- The rule of the 2 minutes starts with version 2.1.0 (the author,
  2026-12-26). Before, all the time with the active window counted, also when
  the user was away. Do not compare the active time of older versions with
  the active time of 2.1.0 and later. This is true for `active_s`,
  `tab_s_<tab>`, `detect_wiz_s_<step>`, and `detect_rev_min_<b>`.
- `active_s` answers "How long are sessions?". `duration_s` only shows
  how long the app stays open.

## When the app sends

| Moment | What the app sends |
|---|---|
| Session start | The first summary (all counters 0). Thus the server counts a session even if the app crashes early. |
| Every 5 minutes | The summary, only if a counter or `active_s` changed. A change of `duration_s` alone does not cause a send. Thus an idle app does not send, also when its window stays the active window. |
| Normal exit | The last summary with `final = true`. See "Exit sequence". |
| User changes the level | The next timer tick sends a summary with the new level. A change to essential deletes the extended counters first. |

- The app does not retry. The next summary replaces a lost one.
- A crash loses a maximum of 5 minutes of counts.
- A missing final summary is **not** a crash signal. The final send can fail
  at exit (a new TLS connection, a slow network). A Windows logoff does not
  close the window. "Turn off analytics" sends nothing. Use the
  `unclean_exit` counter to count crashes.
- A 410 response stops sending for the rest of the process.
- All analytics threads are daemon threads. The UI thread never waits for
  the network, except for the 500 ms limit at exit.

### Exit sequence

The JDK HTTP client closes idle connections after about 30 seconds. Thus the
final send usually needs a new connection. The sequence below gives the send
the most time and hides the wait from the user.

1. `windowClosing` counts running exports as `export_interrupted_<enc>`. Then
   it starts the final send. The 500 ms limit starts here.
2. `windowClosing` hides the main window.
3. `handle.close()` closes the services. `EnabledAnalytics.close()` waits for
   the final send until the 500 ms limit, then stops the transport.
4. The process exits.

## Wire format

`POST /v1/session`, `Content-Type: application/json`.

```json
{
  "schema_version": 4,
  "notice_version": 3,
  "level": "extended",
  "session_id": "7df3a8ca-4d5d-44d1-913d-ae553df3916f",
  "app_version": "1.0.0",
  "os_family": "windows",
  "snapshot": 3,
  "final": false,
  "duration_s": 912,
  "active_s": 640,
  "counters": { "tab_points": 2, "tab_s_points": 540, "point_added": 31 },
  "attributes": { "theme": "dark", "accent": "default", "language": "en", "os_language": "es", "sport": ["tennis", "padel"] }
}
```

- `schema_version` 2 added `level` (2026-10-06). The Worker refuses version 1
  with 410, so that a test build with the old opt-in stops sending.
- `schema_version` 3 added `attributes` (2026-10-09, B-44). A version 2
  summary cannot have `attributes`.
- `schema_version` 4 added `os_language`, and the language attributes on the
  essential level (2026-10-19, B-11 E2). The Worker accepts versions 2, 3,
  and 4. The Worker keeps one notice version for each schema version, so the
  new notice version needs a new schema version. The attributes stay in one
  JSON column, so the database does not change.
- `schema_version` 5 added the detection run counts (2026-12-12, A196) and
  the review accuracy keys (2026-12-15, A198) on the essential level. The
  Worker accepts versions 2 to 5.
- `level` is `essential` or `extended`. An essential summary can contain only
  the essential counter keys (see "Levels").
- `snapshot` starts at 0 and increases by 1 with each send. The server keeps
  the summary with the highest `snapshot`.
- `counters` contains only keys from the counter list below. Each value is an
  integer in `0..1000000`. The app does not send a counter with the value 0.
- `attributes` is optional. Schema 3: only an extended summary can have it.
  Schema 4: an essential summary can have only `language` and
  `os_language`. See "Attributes".
- There are no other fields. The only strings are `app_version`,
  `os_family` (`windows`, `macos`, `linux`, `other`), and the attribute
  values of the closed lists.
- `app_version` is `BuildInfo.VERSION`. The app and the Worker accept all
  values of `app_version` (decided on 2026-10-03). Thus a build with an
  unusual version does not lose its data. The request size limit is the only
  length limit.
  - The Worker stores a string as it is.
  - The Worker stores a number, a boolean, an object, or an array as its JSON
    text, for example `7` or `{"major":1}`.
  - A summary can omit `app_version`. The Worker stores a missing value or
    `null` as `unknown`.
- The app does not send a clock time, a time zone, a locale, a path, a file
  name, a project name, a score, a player name, or text from the user. The
  `language` attribute is the language of the app interface. The
  `os_language` attribute is only the language part of the Windows display
  language, from a fixed list. The app never sends the region or the full
  locale of the computer.

## Counters

The key list is closed. Both the app and the Worker check it. To add a key,
change both lists and the contract fixtures. Also update the privacy notice.
Increase the notice version if the new key collects a new type of data.
Deploy the Worker with the new key before the app release. The Worker
rejects a summary with an unknown key. Thus an app release that comes first
loses all of its sessions.

### Session

| Key | Meaning |
|---|---|
| `unclean_exit` | 1 if the previous app session on this install did not close normally. |
| `uncaught_error` | Uncaught exceptions in this session. The app sends only the count, not the exception. |
| `session_n_<bucket>` | Always 1. `<bucket>` is the number of this analytics session on this install: `1`, `2_5`, `6_20`, `21p`. |
| `user_week`, `user_month` | 1 in the session that counts this install as a user of the UTC week or month. See "User count". |
| `crash_<kind>` | 1 with `unclean_exit`. `<kind>`: `native`, `memory`, `freeze`, `unknown` (B-67). |
| `crash_lib_<library>` | 1 if the JVM crash file names the crashed library. `<library>`: `corevideo`, `graphics`, `mpv`, `ffmpeg`, `jvm`, `system`, `other`. |
| `crash_at_<activity>` | 1 for each activity at the crash. `<activity>`: `export`, `playback`, `sleep_wake`, `idle`. |

- `unclean_exit` and the crash keys: since B-67, the crash marker of the app
  (`docs/crashes/b-67-crash-evidence.md`) finds an unclean exit, also when
  analytics was off in the previous session. At the app start, the marker
  file in the app data folder gets the state "open". A JVM shutdown hook
  writes the state "closed". A shutdown hook runs at a normal exit and at a
  Windows logoff. It does not run at a JVM crash or a kill. Only the first
  analytics session of the process counts the crash. The crash keys are
  values of closed lists, never a text of the crash.
- Before B-67, the flag `analytics.sessionOpen` in Preferences gave
  `unclean_exit`. The app now removes this flag.
- `session_n_<bucket>`: the app keeps a session count in Preferences. It
  increases the count at each session start. Without an install ID, session
  rows cannot tell one user with 10 sessions from 10 users with 1 session.
  The bucket gives this information at a small privacy cost.

### User count

Decided on 2026-12-26 by the author. The question: how many users does the
app have in a week and in a month? The session numbers cannot answer it.

- The app counts, not the server. The app keeps the last counted week and
  month in Preferences (`analytics.countedWeek`, the Monday, and
  `analytics.countedMonth`). They stay on the device.
- A session can count the UTC week and month of its start, if the app did
  not count them before. When the active time of the session reaches 1 minute
  (`EnabledAnalytics.USER_ACTIVE_LIMIT`), the app adds the marks and sends a
  summary at once. A shorter session does not count: the cockpit also calls
  it a short session.
- The app saves the week and the month only after the server accepts a
  summary with the marks. Thus a session with no network does not lose the
  user: the next session sends the marks.
- The number of users of a week is the sum of `user_week` in the days of the
  week (Monday to Sunday). The number of users of a month is the sum of
  `user_month` in the days of the month. No ID is necessary, and the marks do
  not link two sessions.
- Limits of the number:
  - It counts installs with statistics on, for each user account of a
    computer. One person with two computers is two users.
  - It counts only versions from 2.1.0 on. Thus the first weeks are too low.
  - There is no number for a period such as "the last 30 days".
  - A session that stays open into a new week or month counts only the
    period of its start.
  - If the answer of the server gets lost, the install can count twice. This
    is rare.

### Days with use in a month

Decided on 2026-12-28 by the user (B-103). The question: how regularly do
people use the app? The cockpit shows four groups for each month: Randoms
(1 day), Occasionals (2-3 days), Regulars (4-7 days) and Ultras (8+ days).

- The keys: `user_month_d2`, `user_month_d4` and `user_month_d8`. With
  `user_month` (the 1st day), they are the milestones 1, 2, 4 and 8. Each is
  1 or absent. They are essential keys. The exact number of days never
  leaves the device.
- A day counts when a session reaches 1 minute of active time, as for
  `user_week` and `user_month`. More sessions on the same day count one day.
- The day is the local date of the session start. The reason: two sessions
  in one evening that go past midnight UTC are one day of use for the user.
  The month is the UTC month of the session start, as for `user_month` and the
  `first_received_at` of the server. Thus a local date that falls in the next
  UTC month at a month boundary counts in the month of the session start.
- On the device (Preferences): `analytics.daysMonth` (the UTC month of the
  count), `analytics.daysCount` (the number of days, maximum 31),
  `analytics.lastDay` (the last counted local date) and
  `analytics.daysMarked` (the highest milestone that the server accepted).
  They stay on the device.
- The app saves the new day count at once. Thus a lost connection cannot
  count a day two times. The app saves the accepted milestone only after a
  2xx answer. Thus a lost connection cannot lose a milestone: the next
  session sends all milestones from the accepted one up to the count, for
  example `user_month_d4` and `user_month_d8` together.
- A new UTC month starts a new count. An answer of the server for the old
  month does not change the new count, and an unsent mark of the old month
  does not go into the new month.
- With statistics off, the app counts and saves nothing. The choice "off"
  removes the four values.
- The server groups a session by `first_received_at`. Thus the marks belong
  to the month of the session start.
- The groups: Randoms = `user_month` − d2, Occasionals = d2 − d4, Regulars =
  d4 − d8, Ultras = d8. No group goes below 0. `queries/regularity.sql` and the
  cockpit card "How regularly people use the app" give them.
- Limits of the groups:
  - The limits of the user count stay (installs, versions from 2.1.0 on).
  - The month that goes on is not complete: a user can still move to a
    higher group. The cockpit marks it.
  - The first month of version 2.1.0 starts in the middle of the month.
  - A lost answer of the server can count a mark two times. This is rare.
- The schema version stays 5, and the notice version stays 4. The marks are
  the same type of data as `user_month` (a step, not a number of uses), and a
  new essential key of the same type did not change the version before. The
  Privacy page of the app names them.

### Tabs

| Key | Meaning |
|---|---|
| `tab_<tab>` | The user opened the tab with a sidebar click. |
| `tab_s_<tab>` | Active seconds (see `active_s`) while the tab was the current tab. |

`<tab>` is one of: `projects`, `points`, `colors`, `crop_rotate`, `stats`,
`export`, `thumbnail`. The Test tab is not counted. The key `thumbnail` is of
the Thumbnail tab (B-46). The Worker must accept it before an app release
sends it. Decided on 2026-10-16: the Colors &
Transform tab has no key of its own. `colors` and `crop_rotate` are its Colors
and Transform sub-tabs. A sidebar click on Colors & Transform counts the open
sub-tab, and a click on a sub-tab counts that sub-tab. Reason: the schema
and the Worker do not change, and the counts stay comparable with older
versions. The keys `tab_scoring` and
`tab_s_scoring` are of the removed Scoring tab. The app does not send them
now. The Worker still accepts them, because older app versions send them.

`tab_<tab>` does not count tab changes that the app makes: the Projects tab at
start, and the move to Points after a project opens. `tab_s_<tab>` counts the
current tab, independent of how it became current. The app adds the time of
the current tab at each tab change and before each send.

### Features

| Key | Meaning |
|---|---|
| `project_created` | A new project was created. |
| `project_opened` | An existing project was opened. |
| `video_open_failed` | The video of a project could not be opened. |
| `point_added` | A point was completed (start and end marked). |
| `point_deleted` | A point was deleted. |
| `point_favorited` | A point was marked as a favorite. |
| `comment_added` | A rally comment was added. |
| `score_recorded` | A point outcome was recorded in the Points tab. |
| `color_changed` | The user changed a color adjustment. |
| `crop_rotate_changed` | The user changed crop or rotation. |
| `help_opened` | The Help window was opened. |

Count only actions that the user started. Do not count project loads,
programmatic UI updates, or changes that have no effect.

### Export

`<enc>` is one of: `software`, `nvenc`, `amf`, `qsv`, `videotoolbox` (macOS, B-13).

| Key | Meaning |
|---|---|
| `export_started_<enc>` | An export job started to run. |
| `export_completed_<enc>` | The export completed. |
| `export_failed_<enc>` | The export failed. |
| `export_cancelled_<enc>` | The user cancelled a running export. |
| `export_interrupted_<enc>` | The export was running when the app closed. |
| `export_run_s_<enc>` | Sum of run times of the completed exports, in seconds. |
| `export_video_s_<enc>` | Sum of output video lengths of the completed exports, in seconds. |
| `export_fail_<reason>` | Failures by reason: `source_missing`, `output_write`, `process_start`, `ffmpeg_exit`, `other`. |
| `export_err_<kind>` | Since the release after 2.1.0. The kind of the error, for the reasons `process_start`, `ffmpeg_exit` and `other`: `disk` (the disk is full), `permission`, `memory`, `bad_video` (the source cannot be read), `encoder`, `access_lost` (a disk is not connected), `stopped` (the system or another app stopped ffmpeg), `blocked` (Windows or macOS security), `other` (not known). |
| `export_opt_<option>` | Started exports with the option: `scoreboard`, `comments`, `stats_card`, `favorites_only`, `idle_trim`. |
| `export_res_<p>` | Started exports by the short side of the output frame: `720`, `1080`, `1440`, `2160`, `other`. |

- The error kind (the author, 2027-01-01): 15 exports of 2.0.0 on macOS failed, and `ffmpeg_exit` did not tell the
  cause. `ExportErrorKind` finds the kind in the output of ffmpeg. The app never sends the text. The schema version
  and the notice version do not change, because the failure reason is already on the extended level. A Worker without
  the keys refuses the full summary (400), so deploy the Worker before the app release.
- `export_video_s / export_run_s` gives the encode speed of each encoder.
- Use seconds, not milliseconds. 1,000,000 ms is only about 17 minutes of
  export time. A millisecond sum can get to the value limit in one session.
- Use the short side of the frame. After a 90° rotation, a 1080p export has
  a height of 1920.
- A job cancelled while it waits in the queue is not counted. It did not
  start.
- All exports are MP4, so there is no container counter.

### Detection

A196 (M7, 2026-12-12): the rally detection runs (Basic Rough in the first release). The keys have no hardware class:
the detection runs on the CPU on all computers. The author, 2026-12-18 (legitimate interest review): the class
`gpu`/`cpu` and `detect_cpu_fallback` are removed from schema 5 and notice version 4 before their first deploy, with
no new schema version. No computer data goes out.

| Key | Meaning |
|---|---|
| `detect_started` | A detection run started. |
| `detect_completed` | The run completed. |
| `detect_failed` | The run failed. |
| `detect_cancelled` | The user stopped the run. |
| `detect_interrupted` | The run was active when the app closed. |
| `detect_run_s` | Sum of run times of the completed runs, in seconds. |
| `detect_video_s` | Sum of detected video lengths of the completed runs (the match range, or the full video), in seconds. |
| `detect_rallies` | Sum of the rallies that the completed runs found. |
| `detect_found_none` | Completed runs that found no rally. |
| `detect_fail_<reason>` | Failures by reason: `no_message` (the watchdog), `script` (an `@error` line of the script), `other`. |
| `detect_err_<kind>` | B-87, since 2.1.0. Failures by the kind of the error: `cpp_runtime`, `ort_load`, `tool_start`, `tool_blocked`, `bad_video`, `no_pictures`, `no_sound`, `no_models`, `work_folder`, `memory`, `disk`, `range` (the match range is outside the video or too short), `other`. |
| `detect_err_at_<step>` | B-87, since 2.1.0. Failures by the last step that started: `start` (before the first step), `media`, `audio`, `image`, `rallies`, `serve`, `deep`. |
| `detect_len_<b>` | Started runs by the detected length: `lt15m`, `15_45m`, `45_90m`, `90_150m`, `150mp`. An upper limit belongs to the range below it. |

- `detect_video_s / detect_run_s` gives the speed of the detection. Without the video length, the run time
  does not count either.
- `detect_len_<b>` of a run with a match range (approved by the author, 2026-12-28): from 2.1.0, it counts only the seconds
  that the run reads (the range and 60 s at each edge). 2.0.0 also added a share of the seconds outside the range, so
  2.0.0 and 2.1.0 are not comparable for these runs.
- `detect_rallies / detect_completed` gives the rallies per run; `detect_rallies / detect_video_s` the rallies for
  each hour.
- The app never sends the error text, a file name or a path: only the reason, the kind and the step from the fixed
  lists.
- The kind and the step (the author, 2026-12-27): on 2026-12-27, one user had 14 failed runs, and `detect_fail_script`
  did not tell the cause. Each failed run adds 1 to one `detect_err_<kind>` key and 1 to one `detect_err_at_<step>`
  key. The kinds are the codes of `DetectErrors` (`DetectAnalytics.errorKind`). The schema version and the notice
  version do not change, because the failure reason and the steps are already on the extended level. A Worker without
  the keys refuses the full summary (400), so deploy the Worker before the app release.
- Level: `detect_started`, `detect_completed` and `detect_failed` are essential since schema 5
  (notice version 4); the other detection keys are extended. The author: "we should have at least something for the
  essential analytics level to see how much people use it". `DETECT_ESSENTIAL_KEYS` (app, `AnalyticsSchema`) and
  `DETECT_ESSENTIAL_KEYS` (Worker, `counters.ts`) are the one place on each side for the level of a detection key.
  The reason and the balance are in `legitimate-interest.md`.
- The cockpit shows the runs per day from all sessions (the "Detection runs per day" chart), and the other
  detection tables from the extended sessions.

### Detection review accuracy

A198 (the author, 2026-12-15): how good the detection is on real videos. The lab videos do not show the variety of
real cameras, courts and sports, so the author needs this number from the users. A review is finished when all of
these are true (`RoughReview.finished`):

- the run has detected points;
- no automatic point is open (all are checked);
- no row that a rule of the run removed, and no gap item, is open;
- the user looked at (selected) 50 % or more of the detected points, in all opens of the review together. The point
  that the window selects when the review opens does not count as looked at, so "Accept all" with no look does not
  finish a review.

The app sends one result for each detection run. A finished review adds 1 to its `detect_rev_done_<sport>_<format>` key and 1 to one range key of each measure. All `detect_rev_*` keys are on the essential level (schema 5, notice version 4).

| Key | Meaning |
|---|---|
| `detect_rev_done_<sport>_<format>` | Finished reviews. `<sport>`: `tennis`, `padel`, `beach_tennis`, `table_tennis` (the sport of the project). `<format>`: `singles`, `doubles`. |
| `detect_rev_kept_<p>` | Kept detected points ÷ detected points. |
| `detect_rev_serve_<p>` | Sure serve reads that agree with the score ÷ sure serve reads. A read agrees when its side is the side of the score and its end agrees with the majority end of its game: the same check as the serve warning of the review. It does not tell if the read is the true server. |
| `detect_rev_back_<s>` | Points brought back from the declined list or the gap rows ÷ final points. |
| `detect_rev_added_<s>` | Points added by hand ÷ final points. |
| `detect_rev_bounds_<s>` | Kept points with the start or the end moved by more than 1 s ÷ kept points. |

- `<p>` (a share that is mostly high): `lt50`, `50_55`, `55_60`, `60_65`, `65_70`, `70_75`, `75_80`, `80_82`,
  `82_84`, `84_86`, `86_88`, `88_90`, `90_92`, `92_94`, `94_96`, `96_98`, `98_100`, `100`.
- `<s>` (a share that is mostly low): `0`, `0_1`, `1_2`, `2_3`, `3_5`, `5_7`, `7_10`, `10_15`, `15_20`, `20_30`,
  `30p`.
- The range rule: the share is in percent. `lo_hi` is [lo, hi): the lower limit belongs to the range, the upper limit
  to the range above it. `lt50` is [0, 50), and `30p` is 30 % or more. `0` and `100` are only the exact values, so
  `0_1` is above 0 and below 1, and `98_100` is 98 or more and below 100. (The app side, s2/review-accuracy, confirms
  this rule; a change goes here first.)
- A measure with no base (for example no sure serve read, or no kept point) adds no range key for that review.
- Never sent: the exact counts, the times, the points, the video, or an ID of the review or the project.
- The level: `REVIEW_KEYS` are in `DETECT_ESSENTIAL_KEYS` (Worker, `counters.ts`); the app side has the same list in
  `AnalyticsSchema`. `AnalyticsSchemaTest` compares the app list with `analytics-contract/v1/counter-keys.json`.
- The cockpit ("Detection accuracy") reads the keys of all sessions. The Worker gives the page only groups of at
  least 5 sessions: from the lowest range up, a range with fewer sessions joins the next range, and a small last group
  joins the bar before it. A sport format with fewer than 5 sessions shows as "All formats", and the small sports
  show together as "Other sports". The mean of each measure per sport uses the middle of each range (`lt50` = 25,
  `30p` = 40) and only the sessions with reviews of that one sport. The session IDs stay in the Worker.

### Detection steps

The author, 2026-12-18 (approved list of S4, for 2.0.0): how each step of the detection works, so that the author can
see where users stop, which pass is slow, and how the review is used. All keys are on the extended level only
(consent). They are in schema 5 and notice version 4, which changed in place before the first deploy. The app sends no
time in the video, no name, no error text, and no ID of a run, a review, or a project. A range key gets one count for
each run or each review; the other keys are sums.

| Key | Meaning |
|---|---|
| `detect_wiz_in_<step>` | A wizard step showed, also again after a return to the Detect tab or after the review. `<step>`: `earlier`, `notice`, `range`, `setup` (the Players step), `progress`, `result`, `failed`, `no_points` (`RoughWizard.Step`). |
| `detect_wiz_out_<step>` | The user left the wizard on this step: another tab, or the app closed (the author: an app close counts as left). |
| `detect_wiz_back_<step>` | The user clicked Back on this step. |
| `detect_wiz_s_<step>` | The active seconds on the step: the window is in front, somebody uses the app, and the Detect tab shows (the same rule as `tab_s_<tab>`). |
| `detect_wiz_mem_<level>` | New runs started on the Players step, by the computer check: `ok`, `bad` (below the minimum, "Proceed anyway"), `unknown` (the check did not end). |
| `detect_stage_s_<pass>` | Completed runs: the sum of the run time of each pass, in seconds (`stageSeconds` of result.json): `media`, `audio`, `image`, `rallies`, `serve`. |
| `detect_resumed` | Completed runs that continued after a stop (cached passes, or a part done before). |
| `detect_parts_multi` | Completed runs with more than one video file. |
| `detect_format_mismatch` | Completed runs where the people in the video do not agree with the chosen format (`format.mismatch`). |
| `detect_warn_<warning>` | Completed runs with a warning of the runner: `no_sound`, `no_court`, `few_courts`, `serve_failed`. Each kind counts once in a run. |
| `detect_court_<q>` | Completed runs by the share of serve rows with a court found (result.json `court.found ÷ court.rows`). |
| `detect_sure_<q>` | Completed runs by the share of rows with a sure serve (`serveSure`). |
| `detect_rows_h_<b>` | Completed runs by the rows for one hour of detected video: `lt20`, `20_40`, `40_60`, `60_80`, `80p`. |
| `detect_res_review`, `detect_res_again` | The action on the Result page: open the review, or start again. |
| `detect_res_left` | The user left the wizard on the Result page (also in `detect_wiz_out_result`). |
| `detect_rev_opened` | The review opened. The review closes when the user goes to another tab, and opens again on the return: each open counts. |
| `detect_rev_act_<act>` | Review actions: `accept`, `moved` (the start or the end), `deleted`, `added` (by hand), `restored_declined` (a possible point added), `restored_rule` (a point that a rule removed, brought back), `restored_gap` (a point added at a gap row), `gap_closed` (a row to check closed with no point), `dismissed` (a warning). Each action that Ctrl+Z can undo counts once; an undo does not count. The review of option B has no "Accept all" and no "Continue later" button, so they have no key. |
| `detect_rev_warn_<kind>` | Review warnings shown, once for each point and kind in an open: `side`, `end`, `ends_changed`. |
| `detect_rev_server_answered`, `detect_rev_server_skipped` | The answer to the first-server question. |
| `detect_rev_min_<b>` | Finished reviews by the active minutes of all opens (also in earlier app sessions): `lt5`, `5_15`, `15_30`, `30_60`, `60p`. |
| `detect_rev_left_<q>` | Each close of a review that is not finished (another tab, or the project or the app closed), by the share of detected points looked at in all opens. |

- `<q>`: `0`, `0_10`, `10_25`, `25_50`, `50_75`, `75_100`, `100`. The range rule of "Detection review accuracy"
  applies: `lo_hi` is [lo, hi), and `0` and `100` are only the exact values.
- The review time (the manager, 2026-12-18: across all app sessions): each open of the review adds its active
  seconds (the same rule as `active_s`, `ReviewActiveTime`) to `activeSeconds` of `review-stats.json`. A file
  from before has no value and loads as 0. The finished review sends the sum as one range. A share with no base (no row, no detected point) adds no key.
- `detect_court_<q>` needs the `court` counts of result.json. A result without them adds no court key.
- The code: the wizard, the review, and `DetectAnalytics` record the events (`AnalyticsEvent.DetectWizardStep` and the
  other `Detect*` step events). The Detect tab tells the wizard step that shows on the screen, or none (the review
  shows, or another tab), and a leave to another tab. `EnabledAnalytics` keeps the step, the time, and the leaves; the
  app close also leaves the step. `DetectAnalytics.runFacts` reads the
  run facts from result.json, and `runWarning` changes a warning text into its kind.
- The cockpit ("Detection steps") shows the wizard funnel, the pass time for one hour of video, the run warnings for
  each 100 completed runs, the Result page actions, and the review actions for each open of the review. The range bars use
  the 5-session groups of "Detection accuracy".
- All counter keys at the largest value are less than 10 KiB (310 keys since 2.1.0), so the Worker body limit is 16 KiB (was 8 KiB).

## Attributes

Decided on 2026-10-09 (B-44). The attributes are values of the session, as
`app_version` and `os_family`. Thus the cockpit can group the sessions by
them. The list is closed: `analytics-contract/v1/attributes.json`, and the
lists in `AnalyticsSchema` (app) and `attributes.ts` (Worker). The tests on
each side check the lists against the file.

| Attribute | Values | Meaning |
|---|---|---|
| `theme` | `dark`, `mid`, `light` | The theme setting. |
| `accent` | `default`, `custom` | `custom` if the user selected an accent color. Never the color. |
| `language` | The language list (below) | The language of the app interface. Both Spanish variants send `es`. The test language `qps` sends `en`. |
| `os_language` | The language list (below) | The Windows display language (`Locale.getDefault(Locale.Category.DISPLAY)`). Schema 4 and later. |
| `sport` | An array of `tennis`, `padel`, `beach_tennis`, `table_tennis` | The sports of the projects that the session created or opened, or of a sport change in the score settings of the Points tab. `[]` if there was no project. |

- The language list (B-11 E2, decided on 2026-10-10): the primary language
  subtags (ISO 639-1, lower case) of the Windows display languages, and
  `other`. It has `ar`, `bg`, `ca`, `cs`, `da`, `de`, `el`, `en`, `es`, `et`,
  `eu`, `fi`, `fr`, `gl`, `he`, `hi`, `hr`, `hu`, `id`, `it`, `ja`, `ko`,
  `lt`, `lv`, `ms`, `nb`, `nl`, `pl`, `pt`, `ro`, `ru`, `sk`, `sl`, `sr`,
  `sv`, `th`, `tr`, `uk`, `vi`, `zh`, and `other`. Thus a new app language
  needs no change of the contract or the Worker. The feedback report uses
  the same list.
- The app converts a locale to a value of the list with `Locale.ROOT` for the
  lower case. The old codes `iw` and `in` give `he` and `id`, and `no` gives
  `nb`. A language that is not in the list, an empty language (`und`), and
  the Windows pseudo-locales (`qps-ploc`) give `other`. The app never sends a
  value outside the list, because the Worker then refuses the full summary.
- Both levels send `language` and `os_language` (since schema 4). The legal
  basis of the essential level is legitimate interest
  (`legitimate-interest.md`). The other attributes need the extended level.
  A change to essential deletes the other attributes and the sports at once,
  as the extended counters. The two language attributes stay.
- The cockpit shows a language only when it has at least 5 sessions in the
  period (or in the week). Smaller languages count as `other`. A group with
  fewer than 5 sessions does not show. Sessions of older builds have no
  language: the cockpit shows them as "unknown".
- `theme`, `accent`, and `language` have the value at the time of the send.
  No counter for a change. After a change from off to a level, the new session
  gets the current settings.
- `sport` is an array, so that a third sport needs no new design. The app
  sends each sport one time. The Worker refuses a sport two times and stores
  the array in the order of the list. Thus `["padel", "tennis"]` and
  `["tennis", "padel"]` are one group in the cockpit.
- The Worker refuses an unknown attribute or value with 400. To add one,
  change the three lists, the cockpit names, and the privacy notice. Deploy
  the Worker before the app release.

## Code structure

### Features and the architecture rule

`docs/architecture-rules.md` says that only `app` and `ui.privacy` can use
`analytics`. The features must record actions. Change the rule:

- Feature packages can import only `Analytics` and `AnalyticsEvent` (with
  its enums). A guard test checks this.
- Features get `Analytics` from `app` through the constructor. The default
  is `DisabledAnalytics`, so tests do not change.

### Events

`AnalyticsEvent` stays a sealed class. Change the subtypes to match the
counters, for example `TabOpened(tab)`, `PointAdded`,
`ExportFinished(encoder, outcome, runMs, videoS)`. Features never see
counter keys. `EnabledAnalytics` converts each event to counter changes.

### Where to record

| Action | Place |
|---|---|
| Tab opened | `goTo` in `SwingApplicationFactory` (the `app` package). `goTo` gets a `byUser` flag. Only user clicks on the sidebar buttons set it. The startup `doClick` does not set it. |
| Tab time, `active_s` | `SwingApplicationFactory`: `goTo` and a listener of the active window. `AttendedClockFeed` tells `AttendedClock` the inputs and the playback. |
| Uncaught errors | The default handler in `SwingMainApp.kt` |
| Running exports at exit | `windowClosing` in `SwingApplicationFactory`, with data from `RenderQueueManager` |
| Help opened | `showHelp` in `SwingApplicationFactory` |
| Project created or opened, video open failed, sport of the project | `DefaultProjectsPresenter` |
| Sport change of a project | Points tab, the score settings result |
| Theme, accent, language | `SwingApplicationFactory`, at the start and on each theme change |
| Point added, deleted, favorited | `PointsDispatcher` or the Points tab |
| Comment added | `CommentDispatcher.create` or the Points tab |
| Score recorded | Points tab |
| Color, crop or rotation changed | The Colors and Transform sub-tabs of Colors & Transform, user input only |
| Export started and result | `RenderQueueManager`: `RUNNING` and `finishRequest`. Use a small listener with only the facts above, not `RenderJob`. |
| Detection run started and result (A196) | `DetectAnalytics` (the `app` package): a listener of `DetectRunner` states. The exit (`beginAnalyticsExit`) counts an active run as interrupted before the runner stops. |
| Review finished (A198) | `RoughReview.finishStats` at the close of the release review: the event `DetectReviewDone` with the percents of `ReviewTally`. The rule of a finished review is in "Detection review accuracy" (`RoughReview.finished`). One send for each run (`autodetect/review-stats.json`). The serve measure is "the serve read agrees with the score", not "the read is the true server". |

### Desktop classes

- `SessionCounters`: thread-safe counters. It creates the JSON body.
- `EnabledAnalytics`: owns the session, the counters, the active-time clock,
  and the 5-minute timer. `beginFinalSend()` starts the last summary.
  `close()` waits for that send until the 500 ms limit. Without
  `beginFinalSend()`, `close()` sends nothing.
- `AnalyticsController.start()` starts the session with the saved level.
  `choose(level)` saves the choice and calls `setLevel` on the running
  session. `close()` stops delivery and does not change the choice.
  `AppServices.close()` calls `close()` at each exit.
- `windowClosing` calls `beginFinalSend()` in place of the `SessionEnded`
  event. See "Exit sequence".
- `AnalyticsPreferences` stores the level choice, the session count, and
  the open-session flag. It stores no counters and no session ID.
- `JdkAnalyticsTransport` sends one summary and returns the status.
  `EnabledAnalytics` waits for the final send until the 500 ms limit and
  stops after a 410 response (changed on 2026-10-03, B-9 decision 9).
- The HTTP client uses the default proxy selector, and `main` sets
  `java.net.useSystemProxies=true`. Without this, users behind a proxy send
  nothing and see no error.
- Local logs contain only the status class and the count of sends. They do
  not contain request bodies or the session ID.

## Worker and database

- `POST /v1/session` only. Other routes return 404. The checks are in this
  order: kill switch (410), method, content type (415), size (413, limit
  16 KiB since the detection steps, 2026-12-18), JSON and schema (400). The full order is B-9 decision 6.
- A summary with an old `schema_version` gets 410. Thus an old app stops
  sending after we remove support for its schema.
- Success returns 204 with no body.
- A D1 count row for each hour limits the requests from one IP address, as
  in the feedback Worker (changed on 2026-10-03, see
  `docs/analytics/b-9-tasks.md`, decisions 2 and 3). The Worker does not
  store or log the IP address.

Table:

```sql
CREATE TABLE analytics_session (
  session_id TEXT PRIMARY KEY,
  first_received_at INTEGER NOT NULL,
  last_received_at INTEGER NOT NULL,
  schema_version INTEGER NOT NULL,
  notice_version INTEGER NOT NULL,
  level TEXT NOT NULL DEFAULT 'extended',  -- migration 0002
  app_version TEXT NOT NULL,
  os_family TEXT NOT NULL,
  snapshot INTEGER NOT NULL,
  final INTEGER NOT NULL,
  duration_s INTEGER NOT NULL,
  active_s INTEGER NOT NULL,
  counters TEXT NOT NULL CHECK (json_valid(counters) AND length(counters) <= 4096),
  attributes TEXT NOT NULL DEFAULT '{}'  -- migration 0003
    CHECK (json_valid(attributes) AND length(attributes) <= 1024)
);
```

- The Worker inserts the first summary. It updates the row only when the new
  `snapshot` is higher (`ON CONFLICT ... DO UPDATE ... WHERE`).
  `first_received_at` does not change.
- The Worker rounds `first_received_at` and `last_received_at` down to the
  hour. Thus the server also keeps no exact clock time.
- The daily cron deletes rows with `last_received_at` older than 90 days.
- The cockpit and `queries/attributes.sql` group the attributes with
  `json_each`. An array value groups as its JSON text.
- SQL files in `analytics-worker/queries/` answer the three questions. Run
  them with `npm run query -- queries/<name>.sql` in `analytics-worker`. There is
  no dashboard. Exclude `app_version = 'synthetic-smoke'`.
- The queries do not use `final = 0` as a crash count. They use
  `unclean_exit`. The cockpit shows the crash keys (B-67) in "Errors".

## Privacy notice

- The notice is a page of the landing site (B-10). Thus the landing site
  must be live before the first release with analytics. The build gets the
  page URL through `-AnalyticsPrivacyUrl`, so the app code does not depend
  on the site.
- A page with the notice version, the effective date, the full counter list,
  what the app does not send, Cloudflare as the processor, D1 in the EU
  jurisdiction, the 90-day deletion, how to turn off analytics, and the
  contact e-mail.
- The page also tells about the version check request to GitHub
  (`docs/licensing/build-expiry-spec.md`). That request is separate from the
  analytics consent.
- The consent dialog and the Privacy page link to it. Change the "Collected"
  text of the Privacy page to "Counts of the tabs and features you use,
  export results, session length, app version, and OS family". Since B-44,
  the text also names the theme and accent settings and the sports of the
  projects. Since B-11 E2, the essential text names the app language and the
  Windows language.
- Change the consent dialog text from "anonymous product events" to
  "anonymous usage counts".
- The page tells that data already sent stays for a maximum of 90 days after
  the user turns off analytics. We cannot delete it on request, because no
  value links a row to a user. Cloudflare receives the IP address to deliver
  the request. The Worker does not store it.
- At the first launch, show the Help overview after the user answers the
  consent dialog. At this time, both windows open together.

## Build and release

- `Build-AppImage.ps1` gets `-AnalyticsEndpoint`, `-AnalyticsPrivacyUrl`, and
  `-AnalyticsNoticeVersion`. It adds the three JVM properties only when all
  three are given.
- `Validate-AppImage.ps1` refuses an image without the three valid
  properties. A local build can give `-AllowNoAnalytics` (decided on
  2026-10-03).
- The release workflow passes the three values from GitHub variables. They
  are not secrets. The workflow does not deploy the Worker.
- Add to `release-checklist.md`: the privacy URL opens; the Worker returns
  204 for a synthetic summary; a fresh install shows the consent dialog; an
  essential row appears in D1 at the start; after "Send extended", the row
  changes to extended within 5 minutes; the deployed Worker knows all counter
  keys of the release.

## Tests

- Contract fixtures (`analytics-contract/v1`): valid and invalid summaries.
  The Kotlin tests and the Worker tests both read them.
- Kotlin: counter key list, JSON body (`app_version` is `BuildInfo.VERSION`,
  see `VersionSourceTest`; all `app_version` values are valid), timer and "send only if changed" (an
  idle app does not send), active time stops when the window is not active or nobody uses the app,
  the exit sequence and the 500 ms limit, no send after disable, consent
  stays enabled after `close()` (done), `unclean_exit` and the session
  bucket, stop after 410, daemon threads, and one test for each place in
  "Where to record".
- Worker (vitest with a fake D1): each status code, upsert only with a higher
  snapshot, kill switch, retention, times rounded to the hour, no IP
  address or headers in stored values, and all `app_version` values (also a
  missing one) are accepted and stored as described in "Wire format".
- A guard test for the new architecture rule.

## Work order

1. Contract fixtures, the counter list in Kotlin and TypeScript, the Worker
   validation and the Worker tests.
2. Client: `SessionCounters`, `EnabledAnalytics` with the timer, the active
   time and the final send, transport changes, the session count and the
   open-session flag. Remove the buffer, the envelope and the sequence
   numbers.
3. Record actions in the features. Add the exit sequence. Change the
   architecture rule.
4. Worker: migration, upsert, rate limit, retention, SQL queries.
5. Privacy notice text (for the landing site), dialog and page text, the
   Help overview after the consent dialog, build parameters, release
   checklist.
6. Manual deployment by the operator: D1 in the EU jurisdiction, Worker
   deployment, synthetic test, then turn on ingestion.
