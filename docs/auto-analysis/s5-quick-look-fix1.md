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
