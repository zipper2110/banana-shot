# S5: the deep search against a baseline that is not optimized (plan and predictions, 2026-12-24)

Task: gap-program.md on auto-detect, row "Compare the deep search with a baseline that is not optimized (user)".
This file is written and pushed before the first heavy run. I do not change the predictions after the first run.
This is a measurement: no parameter is tuned. m1220 and m1116 are held out: they are only counted.

## 1. Hypothesis

The deep search of today (the trigger pass on the keyframes with the tracked boxes, then the dense read) finds most
of the serves that a full people search on each picture finds. The serves that it loses are mostly far serves that
get no trigger, because the tracked box is not on the player or the player is not found.

## 2. Expected results (predictions)

Part A (the tracker on all app gaps of m1220 and m1116; seconds since the last search):

1. The search plan is 7 s and 4 s, not 6 s and 3 s. The keyframes of these 60 fps videos are 0.9998 s apart, so
   6 keyframes after a search the time is 5.999 s, under the limit of 6 s - 1e-6. At least 90 % of the planned ranges
   last 7 s, and at least 90 % of the early ranges last 4 s. (The light check showed this on the first 3 gaps of
   m1220.)
2. Confidence (crop pose score) of the near player: median 0.80 or more at each second 1 to 6; P10 0.5 or more.
   Far player: the median at 5-6 s is at least 0.05 lower than at 1 s; P10 at 6 s is 0.4 or less.
3. An early search cuts short 50 to 80 % of the planned ranges. Most are "missing" (the search did not find a
   player), fewer are "lost" (a crop score under 0.3).
4. Ranges with 1 or more confidences under 0.3: 10 % or less of the planned ranges, 30 % or more of the early ones.
   20 to 50 % of the values under 0.3 come back to 0.3 or more before the next search.
5. Pictures with no value (the search did not find the player): far 25 % or more, near 15 % or more.

Part B (fragments of 15 s; the baseline = all people on each picture, no tracking, then the same toss, side and
filter rules):

6. Work seconds for each video second: the baseline on each frame 15 to 19, at 10 pictures/s 2.5 to 3.5; the app
   0.15 to 0.35 (with the model load of each fragment; the full matches of today: 0.15 to 0.17).
7. Known missed points (23): the app finds 15 to 19. The baseline on each frame finds as many or more; at 10/s the
   same as on each frame (difference 1 or less); at 4/s 1 to 3 fewer; at 1/s 30 % or less. "Toss elsewhere" (an
   earlier raised arm gives the first episode of the fragment) on 2 to 5 fragments.
8. Normal serves as if missed (60): the app finds 70 to 85 % (singles near 13-15 of 15, singles far 10-13, doubles near
   11-14, doubles far 8-12). The baseline at 10/s finds 3 or more serves more than the app. "No trigger" is the step of
   at least half of the app losses, mostly far serves.
9. No serve (30 fragments, 450 s): the app gives 0 to 2 finds; the baseline at 10/s gives 1 to 5.
10. The tracked box is on the same person as the baseline: 95 % or more at 0 s; at 6-7 s 85 % or more for the near
   player, 75 % or more for the far player (lower in doubles).
11. Time with no player: for the near player at least half of it near the frame edge; for the far player mostly
   elsewhere.
12. Confidence in the serve window (point start - 3 s to + 1 s): baseline median 0.80 or more near, 0.75 or more far;
   the app crop within 0.05 of it when the box is on the same person.
13. Replay of other search plans (the copy of the tracker, lab only): a search at once after a missing or lost player
   gives 0 to 2 more serves with a trigger and 30 to 60 % more detector calls; a search each 3 s gives 0 to 2 more and
   40 to 80 % more calls.

## 3. Impact

If the baseline at 10/s finds 5 or more of the 83 serves that the app loses, the trigger pass (tracking and search
plan) is the main loss, and a better trigger pass can raise the recall of the missed points. If it finds 2 or fewer,
the deep search is near the limit of the toss rule, and more recall must come from the rule or from other data. The
cost numbers say how much time a better plan can use.

## 4. What is run

Code: branch s5/deep-baseline (from master 70c84077), test code only, no app code change:
- DeepBaselineLabMain (modes gaps, track, check, frag) and DeepBaselineReplayMain (no models);
- the copy of the tracker in DeepBaselineLabMain.LogTracker has the same steps as RoughDeepSearch.Tracker. The run
  starts with a check: the app and the copy on 10 gaps of m1220 must give the same people on each picture (the light
  check: 3 gaps, 62 of 62 the same). Else the run stops.
