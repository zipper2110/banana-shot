# S5: the court rule of the far player in the app, singles (2026-12-26)

State: code and unit tests done; the small run ran (2026-12-26); the Yana part gave no data (see the result).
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

## Result of the small run (2026-12-26 13:26 to 13:31, alone under the heavy lock, TIME)

Code: 7bf48dd7 (snapshot ws/s5/courtapp/classes); today: a_speed/s12. Log: ws/s5/courtapp/small.log. Score:
tools/auto-analysis/court_app/score_small.py, output ws/s5/courtapp/score_small.json.

**Warning: the Yana part gave no data.** The 5-minute limit stopped the run in her deep search part. Her serve step
(34 rows) was done, but the lab main wrote its output only at the end, so nothing of Yana is saved. This broke the
rule "save the result of each part at once". The lab main now writes after the serve step and again after the deep
search (not run yet). A new start needs a new GO, because the run used the 5 minutes.

Run lines: today on Vika 32.9 s; new on Vika 61.0 s (serve step 30.4 s, of it court 6.6 s; deep search 6.6 s);
Yana from 13:27:55, the serve step 13:28:32 to 13:31:19 (167 s for 34 rows), then the limit.

5. Actual result (Vika, 51:26 to 52:11; truth: the 4 far serves of labelServes; the far player of each app picture
   from 2.0 s before to 0.3 s after the contact):

