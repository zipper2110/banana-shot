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

Directions 2 and 5 probably need denser poses inside the points or only around the hits. Distance run (S5, 30 December,
reviewed): for the match total, denser poses gave no gain. For one point they do: 90 % of the points are within 10 to
12 % with 10 poses for each second, and within 19 to 23 % with 1. All this compares one path with another and proves no
distance: the factor is 0.9 to 1.05 by the choice of the reference. So the app shows no km before one known distance is
measured. Count from the serve to the last shot, because the bounds of the points change the ratio of the two players.
Cost of 10 poses for each second inside the rallies: 7.8 min for one hour of video on the PC with the NVIDIA card.

## Work now: only direction 1, the ball path (the user, 30 December 2026)

The user: "I suggest we start with the ball tracking improvements. For now, we can leave everything else aside." The
other directions and the new statistics wait.

**Main number: ball coverage.** For each point: the share of the pictures from the serve hit to the end of the point
in which the path has a ball that was SEEN. The match number is the average of the points. The aim is 100 %; a ball
that is hidden or out of the picture sets a lower possible limit, which we also report. A predicted place never counts.

**Start:** 46 % on average (median 45 %; 2 of 112 points at 80 % or more; 46 points under 40 %). The model had a find
in 69 % of the pictures, but a find can be a wrong object. Tool:
`tools/auto-analysis/ball_coverage.py` (S5; the same numbers as the first count of the manager). The steps, mean of the
112 points: found by the model 69 %, linked in a moving track 51 %, in the path 50 %, in a flight 46 %. So the largest
loss after the model is the linking.

**Correction of the start number (S5, 30 December):** 46 % is too low for the ball tracking, because the bounds of many
points are wrong. Of the 7 weakest points that S5 studied first, 5 are serves into the net: the ball is in play for 0.3
to 0.7 s, but the point has 3 to 13 s. In 6 of them, about 28.6 s of the loss are wrong bounds and about 3 s are real.
So the main number is now the coverage WHILE THE BALL IS IN PLAY: from the serve hit to the deciding bounce, net hit or
last touch. Agents mark the play in the pictures without the ball path; the marks are study marks and no truth, and they
are frozen before round 1. The table below is therefore mostly a list of short points; the points of round 1 come from
the new number and the missing seconds. The wrong bounds are a separate work after round 1: a serve into the net must end
the point.

**Start number (S5, frozen play marks, 30 December): 63.1 %** of the time in play, mean of 95 points (median 65; 17 points
stay out, because a mark is not clear). Missing: 172 s of 478 s in play. Steps of the loss, of 100: no find 19, found but
not linked 10, not in the path 1, no flight 7. In the 22 studied points (seconds in play): visible but not found 11.6,
not linked 3.7, fit rejected 2.4, weak find 2.1, hidden 1.4, other 1.5.

**Round 1 (general changes, behind switches):** (1) the far part of the picture also at double scale; (2) pieces of the
track grow at their ends with weak but real finds in a tight gate; (3) short or slow pieces beside a kept flight stay.
Expected 75 % (range 70 to 80, an estimate). Rejected: a look where green stands out (Edvard falls from 95 to 70 %) and a
completely new link. Cost: the ball step can take up to 2 times as long (88 min today for this video). The 90 points that
nobody studied are the honest check. S2 reviews the setup and the result.

**A round (the method of the user):**

1. Take the points with the lowest coverage, about 20 % of the match (22 points, table below), then the others under
   the average.
2. Study each point: where is the ball not tracked, and why? Look at the pictures.
3. Find how to improve the tracking for that point, as a general change and not a rule for one point.
4. Run the ball tracking again for all points of the match. Give the new coverage, and each point that got worse.
5. Run the full analysis again. Report what changed: winners, bounces, hits. These numbers inform; they do not
   decide. A better ball path stays, also when a later layer gets worse for now, because that layer was set up for the
   old path.

**Two guards (manager), because coverage alone can grow with wrong objects:** a sample of the NEW ball places is
checked in the pictures in each round (the share that is really the ball), and the hand-labeled pictures of the lab
matches are counted again. The same coverage is measured on one lab match that nobody studied.

| Point | Serve at | Length, s | Coverage | Any find | Longest gap, s |
|---|---|---|---|---|---|
| 54 | 38:36.0 | 6.7 | 0 % | 42 % | 6.7 |
| 110 | 68:27.7 | 13.0 | 7 % | 14 % | 12.1 |
| 7 | 15:44.4 | 4.6 | 10 % | 38 % | 4.1 |
| 112 | 69:06.0 | 6.7 | 14 % | 71 % | 3.7 |
| 43 | 32:57.7 | 3.0 | 15 % | 96 % | 2.4 |
| 100 | 62:34.0 | 5.7 | 16 % | 52 % | 2.4 |
| 51 | 37:25.0 | 3.7 | 19 % | 72 % | 2.2 |
| 91 | 57:53.0 | 5.7 | 22 % | 57 % | 3.3 |
| 35 | 29:18.8 | 4.9 | 22 % | 49 % | 2.7 |
| 52 | 37:44.8 | 4.9 | 23 % | 39 % | 3.3 |
| 70 | 46:22.0 | 7.7 | 23 % | 62 % | 4.4 |
| 29 | 26:48.4 | 6.3 | 24 % | 69 % | 3.6 |
| 10 | 17:11.4 | 3.3 | 24 % | 89 % | 2.5 |
| 50 | 36:13.4 | 15.3 | 25 % | 33 % | 10.0 |
| 82 | 53:30.0 | 5.7 | 25 % | 50 % | 3.1 |
| 109 | 67:57.0 | 8.7 | 26 % | 60 % | 2.6 |
| 68 | 45:21.6 | 7.1 | 27 % | 50 % | 2.5 |
| 21 | 23:21.0 | 5.7 | 28 % | 39 % | 4.0 |
| 42 | 32:36.3 | 4.4 | 28 % | 68 % | 2.9 |
| 65 | 44:04.5 | 8.2 | 29 % | 41 % | 2.9 |
| 97 | 61:05.0 | 7.7 | 29 % | 68 % | 2.7 |
| 8 | 16:05.6 | 8.1 | 30 % | 52 % | 3.4 |