- Lab scripts in D:\bananashot-lab\ws\s5\a_base: plan.py (contexts, fragments, seed 20261224), blocks.py (time and
  blocks), loop.py (the run), partA.py and partB.py (the scores).

Contexts (all rows of the deep search input with their serve reads, as in the app):
- m1220, m1116: the full runs of today (build ee4d517a, stage 2 of speed test 1, step 0.1 s). The gaps of the app code
  on this input are the same as in the runs: m1220 159 gaps (3530 s), m1116 202 gaps (5028 s).
- m1016 (doubles): the app run of 22 Dec (ws/s5/a_drive/m1016); 219 gaps (4186 s), as in that run. The court: the most
  common row court (a_card/court_m1016.json).
- m1001 (doubles): the app rows and serve reads of 18 Dec (a_wrist/replay_m1001.json), court a_card/court_m1001.json.
- m1015, m1021, m1030 (1 fragment each): the FIT6 rows with no serve reads, so the fault rules cannot act there.

Part A: the trigger pass of the app on all gaps of m1220 and m1116 with the log (each search with its reason; each
picture and player: time, seconds since the search, confidence, crop box, keypoints).

Part B: 113 fragments, from the point start - 8 s to + 7 s (15 s):
- miss (23, each frame = 60/s): the 21 review cards (page/miss.js) and m1220 #102 and #104 (the m1220 points that the
  app of today does not have as rows: 12, 28, 33, 71, 73, 100, 102, 104, 153; the cards add 74 and 149). 9 of the 23
  have a row in the context now; that row is taken out (as if missed).
- serve (60, 10/s and the keyframes): marked points with a kept app row, by the seed: 15 near + 15 far singles (m1220,
  m1116), 15 near + 15 far doubles (m1016, m1001). The end of a doubles serve is the sure read of the app row, because
  the truth has no ends for doubles. The row of the point is taken out of the input (as if missed).
- empty (30, 10/s): 10 each of m1220, m1116, m1016: an app gap of 32 s or more, from the gap start + 5 s to + 20 s, no
  marked point (NONE marks too) from 2 s before to 12 s after.
The gap start: the app (and the copy of the tracker) runs on the gap of the input that holds the fragment, from the
real gap start (for a serve fragment: the whole end of the row before, because the row of the point is out), cut at
the fragment end. So the search history before the fragment is the same as in the app.
The baseline runs only on the 15 s of the fragment. Its people are saved, so lower rates (30, 10, 4, 2, 1/s) come from
the saved data with no model run.

Truth: truth.py of auto-detect (872f2ee1), points with a winner; NONE marks are not used. A serve is found when a find
has the point in the span rule of truth.serve_class and the right end.

Run time (unit costs of the light check, WebGPU on the RTX 3060): 235 min in 15 blocks of at most 25 min, each under
its own TIME lock (part A 16 min; baseline 172 min, of it the 23 miss fragments on each frame 110 min; app 20 min;
the tracker plans 23 min). Option: the miss fragments at 30/s save about 50 min.

## Addition of 2026-12-24 evening (manager and user, before the first run)

The predictions above stay as they were. Changes of the method:

1. Order: part A runs first and alone (block A, 16 min), and its report goes to the manager at once. Part B runs only
   after its own GO. The 23 missed points stay on each frame (60/s).
2. Part A, confidence (partA.py): for each second since the search, near and far apart, the picture count, P10, the
   median and P90; second 0 (the picture of the search) is the reference. Main table: when an early search stops the
   following, the remaining seconds of that range up to second 6 count as confidence 0 for the lost player only; the
   other player is left out for those seconds; a range that the gap end stops is left out after its last picture; a
   player that the starting search did not find is out of the table for that range (counted apart); the low picture
   keeps its real value; a column gives the share of zeros. A full range has the pictures of seconds 0 to 6 and the
   next search at 7 s (keyframes 0.9998 s apart), so the tables go from 0 to 6. Second table: the full ranges only,
   no zeros. The same three values for the baseline at the same keyframes of the fragments (partB.py).
3. Part A, ranges: grouped by the search that starts them (planned: the gap start or the 6 s search; early: after a
   missing or lost player): the count, the share where the search did not find the player, the share with 1 or more
   values under 0.3, and the confidence table of each group. The share of the planned ranges that an early search cuts
   short stays as before (by how the range ends).
4. Part A, repair: for each early search and each player in its reason: found again (yes / no), back (found and a
   score of 0.3 or more), the score in the last picture before and at the search picture, and the number of early
   searches in a row until the player is back.
