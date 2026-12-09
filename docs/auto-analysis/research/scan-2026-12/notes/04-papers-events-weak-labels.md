# Papers 2024-2026: event spotting, temporal segmentation, weak labels, domain shift, active learning, distillation

Date: 2026-12-06. Researcher notes for the auto-analysis lab (scan 2026-12, note 04).

Scope: new or missed work since the 2026-11-16 report
([../../rally-events-strokes.md](../../rally-events-strokes.md)). Papers that the old
report already lists (E2E-Spot, T-DEED, F3Set/F3ED, UMEG-Net, TactiPlay, TennisTV,
TennisExpert, RallyClip, ASTRA) appear here only when I found new facts.

Marks used below:
- **Verified**: I opened the paper page (abstract, HTML or PDF) and read the number there.
- **Not verified**: the fact comes from a search-result summary only. Open the source
  before a decision depends on it.
- Code licenses: "not stated" means I did not see a license on the page that I opened.
  Treat such code as "all rights reserved" until checked.

---

## Top ideas to try (ranked by value / cost for our setup)

1. **Explicit-duration decoding (HSMM) on the GRU posteriors, with a "serve attempt"
   state.** Heart-sound segmentation got from F1 86 % to 96 % by putting expected state
   durations into a hidden semi-Markov model on top of a per-frame classifier (Springer
   et al. 2016, not verified). Our states: idle, serve attempt (fault), rally. Learn the
   duration histograms from our 1100 marks (rally length, gap length, gap between a
   fault and the second serve). This targets our two main errors at once: short points
   (a duration prior stops the threshold from deleting them) and faults (a short burst
   less than about 25 s before a point start becomes its own state instead of a false
   point). Cost: CPU, one day. No new labels.
2. **Loss masking for the "fault zone" (partial / missing labels).** Our marks skip
   first-serve faults, so a short burst just before a marked start is not a true
   negative. Today the GRU is trained to call it "no rally", which teaches it to hide
   faults (E3b). Mark the ambiguous seconds (activity bursts in the 30 s before a marked
   start) as "ignore" in the loss, as the DCASE 2024 Task 4 setup does for classes that
   one dataset does not annotate (not verified). Then a separate head can learn
   "serve attempt" from positive-unlabeled data. Cost: small code change.
3. **Per-match normalisation and device / room augmentation for the audio branch.**
   DCASE acoustic-scene work on unseen recording devices uses Freq-MixStyle (mix the
   per-frequency mean and variance of spectrograms) and convolution with device impulse
   responses (DIR). The two are complementary and give the best unseen-device results
   (Morocutti et al. 2023, not verified). DCASE 2025 systems still use both (verified,
   2507.19557). For us a new venue is a new "device + room". Add per-match
   standardisation of the mel and DINOv2 features, Freq-MixStyle, and room impulse
   response augmentation. Target: m1030 and m1017 in leave-one-match-out. Caution:
   gradient test-time adaptation (TENT) made an audio classifier worse on one noisy test
   set (2507.15523, not verified), so start with plain statistics, not entropy
   minimisation.
4. **Self-training on unlabeled matches with an ensemble teacher.** The DCASE 2024
   Task 4 winner (CP-JKU) fine-tuned BEATs, ATST and PaSST, ensembled them, made
   pseudo-labels, and trained again: +25.9 % relative PSDS1 on DESED (not verified).
   For us: train 7 leave-one-out GRUs, average them on m0913, m1113 and any user video,
   keep the confident seconds, retrain. This is the cheapest way to see new venues.
5. **The correction UI as a label source, plus per-match online adaptation.**
   Boundary-centric active learning (B-ACT, 2026, verified abstract) asks the annotator
   only for labels at predicted transitions, which is exactly what a user does when they
   drag a point start or end. Live Interactive Training (Cornell 2026, verified) updates a
   35K-parameter LoRA after each user correction (about 0.5 s) and cuts the number of
   corrections by 18-34 % on video segmentation (simulated clicks; 42 % in a 6-person
   user study). For us: after the user fixes the first 3-5 points of a new match, fine-tune
   only the GRU output layer (or a per-match bias) on those corrections and re-run the
   rest of the match. Log every accepted, moved, deleted and added point in the app; this
   is free training data for the next model (with consent).
6. **Hit pseudo-labels from count / structure constraints, not from manual labels.**
   - CountEM (music transcription, Nov 2025, verified): train an onset detector from
     only the number of notes per window. E-step: take the K highest peaks of the
     current prediction as labels; M-step: train on them. Onset F1 94.1 with 30 s count
     windows against 95.8 with full labels. Schroeter et al. (ICML 2019, not verified)
     did the same for drum hits with occurrence counts.
   - We do not know K per rally, but we can get a noisy K: the number of ball-track
     kinks (E17a) in a rally, or an audio-peak count with a near/far alternation
     constraint. Then CountEM-style top-K selection gives hit labels inside rallies.
   - RallyArb (2026, verified) uses a dynamic program with the rule "a rally alternates
     hits and bounces at a beat estimated per clip" and keeps bounce F1 above 0.8 on
     phone and court-level tennis video with no training. The same "beat" prior is the
     core of music beat tracking. Use it as the decoder for audio onsets.
   - Train the hit detector with a shift-tolerant loss (Beat This!, ISMIR 2024, not
     verified): the loss forgives small time errors of the (pseudo) labels.
7. **Retrain E2E-Spot (BSD-3) on our own view when we need frame-exact hits.** New
   evidence (2610.38042, verified): the published E2E-Spot tennis weights reach hit F1
   only 0.154 and T-DEED 0.000 on phone and court-level tennis clips, but an E2E-Spot
   RegNetY-002 fine-tuned leave-one-clip-out on about 300 events reaches hit F1 0.941 on
   the test clips, with about 0.02 s timing error. So a few hundred own labels (or good
   pseudo-labels from idea 6) are enough to make a small video spotter work. Add the MFS
   module (multi-scale shift plus grouped spatial attention, +1.3 % parameters, +3 to +7
   mAP at tight tolerance; verified) if we re-implement it.
