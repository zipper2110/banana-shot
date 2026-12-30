# Plan: better facts from the video (30 December 2026)

The user: "What we aim to have is the best ball tracking possible ... that's the basics of the detection." And:
"the predictions should never be the main thing ... We should be better at knowing facts, and then we will naturally
have a better detection."

## Facts of today (Oksana, first Advanced run, saved data, 112 points, 1088 s of play)

Counted by the manager with quick scripts (`D:\bananashot-lab\ws\mgr\oksana-review\gaps.py`, `gaps2.py`), not reviewed.

- The used ball path covers 49 % of the pictures in the points. The lab matches had 52 to 59 % (E38d).
- The ball model itself finds 88 % of the balls in the hand-labeled pictures of the lab matches (94 to 96 % in three,
  66 % in one, `ball-detector-plan.md`). So a large part of the loss probably comes after the model.
- 259 gaps of 0.3 s or more. 203 of them start at the far half or near the net.
- In the gaps the model has some other find in 39 to 60 % of the pictures. In 13 to 41 % this find is near the straight
  line between the two ends of the gap (120 px, a rough limit: it can also be another object).
- 192 hits and 290 bounces are seen as events in the points. The shot count of the points is 793, so most shots are
  concluded from the ball direction and not seen as a hit.
- 1311 turns of the ball path have the kind "other": a turn is there, but the program does not know what it is.
- The poses are 1 for each second. A swing takes less than 1 s, so the pose cannot show the hit time or the shot type.

## Rules

1. Facts first: see more before we predict more.
2. A predicted ball, hit or bounce has its own mark, and it never replaces a seen one.
3. Truth is what the user marked. No find of the program is truth.
4. Precision before speed. The Advanced run may take longer; give the cost in minutes for one hour of video.

## Directions and order

| # | Direction | First step | Then |
|---|---|---|---|
| 1 | Ball path | Sort each gap of the Oksana points by cause: found and not used, weak find, not found, hidden by a player, out of the picture | Repair the largest cause: the linking of the finds, or the model (new labels at the far half, a larger picture there) |
| 2 | Hits: found, and at the right time | Compare the time of each hit with the sound, the turn of the path and the labels | Combine sound, ball turn and arm movement; poses at 10 or more for each second in the points |
| 3 | Bounces | Which bounces are missed with a good path on one side | Predict from both sides of the gap; show it as predicted |
| 4 | Speed over the ground (horizontal) | S3: error of each way to measure | Combine the ways; a value counts when they agree |
| 5 | Shot type: forehand, backhand, overhead, slice | Test on existing dense poses and a small set that the user marks | The hand of each player comes from the serve arm, and the user can change it; slice last |

Ways to measure the speed: player place to bounce place and the time; the fit of the flight; bounce to the next hit;
hit to the net to the bounce.

Directions 2, 5 and the distance run need the same thing: denser poses inside the points. So they share one test.
