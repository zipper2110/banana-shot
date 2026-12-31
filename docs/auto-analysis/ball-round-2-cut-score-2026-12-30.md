# Ball tracking, round 2: best cut into flights and flight score (S3, 2026-12-30)

**The best cut gives more coverage. Its effect on the hits is not decided. The score gives nothing. Both stay off. The app does not change.**
**Reliability:** partly reliable. The raw coverage is valid. The kink check is valid, but its 0.1 s rule was too tight
(review of S2, see the CORRECTION in 5). The blind check of the new places (limit b) did not run.

⚠ CORRECTION (2026-12-30, later; review of S2, `D:\bananashot-lab\ws\s2\ball\review-r2-result\result-review.md`): the
first version of this record said "the cut loses real hits" and "about 7 lost hits". That is false. Each of the 3 hit
kinks has a kept kink of the same contact 0.13 to 0.15 s earlier. My check of the kept kinks read the wrong column.

Kind: full verification. The build set was 22 Oksana points (the 20 studied points, plus 67 and 88 from the round-1
review). The measure set was meant to be 72 unstudied Oksana points (without 85, because the round-1 review looked at it).
The first measure had 73 points (85 was still in the file); the table in 5 is the recount with 72. Igor: 11 points (held out). Module: `tools/auto-analysis/ball_score.py`. Commits: 92553480, 86b8a03f, cb05e851. All
switches are off by default: `FLIGHT_CUT`, `FLIGHT_ADD`, `BALL_SCORE`. The S5 ball files did not change. Plan and
limits, written before the measure: `D:\bananashot-lab\ws\s3\r2\plan.md`. S2 setup review:
`D:\bananashot-lab\ws\s2\ball\review-r2-setup\setup-review.md`.

1. **Hypothesis.**
   - Cut: one decision over the whole path removes the false kinks. A false kink is a kink in a smooth flight. It
     cuts a flight and drops finds. A piece across a removed kink must fit gravity with 5 px or less (`CUT_RMAX`).
   - Score: a 3D gravity fit with a real place over the court lets short pieces of a flying ball into the path, in
     place of the hard length limits. A new piece only fills free time, so a long racket or still-ball track cannot
     win.
   - False if: the gain is under the limit (cut +1.0, score +0.5, both +1.5 points of correct coverage on the
     unstudied points, with the 95 % range over 0); OR fewer than 90 % of the new places are the ball; OR more than 1
     of 30 removed kinks is at a true hit or bounce; OR there are more wrong places on the hand labels; OR Igor drops
     by more than 0.5 point.
2. **Expected result.** Cut +2.0 (1 to 3). Score +0.5 (0 to 1.5). Both +2.5 (1.5 to 4). Igor about +1. These are
   guesses from the build set. The build data predicted that the score fails the 90 % limit (83 % ball by finds:
   3 flying balls with 58 finds, 1 racket piece with 12). Noise from the build spread (S2, calculated): cut ±1.15,
   score ±0.9, both ±1.35.
3. **Impact.** "Yes" for the cut: S5 takes it into the ball chain for the user's review. "No": the cut stays a lab
   switch, and the lost-hit problem goes to the hit work. Score "no": the short dropped pieces stay dropped. The guard
   of S5 stays the only path for them.
4. **What was run.** The stored "far" finds of S5 (`round-1/w-far`, Igor `igor/round-1/w-far`). `ball_full.run`
   and `write_overlay` ran with `fn="ball_score:fit_window"` (CPU, under the heavy lock). A control with all switches
   off gives exactly the far overlay (Oksana 67180 ball rows, Igor 32309: equal). Measure:
   `ball_coverage.py run` (flight stage in play), and a paired bootstrap over points (`final.py`, 10000 draws). Kink
   check: 30 random removed kinks from the 74 removed kinks in the 72 points that have no kept kink within 0.1 s,
   plus 10 kept kinks as a control. Two blind readers (agents) looked at the video pictures (`check/kinkpages`,
   `READ-kinks.md`). Hand labels: Vika, Iliya, Edvard and Vlad (`labels.py`). Vlad's court model comes from the
   corners that the app's court step saved for 168 seconds of his video (`ws/mgr/court/courts_vlad.json`).
