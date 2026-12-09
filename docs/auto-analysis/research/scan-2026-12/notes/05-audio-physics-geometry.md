# Audio, physics and geometry: hit sounds, A/V sync, monocular 3D ball flight, spin, self-calibration

Scan date: 2026-12-06. Scope: new or missed work since the research of 2026-11-16
(`../../rally-events-strokes.md` section 6, `../../ball-court-tracking.md` sections 5 and 6) plus
transferable ideas. Items that were already in those files appear here only when there is news
(for example: numbers that were "not read" before and are now read).

Status words: **verified** = I opened the primary page (abstract, HTML paper, PDF or repository)
in this session and saw the fact. **partly verified** = I saw the page, but not every number.
**not verified** = search result snippet only. **analysis** = my own calculation or idea, no
source.

---

## Top ideas to try

Ordered by value for the lab goals (score, hits, speed, landing point) against cost.

1. **Sound travel time tells near hitter from far hitter (and our court from other courts).**
   (analysis) The camera stands 5 to 9 m behind the near baseline. A hit at the near baseline is
   about 6 to 9 m from the phone (16 to 27 ms of sound travel). A hit at the far baseline is about
   29 to 33 m away (84 to 96 ms). The difference is about 68 ms, or 4 frames at 60 fps, for every
   camera position in our matches. The phone has one constant offset between its audio and video
   clocks, which we do not know. But we can measure it from our own video: for each bounce on our
   court, the 3D bounce point is known (ball pixel at the bounce + court homography), so the
   expected delay is distance / 343 m/s. The median of (audio onset - video bounce time -
   distance / c) over a few hundred bounces is the device offset. After that, every audio onset
   that matches a visual event gets a distance. The idea has a published name: "flash-to-bang"
   depth (FBDepth, Sun and Qiu 2022: light-sound time difference on phone videos, up to 50 m,
   55 % lower AbsRel than RGB depth; not peer reviewed). Uses: (a) the last hitter (H22) with no
   loudness rule; (b) a hit with no visual ball event at a plausible delay is from another court;
   (c) a depth prior for the hit point of short segments, where the monocular fit fails (E17a).
   Accuracy budget: onset time error 0.1 to 0.5 ms gives 3 to 17 cm. The video event time is the
   weak part: it must be sub-frame, from the crossing of the fitted flight before and after the
   kink (the FBDepth trick: intersect motion before and after the sound). 2 ms of video timing
   error is 0.7 m of distance, still plenty to split 7 m from 30 m.

2. **Use audio onsets as exact event times in the 3D fit (E17b).** (analysis, grounded in TT
   Sounds numbers) A clean ball impact gives an onset with 0.1 to 0.2 ms error in table tennis
   (Gossard et al. 2024). After the offset and the travel time are removed, the hit and bounce
   times are known 50 to 100 times better than the frame step (16.7 ms). A segment of fewer than
   20 frames with both end times fixed, a bounce on the ground plane, and the coefficient of
   restitution of a tennis ball (ITF ball rule: drop from 254 cm, rebound 135 to 147 cm, so
   e = 0.73 to 0.76 vertical; general knowledge, not checked in this session) has far fewer free
   parameters. This attacks the main failure of E17a (short segments give wrong depth).

3. **Cross-modal self-labelling of the audio hit classifier.** The 2026-10 tennis benchmark
   (Soeiro-Vuong and Rochet, arXiv 2610.38042) shows that a rule system on ball tracks and poses
   finds bounces on phone video (bounce F1 > 0.8 on 3 phone or court-level clips) but its **hit
   timing is too far from the contact frame**, and broadcast-trained spotters nearly fail on phone
   video (E2E-Spot bounce F1 0.130). Audio is the natural fix for hit timing. Recipe: take the
   long, well-fitted WASB flights (E15, E17a); each kink is a hit (horizontal reversal near a
   player) or a bounce (vertical reversal at z ~ 0). The audio onset nearest to the
   delay-corrected kink time gets that label. Train a small CNN on 15 to 30 ms mel patches
   (the TT Sounds recipe: 64 mel bands, 6-layer CNN, 4 ms on a laptop CPU; mel beat MFCC and
   LFCC). Peaks with no visual event inside our rally spans become the "other" class
   (steps, echoes, other courts). No manual labels.

4. **Stereo direction as a consistency check, not as a fixed sector.** (analysis) With the phone
   in landscape, the two microphones are at the two ends of the phone. At an assumed spacing of
   about 14 cm (not measured), the largest time difference between channels is about 0.4 ms,
   about 20 samples at 48 kHz. A fixed "front sector" does not separate our court from the next
   court, because hits near our sidelines at the near baseline are at up to about 35 degrees.
   Instead compare the GCC-PHAT inter-channel delay of the first 2 to 5 ms of the onset (before
   the hall echoes, which arrive later) with the azimuth of the ball pixel at that moment. A
   mismatch means another court. First check on one match that the phone keeps phase between the
   channels (noise suppression or AGC can break it). DCASE 2025 Task 3 is now exactly "stereo
   SELD with distance and on/off-screen" and shows that learned stereo distance is hard (the
   baseline is worse than the average distance of each class), so use geometry, not a learned
   distance.

5. **Model the rolling shutter as a row-dependent time, and self-calibrate it with gravity.**
   (analysis) Each image row is read at t_frame + (row / rows) * t_readout. For a phone at 4K,
   t_readout is likely about 10 to 20 ms (a 2026 smartphone measurement gives 6.58 us per row;
   times 2160 rows is about 14 ms; my multiplication; CineD measures 4.7 ms for one iPhone 15 Pro
   mode). That is close to one frame step at 60 fps, so the ball time stamps in our fit are off by
   up to one frame between the top (far court) and the bottom (near court) of the image. Fix: give
   each detection the time of its row. Estimate t_readout as one global parameter per phone mode:
   the value that makes the fitted vertical acceleration of long flights closest to 9.81 m/s^2
   plus drag. (Android also exposes a rolling-shutter skew value in camera capture metadata;
   not checked in this session.) A 2026 paper (Xue et al., arXiv 2606.31760) even uses the
   shutter skew of one frame to get the 3D and angular speed of a fast sphere; not needed for us,
   but it shows the skew carries timing information.

6. **Use an uplifting network trained on synthetic tennis flights, with our camera as the
   input (the table tennis recipe).** Three 2025-2026 table tennis papers from Augsburg and
   Tuebingen now show that a transformer trained only on synthetic (MuJoCo) flights lifts 2D ball
   tracks plus court keypoints to 3D and spin on real video: spin accuracy 89.5 to 97.1 %
   (Uplifting Table Tennis, WACV 2026), 92.0 % on broadcast (Kienzle et al., CVPRW 2025), and
   TT4D (2026) lifts the whole unsegmented track first and cuts it into shots afterwards. "Where
   Is The Ball" (CVPRW 2025) does the same for tennis with an LSTM and reports on real broadcast
   tennis a landing error of 0.63 m against 3.58 m for SynthNet. For us: generate tennis flights
   (drag, Magnus, bounce with e and friction) seen by our own calibrated camera (f ~ 1700 px,
   3 to 4 m high), train a small transformer, and use it as the initial value or the prior of the
   physics fit. Licences: Uplifting Table Tennis code is GPL-3.0 (use only as a reference);
   TT3D code is MIT.

