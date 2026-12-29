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
  before the toss. So the "sure" mark can be wrong in the new mode. Winners do not use it. The check counts it as a side number. If it is clearly wrong, it needs new limits before the review shows it (the review counts the winners that are not sure).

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