8. **Pose / ball / court graph models for the few-label regime.** In 100-clip few-shot
   tests, UMEG-Net (2.2 M parameters, code on GitHub) beats RGB spotters by a wide margin
   (ShuttleSet F1 49.2 against 35.6 for E2E-Spot; with distillation 59.1) (verified). Our
   lab already has pose, ball and court. A small graph or GRU over "near player, far
   player, ball, court corners" in court meters (E5) is the right shape for serve and hit
   events with few labels.
9. **Use a VLM only as a slow, coarse second opinion, not as the timer.** Gemini (a
   "3.8 Flash" model per the paper) found tennis hits with F1 0.59 and Qwen3-VL-235B with
   0.26 on test clips, about 0.1 s off the contact frame. The test pass cost 2.33 USD
   (2610.38042, verified). Video LLM grounding drops from 56 % to 22 % mIoU when an 8B
   model sees 16 frames instead of hundreds (verified), and from 0.57 to 0.18-0.25 mIoU
   when the target sits inside 10-20 min of video (not verified). Conclusion: do not ask
   a VLM "find all rallies in this match". Ask it short, closed questions about a
   candidate window ("is this a serve that hit the net?") for labelling help in the lab.
10. **Distil an ensemble into a tiny CPU student.** DCASE 2025 low-complexity systems
    distil 4 large teachers (PaSST, CP-ResNet, with checkpoint soups) into a 61K-parameter,
    17M-MAC student with soft-target KL (T = 2) plus feature matching, and add DIR and
    Freq-MixStyle augmentation (verified, 2507.19557). Same recipe for the rally model:
    teacher = DINOv2-B / V-JEPA / BEATs features + GRU ensemble, student = mel + tiny
    image features + small GRU.

Things that look less useful for us now:
- Newer temporal action segmentation (TAS) architectures (BaFormer, EAST, DiffAct,
  Mamba) report gains on cooking benchmarks with thousands of videos. I found no
  evidence of gains with 7 training videos. Try one only as an ablation after ideas 1-4.
- Video LLM grounding for whole-match rally finding (see idea 9).
- DTW template matching for serves: one 2026 pipeline uses about 200 labelled serve
  templates, but reports no detection accuracy.

---

## Q1. State of the art 2025-2026 in precise event spotting; what wins; what fits a laptop

### Takeaway
Winning systems are still small 2D-CNN backbones with temporal shift modules (RegNetY
200-800MF + GSM/GSF) plus a temporal head (GRU, transformer, Mamba), with ensembles and
tuned post-processing. The models themselves fit a 6 GB laptop GPU (4-16 M parameters).
The big new fact for us: spotters trained on broadcast tennis almost fail on phone and
court-level video, and they recover fully after fine-tuning on about 300 own events.

