# Plan: train the ball model for the full-detail picture (S5, 2026-12-30), version 2
State: corrected after the review of S2 (review-training-setup). NOT started. Step 1 has the go of the user (through the manager), at most 75 minutes GPU in total; it starts after the OK of S2 and a small test of the code. Step 2 has NO go.

## Why
The model of today finds a round ball of 1.5 to 12 px at its input (96 to 100 %), but 39 % at 16 to 24 px and 24 % over 24 px. At 4K a near ball has 20 to 45 px. It learned only pictures at 0.35. At 0.7 and 1.0 it also gives the place of the ball one step (1/30 s) later: on Vlad in 32 and 43 of 572 pictures (0.35: 1, 2.0: 0).

## Hypothesis of step 1
"With 2,400 groups in full detail, the model finds at least 70 % of the near balls of Vlad at 2.0 (today 32 of 103 = 31 %), and it loses nothing that it has today." False if one of the stops below is true.
Expected (a guess): near ball at 2.0 75 to 90 %, near ball at 1.0 90 to 97 % (today 83 %), one-step-later finds at 1.0 under 20 of 572 (today 43).

## Goals, only on matches that no training saw. Number of today with its 95 % range
| Group | Today 0.35 | Today 1.0 | Today 2.0 | Goal of step 2, at ONE scale |
|---|---|---|---|---|
| Vlad near (103) | 102 = 99 % (95-100) | 86 = 83 % (75-89) | 32 = 31 % (23-41) | not lower than the best of today on the same balls |
| Vlad far (469) | 439 = 94 % (91-95) | 436 = 93 % (90-95) | 302 = 64 % (60-69) | higher than 0.7 of today (452 = 96 %) |
| Vlad at the net (83) | 81 = 98 % (92-99) | 79 = 95 % (88-98) | 42 = 51 % (40-61) | not lower than the best of today |
| Vlad beside a player (299) | 290 = 97 % (94-98) | 277 = 93 % (89-95) | 181 = 61 % (55-66) | not lower than the best of today |
| Oksana far, missed today (142) | 51 = 36 % (28-44) | 113 = 80 % (72-85) | 94 = 66 % (58-73) | 90 % or more (128) |
| Oksana near, missed today (25) | 7 | 13 | 12 | not decided (under 30) |
| Oksana at the net, missed today (20) | 6 | 18 | 12 | not decided (under 30) |
| Oksana beside a player, missed today (121) | 38 = 31 % | 85 = 70 % (62-78) | 64 = 53 % | higher than today at 1.0 |
| Finds that are not the ball, full picture of Oksana (121) | 0.20 | 0.65 | 1.98 | not over 0.48 (0.7 of today) |
"Not lower" and "higher": compared on the same balls (paired), with a 95 % range from a bootstrap over the windows; not lower = the lower end is over -3 points. A fixed 97 % is inside the noise of the labels, so it is not a goal any more. The numbers of Vika, Iliya and Edvard are shown apart as "training matches" and decide nothing.

## Stops of step 1, written before the start
Step 1 says "go on" only if ALL are true:
1. Near ball of Vlad at 2.0: 73 of 103 or more (70 %).
2. Far ball of Vlad at 1.0: not more than 3 points under today (422 of 469 or more).
3. All balls of Vlad at 0.35: not more than 3 points under today (524 of 572 or more; today 541).
4. Oksana far misses at 1.0: 109 of 142 or more (today 113, less 3 points).
5. Finds that are not at the ball, full picture at 1.0: not more than today on Vlad (15 finds in 30 pictures) AND on Oksana (79 finds in 121 pictures that the readers called not the ball; new finds of the new model are read blind in the same way).
Reported, no stop: "one step later" at 0.7 and 1.0 on Vlad, today against new; all sizes; the last 2 passes against each other (the lower bound of the noise of a training).
During the run: the loss is not a number, or the ignored area is over 5 %: stop.

