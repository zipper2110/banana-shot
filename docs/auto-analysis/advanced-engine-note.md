# Engine note: how an advanced run works in the first version (S5, 2026-12-29)

Step 2 of `advanced-tab-plan.md`. Read only: no detection run, no time measurement, no code change. Code read: `auto-detect` 371003cd, `master` 7a09e61f.

**Recommendation: way B, in two parts.** First: Basic gives the clips, and the Python run uses them, with the ball stage on the full match range.
Second: the ball stage only in windows, after a test on saved data. Way B is **not** faster than way A: the first part is slower, and the second part takes about the same time. Its value is the better clips,
servers and possible points of Basic. A 90 min match takes about 2.6 hours with way A, and about 3.2 hours with the first part of way B (Basic alone: about 35 min).

## 1. What must change

Before this work, `detect.py` could not take clips from outside (now it can: part 8). It made them itself (`rally_model.predict`, then `chain.segments`). `chain.winners` already takes a list of
clips, but it also adds, removes and moves clips (9 rules, for example `FAULT_SIDE`, `SERVE_ANCHOR`, `START_CLAMP` and the serve gate).

| | Way A: the full Python run | Way B: Basic, then Python on its clips |
|---|---|---|
| `detect.py` | nothing | Small to medium: a setting `rows` (clips, servers, the curve of Basic), no image and rally stage, a mode in which the chain keeps the clips. Later, medium: ball windows (the plan of the ball parts takes one continuous range today) |
| App | Small: the script path (part 5), and two runners side by side (`LabDetectSetup` replaces the Basic runner today) | The same, and medium: one runner that starts Basic, then Python (progress, stop, continue), and the join of the two results |
| Review | The rows have no possible points | The rows of Basic with more fields. Possible points: see part 3 |

(Small = less than 100 lines, medium = 100 to 400. These are guesses.)

**No stage needs the full match.** The score decoder is off (`CHAIN_DECODER` 0): each clip gets its winner from its own ball flights. The flights run in parts of 30 s.
But four steps need **all clips in their order**: who is at the near end (shirt colors), the change of clothes, the end change, and the fill of a missing server. They take seconds.
The app makes the score from the winners after the review. Python does not make it.

## 2. Time for each hour of match (RTX 3060 Laptop, 4K 60 fps)

| Run | Minutes | Source |
|---|---|---|
| Basic alone, with the search for missed points | 21 to 25 | measured (3 matches, 2026-12-27) |
| **A** | **103** | measured (E312, Misha: ball 74, court 14, pose 9, media 3, flights 2) |
| **B, ball on the full range** | **124 to 127** (103 after a Basic result that is ready) | calculated |
| B, ball only at the clips and possible points (58 % of the range) | 93 to 97 (72) | calculated; it loses most serve faults |
| B, the same and 6 s at each other toss that Basic sees (about 67 %) | 101 to 105 (80) | share is a guess; the faults are not measured |
| B, the same and 26 s before each clip (88 to 91 %) | 115 to 119 (94) | calculated; keeps the full fault search |

- The shares come from the saved Basic results of Yana, Igor and Edvard, with 3 s before and 4 s after each clip. Each window has 1.1 s for the seek (E363).
- E84: windows at 51 % kept 13 of 122 fault candidates. A143/E329: the old clips needed 80 to 89 % of the video, so the run was only 8 to 15 % shorter,
  and 1 to 10 of 129 fault clips were lost. The clips of Basic are better now, so the windows can be smaller. Nobody measured the winners with them.

## 3. What the full Python run loses against Basic, and possible points

| Igor (195 points) | Python run, 8 December (E234) | Basic of 2.1.0 |
|---|---|---|
| Points found | 99.5 % | 195 of 195 |
| Wrong clips | about 4 in 100 (with the fault clips) | 1 of 197 |
| Server right | 190 of 194 | 192 of 192 |
| Winner right | 84.5 % | no winners |

- Misha: the Python run missed 6 of 172 points. There is no saved run of the released detection on that match.
- Way A also has no possible points, no record of removed fault clips, no "maybe" places, no doubles, and no match of several files. With no good court it gives only clips.
- The chain was built with the old clips. With the clips of Basic, the winners can be better or worse: **not measured**.
- So a run of several files, or of doubles, stays Basic in the first version. The tab must say it.

**A possible point in way B.** The ball stage also covers the possible points. The chain runs two times: first with the clips only, then with the clips and the possible
points. The second pass gives each possible point its winner, shots and speeds, in its own record. So a wrong possible point cannot change the clips. When the user accepts
it, the app copies these values: no new run. A clip that the user adds by hand gets no advanced data in the first version.

**The join.** Basic decides the start, the end, the server, the side, the possible points and the removed clips. Python adds the winner, shots, speeds, net hits, faults, the near player and the looks.

## 4. The lab on this PC: ready

- Python 3.13.2 and all packages load (torch 2.14.1 with CUDA, ONNX Runtime 1.22 with CUDA). All 30 modules of `detect.py` that I tried load, from a checkout of `auto-detect`.
- The model files are there: ball (`ball_e38.pth`), rally (`rally_ball_t2_h`, 3 files), DINOv2, and the two pose models. The pose models are only in the cache
  `C:\Users\leetv\.cache\rtmlib`. If somebody cleans it, the run downloads them again. Copy them to `ext\weights`.
- Disk: a run writes about 2 GB for each hour of 4K video (E343). D: has 91 GB, so this is sufficient.
- **Memory is the weak point.** The PC has 16 GB. At the check, 2.7 GB was free, and other programs used 2.8 of the 6 GB of the graphics card. Python must start after Basic closes its models.
- Missing: the right script path (part 5). Not checked: a model on the graphics card, and the run itself.

## 5. The path of the script

`DetectLab.load` takes the first file that is there:
1. the property `bananashot.detectScript` (for tests);
2. `tools/auto-analysis/detect.py` in the working folder of the app. This is its own checkout, as for `target/native` in `ApplicationLayout`;
3. `script` of `autodetect.json`, as today.

The log names the path that it uses. `python`, `workRoot` and `HF_HOME` still come from the file. So the file of the user does not change. An installed app has no `tools` folder and no such file:
it shows "not available". Size: about 15 lines and one test.
Also: the file has no `labTools`, and the default is on. So the Expert tab shows on this PC.

## 6. Shipping later

- Python needed today: all stages after Basic. CUDA in practice: only the ball stage. The CPU is much too slow for it (guess of the app: 20 times the match length).
- Possible way: the ball network as ONNX on the WebGPU part that Basic ships already. The court search is in Kotlin already. The flights and the chain are plain numerics
  (NumPy, SciPy, OpenCV): the largest part of a port. Speed on WebGPU: not measured.
- Licenses: DINOv2 is Apache-2.0 and ships now. The code of the ball network (WASB) is MIT, but the terms of its weights and training data are not verified; our version learned from them.
  The rally, chain and end models are ours. **The pose models of the Python run (humanart, body7) must not ship** (the user, 2026-12-14). The app has the COCO pair in place of them.

## 7. The first version and the smallest first step

1. **First step, no graphics card:** the setting `rows` in `detect.py` and the mode that keeps the clips. Then a quick check on Igor. His ball file, flights, poses and pictures are saved.
2. Then the path (part 5), the runner and the join (S2), with the ball on the full range. This keeps the serve faults.
3. Then the windows, if the quick check allows it. They save about 23 min for each hour.

**Decision of the manager (2026-12-29): way B is accepted.** The first version has the ball on the full range. The ball windows come only after a test of their own.
Singles and one video file only, and the tab says it.

## 8. The setting `rows` (written 2026-12-29)

- `rows` in the settings file = the path of the `result.json` of the Basic run. With no `rows`, a run does the same as before.
- The run stops with a clear message for a result of another video, a match of several files, doubles, or wrong times.
- It makes no image stage and no rally model. The audio stage stays, because the flights read the audio hits.
- The chain adds, removes and moves no clip. A server and a side that Basic knows stay. The chain fills only a missing server or side.
- Two passes: first the clips, then the clips and the possible points. Only the possible points take values from the second pass.
- `result.json`: `rallies` = the clips of Basic in the same order with the new values. `possible` = the possible points with the new values (`id` = the id of the app).
  `rowsFrom` = what the run read. `curve`, `removedRows`, `format` and `deepSearch` come from Basic.
- With no good court, or after an error in the winner stage, the clips of Basic stay, with no winners and a warning.
- **Open:** the confidence level reads the time from the clip start to the serve. Its limits (0.5 to 2.1 s) were measured on the starts of the Python run, and a possible point starts 0.56 s
  before the toss. So the "sure" mark can be wrong in the new mode (result: part 9). Winners do not use it. The check counts it as a side number. If it is clearly wrong, it needs new limits before the review shows it (the review counts the winners that are not sure).

## 9. The quick check on Igor (design of S5 with the changes of the manager, 2026-12-29; written before the run; the user gave the go on 2026-12-29)

Kind: quick check. It can stop way B or give a reason to continue. It does not prove the winners in general (one match).

- **Hypothesis:** with the clips of Basic, the winners are not worse than with the clips of the Python run. It is false if the net loss is 5 or more points on the same points, or if form 2 gives no winner on 5 or more points where form 1 gives one.
- **Form 1, the baseline:** the clips of the Python run, with the code of today. **Form 2:** the clips, servers and sides of Basic (`rows`). Both forms use the same code commit, ball file, flights, poses and pictures.
- **Expected:** form 1 near 84.5 % right (E234, older code). Reason: the chain changed only a little after it. Form 2: the same within 4 points net (a guess: the chain is the same, and the clips are cleaner).
- **Gate:** if form 1 is more than 3 in 100 away from 84.5 %, stop and find the cause before form 2 counts.
- **First number, it decides:** only the points that both forms find, and where both forms give a winner. I give right to wrong and wrong to right apart. Net = right to wrong minus wrong to right.
  **"No" = net 5 or more** (2.6 in 100 of 195). A point with no winner in one of the forms does not count here.
- **Lost winners, they decide too:** the points where form 1 gives a winner and form 2 gives none. **5 or more = "No"**, because the first number does not show this loss. I report the opposite case too.
- **Second number:** right winners of all points with a winner, for each form alone.
- **Noise:** the chain gives the same result each time, so two equal runs have no difference. The error comes from the small number of points: with 10 changed winners, a net of 3 can be chance. A net of 5 is thus a warning, not a proof.
- **Truth:** the marks of the user: 195 points with a winner (`gt.json`; its 2 `NONE` marks do not count), and the end of the winner in `ends.json`. No model learned from Igor, but some chain rules came from errors on Igor with the clips of the Python run (`shot_chain.py`, `chain.py`). So form 1 can look a little too good.
- **Match rule:** `lab.match_points`: one clip for one point, with an overlap of half of the shorter one or more.
- **Inputs (read only):** `data\m1116` (flights `fullflights_s0.35.json`, `pose.npy`, `net_events.json`, `hits.npy`, court files, `rally_prob_ball.npy`), the pictures in `ws\s4\ho\base\m1116\kf`, and the Basic result `ws\mgr\rel21b\runs\igor\result.json`.
  The run works on a copy in `ws\s5\advanced\check`. The flights are the saved ones: the check tests the chain of today, not the flight code of today.
- **Before form 1:** compare the video of the Basic result with the video of the lab data (the same file and the same time base), and count the 195 marks.
- **Side numbers:** the faults of the 70 marks that each form finds, and the share of "sure" winners that are right.
- **Time:** about 10 min of CPU for the two forms (a guess: the shirt colors of the new clips need new picture reads). First 10 clips are timed. The run stops at 2 times the estimate from this part. It uses the heavy lock, and it writes a line for each step.
- **It cannot show:** the value for possible points (Igor has only 7), other matches, and the ball windows. The windows are not in this check. They get their own test.
- **Impact:** "yes" = continue with way B. "No" = first find which clips change the winners (start, end or server), then correct the chain or use way A.

