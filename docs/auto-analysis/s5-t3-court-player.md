# S5 T3: the far player with the court (plan, 2026-12-25)

State: code and unit tests done; no run yet. The manager starts the run.
Kind: full verification of one rule change (facts: which person is the far player), lab code only.
Branch: s5/court-player (from s5/deep-baseline). The app behaviour does not change: the court map is an
optional parameter, and no app caller gives it.

Sources: gap-program.md (auto-detect 46fcb1f9), rows of 2026-12-25 "The search follows a spectator",
"T3: the far player = the person nearest to the court", "Only marked and verified data", "The serve
experiments after the first look". Quick check of the manager: D:/bananashot-lab/ws/mgr/arms/court.py.

## 1. Hypothesis

With the court rule, the 10/s baseline finds the 4 far serves of Vika's match that it loses today
(51:36.4, 51:39.1, 51:58.4, 52:05.2), loses none of the other marked serves that it finds, and gives the
same finds in the other windows. It is false if one of the 4 stays lost, or if one other found serve is
lost.

The rule (RoughServe.nearFar with a court map): among the far candidates of nearFar (the same size and
place limits), the far player is the person whose feet (the box bottom middle) are nearest to the doubles
court (0 m inside). A tie (in practice: 2 or more inside) takes the person nearest to the middle. The
first such person with a pose score above 0.4. No trusted court: the rule of today (nearest to the middle).
The lazy pose reading stays: the poses are read in the court order, and each pose at most once.

## 2. Expected result

- The 4 lost serves: 4 of 4 have the server as the far player (the manager looked at the 4 pictures:
  the server is in full view with both arms up). Seen at ON 0.70: 3 or 4 of 4 (guess: the toss rule then
  works as on the other far serves).
- The other windows: no change. Measured on the saved data (section 6): in Vika's match, only window
  w-m1015-07 has a picture where the court rule can change the pick.
- Noise: 0 for a window with the same picks (the control block repeats the same numbers). The same
  pictures through WebGPU gave the same counts on each repeat.
- Court step time: guess 1 to 3 min for each hour of video (one fit on one picture for each row).

Limits (the manager, written before the run): the 4 serves are found; no other marked serve (170,
serve_truth.json, labelServes) that the baseline finds is lost; the finds in the other windows do not
change. Truth = only labelServes. A find of a search is never truth.

## 3. Impact

- Pass: the rule goes into the app path for singles (the serve step and the deep search), after a check
  on all matches for lost servers (T5 with a GO). The search then stops following a spectator.
- Fail with a lost serve elsewhere: look at the frames; the rule needs a limit (for example, the far half
  only) before the app gets it.
- The 4 serves stay lost with the right person: the cause is the toss rule, not the person; T3 has no value
  for these 4 serves.

## 4. What was run (the plan)

- Code: RoughServe.nearFar(people / boxes, w, h, toCourt) and RoughServe.outsideCourt; unit tests in
  RoughServeTest (the spectator case, a tie, the score limit, the lazy reading equals the full rule with
  a court on 4,000 random cases).
- Lab mode: DeepPictureLabMain basecourt <natives> <jobs> <out> 10. The same output as mode base, plus
  "court" for each piece. The court = the court of the serve step for doubles: CourtTrack plan (b),
  startAt at the piece starts, then rowAt on the keyframe picture of a row each 60 s from each piece start;
  a picture takes the court of the last row before it. court.json holds the start seconds, the step seconds
  and the seconds of each row. The jobs key "only" limits the pictures to some pieces; the court rows use
  all pieces of the match.
- Input: the label windows of a_pics/jobs_<m>.json; the videos of m1015, m1020, m1021, m1030.
- Which windows get new poses: windows.py (D:/bananashot-lab/ws/s5/t3) on the saved 10/s data
  (a_pics/base10), with the lab court_track.json. A window gets new poses only if the court order reaches,
  in one of its pictures, a person that is not the saved pick (with a saved pose above 0.4, or with no saved
  pose). All other windows give exactly the same picks, so their finds stay the same.
