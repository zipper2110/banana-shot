# Player statistics from the saved poses: court map, distance, place (2026-12-30)

> **STATE: STOPPED, NOT FINISHED (the user: only the ball now).** The independent review is not worked in yet.
> **Known fault:** section 2 is wrong where it says that 1 picture a second loses about 10 %, and the factor 1.1 is wrong. The reference there (a mean of 0.5 s) is
> mathematically the same as 2 readings a second. A second measure (hips at the near end; `plan_step.md`, `step2.py`, `step2.log`) is **not a proof either**: the length of the
> reference changes with the smoothing and with the height of the hips, so the factor is 0.9 to 1.05 by choice. Valid is only: the ratio of the two methods is stable between the
> matches (0.95 to 1.07), and the match total gets no better with denser poses. For **one point**, 10/s is better (90 % of the points within 10 to 12 %, 1/s: 19 to 23 %).
>
> **The independent review (own code, `players/review`): the arithmetic agrees, these claims do not hold:**
> - "Fair, 1.5 % at most" is true for the end error only. The bounds change the ratio of the players more: with 1 s less at the start and the end, Stas 1.11 to 1.17, Edvard 1.00 to 1.05.
>   In rallies with 2 or more marked shots, 77 % of the distance is between the serve and the last shot. The rest is walking. A later version must count from the serve to the last shot.
> - The place works with the lower ankle and 0.10 to 0.15 m only: 0.08 m gives 3 of 6 pairs, and the middle of both ankles at 0.10 m gives 1 of 6 (a method of the plan that failed).
> - "Real movement and not noise" of the waiting server is not proven. The limit failed, and the cause is not known. The far end is longer in depth and not sideways, so a depth error stays.
> - Wrong counts: 1049 points (not 1070), 4 fast steps (not 5). The 10/s distance uses 5 matches (not 6).
> - Do not show a distance in km before one known distance is measured at both ends.
> - Right: the end of each player from the picture (111 of 111 serve labels agree), and "no net points from the poses alone".

Stream S5. Kind: exploration with limits, on saved data, light CPU, no app code. Scripts, the plan (written before the numbers) and the logs:
`D:\bananashot-lab\ws\s5\players`. Matches: Vika, Iliya, Stas, Edvard, Oksana (work), Igor and Misha (test of the final method).

**Verdict: partly reliable.** Valid: the place at the serve, the presence of the poses, the comparison of the two ends, the two players against each other.
Not proven: the absolute distance. No measured distance exists (no GPS, no labels), so "right" means "the same as a reading 10 times a second".

## The 8 links

1. **Goal:** which player numbers from the Advanced data (1 pose picture a second) are good enough to show?
2. **Expected (written before):** without a correction the far player stands 1.0 to 1.4 m too deep, with the ankle height 0 to 0.5 m. Distance: near 10 to 20 % too
   short, far 10 to 40 % too long. Far pose in about 80 % of the seconds. Far player 0 to 15 % more distance in the best method.
3. **Impact:** three new statistics with no new detection work. A wrong number (a far player who "runs" 40 % more) is worse than no number.
4. **What was run:** the saved 1/s poses of 7 matches (1070 marked points), the 10/s poses of 6 matches, 170 marked serves, 79 rallies with marked shots. Court: the refined
   court of each 10 s. Foot point: the middle of the ankles left to right, the lower ankle for the depth, on a plane 0.10 m above the ground. The 0.10 m is the
   height of an ankle in a shoe, not a fitted value.
5. **Actual result:** see the tables.
6. **Interpretation:** better than expected. The depth error of the far end came mostly from the height of the ankle, which is known geometry. One picture a second skips the
   noise that a dense reading adds: a dense reading with no smoothing gives the far player 40 % more than the near player.
7. **New knowledge:** see "What we know now".
8. **Action points:** see the end.

### 1. The place on the court

Truth: a known fact, not a label. A server stands behind the baseline, and the same player serves from about the same depth at both ends.

| Foot point (1/s, 169 of 170 marked serves) | Near, m behind the line | Far | Same player, far minus near | Pairs within 0.5 m |
|---|---|---|---|---|
| Ankle on the ground (the way of today) | 0.26 | 1.79 | 1.52 | 0 of 6 |
| With the ankle height | 0.51 | 0.77 | 0.29 (0.10 to 0.43) | **6 of 6** |