5. **Actual result.**

   | Version | Build 22 points (mean) | Unstudied 72: raw coverage | Gain (95 % range) | Igor 11 | Gain |
   |---|---|---|---|---|---|
   | far (control) | 72.3 | 82.7 | - | 87.3 | - |
   | cut | 76.1 | 84.3 | +1.55 (+1.02 .. +2.15), 19 better, 0 worse | 88.5 | +1.19 (+0.57 .. +1.98) |
   | score | 73.4 | 82.8 | +0.05 (0.00 .. +0.13), 1 better | 87.3 | 0.00 |
   | both | 77.4 | 84.3 | +1.58 (+1.05 .. +2.20), 20 better, 0 worse | 88.5 | +1.19 |

   - **Removed kinks (limit c: at most 1 of 30): NOT DECIDED (corrected; the first version said "failed").** Both
     readers saw a hit at 3 of 30: point 39 at 1888.005 (far player), point 73 at 2869.885 (near player), and point
     79 at 3142.976 (near player). Each has a kept kink of the same contact 0.13 to 0.15 s earlier (1887.871,
     2869.735, 3142.826; the ball is hidden behind the player at the contact), and the cut run has a "hit" event
     there (1887.878, 2869.773, 3142.841). So the removed kink is the second kink of the same contact, and the hit is
     not lost. The 0.1 s rule of limit c was too tight where a gap covers the contact. One reader saw an event at 5
     more (hit 3, bounce 2): 3 of them also have a cut "hit" event 0.13 to 0.17 s away; point 41 at 1938.53 and point
     6 at 892.994 have no event within 0.25 s (S2). Both readers said flight at 22. Control: both readers saw an event
     at 7 of the 10 kept kinks.
   - Events (S2's count, in play, no truth), far -> cut: hit 121 -> 145, bounce 223 -> 229, other 323 -> 196. 1 hit
     with no other event near goes (point 104 at 3887.991). The kinds change much, and the winner rules read them.
   - Removed kinks with a kept kink of the same event within 0.1 s: 27 of 101. These do not lose an event.
   - Hand labels, flight segments, far -> cut: Vika 139 -> 144 of 162 balls, Iliya 96 -> 96 of 107, Edvard
     160 -> 160 of 172. Wrong places: 0 -> 0. Vlad 1436 -> 1595 of 1924 balls. Counted wrong places: 2 -> 7. In the
     pictures, 4 of the 5 new ones are the ball (window 1290, pictures 93 to 96, wrongly labeled "no ball"). The
     fifth one (window 1307) is 11.7 px from the labeled ball, and in the picture it is on a dark box on a pole next
     to the ball, not on the ball (`vlad1307.jpg`). So true wrong places are 2 -> 3 (**limit d: fail by
     1 place**). The score changes no label.
   - The score adds 23 new places in the 72 points (4 places if they must be 0.1 s apart). So its blind check cannot
     run with 60 places.
   - The 2 racket places of round 1 (point 4 at 858.73, point 104 at 3879.33) are in pieces that today's rules keep.
     The score does not touch them, and its test rejects both pieces.
   - CORRECTION (later, same day): the first count of this table had 73 points, because point 85 was still in the
     file (`final.py`). Point 85 has a gain of 0 in all versions. The table above has the 72 points (`final72.txt`).
   - Hand check from the raw output: point 11 (6.07 s in play) has flight 55.9 % -> 67.1 % and missing
     2.68 s -> 2.0 s. This agrees.
6. **Interpretation.** The cut does what it must do for coverage. The gain is inside the expected range and over 0.
   Igor gives the same direction. The effect on the hits is not decided (corrected): the 3 removed kinks at a hit
   are second kinks of a contact that keeps its first kink, so the hit stays, but its time can move. Only a check on
   events (lost, new and moved hits, and the time error) can decide. The event kinds change much (S2), so the winner
   rules must be checked too. The score is false by limit a): +0.05. It has almost
   nothing to add on these points, because the far finds already fill most of the gaps that it could fill. The
   expected +0.5 was too high: I took it from 2 build points (+17 and +6).
