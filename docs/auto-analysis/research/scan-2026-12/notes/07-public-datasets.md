# Public datasets for amateur racket-sport video analysis (scan 2026-12-06)

Scope: datasets that are NEW or MISSED compared with section 4.2 of `rally-events-strokes.md` and section 7 of `ball-court-tracking.md`, plus new facts about datasets already listed. Datasets already listed with no new fact are not repeated.

Legend:
- "Verified" = I opened the primary page (dataset record, repo, paper) and read the fact there.
- "Not verified" = search snippet or secondary page only.
- "Labels only" = the annotation files are released, but the videos are not (you must get the video yourself, usually from YouTube, which has its own copyright).
- PERMISSIVE = the license allows commercial use (CC0, CC BY, MIT, BSD, Apache). Even then, if the video belongs to someone else (broadcaster, YouTube uploader), only the labels are clean. Legal review still applies.

## Ranked: most useful for us

### Takeaway
Two finds are both permissive and close to our needs. The first is the "Tennis Shot Side-View and Top-View" set: CC BY 4.0, videos included, 1080p 60 fps, ground-truth landing points. The second is the tennis bounce/hit benchmark: CC BY 4.0 labels and MIT code, with amateur phone and low-angle clips, but the videos are not included. PadelTracker100 has CC BY 4.0 labels, but the WPT owns its video. Most other new sets are broadcast, NC-licensed, or have no license.

### Cited Findings