7. **Lens distortion with GeoCalib or AnyCalib (Apache-2.0), then refine with the court lines.**
   GeoCalib has `simple_radial` and `radial` camera models with weights for distorted images;
   AnyCalib predicts intrinsics for a freely chosen camera model from one image. Use one of them
   to get k1 (and k2) from a median frame, then add k1 to the chamfer court fit of E4 (the court
   lines are straight, so this is the classic plumb-line constraint). PnLCalib (points + lines
   refinement) does not model distortion and is GPL-2.0-or-later: skip.

8. **Apparent gravity as a spin proxy.** (analysis, backed by the trajectory-spin literature)
   Fit each long flight with a free vertical acceleration term. Topspin adds a downward Magnus
   force (larger apparent g), backspin (slice) adds lift. The table tennis papers infer spin from
   curvature and from the change at the bounce (TT3D), and a Hawk-Eye comparison found trajectory
   fitting gives spin rate and axis better than the Hawk-Eye method (not opened). Expect only
   classes (topspin / flat / slice), not rpm, from 60 fps phone video.

9. **Shadow of the ball (outdoor sun) as a second view.** (analysis; no modern paper found) The
   ball, its shadow on the court, and the sun direction lie on one line. The shadow pixel maps to
   court metres through the homography (the shadow is on the ground). The sun direction comes from
   the shadow of a vertical object (net post: 1.07 m; a standing player) in the same frame. The 3D
   ball is the crossing of the camera ray of the ball with the sun ray through the shadow point.
   This gives height and depth per frame with no physics, exactly in the weak direction of E17a.
   Only for hard sun (m1021, m1030). Old work (Reid et al., cited by "Where Is The Ball") used the
   shadow with a reference player; it fails without a clear shadow.

10. **Measure the A/V offset once per phone model with a clap or a ball drop, and watch for two
    pitfalls.** (analysis) (a) AAC has encoder priming (commonly 1024 or 2112 samples, 21 to
    44 ms at 48 kHz; general knowledge, not checked in this session); the MP4 edit list removes it
    only if the decoder honours the edit list. Extract audio with ffmpeg in the same way every
    time. (b) Phone video can have a variable frame rate; use the presentation time stamps of the
    frames, not frame index / 60. An AOSP constant of 1007 ms for the initial A/V delay of
    MediaRecorder appears in a search result (not verified): the start offset can be large, so
    never assume it is zero.

---

## 1. Acoustics of racket sports: hit vs bounce vs step vs net cord; few-label methods

### Takeaway
Table tennis audio is well studied and gives a ready recipe (high-pass, energy-vs-moving-average
onset detector, 15 ms mel patch, small CNN: onset error 0.1 to 0.2 ms, surface F1 0.97). For
tennis, the newer papers are about what the hit sound encodes (impact position, ball speed,
spin), measured in labs; no paper separates tennis hits from bounces, steps and other courts on
amateur phone audio. Padel and squash have a few older classification works (squash has an
explicit "glass" class).

### Cited Findings

| Item | Year | Key idea | Numbers | Code, licence | How we would use it | Status |
|---|---|---|---|---|---|---|
| Gossard, Schmalzl, Ziegler, Zell, "Sound-Based Spin Estimation in Table Tennis: Dataset and Real-Time Classification Pipeline", arXiv 2409.11760 | 2024 | Onset: 10 kHz high-pass (5th-order Butterworth, zero phase), 1 ms frame energy against an exponential moving average. Classifier: 64-band mel of a 15 ms (661 samples at 44.1 kHz) mono patch into a 6-layer CNN. Mel beat MFCC, LFCC and raw spectrogram | Onset error 0.09 ms clean, 0.2 ms with speech-like noise; precision 0.98, recall 1.0 / 0.95. Surface (racket, table, floor, other) P/R/F1 0.97. Spin (back / none / top) 87 / 96 / 78 %. 4.2 ms per sample on an i7 CPU. Table tennis bounces have energy near 11 kHz; racket contact 1.3 to 1.8 ms; signature inside 15 ms. 3,396 samples, 10 rackets | https://github.com/cogsys-tuebingen/tt_sounds ; licence of data/code not stated on the paper page; I could not read the repo licence | Copy the recipe for our hit/bounce/other classifier. For tennis the band must be lower than 10 kHz (tennis contact is about 5 ms, so its energy sits lower; the paper cites about 5 ms); tune the high-pass on our data. The "other" class built from falling objects is a good idea for steps and pickups | verified (HTML paper) |
| Ebenezer, Wu, Wei, Sethuraman, Liu (Amazon Prime Video), "Detection of Audio-Video Synchronization Errors via Event Detection", arXiv 2104.10116 (ICASSP 2021 per the arXiv record; venue not checked) | 2021 | Audio event detector (ResNet pre-trained on ImageNet, on 61 MFCC + delta + delta-delta of 160 ms at 48 kHz) and a video hit detector on 3-frame groups; a sync error is flagged if no visual hit lies from 240 ms before to 80 ms after an audio hit | 6 h of tennis broadcast, 504,300 frames at 25 fps, only 2,443 hit frames (1:200). Audio detector precision 90.2 %, recall 72.8 % (adjusted). Video detector precision 81.25 %, recall 83.87 % | No code seen | Gives a tennis audio-hit baseline on broadcast (stereo AAC 48 kHz like ours). The asymmetric search window is our A/V matching window idea. Note: broadcast audio is mixed close-mic audio, easier than a phone 7 to 33 m away | verified (PDF text). This was "not opened" in the 2026-11-16 file: news = the numbers |
| Takeda et al., "The Influence of Tennis Serve Kinematics on Ball Impact Sound and Post Impact Ball Speed and Spin", Int. J. Racket Sports Science, DOI 10.30827/ijrss.33155 | 2024 | High-speed cameras, motion capture, racket excitation | Impact sound depends on impact position on the strings, ball speed and spin; more spin moves the impact off-centre and lowers the sound | Paper only | Supports "hit loudness and timbre carry stroke information" (serve vs slice). Not a detector | not verified (snippet; the summary also flagged a likely typo in a p-value) |
| Paté et al., serve vibration and sound, Vibration 7(4) 47, DOI 10.3390/vibration7040047 | 2024 | 8 expert players, 3 rackets, 2 spin types, accelerometers + microphone | Acoustic and vibration levels correlate; spectral centroids tend to correlate negatively; racket has only marginal influence | Paper only | Racket model barely matters, so a hit classifier should transfer across players | not verified (snippet) |
| "Hear the Sweet Spot: Tennis Impact Localization via Single-Channel Audio", Applied Sciences 16(14) 7340, DOI 10.3390/app16147340 | 2026 | Sweet-spot / impact position from one microphone | Not read (MDPI returned 403) | Unknown | Possible "clean hit vs frame hit" feature for stats; low priority | not verified (title and DOI only) |
| Russell (Penn State), racket vibration modes | demo page | Frame bending mode, string-bed modes; off-centre hits excite torsion modes (1st torsion about 382 Hz, 2nd bending about 411 Hz in the demo) | Illustrative numbers | n/a | Off-centre hits have more low-frequency ring: one more feature | not verified (snippet) |
| Decorte et al., "Multi-Modal Hit Detection and Positional Analysis in Padel Competitions", CVPRW 2024 | 2024 | Audio sound-event detection + positions | Hit detection average F1 92 % (snippet). Open padel dataset with hit annotations | Paper PDF returned 403 | Only padel audio-hit work found; no glass-wall bounce class seen | not verified (already listed 2026-11-16; news = F1 92 % from snippet) |
| "Audio-based performance evaluation of squash players", arXiv 1704.08765 | 2017 | Impact sounds labelled front wall, racquet, floor, glass or false event | Not read | Not seen | Precedent for a "glass / wall" class for padel | not verified (snippet) |
| Spanish acoustics congress paper on padel/tennis sound events (Elche 2022, ID-168) | 2022 | Padel sound event detection | Ball hits are far fewer than background events: strong class imbalance | n/a | Expect imbalance; use focal loss or balanced sampling | not verified (snippet) |
| Racket-Sports Impact-Synth, Hugging Face `mandipgoswami/racket-sports-impact-synth` | ? | Procedurally generated, physics-informed impact sounds for table tennis, tennis, badminton | Not read | CC-BY-4.0 (snippet) | Possible pre-training data; check quality before use | not verified (snippet) |
| Sharma et al., "Wearable Audio and IMU Based Shot Detection in Racquet Sports", arXiv 1805.05456 | 2018 | Cross-correlation of audio impulses and IMU impacts | Max correlation 0.6 at about -270 ms offset; exact sync "very difficult" | n/a | Shows onset cross-correlation works for a coarse offset | not verified (snippet) |

