# The ball model at higher picture sizes (S5, 2026-12-30)

Question of the user: does the full detail of the 4K video give a better ball detection, also for the large near ball ("verify, not assume")?
Kind: exploration on hand labels (Vlad, Vika, Iliya, Edvard; 999 balls, 144 near) and the 22 studied Oksana points. The unstudied points and Igor were not used.

**Answer: the model of today cannot use the full picture. It finds a ball only while the ball is small at its input. 1080p for the far part of the court finds more of the balls that the program misses today.**

| Scale (picture size) | Near ball found (144) | Far ball found (855) | Far misses of today, Oksana (142) | Ball found in play, Oksana (102 pictures) | Finds that are not the ball, a picture, Oksana |
|---|---|---|---|---|---|
| 0.35 (672 x 378, today) | 99 % | 94 % | 36 % | 70 % | 0.20 |
| 0.7 (1344 x 756) | 94 % | 97 % | 74 % | 89 % | 0.48 |
| 1.0 (1920 x 1080) | 83 % | 94 % | 80 % | 94 % | 0.65 |
| 1.4 (2688 x 1512) | 45 % | 84 % | 77 % | 82 % | 0.92 |
| 2.0 (3840 x 2160) | 25 % | 60 % | 66 % | 67 % | 1.98 |
| 0.35 + 0.7 + 1.0 | 99 % | 99 % | 85 % | 99 % | 1.02 |

- Columns 2 to 4: the picture pass and the dim pass. Columns 5 and 6: the picture pass only; all 464 finds of all scales in 121 pictures were read blind (two readers agree on 98 % of 120). A ball that no scale found is not counted.
- Ball size at the model input (round ball, all scales together): 1.5 to 12 px 96 to 100 % found; 12 to 16 px 82 %; 16 to 24 px 39 %; over 24 px 24 %. The same balls count at each scale. S5 looked at 10 near misses at 4K: the ball is large, sharp and alone. The cause is the model (training at 0.35), not the picture.
- At the net (160 labels): 98, 98, 98, 73, 38 %. Beside a player (476): 97, 96, 92, 79, 56 %. Only 20 misses of today at the net: 30 % at 0.35, 90 % with 1.0.
- Ball and racket as one blob: not seen at any scale.
- Weak finds: a peak of 0.1 or more is at 91 to 94 % of the misses at 0.7 to 2.0 (6 to 11 % by chance). A lower limit alone is a bad trade: 1.0 at a limit of 0.3 finds 85 % of the misses (77 % at 0.5), with 3.1 other finds a picture in place of 1.0.
- More groups of 3 for one picture (45 misses, indication): found by one group against any group 44 -> 60 % (0.35), 80 -> 93 % (0.7), 84 -> 93 % (1.0).
- At 1.0 and over, some wrong finds are the place of the ball one step (1/30 s) later: the model mixes the pictures of the group.

- The finds with no label in the four labeled matches: 100 of 177 read blind (one reader each). 2 are the ball (the labeled ball itself, 14 px beside it), 3 a loose ball, 12 a racket, 25 a body, 58 other (trees, birds, marks on the wall). So the labels did not hide real balls. Most of them are at 2.0, and many are far from the court: a mask of the court area can remove these.

Reliability: good for "more pixels alone do not help the near ball" (4 matches, each the same). Limits: 650 of the 999 labels come from the model at 0.35 or 0.7, so for a higher scale "no gain" on the labels is not proven; the Oksana misses are chosen because today fails there, so they show what can be won and not the total quality.
Expected before the run (a guess): far ball best at 0.7 to 1.0: right. Near ball at 2.0 under 50 %: right.
Faults: (1) one window had 0 pictures at three scales (an ffmpeg limit of 100 terms); found during the run, repeated. (2) In the Oksana misses a picture had finds of up to 3 groups; found by the control before the measure, corrected. (3) GPU 39 minutes against 30 permitted, because the estimate had no decode; the runs now need a stop on the total. (4) The first pages of the 14 Vlad finds with no label showed a wrong moment (up to 0.42 s late): the page program counted 60 pictures a second, but this video has a variable rate, 37 on average. The two readers saw it. The pages were made again by time and read again; the answer did not change. The scan and the other videos do not have this fault (checked).
Control: on the groups that the app also used, all 92 saved finds are in the test, with the same peaks.

Next: round 3 without a training (far part at 0.7 and 1.0, a group for each picture, weak finds only at the end of a piece). A training with large balls is a proposal and needs the yes of the user.
