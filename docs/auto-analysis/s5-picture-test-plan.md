# S5: the picture test of the deep search (plan version 6, 2026-12-25)

Task (manager GO, user: "ok do the test first"): the action points (b) and (c) of the deep search baseline. How many
pictures each second do the quick look (the trigger pass) and the close look (the dense read) need to see a serve, and
what do they cost? Lab code only; no change in the app; no winner for the app.

## Version 3 (before any result): the baseline first

The user: "I wanted to see which percentage of all serves the baseline (full blown) serve detection would find, and
compare it to the algo that we have in the app now. Then we could controllably measure how close each improvement gets
us to the baseline." So the slow search is the core, not an option. New order:
- Step A, the reference, on all 45 label windows:
  A1. The baseline: all people ([RoughPose.persons]) on each picture of the 10/s grid (the frame nearest each 0.1 s from
      the piece start), no tracking; each picture the near and the far player ([RoughServe.nearFar]); all toss episodes
      of the window ([DeepPictureLabMain.allTosses]: ON 0.7, OFF 0.2, 2 pictures, both ends within 0.5 s = no toss; the
      far wrist only within 150 px of the median far player of the pictures within 5 s, from 80 px tall). No rule. All
      people of each picture are saved (D:\bananashot-lab\ws\s5\a_pics\base10): later tests compare with them and the
      baseline does not run again. One file for each window: a stop loses at most one window. Normal heavy lock (not
      TIME: its unit time is known).
  A2. The app of today: quick look 1/s + close look 4/s, whole windows, no rule, all tosses of each group (and the
      first toss only). The same run also gives 1/s + 10/s (step B). TIME lock.
  A3. Each frame: the baseline on each frame from the contact - 3.0 s to + 1.5 s (changed in 6b) for (a) each
      serve that the baseline misses at 10/s and (b) 20 serves that it sees (random, seed 20261225). Normal heavy lock.
- Step B: the other variants (quick 2/s and 4/s x close 4/s and 10/s; and 1/s + 10/s from A2). TIME lock. For each: %
  of all serves, false finds, time, and the part of the distance that it closes: (variant - app of today) / (baseline -
  app of today), with the counts.
- Step C (only after a GO of the manager): m1116, all 270 marked serves.
Version 2 below stays for the variants, the truth, the "seen" rule and the limits; its predictions 2-10 stay for step
B. New predictions for step A are in section 6a.

## Why version 1 (20a6327f) is replaced

Before any result the user changed the test twice:
1. "it's purely about serve recognition, so I expect no rules to be applied to remove the fault serve or anything".
   So no rule drops or joins a seen toss: FAULT, SECOND_SERVE, NEAR_ROW and both EDGE rules are off. The 3 classes of
   version 1 (own serve / only the first serve / nothing) are not used.
2. The truth is the user's own serve labels, where the user marked ALL serves (also the first-serve faults): the 60
   normal pieces and the 30 pieces with no serve of version 1 are out, because their first serves are not marked.
No result of version 1 was made (no run, no smoke test).

## 1. Hypothesis

Version 6 (before any result of A or B): link 1 and link 3 are in 6e. The text below is the hypothesis of version 1.

The search loses serves because of its picture times: the quick look at 1 picture each second (the keyframes) misses a
raised arm between 2 keyframes, and the close look at 4 pictures each second has too few pictures over the toss limit
(ON 0.7, 2 pictures). More pictures see more serves and cost more time. The reading of the pictures between the
keyframes costs much more than the reading of the keyframes.

## 2. Truth and pieces

