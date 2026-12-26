# S5: the court rule of the far player in the app, singles (2026-12-26)

State: code and unit tests done; the small run is planned (this section is written before the run).
Kind: quick check in the app path (facts: which person is the far player; and the effect on the serve reads).
Branch: s5/court-app (from origin/master). The rule (RoughServe.nearFar with a court map) comes from 9800614f
(S5 T3, s5-t3-court-player.md on s5/court-player). Fix 1 and the 4/s quick look are not here (s5/quick-look-4).

## What changed in the app

- Serve step (RoughServeStage), singles: the court of each row, as for doubles (CourtDetect at the file start,
  CourtTrack.rowAt for each row). With a trusted court, the far player of the first pass (RoughServe.singles) and of
  the second pass (the anchors of RoughServeDense) is the far candidate nearest to the doubles court, then nearest to
  the middle. No trusted court: the rule of the middle, as before. A fault of the court code in singles gives no
  court (a warning in the log), so the serve step keeps working.
- Deep search (RoughDeepSearch), singles: the trigger pass (Tracker) and the dense read take the far player by the
  same rule, with the most common trusted row court of the file (courtsOf). Doubles: no change.
- METHOD "deep-v4: ..._farcourt": the saved parts of older runs are not used. The serve step has no saved parts.
- Users of Output.courts: OnnxRoughRunner.serveWarnings (doubles only, by the format of the settings: no change);
  courtJson (the "court" field of result.json) now uses the format of the step, so singles have no "court" field,
  as before; RoughDeepSearch.courtsOf and storeKey (now also singles: the key changes with the court).
- CPU only: the court code is Kotlin (no model, no native library).
- Lab hook: RoughServeStage.run(dense = ...) gives the 2 players of each second-pass picture (default: nothing).

## Saved data, no run

- Igor (m1116): the saved people of the app serve step (a_poseapp/app_m1116.json, 202 rows, 606 pictures) with the
  lab court (data/m1116/court_track.json). Script: tools/auto-analysis/court_app/rows_saved.py. The replay of the
  rule of today gives the saved read in 202 of 202 rows. The court rule changes the far player in 0 pictures, so
  0 rows can change in the first pass. The second pass (rows with no sure read) has no saved people: not checked.
  The people vote of Igor's app run: 1 % of the row starts have 2 or more far candidates.
- Yana (m1220): no saved people of the serve step rows, and no lab court. Her app run (a_step/full/m1220_s0.1):
  24.5 % of the row starts have 2 or more far candidates. So the court rule can change many of her rows, and only a
  run can show which.
- The deep search: the saved runs have only the 2 picked players of each picture, not all candidates. Not usable.

## Plan of the small run (the manager's GO: one run, not more than 5 minutes)

1. Hypothesis. In the app path, the court rule makes the far player of Vika's 4 marked far serves (51:36.4,
   51:39.1, 51:58.4, 52:05.2) the server, and it makes no server end of Yana that is right today wrong. It is false
   if one of the 4 serves has a far player outside the court in its pictures, or if one right read or find of Yana
   becomes wrong.
2. Expected result (guess from the T3 lab result and the people vote; noise: the models give the same people on a
   repeat, so a changed pick is no noise; times about 10 %):
   - Vika: 4 of 4 serves have the far player inside the doubles court (feet at most 0.5 m outside, court y 9 m or
     more) in each app picture from 2.0 s before to 0.3 s after the contact. Today (the master build, deep search
     part): the gap serve 51:58.4 has the spectator as the far player.
   - Vika, found serves (apart from the far player): the second pass and the dense read use ON 0.70, and Vika's
     wrists stay at 0.58 to 0.69. Guess: the first pass (UP 0.5) reads 1 of the 2 rows as a far serve; the deep
     search does not find 51:58.4.
   - Yana, 34 rows (10:00 to 26:40): the far player changes in 2 to 5 rows; the read changes in 0 to 2 rows;
     right today and wrong now: 0 (limit: 0). Today: 28 right, 0 wrong, 6 not known (no read, or no truth end).
   - Yana, the 9 deep finds of today (6 points: #12, #71, #73, #100, #102, #153; 3 false), each in its own window
     (10 s before the group to 8 s after the toss): 8 or 9 of 9 come back with the same end; a right end that becomes
     wrong: 0 (limit: 0).
   - Court time: 0.5 to 1.5 min for each hour of video (the lab calculation of T3: 0.7 to 1.3).
3. Impact. Pass: the branch can go into master; the search stops following a spectator in singles. A wrong end: look
   at the pictures, and limit the rule (for example to the far half) before a merge. The arm limit (ON 0.70) is a
   separate question: a right far player does not make a found serve.
4. What is run.
   - Code: s5/court-app (commit in the record below), snapshot D:/bananashot-lab/ws/s5/courtapp/classes. Today: the
     master build of the deep search speed-ups (a_speed/s12, 35594a31; the serve and deep code of master).
   - CourtAppCheckMain (new, test code): the serve step on the context rows that touch the row ranges, then the deep
     search on the gaps cut to the gap ranges. DeepSpeedCheckMain of s12 for today's deep search on Vika.
   - Inputs: ws/s5/a_base/ctx_m1015.json (Vika, D:/PXL_20261015_1_Vika.mp4, the FIT6 rows, no reads);
     ctx_m1220.json (Yana, D:/PXL_20261219_1_Yana.mp4, the rows and reads of her app run of 2026-12-24).
   - Vika: rows and gaps 3086 to 3131 s (51:26 to 52:11). Yana: rows 528 to 1600 s (34 rows); the gaps of the 9 windows.
   - Truth: Vika: labelServes of serve_truth.json (ws/s4/serve), 4 far serves. Yana: the user's points (truth.py,
     m1220 is held out: count only), the server end of the point that holds the row start + 1 s or the toss.
   - Igor: not run (0 rows can change in the first pass on the saved data).
   - Stop rules: the run stops at 5 minutes (limit.py), at the STOP file before each part, and at a part that fails.
     The first part (today on Vika) has a known answer: a far player outside the court near 51:58.4. I check it after
     the run (the whole run is shorter than a check pause); if it is not so, the Vika part is not comparable with the
     lab.
   - Cost: about 4 minutes of CPU and GPU under the heavy lock (TIME, because the court time is measured).
