# S5 quick-look fix 1: the detector at once when a player is lost (plan, 2026-12-26)

State: code and unit tests done on branch s5/quick-look (from origin/master). The run is prepared, not
started: the manager asks the user for the time first.
Kind: full verification of one app change (facts: which person the trigger pass reads).

## The fault

Yana's match, app point #28 (21:59.6). Saved data a_speed/full_m1220_s12.json, pictures
D:/bananashot-lab/ws/mgr/rel20/three.png. The near player walked out of the followed box at 21:57.8. The box
stayed on an empty place: crop pose scores 0.18, 0.22, 0.16 at 21:57.8, 21:58.8 and 21:59.8 (limit LOST 0.3).
The detector found the player again only at 22:00.8, after RETRY_S (3 s). The toss was in these 3 s, so the
trigger pass had no trigger.

## The change (RoughDeepSearch.Tracker)

- When the crop pose of a player that the last picture had (score LOST or more) falls under LOST, the detector
  runs on the same picture, and the poses of that picture come from the new boxes.
- Still missing after it: the next detector after RETRY_S (3 s), as before. A player that was already under
  LOST in the last picture gets no extra call, so an empty court does not cost a call at each picture.
- METHOD: "...-retry3-lostnow-..." (the saved parts of the old method are not used).
- Lostcalls counts the extra calls (also in calls).

The close look (the dense read, denseRead) has no check of the pose score. Its boxes come from the detector at
one anchor picture in each second, mixed between the anchor before and the anchor after. So a box can stay on an
empty place for at most about 1 s (between 2 anchors), and only when the detector at the anchors has the player
in the old place. The same kind of fault exists there, but much weaker. No change (manager).

## 1. Hypothesis

With the fix, the deep search of Yana's full match finds point #28, and it loses no marked point that the old
method finds. It is false if #28 is not found, or if one of the 6 points found today is lost.

## 2. Expected result