- Then: basetoss on the new windows, and the score of the 170 serves with the new windows in place of the
  old ones.
- The timed small part: jobs_court_small.json, the court rows of all pieces of Vika's match plus the
  pictures of 51:26 to 52:11 (45 s, about 450 pictures, the 4 lost serves).
- Cost estimate: 0.215 s for each picture (the control block). Window w-m1015-07: 6,321 pictures, about
  23 min. The other matches: after the night run makes their saved 10/s data.

## 6. Saved data, no run (step 4)

Vika's match (m1015), 8 label windows (windows_m1015.json). The median near player is at -10.7 to -12.2 m,
so the lab court map is correct.

| Window | Far picks | Far pick > 3 m outside | Pick changes (saved poses) | A new pose is necessary |
|---|---|---|---|---|
| w-m1015-01, 02, 03, 08 | 162, 168, 316, 932 | 0 | 0 | 0 |
| w-m1015-04 | 243 | 13 | 0 | 0 |
| w-m1015-05 | 498 | 1 | 0 | 0 |
| w-m1015-06 | 887 | 100 | 0 | 0 |
| w-m1015-07 | 5,749 | 1,374 | 0 | 1,014 pictures |

In windows 04, 05 and 06 the far pick is more than 3 m outside the court, but no other candidate is nearer
to the court, so the court rule keeps the same person. Only w-m1015-07 needs new poses.
The other 3 matches: not done yet (their saved 10/s data comes from the night run).

## 7. The timed small part (2026-12-26 01:51, under the heavy lock, not a TIME job)

Limits (the manager, before the run): each of the 4 serves has a toss of the far end from 2.0 s before to
1.0 s after the contact at ON 0.50 (the match rule of score.py); no other marked serve of the piece is lost.

Run: basecourt on 51:26 to 52:11 of Vika's match (451 pictures at 10/s), the court rows of all 8 label
windows plus this piece (21 rows), then basetoss. Build 9800614f (snapshot t3/classes). Inputs:
t3/jobs_court_small.json; output t3/small; score t3/score_small.py (score_small.txt); pictures t3/look_t3.py.

| ON | Rule of the middle (saved 10/s) | Court rule |
|---|---|---|
| 0.40 | 0 of 4, 0 false | 4 of 4, 0 false |
| 0.50 | 0 of 4, 0 false | 4 of 4, 0 false |
| 0.70 | 0 of 4, 0 false | 1 of 4 (51:39.1), 0 false |

- The toss of the court rule: 0.13 to 0.67 s before the contact. The piece has no other marked serve.
- The far pick at contact - 0.63 s: middle = the seated spectator (42 to 44 px); court = Vika (93 to 115 px).
  Pictures D:/bananashot-lab/ws/s5/t3/look/serve_51m36.4s.png, serve_51m39.1s.png, serve_51m58.4s.png,
  serve_52m05.2s.png (red = middle, green = court, yellow = wrists): the green person is the server with
  both arms up in each picture.
- Wrists of the court pick from 2.0 s before to 1.0 s after the contact (torso lengths above the shoulders):
  higher wrist max 0.58, 0.75, 0.69, 0.63; second arm (lower wrist) max 0.40, 0.61, 0.63, 0.48. The spectator:
  -0.42 to -0.45 for both. So ON 0.70 sees only 1 of 4: the far wrists of Vika stay at 0.58 to 0.69.
- Court: started, 21 of 21 rows trusted ("detect" and "track"). Start 5.6 s; a row 0.62 s median (p10 0.56,
  p90 0.68), with the read of its picture. Calculated for each hour of video: 5.6 s + 0.62 s for each row, so
  about 0.7 min at 60 rows an hour and 1.3 min at 120 rows an hour.
- Pictures: 451 in 95 s (decode 18.2 s, models 77.1 s): 0.21 s for each picture, as the control block.

Verdict: the limits pass for this piece. Reliable for these 4 serves (one match, one piece, the
4 pictures looked at). Not checked yet: the full window w-m1015-07 (other serves and false finds), the
other matches.