- All 169 servers stand -0.3 to 1.5 m behind the line (5 to 95 %: near 0.34 to 0.74, far 0.43 to 1.11).
- One reading against the mean of 10 readings around it: side 0.18 m, depth 0.26 m near and 0.41 m far (90 % of the readings).
- Median place in the points, far minus near for the same player: 11 of 14 within 0.5 m, 3 over (0.59, 0.71, 0.82). The mean of both ends halves this error.
- Not proven: the place of a running player and of a player in the air; other cameras (all 7 matches: 3.2 to 3.8 m high, 8.6 m behind the line).

### 2. Distance and the rate of the pictures

Metres per second in the points, the same seconds in all columns.

| | 10/s, no smoothing | 10/s, mean of 0.5 s | mean of 1 s | **1/s** | 1/s smoothed |
|---|---|---|---|---|---|
| Vika near / far | 1.44 / 1.94 | 1.21 / 1.22 | 1.06 / 1.02 | **1.03 / 1.08** | 0.79 / 0.83 |
| Iliya | 1.49 / 2.20 | 1.21 / 1.42 | 1.06 / 1.20 | **1.12 / 1.21** | 0.89 / 0.93 |
| Stas | 1.57 / 2.30 | 1.24 / 1.41 | 1.08 / 1.18 | **1.13 / 1.24** | 0.88 / 0.97 |
| Edvard | 1.59 / 2.29 | 1.28 / 1.32 | 1.12 / 1.12 | **1.19 / 1.19** | 0.89 / 0.93 |
| Igor (test) | 1.65 / 2.29 | 1.35 / 1.40 | 1.19 / 1.20 | **1.21 / 1.24** | 0.92 / 0.94 |

- 1 picture a second loses about 10 % against the path of 0.5 s (cut corners). A factor of 1.1 (from the near end of the 4 lab matches) gives 0.98 near and 0.97 far on Igor.
- The hips give the same distance as the feet (0 to 6 % less).
- **A player who waits** (the server before 106 far and 63 near serves): 0.28 m/s far, 0.29 near. My limit was 0.10, so it fails. But near, where 1 px is 1 cm, the
  value is the same. So it is a real movement of the feet (ball bounces, steps), and not noise of the far end.
- Known path (near paths, moved to the far end, with the measured noise of the far end): the noise adds 0 to 1 %, and with 3 times the noise 3 to 4 %.
- One point: the error against the dense path is 5 % (median) and 12 to 19 % (90 % of the points), or 1 to 3 m.

### 3. Pose there, gaps, wrong person

- Seconds in the points with a person at the end: near 97 to 99 %, far 99 %. Steps faster than 7 m/s: 5 in 5 matches.
- Gap: no line over more than 2.5 s; the missing time gets the mean speed of the same point.
- **Wrong person (fault of the rule of today):** in Misha, a person beside the court near the net is there in 49 % of the seconds, and the rule "nearest to the net" takes them as the
  near player. The place of the "near server" is then 9 m inside the court. A choice by the path of the player corrects it (0.4 % of the readings stay beside the court).
- **The bounds of the points are the largest error:** 1 s less at the start and at the end takes 8 to 17 % of the distance away.

### 4. Is it fair between the two ends?

| | Far against near, same players | Players' ratio, as it is | with the end error removed |
|---|---|---|---|
| Vika | 1.09 (1.00 to 1.17) | 0.80 | 0.79 |
| Iliya | 1.08 (1.02 to 1.15) | 1.06 | 1.05 |
| Stas | 1.08 (1.02 to 1.16) | 1.07 | 1.06 |
| Edvard | 0.99 (0.92 to 1.07) | 0.99 | 0.99 |
| Misha (test) | 1.06 (1.01 to 1.12) | 0.98 | 0.99 |
| Igor (test) | 1.03 (0.98 to 1.09) | 1.04 | 1.04 |
| Oksana | **1.15 (1.07 to 1.24)** | 1.02 | 1.04 |

- 6 of 7 matches are inside my limit of 10 %. Oksana is not.
- For the match total it is fair: the players change ends, so the end error changes the ratio of the two players by 1.5 % at most.
- The end of a player must come from the picture for each game, not from the score: in Igor, the players did not change ends as the rules say from the second set on. In
  162 games, the server stands at one end in all points of the game (1 vote of 865 against).

### 5. Points at the net

- "Was inside the service line for 2 s": 13 to 67 cases a match. I looked at the 26 cases of Oksana: the place is right in 25 (one is a person beside the net post).
- But many of them walk to the net after the rally. In 79 rallies with marked shots, 13 players were at the net, and only 4 of them made their last shot there. No net shot was missed.
- So "points won at the net" is not possible from the poses alone. It needs the time of the last shot.