- Stage 1 truth: D:\bananashot-lab\ws\s4\serve\serve_truth.json, "labelServes" inside "labelWindowsMerged" of m1015,
  m1020, m1021 and m1030: 170 serves (107 far, 63 near; 47 first-serve faults), 45 windows, 54.8 min. Each serve
  counts, also a fault; the "unsure" fault flag does not drop a serve. The contact time is exact (the user's key press).
- The search runs on the WHOLE window (not only on the gaps between rows), from 3 s before the window start (the
  run-up: the toss comes about 0.6 s before the contact) to 1 s after its end. Only the serves with the contact in the
  window and the tosses with toss + 0.63 s in the window count.
- Extra: the 20 missed-point pieces of the deep search baseline (part B), on the same gap as part B; only the serve of
  the point counts (the class "point" of truth.serve_class of s5-truth, with the end of part B).
- All 4 stage 1 matches are singles. No doubles match has all serves marked, so stage 1 (and stage 2) says nothing
  about doubles.
- The settings of the search (trigger 0.3, ON 0.7, merge 4 s, the crop) were chosen on these lab matches, so stage 1
  compares the variants; it does not prove the level of the app.

## 3. Variants

- Quick look: 1/s (the keyframes, as now), 2/s, 4/s. The keyframes stay; the added pictures are the frames nearest to
  the key + 1/2 (2/s) or the key + 1/4, 2/4, 3/4 of the step to the next keyframe (4/s). So the 2/s pictures are a part
  of the 4/s pictures.
- The people searches stay as in the app (7 s / 4 s): a search only at a keyframe, with the app conditions (6 s - 1e-6
  after the last search, or 3 s - 1e-6 when the last picture had a player missing or lost). Between, each picture moves
  the box by the keypoint center change of its own crop pose (the app rule, now for each picture).
- Close look: 4/s (as now), 10/s (all pictures of the 10/s grid of the app in the window first trigger - 1 s to the
  last + 2 s). The 4/s pictures are a part of the 10/s grid, the anchors are the same, so their boxes and poses are the
  same in both reads: the lab reads each group once and takes the 4/s result from the same poses.
- 6 variants: quick 1/2/4 x close 4/10. Extra, no model run: the quick look at 1/s with the trigger 0.2 (the trigger
  step only).
- What stays (the recognition): the player choice, the trigger (0.3), the merge of triggers less than 4 s apart into a
  group, the close look, the toss check on the pose (RoughServeDense: ON 0.7, OFF 0.2, 2 pictures, both ends within
  0.5 s = no toss). Off: FAULT, SECOND_SERVE, NEAR_ROW, EDGE (also "a group after a row end is not read").
- All tosses of a group: each toss episode of the close look (the app takes only the first one). An episode that has an
  episode of the other end that starts within 0.5 s is not a toss (the app rule for the first one, now for each). The
  report also gives "first toss only" (the app limit) and how many seen serves it hides.

## 4. Numbers and the rule for "seen"

(The limits -1.5 s .. +0.3 s below are replaced by 6b: -2.0 s .. +1.0 s.)

- Seen: a toss of the right end with the contact - 1.5 s <= toss <= the contact + 0.3 s (toss to contact: median
  0.63 s). One toss for each serve and one serve for each toss (the toss nearest to contact - 0.63 s first). "Seen,
  wrong end": a toss of the other end in the same limits, when no toss of the right end is there.
- False find: a toss with no labeled serve in its limits. Split: during a rally (toss + 0.63 s inside a point mark of
  the truth) / between points.
- Splits: near/far, first-serve fault / other serve, each match.
- Work s for each video s (window s with the run-up), without the model load and without the reader thread (the parts
  one after the other): reading, people search, poses; quick look and close look apart. The 2/s and 4/s quick looks
  read all frames between the keyframes with one decode; the 4/s close look uses the decode of the 10/s read (the
  decoder reads all frames between the keyframes in both). The pose time of each picture is measured.
- The 9 "only the first serve" pieces of part B: not in stage 1 (their first serves are not marked).

## 5. Check before the counts

On the 20 missed-point pieces, the variant 1/s + 4/s with the first toss of each group (the app) gives the same tosses
as part B before the rules (the finds and the drops with a toss), for each group that part B read. If not: stop and
tell the manager.

## 6. Predictions (before any result)

1. Check: 20 of 20 pieces the same.
2. Seen of the 170 serves (all tosses): 1/s+4/s 128-150 (75-88 %); 1/s+10/s +3 to +12; 2/s+4/s +4 to +12; 4/s+4/s
   +5 to +14; 4/s+10/s 150-163 (88-96 %).
3. Near against far, 1/s+4/s: near 85-95 %, far 68-85 %. More pictures help the far serves more.
4. First-serve faults against the other serves: the same within 8 points of percent.
5. Seen, wrong end: 0-3 in each variant.
6. False finds in the 54.8 min, 1/s+4/s: 10-35, most between points; during a rally 2-10. 10/s close look: +20 to
   +80 %. 4/s quick look: +10 to +50 %.
7. The first-toss limit hides 3-12 seen serves in 1/s+4/s.
8. Missed points (20), the serve of the point: 1/s+4/s 16-18; 4/s+10/s 18-20.
9. Work s for each video s: quick 1/s 0.10-0.16; 2/s 0.6-0.9; 4/s 0.8-1.2 (reading of all frames 0.45-0.6 of it);
   close look 4/s 0.15-0.35, 10/s 0.2-0.45.
10. The trigger 0.2 at 1/s: 1.3 to 2.0 times the groups of 0.3; 2-8 more serves with a trigger.

## 6a. Predictions for step A (version 3, before any result)

A1. The baseline at 10/s sees 145-165 of the 170 serves (85-97 %): near 92-100 %, far 82-95 %.
A2. (Corrected before any result, manager 2026-12-25: the app keeps only the FIRST toss of each group, so "the app
    of today" = 1/s + 4/s, first toss only, no rule; it is the app number of the comparison and of the distance
    formula.) The app of today sees 115-140 (68-82 %); the baseline sees 12-45 more. "All tosses of a group" is a
    variant of its own (1/s + 4/s, all tosses): +3 to +12 serves, 10-40 % of the distance.
A3. Each frame sees 20-50 % of the serves that the baseline misses at 10/s, and all 20 of the 20 that it sees.
A4. False finds in the 54.8 min: the baseline 20-60 (no tracking: more people and more raised arms); the app 10-35.
    During a rally: the baseline 5-20, the app 2-10.
A5. Serves that only the baseline sees: 12-40; only the app: 0-6. The first failing step of the app for the
    baseline-only serves: mostly no trigger at the keyframes (60-80 % of them), then the toss check of the close look,
    then the player (missing or wrong).
A6. Serves that no search sees: 3-15, most of them far.
B.  Each variant gives 2 numbers: first toss only / all tosses (the gain of more pictures and the gain of all tosses
    apart). The part of the distance that a variant closes (all tosses; first toss only 5-20 points of percent less): 1/s + 10/s 10-40 %; 2/s + 4/s 20-50 %; 4/s + 4/s 30-60 %;
    2/s + 10/s 35-70 %; 4/s + 10/s 50-85 %.

## 6b. Change of the "seen" rule (the user, 2026-12-25, before any result)

- Seen: a toss of the right end from 2.0 s before to 1.0 s after the labeled contact (version 3: -1.5 s .. +0.3 s).
  The same limits for "seen, wrong end" and for the false finds. Still one toss for each serve and one serve for each
  toss (the toss nearest to contact - 0.63 s first): the shortest gap from a fault to the second serve is 2.7 s, so two
  ranges can overlap.
- All tosses of a run can take a serve, also a toss in the run-up; a toss that no serve takes is a false find only when
  toss + 0.63 s is inside the window.
- The report gives how many serves are seen only because of the wider range (the toss outside -1.5 s .. +0.3 s), for
  the baseline and for the app.
- Cover check: the run-up (3 s before the window) covers a toss 2.0 s before a contact at the window start; the end (1 s
  after the window) covers a toss 1.0 s after a contact at the window end. A3 now reads each frame from the contact -
  3.0 s to + 1.5 s (was - 2.6 s .. + 1.4 s), so an episode that starts before the earliest toss is read too.
- Predictions: they stay. The wider range can add 0-5 seen serves and 0-3 "seen, wrong end" to each source.

## 6c. Version 4: the deep search speed-ups in the lab code (manager, 2026-12-25, before any result)

- Reason: the 2 speed-ups of the deep search (branch s5/deep-speed, docs/auto-analysis/s5-deep-speed.md) give the same
  results in less time. s5/deep-speed is merged into s5/deep-baseline (eff51494); the lab code uses them.
- The baseline (A1, A3) uses the player rule with only the poses that it reads (RoughPose.players). Each picture saves
  the boxes of all people, the poses that were read, and the near and the far player (index of the box, -1 = none).
  basetoss uses the saved players. The app copy (A2, B) uses players() for its searches, as the app now does.
- Smoke (25 Dec): on w-m1015-01 (162 pictures at 10/s) the boxes (486), the read poses (324) and the near and the far
  player of each picture are the same as those of the saved persons() run; the 1/s + 2/s + 4/s pictures and the close
  looks are the same as in the version 3 smoke; the app check on miss-m1015-003 is the same as part B. The models took
  27.6 s (was 32.7 s).
- The queue (loop_a.py, one command, detached, resumable for each block, STOP file): (a) the second m1116 pair of the
  speed check (old, then both speed-ups; TIME, about 25 min); the check on the missed-point pieces; A2 (TIME); A1;
  A3; B (TIME); then the scores.
- New estimates: (a) 25 min; A about 3.3 h (A1 about 2.0 h at 0.21 s for each picture, A2 about 40 min, A3 35-60 min,
  the check 15 min); B about 65 min. All about 4.9 h.

## 6d. Version 5: the setup check of the manager (2026-12-25, before any result)

The manager did the setup check of the experiment skill. 4 changes, all before any result of A or B:

1. Positive control. The only smoke window (w-m1015-01) has 1 far serve, and the baseline gave no toss there (far
   wrist at most 0.68, ON 0.7; the app sees 0.73, a border case). So no run of the new code had found a toss. Control
   run (25 Dec, 10/s, w-m1015-08 of Vika's match, 5 serves: 2 near, 3 far; 1101 pictures, 4.9 min, folder control/):
   6 tosses. 3 of the 5 serves are seen, each 0.67-0.68 s before the contact (near 2 of 2, far 1 of 3). 3 far tosses
   are at no serve. Result: the new baseline code finds tosses at the labeled serves.
2. Progress lines. base writes a line each 500 pictures and pics each 500 quick-look pictures and each 25 close looks
   (clock time, pictures done of all, seconds). Repeat of w-m1015-01 with the version 5 build: the people, the players
   and the tosses are the same as in version 4 (ref_v4/); the pics of w-m1015-01 (1/s, 2/s, 4/s) are the same as the
   version 4 smoke, without the times.
3. Stop rule. loop_a.py has an estimate for each block from its video seconds. A block that takes 2 times its
   estimate (at least 10 min) is stopped: only its own child processes and their trees. The block exits with 124, the
   lock is free, the line goes to status.txt, and the normal retry applies. Test: a sleeping child process was stopped
   after 3 s with exit code 124, and no process stayed.
4. Exploration of the start limit ON of the toss (0.5, 0.6, 0.7, 0.8): serves seen and false finds for the baseline
   and for each variant, from the saved data (no extra model run). The files hold the values: basetoss writes the
   tosses for each ON ("tossesOn"); pics writes, for each close look, the first toss and all tosses for each ON ("on").
   The baseline has the values for each picture of the window; a variant for each close-look picture (its groups do
   not depend on ON, the trigger is 0.3). A3 (each frame) has no ON exploration. The main result stays ON 0.7. At ON
   0.7 the new fields must be equal to the main fields: pics checks it for each close look (the lab first toss against
   the app RoughServeDense.toss), and score.py checks the counts. On the smoke both were equal.

The control, the repeat and the pics smoke ran with the version 5 build (the class snapshot a_pics/classes, from the
commit of this text). The run order and the times of 6c stay.

## 6e. Version 6: the independent review (manager, 2026-12-25, before any result of A or B)

Reason: on w-m1015-01 + w-m1015-08 (6 serves: 2 near, 4 far) the baseline at ON 0.70 sees 3 (far 1 of 4). The missed
far serves have no picture over 0.70 but 3-4 pictures over 0.50 (highest 0.68, 0.64, 0.63). At ON 0.60 and 0.50 the
baseline sees 6 of 6 with the same 3 false finds. So with ON 0.70 the "full search" can be below the app, and "the part
of the distance" can have no meaning.

**Names.** "The app of today" is now "the app copy": the missed-point search of the app (the deep search), on whole
windows, with the first toss of each group and no rule. The real app reads the serves of the found rows in the serve
step (RoughServeStage, RoughServeDense) and runs this search only in the gaps between the rows.

**Link 1, hypothesis (step A).** On the 170 serves, the baseline (each picture at 10/s, all people) sees at least 10
more serves than the app copy at the same number of false finds (table (b)), in at least 3 of the 4 matches. It is
false if the baseline sees fewer than 10 more at equal false finds, or if the gain shows in fewer than 3 matches.
Step B: each variant closes a part of the distance of (b); a variant inside 3 serves of the app copy closes nothing.

**Link 3, impact: what we do for each outcome.**
- The baseline sees 10 or more serves more at equal false finds: more pictures can find serves. Step B shows which
  cheap variant closes how much; the best part for its cost goes to a full verification on m1116 (held out) before
  any change of the app.
- The baseline and the app copy differ by fewer than 10 serves: the number of pictures is not the main loss. We stop
  the work on more pictures, and the next work goes to the serve step of the rows and to the pose (the far wrist
  values near the limit), not to the deep search.
- The baseline sees fewer than the app copy: the baseline is no reference. The poses of the app crop (the tracked box)
  then give better wrist values than the poses of the detector box; we look at that difference first.
- Large differences between the ON values: the toss limit is a main factor; it gets its own experiment on other
  matches (no ON is selected from these 4 matches).

**Main tables.** (a) each source at ON 0.70, as planned. (b) each source at an equal number of false finds: the ON of
the grid 0.40 to 0.90 (step 0.02) with the most seen serves and at most the false finds of the app copy at ON 0.70 (a
tie: the ON nearest 0.70); the distance closed is taken from (b). The ON of (b) is chosen for each source on these 4
matches: it is a comparison at equal false finds, not a setting for the app. Each source also gives its curve (ON
0.40, 0.50, ..., 0.90: seen all, near, far, each match, false finds), and the new and the lost serves against the app
copy, for each match, at (a) and at (b). The pics and basetoss files save the tosses for each ON of the grid.

**Control block (first in the queue, pass limit).** The baseline at 10/s and the app copy on w-m1015-01 + w-m1015-08
of Vika's match (6 serves: near 2, far 4; first-serve fault 1). The control run of 25 Dec 15:44 (build of 1eb242a8,
6.5 min) gave these numbers; the night run must give the same, else the queue stops (control_check.py):

| source | ON 0.40 | ON 0.50 | ON 0.60 | ON 0.70 | ON 0.80 | ON 0.90 |
|---|---|---|---|---|---|---|
| baseline: seen (near, far) / false | 6 (2, 4) / 5 | 6 (2, 4) / 3 | 6 (2, 4) / 3 | 3 (2, 1) / 3 | 3 (2, 1) / 2 | 3 (2, 1) / 0 |
| app copy: seen (near, far) / false | 5 (2, 3) / 1 | 5 (2, 3) / 1 | 4 (2, 2) / 1 | 4 (2, 2) / 1 | 3 (2, 1) / 1 | 2 (2, 0) / 0 |

Warning: on this control the baseline is not better than the app copy at equal false finds (at most 1 false find:
baseline 3, app copy 5). The app crop gives the far wrist 0.73 where the detector box gives 0.68 (w-m1015-01). So
"the baseline is the best that is possible" is not shown yet; the night run tests it on 170 serves (link 3, third
outcome).

**The 3 false finds of the baseline in w-m1015-08** (pictures: D:\bananashot-lab\ws\s5\a_pics\look\w-m1015-08_false4.png):
all 3 are the right far player with a real high wrist, not a wrong player: 3340.0 a forehand follow-through 1 s after
the point end; 3352.3 her hand on her head between points (the wrist stays near 0.7 for 1 s); 3367.2 a forehand
follow-through in the rally. The seen far serve 3380.3 shows the real toss.

**Chance level.** A second arm raise at one serve is a false find. With one random toss each 30 s, a 3 s range catches
a toss in 10 % of the serves, with the right end in about half: about 9 of 170 serves are "seen" by chance. score.md
gives this number for each source from its own false-find rate.

**A3.** Only the serves that the baseline misses at 10/s with ON 0.50 (at most 40; a random choice, seed 20261225, if
more), plus the 20 sample serves seen at ON 0.70: at most 60 spans. a3.py gives ON 0.50 and ON 0.70.

**A third source, the real app path (not tonight).** The same windows through the real app (rows, serve step, deep
search in the gaps). No saved result of the app of today exists for these 4 matches (the saved ones are older builds).
Cost: a full app run of each match, about 0.23 s for each video second (m1220: 1298 s for 5548 s), so about 15-20 min
each, about 1.2 h for the 4; plus about 1 h of work for a match rule: the result has rows (start, end, server end) and
deep-search finds, but no toss time, so "seen" needs a rule on the row start, not the toss. More than 1 hour: not in
this run; a follow-up.

**Order and time (version 6).** control (7 min), the check on the missed-point pieces (15-24 min, a difference stops
the queue), A2 and A1 of Vika's match (m1015), then A2 and A1 of m1020, m1021, m1030, then A3, then B, then the m1116
speed pair. The speed pair runs only if it ends within 5 h 15 min of the start (else it is skipped); a retry keeps the
same limit. Estimates (A1 at 0.22-0.24 s for each picture, 34,690 pictures, measured on the control): control 7, check
15-24, A2 40-42, A1 124-139, A3 29-32 (60 spans of 4.5 s, each frame), B 65 min: 4.7-5.2 h without the speed pair.

**Build.** The lab code of commit 1eb242a8; the queue runs its class snapshot (a_pics/classes, COMMIT file). The
control and w-m1015-01 ran again with this build (above). After READY, no edit until the end of the run.

## Gate 1: the plan (the experiment skill)

- Falsifiable: version 6: link 1 in 6e (at least 10 more at equal false finds, in at least 3 of 4 matches). (Version
  5: "the baseline at 10/s sees 12-45 more of the 170 serves than the app copy"; false at 3 or fewer more.) Step B: each variant closes a part of
  that distance (6a B); a variant inside 3 serves of the app closes nothing.
- Prediction, reason, limit, noise: in 6, 6a and 6b, written before any result. Noise: the run itself gives the same
  numbers again (the repeat of w-m1015-01 was the same in each value). The limit of 3 serves is a judgement for the
  choice of 170 serves in 4 matches, not a measured spread.
- Value against cost: the user asked for this comparison ("Start tonight"); it gives the scale (baseline - app) for
  each later improvement of the serve search. About 4.9 h at night, with the PC free.
- Sufficient: the expected distance (12-45 serves) is more than the limit (3). Optimal: the check and the app (A2)
  first, a difference in the check stops the queue. Clean: no rule is on (FAULT, SECOND_SERVE, NEAR_ROW, EDGE off);
  only the pictures change between the variants.

## Gate 2: the setup

- The method answers the question: a "yes" (the baseline sees more) can also come from more raised arms at random
  times. Control: the false finds are counted with the same limits, during a rally and between points; the positive
  control shows tosses at the labeled contact (0.67 s before it).
- Inputs (the open calls): DeepPictureLabMain reads the jobs file of its argument (a_pics/jobs_<m>.json, with the
  video D:/PXL_20261015_1_Vika.mp4, D:/PXL_20261020_1_Iliya.mp4, D:/PXL_20261021_1_Stas.mp4,
  D:/PXL_20261030_1_Edvard.mp4) and the frames of that video. score.py reads a_pics/truth.json, a_pics/jobs_<m>.json,
  and the point marks in D:/bananashot-lab/ws/s4/serve/serve_truth.json.
- Labels: each counted thing has a label: each serve in the label windows (also the faults), and the point marks for
  the split "during a rally / between points".
- Complete: serve_truth.json has 170 labelServes in the 45 labelWindowsMerged of the 4 matches (44 + 43 + 33 + 50), all
  inside the windows; truth.json has 170. Counted again on 25 Dec.
- Match rule: 6b (contact - 2.0 s .. + 1.0 s, one toss for each serve, the toss nearest contact - 0.63 s first).
- The app copy (6e): the lab copy of the app tracker and the app first toss (RoughServeDense.toss), no rule. It is a
  copy of the missed-point search, not the whole app path: the check block compares it with part B (the app deep search) on the missed-point pieces,
  and a difference stops the queue.
- No truth leak: the search reads only the video between the piece limits. The pieces come from the label windows, so
  the false finds count only inside them. A3 reads each frame near the labeled contacts: A3 counts only the serves,
  not false finds.
- Control: the app copy on the same windows; the control block (6e) with a pass limit. m1116 and m1220 are not used. The search settings were chosen on
  these 4 matches (see 2): the test compares the variants; it does not prove the level of the app.
- One commit: the queue runs the class snapshot a_pics/classes (from the commit of this text); a build in the worktree
  cannot change it.
- Smoke: the control, the repeat and the pics smoke above; the progress lines show in smoke5.log. Version 6: the
  control block ran through the queue code (logs/control.log, with progress lines) and passed.

## 7. Limits

- 170 serves of 4 singles matches: a difference of 3 serves or less is inside the noise. The serves of one match are
  not independent cases: a gain must show in most matches.
- The truth has the contact only; the toss limits (-2.0 s .. +1.0 s, the user, 6b) are set before the run.
- The toss limit ON is the same rule for all sources. So the baseline is "the same rule on all pictures", not "the best
  that is possible". Version 6 gives each source as a curve over ON and a table at equal false finds (6e); no ON is
  chosen for the app from these 4 matches.
- A second arm raise at one serve is a false find. About 9 of 170 serves can be "seen" by chance with one random toss
  each 30 s (6e).
- The app copy is the missed-point search on whole windows, not the whole app path (6e).
- Times: a run on this PC with the GPU; other programs are logged each 2 min.
- The baseline at 10/s is not the full baseline: A3 checks each frame only near the serves (missed and a sample).
- The baseline costs about 2.8 h on these windows (0.29 s per picture, 34,690 pictures).

## 8. Run

- Lab main: src/test/kotlin/org/litvin/autodetect/rough/DeepPictureLabMain.kt. Data: D:\bananashot-lab\ws\s5\a_pics.
- Smoke test on 2 pieces, then the run detached and hidden under heavy_lock "TIME ...". Over 90 min in all: tell the
  manager before the start.

## 9. Actual results

(after the run)

## 10. Interpretation, new knowledge, action points

(after the run)