### Cited Findings
- **Can Event Detectors Leave the Broadcast Camera? Evidence from Tennis** (Soeiro-Vuong,
  Rochet, Racine.ai; arXiv 2610.38042, Oct 2026). 8 tennis clips, 345 events (165
  bounces, 180 hits), 25-60 fps; broadcast, fixed elevated, and phone / court-level views.
  Published E2E-Spot tennis weights (RegNetY-008) on phone / court-level clips: bounce F1
  0.130, hit F1 0.154; T-DEED 0.000 / 0.000. Fine-tuned E2E-Spot RegNetY-002
  (leave-one-clip-out, about 284-326 training events, AdamW 1e-4, 10 epochs of 256
  clips): test bounce F1 0.846, hit F1 0.941; timing error E2E-Spot about 0.01-0.02 s.
  Training-free RallyArb (ball track + pose + rules + dynamic program, "a rally
  alternates hits and bounces at a beat estimated per clip"): phone / court-level bounce
  F1 0.831, hit F1 0.594, hit timing about 0.1 s. Data CC BY 4.0, evaluator code MIT
  (github.com/David-dsv/tennis-bounce-hit-benchmark); videos not redistributed;
  RallyArb code on request. Caveat by the authors: 8 clips, wide confidence intervals.
  **Verified.** — [arXiv 2610.38042](https://arxiv.org/html/2610.38042)
  - This also answers open question 11 of the old report: tennis weights for E2E-Spot
    exist (RegNetY-008).
  - How we would use it: a ready-made evaluator and annotation policy for hits and
    bounces; use the 0.941 result as evidence that a small own label set is enough.
    Copy the RallyArb alternation-at-a-beat decoder for our audio + ball events.
- **MFS / MSAGSM: Multi-Focus Temporal Shifting for Precise Event Spotting** (Xu, Wells
  et al., Deakin; arXiv 2507.07381 v1 Jul 2025, v3 Dec 2025). Drop-in replacement of
  GSM: shifts of 1-3 frames with learned fusion plus two-group spatial attention
  (ball and player). +1.3 % parameters. E2E-Spot (GSM -> MFS), mAP at delta 0: Tennis
  51.42 -> 55.51; TTA table tennis 34.36 -> 36.43 (delta 1: 66.42 -> 69.50); FS-Perf
  39.32 -> 46.54; FineDiving 27.31 -> 29.83. E2E-Spot 4.45 M params / 42 GFLOPs; T-DEED
  16.4 M / 43 GFLOPs. New **Table Tennis Australia (TTA)** dataset: 39 games, 30 fps,
  1280x720, handheld cameras, 4,878 events, 8 classes (serve, bounce, forehand,
  backhand x near / far side). Code: anonymous repo (anonymous.4open.science/r/MSAGSM-B0A4),
  license not stated; paper CC BY-NC-SA; dataset "will be made public" (timing unclear).
  **Verified.** — [arXiv 2507.07381v3](https://arxiv.org/html/2507.07381v3)
  - How we would use it: if we re-implement E2E-Spot for hits, add MFS (cheap).
    Note that plain E2E-Spot beats T-DEED on TTA (76.9 against 64.5 mAP at delta 2),
    so the larger model is not better on small racket-sport data.
- **Precise Event Spotting: Solving Long-Range Dependency and Class Imbalance**
  (Santra et al., Sony Research India / IIT Hyderabad; arXiv 2503.00147, Feb 2025).
  RegNetY + Adaptive Spatio-Temporal Refinement Module + BiGRU, Soft Instance
  Contrastive loss, ASAM. Tennis mAP delta 0: 61.01 (E2E-Spot 45.34, T-DEED 43.49);
  SoccerNet V2 tight 73.74 (E2E-Spot 61.19). 6.46 M params. Gains are mostly at tight
  tolerance. Code not given. **Verified.** — [arXiv 2503.00147](https://arxiv.org/html/2503.00147)
  - How we would use it: idea only (class-imbalance loss for rare events such as
    faults or net cords).
- **SoccerNet 2026 challenges** (arXiv 2607.07320, Jul 2026). The team ball action
  spotting task was replaced by **Player-Centric Ball Action Spotting (PCBAS)**: spot 8
  ball actions and assign each to a player (team + jersey). Winner PAVE: Macro-F1@0.15
  58.94 (baseline 46.41): temporal transformer over ROI-aligned X3D player features,
  per-player attention over 26 role slots, ensemble of 4 models, agreement filtering.
  2nd AISATSANZ 56.40: tracking data as frame x player tensors (kinematics, ball,
  possession) + frozen full-frame embeddings by cross-attention, **Mamba temporal
  backbone**, focal BCE, class-wise thresholds. Ball Action Anticipation winner 24.08
  mAP (baseline 16.76): RegNetY-GSF, transformer with action queries, 448p input,
  ensemble. Organizer conclusions: ball tracking, handcrafted game-state features,
  higher resolution, ensembles, calibration and post-processing gave the gains.
  **Verified.** — [arXiv 2607.07320](https://arxiv.org/html/2607.07320v1)
  - How we would use it: the second-place recipe (per-entity slot tensors of tracked
    objects + frozen frame embedding + small temporal model) matches our assets
    (near player, far player, ball, court). Use it as the architecture for E5/E16.
- **Extended OpenTTGames** (Abdul-Mahdi et al., DTU; arXiv 2512.19327, Dec 2025). Adds to
  OpenTTGames (fixed side camera, 1920x1080, 120 fps): stroke type (8 techniques x
  forehand/backhand x side), body lean, feet, and **point outcome** (out, net, winner,
  missed ball, double bounce, miss on own side, each with the responsible player).
  1,457 strokes, 281 rally endings (out 140, net 83, winner 34). Strokes labelled only at
  the impact frame; rally endings searched between the last stroke and the next serve.
  License CC BY-NC-SA 4.0 (research only for us). Code and annotation scripts:
  github.com/moamal01/table_tennis_data. **Verified.** — [arXiv 2512.19327](https://arxiv.org/html/2512.19327v2)
  - How we would use it: copy the outcome label schema ("who is responsible + how the
    point ended") for our winner and fault labels, and test table-tennis models on it in
    the lab only.
- **BFMD: full-match badminton dense dataset** (Ding, Fujii, Tamaki; arXiv 2603.25533,
  Mar 2026). 19 broadcast matches, over 20 h, 1,687 rallies, 16,751 hit events with shot
  captions, shuttle trajectories and poses; VideoMAE captioning model. License not stated.
  **Verified (abstract only).** — [arXiv 2603.25533](https://arxiv.org/abs/2603.25533)
- Padel CVPRW 2024 (Decorte et al.): audio hit detection reaches an average F1 of 92 %
  (new number; the old report could not open the page). **Not verified** (search
  summary). — [CVPRW 2024](https://openaccess.thecvf.com/content/CVPR2024W/CVsports/papers/Decorte_Multi-Modal_Hit_Detection_and_Positional_Analysis_in_Padel_Competitions_CVPRW_2024_paper.pdf)
- MMSports 2024: "Audio-Visual Self-Supervision for Frame-Level Player-wise Offensive
  Shot Detection in Table Tennis Matches" (DOI 10.1145/3689061.3689064): frame-level shot
  detection + offensive / not + which player, with audio-visual self-supervision from web
  videos with similar views. Method details and numbers not seen. **Not verified.** —
  [Crossref](https://api.crossref.org/works/10.1145%2F3689061.3689064)

### Inferences
- For hits, audio gives the time, and the video model only needs "who and what". A full
  E2E-Spot pass is justified only for bounces (no clean sound on clay / sand) and for
  stroke type.
- No 2025-2026 winning spotter is too big for an RTX 3060 at inference. The cost is the
  dense decode (E0b: 16 min per match on GPU), not the network.
- Volleyball: I found no 2025-2026 fixed-camera spotting paper.

### Gaps
- Inference speed (fps) of MFS, ASTRM and the SoccerNet 2026 winners is not reported.
- Exact top-3 of PCBAS method for TeamKIST is not described in the results paper.

---

## Q2. Temporal action segmentation on precomputed features; boundary refinement

### Takeaway
Newer TAS models (BaFormer, EAST, Mamba variants) win on cooking benchmarks, mostly in
segment-level metrics (Edit, F1) and speed. I found no study that shows gains over a
BiGRU with very few training videos. For us, better decoding (duration priors, score
grammar) and better training data (masking, self-training) are more likely to pay off.

### Cited Findings
- **BaFormer** (Wang et al., NeurIPS 2024): single-stage transformer; instance queries
  for segments + one global query for class-agnostic boundaries; segment labels by query
  voting. Uses 6 % of the running time of DiffAct with comparable or better accuracy.
  Code github.com/peiyao-w/BaFormer (license not checked). **Not verified** (abstract via
  search). — [arXiv 2405.15995](https://arxiv.org/html/2405.15995v1),
  [NeurIPS](https://proceedings.neurips.cc/paper_files/paper/2024/hash/42770daf4a3384b712ea9c36e9279998-Abstract.html)
  - How we would use it: the "global boundary query" is the idea to borrow: a separate
    start/end head whose peaks cut the GRU curve into segments.
- **EAST: End-to-End Action Segmentation Transformer** (arXiv 2503.06316, Mar 2025):
  treats segmentation as detection of action proposals; claims SOTA on GTEA, 50Salads,
  Breakfast, Assembly-101. **Not verified.** — [arXiv 2503.06316](https://arxiv.org/html/2503.06316v1)
- **Video Mamba Suite** (2024): Mamba TAS (ASMamba) is clearly better on Breakfast (long
  videos), mixed on 50Salads (ASFormer better on accuracy, Edit, F1@10). **Not verified.** —
  [arXiv 2403.09626](https://arxiv.org/pdf/2403.09626)
- **MS-Temba** (Jan 2025): multi-scale temporal Mamba for temporal action detection,
  9x fewer parameters than prior SOTA (authors' claim). **Not verified.** —
  [arXiv 2501.06138](https://arxiv.org/html/2501.06138v1)
- **Logistic-regression HSMM heart sound segmentation** (Springer, Tarassenko, Clifford,
  IEEE TBME 2016): per-frame classifier emissions + hidden semi-Markov model with state
  duration distributions + modified Viterbi; F1 95.63 % against 86.28 % for the previous
  SOTA on 112 unseen patients. MATLAB code on PhysioNet. **Not verified** (search
  summary of the abstract). — [PhysioNet](https://physionet.org/content/hss/1.0/),
  [PubMed](https://pubmed.ncbi.nlm.nih.gov/26340769/)
  - How we would use it: idea 1. Our per-second GRU = the emission model; the duration
    model comes from our marks; the Viterbi decode replaces thresholds + minimum length.

### Inferences
- Our per-second sequence is about 5,400 steps per match and we have 7 matches. A model
  with more capacity than a 2-layer BiGRU will likely overfit. LTContext / ASFormer-style
  attention could still help for long context (the rhythm "serve, rally, walk, serve"),
  but test it only with strong regularisation.
- The duration prior is the most direct fix for "missed short points": E3b shows about
  half of the misses have a visible bump below the threshold. An HSMM accepts a weak
  bump when a point is "due" (the gap since the last point is long).
- The same HSMM can carry the tennis serve grammar (deuce / ad side alternation, fault
  then second serve) if the state includes the serve side. That links idea 1 with E14.

### Gaps
- No TAS paper that I found reports results with fewer than about 20 training videos.
- I did not open BaFormer's repo to check its license.

---

## Q3. Learning from weak labels (timestamps, points, counts, intervals, audio-visual co-occurrence, self-training)

### Takeaway
Three families fit our "rally intervals only" data: (a) count supervision with EM
(CountEM, occurrence-count learning), (b) point / timestamp supervision with pseudo-label
expansion, and (c) multi-iteration self-training with an ensemble teacher. A structural
prior (hits alternate at a beat) is a strong free signal in racket sports.

### Cited Findings
- **Count The Notes / CountEM** (arXiv 2511.14250, Nov 2025): onset detector trained
  from per-pitch note counts in a window. E-step: top-K peaks of the current posterior
  become labels (keep only if the count histogram gets closer); M-step: BCE training; 5
  iterations; pre-trained on synthetic data first. MAESTRO onset F1 (50 ms): full
  supervision 95.8; counts per 30 s 94.1; per 60 s 93.9; per full track 91.3. Project
  page yoni-yaffe.github.io/count-the-notes; code license not stated. **Verified.** —
  [arXiv 2511.14250](https://arxiv.org/html/2511.14250v1)
  - How we would use it: hits inside a rally. K comes from a noisy count (ball-track kinks
    or alternating audio peaks); initialisation from the energy-peak detector (E1). The
    full-track result (91.3) suggests even coarse counts work.
- **Weakly-Supervised Temporal Localization via Occurrence Count Learning** (Schroeter,
  Sidorov, Marshall, ICML 2019): counts as the only labels; localisation learned as a
  by-product; comparable to fully supervised methods on drum-hit and piano-onset
  detection. **Not verified.** — [PMLR](https://proceedings.mlr.press/v97/schroeter19a.html)
- **Point-supervised skeleton action segmentation** (arXiv 2603.06201, 2026): one point
  per action segment and per background segment; pseudo-labels expanded from points
  train an MS-TCN. **Not verified.** — [arXiv 2603.06201](https://arxiv.org/html/2603.06201)
  - How we would use it: if we label hits, label one frame per hit (a click while
    scrubbing), not intervals.
- Earlier timestamp-supervision work (Li, Abu Farha, Gall 2021; EM-TSS / EM-Gen 2022
  handles skipped segments) is the base of the above. **Not verified.** —
  [arXiv 2103.06669](https://arxiv.org/pdf/2103.06669), [arXiv 2207.10137](https://arxiv.org/pdf/2207.10137)
  - EM-Gen's "annotator skipped a segment" setting is our fault situation (the marks skip
    faults).
- **Temporal Feature Distillation for Label-Efficient PES** (Xu, Wei, Wells, Aryal;
  arXiv 2607.10998, ACM MM 2026): semi-supervised PES; DINO-style self-distillation fails
  because it suppresses motion cues, so they align temporally informative backbone
  features, with a supervised warm-up; adds a Transformer Gate Shift module for ViTs.
  +4.54 mAP over the best competitor at 10 % labels on FSPerf; with 80 % labels matches
  100 % supervision on 2 of 4 datasets. Code not given. **Verified (abstract).** —
  [arXiv 2607.10998](https://arxiv.org/abs/2607.10998)
- **DCASE 2024 Task 4** (SED with heterogeneous datasets and potentially missing labels):
  baseline CRNN on BEATs features; winner CP-JKU fine-tuned BEATs, ATST, PaSST, ensembled
  them to pseudo-label, then trained a second iteration: +25.9 % relative PSDS1 (DESED),
  +2.7 % mpAUC (MAESTRO). **Not verified.** — [Task overview arXiv 2406.08056](https://arxiv.org/html/2406.08056v1),
  [CP-JKU arXiv 2408.00791](https://arxiv.org/pdf/2408.00791)
  - How we would use it: ideas 2 and 4 (masked loss for unlabelled zones; ensemble
    pseudo-labels on unmarked matches).
- **Beat This!** (Foscarin, Schlüter, Widmer, ISMIR 2024): beat tracker without DBN
  post-processing; shift-tolerant weighted BCE that forgives small annotation offsets;
  beats BCE > Dice and Focal. Code CPJKU/beat_this (license not checked). **Not verified.** —
  [arXiv 2407.21658](https://arxiv.org/pdf/2407.21658)
- **RallyArb** (in 2610.38042): candidate hits from wrist-speed peaks, bounces from
  parabola fits; a dynamic program enforces hit / bounce alternation at a per-clip beat.
  **Verified.** — [arXiv 2610.38042](https://arxiv.org/html/2610.38042)
- **Tennis hit sync via A/V** (Amazon Prime Video): separate audio and video hit
  detectors; a missing visual hit near an audio hit flags A/V desync. Supervised.
  **Not verified.** — [Amazon Science PDF](https://cdn.amazon.science/f2/d9/f482f9f6407694338db069ed4803/detection-of-audio-video-synchronization-errors-via-event-detection.pdf)

### Inferences
- Audio-visual co-occurrence as pseudo-labels: a hit is credible when an audio onset
  coincides (within about 1-2 frames, after a fixed A/V offset) with a ball-track kink
  (E17a) or a wrist-speed peak. Train each modality on the other's confident events
  (co-training). Our 4K60 + stereo makes this better than in broadcast video.
- The "hits alternate near / far" rule plus stereo level (H6, H22) is a two-speaker
  diarisation problem. Speaker diarisation models (e.g. pyannote; not checked in this
  session) solve "who speaks when" with overlaps; the analogue is "who hits when".
- A rally of N seconds has roughly N / 1.0-1.5 hits in amateur tennis (our own
  estimate, not from a source). Use it only as a soft prior for K.

### Gaps
- I found no sports paper that learns hits from rally intervals only.
- No source gives the count-supervision accuracy when counts are themselves noisy.

---

## Q4. Domain adaptation / generalisation to a new venue or camera

### Takeaway
No racket-sport paper solves new-venue generalisation. The best transferable tools come
from audio (DCASE unseen-device work: Freq-MixStyle, impulse-response augmentation) and
from sports evidence that camera view, not the model, dominates transfer. Camera-invariant
inputs (pose and ball in court coordinates) and per-match self-training are the
practical routes.

### Cited Findings
- Spotters trained on broadcast tennis are "precise on broadcast footage but nearly
  silent on phone and court-level footage"; rankings of detectors change with viewpoint
  (2610.38042). **Verified.** — [arXiv 2610.38042](https://arxiv.org/html/2610.38042)
- Action spotting models trained on professional broadcasts transfer poorly to amateur
  AI-piloted cameras (Cabado et al., CVPRW 2024). **Not verified.** —
  [CVPRW 2024](https://openaccess.thecvf.com/content/CVPR2024W/CVsports/papers/Cabado_Beyond_the_Premier_Assessing_Action_Spotting_Transfer_Capability_Across_Diverse_CVPRW_2024_paper.pdf)
- **Device impulse response augmentation** (Morocutti et al., EUSIPCO 2023): unseen
  devices showed gaps up to 15 accuracy points in DCASE 2022; DIR alone is about as good
  as Freq-MixStyle; the two together give a new SOTA on unseen devices. **Not verified.** —
  [arXiv 2305.07499](https://arxiv.org/html/2305.07499v2)
- DCASE 2025 low-complexity systems use time rolling, Freq-MixStyle and DIR convolution
  (MicIRP impulse responses) together with distillation (2507.19557). **Verified.** —
  [arXiv 2507.19557](https://arxiv.org/html/2507.19557v1)
- **Test-time adaptation for audio under background noise** (arXiv 2507.15523, 2025):
  TENT (BN statistics + entropy) and another TTA method had *higher* error after
  adaptation than without on one noisy test set. **Not verified.** —
  [arXiv 2507.15523](https://arxiv.org/html/2507.15523v1)
- UMEG-Net and "Skeletons to Pixels" show that pose / object-keypoint inputs beat RGB
  in low-data regimes (Q8); pose is also less sensitive to venue appearance (inference).

### Inferences
- Cheapest test: per-match z-score of every feature (mel bands, DINOv2 PCA dims). This is
  "instance normalisation over the match" and costs nothing at inference (we process the
  full match offline). Compare with and without on m1030.
- Room acoustics differ by venue (hall reverb vs open air). Convolve training audio with
  public room impulse responses plus phone mic responses; add Freq-MixStyle in the mel
  front end.
- For the image branch, DINOv2 embeddings encode the venue. Options: subtract the
  per-match mean embedding; or use features of crops in court coordinates (player boxes
  mapped by the homography) instead of the full keyframe.
- Self-training on the new match itself (transductive): run the model, keep the very
  confident rally / idle seconds of this match, fine-tune only the last layer for a few
  steps, re-run. Matches one-at-a-time offline processing in the app.

### Gaps
- No racket-sport domain adaptation paper found (2024-2026).
- No numbers for Freq-MixStyle on sound *event* detection (only scene classification).

---

## Q5. Active learning and human-in-the-loop correction

### Takeaway
Active learning for temporal segmentation works with tiny label budgets, and the best
2026 method queries exactly the boundaries. Corrections from users can become training
labels, and per-video online fine-tuning from corrections reduces later corrections.

### Cited Findings
- **Two-stage active learning for TAS** (Su, Elhamifar, ECCV 2024): pick informative
  videos, then a few frames inside each; 95 % of full-supervision performance with
  0.35 % labelled frames (project page claim). **Not verified.** —
  [project page](https://yuhaosu.github.io/projects/al-tas/),
  [ECCV](https://mlanthology.org/eccv/2024/su2024eccv-twostage)
- **B-ACT: Boundary-Centric Clip-Budgeted Active Learning for TAS** (Helvaci, Cheung;
  arXiv 2604.15173, Apr / Jun 2026): rank videos by uncertainty, then pick top-K predicted
  transitions by a boundary score (neighbourhood uncertainty, class ambiguity, temporal
  dynamics); labels only at boundary frames; trains on boundary-centred clips. Beats AL
  baselines under sparse budgets, mostly on Edit and F1. No numbers on the abstract page;
  no code link. **Verified (abstract).** — [arXiv 2604.15173](https://arxiv.org/abs/2604.15173)
- **Live Interactive Training (LIT)** (Yang et al., Cornell; arXiv 2603.26929, Mar 2026):
  each correction trains a 35K-parameter LoRA at inference (about 0.5 s); 18-34 % fewer
  corrections on 4 video segmentation benchmarks (simulated clicks); 22 % less annotation
  time; user study (6 people) 42 % fewer corrections. Project page only.
  **Verified.** — [arXiv 2603.26929](https://arxiv.org/html/2603.26929v1)
- **OmViD** (ICCVW 2025): active learning chooses the annotation *type* per video (tag,
  point, scribble, box). **Not verified.** — [arXiv 2508.13983](https://arxiv.org/html/2508.13983v1)
- A 2026 review warns that most interactive methods are tested with simulated clicks,
  not recorded human sessions. **Not verified.** — [arXiv 2610.20396](https://arxiv.org/pdf/2610.20396)

### Inferences
- In BananaShot the user already does boundary-centric labelling: each moved start / end
  is a boundary label, each deleted suggestion is a hard negative, each added point is a
  missed positive, and each untouched suggestion is a weak positive (users skip checks).
  Store these with the features (not the video) if users consent.
- Ask for the corrections that matter most: show the user first the 5 points with the
  most uncertain boundaries or the most uncertain "is this a point?" (uncertainty
  sampling). After those, re-run with the per-match adapted head (LIT idea).
- Untouched suggestions are biased labels. Weight them lower than explicit corrections.

### Gaps
- No paper on active learning for sports event spotting found.
- No real-user study of correction behaviour in video editing tools found.

---

## Q6. Distillation from big models / VLMs into small event models; VLM as annotator

### Takeaway
Distillation works when the teacher is good on the target domain. VLMs are cheap but
coarse annotators of fast events (about 0.1 s off, F1 0.26-0.59 for hits). Better
teachers for us are ensembles of our own feature models or pose / skeleton models.

### Cited Findings
- **VLM annotator accuracy and cost on tennis** (2610.38042): input 640 px frames at
  about 12 fps, 50-frame windows (Gemini) or 32 (Qwen), frame index burned into each
  image. Test pooled bounce / hit F1: Gemini 0.406 / 0.593; Qwen3-VL-235B-A22B 0.190 /
  0.257. Gemini bounce F1 falls to 0.195 at 0.04 s tolerance. Test pass cost 2.33 USD.
  **Verified.** — [arXiv 2610.38042](https://arxiv.org/html/2610.38042)
- **Zero-shot multimodal event spotting in soccer** (Kamal et al., ISM 2026; arXiv
  2610.37583): overlapping clips as a visual storyboard + commentary transcript into a
  general multimodal model; F1@5s 72.0 % on 3 matches (130 events); beats supervised
  CALF / NetVLAD++ cross-dataset; storyboard cuts inference cost by 72 %. Model not named
  on the abstract page. **Verified (abstract).** — [arXiv 2610.37583](https://arxiv.org/abs/2610.37583)
- **Do We Need Large VLMs for Spotting Soccer Actions?** (2025): text-only LLM on
  commentary windows comes close to video spotters for goals, cards, substitutions.
  Not applicable (no commentary in amateur video). **Not verified.** —
  [arXiv 2506.17144](https://arxiv.org/html/2506.17144v2)
- **Skeletons to Pixels** (NUS dissertation, arXiv 2604.22839, Apr 2026): skeleton teacher
  (GCN + BiGRU on HRNet poses, semi-supervised pre-training) distils into RGB and
  optical-flow students by feature matching (AMD-FED) and agreement-weighted prediction
  distillation (AWD). F3Set-Tennis subset, 100 clips: Edit 83.8, event F1 30.4, against
  best RGB baseline 59.3 / 14.9 and F3ED 58.9 / 12.2. No code; no size or speed.
  **Verified.** — [arXiv 2604.22839](https://arxiv.org/html/2604.22839v1)
- **UMEG-Net** (AAAI 2026; new facts): 100-clip few-shot F1 / Edit: F3Set-Tennis 9.4 / 31.7
  (distilled 12.5 / 40.7); ShuttleSet 49.2 / 64.0 (distilled 59.1 / 69.0); E2E-Spot 200MF
  2.6 / 11.1 and 35.6 / 50.3; T-DEED 200MF 1.0 / 4.2 and 33.8 / 41.7. UMEG-Net 2.2 M params.
  Inputs: HRNet poses, YOLOv8 player and ball, court corners (TrackNetV3 for shuttle).
  Code github.com/LZYAndy/UMEG-Net (license not stated). **Verified.** —
  [arXiv 2511.14186](https://arxiv.org/html/2511.14186v1)
  - Note: UMEG-Net's own pipeline uses YOLOv8 (AGPL). We would swap in our own detectors.
- **DCASE 2025 low-complexity distillation** (Li et al., NTU; arXiv 2507.19557): 4 teachers
  (2 PaSST, 2 CP-ResNet, each a soup of top-5 checkpoints) -> CP-Mobile student, 61K
  params, 17M MACs; loss = 1.0 KL(T = 2) + 0.1 feature matching (direct MSE with 1x1
  adapters, or Gram-matrix) + 0.05 CE; 58.8-59.3 % dev accuracy. Inference repo
  HaoWLee/dcase2025_task1_inference (license not stated). **Verified.** —
  [arXiv 2507.19557](https://arxiv.org/html/2507.19557v1)
- Multimodal-LLM annotation cost study (non-sports, TikTok videos): a 2x8 frame grid
  matched full-video Gemini accuracy (0.870, kappa 0.860 on 100 videos) at about 15 % of
  the token cost. **Not verified.** — [arXiv 2610.00809](https://arxiv.org/pdf/2610.00809)

### Inferences
- VLM as lab annotator: useful for semantic, slow questions on short candidate windows
  (fault vs let vs rally, who won, stroke type), with frame indices burned in. Not for
  timing. Use a frame grid (2x8) per candidate to cut cost.
- For an on-device model, the teacher should be (a) an ensemble of our leave-one-out
  models with big backbones, or (b) a pose / ball model; the student keeps only cheap
  inputs (audio + T1 keyframes). This is the DCASE recipe.

### Gaps
- No paper reports a VLM labelling full amateur racket matches end to end with cost per
  hour of video.
- The name "Gemini 3.8 Flash" is as printed in 2610.38042; I did not check it.

---

## Q7. Video LLM temporal grounding ("find when each rally starts") in 2026

### Takeaway
Grounding of one described moment in a short clip is now decent (8B models about 56-59
mIoU on Charades-STA), but accuracy collapses with sparse frames and long videos. Finding
150 rallies in a 90-minute match is far outside what these models are tested on.

### Cited Findings
- **TimeLens2** (Zhu et al., Nanjing U. / Shanghai AI Lab; arXiv 2607.17423, Jul 2026):
  2B / 4B / 8B fine-tuned from Qwen3-VL; average mIoU over 7 benchmarks 44.5 / 47.7 /
  48.0 (+14.2 / +13.0 / +18.1 over the base models); Charades-STA 8B R1@0.5 68.0, mIoU
  58.6. Trained on TimeLens2-93K (YouTube) + SFT + GRPO RL. License not stated. No
  results by video length. **Verified.** — [HF paper page](https://huggingface.co/papers/2607.17423.md)
- **The Visual Bottleneck** (Zhang, Madikeri; arXiv 2607.24570, Jul 2026): Qwen3-VL-8B
  drops from 56.0 % to 22.3 % temporal mIoU with 16 frames; tuning the last 3 ViT layers
  gives 68.8 %; a fine-tuned 2B beats zero-shot 8B. **Verified (abstract).** —
  [arXiv 2607.24570](https://arxiv.org/abs/2607.24570)
- Hour-long grounding: padding Charades clips with unrelated footage drops Qwen3.5-9B
  mIoU from 0.572 to 0.247 at 10 min and 0.183 at 20 min. **Not verified.** —
  [arXiv 2606.12300](https://arxiv.org/html/2606.12300v1)
- TimeThink (2026): zero-shot Charades-STA 55.3 mIoU for a 7B model (Qwen2.5-VL-7B
  43.6). **Not verified.** — [arXiv 2607.05089](https://arxiv.org/pdf/2607.05089)

### Inferences
- A video LLM is not usable for rally boundaries on a laptop: it needs dense frames
  (cost), it is weak at long range, and our GRU is already about 0.5 s accurate.
- It may help in the lab as a verifier of a few uncertain candidates (idea 9).

### Gaps
- No grounding benchmark with many repeated, near-identical events (like rallies).

---

## Q8. Few-shot, prototype and template matching (serve detection by DTW, etc.)

### Takeaway
Few-shot event spotting works much better on pose / keypoint graphs than on RGB.
Pure DTW template matching is used in practice for serves but with about 200 templates
and no published accuracy.

### Cited Findings
- **Large-scale 3D pose of pro tennis serves** (Wang et al., Univ. of Virginia; CVBW 2026
  workshop): RTMDet + RTMPose + MotionBERT; serves found by DTW on joint-angle
  trajectories against a library of about 200 labelled serves, with a cross-validated
  distance threshold to separate serves from smashes, returns and between-point movement
  (no accuracy given). 5,966 US Open serves. A random forest identifies the player from
  joint-angle trajectories with 99.2 % accuracy (109 players; chance 10.6 %). Code and
  data: github.com/jasnwag/tennis_serve_dataset (license not checked). **Verified (PDF).** —
  [CVBW 2026 paper](https://cvbw2026.github.io/assets/papers/11.pdf)
  - How we would use it: (a) DTW on the server's wrist and shoulder trajectory as a cheap
    serve detector with templates mined from our own marked point starts (we have 1100
    point starts = 1100 second / first serves, no manual labels); (b) "kinematic
    fingerprint": cluster the serve motions in a match into 2 (singles) or 4 (doubles)
    players to tell who serves, a second signal next to shirt colour (E11).
- **Video Pose Distillation** (Hong et al., ICCV 2021): few-shot tennis swing detection with
  5 examples per class, BiGRU on distilled pose features; DTW nearest-neighbour is only a
  baseline. **Not verified** (older work, missed by the old report). —
  [arXiv 2109.01305](https://arxiv.org/pdf/2109.01305)
- UMEG-Net and Skeletons to Pixels (Q6): with 50-100 clips, skeleton / graph models beat
  RGB spotters by 2-3x in event F1. **Verified.**

### Inferences
- Our marked starts give free serve templates: the 2 s before each start contains the
  serve (the start is at the second serve when there was a fault). A first test: DTW or a
  1-nearest-neighbour on pose windows, leave-one-match-out, to detect serve attempts
  inside the 30 s before each start (E9 / E10).

### Gaps
- No accuracy number for DTW serve detection in any source found.

---

## Cross-domain transfer (summary of ideas from other fields)

| Field | Method | Transfer to us | Source |
|---|---|---|---|
| Heart sound (PCG) segmentation | Logistic regression emissions + hidden semi-Markov model with state durations | Duration-aware rally / gap / fault decoding (idea 1) | [PhysioNet](https://physionet.org/content/hss/1.0/) (not verified) |
| Music transcription | CountEM: counts -> top-K peaks -> EM | Hit labels from noisy hit counts (idea 6) | [arXiv 2511.14250](https://arxiv.org/html/2511.14250v1) (verified) |
| Music beat tracking | Shift-tolerant loss; tempo prior | Hits at a rally "beat"; tolerant training on noisy hit times | [arXiv 2407.21658](https://arxiv.org/pdf/2407.21658) (not verified) |
| Acoustic scene classification | Freq-MixStyle, device impulse responses, KD to 61K-param students | New venue = new device + room; tiny CPU student (ideas 3, 10) | [arXiv 2305.07499](https://arxiv.org/html/2305.07499v2), [arXiv 2507.19557](https://arxiv.org/html/2507.19557v1) |
| Sound event detection (DCASE T4) | Masked loss for missing labels; ensemble pseudo-labels, 2nd iteration | Fault zones; unlabeled matches (ideas 2, 4) | [arXiv 2406.08056](https://arxiv.org/html/2406.08056v1), [arXiv 2408.00791](https://arxiv.org/pdf/2408.00791) (not verified) |
| Interactive video object segmentation | LoRA update per correction (LIT) | Per-match head update after user fixes (idea 5) | [arXiv 2603.26929](https://arxiv.org/html/2603.26929v1) (verified) |
| Speech VAD / diarisation | Hangover / hysteresis; "who speaks when" with overlap | Rally vs not (already hysteresis); "who hits when" from stereo (inference only, no source opened) | - |
| Soccer tracking-data spotting (SoccerNet 2026) | Per-entity slot tensors + Mamba + frozen frame embedding | Near / far player + ball slots in court meters (E5, E16) | [arXiv 2607.07320](https://arxiv.org/html/2607.07320v1) (verified) |

---

## Full source list

Event spotting, datasets
- Can Event Detectors Leave the Broadcast Camera? (2026): https://arxiv.org/html/2610.38042 (opened); data/evaluator: https://github.com/David-dsv/tennis-bounce-hit-benchmark (not opened)
- MFS / MSAGSM + TTA dataset (2025): https://arxiv.org/html/2507.07381v3 (opened)
- Long-range dependency and class imbalance PES (2025): https://arxiv.org/html/2503.00147 (opened)
- SoccerNet 2026 results: https://arxiv.org/html/2607.07320v1 (opened)
- SoccerNet 2026 PCBAS participant reports: https://arxiv.org/pdf/2606.09679 , https://arxiv.org/pdf/2606.28389 , https://arxiv.org/pdf/2608.01696 (not opened)
- Extended OpenTTGames (2025): https://arxiv.org/html/2512.19327v2 (opened); https://github.com/moamal01/table_tennis_data
- BFMD badminton (2026): https://arxiv.org/abs/2603.25533 (opened)
- Padel multi-modal (CVPRW 2024): https://openaccess.thecvf.com/content/CVPR2024W/CVsports/papers/Decorte_Multi-Modal_Hit_Detection_and_Positional_Analysis_in_Padel_Competitions_CVPRW_2024_paper.pdf (search summary)
- Table tennis AV self-supervision (MMSports 2024): https://api.crossref.org/works/10.1145%2F3689061.3689064 (search summary)
- Sports event detection survey (2025): https://arxiv.org/html/2505.03991v2 (search summary)
- Beyond the Premier (CVPRW 2024): https://openaccess.thecvf.com/content/CVPR2024W/CVsports/papers/Cabado_Beyond_the_Premier_Assessing_Action_Spotting_Transfer_Capability_Across_Diverse_CVPRW_2024_paper.pdf (search summary)

Temporal action segmentation
- BaFormer (NeurIPS 2024): https://arxiv.org/html/2405.15995v1 ; https://proceedings.neurips.cc/paper_files/paper/2024/hash/42770daf4a3384b712ea9c36e9279998-Abstract.html (search summary)
- EAST (2025): https://arxiv.org/html/2503.06316v1 (search summary)
- Video Mamba Suite: https://arxiv.org/pdf/2403.09626 (search summary)
- MS-Temba (2025): https://arxiv.org/html/2501.06138v1 (search summary)
- LR-HSMM heart sound segmentation (2016): https://physionet.org/content/hss/1.0/ ; https://pubmed.ncbi.nlm.nih.gov/26340769/ (search summary)

Weak labels, self-training
- Count The Notes / CountEM (2025): https://arxiv.org/html/2511.14250v1 (opened)
- Occurrence count learning (ICML 2019): https://proceedings.mlr.press/v97/schroeter19a.html (search summary)
- Point-supervised skeleton action segmentation (2026): https://arxiv.org/html/2603.06201 (search summary)
- Timestamp supervision: https://arxiv.org/pdf/2103.06669 ; EM-Gen: https://arxiv.org/pdf/2207.10137 ; robust: https://arxiv.org/pdf/2210.06501 (search summary)
- AAPL point-level TAL (AAAI 2025): https://ojs.aaai.org/index.php/AAAI/article/view/33037/35192 (search summary)
- Temporal Feature Distillation for label-efficient PES (ACM MM 2026): https://arxiv.org/abs/2607.10998 (opened)
- DCASE 2024 Task 4 overview: https://arxiv.org/html/2406.08056v1 ; CP-JKU: https://arxiv.org/pdf/2408.00791 (search summary)
- Beat This! (ISMIR 2024): https://arxiv.org/pdf/2407.21658 ; https://pypi.org/project/beat-this/ (search summary)
- A/V hit sync (Amazon): https://cdn.amazon.science/f2/d9/f482f9f6407694338db069ed4803/detection-of-audio-video-synchronization-errors-via-event-detection.pdf (search summary)

Domain shift
- Device impulse response augmentation (EUSIPCO 2023): https://arxiv.org/html/2305.07499v2 (search summary)
- DCASE 2025 distillation + device generalisation: https://arxiv.org/html/2507.19557v1 (opened)
- TTA for audio under noise (2025): https://arxiv.org/html/2507.15523v1 (search summary)

Active learning, human in the loop
- Two-stage AL for TAS (ECCV 2024): https://yuhaosu.github.io/projects/al-tas/ ; https://mlanthology.org/eccv/2024/su2024eccv-twostage (search summary)
- B-ACT (2026): https://arxiv.org/abs/2604.15173 (opened)
- Live Interactive Training (2026): https://arxiv.org/html/2603.26929v1 (opened)
- OmViD (2025): https://arxiv.org/html/2508.13983v1 (search summary)
- Human corrections review (2026): https://arxiv.org/pdf/2610.20396 (search summary)

Distillation, VLMs, grounding
- Zero-shot multimodal soccer spotting (ISM 2026): https://arxiv.org/abs/2610.37583 (opened)
- Do We Need Large VLMs for Spotting Soccer Actions? (2025): https://arxiv.org/html/2506.17144v2 (search summary)
- Skeletons to Pixels (2026): https://arxiv.org/html/2604.22839v1 (opened)
- UMEG-Net (AAAI 2026): https://arxiv.org/html/2511.14186v1 (opened); https://github.com/LZYAndy/UMEG-Net
- MLLM annotation cost heuristics (2026): https://arxiv.org/pdf/2610.00809 (search summary)
- TimeLens2 (2026): https://huggingface.co/papers/2607.17423.md (opened); TimeLens: https://arxiv.org/html/2512.14698v2 (search summary)
- The Visual Bottleneck (2026): https://arxiv.org/abs/2607.24570 (opened)
- Hour-long grounding (2026): https://arxiv.org/html/2606.12300v1 (search summary)
- TimeThink (2026): https://arxiv.org/pdf/2607.05089 (search summary)

Few-shot, templates
- 3D pose of pro tennis serves, DTW serve segmentation (CVBW 2026): https://cvbw2026.github.io/assets/papers/11.pdf (opened); https://github.com/jasnwag/tennis_serve_dataset
- Video Pose Distillation (ICCV 2021): https://arxiv.org/pdf/2109.01305 (search summary)
