# Scan 2026-12: new building blocks, corrections, and next experiments

Date: 2026-12-06. This report is an UPDATE to the lab journal
[../../README.md](../../README.md) and to the three research reports of
2026-11-16:
[../ball-court-tracking.md](../ball-court-tracking.md),
[../rally-events-strokes.md](../rally-events-strokes.md),
[../products-and-open-source.md](../products-and-open-source.md).
It gives only what is new, what changed, and what is now corrected. It does
not repeat the old content.

## 0. Header

### 0.1 Question

Which reference codebases, fresh building blocks, papers and approaches
(also from adjacent domains), and datasets (also creative data sources) can
give the BananaShot auto-analysis lab a real boost? The targets are rally
detection, first-serve fault detection, rally winner and automatic score, and
shot analysis (hits, bounces, stroke type, ball speed, landing point). The
input is amateur racket-sport video from one fixed phone camera. The
processing is local, on the desktop.

### 0.2 Method

Eight web researchers worked in parallel on 2026-12-06. Each wrote one notes
file. One writer (this report) read all notes and the earlier reports. No
experiment ran in this scan. The only own computation is a score-decoder
simulation on synthetic matches (folder [notes/06-sim/](notes/06-sim/)).

| Notes file | Topic |
|---|---|
| [01-codebases-patents.md](notes/01-codebases-patents.md) | Open-source projects 2025-2026, patents, score engines |
| [02-vision-building-blocks.md](notes/02-vision-building-blocks.md) | Ball trackers, court calibration, detectors, trackers, pose, segmentation |
| [03-foundation-audio-runtime.md](notes/03-foundation-audio-runtime.md) | Image, video and audio encoders, small VLMs, runtimes, decode |
| [04-papers-events-weak-labels.md](notes/04-papers-events-weak-labels.md) | Event spotting, segmentation, weak labels, domain shift, active learning |
| [05-audio-physics-geometry.md](notes/05-audio-physics-geometry.md) | Hit sounds, A/V delay, monocular 3D, spin, rolling shutter, calibration |
| [06-score-winner-fault.md](notes/06-score-winner-fault.md) | Score decoding, winner, faults; own simulation in `06-sim/` |
| [07-public-datasets.md](notes/07-public-datasets.md) | Public datasets and their licences |
| [08-creative-data-leverage.md](notes/08-creative-data-leverage.md) | Synthetic data, spoken score, users as data source, labelling cost |

The research log is [log.md](log.md).

### 0.3 Evidence labels

Each claim carries one label. The labels come from the notes.

- **[V]** verified: a researcher opened the primary source (paper, README,
  LICENSE file, model card, patent page) and read the fact there.
- **[NV]** not verified: the fact comes from a search snippet, a secondary
  page, or memory. Open the source before a decision depends on it.
- **[A]** analysis: own calculation, own simulation, or own idea. No external
  source.

Licence verdicts use the journal rule (README section 7: MIT, Apache-2.0 or
BSD for code and weights):

- **Ship candidate**: code and weights permissive, or our own weights.
- **Try in lab**: permissive or our own work, but not yet tested on our data.
- **Ideas only**: the licence (GPL, AGPL, non-commercial, custom, none)
  blocks code or weights. Copy the method, not the files.

Nothing in this report is legal advice.

## 1. Summary: the 15 most valuable findings

1. **The next server does not show the point or game winner in tennis.** The
   server changes after every game, whoever wins. The next server shows only
   the game end. An earlier report says otherwise (section 2). [A, rule
   knowledge] ([06](notes/06-score-winner-fault.md))
2. **The final score alone does not give a correct running score.** In the
   simulation (synthetic matches, 70 % winner classifier, server and gap
   evidence), the final score lifts "games and sets right after each point"
   from 30 % to 70 %. The full score with 15/30/40 is right after only 49 %
   of the points. [A] ([06](notes/06-score-winner-fault.md))
3. **Five "what was the score here?" questions beat 20 point-winner
   questions.** Simulation: 5 checkpoint questions give 93 % games-sets right
   and 71 % full score right. 20 point-winner questions give 80 % and 64 %.
   [A] ([06](notes/06-score-winner-fault.md))
4. **Spoken score calls are a possible free winner signal.** Tennis "The
   Code" and pickleball rules ask the server to call the score. In the
   simulation, calls heard before 20 % of points lift full-score-right from
   45 % to 57 %. Nobody has measured how often amateurs call the score
   audibly in our videos. [NV rules; A simulation]
   ([06](notes/06-score-winner-fault.md), [08](notes/08-creative-data-leverage.md))
5. **A new public benchmark covers our camera type.** "Can Event Detectors
   Leave the Broadcast Camera?" (October 2026) has 345 hit and bounce labels
   on 8 clips, with amateur phone views at 60 fps. Broadcast-trained E2E-Spot
   gets bounce F1 0.130 on phone views. A rule layer on ball track and pose
   (RallyArb) gets bounce F1 above 0.8 on 3 phone or court-level clips. [V]
   ([04](notes/04-papers-events-weak-labels.md), [07](notes/07-public-datasets.md))
6. **About 300 own event labels make a small spotter work.** In the same
   paper, E2E-Spot fine-tuned on about 300 events reaches test hit F1 0.941
   and timing error about 0.01 to 0.02 s. [V] ([04](notes/04-papers-events-weak-labels.md))
7. **A median-background input channel is a cheap ball-tracker gain.**
   RacketVision (AAAI 2026) reports TrackNetV3 tennis recall 0.725 without
   and 0.830 with the median background, and a position error of 7.95 px
   against 3.07 px. Our camera is fixed, so the median frame is free. [V]
   ([02](notes/02-vision-building-blocks.md))
8. **Sound travel time tells near hits from far hits.** A near-baseline hit
   reaches the phone after 16 to 27 ms. A far-baseline hit needs 84 to 96 ms.
   The difference is about 68 ms, or 4 frames at 60 fps. Bounces on our court
   can calibrate the unknown audio-video offset. [A]
   ([05](notes/05-audio-physics-geometry.md))
9. **Ball-track kinks can label the audio hit classifier for free.** Long,
   well-fitted flights give hit and bounce times. The audio onset next to each
   kink gets that label. The table tennis recipe (15 ms mel patch, small CNN)
   gives onset error 0.1 to 0.2 ms and surface F1 0.97. [V recipe; A idea]
   ([05](notes/05-audio-physics-geometry.md))
10. **Duration-aware decoding and a masked "fault zone" loss target our two
    main rally errors.** An HSMM with idle, serve-attempt and rally states can
    keep weak short points and isolate faults. A masked loss stops the GRU
    from learning to hide faults (E3b). [NV source; A transfer]
    ([04](notes/04-papers-events-weak-labels.md), [01](notes/01-codebases-patents.md))
11. **Two patents read on planned features.** Wingfield US11908190B2 covers
    score correction by "backward scoring" over possible scores (close to
    E14). Maiden AI US11615540B2 covers 3D ball tracks from one camera with a
    physics model (close to E17). Both are active until about 2041 and 2042.
    [V] ([01](notes/01-codebases-patents.md))
12. **Physics-only synthetic data trains 3D uplift that works on real
    video.** Table tennis papers train only on simulated flights and reach
    spin accuracy 89.5 to 97.1 %. "Where Is The Ball" gets a real-broadcast
    tennis landing error of 0.63 m. [V] ([05](notes/05-audio-physics-geometry.md),
    [08](notes/08-creative-data-leverage.md))
13. **A rendered ball composited into our own dead time gives exact ball
    labels.** About 70 % of each match is dead time with real light and
    players. The camera matrix is known (E17a). No paper reports this method
    for tennis, so we must measure the gain. [A]
    ([08](notes/08-creative-data-leverage.md))
14. **New permissive encoders to test.** Meta Perception Encoder small
    variants (about 10 M and 20 M parameters, Apache-2.0) and CED-Tiny audio
    (5.5 M parameters, 64 mel bands, ONNX path) fit our 1 fps and audio
    paths. [V] ([03](notes/03-foundation-audio-runtime.md))
15. **Licence changes and traps.** DEIMv2 changed to a non-commercial licence
    on 2026-08-24. Several 2026 "Apache" or "MIT" repositories ship
    Ultralytics-trained weights. PANNs and ATST-SED weights are CC BY 4.0.
    [V] ([02](notes/02-vision-building-blocks.md), [03](notes/03-foundation-audio-runtime.md),
    [01](notes/01-codebases-patents.md))

## 2. Corrections and updates to the earlier reports and the journal

### 2.1 Corrections and status changes