| Serve (contact) | Today: pictures, far player in the court | New: pictures, by the written limit | New: the pictures outside the limit |
|---|---|---|---|
| 51:36.4 (fault) | 1, 0 (the spectator, 81 m by the court map) | 27, 26 | 51:34.5: 0.6 m behind the far baseline |
| 51:39.1 | no picture | 23, 23 | none |
| 51:58.4 (fault) | 4, 0 (the spectator, 16 to 98 m) | 4, 3 | 51:56.5: inside the court, court y 6.9 m |
| 52:05.2 | no picture | 25, 18 | 52:03.2 to 52:03.9: inside the court, court y 8.9 m |

   - The written limit (at most 0.5 m outside and court y 9 m or more) passes for 1 of 4 serves. All 9 pictures
     outside it have a far player 0.0 to 0.6 m outside the court, never the spectator. In the second pass and the
     tracker the box is the grown crop box (GROW), so its bottom is lower and its court y is smaller; the detector
     boxes of the same player in the first pass are at court y 11.3 to 12.5 m. The far player moves from y 6.4 m to
     9.8 m from 51:55.5 to 51:57.5 (the server walks back to the baseline). The frame of 51:34.5 shows the court
     pick as the far player with the racket behind the baseline and the pick of today as a seated spectator in the
     stands.
   - Found serves (apart from the player): row 51:35 reads "far, ad" (point #77: far, ad: right). Row 52:03 has no
     read; the gap serve 51:58.4 has no find (no trigger). The highest wrist of the server in the new pictures: 0.63,
     0.71, 0.15 and 0.63. The dense toss needs ON 0.70: only 51:39.1 reaches it. Row 51:13 (point #76): no read, with
     the same far player in both rules.
   - Today's read of the Vika rows: not measured (the old serve step did not run).
   - Court time (calculated from the saved doubles runs of the same court code, a_courtapp, 2026-12-14: m1001 78.4 s
     for 214 rows, m1016 73.0 s for 210 rows, about 0.35 s for each row): Igor 86 rows each hour, 0.5 min for each
     hour; Yana 103 rows each hour, 0.6 min for each hour. Vika's 3 rows took 6.6 s (mostly the start detection).
     Not measured on Yana (no output).

6. Interpretation.
   - Vika: the court rule gives the far player, and today's rule gives the spectator, in each picture near the 4
     serves. The written limit fails for 3 serves only because of the court y of the grown crop box and one
     picture 0.6 m behind the baseline; the player is the same. So the limit was too narrow for the crop boxes. I
     do not change it after the result: by the written limit the hypothesis is false for Vika (1 of 4); by the
     player it is not false (4 of 4).
   - The arm limit is a separate cause: with the right player, 1 of 4 serves is read (the row of 51:35), and the
     wrists stay under ON 0.70 except at 51:39.1.
   - Yana: not decided (no data).
   - Side finding (not proven): Yana's 34 rows took 167 s, 4.9 s for each row; her app run of 2026-12-24 took 2.9 s
     for each row. The court is about 0.35 s for each row. The second pass costs about 7 s for each row (Vika). More
     rows in the second pass (rows with no sure read in the first pass) can be the cause, and that can mean lost
     reads. Cause not known. The next Yana run shows it (stepPictures, secondPass, the reads).

7. New knowledge. In the app path, the court rule removes the spectator from Vika's far player. The court y of a
   crop box is 2 to 3 m smaller than that of its detector box, so a limit on the court y must use the detector box.

8. Action points.
   - Before a merge: the Yana run again (her 34 rows, serve step only, about 4 minutes with the probe), with the
     output of each part saved at once, to check the reads that are right today and the second-pass count. It needs
     the manager's GO.
   - Igor: not run (0 rows change in the first pass on his saved people).
   - Not checked: today's serve step on the Vika rows; the second pass of Igor; the deep search of Yana and Igor.

Gate 3: the run was the planned one (the same inputs, code and limit); the Yana part stopped (above). Recount by hand:
the picture 51:34.5 (frame), and the read of row 51:35 against point #77. No other load: the TIME lock was held.
Verdict: partly reliable. Valid: the far player of Vika's 4 serves (new and today), the read of row 51:35. Not
valid: all Yana numbers, the court time (calculated, not measured).

## Yana's 4.9 s for each row: the saved data (2026-12-26, no run)

The manager asked for the second-pass count in her first 34 rows (528 to 1600 s) from the saved runs.

- The run of 2026-12-24 (ws/s5/a_step/full/m1220_s0.1, build ee4d517a, 528 to 6076 s, 159 rows): the serve step
  took 462.9 s. Its log has "Serve second pass: 61 rows (57 sure)". From the progress lines (the first pass is 0 to
  40 %): the first pass took 116 s (0.73 s for each row), the second pass 347 s (5.7 s for each row of the second
  pass). 61 of 159 rows (38 %) had the second pass.
- ws/mgr/rel20/runs/yana_master (2026-12-26, master): the serve step took 454 s; the first pass 111 s, the rest 343 s.
  Its log has no second-pass line.
- Neither run saves which rows had the second pass (result.json has only the final read and "serveSure"; the
  context has no first-pass flag). So the count in the first 34 rows is not in the saved data. **Cause not known.**
- Calculated, not measured: with 0.73 s (first pass) and about 0.35 s (court) for each row, 167 s needs about 23 of
  34 rows (about 68 %) in the second pass, against 38 % in the full match. This is a possible cause only.
- CourtAppCheckMain now writes for each row "ctx" (the read of today), "read" and "sure" (the new read), "second"
  (the row had the second pass), and the list "secondRows". So the next Yana run answers both questions.

## Yana's rows with the court rule off and on: the plan (written before the run, 2026-12-26)

The manager's GO (the user said yes to up to 8 minutes of the PC): this run only, the serve step only.

1. Hypothesis: on Yana's 34 rows (528 to 1600 s), the court rule makes no server end wrong or lost that is right
   with the rule off. Second question: does the rule cause more second-pass rows (the 4.9 s for each row)?
2. Expected result:
   - The known part: the reads with the rule off equal the reads of today (the run of 2026-12-24) in 34 of 34 rows.
     The serve step code did not change since then, except the court rule. If not: stop, no conclusion.
   - Server ends: 0 rows that are right with the rule off become wrong or lost with it on (a guess: the rule changes
     the far player only where 2 or more far candidates are present, 24.5 % of her row starts).
   - Second pass (a guess): 20 to 24 rows with the rule off (the 167 s of the last run, with the rule on, needs about
     23); with it on, between 0 and 4 rows more than off. If on has 5 or more rows more: the rule causes the share.
   - Time (calculated): about 35 s start and model load and about 150 s (off) or 165 s (on) for the rows; the court
     about 0.35 s for each row (about 12 s). Both parts together about 6.5 min.
3. Impact: a right server that becomes wrong stops the merge of the court rule (the manager's stop rule). The second-
   pass count says if the rule costs time.
4. What was run: tools/auto-analysis/court_app/run_yana.py (both parts: yana_off with "nocourt", then yana_on), class
   snapshot of s5/quick-look-app in ws/s5/courtapp/classes_app (COMMIT.txt), context ws/s5/a_base/ctx_m1220.json (the
   rows and today's reads of the run of 2026-12-24), video of the context. Truth: truth.py points of m1220 (the user's
   marks, count only: held out). Match rule: a row's point = truth.point_at(row start + 1 s); right = the read server
   end equals the point's serverNear. Score: score_yana.py. Output: yana_off.json and yana_on.json, each written
   after its serve step (a part is the smallest saved unit; the rows of a part are not saved one by one).
   - Limits: limit.py 8 min for both parts, alone under the heavy lock (TIME). The STOP file stops it before a part.
     No new start after a fault.

### Result: stopped, no data (2026-12-26 14:13:48 to 14:16:00)

- The run got the heavy lock (TIME) at 14:13:48. At 14:14:29 the models loaded on the CPU, not on the GPU:
  "saved self-test: the app stopped while this GPU loaded or ran the model".
- Cause: the small run of 13:26 was stopped by limit.py at 13:31, while the GPU ran the models of the deep search. That
  left the run mark of the GPU self-test in the lab app data (ws/s5/a_grid/appdata/ort/running). The next start (this
  run) saw the mark and saved "not ok" for yolox and hrnet, so it used the CPU.
- A CPU run is not the planned run: the times are not comparable, and the 34 rows on the CPU would not end in 8 min.
  So I stopped it at 14:16:00 (2.2 min of the 8 min). No part ended; there is no output (yana_off.json is missing).
- Fix for a new start (done, my lab folder only): the 2 "not ok" entries are removed from
  ws/s5/a_grid/appdata/ort/self-tests.json (backup: self-tests.before-fix-20261226-1416.json). The next start tests
  the GPU again (a few seconds).
- Learned: a stop by limit.py while the GPU runs a model makes the next run use the CPU. Each run of this kind must
  check the engine line ("ONNX model yolox: webgpu") in the first minute. A new start needs the manager's GO.

### New start (the manager's GO, 2026-12-26; written before the start)

- Change of the plan: the first 22 of the 34 rows (528 to 1165 s, the row of 1154.0 is the last), the rule off and
  then on, the same rows. Reason: 5.8 min are left of the user's 8 min; 22 rows (calculated about 4.8 min) keep a
  reserve, so that the limit does not stop the run while the GPU runs a model (that leaves the GPU mark again).
- Limits: heavy_lock (TIME) -> limit.py 5.8 min -> run_yana.py both 528-1165 162. The first part over 2.7 min (162 s):
  stop before the second part. In the first minute the engine lines must say webgpu for yolox and hrnet; if not, stop.
  No third start.
- Predictions as above, scaled to 22 rows: rule off = today's reads in 22 of 22; 0 right ends become wrong or lost;
  second pass with the rule off 13 to 16 rows (a guess, the share as above), with it on 0 to 3 rows more.

### Result of the new start (2026-12-26 14:19:13 to 14:24:28, alone under the heavy lock, TIME, build 10e28428)

Engines: yolox and hrnet on webgpu in both parts (self-test again in part 1). Part 1 (rule off) 136.7 s, under the
162 s stop limit; part 2 (rule on) 178.3 s; RUN_RC 0, the limit did not stop it. Score: score_yana.py, score_yana.json.

| Yana, first 22 rows (528-1165 s) | Rule off | Rule on |
|---|---|---|
| Reads equal to today's reads | 22 of 22 | 22 of 22 |
| Server end right (17 rows with a user point) | 17 | 17 |
| Rows of the second pass | 12 (the same rows) | 12 (the same rows) |
| Serve step | 99.6 s (4.5 s for each row) | 139.8 s (6.4 s for each row) |
| Court time | 0 | 45.6 s |
| First pass | 16.7 s (0.6-1.3 s for each row) | 60.6 s (first row 34.4 s, the others 0.9-1.4 s) |
| Second pass | 77.9 s (5.6-9.3 s for each row) | 76.7 s (5.4-9.2 s for each row) |

- Stop rule: no row that is right with the rule off is wrong or lost with it on. No read changes from off to on.
- The far player changed in 3 first-pass pictures, all in the row of 13:23 (point 10, near server, ad, right in both).
  I looked at the picture of 13:23.9: the rule of the middle takes a spectator in the stands (88 m outside the
  court), the court rule takes the far player at the baseline (0.0 m outside). The read does not change, because
  the server is the near player.
- Predictions: the known part right (22 of 22); 0 right-to-wrong right; second pass 13 to 16 rows wrong (12); the
  rule adds 0 to 3 second-pass rows right (0); the time of the rule off right (about 97 s calculated); the court
  time wrong (0.35 s for each row predicted; measured: about 33 s once at the first row, then about 0.5 s for each
  row).
- The 4.9 s for each row of the run of 13:28: explained. The court rule adds the court start (about 33 s, once for
  each file) and about 0.5 s for each row; it adds no second-pass row. The first rows of Yana have more second-pass
  rows (12 of 22, 55 %) than the full match (61 of 159, 38 %).
- Calculated for a full match (not measured): the court in singles costs about 33 s + 0.5 s for each row; Yana (159
  rows, 92 min) about 113 s, about 1.2 min for each hour of video (the estimate of 0.6 min before was too low).
- Verdict: reliable for these 22 rows (the known part matches, both parts on the GPU, one recount by hand: the row
  of 15:47, point 16, far server, deuce in both). Not checked: the other 12 of the 34 rows; Igor's second pass; the
  court time of a full match (measured).