### Before the run (2026-12-29)

- The Basic result and the lab data have the same video id, the same length (8891 s) and the same time base (the true frame times from 0).
- 197 marks: 195 with a winner (98 near, 97 far) and 2 `NONE`. The winner end in `ends.json` agrees with the winner and the near player of all 195.
- The count of E234 gives 84.5 % (164 of 194 found points). It counts a point with no winner as "far wins". I use this count only for the gate of form 1.
  In all other numbers, a point with no winner is its own class.
- The saved full run of 12 December gives 86.1 % with the same count. So form 1 can be nearer to 86 than to 84.5. The gate does not change.
- A marked fault is found when a clip has a fault candidate from 0.5 s before to 0.5 s after the mark. I also count the candidates at no mark.
- Differences between the forms: the clips, the servers and sides, and the probability curve of the end rule (form 2 has the curve of Basic). All three come with the Basic result.
- Both forms use the serve events of the full video. An app run would use only the match range of the user. This has no effect on a clip in the range.
- Code: a copy of dadc289d. Scripts: `ws\s5\advanced\check\check.py` and `compare.py`.
- **Review of the setup** by an agent that did not do the work: no blocking fault. Added before the run: a comparison of form 1 with the saved run of 12 December, point by point (the gate alone can miss a fault of 5 points),
  and the removal of all lab variables. The sentence about Igor as held-out data is corrected.
- **Time:** 10 clips took 1.9 s, with the pictures. New estimate: 2 min for both forms (the first estimate was 10 min). The run stops after 4 min.

### Result (2026-12-30): not "No". Way B continues.

**Reliability: partly reliable.** The counts are right (three separate counts agree) and both limits are far away. But only 6 winners changed, 2 of the gains are luck, and Igor is an easy match for Basic.

**Observation:** the run took 52 s (00:03:19 to 00:04:11): form 1 7 s, form 2 44 s, most of it for the pictures of the shirt colors. A line for each 50 clips. No error, no chain fault. The run was the planned one.

| Points of 195 (measured) | Form 1: clips of the Python run | Form 2: clips of Basic |
|---|---|---|
| Winner right | 165 | 167 |
| Winner wrong | 24 | 22 |
| No winner | 5 | 6 |
| Point not found | 1 | 0 |
| Right, of the points with a winner | 87.3 % | 88.4 % |
| Server right | 190 | 195 |
| Marked faults with a candidate (of 70) | 50, and 9 at no mark | 55, and 10 at no mark |
| "Sure" winners on points, right | 50 of 50 | 33 of 34 |

- **Gate:** passed. Form 1 has 86.1 % with the count of E234 (1.6 above 84.5 %), the same as the saved run of 12 December. Two points differ from that run (31:17 and 46:40). The cause is the rule for a ball on the line (A190).
- **First number:** 188 common points. 1 right to wrong, 4 wrong to right: 3 net better. The limit for "No" was 5 net worse.
- **Lost winners:** 1. Gained: 0. The limit for "No" was 5.
- **Prediction:** right (within 4 points net).

**The changed points.** In each one, the shots are almost the same, and the **end** of the clip changes which shot is the last one. Servers and sides changed no winner that we can see.

| Time in the video | Change | Cause |
|---|---|---|
| 9:12 | wrong to right | End 1.3 s earlier. A false far shot falls away. A good reason |
| 41:22 | wrong to right | End 1.7 s later. The last near shot counts now. A good reason, but a weak case (0.70) |
| 85:25 | wrong to right | **Luck.** Marked as a serve fault. Both forms call the serve "in". Form 2 counts a later touch of the ball |
| 111:27 | wrong to right | **Luck.** Marked as a serve fault. The clip ends 7.8 s after the mark, so ball play after the point counts |
| 30:23 | right to none | End 0.7 s later. The serve into the net was seen, but the ball handling after it became the last shot |
| 36:18 | right to wrong | End 0.7 s later. A bounce after the end of the point became the landing of the last shot |

The point at 113:11 is new in form 2, with a wrong winner.

**Interpretation:** form 2 is not worse. It is also not shown to be better: 4 against 1 can be chance, and with no lucky points it is 2 against 1, and 1 lost.

**New knowledge**
- The clips of Basic can replace the clips of the Python run on this match. The rally model is not necessary for the winners.
- The chain is sensitive to the clip end, most of all for points that end with a serve fault (3 of the 6 changes).
- The "sure" mark is not shown to be wrong, but it is given less often: 34 in place of 50. 21 marks are lost, and 20 of these winners are right. About half of the loss comes from the earlier starts, and about half from the other ends.
  The one wrong "sure" winner is at 91:51. Its clip ends 2.9 s before the mark. Form 1 has the same wrong winner, but does not call it "sure". So new limits for the start alone are not sufficient.
- Side finding (not proven): 6 more marked faults have a candidate, and 1 is lost. In about half of them, form 1 had the fault in a clip.

**What it does not show:** other matches, clips that are less clean (the Basic result of Yana has more false clips), the possible points (4 of 7 got a winner, no truth), and the ball stage in a real run. The video pictures were not looked at for the changed points.

**Action points**
1. Continue with way B. No change of the chain now.
2. Do not show "sure" as a strong promise in the review before a second match.
3. Follow-up 1 (highest value): the same check on Misha. Its flights are saved. It needs a Basic run (about 1 hour of graphics card, estimated) and then 1 min of CPU. Hypothesis: the net loss is less than 5 points there too.
4. Follow-up 2: a rule for the last shot that does not depend on the clip end so much, first for the points that end with a serve fault. Only after follow-up 1.

**Review of the result** by a second agent that did not do the work: the same counts, verdict "partly reliable". It found the two lucky points and the causes of the lost "sure" marks. I checked the changed points, the wrong "sure" winner and the fault counts on the raw rows. I did not check its split of the lost "sure" marks.

## 10. The same check on Edvard (order of the manager, 2026-12-30; written before the run)

Kind: quick check, the second match. Igor and the method: part 9. No graphics card, no new detection.

- **Hypothesis:** also on Edvard, the winners with the clips of Basic are not worse than with the clips of the Python run.
- **Limit, scaled to 148 points:** "No" = net 4 or more points worse on the points where both forms give a winner, or 4 or more lost winners. For both matches together (343 points), 2.6 in 100 is 9 points.
- **Expected (guess):** net between 3 better and 3 worse, 0 to 2 lost winners. About 85 to 92 % of the winners right in both forms. Reason: on Igor only the clip end changed winners, in 6 of 188 points. The ends of Basic are not much different here.
- **Impact:** "yes" on a second match makes way B safer, and Misha can wait for a night. "No" = the last-shot rule (part 12) comes before the advanced run of the app.
- **Forms.** All 4 have the same flights, net events, poses and court files:
  - `app1` against `app2`: the same as forms 1 and 2 of Igor. **This pair decides.**
  - `held1` against `held2`: the rally model, the case tables and the end model did not learn Edvard. This is a side number.
- **Gate:** `held1` is the lab benchmark. The known answer is the entry of 12 December: 128 of 144 right (88.9 %) with the count of E234. More than 3 in 100 away = stop and find the cause.
- **What makes the match weak as a proof:** the chain rules were fitted on Edvard and 3 other matches, with clips of the Python run. So form 1 can be too good. The model of Basic also learned from Edvard, so its clips can be too good too.
  The match can show a fault of way B. It does not prove the level of right winners.
- **Inputs, checked:**
  - Video: the same file for the lab data and for Basic (same id, 5652 s, frame times from 0).
  - Truth: 153 marks, 148 with a winner (65 near, 83 far), 5 `NONE`. No conflict between the marks and `ends.json`. Edvard has no marks of first-serve faults, so there is no fault number.
  - Flights: `data\m1030` has more than 20 versions, all of November. The newest (`fullflights_s0.35_ev.json`) is older than the code of today. So I use the flights and net events that the lab bench made on 12 December
    (`ws\s1\bench\flights\37bc5665ef92d3fc`). After that time, of the flight code only `lab.py` (a training mask) and one function of `court_fit.py` changed. The flights do not use them. The ball input of the rally model comes from the same flights (`wasbf\a41b164187d295ff`).
  - The flights cover 700 to 5375 s. Basic has 148 clips in 700 to 5365 s, 1 possible point, and 1 clip with no server.
- **No pictures of Edvard are saved.** A clip with no saved shirt colors takes the colors of the old clip with the largest overlap. The colors give only the names of the players, so I count only the winner end (near or far), as for Igor.
- **Time:** about 1 min (estimated from Igor). The run stops after 3 min. Scripts: `check_edvard.py`, `compare_edvard.py`. Code: the same copy of dadc289d.
- **Review of the setup** by the agent of part 9: one blocking fault, corrected before the run. The fits without Edvard also need `flights_s0.35_ev.json` in the work folder. Added: the list of the points that differ between `held1` and the lab
  entry must be empty or explained. Known before the run: Basic has no clip at one marked point (75:48, winner P1). It is in neither deciding number, so I report it apart.

### Result on Edvard (2026-12-30, run 00:12 to 00:13, 18 s of CPU for all 4 forms)

**The answer: not "No". On Edvard the winners with the clips of Basic are not clearly worse. Way B can continue. But Edvard is a weak test.**
**Reliability: partly reliable.** The counts are exact (counted again by a second agent with its own code). The clips of the deciding pair are almost the same: in 144 of 145 points the ends differ by 0.7 s or less.

**Gate: exact.** `held1` gives the same 148 rows as the lab entry of 12 December, 128 of 144.

| 148 points with a winner | Right | Wrong | No winner | Not found | "Sure" right / wrong | Server right |
|---|---|---|---|---|---|---|
| `app1`: clips of the Python run | 129 | 12 | 4 | 3 | 46 / 1 | 144 |
| `app2`: clips of Basic | 128 | 13 | 6 | 1 | 30 / 1 | 147 |
| `held1`: side number | 125 | 10 | 9 | 4 | 28 / 0 | 143 |
| `held2`: side number | 126 | 14 | 7 | 1 | 37 / 4 | 147 |

| Deciding numbers | Limit for "No" | Edvard, app pair | Edvard, held pair | Igor | Igor + Edvard (app) |
|---|---|---|---|---|---|
| Common points with a winner | | 139 | 134 | 188 | 327 |
| Right to wrong / wrong to right | | 1 / 0 | 3 / 1 | 1 / 4 | 2 / 4 |
| Net worse | 4 (Edvard), 9 (both) | **1** | 2 | -3 (better) | **-2 (better)** |
| Lost winners (gained) | 4 (Edvard), 9 (both) | **2** (1) | 0 (3) | 1 (0) | **3** (1) |

Both matches, 343 points: right 294 to 295, wrong 36 to 35, no winner 9 to 12, not found 4 to 1.

- **Expected against actual:** as expected (net 3 better to 3 worse, 0 to 2 lost winners). 91.5 and 90.8 % of the winners are right (expected 85 to 92 %).
- **The 3 worse points** have the same shots in both forms. The end is 0.7 s later, and one more flight comes into the decision:
  - 45:57: right to no winner. The first winner was luck: it probably came from the ball toss of a serve.
  - 70:56: right to no winner. The winner was right, but the stated reason was wrong. Then ball handling became the last shot.
  - 85:23: right to wrong. The first reason is weak too: the ball "stopped" at the net, but later flights continue on the other side.
- **Correction:** I wrote before the run that Basic has no clip at 75:48. One clip of Basic covers both 75:38 and 75:48. The match rule gives it to 75:38, where the winner is right.
- **"Sure" is given less often:** 47 to 31 on Edvard, 50 to 34 on Igor, 97 to 65 together.

**What it does not show**
- It is not a second independent proof. The chain rules and the Basic model learned from Edvard. The held pair is the harder test (13 of 143 ends differ by 1.5 s or more), and it is the worse one, but it is inside the limit.
- The limits can find only a large fault. With 3 worse of 141, the loss can still be up to 6 % (95 % limit).
- That Basic is better: 4 against 2 is chance.
- Matches with less clean clips, the possible points, faults on Edvard, and the ball stage in a real run. Nobody looked at the video of the changed points.

