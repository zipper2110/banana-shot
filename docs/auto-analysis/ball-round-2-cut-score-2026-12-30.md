# Ball tracking, round 2: best cut into flights and flight score (S3, 2026-12-30)

**The best cut gives more coverage, but it loses real hits. Both ideas stay off. The app does not change.**
**Reliability:** partly reliable. The kink check and the raw coverage are valid. The blind check of the new places
(limit b) did not run, because the kink check (limit c) already decides "no".

Kind: full verification. The build set was 22 Oksana points (the 20 studied points, plus 67 and 88 from the round-1
review). The measure set was 72 unstudied Oksana points (85 is out, because the round-1 review looked at it) and 11
Igor points (held out). Module: `tools/auto-analysis/ball_score.py`. Commits: 92553480, 86b8a03f, cb05e851. All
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

   - **Removed kinks (limit c: at most 1 of 30): FAILED.** Both readers saw a hit at 3 of 30: point 39 at 1888.005
     (far player), point 73 at 2869.885 (near player), and point 79 at 3142.976 (near player). No kept kink is within
     0.6 s of these 3, so these hits are lost. One reader saw an event at 5 more (hit 3, bounce 2; the other reader
     said flight or no ball). Both readers said flight at 22. Control: both readers saw an event at 7 of the 10 kept
     kinks. Estimate: about 7 lost hits in the 72 points (3 of 30, times 74), up to about 20 if all 8 are true.
   - Removed kinks with a kept kink of the same event within 0.1 s: 27 of 101. These do not lose an event.
   - Hand labels, flight segments, far -> cut: Vika 139 -> 144 of 162 balls, Iliya 96 -> 96 of 107, Edvard
     160 -> 160 of 172. Wrong places: 0 -> 0. Vlad 1436 -> 1595 of 1924 balls. Counted wrong places: 2 -> 7. In the
     pictures, 4 of the 5 new ones are the ball (window 1290, pictures 93 to 96, wrongly labeled "no ball"). The
     fifth one is on a dark box on a pole (window 1307), so true wrong places are 2 -> 3 (**limit d: fail by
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
   Igor gives the same direction. But the hypothesis is false by limit c): the cut joins flights across real hits.
   The joined fit has an error under 5 px, because the gravity fit has a free depth. A slow ball at a far-player
   hit, or a near-player hit with few finds, then looks like one arc. This is the risk that S2 named before the
   run. The 27 % of removed kinks that are near a kept kink were safe. CORRECTION (later, same day): the risk is not
   mainly in the kinks in a gap between two tracks. In the 30 read kinks, 2 of 8 kinks with no gap are a sure hit,
   and 1 of 22 kinks in a gap. The joined fit (0.65 to 2.3 px over 47 to 67 finds), the kink size and the 3D place of
   the fit do not separate the 3 hits from the flights. An audio hit (9 dB or more) within 0.08 s of the kink keeps 3
   of 3 sure hits, and also 7 of 22 flight kinks. The score is false by limit a): +0.05. It has almost
   nothing to add on these points, because the far finds already fill most of the gaps that it could fill. The
   expected +0.5 was too high: I took it from 2 build points (+17 and +6).
7. **New knowledge.**
   - The gravity fit error alone cannot tell a smooth flight from a hit: a hit that sends the ball along the
     camera view looks smooth in the picture, and the free depth of the fit takes it. The cut must also look at other
     evidence of a hit, for example the sound.
   - add_cuts (a new kink where one fit goes over two arcs) repairs point 67 (+12). But in the hand labels it put 2 of
     2 new kinks in the middle of a serve toss (a false event). Neither the fit of the parts nor the speed jump in the
     picture (toss 0.56 and 1.16 px per frame, lost kink of 67: 0.7) separates them. It stays off (`FLIGHT_ADD`).
   - Vlad can be measured: the app's court step saved his court corners.
   - Side finding (not proven): 4 Vlad labels in window 1290 (pictures 93 to 96) say "no ball", but the ball is
     there (`D:\bananashot-lab\ws\s3\r2\vlad1290b.jpg`).
   - Side finding (not proven): ball_3d already has `split_kinks` (A184), the same idea as add_cuts.
8. **Action points.**
   - Cut and score stay off. Nothing goes to the app.
   - Follow-up (hit work): the cut with an audio guard (a kink with an audio hit near it stays). Value: part of the
     +1.5 can stay without lost hits (a guess). Cost: about 1 day. The 30 read kinks are a ready test set
     (`private/kinkkey.json` + 2 reader files). The list of removed kinks at a hit: `D:\bananashot-lab\ws\s3\r2\gap-hits.md`.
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
- The guard was tuned on 3 sure hits. Only a new match can prove it.
- Known limit: the window time is w0 + frame / 60. A dropped video frame inside a window moves the audio window
  (Oksana: 5 drops, one of them a jump of about 1 s).
- Proof plan (no run; it waits for the finds of S5's high resolution test): Yana, `D:\PXL_20261219_1_Yana.mp4`.
  Control, cut, cut + audio + noise. Raw coverage (paired bootstrap), blind kink check (30 removed + 10 kept), blind
  place check (60 new places). "Yes" = gain of +0.8 or more with the 95 % range over 0, at most 1 of 30 removed kinks
  a hit or bounce for both readers, 90 % or more of the new places are the ball, and the control works (6 or more of
  10). Expected: +1.0 (0.5 to 1.7). Details: `D:\bananashot-lab\ws\s3\r2\plan.md`.
- The list of removed kinks at a real hit (for the work on late shots): `D:\bananashot-lab\ws\s3\r2\gap-hits.md`.
