# S5 deep speed: 2 speed-ups of the deep search (gap program, 2026-12-25)

The user decided it: "Okay, build the speeds up first". Goal: the same results in less time. Any change of a result
is a fault. Branch s5/deep-speed (from origin/master). Lab data: D:\bananashot-lab\ws\s5\a_speed.

## 1. Profile of the current code (before any change)

DeepSpeedProfileMain, m1220 (WebGPU, RTX 3060), TIME lock, 25 Dec 11:58:

| pictures | read | boxes each picture | poses that the player rule needs | detect (CPU part) | each pose (CPU warp) | people of a picture |
|---|---|---|---|---|---|---|
| 40 keyframes, 528-568 s | 34.6 ms | 2.85 | 1.30 | 124.8 ms (18.3 ms) | 24.0 ms (2.0 ms) | 193.3 ms |
| 41 pictures 4/s, 540-550 s | 66.4 ms | 2.83 | 0.24 | 123.3 ms (16.7 ms) | 23.6 ms (1.6 ms) | 190.1 ms |

- The detector: 3 runs (full frame and 2 tiles), about 35 ms each on the GPU; the CPU part (crop, resize, input fill) is
  13-15 % of it.
- A pose: about 22 ms on the GPU (the run, with the copy of the input and the heatmaps); the CPU warp is 7-8 % of it.
- The deep search is mostly GPU time. The reading runs on its own thread already (one part ahead).

Shares of a full run (m1116, 747.5 s, 1795 detector calls, 6370 pictures with a player):
- the people of the detector pictures: 1795 x 0.193 s = about 346 s (46 %);
- the 2 player poses of the other pictures: about 11,500 x 0.024 s = about 275 s (37 %);
- the rest (waits for a read, the start, the rules): about 125 s (17 %).

## 2. Expected gains (written before the change)

Speed-up 2 (only the poses that the player rule needs): 1.55 poses less for each detector call = 37 ms; m1116 1795 x
0.037 = 67 s. Expected: -9 % (range -6 to -13 %). m1220: 1343 calls, 50 s, -9 % (-6 to -13 %).

Speed-up 1 (prepare the next inputs while the GPU works, GPU only):
- the detector: the 2 tile inputs are made while the GPU runs the full frame: about 11 ms for each call (about 20 s);
- the poses: the warp of the next known box is made while the GPU runs a pose: about 1.8 ms for each pose after the
  first of a picture (about 15 s).
- Expected: -5 % (range -2 to -7 %). It cannot reach 27 %: the CPU parts are only about 15 % of the model time.

Both: -14 % (range -8 to -19 %). The same run 2 times differs by about 10 %, so a single pair of runs cannot show
speed-up 1 alone; the time pairs run close in time, in turn.

## 3. Checks

1. Smoke: a few gaps; each pose, box, toss and find is the same as with the old code.
2. The deep search on all gaps of m1220 (159 gaps, 3530 s) and m1116 (202 gaps, 5028 s): the same finds, drops,
   tosses, picture and trigger counts, and each player of each picture.
3. Times: old and new under a TIME lock, close in time.

## 4. Results

(after the runs)