**Action points:** 1. Way B continues, no change of the chain. 2. Misha stays necessary as the independent second match. 3. The last-shot plan: part 12.

## 11. The levels of the "sure" mark (written before the count)

Question of S4: which small group of points holds most of the wrong winners? Data: form 2 of Igor and `app2` of Edvard. For each `confidentLevel` 0 to 4: the points, right, wrong and no winner. I compare the existing levels and `pBall`
(its distance from 0.5). For each choice: how many points the user must look at, and how much of the wrong winners the group holds. No new limit is made from these two matches.

### Result

Form 2 of Igor and `app2` of Edvard. Each cell: right / wrong / no winner. The second agent counted the same numbers.

| Level | Igor, 195 points | Edvard, 147 points | Both, 342 points | Wrong share of the winners, both |
|---|---|---|---|---|
| 0 | 78 / 13 / 6 | 44 / 8 / 6 | 122 / 21 / 12 | 14.7 % |
| 1 | 45 / 5 / 0 | 29 / 1 / 0 | 74 / 6 / 0 | 7.5 % |
| 2 | 11 / 3 / 0 | 25 / 3 / 0 | 36 / 6 / 0 | 14.3 % |
| 3 | 22 / 0 / 0 | 15 / 1 / 0 | 37 / 1 / 0 | 2.6 % |
| 4 | 11 / 1 / 0 | 15 / 0 / 0 | 26 / 1 / 0 | 3.7 % |

The groups to look at. "Probability" = the probability of the called winner, `max(pBall, 1 - pBall)`. The field `confidence` of the row has the same value. The 12 points with no winner come on top.

| Group | Igor: points of 189, wrong caught of 22 | Edvard: points of 141, wrong caught of 13 | Both: points of 330 | Wrong caught of 35 | Wrong share in the group |
|---|---|---|---|---|---|
| Level 0 | 91, 13 | 52, 8 | 143 (43 %) | 21 (60 %) | 15 % |
| Level 0 or 1 (the review today) | 141, 18 | 82, 9 | 223 (68 %) | 27 (77 %) | 12 % |
| Level 0 to 2 | 155, 21 | 110, 12 | 265 (80 %) | 33 (94 %) | 12 % |
| Probability under 0.76 | 37, 7 | 15, 5 | 52 (16 %) | 12 (34 %) | 23 % |
| Probability under 0.81 | 59, 12 | 32, 5 | 91 (28 %) | 17 (49 %) | 19 % |
| Probability under 0.86 | 91, 16 | 54, 10 | 145 (44 %) | 26 (74 %) | 18 % |

- **The probability separates better than the level.** Under 0.86 it catches about the same as "level 0 or 1" (26 against 27 wrong winners) with 78 fewer points to look at. The direction is the same in both matches.
- **"Level 0 or 1" is not shown to be better than a random group of the same size** (77 % of the wrong winners in 68 % of the points, p = 0.25). Reason: the level also counts the serve at the start, and this says little about the winner.
- **No existing value gives a small group with most of the wrong winners.** Most = 44 % of the points or more. A small group (16 %) catches one third. In each group, most winners are right (77 to 88 %).
- The values 0.76, 0.81 and 0.86 were set in the count script and not in this plan. They are only steps for the comparison, not proven limits. Level 0 alone against 0.86 (21 against 26) can be chance. A third match (Misha) must confirm the value.

## 12. Plan: a last-shot rule that depends less on the clip end (not started; order of the manager, 2026-12-30)

**The problem.** The winner comes from the last shot of the point. `rally_end.py` selects this shot. Its strongest input is the time from the shot to the clip end (weight -2.46, the largest of the 14). It learned from the clips of the
Python run. The clips of Basic end 0.7 s later in the median (measured on Igor and Edvard; the difference is 0.7 s in about half of the clips, and -0.3 s in most of the others). So a shot after the point can become the "last shot".

**What we can gain (measured on the 2 matches).** 5 points were right with the Python clips and are not right with the clips of Basic. 5 other points changed in the good direction. So the clip end decides about 10 of 330 points, and the
direction is by chance. A repair of only the 5 bad points is about 1.5 points in 100. The largest possible gain is not known: step 1 measures it.

| Step | Hypothesis | How | Cost | Decision |
|---|---|---|---|---|
| 1. The largest possible gain | With the marked ends, at least 10 more of the 343 points get the right winner than with the ends of Basic | Same saved data, same script. Only the clip ends change to the marked ends | 1 min CPU, about 15 min of work | Under 5 more: stop. The clip end is not the problem |
| 2. The cheap rival | One fixed correction of the ends (Basic to Python, -0.7 s, from the clip times only, no winners used) gives at least 3 more right winners on the two matches | One number in the setting `rows` | 1 min CPU, about 30 min of work | Take it if step 3 is not clearly better |
| 3. The rule | A last-shot model that learned with moved ends (each clip end moved by chance, -1.3 to +2.7 s) loses less: at most half of the 10 points still change between the two clip sets, and the lab benchmark does not get worse | New fit of `rally_end.py` on the 4 lab matches, with held-out models. Then the lab benchmark and Igor | About 3 min CPU for the benchmark (estimated), some hours of work | Take it if it wins against step 2 |

- **Truth:** the marks. Igor stays out of the fit. Edvard counts only with the model that did not learn it.
- **Weak point:** 10 changed points are few. A difference of 1 to 3 points is noise. So a third match (Misha) is necessary before a choice between step 2 and step 3.
- **Value:** middle. It is not necessary for the first advanced run of the app. Step 1 is cheap and can stop the idea, so it goes first.

### Step 1, before the run (go of the manager, 2026-12-30)

- **What changes:** only the end of each clip of Basic. It becomes the end of its mark. A clip with no mark keeps its end. The match of clips and marks comes from the ends of Basic, so it is the same in all forms.
- **The form that decides (A):** the marked ends, with the last-shot model as it is today. Under 5 more right winners on the 343 points = stop. The hypothesis is 10 or more.
- **Side numbers:** B = the marked ends with the last-shot model off. C = B with the time cut of -1.5 s, which the lab uses for marked ends. They do not decide.
- **Expected (guess):** 3 to 8 more. Reason: the marked end gave 5 points in 100 before the last-shot model existed (E21b), and this model already repaired a part.
- **Gate:** the form with the ends of Basic must be equal to the saved form, row by row.
- **What it cannot show:** the marked ends are cuts of the user and not exact ends of the rally. So the result is the gain of "ends like the user", not of a perfect last shot.
- Script: `marked_ends.py`. Time: under 1 min for each match, stop after 2 min.

### Step 1, result (2026-12-30, 30 s of CPU): stop

| Right winners, 343 points | Igor | Edvard | Both | Against the ends of Basic |
|---|---|---|---|---|
| The ends of Basic | 167 | 128 | 295 | |
| **A: the marked ends (decides)** | 167 | 130 | **297** | **+2** (4 better, 2 worse) |
| B: the marked ends, the last-shot model off | 170 | 130 | 300 | +5 (10 better, 5 worse) |
| C: as B, time cut -1.5 s | 166 | 127 | 293 | -2 (8 better, 10 worse) |

- **The limit was 5 more. The result is 2 more. So the hypothesis (10 or more) is false, and steps 2 and 3 do not start.** I expected 3 to 8 more.
- **Meaning:** better clip ends, with the last-shot model of today, do not give clearly better winners. Of the 47 points with a wrong or a missing winner, 4 become right, and 34 stay not right in all forms. So most of these errors have another cause than the clip end. Which cause: not known, not looked at.
- **Limits of this answer:** A is not the largest gain that a new model can reach, because A keeps the model of today. Part 12 calls it "the largest possible gain": this is too strong. On Edvard the run used the model that learned from Edvard, against the rule of part 12. The effect is probably small (not measured).
- **Gate:** exact. The form with the ends of Basic is equal to the saved form in all rows of both matches.
- **Side finding (not proven):** the last-shot model does not help here. With the marked ends, the winners are the same or better without it (+3 on both matches, form B against form A). This is inside chance. It can be tested on Yana after the night run (1 min of CPU).
- **Faults of this run:** the first start on Edvard stopped with an error (no pictures for the shirt colors of clips with new ends). I corrected the script, with no change of the limit. No other agent looked at the setup before the run. A second agent counted the result after it: the same numbers, and the marked ends do reach the winner step.
- Files: `marked_ends.py`, `marked_ends_igor.json`, `marked_ends_edvard.json`.

## 13. The check on Misha, from the saved features (written before the run)

The manager dropped this check when the video was gone, and ordered it again for the way without the video (2026-12-30). About 1 min of CPU, no graphics card.

**The video is not on this PC.** `D:\PXL_20261113_1_Misha.mp4` (71.3 GB) is gone. The lab data are left: flights, poses, pictures, sound and picture features, marks. So a full Basic run is not possible now.

**The way without the video.** The rally model of Basic (r4) reads only the sound and picture features. `basic_clips.py` runs this model on the saved features and applies the row rules of the app. What this way cannot give: the servers and sides of Basic,
the removal of clips by the fault rule, and the finds of the missed-point search.
Test on the known matches: the curve has a correlation of 0.999 with the real one. Igor: 200 of 201 clips made, 172 exactly equal. Edvard: 148 of 148, 116 equal. The others move by about 1 s (the sound of the lab files is 3 to 20 ms off).

**What learned from Misha**
- The Basic model r4: no. Its training list has 7 lab matches and one broadcast match (read from the export code).
- The rally model of the Python run, the case tables, the end model: no. They come from the 4 lab matches.
- The chain rules: not fitted on Misha. But the lab looked at Misha at milestones, and the court search got a rule from one fault there. So Misha is cleaner than Igor, but not fully unseen.
- The confidence levels (0.85): fitted on the 4 lab matches. But the lab read 6 wrong winners of Misha in a study of the levels (A79), and made no rule from them. Those 6 had a probability of 0.96 to 0.97, so the limit cannot catch them.

**Links 1 to 3**
- **Hypothesis:** on Misha, the winners with the clips of Basic (made from the features) are not worse than with the clips of the Python run.
- **Limit** (172 points with a winner, 2.6 in 100): "No" = net 5 or more worse on the common points, or 5 or more lost winners. Lost = a winner in form 1, and no winner or no clip with the clips of Basic. For the 3 matches together (515 points): 13.
- **Not decided:** the net or the lost number is nearer to 5 than the error of the method (the largest difference that the method test shows on Igor or Edvard).
- **Expected (guess):** net 4 better to 4 worse, 0 to 3 lost. Right winners 80 to 88 % in both forms. Known before: 81.2 % and 84.6 % right in two older runs.
- **The limit of S4 (winner probability under 0.85 = "not sure"):** it is confirmed when the group catches 60 % or more of the wrong winners and holds 50 % or less of the winners. Counted with the clips of Basic. Igor and Edvard together: about 74 % and 44 %.
  With about 25 wrong winners, 5 points in 100 more or less is chance.
- **Impact:** "yes" = way B has an independent match, and the first advanced run in the app can come. "No" = the clip ends need a repair first.

**Run**
- Command: `misha.py run`, or `misha.py run <result.json>` with a real Basic result when the video is back. It stops when the file `GO_MISHA` is not there (I write it after the review and the method test). Time: about 1 min of CPU (estimated from Igor), no graphics card. It stops itself after 4 min.
- Gate: form 1 against the saved full run of 12 December, point by point. More than 5 different points = stop and find the cause.
- Inputs: `data\m1113` (flights of 12 December 04:05, as old as those of Igor), pictures of `ws\s4\ho\base\m1113\kf`. The run works on a copy.
- Truth: 174 marks, 172 with a winner, 51 marked faults.

