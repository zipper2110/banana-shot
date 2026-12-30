# Ball tracking: ideas from other fields (web research, 2026-12-30)

S3, manager task of 2026-12-30: find the best practices for ball tracking, also in other fields with similar problems,
and say what can work for us. Web research
only: no code, model or data was downloaded, and nothing was built or run.

Method: 5 agents searched at the same time, one field each, with one brief (our system, the facts of the 22 studied
Oksana points, what our research files already hold, the rules). Fields: (1) other ball sports and single-camera
products, (2) small and dim targets (infrared, drones, asteroids, meteors), (3) particles, cells and insects,
(4) general vision trackers and tiny-object detectors, (5) training with few hand labels. Each agent read the primary
source of its top ideas. The full notes (about 7 to 9 ideas each, with sources, costs, licenses and tests) are in
`D:\bananashot-lab\ws\s3\research\01-ball-sports.md` to `05-training-few-labels.md` (lab disk). A second agent checked
the sources of the top list (section 4).

Known before and not repeated: [ball-court-tracking.md](ball-court-tracking.md),
[scan-2026-12/report.md](scan-2026-12/report.md) and its notes 01, 02, 04, 05, 07,
[../ball-detector-plan.md](../ball-detector-plan.md); TrackNet up to V5, WASB, TOTNet, BlurBall, RacketVision; our
experiments E133, E136 (a lower threshold where a path supports it) and E399 (why tracks break).

Our problems (from the 22 studied points):
- (a) The ball is visible but has no find: in front of a player, at the racket at a hit, darker than the bright back
  wall, behind the net mesh, slow and far (2.5 px a picture or less). Most of these balls are clear (4 to 11 px).
- (b) The find is there, but the path drops it: short gaps, pieces under the length limits, a false turn that cuts a
  flight into short pieces, a new flight that starts too late after a hit.
- (c) Wrong objects: racket head, head, shoe, a still or rolling ball after the rally.
- (d) We want the best path over the whole point, in both time directions (we are not live).

## 1. Main result

The other fields agree on one point: the gains of 2024 to 2026 come from the step AFTER the detector, not from a new
detector. No general tracker (point trackers, SAM 2, multi-object trackers, tiny-object detectors) finds a 4 to 10 px
fast ball better than our heat-map model. Our path step today is greedy, forward only, and drops pieces with hard
limits (`ball_tracks.py`: `link()` and `_moving()`). The best ideas replace it with one global choice over the whole
point, a score in place of the hard limits, and the use of weak finds only where a track supports them. Most of these
ideas need no training and only CPU time, and they can be tested on the stored finds and tracks.

## 2. Top list (ranked by value for us against cost)

Numbers marked "authors" are claims of the authors, not our measurements. Costs are estimates.

| # | Idea | Problems | Training | Cost (estimate) |
|---|---|---|---|---|
| 1 | One best path for each point, over pieces, with ball modes | (b) (c) (d) | no | CPU under 1 min for each hour; 5 to 10 days |
| 2 | Global cut of a track into flights (a fixed cost for each new piece) | (b) | no | CPU milliseconds for each point; 2 to 3 days |
| 3 | A track score (sum of log-odds) in place of the hard length limits | (b) (c) | no | CPU negligible; 1 to 2 days |
| 4 | Weak finds only continue a track (two thresholds, in both time directions) | (a) (b) | no | no GPU if the weak peaks are stored; 2 to 3 days |
| 5 | Stack the heat map along motion hypotheses in a gap (two-end dynamic program) | (a) (b) | no | CPU seconds for each hour + the heat maps of the gaps; 3 to 5 days |
| 6 | A motion test against "still" in place of the 2.5 px speed limit | (a) (c) | no | CPU minutes for each hour; 2 days |
| 7 | Labels from the fitted flights, renewed each round, with an ignore mask | (a) | yes | 2 to 3 training rounds of about 1 h + re-runs; 3 to 5 days |
| 8 | Hard negatives from our own false blobs + targeted copy-paste of real ball crops | (a) (c) | yes | 1 or 2 training runs; 3 to 4 days |

### 2.1 One best path for each point, over pieces, with ball modes
- What it does: cut the finds into short safe pieces. Then find the best chain of pieces over the whole point. Each
  state has a mode: in flight (gravity, bounce), at a player (racket), wait after a hit, on the ground (still or
  rolling), out of view. Costs: the fit to the predicted flight, the missing pictures, the mode changes. The "wait
  after a hit" mode starts the new flight at the hit time, not at the first find after it.