7. **New knowledge.**
   - A contact with a hidden ball often has two kinks 0.13 to 0.15 s apart (before and after the hidden part). The
     cut removes the second one. A check on kinks must count these as one contact.
   - add_cuts (a new kink where one fit goes over two arcs) repairs point 67 (+12). But in the hand labels it put 2 of
     2 new kinks in the middle of a serve toss (a false event). Neither the fit of the parts nor the speed jump in the
     picture (toss 0.56 and 1.16 px per frame, lost kink of 67: 0.7) separates them. It stays off (`FLIGHT_ADD`).
   - Vlad can be measured: the app's court step saved his court corners.
   - Side finding (not proven): 4 Vlad labels in window 1290 (pictures 93 to 96) say "no ball", but the ball is
     there (`D:\bananashot-lab\ws\s3\r2\vlad1290b.jpg`).
   - Side finding (not proven): ball_3d already has `split_kinks` (A184), the same idea as add_cuts.
8. **Action points.**
   - Cut and score stay off. Nothing goes to the app.
   - Follow-up: a check on events with a rule written first (plain cut, cut + audio guard, today), then the winners.
     The proof is on Yana. The list of removed kinks at a contact: `D:\bananashot-lab\ws\s3\r2\gap-hits.md`.
   - Labels: the 4 Vlad labels in window 1290 are corrected in `tools/auto-analysis/ball_labels_e27v2.json` (7074f1ca).
   - Not checked: the blind check of the new places (limit b). The pages are half made (`check/places.json`).

Changes of the plan before the measure: points 67, 85, 88 out of the unstudied set (S2). add_cuts was tried on the
build set and switched off (see 7). The kink check pages were made again: the first version showed the ring in the
wrong picture for gap kinks (reader report). The readers' first answers were thrown away before the key was opened.

## Round 3 build: the cut with an audio guard (S3, 2026-12-30, later)

Kind: build only, no proof. Build data: all 95 Oksana points, the 30 read kinks of round 2, the hand labels (labels v2).
Switches in `ball_score.py` (off by default): `FLIGHT_AUDIO` (a kink with an audio hit of 9 dB or more from 0.08 s
before the last find before it to 0.08 s after the first find after it stays), `FLIGHT_NOISE` (the px limits are
1.75 and 2.9 times the fit noise of the window: the median fit error of the clean pieces, Oksana 1.71 px, Igor 1.81 px).
The find coordinates must stay in 1920 px, as in the whole ball chain. The noise switch takes a change of precision.

| Version | Removed kinks (72 points) | 30 read kinks: sure hits removed | One-reader events removed | Flights removed | Coverage, 95 points (gain, 95 % range) |
|---|---|---|---|---|---|
| cut | 101 | 3 of 3 | 5 of 5 | 22 of 22 | +2.06 (+1.38 .. +2.80) |
| cut + audio | 51 | 0 of 3 | 2 of 5 | 13 of 22 | +1.11 (+0.63 .. +1.71) |
| cut + audio + noise | 51 | 0 of 3 | 2 of 5 | 13 of 22 | +1.23 (+0.71 .. +1.85) |

- No point is worse by 2 points or more. Hand labels (flight segments, wrong places): Vika 144 of 162 (0), Iliya 96 of
  107 (0), Edvard 162 of 172 (0), Vlad 1602 of 1928 (3; far 2). Vlad has no audio file, so the guard does nothing there.
- The guard was tuned on 3 sure hits. CORRECTION: these 3 are second kinks of contacts that keep their first kink
  (see 5), so the guard saves no lost hit there; it keeps a second kink of the same contact. 9 dB and 0.08 s are now
  frozen (manager). Only a new match can prove the guard.
- Known limit: the window time is w0 + frame / 60. A dropped video frame inside a window moves the audio window
  (Oksana: 5 drops, one of them a jump of about 1 s).