**Test of the method first (Igor and Edvard, `misha.py test`).** The truth is the real Basic result. Known before this limit was written: the number of clips made and equal (see above). Not known: the end differences and the winners.
- Clips: 98 % or more of the real clips are made, and 95 % or more of the ends are within 1 s.
- Winners, on each match: the made clips with no servers against the real clips of Basic with servers. Right to wrong plus wrong to right: 5 or fewer. Lost plus gained: 5 or fewer.
- `real-ns` = the real clips with no servers. It shows the effect of the missing servers alone.
- (Changed before the first result, after the setup review: the review said that a net number can hide changes in both directions, and that points with no clip were in no limit.)
- If one limit fails, the Misha result is only a hint, and the report says so first.

**What this way cannot make without the pictures**
- **Servers and sides of Basic.** The chain finds them itself, as in the Python run. So the number "server right" of Misha says nothing about Basic.
- **Removed clips:** the app removes clips of first-serve faults with the server data. Here they stay (4 on Igor, 0 on Edvard). They are clips on no point, so they change no winner.
- **Possible points and finds of the missed-point search.** So points with no clip count as "not found".

## 14. The first advanced run: a piece, then a full match at night (plan; nothing started; both need the go of the user)

**Which match: Yana (19 December).**

| | Yana (m1220) | Oksana (24 December) |
|---|---|---|
| Points with a winner of the user | **157** (P1 86, P2 71) | 112 (P1 62, P2 50) |
| Match range | 92 min | 58 min |
| Basic result of 2.1.0 | ready (157 clips) | ready in the app data of the user (112 clips) |
| Winner chain learned from it | no. The last change of a winner rule is of 14 December, before both matches | no |
| Basic model (r4) learned from it | no. But the lab used Yana as a test match to choose r4 and to build the search for missed points | no, and the lab never used it for a choice of the points |
| Truth file, checked | yes, with the server ends | no |

Yana has more points, so chance is smaller, and its truth is checked. Its weak point is only that the clips can be a little too good. Oksana is the better match for a later clean test of the clips.

**Links 1 to 3**
- **Hypotheses:**
  1. The advanced run of the app ends with a result on a full match, and keeps all clips, servers and sides of Basic.
  2. 80 % or more of the winners that it gives are right.
  3. The limit of S4 works: the winners with a probability under 0.85 are 50 % or less of the winners, and hold 60 % or more of the wrong ones.
  4. The estimate of the app is not more than 25 % under the real time of a run with an empty folder. Real time = the full-video stages of the piece plus the ball and flights stages of the full range.
- **Expected (guess for 2 and 3, calculated for 4):** 82 to 90 % right, 3 to 10 points with no winner (Igor 88 %, Edvard 91 %, and the chain was made with matches like these). The group under 0.85: about 45 % of the winners and 60 to 80 % of the wrong ones.
  Time: see the table. The estimate of the app can be 25 % too low.
- **Limits:** right winners: 80 % or more = yes, under 75 % = no, between = not decided. The limits count only the 147 points that have their own clip in the Basic result. The other 10 are counted apart (9 are finds of the missed-point search, 2 points share one clip).
  More than 12 of the 147 with no winner = look for a fault first. Hypothesis 3 is reported as a number: with 15 to 25 wrong winners, chance is about 20 points in 100. With about 150 winners, 5 or 6 points in 100 more or less is chance.
- **Impact:** "yes" = the first version of Advanced can go to the user for a try. "No" = Advanced stays in the lab, and we look for the cause on the new match.
- **What it cannot show:** a comparison with the clips of the Python run (this run makes no such clips), serve faults (no marks), other cameras and courts.

**Finding: the time estimate is much too low for a short range.** Media, court and poses always read the full video. Only the ball and the flights use the range. The app uses 103 min for each hour of the range.

| Run (after the Basic part) | Full-video stages | Ball and flights | Sum, one after the other | Estimate of the app |
|---|---|---|---|---|
| Piece of Yana, 500 s | 45 min | 15 min | **up to 60 min** | **14 min** |
| Yana, full range | 45 min | 164 min | up to 210 min | 159 min |
| Oksana, full range | 49 min | 103 min | up to 152 min | 99 min |

Calculated from the stage rates of `detect_plan.py` (the slower of two old runs). Some stages run beside the ball stage, so the real time can be shorter.

**The order, in one night**
1. **The piece: Yana, 9:20 to 17:45** (560 to 1065 s), 19 clips of Basic and 19 points (P1 8, P2 11), both ends, 1 find of the missed-point search. Basic about 5 min (guess), then up to 60 min.
2. **Check of the piece, by script. The night run starts only if all are right:** the run ended with no error and no warning about the winners; `result.json` has `rowsFrom`, `partial` is false, and there is no `recovery`
   and no "advanced part failed"; all clips of Basic are there with the same times; the import of the result has no error; at least 12 of the 18 points with a clip have the right winner (this finds only a broken run); the stage times are under
   2 times the table. The piece is no proof of the winners: 19 points are too few.
3. **The full range, 528 to 6076 s,** in the same work folder. The full-video stages (45 min) are ready from the piece, so about 2 h 45 min are left. If the app does not accept the saved Basic result: 38 min more.
4. **After it (2 min of CPU):** the winners against the 157 marks, the levels, the limit 0.85, the times.

- **Total: about 3 to 4 h, at most 4 h 30 min** (calculated). The graphics card and most of the processor are busy, so the user cannot use the PC for other heavy work.
- **Disk:** about 4 to 6 GB on D: (2 GB for each hour of video, E343, and the Basic part). Free now: 91 GB on D:, 40 GB on C:. The run stops under 10 GB.
- **After a stop:** each stage that ended is kept. The ball stage has parts of 10 min of video, about 15 min of work each, so a stop there loses at most one part. A stop in another stage loses that stage (court 18 min, poses 15 min, flights 10 min). The same command continues. The Basic result is not made again.
- **Stop rules (the script applies them):** no new `@stage` or `@progress` line for 15 min (the guard writes a line each 30 s, so other lines do not count); a restart of the guard on level 2 or higher (it would run a stage on the CPU or skip the poses); a ball part that takes more than 30 min; less than 10 GB free; an error of the graphics card two times; a STOP file. The total limit is 5 h.
- **Checks:** after 5 min, then every 20 to 30 min, one line each in the record.
- **Where:** an own work folder (`ws\s5\advanced\night`), own app data, the classes of `auto-detect` from my checkout. Not the app, the project or the settings of the user. The video is only read. No window.
- **Still to write (no go needed):** a small start program that uses `AdvancedRunner` as the app does, the check script, and the review of this setup by a second agent.
- **Weak point: memory.** The PC has 16 GB. The run needs the other programs closed, most of all the browser. It does not start with less than 4 GB free.
- **The code stays the same** from the piece to the end: a copy of one commit, the same project folder and work name. A change of the code can make the full-video stages run again.
- **Review of the plan** by a second agent: 4 gaps, all corrected above (the log rule, the limit for "no winner", the test of the estimate, the hidden restart). The start program and the check script need their own review.

## 15. An advanced run from a normal checkout (checked 2026-12-30, by reading and with `detect.py --plan`)

**Yes, it can start.** A clean copy of `auto-detect` (c97ca4c7) in an empty folder made the full plan for Yana, with a ready Basic result. No needed file is only in a worktree of a worker.

| File that git does not have | Where the code looks | There |
|---|---|---|
| Ball weights `ball_e38.pth` | `D:\bananashot-lab\ext\weights` | yes |
| Pose models (YOLOX, RTMPose) | `C:\Users\<user>\.cache\rtmlib\hub\checkpoints` | yes |
| Picture model (DINOv2) | `D:\bananashot-lab\hf`; not used with a Basic result | yes |
| Rally models | `D:\bananashot-lab\data\models` | yes |
| ffmpeg, ffprobe | PATH (Chocolatey) | yes |
| Basic models, WebGPU part | `target\native` of the checkout of the user | yes, the rally and picture models are equal to those of the lab |

- **Packages:** all packages that `detect.py` imports are in the lab venv, with the versions of `requirements-windows-cuda.txt`.
- **Conditions in the app:** the program argument `--paid` (else the cards of the levels do not show), and `autodetect.json` in the app data (it is there).
- **Memory:** about 7 GB of free commit memory for the ball stage without risk (5.4 GB and a reserve of 1.5 GB). About 11 GB let the court stage run beside it. With less, the stages run one after the other: slower, no error. The Misha run of 9 December started with 3.1 GB and ended correctly; the lowest value was 0.4 GB.
  With no memory left, the script stops and the guard starts it again up to 3 times, from the last complete stage: level 1 waits for 3 GB, level 2 runs the failed stage on the CPU (very slow), level 3 gives no winners. If all fail, the app keeps the Basic clips and shows a warning.
- **Time, upper end:** 0.46 s for each second of the full video, and 1.80 s for each second of the range. A match of 1 h in a video of 70 min: about 32 min + 108 min = 2 h 20 min, and about 25 min for Basic when it is not ready.
- **Not checked:** a real start of the models on the graphics card (memory was too low), and the compile of the app.

**If the user runs their own match first, read this from `D:\bananashot-lab\app\<work name>` after the run (read only):**
- `result.json`: `rowsFrom`, `partial`, `warnings`, `recovery` (new tries), `parallelFallback` (stages that did not run side by side, and why), `stageSeconds`.
- `run.log` and `run.times`: the time of each line, the free memory, the machine line. With them: the real time against the estimate, and the longest time with no progress.
- The size of the work folder: the disk for each hour of video.
- The Basic result and the new result in the `autodetect` folder of the project: the same clips, servers and sides?
- The winners after the user corrected them in the review: the share of right winners, and the limit 0.85. This is truth only when the user looked at each point.

## 16. The first real advanced run: the user, on Oksana (links 1 to 3, written during the run, before any result)

**Correction (2026-12-30):** Dima won point 74 (48:17) of the Oksana match, as detected. The original project was wrong there. So the detection has 90 right, 16 wrong and 6 with no winner,
not 89, 17 and 6. See "The first real review" in part 20. The text below keeps the old numbers.

The user started the run in the app on 2026-12-30 at 00:56: a new project, range 696 to 4176 s (58 min), video 6688 s, commit 4d3df3c5. At the start, 5.5 GB of commit memory was free. When this text was written, the project had no result file.

**Kind:** full verification on a match that no model and no winner rule learned from. Oksana was kept as the clean match for a later test. It is used now.

**Truth:** the older project of the user on the same match (read as a copy): 113 points, 112 with a winner (Dima 62, Oksana 50). Basic gives no winners, so the user marked each one. It is good truth: the marks give a clean score (6:4, 4:2, no open game),
and in all 16 games the near end changes exactly as the rules say. Each of the 112 points had its own clip in the Basic result of 27 December.

**The names:** player 1 is Dima and player 2 is Oksana in both projects. The count uses the ends (near or far), so a wrong answer to the player question does not change it. The script compares the names apart and gives a warning when they look swapped.

**1. Hypotheses**
1. The run ends with an advanced result and with no new try, and keeps all clips, servers and sides of its Basic result.
2. 80 % or more of the winners that it gives are right.
3. The winners with a probability under 0.85 are 50 % or less of the winners, and hold 60 % or more of the wrong ones. This is reported as a number only: with 10 to 20 wrong winners, one match is too small.
4. The script part takes not more than the formula says: 0.46 x 6688 + 1.80 x 3480 s = 156 min.

**2. Expected (guess for the winners, calculated for the time)**
- 82 to 90 % right (Igor 88 %, Edvard 91 %; the chain was made with matches like these). 2 to 8 points with no winner. Under 0.85: about 45 % of the winners, with 60 to 80 % of the wrong ones.
- 125 to 156 min for the script part, and about 30 min for Basic. The estimate of the app of before says 99 min. The stages run one after the other, because 5.5 GB is less than the 11 GB that the court stage needs beside the ball stage.
- **Limits:** right winners 80 % or more = yes, under 75 % = no, between = not decided. More than 9 of 112 points with no winner = look for a fault first.
- **Chance:** about 7 points in 100 in each direction. A detection that is really 75 % right passes the 80 % in 1 of 10 cases. One that is really 85 % right passes in 9 of 10.