- Sources: Vorobev, Prosvetov, Elhadji Daou, "Real-time Localization of a Soccer Ball from a Single Camera", 2025,
  https://arxiv.org/abs/2506.07981 (read). Maksai, Wang, Fua, "What Players do with the Ball", CVPR 2016,
  https://arxiv.org/abs/1511.06181 (read). Türetken et al., "Globally Optimal Cell Tracking using Integer
  Programming", https://arxiv.org/abs/1501.05499 (read): edge weights as log-odds; for one object in time order the
  exact optimum is a plain shortest path, so no solver is needed.
- Numbers (authors): Vorobev, one camera, 25 fps: accuracy within 1 m 0.66 against 0.39 to 0.56 for older one-camera
  methods, kick F1 0.74; about 53 pictures a second on one CPU core with about 1000 hypotheses; close to the offline
  multi-camera optimum of Maksai (0.64).
- For us: offline, so the whole point is the look-back window, and both time directions are used. Modes and costs come
  from our stored tracks and labels.
- Cheapest test: the stored finds and player boxes of the 22 points. Compare with the present path: coverage in play,
  missing seconds, wrong objects taken, time of the first flight sample after a hit (hit labels). No new labels.
- License and patents: no code (own code from the idea). Watch: Maiden AI US11615540B2 (candidates plus a physics
  optimization; already on our list); Infinity Cube US12340533B2 for a 3D version. Show the design to the patent
  attorney.

### 2.2 Global cut of a track into flights
- What it does: cost = the sum of the fit errors of the pieces + a fixed cost for each new piece. A dynamic program
  over all cut points finds the best cut of the whole track. A false turn must pay for itself in fit error, and a short
  piece between two turns joins a neighbor when one fit goes through both.
- Sources: Mann, Jepson, El-Maraghi, "Trajectory segmentation using dynamic programming", ICPR 2002,
  https://cs.uwaterloo.ca/~mannr/papers/icpr02-trajectory.pdf (read). Rozumnyi et al., "Non-Causal Tracking by
  Deblatting", GCPR 2019, https://arxiv.org/abs/1909.06894 (read): a global pass over the whole sequence with pieces
  between bounces.
- Numbers (authors): Mann: examples only. Rozumnyi: pictures with a total failure 4.7 % down to 0.4 % against their
  causal tracker.
- Cheapest test: replace the turn cut on the stored tracks of the 22 points; count pieces under 8 finds, flight
  coverage, and false turns against the hit and bounce labels. It can also be the first step of 2.1.
- License and patents: method only. Same watch item as 2.1.

### 2.3 A track score in place of the hard length limits
- What it does: each find gains log(p/(1-p)) from its peak and its fit; each start, end and missing picture costs. A
  piece stays when its total is positive, not when it has 5 finds, 8 pictures and 60 px.
- Sources: Türetken (above). Ulicna et al., "Automated Deep Lineage Tree Analysis Using a Bayesian Single Cell
  Tracking Approach" (btrack), Frontiers in Computer Science 2021,
  https://www.frontiersin.org/articles/10.3389/fcomp.2021.734559/full (read).
- Numbers (authors): btrack association accuracy 97.7 % (TrackMate 97.5 %, TrackPy 73.8 %).
- For us: the false-find rate comes from the noise share that we already measure (finds outside the marked points).
  The same score is the node score of 2.1.
- Cheapest test: replace `_moving()` by "score > 0" with the present `link()`; compare labeled frames kept and noise
  share. Sweep only the start cost.
- License: btrack code MIT (idea only is enough). Patents: not found.

### 2.4 Weak finds only continue a track
- What it does: only a strong find (0.5 or more) can start a track. A weak peak (0.1 to 0.5) is accepted only inside
  the predicted place of an existing track, forward and backward in time. A gap can be bridged by predicted points with
  a penalty and a limit.
- Sources: Zhang et al., "ByteTrack", https://arxiv.org/abs/2110.06864 (read). Topgolf Sweden (Toptracer),
  US11335013B2, https://patents.google.com/patent/US11335013B2/en (read: description and claim 1).
- Numbers (authors): ByteTrack on MOT17 validation: the low-score second step gives MOTA 74.6 to 76.6 and halves the ID
  switches (291 to 159); the gain holds over a threshold of 0.2 to 0.8. The patent gives no accuracy figure.
- For us: E136 lowered the limit for all finds and counted false blobs for each picture. The right cost here is the
  false points that enter a kept track; that was not measured.
- Cheapest test: the held-out heat maps of the label windows (E133, E136). For the 22 points the weak peaks are not
  stored now (the first low-threshold file of S5 is not valid); they need a new run by S5. Count labeled balls added and wrong points added to tracks.
- License and patents: own code. The Toptracer patent is active; its claim 1 needs two computers, a data link and a
  second sensor, which we do not have (not legal advice): add it to the watch list.

