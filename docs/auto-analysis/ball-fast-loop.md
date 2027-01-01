# The fast loop of the ball work

Order of the user, 2027-01-01: "keep improving the ball detection, don't stop until I say. Try faster cycles, ... but only as fast as it's really possible to have the proper measurements and the reliable understanding."

Goal: a reliable yes or no for an idea in minutes. The truth is made one time by readers, and a script scores each version against it.
Owner: S5 (bench, model, candidates). S3: the rules for link and track. S2: the answers of the readers. Base of the loop: v6.
Folder: `D:\bananashot-lab\ws\ball-loop`. All laps are in `laps.tsv`.

## The bench

| | Set A, for the laps | Set B, for the checks only |
|---|---|---|
| Oksana | 462 moments (20 studied points and 67, 85, 104) | 276 (24 other points) |
| Igor (held out: measure only) | none | 284 (11 points) |
| Vlad | 117 (4 windows with hand labels) | 148 |
| Vika, Iliya, Edvard | 120, 146, 96 | 126, 115, 127 |
| Sum | 941 | 1,076 |

- **Moments:** equal steps in time (0.125 s for the short Oksana points of A, 0.5 s for Oksana and Igor in B, else 0.25 s). No find of a version chooses them (`bench_list.py`).
- **Answers:** one page for each moment: the full picture, and 4K cut-outs at up to 8 places. The places are the finds of all models, also very weak ones, in a random order. The reader gives the letter, a place without a letter, "hidden" or "not in play" (`READ.md`, `truth.py`).
- **Exam of the readers:** 95 % or more of the hand labels of Vlad must agree.
- **Yana** is in no set. It stays clean for a later proof. Stas is out: the video is not on this PC.
- **Limit:** the model of today learned from Vika, Iliya and Edvard. For a new model, only Vlad, Oksana and Igor count.

## The tools

| Tool | Work | Time |
|---|---|---|
| `cache\<model>\<window>.npz` | all finds of the model, each pass, size and group of pictures, down to the value 0.1 | made one time, 10 to 15 s of GPU for 1 s of video |
| `track.py` | one version: finds, link, track, flights, with the code of the app. `--finds`, `--code` (another checkout), `--env` (switches) | 74 s for Oksana, measured |
| `score.py` | correct coverage, wrong places, the loss by cause, each match apart, the difference in pairs to the base with its 95 % range by window | seconds |

`track.py` gives the same track as a run over the full match: 2,999 of 2,999 places of v6 on the Oksana points.

## Before we trust the bench

It must show two known answers, measured before with blind readings:
1. far to v6: correct coverage 70.4 to 81.9 %.
2. v6 to hr2 at 0.3: about +2.4 points of coverage, and more wrong places (about 100 to 137).

If one of them does not show, the bench is wrong. The smallest difference that the bench can show is written here after the check.

## The rules

- **A lap:** one idea, the expected number before the run, one change, the score, a verdict (keep, reject, not decided), one line of what we learned. CPU: 2 to 5 min. GPU: 10 min or less, on the hardest windows first.
- **A check:** after 3 to 5 kept changes, their sum one time on set B. We count all tries. A change that helps only one match is not kept.
- **A proof:** only for a version that goes into the app: held-out points, a plan with limits, a review before the run.
- The code of the app does not change without the user.
- **A find is the ball only near the ball:** a find counts for the ball only if it is near the fitted curve of a flight or near a checked answer. A find that is only near the time of an event proves nothing (lap 11, 2027-01-02: the finds near the time of a missing bounce were mostly not on the curve).