**3. Impact:** "yes" = Advanced can go on to the next step with real matches. "No" = Advanced stays in the lab, and we look for the cause in the wrong points. The time and the memory correct the estimate of the app in both cases.

**What it cannot show:** serve faults (the old project has no fault marks), the points that Basic does not find, other cameras and courts.

**How it is counted:** `ws\s5\advanced\oksana\compare_oksana.py`, ready before the result, and tested with made winners. A point belongs to the clip with the largest overlap (at least half of the shorter one), and one clip counts for one point. It reads the project as a copy and the work folder read only.

### Result of the Oksana run (links 4 to 8, written after the run)

**4. What was run:** the run of the user in the app (commit 4d3df3c5), 2026-12-30, 00:56 to 03:54: Basic 16 min, the script 162 min. No change of the plan, the count or the limits after the result. The scripts and their logs are in `ws\s5\advanced\oksana`: `compare_oksana.py` (as before the run), `look.py` and `overflow.py` (both written after the result).

**5. Actual result (measured)**

| | Expected | Limit | Result | |
|---|---|---|---|---|
| New tries, warnings of the result | none | none | none | yes |
| Clips, servers, sides equal to Basic | all | all | 112 of 112 | yes |
| Right winners | 82 to 90 % | 80 % or more = yes | 89 of 106 = **84.0 %** (chance: 76 to 90 %) | yes |
| Points with no winner | 2 to 8 | more than 9 = look for a fault | 6 of 112 | yes |
| Winners under 0.85 | about 45 % | 50 % or less | 57 of 106 = 54 % | no |
| Wrong winners that this group holds | 60 to 80 % | 60 % or more | 10 of 17 = 59 % | no |
| Time of the script | 125 to 156 min (the older formula of the app gives 99 min; the version of the user has the formula of 156 min) | 156 min | 162 min | no |

| Winners | Right | Wrong | Right share |
|---|---|---|---|
| 0.85 or more | 42 | 7 | 86 % |
| under 0.85 | 47 | 10 | 82 % |

| Stage (min) | Rate table | Real | Difference |
|---|---|---|---|
| court | 19.9 | 33.6 | +13.7 |
| court2 | 6.4 | 12.6 | +6.2 |
| pose | 15.8 | 19.0 | +3.2 |
| ball with the net masks | 96.9 | 87.8 | -9.1 |
| all others | 13.1 | 9.0 | -4.1 |
| sum | 152.1 | 162.0 | +9.9 |

The formula 0.46 and 1.80 is the table, rounded up: 156 min.

- **Count by hand:** each 11th mark (points 5, 16, 27, ... 104), from the raw files: 8 right, 2 with no winner. The script gives the same.
- **Names:** player 1 of the result is Oksana (she serves the first point), player 1 of the project is Dima. This is the same in all 112 points, so one answer of the user puts all names right, or swaps all winners.
- **The overflow warning (`ball_3d.py`, lines 74 and 75):** it comes 2 s after the end of the winners stage, from the drawn ball path (`detect.py`, `curve`). One flight of 2154 gives it again: 51:19, 0.15 s long, between two clips. No clip and no shot uses it. It ends 2.7 s before the clip at 51:22, and it could be a lost first serve; this is not checked. 205 of the fits have a speed over 400 km/h; the filter of the shot chain does not use them.
  The flights stage has overflow warnings too (also from lines 74 and 75), in steps of the fit. This part is from reading the code, not from a test. `ball_bounce.py` gives these steps a large error, so the fit does not take them. The fit at `ball_3d.py` line 618 takes a step only when the error becomes smaller, and a step with no number never does.
- **Memory:** 3.8 GB was free at the start of the script. All stages ran one after the other, with no error. The lowest value is not recorded. **Disk:** 3.5 GB for the work folder.

**6. Interpretation**
- Hypothesis 1 (ends, same clips) and 2 (80 % right) are not false. Hypotheses 3 and 4 are false, both by a small amount.
- **Winners:** as expected. The share can be 76 to 90 % by chance, so one match does not prove 80 %. With Igor and Edvard: 384 of 436 = 88 %. One model of the chain learned from Edvard, so the share there can be too high.
- **The 0.85 mark did not help in this match:** 82 % right under it and 86 % over it is no difference (p = 0.8). In the three matches together it does help: 163 of 199 = 82 % under it, 221 of 237 = 93 % over it. The limit was chosen on Igor and Edvard, so only Oksana is a test of it, and one match with 17 wrong winners cannot decide. The limit stays.
- **Time:** the cause is the camera. In 45 of the 112 minutes of the video the court lines show that the camera moved. The drift step of the court stage split these minutes into parts of 10 s (112 windows became 337). This step took 15.9 min, and court2 then had 3 times more windows. The rate table does not know such a video. The cause of the +3.2 min of pose is not known.

**7. New knowledge**
- The advanced run works in the app from start to end on a new match, also with 3.8 GB of free memory.
- The time formula needs a part for a moving camera: here court and court2 took 0.41 s for each second of the video, and the table says 0.24.
- **A risk for long videos (calculated):** the drift step writes no line. It was silent for 15.9 min, about 21 s for each minute with a moving camera. The guard stops a run after 60 min with no line. A video of about 3 h with a moving camera in all minutes reaches this.
- Side findings, not proven (found after the result):
  - The points where no bounce was seen and only the calculated flight lands in (cases `old_in`, `old_in_early`): 3 of 7 wrong. Igor and Edvard together: 7 of 14. So such a winner is close to a guess: 10 of 21 wrong. In this match, the 3 wrong ones are under 0.85 already.
  - The larger group "the ball bounced in, no return was seen" (these two, and `in`, `in_early`, `in_line`, `in_line_early`): 9 of 33 wrong, all other cases 8 of 73.
  - Court, court2 and pose use the full video, also the 53 minutes out of the range. Only 194 of the 337 court windows are in the range.

**8. Action points**
1. S2: put the measured rates into the estimate, with a part for a moving camera.
2. S3: a progress line in the drift step of `court_track.py`.
3. No change of the winner rules now. Count the `old_in` cases again on the next reviewed match.
4. Check if court, court2 and pose can stay inside the range: up to 29 min less for this video (calculated, not tested).
5. The limit 0.85 stays. Count it again on the next match that the user reviews.

**Review of the result** by a second agent with its own count: the same 89, 17 and 6, and the same split at 0.85. No limit and no rule changed after the result. It found the wrong name of the "bounced in" group, and this text has the correction.

**Verdict:** reliable for the winners, the clips, the time and the limits of this match. That 80 % is true in general is not proven by one match. The court check of 27 December used pictures of Oksana, so the match is not fully unseen; no winner rule used it.

**Not checked:** faults and serve speeds (no truth), possible points, the review of the user in the app, other courts and cameras.

## 17. The server changes as game borders, to correct the winners (links 1 to 3, written before the count)

**Correction (2026-12-30):** point 74 of the Oksana match was detected right (part 20). In each table below, the detection has 1 right winner more and 1 wrong winner less for
Oksana and for the total (69 wrong or missing winners, not 70; 58 in the games to check, not 59). No rule changed this winner, so the differences between the rules stay.

Idea of the user (2026-12-30): "we could check if the server changes at the moment where we think the game ends based on the score." The manager tried it on Oksana first: 88 to 99 right winners of 111 (not independent).

**Kind:** quick check on saved results: Igor (`forms.json`, `form2`), Edvard (`forms_edvard.json`, `app2`) and Oksana (part 16). No detection run. Known before the count: the detected servers of the three matches, and the result of the manager on Oksana. The winners of Igor and Edvard after a correction are not known.

**Earlier results (journal E14, E16e, E21, E63, E66, E142):** with true game borders, the same idea gave +5.2 right winners in 100 (E14a, 70 % right before). With detected clips, missed and false points removed the gain, and one wrong point changed its full game. So the user decided on 26 November that the score does not change a winner. The user kept the merge of event and score evidence as a later wish. New since then: the server is read almost without a fault, and the clips are cleaner.

**The rules**
- **F (fixed borders):** clips in time order, a new game at each change of `server`. For each game: the most probable winners for which the game ends exactly at its last point (4 points or more, 2 ahead). The last game can be open: it only must not end earlier. A game with an impossible length stays as it is. A clip with no server belongs to no game. If two best answers differ in a point, this point has no winner.
- **G (guarded):** as F, but only for a game that passes these checks, and only if the game before and the game after pass too: 4 points or more; the read serve sides are deuce, ad, deuce, ad from the first point; no clip with no server in it or beside it; for 8 points or more, two games in place of one must not be more probable. The last, open game stays as it is. No number in this guard is fitted.
- **New sureness:** the probability of the winner over all possible courses of the game (sum, not only the best one).

**1. Hypotheses**
1. F gives at least 4 more right winners on Igor and at least 3 more on Edvard (net), and in each match the new wrong ones are not more than half of the new right ones.
2. G makes no fault type worse than no correction (mean over all places of the fault).
3. The new sureness separates right and wrong better than the one of today: when the user looks at the same number of the least sure points, fewer wrong winners stay unseen, in the three matches together.

**2. Expected (guess):** Igor net +8 to +14 of 28 points that are wrong or have no winner. Edvard net +4 to +9 of 19. Game winners right: 26 or more of 30 on Igor, 18 or more of 21 on Edvard. Reason: Oksana recovered half of its 23.
**Limits:** "yes" = hypothesis 1 holds in both matches. "No" = net 0 or less in one of them. Between = not decided. The count has no random part; the error comes from the small number of points.

**Faults that the test makes, at each possible place, one at a time:** a border one point too early or too late; a border that is not there; one wrong server inside a game; one missing point; one false point (winner with 0.75, the next side in the count, the server of the game). The missing clips and the marks with no winner of the real data are in the first count already.

**3. Impact:** "yes" = the user gets a proposal for a rule that repairs about half of the wrong winners, or a check that shows the games to look at. It changes the decision of 26 November, so only the user can switch it on. "No" = the server changes serve only as a check in the review.

**Truth:** the user's marks; the true borders from `sides.json` (Igor, Edvard) and from the score (Oksana). One clip for one point, overlap of half of the shorter one or more. **Gate:** before the correction the count must be 167 / 22 / 6 (Igor), 128 / 13 / 6 (Edvard), 89 / 17 / 6 (Oksana).

**What it cannot show:** a tie-break (none in the marks), doubles, no-ad games. Edvard was used to make the Basic model and the chain rules.

### Result of the server check (links 4 to 8, 2026-12-30)

**4. What was run:** `ws\s5\advanced\server\fit.py` (the plan), `explore.py` and `flags.py` (both written after the first result). Saved results only, some seconds of CPU. The gate held in the three matches.
**Changes of the plan:** (1) my first match rule gave Edvard 127 / 14 / 6: one clip covers two points (75:38 and 75:48). I took the rule of the older counts before I saw a corrected number of Edvard. (2) "A tie keeps the winner of today" is a variant from after the result of Igor. (3) Rules H and M are from after the first result.

**5. Actual result (measured)**

The detected server changes are at all 64 true game borders (Igor 29, Edvard 20, Oksana 15), with none missing and none extra.

| Rule F, as planned | Igor (195) | Edvard (147) | Oksana (112) |
|---|---|---|---|
| Right / wrong / none before | 167 / 22 / 6 | 128 / 13 / 6 | 89 / 17 / 6 |
| Right / wrong / none after | 168 / 20 / 7 | 131 / 16 / 0 | 95 / 11 / 6 |
| Net right, and the limit | **+1** (4 or more) | **+3** (3 or more) | +6 |
| New right / new wrong or lost | 12 / 14 | 7 / 5 | 12 / 7 |
| Net, when a tie keeps the winner of today (after the result) | +7 | +3 | +9 |
| Rule M, net (after the result) | +9 | +4 | +10 |
| Rule M, new right / new wrong or lost | 11 / 4 | 6 / 3 | 12 / 3 |
| Rule G (guarded), net | +1 | +1 | +3 |
| Winner of the closed games right (F) | 25 of 29 | 19 of 20 | 13 of 15 |