- Proof plan (no run; it waits for the finds of S5's high resolution test): Yana, `D:\PXL_20261219_1_Yana.mp4`.
  Control, cut, cut + audio + noise. Raw coverage (paired bootstrap), blind kink check (30 removed + 10 kept), blind
  place check (60 new places). "Yes" = gain of +0.8 or more with the 95 % range over 0, at most 1 of 30 removed kinks
  a hit or bounce for both readers, 90 % or more of the new places are the ball, and the control works (6 or more of
  10). Expected: +1.0 (0.5 to 1.7). Details: `D:\bananashot-lab\ws\s3\r2\plan.md`.
- The list of removed kinks at a real hit (for the work on late shots): `D:\bananashot-lab\ws\s3\r2\gap-hits.md`.

## Round 3 build: events of today, plain cut and cut + audio guard (S3, 2026-12-30, later; information only)

Rule written first: `D:\bananashot-lab\ws\s3\r2\event-rule.md` (sent to S2 for review before the Yana measure).
Versions: A today, B plain cut (`FLIGHT_CUT=1 FLIGHT_NOISE=1`; also what a video with no sound gets), C cut + audio
guard (`FLIGHT_AUDIO=1` too; 9 dB and 0.08 s frozen). Data: all 95 Oksana points (build data, not a proof).
Method: all hit events in play that are only in A (20, "lost") or only in B or C (44, "new"), plus 10 random hit
events of all three versions (control). Blind pages of 13 pictures over 0.4 s, 2 readers (agents); a real hit = both
readers see a contact; the contact time = their picture. Raw: `check/events-reader{A,B}.tsv`, `private/evkey.json`,
`evresult.py`.

| | Events in play (hit / bounce / other) | Real hits added | Real hits lost | False hits removed | False hits added | Net real hits | Net false hits |
|---|---|---|---|---|---|---|---|
| A today | 150 / 260 / 437 | - | - | - | - | - | - |
| B plain cut | 174 / 264 / 289 | 37 | 7 | 13 | 7 | **+30** | **-6** |
| C cut + audio | 157 / 263 / 367 | 17 | 6 | 8 | 4 | +11 | -4 |

- Control: 8 of the 10 unchanged hits are real for both readers.
- Time: each real hit event is in [contact - 0.10, contact + 0.20] s. Median event - contact: -0.033 s in all groups. No
  hit is moved by more than 0.10 s.
- The lost real hits: 6 of 7 are far-player hits (points 14, 18, 23, 54, 56, 77; near: 62). There the cut has an event of
  another kind at the same time. The audio guard keeps only 1 of the 7.
- 4 of the 13 removed false hits are true bounces (points 15, 37, 62, 69): the cut calls them bounces.
- Igor (11 points, 13 hand hit labels in play, key presses): found by A 6, B 9, C 7. Too few to decide.
- Interpretation (build data only): on events, the plain cut is better than the cut with the audio guard. The guard
  costs half of the gain and protects almost none of the lost hits. The weak point of the cut is the far-player hit
  with a slow ball (the kind of the event changes).
- Not done: the winners. They need a replay of the last stage of the app run (basic rows, rally probabilities, poses).

## Round 3: new hits of HIT_LOCAL and the winners (S3, 2026-12-31; information only, not in the app)

Kind: quick check on the build data (Oksana). Code: ball_score.py (99e7d2a0), switches off by default.

**HIT_LOCAL (hit kind from the local direction).** Cause of the 7 real hits that the plain cut loses: ball_bounce makes
"hit" only when the START speeds along the court of the flights before and after a vertex have opposite signs; the cut
joins the far bounce into the flight before a far-player hit, so its start speed is about 0 and the event stays "other".
The switch reads the direction from short gravity fits next to the event. Version 3 repairs 2 of the 7 (21:15.6 point
18, 39:27.5 point 56); the manager stopped more tries on these 7 (they would fit the rule to 7 cases).
Side result, version 1 on today's chain: 28 new hit events in play. Blind read (2 readers; 9 read before, 19 now; controls:
5 of 6 flight places "none", 3 of 4 known hits real): 19 real hits, 3 BOUNCES called hits (13:25.7, 13:36.0,
1:07:59.5), 4 no event, 2 one reader. Far balls are small on the pages (crop 1920 x 1440): readers often not sure.
Page for the user: `D:\bananashot-lab\ws\s3\r2\view\newhits.html`.