### 2.5 Stack the heat map along motion hypotheses in a gap
- What it does: in a gap, add the clipped log heat map along many short straight or curved paths (start place and
  velocity) over 8 to 15 pictures. A real moving ball adds up over the pictures; noise does not. Because both ends of
  a gap are known, a dynamic program can fix both ends; for a hit, fix the end and run backward to find the real start
  of the new flight. A robust filter drops single pictures that do not fit, so one strong blob cannot carry a path.
- Sources: Whidden et al., "Fast algorithms for slow moving asteroids", 2019, https://arxiv.org/abs/1901.02492 (read);
  Smotherman et al., "Sifting Through the Static", 2021, https://arxiv.org/abs/2109.03296 (read); code KBMOD
  (BSD-2-Clause). Track-before-detect dynamic programming: "A Unified Theory of Dynamic Programming Algorithms in Small
  Target Detection", 2025 (v2, 2026: "A Unified Analysis for Dynamic Programming Track-Before-Detect Algorithms: Error
  Convergence and Spatial Uncertainty"), https://arxiv.org/abs/2512.11170 (read).
- Numbers (authors): the detection limit grows as the square root of the number of pictures; the robust filter removed
  about 1e6 of 1e7 false paths. The dynamic-program paper: errors fall exponentially with the path length, but the
  place error grows with it. Our conclusion (not the authors'): short windows with fixed ends are best.
- For us: aims at the slow far ball with a weak peak and at short gaps. It needs the heat maps of the gap pictures
  (stored now only for the label windows) or a re-run of the model on the gaps (S5, under the lock).
- Cheapest test: make artificial gaps of 5 to 15 pictures inside long stored flights of the label windows (the true
  place is known), run the two-end program on the heat maps, measure the place error and the share bridged.
- License and patents: KBMOD BSD-2-Clause; the dynamic-program code has no license (idea only). Patents: not found.

### 2.6 A motion test against "still"
- What it does: for a slow track, compare the stack score of its best velocity with the score of velocity 0 at the
  same place, and use a "persistent place" map (places with blobs in a large share of the pictures of the whole point).
  A slow far ball passes; a still object or a still ball after the rally fails.
- Sources: Smotherman 2021 (above: still sources and artifacts in the difference images make many false paths; the
  authors give no factor for still sources alone); "Motion-Guided Small
  MAV Detection", 2024, https://arxiv.org/abs/2410.10527 (read): the authors say their speed filter also deletes slow
  targets, the same fault as our 2.5 px limit.
- For us: the 2.5 px rule dropped real ball pieces in points 29 and 52 (our study), and drops still balls and shoes
  correctly. A rolling ball after the rally moves on the ground; the flight fit separates it.
- Cheapest test: all stored tracks that the 2.5 px rule drops in the lab matches; check the slow tracks that pass
  against the hand labels and a sample of the rest in the pictures.

### 2.7 Labels from the fitted flights, renewed each round, with an ignore mask (training)
- What it does: use the flight place at the pictures between finds as new labels, only where the flight has finds on
  both sides, a small fit error and a ball-colored spot. Train, run again, add the new finds that pass the track rules,
  and train again. Leave a small disk around each unlabeled candidate out of the loss, so a ball that nobody labeled
  does not teach "background". Hidden flight pictures go into the mask, not into the positives.
- Sources: "Highly Efficient and Unsupervised Framework for Moving Object Detection in Satellite Videos" (HiEUM), 2024,
  https://arxiv.org/abs/2411.15895 (read). "Learning to Track Cells from Sparse Annotations in 3D Time-Lapse
  Microscopy", 2026, https://arxiv.org/abs/2611.06624 (read).
- Numbers (authors): HiEUM F1 first labels 74.1 %, renewed labels 89.7 %, the same model with manual labels 82.1 %.
  The cell paper gives no ablation of the mask.
- For us: our misses are pictures where a fitted flight passes but the model has no peak, so the flight is the best
  free label source. No ball-tracking paper reports this gain: the evidence is from close fields.
- Cheapest test (no GPU, no new labels): for the hand labels that the stored finds miss (for example the 53 misses of
  m1021), take the stored flight place at that picture; count how many are within 3 px of the hand label. Go if 90 %
  or more.
- License: HiEUM code has no license file (idea only). Patents: not found.

### 2.8 Hard negatives from our own false blobs, and targeted copy-paste (training)
- What it does: (1) take the stored false blobs at the head, the feet and the racket (player boxes) as weighted hard
  negatives; (2) paste real ball crops of the same video and depth band into rally pictures at the hard places (over
  legs and dark shorts, at the racket, on the bright wall, behind the net mesh, slow and far), with a schedule of many,
  then few, then no pastes.
- Sources: S3OD, "Rethinking Scale Imbalance in Semi-supervised Object Detection for Aerial Images", 2023,
  https://arxiv.org/abs/2310.14718 (read). Beach volleyball ball detection, Sensors 2021, 21(9) 3214,
  https://www.mdpi.com/1424-8220/21/9/3214 (read).
- Numbers (authors): S3OD at 1 % labels: plain baseline mAP 36.0; with their teacher-weighted negatives (full TNL)
  mAP 41.9 and a false-alarm rate of 0.652 against 0.832 for a simpler variant (about 22 % fewer).
  Volleyball: AP 72.9 to 78.1 % with 20 static pastes for the model with a motion channel; pastes along simulated
  flights alone helped only a little at 5 pastes (74.5 %) and lowered AP as the count grew (62.7 % with 20); the
  schedule 20 static, then 10 and 3 flight pastes gave the best AP (89.0 %); the last step with no pastes gave 88.3 %.
- For us: never use still balls as negatives (the model would learn to drop the slow far ball).
- Cheapest test: classify the stored false tracks by place (head, feet, racket, static, other) and count the false
  turns and false flight starts of each class. For the pastes: 200 pasted windows with the present weights; if the
  model already finds most of them, the pastes are too easy.

## 3. What we should NOT do
- Kalman multi-object trackers (ByteTrack, OC-SORT, BoT-SORT) as the ball tracker: on fast tiny racquetballs the mean
  errors are 31 to 114 px, because the constant-speed model fails at bounces (Singh et al. 2025,
  https://arxiv.org/abs/2509.18451, read). Take only the low-score rule (2.4).
- Point trackers (CoTracker3, TAPIR, TAPNext) and SAM 2 / SAM 3 as the ball tracker: they work at about 256 px input
  (our ball becomes 1 px or less), have no small-ball tests, and SAM 2 on every picture costs about 2.5 to 4 hours for
  each hour of video (estimate). CoTracker is non-commercial; SAM 3 is under the SAM License (use, change and share are allowed; military, ITAR and
  weapons use are forbidden) and is heavy (848 M parameters).
- Single-picture tiny-object detectors (YOLO kinds, DETR kinds): no motion cue; weaker than heat-map models on tennis.
- A general ILP or flow solver (Gurobi): one ball in time order makes the exact answer a shortest path.
- Particle filters for track-before-detect, low-rank background models, full-frame Hough or Radon sums: our camera is
  fixed and the run is offline; one bright still object can win a long-line sum.
- Still or rolling balls as hard negatives in training; pastes along simulated flights alone (AP falls as their count grows); a harmonization network
  for pastes; game-engine scenes; synthetic motion blur first (our misses are mostly sharp).
- The full ice-hockey context network (PLUCC, 114 M parameters): too heavy. Only its cheap form: the racket-hand point
  of the pose as an anchor for the "at a player" mode of 2.1.
- GPL code (u-track, EventNet, TrackMate): ideas only, in our own words.
- A second look at full resolution (a crop around a candidate or a predicted place, checked by a second network) is a
  good idea technically, but it is close to the claims of the active Rapsodo patent US12685899B2 (granted 2026-07-21).
  Do not ship it before the patent attorney looks at it. (This also applies to the "look again near the path" repair
  that S3 gave to S5 on 2026-12-30, if it uses crops at a larger scale.)

## 4. Source check (second agent)
A second agent opened all 23 sources of sections 2 and 3 (links, titles, numbers, method descriptions, patent data,
licenses): 19 were right, 4 were wrong and are corrected here (the title of arXiv 2512.11170; a factor of 10 that the
Smotherman paper does not give for still sources; the flight-paste and schedule numbers of the volleyball paper; the
SAM 3 license is not lab-only). Two notes were added (the S3OD baseline; the Toptracer claims). The check list is in
`D:\bananashot-lab\ws\s3\research\06-source-check.md` (lab disk).

## 5. Not sure and open questions
- Are the raw heat maps or the 0.1 to 0.5 peaks stored for the gaps? Ideas 2.4 and 2.5 need them; else the model must
  run again on the gap pictures.
- Patents to show to the attorney: Rapsodo US12685899B2 (crop second look), Maiden AI US11615540B2 (physics
  optimization of candidates: 2.1, 2.2), Topgolf/Toptracer US11335013B2 (two thresholds and dummy points, in dependent claim 4 and the
  description, not in claim 1: 2.4),
  Infinity Cube US12340533B2 (3D flight with spin).
- The cost numbers use an estimated gap share (10 to 20 % of the pictures in play); measure it on the stored tracks.
- Some primary sources could not be opened (Jaqaman 2008 u-track, the 2014 particle tracking challenge, Roudot 2017,
  Berclaz 2011): the particle notes use open pages that describe the same methods.
