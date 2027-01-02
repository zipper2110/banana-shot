# The fast loop of the ball work

The process around this loop is in [case-library-process.md](case-library-process.md) and wins over this file (the user, 2027-01-02). The regression runs on the library and not on this bench. The bench on the matches is only for the seldom acceptance test (the user, 2027-01-02).

Order of the user, 2027-01-01: "keep improving the ball detection, don't stop until I say. Try faster cycles, ... but only as fast as it's really possible to have the proper measurements and the reliable understanding."

**First the cause (order of the user, 2027-01-02).** A lap starts with a cause that we saw in the pictures and followed through the steps (seen by eye, found by the model, in the path, covered by a flight, drawn). No lap starts with "let us try". After the run, look at the same situations first, then at the score. The score checks that nothing else broke.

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

## Result: the winners of far and v6 (2027-01-02)

**Studied points, Oksana only. No proof for other matches.** 112 points with a winner of the user; the same clips for all versions.

| Version | Right | Wrong | No winner | Extra time for 1 hour of video |
|---|---|---|---|---|
| the app of today | 90 | 16 | 6 | none |
| far + guard | 96 | 10 | 6 | about 53 min of GPU (calculated) |
| v6 + guard | 97 | 10 | 5 | 11 to 13 h of GPU (calculated) |
| v6 + guard + camera repair | 97 | 9 | 6 | as v6 |

- v6 finds are in the whole play of 94 points, in a part of 1 point, and in no part of 17 points. Only these 94 points: app 79, far 85, v6 86. From far to v6, 5 points get better and 4 get worse.
- So v6 finds more of the ball than far (bench A: 86.7 to 76.0 %), but it does not give clearly more right winners here. Nine changed points cannot exclude a small difference.
- An earlier number, "v6 97, with the repair 99", came from a folder that had v6 finds in a part of the points only. It is not valid.
- The camera repair (the fit uses the camera of each picture time, not one camera for each window) changes the winners by +1 on today's finds and by 0 on v6. The bounce places are better: 107 to 10 bounces are more than 0.30 m off against the court of their time.
- Point 57: the pictures show a real bounce that only the version with the repair finds. The winner is wrong there because the far hit before the bounce is not seen.
- Next: the proof of far + guard on five matches, one count, with the limits written before. The cause of the other wrong winners is after the ball: events and decision (S3).

## Result: the proof of far on four matches (2027-01-02, 07:14)

**Not decided. The gain for the winners is small, if there is one.** One count, with the rule and the limits written before. Reliability: good. All known answers were right, and a second count with other code gives 40 won and 34 lost.

| Match | Points | Right, today | Right, far + guard | Won | Lost |
|---|---|---|---|---|---|
| Yana | 148 | 119 | 118 | 12 | 13 |
| Igor | 195 | 167 | 171 | 14 | 10 |
| Edvard | 146 | 124 | 126 | 9 | 7 |
| Vika | 90 | 77 | 80 | 6 | 3 |
| All | 579 | 487 (84.1 %) | 495 (85.5 %) | 41 | 33 |

- Net +8. By luck alone this comes in 21 of 100 cases (the limit for "yes" was 5). Yana and Igor alone, the two matches that were in no choice: +3.
- Expected before: +12 to +24. That was too high. It came from Oksana (10 won, 4 lost), but far was made on Oksana.
- 95 % range of the true net: -11 to +23 points of 579. So a large gain is excluded.
- New knowledge: the winner of 74 points changes, nearly as often to wrong as to right. So more found balls alone do not give better winners. The events and the decision come first now.
- Not measured: the ball places on these four matches (no ball labels). On Oksana, far shows the ball in 76.0 % of the moments of the bench.
- Iliya was in the plan and is out. Before the count, a check showed that his video on the PC is a newer encoding since 2026-12-29, and the saved finds come from the original. Do not mix the two without a check.
- Yana, Igor, Edvard and Vika now have a count of far. A later version of far needs other matches for a proof.