- Yana (m1220): the rows miss 9 marked points (#12, 28, 33, 71, 73, 100, 102, 104, 153). The old method finds 6
  (#12, 71, 73, 100, 102, 153), with 3 false finds (24:41.8, 49:49.0, 68:48.2). Prediction with the fix: 7 of 9
  (+#28), the same 6 kept, false finds 3 (2 to 5). Reason: #28 had a toss in the 3 s with a lost box; #33 and
  #104 have other causes (not known yet). Other changes of the boxes can move a few triggers.
- Igor (m1116, a control): the rows miss no marked point. The old method gives 8 finds, all false (not on a
  marked point). Prediction: 8 (6 to 11) false finds; no find on a marked point is possible.
- Extra detector calls, calculated from the saved trigger pictures (t3/lostcount.py, an upper count: a picture
  that has a planned detector call needs none): Yana 221 (90 near, 141 far) on 1,343 calls today (+16 %);
  Igor 183 (91 near, 93 far) on 1,795 calls (+10 %). One extra call: about 0.2 s (detector 125 ms + the
  player poses 31 ms + 2 crop poses 48 ms, from a_speed/prof.log). So about +44 s on Yana's deep search of
  490 s (+9 %) and +37 s on Igor's 741 s (+5 %). This is about 0.5 min for each hour of video. Calculated.
- Noise: 0. The deep search gives the same output on a repeat (a_speed: old_2 = old, s12_2 = s12 by cmp.py).
  A change of one find is a real change.

Limits: #28 found; none of #12, 71, 73, 100, 102, 153 lost. Report each new and each lost false find with its
time. Igor: no limit on the count; report the false finds and the calls.

## 3. Impact

- Pass: the fix goes to the app (merge by the manager). The trigger pass stops following an empty box for up
  to 3 s, at a cost of about 0.5 min for each video hour.
- #28 not found: the cause is after the trigger (the dense read or the filters); look at the trigger pictures.
- A point lost: look at the new boxes at that point before a decision.

## 4. What is run (the plan)

- Code: origin/master + this fix (branch s5/quick-look). Old = origin/master without the fix (the same build
  without the commit), run again, so that both runs have the same code apart from the fix.
- Tool: DeepSpeedCheckMain (as a_speed/full.py) on a_base/ctx_m1220.json and ctx_m1116.json: the app rows of
  the full app run, the gaps between them, the deep search on all gaps. Output: finds, drops, the people of each
  picture, the detector calls.
- Truth: truth.py (s5-truth checkout), the user's marked points; truth.serve_class for each find (point,
  first_serve, none_mark, none). Only the deep-search finds; curve suggestions are not in this output.
  Scorer: D:/bananashot-lab/ws/s5/qlook/score_q.py.
- Order and time (measured on 2026-12-25 with the same tool; each run alone under the heavy lock):
  1. Yana new: about 9 min. The answer to the hypothesis. Then compare with the saved old run at once.
  2. Yana old (master build): about 9 min. The reference with the same code base.
  3. Igor new: about 13 min. 4. Igor old: about 13 min.
  In all about 44 min of GPU. Not a TIME run: the time is a side number (the calls count is the cost).
- Stop rules: a run that is 2 times over its time (limit.py); an error; the old run of master not equal to the
  saved old run in the finds (then the saved files are not the reference).
- The user cannot use the GPU during these 44 min.

# Part 2, changed by the user: a static quick look at 4/s (plan, 2026-12-26)

The stepped quick look and the open-gap rule wait for the later speed work (commit b4ecec74, branch s5/quick-steps).
This part is on branch s5/quick-look-4 (fix 1 + the switches below). The app default stays the method of fix 1.

## The change (RoughDeepSearch.Quick, lab switches of DeepSpeedCheckMain)

- rate 4: the trigger pass reads the keyframes and, between each 2 keyframes, the frames nearest the quarters (one
  decode of all frames, one Tracker on all pictures). rate 1 = today.
- allTosses: each toss of a group is a serve (RoughServeDense.serves: the side of each toss from the pictures after
  the toss before). Off = only the first toss (today).
- close: close4 = today; close10 = all pictures of the 10/s grid; close4q = the 4/s pictures and the trigger-pass
  pictures in the same window. close4q is the answer to the Stas case (76:25.0): a quick look at 4/s starts the
  group 0.25 s earlier, the 4/s grid of the close look shifts, and the toss rule does not get its 2 pictures. The
  quick-look pictures are added, so a shift of the grid cannot remove them. At most 4 + rate pictures each second.
- variants: the close look reads the 10/s grid, and one run gives the finds of the 3 close looks with both toss
  rules (6 variants). The 4/s result is the part of the 10/s pictures on the 4/s grid; the boxes come from the same
  detector anchors, so these poses are the poses of a 4/s read.

## Small part (GO from the manager): Yana #28, #33, #104

- Input: qlook/ctx_m1220_small.json = a_base/ctx_m1220.json with 3 ranges (from the row before to the row after each
  point): 1289.0-1343.7, 1500.0-1548.7, 4283.0-4350.7 (84 s of gaps).
- Runs: run_q4.py small: quick rate 1 (fix 1) and rate 4, each with the 6 variants. Code: commit of this text,
  class snapshot qlook/classes4. Under the heavy lock, limit.py 10 min. Not a TIME run.
- Truth and score: qlook/score_q4.py (truth.serve_class; missed = marked point with no row; false = "none"; lost =
  a point of the saved run of today that the variant does not find).
- Saved data of today (a_speed/full_m1220_s12.json): no group at the 3 points.
  #28: the near player missing 1317.8-1319.8 (fix 1).
  #33 (near server): the highest near wrist at the 1/s pictures is 0.28 at 1518.8 (limit 0.3).
  #104 (far server): the highest far wrist is 0.25 at 4302.3.
  (My arm-height reading of the saved keypoints.)
- Predictions, written before the run:
  - rate 1 (fix 1), all variants: #28 found; #33 and #104 not found (no trigger at 1/s); 0 false finds.
  - rate 4, all variants: #28, #33 and #104 found (a guess: at 4/s a picture nearer the top of the toss is over
    0.3); false finds 0 to 2 in these 84 s.
  - close10 and close4q give the same points as close4 here; "all tosses" gives the same points (1 serve each).
- Stop rule: rate 1 does not find #28 (fix 1 does not work in this build): stop, no rate 4 conclusion.
- Time (calculated): about 1 min for rate 1 and 1.5 min for rate 4, with the model loads.

### Small part: result (run 11:32-11:34, 2026-12-26, commit 8e889f2e, alone under the heavy lock)

| Quick look | Missed points found | False finds | Lost serves | Search time (quick + close look at 10/s) |
|---|---|---|---|---|
| 1/s (fix 1) | #28, #33 | 0 | none (today has no find here) | 23.3 s (14.3 + 9.0), 3 groups |
| 4/s | #28, #33, #104 | 0 | none | 42.1 s (25.9 + 16.2), 5 groups |

- All 6 close-look variants (close4, close10, close4q; first or all tosses) give the same points in both runs.
- The sides are correct: #28 ad, #33 ad, #104 deuce (the truth sides).
- Arm heights (wristUp, measured):
  - #28: with fix 1, the near player is found again; 0.73 at 1319.79 (trigger).
  - #33: with fix 1, near 0.36 at 1518.76 (today 0.28 on the old box), just over the trigger limit 0.3. At 4/s:
    0.85 at 1518.01.
  - #104 (far server): 1/s far 0.22 at 4302.33 (no trigger). 4/s: 0.74 at 4301.58 and 1.05 at 4301.83.
- Predictions: #28 right; #33 at 1/s wrong (predicted "not found"). The saved data of today also had the near player
  missing at 1513.8-1515.8, so fix 1 changes the box there. But the trigger is only 0.06 over the limit. #104 right;
  false finds right (0).
- The stop rule did not apply (1/s found #28).
- Not checked: a lost serve (these ranges have no find of today); the full matches.

## App default (the user, 2026-12-26): fix 1 and the quick look at 4/s

The user chose fix 1 and the static quick look at 4 pictures each second (the manager's plan change, 2026-12-26:
"we want to apply not to the matches we have, but to the ones that we don't have on this computer"). The user did not
decide about "all tosses" and the close look, so the default stays the first toss and the close look at 4/s.

- RoughDeepSearch.QUICK_RATE = 4; Quick() = rate 4, first toss, close4. The other values stay lab switches
  (DeepSpeedCheckMain: rate, all, close4 / close10 / close4q, variants). A lab switch saves no part.
- The branch also has the court rule of the far player (s5/court-app merged in, one conflict in the Tracker: the
  court map goes through ModelReader). METHOD "deep-v4:key+q4-track6-retry3-lostnow-..._farcourt".
- Time estimate: OnnxRoughRunner.DEEP_GAP_SECONDS (0.70 s for each gap second) is not changed. The small part of Yana
  took 1.8 times the time of 1/s (23.3 s to 42.1 s), so the estimate of the deep search is now too short, by a guess of
  1.5 to 1.8 times. A new value needs a measured full match.

### close4q on saved data (no run): the Stas case 76:25.0

Script tools/auto-analysis/quick_look/close4q_saved.py on ws/s5/a_pics/b (the quick look at 4/s of the 4 lab
matches, 113 marked points as missed points, 38 gaps with nothing; the method of the manager's ws/mgr/step/step.py).
The toss rule is a port of RoughServeDense; the port gives the saved close4 tosses in 251 of 251 groups.

| Close look | Points seen (of 113) | False finds in the 38 gaps with nothing |
|---|---|---|
| close4 (the default) | 102 | 6 |
| close4q | 103 | 6 |
| close10 | 104 | 9 |

- close4q keeps Stas 76:25.0: the quick-look picture at 76:24.28 has the far wrist at 0.89 (the 4/s grid of the close
  look has 76:24.03 at 0.62 and 76:24.33 at 0.28, both under ON 0.70). With it, the far episode starts at 76:24.28.
- close4q loses no point that close4 sees, and adds no false find here. close10 sees also Iliya 23:14.3.
- close4q needs no new model run: the quick-look pictures are already read (at most 4 more pictures each second in
  the window).
- Limits: saved data of the lab picture test (the poses of the quick look come from its tracker, as in the app; no
  court rule in that data). One case (Stas) is the only difference; not a proof in general.

### Branch s5/quick-look-app (the manager, 2026-12-26)

- s5/quick-look-app = s5/court-app with s5/quick-look-4 merged in (the merge has no new conflict).
- Fix 1 calls the detector again on the same picture when a player is lost. That call must use the court rule too.
  In 7c708a97 it already did (the court map was a field of ModelReader). Now the Tracker holds the court map and
  gives it to each detector call (PoseReader.players has a toCourt argument), so a unit test can check it:
  "the detector call at once after a lost player also uses the court rule".

### close4q as the app default (the manager's review, 2026-12-26)

- Quick() = rate 4, the first toss, close look close4q. The app path takes the toss, the end and the side from the
  close4q pictures (before: only the 4/s grid pictures; close4q was a lab switch).
- "Continue the run": the saved trigger part of each gap (RoughDeepStore version 2) also holds the quick-look people
  that a close look can use (RoughDeepSearch.keptQuick): from 1 s before to 4 s after each trigger of the gap, and the
  first 4 s and the last 1 s of the gap (for a group of a trigger in the gap before or after). A run with no stop
  uses the same kept pictures, so both runs give the same close-look pictures. Unit test: "a continued run has the
  same close-look pictures as a run with no stop" (also: the kept pictures hold all pictures of each group window).
- Output.lostCalls: the detector calls at once after a lost player (fix 1). The summary line and run.log show it
  ("N detector calls (M after a lost player)"). No limit.
- METHOD "..._ten-3+4-4ps-1+2_close4q_edge3-5_...", so saved parts of the method before are not used.
- Open item: DEEP_GAP_SECONDS (0.70) stays; it must come from the measured full match before the release.
