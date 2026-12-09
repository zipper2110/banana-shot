# Reference codebases and patents for automatic racket-sport video analysis (scan of 2026-12-06)

Scope: open-source projects (GitHub, HuggingFace) and patents that we can learn from for
BananaShot's local auto-analysis (rally start and end, first-serve fault, rally winner and
score, shots, statistics). This scan only lists items that are NEW compared with
`research/products-and-open-source.md` (2026-11-16), or NEW facts about items listed there.

How the facts were collected (2026-12-06):

- Star counts, last push dates and the GitHub license key come from the GitHub search API
  (`gh search repos`). The per-repository GitHub API was blocked in this session.
- "LICENSE verified" means that I downloaded the LICENSE file itself from
  raw.githubusercontent.com and read its first lines. "README verified" means I read the
  README from the same place. I did not clone or run any code.
- Patents: "verified" means I opened the Google Patents page. Claim text was only readable
  for two patents (Wingfield, Maiden AI). For the others I read the abstract and the
  description, not the claims; that is marked.
- Accuracy numbers are the authors' own claims unless noted. None was re-measured.
- Nothing here is legal advice. Patent items are flags for a patent attorney.

## Top 5 for BananaShot

1. **Wingfield patent US11908190B2 (and EP3834171B1): score correction from events.
   Read it before building E14.** Claim 1 covers this chain: find the court, find the
   players, find the ball, build a trajectory, detect events. Then it corrects the in-game
   score by "event-based backward scoring". That means it tracks all possible scores, checks
   "the compatibility of all possible scores with the detected events", and checks the
   plausibility of the remaining scores. It also outputs the real final score. Our planned
   score decoder (H21/E14: Viterbi search over legal score sequences, with an optional final
   score from the user) is close to this idea. The patent is active until about 2041
   (Google's estimate). A patent attorney must review it before E14 ships. Also useful as a
   design: the description uses a "scoring tree" and prunes it with the change-of-ends
   rule. Verified (Google Patents, claims read).
2. **Maiden AI patent US11615540B2: monocular 3D ball track. Read it before shipping
   E17.** Claim 7 and claim 17 are broad: "a camera", a camera projection matrix,
   2D ball candidates from "a neural network or a computer vision algorithm", "a 3D ball
   physics model" and an optimization. This matches our E17a method (camera matrix from
   the court homography, ballistic fit with drag). Active until about 2042. A patent
   attorney must review it before ball speed or 3D landing ships. The examples are
   cricket, but the claims do not name a sport. Verified (claims read).
3. **BadmintonStudio (MIT, balabooooo): the best written design for rally cutting
   from one fixed amateur camera.** Ideas to take:
   - An "audio reliability" gate. In multi-court halls the hit sounds of the next court
     fill the whole timeline. The gate measures hit coverage per 2 s bin (real play is
     0.25 to 0.55; above 0.86 counts as noise) and hit rate (above 3.2 hits per second
     counts as noise). It multiplies the audio weight by this reliability.
   - Rally ends are anchored to the last hit: end = last hit + 0.9 s, start = first hit
     − 1.2 s.
   - A segment is split at a gap in the hit sequence. Inside a rally the hit gap is short
     (p80 1.19 s, p99 3.25 s). Between rallies nobody hits for 4 s or more.
   - Pose decides whether a hit sound is "ours": a sound from the next court has no swing
     in our frame.

   This addresses our known failure modes (neighbouring courts, cuts that end too late).
   Its code uses Ultralytics YOLO, so we copy ideas, not the detector. README and LICENSE
   verified.
4. **table-tennis-rally-cut (FabianWeiss90, PolyForm Noncommercial: ideas only): nearly
   the same pipeline as ours, with two extras worth testing.** It uses DINOv2 ViT-B/14
   features at 10 fps (ONNX, fp16), a per-frame MS-TCN, then decoding. The extras:
   - Temperature scaling of the network output.
   - A choice of decoder on the validation videos: a threshold with gap merging, or a
     **two-state Viterbi decoder with mean rally and pause durations**.

   It also gets its labels by aligning the user's own pre-cut highlight videos to the
   originals. That is the same trick as our `edl.json` ground truth. Its C++ tool uses ONNX
   Runtime and hardware decoding, with no Python at run time. It reports no accuracy
   number in the README. README, training README and LICENSE verified.
5. **TrackNetV4 official code (MIT, 119 stars) and VballNet (MIT, ONNX).** The
   2026-11-16 report said "TrackNetV4 has no official code". That is no longer true:
   `TrackNetV4/TrackNetV4` is the official ICASSP 2025 TensorFlow code, with tennis
   datasets and pretrained checkpoints (MIT LICENSE verified). Its "motion attention map"
   (frame differences) is a cheap addition to our WASB-SBDT tracker for E15b (night video,
   doubles). `asigatchov/vball-net` (MIT) builds on TrackNetV4 with depthwise-separable
   convolutions. It ships ONNX models (`VballNetFastV1`, 288x512) for a camera behind the
   volleyball baseline, which is a good template for a light ONNX ball model on CPU and M1.
   Also new: ZSHYC/BadmintonTrackNet's LICENSE file reads "MIT License Copyright (c) 2024
   qaz812345". This is strong evidence that TrackNetV3's own license is MIT. The GitHub API
   still shows "other".

Runner-up ideas (details below): jpliem/padel_analyzer's "never invent certainty" review
ledger and FIP rules engine; padel-analysis (AGPL) choosing the ball path over the whole
sequence (recall 16% to 72%); tennisvision's rally end rules (net crossing, triple bounce,
next serve); the CourtSide bounce/hit benchmark format (MIT/CC BY); and Hygros/PadelScore
(Apache-2.0) as a padel scoring-rules reference (Golden Point, Star Point, 1-2-2 tie-break
serve order).

## Key question 1: which projects (2025-2026) implement rally segmentation, serve detection, hit/bounce, in/out, score or winner?

### Takeaway
Since the last scan, many small 2026 projects for amateur fixed-camera cutting have
appeared: about 30 new relevant repositories, most with 0 to 50 stars. Badminton and table
tennis tools are more advanced than tennis tools. The best designs fuse several signals
(audio hits gated by a reliability measure, pose or swing, motion, ball) and then anchor the
rally boundaries to the hit sequence. No open project decodes the full tennis score from
video with a score grammar. Of the two padel projects that deal with points,
padel_analyzer proposes winners and sends every proposal to a human for confirmation,
and padel-analysis reads the points off the broadcast scoreboard and credits them to the
last striker. Permissive and useful: BadmintonStudio (MIT),
TrackNetV4 (MIT), VballNet (MIT), badminton-video-cutter (MIT), pbclipper (MIT),
NanoHawkeye (MIT), Hygros/PadelScore (Apache-2.0). Strong but ideas only: padel-analysis
(AGPL), Padex (GPL), TTcut (GPL), table-tennis-rally-cut (non-commercial), and all repos
without a license.

### Cited Findings

#### A. Tennis