5. The search plans of the replay have the times of their names (a tolerance of half a keyframe distance): "app"
   (the app: 7 and 4 keyframes), "app6-3" (6 and 3 keyframes as intended; added, about 8 min), "retry0" (a search at
   the next keyframe after a missing or lost player), "track3" (a search each 3 keyframes). New total: 243 min.
6. The 7 s and 4 s of the app are not repaired now: the numbers must first show whether more searches give more
   serves. It is an action point.

## Addition of 2026-12-25 01:05 (S5, before any result)

The first start of block A stopped at once (no result): the probe found no file D:\PXL_20261219_101204998.mp4.
- The m1220 video is now D:\PXL_20261219_1_Yana.mp4: the same app video identity (5c35bc40...), the same length
  (6204.2 s). Only the path in ctx_m1220.json changed.
- The m1001 video (D:\PXL_20261001_2_Yana_Ilya_Masha.mp4) is not on D: any more. Its 17 fragments are out: the 3
  missed points m1001 #25, #132, #203 (not replaced: they are points of that match) and 14 doubles serves. 14 m1016
  doubles serves replace them (seed 20261225, the same ends: 5 near, 9 far; marked "replaces" in frags.json). The other
  fragments do not change (frags_v1.json is the old list).
- New counts: 110 fragments (20 missed points, 60 serves, 30 with no serve), about 229 min. The predictions stay as
  they were; prediction 7 now counts 20 missed points (its numbers are for 23).

## Addition of 2026-12-25 02:00: the wrist outside the crop (user question, written before any result for it)

User: "during the serve the player starts to move and comes out of the expected box partially. The wrist is not seen
and the serve is missed." Part B numbers seen when I wrote this: only the first line of block B1 (miss-m1015-003: the
baseline finds the serve on each frame, no toss at 30/s and lower) and the 2 smoke fragments of 24 Dec. None of them
was looked at for this question.

Hypothesis: in the serve the raised wrist (or the elbow or the head) leaves the crop of the pose model. The tracked
box comes from a search 1 to 6 s before (the player stands, the arms down), or it is linear between 2 detector anchors
of whole seconds. Then the wrist is not seen and the trigger or the toss is lost.

What is measured (after part B, from the saved data, no model run):
- The crop: the box of the app (the quick look: the box of the last search moved by the keypoint center; the close
  look: linear between the anchors) grown by 30 % (clamped to the picture), then the crop of RoughPose.pose: padding
  1.25, the shape 192 x 256 (3:4) around the box center. A part outside the picture is black; I count it as outside.
- The reference: the baseline person that the baseline takes as the server (RoughServe.nearFar, the end of the truth or
  of the app row read for doubles), its keypoints with a score over 0.3.
- The toss time: the toss of the baseline at the rate of the fragment; when the baseline has no toss, the point start
  - 1.8 s (the toss + SERVE_LAG_S 0.8 s is in the point start - 1 s). The serve time: the toss - 1 s to the toss + 0.8 s
  (the contact). The quick look has a picture each second, so for it the keyframes in toss - 2 s .. toss + 1 s.
- For each picture: the raised wrist of the baseline outside the crop (top, left, right, bottom) and how far, as a
  part of the player height (the baseline box); the elbow, shoulder or head outside; the wrist inside but the app wrist
  score under 0.3 or more than 0.15 of the player height away from the baseline wrist (a different fault, counted
  apart); the smallest distance from the baseline wrist to the crop edge (P10, median).
- Near and far apart, singles and doubles apart; the 20 missed points and the 60 serves.
- The cost: for each serve that the baseline finds and the app does not, the first step that fails: no gap, player
  not found, wrong player, wrist outside the crop, wrist inside but not seen, no trigger with the wrist seen, the edge
  filter before the dense read, the toss rule, a later filter, the wrong end. The other plans only at the trigger step.
- A direct test, if there are serves with the wrist outside: the dense read again with the pose on the baseline box
  (grown 30 % as in the app) at the same pictures, then the toss rule. This needs a small extra run after part B (a new
  lab mode, at most 30 min, its own lock, before 08:00); else I give the time that it needs.

Limits: a picture counts only when the baseline has the server with the wrist (score over 0.3). The baseline pose is
the pose on the detector box (no 30 % growth), so it is a reference, not the truth.

Predictions:
1. Reserve: the crop is about 1.6 times the box height (1.3 x 1.25), so above the head there is about 0.3 of the
   player height. The median of the smallest wrist-to-edge distance in the serve time is 0.15 of the height or more;
   P10 0.03 to 0.10.
2. The raised wrist of the baseline is outside the crop in 1 or more pictures of the serve time: close look in 5 to 20 %
   of the serves for the near player and 0 to 10 % for the far player; mostly at the top. The quick look less (its
   pictures are not at the top of the toss).
