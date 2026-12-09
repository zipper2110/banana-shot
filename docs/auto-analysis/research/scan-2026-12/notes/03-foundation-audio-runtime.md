# Scan 2026-12: foundation models, audio encoders, small VLMs, local runtimes

Date: 2026-12-06. Scope: news and missed items since the research of
2026-11-16 (`rally-events-strokes.md` sections 6-7,
`products-and-open-source.md` section 4). Items that are already in those
files are not repeated unless there is news or a correction.

Method: license fields were read from the Hugging Face API (`license:` tag)
and from the raw LICENSE files on GitHub (raw.githubusercontent.com). The
GitHub API (`gh api`) was not available in this session. "Verified" means
that I read the license tag or text myself. "Not verified" means a search
summary or a secondary page only.

Lab rule reminder: only MIT, Apache-2.0, or BSD for code AND weights, also
in the lab. CC-BY-4.0 and vendor licenses (NVIDIA Open Model License, DINOv3
License, Gemma Terms) are NOT in that list. They are flagged below so that a
human can decide.

## Top picks

| # | Item | Why | License (code / weights) | Verdict |
|---|---|---|---|---|
| 1 | **Meta Perception Encoder small variants: PE-Core-T16-384 (about 10 M vision params), PE-Core-S16-384 (about 20 M), PE-Spatial-T16-512 and PE-Spatial-S16-512** (released 2025-07-01, missed in the 2026-11 report) | The only permissive image encoders under 100 M params from a 2025 family that come in both a "global" (Core, CLIP-style) and a "dense" (Spatial) version. PE-Spatial is made for dense features (segmentation, tracking), which fits ball and player localisation. A direct drop-in test against DINOv2 ViT-S (21 M) in E6b | Apache-2.0 / Apache-2.0 (verified, HF tags and repo README badges) | **Try in lab now.** Ship candidate if it beats DINOv2-S |
| 2 | **CED-Tiny (5.5 M) / CED-Mini (9.6 M) audio transformers** (mispeech) | Small, 16 kHz, 64 mel bands (same as our mel features), ONNX inference is the "recommended" path in the README, the README says CED-Tiny runs on one x86 CPU as fast as a MobileNetV3. A natural replacement for hand log-mel in the GRU (per-second embeddings) and a base for a learned hit detector | Code Apache-2.0 (Dasheng/CED family). Weights: Apache-2.0 on HF, but CC-BY-4.0 on Zenodo (conflict, verified both) | **Try in lab.** Take the HF copy; ask a human about the CC-BY-4.0 Zenodo copy |
| 3 | **ONNX Runtime Java now has the "EP device" API** (`OrtEnvironment.getEpDevices()`, `registerExecutionProviderLibrary`, `SessionOptions.addExecutionProvider(List<OrtEpDevice>, Map)`, `OrtModelCompilationOptions`, `addWebGPU`, `addQnn`, `addOpenVINO`) | This is the path to "plugin" execution providers (CUDA plugin EP, WebGPU plugin EP, the standalone NVIDIA TensorRT-RTX plugin) from plain Java, with no C# or Windows ML bridge. ORT 1.32.0 (2026-11-13) removed the in-tree TensorRT-RTX provider in favour of the standalone plugin | MIT | **Ship candidate (runtime).** Test on the RTX 3060 laptop: load the WebGPU or TensorRT-RTX plugin DLL from Java |
| 4 | **V-JEPA 2.1 ViT-B/16 (80 M)**, distilled from ViT-G, released 2026-03-16, made for "temporally consistent dense features" | The only small permissive video encoder with dense features. Worth one test for "point in play" on short clips around each second, against the image encoder | MIT / MIT (repo LICENSE verified; weights from dl.fbaipublicfiles.com per README) | **Try in lab (second priority)** after pick 1 |
| 5 | **Gemma 4 E2B / E4B** (Apache-2.0, verified on HF) and **Qwen3.5 0.8B / 2B / 4B** (Apache-2.0, verified, released 2026-03-02) | Small VLMs with a clean license. Gemma 4 E2B/E4B take audio AND images in llama.cpp. Use as a lab labeler/teacher (for example "is a point being played?", "is the player serving?"), not as a shipped model | Apache-2.0 / Apache-2.0 | **Lab teacher only.** Do not ship |

Items to avoid (license traps found in this scan):

- **Franca** model weights: "Franca RESEARCH-ONLY RAIL-AMS", commercial use prohibited (verified, `LICENSE_MODEL`). The code is Apache-2.0, but the weights are not. Not usable.
- **AIMv2** and **FastVLM** (Apple): `apple-amlr` (research-only, verified). Not usable.
- **Web-SSL** (Meta): CC-BY-NC-4.0 (verified). Not usable.
- **VideoMAE v2** weights (OpenGVLab): CC-BY-NC-4.0 (verified). Not usable.
- **ImageBind**: CC-BY-NC-SA-4.0 (verified). Not usable.
- **Moondream 3 preview**: Business Source License 1.1 with an "Additional Use Grant (No Third-Party Service)" (verified). Not usable under the lab rule. Moondream 2 is Apache-2.0.
- **LiquidAI LFM2-VL**: "LFM Open License v1.0" (custom, verified). Not usable under the rule.
- **C-RADIOv3 / C-RADIOv4**: NVIDIA Open Model License (custom; "ready for commercial use", verified for v4). Not in the permissive list. Smallest v4 is 431 M params anyway.
- **DINOv3**: still the custom gated "DINOv3 License" (HF tag `other`, gated, verified). No change since 2026-11. Under the lab rule it is out.
- **PANNs** weights: CC-BY-4.0 on Zenodo (verified; the 2026-11 report said "not stated"). Attribution-only, but not in the rule's list.

