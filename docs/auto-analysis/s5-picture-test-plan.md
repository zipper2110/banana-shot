# S5: the picture test of the deep search (plan version 2, 2026-12-25)

Task (manager GO, user: "ok do the test first"): the action points (b) and (c) of the deep search baseline. How many
pictures each second do the quick look (the trigger pass) and the close look (the dense read) need to see a serve, and
what do they cost? Lab code only; no change in the app; no winner for the app.

## Why version 1 (20a6327f) is replaced

Before any result the user changed the test twice:
1. "it's purely about serve recognition, so I expect no rules to be applied to remove the fault serve or anything".
   So no rule drops or joins a seen toss: FAULT, SECOND_SERVE, NEAR_ROW and both EDGE rules are off. The 3 classes of
   version 1 (own serve / only the first serve / nothing) are not used.
2. The truth is the user's own serve labels, where the user marked ALL serves (also the first-serve faults): the 60
   normal pieces and the 30 pieces with no serve of version 1 are out, because their first serves are not marked.
No result of version 1 was made (no run, no smoke test).

## 1. Hypothesis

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

## 7. Limits

- 170 serves of 4 singles matches: a difference of 3 serves or less is inside the noise.
- The truth has the contact only; the toss limits (-1.5 s .. +0.3 s) are my choice, set here before the run.
- Times: a run on this PC with the GPU; other programs are logged each 2 min.
- The slow search (10/s, players found again on each picture, all tosses) as a reference costs about 150 min on these
  windows (0.27 s per picture). It runs only after a GO of the manager.

## 8. Run

- Lab main: src/test/kotlin/org/litvin/autodetect/rough/DeepPictureLabMain.kt. Data: D:\bananashot-lab\ws\s5\a_pics.
- Smoke test on 2 pieces, then the run detached and hidden under heavy_lock "TIME ...". Over 90 min in all: tell the
  manager before the start.

## 9. Actual results

(after the run)

## 10. Interpretation, new knowledge, action points

(after the run)