### Inferences
- A two-stage design (cheap onset detector at high time resolution, then a 15 to 30 ms CNN) is the
  pattern in every work found. Our 9 dB energy peaks are the first stage; what is missing is the
  second stage with labels, which idea 3 makes free.
- Steps (shoe squeaks, landings) are long and low; hits and bounces are short. Duration of the
  onset (the TT Sounds "signature inside 15 ms") is a simple feature before any CNN.
- No source compares the spectrum of a tennis hit with a tennis bounce on a hard court at 7 to
  33 m. This must be measured on our matches (cheap once idea 3 gives labels).

### Gaps
- No tennis paper on hit vs bounce vs step vs other court with a phone; no net-cord sound study.
- No data on how a hall's echo (reverberation time) changes onset detection at 30 m.
- Licence of the TT Sounds dataset unknown (repo licence not readable here).

---

## 2. Our court vs neighbouring courts: stereo, direct-to-reverberant ratio, A/V synchrony

### Takeaway
No sports paper does this. Two general lines exist: (a) DCASE 2025 Task 3, stereo sound event
localisation with distance and on/off-screen classification, and (b) single-microphone distance
estimation from reverberation (DRR). Both show that learned distance is still weak. For us,
geometry (sound delay matched to a visual ball event, inter-channel delay matched to the ball
pixel azimuth) is the stronger and cheaper signal.

