# Plan: train the ball model for the full-detail picture (S5, 2026-12-30). NOT started. Needs the yes of the user.

## Why
The model of today finds a ball of 1.5 to 12 px at its input (96 to 100 %), but 39 % at 16 to 24 px and 24 % over 24 px. At 4K a near ball is 20 to 45 px. It learned only pictures at 0.35, with balls of 1.5 to 5 px. At 4K the ball is large and sharp, and the racket and the net are objects apart, but the model does not know them at this size. At 1.0 and over it also mixes the pictures of a group: some finds are at the place of the ball one step later.

## Goal in numbers (written before the start; measured on matches that no training saw)
| Group (hand labels of Vlad, all labels) | Today, best scale | Today at 1.0 | Today at 2.0 | Goal, ONE scale for all |
|---|---|---|---|---|
| Near ball (103) | 99 % (0.35) | 83 % | 31 % | 97 % or more |
| Far ball (469) | 96 % (0.7) | 93 % | 64 % | 97 % or more |
| At the net (all matches 160) | 98 % | 98 % | 38 % | 97 % or more |
| Beside a player (all matches 476) | 97 % | 92 % | 56 % | 97 % or more |
| Finds that are not the ball, full picture | 0.2 (0.35), 0.5 (0.7) | 1.0 | 3.3 | under 0.5 |
| Misses of today in Oksana, far (142) | 36 % (0.35), 85 % (three scales) | 80 % | 66 % | 90 % or more |
The hand labels are easy for the model of today (650 of 999 come from it), so the row of the Oksana misses is the most important one.

## Input scale
Train with a random scale from 0.35 to 2.0, so that the ball has 1.5 to 45 px at the input and one model serves all scales. Choose the scale of the app after the training: 1.0 or 1.4 for the full picture is my expectation, because a far ball has 3.5 to 8 px there and a near ball 12 to 30 px. 2.0 costs 4 times the pixels of 1.0 and the original has no more detail than 2.0.

## Data
1. The labels from checked flights that E38 used: 9,233 groups of 3 pictures (Vika 2,256, Iliya 3,479, Edvard 3,498). New: the pictures come from the original 4K files, and the place of the ball is made exact at 4K (the yellow blob that moves, within 6 px of the flight; no clear blob = the group goes out). The blob also gives the ball size, so the target disk has the size of the ball.
   Truly different balls: 741 groups are near balls, 196 of them fast. A larger ball from a larger scale is the same ball again: it teaches the size, but no new background, blur or racket.
2. Ignore mask as in E38 (against the fault of E15b): no loss where the old model gives a ball and no label is near.
3. Hard negatives, 4K crops: places that the blind reading called racket, body, line, shadow or net (about 330 in Oksana) show the KINDS, but Oksana is a test match and does not go into the training. The same kinds come from Vika, Iliya and Edvard: strong finds at 1.0 to 2.0 that are away from the flight by 40 px or more, checked by a blind reading (300 places).
4. A loose ball: ignore, not negative. In one picture it looks the same as the ball in play; the path rules must separate them.
5. New labels: 300 near balls that the flights do not have (100 fast, 100 beside the racket, 100 at the net), from the three training matches. The hand-reading agents make them, two readers each; places where they do not agree go out. No work for the user. The 2,842 old hand labels stay a pure test.
Test matches, in no training: Vlad (hall), Oksana, Igor, Yana, Misha. Stas has no video on the disk.

## Time and first step
| Part | GPU | Stops the idea if |
|---|---|---|
| Step 1a: 4K pictures of 2,400 groups of the three matches | about 20 min | - |
| Step 1b: training, 6 passes over 2,400 groups | about 25 min | - |
| Step 1c: test on Vlad at 0.35, 1.0 and 2.0 | about 20 min | near ball at 2.0 under 70 % (today 31 %), or far ball at 1.0 under 90 % (today 93 %) |
| **Step 1 in total** | **about 65 min** | |
| Step 2a: 4K pictures of all groups | up to 70 min | - |
| Step 2b: training, 5 passes over 9,233 groups | 76 min | - |
| Step 2c: the full test of today again | 40 min | the goals above |
| **Step 2 in total** | **about 3 hours, one night** | |
Basis: E38 needed 21 min for one pass over 12,752 groups (the same crop size); decode of 4K at 1.4 x real time or faster (E80); the test took 38 min today. The pace with 4K files is not measured: step 1 measures it. Pieces of 30 min or less; each part continues after a stop. Disk: about 11 GB (68 GB free on D:).
Work without GPU before step 1: the program for the pictures and the exact places, tests: about half an hour for me.

## Risks
- The flight labels exist only where the model of today found the ball. So hard balls are rare. The 300 new labels, the pasted ball and the scale change reduce this, but do not remove it.
- Three outdoor matches: a hall can stay weak (Vlad tests this).
- The pasted ball at 4K needs a soft edge and the blur of the motion, or the model learns the edge.
- The change of the model changes the key of all saved ball files: each analyzed video of the user needs the ball step again if the user runs the analysis again.
- Time in the app (information): one full picture at 1.0 has 8 times the pixels of 0.35, 2.0 has 33 times.