## The corrected ignore area (the main point of S2)
- The teacher (the model of today) reads the same region at ITS scale 0.35 and its finds are scaled up. So its false finds at 1.0 to 2.0 are not ignored: they get the full loss.
- Never ignored: the place of the ball in the other two pictures of the group; everything within 23 px (1920) of a label. The growth of 7 px and the 8 px of E38 are now sizes in the picture and go with the scale.
- What stays ignored: a place where the teacher finds a ball at 0.35 and no label is near. There it is right in most cases (0.03 to 0.30 other finds a picture).
- Hard negatives need no list in step 1: 40 % of the groups have a second 4K crop at a player (racket, shoes, clothes), and the model of today gives its false finds there itself. A list with places comes only in step 2, if stop 5 fails or is near.

## Data
- Groups of E38 of Vika, Iliya and Edvard, pictures from the 4K originals. The place becomes exact at 4K: the component of the picture difference within 8 px (1920) of the flight; no clear component in one of the 3 pictures = the group goes out. The component also gives the ball size, and the target disk has the size of the ball. Test of this step on the hand labels: see "Test of the code".
- 123 groups in or near the hand-label windows (5 s around) are out.
- Step 1: 2,700 groups drawn, among them all 725 near balls; about 2,400 after the check. 194 points.
- Truly new balls: none in step 1. A larger scale teaches the size, not a new ball.
- Step 2: 300 new near-ball labels (fast, at the racket, at the net) from the three training matches, two readers. Check of the readers before that: 30 pictures with hand labels, blind. Limit: median center error 3 px or less (1920), no wrong object. Each place is then set to the yellow moving component. Places where the readers do not agree go to a third reader, not out, so that the hard cases stay.
- A loose ball: ignored, not negative.

## Test matches
- Vlad decides step 1, so he is a development match after it. Oksana's 22 studied points too.
- The final test of step 2: Yana and Igor, and the unstudied points of Oksana. No choice uses them. (Misha and Stas have no video on the disk.)
- Hand labels for Yana, to be made before step 2: 24 windows of 0.5 s, drawn at random from the marked points (12 with the ball near, 12 far, by the time in the point), all pictures at 1/30 s = 360 pictures. Two readers make them without a look at any find; a third one decides where they differ by more than 5 px. The user looks at a sample of 20. Only for the measure, never for a training.

## Time
| Part | GPU |
|---|---|
| 1a pictures of 194 points at 4K | about 20 min (measured in the first piece) |
| 1b training, 6 passes, 512 x 288 | about 25 min (E38: 21 min for 12,752 groups) |
| 1c test: Vlad at 0.35, 1.0, 2.0; Oksana misses and full pictures at 1.0 | about 18 min |
| **Step 1** | **about 63 min, the programs stop at 75 in total** |
| Step 2 | about 3 hours, one night; calculated again after step 1. If a number is near a limit: a second training with another seed (76 min) |
Pieces under 5 minutes; each part continues after a stop. Disk: about 6 GB for step 1.

## Risks
- The labels exist only where the old model found the ball, so hard balls are rare.
- Three outdoor matches; Vlad (a hall) and Oksana test this.
- One training with one seed: a difference near the limit is not sure.
- A new model changes the key of all saved ball files: a new analysis runs the ball step again.
- Time in the app (information): the full picture at 1.0 has 8 times the pixels of 0.35, 2.0 has 33 times.

## Test of the code (before the start)
- The exact place (refine): 185 hand labels of Vlad, Vika, Iliya and Edvard, start place moved by up to 5 px. 2 had no result. Error in px (1920): motion labels (32) median 0.8, 90 % 1.5, over 4 px none; other labels (149) median 1.6, 90 % 3.2, over 4 px 4 %. The width is about 25 % smaller than the hand size (5.4 against 7.0).
- To do before the start (needs 1 to 2 minutes of GPU, counted in the 75): the pictures of one point, a look at 12 samples with their target and ignore area, and the known case: the model of today finds the labels of the new pictures at 0.35 as on the hand labels (94 % or more) and fewer near balls at 2.0.
