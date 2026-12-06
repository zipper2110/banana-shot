# Vision building blocks: ball, court, players, pose, promptable segmentation (scan of 2026-12-06)

Date: 2026-12-06. Earlier research: 2026-11-16 (`../../ball-court-tracking.md`,
`../../rally-events-strokes.md` section 5). This note gives only NEW or
MISSED items, or news about items that the earlier research named.

Evidence labels:

- "Verified": I opened the primary source (LICENSE file, README, model card,
  arXiv page) in this session.
- "Not verified": the claim comes from a search snippet or a secondary page.

Method note: the GitHub API (`gh api`) was blocked in this session. I read the
LICENSE and README files through `raw.githubusercontent.com` (the HEAD
branch) and the Hugging Face API (`/api/models/<id>`, field
`cardData.license`). These are the same files that the API returns.

Project rule (README, section 7): only MIT, Apache-2.0 or BSD for code AND
weights can ship. Other licenses: "ideas only" or "lab teacher only".

## Top picks

| Component | Item | Code license | Weights license | What is new since 2026-11-16 | Verdict |
|---|---|---|---|---|---|
| Ball | WASB-SBDT + a median-background input (method from RacketVision) | MIT (verified) | WASB weights: no license text in MODEL_ZOO (verified); our own retrained weights: ours | RacketVision (AAAI 2026) shows that a median-background input lifts tennis ball recall and cuts the position error by 2x to 4x. Our camera is fixed, so the median frame is free | Try in lab (retrain WASB with 3 extra channels) |
| Ball | BlurBall repository | MIT (verified, a fork of WASB) | Weights on a university Nextcloud, no license text (verified README) | Code and weights are now public. Table tennis dataset with blur labels (64k frames) | Try in lab for table tennis and for the blur idea; ship only own weights |
| Ball | RacketVision | MIT (verified) | HF model repo has no model card (verified 404); dataset card says MIT, but the videos are YouTube broadcasts | Released 2026-04. 150k tennis frames, 435k frames in total, 3 sports | Lab only (pretraining data). Ship needs a data-rights check |
| Ball | TOTNet | MIT (verified) | No weights found | Occlusion-aware 5-frame 3D-conv tracker, CVIU 2026 | Ideas only (train it yourself if occlusion near the player is the main loss) |
| Ball | TrackNetV4 / TrackNetV5 | V4: MIT, TensorFlow (verified); V5: no code found | V4 weight links are placeholders ("#") (verified) | V4 code is now public; gain is 0.2 to 1.5 F1 points | Ideas only |
| Events eval | tennis-bounce-hit-benchmark (RallyArb) | MIT (verified README) | Data CC BY 4.0 (verified README) | 345 bounce/hit labels on 8 clips, including phone and low amateur views at 60 fps. Broadcast-trained E2E-Spot gets bounce F1 0.13 off broadcast | Try in lab (as a test set for E16/E17) |
| Padel data | PadelTracker100 | n/a | Dataset CC BY 4.0 (verified paper) | About 100k frames, ball boxes, players, COCO pose, 6 shot classes | Try in lab (padel ball fine-tune) |
| Court | TVCalib | MIT (verified) | No weights needed for the calibration step | Not new, but missed: differentiable camera calibration from line segments (focal length + pose) | Try in lab (full camera model for E17) |
| Court | GeoCalib, AnyCalib | Apache-2.0 (verified) | Not checked | Single-image focal length and distortion estimate | Try in lab (prior for the focal length and lens distortion) |
| Court | DeepLSD / M-LSD line detectors | MIT / Apache-2.0 (verified) | Not checked | Learned line segments for an automatic first guess after a large camera move (E4b) | Try in lab |
| Court | PnLCalib / No Bells Just Whistles | GPL-2.0-or-later / GPL-2.0 (verified) | PnLCalib soccer weights: CC BY 4.0 (verified) | PnLCalib got a CVIU 2026 version | Ideas only (code); weights are soccer-only |
| Players | RF-DETR Nano / Small (rfdetr 1.13.0, 2026-12-04) | Apache-2.0 (verified) | Apache-2.0 for N, S, M, L detection, all Seg sizes, Keypoint (verified README) | Native CoreML export, Seg models, Keypoint preview | Ship candidate |
| Players | D-FINE N/S, RT-DETRv4-S | Apache-2.0 (verified) | D-FINE HF: Apache-2.0 (verified); RT-DETRv4 checkpoints on Google Drive, no separate text | RT-DETRv4: ECCV 2026, code and checkpoints since 2025-11-17 | D-FINE: ship candidate; RT-DETRv4: try in lab |
| Players | DEIMv2 | Changed on 2026-08-24 to the "DEIMv2 License": non-commercial only (verified) | Same | Was Apache-2.0 before that date (verified old commit) | Do not use |
| Tracking | Roboflow `trackers` 2.7.1 (2026-11-27) | Apache-2.0, clean-room code (verified) | n/a | SORT, ByteTrack, OC-SORT, C-BIoU, BoT-SORT, McByte with SportsMOT scores | Ship candidate (or port the chosen algorithm to Kotlin) |
| Re-ID | Roboflow `reid` (OSNet, FastReID loaders) | Apache-2.0 (verified) | OSNet weights trained on MSMT17 etc.; dataset terms not checked | New package | Lab only; for the product use court side + torso colour + rules |
| Pose | RTMPose / RTMO via rtmlib 0.0.16 (2026-08-04) | Apache-2.0 (verified) | Training-data terms not cleared (unchanged) | mmpose has had no release since 2024-07-12 (verified PyPI) | Try in lab (unchanged); maintenance risk |
| Pose | RF-DETR Keypoint (preview) | Apache-2.0 (verified) | Apache-2.0 (verified README) | One code base with the player detector | Try in lab |
| Pose | Sapiens2 (paper 2026-04) | Sapiens2 License, custom (verified) | Same; bans "biometric processing" (verified) | New | Ideas only |
| 3D body | SAM 3D Body (2025-11) | SAM License (verified) | SAM License, gated (verified) | New | Lab teacher only |
| Segmentation | SAM 3 / SAM 3.1 (2026-03-27) | SAM License (verified) | SAM License, gated (verified) | Text prompts; 3.1 adds "Object Multiplex", about 7x faster at 128 objects on an H100 | Lab teacher only (needs a legal read) |
| Segmentation | EdgeTAM | Apache-2.0 (verified) | Apache-2.0 (verified HF) | CoreML export script in the repository; 16 FPS on an iPhone 15 Pro Max | Try in lab; ship candidate for player masks |
| Open-vocabulary | OWLv2, Grounding DINO tiny, LLMDet tiny, OmDet-Turbo, Florence-2 | Apache-2.0 / MIT | Apache-2.0 / MIT on HF (verified) | LLMDet and OmDet-Turbo are new names for us | Lab teacher; maybe ship (small ones) |

---

## Question 1: What is newer than WASB-SBDT and TrackNetV3 for ball tracking?

### Takeaway

