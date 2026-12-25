# S5: the picture test of the deep search (plan, 2026-12-25)

Task (manager GO, user: "ok do the test first"): the action points (b) and (c) of the deep search baseline. How many
pictures each second do the quick look (the trigger pass) and the close look (the dense read) need, and what do they
cost? Lab code only; no change in the app; no winner for the app (a check on all gaps of m1220 and m1116 comes later).

## 1. Hypothesis

The app loses serves because of its picture times: the quick look at 1 picture each second (the keyframes) misses a
raised arm between 2 keyframes, and the close look at 4 pictures each second has too few pictures over the toss limit
(ON 0.7, 2 pictures). More pictures find more own serves, and cost more time; the reading of pictures between the
keyframes costs much more than the reading of keyframes.

## 2. Variants (on the same 110 pieces of the deep search baseline, the app rules and the app crop)

- Quick look: 1/s (the keyframes, as now), 2/s, 4/s. The keyframes stay; the added pictures are the frames nearest to
  the key + 1/2 (2/s) or the key + 1/4, 2/4, 3/4 of the step to the next keyframe (4/s), up to the gap end. So the 2/s
  pictures are a part of the 4/s pictures.
- The people searches stay as in the app (7 s / 4 s): a search only at a keyframe, with the app conditions (6 s - 1e-6
  after the last search, or 3 s - 1e-6 when the last picture had a player missing or lost). Between, each picture moves
  the box by the keypoint center change of its own crop pose (the app rule, now for each picture).
- Close look: 4/s (as now), 10/s. The 10/s pictures are all pictures of the 10/s grid of the app in the window (first
  trigger - 1 s to the last + 2 s); the 4/s pictures are a part of them (the app rule picks them from the same grid), the
  anchors are the same, so the boxes and the poses of the 4/s pictures are the same in both reads. The lab reads each
  group once at 10/s and takes the 4/s result from the same poses.
- 6 variants: quick 1/2/4 x close 4/10. Extra, no model run: the quick look at 1/s with the trigger 0.2 (the trigger
  step only: the serves with a trigger, and the groups per minute; no close look for the new groups).
- The same gap of each piece as part B (the app gap with the largest overlap, cut at the piece end), the same rows and
  reads, the same filters and fault rules (RoughDeepSearch.decide).
- Check before the counts: the variant 1/s + 4/s gives the same app finds and drops as part B on all 110 pieces, and
  the 1/s quick look gives the same people as part B (the copy of the tracker). If not: stop and tell the manager.

## 3. Numbers

- 60 normal serves and 20 missed points, 3 classes apart (truth.serve_class of s5-truth): own serve read (a find or a
  toss dropped as SECOND_SERVE with the class "point" on the point of the piece; with the count of the joined ones) /
  only the first serve read (a find with the class "first_serve" of the point, and no own serve) / nothing. Near/far and
  singles/doubles apart. The ends of the doubles missed points: from the baseline toss (as part B).
- False finds in the 30 pieces with no serve (450 s; 600 s of gaps); the groups for each minute of gap there.
- Work s for each video s (gap s), without the model load, without the reader thread (the parts one after the other):
  reading, people search, poses; quick look and close look apart. For the close look at 4/s: the reading and the
  people search of the 10/s read (the decoder reads all frames between the keyframes for both) and the pose time of the
  4/s pictures (the measured time of each picture). For 2/s: the reading is the reading of the 4/s pictures; a
  separate 2/s read on the 2 smoke pieces shows the difference.
- The 13 serves of the cost table: which variant finds each one.
- The slow baseline again from the saved poses with ALL tosses of a piece (no model run): each toss episode of both
  ends (a new toss search 2 s after the peak of the last), the side as in part B, the same 3 classes.
- The 9 "only the first serve" cases of the app (1/s + 4/s): one toss for each group (the second serve in the same
  group), or no trigger at the second serve, or a filter.

## 4. Predictions (written before any result; values of now from part B in brackets)

1. Check: 1/s + 4/s = part B on 110 of 110 pieces.
2. Own serve read of the 60 serves [37: 30 finds + 7 joined]: 1/s+10/s 39-43; 2/s+4/s 39-42; 2/s+10/s 41-45; 4/s+4/s
   40-43; 4/s+10/s 42-47. Only the first serve [9]: 1 to 4 lower with 10/s; about the same with more quick pictures.
3. The 5 "no trigger" serves of the cost table: 2/s gives a trigger on 3-5, 4/s on 4-5. The 6 "toss rule" serves:
   10/s finds 4-6 of 6.
4. Missed points (20) [16 found]: 4/s+10/s finds 17-19 own serves; no variant finds fewer than 16.
5. False finds in the 30 pieces [1]: 1/s+10/s 1-3; 4/s+10/s 1-5. Groups for each minute of gap [1.4]: 2/s 1.7-2.5;
   4/s 2.0-3.5.
6. Work s for each gap s (no load, no overlap): quick 1/s 0.10-0.16 (reading 0.02-0.05, searches 0.02-0.05, poses
   0.05-0.08); quick 2/s 0.35-0.8 and 4/s 0.5-1.0, most of it the reading of all frames (0.25-0.6). Close look 4/s
   0.10-0.20, 10/s 0.18-0.35 (more poses only). The trigger 0.2 gives 1.3-2.0 times the groups of 0.3.
7. The trigger 0.2 at 1/s: a trigger on 2-4 of the 5 "no trigger" serves.
8. The baseline with all tosses: own serve 50-58 of 60 (count 1 gave 38 with the first toss only).
9. The 9 "only the first serve" cases: in most (6-9) the second serve is in the same group as the first, and the toss
   rule gives only the first episode.

## 5. Limits

- The pieces have only 450 s with no serve: the false finds are a first sign only.
- 60 serves: a difference of 1-2 serves is inside the noise. No winner for the app.
- The ends of the doubles points come from the app row read or the baseline toss, not from the truth.
- The 4/s close look and the 2/s quick look times are partly computed from the measured unit times (see 3).
- The GPU and the decode can change speed with the heat or other programs: the load is logged each 2 min.

## 6. Run

- Lab main: src/test/kotlin/org/litvin/autodetect/rough/DeepPictureLabMain.kt (mode "pics": the 6 variants, mode
  "alltoss": the baseline toss episodes from the saved poses). Data: D:\bananashot-lab\ws\s5\a_pics.
- Smoke test on 2 pieces (one serve, one missed point), then the run detached and hidden under heavy_lock "TIME ...".
- If the estimate after the smoke is over 60 min: tell the manager before the start.

## 7. Actual results

(after the run)

## 8. Interpretation, new knowledge, action points

(after the run)