---

## 1. Image encoders (small, permissive, frozen features and dense features)

### Takeaway
Meta's Perception Encoder (PE) has tiny and small Apache-2.0 variants (T/16 about 10 M, S/16 about 20 M vision params) in both global (Core) and dense (Spatial) form; these were missed in 2026-11 and are the best new candidates to test against DINOv2 ViT-S. DINOv3, Franca, AIMv2, Web-SSL and C-RADIO all fail the permissive-only rule.

### Cited Findings
- PE family (code and models) is Apache-2.0; the repo README carries "Code License Apache 2.0" and "Model License Apache 2.0" badges. PE Core "outperforms SigLIP2 on image and InternVideo2 on video benchmarks"; PE Spatial "outperforms DINOv2 on dense prediction tasks" (Meta's claim, large models). Verified (README read). — [perception_models README](https://github.com/facebookresearch/perception_models)
- PE-Core-T16-384 and PE-Core-S16-384, PE-Spatial-T16-512 and PE-Spatial-S16-512 (also B16-512, L14-448) were added on 2025-07-01; HF license tag apache-2.0 for all of them. Verified (HF API). — [HF PE-Core-T16-384](https://huggingface.co/facebook/PE-Core-T16-384), [HF PE-Spatial-S16-512](https://huggingface.co/facebook/PE-Spatial-S16-512)
- Vision tower sizes: T/16 0.01 B params (width 192, depth 12, 384 px); S/16 0.02 B (width 394 as written in the table, depth 12, 384 px). PE-Core zero-shot ImageNet-1k: T/16 62.1, S/16 72.7 (B/16 78.4). PE-Spatial T16-512 and S16-512 have dense benchmark rows (27.6 / 55.0 and 37.5 / 57.5; the column names were not captured). Verified (table read). — [perception_models apps/pe README](https://github.com/facebookresearch/perception_models/blob/main/apps/pe/README.md)
- timm versions of PE Core B/L/G exist (`facebook/vit_pe_core_base_patch16_224_timm`, Apache-2.0), which eases ONNX export. Verified (HF API). — [HF search author=facebook PE](https://huggingface.co/facebook)
- DINOv3: all sizes (ViT-S/16, S+/16, B, L, H+, 7B, ConvNeXt T/S/B/L) carry HF license tag `other` and are gated ("manual" approval). Verified (HF API). — [HF dinov3-vits16](https://huggingface.co/facebook/dinov3-vits16-pretrain-lvd1689m)
- DINOv3 License terms per secondary sources: commercial use permitted; derivatives distributed to third parties must be under the agreement; bans ITAR/military/nuclear/espionage uses; an indemnification clause appears in a HF mirror copy but was not confirmed in Meta's own text; two copies with different dates (2025-08-14 vs 2025-08-19). Not verified by me against the official text. — [Meta DINOv3 License page](https://ai.meta.com/resources/models-and-libraries/dinov3-license), [Roboflow blog](https://blog.roboflow.com/train-dinov3/), [GitHub issue #31](https://github.com/facebookresearch/dinov3/issues/31)
- A DINOv3-derived model is now in Meta products: `facebook/sam-3d-body-dinov3` (2025-11-17, license `other`). Verified (HF API). Shows the DINOv3 license flows into derived models. — [HF facebook](https://huggingface.co/facebook/sam-3d-body-dinov3)
- Franca: weights license "Franca RESEARCH-ONLY RAIL-AMS"; "This model was trained on a non-commercial dataset. Commercial use is therefore prohibited." Code LICENSE is Apache-2.0. Sizes: ViT-B/14 86 M, ViT-L/14 300 M, ViT-g. Verified (LICENSE_MODEL and README read). — [Franca LICENSE_MODEL](https://github.com/valeoai/Franca/blob/main/LICENSE_MODEL), [Franca README](https://github.com/valeoai/Franca)
- AIMv2 (all sizes incl. distilled) HF license `apple-amlr`. Verified (HF API). The Apple ML Research Model license says the model is "for the sole purpose of scientific research" (read on the FastVLM LICENSE_MODEL, same license family). — [HF aimv2-large-patch14-224](https://huggingface.co/apple/aimv2-large-patch14-224), [ml-fastvlm LICENSE_MODEL](https://github.com/apple/ml-fastvlm/blob/main/LICENSE_MODEL)
- Web-SSL (`facebook/webssl-dino300m-full2b-224`) HF license cc-by-nc-4.0; webssl repo LICENSE is "Attribution-NonCommercial 4.0". Verified. — [HF webssl](https://huggingface.co/facebook/webssl-dino300m-full2b-224), [webssl LICENSE](https://github.com/facebookresearch/webssl/blob/main/LICENSE)
- C-RADIOv4 (HF release 2026-01-27): sizes SO400M (431 M) and H (653 M); teachers SigLIP2-g, DINOv3-7B, SAM3; NVIDIA Open Model License; "ready for commercial/non-commercial use"; inputs up to 2048 px in steps of 16. C-RADIOv4-H-AV (2026-11-20) is a driving-data retrieval fine-tune. C-RADIOv3-B/L carry license `other`. Verified (cards read). — [HF C-RADIOv4-SO400M](https://huggingface.co/nvidia/C-RADIOv4-SO400M), [HF C-RADIOv4-H-AV](https://huggingface.co/nvidia/C-RADIOv4-H-AV), [C-RADIOv4 tech report](https://arxiv.org/abs/2601.17237)
- SigLIP 2 base (patch16-224 and NaFlex) Apache-2.0 (verified again, HF API). No smaller SigLIP 2 than base was found. — [HF siglip2-base-patch16-224](https://huggingface.co/google/siglip2-base-patch16-224)
- DINOv2 ViT-S and ViT-S with registers: Apache-2.0 (verified, HF API; the 2026-11 report had this as "not verified"). — [HF dinov2-small](https://huggingface.co/facebook/dinov2-small), [HF dinov2-with-registers-small](https://huggingface.co/facebook/dinov2-with-registers-small)

### Inferences
- PE-Core-S16 (about 20 M) has the same cost class as DINOv2 ViT-S (21 M) but at 384 px input it makes more tokens; run it at 224 px or 256 px for the 1 fps keyframe path, and at 384-512 px only for a dense test.
- For the venue-transfer weakness (m1030), a CLIP-style model (PE-Core) may generalise differently from DINO features, because it was trained to match text, not to separate fine image details. This is a hypothesis worth one leave-one-match-out run, not a known fact.
- For the ball (2-5 px at our working scales), a patch-16 encoder is too coarse; dense ViT features help with players and court, not with the ball. Keep the WASB heatmap tracker for the ball.
- DINOv2-with-registers-small (Apache-2.0) gives cleaner patch features than DINOv2-small (known register effect); a cheap swap for the `feat_dinogrid` test.

### Gaps
- No public sports or temporal-segmentation benchmark for PE-T/S was found. The lab must measure it.
- The exact param count of PE-Spatial-T/S and the dense column names were not read.
- The full official DINOv3 License text was not re-read in this scan (the HF card is gated).

---

## 2. Video encoders

### Takeaway
No new small permissive video encoder beats the image encoders for our task on published evidence. V-JEPA 2.1 ViT-B (80 M, MIT) and VideoPrism base (Apache-2.0) are the only permissive small options; VideoMAE v2 weights are non-commercial. For a 1-fps "point in play" signal, the evidence still favours image features plus a sequence model.

### Cited Findings
- V-JEPA 2.1 released 2026-03-16: "learns high quality and temporally consistent dense features"; ViT-B/16 80 M checkpoint `vjepa2_1_vitb_dist_vitG_384.pt` (distilled from ViT-G, 384 px). "The majority of V-JEPA 2 is licensed under MIT", some portions Apache-2.0. Verified (README and LICENSE read). — [vjepa2 README](https://github.com/facebookresearch/vjepa2)
- HF V-JEPA 2 checkpoints: ViT-L/H fpc64 MIT; ViT-g fpc64 tagged apache-2.0; SSv2 and Diving48 heads MIT. Verified (HF API). — [HF vjepa2-vitl-fpc64-256](https://huggingface.co/facebook/vjepa2-vitl-fpc64-256)
- VideoMAE v2 Base and giant weights on HF: cc-by-nc-4.0. Verified. — [HF VideoMAEv2-Base](https://huggingface.co/OpenGVLab/VideoMAEv2-Base)
- VideoPrism base (`google/videoprism-base-f16r288`, 2025-06-14): apache-2.0. Verified (HF API). — [HF videoprism-base](https://huggingface.co/google/videoprism-base-f16r288)
- InternVideo2.5 is published as an 8B chat model (apache-2.0 tag); too large for our use. Verified (HF API). — [HF InternVideo2_5_Chat_8B](https://huggingface.co/OpenGVLab/InternVideo2_5_Chat_8B)
- DINOv3 vs V-JEPA 2 on UCF Sports: DINOv3 better clustering (silhouette 0.31 vs 0.21); V-JEPA 2 lower variance across action types (0.094 vs 0.288). Recognition, not spotting. Not verified (search summary of the arXiv page). — [arXiv 2509.21595](https://arxiv.org/html/2509.21595v1)
- A 2026 Ego4D anticipation work (FROST-STA) uses a frozen V-JEPA 2.1 ViT-G plus a high-res image of the last frame and trains only light heads. Not verified (search summary). — [arXiv 2606.00694](https://arxiv.org/pdf/2606.00694.pdf)
- A 2026 study reports frozen V-JEPA 2 with an attentive probe beating a fully adapted model on some benchmarks; another reports DINOv3-based configurations beating a frozen video model (RVM) on SSv2, Waymo, ScanNet. Not verified (search summaries). — [arXiv 2605.15618](https://arxiv.org/pdf/2605.15618), [arXiv 2605.19137](https://arxiv.org/pdf/2605.19137)

### Inferences
- A video encoder needs many frames per clip (16-64). With our decode tiers, the T2 burst (6 frames at 60 fps each second) is the only cheap full-match source of motion. V-JEPA 2.1 ViT-B on a 6-8 frame burst at 224 px is a fair lab test; full clips over the whole match are too expensive for CPU-only machines.
- Audio already carries most of the "in play" signal (E6b). A video encoder is more likely to help the hard cases (venue transfer, quiet points) than the average. Test it only on the residual errors of the current model.

### Gaps
- No public comparison of small video vs image encoders for rally segmentation in racket sports was found.
- VideoPrism base parameter count and V-JEPA 2.1 ViT-B speed on M1/CPU were not found.

---

## 3. Audio encoders and sound event detection

### Takeaway
Several small permissive audio encoders exist (CED-Tiny/Mini, EfficientAT, EAT, SSLAM, Dasheng); CED is the best fit (5.5-9.6 M params, 64 mel at 16 kHz, ONNX path documented). Meta's new PE-A-Frame gives 40 ms frame embeddings and text-prompted event spans under Apache-2.0, but at 450 M+ params it is a lab labeler, not a shipped model. DCASE 2025 Task 3 was stereo SELD and shows that small stereo models can localise direction from 2 channels; DCASE 2026 moved away from stereo.

### Cited Findings
- CED sizes and AudioSet mAP: Tiny 5.5 M (AS-2M 48.1), Mini 9.6 M (49.0); 16 kHz, 64-dim mel; ONNX inference via `optimum.onnxruntime` is marked "Recommended"; "CED-Tiny should be faster than MobileNets on a single x86 CPU". Verified (README read). — [CED README](https://github.com/RicherMans/CED)
- CED weights: HF `mispeech/ced-*` tagged apache-2.0; the Zenodo record 8275347 is cc-by-4.0. Conflict, verified both. — [HF ced-tiny](https://huggingface.co/mispeech/ced-tiny), [Zenodo 8275347](https://zenodo.org/records/8275347)
- Dasheng (base 86 M, 0.6 B, 1.2 B) apache-2.0 (HF), repo LICENSE Apache-2.0. Verified. Xiaomi also released `midashenglm-spatial` (2026-09-23, Apache-2.0), an audio-language model with a "Spatial-Dasheng" encoder for binaural (2-channel) direction awareness. Verified (card read). — [HF dasheng-base](https://huggingface.co/mispeech/dasheng-base), [HF midashenglm-spatial](https://huggingface.co/mispeech/midashenglm-spatial), [arXiv 2610.11156](https://arxiv.org/abs/2610.11156)
- EAT (base, AS-2M fine-tuned) HF tag mit; code LICENSE MIT. Verified. — [HF EAT-base finetune](https://huggingface.co/worstchan/EAT-base_epoch30_finetune_AS2M), [EAT LICENSE](https://github.com/cwx-worst-one/EAT/blob/main/LICENSE)
- SSLAM (pretrain and AS-2M fine-tuned, 2025-09): HF tag mit; repo LICENSE MIT. Verified. — [HF SSLAM_pretrain](https://huggingface.co/ta012/SSLAM_pretrain), [SSLAM LICENSE](https://github.com/ta012/SSLAM/blob/main/LICENSE)
- BEATs: unilm repo LICENSE is MIT (verified; the 2026-11 report could not read it). The BEATs README gives no separate license for the checkpoints (read, no statement found). — [unilm LICENSE](https://github.com/microsoft/unilm/blob/master/LICENSE), [BEATs README](https://github.com/microsoft/unilm/tree/master/beats)
- ATST-SED / audiossl: "The pretrained checkpoints ... are licensed under CC BY 4.0". Verified (LICENSE read). — [audiossl LICENSE](https://github.com/Audio-WestlakeU/audiossl/blob/main/LICENSE)
- PANNs pretrained models on Zenodo: cc-by-4.0. Verified (Zenodo API). — [Zenodo 3987831](https://zenodo.org/records/3987831)
- EfficientAT: code MIT (verified again); pretrained models come from the GitHub Releases; README states compute depends on mel resolution (default 128 mel, 10 ms hop). No weight license statement and no ONNX section found in the README. — [EfficientAT](https://github.com/fschmid56/EfficientAT)
- Microsoft CLAP code MIT; LAION CLAP (htsat-unfused, larger_clap_general) apache-2.0 on HF. Verified. — [microsoft/CLAP LICENSE](https://github.com/microsoft/CLAP/blob/main/LICENSE), [HF laion/clap-htsat-unfused](https://huggingface.co/laion/clap-htsat-unfused)
- **PE-A-Frame** (released 2025-12-16 with PE-AV): audio-text model that outputs one embedding every 40 ms and returns time spans for a free-text event description ("Audio Event Localization"); sizes small 450 M, base 560 M, large 1.4 B; Apache-2.0. Verified (card read). — [HF pe-a-frame-small](https://huggingface.co/facebook/pe-a-frame-small), [perception_models README](https://github.com/facebookresearch/perception_models)
- DCASE 2025 Task 3 = stereo SELD in regular video content; Track A audio-only, Track B audio-visual; metrics DOA (azimuth) error, relative distance error, on/off-screen. Eval F-score: top Track A 50.4 (DOA error 12.2°, 58.5 M params, ResNet-Conformer, AudioSet) vs baseline 26.1 (0.73 M). One entry used GCC-PHAT and inter-channel features (Banerjee_NTU, 26.3 M); one used Dasheng (Zhao_MITC, 3.7 M). Verified (results page read via fetch summary). — [DCASE 2025 Task 3 results](https://dcase.community/challenge2025/task-stereo-sound-event-localization-and-detection-in-regular-video-content-results), [Stereo SELD paper arXiv 2507.12042](https://arxiv.org/html/2507.12042v1)
- DCASE 2026 tasks (results published): heterogeneous audio classification; first-shot anomalous sound detection; semantic acoustic imaging for SELD (spatial audio and audio-visual); spatial semantic segmentation of sound scenes; audio-dependent QA; audio moment retrieval from long audio; domain-agnostic incremental learning. No stereo task and no plain SED task in 2026. Verified (announcement read). — [DCASE 2026 results](https://dcase.community/articles/dcase2026-challenge-results-published)
- New racket-sport audio items: "Hear the Sweet Spot: Tennis Impact Localization via Single-Channel Audio" (2026, MDPI Applied Sciences; impact location on the racket face, not hit detection). Not verified (search summary). Table-tennis spin from bounce sounds uses a peak detector then a CNN (arXiv 2409.11760, revised 2025-09). — [MDPI doi 10.3390/app16147340](https://doi.org/10.3390/app16147340), [arXiv 2409.11760](https://arxiv.org/pdf/2409.11760)

### Inferences
- For hits (5-20 ms clicks), CED's 16x16 patches on 64 mel at 10 ms hop give about 160 ms time resolution per patch: fine for per-second rally features, too coarse for exact hit times. For hit timing keep a peak detector plus a small CNN (as in the 2026-11 plan) and use CED/EfficientAT embeddings only to classify each candidate (our court / other court / bounce / footstep).
- PE-A-Frame can act as a free "teacher" in the lab: prompt "tennis ball hit by a racket", "ball bounce", "applause", "people talking" on 1100 points, and compare its spans to the rally marks and to energy peaks. It is Apache-2.0, so even its outputs are clean labels.
- DCASE 2025 stereo SELD supports H6: inter-channel features (GCC-PHAT, level difference) plus a small CRNN can estimate azimuth from 2 channels. A phone's mic spacing is small, so expect a weaker result than DCASE's stereo recordings; measure it.

### Gaps
- No license statement found for BEATs checkpoints, EfficientAT release weights, or M2D (no LICENSE file at the usual paths in nttcvlab/m2d).
- No 2025-2026 paper on learned ball-hit detection in amateur multi-court audio was found.
- Whether Spatial-Dasheng (the stereo encoder) is released alone was not checked.

---

## 4. Audio-visual models

### Takeaway
Meta's PE-AV (Apache-2.0, small/base/large, 16-frame and all-frame variants) is the new permissive audio-visual embedding family; ImageBind is non-commercial; CAV-MAE code is BSD-2. None is shown to detect hits or bounces; use PE-AV as a lab experiment for "is a point in play" retrieval/labeling.

### Cited Findings
- PE-AV: embeds audio, video, audio+video and text into one space; 6 checkpoints (small/base/large, 16-frame or all-frame); avg retrieval 45.2 (small-16f) to 51.6 (large); Apache-2.0; usable through `transformers` and `perception_models`. Verified (card read). — [HF pe-av-small-16-frame](https://huggingface.co/facebook/pe-av-small-16-frame)
- ImageBind repo LICENSE: CC BY-NC-SA 4.0. Verified. — [ImageBind LICENSE](https://github.com/facebookresearch/ImageBind/blob/main/LICENSE)
- CAV-MAE repo LICENSE: BSD 2-Clause. Weights license not checked. — [cav-mae LICENSE](https://github.com/YuanGongND/cav-mae/blob/master/LICENSE)
- DCASE 2025 Task 3 Track B (stereo + video): top system 41.6 F-score vs baseline 20.8; on-screen accuracy 82.2 %. Verified (results page). — [DCASE 2025 Task 3 results](https://dcase.community/challenge2025/task-stereo-sound-event-localization-and-detection-in-regular-video-content-results)

### Inferences
- PE-AV-small with text prompts ("a tennis rally", "players walking between points") over 4-8 s windows is a cheap zero-shot baseline for rally detection. If it reaches E1-level AUC with no training, it is a good weak-label source for new venues.

### Gaps
- Param counts of PE-AV small/base were not read. No evaluation of any AV model on racket-sport hit or bounce events was found.

---

## 5. Small VLMs (as a lab teacher/labeler)

### Takeaway
Clean licenses: Qwen3-VL 2B/4B, Qwen3.5 0.8B/2B/4B, Gemma 4 E2B/E4B (now verified Apache-2.0), SmolVLM2, InternVL3.5 1B/2B, Moondream 2. Not clean: Gemma 3n and PaliGemma 2 (Gemma Terms), Moondream 3 (BSL 1.1), FastVLM (Apple research), LFM2-VL (LFM license). No speed numbers for M1 or RTX 3060 were found; use VLMs only offline in the lab.

### Cited Findings
- HF license tags (verified, HF API): Qwen3-VL-2B/4B-Instruct apache-2.0; Qwen3.5-2B apache-2.0 (created 2026-02-28); SmolVLM2-2.2B and 500M-Video apache-2.0 (cards updated 2026-11-12/13); InternVL3.5-1B/2B apache-2.0; moondream2 apache-2.0; gemma-4-E2B-it and E4B-it apache-2.0 (not gated); gemma-3n-E2B-it `gemma` (gated); paligemma2-3b `gemma` (gated); FastVLM-0.5B/1.5B `apple-amlr`; LFM2-VL `lfm1.0`; moondream3-preview `other`. — [HF API model pages](https://huggingface.co/google/gemma-4-E2B-it), [Qwen3.5-0.8B card](https://huggingface.co/Qwen/Qwen3.5-0.8B)
- Moondream 3 preview weights: "Business Source License 1.1 with an Additional Use Grant (No Third-Party Service)". Verified (card). — [HF moondream3-preview](https://huggingface.co/moondream/moondream3-preview)
- Qwen3.5 small family (0.8B, 2B, 4B, 9B) released 2026-03-02, Apache-2.0, early-fusion multimodal training, vision encoder with Conv3d for video; the 0.8B card has VideoMME and VideoMMMU rows. Partly verified (0.8B card read; release date and Conv3d detail from secondary). — [Qwen3.5-0.8B card](https://huggingface.co/Qwen/Qwen3.5-0.8B), [NYU RITS blog](https://rits.shanghai.nyu.edu/ai/qwen-3-5-small-models-9b-parameters-that-beat-120b/), [VentureBeat](https://venturebeat.com/technology/alibabas-small-open-source-qwen3-5-9b-beats-openais-gpt-oss-120b-and-can-run)
- llama.cpp multimodal docs list Gemma 4 E2B/E4B as "audio input, vision input", plus SmolVLM2 video variants, InternVL3, Moondream2. Verified (doc read). — [llama.cpp multimodal.md](https://github.com/ggml-org/llama.cpp/blob/master/docs/multimodal.md)

### Inferences
- Gemma 4 E2B/E4B are the only small Apache-2.0 models that take audio and images together in llama.cpp; they are worth one lab test as a "teacher" on short clips: "Is a point being played? Who served?" Measure against our 1100 marked points before any use.
- Prior evidence (TennisTV: best winner accuracy 56 % for GPT-4o) still says a VLM will not give the winner. Use VLMs for coarse labels (serve / no serve, people walking, ball pickup) on new venues.

### Gaps
- No throughput numbers for Qwen3.5-2B, Gemma 4 E2B or SmolVLM2 on M1 or RTX 3060 6 GB were found.

---

## 6. Deployment: runtimes and decode

### Takeaway
ONNX Runtime stays the main runtime: Java is at 1.32.0 (Maven, 2026-11-13), and its Java API now exposes the EP-device / plugin-EP functions, which opens TensorRT-RTX, WebGPU and OpenVINO plugins to the JVM. DJL is in maintenance mode (its ONNX Runtime engine is old). Java FFM (Panama) bindings to ORT exist from the community and from the SMILE library. NVDEC can resize inside the decoder (`-resize`), which cuts memory traffic for 4K.

### Cited Findings
- Maven Central: `com.microsoft.onnxruntime:onnxruntime` and `onnxruntime_gpu` latest 1.32.0 (updated 2026-11-13); PyPI onnxruntime 1.32.0 on 2026-11-13 (1.31.0 2026-10-09). No newer release as of 2026-12-06. Verified (metadata read). — [Maven metadata onnxruntime](https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime/maven-metadata.xml), [PyPI onnxruntime](https://pypi.org/project/onnxruntime/)
- ORT 1.32.0 notes: CUDA Plugin EP v0.4.0 and WebGPU Plugin EP v0.6.0 matched to the release; core and plugin must use the same contrib-op schemas; in-tree TensorRT-RTX provider-bridge removed in favour of the standalone plugin (`RegisterExecutionProviderLibrary`); ACL EP removed; OpenVINO CPU EP device discovery on non-Intel x86 and ARM; WebGPU gets D3D12 external weight loading on Windows; FP16 quantisation keeps subnormal scales. Verified (release notes read via newreleases.io). — [ORT 1.32.0 notes](https://newreleases.io/project/pypi/onnxruntime/release/1.32.0)
- ORT Java API (current Javadoc): `OrtEnvironment.getEpDevices()`, `registerExecutionProviderLibrary(String, String)`, `unregisterExecutionProviderLibrary`, `SessionOptions.addExecutionProvider(List<OrtEpDevice>, Map<String,String>)`, `OrtEpDevice`, `OrtHardwareDevice` (CPU/GPU/NPU), `OrtModelCompilationOptions`, `addCoreML(Map)`, `addDirectML(int)`, `addOpenVINO(String)`, `addWebGPU(Map)`, `addQnn(Map)`, CoreML flags incl. `CREATE_MLPROGRAM`. The Javadoc page does not state its version. Verified (Javadoc index read). — [ORT Java index-all](https://onnxruntime.ai/docs/api/java/index-all.html)
- Third-party `io.github.eduramiba:onnxruntime-directml` latest 1.26.0 (2026-06-12), behind ORT. Verified (Maven metadata). — [Maven metadata](https://repo1.maven.org/maven2/io/github/eduramiba/onnxruntime-directml/maven-metadata.xml)
- DJL: Maven `ai.djl:api` 0.41.0 (2026-12-04). Releases 0.37-0.40 are mostly dependency and security changes; the newest ONNX Runtime named in release notes is 1.21.0 (DJL 0.33.0); TensorRT engine removed in 0.34.0; no Apple MPS notes. Verified (releases page and Maven). — [DJL releases](https://github.com/deepjavalibrary/djl/releases), [Maven ai.djl api](https://repo1.maven.org/maven2/ai/djl/api/maven-metadata.xml)
- ExecuTorch Java on Maven is the Android artifact `org.pytorch:executorch-android` 1.5.1 (2026-10-01); no desktop Java artifact seen. Verified (Maven metadata). — [Maven executorch-android](https://repo1.maven.org/maven2/org/pytorch/executorch-android/maven-metadata.xml)
- Java FFM bindings: SMILE's `smile.onnx` is "built on top of the low-level Panama FFM bindings", no JNI; `yuzawa-san/onnxruntime-java` is a community FFM binding; OpenJDK Babylon generated ORT bindings with jextract; a JavaOne 2026 session covered jextract bindings to ORT with JDK 25. Not verified in depth (search summaries). — [smile.onnx](https://haifengl.github.io/api/java/smile/onnx/package-summary.html), [Inside Java 2026-05-12](https://inside.java/2026/05/12/javaone-post-native-interop/), [babylon-dev mail](https://mail.openjdk.org/pipermail/babylon-dev/2025-February/002263.html)
- Windows ML: no Java API found in this scan (unchanged from 2026-11). — [Windows ML supported EPs](https://learn.microsoft.com/en-us/windows/ai/new-windows-ml/supported-execution-providers)
- NVDEC: the cuvid decoder has a built-in resizer, example `-hwaccel cuda -hwaccel_output_format cuda -resize 1280x720`; a mailing-list post says the native hevc decoder path (`-hwaccel cuda`) cannot resize, so it allocates full 4K surfaces. Partly verified (NVIDIA doc via search summary). — [NVIDIA FFmpeg guide 13.1](https://docs.nvidia.com/video-technologies/video-codec-sdk/13.1/ffmpeg-with-nvidia-gpu/index.html), [ffmpeg-devel post](https://go.mail-archive.com/ffmpeg-devel@ffmpeg.org/msg171181.html)

### Inferences
- With `registerExecutionProviderLibrary` in Java, BananaShot could ship the small CPU jar and download a GPU plugin EP (TensorRT-RTX for RTX 30+, WebGPU for any D3D12 GPU) only when the user wants it. This avoids the 399 MB CUDA jar. Needs a test: which plugin DLLs load under ORT Java 1.32 on Windows.
- Since the app already bundles JDK 25, an FFM binding (jextract on the ORT C header) is a fallback if the official JNI jar lags, but the official jar is the lower-risk path.
- DJL adds nothing over ORT Java for us; skip it.
- Decode trick to test: `hevc_cuvid -resize 960x540` (decoder-side scale) for the T2 burst and T3 passes, against `-hwaccel cuda` + `scale_cuda`. On macOS, test VideoToolbox decode with `scale_vt` (not verified that it exists in our FFmpeg build).

### Gaps
- Whether the official ORT Java Windows jar can load the WebGPU or TensorRT-RTX plugin EP was not tested or documented.
- No source found for VideoToolbox decoder-side scaling speed on M1 for 4K60 HEVC.

---

## 7. Efficiency tricks

### Takeaway
No new source in this scan; the plan below is inference from our own E6b result (audio alone is almost as good as audio plus video).

### Cited Findings
- CED uses 64 mel and non-overlapping 16x16 patches, so a 10 s clip has 248 patches vs 1212 for AST: a large speed gain from patch design alone. Verified (card). — [HF ced-tiny](https://huggingface.co/mispeech/ced-tiny)
- PE-Core has timm versions, which eases export and quantisation. Verified (HF API). — [HF facebook](https://huggingface.co/facebook/vit_pe_core_base_patch16_224_timm)

### Inferences
- Cascade: run audio (CED-Tiny per second, or our mel GRU) on the full match first; decode T1 keyframes only where the audio score is uncertain (for example 0.2-0.8) and near each predicted boundary. This may cut keyframe decode and encoder time by half or more; measure it.
- Cache features per match on disk (embeddings are small: 6000 x 384 floats per match); all later models (winner, fault) reuse them.
- INT8 dynamic quantisation in ORT is safe for audio CNNs and ViT-S/T; FP16 on GPU. Check accuracy on one match before use.

### Gaps
- No measured speed of PE-T/S, CED, or V-JEPA 2.1-B on M1 or the i7 CPU.

---

## Sources

- https://github.com/facebookresearch/perception_models
- https://github.com/facebookresearch/perception_models/blob/main/apps/pe/README.md
- https://huggingface.co/facebook/PE-Core-T16-384
- https://huggingface.co/facebook/PE-Core-S16-384
- https://huggingface.co/facebook/PE-Spatial-T16-512
- https://huggingface.co/facebook/PE-Spatial-S16-512
- https://huggingface.co/facebook/vit_pe_core_base_patch16_224_timm
- https://huggingface.co/facebook/pe-av-small-16-frame
- https://huggingface.co/facebook/pe-a-frame-small
- https://huggingface.co/facebook/dinov3-vits16-pretrain-lvd1689m
- https://huggingface.co/facebook/sam-3d-body-dinov3
- https://ai.meta.com/resources/models-and-libraries/dinov3-license
- https://blog.roboflow.com/train-dinov3/
- https://github.com/facebookresearch/dinov3/issues/31
- https://huggingface.co/facebook/dinov2-small
- https://huggingface.co/facebook/dinov2-with-registers-small
- https://github.com/valeoai/Franca
- https://github.com/valeoai/Franca/blob/main/LICENSE_MODEL
- https://huggingface.co/apple/aimv2-large-patch14-224
- https://github.com/apple/ml-fastvlm/blob/main/LICENSE_MODEL
- https://huggingface.co/facebook/webssl-dino300m-full2b-224
- https://github.com/facebookresearch/webssl/blob/main/LICENSE
- https://huggingface.co/nvidia/C-RADIOv4-SO400M
- https://huggingface.co/nvidia/C-RADIOv4-H-AV
- https://huggingface.co/nvidia/C-RADIOv3-B
- https://arxiv.org/abs/2601.17237
- https://huggingface.co/google/siglip2-base-patch16-224
- https://github.com/facebookresearch/vjepa2
- https://huggingface.co/facebook/vjepa2-vitl-fpc64-256
- https://huggingface.co/OpenGVLab/VideoMAEv2-Base
- https://huggingface.co/google/videoprism-base-f16r288
- https://huggingface.co/OpenGVLab/InternVideo2_5_Chat_8B
- https://arxiv.org/html/2509.21595v1
- https://arxiv.org/pdf/2606.00694.pdf
- https://arxiv.org/pdf/2605.15618
- https://arxiv.org/pdf/2605.19137
- https://github.com/RicherMans/CED
- https://huggingface.co/mispeech/ced-tiny
- https://zenodo.org/records/8275347
- https://huggingface.co/mispeech/dasheng-base
- https://github.com/RicherMans/Dasheng
- https://huggingface.co/mispeech/midashenglm-spatial
- https://arxiv.org/abs/2610.11156
- https://huggingface.co/worstchan/EAT-base_epoch30_finetune_AS2M
- https://github.com/cwx-worst-one/EAT/blob/main/LICENSE
- https://huggingface.co/ta012/SSLAM_pretrain
- https://github.com/ta012/SSLAM/blob/main/LICENSE
- https://github.com/microsoft/unilm/blob/master/LICENSE
- https://github.com/microsoft/unilm/tree/master/beats
- https://github.com/Audio-WestlakeU/audiossl/blob/main/LICENSE
- https://zenodo.org/records/3987831
- https://github.com/fschmid56/EfficientAT
- https://github.com/microsoft/CLAP/blob/main/LICENSE
- https://huggingface.co/laion/clap-htsat-unfused
- https://dcase.community/challenge2025/task-stereo-sound-event-localization-and-detection-in-regular-video-content-results
- https://arxiv.org/html/2507.12042v1
- https://dcase.community/articles/dcase2026-challenge-results-published
- https://doi.org/10.3390/app16147340
- https://arxiv.org/pdf/2409.11760
- https://github.com/facebookresearch/ImageBind/blob/main/LICENSE
- https://github.com/YuanGongND/cav-mae/blob/master/LICENSE
- https://huggingface.co/Qwen/Qwen3-VL-2B-Instruct
- https://huggingface.co/Qwen/Qwen3-VL-4B-Instruct
- https://huggingface.co/Qwen/Qwen3.5-0.8B
- https://huggingface.co/Qwen/Qwen3.5-2B
- https://rits.shanghai.nyu.edu/ai/qwen-3-5-small-models-9b-parameters-that-beat-120b/
- https://venturebeat.com/technology/alibabas-small-open-source-qwen3-5-9b-beats-openais-gpt-oss-120b-and-can-run
- https://huggingface.co/google/gemma-4-E2B-it
- https://huggingface.co/google/gemma-4-E4B-it
- https://huggingface.co/google/gemma-3n-E2B-it
- https://huggingface.co/google/paligemma2-3b-pt-224
- https://huggingface.co/HuggingFaceTB/SmolVLM2-2.2B-Instruct
- https://huggingface.co/HuggingFaceTB/SmolVLM2-500M-Video-Instruct
- https://huggingface.co/OpenGVLab/InternVL3_5-1B
- https://huggingface.co/vikhyatk/moondream2
- https://huggingface.co/moondream/moondream3-preview
- https://huggingface.co/apple/FastVLM-0.5B
- https://huggingface.co/LiquidAI/LFM2-VL-450M
- https://github.com/ggml-org/llama.cpp/blob/master/docs/multimodal.md
- https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime/maven-metadata.xml
- https://pypi.org/project/onnxruntime/
- https://newreleases.io/project/pypi/onnxruntime/release/1.32.0
- https://onnxruntime.ai/docs/api/java/index-all.html
- https://repo1.maven.org/maven2/io/github/eduramiba/onnxruntime-directml/maven-metadata.xml
- https://github.com/deepjavalibrary/djl/releases
- https://repo1.maven.org/maven2/ai/djl/api/maven-metadata.xml
- https://repo1.maven.org/maven2/org/pytorch/executorch-android/maven-metadata.xml
- https://haifengl.github.io/api/java/smile/onnx/package-summary.html
- https://inside.java/2026/05/12/javaone-post-native-interop/
- https://mail.openjdk.org/pipermail/babylon-dev/2025-February/002263.html
- https://learn.microsoft.com/en-us/windows/ai/new-windows-ml/supported-execution-providers
- https://docs.nvidia.com/video-technologies/video-codec-sdk/13.1/ffmpeg-with-nvidia-gpu/index.html
- https://go.mail-archive.com/ffmpeg-devel@ffmpeg.org/msg171181.html
