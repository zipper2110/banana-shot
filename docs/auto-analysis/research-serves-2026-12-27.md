# Online research: serve search, false serves, faults, player choice, speed (2026-12-27)

Scope: reading only. No code was run and no model was tested. All numbers from papers are the numbers of their authors, on
their own video. Each guess has the mark (guess).

Problems: (a) false serves between points, (b) first-serve faults that look like points, (c) the small far player and the
wrong person, (d) the slow search, (e) an unusual serve or ritual, (f) doubles.

## Short answer

- No ready serve detector was found that has a usable licence and a published result on amateur tennis.
- The best reuse is a small temporal model on the poses that we already have. It checks each find of the rule. It does not
  replace the rule.
- The evidence for "a model is better than a rule" is mixed. On tennis strokes, one paper reports F1 0.861 for a small GRU
  and 0.857 for a good rule.
- No pose model can remove first-serve faults, because a fault is a real serve. In the full run of Yana, 3 of the 9 false
  suggestions were real serves ([full-match-2026-12-26.md](full-match-2026-12-26.md)).

## Best finds, in the order of value for us

| # | What | Problem | Evidence (their numbers and video) | Licence | Size, speed | Work (guess) |
|---|---|---|---|---|---|---|
| 1 | **Pose TCN of Einfalt and Lienhart** ([2004.09776](https://ar5iv.labs.arxiv.org/html/2004.09776)): small 1D convolutions on 29 pose steps | a, e | Long and triple jump at 200 fps: 117 recordings (about 2,167 step events) for training and validation; F1 96.7 at ±1 frame. Tracking cut false detections on empty frames from 6.2 % to 2.1 % | No code found. We write it ourselves | 3 blocks, 180 channels. Speed not given; small next to the pose model (guess) | 2 to 4 days |
| 2 | **US Open serve poses** ([repository](https://github.com/jasnwag/tennis_serve_dataset)): 5,966 serves, 109 players, 3D, 17 joints | a, e, c | Professional serves from broadcast video. No non-serves. No precision or recall found | **CC BY 4.0** (LICENSE file read). The rights to the source video are a separate question | Pose arrays only | 1 to 2 days to project to 2D for our camera views |
| 3 | **PoseC3D, "X3D-shallow"** ([paper](https://ar5iv.labs.arxiv.org/html/2104.13586), [code](https://github.com/kennymckormick/pyskl)): a CNN on joint heatmaps | a, c | FineGYM: with one limb joint missing in each frame, PoseC3D (SlowOnly) loses under 1 point; a graph model (MS-G3D) loses 14. This fits a noisy far player | Code **Apache-2.0** (LICENSE read). The weights come from NTU, FineGYM or Kinetics; those terms were not checked. Train from zero | 0.24 M parameters, 0.6 GFLOPs | 3 to 5 days, after #1 |
| 4 | **Player choice by clusters in the same video** ([2002.08097](https://ar5iv.labs.arxiv.org/html/2002.08097)): collect person crops from 100 frames, find the 2 player clusters by appearance, lower the score of all others | c, f | Table tennis, 72 videos of about 1 h, free camera angles. Average precision of the players 0.86 to 0.92. Rally F1 0.75 to 0.88 (the abstract says 0.79 to 0.89) | No code found. The idea is easy to rebuild | Needs an appearance model. DINOv2 can do it (guess) | 2 to 3 days |
| 5 | **Follow the box, detect rarely** ([RTMPose tools](https://github.com/open-mmlab/mmpose/tree/main/projects/rtmpose)): a detector each 5th frame, boxes linked by overlap | d | RTMDet-nano + RTMPose-m: 26.6 ms a frame on an i7-11700. COCO, not small players | Code **Apache-2.0** (LICENSE read). The RTMPose weights use AI Challenger data; those terms are still open in our notes. Use the method with our HRNet | See left | 1 to 2 days |
| 6 | **A smaller detector on a court crop** ([YOLOX](https://github.com/Megvii-BaseDetection/YOLOX)) | d | COCO mAP: Tiny 32.8, S 40.5, M 46.9 (ours) | **Apache-2.0** (LICENSE read); same family as our model | Tiny 6.5, S 26.8, M 73.8 GFLOPs | 1 day for a test |

Notes:

- **#1 and #3, data.** With 100 training clips on broadcast tennis, pose graph models had F1 6.4 to 12.5 and picture models
  1.0 to 3.9 ([UMEG-Net](https://arxiv.org/html/2511.14186v1)). So pose needs less data, but 100 clips are not enough for
  fine events. "Serve or not" is an easier question (guess).
- **#1, use.** Positives: the 170 marked serves, their mirror pictures, and views from #2. Negatives: the false finds and
  other raised arms. Leave one match out. Normalise over the full sequence: normalisation for each window lost up to 1.5
  points in the paper.
- **#5, our own evidence is stronger.** E363: with followed boxes the far body is seen in 98 % of the pictures, against 75 to
  83 % with the 1 fps detector. The speed breakdown of 2026-12-21 (CPU) gives 51 % of the time to the detector, and a possible
  gain of 7 to 10 min for each hour of video. Known risk: Yana #28, where the box stayed on an empty place.
- **#6, limit.** A far player of 80 to 110 px becomes 17 to 24 px when a full 1080p picture goes to 416 px. Thus a small
  model needs a crop.

## Answers to the questions

1. **Serves from pose.**
   - [2606.15992](https://arxiv.org/html/2606.15992): all tennis strokes, 206 events, 30 fps, mostly behind the baseline. The
     rule has precision 82 % and recall 90 %. The GRU is the same within 1 point.
   - Badminton serve start: about 95 % accuracy with a BiLSTM
     ([Monash record](https://research.monash.edu/en/publications/a-comparative-analysis-of-deep-learning-models-and-gradient-compu/);
     abstract only, the input type is not clear).
   - [EventNet](https://arxiv.org/html/2610.08286), table tennis hits: a transformer beats a TCN by 22 to 32 points on a new
     type of video. View changes in the training raised F1 from 61.0 to 70.5.
2. **Points and dead time.** No open data set was found with amateur point starts and ends, or with serve faults, that permits
   commercial use. This agrees with the scan of December ([research/scan-2026-12](research/scan-2026-12/report.md)).
3. **Active players.** Others use the court area, the half of the court, or appearance clusters. A
   [doubles badminton paper](https://arxiv.org/html/2508.13507v1) uses a court area and a predicted position (200 px radius).
   It still swaps players after occlusion.
4. **Cheap search.** See #5, #6 and Inspiration 1. No benchmark was found for small persons with a detector at each Nth frame.
5. **Faults.** No published method was found for amateur video with sound or ball. Others read a scoreboard, or see a serve
   with no net crossing. Our time and side rule is not behind the published work.
6. **Commercial apps (public facts).**
   - [Wingfield](https://help.wingfield.io/en/match-mode): the help page says that overhead balls between points can count as
     serves. Players must warm up before the start and press a button at each side change.
   - SwingVision: the user enters the final score, and the app then finds the points
     ([interview](https://www.buzzsprout.com/1045900/13802829/transcript)). Its old help centre is closed. Nothing was found
     about its fault method.
   - [Rallytics](https://rallytics-app-landing.pages.dev/): it uses a low-resolution copy. No method is given (search result
     only).
   - Baseline Vision: not searched again; see [products-and-open-source.md](research/products-and-open-source.md).

## Ideas that need no code of others

- Two limits for each find: sure yes, sure no, and a costly check only between them.
- Use the player's own sure serves in the same match as templates for the doubtful finds.
- Detect again at once when the pose score falls (already in our plan). Do not wait for the next interval.
- Ask for the final score, or show doubtful finds with a lower rank. Do not delete them.

## Inspiration (ideas, not proven for us)

1. **A small model for one video** ([NoScope](https://ar5iv.labs.arxiv.org/html/1703.02529), fixed cameras). The large model
   labels a part of the video, and a very small model learns from it. For us: YOLOX and HRNet label the clips; a tiny model
   then looks at the gaps.
2. **"Find more like these five"** ([animal sounds, DCASE](https://ar5iv.labs.arxiv.org/html/2306.09223)). The system gets 5
   examples from a recording and finds the rest; the best F-score is about 64 %. For us: 5 sure serves of each player become
   the query. This can help with an unusual serve (e).
3. **Two-stage wake word** ([2310.11379](https://arxiv.org/abs/2310.11379)). A cheap stage triggers easily, and a second model
   checks. Each stage has its own limit. For us: a low arm limit first, then model #1.
4. **Repeated false alarms**
   ([wildlife cameras](https://github.com/agentmorris/MegaDetector/blob/main/megadetector/postprocessing/repeat_detection_elimination/README.md)).
   The same box at the same place many times is probably a branch. For us: a person who sits at one place for minutes is a
   spectator. One "no" of the user can remove all similar finds.
5. **Turned skeletons** ([taekwondo](https://www.mdpi.com/1424-8220/23/19/8049)). Training on 36 computed views in place of 2
   raised the accuracy on real frontal and side video from 58 % to 87 %. For us: serves from #2, seen from low, high and side
   cameras.
6. **Several weak body signs** ([baseball patent US11798318](https://patents.google.com/patent/US11798318B2/en), listed as
   active until 2041). It combines redundant leg signs to find a pitch. For us: still feet, then toss arm, then hit arm, with
   the receiver still. Ask a lawyer before we copy its claims.
7. **Pattern search in long signals** ([STUMPY](https://github.com/stumpy-dev/stumpy), BSD-3 according to the search result).
   It finds repeated shapes with no training. For us: search the wrist curve of a match for its most repeated movement.
8. **Learning during the run** ([SpoTTA](https://arxiv.org/html/2612.07256), football). The model adapts on its own sure
   finds: +4 points when it keeps learning across videos, +0.9 when it starts new for each. Some videos became worse. For us:
   adapt only a limit or a template, not the network.

## Looks good, but is not usable

| What | Reason |
|---|---|
| [EventNet](https://github.com/MLCVLab/EventNet) | GPL-3.0. The repository holds only a README and a licence. It finds hits, not serves |
| [UMEG-Net](https://github.com/LZYAndy/UMEG-Net), [badminton_double_analysis](https://github.com/100-heon/badminton_double_analysis), [NoScope](https://github.com/stanford-futuredata/noscope) | GitHub lists no licence |
| [tennisvision](https://github.com/JustinSongXh/tennisvision): a GRU for serves, plus filters for net distance and sidelines | No licence file at the root, no numbers |
| [RallyClip](https://github.com/iroblesrazzaq/RallyClip) | AGPL-3.0. News: it now uses a temporal pose convnet |
| [RTMO-s](https://arxiv.org/html/2312.07526v2) | 9.9 M parameters, 49 ms on a CPU. It reads the full picture at 640 px, so our far player is too small (guess) |
| [MoveNet](https://blog.tensorflow.org/2021/05/next-generation-pose-detection-with-movenet-and-tensorflowjs.html) | Made for one person, and it needs a crop. Apache-2.0 only according to third-party pages |
| Codec motion vectors ([2602.00153](https://arxiv.org/html/2602.00153v1)) | 3.7 times more video streams, but tested only on MPEG-4 Part 2. No code, no test on small persons |

## Proposal for the first test (not decided)

Use #1 on the saved 10/s poses, as a check after the current rule. Leave one match out. Compare the serves seen and the false
finds with the two-arm rule of today. Count real first-serve faults apart. Work: 2 to 4 days (guess).

## What I read, and the limits

- All web pages were read through a tool that extracts answers. They were not read word for word. Check a number at the source
  before a decision depends on it.
- Main text covered: 2004.09776, 2002.08097, 2104.13586, 2606.15992, 2610.08286, 2612.07256, 1703.02529, 2306.09223,
  2508.13507, 2602.00153, the taekwondo paper. Almost all: 2511.14186.
- Abstract or search result only: the badminton serve start (site blocked), 2310.11379, STUMPY, Rallytics.
- Not opened (blocked or not readable): the padel hit paper (CVPRW 2024) and the paper of the US Open serve data (PDF; the
  scan of December has it).
- Not found: cricket; golf or volleyball serve search in long amateur video; a net-fault sound method.
- A licence is "read" only where the table says so. The terms of training data and of source video were not cleared.
