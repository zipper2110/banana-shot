# Creative ways to get training and verification data (and other leverage)

Research notes of 2026-12-06 (web research by a subagent). Scope: unusual,
cheap ways for BananaShot to get labels, ground truth, and priors for the
auto-analysis lab (point start and end, first-serve fault, rally winner and
score, hits, stroke type, ball speed, landing point).

Markers: "verified" = the claim was read in the named source during this
research. "Not verified" = from a search summary, from memory, or our own
estimate. Costs and efforts with no source are our estimates.

License rule of the project: a shipped model must come from data we have the
rights to. Public research-only data is for the lab, pre-training, or
comparison only. Each such case is marked "legal review".

## Top ideas (ranked by expected value per effort)

| Rank | Idea | What it gives | Effort | Cash cost | Licence risk | First experiment |
|---|---|---|---|---|---|---|
| 1 | **Composite a rendered ball into our own dead-time frames** (sections 1 and 2). We have the camera matrix from the court (E17a) and about 70 % of each match is dead time with real players, light, and noise | Exact ground truth for ball position, blur, bounce frame, in/out, speed, on our own camera geometry. Unlimited | 3 to 5 days | 0 | None: our own video, our own render | Render 2,000 physics flights into m1015 and m1030 dead time, fine-tune WASB, measure coverage on real points against E15 |
| 2 | **Physics-only synthetic trajectories** (no rendering) for 2D-to-3D uplift, bounce and hit detection, in/out, and speed | Training data for the E17 and E16 models. Proven in table tennis (synthetic only, works on real video) | 2 to 4 days | 0 | None (own simulator). The published table tennis simulator is GPL-3.0: do not copy it | Simulate 50,000 tennis flights with drag and spin, project with the 6 real camera matrices, add the measured E15 noise, train a small bounce/in-out net, test on E16 windows |
| 3 | **Spoken score calls as labels** (section 9). The rules ask the server to call the score before each point | A free, dense label of the previous point winner. Attacks the weakest part of the pipeline (winner, E13 = chance level) | 1 to 2 days for a test | 0 (Whisper, MIT, local) | Low in the lab. In the product, speech is personal data but stays on the PC | Run Whisper on the 10 s before each marked point start of 2 matches; count how many points have an intelligible score call |
| 4 | **Multi-phone + radar session for verification** (section 9) | The only way to get true 3D ball positions, speed, and landing points for our camera setup | 1 day of play + 3 to 5 days of work | About $100 to $200 for a radar gun (not verified) | None, if the players agree in writing | One session with 3 phones (both baselines + side) and a radar gun; triangulate 50 serves and 50 rally shots |
| 5 | **On-device personalisation from the first marked match** (section 5) | Fixes the main known failure (a new venue: m1030 AUC 0.67 with DINO). No data leaves the PC | 2 to 3 days | 0 | None | Leave-one-match-out again, but add the first 20 / 50 marked points of the test match to the training set; plot recall against the count of points |
| 6 | **Cloud VLM as a lab labeler for our own video** (section 8) | Cheap coarse labels: serve attempts, faults, who won the point, rough hit times. Needs human checking | 2 days | About $0.1 to $1.5 per match (computed from the list prices) | Our own video. The filmed friends must agree. Not for user video | Ask Gemini (batch) for "serve attempts and fault yes/no" on the 25 s before each marked point of 1 match; compare with a by-eye check of 100 points |
| 7 | **Opt-in donation of labels + features, not video** (section 5) | Many venues, cameras, sports. The only scalable path to a model that generalises | 2 to 3 weeks (consent UI, worker, privacy notice) | Low (Cloudflare) | Medium: features of people are probably personal data under GDPR; needs a clear licence grant in the terms | Start with the cheapest form: donate only (time, user correction type) pairs plus 64-number audio/visual features per second, after the automatic marks ship |
| 8 | **Ask creators and clubs for a licence** (section 4) instead of scraping | Legal, multi-venue amateur video, often with the score in chapters or titles | 1 to 2 weeks of outreach | $0 to $50 per match (estimate) | Low with a written licence; high if we download without one (YouTube terms forbid it) | Email 20 amateur match uploaders found with the YouTube Creative Commons filter; offer a free paid tier in exchange for a written training licence |
| 9 | **Smartwatch IMU of the author as hit labels** (section 6) | Free hit times and stroke type for the wearer (one player per match) | 2 to 3 days | 0 (own watch, raw sensor logger app) | None | Wear a watch with a raw IMU logger in one match; align by a clap; check how many audio hit peaks match watch swings |
| 10 | **Public structured data as priors** (section 3): Match Charting Project, point-by-point | Rally length and shot-sequence statistics; a "shot language model" for decoding | 2 days | 0 | High for the product: CC BY-NC-SA 4.0 (non-commercial, share-alike). Lab only, legal review | Fit a rally-length and serve-fault prior from MCP; compare with our 1,100 amateur points to see how different the levels are |
| 11 | **Permissive public datasets for evaluation** (sections 3, 4): PadelTracker100 (CC BY 4.0 labels), the new amateur tennis event benchmark | Test sets for padel and for amateur viewpoints | 1 day | 0 | PadelTracker100 labels are CC BY 4.0, but the rights in the World Padel Tour footage are not stated: legal review before training | Run our ball/hit pipeline on PadelTracker100 frames as a padel sanity test |
| 12 | **Generative image/video models for venue and light augmentation** (section 2) | More visual variety for the 1 fps keyframe classifier (DINO) | 1 week + GPU rent | $20 to $100 of rented GPU (estimate) | Wan 2.2 and Qwen-Image-Edit are Apache-2.0 (reported); Cosmos is under the NVIDIA Open Model License (sources conflict) | Re-light 2,000 keyframes of 3 matches with an Apache-2.0 image editor; retrain the E6b GRU; test on m1030 |
| 13 | **Import of other apps' data** (section 7): SwingVision, Wingfield, PlaySight, watch score apps | Per-point labels for users who also use these products | Unknown | 0 | Depends on each app | Low priority: no CSV export of SwingVision shot data was found |
| 14 | **Full game-engine scenes with synthetic players** (section 1) | Pose and stroke data | Weeks to months | Asset licences | Synthetic human sets such as BEDLAM are non-commercial | Not now |
| 15 | **Federated learning** (section 5) | Training on user data with no upload of features | Months | Server cost | Low | Not now. Too few users; personalisation (rank 5) gets most of the value |

Short version: the cheapest strong ideas use what we already have. We have a
camera model (E17a), hours of dead time on real courts, and a working ball
tracker. A rendered ball pasted into our own frames gives perfect labels for
the ball, bounce, speed, and in/out. Physics-only trajectories train the
3D/bounce stage. Spoken score calls may give the winner of a point for free.
For speed and landing we need one real verification session (several phones
and a radar gun). No public dataset or web video can replace that.

