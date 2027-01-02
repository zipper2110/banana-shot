# Bitrate test: how small can a match recording be?

- Kind: exploration. Plan written on 2026-12-27, before any answer of the user and
  before the full encode. Corrected on the same day after the review of the setup.
- State: the new check A, the pixel check and the dry run passed. The code is frozen
  again on 2026-12-28. The user approved the full encode on 2026-12-28, and it
  ended on the same day at 19:30 (27 min of heavy work before the restart, 43 min after it).
  All 48 copies are inside 3 %, with equal frames, times and keyframes. No excerpt moved.
  The panel layer is at most 29 % of the difference (warning at 40 %), also at 48.7.
  A simulated user finished the test on the real clips with the correct result.
  The user did the test on 2026-12-28, 21:11 to 21:29. The playback was smooth (0.3 to 2.4 % lost frames).
  The user decided for 36.6 Mbit/s. An independent review of the result was not done.
  One match is converted (2026-12-29, see link 8), and the user replaced the original with it.
  Vika is converted too, and the user accepted it (2027-01-02).
- Data and scripts: `D:\bananashot-lab\ws\bitrate\` (`code\` has the scripts and the
  page).

## 1. Goal

The question: what is the lowest HEVC bitrate at which the user sees no difference
from the original in motion, close up?

The recordings are 4K, about 60 fps, HEVC 8-bit, 65 Mbit/s. The user judges with a
blind test. The computer measures the ball and the far player.

The run can give each of these answers: one of 7 bitrates from 8.7 to 48.7 Mbit/s,
"no tested bitrate passed", or "the test is not valid".

**The permitted claim.** "In 12 excerpts of 3 matches, with this encoder and on this
monitor, this user did not find the copy at X Mbit/s in the close-up view." The test
does not show more than this. It does not show that a difference is never visible.

## 2. Expected result

The number that the user got (a guess, not measured):

> The difference starts between 15 and 27 Mbit/s. If so, 32 Mbit/s is safe. If the
> user already sees it at 37, a 50 % cut is too much.

**Limits, set before any answer:**

| Part | Trials | Limit | A user who only guesses gets this in |
|---|---|---|---|
| Control, 6.5 Mbit/s | 8 | 7 right or more: the test is valid | 3.5 % |
| Search, each bitrate | 12 | 10 right or more: visible | 1.9 % |
| Confirmation, all matches together | 24 | 15 right or more: visible | 15.4 % |
| Confirmation, each match apart | 8 for each match | 7 right or more in one match: visible | 3.5 % for each match |

- A bitrate is safe only with 14 or fewer right of 24, and 6 or fewer right of 8 in
  each match.
- The limits of the confirmation are strict on purpose. The two rules together send a
  user who only guesses one step up in about 19 % of the checks. Then the result is
  one step too high. That costs disk space, but no quality.
- The search finds a clear difference, not a small one. A user who sees the
  difference in half of the trials passes 10 of 12 in only 39 % of the parts. The
  confirmation exists for this reason.
- Simulated users, 4000 tests for each (`logs\sim_logic.log`). An exact calculation
  with separate code gives the same numbers within 2 points. "Up to 20.6"
  means: 27.4 is the correct result.

| User | Result too low | Correct | Too high | Trials, median / 95 % |
|---|---|---|---|---|
| Sees each trial up to 20.6 | 0 % | 79 % | 21 % | 53 / 77 |
| 85 % right up to 20.6 | 0.1 % | 80 % | 20 % | 55 / 111 |
| 75 % right up to 20.6 | 9 % | 73 % | 18 % | 78 / 141 |
| 65 % right up to 20.6 | 60 % | 31 % | 8 % | 76 / 144 |
| Sees it up to 20.6, in one match only | 0 % | 79 % | 21 % | 131 / 158 |
| 65 % right at each bitrate (correct: no bitrate) | 85 % | 15 % | - | 78 / 177 |

- So the test finds a difference that the user sees in half of the trials or more (75 %
  right). It does not reliably find a weaker one (65 % right). "Too low" is the
  dangerous error: the test accepts a bitrate at which the user sees a difference.

## 3. Impact

| Result | Action |
|---|---|
| 27.4 Mbit/s or less | A cut of 50 % is possible. Start the conversion rule below. Plan a feature "Make the video smaller" in the app |
| 36.6 Mbit/s | A cut of 50 % is too much. A cut of 30 to 45 % is possible. Start the conversion rule only if the space is worth the time |
| 48.7 Mbit/s, or no bitrate passed | Do not convert. No feature in the app |

**Conversion rule** (9 matches, 470 GB on D):

1. Convert ONE match first. It is one of the three matches of the test.
2. Compare the test excerpts in the converted match with the approved copies: the
   bitrate, the ball and the far player.
3. Do the check of the full picture (1920x1080) with this match.
4. Show the converted match to the user.
5. Delete no original before the user approves step 4.

The detection is not the question here. The grid test of 2026-12-24
(`gap-program.md` on `auto-detect`) found no loss of points at 4K with 50 % of the
bitrate.

## 4. What is run

**Clips.** 6 clips of about 40 s, cut with no new encode: Vika, Iliya (night) and
Edvard, two each. The first 10 s are a lead-in for the rate control. The next 30 s
hold one window with ball labels made by hand, and as much play as possible.

| Match | Label window (s) | Test part (s) | Play in it (s) | Visible ball labels |
|---|---|---|---|---|
| Vika | 1715 to 1718 | 1712.0 to 1742.0 | 14.0 | 85 |
| Vika | 2774 to 2777 | 2758.5 to 2788.5 | 23.0 | 77 |
| Iliya | 1714 to 1717 | 1697.0 to 1727.0 | 18.7 | 27 |
| Iliya | 3266 to 3269 | 3265.0 to 3295.0 | 16.9 | 33 |
| Edvard | 2597 to 2600 | 2596.0 to 2626.0 | 18.1 | 66 |
| Edvard | 4154 to 4157 | 4149.5 to 4179.5 | 10.0 | 74 |

**Copies.** 8 bitrates (video only): 48.7, 36.6, 27.4, 20.6, 15.4, 11.6, 8.7 and
6.5 Mbit/s. All 8 stay, because the user wants to know where the difference starts.
One encoder setting for all: `hevc_nvenc`, preset p5, tune hq, spatial and temporal
AQ, lookahead 32, 3 B-frames, a keyframe at each source keyframe, vbr, maxrate 1.5x,
bufsize 2x. The encoder gives more than the asked bitrate. So the script corrects the
asked bitrate until the 30 s part is within 3 % of the target. The script stops if a
frame, a frame time or a keyframe is not equal to the source.

**Measurements** (luma, 4K pixels, copy against original):

1. Ball, at each visible label: detail kept and error (RMS). Median and worst 5 %.
2. Far player, 10 times for each second: the same numbers.
3. Noise floor, on a part of the ground behind the far court: the error of the copy
   against the change from frame to frame in the original.

Before the test, the script measures only 27.4 and 6.5 Mbit/s. These two select the
excerpts. It measures the other 6 bitrates after the test.

**Far player.** The boxes come from the saved poses, 1 for each second. The run stops
if the player moves more than 1 m + 5 m/s between two boxes. That is possibly a
different person. This check does not see a change between two persons who are near each other.
So the script `check_players.py` also makes a sheet with a picture of each box, to
look at before the full encode.

**Excerpts.** 12 excerpts of 8 s, two for each clip, 4 for each match. The first one
holds all ball labels. The second one is the worst place of the far player with 3 s
of play or more. The script selects them one time, from the measurements. In the
first excerpt, at least half of the visible ball labels must be in the close-up crop.
If not, the script moves the excerpt. If that does not help, it moves the crop. The
log says which one moved.

**Blind test.** Each trial shows "Original", "A" and "B" in the same place. One of A
and B is the copy. The user switches while the video plays, names the copy, and says
"I see it" or "I guess". View: 1280x720 of the 4K picture, 1:1.

1. Example: one copy at 6.5 Mbit/s with its name, so that the user knows what to look
   for. Then the control: 8 trials at 6.5 Mbit/s.
2. Search over the other 7 bitrates: 3 parts with 12 trials (binary search).
3. Confirmation at the lowest bitrate that was not visible: 12 more trials. They count
   together with the 12 search trials at this bitrate: 24 trials, each excerpt 2
   times, 8 for each match.
4. If the confirmation says "visible", the result goes one step up. There, a new
   confirmation has 24 new trials. The search trials of that bitrate do not count again.
5. After each part, one question: where did you see a difference (ball, player,
   ground, other, nothing)? The answer changes no decision.

A part stops when its right answers are enough for "visible": the 7th in the control,
the 10th in the search, the 15th (or the 7th in one match) in the confirmation. A part
never stops early because of wrong answers. Without a step up, the test has at most
56 trials. Each step up adds at most 24.

**Checks before the full encode:**

- A: a panel file with the original in both halves. One half has the letter of the
  copy. The test counts the lost frames after each switch. If the two letters differ,
  a lost frame can show the copy. The first rule for PASS was not valid. The rule of
  now is in "Check A, second version".
- The panels on the screen are 1:1 at each display scale.
- The code is frozen: `code_hash.json` has the hash of each file. The full run stops
  if a file changes.

**Known limits.** 3 matches from one club, one camera type, one viewer, one encoder.
The test is stricter than normal watching: the user switches in place and sees the
picture close up. The result is for one monitor and one distance. The full picture is
not tested before the first converted match. A part that stops early tells the user
that many answers were right.

## 5. Actual result

By the rules: "no tested bitrate passed". 38 answers, 37 right.

| Part | Right | "I see it" | Median time for each answer | Seen in |
|---|---|---|---|---|
| Control, 6.5 | 7 of 7 | 7 | 41 s | Ball, Player |
| Search, 20.6 | 10 of 11 | 4 | 36 s | Other, Player |
| Search, 36.6 | 10 of 10 | 0 | 14 s | Other |
| Search, 48.7 | 10 of 10 | 0 | 13 s | Other |

A person who only guesses gets 10 of 10 in 0.1 % of the parts. The bitrates 8.7, 11.6,
15.4 and 27.4 were not tested. No confirmation ran.

## 6. Interpretation

Not decided. State before the review: the user found the copy at each tested bitrate, but
at 36.6 and 48.7 he said "I guess" each time, and he did not name the ball or the player.
So there is a clue that does not depend much on the bitrate. Its cause is not known.

- Clue in the page or in the clip file: open. The mean color differs by less than 0.1 of
  255 levels, and the position by less than 0.04 px (6 excerpts, 3 bitrates).
  The control with the original in both halves was not done with the user.
- Real effect of the new encode: possible. At 48.7 the copy has 13 to 26 % less change from
  frame to frame (the moving grain) and 5 to 9 % less fine detail. The switch in place
  makes such a change easy to see. Normal watching has no switch.

**What the user saw (2026-12-28, after the test, in his words):** "I could not see the
difference in players and the ball. I could see thought that there's less noise around the
net and on the dark background, especially at night." This agrees with the measured
smaller change from frame to frame. So the real effect is the probable cause at 36.6. The
control with the original in both halves was not done, so a clue in the page is not
excluded.

## 7. New knowledge

- At 36.6 Mbit/s the user sees no difference in the ball or the players, only less noise.
- At 20.6 he named the player as one of the differences. 27.4 was not tested.
- The question of the test ("which one is the copy?") was stricter than the question of
  the user ("does the ball or the far player get worse?"). Less noise was enough to find
  the copy.

## 8. Action points

- Decision of the user, 2026-12-28: "36.6 is fine really". This replaces the limits of
  link 2, which gave "no bitrate passed".
- The conversion rule of link 3, with ONE match (Iliya, the night match): the user gave the
  go on 2026-12-29, with the order "do not delete the original". Steps 1 to 3 are done (see
  below). Step 4: on 2026-12-29 the user removed the original and put the converted match on D.
  It is `D:\PXL_20261020_1_Iliya_36.6.mp4`. The original has no copy on D now.
- 2027-01-02: the user asked for the next conversion ("Also let's run the video conversion to
  reduce the size, as we did with one already"). The first one is Vika (see below). The user
  accepted it on the same day ("Then it's fine", after the answer that the bitrate is 36.6 Mbit/s).
  Later on the same day they gave the go for the exchange ("Yes replace the original").
- The other 7 matches are not started. The manager proposes this order: Edvard, Vlad, Oksana, the
  doubles of 26 December, Igor, Yana_Ilya_Masha, Yana. The user did not agree to it yet.
- Each deletion of an original needs a word of the user.

### Which file has which content

The lab files cannot see from a name that the content changed. So each exchange is here.

| Match | Lab id | Original | Converted file | Exchange |
|---|---|---|---|---|
| Iliya | m1020 | `D:\PXL_20261020_1_Iliya.mp4`, removed by the user | `D:\PXL_20261020_1_Iliya_36.6.mp4` | 2026-12-29, with a new name |
| Vika | m1015 | `D:\PXL_20261015_1_Vika.mp4`, deleted with the go of the user | `D:\PXL_20261015_1_Vika_36.6.mp4` | 2027-01-02, 21:04, with a new name |

### The converted match (2026-12-29)

Source `D:\PXL_20261020_1_Iliya.mp4`, new file
`D:\bananashot-lab\ws\bitrate\convert\PXL_20261020_1_Iliya_36.6.mp4`. Scripts and results:
`convert.py`, `compare.py` and `compare\` in the same folder. The conversion took 88 minutes
for 97.8 minutes of video.

| Check | Original | Converted |
|---|---|---|
| Size | 47.76 GB | 26.49 GB (45 % less) |
| Video bitrate | 64.8 Mbit/s | 35.9 Mbit/s; 33.4 to 38.2 in each 10 s |
| Frames | 352,003 | the same, with the same times and keyframes |
| Sound | 274,979 packets | the same packets |

The two test parts of this match, detail kept (median, 1.0 = all):

| Test part | Item | Approved copy | Converted match |
|---|---|---|---|
| 1697 to 1727 s | Bitrate | 36.24 | 36.23 |
| | Ball | 0.962 | 0.969 |
| | Far player | 0.970 | 0.970 |
| 3265 to 3295 s | Bitrate | 36.17 | 36.27 |
| | Ball | 0.980 | 0.975 |
| | Far player | 0.975 | 0.975 |

Full picture at 16 places along the match (6 frames each): PSNR 43.9 to 44.8 dB, so no place
is much worse than the others. The largest change of the mean brightness of a 120 px block is
0.34 of 255 levels, and the position differs by less than 0.05 px. The change from frame to
frame is 24 to 38 % less and the fine detail is 8 to 11 % less: this is the grain that the user
saw go away. One pair of full pictures was compared by eye (3122 s, no color): no difference seen.

Not kept: the phone tags (frame rate, manufacturer, model) and the metadata track of the phone.
The lab match m1020 still has the path `D:/PXL_20261020_1_Iliya.mp4` (`matches.json` on
`auto-detect`). The new file has another size, so the video identity of the app and of `detect.py`
is different: they do not accept a saved detection result of the old file for the new file.

Not checked: the new file in the app. The app asks for the video only when the old file is not
in its place, so the simplest exchange is a new file with the old name in the old place.

### The second converted match: Vika (2027-01-02)

The same encoder settings as for Iliya. `convert.py` has two changes: it stops when the drive of
the output has under 10 GB free, and it keeps the exact start time of the sound
(`-movie_timescale 48000`). Without the second change, the sound started 0.4 ms too early, and
the check of the 30 s try stopped the job. Results: `convert\vika.log` and `convert\compare_vika\`.
The conversion took 59 minutes for 65.3 minutes of video.

| Check | Original | Converted |
|---|---|---|
| Size | 31.93 GB | 17.77 GB (44 % less) |
| Video bitrate | 64.8 Mbit/s | 36.1 Mbit/s; 32.2 to 39.3 in each 10 s |
| Frames | 235,271 | the same, with the same times and keyframes |
| Sound | 183,776 packets | the same packets, with the same times |

| Test part | Item | Approved copy | Converted match |
|---|---|---|---|
| 1712.0 to 1742.0 s | Bitrate | 36.00 | 36.65 |
| | Ball | 0.944 | 0.950 |
| | Far player | 0.948 | 0.947 |
| 2758.5 to 2788.5 s | Bitrate | 36.42 | 37.11 |
| | Ball | 0.965 | 0.962 |
| | Far player | 0.943 | 0.943 |

- Full picture at 16 places: PSNR 37.9 to 40.2 dB. This day match has more fine texture (trees,
  court) than the night match of Iliya (43.9 to 44.8 dB), so the same bitrate keeps less of it. The fine
  detail is 9 to 18 % less, and the change from frame to frame is 12 to 45 % less.
- Colors at 6 places: the mean differs by less than 0.06 of 255 levels.
- Ball, 162 labels: no label lost more than 20 % of its bright ball pixels (`ball.py`).
- Seen in large crops: the shaded side of a fast ball is partly smoothed away, and its edge is less
  round. The approved copies show the same, and the copy at 48.7 shows a little of it. The check
  below found no effect on the ball detection.

**Ball detection on the copy (2027-01-02, by the detection session).** The plan and the limits were
written before the run. Data: `D:\bananashot-lab\ws\ball-loop\keep\` (`copy-check.md`,
`judge.log`). 300 balls with a known place, 150 of them far. The model that decides did not see
Vika in its training.

| Look | Balls | Seen in the original | Seen in the copy | Lost | New | Limit for "good enough" | Other finds |
|---|---|---|---|---|---|---|---|
| Normal | 300 | 294 | 294 | 1 | 1 | 3 lost or fewer | 123 to 124 |
| Normal | 150 far | 148 | 149 | 0 | 1 | 3 lost or fewer | 67 to 66 |
| Far look (2 times the size) | 150 far | 142 | 141 | 1 | 0 | 4 lost or fewer (lost less new) | 33 to 36 |

- Result: the copy is good enough for the ball detection on this match. The two other models lose 0
  balls, but they saw Vika in their training (information only).
- The 300 balls come from places where the model already saw the ball in the original. So this
  check can show a loss, and it does not measure the gain of new balls well.
- Vika is overcast daylight. A match with sun, a bright wall or a hall needs its own check before its
  original goes.

**Exchange (2027-01-02).** Before the deletion, the copy was decoded completely (235,271 pictures, no
fault), and the detection session said that it does not need the original. It keeps 20 exact pieces
(9,544 pictures) in `ws\ball-loop\keep\Vika`. Then the original was deleted, and the copy went from C:
to D:. Its SHA-256 on D: is the same as on C: (`bcc091f5...97f9ba4c`, `convert\vika_decode.log`).

Not checked: the new file in the app.

## Changes of the plan (before the first answer)

| Change | Reason |
|---|---|
| The frame of a label is `k` x `step`, not `k` | With `k`, the ball was not in the crops. The measure of the ball at offsets of -2 to 2 frames has its peak at 0 now, and the script checks this for each clip |
| Preset p5 with no multipass, not p6 | On the smoke clip at 27.4 Mbit/s, p4, p5 and p6 keep almost the same detail of the far player: median 0.9326, 0.9333 and 0.9340 (`variants\m1015_2774.json`). The ball numbers in that file are not valid (wrong frames). p5 ran at about 64 fps and p6 at 37 fps. The speeds are not in a saved file |
| The page switches with `object-view-box`, not with a moved box | The box on the screen stays the same, so no panel can land on a part of a pixel at a display scale of 150 or 175 % |
| The page shows the video element, not a canvas | In headless Chrome, a canvas lost 1.2 to 6.6 % of the frames in the comparison of the ways, and 1.1 to 6.7 % on the page. The page with the video element lost 0.3 to 0.8 %. In the comparison, the video element alone lost 0.1 % |
| The noise floor uses a block of 96 x 32 px on the ground beside the far player | Larger blocks were behind the net mesh, and the mesh moves with each small shake |
| The far player is selected with the court geometry | The stored "corners" are the corners of the service lines, not of the baselines. The first picture (`old_smoke\measure\plan_all.jpg`) used a wider filter. At Edvard 69:14 it also took persons and objects beside the court. The newer picture (`plan_m1030_4154.jpg`, same folder) is the right one |
| The bitrate is checked on the 30 s part, within 3 % | The encoder gives more than the asked bitrate. At 6.5: 14 % in the 30 s part, 17 % in the whole clip. At 27.4: 5 % and 6 % |
| Review: a confirmation with 24 trials, and each match apart | 12 trials miss a small difference, and a difference in one match only |
| Review: each step up gets its own confirmation | Before, a step up could end at a bitrate with no close-up test |
| Review: each key press writes a new style value | Before, a switch from Original to the same picture changed nothing in the browser, and a switch to the copy did. A lost frame could show the copy |
| Review: no hidden trials | They changed no decision |
| Review: the full picture is checked with the first converted match | It makes the preparation shorter |
| Review: the control has 8 trials and 7 must be right, with an example before it | One wrong key must not stop the test |
| 2026-12-28, during the full encode, before the first answer: a new try aims between the nearest pair of tries (one too low, one too high), and 8 tries are possible, not 4 | The run stopped after 30 of 48 copies. For Iliya 3266 at 8.7 Mbit/s the tries gave 9.43, 8.36, 9.06 and 8.36. The limit of 3 % is the same. A replay of the 12 recorded corrections gives the same values, so the 30 copies stay valid. The code was frozen again |

## Smoke run (2026-12-27, setup check only, not a result)

The table is from the first run. The second run, with the corrected code and from
empty folders, gave the same numbers.

One clip (Vika, 2758.5 to 2788.5 s), 2 bitrates. The copies have the same 2457
frames, frame times and keyframes as the clip.

| | Original | 27.4 | 6.5 |
|---|---|---|---|
| Real bitrate in the test part (Mbit/s) | 64.9 (full clip) | 27.5 | 6.6 |
| Ball, detail kept: median / worst 5 % | 1.0 / 1.0 | 0.957 / 0.910 | 0.902 / 0.764 |
| Ball, error RMS: median / worst 5 % | 0 / 0 | 2.4 / 6.7 | 3.7 / 10.9 |
| Far player, detail kept: median / worst 5 % | 1.0 / 1.0 | 0.930 / 0.906 | 0.843 / 0.779 |
| Far player, error RMS: median / worst 5 % | 0 / 0 | 3.4 / 4.0 | 5.5 / 6.7 |
| Ground, error of the copy (change from frame to frame in the original: 0.34) | 0 | 0.62 | 0.80 |

- The panel layer (H.264) has an error of 0.50 to 0.57 in the close-up view. The
  difference between the panels is 2.5 to 2.6 at 27.4 Mbit/s and 3.9 to 4.0 at 6.5.
- At 48.7 Mbit/s the difference between the panels is smaller: 2.31 in the dry run
  (Edvard, one excerpt). The layer has an error of 0.60 there, 26 % of the difference.
  The script writes a warning at more than 40 %.
- Far player, all 6 clips: 245 boxes, no jump, largest speed 3.3 m/s. In the pictures,
  each clip shows one person. At Edvard 69:18 and 69:26 (7 s with no box between them)
  it is the same person: the same shirt, headband, socks, shoes and racket.
- The pixels on the screen are 1:1 at 100, 125, 150, 175 and 250 %, with both style
  values.
- Check A, first version (`logs\check_same.log`). "Dropped" is the counter of the browser.
  "Missed" counts gaps in the presented frames. 40 switches for each letter:

| Run | Dropped: copy / other | Missed: copy / other | Limit for the difference in missed | Result |
|---|---|---|---|---|
| Original in both halves, 1 | 107 / 100 | 75 / 68 | 24.9 | PASS |
| Original in both halves, 2 | 89 / 100 | 188 / 197 | 40.2 | PASS |
| Original in both halves, 3 | 100 / 99 | 42 / 65 | 21.7 | **FAIL** |
| Copy at 6.5 Mbit/s, 1 | 96 / 100 | 52 / 56 | 21.8 | PASS |
| Copy at 6.5 Mbit/s, 2 | 99 / 98 | 64 / 50 | 22.4 | PASS |
| No switch at all | 97 / 93 | 210 / 177 | 40.3 | PASS |
| The old style value (before the correction) | 110 / 99 | 46 / 62 | 21.8 | PASS |

- "Missed" also changes much with no switch: from 76 to 497 in one trial. So the limit
  is possibly too narrow for it. This is not proven. The check also did not show a
  leak with the old style value, so it does not prove that the correction helps.
- In these runs, headless Chrome had a refresh rate of 55.7 Hz. So a 60 fps video
  lost about 4 frames for each second, also with no switch. In the first smoke run the
  page lost 0.3 to 0.8 %, now 6 to 8 %.
- The cause of the 55.7 Hz is not known. An empty page has the same rate (55 to 56 Hz),
  so the video and the page do not cause it. It is not the fine timer of Windows: with
  the power throttling switched off for Chrome, the rate stayed at 56 Hz. The PC went
  into Modern Standby at 02:58. The first smoke run was before that time, all runs with
  55.7 Hz were after it. This is a coincidence in time, not a proof.

### Check A, second version (written before its run)

**Why the old limit was not valid.** The limit 1 + 2 x root of the sum is correct only
if the lost frames are independent. They are not. "Missed" has two states: about 20 to
50, or about 140 to 190 for each 20 switches, also with no switch at all. So the old
check can fail with no leak. That does not prove that there is no leak. The three old
results stay in the table above, with the FAIL.

**What the counts mean.** "Dropped" is a frame that the browser did not show. "Missed"
is a gap in the callbacks of the page. By the standard, these frames were sent to the
screen, and only the script was late. So "dropped" is the count that the eye can use.
The check uses both.

**Question.** Does a switch to the letter of the copy lose more or fewer frames than a
switch to the other letter, by an amount that a person could use?

**Limit.** 0.25 frames for each switch, for "dropped" and for "missed". Reason: one lost
frame at 60 fps is a stop of 17 ms. A mean difference of 0.25 is one more stop of 17 ms
in each 4 switches, together with a change of the picture. A person switches about 5 to
10 times to each letter in a trial, so he gets 1 or 2 such stops. The normal playback
has more of them at random. The number is a judgement, not a measurement.

**Blocks.** A block is one trial of the page with 6 switches. The script counts 400 ms
after each switch. In each group of 4 blocks, the copy is A two times and B two times,
and A comes first two times, in random order. The value of a block is the difference
between the two letters. The 95 % interval comes from the spread of the blocks.

**Rules.**

- PASS: the full interval is inside -0.25 to +0.25. FAIL: it is fully outside. In all
  other cases: not decided.
- Kinds that decide: "same" (the original in both halves) and "real" (the copy at 6.5
  Mbit/s). Both must pass, for both counts.
- Positive control: at each switch to the letter of the copy, the test makes the page
  lose frames (double speed and a blocked script for 40 ms). The check must find it: the
  full interval must be above +0.25 for both counts.
- A pilot with no switch ("idle", 40 blocks) only sets the number of blocks: 340 x the
  square of the spread, at least 60. Then half of the interval is about 0.11 or less, and
  it can fit inside the limit. If more than 200 blocks are necessary, the check is not
  possible in this way.
- One run of each kind decides. There is no repeat.

**Pilot 1 and a change of the design (before any run that decides).** 40 blocks with no
switch: the spread of the blocks is 0.73 for "dropped" and 1.22 for "missed". So "missed"
needs about 500 blocks. That is over 200: not possible in this way. New design: 24
switches in each block (each change 4 times), and 200 ms after each switch. A lost frame
at a switch comes in the first frames after it. The longer time only added noise. The
limit, the kinds and the rules stay as they are. A second pilot sets the number of blocks.

**Pilot 2 and the last change before the run.** 28 blocks of the new form with no
switch: the spread is 0.78 for "dropped" and 0.39 for "missed". "Dropped" did not get
better, because the lost frames are periodic and the order of the switches was periodic
too. With a random order, the same data give 0.59 and 0.44. So the order of the switches
is random now: 8 to each of Original, A and B in a block. Number of blocks: 340 x 0.59
squared = 120 for "same" and 120 for "real". Each kind runs in two parts of 60 blocks,
with one common result after the second part. The positive control has 40 blocks and runs
first. If the check does not find it, the check is not valid, and "same" and "real" do
not run.

**Result** (`logs\leak.log`, `logs\leak_r1_*.json`; one run of each kind, no repeat).
Lost frames for each switch, copy minus other letter, with the 95 % interval:

| Kind | Blocks | Dropped | Missed | Result |
|---|---|---|---|---|
| Positive control | 40 | +3.24 (3.15 to 3.34) | +1.15 (1.01 to 1.30) | found |
| Original in both halves | 120 | +0.01 (-0.08 to 0.10) | -0.06 (-0.12 to 0.00) | PASS |
| Copy at 6.5 Mbit/s | 120 | -0.07 (-0.13 to 0.00) | +0.01 (-0.07 to 0.08) | PASS |

Limits of this result: the positive control is a large loss of 3 frames. A small loss
near 0.25 was not tried. The check counts only the first 200 ms after a switch. It ran
in headless Chrome at 56 Hz, not on the monitor of the user.

## Dry run of the full run (2026-12-27)

`full.py --dry`: Edvard, 4139.2 to 4179.5 s, 48.7 and 6.5 Mbit/s, one excerpt, output in
`dry_run\`. It took 2.8 minutes of work.

- The copies have 47.8 and 6.7 Mbit/s in the test part, with the same frames, frame
  times and keyframes as the clip. 6.5 needed two tries.
- Detail kept at 48.7 Mbit/s (median): ball 0.958, far player 0.954. At 6.5: 0.874 and
  0.869.
- These stops worked: no `GO_FULL`, code not frozen, `STOP` file, a changed, a new and a
  gone file, false disk limit. A new start continued with the parts that were ready.
- One stop had a fault: the limit of 2 x the estimate did not stop a step that ended in
  one piece. It is corrected and it worked in a new test.
- The start as a hidden process and the measurement after the test (`after`) worked.
- Pixels with the final page: 1:1 at the 5 display scales, 40 pictures, mean difference
  0.17 or less (`logs\smoke_pixels_1227_081751.log`).
- The user can stop and continue later. Test: server and browser closed 3 times, one
  time in the middle of a trial. All 70 answers were saved and the test continued at
  the correct trial (`logs\stop.log`). A crash of the PC was not tested.

Estimate for the full run: about 70 minutes of work (encode 45, measure 3, panels 22)
in pieces of 8 minutes, and the time in the queue. If each copy needs two tries, about
85 minutes. Disk: about 18 GB. D has 96 GB free, so about 78 GB stay free (limit 60).

## Review of the setup

An independent review on 2026-12-27 said: ready after named corrections. The
corrections are in the plan and in the scripts, and the smoke run used them.