- **New right, F:** Igor points 12, 40, 59, 78, 88, 107, 123, 130, 167, 169, 187, 190. Edvard 40, 64, 84, 106, 116, 117, 145. Oksana 15, 25, 30, 39, 66, 79, 83, 90, 99, 103, 104, 109.
- **New wrong, F:** Igor 16, 43, 53, 134, 148, 175, 185. Edvard 22, 35, 78, 95, 147. Oksana 10, 20, 46. **Ties (no winner now):** Igor 117, 119, 143, 144, 156, 157, 160. Oksana 32, 34, 76, 77.
- The manager's count on Oksana (99 of 111) takes one of the two answers of a tie by accident, and it misses one mark. My count with "a tie keeps the winner": 98 of 112.

- **Rule M** takes for each point the winner with the larger probability over all possible courses of the game, not the winners of the one best course. It has no ties. In the three matches: 70 points wrong or with no winner before, 47 after. It meets the limits of hypothesis 1, but it came after the result, on the same matches.

**The sureness (three matches together, 454 points, 70 of them wrong or with no winner).** Form H = the winner of today stays, and its sureness is its probability with the score of the game.

| The user looks at the n least sure points | 30 | 60 | 100 | 150 | 217 (all under 0.85 today) |
|---|---|---|---|---|---|
| Unseen wrong or none: today | 49 | 44 | 33 | 26 | 16 |
| F, as planned | 38 | 26 | 19 | 11 | 3 |
| M: corrected winner, new sureness (after the result) | 33 | 25 | 19 | 11 | 3 |
| H: winner of today, new sureness (after the result) | 41 | 29 | 19 | 10 | 4 |

- With the same limit of 0.85, H marks 147 points in place of 217, and finds 60 of the 70 in place of 54.
- Of 60 closed games with a possible length, the winners of today end exactly at the border in 22. **None of these 22 games has a wrong winner.**
- **The review, simulated** (the user looks at the least sure point first and gives the right winner; the sum of the three matches). Points that stay wrong or with no winner after a look at:

| | 0 % | 10 % | 20 % | 30 % | 40 % of the points |
|---|---|---|---|---|---|
| Today | 70 | 47 | 38 | 30 | 20 |
| H | 70 | 34 | 21 | 12 | 8 |
| H, each answer goes back into the game | 70 | 33 | 13 | 7 | 3 |
| M, each answer goes back into the game | 47 | 19 | 11 | 5 | 3 |

**Faults, one at a time (mean net right against no correction):** F +0.3 to +5.9, but -0.2 on Igor when a border is not there (lowest single place -5). G +0.8 to +2.6 for each fault (lowest -2).

**More faults at the same time (100 random draws, sum of the three matches).** Wrong or none in all; in brackets the unseen ones after a look at 40 % of the points:

| | Today | F | G | M | H |
|---|---|---|---|---|---|
| No fault | 70 (20) | 51 (9) | 61 (14) | 47 (9) | 70 (8) |
| 2 % of the servers wrong | 70 (20) | 57 (12) | 64 (15) | 53 (12) | 70 (11) |
| 5 % | 70 (20) | 65 (17) | 66 (17) | 62 (17) | 70 (13) |
| 10 % | 70 (20) | 75 (23) | 68 (19) | 72 (23) | 70 (17) |
| 20 % | 70 (20) | 84 (30) | 70 (20) | 83 (30) | 70 (21) |
| 10 % of the points missing, 10 % false | 63 (18) | 61 (17) | 63 (18) | 59 (17) | 63 (14) |

F and G in this table keep the winner of today in a tie. The wrong servers are independent of each other here; real ones can come in groups.

**6. Interpretation**
- **Hypothesis 1 is not decided, nearer to "no":** the net limit fails on Igor, and the new wrong ones are more than half of the new right ones in both matches. My predictions were wrong: +8 to +14 for Igor, +4 to +9 for Edvard, and 26 right games for Igor. Reason: the probabilities have only some values (0.75, 0.83), so many games have two equal answers. And the end of a game says that one winner is wrong, but not which one. In 21 of 454 points, rule F makes a right winner wrong or takes it away.
- **Hypothesis 2 is not false** for one fault at a time. G is safe, but it gives little.
- **Hypothesis 3 is not false, and the effect is large:** 16 to 3 unseen.
- **The score is a good check. As a judge, it depends on the rule:** the planned rule F gives little, and rule M repairs a third of the wrong points and damages 6 right ones. Only a new match can show if M is really better than F. The check is the form of the user's idea. It also agrees with the decision of 26 November (E142: the score does not change a winner; score checks later, when the events are reliable). What changed since then is the server: right at all 64 borders.

**7. New knowledge**
- In a game whose winners fit the server change, all winners were right: 22 games of 22, about 1 game of 3. By chance, up to 13 % of such games can still hold a wrong winner.
- F and M become worse than today at about 10 % wrong servers. H changes no winner. Its order of the review is about the same as today at 20 % (21 against 20).
- In 2 closed games (Igor game 3, Edvard game 15) the true winners do not end at the border, because a mark or a clip is missing. So a missing point is a real case.
- Special cases: a tie-break gives runs of 1 or 2 points, and these have an impossible length, so all rules leave them. After a tie-break, its last points can join the next game when the same player serves; the side check then finds most cases. The last open game says only that the game did not end earlier. **These cases come from the rules, not from a test.** No-ad games and doubles need their own rule for the game end.

**8. Action points (proposal; nothing is built)**
1. **No automatic change of a winner now.** Use H: the new sureness gives the order of the review and the "not sure" mark. M can later show a suggestion ("the score says the other player"): 39 points have a sureness under 0.5, and 33 of them are wrong or have no winner.
2. **Place: the app.** The sureness must be counted again after each answer, each deleted and each added point, and the app knows the match rules (`rules`: deuce, tie-break) and the servers that the user corrected. The script can stay as it is, because `pNearWins` and `server` are in the result.
3. **When not to use it for a game:** the length is impossible; the read sides do not agree with the count; a clip with no server is in it or beside it; the match has no-ad games or doubles, until these have a rule. Then the sureness of today stays. With these limits, H marks 150 points and finds 59 of the 70 (count of the reviewer).
4. **Before it ships:** the lab record asks for a check of a patent (Wingfield US11908190B2) by a patent attorney before a score decoder ships (README, note to E14). This is a question for the user.
5. Next test, on the next match that the user reviews, with nothing tuned. Limits written now: H with the limit 0.85 marks fewer points than today and finds at least as many wrong ones. M gives 4 or more net right winners for each 150 points, and the new wrong ones are not more than half of the new right ones.

**Review of the result** by a second agent with its own code (all courses by brute force): the same borders, the same counts of F and H, the same 22 of 60 games. It found two faults, now corrected: the simulated review used the winners of M under the name H (the first text said 18 and 11 for H), and a tie lost its summed probability. It found no truth in a rule. But the server rule of the lab was made with clips of Igor (E224), so the 29 borders of Igor are not independent. It did not count G and the random faults again.

**Verdict:** F reliable (the planned rule: not decided). G partly reliable (its safety has a weak test). H and M partly reliable: the counts are right, but both rules came after the result.

**Not checked:** a match with bad server reads (real, not made), a tie-break, no-ad, doubles, the possible points in the list, and the time that the user really saves. H and the simulated review come after the first result, on the same three matches, so a new match must confirm them.

### The class for the review (2026-12-30)

`ReviewGameFit` has rule H for the review list by games. It never changes a winner. On the three matches, before the user
checks a point, it gives the same results as the Python count (67 games):

- 21 games fit, and none of them has a wrong winner. 41 games need a check. 5 games are not checked: the 3 open last games, and the 2 games
  beside the one clip with no server. Part 17 left this clip out of all games, so it had 22 games that fit.
- The sureness is under 0.85 for 154 points, and 59 of the 70 wrong or missing winners are in them (part 17: 147 and 60). The
  games that are not checked keep the sureness of the detection.
- 12 games fit after exactly one possible change of a winner: this change is right in 10 of them. With more possible
  changes, the most probable one is right in 7 of 16. So the class names a new winner only in the first case. This rule was
  made after a look at these three matches: count it again on the next match.
- 4 games have one break of the serve sides. A missing point and a clip that is no point look the same there.

### The points to highlight in a game that does not fit (2026-12-30, quick check on saved results)

**Question (manager).** Which points of a game with the reason WINNER does the list highlight? Data: the 37 such games of Igor, Edvard and Oksana: 263 points, 59
wrong or missing winners.

**The goal changed after the first count.** First goal: most finds with a mean of about 2 points for each game; the rule was c. Then the user: "all suspicious points should be
highlighted at the same time, not 1 by 1". Now the finds come first. Only a rule that marks more than half of the rows in more than half of the games is out. Rules f and g
came with the new goal; the numbers of a to e were known then.

| Rule (a point with no winner is always marked) | Marked | Wrong winners found | Right points marked | Marked for each game | Games with more than half marked |
|---|---|---|---|---|---|
| a. only `pointId` | 39 | 30 | 9 | 1.05 | 0 |
| b. in a change of one or two winners that fits, sureness under 0.5 | 42 | 31 | 11 | 1.14 | 0 |
| c. sureness under 0.5, else `pointId` | 45 | 33 | 12 | 1.22 | 0 |
| d. another winner in the most probable course of the game (f, "c or d", is the same) | 53 | 35 | 18 | 1.43 | 0 |
| g. as b, with 0.85 | 82 | 43 | 39 | 2.22 | 4 |
| **e. sureness under 0.85, else `pointId`** | 111 | 49 | 62 | 3.00 | 9 |

- e finds 22 of 26 (Igor), 9 of 11 (Edvard) and 18 of 22 (Oksana). In 2 of the 37 games, no wrong winner is marked. No game has all rows marked; 17 have half or more.
- More than half of the marked points (62 of 111) are right: the highlight means "please look", not "wrong".
- 0.85 is the limit of the yellow mark that the list has already, so in these games both marks are on the same points.
- The 10 wrong winners that e does not find have a sureness of 0.88 to 0.98. No limit finds them without most rows.
- Other calculation, with the marked winners as the user: if the user corrects or accepts the points of c and the check runs again until the game fits, the user looks at 79 of the
  263 points and finds 52 of the 59. This is the "1 by 1" way that the user does not want.
- **Final choice (manager, 2026-12-30): two levels.** `Game.suspects` (rule e) has the yellow background: 111 points, 49 of the 59 found. `Game.probable` (rule c, always a
  part of `suspects`) also has the warning sign: 45 points, 33 found, so 73 % of them are wrong. Of the other 66 points, 16 are wrong (24 %).
- `ReviewGameFit.Game.suspects` has the points of e, `pointId` first. For MISSING it has the two points beside the break. A winner with no known probability is no suspect.

**Verdict: partly reliable.** The counts are right, but the game check was made on the same three matches, and 59 wrong winners are few. Count it again on the next match.

### Open for a decision before a release: the app sets the most probable change itself

**Decision of the user (2026-12-30):** the app only highlights. It never sets the most probable change itself. Perhaps the user looks at it again before a release.
The numbers for that decision (part 20; Igor, Edvard, Oksana; 25 games where all changes give the same game winner):

| Games | Changes that are right | Right winners that become wrong | Game winner right, before and after |
|---|---|---|---|
| Exactly one possible change: 12 | 10 | 2 | - |
| More than one: 13 | 7 | 6 | - |
| All: 25 | 17 | 8 | 19, 23 |

All winners of the game are right after the change in 15 of the 25 games. The three matches also made the game check, so count it again on new matches before the decision.

## 18. The bounds of a point and the winner (2026-12-30, quick check on saved results; links 1 to 4 written before the count)