| Rank | Dataset (year) | What it gives us | View | License (data / code) | Commercial? | Effort | Status |
|---|---|---|---|---|---|---|---|
| 1 | Tennis Shot Side-View and Top-View Data Set (Lai et al., Data in Brief 2024, Mendeley v2-v4) | 472 clips (236 side, 236 top) of forehands (straight and cross-court). CSV with the real landing point of every ball, measured from the doubles sideline and baseline (negative = out). Videos included, 12.42 GB. | Side view and drone top view, outdoor clay and indoor court, 1920x1080, 60 fps, self-recorded | CC BY 4.0 (Mendeley record) | YES (PERMISSIVE, videos included) | Low. Gives a ground truth for the landing point and in/out. No per-frame ball positions. | Verified [Mendeley](https://data.mendeley.com/datasets/75m8vz7jr2/2); fps/res from article ([PMC](https://pmc.ncbi.nlm.nih.gov/articles/PMC11068545/), via search snippet) |
| 2 | tennis-bounce-hit-benchmark (Soeiro-Vuong and Rochet, arXiv 2610.38042, Oct 2026) | 345 frame-level events (165 bounces, 180 hits) in 8 clips. Frozen dev/test split, confusion-aware event matcher, bootstrap intervals, blind re-annotation of 3 clips. | Mixed: broadcast, static amateur phone at a grazing angle (60 fps), fixed amateur indoor clay, elevated amateur outdoor clay, low-angle amateur grass, 25-60 fps | Data CC BY 4.0, code MIT (README) | YES for labels and code. Videos NOT included ("not licensed here"). | Low. Use the matcher and protocol to score our own hit/bounce detector. Rebuild the clips from SOURCES.md. | Verified [repo](https://github.com/David-dsv/tennis-bounce-hit-benchmark), [arXiv](https://arxiv.org/abs/2610.38042) |
| 3 | PadelTracker100 v2 (Data in Brief 2026, Zenodo) | About 99,900 frames from 2 WPT 2022 finals. Ball boxes in about 57,200 frames, 17-keypoint COCO pose for 4 players, player court positions in meters, 6 shot classes (backhand, forehand, smash, serve, dropshot, other). | Single fixed main camera, 7.6 m high, 15.5 m behind the glass. 1920x1080, 30 fps. | CC BY 4.0 (Zenodo). Videos NOT included. The authors state that WPT owns the original data. | Labels yes; video rights belong to WPT/YouTube | Medium. You must download the YouTube videos and align the frames. | Verified [Zenodo v2](https://zenodo.org/records/17020011), [paper](https://pmc.ncbi.nlm.nih.gov/articles/PMC12926558/) |
| 4 | RacketVision (AAAI 2026, arXiv 2511.17045) | 1,672 clips, 435,179 frames: tennis (431 games), badminton (461), table tennis (50 games / 780 clips). Per-frame ball x,y + visibility. Racket box + 5 keypoints. COCO files. Trajectory PKLs. Pretrained models. | Pro broadcast (YouTube), 1920x1080 | HF card: `mit`. Code: MIT (README). | Doubtful. MIT tag on clips cut from YouTube broadcasts. The tag cannot license broadcaster video. | Low to use for pre-training a ball tracker. 7.54 GB. | Verified [HF card](https://huggingface.co/datasets/linfeng302/RacketVision), [GitHub](https://github.com/OrcustD/RacketVision); per-sport counts from [arXiv](https://arxiv.org/html/2511.17045v2) (search snippet) |
| 5 | Tennis Player Actions Dataset for Human Pose Estimation (Data in Brief 2024), already listed. NEW FACT: license now confirmed. | 2,000 images, 500 each: backhand, forehand, ready_position, serve. COCO keypoints. | Self-recorded friend playing at Taipei Tennis Center | CC BY 4.0 (Mendeley) | YES (PERMISSIVE) | Low. Small. Useful for stroke-pose fine-tuning or as a check. | Verified [Mendeley](https://data.mendeley.com/datasets/nv3rpsxhhk/1) |
| 6 | tt_sounds: table tennis bounce sounds (Gossard et al., arXiv 2409.11760) | 3,396 racket-bounce samples (10 rackets, spin labels back/flat/top) + 777 table, 290 floor, 1,239 "other" (negatives such as pens, tennis balls). 44.1 kHz, Zoom H4n Pro directional mic 0.5-2 m. Manual onsets. 15 ms cuts and raw recordings. | Audio only, lab recording | CC BY-NC 4.0 | NO (non-commercial) | Low. Pre-train or compare an impact-sound classifier. | Verified [GitHub](https://github.com/cogsys-tuebingen/tt_sounds), [arXiv](https://arxiv.org/html/2409.11760v2) |
| 7 | Extended OpenTTGames (arXiv 2512.19327, Jan 2026) | 12 videos: stroke type (side, FH/BH, 8 techniques), body lean, foot status, rally-ending outcome per player (out, net, winner, no hit, double bounce, miss). 1,457 strokes, 282 rally endings (secondary). | Single fixed camera at the side of the table, 1920x1080, 120 fps, NO audio | CC BY-NC-SA 4.0 (annotations, "same as OpenTTGames") | NO | Medium. Only table tennis has rally outcome + fault-like labels. | Verified [arXiv](https://arxiv.org/html/2512.19327v2); counts from [secondary](https://www.themoonlight.io/review/extended-opentt-games-dataset-a-table-tennis-dataset-for-fine-grained-shot-type-and-point-outcome) |
| 8 | VGGSound | 200k+ 10 s YouTube clips, 309 classes. Includes "playing tennis", "playing table tennis", "playing badminton", "playing squash". | YouTube, mixed | Labels CC BY 4.0, "available to download for commercial/research purposes". Copyright of video "remains with the original owners". Media links no longer offered. | Labels yes; audio belongs to YouTube owners | Medium (re-download from YouTube). Weak clip-level labels only. | Verified [VGG page](https://www.robots.ox.ac.uk/~vgg/data/vggsound/); class names from [HF README](https://huggingface.co/datasets/mteb/VGGSound/blob/main/README.md) |
| 9 | VNL-STES volleyball (CVPRW 2025) | 8 full games, 1,028 rally videos, 6,137 events (serve, receive, set, spike, block, score) with frame time + x,y. Rallies cut by court keypoints. | VNL broadcast-style, 1080p, 25 fps | Not stated. Footage "sourced with permission from Volleyball World". | Unknown, treat NO | Medium. Template for "score" event and rally clips. | Verified [project page](https://hoangqnguyen.github.io/stes) |

### Inferences
- Rank 1 is the only find that is permissive, has video, has 60 fps, and has ground truth for the landing point. It fits our "landing point" and "in/out" tasks as a test set. It does not match our behind-the-baseline view. We still need our own calibration check.
- Rank 2 is the best tool to evaluate our hit/bounce detector against a public protocol. We can apply its matcher to our own clips and report numbers that others can compare.
- Rank 3 plus our padel matches (if any) is the only reasonable padel start. The labels are clean (CC BY 4.0). The pixels are WPT's, so use them only for pre-training and comparison under the earlier rule.
- No permissive public dataset has serve-fault labels, rally winners for tennis, or racket-hit audio for tennis. This confirms the earlier conclusion: our own labels are the main source.

### Gaps
- Players' level in rank 1 (amateur or club) is not stated. The camera device is not stated on the Mendeley page.
- In rank 2, the exact sources of the 8 clips are in SOURCES.md, which I did not read. Some are probably YouTube.

## Q1. New tennis datasets 2024-2026 (beyond the known list)

### Takeaway
Most new tennis sets in 2025-2026 are large, broadcast-only, and built for VLM/QA (TRACE/TennisVAR, TennisTV, TennisVL already known). They have no data license. The only new amateur-relevant tennis sets are the bounce/hit benchmark (CC BY 4.0 labels), the side/top-view landing set (CC BY 4.0), and an MIT CSAIL egocentric + 5 fixed-camera set (not yet released).

### Cited Findings
- tennis-bounce-hit-benchmark: 8 clips with these splits and views: tennis_demo3 (dev, broadcast oblique pro, 50 fps); felix (dev, static phone grazing angle amateur, 60 fps); clay_am_40s (dev, fixed indoor clay amateur, 60 fps); hard_pro_40s (dev, court-level practice pro, near only, 60 fps); clay_pro_40s (test, broadcast clay, 25 fps); clay_am2_40s (test, elevated fixed outdoor clay amateur, 59.94 fps); grass_pro_40s (test, broadcast compilation, 60 fps); grass_am_40s (test, low-angle amateur grass, near only, 60 fps). 345 events = 165 bounces + 180 hits. Data CC BY 4.0, code MIT. Source videos "are not included and not licensed here". Verified — [GitHub](https://github.com/David-dsv/tennis-bounce-hit-benchmark)
- The paper (submitted 27 Oct 2026) reports that, on the rally-only view, the matcher's agreement is 1.000 bounce F1 and 0.957 hit F1 over 97 events (blind second annotation). Not verified in the full text; abstract/search summary — [arXiv 2610.38042](https://arxiv.org/abs/2610.38042)
- The same search summary says E2E-Spot tennis (Hong et al., ECCV 2022) covers 28 US Open and Wimbledon broadcast matches with frame-accurate bounce, swing and serve contacts for the near and far court. Not verified — [arXiv 2610.38042 search summary](https://arxiv.org/pdf/2610.38042). The E2E-Spot code is BSD-3-Clause (verified); the tennis data README was not read — [jhong93/spot](https://github.com/jhong93/spot)
- An AGPL-3.0-tagged HF repack of the E2E-Spot tennis data exists in SoccerNet format (about 1.5 GB, label example `near_court_serve`). Verified — [HF OpenSportsLab](https://huggingface.co/datasets/OpenSportsLab/soccernetpro-localization-tennis)
- Tennis Shot Side-View and Top-View: CC BY 4.0, published 16 Feb 2024, 472 clips, outdoor clay + indoor, landing point CSVs, 12.42 GB. Verified — [Mendeley v2](https://data.mendeley.com/datasets/75m8vz7jr2/2). 1920x1080, 60 fps, top view from aerial camera (drone). Search snippet of the article — [PMC11068545](https://pmc.ncbi.nlm.nih.gov/articles/PMC11068545/). The repository is now at version 4 — [Mendeley v4](https://data.mendeley.com/datasets/75m8vz7jr2/4) (search result; not opened)
- TRACE (with TennisVAR, arXiv 2608.12920, 13 Aug 2026): 11,189 rally videos, 41,485 stroke events anchored at racket-ball contact frames, 25,429 tactical units, 11,189 QA pairs. Source, release status and data license not stated on the abstract page. Verified — [arXiv](https://arxiv.org/abs/2608.12920); project page [whynotgit2025.github.io/TennisVAR](https://whynotgit2025.github.io/TennisVAR/) (not opened)
- TennisTV (arXiv 2509.15602): MLLM benchmark, 8 subtasks, 2,527 questions, includes point winner and hit outcome. Derived from F3Set (broadcast). Not verified (search snippet) — [arXiv](https://arxiv.org/html/2509.15602)
- Egocentric tennis (Braicu, DelPreto, ..., Rus, MIT CSAIL; arXiv 2610.37619, 27 Oct 2026): egocentric video synchronized with 5 fixed external videos; labels include contact times, stroke type (FH/BH), estimated global positions; tasks include 3D ball localization. Size, fps, license and download not stated; project page says the paper is "forthcoming". Verified — [arXiv](https://arxiv.org/abs/2610.37619), [project](https://tennis-vision.csail.mit.edu)
- NVIDIA Sports Intelligence Playbooks publish a tennis VLM checkpoint (NVIDIA-NemotronLabs-AI-for-Media-Sports-Tennis). Training data is in-house: about 1.31M QA pairs from 43k point clips of 239 matches, not redistributed. A public tennis annotation guideline (point-based, 5-minute segments, "Game Context" + "Point Annotation" phases) and sample JSON for 2 matches (20 points) are public. Verified for the tennis page — [NVIDIA tennis page](https://nvidia.github.io/sports-intelligence-playbooks/latest/multimodal/sports/tennis.html); guideline — [PDF](https://nvidia.github.io/sports-intelligence-playbooks/latest/Tennis_Annotation_Guideline.pdf) (not opened; search summary)
- Dryad "A high-quality sport ball dataset annotation based on videos" (Zou and Liu, BUPT, 30 Apr 2026): ball boxes for football, tennis, table tennis, over 10,000 targets per sport, Ultralytics format. Labels CC0 (9.14 MB total). Videos on Zenodo under CC BY-NC-ND 4.0. Source: published online or competition videos. Verified — [Dryad](https://datadryad.org/dataset/doi:10.5061/dryad.3bk3j9m13)

### Inferences
- The bounce/hit benchmark has a clear license and amateur views, so it is better than F3Set or TennisVL for checking our detector. It is too small to train on.
- The Dryad set has CC0 labels but NC-ND images, so in practice it is non-commercial for training.
- The NVIDIA annotation guideline is a free template for our own point-level labeling schema (game context + point annotation). Worth reading before we design our labeling tool.

### Gaps
- License of the E2E-Spot tennis labels: the `data/` README was not read.
- Whether TRACE and the MIT egocentric set will be released, and under what license.
- No new tennis dataset with serve-fault labels was found.

## Q2. Adjacent sports with fixed or amateur cameras (padel, pickleball, badminton, table tennis, volleyball, squash)

### Takeaway
Padel: PadelTracker100 (CC BY 4.0 labels, fixed camera, pose + shots) is the main public set; the Decorte CVPRW 2024 padel set (fixed camera, 5 h 28 m, hit labels) has no hosting link found. Pickleball: only Roboflow image sets. Badminton: many sets, mostly broadcast and with no clear data license. VideoBadminton has a view like ours (behind the baseline, elevated, 60 fps) but is not released. Table tennis: Extended OpenTT has rally outcomes but is NC. Volleyball: VNL-STES has rally clips and a "score" event.

### Cited Findings
- PadelTracker100 v2: CC BY 4.0, 69.8 MB labels (labels.zip, notebook, scripts.zip), 1920x1080 at 30 fps, published 6 Feb 2025, modified 1 Sep 2025, DOI 10.5281/zenodo.17020011. Verified — [Zenodo v2](https://zenodo.org/records/17020011). The v1 record was 7.1 GB (it likely held images). Verified — [Zenodo v1](https://zenodo.org/records/14653706)
- PadelTracker100 details: women's final 45,934 frames, men's 53,953; ball present in 37,904 + 19,320 frames; ball labels come from 3,000 hand-labeled frames + iterative YOLOv8 with manual false-positive removal; pose by YOLOv8x + ViTPose-L with expert review; shot frames about 40,135; camera 7.6 m high, 15.5 m behind glass; videos posted by WPT on YouTube and not included. The text and table disagree slightly (64.91% vs 64.19% no-ball). Verified — [PMC12926558](https://pmc.ncbi.nlm.nih.gov/articles/PMC12926558/)
- Decorte et al. (CVPRW 2024, Ghent): open dataset of padel rallies, 5 h 28 min, highlights + 2 full matches, fixed camera, hit and player-ball interaction labels; audio hit detection F1 92% (search summary). No download link found. Not verified — [CVF](https://openaccess.thecvf.com/content/CVPR2024W/CVsports/html/Decorte_Multi-Modal_Hit_Detection_and_Positional_Analysis_in_Padel_Competitions_CVPRW_2024_paper.html)
- Roboflow Universe padel sets listed as CC BY 4.0 (search listing): padel-detection-5, specificview_padel_ball, Beast Padel, padel-field-detection. No descriptions, counts or camera info. Not verified — [padel-detection-5](https://universe.roboflow.com/padel-rbqpp/padel-detection-5), [specificview_padel_ball](https://universe.roboflow.com/padelballdataset/specificview_padel_ball), [padel-field-detection](https://universe.roboflow.com/moin-exnkz/padel-field-detection)
- Pickleball: no arXiv dataset found. Roboflow "Ball-tracker" (ball-tracking-vcxpr) is a pickleball set listed CC BY 4.0. Not verified — [Roboflow](https://universe.roboflow.com/ball-tracking-vcxpr/ball-tracker-pczbl)
- ShuttleSet (KDD 2023): 44 matches (2018-2021), 104 sets, 3,685 rallies, 36,492 strokes, stroke-level records, 27 top-ranked pro singles players (field list not read). Search summary — [arXiv 2306.04948](https://arxiv.org/pdf/2306.04948). The CoachAI-Projects repo is MIT; the page states no separate dataset terms. Verified — [GitHub](https://github.com/wywyWang/CoachAI-Projects)
- BFMD (CVSports 2026, arXiv 2603.25533): 19 broadcast matches (singles + doubles), 20+ h, 1,687 rallies, 16,751 hit events, shot types, shuttle trajectories, pose, per-hit captions. No release URL or license stated. Verified — [arXiv](https://arxiv.org/abs/2603.25533)
- FineBadminton (arXiv 2508.07554, Aug 2025): multi-level labels (actions, tactics, decision evaluation). Size, source and license not stated on the abstract page. Verified — [arXiv](https://arxiv.org/abs/2508.07554), [project](https://finebadminton.github.io/FineBadminton/) (not opened)
- VideoBadminton (arXiv 2403.12385): self-recorded, camera about 2 m behind the baseline, about 4.5 m high, tilted 30 degrees, 1280x960, 60 fps; 18 stroke classes, 7,822 clips, 145 min. Not released ("will make ... available for research purposes"). Verified — [arXiv](https://arxiv.org/html/2403.12385v2)
- MultiSenseBadminton (Scientific Data 2024): 7,763 swings, 25 players, wearable sensors (eye, body, EMG, foot pressure). Data license not seen. Not verified — [PMC](https://www.ncbi.nlm.nih.gov/pmc/articles/PMC10997636/)
- TrackNetV2 shuttle dataset: 26 broadcast videos at 1280x720, 30 fps; per-rally CSV with visibility + x,y; "a separate amateur set also exists"; hosted at an NCTU server; no license found. Not verified — [hackmd notes](https://hackmd.io/@TUIK/rJkRW54cU)
- Extended OpenTTGames: 12 videos (5 train, 7 test), 1920x1080, 120 fps, single fixed camera at the table side, no audio track; adds stroke type, posture, rally-ending outcome per player; annotations CC BY-NC-SA 4.0; access code at github.com/moamal01/table_tennis_data. Verified — [arXiv](https://arxiv.org/html/2512.19327v2)
- P2ANet: 2,721 untrimmed broadcast table tennis videos, 272 h; license not found. Not verified — [arXiv](https://arxiv.org/html/2207.12730v2)
- TTStroke-21: 129 self-recorded videos, 94 h (secondary); a later paper says such sets "often carry restrictive licenses". Not verified — search summary of [arXiv 2512.19327](https://arxiv.org/html/2512.19327v1)
- 1000 Rallies (arXiv 2606.25620, June 2026): event camera + 14 high-speed frame cameras at 200 fps; 1000+ rallies from amateurs to elite; 1 kHz pseudo ground truth for ball position, velocity, spin. No download or data license. Verified — [arXiv](https://arxiv.org/abs/2606.25620)
- TT4D (arXiv 2605.01234): 146 h, 45,946 broadcast games (2021-2024), 3D ball, spin, hit/bounce segmentation, 3D human meshes, racket stroke parameters. "We publish our dataset upon acceptance" (no URL yet). CC BY 4.0 on the page is the paper's license. Verified — [arXiv](https://arxiv.org/html/2605.01234v2)
- TTHQ (Kienzle et al., "Uplifting Table Tennis", WACV 2026): YouTube videos with 2D ball trajectories, table keypoints, spin labels. License and repo not found. Not verified — [arXiv](https://arxiv.org/abs/2511.20250), [project](https://kiedani.github.io/WACV2026)
- VNL-STES volleyball: see ranked table. Data at bit.ly/vnlvolley1, code github.com/hoangqnguyen/spot. Verified — [project](https://hoangqnguyen.github.io/stes)
- Squash: no public ball-tracking set found. CVBASE06 has squash stroke labels and rally vs. passive phase labels; its manual restricts use to scientific purposes. Not verified — [CVBASE06 manual](https://vision.fe.uni-lj.si/cvbase06/downloads/CVBASE06manual.pdf)

### Inferences
- Rally outcome (winner, out, net, double bounce) labels exist publicly only for table tennis (Extended OpenTT, NC) and as QA in tennis VLM sets (TennisTV, TRACE). None are permissive.
- VideoBadminton's view (behind baseline, elevated, 60 fps) is the closest to ours among all sets found. It is worth an email to the authors.
- For padel, PadelTracker100 plus RacketVision-style ball labels is the most practical pre-training mix.

### Gaps
- No pickleball dataset with rally or event labels was found (PB Vision data is not public as far as I found).
- Decorte padel dataset hosting and license: not found.
- ShuttleSet data folder terms: not read in the folder itself.

## Q3. Ball tracking data from other small-ball sports (pre-training a small-ball tracker on fixed cameras)

### Takeaway
RacketVision is the largest new multi-sport set (tennis, badminton, table tennis), but its MIT tag does not fix its YouTube video origin. Golf and other small-ball sets found are small detection sets. The Kienzle synthetic table tennis trajectories (published dataset + simulator) and the TT4D MuJoCo data could help 3D lifting, not 2D detection.

### Cited Findings
- RacketVision: 1,672 clips, 435,179 frames, 12,755 s; ball x,y + visibility per frame; racket box + 5 keypoints; 1920x1080 coordinates; HF license field `mit`; 7.54 GB; frames must be extracted locally. Verified — [HF](https://huggingface.co/datasets/linfeng302/RacketVision). Source is 942 pro broadcasts on YouTube. Not verified (search summary of the paper) — [arXiv v2](https://arxiv.org/html/2511.17045v2)
- Golf: Zhang et al. golf ball set, 2,169 images (1,699 detection, 470 tracking), "will be available" on the author's GitHub; license not seen. Not verified — [arXiv 2012.09393](https://arxiv.org/pdf/2012.09393). GolfDB: 1,400 swing videos with 8 event labels (swing events, not ball). License not seen. Not verified — [arXiv 1903.06528](https://arxiv.org/abs/1903.06528v1). Roboflow golf_ball_tracking listed CC BY 4.0. Not verified — [Roboflow](https://universe.roboflow.com/tarans-workspace-ttfis/golf_ball_tracking/dataset/). CaddieSet (2025) links joint features with ball trajectory; license not seen — [arXiv 2508.20491](https://arxiv.org/html/2508.20491v1)
- Synthetic table tennis trajectories (Kienzle et al., arXiv 2504.19863): the authors "publish both the dataset and simulation pipeline"; the larger synthetic set has 140,000 trajectories (WACV supplement). License not found. Not verified — [arXiv](https://arxiv.org/abs/2504.19863), [WACV supplement](https://openaccess.thecvf.com/content/WACV2026/supplemental/Kienzle_Uplifting_Table_Tennis_WACV_2026_supplemental.pdf)
- TT4D synthetic: MuJoCo, "3 million points" in sections 1 and 3.4 but "33M full points" in the conclusion (internal inconsistency). Verified — [arXiv](https://arxiv.org/html/2605.01234v2)
- No tennis dataset rendered in a game engine was found in my search (the search found soccer and motorsport Unreal sets only). Not verified as absent — [search context: arXiv 2504.19863](https://arxiv.org/html/2504.19863v1)

### Inferences
- For a 2D small-ball tracker, our own labels + RacketVision pre-training (under the research-only rule) is the practical path. Cricket and baseball sets were not covered in depth; I found none with a clear license.
- Synthetic data for 2D detection on our venue is not published. We would have to render it ourselves.

### Gaps
- Cricket and baseball ball-tracking sets: not searched in depth (time budget).
- License of Kienzle synthetic data.

## Q4. Audio datasets with ball or racket impact sounds

### Takeaway
There is no public tennis racket-hit audio set with onset labels. Options: tt_sounds (table tennis, 3,396 onsets, CC BY-NC), VGGSound clip labels ("playing tennis", "playing table tennis", "playing badminton", "playing squash"; labels CC BY 4.0), AudioSet "Bouncing" (about 214 videos), FSD50K (per-clip CC licenses, some NC). Our own audio with weak rally-span labels remains the best source.

### Cited Findings
- tt_sounds: see ranked table. License text: "Creative Commons Attribution-NonCommercial 4.0 International License". Data on a Tübingen Nextcloud. Verified — [GitHub](https://github.com/cogsys-tuebingen/tt_sounds)
- The per-racket rows total 3,396 but the surface rows total 2,306; the paper does not explain the difference. Verified — [arXiv](https://arxiv.org/html/2409.11760v2)
- VGGSound: CC BY 4.0, "available to download for commercial/research purposes"; copyright "remains with the original owners of the video"; CSV of YouTube ID, start, label, split; download links no longer offered on the page. Verified — [VGG](https://www.robots.ox.ac.uk/~vgg/data/vggsound/)
- VGGSound class names include playing badminton, playing table tennis, playing tennis, playing squash (index numbers differ between versions). Verified in label lists — [HF README](https://huggingface.co/datasets/mteb/VGGSound/blob/main/README.md), [label encoder](https://huggingface.co/Ubenwa/sb-ecapa-vggsound/blob/main/label_encoder.txt)
- AudioSet: dataset CSVs and features CC BY 4.0; ontology CC BY-SA 4.0; nothing said about the YouTube audio rights. Verified — [AudioSet download](https://research.google.com/audioset/download.html)
- AudioSet "Bouncing" (under Generic impact sounds): about 214 videos, 0.6 h (60 eval, 60 balanced, 94 unbalanced); 7 of 9 sampled judged accurate. "Basketball bounce" has about 1,954 unbalanced videos. No tennis or ping pong class was found in this search. Not verified (search summary) — [AudioSet Bouncing](https://research.google.com/audioset/dataset/bouncing.html), [Basketball bounce](https://research.google.com/audioset/dataset/basketball_bounce.html)
- FSD50K: 51,197 Freesound clips, 200 AudioSet classes; each clip keeps its uploader's CC license, "some forbidding further commercial reuse"; the curated set is CC BY. Not verified directly (search summary) — [Zenodo](https://zenodo.org/records/4060432), [HF mirror](https://huggingface.co/datasets/Fhrozen/FSD50k)
- Decorte padel hit detection uses audio; F1 92% (search summary). Not verified — [CVF](https://openaccess.thecvf.com/content/CVPR2024W/CVsports/html/Decorte_Multi-Modal_Hit_Detection_and_Positional_Analysis_in_Padel_Competitions_CVPRW_2024_paper.html)
- Extended OpenTTGames videos have no audio track. Verified — [arXiv](https://arxiv.org/html/2512.19327v2)

### Inferences
- The FSD50K CC0/CC BY subset can be filtered by clip license to build permissive negatives (other impacts, claps, footsteps). Positive tennis hits must come from our own recordings.
- VGGSound "playing tennis" clips can serve as weakly labeled positives for pre-training only, given YouTube rights.

### Gaps
- Whether FSD50K vocabulary contains "Bounce" or racket classes: vocabulary.csv not opened.
- No DCASE task with racket-sport sounds found (not searched in depth).

## Q5. Pose/action datasets with tennis strokes from amateur views; Kinetics

### Takeaway
New fact: the Tennis Player Actions pose set is CC BY 4.0 (permissive). Roboflow has a few CC BY 4.0 tennis keypoint sets. Kinetics-700 is said to be CC BY 4.0 for annotations (secondary source), but it ships only YouTube IDs.

### Cited Findings
- Tennis Player Actions Dataset: CC BY 4.0, 508 MB, 2,000 images, 4 classes, published 30 Apr 2024. Verified — [Mendeley](https://data.mendeley.com/datasets/nv3rpsxhhk/1)
- Roboflow "Tennis" (keroro): keypoint detection with backhand, forehand, ready classes, listed CC BY 4.0. Roboflow tennis court keypoint sets (tracker-project, sb-9qgz6, datamentors, hotmintsauce) listed CC BY 4.0. Not verified (search listings) — [keroro tennis](https://universe.roboflow.com/keroro/tennis-sw5e1), [court keypoints sb](https://universe.roboflow.com/sb-9qgz6/tennis-court-keypoints-ey2bo), [tracker-project](https://universe.roboflow.com/tracker-project/tennis-court-keypoints-16vae)
- Kinetics-700: secondary sources say CC BY 4.0; about 650,000 clips, 700 classes; the official release has only YouTube IDs and start/end times. Not verified for the license — [aggregator](https://leooo-huang.github.io/awesome-human-activity-recognition/datasets/vision/kinetics-700/), [AVA download page](https://research.google.com/ava/download.html); YouTube-IDs-only fact verified — [kinetics-i3d README](https://github.com/google-deepmind/kinetics-i3d/blob/master/README.md)

### Inferences
- Roboflow CC BY 4.0 sets may contain images their uploaders do not own. A listing's license is the uploader's claim only.

### Gaps
- Kinetics license from DeepMind's own page: not read.
- Number of "playing tennis" clips in Kinetics-700: not found.

## Q6. Synthetic sports datasets already published

### Takeaway
Published synthetic data in racket sports is physics-only (trajectories and spin), for table tennis: Kienzle et al. (140k trajectories, dataset + simulator said to be published) and TT4D (MuJoCo, release pending). I found no rendered (image) synthetic tennis or padel dataset.

### Cited Findings
- See Q3 findings for Kienzle synthetic trajectories and TT4D. Verified / not verified as marked there.
- MonoTrack (badminton) used 10k synthetic trajectories (listed earlier in `ball-court-tracking.md`, not repeated here).

### Inferences
- For our needs (2D ball on 4K phone video, night, other venues), rendering our own synthetic data or pasting synthetic balls into our real footage is the only route. No public asset exists.

### Gaps
- No search for game-engine tennis renders beyond one query.

## Full source list

- https://github.com/David-dsv/tennis-bounce-hit-benchmark
- https://arxiv.org/abs/2610.38042
- https://data.mendeley.com/datasets/75m8vz7jr2/2
- https://data.mendeley.com/datasets/75m8vz7jr2/4
- https://pmc.ncbi.nlm.nih.gov/articles/PMC11068545/
- https://data.mendeley.com/datasets/nv3rpsxhhk/1
- https://zenodo.org/records/17020011
- https://zenodo.org/records/14653706
- https://pmc.ncbi.nlm.nih.gov/articles/PMC12926558/
- https://huggingface.co/datasets/linfeng302/RacketVision
- https://github.com/OrcustD/RacketVision
- https://arxiv.org/html/2511.17045v2
- https://github.com/cogsys-tuebingen/tt_sounds
- https://arxiv.org/html/2409.11760v2
- https://arxiv.org/html/2512.19327v2
- https://www.themoonlight.io/review/extended-opentt-games-dataset-a-table-tennis-dataset-for-fine-grained-shot-type-and-point-outcome
- https://www.robots.ox.ac.uk/~vgg/data/vggsound/
- https://huggingface.co/datasets/mteb/VGGSound/blob/main/README.md
- https://huggingface.co/Ubenwa/sb-ecapa-vggsound/blob/main/label_encoder.txt
- https://research.google.com/audioset/download.html
- https://research.google.com/audioset/dataset/bouncing.html
- https://research.google.com/audioset/dataset/basketball_bounce.html
- https://zenodo.org/records/4060432
- https://huggingface.co/datasets/Fhrozen/FSD50k
- https://hoangqnguyen.github.io/stes
- https://arxiv.org/abs/2608.12920
- https://arxiv.org/html/2509.15602
- https://arxiv.org/abs/2610.37619
- https://tennis-vision.csail.mit.edu
- https://nvidia.github.io/sports-intelligence-playbooks/latest/multimodal/sports/tennis.html
- https://nvidia.github.io/sports-intelligence-playbooks/latest/Tennis_Annotation_Guideline.pdf
- https://datadryad.org/dataset/doi:10.5061/dryad.3bk3j9m13
- https://huggingface.co/datasets/OpenSportsLab/soccernetpro-localization-tennis
- https://github.com/jhong93/spot
- https://openaccess.thecvf.com/content/CVPR2024W/CVsports/html/Decorte_Multi-Modal_Hit_Detection_and_Positional_Analysis_in_Padel_Competitions_CVPRW_2024_paper.html
- https://universe.roboflow.com/padel-rbqpp/padel-detection-5
- https://universe.roboflow.com/padelballdataset/specificview_padel_ball
- https://universe.roboflow.com/moin-exnkz/padel-field-detection
- https://universe.roboflow.com/ball-tracking-vcxpr/ball-tracker-pczbl
- https://arxiv.org/pdf/2306.04948
- https://github.com/wywyWang/CoachAI-Projects
- https://arxiv.org/abs/2603.25533
- https://arxiv.org/abs/2508.07554
- https://finebadminton.github.io/FineBadminton/
- https://arxiv.org/html/2403.12385v2
- https://www.ncbi.nlm.nih.gov/pmc/articles/PMC10997636/
- https://hackmd.io/@TUIK/rJkRW54cU
- https://arxiv.org/html/2207.12730v2
- https://arxiv.org/html/2512.19327v1
- https://arxiv.org/abs/2606.25620
- https://arxiv.org/html/2605.01234v2
- https://arxiv.org/abs/2511.20250
- https://kiedani.github.io/WACV2026
- https://arxiv.org/abs/2504.19863
- https://openaccess.thecvf.com/content/WACV2026/supplemental/Kienzle_Uplifting_Table_Tennis_WACV_2026_supplemental.pdf
- https://vision.fe.uni-lj.si/cvbase06/downloads/CVBASE06manual.pdf
- https://arxiv.org/pdf/2012.09393
- https://arxiv.org/abs/1903.06528v1
- https://universe.roboflow.com/tarans-workspace-ttfis/golf_ball_tracking/dataset/
- https://arxiv.org/html/2508.20491v1
- https://universe.roboflow.com/keroro/tennis-sw5e1
- https://universe.roboflow.com/sb-9qgz6/tennis-court-keypoints-ey2bo
- https://universe.roboflow.com/tracker-project/tennis-court-keypoints-16vae
- https://leooo-huang.github.io/awesome-human-activity-recognition/datasets/vision/kinetics-700/
- https://research.google.com/ava/download.html
- https://github.com/google-deepmind/kinetics-i3d/blob/master/README.md