| # | Earlier statement (where) | New status | Label, notes | What to do |
|---|---|---|---|---|
| C1 | "Per game, the winner of the game is shown by the next server (the old receiver serves)" ([rally-events-strokes.md](../rally-events-strokes.md) 8.3 item 3). Section 8.4, first bullet, has the same error ("game-level winner only at game end") | Wrong for tennis, padel, beach tennis. The server changes every game, whoever wins. The next server shows the game END, not the game winner. "Winner serves next" is true only in badminton, pickleball side-out, volleyball, squash. Table tennis: the serve changes every 2 points, so it shows nothing about the winner. Journal H24 states this correctly | [A] rule knowledge, [06](notes/06-score-winner-fault.md) | A correction note is now under 8.3 item 3. Use the game end, not the game winner, in E14 |
| C2 | "TrackNetV4 has no official code (not found)" ([ball-court-tracking.md](../ball-court-tracking.md) summary item 3 and table) | Official TensorFlow code of the ICASSP 2025 paper exists, MIT licence ([repo](https://github.com/TrackNetV4/TrackNetV4)). Weight status is disputed (see 2.3) | [V] [01](notes/01-codebases-patents.md), [02](notes/02-vision-building-blocks.md) | Ideas only until weights are clear. Gains are 0.2 to 1.5 F1 points on broadcast data |
| C3 | "WASB beat TrackNetV3 on tennis in RacketVision (precision 0.937, recall 0.803 versus 0.904, 0.725)" ([rally-events-strokes.md](../rally-events-strokes.md) 3.4) | Note 02 reads the 0.937 / 0.803 row as WASB WITH the median-background input (BM). The 0.904 / 0.725 row is TrackNetV3 WITHOUT it. With BM, TrackNetV3 gets 0.941 / 0.830. The old comparison mixes two input types | [V] [02](notes/02-vision-building-blocks.md) | Check the table in [arXiv 2511.17045v3](https://arxiv.org/html/2511.17045v3). The main lesson changes: the input channel matters more than the network |
| C4 | Open question 11: "tennis weights for E2E-Spot not confirmed" ([rally-events-strokes.md](../rally-events-strokes.md) 10) | Tennis weights exist (RegNetY-008). On phone and court-level clips they give bounce F1 0.130 and hit F1 0.154. T-DEED gives 0.000 | [V] [04](notes/04-papers-events-weak-labels.md) | Do not use broadcast weights as is. Retrain on own labels if a video spotter is needed |
| C5 | BlurBall: "code license not found" ([ball-court-tracking.md](../ball-court-tracking.md) table) | Code is public, MIT (a fork of WASB-SBDT). Weights are on a university Nextcloud with no licence text | [V] [02](notes/02-vision-building-blocks.md) | Code: try in lab. Weights: ask the authors before use |
| C6 | RacketVision: "not read" ([ball-court-tracking.md](../ball-court-tracking.md) datasets) | Read. 435,179 frames, 3 sports, tennis 150,399 frames. HF dataset card says MIT, but the source is "942 top-level professional game broadcasts on YouTube". HF model repo has no model card | [V] [02](notes/02-vision-building-blocks.md), [07](notes/07-public-datasets.md) | Lab pre-training only. Shipping needs a data-rights decision |
| C7 | PANNs weights: "license not stated" ([rally-events-strokes.md](../rally-events-strokes.md) 6.2) | Zenodo record says CC BY 4.0 | [V] [03](notes/03-foundation-audio-runtime.md) | Not in the permissive list. The user decides (2.2) |
| C8 | BEATs: "could not read the license" ([rally-events-strokes.md](../rally-events-strokes.md) 6.2) | The unilm repository LICENSE is MIT. The BEATs README states no separate licence for the checkpoints | [V] [03](notes/03-foundation-audio-runtime.md) | Code clear; checkpoint licence still open |
| C9 | DINOv2 ViT-S: "Apache-2.0 (not verified here)" ([rally-events-strokes.md](../rally-events-strokes.md) 7.1) | Verified Apache-2.0 on Hugging Face, also the "with registers" variant | [V] [03](notes/03-foundation-audio-runtime.md) | E2 and E6b features stay clean |
| C10 | TrackNetV3: "MIT per mirrors (not verified on the original repo)" ([rally-events-strokes.md](../rally-events-strokes.md) 3.4) | GitHub licence key still "other". A derived repository's LICENSE reads "MIT License Copyright (c) 2024 qaz812345". Strong evidence for MIT | [V] [01](notes/01-codebases-patents.md) | Read the original LICENSE file to close the question |
| C11 | Where Is The Ball: "no numbers on the abstract page" ([ball-court-tracking.md](../ball-court-tracking.md) 6) | Numbers read: real broadcast tennis landing error 0.63 m against 3.58 m (SynthNet), landing accuracy 87.21 % against 53.35 %. Code is still "will be released" (open question 11 stays open) | [V] [05](notes/05-audio-physics-geometry.md) | Use as the reference number for E17 and E30 |
| C12 | Amazon A/V sync paper: "not opened" | Read. Audio hit detector on tennis broadcast: precision 90.2 %, recall 72.8 %. Sync check window: a visual hit from 240 ms before to 80 ms after an audio hit | [V] [05](notes/05-audio-physics-geometry.md) | Baseline for the audio hit classifier (E28) |
| C13 | Padel CVPRW 2024 audio hit detection: number not read | Average F1 92 % | [NV] [04](notes/04-papers-events-weak-labels.md), [05](notes/05-audio-physics-geometry.md) | Open the paper before a decision depends on it |
| C14 | TensorRT-RTX: "C/C++ and Python only"; Windows ML has no Java ([products-and-open-source.md](../products-and-open-source.md) 4) | ONNX Runtime Java now has the EP-device API (`getEpDevices`, `registerExecutionProviderLibrary`, `addExecutionProvider(List<OrtEpDevice>, Map)`). ORT 1.32.0 (2026-11-13) removed the in-tree TensorRT-RTX provider in favour of a standalone plugin. Windows ML still has no Java API | [V] [03](notes/03-foundation-audio-runtime.md) | Test plugin loading from Java in E18 |
| C15 | Tennis Player Actions pose dataset: licence open | CC BY 4.0, 2,000 images, 4 classes | [V] [07](notes/07-public-datasets.md) | Usable with attribution, if the user accepts CC BY (2.2) |
| C16 | MMPose as the pose source ([products-and-open-source.md](../products-and-open-source.md)) | MMPose has had no release since 2024-07-12. rtmlib (Apache-2.0) is still updated (0.0.16, 2026-08-04) | [V] [02](notes/02-vision-building-blocks.md) | Use rtmlib. Note the maintenance risk |

### 2.2 Updates to the journal ([../../README.md](../../README.md))

- **E14 design.** The plan says "a Viterbi search over legal score
  sequences". Note 06 proposes an exact forward-backward plus Viterbi over the
  app's own `ScoringEngine` states (about 5,900 states for best of 3). The
  final score becomes a mask on set-end transitions. Forward-backward gives
  per-point confidence for a review list. [A] (see E21)
- **Score tier decision (2026-12-06).** The journal says the score is fully
  automatic, with an optional final score from the user. The simulation says
  that this gives a correct full score after only about half of the points
  at a 70 % classifier. A short review step (3 to 5 checkpoint questions)
  changes this much more. The user decides. [A]
- **Lab licence rule.** Several notes propose a "lab teacher only" use for
  models under custom licences (SAM License, CC BY 4.0 weights). The journal
  decision of 2026-11-16 says "only permissive licences, also in the lab".
  These two do not agree. The user decides.
- **H24 is correct.** H24 says that the next serve tells the game end. The
  error is only in the old research report (C1).
- **Ground truth for faults.** E3b found that the GRU learns to hide faults.
  Note 04 gives a direct method for this (masked loss, E22).

### 2.3 Conflicts between the notes

The notes disagree on these points. This report does not resolve them. Check
the named source.

| Topic | What the notes say | What to check |
|---|---|---|
| TrackNetV4 weights | 01: "tennis datasets and pretrained checkpoints", "checkpoints in docs/RESULT.md". 02: RESULT.md has "[Download](#)" placeholders, no real links | Open [RESULT.md](https://raw.githubusercontent.com/TrackNetV4/TrackNetV4/HEAD/docs/RESULT.md) and follow each link |
| Licence of the tennis-bounce-hit-benchmark (arXiv 2610.38042) | 02, 05, 07: README says data CC BY 4.0 and code MIT. 01 and 02: no LICENSE file at the root; GitHub key "other"; README names `LICENSE-CODE` and `LICENSE-DATA`. 08 (abstract page only): "no dataset licence stated" | Read `LICENSE-CODE` and `LICENSE-DATA` in the [repository](https://github.com/David-dsv/tennis-bounce-hit-benchmark) |
| Fine-tuned E2E-Spot on that benchmark | 04: test bounce F1 0.846, hit F1 0.941. 02 and 05: "about 0.8 on two clips, about 0.2 on the grazing angle" | Probably different subsets (pooled test against per clip). Read the result tables of [arXiv 2610.38042](https://arxiv.org/html/2610.38042) |
| Benchmark reference numbers | 01 and 05: test split pooled bounce F1 0.621, hit F1 0.459 (01 describes the system as fine-tuned YOLO ball + Kalman + YOLOv8-pose). 04: RallyArb on phone and court-level clips: bounce 0.831, hit 0.594 | Different splits. Use the split definition of the paper when we compare |
| CED weights | 03: Hugging Face `mispeech/ced-*` tagged Apache-2.0; Zenodo record 8275347 tagged CC BY 4.0 | Ask the authors which licence applies. Use the HF copy in the meantime |
| PadelTracker100 footage rights | 07: the authors state that WPT owns the original data. 08: no statement about the footage rights (Zenodo v1 page) | Read the paper text ([PMC12926558](https://pmc.ncbi.nlm.nih.gov/articles/PMC12926558/)) |
| Match Charting Project size | 08: README says "over 5,000 matches"; blog posts say 10,000 and 17,000 | Not important for the lab |
| TT4D synthetic size | 07: "3 million points" and "33M full points" in the same paper | Not important now |

## 3. Findings by area

### 3.1 (a) Rally detection

**What is new.** About 30 small 2026 projects cut rallies from one fixed
amateur camera. Badminton and table tennis tools lead. The strongest common
design: hits (from audio or swing) are the backbone of the boundaries, and
audio is gated by a reliability measure in multi-court halls. [V] ([01](notes/01-codebases-patents.md))

Key facts:

- **BadmintonStudio** (MIT, [repo](https://github.com/balabooooo/BadmintonStudio)):
  an audio reliability gate. Real play has hit coverage 0.25 to 0.55 for each
  2 s bin; above 0.86 counts as noise. Above 3.2 hits per second counts as
  noise. Ends anchor to hits: end = last hit + 0.9 s, start = first hit − 1.2
  s. Inside a rally the hit gap is short (p80 1.19 s, p99 3.25 s). Between
  rallies nobody hits for 4 s or more. A shuttle signal raised rally F1 from
  0.781 to 0.800. Per-venue weight tuning did not generalise in
  leave-one-clip-out tests. [V]
- **table-tennis-rally-cut** (PolyForm Noncommercial, [repo](https://github.com/FabianWeiss90/table-tennis-rally-cut)):
  DINOv2 ViT-B/14 at 10 fps, MS-TCN, temperature scaling, and a two-state
  Viterbi decoder with mean rally and pause durations. Labels come from the
  user's own pre-cut highlight videos (the same idea as our `edl.json`). [V]
- **Volleyball post-processing ablation** (no licence): F1 0.51 with length
  and merge rules, 0.89 with tuned end offset (−1 s) and minimum length (3 s);
  0.85 with parameters tuned on the first half only. Serve side from the
  first track point: 35 of 35. [V] ([01](notes/01-codebases-patents.md))
- **ReallyRally** (no licence): "harder to start a rally than to continue
  one": 2 strokes within 7 s start a rally; an active rally tolerates an 11 s
  gap. [V]
- **HSMM duration decoding** from heart-sound segmentation: F1 86 % to 96 %
  with explicit state durations (Springer et al. 2016). [NV] ([04](notes/04-papers-events-weak-labels.md))
- **Domain shift tools from audio** (DCASE): Freq-MixStyle plus device or room
  impulse responses give the best unseen-device results [NV]; DCASE 2025
  systems still use both, and distil 4 teachers into a 61K-parameter student
  [V] ([arXiv 2507.19557](https://arxiv.org/html/2507.19557v1)). Test-time
  adaptation (TENT) made one noisy audio test set worse [NV].
- **User corrections as labels.** Live Interactive Training updates a
  35K-parameter LoRA after each correction (about 0.5 s) and cuts corrections
  by 18 to 34 % (simulated) and 42 % (6-person study) on video segmentation
  [V] ([arXiv 2603.26929](https://arxiv.org/html/2603.26929v1)). B-ACT asks
  for labels only at predicted boundaries [V abstract].
- **Video LLM grounding is not a rally finder.** An 8B model drops from 56.0 %
  to 22.3 % mIoU with 16 frames [V]; padding a clip to 10 to 20 min drops
  mIoU from 0.572 to 0.247 and 0.183 [NV]. ([04](notes/04-papers-events-weak-labels.md))

| Option | Licence verdict | Use |
|---|---|---|
| Audio reliability gate + hit-anchored ends + hit-gap split (BadmintonStudio ideas) | Ship candidate (own code; source MIT) | E25 |
| Two-state or HSMM duration decoder on GRU posteriors | Ship candidate (own code) | E22 |
| Masked "fault zone" loss | Ship candidate (own code) | E22 |
| Per-match feature z-score, Freq-MixStyle, impulse-response augmentation | Ship candidate (own code) | E23 |
| Ensemble self-training on unmarked matches (m0913, m1113) | Ship candidate (own code) | E23 |
| On-device fine-tune of the GRU head from the user's first points | Ship candidate (own code) | E24 |
| Temperature scaling, venue-split validation (table-tennis-rally-cut) | Ideas only (code non-commercial); the methods are standard | E22, E23 |

### 3.2 (b) First-serve fault

**What is new.** No new tennis method for first-serve faults was found in
2024 to 2026. [V absence] The useful news is about structure and labels.
([06](notes/06-score-winner-fault.md))

- **Serve-side parity.** In tennis and padel, the serve side (deuce or ad) is
  the parity of the points in the current game. A first-serve fault repeats
  the same server on the same side. A new point must change the side.
  `sides.json` (S1) already holds the side for each marked point. [A]
- **Pickleball singles.** The server's side is the parity of the server's own
  score. There the side is direct winner evidence. [A]
- **Commercial pitfalls.** SwingVision fixed "serves that die at the net
  occasionally being scored 'in'" [V]. Wingfield warns that balls hit
  overhead between points count as serves [V] ([Wingfield help](https://help.wingfield.io/en/match-mode)).
- **Mas-Tech point taxonomy** (lapsed patent WO2016157152A1): invalid point
  (no legal server position, for example a ball passed back), valid point
  without outcome (fault, let), valid point with outcome. A "legal server
  position" gate rejects balls hit between points. [V] ([01](notes/01-codebases-patents.md))
- **Serve templates for free.** A 2026 serve study finds serves by DTW against
  about 200 labelled serves (no accuracy given) [V]. Our 1100 marked point
  starts hold about 1100 serves with no extra labels. [A] ([04](notes/04-papers-events-weak-labels.md))
- **Fault labels.** A masked loss plus a serve-attempt state (E22), a cloud
  VLM pass on our own video (E36), or a staged "fault day" with faults called
  aloud ([08](notes/08-creative-data-leverage.md)) can create the missing
  fault labels. [A]

| Option | Licence verdict | Use |
|---|---|---|
| Parity and same-server rule from `sides.json` and foot position | Ship candidate (own code) | E20 |
| "Attempt" variable in the score decoder (a fault keeps the score state) | Ship candidate (own code) | E21 |
| Serve-attempt HSMM state + masked loss | Ship candidate (own code) | E22 |
| DTW or 1-NN on pose windows, templates from marked starts | Ship candidate (own code; pose weights see 3.6) | E33 |
| Legal server position gate (Mas-Tech) | Ideas only (lapsed patent; attorney question) | E9 |

### 3.3 (c) Winner and score

**What is new.** No product or paper publishes an automatic-score accuracy
for amateur video. SwingVision and Wingfield both decode with hidden
alternatives and ask the user to confirm the final score. [V Wingfield help;
NV SwingVision help centre] ([06](notes/06-score-winner-fault.md)) Our
own simulation quantifies the value of each evidence type.

**Simulation facts (synthetic, not real data).** Exact forward-backward and
Viterbi over the full best-of-3 tennis grammar: 5,888 states (5,280 with
golden point), about 0.2 s for 150 points on one CPU core. Setup: 20
synthetic matches (mean 163 points), point win probability 0.5, perfect point
boundaries, independent errors, no player mistakes. Evidence: a calibrated
winner classifier with accuracy `acc`; the server seen in 60 % of points and
97 % right (from E12); a "long gap" seen after 70 % of game ends and after
10 % of other points; optional final set scores. [A] (`06-sim/main20.txt`)

| acc | Server + gaps | Final score | Per-point winner (posterior) | Games and sets right | Full score right |
|---|---|---|---|---|---|
| 0.6 | no | no | 0.617 | 0.095 | 0.028 |
| 0.6 | yes | yes | 0.641 | 0.585 | 0.375 |
| 0.7 | no | yes | 0.709 | 0.279 | 0.080 |
| 0.7 | yes | no | 0.711 | 0.296 | 0.205 |
| 0.7 | yes | yes | 0.726 | 0.697 | 0.493 |
| 0.8 | yes | yes | 0.819 | 0.789 | 0.613 |
| 0.9 | yes | yes | 0.913 | 0.923 | 0.813 |

Golden point at acc 0.9 with all evidence: games-sets 0.875, full 0.721.
(`golden20.txt`) [A]

Spoken score calls (12 synthetic matches, acc 0.7, server + gaps, call heard
before a share H of points, 90 % right after speech recognition): [A]
(`exp2_12matches.txt`)

| H | Final score | Games and sets right | Full score right |
|---|---|---|---|
| 0 | no | 0.204 | 0.119 |
| 0.2 | no | 0.427 | 0.346 |
| 0 | yes | 0.655 | 0.449 |
| 0.2 | yes | 0.691 | 0.569 |
| 0.5 | yes | 0.857 | 0.765 |

User questions (12 synthetic matches, acc 0.7, server + gaps + final score):
[A] (`exp2_12matches.txt`, `exp3_12matches.txt`)

| Question type | Count | Games and sets right | Full score right |
|---|---|---|---|
| None | 0 | 0.668 | 0.475 |
| Point winner, highest entropy | 20 | 0.800 | 0.636 |
| Score at a moment, highest game/set entropy | 3 | 0.860 | 0.649 |
| Score at a moment, evenly spaced | 5 | 0.909 | 0.664 |
| Score at a moment, highest game/set entropy | 5 | 0.928 | 0.708 |
| Score at a moment, highest game/set entropy | 10 | 0.997 | 0.771 |

What the simulation shows [A]:

- The grammar adds only 1 to 4 points of per-point winner accuracy. Its value
  is consistency: game ends, set ends, the final score.
- The final score helps only together with game-boundary evidence (server,
  gaps). Without it, games-sets right stays at 28 % (acc 0.7). Thus E12
  (server end) and gap features are as important as the winner classifier.
- With known game boundaries, about 0.62 bits of uncertainty remain per point
  (0.67 with golden point). Most of it is the ORDER of points inside a game.
  (`count.py`)
- Use posterior marginals for the confidence list. Use Viterbi for the
  displayed score line.
- Limits: synthetic matches, perfect boundaries, independent errors, small
  samples (differences of 2 to 3 points between strategies are noise). A
  tiebreak past 6-6 is folded in `hmm.py`, so the server is wrong after 7-7.
  Run the decoder again on the 7 real matches before any decision.

Other winner and score findings:

- **Spoken score.** USTA "The Code" asks the server to announce the score
  before each point [NV]. Pickleball rule 4.A.1 requires a score call before
  the serve in tournaments [NV]. Whisper (MIT; tiny model 39 M parameters,
  about 1 GB VRAM) [V] ([repo](https://github.com/openai/whisper)) or Vosk
  with a phrase grammar [NV] can run locally. A call gives the BELIEVED score,
  which matches our ground truth with overrides. ([06](notes/06-score-winner-fault.md), [08](notes/08-creative-data-leverage.md))
- **Player mistakes as edit transitions.** 4 of 7 marked matches have manual
  score fixes (S1). Note 06 proposes rare jump transitions with a penalty, as
  insertion and deletion penalties in speech decoders. [A]
- **Calibration first.** Fit temperature or isotonic scaling
  leave-one-match-out before decoding. [NV method reference] ([06](notes/06-score-winner-fault.md))
- **Badminton winner with side channel.** A 2025 JAIST thesis reaches 88.75 %
  binary winner accuracy with audio, pose and the non-rally segments [V
  abstract]. The next server in badminton is the winner, so do not expect
  this number for tennis. [A]
- **Score engines.** Hygros/PadelScore (Apache-2.0) is a rule checklist for
  padel variants (golden point, star point, 1-2-2 tie-break serve order). No
  permissive Kotlin tennis score library was found. [V] ([01](notes/01-codebases-patents.md))
- **Review UX pattern.** padel_analyzer (no licence) attaches the evidence
  ("team A won, because X") to each automatic point and shows only confirmed
  points. tennis-point-edit-review (MIT) keeps "seen", "ruled" and
  "rules-based score" apart and checks them against the final score. [V]
- **Patent.** Wingfield US11908190B2 claims score correction by "backward
  scoring" over all possible scores with detected events ([Google Patents](https://patents.google.com/patent/US11908190B2/en)).
  See section 4. [V]

| Option | Licence verdict | Use |
|---|---|---|
| Forward-backward + Viterbi over `ScoringEngine` states, final-score mask, edit transitions | Ship candidate (own code; patent review first) | E21 |
| Checkpoint questions "what was the score here?" | Ship candidate (UX) | E21 |
| Score-call speech recognition (Whisper, Vosk) | Try in lab (Whisper MIT; Vosk model licences NV) | E19 |
| Serve-side parity as point-count check | Ship candidate (own code) | E20 |
| PadelScore rule list | Ideas only (Apache-2.0 code, but our engine is Kotlin already) | E21 tests |

### 3.4 (d) Ball, hits, bounces, 3D, speed, spin

**What is new.** No 2025-2026 ball tracker clearly beats WASB on our video
type with permissive code and weights. [V] The gains come from inputs,
training data, physics and audio timing. ([02](notes/02-vision-building-blocks.md), [05](notes/05-audio-physics-geometry.md))

Ball tracking:

- **Median-background input** (RacketVision, [arXiv 2511.17045v3](https://arxiv.org/html/2511.17045v3)):
  TrackNetV3 tennis recall 0.725 to 0.830, error 7.95 to 3.07 px. Multi-sport
  training with 4 frames: precision 0.945, recall 0.880, error 1.96 px.
  Single-frame detectors: RTMDet recall 0.477, YOLO11 0.416. [V]
- **Threshold calibration.** A badminton pipeline found 0 % detection with the
  paper heatmap threshold 0.5 on its own video, and about 80 % at 0.2. [V]
  ([01](notes/01-codebases-patents.md))
- **Global path selection** over the whole rally (padel-analysis, AGPL):
  recall 16 % to 72 %, then 80 % with a trained detector. [V] Ideas only.
- **Two-stage event design**: kinematic rules for recall, then a small
  classifier for precision (BadmintonTrackNet, MIT). [V]
- **TrackNetV4** motion attention from frame differences: MIT code, small
  gains, weights disputed (2.3). **TrackNetV5**: no code found. **TOTNet**:
  MIT code, no weights. **BlurBall**: MIT code, weights without licence. [V]
- **VballNet** (MIT): TrackNetV4-based, ONNX models at 288 x 512 for a camera
  behind the baseline. A template for a light ONNX ball model on CPU and M1.
  [V] ([01](notes/01-codebases-patents.md))

Hits and bounces:

- **Benchmark** ([arXiv 2610.38042](https://arxiv.org/html/2610.38042),
  [repo](https://github.com/David-dsv/tennis-bounce-hit-benchmark)): numbers in
  section 1 and 2.3. RallyArb uses a dynamic program with the rule "a rally
  alternates hits and bounces at a beat estimated per clip". Its hit timing
  is about 0.1 s off; audio is the natural fix. Zero-shot VLMs: Gemini hit F1
  0.593, Qwen3-VL-235B 0.257, about 0.1 s off the contact frame; test pass
  cost 2.33 USD. [V] ([04](notes/04-papers-events-weak-labels.md))
- **MFS module** for E2E-Spot: +1.3 % parameters, tennis mAP at tight
  tolerance 51.42 to 55.51. Plain E2E-Spot beats T-DEED on small racket-sport
  data. [V] ([arXiv 2507.07381v3](https://arxiv.org/html/2507.07381v3))
- **Hit labels from counts** (CountEM, music transcription): onset F1 94.1
  with counts per 30 s against 95.8 with full labels. A noisy hit count per
  rally can come from ball-track kinks. [V] ([arXiv 2511.14250v1](https://arxiv.org/html/2511.14250v1))
- **Audio recipe** (table tennis, [arXiv 2409.11760](https://arxiv.org/html/2409.11760)):
  high-pass, 1 ms energy against a moving average, 15 ms mel patch (64 bands),
  6-layer CNN. Onset error 0.09 ms clean, 0.2 ms with noise; surface F1 0.97;
  4.2 ms per sample on an i7 CPU. Tennis contact is about 5 ms, so tune the
  band lower. [V]

3D, speed, spin:

- **TT3D** (MIT, [arXiv 2504.10035](https://arxiv.org/html/2504.10035)):
  segments start at the bounce; bounce model with Coulomb friction. The back
  view (ours) is the worst case: 22.3 cm mean error without noise, 29.8 cm
  with noise, against 8.9 / 12.4 cm for the side view. [V]
- **Where Is The Ball** ([arXiv 2506.05763v1](https://arxiv.org/html/2506.05763v1)):
  camera-ray representation, LSTM trained on simulation only, real broadcast
  tennis landing error 0.63 m. Code not released. [V]
- **Uplifting Table Tennis** (WACV 2026, GPL-3.0, [arXiv 2511.20250](https://arxiv.org/html/2511.20250)):
  transformer trained on about 140,000 MuJoCo flights; spin top against back
  89.5 % and 97.1 % on two sets. TT4D (2026) lifts the whole track first and
  cuts it into shots afterwards. [V] ([05](notes/05-audio-physics-geometry.md))
- **Audio onsets as exact event times** in the 3D fit. After offset and
  travel time removal, hit and bounce times are 50 to 100 times better than
  the frame step. This attacks the E17a failure on short segments. [A]
- **Rolling shutter.** Row readout of a phone at 4K is about 10 to 20 ms
  [A from NV inputs: 6.58 us per row; CineD 4.7 ms for one iPhone mode]. This
  shifts ball times by up to one frame between far and near court. Fit one
  readout parameter per phone mode so that long flights show 9.81 m/s². [A]
- **Physics constraints.** Every rally shot crosses the net plane above
  0.914 m; a hit must be at 0.3 to 2 m height; amateur groundstrokes 50 to
  110 km/h and serves up to about 150 km/h are weak priors. [A, general
  knowledge in 05]
- **Spin proxy.** Fit long flights with a free vertical acceleration. Topspin
  shows a larger apparent g, slice a smaller one. Expect classes, not rpm. [A]
- **Shadow triangulation** for outdoor sun matches (m1021, m1030): ball ray
  and sun ray through the shadow point give height and depth per frame. No
  modern paper found. [A]
- **Speed against radar.** Athla Velocity (high-speed phone) against radar:
  ICC 0.970 [NV]. A badminton phone method has peak-speed MAE 66.4 km/h
  against radar [V]. No single-phone tennis speed error at 60 fps exists. [V
  absence] ([05](notes/05-audio-physics-geometry.md))
- **SwingVision's method.** The ITF approval report: one or two iPhones at
  60 fps record the 3D ball at hits, net and bounces; the approval does not
  establish accuracy [V]. Its patent US11893808B2 uses a network trained with
  3D ground truth (radar, lidar or multi-camera) [V]. ([01](notes/01-codebases-patents.md), [08](notes/08-creative-data-leverage.md))

| Option | Licence verdict | Use |
|---|---|---|
| WASB retrain with median-background channel (12-channel input) | Ship candidate (own weights; MIT code) | E27 (E15b) |
| Ball compositing into dead time; physics-only synthetic trajectories | Ship candidate (own simulator and renders) | E31, E30 |
| Audio hit / bounce / other classifier labelled from kinks | Ship candidate (own labels) | E28 |
| Joint flight-bounce-flight fit with audio event times, friction bounce model, rolling-shutter time | Ship candidate (own code; Maiden AI patent review) | E34, E17b |
| TT3D methods | Try in lab (MIT) | E17b |
| VballNet ONNX design | Try in lab (MIT) | E18, E27 |
| RallyArb beat decoder | Ideas only (code on request) | E28 |
| Uplifting Table Tennis, padel-analysis, TrackNetV5, SynthNet | Ideas only (GPL / AGPL / no licence) | E30 |
| E2E-Spot retrain on own labels + MFS | Try in lab (BSD-3; MFS code licence not stated) | later, if frame-exact video hits are needed |

### 3.5 (e) Court and camera

**What is new.** The field-registration leaders (PnLCalib, No Bells Just
Whistles) are GPL with soccer weights. The new permissive pieces add a full
camera model and an automatic first guess. [V] ([02](notes/02-vision-building-blocks.md), [05](notes/05-audio-physics-geometry.md))

- **GeoCalib** and **AnyCalib** (Apache-2.0 code; weight licences not
  checked): single-image focal length and radial distortion ([GeoCalib](https://github.com/cvg/GeoCalib)).
  Add k1 to the E4 chamfer fit if it is not small. [V]
- **TVCalib** (MIT): camera pose and focal length from line segments. [V
  licence; NV method]
- **DeepLSD** (MIT) and **M-LSD** (Apache-2.0): learned line segments for a
  first guess after a large camera move (E4b). [V licence; A idea]
- **Net as a 3D check.** The net top band is a 3D line of known height
  (0.914 m centre, 1.07 m posts). It can check the camera height and tilt
  from E17a. [A]
- **Player height** is a weak scale prior: a 10 % height error can give more
  than 10 % scale error. [NV]
- **TennisCourtDetector** still has no licence. A Hugging Face re-upload of
  its dataset says MIT, but the uploader is not the author. Treat it as
  unclear. [V]
- No padel court keypoint model was found. [NV]

| Option | Licence verdict | Use |
|---|---|---|
| GeoCalib / AnyCalib distortion prior, then k1 in the chamfer fit | Try in lab (Apache-2.0 code) | E34 |
| DeepLSD / M-LSD + RANSAC for the large camera move | Try in lab | E4b follow-up |
| PnLCalib, No Bells Just Whistles | Ideas only (GPL) | - |

### 3.6 (f) Players and pose

**What is new.** RF-DETR 1.13.0 (2026-12-04) has Apache-2.0 code and N, S, M,
L detection weights, all Seg sizes and a Keypoint preview, plus a native
CoreML export [V licence; NV CoreML]. RF-DETR Nano: COCO AP 48.4 at 2.3 ms on a
T4 [V] ([README](https://raw.githubusercontent.com/roboflow/rf-detr/HEAD/README.md)).
Roboflow `trackers` 2.7.1 gives clean-room Apache-2.0 SORT, ByteTrack,
OC-SORT, BoT-SORT, McByte; SportsMOT HOTA 73.0 (ByteTrack) to 76.5 (McByte)
[V] ([README](https://raw.githubusercontent.com/roboflow/trackers/HEAD/README.md)).
DEIMv2 changed to non-commercial on 2026-08-24 [V]. ([02](notes/02-vision-building-blocks.md))

- **Pose.** No new permissive model replaces RTMPose/RTMO. Sapiens2 has a
  custom licence that forbids "biometric processing". [V]
- **Segmentation.** EdgeTAM (Apache-2.0 code and weights) runs at 16 FPS on
  an iPhone 15 Pro Max and has a CoreML export script. SAM 3 and 3.1 are under
  the custom SAM License (848 M parameters). [V]
- **Racket pose.** RacketVision has a racket keypoint model (5 keypoints),
  trained on broadcast frames. [V]
- **Slot-tensor design** (SoccerNet 2026, 2nd place, [results](https://arxiv.org/html/2607.07320v1)):
  per-entity tensors (players, ball) + frozen frame embedding + Mamba temporal
  model. A good shape for E5 and E16 with near player, far player, ball and
  court. [V] ([04](notes/04-papers-events-weak-labels.md))
- **Few labels favour pose and graphs.** UMEG-Net (2.2 M parameters) in
  100-clip tests: ShuttleSet F1 49.2 against 35.6 for E2E-Spot; 59.1 with
  distillation. [V]
- **Player identity from motion.** A random forest identifies 109 pro players
  from serve joint-angle trajectories with 99.2 % accuracy. This suggests a
  "kinematic fingerprint" next to shirt colour (E11). [V; A transfer]
- **CPU speed trick.** Crop around the last known players between full-frame
  detections: about 3x faster pose on the CPU (233.5 s against 78.2 s). [V]
  ([01](notes/01-codebases-patents.md))

| Option | Licence verdict | Use |
|---|---|---|
| RF-DETR N/S detection (and Keypoint preview) | Ship candidate | E5, E33 |
| D-FINE N/S | Ship candidate | E5 alternative |
| RT-DETRv4-S | Try in lab (check its foundation-model teacher licence) | - |
| Roboflow `trackers` (or a Kotlin port of ByteTrack / OC-SORT) | Ship candidate | E5 |
| rtmlib + RTMPose/RTMO | Try in lab (weight dataset terms still open) | E33, E17c |
| EdgeTAM, EfficientTAM, SAM 2.1 | Ship candidate for player masks | E31 occlusion masks |
| SAM 3 / 3.1, SAM 3D Body | Ideas only under the journal rule (custom licence) | - |
| DEIMv2, Sapiens2, YOLO-World, YOLOE, BoxMOT | Do not use | - |

### 3.7 (g) Audio

**What is new.** Small permissive audio encoders now exist with clear
documentation. Geometry (sound delay, inter-channel delay) is a stronger
signal than learned distance. [V, A] ([03](notes/03-foundation-audio-runtime.md), [05](notes/05-audio-physics-geometry.md))

- **CED-Tiny / CED-Mini** (5.5 M / 9.6 M parameters, AudioSet mAP 48.1 /
  49.0, 16 kHz, 64 mel, ONNX recommended in the README) [V]
  ([repo](https://github.com/RicherMans/CED)). The time resolution is about
  160 ms per patch: good for per-second rally features, too coarse for exact
  hit times. Licence conflict (2.3). [A]
- **Other encoders.** EAT and SSLAM: MIT. Dasheng: Apache-2.0. PE-A-Frame
  (Apache-2.0, 450 M+): one embedding each 40 ms and text-prompted event spans;
  a lab labeller. ATST-SED checkpoints: CC BY 4.0. [V]
- **Sound travel time** ("flash-to-bang", FBDepth, [arXiv 2207.03074](https://arxiv.org/abs/2207.03074)):
  depth from the light-sound time difference in phone videos, up to 50 m, 55 %
  lower AbsRel than RGB depth [V abstract]. For us [A]:

  | Event | Distance to phone | Sound delay |
  |---|---|---|
  | Hit at near baseline | 5.6 to 9.3 m | 16 to 27 ms |
  | Ball at the net | about 17 to 21 m | 49 to 61 ms |
  | Hit at far baseline | 28.9 to 32.9 m | 84 to 96 ms |

  Uses: last hitter (H22) without a loudness rule; a hit with no visual event
  at a plausible delay is from another court; a depth prior for short 3D
  segments; a net-cord marker. Neighbour-court hits can have a delay similar
  to our far hits, so delay alone does not separate them; delay plus a visual
  event does. [A]
- **A/V offset pitfalls.** AAC encoder priming (1024 or 2112 samples, 21 to
  44 ms) and an Android initial A/V delay constant of 1007 ms [NV]. Use frame
  presentation time stamps, not frame index / 60. [A]
- **Stereo.** At an assumed 14 cm microphone spacing the largest
  inter-channel delay is about 0.4 ms (about 20 samples at 48 kHz) [A]. Compare
  the GCC-PHAT delay of the first 2 to 5 ms of an onset with the ball pixel
  azimuth; do not use a fixed sector. First check that the phone keeps phase
  between channels. DCASE 2025 stereo SELD: top system DOA error 12.2°, and
  the baseline distance was worse than the class mean distance [V].
- **Tennis A/V sync baseline** ([Amazon PDF](https://cdn.amazon.science/f2/d9/f482f9f6407694338db069ed4803/detection-of-audio-video-synchronization-errors-via-event-detection.pdf)):
  see C12. [V]
- **Synchformer** (MIT): learned A/V offset at about 40 ms resolution; a
  fall-back only. [V licence]

| Option | Licence verdict | Use |
|---|---|---|
| Own onset detector + 15 to 30 ms mel CNN, labels from ball kinks | Ship candidate (own) | E28 |
| A/V offset from bounces of known position; delay as hitter distance | Ship candidate (own) | E26 |
| CED-Tiny embeddings in the GRU | Try in lab (HF copy Apache-2.0; conflict) | E32 |
| EAT, SSLAM (MIT), Dasheng (Apache-2.0) | Try in lab | E32 alternatives |
| PE-A-Frame as a text-prompted labeller | Try in lab (Apache-2.0, too large to ship) | E28 check |
| PANNs, ATST-SED weights | User decides (CC BY 4.0) | - |
| tt_sounds dataset | Ideas only (CC BY-NC 4.0) | - |

### 3.8 (h) Foundation models and small VLMs

**What is new.** Meta Perception Encoder has tiny and small Apache-2.0
variants that the 2026-11 report missed: PE-Core-T16-384 (about 10 M vision
parameters), PE-Core-S16-384 (about 20 M), and dense PE-Spatial-T16/S16-512.
Zero-shot ImageNet: T/16 62.1, S/16 72.7 [V] ([repo](https://github.com/facebookresearch/perception_models)).
([03](notes/03-foundation-audio-runtime.md))

- **Hypothesis for m1030.** A CLIP-style encoder (PE-Core) may transfer to a
  new venue differently from DINO features. [A]
- **V-JEPA 2.1 ViT-B/16** (80 M, MIT, 2026-03-16): the only small permissive
  video encoder with dense features. Test it only on the residual errors. [V; A]
- **Small VLMs with clean licences**: Gemma 4 E2B/E4B (Apache-2.0; audio and
  image input in llama.cpp), Qwen3.5 0.8B/2B/4B, Qwen3-VL 2B/4B, SmolVLM2,
  InternVL3.5 1B/2B, Moondream 2. Use only as lab labellers. [V]
- **Cloud VLM cost.** Gemini batch prices give about 0.12 USD for a 1 fps pass
  of a 94-min match with Flash-Lite, and under 20 USD for both passes on all
  7 matches [V prices; A arithmetic] ([pricing](https://aistudio.google.com/docs/pricing)).
  Uploading lab video needs the consent of the filmed friends. [A]
- **VLMs do not time events.** About 0.1 s off the contact frame (2.3, 3.4).
  Ask short closed questions on candidate windows with frame indices burned
  in. [V; A]

| Option | Licence verdict | Use |
|---|---|---|
| PE-Core-S16 / T16 at 224 or 256 px for 1 fps keyframes | Try in lab; ship candidate if better than DINOv2-S | E32 |
| DINOv2-small with registers | Ship candidate (Apache-2.0) | `feat_dinogrid` retest |
| V-JEPA 2.1 ViT-B on T2 bursts | Try in lab (second priority) | after E32 |
| Gemma 4 E2B/E4B, Qwen3.5 small | Lab labeller only | E36 |
| DINOv3, Franca, AIMv2, FastVLM, Web-SSL, VideoMAE v2, ImageBind, Moondream 3, LFM2-VL, C-RADIO | Do not use (custom, research-only or non-commercial) | - |

### 3.9 (i) Runtime and deployment

**What is new.** ([03](notes/03-foundation-audio-runtime.md))

- **ONNX Runtime 1.32.0** (2026-11-13; Maven and PyPI). The Java API has the
  EP-device and plugin functions (C14). The app could ship the small CPU jar
  and download a GPU plugin (TensorRT-RTX, WebGPU) on demand, in place of the
  399 MB CUDA jar. Not tested. [V API; A plan] ([Java index](https://onnxruntime.ai/docs/api/java/index-all.html),
  [1.32.0 notes](https://newreleases.io/project/pypi/onnxruntime/release/1.32.0))
- **DJL** is in maintenance mode; its newest ONNX Runtime is 1.21.0. Skip it. [V]
- **Java FFM bindings** to ORT exist (SMILE, community). A fall-back only. [NV]
- **NVDEC decoder-side resize** (`hevc_cuvid -resize 960x540`) can cut
  memory traffic for 4K. The native `-hwaccel cuda` path cannot resize. [NV,
  partly verified]
- **Cascade.** Run audio on the full match first; decode T1 keyframes only
  where the audio score is uncertain. Cache per-second features on disk. [A]
- **Apple path.** RF-DETR has a native CoreML export [NV]; EdgeTAM has a CoreML
  script [V]; a TrackNet port runs on Apple GPUs through ggml/Metal
  (rallytrack) [V README]. Transformer detectors use ops that CoreML or
  DirectML may not support; test early on the M1. [A]
- **No speeds** on an RTX 3060 Laptop or an M1 were found for RF-DETR, D-FINE,
  RTMPose, EdgeTAM, PE, CED or WASB. E18 must measure them. [V absence]

### 3.10 (j) Data: public datasets, creative sources, labelling

**Public datasets** ([07](notes/07-public-datasets.md)):

| Dataset | What | Licence | Verdict |
|---|---|---|---|
| Tennis Shot Side-View and Top-View ([Mendeley](https://data.mendeley.com/datasets/75m8vz7jr2/2)) | 472 clips, videos included, landing point CSV for every ball (negative = out); 1920 x 1080, 60 fps [NV for fps] | CC BY 4.0 [V] | Try in lab: landing and in/out test set (other view) |
| tennis-bounce-hit-benchmark | 345 events, 8 clips, phone and amateur views; matcher and bootstrap; videos not included | CC BY 4.0 data, MIT code per README (conflict 2.3) | Try in lab: external test (E29) |
| PadelTracker100 v2 ([Zenodo](https://zenodo.org/records/17020011)) | About 99,900 frames, ball boxes, pose, court positions, 6 shot classes; fixed camera 7.6 m high | Labels CC BY 4.0; video WPT, not included | Try in lab (padel); footage rights open |
| RacketVision | 435,179 frames, 3 sports | HF tag MIT; YouTube broadcast frames | Lab pre-training only |
| Tennis Player Actions | 2,000 pose images, 4 classes | CC BY 4.0 | Try in lab (E17c) |
| VGGSound, AudioSet | Clip labels ("playing tennis" and others) | Labels CC BY 4.0; audio belongs to YouTube owners | Lab only |
| Extended OpenTTGames | Table tennis rally outcomes per player | CC BY-NC-SA 4.0 | Ideas only (copy the outcome label schema) |
| tt_sounds | 3,396 table tennis impact sounds | CC BY-NC 4.0 | Ideas only |
| Dryad sport ball set | Ball boxes for tennis and others | Labels CC0; videos CC BY-NC-ND | Ideas only |
| VideoBadminton | View closest to ours (behind baseline, elevated, 60 fps) | Not released | Ask the authors |
| NVIDIA tennis annotation guideline | Point-level labelling template | Public PDF [NV] | Read before we design a labelling tool |

No permissive public dataset has serve-fault labels, tennis rally winners,
or tennis racket-hit audio. Our own labels stay the main source. [V absence]

**Creative data sources** ([08](notes/08-creative-data-leverage.md)), in
the order of value per effort of note 08:

| Source | What it gives | Cost per note 08 | Risk |
|---|---|---|---|
| Rendered ball composited into own dead time | Exact ball, blur, bounce, in/out, speed labels on our geometry | 3 to 5 days, 0 USD | None (own video) |
| Physics-only synthetic trajectories | Training data for 3D uplift, bounce, in/out | 2 to 4 days, 0 USD | Write our own simulator (the table tennis simulator is GPL-3.0) |
| Spoken score calls | Winner labels | 1 to 2 days | Speech is personal data; stays on the PC |
| Multi-phone + radar session | True 3D, speed, landing | 1 day play + 3 to 5 days; radar 100 to 200 USD [NV] | Written consent of players |
| On-device personalisation | Fixes the new-venue failure | 2 to 3 days | None |
| Cloud VLM labeller on own video | Coarse fault and winner labels | 2 days; 0.1 to 1.5 USD per match | Consent of filmed friends |
| Opt-in donation of labels and features | Many venues and cameras | 2 to 3 weeks | GDPR (embeddings of people) |
| Licence from YouTube creators and clubs | Legal multi-venue video | 1 to 2 weeks outreach | Low with a written licence |
| Smartwatch IMU of the author | Hit times and stroke type of one player | 2 to 3 days | None |
| Match Charting Project priors | Rally-length and shot-sequence priors | 2 days | CC BY-NC-SA: lab only |
| Clay marks, ball machine, staged fault day | Landing ground truth; repeatable flights; fault labels | not costed | None |

Other labelling facts: copy-paste of small objects gave +7.1 % relative
detection gain for small objects on COCO [NV]; video generation models have
weak physics (Physics-IQ) [V]; Blender Cycles models rolling shutter [V];
"Silent Impact" detects strokes from a watch on the non-dominant arm with F1
86.0 % [V abstract]. ([08](notes/08-creative-data-leverage.md))

## 4. Legal and licence watch list

**This section is not legal advice.** It lists items for a patent attorney
and for the licence decision of the user.

### 4.1 Patents to show to a patent attorney

| Patent | Owner, expiry (Google estimate) | Why it matters | Relevance | Label |
|---|---|---|---|---|
| US11908190B2 / EP3834171B1 "Game monitoring" | Wingfield GmbH, about 2041-01-17 | Claim 1: court, persons, objects, trajectory, events used "to correct in-game scores by backward scoring so the real final score is output", by checking the compatibility of all possible scores with the events. Close to E14 / E21 | High: review before the score decoder ships | [V] claims read |
| US11615540B2 (+ GB2621269B, US12154284) ([Google Patents](https://patents.google.com/patent/US11615540B2/en)) | Maiden AI Inc, about 2042-04-27 | Claims 7 and 17: "a camera", projection matrix, 2D candidates from "a neural network or a computer vision algorithm", "a 3D ball physics model". Close to E17a / E17b. Not limited to cricket | High: review before speed or 3D landing ships | [V] claims read |
| US11893808B2 ([Google Patents](https://patents.google.com/patent/US11893808B2/en)) | SwingVision (Mangolytics), about 2041-07-21 | A network trained to extract a 3D property from the 2D image on a mobile device | Medium: check before we train a network that outputs 3D or speed from images | [V] claim 1 read |
| US10467478B2 (+ US11048943B2) | Infinity Cube Ltd, about 2037-08-09 | In/out rule events and score update from a mobile camera; asserted against SwingVision in 2022 | Medium for in/out and score | [V] page; claims not read |
| US12340533B2 | Infinity Cube Ltd, granted 2025-06-24 | 3D trajectory with spin from one or more cameras | Check with Maiden AI | [NV] gazette snippet |
| US10143907B2 | G. A. Gentil, about 2037-05-24 | Single fixed camera, court model, bounce as an unexplained vertical change, line call | Medium for in/out | [V] page; claims not read |
| US11842572B2 | Baseline Vision, about 2040-11-28 | Bounce position from crossing of pre- and post-bounce curves | Low to medium | [V] page; claims not read |
| US12086994B2 | Sony, about 2040-11-09 | First hit sound and venue silence as the serve time cue | Low to medium | [V] page; claims not read |
| WO2016157152A1 | Mas-Tech Srl, ceased | Point taxonomy, finite-state scoring | Design source and possible prior art (attorney question) | [V] description |
| US10751601B2, IBM US10595101B2, Proposal Pickleball US12046015B2, old referee patents | various | Sensor scoring, highlights, collision events | Low | [V] / [NV] as in note 01 |

Questions for the attorney from note 01 [A]: E14 decoding from rally-level
evidence without per-event trajectory claims; the user's final score as an
input; a desktop app against "a user device" or "a mobile device"; whether
the common bounce rule ("vertical change that gravity does not explain") is
ownable at all.

### 4.2 Licence traps (code and weights)

| Item | Trap | Label |
|---|---|---|
| DEIMv2 | Changed from Apache-2.0 to the non-commercial "DEIMv2 License" on 2026-08-24, also for weights ([LICENSE](https://raw.githubusercontent.com/Intellindust-AI-Lab/DEIMv2/HEAD/LICENSE)). Do not rely on old forks | [V] |
| Good-Tennis, RallyLive and similar | Repository says Apache-2.0 or MIT, but the weights come from Ultralytics training (AGPL) | [V] READMEs; legal effect [A] |
| RallyVision (EricXue92) | Apache repository with a model "ported from" TennisProject, which has no licence | [V] |
| EfficientSAM3 | Apache-2.0 label, but distilled from SAM 3 features: close to a derivative work | [V] labels; [A] risk |
| SAM 3 / 3.1, SAM 3D Body | Custom SAM License, gated. Teacher use is a legal question | [V] |
| Sapiens2 | Custom licence; bans "biometric processing" | [V] |
| DINOv3 | Custom, gated, unchanged | [V] |
| Franca, AIMv2, FastVLM, Web-SSL, VideoMAE v2, ImageBind | Research-only or non-commercial weights | [V] |
| Moondream 3, LFM2-VL, C-RADIO | BSL 1.1 / custom / NVIDIA Open Model License | [V] |
| PANNs, ATST-SED, CED (Zenodo copy) | CC BY 4.0 weights: not in the journal list | [V] |
| WASB weights | No licence text in MODEL_ZOO; only implied by the MIT repository | [V] |
| BlurBall, RacketVision weights | No licence text | [V] |
| Uplifting Table Tennis, SpinAndTrajectoryTableTennis | GPL-3.0: read the method, do not copy code | [V] |
| padel-analysis (AGPL), Padex, TTcut, TennisClipper (GPL), table-tennis-rally-cut (PolyForm NC), TTLab (custom) | Ideas only | [V] |
| SynthNet code, TennisCourtDetector, most small 2026 repos | No licence = all rights reserved | [V] |
| YOLO-World (GPL), YOLOE, BoxMOT (AGPL) | Do not use | [V] |
| Re-ID weights (MSMT17 and others), 3D lifting weights (Human3.6M) | Dataset terms often research-only | [NV] |
| TOTNet TTA dataset | Research only, commercial use prohibited | [V] |
| RT-DETRv4 | Trained with a foundation-model teacher; check which one | [NV] |
| Cosmos | Model licence stated differently on NVIDIA pages | [V] conflict |

### 4.3 Data-rights rules

- **YouTube.** The terms forbid download and automated access without prior
  written permission, also for Creative Commons videos found with the CC
  filter ([terms](https://www.youtube.com/static?template=terms)) [V]. Use the
  CC filter only to find people who can give a written licence and the
  original file. [A]
- **EU DSM Directive article 4** allows commercial text and data mining unless
  the rights holder opts out; what counts as a valid opt-out is debated. [NV]
- **Jeff Sackmann data** (Match Charting Project, point-by-point): CC BY-NC-SA
  4.0, non-commercial and share-alike ([repo](https://github.com/JeffSackmann/tennis_MatchChartingProject))
  [V]. A prior fitted on it and shipped in a paid app is a risk. Fit the same
  priors on our own data. [A]
- **Donated embeddings and GDPR.** Per-second DINO embeddings of frames with
  people are probably personal data; the players are not the user. Donation
  needs explicit consent, a "what is sent" preview, deletion on request, and
  a licence grant for commercial training. [A, legal review]
- **Speech.** Score-call recognition processes the players' voices. Keep it
  on the PC and add a note in the app. [A]
- **Cloud VLM on lab video.** The filmed friends must agree. Never send user
  video without a separate opt-in. [A]
- **Labels against pixels.** PadelTracker100, VGGSound, AudioSet, Kinetics,
  the benchmark: the labels can be permissive while the video belongs to
  someone else. Roboflow listing licences are the uploader's claim. [V]

## 5. Proposed experiments

### 5.1 New hypotheses

| Id | Hypothesis | Area | From |
|---|---|---|---|
| H40 | Amateurs call the score audibly before a useful share of points (target 20 % or more). A local speech model with a score phrase grammar parses these calls. | Score | [06](notes/06-score-winner-fault.md), [08](notes/08-creative-data-leverage.md) |
| H41 | Serve-side parity (deuce or ad) from the server's foot position agrees with `sides.json` and detects missed points, extra points and first-serve faults. | Fault, score | [06](notes/06-score-winner-fault.md) |
| H42 | An exact forward-backward + Viterbi decoder over the `ScoringEngine` states, with calibrated evidence, a final-score mask, edit transitions and 3 to 5 checkpoint questions, gives most of the score right on real matches. | Score | [06](notes/06-score-winner-fault.md) |
| H43 | Duration-aware decoding (HSMM: idle, serve attempt, rally) on the GRU posteriors recovers short points and separates faults better than thresholds. | Rally, fault | [04](notes/04-papers-events-weak-labels.md), [01](notes/01-codebases-patents.md) |
| H44 | A masked "fault zone" loss (ignore short bursts in the 30 s before a marked start) stops the GRU from hiding faults and lets a serve-attempt head learn. | Fault | [04](notes/04-papers-events-weak-labels.md) |
| H45 | Per-match feature normalisation, Freq-MixStyle, room impulse response augmentation and ensemble self-training lift new-venue transfer (m1030, m1017). | Rally | [04](notes/04-papers-events-weak-labels.md) |
| H46 | Fine-tuning on the first N user-marked points of a match lifts the recall on that match to the level of known venues. | Rally | [08](notes/08-creative-data-leverage.md), [04](notes/04-papers-events-weak-labels.md) |
| H47 | An audio reliability gate and hit-anchored boundaries improve precision in multi-court halls and the end error. | Rally | [01](notes/01-codebases-patents.md) |
| H48 | After an A/V offset calibration from bounces, the sound delay of a hit gives the hitter distance (near or far) and rejects other-court hits. | Audio, winner | [05](notes/05-audio-physics-geometry.md) |
| H49 | A median-background input channel improves WASB recall and position error on our video. | Ball | [02](notes/02-vision-building-blocks.md) |
| H50 | Audio onsets labelled from ball-track kinks train a hit / bounce / other classifier with no manual labels. | Hits, audio | [05](notes/05-audio-physics-geometry.md), [04](notes/04-papers-events-weak-labels.md) |
| H51 | Our event layer (kinks + rules + audio) reaches the published RallyArb bounce F1 on the public benchmark. | Hits, bounces | [04](notes/04-papers-events-weak-labels.md), [07](notes/07-public-datasets.md) |
| H52 | A model trained only on physics-simulated tennis flights, projected with our camera matrices, gives 3D, in/out and bounce on real tracks. | 3D, in/out | [05](notes/05-audio-physics-geometry.md), [08](notes/08-creative-data-leverage.md) |
| H53 | Balls composited into dead-time frames improve WASB coverage at night, in doubles and near the camera. | Ball | [08](notes/08-creative-data-leverage.md) |
| H54 | PE-Core small beats DINOv2-S as 1 fps keyframe feature (mainly on a new venue); CED-Tiny embeddings beat hand log-mel. | Rally | [03](notes/03-foundation-audio-runtime.md) |
| H55 | DTW or 1-NN on pose windows, with templates from the marked point starts, detects serve attempts. | Fault | [04](notes/04-papers-events-weak-labels.md) |
| H56 | Per-row (rolling-shutter) times, lens distortion k1, a friction bounce model and audio event times fix the short-segment failure of E17a. | 3D, speed | [05](notes/05-audio-physics-geometry.md) |
| H57 | A session with 3 phones and a radar gun gives a ground truth that measures our speed and landing error. | Speed, landing | [08](notes/08-creative-data-leverage.md), [05](notes/05-audio-physics-geometry.md) |
| H58 | A cloud VLM, asked short closed questions on candidate windows, gives coarse fault labels with a useful precision on our own lab video. | Fault labels | [08](notes/08-creative-data-leverage.md), [04](notes/04-papers-events-weak-labels.md) |

### 5.2 New experiment plans, ranked by expected value per effort

Costs from a note carry the note number. Other costs are writer estimates
(est.). All money costs are 0 USD unless the table says otherwise.

| Rank | Id | Plan | Tests | Cost | Changes or supports |
|---|---|---|---|---|---|
| 1 | E19 | Score-call speech test on the 7 matches | H40 | 1 day (06, 08) | E14, E21 |
| 2 | E20 | Serve-side parity check from `sides.json` | H41 | 0.5 to 1 day (est.) | E9, E10, E14 |
| 3 | E21 | Score decoder on real marks with `ScoringEngine` and checkpoint questions | H42 | 2 to 3 days (est.) | Replaces the E14 design |
| 4 | E22 | HSMM decoding + masked fault-zone loss | H43, H44 | 1 to 2 days (04: "one day" + "small code change") | E10, E3b, E6b |
| 5 | E23 | Per-match normalisation, audio augmentation, ensemble self-training | H45 | 1 to 2 days (est.) | E6b, E2 failure on m1030 |
| 6 | E24 | Personalisation curve: first N points of the test match | H46 | 1 day (08 "proposed order"; 2 to 3 days in its table) | E6b, product UX |
| 7 | E25 | Audio reliability gate + hit-anchored ends | H47 | 1 day (est.) | E6b, E8 |
| 8 | E26 | A/V offset calibration and sound-delay hitter distance | H48 | 2 to 3 days (est.) | E16, E17b, H22 |
| 9 | E27 | WASB retrain with median-background input | H49 | 2 to 3 days (est.) | E15b |
| 10 | E28 | Audio hit / bounce / other classifier labelled from kinks | H50 | 3 days (est.) | E16, E17b, H1, H22, H32 |
| 11 | E29 | Public benchmark as external test of the event layer | H51 | 1 day (07 "low effort") | E16, E17b |
| 12 | E30 | Physics-only synthetic trajectories for a 3D uplifter and in/out | H52 | 2 to 4 days (08) | E16, E17b |
| 13 | E31 | Synthetic ball compositing into dead-time frames | H53 | 3 to 5 days (08) | E15b |
| 14 | E32 | PE-Core small against DINOv2-S; CED-Tiny against log-mel | H54 | 1 to 2 days (est.) | E2, E6b, E18 |
| 15 | E33 | DTW serve detector from marked starts | H55 | 2 days (est.) | E9, E5 |
| 16 | E34 | Camera model upgrade: row times, distortion, bounce link | H56 | 2 days (est.) | E17b, E4 |
| 17 | E35 | Ground-truth session: radar gun and 3 phones | H57 | 1 day play + 3 to 5 days; 100 to 200 USD (08, NV price) | E17b, E17c, E16 |
| 18 | E36 | Cloud VLM fault labels on one lab match | H58 | 1 to 2 days; under 5 USD (08) | E10 |

Why this order [A]: E19 to E21 attack priority 3 (score), the weakest part
(E13 is at chance), and need no new video decode. E22 to E25 improve the
rally model, which is the base of everything, with CPU-only work on cached
features. E26 to E29 need ball tracks on all points (E16 in work). E30 and
E31 are larger builds with a high upside for the paid tier. E35 is the only
real ground truth for speed and landing; it must happen before speed ships,
but it does not unblock the free tier.

### 5.3 Experiment details

| Id | What to do | Expected gain | Needs | Go / no-go metric (proposed) |
|---|---|---|---|---|
| E19 | Cut the 10 s before each marked point start. Run Whisper (tiny to small) with a prompt of score words, and Vosk with a grammar of legal score phrases in the players' language. Parse to a score state. Compare with `score.json` and `sides.json`. Count calls by match and by near or far server | A direct, dense winner signal for the decoder; the believed score at override points | Whisper (MIT), Vosk (Apache-2.0 toolkit); audio extraction | Go if 20 % or more of points have a parsed call that is 90 % or more correct (the simulation input). No-go below 10 % |
| E20 | Map the server's feet at the point start to the court (homography) and get left or right of the centre mark. Compare with the expected side in `sides.json`. Mark side breaks, same-side repeats and their time gaps | A free point-count check and fault cue; a pickleball winner cue | E12 pose at point starts, E4b court track | Go if the side agrees with `sides.json` on 95 % or more of points where the server is seen |
| E21 | Build the decoder of note 06 in Python: states from `ScoringEngine` (or a faithful port), final-score mask, fault and edit arcs, forward-backward + Viterbi. Inputs: synthetic winner noise at 60 / 70 / 80 %, the real E12 server output, real gaps between marks. Then the E13 classifier with temperature scaling. Simulate 3 / 5 checkpoint questions | Real numbers in place of the synthetic table; a design for the score review UX | `sides.json`, `ends.json`, E12, E13; the app rules; patent review before shipping | Go for the UX if 5 questions give games-sets right of 90 % or more on the real matches at a 70 % classifier |
| E22 | Learn duration histograms from the 1100 marks (rally, gap, fault-to-second-serve gap). Add an HSMM (idle, serve attempt, rally) on the E6b GRU posteriors. Retrain the GRU with an "ignore" mask on bursts in the 30 s before marked starts; add a serve-attempt head | Recall of short points up; faults appear as their own state, not as false points | E6b features and model | Go if recall rises by 2 points or more at equal precision, or the start error falls; serve-attempt head finds 50 % or more of the E3b fault candidates |
| E23 | Z-score each feature per match. Add Freq-MixStyle and room impulse responses to the mel branch. Train 7 leave-one-out GRUs, pseudo-label m0913 and m1113 with their mean, keep confident seconds, retrain | Better transfer to a new venue | E6b; public impulse responses (licence check) | Go if m1030 and m1017 recall rise by 5 points or more without a loss on the other matches |
| E24 | Leave-one-match-out again; add the first N = 0, 20, 50, 100 marked points of the test match to training (or fine-tune the head only) | The cheapest fix for a new venue; an on-device feature | E6b | Go if N = 50 lifts m1030 recall to 85 % or more (note 08 asks for the "90 % range") |
| E25 | Compute per-window hit coverage and hit rate; multiply the audio weight by a reliability score; anchor ends at last hit + offset and split at long hit gaps; tune offsets leave-one-venue-out | Fewer extra points in halls (m1001); lower end error | E1 hit peaks, E6b | Go if precision on m1001 and m1016 rises by 2 points or more and the median end error falls |
| E26 | On long WASB flights, take bounces on our court, their court position, and a sub-frame bounce time from the crossing of fitted flights. Find the audio onset 0 to 150 ms after it. Offset = median(onset − bounce − distance / 343 m/s). Check drift per 10 min. Then label each onset near or far by delay | A per-recording A/V offset; last hitter without loudness; an "other court" flag | E15 tracks on points (E16), E17a fits | Go if the offset spread is under 5 ms and near / far delay labels agree with the track side on 90 % or more of matched hits |
| E27 | Add a median-background frame (3 channels) to the WASB input (12 channels); retrain on E15b pseudo-labels; calibrate the heatmap threshold on our video | Higher coverage, smaller position error, fewer static false blobs | E15b pseudo-labels; `wasb_hrnet.py` | Go if point-frame coverage rises by 5 points or more on m1020 night and m1016 doubles |
| E28 | Label audio onsets by the nearest delay-corrected kink (hit: horizontal reversal near a player; bounce: vertical reversal near z = 0). Onsets in rallies with no visual event = "other". Train a 15 to 30 ms mel CNN. Optional: CountEM-style top-K refinement, RallyArb-style beat decoder | Exact hit times; an "our court" filter; input for H22, E16, E17b | E26 offset, E16 tracks | Go if hit precision and recall are 85 % or more on a hand-checked sample of 200 onsets |
| E29 | Rebuild the benchmark clips from its SOURCES.md where allowed, or run the event layer on its replay fixtures (per-frame ball centres and poses). Score with its matcher | An external, comparable number for our hit and bounce layer | Licence check (2.3); E16 event layer | Go if bounce F1 is 0.8 or more on the phone and court-level clips |
| E30 | Write our own simulator (gravity, drag Cd about 0.5 to 0.55, Magnus, bounce with restitution and friction). Project with the 6 real camera matrices, add E15 noise and dropouts. Train a small transformer or GRU for 3D, bounce and in/out | 3D, in/out and bounce models with no hand labels | E17a camera matrices, E15 noise statistics | Go if on real E16 windows the predicted bounce lies within 0.5 m of the E17a fit on long segments, and in/out agrees with a by-eye check on 90 % or more |
| E31 | Day 1: paste real ball crops from good E15 tracks along simulated flights into dead-time windows (skip windows with a moving ball). Then Blender Cycles with motion blur and rolling shutter if the gain is real. Occlude with person masks (EdgeTAM or pose) and the net | Exact labels for the hard ball cases | E30 simulator, E4b court, E15 tracks, person masks | Go if WASB fine-tuned with composites gains 5 points or more of coverage on real night and doubles points over E27 |
| E32 | Swap DINOv2-S for PE-Core-S16 and T16 (224 to 256 px) and for DINOv2-small with registers; swap log-mel for CED-Tiny per-second embeddings. Same GRU, leave-one-match-out. Measure speed on CPU | A better or cheaper encoder | Model downloads; E6b | Go if AUC or recall rises by 1 point or more on all matches, or by 5 points on m1030, at equal or lower cost |
| E33 | Mine pose windows (2 s) before each marked start as serve templates; detect serve attempts in the 30 s before each start by DTW or 1-NN, leave-one-match-out; add the legal server position gate | A serve detector that needs no new labels; fault candidates for E10 | Dense pose near starts (E9); RF-DETR or RTMPose | Go if 90 % or more of marked serves are found with 1 or fewer false serves per point |
| E34 | Run GeoCalib on a median frame per match; add k1 to the chamfer fit if needed. Give each ball detection its row time; fit one readout time per phone mode with gravity. Link flight, bounce, flight in one fit (restitution and friction per court), with audio event times from E26 | Correct depth and speed for short segments | E17a, E26 | Go if segments under 20 frames give speeds inside 50 to 150 km/h and fit residuals under 2 px |
| E35 | One session: 3 phones (both baselines and one side), a radar gun, a clay court if possible. Sync by clap or audio. Calibrate each phone from the court. Triangulate 50 serves and 50 rally shots | The only real ground truth for speed, landing and 3D | Players' written consent; radar gun | Use the result to set the error bars of the speed and landing features; ship speed only with a measured error |
| E36 | Send the 25 s before each marked point of one match to a cloud VLM in batch with frame indices burned in; ask "how many serve attempts; was the first serve a fault". Check 100 answers by eye | Fast fault labels for E10 | Consent of the filmed players; API key | Go if fault answers have 85 % or more precision on the checked sample |

### 5.4 How the new items change existing plans

| Existing plan | Change or support from this scan |
|---|---|
| E5 (player features) | Use the slot-tensor design (near player, far player, ball, court in metres) of the SoccerNet 2026 2nd place. RF-DETR N/S and Roboflow `trackers` are ship candidates. E33 reuses the same pose windows |
| E9 (serve detector) | Add E33 (DTW templates from marked starts) and E20 (parity). Add a legal server position gate (Mas-Tech) against overhead balls between points (Wingfield pitfall). Serve side from the first track point is a cheap extra cue (volleyball project: 35 of 35) |
| E10 (fault labels) | E22 (masked loss + serve-attempt state), E36 (VLM labels), E20 (same server, same side) give label sources. A staged fault day is a fall-back |
| E14 (score decoder) | Replace the design by E21. Use the game end, not the game winner, from the server change (C1). Add score calls (E19). Patent review (Wingfield) before shipping |
| E15b (ball retrain) | Add the median-background channel (E27) and composited balls (E31). Calibrate the heatmap threshold on our video |
| E16 (winner from ball) | Use two-stage events (rules for recall, a small classifier for precision) and global path selection. Use E28 audio events and E26 delay for the last hitter. Test the event layer on the public benchmark (E29). E30 can train in/out |
| E17b (one fit per shot) | Add the TT3D-style bounce with friction, audio event times (E26), row times and distortion (E34), the net-height and speed-prior checks. Patent review (Maiden AI) before shipping. E35 measures the error |
| E17c (stroke type) | Tennis Player Actions (CC BY 4.0) as a check set; racket keypoints (RacketVision, lab only); a watch IMU of the author can give stroke labels |
| E18 (speed test) | Add ORT Java plugin EP loading (TensorRT-RTX, WebGPU), NVDEC decoder-side resize, an audio-first cascade, RF-DETR CoreML and EdgeTAM CoreML on the M1 |

## 6. Open questions and gaps

1. How often do our amateur players call the score audibly, and in which
   language? (E19 answers it.)
2. Does the Pixel stereo AAC keep the phase between channels? What is the
   microphone spacing? (Clap at known left and right positions.)
3. What is the A/V offset and drift of our Pixel 4K60 recordings? Does our
   ffmpeg extraction honour the AAC edit list? (E26.)
4. What is the rolling-shutter readout time of the Pixel 4K60 mode?
5. TrackNetV4 weights: real links or placeholders? (2.3.)
6. Licence files of the bounce-hit benchmark (`LICENSE-CODE`,
   `LICENSE-DATA`) and its clip sources (SOURCES.md, not read).
7. CED weights: Apache-2.0 or CC BY 4.0?
8. Weight licences of WASB, BlurBall, RacketVision, GeoCalib, AnyCalib,
   DeepLSD, M-LSD, EfficientAT, BEATs, and of the RTMPose body weights.
9. Does the lab rule allow CC BY 4.0 weights and data, or "teacher only" use
   of custom-licence models (SAM License)? (User decision.)
10. Claims of the Infinity Cube, Gentil, Baseline Vision, Sony and Zepp
    patents were not read; legal status beyond Google's estimate was not
    checked.
11. No speed numbers exist for RF-DETR, D-FINE, RTMPose, EdgeTAM, PE, CED,
    V-JEPA 2.1 or WASB on an RTX 3060 Laptop or an M1.
12. No source compares the spectrum of a tennis hit with a tennis bounce at 7
    to 33 m, or measures hall echo effects on onsets.
13. No single-phone tennis speed error against radar at 60 fps exists. Only
    E35 can answer it.
14. No tennis paper on spin from single-phone video exists.
15. No commercial auto-score accuracy is public. The SwingVision help centre
    is closed.
16. The simulation has perfect point boundaries, independent errors and no
    player mistakes. Its numbers can change much on real data.
17. Whether per-second embeddings count as personal data under GDPR needs a
    legal opinion.
18. Hugging Face was not searched for new model cards by researcher 01;
    Kaggle, Reddit and Show HN were not searched directly. Cricket and
    baseball ball datasets were not searched in depth.
19. Where Is The Ball code and the MIT egocentric tennis dataset are not
    released yet.

## 7. Source index

All URLs are in the notes. The most important sources are linked inline in
sections 1 to 4.

| Notes file | Main sources inside |
|---|---|
| [notes/01-codebases-patents.md](notes/01-codebases-patents.md) | About 45 GitHub repositories (README and LICENSE read), 16 patents (Google Patents) |
| [notes/02-vision-building-blocks.md](notes/02-vision-building-blocks.md) | LICENSE files and model cards of ball, court, detector, tracker, pose and segmentation projects; RacketVision; the event benchmark |
| [notes/03-foundation-audio-runtime.md](notes/03-foundation-audio-runtime.md) | HF licence tags of encoders and VLMs; CED; DCASE 2025 and 2026; ONNX Runtime 1.32.0, Java API, DJL, NVDEC |
| [notes/04-papers-events-weak-labels.md](notes/04-papers-events-weak-labels.md) | arXiv 2610.38042, MFS, SoccerNet 2026, CountEM, DCASE, LIT, B-ACT, UMEG-Net, grounding studies |
| [notes/05-audio-physics-geometry.md](notes/05-audio-physics-geometry.md) | tt_sounds, Amazon A/V sync, FBDepth, TT3D, Uplifting Table Tennis, Where Is The Ball, GeoCalib, AnyCalib, speed validation |
| [notes/06-score-winner-fault.md](notes/06-score-winner-fault.md) | SwingVision release notes ([App Store](https://apps.apple.com/au/app/swing-tennis/id989461317)), Wingfield help, USTA and pickleball rules, interactive structured prediction; simulation in [notes/06-sim/](notes/06-sim/) |
| [notes/07-public-datasets.md](notes/07-public-datasets.md) | Mendeley, Zenodo, Hugging Face and arXiv dataset records |
| [notes/08-creative-data-leverage.md](notes/08-creative-data-leverage.md) | Synthetic data and simulators, YouTube terms, Sackmann data, Gemini pricing, wearables, ITF SwingVision report |