| Project | Stars / last push | License (file) | What it does, method | Idea to take | Status |
|---|---|---|---|---|---|
| yo-WASSUP/Good-Tennis | 220 / 2026-07-03 | Apache-2.0 (LICENSE verified) | Chinese "AI Hawk-Eye". Players from YOLO26s boxes (or RTMPose/RTMO), ball from a YOLO model, court corners automatic or 4 clicks, homography to a 10.97 x 23.77 m court, minimap, heatmaps. "Rally detection": a rally is open while the frames match a court template view; this is a broadcast-cut detector, not a point detector. Bounce: rule scoring on the cleaned track, marked "experimental". Doubles not supported. | Little. The code is Apache, but it runs on Ultralytics (AGPL) weights, so do not ship them. The highest-star tennis repo of 2026 is not better than our lab. | README and LICENSE verified. [repo](https://github.com/yo-WASSUP/Good-Tennis) |
| EricXue92/RallyVision | 0 / 2026-08-28 | Apache-2.0 (LICENSE verified) | Fork of Good-Tennis. Adds full camera calibration from 14 court keypoints, speed and spin estimation, IN/OUT line calls with a tolerance band, and WASB-SBDT and TrackNet ball backends. Bounce model: CatBoost "ported from yastrebksv/TennisProject". | Line calls with an explicit tolerance band (send near-line bounces to "unsure"). Warning: TennisProject has no license, so this "Apache" repo contains code it may not relicense. | README and LICENSE verified. [repo](https://github.com/EricXue92/RallyVision) |
| JustinSongXh/tennisvision | 1 / 2026-10-13 | None found | Pipeline: court calibration, yolo11m + yolo26s-pose, ball track, a GRU serve classifier on keypoints ("stroke_gru_v4"), then `rally_fusion`. A rally ends at (1) a net crossing with no return, (2) a "triple bounce": 3 bounces in the same half within 2 s, or (3) the next serve as a hard cut-off. | The three end rules are simple fallbacks for our rally end and winner logic (E16). The next serve is a hard upper bound for the end of the previous point. | README verified. [repo](https://github.com/JustinSongXh/tennisvision) |
| rayzhao27/rallyvision | 7 / 2026-11-23 | None found | Broadcast tennis. TrackNet-style ball model with "motion-aware ball selection", 14-keypoint court, and a bounce detector made of an E2E-Spot backbone + temporal transformer that works directly on video (not on the ball track). It documents a failed first approach (gradient-boosted trees on the track) and its reasons. Demo: 11 of 12 first bounces in one rally. | Bounce spotting from pixels (E2E-Spot features) as a second opinion when the ball track has gaps. | README verified. [repo](https://github.com/rayzhao27/rallyvision) |
| zanyaziz/TennisHighlights | 2 / 2026-04-17 | None found | GoPro behind the baseline, Apple Silicon, all local. Audio onsets (librosa) and court-masked frame-difference energy run in parallel. Each segment is scored: 1.0 if audio and motion agree, 0.7 audio only, 0.6 motion only. Short gaps are merged ("fault → second serve = one clip"). Serve: scan backwards for the ball toss with MOG2 blob tracking. Clip = toss − 1 s to end + 0.5 s. | Explicit agreement score between audio and motion. A `minSegmentConfidence = 1.0` mode for halls with audio bleed from the next court. A backward toss search to place the start. | README verified. [repo](https://github.com/zanyaziz/TennisHighlights) |
| bin-ar-y/ReallyRally | 2 / 2026-11-03 | None found | Local tennis practice cutter with rally, serve and feed modes. The serve mode writes handedness and toss and contact times (MediaPipe pose). Hysteresis on time: "harder to START a rally than to CONTINUE one" (2 strokes within 7 s start a rally; an active rally tolerates an 11 s gap). It has a "Debug Studio" that shows video, telemetry and detector state together. | The asymmetric start and continue rule. A debug view that syncs the video with every detector signal. | README verified. [repo](https://github.com/bin-ar-y/ReallyRally) |
| AndyLongest/rallycut | 0 / 2026-10-20 | None found (README says the RallyClip snapshot it uses has no root LICENSE) | Windows package around the RallyClip model (pose + TCN at 5 fps). A "fast" mode finds people in the full frame from time to time and crops around them at the other samples. On one 300 s clip: full mode 233.5 s, fast mode 78.2 s on the CPU (table in README; meaning of the "98.06%" column not clear). | Crop around the last known player positions between full-frame detections, for about a 3x speed-up of pose on the CPU. | README verified. [repo](https://github.com/AndyLongest/rallycut) |
| AohuaCheng/TennisClipper | 2 / 2026-07-17 | GPL-3.0 (LICENSE verified) | Fixed-camera tennis cutter. Default path: YOLO + MediaPipe swing detection → clustering of hits → "rally_lifecycle". An ML path uses EfficientNet-B2 + Set-TCN. The README says the older audio + motion fusion is "not recommended". | Ideas only (GPL). Another vote for swing/hit events over audio in amateur halls. | README and LICENSE verified. [repo](https://github.com/AohuaCheng/TennisClipper) |
| chufanchen/tennis-rally-editor | 0 / 2026-08-30 | MIT (LICENSE verified) | Motion threshold with hysteresis and an optional crop of the detection area to reject neighbouring courts. Also a broadcast-style scoreboard generator (SVG/PNG, themes). | Small. A user-drawn "detection area" is a cheap way to cut out neighbouring courts. | README verified. [repo](https://github.com/chufanchen/tennis-rally-editor) |
| XiaoTianFan/tennis-point-edit-review | 8 / 2026-11-13 | MIT (LICENSE verified) | An AI-agent "skill" (an LLM looks at frames) for editing points. It keeps "visual outcome, adopted ruling, rules-based score and onsite notation" apart and checks them "with the supplied final score". It also documents a serve-speed method (toss, contact and flight reconstructed together). | Keep separate fields: what was seen, what was ruled, and the score from the rules. Check against the user's final score. This supports our E14 variant. | README verified. [repo](https://github.com/XiaoTianFan/tennis-point-edit-review) |
| bobbyxiaobo/tenniscut, layyyback/tennis-rally-cut, BillllX/tennis-highlights, Vivixiao980/tennis-video-coach-report | 0 to 28 / 2026 | MIT for tenniscut, tennis-rally-cut and coach-report; none found for BillllX | New in 2026: rally cutting done by an LLM agent (Codex, Claude Code, Cursor) that looks at sampled frames. tenniscut uses sparse overview frames, then dense frames only near state changes. It has no accuracy test ("尚未完成独立的真实网球准确率评测"). | Not for an on-device product. The sparse-then-dense frame sampling is the same idea as our two-stage pipeline. | tenniscut README verified; the others were seen only in search results. |
| inteintegrity/rk3576-tennis-line-calling | 0 / 2026-11-17 | None found | Port of a tennis pipeline (TrackNet + GBM bounce) to an RK3576 board (RKNN). Ball tracking runs at 0.97 FPS. The GBM proposes 17 bounce candidates; trajectory and player-contact checks keep 8. Bounces near a line are marked "for review" instead of IN or OUT. The GBM is exported as "portable numeric-tree JSON". | Mark near-line bounces "for review", not IN or OUT. Store a gradient-boosted model as JSON so that it runs on the JVM without Python. | README verified. [repo](https://github.com/inteintegrity/rk3576-tennis-line-calling) |
| David-dsv/tennis-bounce-hit-benchmark (CourtSide RallyArb) | 1 / 2026-10-19 | README: data CC BY 4.0, code MIT (GitHub key "other"; LICENSE file not found at root) | 8 clips, 345 frame-exact bounce and hit events, including amateur fixed phone cameras at 60 fps. It ships ground truth and a matcher; the videos are not included. Reference system (fine-tuned YOLO ball + Kalman + YOLOv8-pose) on the test split: bounce F1 0.621, hit F1 0.459; dev split: bounce 0.852, hit 0.646. Per clip: amateur elevated clay bounce F1 0.50; low-angle amateur grass 0.84. | Reuse its event format (first touch frame; tags serve, toss, let, net_cord, far, dead) and its one-to-one matcher for our own labels. Its numbers show how hard amateur bounce and hit detection is. (Datasets are covered in note 07.) | README verified. [repo](https://github.com/David-dsv/tennis-bounce-hit-benchmark) |

#### B. Padel and pickleball

| Project | Stars / last push | License (file) | What it does, method | Idea to take | Status |
|---|---|---|---|---|---|
| lmrt0572/padel-analysis | 5 / 2026-10-11 | AGPL-3.0 (LICENSE verified) | Single broadcast camera, padel. It finds contacts and the surface touched (racket, floor, glass, mesh, net). Results on unseen data: player F1 0.88, IDF1 0.84, ball within 10 px 80%, contact with the right surface 82 to 83% (86% on an unseen tournament), checked against more than 2,000 hand-marked contacts. The ball path is chosen over the whole sequence, not frame by frame: recall 16% → 72%, then 80% with a trained detector. Contacts come from a small temporal network (trajectory + gestures + court geometry). At a contact, the camera ray meets a known surface, which gives 3D. Glass contacts that the image does not show are inferred from physics (13 of 14 right). | Ideas only (AGPL). (1) Global path selection over the whole rally, for example dynamic programming over the candidates. (2) Ray-plane 3D at bounces. (3) Honest evaluation: "when cross-validation promised 87% and a fresh judge answered 82%, 82% is the figure kept." | README and LICENSE verified. [repo](https://github.com/lmrt0572/padel-analysis) |
| jpliem/padel_analyzer | 1 / 2026-07-19 | None found | Fixed-camera padel. TrackNet ball (own `tracknet_padel.pt`: precision/recall 63.5%/63.5% at 15 px), player tracking, 3D calibration, audio racket contacts fused with changes of ball direction, a match state machine and an FIP rules engine. It proposes "team A won this point, because X". Every proposal goes to a review ledger; the scoreboard shows only points a human has confirmed. A local VLM checks the tracker by "pointing": it gets a crop and must point at the ball. | Product design: each automatic point carries its evidence ("because X"), and fast confirm/reject. This fits our plan (auto proposal + fast edit). VLM pointing as a check of the tracker output. | README verified. [repo](https://github.com/jpliem/padel_analyzer) |
| rondo-labs/Padex | 27 / 2026-03-10 | GPL-3.0 (LICENSE verified) | Python toolkit: padel broadcast → tracking data, events (shots, ground and wall bounces), tactics. | Ideas only. | README verified (short). [repo](https://github.com/rondo-labs/Padex) |
| mschroeder2022/pbclipper | 0 / 2026-11-22 | MIT (LICENSE verified) | Pickleball rally clipper. It replaced a per-frame YOLO pass (about 34 frames/s on an RTX 5070 Ti, with no better recall) by colour + motion ball detection (about 250 frames/s on the CPU). A rally ends after 1.8 s with no ball in flight (`--gap`). Review UI: sensitivity re-runs on cached features at once, "+ Add rally at playhead", keys `[` `]` to set the boundaries, padding 1.5 s before and 1 s after. Known limits: balls tossed between points look like play; starts are 1 to 3 s late when the serve is missed. | UI pattern: re-run the decoder on cached features when the user moves a sensitivity slider. Default padding values. | README and LICENSE verified. [repo](https://github.com/mschroeder2022/pbclipper) |
| yo-WASSUP/Good-Pickleball | 56 / 2026-07-03 | Apache-2.0 (LICENSE verified) | Same design as Good-Tennis, for pickleball. | Same verdict as Good-Tennis. | LICENSE verified; README skimmed. [repo](https://github.com/yo-WASSUP/Good-Pickleball) |
| clssmitty/PBLineCaller | 20 / 2025-02-03 | MIT (LICENSE verified) | Pickleball in/out tool; the README is very short. | Not assessed. | [repo](https://github.com/clssmitty/PBLineCaller) |

#### C. Badminton, table tennis, volleyball, squash, cricket (adjacent problems)

| Project | Stars / last push | License (file) | What it does, method | Idea to take | Status |
|---|---|---|---|---|---|
| balabooooo/BadmintonStudio | 4 / 2026-11-21 | MIT (LICENSE verified) | Windows app: drop dead time, cut and score rallies, render. Fusion of players + frame motion + audio hits + shuttle + ROI. Each signal is normalised by its 5% to 95% quantiles; weights adapt to bimodality and audio reliability. Hit-based boundary anchoring and hit-gap splitting (see Top 5). Physical plausibility: the same side cannot hit twice within 0.3 s. Server: the larger box is the near player, and the player who just swung is the server. Doubles vs singles from the person counts. Shuttle by temporal-median background and "whiteness" min(R,G,B): about 13x faster (65 min → 5 min for a 30-min 960x540 clip). The shuttle signal raised rally F1@0.5 from 0.781 to 0.800. Per-venue weight tuning did NOT generalise in leave-one-clip-out tests, so the defaults stay fixed. | All the ideas in the Top 5, plus: (1) leave-one-venue-out tests before any auto-tuning; (2) the "whiteness" channel for a white ball (for padel, beach tennis); (3) singles/doubles detection from person counts. | README (77 kB) and LICENSE verified. [repo](https://github.com/balabooooo/BadmintonStudio) |
| maomao19950101/badminton-video-cutter | 2 / 2026-12-01 | MIT (LICENSE verified) | Fixed baseline camera. Candidate hits from 16 kHz audio, then rally boundaries from court motion. It writes a review report (segments longer than 30 s, overlaps, illegal cut points) and has export modes (condensed, vertical 9:16, per-player). It caches the analysis apart from manual edits. | A rule-based "review report" listing suspect segments for the user to check (long segments, overlaps). This is cheap QA for our cut list. | README verified. [repo](https://github.com/maomao19950101/badminton-video-cutter) |
| ychenfen/badminton-pipeline-repro | 43 / 2026-11-08 | MIT (LICENSE verified) | TrackNet + 2D Kalman + RallyDetector (rally segmentation and hit detection; parameters `min_rally_frames`, `max_missing_frames`) + YOLOv8s-pose + ByteTrack + homography. Lesson: with the default heatmap threshold 0.5 the ball detection rate on their own video was 0%; at 0.2 it was about 80%. | Do not use the paper's heatmap threshold on new footage; calibrate it on our video. | README verified. [repo](https://github.com/ychenfen/badminton-pipeline-repro) |
| ZSHYC/BadmintonTrackNet | 46 / 2026-08-09 | MIT (LICENSE verified; copyright line "2024 qaz812345") | TrackNetV3 + InpaintNet, plus event detection: kinematic rules propose landing, hit and out_of_frame with high recall; then "BounceNet", a second-stage classifier on trajectory features or image patches, removes false positives and fixes the event type. It uses a background median per match or per rally. | The two-stage event design (rules for recall, a small classifier for precision). It fits our E16/E17b. The LICENSE line backs TrackNetV3 = MIT. | README and LICENSE verified. [repo](https://github.com/ZSHYC/BadmintonTrackNet) |
| JWM0203/RallyLive | 5 / 2026-07-12 | Apache-2.0 (LICENSE verified) | Real-time badminton analysis, 30+ FPS on GPU. Derived from Good-Badminton. Says its `yolo11s-ball.pt` weights are Apache-2.0. | Licence warning: weights trained with Ultralytics may fall under AGPL whatever the repo says. Not usable as is. | README verified. [repo](https://github.com/JWM0203/RallyLive) |
| FabianWeiss90/table-tennis-rally-cut | 0 / 2026-12-01 | PolyForm Noncommercial 1.0.0 (LICENSE verified) | See Top 5. Also: per-file white-balance matching to a reference; detection of "rallies from cuts" (finds hard cuts in pre-edited videos at 160x90 grey); the GUI picks validation videos "from other halls, camera positions or players" and warns that same-venue validation "flatters the model". Labels: "A on the first frame in which the ball leaves the palm", "D on the frame in which the point is decided". | Two-state Viterbi with duration priors; temperature scaling; a venue-split validation rule; precise label rules for the start and end of a point. | README and training README verified. [repo](https://github.com/FabianWeiss90/table-tennis-rally-cut) |
| WeiyePlayer/TTcut | 77 / 2026-12-02 | GPL-3.0 (LICENSE verified) | Table tennis desktop app (Windows x64; macOS 15+ Apple Silicon), Android, and iOS app "PingDuo". Automatic rally detection with automatic table calibration. Filter by shot count or duration. Scoreboard overlay (names, game score). Exports per-rally clips and an edit file that Premiere can import. Offline, no login. | **Direct competitor in table tennis** with the same feature set as BananaShot. Ideas only (GPL). | README and LICENSE verified. [repo](https://github.com/WeiyePlayer/TTcut) |
| MikaDD-TW/ttcut | 13 / 2026-11-30 | MIT (LICENSE verified) | Table tennis. Manual tagging (`S` on the serve, `A`/`B` for the point winner). The scoreboard is derived from the tags and burned in with ffmpeg `subtitles` (libass). Summary card at the end. | Shows that users accept "tap the winner" tagging. A one-key fallback for our score UI when automatic winner detection is weak. | README verified. [repo](https://github.com/MikaDD-TW/ttcut) |
| EtwasJonas/TTLab | 2 / 2026-10-17 | Custom "TTLab License Agreement" (verified first line; terms not read) | Local table tennis rally detection from motion + audio peaks + ball tracking; table calibration by 4 clicks. | Ideas only until the license is read. | README verified. [repo](https://github.com/EtwasJonas/TTLab) |
| loseboy001/rallytrack | 0 / 2026-11-10 | None found | iOS table tennis: Core ML ball tracker, table segmentation, an "EventNet", plus a ggml port of TrackNet with a faster Metal 3x3 conv kernel. Profiling showed 93% of the time in model inference. | Evidence that a TrackNet-class model runs on Apple GPUs through ggml/Metal. An option for the M1 if ONNX Runtime CoreML is slow. | README verified. [repo](https://github.com/loseboy001/rallytrack) |
| asigatchov/vball-net (+ vball-net-pytorch) | 15 / 2026-06-08 (pytorch: 4 / 2026-10-01) | MIT (LICENSE verified) | TrackNetV4-based volleyball tracker with ONNX export. VballNetV1 has a "MotionPromptLayer" (attention from frame differences); VballNetFastV1 uses depthwise-separable convolutions; input 288x512; demo video filmed from behind the baseline. | A light, permissive, ONNX-ready ball-heatmap design to fine-tune on our tennis or beach-tennis frames. | README and LICENSE verified. [repo](https://github.com/asigatchov/vball-net) |
| VladislavStavtsev/volleyball-rally-detection | 1 / 2026-11-15 | None found | Post-processing on top of the VballNetV4c (ONNX) ball tracker + YOLO. Ablation table (P/R/F1): length + merge + net filter 0.44/0.61/0.51; + cut at a low phase, end at the floor bounce 0.49/0.82/0.61; + grid search 0.72/0.82/0.77; + end shifted −1 s, min length 3 s 0.93/0.86/0.89. Honest F1 with parameters tuned on the first half: 0.85. Serve side from the first visible track point: right in 35 of 35 rallies. | Serve side from where the ball track starts, a cheap input for our server evidence (E12). The ablation shows how much boundary offsets and minimum lengths matter. | README verified. [repo](https://github.com/VladislavStavtsev/volleyball-rally-detection) |
| GYdevy/Volleylitics | 2 / 2026-11-25 | None found | Volleyball rally segmentation from referee whistles: DSP candidates, a CNN filter, then a classifier that decides whether two whistles bound a rally, plus ball detections above the net. | Not for amateur tennis (no referee), but the "audio event pair → rally" pattern fits matches with an umpire. | README verified. [repo](https://github.com/GYdevy/Volleylitics) |
| sailwadhwani/NanoHawkeye | 1 / 2026-09-16 | MIT (LICENSE verified) | Cricket ball tracking on one iPhone, all on the device. A 488,001-parameter encoder-decoder (16/32/64/128 channels) trained from scratch. Capture: 4K at 120 fps for matches, 1080p at 240 fps for labelling (60 fps gave blur streaks). Physics: "PitchSolver"/"Speed3D", two flight segments hinged at the bounce, Levenberg-Marquardt fit, the bounce constrained to the ground plane. Fits with poor reprojection error or implausible speed are dropped. | Exactly our E17b idea (one fit for flight, bounce, flight) with a tiny model. Note: this is again a physics-model + projection fit (see the Maiden AI patent flag). | README and LICENSE verified. [repo](https://github.com/sailwadhwani/NanoHawkeye) |
| bouachalazhar/savat-audio-visual-spotting | 0 / 2026-10-30 | Apache-2.0 (LICENSE verified) | SAVAT: an audio-visual transformer for sports action spotting with "reliability indicators" (audio presence, temporal …) that weight the video and audio tokens. | The same idea as BadmintonStudio's audio gate, in a learned model. Relevant if we add a learned audio-visual fusion. | README verified. [repo](https://github.com/bouachalazhar/savat-audio-visual-spotting) |
| TrackNet family | TrackNetV4/TrackNetV4: 119 / 2025-06-14, MIT (LICENSE verified). gino6178/TrackNetV5: 2 / 2026-09-01, no LICENSE found. AnInsomniacy/tracknet-series-pytorch: 42 / 2026-05-13, no LICENSE found | | V4: official TensorFlow code (ICASSP 2025), datasets `tennis_game_level_split`, `badminton`, `new_tennis`, input 288x512, checkpoints in docs/RESULT.md. V5 (ICIP 2026): R(2+1)D blocks + gated motion prompt. Reproduced shuttle F1 98.09 to 98.11 at threshold 0.5; the same harness gives TrackNetV3 F1 97.59. Lite and full checkpoints, trained on an RTX 5080. The PyTorch series repo has V1 to V5 in one framework. | V4 = a permissive tennis-trained baseline to compare with WASB-SBDT. V5 and the series repo have no license: read only. | READMEs verified. [V4](https://github.com/TrackNetV4/TrackNetV4), [V5](https://github.com/gino6178/TrackNetV5), [series](https://github.com/AnInsomniacy/tracknet-series-pytorch) |

#### D. Updates on items already in the 2026-11-16 report

- RallyClip: 48 stars (was 45), pushed 2026-11-30, license still AGPL-3.0 — [GitHub search API](https://github.com/iroblesrazzaq/RallyClip).
- TrackNetV3: 342 stars (was 333), license key "other". A derived repo's LICENSE file says MIT with copyright "2024 qaz812345" — [ZSHYC LICENSE](https://raw.githubusercontent.com/ZSHYC/BadmintonTrackNet/HEAD/LICENSE).
- philippdubach/tennis-vision: 13 stars, last push 2026-05-01, MIT. The description now names a "score-delta reconciler that recovers events" — [GitHub search API](https://github.com/philippdubach/tennis-vision).
- jasnwag/tennis_serve_dataset: 16 stars, pushed 2026-10-19, license key "other" (LICENSE file not read) — [GitHub search API](https://github.com/jasnwag/tennis_serve_dataset).
- WASB-SBDT: no new push since 2023-11-23, 213 stars — [GitHub search API](https://github.com/nttcom/WASB-SBDT).
- TrackNetV4 official code now exists (see Top 5); the earlier report said it did not.

### Inferences
- The strongest pattern across independent 2026 projects (BadmintonStudio, TennisHighlights,
  TennisClipper, padel_analyzer) is: hits (from audio and/or swing) are the backbone of the
  rally boundaries. Audio alone fails in multi-court halls, so audio must be gated by a
  reliability measure or confirmed by a swing in our own court. Our E1 (audio, recall 69%)
  and the GRU fusion should get (a) an audio reliability feature per match or per window,
  and (b) a post-step that anchors the end to the last confirmed hit.
- Duration-aware decoding (two-state Viterbi or HSMM with mean rally and pause lengths) is
  a cheap upgrade for our GRU output, and it also fits the score decoder (E14).
- Global ball-path selection (padel-analysis: recall 16% → 72%) and two-stage event
  detection (rules for recall + a small classifier for precision; BadmintonTrackNet,
  rk3576) are the most portable ideas for E16 (winner from the ball).
- In 2026 many projects build on Ultralytics weights while they label the repo Apache or
  MIT (Good-Tennis, RallyLive). We cannot rely on such labels.
- Table tennis has a real open competitor (TTcut, GPL, desktop + mobile, scoreboard). It
  is worth checking for the marketing and competitor notes.

### Gaps
- No open project found that infers the tennis point winner and score from amateur video
  and reports an accuracy number. padel_analyzer and padel-analysis are the closest (padel).
- I could not read code files (the GitHub API was blocked; only README and LICENSE through
  raw URLs), so code quality is judged from the READMEs only.
- Licenses of the weights (as opposed to the code) were not verified for any item.
- HuggingFace was not searched separately for new model cards in this run.

## Key question 2: are there production-grade open pipelines from fixed amateur cameras (club camera startups), and Kaggle solutions?

### Takeaway
I found no open-sourced parts from Veo, Trace, Pixellot, PB Vision, PlaySight or other
club-camera companies. The nearest "production-grade" open tools are single-developer
desktop apps with installers: BadmintonStudio (MIT), TTcut (GPL), table-tennis-rally-cut
(non-commercial), TTLab (custom license). No Kaggle competition on racket-sport rally or
event spotting was found.

### Cited Findings
- GitHub searches for "panoramic football camera", "football highlights fixed camera",
  "auto highlight sports video", "veo football camera" and "basketball highlights auto"
  returned no relevant 2025-2026 projects. One student repo, `outprouded/pixellot`, does
  player and ball detection on a fixed 3840x800 panoramic football camera (0 stars,
  2026-09-16, description only) — [GitHub search](https://github.com/outprouded/pixellot).
- BadmintonStudio ships an Inno Setup Windows installer, a CPU packaging venv and a React
  front end, and documents its evaluation tools (P/R/F1 against annotations) —
  [README](https://github.com/balabooooo/BadmintonStudio).
- table-tennis-rally-cut is a C++ tool with GPU decoding (AMD, NVIDIA, Intel), ONNX
  Runtime and a GUI, and needs Python only for training —
  [README](https://github.com/FabianWeiss90/table-tennis-rally-cut).
- TTcut ships Windows and macOS installers and mobile apps —
  [README](https://github.com/WeiyePlayer/TTcut).
- A web search for a Kaggle racket-sport event or ball spotting competition found
  research benchmarks instead (RacketVision, TTA table tennis PES, F3Set,
  OpenTTGames extension), not a Kaggle competition —
  [search result: RacketVision arXiv 2511.17045](https://arxiv.org/pdf/2511.17045v3),
  [MSAGSM / TTA arXiv 2507.07381](https://arxiv.org/html/2507.07381v1),
  [UMEG-Net few-shot PES arXiv 2511.14186](https://arxiv.org/pdf/2511.14186v1).
  These datasets belong to note 07.
- PB Vision: no patent or open code by Pickleball Vision AI Inc. was found; a search
  result describes its app as detecting rallies, shots and errors from uploaded video —
  [search result (Pickleball Union)](https://pickleballunion.com/pb-vision-pickleball-ai/) (not opened).

### Inferences
- The companies with fixed club cameras keep their pipelines closed. The single-developer
  apps above are the realistic "open alternatives", and their READMEs contain more
  practical lessons than papers do.

### Gaps
- Kaggle itself was not searched directly (only via a web search); a small competition
  under another name may exist.
- Reddit and Hacker News "Show HN" posts were not searched in this run.

## Key question 3: what do patents describe, and which ones must we be careful about?

### Takeaway
Three active patents overlap with methods we plan or already use and need a patent
attorney's review before shipping: Wingfield US11908190B2 (score correction from events),
Maiden AI US11615540B2 (3D ball track from one camera with a physics model), and
SwingVision US11893808B2 (a neural network that maps the 2D image to a 3D ball property
on a mobile device). Line-calling patents from a single camera (Gentil, Infinity Cube,
Baseline Vision) matter for in/out calls. Older and lapsed documents (Mas-Tech
WO2016157152, automatic referee patents from the 1990s and 2000s) describe
finite-state-automaton scoring and winner-from-bounce logic. They are useful designs, and
possibly prior art (a question for the attorney).

### Cited Findings

| Patent | Owner | Priority / expiry (Google estimate) | What it describes (method) | Useful to us | Flag |
|---|---|---|---|---|---|
| US11908190B2 "Game monitoring"; family EP3834171B1, WO2020030542A1, DE102018119170A1 | Wingfield GmbH | 2018-08-07 / about 2041-01-17 | Claim 1: determine the court, recognise at least one person, identify objects, determine a trajectory; identify events that are used "to correct in-game scores by backward scoring so the real final score is output". Correction = monitor possible scores, check "the compatibility of all possible scores with the detected events", check the plausibility of the remaining scores. Claim 2: calibration by homography from at least 4 points. Claim 8: device with cameras on the net post. Description: a "scoring tree" pruned by change-of-ends rules, renormalised probabilities; ball from AND-combined frame-difference masks; "at least one camera". | The scoring-tree design confirms that our E14 is a sound idea. | **High.** Our E14 (Viterbi over legal score sequences + event evidence + optional final score) looks close to claims 1 and 7. Attorney review before E14 ships. Verified: [Google Patents](https://patents.google.com/patent/US11908190B2/en) (claims read via the page). |
| US11615540B2 "…track a moving sports object trajectory in 3D using a single camera"; related US20230289982A1, GB2621269B; multi-camera sibling US12154284 | Maiden AI Inc | 2021-04-27 / about 2042-04-27 | Claim 1: video from "a single camera of a user device"; projection matrices from "at least two points … that have a fixed dimensional relationship"; 2D candidates from "a neural network"; "an optimization algorithm that uses a 3D ball physics model"; inlier detection; outputs the 3D track and metrics. Claims 7 and 17: "a camera", a projection matrix, candidates from "a neural network or a computer vision algorithm", "a 3D ball physics model" (17 has no explicit optimization step). Bounce only in dependent claim 6; cricket only in dependent claims 3 and 11. | Same method as our E17a/E17b. NanoHawkeye (MIT) is an independent open version of it for cricket. | **High.** Ball speed, 3D landing point and E17 read on claims 7 and 17 at first sight. Attorney review before shot speed or landing ships. Verified: [Google Patents](https://patents.google.com/patent/US11615540B2/en) (claims read via the page). |
| US11893808B2 "Learning-based 3D property extraction" (pub. US20220171957A1) | Mangolytics Inc / SwingVision Inc (assigned Jan 2024) | 2020-11-30 / about 2041-07-21 | Claim 1: a mobile device with a camera; "a neural network trained to extract from the 2D image a 3D property of the object" by "correlating an arrangement of pixels" of the object with pixels of a "reference visual feature" (the court). Training uses time-stamped 2D images + 3D measurements (radar, lidar or calibrated multi-camera) from earlier events. Dependent claims: 3D location, 3D motion, scoring or statistical events such as a line call. Tennis is the main example; the device sits on a tripod behind the baseline. | Tells us SwingVision's approach: a network trained with 3D ground truth, not a pure physics fit. | **Medium.** Our physics fit uses no network to output 3D. If we ever train a network that outputs 3D position or speed straight from images (for example to fix short segments), check this patent first. Also: claim 1 recites "a mobile device"; we are a desktop app (attorney question). Verified: [Google Patents](https://patents.google.com/patent/US11893808B2/en) (claim 1 read). |
| US10467478B2 "System and method for mobile feedback generation using video processing and object tracking"; related US11048943B2 | Infinity Cube Ltd | 2015-12-17 / about 2037-08-09 | Description: a mobile device camera images a part of the court; the control device "monitors the position of the object for an event conforming to a rule" (ball in or out of a line); generates an indication and can update a displayed score. Asserted against Mangolytics/SwingVision in S.D. Cal. 3:22-cv-00547 (filed April 2022). A third-party blog says the case closed on 2023-04-05 (outcome not verified). | Little technical content. | **Medium** for in/out calls and score updates from a mobile camera. Claims not read. Verified: [Google Patents](https://patents.google.com/patent/US10467478B2/en); lawsuit: [Infinity Cube press release](https://www.eyes3.com/articles/press/infinity-cube-files-patent-infringement-lawsuit-against-mangolytics-inc-and-retired-professional-tennis-star-james-blake); closure: [PatSnap blog](https://www.patsnap.com/resources/blog/litigation/infinity-cube-v-mangolytics-patent-dismissal-mobile-feedback-via-video-patsnap/) (search snippet only). |
| US12340533B2 "Three dimensional trajectory model and system" | Infinity Cube Ltd | granted 2025-06-24 | Claim 1 (per gazette snippet): reconstruct a 3D projectile trajectory from video of one or more cameras; models position, velocity and spin. | — | **Check** together with Maiden AI for E17. Not verified (search snippet of the USPTO gazette only): [USPTO OG](https://patentsgazette.uspto.gov/week25/OG/html/1535-4/US12340533-20250624.html). |
| US10143907B2 "Planar solutions to object-tracking problems"; EP3393608B1, WO2017100465A1, JP2019506917A | Gregoire Alexandre Gentil (individual) | 2015-12-09 / about 2037-05-24 | One fixed camera on the net post. Calibration: luminance, lens undistortion, edges + Hough lines, removal of lines that do not fit the court dimensions, intersections → court model (image ↔ court plane). Ball: frame difference + template matching + gravity Kalman filter. Bounce = "an abrupt change in vertical direction that gravity alone doesn't explain". Line call on the court plane. Litigation flagged: N.D. Cal. 3:20-cv-05358. | Classic description of single-camera bounce + line calling; matches our E4 court fit and bounce logic. | **Medium** for in/out calls from one fixed camera. Claims not read. Verified: [Google Patents](https://patents.google.com/patent/US10143907B2/en). |
| US11842572B2 "Device, system, and method of computer vision, object tracking, image analysis, and trajectory estimation" (WO2019244153A1) | Baseline Vision Ltd | 2018-06-21 / about 2040-11-28 | Abstract: two co-located cameras 20 to 120 degrees apart covering at least 75% of the court; bounce detection. Description: bounce from the change in ball shape; bounce position from the intersection of fitted pre-bounce and post-bounce curves; speed from 3D positions; "a single camera or imager" possible. | Bounce position = intersection of two fitted curves, a good sub-frame refinement for our bounce point. | **Low to medium** (the abstract centres on two cameras). Claims not read. Verified: [Google Patents](https://patents.google.com/patent/US11842572B2/en). |
| WO2016157152A1 "System for the automated analysis of a sporting match" | Mas-Tech Srl | 2015-04-03 / status "Ceased" | Single-camera embodiment (homography to the court plane) and a stereo multi-camera one. Background subtraction, region growing, Hough circularity for the ball; hit = motion inversion; bounce from interpolating the trajectory to the ground. A "knowledge model" separates invalid points (no legal server position, e.g. a ball passed between points) from valid points with or without an outcome (a repeatable fault vs a point won or lost). Scoring as finite state automata. | A clear point taxonomy for us: invalid (warm-up, ball passed back), valid without outcome (first-serve fault, let), valid with outcome. A "legal server position" gate to reject balls hit between points. | Lapsed per Google, so a design source and possible prior art (attorney question). Verified: [Google Patents](https://patents.google.com/patent/WO2016157152A1/en) (description; claims not shown). |
| US10751601B2 "Automatic rally detection and scoring" | Beijing Shunyuan Kaihua (Zepp); current: Hong Kong Zepp Holding (per Google) | 2016-10-28 / about 2038-04-20 | Racket motion sensors (IMU), not video. Strokes classified as serve / play / non-play; a finite state machine with "in rally" and "out of rally" states; time-gap thresholds; a double hit ends a rally. Scoring: "the winner of the rally may serve" the next one, so the next server gets the previous point (badminton). | The "next server = previous winner" rule is a strong winner cue for rally-scored sports (badminton, pickleball side-out, volleyball), and for tennis tie-breaks it fixes the serve order. | **Low** (sensor-based). Claims not read. Verified: [Google Patents](https://patents.google.com/patent/US10751601B2/en). |
| US12086994B2 "Information processing apparatus…" | Sony Group Corp | 2019-11-22 / about 2040-11-09 | Sets the start frame for processing from the ball trajectory (abstract). Description: the first hit sound ≈ serve impact; regular hit/rebound sounds after it = a rally; the moment the venue "calms down" ≈ just before the serve; clip = fixed range around that frame. Main sport: table tennis; also tennis, badminton. | Confirms "first hit sound + crowd silence" as a serve-time cue. | **Low to medium** for audio-anchored serve clipping. Claims not read. Verified: [Google Patents](https://patents.google.com/patent/US12086994B2/en). |
| US10595101B2, US11830241B2 "Auto-curation and personalization of sports highlights" | IBM | — | Audio and visual cues (e.g. crowd cheer) as segment markers; end found by shot-boundary detection in 5 s after the cheer. Broadcast-oriented. | Little for amateur video. | Low. Search snippet only: [US10595101B2](https://patents.google.com/patent/US10595101B2/en). |
| US12046015B2 "Apparatus and method for image classification" (+ US20230351718, US20240185554) | Proposal Pickleball Inc | — | Per search snippet: detects a collision event in net-sport footage and which players were involved. | — | Not verified (search snippet): [Google Patents](https://patents.google.com/patent/US12046015). |
| US20110312450A1 "Automated table tennis referee"; US5908361A "Automated tennis line calling system" | individuals | old (1990s to 2010) | Table tennis: a logic processor works through the sequence of ball bounces to find the winner of the last volley. Tennis: microphones and contact sensors locate each strike; automatic scoring follows. | Early descriptions of "winner from the bounce sequence" (our E16 rules). | Probably expired (age); status not checked. Search snippets: [US20110312450](https://patents.google.com/patent/US20110312450), [US5908361](https://patents.google.com/patent/US5908361). |

Other patent facts:
- Wingfield's own product description: "Walter" software with Human Recognition, Ball
  Recognition, Shot Recognition and Tennis Logic; net-post cameras, one per court half —
  [search result summary of the ITF approval report](https://www.itftennis.com/media/6223/wingfield-pat-approval-report-pat-19-019.pdf) (not opened).
- SwingVision markets its tracking as "patent-pending" and "patented"; the only granted
  patent found under its name is US11893808B2 —
  [web search](https://swing.vision/swing-court) (snippet), [Google Patents](https://patents.google.com/patent/US11893808B2/en).
- No patent was found for PlaySight (the ITF 2014 report describes four 50 Hz cameras + a
  web camera) or for Hawk-Eye Innovations (Wikipedia says the original UK application
  was withdrawn) —
  [search summary: Hawk-Eye Wikipedia](https://wikipedia.com/wiki/Hawk_Eye),
  [PlaySight ITF report](https://m.itftennis.com/media/6220/pat-13-003-pat-approval-report-playsight-rev-0.pdf) (not opened).
- No PB Vision (Pickleball Vision AI) patent was found. No dedicated Zepp video patent was found.
- No camera-based tennis serve-fault patent was found. Old sensor patents cover the
  service line (US 6,024,658, "position at which a ball on being served first strikes the
  playing surface relative to the service line") —
  [USPTO PDF link from search](https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/6024658) (not opened).

### Inferences
- The two most relevant patents (Wingfield scoring, Maiden AI 3D) are recent and broad,
  and they cover exactly our planned priority 3 (score) and priority 4 (speed, landing).
  An early attorney review is cheaper than a redesign later. Possible design differences
  to ask about: E14 decoding from rally-level evidence without per-event trajectory
  claims; the user's final score as an input; desktop vs "user device".
- Several patents describe the same bounce rule ("vertical direction change that gravity
  does not explain"). It is also in many papers and open repos, so it is probably not
  ownable on its own, but this is for the attorney.
- The Mas-Tech point taxonomy (invalid / valid without outcome / valid with outcome) maps
  directly onto our needs: warm-up balls, first-serve fault, point. It is worth adopting
  as the label schema.

### Gaps
- The claims of Infinity Cube US10467478B2, Gentil US10143907B2, Baseline Vision
  US11842572B2, Sony US12086994B2 and Zepp US10751601B2 were not readable in the
  fetched page parts. Only descriptions were summarised.
- Legal status beyond Google's "Active" and its estimated expiry (maintenance fees,
  terminal disclaimers, EP oppositions) was not checked.
- Assignee searches (e.g. "Pickleball Vision AI", "PlaySight Interactive", "Hawk-Eye
  Innovations", "Sony" + tennis rally) were done by web search only, not by Google
  Patents assignee queries, so the lists are not complete.

## Key question 4: open-source scorekeeping / score-state-machine libraries to compare against

### Takeaway
No mature, permissive tennis/padel/pickleball score engine library stands out. The
best reference found is Hygros/PadelScore (Apache-2.0, Android/Wear OS). It covers padel
rule variants (Advantage, Golden Point, Star Point), short sets, set and match tie-breaks,
deuce/ad court and 1-2-2 tie-break serve order, with unit tests. The others are small
apps without licenses. Our own grammar (H21) must be written in Kotlin anyway. Use these
only as rule checklists and test cases.

### Cited Findings
- Hygros/PadelScore: Apache-2.0 (LICENSE verified), 1 star, pushed 2026-11-26.
  "Padel scoring modes: Classic Advantage, Golden Point and Star Point"; "One set, best of
  three, short sets, normal sets, set tie-breaks and match tie-breaks"; "Deuce and
  Advantage court indicators, service rotation and the 1-2-2 tie-break service sequence";
  a `logic/` folder with the "Scoring engine and serve calculator"; Gradle Android build
  with unit tests (`testDebugUnitTest`) — [README](https://github.com/Hygros/PadelScore).
  The source language (Kotlin or Java) was not confirmed.
- CourtHive/competition-factory (MIT, 35 stars, pushed 2026-12-06): a TypeScript library
  for TODS tournament documents (draws, match-ups) — [README](https://github.com/CourtHive/competition-factory).
  Whether it has a point-level score engine and its "matchUpFormat" codes were not
  verified (the docs site returned "Page not found").
- Other scorekeepers found (no license or tiny): themetalfleece/tennis-score (17 stars,
  no license found), kzxxm/watchOS-CourtSide (padel), michaelguo8/pickleball-score-keeper
  (4v4 rally scoring to 33), rtomas/padelScoreWatch (MIT), trystan2k/padelbuddy (MIT,
  Zepp OS), iporsut/statemachine (Go tennis state machine, 2014) —
  [GitHub search results](https://github.com/search?q=padel+score&type=repositories).
- Video projects that contain a score grammar: philippdubach/tennis-vision (MIT; OCR score
  with tennis grammar; "score-delta reconciler"), jpliem/padel_analyzer (FIP rules
  engine + match state machine, no license), XiaoTianFan/tennis-point-edit-review (MIT;
  rules-based score kept apart from the visual outcome, checked against the final score)
  — READMEs verified (links above).

### Inferences
- For the score decoder, the useful outside material is test cases and rule variants
  (padel Golden/Star Point, no-ad, match tie-break, pickleball side-out vs rally scoring),
  not code. PadelScore's rule list is a good checklist for BananaShot's existing score
  model.

### Gaps
- I did not check whether BananaShot's own score model already covers Star Point (a FIP
  rule introduced for professional padel; date and details not verified here).
- No Kotlin/JVM tennis scoring library with a permissive license was found.

## Sources

GitHub repositories (README and/or LICENSE read through raw.githubusercontent.com on 2026-12-06; stars and pushes from the GitHub search API):
- https://github.com/yo-WASSUP/Good-Tennis
- https://github.com/yo-WASSUP/Good-Pickleball
- https://github.com/EricXue92/RallyVision
- https://github.com/JustinSongXh/tennisvision
- https://github.com/rayzhao27/rallyvision
- https://github.com/zanyaziz/TennisHighlights
- https://github.com/bin-ar-y/ReallyRally
- https://github.com/AndyLongest/rallycut
- https://github.com/AohuaCheng/TennisClipper
- https://github.com/chufanchen/tennis-rally-editor
- https://github.com/XiaoTianFan/tennis-point-edit-review
- https://github.com/bobbyxiaobo/tenniscut
- https://github.com/layyyback/tennis-rally-cut (search result only)
- https://github.com/BillllX/tennis-highlights
- https://github.com/Vivixiao980/tennis-video-coach-report
- https://github.com/inteintegrity/rk3576-tennis-line-calling
- https://github.com/David-dsv/tennis-bounce-hit-benchmark
- https://github.com/lmrt0572/padel-analysis
- https://github.com/jpliem/padel_analyzer
- https://github.com/rondo-labs/Padex
- https://github.com/mschroeder2022/pbclipper
- https://github.com/clssmitty/PBLineCaller
- https://github.com/balabooooo/BadmintonStudio
- https://github.com/maomao19950101/badminton-video-cutter
- https://github.com/ychenfen/badminton-pipeline-repro
- https://github.com/ZSHYC/BadmintonTrackNet
- https://github.com/JWM0203/RallyLive
- https://github.com/FabianWeiss90/table-tennis-rally-cut and https://raw.githubusercontent.com/FabianWeiss90/table-tennis-rally-cut/HEAD/training/README.md
- https://github.com/WeiyePlayer/TTcut
- https://github.com/MikaDD-TW/ttcut
- https://github.com/EtwasJonas/TTLab
- https://github.com/loseboy001/rallytrack
- https://github.com/asigatchov/vball-net and https://github.com/asigatchov/vball-net-pytorch
- https://github.com/VladislavStavtsev/volleyball-rally-detection
- https://github.com/GYdevy/Volleylitics
- https://github.com/sailwadhwani/NanoHawkeye
- https://github.com/bouachalazhar/savat-audio-visual-spotting
- https://github.com/TrackNetV4/TrackNetV4
- https://github.com/gino6178/TrackNetV5
- https://github.com/AnInsomniacy/tracknet-series-pytorch
- https://github.com/Hygros/PadelScore
- https://github.com/CourtHive/competition-factory
- https://github.com/outprouded/pixellot (search result only)
- Prior items re-checked: https://github.com/iroblesrazzaq/RallyClip, https://github.com/philippdubach/tennis-vision, https://github.com/nttcom/WASB-SBDT, https://github.com/qaz812345/TrackNetV3, https://github.com/jasnwag/tennis_serve_dataset, https://github.com/vinod-polinati/pickleball-rally-detection, https://github.com/nakuldagade/RallyOS

Patents (Google Patents pages opened unless noted):
- Wingfield US11908190B2: https://patents.google.com/patent/US11908190B2/en
- Maiden AI US11615540B2: https://patents.google.com/patent/US11615540B2/en ; GB2621269B record: https://bvbvf1.bib-bvb.de/vufind/PrimoRecord/cdi_epo_espacenet_GB2621269B/Details (search result)
- SwingVision/Mangolytics US11893808B2: https://patents.google.com/patent/US11893808B2/en
- Infinity Cube US10467478B2: https://patents.google.com/patent/US10467478B2/en ; US12340533B2 (gazette, snippet): https://patentsgazette.uspto.gov/week25/OG/html/1535-4/US12340533-20250624.html
- Gentil US10143907B2: https://patents.google.com/patent/US10143907B2/en
- Baseline Vision US11842572B2: https://patents.google.com/patent/US11842572B2/en
- Mas-Tech WO2016157152A1: https://patents.google.com/patent/WO2016157152A1/en
- Zepp US10751601B2: https://patents.google.com/patent/US10751601B2/en
- Sony US12086994B2: https://patents.google.com/patent/US12086994B2/en
- Toca Football US11710316B2 (multi-camera; low relevance): https://patents.google.com/patent/US11710316B2/en
- IBM US10595101B2 (snippet): https://patents.google.com/patent/US10595101B2/en
- Proposal Pickleball US12046015B2 (snippet): https://patents.google.com/patent/US12046015
- US20110312450A1 (snippet): https://patents.google.com/patent/US20110312450 ; US5908361A (snippet): https://patents.google.com/patent/US5908361
- US 6,024,658 (snippet): https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/6024658
- Infinity Cube v. Mangolytics: https://www.eyes3.com/articles/press/infinity-cube-files-patent-infringement-lawsuit-against-mangolytics-inc-and-retired-professional-tennis-star-james-blake ; https://www.patsnap.com/resources/blog/litigation/infinity-cube-v-mangolytics-patent-dismissal-mobile-feedback-via-video-patsnap/ (snippet)
- Wingfield ITF report (snippet): https://www.itftennis.com/media/6223/wingfield-pat-approval-report-pat-19-019.pdf
- PlaySight ITF report (snippet): https://m.itftennis.com/media/6220/pat-13-003-pat-approval-report-playsight-rev-0.pdf
- Hawk-Eye (snippet): https://wikipedia.com/wiki/Hawk_Eye

Research pointers (search results; datasets belong to note 07):
- RacketVision: https://arxiv.org/pdf/2511.17045v3
- MSAGSM / TTA: https://arxiv.org/html/2507.07381v1
- UMEG-Net: https://arxiv.org/pdf/2511.14186v1
- PB Vision article (snippet): https://pickleballunion.com/pb-vision-pickleball-ai/