---

## 1. Synthetic data from simulators and game engines

### Takeaway
Physically correct synthetic *trajectories* (no images) are a proven way to
train 3D uplift and spin models that then work on real video (table tennis,
tennis). Full photo-real scenes with players are expensive and add little
for us. A middle path (render only the ball, into real frames) is in section 2.

### Cited Findings
- Kienzle et al. (CVPRW 2025) train a spin and 3D trajectory network for
  table tennis **only on synthetic data**. On real broadcast video they
  report 92 % spin classification accuracy and a 2D reprojection error of
  0.19 % of the image diagonal. They name three reasons for the transfer:
  the input representation, physically correct synthetic data, and targeted
  augmentations. Verified — [project page](https://kiedani.github.io/CVPRW2025), [arXiv 2504.19863](https://arxiv.org/abs/2504.19863)
- The authors publish the simulation pipeline and data. The code repository
  is **GPL-3.0**. The simulation module is named `mujocosimulation`, and 50,000
  trajectories need many CPU cores. No licence is stated for the data or
  weights. Verified — [GitHub KieDani/SpinAndTrajectoryTableTennis](https://github.com/KieDani/SpinAndTrajectoryTableTennis)
- The follow-up "Uplifting Table Tennis" (WACV 2026) trains the uplift stage
  only on synthetic data (140,000 trajectories, now with serves). The 2D
  front end (ball and table keypoints) is trained on a new real dataset
  (TTHQ). Not verified in full text (search summary) — [arXiv 2511.20250](https://arxiv.org/abs/2511.20250)
- SynthNet (ACM MM 2024 workshop) reconstructs 3D **tennis** ball trajectories
  from one camera with a network trained purely on synthetic, physics-based
  data. It has hit/bounce detection first, then the 3D stage. A later paper
  notes that SynthNet does not enforce projection consistency. Not verified
  (abstract only) — [ITU record](https://pure.itu.dk/en/publications/synthnet-leveraging-synthetic-data-for-3d-trajectory-estimation-f/), [arXiv 2506.05763](https://arxiv.org/abs/2506.05763)
- "Where Is The Ball" (2025) lifts 2D tracks to 3D and evaluates on four
  synthetic and three real datasets. It says that learning from simulation is
  common because real 3D ground truth is missing. Not verified in full text —
  [arXiv 2506.05763](https://arxiv.org/html/2506.05763v1)
- Tennis ball aerodynamics for a simulator: trajectory studies give a drag
  coefficient of about 0.49 to 0.52 and a lift coefficient of about 0.1 to 0.3
  for spin ratios 0.14 to 0.53 (Cross and Lindsey, in a summary table). Other
  sources give 0.55 for a new ball, and wind tunnel work 0.6 to 0.7 for a
  non-spinning new ball. The values differ by method. Not verified against
  the original papers — [Tennis Warehouse University](https://twu.tennis-warehouse.com/learning_center/aerodynamics2.php), [Rod Cross notes](https://www.physics.usyd.edu.au/~cross/TRAJECTORIES/Sports%20Balls.pdf)
- Kubric (Google, CVPR 2022) is a dataset generator on PyBullet (physics) and
  Blender (render). It outputs segmentation, depth, and optical flow.
  Licence Apache-2.0. It describes itself as alpha / work in progress.
  Verified — [GitHub google-research/kubric](https://github.com/google-research/kubric), [paper](https://arxiv.org/abs/2203.03570)
- Blender Cycles has a **rolling shutter** option (None or Top-Bottom) and a
  "Rolling Shutter Duration" that mixes pure rolling shutter and pure motion
  blur. Verified — [Blender manual, Motion Blur](https://docs.blender.org/manual/en/dev/render/cycles/render_settings/motion_blur.html)
- A comparison found a network trained on physically based renders (Cycles)
  better than one trained on game-engine renders (EEVEE). Not verified (search
  summary) — [arXiv 2311.11039](https://arxiv.org/pdf/2311.11039)
- Synthetic sports data can beat real data on motion-blurred images:
  SoccerSynth-Detection (players, with simulated camera blur) matched real
  datasets in transfer tests and was much better on blurred images. Not
  verified (search summary) — [arXiv 2501.09281](https://ar5iv.labs.arxiv.org/html/2501.09281)
- Synthetic human datasets with commercial-use bans: BEDLAM is licensed for
  non-commercial research, education, and art only; it forbids training
  networks for commercial purposes. Verified (search summary of the licence
  page) — [BEDLAM licence](https://bedlam.is.tue.mpg.de/license.html)

### Inferences
- **Do the physics-only simulation first (rank 2).** It needs no renderer.
  Sample a hit position (from our own player-position statistics), a speed,
  an angle, and spin; integrate with gravity, drag (Cd about 0.5 to 0.55),
  and Magnus lift (Cl 0.1 to 0.3); bounce with a restitution and friction
  model; project with the six real camera matrices of E17a; add detection
  noise, dropouts, and false blobs with the statistics measured in E15. The
  labels are exact: bounce frame, in/out, hitter end, speed at contact, and
  the landing point. This trains the E16 winner stage and E17b without any
  hand label. Effort: 2 to 4 days in Python. Cost: zero.
- Write our own simulator. The table tennis code is GPL-3.0; copying it
  would put the GPL on any code that ships with it. Using it to read the
  method is fine. Legal review if any of its code is reused.
- A full game-engine scene (players, rackets, crowd) is a big job (weeks to
  months, plus licensed human assets). The parts we need from it (pose and
  stroke) are better learned from real video with pose models. Skip for now.
- Rolling shutter matters at 4K60 on a phone: a fast ball moves a visible
  distance during the sensor readout. Blender can model it, which is one
  reason to render the ball in Blender (Cycles) and not in a game engine.
  The readout time of the Pixel sensor is not known (gap).

### Gaps
- No open tennis simulator with a licence we can use was found. No open
  tennis game was checked as a data source.
- The full text of SynthNet (network, results, real-video error) was not read.
- Real tennis spin rates for amateur play were not found.

## 2. Generative models, copy-paste, and ball compositing into real footage

### Takeaway
The best version of "synthetic" for us is **semi-synthetic**: paste a
rendered, motion-blurred ball with a physically correct flight into our own
real frames, with our own camera model. Generative video models are poor at
physics and destroy 2-pixel balls; use them only for appearance (venue,
light) of the 1 fps keyframes, if at all.

### Cited Findings
- Copy-paste of small objects ("paste each small object once") gave relative
  gains of 9.7 % (segmentation) and 7.1 % (detection) for small objects on MS
  COCO. Not verified in full text — [Kisantal et al. 2019, arXiv 1902.07296](https://arxiv.org/abs/1902.07296)
- Sports-aware copy-paste places pasted balls by court view and near players
  ("man-ball" copy-paste) in basketball. Not verified — [arXiv 2211.11282](https://arxiv.org/pdf/2211.11282), [arXiv 2403.11572](https://arxiv.org/pdf/2403.11572)
- A fast-moving-object (FMO) generator synthesises blurred ball sequences
  (ping pong, squash) for training. Not verified (search summary) —
  [arXiv 2005.01802](https://arxiv.org/pdf/2005.01802v1.pdf)
- BlurBall (2025, table tennis) labels the ball at the centre of its blur
  streak and predicts the blur; this label convention improves detection
  across models. Not verified (search summary) — [arXiv 2509.18387](https://arxiv.org/abs/2509.18387)
- Rendering an object onto real backgrounds, with blurred edges, is an old
  and working method for detector training. Not verified — [arXiv 1411.7911](https://arxiv.org/pdf/1411.7911)
- Video generation models have weak physical understanding: on Physics-IQ
  (396 real videos, 66 scenarios), physical understanding is "severely
  limited" and does not track visual realism. A 2026 audit revised the
  benchmark ("Physics-IQ Verified"). Verified (abstract and repository via
  search) — [arXiv 2501.09038](https://arxiv.org/abs/2501.09038), [GitHub physics-IQ-benchmark](https://github.com/google-deepmind/physics-IQ-benchmark), [Physics-IQ Verified](https://arxiv.org/pdf/2606.18943)
- Wan 2.2 (Alibaba, 2025) open weights are reported as Apache-2.0 with
  commercial use allowed; variants T2V-A14B, I2V-A14B, TI2V-5B. Not verified
  on the official model card — [DeepLearning.AI](https://www.deeplearning.ai/the-batch/alibabas-wan-2-2-video-models-adopt-a-new-architecture-to-sort-noisy-from-less-noisy-inputs), [The Decoder](https://the-decoder.com/alibaba-launches-wan2-2-its-improved-open-source-video-generation-model/), [OSAI index](https://osai-index.eu/model/wan)
- Qwen-Image-Edit open weights (up to Edit-2511) are Apache-2.0 on Hugging
  Face; newer 2.x versions are API-only per one guide. Not verified on all
  versions — [Hugging Face Qwen/Qwen-Image-Edit](https://huggingface.co/Qwen/Qwen-Image-Edit), [invideo guide](https://invideo.io/blog/qwen-image-ai-generator/)
- NVIDIA Cosmos Transfer turns simulator output or control signals (depth,
  segmentation) into photo-real video, e.g. day to night, snow, sunset. The
  model licence is stated differently on different NVIDIA pages (NVIDIA Open
  Model License vs OpenMDW 1.1); code is Apache-2.0. No sports use was found.
  Verified that the sources conflict — [NVIDIA Cosmos](https://www.nvidia.com/en-us/ai/cosmos/), [GitHub cosmos-transfer2.5](https://github.com/nvidia-cosmos/cosmos-transfer2.5)

### Inferences
- **Rank 1 plan: "ball into dead time".** Inputs we already have: the camera
  matrix for each time window (E17a, E4b), about 70 % dead time in each match
  (the points are 25 to 30 % of a match, README section 4), and full-rate
  decode (T3). Steps:
  1. Take random dead-time windows of 0.5 to 2 s at 60 fps (players walk,
     pick up balls, the light is real).
  2. Simulate a flight (section 1) between plausible hit points. Project it.
  3. Render the ball for each frame with motion blur over the exposure and
     the rolling-shutter skew (Blender Cycles, or a simple 2D streak model
     first). Match its colour and size to real balls cut from E15 tracks.
  4. Occlude it behind players (a person mask from a pose/segmentation
     model) and the net (from the court model).
  5. Labels: the ball centre (BlurBall convention), the bounce frame, the
     landing point in metres, in/out, speed.
  Problem: dead time is not ball-free (players bounce balls before a serve).
  Run E15 first and skip windows with a moving ball track, or keep them as
  extra real positives.
  Use: fine-tune WASB on our own camera geometry (E15b), with exact labels
  for the hard cases: the ball near the camera (large, blurred), in front of
  the near player, and at night. It also gives a test set with known speed
  and landing point for E17 (with the caveat that the test is only as real
  as the render).
- **Cheaper variant:** paste real ball crops (cut from good E15 tracks) along
  synthetic flights. No renderer needed. Day 1 experiment.
- **Generative models:** do not use them to make ball flights (physics is
  weak, and a 2 to 10 px ball will not survive a diffusion model). Possible
  use: re-light or re-texture the 1 fps keyframes for the DINO rally
  classifier (E2 failed on a new venue). An image editor is cheaper than a
  video model, and the rally label of a keyframe does not change. 14B video
  models need a rented large GPU; the lab GPU (6 GB) is too small (estimate).
  Check the licence of the exact checkpoint before any use; the outputs then
  feed a shipped model.

### Gaps
- No paper was found that pastes a rendered, motion-blurred tennis ball with
  a physical trajectory into real court video and reports the gain. This is
  a gap in the literature, so we must measure it ourselves.
- No sports result for generative augmentation (Wan, Cosmos) was found.

## 3. Structured public data as priors (charting, point-by-point)

### Takeaway
Jeff Sackmann's data (shot-by-shot charting of thousands of pro matches, and
point-by-point sequences of tens of thousands of matches) is rich, but it is
**CC BY-NC-SA 4.0**: non-commercial and share-alike. Lab use only, legal
review before anything derived from it ships. The score grammar itself needs
no data (it is the rules). Pro statistics also differ from amateur play.

### Cited Findings
- Match Charting Project (MCP): licence CC BY-NC-SA 4.0; "Attribution is
  required. Non-commercial use only." The author warns he may stop updating
  the repository if violations continue. Files: match metadata, point-by-point
  files split by era, 16 statistics files per gender (ServeDirection,
  ShotTypes, Rally, ReturnDepth, KeyPointsServe, NetPoints, and more), and a
  data dictionary. The page says "over 5,000 matches". Verified —
  [GitHub tennis_MatchChartingProject](https://github.com/JeffSackmann/tennis_MatchChartingProject)
- Other posts give higher counts ("10,000 Charted Matches", "17,000 Matches")
  at later dates; the counts conflict with the README figure. Not verified —
  [Tennis Abstract blog](https://tennisabstract.com/blog/category/match-charting/page/3), [17,000 Matches](https://www.tennisabstract.com/blog/?p=7627)
- MCP points record shot type, direction, return depth, and error types, coded
  by volunteers watching recordings. Verified (README) — same GitHub source
- tennis_slam_pointbypoint: point-by-point data for most main-draw singles
  Grand Slam matches since 2011, scraped from the slam websites; CC BY-NC-SA
  4.0. Not verified on the repo page (search summary) —
  [Tennis Abstract post](https://www.tennisabstract.com/blog/2015/03/10/point-by-point-data-from-the-last-17-grand-slams/), [HF mirror](https://huggingface.co/datasets/Aneeshers/tennis-sackmann-archive)
- tennis_pointbypoint: sequential point data for tens of thousands of pro
  matches, good coverage of ATP/WTA tour level since 2012/2013. The licence
  is most likely the same CC BY-NC-SA 4.0 (the repository page could not be
  read; inferred from sibling repositories and a mirror). Not verified —
  [mirror listing](https://worker-github.shheric.workers.dev/JeffSackmann/tennis_pointbypoint), [HF mirror](https://huggingface.co/datasets/Aneeshers/tennis-sackmann-archive)
- Pickleball: a community post released about 300,000 shot-level records from
  about 1,000 mostly 4.0-to-pro matches; a commenter notes that faults are
  missing and the rally winner is not obvious. Licence unknown. Not verified —
  [Reddit post (mirror)](https://libreddit.winscloud.net/r/Pickleball/comments/1k0tub9/here_is_a_bunch_of_competitive_pickleball_data)
- DUPR (pickleball ratings) has partnerships for shot-by-shot match data and
  video AI but no open point-level data was found. Not verified —
  [DUPR + PicklOne](https://www.dupr.com/post/dupr-and-picklone-partner-to-bring-smarter-match-data-and-dupr-ratings-to-pickleball-players)
- Padel: PadelTracker100 has about 100,000 frames from two 2022 World Padel
  Tour Finals matches, with ball, player, pose, and shot-event labels; the
  Zenodo record is CC BY 4.0 (7.1 GB zip). No statement about the rights in
  the footage. Verified — [Zenodo 14653706](https://zenodo.org/records/14653706), [paper PMC12926558](https://pmc.ncbi.nlm.nih.gov/articles/PMC12926558/)
- Padel hit detection dataset with fixed-camera rallies (99 rallies from 11
  tournaments plus two full matches). Not verified (licence not checked) —
  [Decorte et al., CVPRW 2024](https://openaccess.thecvf.com/content/CVPR2024W/CVsports/papers/Decorte_Multi-Modal_Hit_Detection_and_Positional_Analysis_in_Padel_Competitions_CVPRW_2024_paper.pdf)
- Table tennis: Extended OpenTT adds rally-ending labels; CC BY-NC-SA 4.0. Not
  verified — [arXiv 2512.19327](https://arxiv.org/html/2512.19327v1)
- Our own data: the server wins about 50 % of amateur points and the near
  player 44 to 54 % (E13). Source: `docs/auto-analysis/README.md`, E11 to E13
  details (internal).

### Inferences
- What MCP can give in the lab: a rally-length distribution, a shot-sequence
  model (serve, return, rally shots, ending type) for a decoder that joins
  noisy hit/bounce events into a legal shot sequence, and first-serve fault
  rates. Use it to test whether a sequence prior helps at all.
- What it cannot give: amateur numbers. The pro server wins well above 50 %
  of points (general knowledge, not verified here); our amateurs are at 50 %.
  Pro rally lengths and fault rates will also differ. Our own 1,100 points
  are a better prior for rally length and for "server wins".
- For the product: a prior fitted on MCP (even a small table of transition
  probabilities) is arguably an "adaptation" under CC BY-NC-SA; shipping it
  in a paid app is risky. Legal review. A safe path: fit the same prior on
  our own marked data and on donated labels (section 5).
- The Viterbi score decoder (H21, E14) needs no data at all: the rules give
  the grammar. Amateur score fixes (S1) must be allowed as jumps.

### Gaps
- No permissively licensed shot-by-shot data for amateur tennis was found.
- The current exact MCP match count was not confirmed.

## 4. Web video with weak labels

### Takeaway
YouTube's terms forbid download and scraping without permission, also for
Creative Commons videos found with the CC filter. The legal path is to ask
uploaders and clubs for a written licence. Public research datasets from web
video are lab/evaluation only.

### Cited Findings
- YouTube terms: users may not "reproduce, download, distribute ..." except
  "as expressly authorized by the Service" or "with prior written permission
  from YouTube and, if applicable, the respective rights holders". They also
  may not "access the Service using any automated means (such as robots,
  botnets or scrapers)", except public search engines per robots.txt or with
  prior written permission. Verified — [YouTube Terms of Service](https://www.youtube.com/static?template=terms)
- YouTube lets creators opt in to share eligible videos with third-party AI
  companies for training; the terms ban unauthorised downloads and scraping.
  Verified (help page via search) — [YouTube Help: third-party training](https://support.google.com/youtube/answer/15509945)
- YouTube supports the CC BY licence and an advanced-search "Creative
  Commons" filter; CC BY allows commercial reuse with credit. A third-party
  guide warns the filter is sometimes wrong. Verified (help page via
  search) — [YouTube Help: license types](https://support.google.com/youtube/answer/2797468), [HCC library guide](https://www.hcc.edu/library/build-your-oer-course/find-oer/oer-videos/youtube)
- EU DSM Directive Article 4 allows text and data mining for commercial
  purposes unless the rights holder has reserved the right "in an appropriate
  manner" (machine-readable for online content); what counts as a valid
  opt-out is debated. Not verified on EUR-Lex — [Kluwer Copyright Blog](https://legalblogs.wolterskluwer.com/copyright-blog/the-new-copyright-directive-text-and-data-mining-articles-3-and-4/), [Garrigues](https://www.garrigues.com/en_GB/garrigues-digital/ai-and-copyright-machine-readable-machine-actionable-opt-out-tdm-question)
- Club camera platforms are spreading in padel and tennis: PlaySight (fixed
  court cameras, AI highlights; 2025/2026 deals with US padel chains),
  PUSHIT (1 to 2 cameras per padel court, SaaS per court), Save My Play
  (via CourtReserve, since April 2025), Wingfield (tennis, cameras at the net
  post and one end, app with videos and shot statistics). Mostly vendor
  claims. Not verified — [PlaySight](https://playsight.com), [Padel Browser on PlaySight](https://www.padelbrowser.com/blog/playsight-smart-camera-technology-padel), [PUSHIT padel](https://pushitreplays.com/padel/), [CourtReserve Save My Play](https://courtreserve.com/announcing-save-my-play-integration/), [Wingfield help](https://help.wingfield.io/en/player-start-guide)
- A new benchmark (October 2026) has 345 frame-level bounce and hit labels
  across 8 clips from broadcast, fixed elevated, **phone**, and court-level
  views. Broadcast-trained spotters fail on phone and court-level video
  (E2E-Spot pooled bounce F1 0.130); a rule-based layer over ball tracks and
  poses (RallyArb) keeps bounce F1 above 0.8 on three phone/court clips;
  zero-shot VLMs (Gemini, Qwen3-VL) find events on all views but miss the
  contact frame by about 0.1 s. Annotations and evaluator are on GitHub; no
  dataset licence stated. Verified (abstract page) — [arXiv 2610.38042](https://arxiv.org/abs/2610.38042)

### Inferences
- Do not download YouTube video for training, also not CC BY video, unless
  the uploader gives written permission and we get the file from them (the
  terms forbid downloads not authorised by the service). The CC filter is
  still a good **search tool** to find people who are willing to share.
- Outreach offer (idea): "Send us the original file of your match and the
  score; get one year of the paid tier free." Many amateur uploaders have
  chapters or the score in the title, which gives weak point and winner
  labels. A one-page data licence (perpetual, for training, may be
  commercial) and consent of the filmed players are needed. Legal review of
  the licence text.
- Club platforms: a partnership with one club (or a padel camera vendor)
  could give hundreds of hours of fixed-camera video from many courts. Their
  cameras are high and centred, not phone-behind-baseline, so the value is
  for venue variety and padel, less for our camera geometry.
- The October 2026 amateur-viewpoint benchmark is a good free external test
  for our hit/bounce stage (check its licence first; use for evaluation only).
  Its result matches our E15/E17 approach: rules over ball tracks transfer to
  phone views better than broadcast-trained spotters.

### Gaps
- No openly licensed (CC BY) amateur tennis match video collection with
  rally labels was found.
- Terms of Vimeo and of the club platforms for training were not checked.

## 5. The users as a data flywheel (without breaking "the video stays on your PC")

### Takeaway
The privacy promise allows three things: (a) personalise the model on the
user's PC from the user's own marks, (b) opt-in donation of small derived
data (marks, corrections, per-second feature vectors), (c) federated
learning. (a) is cheap and fixes the known venue failure. (b) is the scalable
path but needs a consent design and a licence grant. (c) is overkill now.

### Cited Findings
- The app already has a two-level analytics design (essential by default,
  extended by consent), a consent dialog, and a privacy notice, with a
  Cloudflare Worker and D1 storage. Source: `docs/analytics/design.md`
  (internal).
- Our venue problem: DINO keyframe features fail on a new venue (m1030 AUC
  0.67), and "more marked matches from different venues will help the
  embeddings most". Source: `docs/auto-analysis/README.md` E2, E1 to E3
  details (internal).
- Few-shot temporal action segmentation with a few support videos of a new
  task is an active research topic (ICCV 2025). Not verified in full text —
  [Lu and Elhamifar, ICCV 2025](https://openaccess.thecvf.com/content/ICCV2025/html/Lu_Multi-Modal_Few-Shot_Temporal_Action_Segmentation_ICCV_2025_paper.html)
- Flower, a federated learning framework, is Apache-2.0, framework-agnostic,
  and has mobile and edge examples. Verified (README via search) —
  [GitHub flwrlabs/flower](https://github.com/flwrlabs/flower), [paper](https://arxiv.org/abs/2007.14390)
- Mozilla Common Voice is a model for consent-based data donation: every
  contribution is CC0, no account is needed, and the project stresses that
  contributors understand the use. Verified (FAQ via search) —
  [Common Voice FAQ](https://commonvoice.mozilla.org/en/faq), [Mozilla blog](https://blog.mozilla.org/en/mozilla/news/sharing-our-common-voices-mozilla-releases-the-largest-to-date-public-domain-transcribed-voice-dataset/)

### Inferences
- **(a) On-device personalisation (rank 5).** The rally model is a small GRU
  on per-second features. After the user marks (or corrects) the first match
  at a venue, retrain or fine-tune the head on the PC in seconds to minutes
  (estimate). Store one small model per "venue profile". Everything stays on
  the PC. Lab test: leave-one-match-out, plus the first N marked points of
  the test match in training (N = 0, 20, 50, 100). If 50 points lift m1030
  from 68 % recall to the 90 % range, this is the cheapest big win.
- **(b) Opt-in donation, the smallest useful form.** Per point: start/end
  times, winner, the user's corrections to automatic marks (deleted point,
  moved boundary, changed winner), sport, and a coarse camera tag. Optional
  second level: the per-second feature vectors the app already computes
  (mel bands, hit counts, PCA-reduced DINO features, ball features). No
  frames, no audio. The user corrections are the most valuable labels: they
  are exactly the model's errors (hard examples).
- Privacy and legal points (inference, legal review): DINO embeddings of
  frames with people may still be personal data under GDPR (they describe
  persons, and the players are not the user). Audio features are coarse but
  can contain speech traces. Donation therefore needs explicit consent (like
  the extended analytics level), a separate switch, a clear "what is sent"
  preview, deletion on request, and a licence grant in the terms that allows
  training of models that we ship commercially. The marketing line "the video
  stays on your PC" stays true; say "with your consent, the app can send the
  marks and small numbers computed from the video, never the video".
- **(c) Federated learning:** with tens or hundreds of active users and a
  GRU of a few thousand weights, the gain over (b) is small and the cost is
  high. Revisit if (b) is refused by many users.

### Gaps
- No example was found of a privacy-first desktop video app that collects
  feature vectors with consent. No data on how many users opt in to such a
  donation.
- Whether per-second embeddings count as personal data was not checked with
  a source (needs a legal opinion).

## 6. Wearables and phone sensors

### Takeaway
A wrist IMU detects the wearer's strokes well (research: F1 about 0.86 even
on the non-racket arm), but consumer apps do not export per-swing timestamps.
Value for the product is low (few users wear a logger). Value for the lab is
real: the author can wear a raw-sensor logger and get free hit times and
stroke types for one player.

### Cited Findings
- "Silent Impact" (2025): a smartwatch on the **non-dominant** arm, 20
  recreational players, six shot classes; detection F1 86.0 %, classification
  accuracy 88.2 %. No dataset release stated. Verified (abstract) —
  [arXiv 2507.23215](https://arxiv.org/abs/2507.23215)
- A public smartwatch tennis stroke dataset (Fitbit Ionic; forehand,
  backhand, serve; 96 sequences) is on IEEE DataPort. Not verified (licence
  not checked) — [IEEE DataPort](https://ieee-dataport.org/node/13886)
- Zepp Tennis (Apple Watch) shows stroke counts and classification; its
  listing does not mention data export; reviews claim the sensor app no
  longer works. Not verified — [App Store: Zepp Tennis](https://apps.apple.com/us/app/zepp-tennis/id1248208481)
- Tennis Plus (watch) shows video playback synced to swing recognition; mixed
  reviews. Not verified — [App Store: Tennis Plus](https://apps.apple.com/us/app/tennis-plus/id1158767577)
- Garmin: the "Tennis AI" Connect IQ app classifies forehand, backhand, serve,
  slice from the accelerometer; no standard per-swing FIT export was found;
  BluePadel writes a standard FIT activity (type, duration, start time) and
  does shot classification only on Wear OS. Not verified —
  [Garmin forum: Tennis AI](https://forums.garmin.com/developer/connect-iq/f/showcase/350591/app-tennis-ai), [BluePadel manual](https://bluepadel.pages.dev/manual-garmin)
- SwingVision's Apple Watch app keeps score, favourites rallies, and saves
  workouts to HealthKit. Not verified (App Store listing) —
  [App Store: SwingVision](https://apps.apple.com/us/app/swingvision-tennis-pickleball/id989461317)

### Inferences
- Lab experiment (rank 9): the author wears a watch with a raw IMU logger app
  (any app that records accelerometer and gyroscope to CSV; not checked which
  one) on the racket arm. Sync: a clap in front of the camera with the watch
  hand. Result: exact hit times of the near player for one match, which
  checks the audio hit detector (H22) and gives stroke-type labels (watch
  swing shape) for E17c.
- Product feature idea (later): "Import a watch score log". Many watch score
  apps record each point when a player taps. If the app exports point times,
  BananaShot could align the log with the video (one manual anchor point)
  and get point ends and winners with no marking. DataTennis has a CSV export
  in its premium tier; per-point timestamps are not confirmed. Not verified —
  [App Store: DataTennis](https://apps.apple.com/kr/app/%ED%85%8C%EB%8B%88%EC%8A%A4-%EC%8A%A4%EC%BD%94%EC%96%B4-%EA%B8%B0%EB%A1%9D-%ED%86%B5%EA%B3%84-datatennis/id6446280954?l=en-GB)
- A free BananaShot companion (a phone or watch "tap who won" button that
  logs time-stamped points) would give the strongest weak labels of all, at
  capture time, but it is a new app to build and maintain (weeks). Note for
  the backlog, not for the lab.

### Gaps
- Apple HealthKit and Garmin FIT details for per-swing events were not
  confirmed from official docs.
- No check of which raw IMU logger apps exist on Wear OS / watchOS today.

## 7. Data from commercial line-calling and court systems

### Takeaway
SwingVision measures exactly the labels we want (3D ball at hits, net, and
bounces; shot type; spin; speed), but no CSV or shot-data export was found.
Import of rival data is not a realistic label source now.

### Cited Findings
- ITF Player Analysis Technology report for SwingVision (31 Oct 2025,
  approved): one or two iPhones at the back of the court at 60 fps; it
  records the 3D ball location at racket hits, net contacts, and bounces,
  shot type (forehand/backhand/serve), spin type (topspin/slice), and ball
  speed; data goes to a backend server. The approval does **not** establish
  accuracy of the data or of in/out calls. Verified — [ITF PAT-25-037 report](https://www.world.tennis/media/15294/pat-25-037-approval-report-swingvision.pdf)
- SwingVision help articles cover highlight-reel video export; no CSV/stat
  export article was found. Not verified (absence) — [SwingVision help: exporting highlight reels](https://swingvision.zendesk.com/hc/en-us/articles/17866901455387-Exporting-Highlight-Reels-in-Tennis-or-Pickleball)
- A third-party blog shows SwingVision stats exported as an "Excel table".
  Not verified — [Medium: Tableau with SwingVision data](https://medium.com/left-join/custom-visualization-of-sports-data-in-tableau-e089bec47028)
- Wingfield: in match mode the box keeps the score automatically; the help
  guide also says players enter the score at the end of each game. Not
  verified — [Wingfield help](https://help.wingfield.io/en/player-start-guide), [ITF Wingfield report](https://www.itftennis.com/media/6223/wingfield-pat-approval-report-pat-19-019.pdf)

### Inferences
- If a user has a SwingVision Excel/CSV with per-shot times, an importer
  could label their own video, but the user base overlap is small and the
  format may change. Low priority.
- A cleaner lab idea: record one session with SwingVision running on a second
  phone (author's own account) next to our camera. Its post-match per-shot
  view gives speed and landing points to compare with ours. Use only as a
  sanity comparison, not as ground truth (its accuracy is not established).

### Gaps
- Exact SwingVision export features of the Pro tier were not confirmed.

## 8. Labeling economics and self-labeling

### Takeaway
For our own lab video, a cloud VLM is now cheap enough to be a coarse labeler
(about $0.1 to $1.5 per match), but VLMs are weak at fine events (hit counts,
exact contact frames). Use them for coarse labels (serve attempts, faults,
winner side) with a human check, and use physics consistency for ball labels.

### Cited Findings
- Gemini API video: about 100 tokens per second of video at the default
  (low) media resolution, about 300 at high; 1 frame per second by default,
  custom fps up to 24; audio 32 tokens per second; up to 3 hours of video at
  low resolution with a 1M context. Verified — [Gemini docs: video understanding](https://aistudio.google.com/docs/video-understanding)
- Gemini prices (paid tier, per 1M input tokens, standard / batch): 3.1
  Flash-Lite $0.25 / $0.125 (audio $0.50 / $0.25); 3.5 Flash-Lite $0.30 /
  $0.15; 3.6 and 3.8 Flash $0.75 / $0.375 until 31 Dec 2026, then $1.50 /
  $0.75; 3.1 Pro Preview $2.00 / $1.00 (up to 200k tokens). Batch is 50 % of
  standard. Verified — [Gemini pricing](https://aistudio.google.com/docs/pricing)
- TennisTV benchmark: the best commercial model (Gemini 2.5 Pro) scored 45.1 %
  against 89.0 % for humans on rally-level questions; models miscounted hits
  in a rally (truth 4; GPT-4o 6, Gemini 2.5 Pro 7). Closed models tested at
  1 fps. Not verified in full text — [arXiv 2509.15602](https://arxiv.org/abs/2509.15602)
- On phone and court-level tennis video, zero-shot VLMs find events on every
  viewpoint but miss the contact frame by about 0.1 s. Verified (abstract) —
  [arXiv 2610.38042](https://arxiv.org/abs/2610.38042)
- Teacher-student pseudo-labelling improved soccer ball detection with
  unlabeled video; verifier-guided pseudo-label filtering helps point
  tracking adapt to unlabeled video. Not verified in full text —
  [arXiv 2204.06859](https://arxiv.org/abs/2204.06859), [arXiv 2603.12217](https://arxiv.org/pdf/2603.12217)
- Label Studio is Apache-2.0 (reported); CVAT is open source with strong video
  interpolation (licence MIT from memory; not verified here). Not verified —
  [Roboflow comparison](https://roboflow.com/compare-labeling-tools/cvat-vs-label-studio), [Label Studio docs](https://labelstud.io/guide/label_studio_compare)

### Inferences
- Cost per match (our arithmetic from the verified numbers; 94 min match =
  5,640 s):
  - Coarse pass at 1 fps over the whole match: 5,640 x 100 video tokens =
    564k, plus 5,640 x 32 audio tokens = 180k. With 3.1 Flash-Lite batch:
    about $0.07 + $0.05 = **about $0.12**. With 3.1 Pro batch (chunks under
    200k tokens): about **$0.75**, plus output tokens.
  - Dense pass of the rally windows only (about 30 %, 1,700 s) at 10 fps and
    about 70 tokens per frame (low): about 1.2M tokens = **about $1.2** with
    Pro batch, about $0.45 with 3.6 Flash batch (before the 2027 rise).
  - All 7 matches, both passes: under $20.
- What to ask the VLM (strong at coarse, weak at exact): "How many serve
  attempts before this point? Was the first serve a fault? Which side won the
  point? Did the point end in the net, long, wide, or a winner?" Then check
  100 answers by eye. This creates the missing fault labels (E10) quickly.
- Privacy: our lab video shows friends. Uploading to a cloud model needs
  their consent (GDPR, legal review). The Gemini data-use terms of the paid
  tier were not checked here. Never use this path for user video without a
  separate opt-in (see `docs/ai-points/ai-points-trial.md` 5.2).
- Self-labelling via physics (E15b) is the main ball-label source: keep only
  tracks that fit a ballistic flight with low residual, link them across
  hits, and use them as pseudo-labels. Add a verifier (residual threshold,
  court region, pose boxes) as in the point-tracking work.
- Human labelling: a ball/hit/bounce label pass on the rally time of one
  match (about 30 min of rallies) takes about 1 to 2 hours with a good tool
  that shows the audio waveform and allows frame stepping (estimate, not
  verified). Crowd prices were not researched; the owner's own time plus
  the VLM pre-labels is cheaper for 7 matches.

### Gaps
- No verified price list for crowd labelling of sports video events.
- The VLM accuracy on our camera view is unknown until we test.

## 9. Other creative sources

### Takeaway
Three unusual sources look strong: the **spoken score** (a free winner label),
a **multi-phone verification session** with a radar gun (the only real
ground truth for speed and landing), and **clay court ball marks** or a
**ball machine** for landing and speed checks.

### Cited Findings
- USTA guidance: "If you are the server, clearly call out the score before
  each point." USTA rules documents say the server should announce the set
  score before a game and the game score before each point; a USTA
  interpretation says the server's announced score prevails if the receiver
  does not object. Verified (search summary of USTA pages) —
  [USTA sportsmanship](https://www.usta.com/en/home/improve/tips-and-instruction/national/tennis-101--sportsmanship.html), [USTA officiating interpretations 2018](https://www.usta.com/content/dam/usta/pdfs/20180119_USTA_Officiating_Scenarios_and_Interpretations-2018.pdf)
- Whisper (speech recognition): code and weights MIT; the smallest model
  "tiny" has 39M parameters and needs about 1 GB of VRAM. Verified —
  [GitHub openai/whisper](https://github.com/openai/whisper)
- Earlier lab research says no tool gives a verified ball speed error for
  amateur video, and that speed must be measured against a radar gun (30+
  serves). Source: `docs/auto-analysis/research/ball-court-tracking.md`
  (internal).
- SwingVision supports one or two phones (one at each end) and an on-court
  tablet for the score. Verified — [ITF PAT-25-037 report](https://www.world.tennis/media/15294/pat-25-037-approval-report-swingvision.pdf)

### Inferences
- **Spoken score (rank 3).** Each called score ("thirty-fifteen") gives the
  winner of the previous point and the server, which is exactly the evidence
  the score decoder (E14) needs. Our video has 48 kHz stereo audio. Risks:
  the far server is 20+ m away; players call quietly or not at all; other
  languages (Whisper is multilingual); speech from other courts. On the
  product side, a keyword spotter for score words (love, fifteen, thirty,
  forty, deuce, advantage, game, and the same in other languages) runs
  locally. The speech never leaves the PC. Test first how many points have a
  usable call in our 7 matches. Even 30 % of points with a call would pin
  the Viterbi decoder at many places.
- **Multi-phone verification session (rank 4).** Two or three phones (both
  baselines and one side) plus a radar gun. Sync by audio cross-correlation
  or a clap. Calibrate each phone from the court lines (E4). Triangulate the
  ball in 3D: true speed, true landing point, true hit and bounce times. This
  is the test set for E17 (speed, landing) and for the single-camera
  pipeline. The doubles partner's phone is the same idea at no cost.
- **Clay court ball marks:** on clay, the ball leaves a visible mark. After a
  serve drill, photograph the marks (or the umpire-style mark check) to get
  landing points for a known set of serves. Cheap landing-point ground truth
  (idea, not verified as a published method).
- **Ball machine sessions:** a fixed machine gives hundreds of similar
  flights with a near-constant speed and landing area; good for repeatability
  tests of speed and landing (idea, not verified).
- **Staged fault day:** ask 2 to 4 club players to play a session where each
  first serve fault is called aloud; a helper logs faults in a watch score app.
  This gives the fault labels missing from our marks (E10).
- **Scoreboards:** some courts have flip or electronic scoreboards in view of
  the camera; OCR of a scoreboard gives the score. No source checked; only
  useful where boards exist.
- **Transfer from padel/pickleball:** our pipeline is the same across racket
  sports; PadelTracker100 (CC BY 4.0 labels) is the most usable public padel
  set; the pickleball community data is lab-only until its licence is known.

### Gaps
- How often amateurs in our matches actually call the score aloud is unknown
  (must be measured on our audio).
- Radar gun price and accuracy were not researched in this pass.
- Phone sensor readout time (rolling shutter) of the Pixel used is unknown.

---

## Proposed order of cheap first experiments

1. Spoken score test: Whisper on the 10 s before each point start of m1020
   and m1015 (1 day, $0).
2. Personalisation curve: first N points of the test match in training
   (1 day, $0).
3. Physics-only trajectory simulator with our camera matrices; bounce and
   in/out classifier trained on it; test on E16 windows (3 days, $0).
4. Ball compositing into dead time with real ball crops (no renderer);
   fine-tune WASB; compare coverage with E15 (3 days, $0). Then Blender with
   motion blur and rolling shutter if the gain is real.
5. VLM fault labels for one match, checked by eye (1 to 2 days, under $5).
6. Verification session: 3 phones, a radar gun, a clay court if possible
   (1 day of play, about $100 to $200).

## Sources

Internal:
- `docs/auto-analysis/README.md` (experiments E0 to E17a, hypotheses, decisions)
- `docs/auto-analysis/research/ball-court-tracking.md`
- `docs/ai-points/ai-points-trial.md`
- `docs/analytics/design.md`

Synthetic data and physics:
- https://kiedani.github.io/CVPRW2025
- https://arxiv.org/abs/2504.19863
- https://github.com/KieDani/SpinAndTrajectoryTableTennis
- https://arxiv.org/abs/2511.20250
- https://pure.itu.dk/en/publications/synthnet-leveraging-synthetic-data-for-3d-trajectory-estimation-f/
- https://arxiv.org/abs/2506.05763
- https://arxiv.org/abs/2504.10035
- https://twu.tennis-warehouse.com/learning_center/aerodynamics2.php
- https://www.physics.usyd.edu.au/~cross/TRAJECTORIES/Sports%20Balls.pdf
- https://github.com/google-research/kubric
- https://arxiv.org/abs/2203.03570
- https://docs.blender.org/manual/en/dev/render/cycles/render_settings/motion_blur.html
- https://arxiv.org/pdf/2311.11039
- https://ar5iv.labs.arxiv.org/html/2501.09281
- https://bedlam.is.tue.mpg.de/license.html

Compositing and generative models:
- https://arxiv.org/abs/1902.07296
- https://arxiv.org/pdf/2211.11282
- https://arxiv.org/pdf/2403.11572
- https://arxiv.org/pdf/2005.01802v1.pdf
- https://arxiv.org/abs/2509.18387
- https://arxiv.org/pdf/1411.7911
- https://arxiv.org/abs/2501.09038
- https://github.com/google-deepmind/physics-IQ-benchmark
- https://arxiv.org/pdf/2606.18943
- https://www.deeplearning.ai/the-batch/alibabas-wan-2-2-video-models-adopt-a-new-architecture-to-sort-noisy-from-less-noisy-inputs
- https://the-decoder.com/alibaba-launches-wan2-2-its-improved-open-source-video-generation-model/
- https://osai-index.eu/model/wan
- https://huggingface.co/Qwen/Qwen-Image-Edit
- https://invideo.io/blog/qwen-image-ai-generator/
- https://www.nvidia.com/en-us/ai/cosmos/
- https://github.com/nvidia-cosmos/cosmos-transfer2.5

Structured data and datasets:
- https://github.com/JeffSackmann/tennis_MatchChartingProject
- https://tennisabstract.com/blog/category/match-charting/page/3
- https://www.tennisabstract.com/blog/?p=7627
- https://www.tennisabstract.com/blog/2015/03/10/point-by-point-data-from-the-last-17-grand-slams/
- https://huggingface.co/datasets/Aneeshers/tennis-sackmann-archive
- https://worker-github.shheric.workers.dev/JeffSackmann/tennis_pointbypoint
- https://libreddit.winscloud.net/r/Pickleball/comments/1k0tub9/here_is_a_bunch_of_competitive_pickleball_data
- https://www.dupr.com/post/dupr-and-picklone-partner-to-bring-smarter-match-data-and-dupr-ratings-to-pickleball-players
- https://zenodo.org/records/14653706
- https://pmc.ncbi.nlm.nih.gov/articles/PMC12926558/
- https://openaccess.thecvf.com/content/CVPR2024W/CVsports/papers/Decorte_Multi-Modal_Hit_Detection_and_Positional_Analysis_in_Padel_Competitions_CVPRW_2024_paper.pdf
- https://arxiv.org/html/2512.19327v1
- https://arxiv.org/abs/2610.38042

Web video, law, club platforms:
- https://www.youtube.com/static?template=terms
- https://support.google.com/youtube/answer/15509945
- https://support.google.com/youtube/answer/2797468
- https://www.hcc.edu/library/build-your-oer-course/find-oer/oer-videos/youtube
- https://legalblogs.wolterskluwer.com/copyright-blog/the-new-copyright-directive-text-and-data-mining-articles-3-and-4/
- https://www.garrigues.com/en_GB/garrigues-digital/ai-and-copyright-machine-readable-machine-actionable-opt-out-tdm-question
- https://playsight.com
- https://www.padelbrowser.com/blog/playsight-smart-camera-technology-padel
- https://pushitreplays.com/padel/
- https://courtreserve.com/announcing-save-my-play-integration/
- https://help.wingfield.io/en/player-start-guide
- https://www.itftennis.com/media/6223/wingfield-pat-approval-report-pat-19-019.pdf

Users, privacy, federated learning:
- https://openaccess.thecvf.com/content/ICCV2025/html/Lu_Multi-Modal_Few-Shot_Temporal_Action_Segmentation_ICCV_2025_paper.html
- https://github.com/flwrlabs/flower
- https://arxiv.org/abs/2007.14390
- https://commonvoice.mozilla.org/en/faq
- https://blog.mozilla.org/en/mozilla/news/sharing-our-common-voices-mozilla-releases-the-largest-to-date-public-domain-transcribed-voice-dataset/

Wearables and rival products:
- https://arxiv.org/abs/2507.23215
- https://ieee-dataport.org/node/13886
- https://apps.apple.com/us/app/zepp-tennis/id1248208481
- https://apps.apple.com/us/app/tennis-plus/id1158767577
- https://forums.garmin.com/developer/connect-iq/f/showcase/350591/app-tennis-ai
- https://bluepadel.pages.dev/manual-garmin
- https://apps.apple.com/us/app/swingvision-tennis-pickleball/id989461317
- https://apps.apple.com/kr/app/%ED%85%8C%EB%8B%88%EC%8A%A4-%EC%8A%A4%EC%BD%94%EC%96%B4-%EA%B8%B0%EB%A1%9D-%ED%86%B5%EA%B3%84-datatennis/id6446280954?l=en-GB
- https://www.world.tennis/media/15294/pat-25-037-approval-report-swingvision.pdf
- https://swingvision.zendesk.com/hc/en-us/articles/17866901455387-Exporting-Highlight-Reels-in-Tennis-or-Pickleball
- https://medium.com/left-join/custom-visualization-of-sports-data-in-tableau-e089bec47028

Labelling and VLMs:
- https://aistudio.google.com/docs/video-understanding
- https://aistudio.google.com/docs/pricing
- https://arxiv.org/abs/2509.15602
- https://arxiv.org/abs/2204.06859
- https://arxiv.org/pdf/2603.12217
- https://roboflow.com/compare-labeling-tools/cvat-vs-label-studio
- https://labelstud.io/guide/label_studio_compare

Spoken score and speech:
- https://www.usta.com/en/home/improve/tips-and-instruction/national/tennis-101--sportsmanship.html
- https://www.usta.com/content/dam/usta/pdfs/20180119_USTA_Officiating_Scenarios_and_Interpretations-2018.pdf
- https://github.com/openai/whisper