3. The elbow, shoulder or head outside: less than the wrist (0 to 5 % of the serves).
4. The wrist inside but not seen (low score or wrong place) is more common than the wrist outside: 10 to 30 % of the
   serves have 1 or more such pictures in the close look, more for the far player.
5. The cost: the wrist outside the crop is the first failing step of 0 to 3 of the serves that the baseline finds and
   the app does not. The largest steps are "player not found" and "no trigger" (part A: missing players).

## Addition of 2026-12-25 04:55 (S5, AFTER the part B results: a second count, the first count stays)

Part B shows 21 serve fragments where the baseline finds a toss of the right end 3 to 8 s before the marked point
start ("toss elsewhere"), and 7 where the app finds the same early toss and drops the later toss as SECOND_SERVE.
These are points with a first serve that the mark cuts off (marks are video cuts): the early toss is the first
serve of the same point. The span rule of the plan (the toss + 0.8 s in the point start - 1 s .. the point end)
counts them as lost. So the report gives a second count, marked "count 2": a find counts for the point when it has
the right end and its toss + 0.8 s is after the end of the point before and before the point end. The first count
stays in all tables. This count was made after I saw the results; it touches the "serves found" numbers only.

## 5. Actual results

Run: night of 2026-12-25, part A 01:04-01:23, part B 01:23-04:43 (blocks B1-B13, all rc 0, no retry). No block was
disturbed: no other program had 10 % or more of the CPU in the load samples (each 2 min). B6 and B7 had short database
reads of the manager (02:49-02:58); their unit costs (0.234 and 0.271 s per baseline picture) are inside the range of
the other missed-point fragments (0.214-0.291), so I use them. Tables: s5-deep-baseline-partA.md and
s5-deep-baseline-partB.md.

Part A (predictions 1-5): see the part A report. 1 right; 2 partly (near median right, near P10 0.32 at 3 s wrong; far
median fall wrong, far P10 right); 3 right (64.2 %, missing 580 of 905); 4 partly (7 % / 37 % right, come-back 4-5 %
wrong); 5 right (far 27 %, near 15 %).

Part B:
6. Work s per video s: baseline on each frame 15.12 (read 1.74, models 13.38); at 10/s 2.91 (serves) and 2.68 (no
   serve); the app 0.26 / 0.32 / 0.23 (missed / serves / no serve, with the model load of each fragment). The tracker
   plans (trigger pass only, no load): app 0.105-0.118, app6-3 0.115-0.131, retry0 0.148-0.182, track3 0.135-0.150.
   RIGHT.
7. Missed points (20, not 23): the app finds 16 (80 %); the baseline on each frame 17 (85 %), 30/s 17, 10/s 17, 4/s 16,
   2/s 16, 1/s 0. "Toss elsewhere" 1. RIGHT except "toss elsewhere" (1, not 2-5).
8. Serves (60), count 1 / count 2: the app 30 (50 %) / 47 (78 %); the baseline at 10/s 38 (63 %) / 58 (97 %). Singles
   near 10 / 15, singles far 6 / 8, doubles near 6 / 10, doubles far 8 / 14. The app losses by count 1: no toss in the
   dense read 12, no trigger 10, SECOND_SERVE 7, FAULT 1. Count 1: WRONG (50 % < 70 %); count 2: the total is inside,
   singles far and doubles near are under the range. "No trigger at least half of the losses": WRONG (10 of 30;
   count 2: 5 of 13). "Mostly far": RIGHT (4 of the 5).
9. No serve (30): the app 1 find, the baseline at 10/s 5. RIGHT.
10. Same person as the baseline: 100 % at 0 s; at 6 s near 78 %, far 75 %. Near WRONG, far RIGHT (at the limit).
11. Time with no player: near 304 of 1631 pictures, 67 (22 %) near the edge: WRONG; far 376, 364 (97 %) elsewhere:
   RIGHT.
12. Serve window: baseline median near 0.82, far 0.86; the app crop near 0.86, far 0.89 (within 0.05). RIGHT.
13. Trigger in the trigger window (80 serves) and detector calls: app 46 / 615, app6-3 50 / 758 (+23 %), retry0 48 /
   1214 (+97 %), track3 47 / 1025 (+67 %). Serves: RIGHT for all (+1 to +4; app6-3 +4 is over 0-2 but it was not
   predicted). Calls: retry0 WRONG (+97 %, not 30-60 %), track3 RIGHT.

