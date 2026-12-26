# Court research: methods of others that we can reuse (2026-12-27)

Kind: online research, reading only. No program was run and no candidate was tested on our videos.
Base: `court-check-2026-12-27.md` (55 of 66 pictures right; the 11 wrong ones are all "trusted").

The faults of our court:

- **(a)** Low camera: the far baseline of the fit is on the net tape (about 2 m wrong at the far end).
- **(b)** Clay court (Espinoza): the service lines are 4 to 12 m wrong.
- **(c)** The method does not know that it is wrong.

**Short answer**

- Two Apache-2.0 projects are new for us and near our case. One is a line network in ONNX. The other fits a full camera with the net as a
  landmark.
- No method was found with proven numbers on a camera of about 2 m height with the far baseline behind the net.
- No published check was found that finds "the lines fit, but they are the wrong lines". A test of our own is necessary.

## 1. Best finds, in order of value for us

The work estimates are guesses.

| # | What it is | Our fault | Evidence (their numbers) | Licence | Size, speed | Work |
|---|---|---|---|---|---|---|
| 1 | [tennis-court-detector](https://github.com/iroblesrazzaq/tennis-court-detector): a network with one map for each NAMED line. The net tape (`net_top`), the net and the far baseline are 3 different maps. | (a), (c), perhaps (b) | 89 held-out frames, mostly from behind a baseline: line error 1.2 px median (2.1 mean), corner error 4.1 px median (6.0 mean). 87 of 89 "ok". The 2 failures: a camera at ground level, and a diagonal view. No numbers for clay or low cameras. | Code and weights: Apache-2.0. Risk: 356 training frames from "match videos", not released, rights not stated. | 57 MB; 0.3 s for a picture on the CPU (M2 Pro); input 512x288, only 16:9 | Small: it runs in ONNX Runtime. Write the line fit in Kotlin. |
| 2 | [swing_vision_open](https://github.com/buckeye17/swing_vision_open), folder `src/swingvision/court`: a full camera (focal length, position, 2 distortion terms, principal point). The net tape and the net posts are 3D landmarks. A drift check and a page for the user are included. | (a), (c), movement, manual court | 2 real sessions, camera at 3.26 m: line error 0.64 and 1.20 px. A low camera only in synthetic pictures. The author recommends 2.5 to 3 m or more. | Apache-2.0. The project also uses YOLO11 (AGPL): take only the court folder. Its imports are not checked. | No network; 45 to 85 s for each video, mostly 4K decoding | Medium: port to Kotlin. We have a minimizer already (E472). |
| 3 | [tennis_players_tracking](https://github.com/marcomassa-unitn/tennis_players_tracking): shape rules against a far half that collapses onto the net | (a), (b) | 22 broadcast clips: mean 97 % of the model on line pixels. No marked truth. | MIT (code). The demo video is for academic use only. | Classic line search | Small: rules only |
| 4 | [XFeat](https://github.com/verlab/accelerated_features): picture matching with no court lines | Movement | [Repeat study](https://arxiv.org/html/2608.09519): 11.8 pictures/s on an M1 Pro CPU at 640x480 (ORB 16.9) | Apache-2.0 | About 85 ms for a picture. No official ONNX file was found. | Medium. Try block phase correlation first. |
| 5 | [GeoCalib](https://github.com/cvg/GeoCalib): focal length and tilt from the picture, no lines | (c), as a second opinion | No tennis numbers | Code Apache-2.0, weights CC BY 4.0 (new: the scan of 2026-12 had "not checked") | Not stated | Medium |

**Recommended first test:** find 1 on our 66 marked pictures, with the 11 wrong ones apart. The user must first approve the 57 MB download.

Details that we can use from the code of finds 1 to 3:

- **Find 1, "ok" rule:** at least 6 line crossings agree with the court, and at least 60 % of all found crossings agree. The far side must be above the
  near side. It averages the maps of 8 pictures of the video, so a player does not hide a line.
- **Find 2, wrong fits:** the camera must be 0.8 to 40 m high, and the horizontal view 15 to 150 degrees. The score subtracts 0.6 x the length of
  model lines with no paint. Automatic acceptance also needs a line error below a limit, 30 % of the visible lines found, and no failed time window.
- **Find 3, shape rules:** the court is at least 15 % of the picture height. The far baseline is 0.25 to 1.05 of the length of the near one. Far
  baseline, net and near baseline are in this order from top to bottom. The score is hits minus 0.5 x misses.

## 2. Answers to the 5 questions

1. **Low amateur views.** Only [one paper](https://arxiv.org/pdf/2404.06977) has amateur results: 4 amateur videos, 81 to 100 % of the frames right.
   Its test for "right" is weak (a line score within 5 % of the marked court). It fits only the near half up to the net and then extends it. It
   gives no code link, and it uses YOLOv5.
2. **Confidence.** Football uses the share of line pixels on the model, or "the players are on the field". Both find only large errors.
3. **Movement.** No direct comparison of ECC, phase correlation and features was found. Find 2 uses the median picture of each time window and fits the
   camera again. A window that moved more than 3 px gets its own camera.
4. **Calibration from people only: not exact enough for the far end.** [Fei et al.](https://ar5iv.labs.arxiv.org/html/2106.10335): the ground tilt
   error is 0.45 to 0.9 degrees in simulation. The focal length error is about 23 to 25 % on one real set and 0.4 to 11 % on others. Our own
   calculation (focal length 1700 px): 0.45 degrees gives about 2 to 3 m at the far baseline and about 0.1 m at the near one. So use the serve
   positions as a check, not as a court.
5. **Manual court.**
   - Find 2: the user drags 14 court points and 3 net points, then "Snap to lines". The job stops for this review, unless automatic
     acceptance is on and the fit is good.
   - [Padex](https://padex.readthedocs.io/en/latest/guides/calibration/) (padel): 4 to 12 points, and it shows the error in metres.
   - [Wingfield](https://help.wingfield.io/en/calibration): 8 tennis balls on the corners of the singles court.
   - No text from SwingVision or PB Vision about a camera that moves was found.

## 3. Ideas that we can copy with no code

- **Danger height (our calculation).** The net tape hides the far baseline if the camera is lower than 0.914 x (D + 23.77) / 11.885. D is the distance
  behind the near baseline in metres. At the posts, use 1.07 in place of 0.914.

  | D | Limit at the net centre | Limit at the posts |
  |---|---|---|
  | 4.5 m | 2.2 m | 2.5 m |
  | 9 m | 2.5 m | 3.0 m |

  Near this height, do not trust a far baseline from lines. This explains fault (a): for a camera 1.97 m high and 4.5 m behind the baseline
  (E23b), the tape is in front of the ground point 2.3 m behind the far baseline.
- **Use the net as evidence.** Fit the near half, the net tape and the posts with one camera. Then calculate the far baseline.
- **Cross-ratio.** Fit the 4 cross lines (2 baselines, 2 service lines) apart, with no court model. Their cross-ratio must be 1.0989 in each view
  ([source](https://github.com/vahehambardzumyan/Tennis_Vision), no licence; the number was calculated again and is right). After a court fit
  this check is useless, because the fit forces the value.
- **Evidence for each line apart.** Subtract points for model lines with no paint, as finds 2 and 3 do. This is for the service lines on bare clay.
- **One tripod.** The camera position stays the same in the match and only the direction changes. Fit one position for all clips. A clip that
  needs another position is suspect.
- **A manual court can follow the camera.** Use it as the start court, and move it with the background.

## 4. Inspiration (ideas, not proven for us)

The idea is free. The code of these sources can have a licence that we cannot use.

1. **Gravity as a ruler** ([Bieler, ICCV 2019](https://arxiv.org/pdf/1909.02211)). Fit ball flights with free gravity. A right camera gives about
   9.8 m/s². Find 2 reports 9.87 and 9.96.
2. **A network that judges the calibration** ([camera check for robots and cars, ICRA 2020](https://arxiv.org/abs/2005.11711)). Train a small network on
   right court overlays and on overlays that we move. "Far baseline on the net tape" is a free wrong example.
3. **Players on the field** ([football](https://ar5iv.labs.arxiv.org/html/2110.11107)). It rejects a picture if a player is more than 3 m outside. The
   mean error went from 4.15 to 2.52 m on one set. It misses a wrong focal length. Our sure serves are a sharper form.
4. **Players as extra points in the fit** ([Citraro](https://ar5iv.labs.arxiv.org/html/2003.14109)). The overlap with the true field went from 0.885 to
   0.949 in football. It helps most with few visible lines. For us: the feet of sure servers pull weakly on the baseline.
5. **Many objects give the scale** ([traffic cameras](https://arxiv.org/abs/1702.06451)). They use the size statistics of many cars. For us: the median
   player height of the full match, near against far. A clear difference shows a wrong far half.
6. **An error for each point** ([Bayesian football](https://arxiv.org/html/2311.10361v2)). Each point has its own uncertainty through time. For us: "the
   far baseline is right to ± X m" in place of "trusted".
7. **A moved-camera alarm in regions** ([surveillance review](https://arxiv.org/pdf/2310.07886)). Compare edges with a reference picture, each region
   apart. For us: about 8 blocks outside the court vote, so a walking player cannot decide.
8. **Broadcast tracking with a tripod model** ([BroadTrack](https://arxiv.org/html/2412.01721v1)). It removes flow points near players and starts again if
   the line overlap is below 0.5. For us: a clear rule for when to detect the court again.

## 5. Looks good, but not usable

| What | Why it looks good | Why we cannot use it |
|---|---|---|
| [BroadTrack](https://github.com/evs-broadcast/BroadTrack) code | Full camera and tripod model | Licence: non-commercial research only (licence file checked) |
| [CalTennis](https://huggingface.co/datasets/demalenk/caltennis) data | 51 h, recreational to college players, cameras at 1.65 m, a calibration for each video. The best low-camera test data found. | CC BY-NC 4.0. Ask the authors. |
| [CourtSI](https://github.com/Visionary-Laboratory/CourtSI) | Calibrates from 4 corners and 2 net height points (supports find 2) | The calibration code is not released; broadcast views |
| [Court-Vision](https://github.com/quentincoulombeaux/Court-Vision) | Court key points on a laptop CPU | YOLO11: AGPL |
| Roboflow court data sets | A search listed several as CC BY 4.0 | The pages refused access: licence and view not checked |

**Patent warning:** [Amazon US 11468578](https://patents.google.com/patent/US11468578B2/en) is active, to about 2040 (the date is an assumption of Google
Patents). Claim 1: a reliability check of a key point homography, then a second estimate that uses a near frame. Get legal advice before we
copy that sequence. This is not legal advice.

## 6. What I read, and the limits

- **In full:** the amateur court paper (arXiv 2404.06977) and the ITF approval report of SwingVision (PAT-25-037; nothing about calibration).
- **Through a fetch tool that gives a summary, not the full text:** all other pages, code files and licence files with a link above. Check each number
  and each licence at the source before a decision.
- **Only as an abstract or a search summary:** the sources of items 1, 2, 5 and 7 in section 4.
- **Refused access:** the CVF paper pages (other copies were used where possible) and Roboflow Universe.
- **Not found:** a synthetic tennis court data set for low cameras; accuracy numbers of commercial apps for low cameras; a comparison of the
  methods for small camera movement.
- All numbers in section 1 come from the authors of the projects. Nobody confirmed them, and most of their videos are not like ours.
