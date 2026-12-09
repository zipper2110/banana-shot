# Research log: scan 2026-12

## 1. Date

2026-12-06.

## 2. Request

The user asked for a research scan for the auto-analysis lab. The scan must
find:

- reference codebases and fresh building blocks;
- scientific papers and approaches, also from adjacent domains;
- datasets, also creative data sources.

The goal is a real boost for rally and point detection, first-serve fault
detection, rally winner and automatic score, and shot analysis (hits,
bounces, stroke type, ball speed, landing point). The input is amateur
racket-sport video from one fixed phone camera, processed locally on the
desktop. No experiments ran in this scan. The scan turns the best findings
into hypotheses and experiment plans.

The scan builds on the journal [../../README.md](../../README.md) and on
the three reports of 2026-11-16 in [..](..). The report is an update on top
of them.

## 3. Method

Eight researchers worked in parallel. Each wrote one notes file. One writer
read all notes and wrote [report.md](report.md) and this log.

| Researcher | Topic | Notes file |
|---|---|---|
| 01 | Open-source projects 2025-2026, patents, score engines | [notes/01-codebases-patents.md](notes/01-codebases-patents.md) |
| 02 | Vision building blocks: ball, court, detectors, trackers, pose, segmentation | [notes/02-vision-building-blocks.md](notes/02-vision-building-blocks.md) |
| 03 | Foundation models, audio encoders, small VLMs, runtimes, decode | [notes/03-foundation-audio-runtime.md](notes/03-foundation-audio-runtime.md) |
| 04 | Papers: event spotting, segmentation, weak labels, domain shift, active learning, distillation | [notes/04-papers-events-weak-labels.md](notes/04-papers-events-weak-labels.md) |
| 05 | Audio, physics, geometry: hit sounds, A/V delay, monocular 3D, spin, rolling shutter, calibration | [notes/05-audio-physics-geometry.md](notes/05-audio-physics-geometry.md) |
| 06 | Score decoding, rally winner, first-serve faults; own simulation | [notes/06-score-winner-fault.md](notes/06-score-winner-fault.md), [notes/06-sim/](notes/06-sim/) |
| 07 | Public datasets and their licences | [notes/07-public-datasets.md](notes/07-public-datasets.md) |
| 08 | Creative data sources and leverage | [notes/08-creative-data-leverage.md](notes/08-creative-data-leverage.md) |

Evidence labels: verified (primary source opened), not verified (snippet,
secondary page or memory), analysis (own calculation or idea). The report
uses the short forms [V], [NV] and [A].

## 4. Limits met

- The GitHub API (`gh api`) was blocked in some researcher sessions. These
  researchers read the LICENSE and README files from
  raw.githubusercontent.com, and licence tags from the Hugging Face API.
  Star counts and push dates came from the GitHub search API. Code files
  were not read; code quality is judged from READMEs only.
- Some pages were blocked or closed: MDPI pages (HTTP 403), the CVPRW 2024
  padel paper PDF, the SwingVision help centre (closed), one repository
  (OpenCourtVision, 404), paywalled papers (Kolonias 2004, Yan 2014).
- Claims from search snippets only are marked "not verified". Patent claims
  were readable only for Wingfield and Maiden AI (and claim 1 of the
  SwingVision patent). For the other patents only the abstract and the
  description were read.
- Weight licences (as opposed to code licences) were not checked for many
  items.
- Hugging Face was not searched separately for new model cards by
  researcher 01. Kaggle, Reddit and Show HN were not searched directly.
  Cricket and baseball ball datasets were not searched in depth.
- The notes disagree on some points (TrackNetV4 weights, the licence of the
  bounce-hit benchmark, CED weights, and others). The report lists them in
  section 2.3 and does not resolve them.
- The writer subagent could not create new files (a tool guard). It returned
  report.md and this log as text, and the main session saved them.

## 5. The folder notes/06-sim/

Researcher 06 wrote a small exact score decoder (Python and numpy) and ran
it on SYNTHETIC matches. All numbers in this folder come from synthetic
matches, not from our marked matches.

| File | Content |
|---|---|
| `hmm.py` | Forward-backward and Viterbi over the full best-of-3 tennis score grammar (5,888 states; 5,280 with golden point). Evidence: a winner classifier with a set accuracy, server identity (60 % seen, 97 % right), a "long gap" after game ends, optional final set scores. Point boundaries are perfect |
| `main20.txt` | Main table, 20 synthetic matches, ad scoring |
| `golden20.txt` | Same table with golden point |
| `exp2.py`, `exp2_12matches.txt` | Spoken score calls and point-winner questions, 12 synthetic matches |
| `exp3.py`, `exp3_12matches.txt` | "Score at a moment" (checkpoint) questions, 12 synthetic matches |
| `count.py` | Number of winner sequences per game and set; bits of uncertainty per point |

Known simplification: a tiebreak past 6-6 is folded, so the server is wrong
after 7-7 in long tiebreaks.

## 6. Main contribution of each researcher

| Researcher | Main contribution (one line) |
|---|---|
| 01 | Two patents read on planned features (Wingfield score correction, Maiden AI monocular 3D), and the 2026 rally-cutting designs (BadmintonStudio audio gate, hit-anchored ends, duration Viterbi) |
| 02 | Median-background input for the ball tracker (RacketVision), DEIMv2 licence change, RF-DETR and Roboflow `trackers` as ship candidates |
| 03 | Perception Encoder small variants and CED-Tiny as new permissive encoders; ONNX Runtime Java plugin EP API; licence traps in foundation models |
| 04 | The amateur-view bounce-hit benchmark results; HSMM duration decoding, masked fault-zone loss, count-based hit labels, correction-driven adaptation |
| 05 | Sound-travel-delay geometry and A/V offset calibration, audio hit labels from ball kinks, monocular 3D recipes, rolling-shutter and distortion fixes |
| 06 | Correction of the next-server rule, and the score-decoder simulation (final score, score calls, checkpoint questions) |
| 07 | Licence-checked dataset list; a CC BY 4.0 landing-point set with videos; no public set with fault or tennis winner labels |
| 08 | Ball compositing into own dead time, physics-only synthetic flights, spoken score, ground-truth session, data-rights rules (YouTube, Sackmann, GDPR) |

## 7. Next steps

1. Run E19 (score-call speech test) and E20 (serve-side parity check). Both
   are cheap and need no new decode.
2. Build E21 (score decoder on real marks) and decide the score review UX.
3. Run E22 to E25 on the cached rally features.
4. Close the open checks of report section 2.3: TrackNetV4 weight links,
   benchmark licence files, CED weight licence.
5. Ask a patent attorney about Wingfield US11908190B2 and Maiden AI
   US11615540B2 before the score decoder or ball speed ships.
6. Decide the lab licence rule for CC BY 4.0 weights and "teacher only" use
   of custom-licence models.
7. Plan the ground-truth session (E35) before any speed or landing feature
   ships.