### Cited Findings
- DCASE 2025 Task 3 (Shimada, Politis, ..., Mitsufuji; arXiv 2507.12042, 2025): stereo audio
  (24 kHz, made from STARSS23 FOA with a coincident M/S conversion), azimuth only plus distance,
  audio-only and audio-visual tracks, on/off-screen labels. Baselines: DOA error 22 to 25 degrees,
  relative distance error 32 to 41 %, on/off-screen accuracy 77.8 to 80.0 % with about 77.5 % of
  sources off-screen (near chance). The paper says the baseline distance is worse than the class
  mean distance. Code: github.com/partha2409/DCASE2025_seld_baseline; data generator
  github.com/SonyResearch/dcase2025_stereo_seld_data_generator; licences not stated on the page.
  — [arXiv 2507.12042](https://arxiv.org/html/2507.12042v1) (verified)
- Single-channel distance estimation is "largely under-researched"; distance cues are falling
  DRR and SNR. Work: arXiv 2403.17514 (2024, CNN with attention), arXiv 2605.07694 (2026: early
  energy helps, strong reverberation hurts), Fast-SDE arXiv 2606.12339 (2026), DAMSEP arXiv
  2609.29749 (2026, uses DRR to order near/far sources). — [arXiv 2403.17514](https://arxiv.org/html/2403.17514v1),
  [arXiv 2605.07694](https://arxiv.org/html/2605.07694v1), [arXiv 2606.12339](https://arxiv.org/html/2606.12339),
  [arXiv 2609.29749](https://arxiv.org/pdf/2609.29749) (not verified; snippets)
- "Leveraging Reverberation and Visual Depth Cues for SELD with Distance Estimation", arXiv
  2410.22271 (2024). — [arXiv 2410.22271](https://arxiv.org/pdf/2410.22271) (not verified; title only)
- "Sound Localization by Self-Supervised Time Delay Estimation", arXiv 2204.12489 (2022): learns
  the inter-microphone delay with self-supervision. — [arXiv 2204.12489](https://arxiv.org/pdf/2204.12489) (not verified; title only)

### Inferences (analysis)
- Features for a per-onset "our court" score, cheapest first: (1) a visual ball event (kink) of
  our track within the expected delay window (idea 1); (2) consistency of the GCC-PHAT delay with
  the ball azimuth (idea 4); (3) onset sharpness and level relative to the local noise floor
  (near sources have more direct sound, i.e. higher DRR); (4) a learned CNN score (idea 3).
- When the ball track is missing (night, doubles), (2) and (3) still work, so they are worth a
  small test even if (1) is the main signal.
- Neighbouring courts in a hall are mostly to the sides, so their sound delay to the phone is
  10 to 40 ms longer than a near-baseline hit of ours, but similar to a far-court hit. Delay alone
  does not separate them: delay + visual event does.

### Gaps
- Microphone spacing and stereo processing of the Pixel (does the stereo AAC keep inter-channel
  phase?) are not documented in any source found. Measure: clap at known left/right positions.
- No sports study of stereo near/far court separation (confirms the 2026-11-16 gap).

---

## 3. Audio-visual synchronisation and sound travel delay

### Takeaway
Learned A/V sync models exist (Synchformer, MIT licence) and the tennis hit is exactly their
"sparse cue" example, but they work at 40 ms-scale resolution and are heavy. For one fixed phone
the offset is one constant per recording (maybe slow drift), so a physics fit over hundreds of
bounces of known position is more accurate and free. The idea of using the light-sound delay as
depth is published (FBDepth) but not for sports.

### Cited Findings
- Synchformer (Iashin, Xie, Rahtu, Zisserman; arXiv 2401.16423, ICASSP 2024 per the authors'
  site; venue not checked): segment-level contrastive pre-training, then a transformer predicts
  the offset; uses the "hitting the ball" moment as a cue; predicts a -1.2 s offset correctly in a
  shown case. Code: github.com/v-iashin/Synchformer, **MIT** licence (LICENSE file read).
  — [arXiv 2401.16423](https://arxiv.org/html/2401.16423v1) (partly verified: licence verified, paper numbers from snippet)
- SparseSync (Iashin et al., arXiv 2210.07055, 2022): "sync signal is often sparse and
  instantaneous (a tennis volley)"; small distant sources like a ball are hard to localise visually.
  — [arXiv 2210.07055](https://arxiv.org/pdf/2210.07055) (not verified; snippet)
- Periodicity trap (from a tennis A/V study in the same search): at some offsets the sound of
  player 1's hit matches the image of player 2's hit almost perfectly. — search summary of
  [arXiv 2212.01686](https://arxiv.org/pdf/2212.01686) or the Amazon paper; exact source not
  confirmed (not verified)
- Amazon tennis A/V sync detector: see section 1 (verified). Human limits used there (ITU):
  audio early by 50 ms or late by 125 ms is unacceptable. — [Amazon PDF](https://cdn.amazon.science/f2/d9/f482f9f6407694338db069ed4803/detection-of-audio-video-synchronization-errors-via-event-detection.pdf) (verified)
- FBDepth (Sun and Qiu, "Visual-Assisted Sound Source Depth Estimation in the Wild", arXiv
  2207.03074, 2022, "in submission"): depth from the light-sound arrival difference in phone
  videos; finds the video event time by intersecting the optical flow before and after the sound;
  3,000+ phone clips, 20 object types, up to 50 m, AbsRel 55 % lower than RGB depth methods. No
  code. The device offset is learned, not calibrated (per a snippet). — [arXiv 2207.03074](https://arxiv.org/abs/2207.03074) (verified abstract)
- Kushwaha and Roman (WASPAA 2023): distance = speed of sound x arrival delay if the emission time
  is known; in practice it is unknown. — [NSF PAR](https://par.nsf.gov/servlets/purl/10529707) (not verified; snippet)
- Vierinen, Sivasothy, Gustavsson, "Estimating sub-frame time differences in camera image
  sequences", arXiv 2605.29118 (2026): cross-spectral delay between two intensity signals in
  image sequences; better than 50 us between sensor regions of a consumer phone camera; code
  github.com/jvierine/image_xc_delay (licence not checked). — [arXiv 2605.29118](https://arxiv.org/abs/2605.29118) (verified abstract)
- Android start offset: AOSP constant MEDIA_RECORDER_TRACK_INFO_INITIAL_DELAY_MS = 1007 and
  reports of about 1 s audio start delay with MediaRecorder; a 2026 CameraX regression with audio
  out of sync. — search summary (not verified)

### Inferences (analysis)
- Geometry for our setup (camera 3.5 m high, D = 5 to 9 m behind the near baseline, hit height
  1 m, ball on the centre line):

  | Event | Distance to phone | Sound delay |
  |---|---|---|
  | Hit at near baseline | 5.6 to 9.3 m | 16 to 27 ms |
  | Ball at the net | about 17 to 21 m | 49 to 61 ms |
  | Hit at far baseline | 28.9 to 32.9 m | 84 to 96 ms |
  | Near-far difference | about 23.3 to 23.6 m | about 68 ms = 4.1 frames at 60 fps |

  The speed of sound changes about 0.6 m/s per degree C (general knowledge): a 10 degree error is
  under 2 %, which does not matter here.
- Offset estimation procedure: (1) take bounces on our court from the long WASB flights;
  (2) bounce point in metres from the homography; (3) sub-frame bounce time from the crossing of
  the fitted incoming and outgoing flights (row time corrected, idea 5); (4) audio onset in a
  window of 0 to 150 ms after it; (5) offset = median(onset - bounce time - distance / c);
  (6) check stability per 10 minutes (drift). Expect a few ms of spread.
- Synchformer is a fall-back only (for a match with no ball track); it is not built for ms
  precision.

### Gaps
- No measured A/V offset or drift for Pixel 4K60 HEVC recordings in any source. This is the first
  lab measurement to do.
- No sports paper uses the sound delay for the distance of the hitter.

---

## 4. Monocular 3D ball trajectory (newest methods)

### Takeaway
2025-2026 brought a clear recipe from table tennis: detect 2D ball + court keypoints, calibrate
from the court, then lift to 3D with a network trained only on synthetic physics trajectories,
or fit physics with the bounce as anchor. Tennis has one strong data point ("Where Is The Ball":
real-broadcast landing error 0.63 m). Nothing is published for a low phone behind the baseline,
which is the hardest view for depth (TT3D: back view error 22 to 30 cm in table tennis, 2 to 3
times the side view).

### Cited Findings

| Item | Year | Key idea | Numbers | Code, licence | How we would use it | Status |
|---|---|---|---|---|---|---|
| Gossard, Ziegler, Zell, "TT3D: Table Tennis 3D Reconstruction", arXiv 2504.10035 | 2025 | Calibrate from the 4 table corners (U-Net++ segmentation, Hough lines; PnP alternated with a focal line search from f = 1500; no distortion; Kalman over frames). Each segment starts at its table bounce (ray-plane intersection); IPOPT/CasADi optimises the pre-bounce velocity and spin; drag + Magnus; bounce with a Coulomb friction model (rolling vs sliding) | 3D mean error on simulated views from 130 recorded flights: 8.9 / 14.5 / 22.3 cm for side / oblique / back view without noise; 12.4 / 17.1 / 29.8 cm with noise. Corner error 2.39 px | github.com/cogsys-tuebingen/tt3d, **MIT** (LICENSE read; 2026). Project page cogsys-tuebingen.github.io/tt3d | Their calibration is our E17a camera(H) plus a focal search: same idea, confirms ours. Copy the bounce model with friction and the "start each segment at the bounce" anchoring for E17b. The back view (ours) is the worst case: expect tens of cm even at best | verified (HTML paper, LICENSE) |
| Kienzle, Ludwig, Lorenz, Satoh, Lienhart, "Uplifting Table Tennis: A Robust, Real-World Application for 3D Trajectory and Spin Estimation", arXiv 2511.20250 (WACV 2026, from the code URL) | 2025 | Front-end: Segformer++ ball heatmap on 3 frames, filtered by agreement with WASB within 20 px; 13 table keypoints. Back-end: transformer on ball tokens + keypoint tokens + a spin token, time-proportional rotary position code, missing detections dropped. Trained only on about 140,000 MuJoCo flights, 20 to 60 fps sampled, 5 % detection dropout | Back-end reprojection error 3.43 px clean, 5.75 px at half frame rate + 10 % missing. Full pipeline ball m2DRE 9.4 to 12.3 px. Spin (top vs back) 89.5 % (TTHQ, 57 flights), 97.1 % (TTST). No metric 3D ground truth | kiedani.github.io/WACV2026 ; GitHub KieDani/UpliftingTableTennis, **GPL-3.0** (LICENSE.txt read) | Reference design for a tennis uplifter (idea 6). Use WASB agreement filtering like they do. GPL: do not copy code into the app | verified (HTML paper, licence) |
| Kienzle, Schoen, Lienhart, Satoh, "Towards Ball Spin and Trajectory Analysis in Table Tennis Broadcast Videos via Physically Grounded Synthetic-to-Real Transfer", arXiv 2504.19863 (CVPRW 2025) | 2025 | Spin and 3D from the 2D track only; trained only on synthetic data; input representation + augmentations make it transfer | Spin accuracy 92.0 %; reprojection error 0.19 % of the image diagonal | No code link on the abstract page | Proof that spin class is learnable from a 2D track alone | verified (abstract) |
| Rahmanian, Kienzle, Gossard, Kalaria, Lienhart, Sastry, "TT4D: A Pipeline and Dataset for Table Tennis 4D Reconstruction From Monocular Videos", arXiv 2605.01234 (v3 2026-11-22) | 2026 | Lift the whole unsegmented 2D track to 3D first, then cut it into shots from the 3D path; also spin, unreliable detections, heavy occlusion. 140+ h dataset with calibrations | No numbers on the abstract page | No code link on the abstract page; paper CC BY 4.0 | Supports "lift first, segment later": our kink-based segmentation is the weak step for short segments. A whole-rally fit with events as latent variables is the next level after E17b | verified (abstract) |
| Ponglertnapakorn, Suwajanakorn, "Where Is The Ball: 3D Ball Trajectory Estimation From 2D Monocular Tracking", arXiv 2506.05763 (CVsports at CVPR 2025) | 2025 | Each 2D point becomes its camera ray, represented by its crossings with the ground plane and a vertical plane (camera-independent); an LSTM predicts a height per point (so the 3D point always reprojects exactly), then a refinement net; an "end of trajectory" head (soft, for bounces and hits). Simulation-only training | Real broadcast tennis (TrackNet, 81 clips): landing accuracy 87.21 % vs 53.35 % (SynthNet), F1 0.807 vs 0.358, landing error 0.63 m vs 3.58 m. Synthetic NRMSE 0.03 (physics baseline 0.11); at +/-25 px noise 0.14 vs 0.64. About 1 ms per frame on a 2080 Super | Project page where-is-the-ball.github.io; code "will be released"; licence not stated | The ray representation is a neat way to make a learned uplifter camera-agnostic: plug our calibrated camera in and train on synthetic tennis. Their tennis numbers are the only real-tennis 3D landing figures found | verified (HTML paper). News: numbers were "not read" on 2026-11-16 |
| Ertner, Konglevoll, Ibh, Grasshof, "SynthNet", MMSports '24, DOI 10.1145/3689061.3689073 | 2024 | GRU hit/bounce detection + FC net for initial conditions, physics loss, synthetic only | Beaten by "Where Is The Ball" on real tennis (landing error 3.58 m) | github.com/flexfalk/3DTennisBallTrajectory: README only cites the paper, **no LICENSE file** found (all rights reserved by default) | Do not use the code. Weak baseline | verified (README) |
| Soeiro-Vuong, Rochet, "Can Event Detectors Leave the Broadcast Camera? Evidence from Tennis", arXiv 2610.38042 | 2026-10 | Benchmark of bounce/hit detection across broadcast, fixed elevated, phone and court-level views. RallyArb: rule arbitration on ball tracks + poses with no parameters fit on event labels | 8 clips, 345 events (165 bounces, 180 hits), 25 to 60 fps. E2E-Spot (broadcast weights) bounce F1 0.130 on phone/court-level. RallyArb bounce F1 > 0.8 on 3 phone/court clips; held-out: 8 of 11 bounces; hit timing too far from contact. Test pooled: bounce F1 0.621, hit F1 0.459. VLMs miss contact by about 0.1 s. Fine-tuning a spotter: about 0.8 bounce F1 on 2 clips, 0.2 on a grazing phone angle | github.com/David-dsv/tennis-bounce-hit-benchmark: code **MIT**, data **CC BY 4.0** (README); videos not included | Ready evaluation protocol (confusion-aware matcher, bootstrap) for our hit/bounce detector. Confirms: rules on tracks for bounces, audio for hit timing (idea 3) | verified (abstract and README) |
| Uplifting / 3D tennis from broadcast with annotated keyframes (VR tennis broadcasting paper, arXiv 2507.20006) | 2025 | TrackNet at 25 fps + manually annotated keyframes; states that direct 3D from one camera is "infeasible" without them | n/a | n/a | Shows that the keyframe (event) times are the key constraint, which audio can give automatically | not verified (snippet) |
| "Towards Learning Monocular 3D Object Localization From 2D Labels using the Physical Laws of Motion", arXiv 2310.17462 | 2023 | Train a 3D localiser from 2D labels with a physics loss | Not read | Not checked | Possible route to fine-tune an uplifter on our own 2D tracks with no 3D labels | not verified (title) |
| LATTE-MV, arXiv 2503.20936 | 2025 | Table tennis 3D reconstruction from monocular video to anticipate hits | Not read | Not checked | Low priority | not verified (title) |

### Inferences (analysis)
- The common thread of all strong methods: (1) court/table keypoints give the camera per clip;
  (2) physics (gravity, drag, Magnus, bounce model) is either the fit model or the generator of
  synthetic training data; (3) the bounce on a known plane is the anchor. We already have (1) and
  part of (2). The missing parts are a bounce model linking segments (TT3D), sub-frame event
  times (audio, idea 2), and a learned prior for short segments (idea 6).
- The back view is the worst geometry in TT3D's own test. Our camera is a back view. Expect the
  depth error along the court to stay the largest error even after all fixes; report the landing
  point with an uncertainty ellipse elongated along the court.

### Gaps
- No metric 3D ground truth for amateur tennis from a phone anywhere. A cheap lab ground truth:
  bounce marks on clay, or a second phone on the side (two-view triangulation) for one session.

---

## 5. Spin estimation

### Takeaway
Spin class (top / flat / back) from a 2D track alone is now shown to work in table tennis with
synthetic training (89.5 to 97.1 %; 92.0 % on broadcast). Spin from sound also works in table
tennis (spin-applied vs not, F1 0.96 overall). For tennis, only multi-camera trajectory fitting
was found. For our video: classes, not rpm.

### Cited Findings
- Table tennis spin from 2D tracks: see Uplifting Table Tennis and Kienzle et al. 2025 in section
  4 (verified).
- TT3D infers spin from trajectory curvature and the change at the bounce, without pose or
  racket. — [arXiv 2504.10035](https://arxiv.org/html/2504.10035) (verified)
- Tennis: a theoretical trajectory model estimated spin rate and axis more accurately than the
  Hawk-Eye method; best below 4,500 rpm; neither method handled more than 4,500 rpm well
  (multi-camera tracking data). — [PubMed 31783720](https://pubmed.ncbi.nlm.nih.gov/31783720) (not verified; snippet)
- Magnus fitting is sensitive to position noise at low spin. — [arXiv 1905.07967 "Spin Detection in Robotic Table Tennis"](https://arxiv.org/pdf/1905.07967) (not verified; snippet)
- Spin from bounce sound in table tennis: see section 1 (verified).

### Inferences (analysis)
- Practical first step: fit each long flight with a free vertical acceleration (idea 8). Topspin
  forehands should show apparent g clearly above the drag-only model; slices below. Validate on
  strokes classified by pose (E17c).
- The bounce changes more with spin than the flight: topspin keeps more horizontal speed after
  the bounce, slice loses more and bounces lower (general tennis physics, not sourced here). With
  the TT3D-style bounce model fitted per bounce, the friction term is a second spin cue.

### Gaps
- No tennis paper on spin from single-phone video; no published accuracy at 60 fps.

---

## 6. Rolling shutter for fast objects

### Takeaway
No sports paper corrects rolling shutter in ball tracking. One 2026 paper uses rolling-shutter
skew to get the speed of fast spheres from one frame. For us the simple fix (per-row time stamp,
one readout parameter) is enough and probably matters at the frame level.

### Cited Findings
- Xue, Yang, Wang, Shang, "Estimating Velocity of Spheres from Rolling-Shutter Image(s)",
  arXiv 2606.31760 (2026-07): translational and angular velocity of fast spheres from one
  rolling-shutter frame, correspondence-free back-projection; no numbers or code on the page.
  — [chatpaper summary](https://chatpaper.com/paper/305787) (partly verified: aggregator page, not arXiv itself)
- Row-to-row delay of a smartphone camera measured at 6.58 us average (phone model not named).
  — search summary of [arXiv 2605.29118](https://arxiv.org/pdf/2605.29118) (not verified; the
  abstract I opened does not state this number)
- CineD lab test: iPhone 15 Pro minimum rolling shutter 4.7 ms at 3840 x 2160 in one mode.
  — [CineD database](https://www.cined.com/camera-database/?camera=iPhone-15-Pro) (not verified; snippet)
- Classic rectification for handheld phones (Forssen and Ringaby; Ait-Aider et al.).
  — [Linkoping RS dataset paper](https://www.cvl.isy.liu.se/research/rs-dataset/0382.pdf) (not verified)
- A patent uses the elliptical deformation of a fast ball image to compute its motion.
  — [USPTO 8704888](https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/8704888) (not verified)

### Inferences (analysis)
- With a fixed camera, the rolling shutter does not bend the court; it only shifts the time of each
  ball detection by up to t_readout (about 10 to 20 ms, unknown for the Pixel). In the image, the
  near ball is low (late row) and the far ball high (early row). The effect on speed: for a ball
  that crosses many rows per frame (serve, smash, the ball near the camera), the apparent vertical
  speed is biased by a few per cent. On event times: a sub-frame bounce time without row correction
  is wrong by up to about one frame, which matters for idea 1.
- Self-calibration: fit t_readout once per phone mode from long flights (idea 5).

### Gaps
- No measured readout time for the Pixel 4K60 mode. Measure: film a fast-blinking LED or a
  spinning disk, or read the capture metadata.

---

## 7. Camera self-calibration: court lines, player heights, lens distortion, camera moves

### Takeaway
Two new Apache-2.0 single-image calibration models (GeoCalib, AnyCalib) estimate radial
distortion; they are the cheapest way to add distortion to our court fit. Sports-field
calibration work (PnLCalib) is soccer-centric, has no distortion and is GPL. Human height is a
weak scale prior (10 % height error gives more than 10 % scale error) but a fine sanity check of
the vertical direction.

### Cited Findings
- GeoCalib (ETH CVG, ECCV 2024): camera models `pinhole`, `simple_radial` (k1), `radial`
  (k1, k2), `simple_divisional` (strong fisheye); weights "distorted" for distorted images.
  **Apache-2.0** (LICENSE read). — [GitHub cvg/GeoCalib](https://github.com/cvg/GeoCalib) (verified README and licence)
- AnyCalib ("On-Manifold Learning for Model-Agnostic Single-View Camera Calibration", 2025):
  single-image calibration for a freely chosen camera model; weights for pinhole, general, and
  distorted images. **Apache-2.0** (LICENSE read). — [GitHub javrtg/AnyCalib](https://github.com/javrtg/AnyCalib) (verified README and licence)
- PnLCalib (Gutierrez-Perez, Agudo, arXiv 2404.08401, 2024): points + lines non-linear
  refinement for sports field registration; pinhole only ("neglects distortions", distortion is
  future work); soccer keypoints; WC14 homography IoU whole 93.4 %; about 439 ms per frame on a
  2080 Ti. Code **GPL-2.0-or-later** (LICENSE read). — [arXiv 2404.08401](https://arxiv.org/html/2404.08401v5) (verified)
- "A Universal Protocol to Benchmark Camera Calibration for Sports", arXiv 2404.09807 (2024):
  most sports calibration uses a pinhole model; existing criteria are outdated.
  — [arXiv 2404.09807](https://arxiv.org/html/2404.09807v1) (not verified; snippet)
- Fei et al., "Single View Physical Distance Estimation Using Human Pose", ICCV 2021: joint
  estimation of intrinsics, ground plane and 3D points from people of assumed height.
  — [ICCV 2021 paper](https://openaccess.thecvf.com/content/ICCV2021/papers/Fei_Single_View_Physical_Distance_Estimation_Using_Human_Pose_ICCV_2021_paper.pdf) (not verified; snippet)
- Multi-camera sports self-calibration with human and stick poses, arXiv 2604.17567 (2026): the
  average-height prior is weak; a 10 % height error can give more than 10 % scale error.
  — [arXiv 2604.17567](https://arxiv.org/pdf/2604.17567) (not verified; snippet)
- TT3D calibrates from 4 table corners with a focal line search, no distortion, Kalman over time
  (section 4; verified).

### Inferences (analysis)
- Distortion: phone main cameras usually have small radial distortion after the phone's own
  correction, but wide (0.5x) cameras do not. Run GeoCalib `simple_radial` on one median frame
  per match. If |k1| is small, keep pinhole. If not, add k1 to the E4 chamfer fit (court lines are
  straight in the world, so curved lines in the image give k1 directly).
- Net as a vertical reference: the net is 0.914 m at the centre strap and 1.07 m at the posts
  (tennis rules; general knowledge). The top band of the net is a 3D line of known height. Use it
  to check the camera height and tilt from E17a (the homography alone fixes only the ground
  plane). Players add a second vertical check (Fei et al.), not a scale.
- Camera moves: TT3D uses a Kalman filter over per-frame calibrations; our E4b tracker is the
  same idea. For the large move (m1030, minute 60) a learned keypoint detector or GeoCalib-style
  per-frame prediction gives the start value with no guess.

### Gaps
- No source on Pixel main-camera distortion at 4K after in-phone correction.
- No tennis-specific automatic calibration paper newer than the 2026-11-16 list was found.

---

## 8. Ball speed from one camera: accuracy against radar

### Takeaway
Very little validated data. The one peer-reviewed tennis study validates a high-speed (slow
motion) phone app against radar (ICC 0.970). A badminton phone study shows how different
definitions (peak at contact vs radar reading) produce huge gaps. SwingVision has a validity
study (Applied Sciences 2024) whose numbers I could not open.

### Cited Findings
- Athla Velocity app (iPhone high-speed camera) vs Stalker Solo 2 radar for tennis serves, 67 male
  players: ICC 0.970, r^2 0.989, Bland-Altman analysis; radar 5 m behind the server. J. Human
  Sport and Exercise 18(3), 2023, DOI 10.14198/jhse.2023.183.16. — [JHSE PDF](https://rua.ua.es/dspace/bitstream/10045/133640/6/JHSE_18-3_16.pdf) (not verified; snippet)
- SwingVision (v9.8.3) validity study for speed, rotation and placement, Stalker ATS II radar,
  first 100 of 500 shots, iOS only; probably Applied Sciences 14(22) 10476 (2024). Results not read.
  — [MDPI](https://mdpi.com/2076-3417/14/22/10476) (not verified; page returned 403)
- Badminton smash speed on phones (arXiv 2509.05334, 2025, one author): YOLOv5 + Kalman, a 2-point
  court-line scale at the depth of the impact, iPhone 16 at 30 fps, no depth correction. Peak speed
  vs Bushnell radar: MAE 66.4 km/h, RMSE 74.7 km/h (n = 20); the author blames the radar locking on
  late. — [arXiv 2509.05334](https://arxiv.org/html/2509.05334v1) (verified)

### Inferences (analysis)
- Speed definition dominates the error: report "speed at contact" (from the drag fit back to the
  hit time, which audio now fixes exactly) and "average contact-to-bounce" (SwingVision style)
  separately, as the 2026-11-16 file already suggested.
- A radar test remains necessary; nothing found replaces it.

### Gaps
- No published single-phone (30 or 60 fps, behind the baseline) tennis speed error against radar.

---

## 9. Ball shadow for height (outdoor, sun)

### Takeaway
No 2020-2026 paper found that uses the ball shadow for 3D. The idea is old (Reid et al., cited by
"Where Is The Ball") and fails without a clear shadow. For our sunny outdoor matches it is a
cheap per-frame triangulation (idea 9).

### Cited Findings
- Reid et al. used the ball's shadow and a reference player to estimate height; not all lighting
  and weather give enough shadow. Size-based depth (Calandre et al., ping-pong) fails at tennis
  distances. — [Where Is The Ball, related work](https://arxiv.org/html/2506.05763v1) (verified)
- A patent builds the 3D trajectory from on-ground projections of the ball and picks the best
  candidate. — [USPTO 12478848](https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/12478848) (not verified)

### Inferences (analysis)
- Detection: the shadow is a dark blob on the court that moves with the ball; a WASB-like
  detector is not trained for it, but a difference image inside a corridor predicted from the
  ball ray and the sun direction is small enough to search.
- The sun direction can also come from the time stamp and location of the video plus a solar
  position formula; the net post shadow is simpler and needs no metadata.

### Gaps
- No evidence of accuracy. Needs one experiment on m1030 or m1021.

---

## 10. Creative physics: bounce timing, speed priors, court and net geometry

### Takeaway
The physics priors are well known (restitution, court pace, net height); what is new is using
them as hard constraints that join segments, and using audio for the event times. The ITF
documents give the bounce constants.

### Cited Findings
- ITF Court Pace Rating combines the friction coefficient (horizontal speed loss) and the
  coefficient of restitution (vertical rebound); constants quoted: 150 (pace perception), mean
  restitution 0.81 across surfaces, 0.003 temperature coefficient; categories slow (<= 29) to
  fast (>= 45). — [ITF technical booklet 2023](https://www.itftennis.com/media/4420/2023-technical-booklet.pdf) (not verified; snippet said the formula text was garbled)
- TT3D's bounce model: Coulomb friction with rolling vs sliding regimes (threshold 0.4).
  — [arXiv 2504.10035](https://arxiv.org/html/2504.10035) (verified)

### Inferences (analysis)
- Bounce link: at a bounce, the position is shared, the vertical speed flips and scales by e
  (about 0.73 to 0.81 depending on ball and court), the horizontal speed drops by a friction
  term. Fit the flight before and after jointly with these 3 numbers (2 unknown per court, learnt
  over the match). A short post-bounce segment (the ball rises toward the near player, partly
  hidden) is then determined by the long pre-bounce flight.
- Time from bounce to next hit: with the known vertical speed after the bounce, the height of the
  ball at the audio hit time follows; it should be 0.3 to 2 m. A hit at an impossible height marks
  a wrong segment or a wrong A/V offset.
- Net crossing: every rally shot crosses the net plane (y = 0) above 0.914 m (centre) unless it is
  a net-cord let or a fault. This is a cheap constraint on the depth of far-side flights and a
  check of every fit. A sudden track deviation at y = 0 plus an onset at the "net" delay (49 to
  61 ms, table above) marks a net cord.
- Speed priors: amateur groundstrokes 50 to 110 km/h, serves up to about 150 km/h (my assumption,
  close to E17a values of 53 to 74 km/h). Use as a weak prior in the fit; flag fits outside as
  wrong (E17a gave 199 and 368 km/h).

### Gaps
- No source measured e and friction on the hard courts and halls we film; estimate them from our
  own long flights.

---

## Sources

Opened in this session (verified as stated above):
- Gossard et al., Sound-Based Spin Estimation in Table Tennis (2024): https://arxiv.org/html/2409.11760 ; code https://github.com/cogsys-tuebingen/tt_sounds
- Ebenezer et al., Detection of Audio-Video Synchronization Errors via Event Detection (Amazon, 2021): https://cdn.amazon.science/f2/d9/f482f9f6407694338db069ed4803/detection-of-audio-video-synchronization-errors-via-event-detection.pdf ; arXiv https://arxiv.org/abs/2104.10116
- Gossard, Ziegler, Zell, TT3D (2025): https://arxiv.org/html/2504.10035 ; code https://github.com/cogsys-tuebingen/tt3d (MIT)
- Kienzle et al., Uplifting Table Tennis (2025, WACV 2026): https://arxiv.org/html/2511.20250 ; https://kiedani.github.io/WACV2026/ ; https://github.com/KieDani/UpliftingTableTennis (GPL-3.0)
- Kienzle et al., Ball Spin and Trajectory Analysis in Table Tennis Broadcast Videos (CVPRW 2025): https://arxiv.org/abs/2504.19863
- Rahmanian et al., TT4D (2026): https://arxiv.org/abs/2605.01234
- Ponglertnapakorn and Suwajanakorn, Where Is The Ball (CVPRW 2025): https://arxiv.org/html/2506.05763v1 ; https://where-is-the-ball.github.io
- SynthNet code: https://github.com/flexfalk/3DTennisBallTrajectory (no licence file)
- Soeiro-Vuong and Rochet, Can Event Detectors Leave the Broadcast Camera? (2026): https://arxiv.org/abs/2610.38042 ; benchmark https://github.com/David-dsv/tennis-bounce-hit-benchmark (MIT code, CC BY 4.0 data)
- Shimada et al., DCASE 2025 stereo SELD with on/off-screen (2025): https://arxiv.org/html/2507.12042v1
- Sun and Qiu, FBDepth (2022): https://arxiv.org/abs/2207.03074
- Vierinen et al., sub-frame time differences in camera image sequences (2026): https://arxiv.org/abs/2605.29118 ; code https://github.com/jvierine/image_xc_delay
- Synchformer licence (MIT): https://github.com/v-iashin/Synchformer
- PnLCalib (2024): https://arxiv.org/html/2404.08401v5 ; code https://github.com/mguti97/PnLCalib (GPL-2.0-or-later)
- GeoCalib (Apache-2.0): https://github.com/cvg/GeoCalib
- AnyCalib (Apache-2.0): https://github.com/javrtg/AnyCalib
- Badminton smash speed on mobile (2025): https://arxiv.org/html/2509.05334v1
- Xue et al., velocity of spheres from rolling-shutter images (2026), aggregator page: https://chatpaper.com/paper/305787

Seen only in search results (not verified):
- Synchformer paper: https://arxiv.org/abs/2401.16423 ; SparseSync: https://arxiv.org/pdf/2210.07055
- A/V sync perceptual study: https://arxiv.org/pdf/2212.01686
- Wearable audio + IMU shot detection: https://arxiv.org/pdf/1805.05456
- Takeda et al., serve impact sound (IJRSS 2024): https://revistaseug.ugr.es/index.php/IJRSS/article/view/33155
- Pate et al., serve vibration and sound (Vibration 2024): https://doaj.org/article/0b146c7018584cb0a0c07562a2ebb024
- Hear the Sweet Spot (Applied Sciences 2026): https://doi.org/10.3390/app16147340
- Russell, racket vibration demo: https://www.acs.psu.edu/drussell/Demos/tennis/tennis-1.html
- Decorte et al., padel hit detection (CVPRW 2024): https://openaccess.thecvf.com/content/CVPR2024W/CVsports/papers/Decorte_Multi-Modal_Hit_Detection_and_Positional_Analysis_in_Padel_Competitions_CVPRW_2024_paper.pdf
- Squash audio evaluation: https://arxiv.org/pdf/1704.08765
- Padel/tennis sound events (Elche 2022): https://documentacion.sea-acustica.es/publicaciones/Elche22/ID-168.pdf
- Racket-Sports Impact-Synth dataset: https://huggingface.co/datasets/mandipgoswami/racket-sports-impact-synth
- Single-channel distance estimation: https://arxiv.org/html/2403.17514v1 ; https://arxiv.org/html/2605.07694v1 ; https://arxiv.org/html/2606.12339 ; https://arxiv.org/pdf/2609.29749 ; WASPAA 2023 https://par.nsf.gov/servlets/purl/10529707
- SELD with reverberation and visual depth: https://arxiv.org/pdf/2410.22271
- Self-supervised time delay estimation: https://arxiv.org/pdf/2204.12489
- DCASE 2025 Task 3 technical reports: https://dcase.community/documents/challenge2025/technical_reports/DCASE2025_Wu_5_t3.pdf
- Physics-based monocular 3D from 2D labels: https://arxiv.org/pdf/2310.17462
- LATTE-MV: https://arxiv.org/pdf/2503.20936
- VR tennis broadcasting with keyframes: https://arxiv.org/html/2507.20006
- Tennis spin by trajectory model vs Hawk-Eye: https://pubmed.ncbi.nlm.nih.gov/31783720
- Spin detection in robotic table tennis: https://arxiv.org/pdf/1905.07967
- Rolling shutter: https://www.cvl.isy.liu.se/research/rs-dataset/0382.pdf ; CineD https://www.cined.com/camera-database/?camera=iPhone-15-Pro ; ball ellipse patent https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/8704888
- Sports calibration benchmark: https://arxiv.org/html/2404.09807v1 ; human-pose calibration (ICCV 2021): https://openaccess.thecvf.com/content/ICCV2021/papers/Fei_Single_View_Physical_Distance_Estimation_Using_Human_Pose_ICCV_2021_paper.pdf ; human and stick poses (2026): https://arxiv.org/pdf/2604.17567
- Athla Velocity vs radar (JHSE 2023): https://rua.ua.es/dspace/bitstream/10045/133640/6/JHSE_18-3_16.pdf
- SwingVision validity (Applied Sciences 2024, probable): https://mdpi.com/2076-3417/14/22/10476
- Shadow-like trajectory patent: https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/12478848
- ITF technical booklet 2023: https://www.itftennis.com/media/4420/2023-technical-booklet.pdf
- Android A/V start delay (AOSP constant, CameraX report): search summary only, no stable URL

General knowledge used without a source in this session (check before a decision depends on it):
speed of sound 343 m/s at 20 C (+0.6 m/s per C); ITF ball rebound rule (254 cm drop, 135 to 147 cm
rebound); net height 0.914 m centre, 1.07 m posts; AAC encoder priming (1024 or 2112 samples);
Android capture metadata has a rolling-shutter skew field; Pixel microphone spacing about 14 cm
(assumed, not measured).