The wrist and the crop (addition of 02:00), 80 serves (20 missed + 60), 326 close-look pictures and 191 keyframes with
the reference wrist:
- The raised wrist of the baseline outside the crop: 0 serves, 0 pictures in both looks. Prediction 2 WRONG (0 %).
- The reserve (the smallest distance from the wrist to the crop edge, part of the player height): close look P10 0.21,
  median 0.40; quick look P10 0.17, median 0.43. The smallest group: doubles near, P10 0.07-0.08. Prediction 1: median
  RIGHT, P10 WRONG (more reserve).
- Elbow, shoulder or head outside: 1 serve (an elbow, doubles near). Prediction 3 RIGHT.
- The wrist inside, but the app wrist has a low score: 1 serve (1 %); a wrong place (more than 0.15 of the height from
  the baseline wrist): 4 serves (5 %), all far doubles in the close look. Prediction 4 WRONG (less than 10 %).
- The cost: no serve is lost because of the wrist outside the crop. Prediction 5 RIGHT (0). The direct test was not
  run: there is no case to test.
- The real steps of the 13 serves that the baseline finds (count 2) and the app does not: the toss rule 6, no trigger
  with the wrist seen 5, wrong player 1, no dense pictures at the toss 1. For the 5 "no trigger" serves, the baseline
  wrist at the same keyframes is also low (max 0.15-0.39 against the trigger 0.3), but on all pictures it is 0.97-1.12:
  the arm goes up between the keyframes. For the 6 "toss rule" serves, the dense read at 4/s has 0 to 2 pictures with
  the wrist over 0.7 (the rule needs 2 in a row), and the baseline at the same pictures is not higher; the baseline at
  10/s finds them.

## 6. Interpretation

- The baseline on each frame costs about 50 times the app for each video second, and it finds about 1 missed point more
  of 20. At 10/s it finds as many as on each frame. At 1/s no toss rule works (the raised arm is shorter than 2 s).
- Most of the difference between the app and the baseline on normal serves is the mark rule: count 1 gives 30 against
  38, count 2 gives 47 against 58. The early toss is the first serve of the same point, which the mark cuts off.
- The 11 serves of count 2 that the app loses: the keyframes at 1/s miss the short raised arm (no trigger), or the
  dense read at 4/s has too few pictures over 0.7 (the toss rule). Both are a question of the picture rate, not of the
  box or the crop.
- The user question: the wrist stays inside the crop. The crop of the pose model is about 1.6 times the box height
  (30 % growth and padding 1.25), and the 3:4 shape adds width. So even a player who moves keeps the raised wrist with
  a reserve of at least 0.07 of his height (P10 of the closest group). The lost serves come from the picture times.
- The app crop score is higher than the baseline score at the same pictures (0.86 against 0.82 near). Not explained
  yet (a guess: the larger crop of the grown box).
- Searches: a search after each lost or missing picture (retry0) doubles the calls for +2 triggers; the plan with the
  intended 6 s / 3 s gives +4 triggers for +23 % calls.

## 7. New knowledge

- The box and the crop are not the reason of lost serves in the deep search; the picture rate is.
- The plan rule (point start - 1 s) counts first serves that the marks cut off as lost: count 2 is the better measure.
- On these fragments the deep search with the intended 6 s / 3 s (app6-3) gives 4 more triggers of 80 at +23 % calls.
- Correction of 2026-12-25 (manager): count 2 is NOT a count for later serve tests. A find on a first-serve fault is not
  a find on the point (decision of 2026-12-21, truth.serve_class "first_serve"); the fault must be cut off (user,
  2026-12-23). Later tests report 3 classes apart: own serve read / only the first serve read / nothing, and the
  baseline must read all tosses of a piece. The manager check on the saved data: the app on the 60 serves = own serve
  37 (30 finds + 7 joined as SECOND_SERVE), only the first serve 9, doubtful 1 (m1220 #1), nothing 13.

## 8. Action points (no optimization started; the user decides)

- (a) The 7 s / 4 s of the app against the intended 6 s / 3 s: app6-3 gives +4 triggers of 80, +23 % detector calls.
- (b) The trigger pass on keyframes misses 5 of 80 serves because the raised arm is between 2 keyframes. A test: the
  trigger on the keyframes plus 1 picture between them, or a lower trigger with a check.
- (c) The dense read at 4/s misses 6 of 80 serves at the toss rule; at 10/s the baseline finds them. A test: the dense
  read at 10/s (more model calls only in the groups).
- (d) Withdrawn (see the correction in section 7): count 2 is not used in later serve counts.
- (e) Not explained yet: why the app crop score is higher than the baseline score; why 70 % of the missing far players
  are not found again by the next search (part A).