**Winners: a replay of the last stages** (detect.py on copies of S5's work folder `ball/full/start`, today's finds; only
flights, rallies and winners run; `D:\bananashot-lab\ws\s3\win`, `detect_s3.py`, `cmp_s3.py`; truth = the user's newest
project, 112 points with a winner). The control equals S5's control and the first run exactly.

| Version | Hits (in play) | Bounces (in play) | Winners right / wrong (of 106 given) | Changed points |
|---|---|---|---|---|
| Today | 193 (126) | 295 (203) | 90 / 16 | - |
| B plain cut | 223 (153) | 298 (209) | 91 / 15 | right now: 61, 102; wrong now: 30; wrong -> no decision: 29, 78; no decision -> wrong: 59 |
| Today + HIT_LOCAL v3 | 239 (155) | 295 (203) | 90 / 16 | none |

- Interpretation: the cut changes 6 winners, net +1 right, -1 wrong: inside the noise of 6 changes. HIT_LOCAL adds hits
  but changes no winner and no shot count (the chain of the winners does not use these hits). Not a proof (build data).

## HIT_LOCAL closed; track v6 events (S3, 2026-12-31)

- **Bounce test by height** (hit in the air >= 0.3 m): fails. The short local fits put the 3 read bounces at 2.2 to
  2.4 m; of the 28 it keeps the 3 bounces and removes 15 of 19 real hits.
- **Reach test** (rule written before the count, plan.md): a hit needs the ball within 0.8 x the box height of the
  nearest player (pose10, 10 fps) from the chest point. User's label marks (case_lib.labels, label windows, each mark
  once; hits with the ball px of a lab event within 0.10 s): hits inside 287 of 346 = 83 % (limit 90 %), bounces outside
  194 of 341 = 57 % (limit 70 %); median hit 0.58, bounce 0.87. No pass. Not run on the 28 (Oksana has no pose10).
- **Decision (manager):** HIT_LOCAL is closed (off). Hit against bounce needs the chain stage with the dense poses.
- **4K look at the 4 "no event" places of the 28:** 15:04.8 top of a high arc (false), 21:47.7 no swing (false),
  30:21.0 real far forehand (event 0.1 s late), 19:31.1 maybe real.
- **Track v6 against far** (S5's round 3, events in play of the 20 studied points with play, about 47 s; blind, 2
  readers; controls 3/4 same hits, 4/4 same bounces, 4/4 flights "none"): hits new 9 = 6 real + 3 bounces; lost 8 = 3
  real + 3 bounces that far called hits + 2 not real: **real hits +3, false hits -1**. Bounces new 10 = 9 real + 1 none;
  lost 4 = 4 real: **real bounces +5, false +1**. Small numbers; direction: the better track gives better facts.

## Plain cut on the track v6 (S3, 2026-12-31; information only)

Runs on S5's v6 finds with my code (`D:\bananashot-lab\ws\s3\r2\runs6`, FLIGHT_GUARD=1 as S5's v6; finished 05:51).
Control: v6ctl = S5's v6 exactly (ball rows 65498, all 2754 events the same). v6cut switches: FLIGHT_CUT=1
FLIGHT_NOISE=1 FLIGHT_GUARD=1 (log). Events in play of the 20 studied points with play (about 47 s):

| | Hits | Bounces |
|---|---|---|
| v6 | 17 | 29 |
| v6 + plain cut | 16: same 15, new 1, lost 2, moved 0 | 29: no change |

Cases (pictures read by me; 2 of them also by the 2 blind readers before):
- new 29:20.2 (point 35, far player forehand): real hit (my look only). In v6 it is "other".
- lost 67:58.6 (point 109, far serve): real hit (both readers and my look); the cut makes it "other".
- lost 68:29.4 (point 110, ball at the net): not a hit (both readers: bounce; my look: at the net); the cut removes it.
- Net on v6: real hits 0 (+1 -1), false hits -1, bounces 0. Too few cases for a decision; the plain cut adds
  much less on the better track than on today's track (build data: +30 real hits in 95 points).
- v6 + HIT_LOCAL (closed switch, for the record only): +3 hit events, not read.
- Not checked: the unstudied points (no v6 finds there yet), the times outside play, the winners.