**Correction (2026-12-30):** point 74 of the Oksana match was detected right (part 20). Each row of the first table has 1 right winner more and 1 wrong winner less. All bounds in this
table give this point the same winner, so the changes stay.

**Question (the user).** A shot counts only when its hit is inside the bounds of the point. The end of the last such shot (bounce, net, out) counts also
after the end. What does this do to the winners?

**Expected.** Deciding events after the clip end in 5 % of the points or less. "No hit after the end": 5 changed winners or fewer. "Each hit inside
the bounds counts": about 40 changed winners, net -5 to -30. Limits: use the first reading for points that were not moved if the net is -2 or better; do not
use the second reading if the net is -5 or worse.

**Run.** The winner rules on the saved inputs of Igor, Edvard and Oksana: 457 clips, 454 with a marked winner. Gate: the form of today is equal to the
saved result on all clips. Scripts and logs: `D:\bananashot-lab\ws\s5\advanced\bounds\`.

| Bounds | Rule | Right | Wrong | None | Changed winners |
|---|---|---|---|---|---|
| not moved | today | 384 | 52 | 18 | |
| not moved | today, and no hit after the end | 385 | 51 | 18 | 1 (wrong to right) |
| not moved | each hit inside counts, the last one decides | 357 | 62 | 35 | 53 |
| end 0.5 s after the last event | the last-shot model runs again | 380 | 52 | 22 | 29 |
| end 0.5 s after the last event | the last shot of the detection stays | 386 | 50 | 18 | 2 (wrong to right) |
| end 0.5 s after the last event | `one_clip.py` of 85c99489 (no model, cut 2.5 s before the new end) | 353 | 85 | 16 | 100 |

**Facts.**

- The deciding end is seen in 369 clips. It is after the clip end in 4 of them (1 %), by 1.5 to 2.3 s. The median is 2.9 s before the clip end.
- 124 shots in 105 clips are inside the clip, but after the last shot that counts: ball handling after the point. So "inside the bounds" is a
  necessary condition, not a sufficient one.
- 24 clips have the first hit (mostly the serve) up to 1.0 s before the clip start. No winner changes without it, but the display then hides it.
- A mark is later than the clip by 0.3 s or more in 67 points. In 4 of them the added part has a hit. Without these hits 3 of the 4 winners are right, with them 1.
- Side finding (not proven): the 4 ends after the clip end are 3.9 to 6.8 s after the hit. That is too long for one flight, so they are probably not the
  bounce of this shot (2 winners right, 2 wrong).

**The rule.**

1. A point that the user did not move keeps the outcome of the detection.
2. With an earlier end, a moved point starts from the last shot that the detection selected with its own end. The new end is then no input of the last-shot model and of the 2.5 s cut.
3. A hit after the new end does not count, and all of its data goes (flights, bounces, net events). The last shot that stays decides.
4. With a later end: if the point was over before the added part, the outcome stays. Else the last-shot model runs again with the new end, and it selects
   the last shot: a hit in the added part can count, and ball handling stays out. "Over": see "The point was over" (rule D, changed two times on the same day).
5. The end of the last shot counts up to 2.5 s after the end of the point: the size of T_CUT and the window that the rules read today.

The clip end of the import can stay.

**Verdict: reliable** for the points that were not moved. **Partly reliable** for moved points: the moved ends are simulated, and this test was added after the
first count. Not checked: real moves of the user, a second review, and moved starts with a new outcome.

### Longer points (2026-12-30, question of S2, code 4664a666)

Rule A: each hit in the added part counts, and the last one decides. Rule B: the last-shot model runs again with the new end. The numbers are
the right winners against today.

| Test | Points | A | B |
|---|---|---|---|
| The rally was complete, the end 0.3 s later | 454 | -5 | 0 |
| The rally was complete, the end 1 s later | 454 | -11 | -6 |
| The rally was complete, the end 2 s later | 454 | -20 | -16 |
| The detection ended too early, the end moved to the clip end of today | 391 | -17 | 0 |
| The detection ended too early, the end moved to 0.5 s after the last event | 391 | -22 | -4 |

B is better in all five tests, so it replaces A. It does not keep the second limit of the plan (5 or less in each test): an end that is 1 or 2 s
later on a complete rally still loses 6 and 16 right winners. The early ends are simulated, and the rally curve still shows the rally after them, which helps B.
The code of S2 is confirmed for an earlier end: 2 changed winners, both wrong to right.

### The point was over (2026-12-30, rule of the manager; prediction and decision rule written before the count)

The point was over when the last shot that the detection selected with the old end went out, into the net or down on the side of the hitter, stopped at the net, or
bounced two times. These are facts that the chain has already; there is no new number. It is so in 321 of 457 clips.
Rule C: over = the added hits do not count; else rule A. Rule D: over = the outcome stays; else rule B. The numbers are the right winners against the outcome with the old end.

| Test | A | B | C | D |
|---|---|---|---|---|
| End 0.3 s later (454 points) | -6 | -1 | -2 | 0 |
| End 0.5 s later | -7 | -4 | -2 | -1 |
| End 1 s later | -12 | -7 | -6 | -2 |
| End 2 s later | -21 | -17 | -7 | -4 |
| The detection ended too early, the end moved to the clip end of today (391) | -17 | 0 | -18 | 0 |
| The detection ended too early, the end moved to 0.5 s after the last event | -22 | -4 | -20 | -7 |
| Together | -85 | -33 | -55 | -14 |

- D has the smallest loss, so it is the rule. C alone does not repair the fault: a last shot that bounced in, with no second bounce seen, is not over for the rule.
- The 4 marks with a hit in the added part (3 right today): A 1 right, B 3, C 2, D 3.
- The 6 points that rule A changes at 0.3 s: the pictures from 1 s before to 1.75 s after the clip end show players who walk or stand. All 6 added hits are ball handling.
- The weak place of D: when the detection took a ball in play for out or net, the added shots do not count (12 right to wrong in the last test, 6 with B).

**Verdict: partly reliable.** All moves are simulated, on three matches that the rules were compared on.

**The program agrees with the rule.** one_clip.py (7cf16f1d) gives the same probability as the test script on all 457 clips: the same end, a shorter end, the end 0.3,
0.5, 1 and 2 s later, the marked later ends and the simulated early ends (3642 results, 0 differences). Not in this check: a start and an end that move together, and
the call from the app. S2 ran both on one point of the Oksana result (1.0 to 1.2 s for a call), without a comparison with a known winner. An import with time after the end
is corrected in 4863a569 (--pad-after). The app uses the new winner since 9e008621.

### What the app does with a new winner (decision of the manager, 2026-12-30)

When the new bounds give another winner, the point gets the new winner. It shows the note "Winner changed after the new bounds. Check it.", and it counts as "not
sure" until the user looks. A winner that the user set stays.

- Reason: a user makes a point longer mostly when its rally was cut.
- The simulated cuts agree (391 points): the winner with the early end is right in 284. After the move to the clip end, rule D gives 334 right, and after the move
  to 0.5 s after the last event 327.
- Against it: on a complete rally, rule D loses 2 right winners of 454 (end 1 s later) or 4 (2 s later). The note on the point is for these cases.

**Check for later, when the user has finished the review of the Oksana match.** Take each point with a real move of a bound. Count three things: the winner before
the move, the winner after it, and the winner of the user. Report the start and the end, and shorter and longer points, as separate groups. A point that the user did
not look at after the move is no truth. This is the first test with real moves.

### The first real moves (2026-12-30, the review of the Oksana match; the state saved at 16:57)

The user moved the bounds of three points. The app judged none of them (S2 looks for the cause), so `one_clip.py` ran on a copy of the work files. Known answer: with
the bounds of the import, it gives the saved probability of all three points.

| Point | Move | Before | After, `one_clip.py` | The user |
|---|---|---|---|---|
| 7 (15:42) | start 0.15 s later, end 3.6 s earlier | Oksana, 0.88 | Oksana, 0.55: "not sure" | Dima |
| 108 (67:32) | end 2.9 s earlier | no winner | no winner | Oksana |
| 89 (56:46) | end 1.8 s later | Dima, 0.90 | Dima, 0.90 | Oksana |

- No winner gets right, and none gets wrong. Point 7 is better, because its wrong winner is no longer sure. A move of the start alone changes nothing.
- Point 89 is the known weak place of rule D: the detection has a bounce 0.4 m outside, so the point was over for the rule, and the added part did not count. Rule B gives "no
  winner" here: not right, but the list would ask the user.
- Three points are too few to change a rule.

## 19. A bounce on the hitter's side after the ball was past the net (2026-12-30, quick check on saved results; links 1 to 4 written before the count)

The question comes from the review of the user (Oksana, app point 65, 44:03): the far player hits, the ball flies to the near side, and the next bounce is at the
far baseline. The chain has no shot of the near player between, so it gives this bounce to the far player ("own").

1. **Hypothesis:** when the ball of a shot was past the net, a later bounce on the hitter's side is the bounce of a missed shot of the other player.
2. **Expected:** 10 last shots of this kind, 0 to 3 changed winners, net 0 to +1; 80 % are real missed shots. Limits: at least 4 of 5 are real missed shots, and
   the net is -2 or better. A fact from the code: "own" and "the missed shot landed in" give the same winner. So the winner can change only when the bounce is
   out, or when later shots count again.
3. **Impact:** the court image shows the right player, and some winners can change.
4. **What was run:** the chain of today on the saved flights of Igor, Edvard and Oksana (457 clips, 454 marked winners), with the rule around `build`. No detection run.
   Rule M (plan): the bounce goes to a new shot of the other player, `how` = "back" (the hit was not seen). Its time is where the two ball lines meet, else the
   start of the flight back, else the last sample on the other side.
5. **Result:**
   - 38 last shots end "own"; 9 of them were past the net before. With 2 "out" beside the line there are 11 last shots. The winner of today is right in 8, wrong in 3.
     Two more shots are inside a rally.
   - I looked at the pictures of 11 of these 13 shots. **4 are real missed shots** (Edvard 46:51 and 82:57, Oksana 44:03 and 52:20). In Igor 9:58 the bounce
     belongs to the shot of the far player before it. The other 6 are balls that touch the net or drop at it. Not looked at: Igor 119:17 and Oksana 44:37.

   | Rule | Points with a new shot | New right | New wrong | Net |
   |---|---|---|---|---|
   | M: each bounce on the hitter's side | 22 | 2 (Igor 9:58, 119:17) | 3 (Igor 82:46, Oksana 21:14, 52:20) | -1 |
   | M3: only a bounce more than 3 m from the net | 6 | 1 (Igor 9:58) | 1 (Oksana 52:20) | 0 |
   | M3, and the point stops at the second bounce of the missed shot | 6 | 1 (Igor 9:58) | 0 | +1 |

   By match: M gives Igor +2 -1, Edvard no change, Oksana 0 -2. No winner changes in the points where the new shot is not the last shot.
6. **Interpretation:** the hypothesis is false as written: 4 of 11, not 4 of 5. Near the net, the end of a flight has an error of some meters, or the ball touched the
   net. More than 3 m on the hitter's side, 5 of 6 bounces belong to the other player (the sixth, Edvard 75:22, is a ball after the point). The chain has this
   limit already (`BACK_M`, `came_back`), but it asks for a seen bounce on the other side. A flight past the net can give the same proof.
   In Oksana 52:20 the second bounce (52:29.90) ends the point. Without the stop, the chain counts the ball that the near player plays after it.
7. **New knowledge about app point 65:**
   - The event at 44:07.59 is the bounce of the far shot, not a hit. The near player hits the ball at about 44:08.5 (pictures). The meeting lines give 44:08.09 here.
   - The user marked that the far player won, and the game (4-2) fits only with this mark. The chain says near, so the winner is wrong today.
   - No rule for the missed shot repairs it. The ball lands at the far baseline: the chain says 0.57 m inside, the frames show it on the line or just inside. The far
     player probably called it out. With the missed shot the chain is more sure of the wrong winner (0.61 to 0.83).
8. **Action points:** the chain does not change now (the user reviews this match). M is rejected. M3 with the stop at the second bounce is right in principle, but it was
   made after the count and on the same points. The next step is a test on the lab matches, which did not take part. After it, the manager decides.

**Verdict: partly reliable.** The counts and the pictures are valid. The gain of M3 (+1) is one point and proves nothing. The first run of the rule was not valid: the
chain did not know the name of the new shot and used the old rule without a message. The numbers above are from the corrected run, which stops on such an error.

### The narrow form on the lab matches (2026-12-30, go of the manager; the rule, the prediction and the limits were fixed before the count): not applied

1. **Hypothesis:** M3 with the stop at the second bounce gives the bounce to the right player on matches that did not take part in making it.
2. **Expected:** about 390 clips with a winner, 6 points with a new shot (3 to 12), 0 to 2 changed winners, net 0 to +1. The bounce belongs to the other player in 80 %.
   Limits for "apply", all three: (a) at least 80 % of the looked points right; (b) winners net 0 or better; (c) not more wrong winners get more sure (by 0.05 or
   more) than right winners.
3. **Impact:** a yes puts the missed shot on the court image; a no closes the idea.
4. **What was run:** the chain of today on the clips, flights and net events of the lab run of 12 December (20261212-215315-b81ed286; each match with models that did not
   see it). Vika, Iliya and Stas: 393 clips with a marked winner, 26 clips left out. All three matches were used before to choose rules and tables of the chain, but not this rule.
   Not used: Misha and Yana (held out), Igor and Edvard (the rule was made with them). One process with low priority, 1 minute.
   Known answer: with the rule off, the probability equals the saved row in each clip that has one (0 differences; 59 clips have no saved row with the same start).
5. **Result:**

   | Point | New shot | Pictures | Marked winner, probability before and after |
   |---|---|---|---|
   | Vika 54:44 | near, 54:48.20 | real missed shot | 0.28, 0.19 (the wrong winner gets more sure) |
   | Iliya 72:29 | far, 72:30.19 | real: the serve | 0.88, 0.88 |
   | Vika 29:17 | near, 29:17.66 | no shot: before the serve | 0.77, 0.77 |
   | Vika 35:40 | near, 35:45.76 | no shot: the players walk after the point | 0.91, 0.91 |
   | Iliya 27:31 | near, 27:43.96 | no shot: the players walk after the point | 0.95, 0.95 |
   | Stas 44:45 | far, 45:02.61 | not looked at (the video is not on the disk) | 0.85, 0.85 |

   (a) 2 of 5 right: **fails**. (b) No winner changes: passes. (c) 1 wrong winner gets more sure, no right winner: **fails**.
6. **Interpretation:** the number of points was as expected, the share of real shots was not. The first check had one ball outside the point in 6 (Edvard 75:22), here 3 of 5.
   The rule does not know if the ball is in play.
7. **New knowledge:** a missed shot of this kind is rare: 6 real ones and Igor 9:58 in 850 clips of six matches. In both checks together, the rule corrects one winner
   (Igor 9:58). It makes a wrong winner more sure in two points (Oksana 44:03, Vika 54:44).
   Side finding (not proven): all false shots are before the serve or after the point. A form that looks only inside the point would need new matches for its test.
8. **Action points:** the rule is not applied, and the chain stays as it is. No follow-up now: the largest gain is about 1 point in 120, mostly only on the court image.

**Verdict: reliable for "do not apply"** (two of the three limits fail). The number of points is small, so the share of 2 in 5 is not exact.

## 20. The single changes of a game that does not fit (2026-12-30, quick check on saved results; links 1 to 3 written before my count, after the count of the manager)

Idea of the user: test for each point if a change of its winner makes the game fit. When all changes give the same game winner, one of these points is probably wrong. When they
give both game winners, look at the last point first: its winner wins the game.

1. **Hypothesis:** the points of the changes find about as many wrong or missing winners as rule e of part 17 (49 of 59), with fewer marks (111). False: more than 4 finds
   fewer, or not fewer marks.
2. **Expected:** 46 finds (42 to 50) with 100 marks (90 to 110). `probable`: 27 finds with 37 marks. The most probable change is right in 14 of 23 games.
3. **Impact:** it decides which points the list marks, and if the app could set a winner itself.
4. **What was run:** `ws\s5\advanced\flips\flips.py` on the saved results of Igor, Edvard and Oksana: the 37 games with the reason WINNER, 263 points, 58 wrong or missing winners
   (59 before the correction of point 74 of Oksana).
   The count of the manager (36 games) agrees in each game that is in both counts.
5. **Result:**

   | Kind of game | Games | Points in the changes | A really wrong point is in them | Game winner |
   |---|---|---|---|---|
   | All changes give the same game winner | 25 | 56 | 22 | right in 23 |
   | The changes give both game winners | 3 | 12 | 3 | last point right today in 2 |
   | No single change | 9 | - | - | last point right today in 6 |

   | Marks | New: found / marked | Before (rules e and c): found / marked |
   |---|---|---|
   | `suspects` | 48 / 111 | 49 / 111 |
   | `probable` | 34 / 45 | 33 / 45 |
   | Points that the user looks at until the check has no more marks: found / looked at | 54 / 123 | 56 / 125 |

   **If the app sets the most probable change itself** (25 games with the same game winner; not built, and the user decided against it): 17 winners become right, and 8 right winners
   become wrong. All winners are right after it in 15 games. The game winner is right in 23, before in 19. With exactly one change: 10 of 12 right; with more: 7 of 13.
6. **Interpretation:** the hypothesis is false: the finds are the same, but the marks are not fewer. A game of 6 points at 3:3 often has 4 changes, and they include sure winners
   that rule e does not mark. In 9 games with 22 wrong winners, no single change helps; these games keep rule e.
   The first form also marked the last point in these 9 games: 4 more marks (115) and no find. The manager removed it (2026-12-30).
7. **New knowledge:** the score gives the game winner with good sureness (23 of 25), but not the wrong point: between 2 or more changes, the most probable one is right in about
   half of the games. In the 3 games with both game winners, the most probable change is never the wrong point.
8. **Action points:** `ReviewGameFit.Game` has `changes`, `gameWinner` and `lastPointFirst`, and the new `suspects` and `probable` (request of the manager for the idea of the user).
   Their value is the reason that the list can give for each marked point. The app changes no winner. Count all numbers again on the next match that the user reviews.

**Verdict: partly reliable.** The counts are right, but the same three matches made the game check, and 3 games with both game winners are too few for a statement.
The app code gives the same changes, game winner and marks as the Python count in all 37 games. The state and the sureness did not change; `pointId` changed only in 2 of the 3 games
with the last point first. The 21 unit tests pass.

### The last game (2026-12-30, from the review of the user)

No server change shows the end of the last game. Final rule (the first form never had the state FITS; the user expects a green game when their winners end it):

- the winners end the game exactly at its last point: FITS, with its winner;
- the winners end it earlier, or a point has no winner: CHECK with the reason WINNER, and `gameWinner` stays empty;
- it does not end, and nothing is wrong: NOT_CHECKED, because the match or the video ends in this game.

The field `open` tells the list that a game with FITS or CHECK is this game.

**Expected (written before the count):** no last game with a check for the winners of the user, and no change in the other 64 games. **Result:** both are right.
With the detected winners, 0 of 3 last games fit, so there is no wrong winner in a green last game. With the winners of the user, all 3 fit.

| Last game | With the detected winners | With the winners of the user |
|---|---|---|
| Igor 137:37 | not checked; 1 wrong winner that the score cannot show | fits |
| Edvard 84:44 | check, no single change; 6 of 10 points marked, with all 3 wrong or missing winners | fits |
| Oksana 66:14 | check, one change: the point with no winner goes to Oksana, which is right | fits |

- No check, as before: no server change before the game, fewer than 4 points or an unknown server at the end of the game before, or serve sides that do not agree.
- A point with no winner that both players can win is the only suspect, with no change: the score says nothing about it.
- **A green last game is a weaker proof than another green game.** When the video ends inside a game, wrong winners can end the game by accident. Test on 56 closed games, cut after
  each point as if the video ended there: 15 of 320 cuts (5 %) are green, but the game is really open. With the full game, 21 are green, and none has a wrong winner.
- In the states FITS and CHECK, the sureness of the last game uses the score, as in the other games. Else it stays the sureness of the detection.

**Verdict: partly reliable.** The rule comes from the score rules, but only three last games are counted, and the example of Oksana gave the idea.

### The first real review of a match (2026-12-30, Oksana; corrected after the user finished)

This is a match of the counts above, so it proves the way of working, not the rule. The reference is the original project of the user, with one correction: **Dima won point 74 (48:17),
as detected.** The original project is wrong there, and it stays as it is. **Points 87 and 88 are open:** the review and the original disagree, and nobody looked at them. They are no truth.

| | Right | Wrong | No winner | Open (87, 88) |
|---|---|---|---|---|
| Detected | 90 | 14 | 6 | 2 |
| After the first pass (the state saved at 16:57) | 109 | 1 (point 73) | 0 | 2 |
| After the correction of the user | 110 | 0 | 0 | 2 |

With the winners of the original project for 87 and 88, the detection has 90 right, 16 wrong and 6 with no winner.

- In the first pass, the user changed 19 winners, all to the right one. The user handled 53 of the 112 points, all right: 43 have the mark "accepted", and 10 more have a new winner
  without this mark. Of the 59 points that the user did not touch, 56 are right, 1 is wrong and 2 are open.
- The 4 games that were green from the start have no wrong winner.
- **Case "the players lost the score" (game 11, points 71 to 78):** Dima won this game at point 76. But the players took it for deuce at 2-1 in games, and they played points 77 and 78. The server
  run is real, and no right winners can fit it. The user typed the score after point 76: games 2-1, 40-40. The final score with it is 6-4, 6-3.
- After the first pass, game 11 was green only because point 73 was wrong. So a green game can hide a wrong winner when the players lost the score.

**A typed score (`SCORE_SET`).** A game with a typed score inside it has the state NOT_CHECKED, with no marked points, and its sureness is the one of the detection. The games beside it are
checked as before. A typed score at the last point leaves a game that fits. The other games of the three matches do not change.

**Does the sureness with the score show the wrong winners that stay in a green game?** (Quick check; the prediction was written before the first count: 3 or 4 games with a pair, a third of
their points under 0.85.) **No.** The table has the points that the user did not look at, in the games that turned green after a correction. The simulation has 37 games of Igor, Edvard and Oksana, and
the user gives the marked winner. Point 74 is corrected, and 87 and 88 do not count.

| Case | Green games | Games with an unseen wrong winner | Unseen points: wrong / right | Under 0.85: wrong / right |
|---|---|---|---|---|
| Simulation, the user looks at all marked points | 36 | 2 | 2 / 136 | 0 / 3 |
| Simulation, one point after the other until the game is green | 36 | 3 | 4 / 180 | 0 / 13 |
| Games that are green from the start (three matches) | 21 | 0 | 0 / 123 | 0 / 5 |

- **The first text of this part said that the review has 2 pairs of wrong winners that cancel each other. That is not proven:** 73 and 74 are no pair, because 74 was right, and 87 and 88 are open.
  One real pair stays in the simulation: Igor 94:34, points 1 and 5 of the game (0.86 and 0.93).
- The other 2 games are special: Edvard 64:28 has a missing mark, and Oksana 47:02 is the game of the lost score. In both, the right winners do not fit the server change.
- The 4 wrong winners have a sureness of 0.86 to 0.97, like the right points beside them. Reason: a wrong winner in a game that fits agrees with the score, so the score makes it more sure.
- A game that turned green after a correction is a weaker proof (2 or 3 of 36 have a wrong winner) than a game that was green from the start (0 of 21).

**Verdict: partly reliable.** The counts are right, but 4 wrong winners in 3 games are few, and the matches are the same three.