No 2025-2026 tracker clearly beats WASB on our type of video, and no new
tracker has permissive code AND published weights AND tennis results at the
same time. The most useful new item is a method, not a model: RacketVision
shows that a median-background frame as an extra input improves tennis ball
detection a lot. Our camera is fixed, so we can add it to our own WASB
retrain (E15b) at almost no cost.

### Cited Findings

New trackers and code:

- RacketVision (AAAI 2026 oral): code MIT; code and dataset released in 2026-04; three modules BallTrack (TrackNetV3 with a median background), RacketPose (RTMDet-M + RTMPose-M, 5 racket keypoints), TrajPred. Verified: [RacketVision README](https://raw.githubusercontent.com/OrcustD/RacketVision/HEAD/README.md), [LICENSE](https://raw.githubusercontent.com/OrcustD/RacketVision/HEAD/LICENSE).
- RacketVision data: tennis 431 clips / 150,399 frames; total 1,672 clips / 435,179 frames; source is "942 top-level professional game broadcasts on YouTube"; 1080p. Verified: [arXiv 2511.17045v3](https://arxiv.org/html/2511.17045v3). The HF dataset card says MIT (verified: [HF API](https://huggingface.co/api/datasets/linfeng302/RacketVision)). The HF model repo `linfeng302/RacketVision-Models` has no README and no license field (verified: README request returned "Entry not found").
- RacketVision tennis ball results (BM = median background input, #F = frames): WASB with BM, 1 frame: precision 0.937, recall 0.803, mean distance error 3.62 px. TrackNetV3 without BM: 0.904 / 0.725 / 7.95 px. TrackNetV3 with BM: 0.941 / 0.830 / 3.07 px. Multi-sport TrackNetV3 with BM, 4 frames: 0.945 / 0.880 / 1.96 px, mAP 81.9. Single-frame detectors: RTMDet recall 0.477, YOLO11 recall 0.416. Verified: [arXiv 2511.17045v3](https://arxiv.org/html/2511.17045v3).
- BlurBall code is now public. The repository is a fork of WASB-SBDT with an MIT license (copyright line of NTT), and it gives the weights of BlurBall, WASB, TrackNetV2, ResTrackNetV2, BallSeg, DeepBall and MonoTrack on a University of Tuebingen Nextcloud link. The README states no license for the weights. Verified: [BlurBall README](https://raw.githubusercontent.com/cogsys-tuebingen/blurball/HEAD/README.md), [LICENSE](https://raw.githubusercontent.com/cogsys-tuebingen/blurball/HEAD/LICENSE).
- WASB MODEL_ZOO.md has no license text for the weights (verified: [MODEL_ZOO.md](https://raw.githubusercontent.com/nttcom/WASB-SBDT/HEAD/MODEL_ZOO.md)). The repository LICENSE is MIT (verified: [LICENSE](https://raw.githubusercontent.com/nttcom/WASB-SBDT/HEAD/LICENSE)). Unchanged since the last research; the weight license is still only implied by the repository license.
- TrackNetV4 official code: TensorFlow, MIT (copyright 2025), ICASSP 2025. The results file has "[Download](#)" placeholders, not real weight links. Tennis game-level split: TrackNetV2 F1 97.3 against TrackNetV2+Motion 97.5; "new tennis" set: V2 86.53, V4 Type A 88.05, V4 Type B 88.13; speeds of about 155 to 241 FPS at 512 x 288 (GPU not stated). Verified: [TrackNetV4 README](https://raw.githubusercontent.com/TrackNetV4/TrackNetV4/HEAD/README.md), [RESULT.md](https://raw.githubusercontent.com/TrackNetV4/TrackNetV4/HEAD/docs/RESULT.md), [LICENSE](https://raw.githubusercontent.com/TrackNetV4/TrackNetV4/HEAD/LICENSE).
- TrackNetV5 (arXiv 2512.02789, v4 of 2026-01-13): motion direction decoupling + transformer residual refinement head; F1 0.9859 and accuracy 0.9733 on the TrackNetV2 dataset; FLOPs +3.7 % over V4. No code link on the arXiv page. Verified: [arXiv 2512.02789](https://arxiv.org/abs/2512.02789).
- TOTNet (CVIU 2026): occlusion-aware tracker with 3D convolutions, visibility-weighted loss, occlusion augmentation; 5 input frames in the training command; tested on tennis, badminton and table tennis; RMSE 37.30 to 7.19 against an unnamed earlier best method; fully occluded frame accuracy 0.63 to 0.80. Code MIT. I found no released weights. Its TTA table tennis dataset is "research purposes only", commercial use prohibited. Verified: [arXiv 2508.09650](https://arxiv.org/abs/2508.09650), [TOTNet README](https://raw.githubusercontent.com/AugustRushG/TOTNet/HEAD/README.md), [LICENSE](https://raw.githubusercontent.com/AugustRushG/TOTNet/HEAD/LICENSE).
- Physics-guided 3D tracking of fast small objects (arXiv 2510.20126): uses an RGB-D camera, racquetball, no code. Not usable for a phone camera. Verified: [arXiv 2510.20126](https://arxiv.org/abs/2510.20126).

Evaluation data for non-broadcast views (new):

- "Can Event Detectors Leave the Broadcast Camera? Evidence from Tennis" (arXiv 2610.38042, 2026-10-27): 345 frame-level bounce and hit labels on 8 clips (broadcast, fixed elevated, phone, court-level, grazing phone). Broadcast-trained E2E-Spot: pooled bounce F1 0.130 on phone and court-level clips. RallyArb, a rule layer over a ball track and player poses with no fitted parameters, gets bounce F1 above 0.8 on three phone and court-level clips. Fine-tuned E2E-Spot: about 0.8 on two clips, about 0.2 on the grazing angle. Zero-shot VLMs miss the contact frame by about 0.1 s. Verified: [arXiv 2610.38042](https://arxiv.org/abs/2610.38042).
- The benchmark repository: code MIT, data CC BY 4.0, source videos not included; clips include `clay_am_40s` (fixed camera, indoor clay, amateur, 60 fps), `grass_am_40s` (low-angle amateur, near-only, 60 fps), `felix` (static phone, grazing angle, 60 fps); replay fixtures with per-frame ball centres and poses. Verified: [benchmark README](https://raw.githubusercontent.com/David-dsv/tennis-bounce-hit-benchmark/HEAD/README.md). I did not find a LICENSE file at the repository root (raw request 404); the README names `LICENSE-CODE` and `LICENSE-DATA`.

Padel and pickleball:

- PadelTracker100 (Data in Brief, vol. 65, 2026-02-11): about 100k frames from two World Padel Tour 2022 finals, 1920 x 1080, 30 fps, one main camera; ball boxes, player boxes and court positions, 17 COCO keypoints, 6 shot classes on 40,135 frames; license CC BY 4.0; Zenodo DOI 10.5281/zenodo.17020011. Verified: [PMC12926558](https://pmc.ncbi.nlm.nih.gov/articles/PMC12926558/).
- An open-source padel project (courtvision-racket-analytics) replaced TrackNet with WASB tennis weights in 2026-11: ball found on 70 % of frames against 66 % for TrackNet; they plan a padel fine-tune from PadelTracker100 or RF-DETR for a small object. Verified (project's own numbers): [GitHub issue #61](https://github.com/AbdelrahmanAhmed3/courtvision-racket-analytics/issues/61).
- Pickleball: I found only Roboflow Universe datasets and models (several CC BY 4.0 datasets, one "MIT" listing). No paper, no tracker with a benchmark. Not verified: [Roboflow Universe search results](https://universe.roboflow.com/cv-0dtgd/pickleballhawkeyelite).

### Inferences

- The median-background input is the cheapest new gain for us. The lab already fixes false positives on fixed bright dots with a track filter. A background channel lets the network itself ignore static objects. It will not fix player heads or insects (they move).
- Multi-sport training helped in RacketVision. A WASB retrain on RacketVision tennis + table tennis + PadelTracker100 + our pseudo-labels (E15b) is a reasonable lab plan. Before a shipped model uses RacketVision data, the rights to YouTube broadcast frames need a decision. PadelTracker100 (CC BY 4.0) is clean with attribution.
- The RallyArb result supports the lab direction (rules and physics on a ball track, not a broadcast-trained event spotter). The benchmark has 60 fps amateur and low-camera clips. It can be a small external test set for hits and bounces (E16, E17), but the source videos are not included; only the fixtures (ball centres and poses) are. So it tests the event layer, not our ball tracker.
- TrackNetV4/V5 and TOTNet do not justify a switch. Their gains are on broadcast data and are small, or there are no weights.

### Gaps

- No 2025-2026 tracker reports results on night video, doubles, or insects. I found none.
- No speed numbers on an RTX 3060 or an M1 for any of the new trackers.
- The license of the BlurBall Nextcloud weights and the RacketVision HF weights is not stated. Ask the authors if they matter.
- TrackNetV5 code: not found.
- I did not find a DETR-based ball tracker paper with tennis numbers. RacketVision shows that single-frame detectors (RTMDet, YOLO11) have low recall (0.42 to 0.48) on tennis balls.

---

## Question 2: Which court detection or calibration methods transfer to tennis and padel?

### Takeaway

The sports-field-registration leaders (PnLCalib, No Bells Just Whistles) are
GPL code with soccer-only weights. The useful permissive pieces are TVCalib
(MIT, calibration from line segments), single-image intrinsics estimators
(GeoCalib, AnyCalib, Apache-2.0), and learned line detectors (DeepLSD MIT,
M-LSD Apache-2.0). Our chamfer fit already does the core job. These pieces can
add a full camera model (with lens distortion) and an automatic first guess.

### Cited Findings

- PnLCalib: code GPL-2.0-or-later; "pre-trained model weights published under GitHub Releases are licensed separately under CC BY 4.0"; weights are soccer (SoccerNet, WC14, TSWC, WorldPose); HRNetV2-W48 keypoint and line models. Verified: [PnLCalib LICENSE](https://raw.githubusercontent.com/mguti97/PnLCalib/HEAD/LICENSE), [README](https://raw.githubusercontent.com/mguti97/PnLCalib/HEAD/README.md). A CVIU 2026 version exists (not verified: [CVIU 2026 PDF](http://www.iri.upc.edu/people/aagudo/Papers/JCR/CVIU/CVIU2026/mgutierrezperez_aagudo_cviu26.pdf)).
- No Bells Just Whistles: GPL-2.0. Verified: [LICENSE](https://raw.githubusercontent.com/mguti97/No-Bells-Just-Whistles/HEAD/LICENSE).
- TVCalib: MIT. Verified: [LICENSE](https://raw.githubusercontent.com/MM4SPA/tvcalib/HEAD/LICENSE). Method: camera pose and focal length from line and point correspondences (not verified, search snippet: [arXiv 2207.11709](https://arxiv.org/pdf/2207.11709)).
- "Can Geometry Save Central Views for Sports Field Registration?" (CVPRW 2025): points and lines from the centre circle and halfway line when few markings show. Not verified: [CVF PDF](https://openaccess.thecvf.com/content/CVPR2025W/CVSPORTS/papers/Magera_Can_Geometry_Save_Central_Views_for_Sports_Field_Registration_CVPRW_2025_paper.pdf).
- GeoCalib (Apache-2.0) and AnyCalib (Apache-2.0): verified LICENSE files: [GeoCalib](https://raw.githubusercontent.com/cvg/GeoCalib/HEAD/LICENSE), [AnyCalib](https://raw.githubusercontent.com/javrtg/AnyCalib/HEAD/LICENSE). Their weight licenses: not checked.
- DeepLSD: MIT ([LICENSE](https://raw.githubusercontent.com/cvg/DeepLSD/HEAD/LICENSE)); M-LSD: Apache-2.0 ([LICENSE](https://raw.githubusercontent.com/navervision/mlsd/HEAD/LICENSE)); GlueStick (line matching): MIT ([LICENSE](https://raw.githubusercontent.com/cvg/GlueStick/HEAD/LICENSE)). Verified.
- Roboflow `sports` (soccer pitch keypoints and tools): MIT. Verified: [LICENSE](https://raw.githubusercontent.com/roboflow/sports/HEAD/LICENSE).
- TennisCourtDetector (yastrebksv): no LICENSE file at the repository root (raw 404, verified). A Hugging Face re-upload of its dataset is labelled MIT (verified HF API: [Gholamreza/tennis_court_keypoints_dataset](https://huggingface.co/api/datasets/Gholamreza/tennis_court_keypoints_dataset)), but the uploader is not the author. Treat it as unclear.
- MIT tennis projects with ResNet-50 14-keypoint court models exist (Tennis-Vision, tennis-analysis-system). Not verified (search snippets): [Tennis-Vision](https://github.com/HarshTomar1234/Tennis-Vision), [tennis-analysis-system](https://github.com/SaadAbdElGhaffar/tennis-analysis-system). They train on the TennisCourtDetector data (broadcast).
- OpenCourtVision ("local tennis match-video engine: point detection, highlights and score tracking. MIT") appeared in a search. The GitHub page returned 404 on 2026-12-06. Not verified: [OpenCourtVision](https://github.com/vo-enterprises/OpenCourtVision).
- No padel court keypoint model or padel calibration code was found (search). Not verified.

### Inferences

- A tennis or padel court is a known line model. The PnLCalib/TVCalib idea (fit points AND lines) is the same as our chamfer refinement. The new value is a full camera model: TVCalib-style optimisation over focal length, pose and (optional) radial distortion. E17a now assumes no distortion; phone wide lenses have some.
- GeoCalib/AnyCalib can give a focal-length and distortion prior from one frame. Compare it with the focal length that E17a derives from the homography (1672 to 1738 px).
- For the large camera move in E4b, a learned line detector (DeepLSD or M-LSD) plus a RANSAC fit of the court model can give a first guess with no start position. This is an idea, not a tested method.
- For padel, we must label our own court keypoints. The court has glass walls and different lines. No public model exists.

### Gaps

- No tennis results for TVCalib, PnLCalib or NBJW were found.
- Weight licenses of GeoCalib, AnyCalib, DeepLSD and M-LSD were not checked.

---

## Question 3: Which small permissive player detectors, multi-object trackers and re-ID tools are current?

### Takeaway

RF-DETR (now 1.13.0, 2026-12-04) is the main ship candidate: Apache-2.0 for
code and the N/S/M/L detection weights, with a native CoreML export. D-FINE
and RT-DETRv4 are Apache-2.0 alternatives. DEIMv2 changed to a
non-commercial license in 2026-08 and must not be used. Roboflow `trackers`
(Apache-2.0) gives clean-room ByteTrack, OC-SORT, BoT-SORT and McByte with
SportsMOT scores. BoxMOT is AGPL.

### Cited Findings

Detectors:

- RF-DETR README: "The rfdetr package, RF-DETR Nano, Small, Medium and Large detection, every RF-DETR-Seg size (Nano through 2XLarge), and RF-DETR Keypoint are released under the Apache 2.0 license". Atto, Femto, Pico, XL, 2XL detection need `rfdetr[plus]` under PML 1.0. COCO AP50:95 and T4 latency: N 48.4 / 2.3 ms / 30.5 M params / 384 px; S 53.0 / 3.5 ms / 512 px; M 54.7 / 4.4 ms; L 56.5 / 6.8 ms. Seg-N 40.3 / 3.4 ms. Verified: [RF-DETR README](https://raw.githubusercontent.com/roboflow/rf-detr/HEAD/README.md).
- RF-DETR release cadence: 1.12.0 (2026-11-06), 1.12.1 (2026-11-12), 1.13.0 (2026-12-04). Verified: [PyPI JSON](https://pypi.org/pypi/rfdetr/json).
- RF-DETR has a native CoreML export (no ONNX step), with an FP16 option for the Apple Neural Engine. Not verified (search snippet): [CoreML cookbook](https://rfdetr.roboflow.com/latest/cookbooks/export-coreml/).
- The same README states that YOLOv8, YOLO11 and YOLO26 are AGPL-3.0. Verified: [RF-DETR README](https://raw.githubusercontent.com/roboflow/rf-detr/HEAD/README.md).
- D-FINE: Apache-2.0 (verified [LICENSE](https://raw.githubusercontent.com/Peterande/D-FINE/HEAD/LICENSE)); HF weights `ustc-community/dfine-small-coco` Apache-2.0 (verified [HF API](https://huggingface.co/api/models/ustc-community/dfine-small-coco)).
- RT-DETRv4: Apache-2.0; ECCV 2026; distils vision foundation model features during training; S: AP 49.8, 3.66 ms T4; M: 53.7, 5.91 ms; checkpoints on Google Drive since 2025-11-17. Verified: [README](https://raw.githubusercontent.com/RT-DETRs/RT-DETRv4/HEAD/README.md), [LICENSE](https://raw.githubusercontent.com/RT-DETRs/RT-DETRv4/HEAD/LICENSE).
- RT-DETRv2 HF weights `PekingU/rtdetr_v2_r18vd`: Apache-2.0. Verified: [HF API](https://huggingface.co/api/models/PekingU/rtdetr_v2_r18vd).
- LW-DETR: Apache-2.0 (verified [LICENSE](https://raw.githubusercontent.com/Atten4Vis/LW-DETR/HEAD/LICENSE)). YOLOX: Apache-2.0 (verified [LICENSE](https://raw.githubusercontent.com/Megvii-BaseDetection/YOLOX/HEAD/LICENSE)).
- DEIM (v1): Apache-2.0 (verified [LICENSE](https://raw.githubusercontent.com/Intellindust-AI-Lab/DEIM/HEAD/LICENSE)).
- DEIMv2: the current LICENSE.md is the "DEIMv2 License", "solely for Non-Commercial Purposes", "No rights are granted for Commercial Use", and it covers model weights. The LICENSE was changed on 2026-08-24 ("docs: update license information"); the commit of 2025-09-25 had Apache-2.0. Verified: [current LICENSE](https://raw.githubusercontent.com/Intellindust-AI-Lab/DEIMv2/HEAD/LICENSE), [LICENSE at 3e491c6](https://raw.githubusercontent.com/Intellindust-AI-Lab/DEIMv2/3e491c6/LICENSE), [commit history](https://github.com/Intellindust-AI-Lab/DEIMv2/commits/main/LICENSE).
- SAHI (sliced inference for small objects): MIT. Verified: [LICENSE](https://raw.githubusercontent.com/obss/sahi/HEAD/LICENSE).

Trackers:

- Roboflow `trackers` 2.7.1 (2026-11-27), Apache-2.0, "clean-room implementations" of SORT, ByteTrack, OC-SORT, BoT-SORT, C-BIoU and McByte; "Ship it inside closed-source products — unlike AGPL-3.0 alternatives such as BoxMOT". SportsMOT HOTA: SORT 70.8, ByteTrack 73.0, OC-SORT 71.7, C-BIoU 73.1, BoT-SORT 73.8, BoT-SORT + ReID 75.5, McByte 76.5 (McByte uses propagated SAM/Cutie masks). Verified: [trackers README](https://raw.githubusercontent.com/roboflow/trackers/HEAD/README.md), [PyPI](https://pypi.org/pypi/trackers/json).
- Original repositories: ByteTrack MIT, OC_SORT MIT, BoT-SORT MIT, Deep-OC-SORT MIT. BoxMOT: AGPL-3.0. Verified LICENSE files: [ByteTrack](https://raw.githubusercontent.com/ifzhang/ByteTrack/HEAD/LICENSE), [OC_SORT](https://raw.githubusercontent.com/noahcao/OC_SORT/HEAD/LICENSE), [BoT-SORT](https://raw.githubusercontent.com/NirAharon/BoT-SORT/HEAD/LICENSE), [Deep-OC-SORT](https://raw.githubusercontent.com/GerardMaggiolino/Deep-OC-SORT/HEAD/LICENSE), [BoxMOT](https://raw.githubusercontent.com/mikel-brostrom/boxmot/HEAD/LICENSE).

Re-identification:

- Roboflow `reid`: Apache-2.0; loads OSNet and FastReID checkpoints (example `osnet_x1_0_msmt17_combineall`); 512-d embeddings. Verified: [reid README](https://raw.githubusercontent.com/roboflow/re-ID/HEAD/README.md), [LICENSE](https://raw.githubusercontent.com/roboflow/re-ID/HEAD/LICENSE).
- torchreid (deep-person-reid): MIT; FastReID: Apache-2.0. Verified: [deep-person-reid LICENSE](https://raw.githubusercontent.com/KaiyangZhou/deep-person-reid/HEAD/LICENSE), [fast-reid LICENSE](https://raw.githubusercontent.com/JDAI-CV/fast-reid/HEAD/LICENSE).

### Inferences

- With 2 to 4 players and a fixed camera, the tracker is not the hard part. ByteTrack or OC-SORT logic is about 300 lines; a Kotlin port from the Apache clean-room code is simple. The court model (player in court metres) is a stronger cue than appearance.
- Re-ID for an end change: the public re-ID weights come from person re-ID datasets (MSMT17, Market-1501, DukeMTMC). Their terms are often research-only (not verified in this scan). The lab already has a working colour + pose + rules method (E11, E12). A small embedding trained on our own crops is cleaner than public re-ID weights.
- RT-DETRv4 trains with a foundation-model teacher. Check which teacher (DINOv3 has its own license) before shipping its weights. Not verified.
- DEIMv2 forks that copied the code before 2026-08-24 may still carry Apache-2.0. Do not depend on this; use D-FINE or RF-DETR.

### Gaps

- No small-object AP for players at the far baseline was found for any detector.
- No measured RF-DETR speed on an RTX 3060 or M1. One snippet lists RF-DETR Nano at 8.6 ms on an M4 Max through Apple Core AI (not verified: [HF card](https://huggingface.co/mlboydaisuke/RF-DETR-CoreAI)).

---

## Question 4: Which pose models and 3D lifting models are current, and what are the weight licenses?

### Takeaway

No new permissive pose model replaces RTMPose/RTMO. RF-DETR Keypoint
(Apache-2.0, preview) is a new option in the same code base as the detector.
Sapiens2 (Meta, 2026) has a custom license with a ban on "biometric
processing", so it is ideas only. MMPose has had no release since 2024-07,
but rtmlib (Apache-2.0) is still updated (0.0.16, 2026-08-04).

### Cited Findings

- rtmlib 0.0.16 released 2026-08-04, Apache-2.0; mmpose last release 1.3.2 on 2024-07-12. Verified: [rtmlib PyPI](https://pypi.org/pypi/rtmlib/json), [mmpose PyPI](https://pypi.org/pypi/mmpose/json).
- MMPose, ViTPose, DWPose repositories: Apache-2.0. Verified LICENSE files: [mmpose](https://raw.githubusercontent.com/open-mmlab/mmpose/HEAD/LICENSE), [ViTPose](https://raw.githubusercontent.com/ViTAE-Transformer/ViTPose/HEAD/LICENSE), [DWPose](https://raw.githubusercontent.com/IDEA-Research/DWPose/HEAD/LICENSE).
- ViTPose++ small and ViTPose base on Hugging Face: Apache-2.0. Verified: [vitpose-plus-small](https://huggingface.co/api/models/usyd-community/vitpose-plus-small), [vitpose-base-simple](https://huggingface.co/api/models/usyd-community/vitpose-base-simple).
- RF-DETR Keypoint (preview): Apache-2.0, COCO keypoint AP 71.8, 9.7 ms on T4. Verified license (README); numbers not verified (search snippet): [RF-DETR README](https://raw.githubusercontent.com/roboflow/rf-detr/HEAD/README.md).
- RTMO is faster than RTMPose with about 4 or more people (ONNX Runtime). Not verified: [RTMO paper](https://arxiv.org/html/2312.07526v2).
- ER-Pose (arXiv 2603.08681, 2026-03): YOLO-style one-stage pose model; license and weights not found. Not verified: [arXiv 2603.08681](https://arxiv.org/pdf/2603.08681).
- Sapiens2: "Sapiens2 License" (custom, Meta). It grants use, distribution and derivative works, but forbids use "for biometric processing", "for purposes of surveillance", and some other uses; distribution only under the same agreement. HF `facebook/sapiens2-pose-0.4b`: 308 keypoints, top-down with an RTMDet detector, paper arXiv 2604.21681. Verified: [Sapiens2 LICENSE](https://raw.githubusercontent.com/facebookresearch/sapiens2/HEAD/LICENSE.md), [model card](https://huggingface.co/facebook/sapiens2-pose-0.4b/raw/main/README.md). Sapiens v1 is still CC BY-NC 4.0 (verified [LICENSE](https://raw.githubusercontent.com/facebookresearch/sapiens/HEAD/LICENSE)).
- SAM 3D Body (Meta, 2025-11): SAM License; HF `facebook/sam-3d-body-dinov3` gated. Verified: [LICENSE](https://raw.githubusercontent.com/facebookresearch/sam-3d-body/HEAD/LICENSE), [HF API](https://huggingface.co/api/models/facebook/sam-3d-body-dinov3).
- 3D lifting: MotionBERT Apache-2.0, MotionAGFormer Apache-2.0 (code). Verified: [MotionBERT LICENSE](https://raw.githubusercontent.com/Walter0807/MotionBERT/HEAD/LICENSE), [MotionAGFormer LICENSE](https://raw.githubusercontent.com/TaatiTeam/MotionAGFormer/HEAD/LICENSE).
- RacketVision gives a racket pose model (RTMDet-M + RTMPose-M, 5 racket keypoints); tennis racket PCK@0.2 about 89.6 %. Verified: [README](https://raw.githubusercontent.com/OrcustD/RacketVision/HEAD/README.md), [arXiv 2511.17045v3](https://arxiv.org/html/2511.17045v3).

### Inferences

- For stroke type (E17c), racket keypoints may help more than full-body 3D. The RacketVision racket model is MIT code; its training data are broadcast frames, so treat it as a lab tool.
- 3D lifting models are usually trained on Human3.6M, which has non-commercial terms (from general knowledge; not verified here). Their weights are therefore a risk even when the code is Apache-2.0. For tennis strokes, 2D pose sequences are probably enough at first.
- "Biometric processing" in the Sapiens2 license is not defined in the text I read; pose of identifiable players could fall under it. Do not use it, also not as a teacher, without a legal read.

### Gaps

- No measured pose speed on an RTX 3060 or M1 in this scan (the earlier note has CPU and GTX 1660 Ti numbers).
- The dataset terms of the RTMPose body weights (AIC, CrowdPose, MPII and others) are still not cleared (unchanged from the earlier research).

---

## Question 5: Which promptable segmentation, tracking and open-vocabulary models can serve, and can they be zero-shot labelers (teachers)?

### Takeaway

SAM 3 and SAM 3.1 (text prompts such as "tennis ball" or "person") are under
the custom SAM License. It permits commercial use and redistribution under
its own terms, but it is not MIT/Apache/BSD, so by the project rule it is a lab
teacher only. SAM 2.1, EfficientTAM and EdgeTAM are Apache-2.0 and can ship;
EdgeTAM now has a CoreML export. For open-vocabulary teachers, OWLv2,
Grounding DINO tiny, LLMDet, OmDet-Turbo (Apache-2.0) and Florence-2 (MIT) are
clean. YOLO-World (GPL-3.0) and YOLOE (AGPL-3.0) are not.

### Cited Findings

- SAM 3 code: "SAM License", last updated 2025-11-19. Grant: "use, reproduce, distribute, copy, create derivative works of, and make modifications"; distribution of SAM Materials and derivative works only under this agreement with a copy of it; a ban on reverse engineering; trade-control and military/ITAR exclusions. The text has no ban on commercial use. Verified: [SAM 3 LICENSE](https://raw.githubusercontent.com/facebookresearch/sam3/HEAD/LICENSE).
- HF `facebook/sam3` (2025-11-20) and `facebook/sam3.1` (2026-03-27): license "other", gated (manual approval). Verified: [sam3](https://huggingface.co/api/models/facebook/sam3), [sam3.1](https://huggingface.co/api/models/facebook/sam3.1).
- SAM 3 has 848M parameters: a detector and a tracker that share a vision encoder; needs CUDA 12.6+. Verified: [SAM 3 README](https://raw.githubusercontent.com/facebookresearch/sam3/HEAD/README.md).
- SAM 3.1 (2026-03-27): "Object Multiplex" groups objects into buckets; "~7x speedup at 128 objects on a single H100" against SAM 3; better VOS on 6 of 7 benchmarks; mixed results on SA-Co/VEval. Verified: [RELEASE_SAM3p1.md](https://raw.githubusercontent.com/facebookresearch/sam3/main/RELEASE_SAM3p1.md). Throughput 16 to 32 FPS on one H100 for medium object counts: not verified (search summary).
- SAM 3 paper limitation: weak zero-shot generalisation to fine-grained out-of-domain concepts; fine-tuning on small human-labelled sets helps. Not verified (search summary): [arXiv 2511.16719](https://arxiv.org/pdf/2511.16719). A distilled student (PicoSAM3) over-segments when the target region is too small. Not verified: [arXiv 2603.11917](https://arxiv.org/pdf/2603.11917).
- I found no test of SAM 3 on tennis balls or other small fast sports balls (two searches).
- EfficientSAM3 (distilled from SAM 1/2/3 into RepViT, TinyViT, EfficientViT; text encoders into MobileCLIP; v0.4.0 2026-06-11): HF card license apache-2.0 (verified [HF API](https://huggingface.co/api/models/Simon7108528/EfficientSAM3)); the README says "licensed under the Apache 2.0 License" and "Please refer to their respective licenses" for SAM3 and others (verified [README](https://raw.githubusercontent.com/SimonZeng7108/efficientsam3/HEAD/README.md); no LICENSE file at the root, raw 404).
- SAM 2 code Apache-2.0; HF `facebook/sam2.1-hiera-tiny` Apache-2.0. Verified: [LICENSE](https://raw.githubusercontent.com/facebookresearch/sam2/HEAD/LICENSE), [HF API](https://huggingface.co/api/models/facebook/sam2.1-hiera-tiny).
- EdgeTAM: Apache-2.0 code and HF weights; "22x faster than SAM 2", "16 FPS on iPhone 15 Pro Max without quantization"; a CoreML export script for iOS/macOS (`coreml/export_to_coreml.py`). Verified: [EdgeTAM README](https://raw.githubusercontent.com/facebookresearch/EdgeTAM/HEAD/README.md), [LICENSE](https://raw.githubusercontent.com/facebookresearch/EdgeTAM/HEAD/LICENSE), [HF API](https://huggingface.co/api/models/facebook/EdgeTAM).
- EfficientTAM: "checkpoints and codebase are licensed under Apache 2.0". Verified: [README](https://raw.githubusercontent.com/yformer/EfficientTAM/HEAD/README.md), [HF API](https://huggingface.co/api/models/yunyangx/efficient-track-anything).
- Open-vocabulary detectors on HF, license field: OWLv2 base apache-2.0; Grounding DINO tiny apache-2.0; LLMDet (fushh7/LLMDet, iSEE-Laboratory/llmdet_tiny) apache-2.0; OmDet-Turbo swin-tiny apache-2.0 (updated 2026-12-01); Florence-2 base mit; moondream2 apache-2.0 (2026-09-23). Moondream 3 preview and Rex-Omni: "other". Verified: HF API pages listed in Sources.
- Grounded-SAM-2 (pipeline glue): Apache-2.0; autodistill (teacher-to-student labeling framework): Apache-2.0. Verified LICENSE files: [Grounded-SAM-2](https://raw.githubusercontent.com/IDEA-Research/Grounded-SAM-2/HEAD/LICENSE), [autodistill](https://raw.githubusercontent.com/autodistill/autodistill/HEAD/LICENSE).
- YOLO-World: GPL-3.0; YOLOE: AGPL-3.0. Verified: [YOLO-World LICENSE](https://raw.githubusercontent.com/AILab-CVC/YOLO-World/HEAD/LICENSE), [YOLOE LICENSE](https://raw.githubusercontent.com/THU-MIG/yoloe/HEAD/LICENSE).
- McByte (in `trackers`) uses propagated SAM/Cutie masks as an association cue and has the best SportsMOT HOTA (76.5). Verified: [trackers README](https://raw.githubusercontent.com/roboflow/trackers/HEAD/README.md).

### Inferences

- Teacher use. The SAM License restricts the "SAM Materials and any derivative works". It does not name model outputs (masks, boxes) as derivative works in the text I read. A small model trained on SAM 3 masks is therefore probably not a SAM derivative, but this is a legal question. A student that is distilled from SAM 3 features (EfficientSAM3) is much closer to a derivative work, despite its Apache-2.0 label. Treat EfficientSAM3 as lab only.
- Where SAM 3 can help the lab: (a) player masks and boxes on hard frames (night, doubles, the far player) to train our player detector; (b) "tennis ball" text prompts on the far court as a labeler for E15b, with a check by eye, because small-object behaviour is unknown; (c) masks of neighbour-court players to build a "not our court" negative set.
- A safer first teacher for players is an Apache-2.0 chain: OWLv2 or Grounding DINO tiny for boxes, then SAM 2.1 or EdgeTAM for masks and propagation.
- For the ball itself, our own WASB tracks plus the physics fit (E17a) are probably a better teacher than any segmentation model: the ball is 2 to 10 px at the working scale.

### Gaps

- No measured SAM 3 recall for small sports balls.
- No speed numbers of SAM 3 on a 6 GB laptop GPU. With 848M parameters, it is a desktop-lab tool (probably runs, slowly, on the RTX 3060; not tested).

---

## Question 6: Which items export cleanly to ONNX or CoreML, and what speeds are measured on laptop-class hardware?

### Takeaway

Export paths exist for the main ship candidates: RF-DETR (ONNX and native
CoreML), D-FINE and DEIM-family (ONNX scripts), EdgeTAM (CoreML script),
rtmlib (ONNX models). I found almost no measured speeds on an RTX 3060 or an
M1. The lab must measure them (E18).

### Cited Findings

- RF-DETR: native CoreML export, FP16 option for the Neural Engine. Not verified (search snippet): [CoreML cookbook](https://rfdetr.roboflow.com/latest/cookbooks/export-coreml/). ONNX latency cookbook needs a CUDA GPU. Not verified: [latency cookbook](https://rfdetr.roboflow.com/latest/cookbooks/inference-latency-benchmark/).
- RF-DETR Nano on Apple M4 Max via Core AI: 8.6 ms at 384 x 384; Medium 14.8 ms at 576 x 576. Not verified (search snippet): [HF card](https://huggingface.co/mlboydaisuke/RF-DETR-CoreAI).
- YOLO11n at 256 x 256 on an Apple M1 through ONNX Runtime with CoreML: median 7 to 8 ms. Not verified: [nativeORT vignette](https://cran.r-project.org/web/packages/nativeORT/vignettes/BenchmarkPerformance.html).
- DEIMv2 has an ONNX export script (`tools/deployment/export_onnx.py`). Verified: [DEIMv2 README](https://raw.githubusercontent.com/Intellindust-AI-Lab/DEIMv2/HEAD/README.md). (DEIMv2 itself is excluded by its license; the same script layout exists in D-FINE, not verified in this scan.)
- EdgeTAM CoreML export: verified (see Question 5).
- ONNX Runtime 1.32.0 released 2026-11-13 (MIT). Verified: [PyPI](https://pypi.org/pypi/onnxruntime/json).

### Inferences

- WASB HRNet (plain convolutions) and TrackNet-style models export easily; the lab owns the network definition (`wasb_hrnet.py`). A 12-channel input (3 frames + median background) changes only the first layer.
- Transformer detectors (RF-DETR, D-FINE) use deformable attention or grid sampling. CoreML and DirectML support for these ops can be the weak point. Test the export on the M1 early.

### Gaps

- No measured numbers on an RTX 3060 Laptop or an M1 for RF-DETR, D-FINE, RTMPose, EdgeTAM or WASB. Measure in E18.

---

## Sources

Opened in this session (verified):

- WASB-SBDT LICENSE: https://raw.githubusercontent.com/nttcom/WASB-SBDT/HEAD/LICENSE ; MODEL_ZOO: https://raw.githubusercontent.com/nttcom/WASB-SBDT/HEAD/MODEL_ZOO.md
- TrackNetV3 LICENSE: https://raw.githubusercontent.com/qaz812345/TrackNetV3/HEAD/LICENSE
- BlurBall README and LICENSE: https://raw.githubusercontent.com/cogsys-tuebingen/blurball/HEAD/README.md ; https://raw.githubusercontent.com/cogsys-tuebingen/blurball/HEAD/LICENSE
- TrackNetV4 README, RESULT.md, LICENSE: https://raw.githubusercontent.com/TrackNetV4/TrackNetV4/HEAD/README.md ; https://raw.githubusercontent.com/TrackNetV4/TrackNetV4/HEAD/docs/RESULT.md ; https://raw.githubusercontent.com/TrackNetV4/TrackNetV4/HEAD/LICENSE
- TrackNetV5 arXiv: https://arxiv.org/abs/2512.02789
- TOTNet arXiv, README, LICENSE: https://arxiv.org/abs/2508.09650 ; https://raw.githubusercontent.com/AugustRushG/TOTNet/HEAD/README.md ; https://raw.githubusercontent.com/AugustRushG/TOTNet/HEAD/LICENSE
- RacketVision README, LICENSE, paper, HF dataset API: https://raw.githubusercontent.com/OrcustD/RacketVision/HEAD/README.md ; https://raw.githubusercontent.com/OrcustD/RacketVision/HEAD/LICENSE ; https://arxiv.org/html/2511.17045v3 ; https://huggingface.co/api/datasets/linfeng302/RacketVision ; https://huggingface.co/linfeng302/RacketVision-Models
- Event benchmark paper and README: https://arxiv.org/abs/2610.38042 ; https://raw.githubusercontent.com/David-dsv/tennis-bounce-hit-benchmark/HEAD/README.md
- Physics-guided 3D small-object tracking: https://arxiv.org/abs/2510.20126
- PadelTracker100: https://pmc.ncbi.nlm.nih.gov/articles/PMC12926558/
- courtvision-racket-analytics issue 61: https://github.com/AbdelrahmanAhmed3/courtvision-racket-analytics/issues/61
- PnLCalib LICENSE and README: https://raw.githubusercontent.com/mguti97/PnLCalib/HEAD/LICENSE ; https://raw.githubusercontent.com/mguti97/PnLCalib/HEAD/README.md
- No Bells Just Whistles LICENSE: https://raw.githubusercontent.com/mguti97/No-Bells-Just-Whistles/HEAD/LICENSE
- TVCalib LICENSE: https://raw.githubusercontent.com/MM4SPA/tvcalib/HEAD/LICENSE
- GeoCalib, AnyCalib, DeepLSD, M-LSD, GlueStick LICENSE: https://raw.githubusercontent.com/cvg/GeoCalib/HEAD/LICENSE ; https://raw.githubusercontent.com/javrtg/AnyCalib/HEAD/LICENSE ; https://raw.githubusercontent.com/cvg/DeepLSD/HEAD/LICENSE ; https://raw.githubusercontent.com/navervision/mlsd/HEAD/LICENSE ; https://raw.githubusercontent.com/cvg/GlueStick/HEAD/LICENSE
- Roboflow sports and supervision LICENSE: https://raw.githubusercontent.com/roboflow/sports/HEAD/LICENSE ; https://raw.githubusercontent.com/roboflow/supervision/HEAD/LICENSE
- TennisCourtDetector dataset re-upload (HF API): https://huggingface.co/api/datasets/Gholamreza/tennis_court_keypoints_dataset
- RF-DETR README and LICENSE, PyPI: https://raw.githubusercontent.com/roboflow/rf-detr/HEAD/README.md ; https://raw.githubusercontent.com/roboflow/rf-detr/HEAD/LICENSE ; https://pypi.org/pypi/rfdetr/json
- D-FINE LICENSE, HF: https://raw.githubusercontent.com/Peterande/D-FINE/HEAD/LICENSE ; https://huggingface.co/api/models/ustc-community/dfine-small-coco
- RT-DETR, RT-DETRv4 README and LICENSE, HF RT-DETRv2: https://raw.githubusercontent.com/lyuwenyu/RT-DETR/HEAD/LICENSE ; https://raw.githubusercontent.com/RT-DETRs/RT-DETRv4/HEAD/README.md ; https://raw.githubusercontent.com/RT-DETRs/RT-DETRv4/HEAD/LICENSE ; https://huggingface.co/api/models/PekingU/rtdetr_v2_r18vd
- LW-DETR, YOLOX LICENSE: https://raw.githubusercontent.com/Atten4Vis/LW-DETR/HEAD/LICENSE ; https://raw.githubusercontent.com/Megvii-BaseDetection/YOLOX/HEAD/LICENSE
- DEIM LICENSE, DEIMv2 LICENSE (current and at 3e491c6), README, commit history: https://raw.githubusercontent.com/Intellindust-AI-Lab/DEIM/HEAD/LICENSE ; https://raw.githubusercontent.com/Intellindust-AI-Lab/DEIMv2/HEAD/LICENSE ; https://raw.githubusercontent.com/Intellindust-AI-Lab/DEIMv2/3e491c6/LICENSE ; https://raw.githubusercontent.com/Intellindust-AI-Lab/DEIMv2/HEAD/README.md ; https://github.com/Intellindust-AI-Lab/DEIMv2/commits/main/LICENSE
- SAHI LICENSE: https://raw.githubusercontent.com/obss/sahi/HEAD/LICENSE
- Roboflow trackers README, PyPI: https://raw.githubusercontent.com/roboflow/trackers/HEAD/README.md ; https://pypi.org/pypi/trackers/json
- Tracker LICENSE files: https://raw.githubusercontent.com/ifzhang/ByteTrack/HEAD/LICENSE ; https://raw.githubusercontent.com/noahcao/OC_SORT/HEAD/LICENSE ; https://raw.githubusercontent.com/NirAharon/BoT-SORT/HEAD/LICENSE ; https://raw.githubusercontent.com/GerardMaggiolino/Deep-OC-SORT/HEAD/LICENSE ; https://raw.githubusercontent.com/mikel-brostrom/boxmot/HEAD/LICENSE
- Re-ID: https://raw.githubusercontent.com/roboflow/re-ID/HEAD/README.md ; https://raw.githubusercontent.com/roboflow/re-ID/HEAD/LICENSE ; https://raw.githubusercontent.com/KaiyangZhou/deep-person-reid/HEAD/LICENSE ; https://raw.githubusercontent.com/JDAI-CV/fast-reid/HEAD/LICENSE
- Pose: https://pypi.org/pypi/rtmlib/json ; https://pypi.org/pypi/mmpose/json ; https://raw.githubusercontent.com/open-mmlab/mmpose/HEAD/LICENSE ; https://raw.githubusercontent.com/Tau-J/rtmlib/HEAD/LICENSE ; https://raw.githubusercontent.com/ViTAE-Transformer/ViTPose/HEAD/LICENSE ; https://raw.githubusercontent.com/IDEA-Research/DWPose/HEAD/LICENSE ; https://huggingface.co/api/models/usyd-community/vitpose-plus-small ; https://huggingface.co/api/models/usyd-community/vitpose-base-simple
- Sapiens and Sapiens2: https://raw.githubusercontent.com/facebookresearch/sapiens/HEAD/LICENSE ; https://raw.githubusercontent.com/facebookresearch/sapiens2/HEAD/LICENSE.md ; https://huggingface.co/facebook/sapiens2-pose-0.4b/raw/main/README.md
- SAM 3D Body: https://raw.githubusercontent.com/facebookresearch/sam-3d-body/HEAD/LICENSE ; https://huggingface.co/api/models/facebook/sam-3d-body-dinov3
- 3D lifting: https://raw.githubusercontent.com/Walter0807/MotionBERT/HEAD/LICENSE ; https://raw.githubusercontent.com/TaatiTeam/MotionAGFormer/HEAD/LICENSE
- SAM 3 / 3.1: https://raw.githubusercontent.com/facebookresearch/sam3/HEAD/LICENSE ; https://raw.githubusercontent.com/facebookresearch/sam3/HEAD/README.md ; https://raw.githubusercontent.com/facebookresearch/sam3/main/RELEASE_SAM3p1.md ; https://huggingface.co/api/models/facebook/sam3 ; https://huggingface.co/api/models/facebook/sam3.1
- EfficientSAM3: https://huggingface.co/api/models/Simon7108528/EfficientSAM3 ; https://raw.githubusercontent.com/SimonZeng7108/efficientsam3/HEAD/README.md
- SAM 2 / EdgeTAM / EfficientTAM: https://raw.githubusercontent.com/facebookresearch/sam2/HEAD/LICENSE ; https://huggingface.co/api/models/facebook/sam2.1-hiera-tiny ; https://raw.githubusercontent.com/facebookresearch/EdgeTAM/HEAD/README.md ; https://raw.githubusercontent.com/facebookresearch/EdgeTAM/HEAD/LICENSE ; https://huggingface.co/api/models/facebook/EdgeTAM ; https://raw.githubusercontent.com/yformer/EfficientTAM/HEAD/README.md ; https://huggingface.co/api/models/yunyangx/efficient-track-anything
- Open-vocabulary HF API pages: https://huggingface.co/api/models/google/owlv2-base-patch16-ensemble ; https://huggingface.co/api/models/IDEA-Research/grounding-dino-tiny ; https://huggingface.co/api/models/fushh7/LLMDet ; https://huggingface.co/api/models/iSEE-Laboratory/llmdet_tiny ; https://huggingface.co/api/models/omlab/omdet-turbo-swin-tiny-hf ; https://huggingface.co/api/models/microsoft/Florence-2-base ; https://huggingface.co/api/models/vikhyatk/moondream2 ; https://huggingface.co/api/models/moondream/moondream3-preview ; https://huggingface.co/api/models/IDEA-Research/Rex-Omni
- Grounding DINO, Grounded-SAM-2, autodistill, YOLO-World, YOLOE LICENSE: https://raw.githubusercontent.com/IDEA-Research/GroundingDINO/HEAD/LICENSE ; https://raw.githubusercontent.com/IDEA-Research/Grounded-SAM-2/HEAD/LICENSE ; https://raw.githubusercontent.com/autodistill/autodistill/HEAD/LICENSE ; https://raw.githubusercontent.com/AILab-CVC/YOLO-World/HEAD/LICENSE ; https://raw.githubusercontent.com/THU-MIG/yoloe/HEAD/LICENSE
- ONNX Runtime PyPI: https://pypi.org/pypi/onnxruntime/json
- Tennis bounce detector (HF, MIT, updated 2026-08-18): https://huggingface.co/api/models/kjfk/tennis-bounce-detector

Seen only in search results (not verified):

- RF-DETR docs and blog: https://rfdetr.roboflow.com/latest/cookbooks/export-coreml/ ; https://rfdetr.roboflow.com/latest/cookbooks/inference-latency-benchmark/ ; https://blog.roboflow.com/rf-detr-segmentation/ ; https://roboflow.com/model-licenses/rf-detr
- RF-DETR Core AI port (M4 Max numbers): https://huggingface.co/mlboydaisuke/RF-DETR-CoreAI
- M1 ONNX Runtime CoreML benchmark (YOLO11n): https://cran.r-project.org/web/packages/nativeORT/vignettes/BenchmarkPerformance.html
- SAM 3 paper: https://arxiv.org/pdf/2511.16719 ; SAM 3.1 coverage: https://www.labellerr.com/blog/sam-3-vs-sam-3-1-performance-comparison/
- EfficientSAM3 paper and page: https://arxiv.org/abs/2511.15833v1 ; https://simonzeng7108.github.io/efficientsam3/ ; SAM3-LiteText: https://arxiv.org/html/2602.12173
- PicoSAM3: https://arxiv.org/pdf/2603.11917
- RTMO paper: https://arxiv.org/html/2312.07526v2 ; ER-Pose: https://arxiv.org/pdf/2603.08681
- Sports field registration: https://arxiv.org/pdf/2207.11709 (TVCalib) ; https://openaccess.thecvf.com/content/CVPR2025W/CVSPORTS/papers/Magera_Can_Geometry_Save_Central_Views_for_Sports_Field_Registration_CVPRW_2025_paper.pdf ; http://www.iri.upc.edu/people/aagudo/Papers/JCR/CVIU/CVIU2026/mgutierrezperez_aagudo_cviu26.pdf ; https://arxiv.org/pdf/2505.00452 (ClearLines)
- Tennis court keypoint projects: https://github.com/HarshTomar1234/Tennis-Vision ; https://github.com/SaadAbdElGhaffar/tennis-analysis-system ; https://github.com/John-Boccio/Tennis3DTracker ; https://github.com/vo-enterprises/OpenCourtVision (404 on 2026-12-06)
- Pickleball: https://universe.roboflow.com/cv-0dtgd/pickleballhawkeyelite
- Egocentric tennis paper (not read): https://arxiv.org/pdf/2610.37619
