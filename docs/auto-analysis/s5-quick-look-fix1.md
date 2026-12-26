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

# Part 2: the stepped quick look (plan, 2026-12-26)

State: code and unit tests done on s5/quick-look, after fix 1. Lab switches only; the app default stays step 1 (the
method of today with fix 1). Nothing has run. The run needs the GO of the manager.
Kind: quick check on 3 small parts, then a full verification on 2 full matches.

## The change (RoughDeepSearch.Steps, lab switches of DeepSpeedCheckMain)

- Steps "1", "1-2" or "1-2-4". Step 1 = the keyframes, as today. A later rate r reads, between each 2 pictures of
  step 1, the frame nearest to each place 1/r .. (r-1)/r that no earlier step read (2/s: the middle; 4/s: the
  quarters). Each step has its own Tracker on its own pictures.
- A group of a later step is not read when all its triggers are in the dense window (first trigger - 1 s .. last
  trigger + 2 s) of a group read before ("done"), or just after a row end ("edge", as today).
- Stop on: a gap gets the next step only when the dense read of the steps before gave no toss in it. Each step then
  has its own decode. Stop off (the measurement): steps 2 and 3 are read in one decode of each gap, because the full
  decode is the largest cost of a later step (lab matches: 0.24 s for each video second, against 0.075 s for the
  keyframes; a_pics clock, measured).
- "Only open gaps" on: steps 2 and 3 only in the open gaps. A gap is complete when the found rows just before and
  just after it (not the rows that the fault rule removed) have a sure read, the same server end and the other side.
- The run records each group (step, gap, read or why not, the toss, all tosses of its dense read, calls, seconds),
  each step in each gap (pictures, calls, decode and model seconds), the open flag of each gap, and each picture with
  its step and the 2 wrist heights. From one run with stop off and all gaps, it gives the finds of all variants
  ("1", "1-2 stop/all open/every", "1-2-4 stop/all open/every"). Variant "1" is fix 1 alone.
- A toss of a later step less than 1.5 s from a toss of the same end of an earlier step is the same toss.

Check of the "only open gaps" rule against the code: the rows of the input hold the removed rows too, so the rule
must use the found rows only (done; DeepSpeedCheckMain now gives the removed rows of the context to the serve
output). With no serve step, all gaps are open. Doubles: a read is sure only with a trusted court, so a match with no
court has all gaps open. A missed point stays hidden in a complete gap in these cases: 2 missed points in one gap; a
missed point at an odd game end when the game before had 5 points (the server end stays, and the 2 rows show the
other side); a wrong sure read. Calculated from the rules, not counted.

## 1. Hypothesis

With "1-2-4 stop", the deep search finds Yana's points #28, #33 and #104, and it keeps each point that step 1 finds.
It is false if #33 or #104 is not found (#28 is the target of fix 1), or if a point of step 1 is lost.

## 2. Expected result

- Small parts (Yana #28, #33, #104; the gaps around them, 84 s): step 1 with fix 1 finds #28; steps 2 and 3 find
  #33 and #104. Reason: the manager's check on the saved data (ws/mgr/step/step.py) shows that more pictures see
  more serves; #33 and #104 have the same side two times around them (open gaps). A guess for each point.
- Yana full match (the rows miss 9 marked points): today 6 of 9, false finds 3. Fix 1: 7 of 9. "1-2-4 stop":
  9 of 9 (8 to 9), the 7 kept; false finds 3 to 8 (a later step reads gaps with no serve, so it finds more wrong
  tosses). "1-2-4 stop open": the same points, fewer false finds.
- Igor (the rows miss no point): today 8 false finds. "1-2-4 stop": more false finds (8 to 16); "stop open": 8 to
  11. No marked point can be found (the rows have all).
- Wrong stop (a false toss of step 1 stops the gap, for example Vika 45:20.5): counted as the points that "all"
  finds and "stop" does not.
- Hidden by the open rule: the points that "stop every" finds and "stop open" does not. Expected 0.
- Noise: 0 (the deep search gives the same output on a repeat).
- Cost (calculated from the lab times, not measured on these matches): steps 2 and 3 in one decode, about 0.42 s
  for each gap second (decode 0.24 + about 3 pictures of models). With the stop, the cost of the product variant is
  smaller; the run measures it for each gap and step.

Limits: "1-2-4 stop" keeps all points of step 1, and finds 1 or more of #33 and #104. The false finds of each variant
are reported with their times; a decision about false finds is for the manager and the user.

Truth: the user's marked points and marked faults (truth.py: serve_class point / first_serve / none_mark / none).
False find = "none" (no marked point and no marked fault). Only the deep-search finds; curve suggestions are not in
this output.

## 3. Impact

- Pass: "1-2-4 stop" (or "stop open") can go to the app as the next change, with its cost in minutes for each hour.
- #33 and #104 not found: the step idea does not help these points; look at their pictures before a new idea.
- A point of step 1 lost: the stop or the "done" rule is wrong; look at that gap.

## 4. What is run (the plan)

- Code: s5/quick-look (fix 1 + part 2), one build in its own class folder (as t3/classes), DeepSpeedCheckMain with
  "- 1-2-4 all every". Today = the saved master runs (a_speed/full_m1220_s12.json, full_m1116_s12_2.json): master
  has no change of the rough code since speed-up 1 (35594a31, 2026-12-25 12:14), before these runs.
- Each part alone under the heavy lock, with limit.py (2 times the time). Not a TIME run.
  1. Small parts: qlook/ctx_m1220_p28.json, _p33.json, _p104.json (the range from the row before to the row after
     each point). About 3 min in all (calculated). The answer for #28, #33, #104. Stop rule: an error, or a variant
     "1" that does not find #28 (then fix 1 does not work in the new build).
  2. Yana full match: about 37 min (calculated: step 1 about 9 min, steps 2 and 3 about 25 min, new dense reads
     about 3 min).
  3. Igor full match: about 52 min (calculated).
  In all about 92 min of GPU. The user cannot use the GPU in this time. Part 1 can run alone first.
- Score: qlook/score_q.py extended for the variants (to do before the run): each variant of the output, the points
  found, the false finds, the wrong stops, the hidden points, and the cost of each variant from the step counts.
