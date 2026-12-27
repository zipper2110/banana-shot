# The final detection runs of 2.1.0, 2026-12-27 (manager)

State: done. Kind: full verification of the frozen master 076ac243 (place rule with the far limit of 3 m, two-arm rule, court scan of the serve
picture, one more try of the graphics card after a stop) against the last full runs (fa9f013c, 26 December).
Raw data, plan, setup review: `D:\bananashot-lab\ws\mgr\rel21b\` (plan.md, status.txt, load.txt, score21b.txt, tosses.txt, place/metres.txt, runs).

**Answer:** the frozen detection loses nothing on Yana and Igor, and it makes 5 fewer false suggestions. All count limits are met.
**Verdict:** reliable for the counts on these 3 matches and for the times on this PC. All 3 matches were used in the work, so this is no proof for a new match.

1. **Hypothesis:** no point and no clip is lost, and there are fewer false suggestions. Limits: Yana 157 of 157 with suggestions, 148 clips or more, 8
   false clips or fewer, 7 false suggestions or fewer; Igor 195, 1, 8. Result: not false.
2. **Expected (written before the runs):** Yana 6 false suggestions, 36-38 min; Igor 6 or 7 (a new one at 0:36:46), 46-49 min. CPU search 1.2 to 2.5 s for each
   second of gap. Edvard: no number.
3. **Impact:** limits met = this detection can go into the release candidate. The search times give the values of the time estimate.
4. **Run:** `RoughRerunMain`, all stages fresh, the same tool, options, models and ranges as on 26 December: Yana 528-6076 s (157 points), Igor
   160.3-8592.6 s (195), Edvard 700-5365 s (148), one TIME lock for each run. Then a piece of Yana (1260-1860 s, 362 s of gaps) in 4 forms: models and
   decode each on the CPU and on the graphics card. Known part first: pass (points 28 and 33), and again with the final commit.
5. **Result.** Clips and suggestions are two different things:

| | Yana before | Yana now | Igor before | Igor now | Edvard now |
|---|---|---|---|---|---|
| Points with a clip | 148 of 157 | 148 | 195 of 195 | 195 | 148 of 148 |
| Points found with suggestions | 157 | 157 | 195 | 195 | 148 |
| False clips | 8 | 8 | 1 | 1 | 0 |
| False suggestions | 9 | 6 | 8 | 6 | 1 |
| Server named / right | 147 / 145 | 147 / 145 | 192 / 192 | 192 / 192 | 147 / 147 |
| Time, min | 35.6 | 38.3 | 46.3 | 49.7 | 31.9 |
| Search, s for each second of gap | 0.378 | 0.413 | 0.364 | 0.399 | 0.423 |

   **Changes one by one:**
   - Points and clips: none. All clip bounds and servers are equal in Yana and Igor.
   - Suggestions gone in Yana, all by the place rule (the player is far inside the court or at the bench): 0:44:51.8 (4.4 m inside the baseline),
     0:49:49.0 (10.1 m; it touched point 73, which keeps its right suggestion at 0:49:56.5), 1:08:48.2, 1:41:04.3. One more drop changes no suggestion: 1:40:22.9.
   - Suggestions gone in Igor: 1:14:37.8 by the place rule (8.4 m inside). 0:04:24.7: the group now gives the toss at 0:04:28.0, and another rule drops it.
   - One suggestion of Yana moved by 0.8 s: 1:20:51.7 to 1:20:52.5. The pictures show Yana at the far baseline with one arm up. The report of 26 December calls it a
     real serve, probably a first-serve fault.
   - New suggestions: none. The expected new one of Igor at 0:36:46 did not come: the app has no toss there.
   - Edvard, 1 suggestion that is no point: 0:11:46.9, 13.4 s before point 1. The pictures show a real serve of the same server from the same side, so it is
     probably a first-serve fault.
   - Edvard, 5 tosses dropped by the place rule: 0:12:39.4, 0:30:05.5, 0:31:42.7, 0:39:33.9, 0:49:08.0. The pictures show no serve in any of them (a ball goes
     back to the other player).
   **Court scan:** Yana 87 scans, Igor 88, Edvard 93, all trusted; **0 answers changed**; 48, 42 and 45 s. So the scan cost time and changed no
   answer in these matches. At the camera move of Edvard (toss at 1:28:36.5) the scan is right in the picture (move_c.png) and agrees with the clip before. The court
   of the next clip is 67 px away, because the camera moved after the toss. With the scan, the player is in the serve place. Without it, the 2 clip courts do not agree,
   so the place rule does not judge. The answer of the place rule is the same, and another rule drops this toss.
   **Far limit 3 m against 2 m:** no effect was seen. No far toss that could be checked stands 2 to 3 m inside the baseline (calculated outside the app from the saved
   people of the first pass). 23 of 266 tosses had no visible feet there (22 of Edvard). The metres of each far suggestion and dropped toss: place/metres.txt.

6. **Interpretation.** The suggestions are as expected, except 0:36:46 of Igor. The time is a little longer than expected (0.3 and 0.7 min over the range). The scans
   explain 48 of the 123 s more search time in Yana, and 42 of 175 s in Igor. The rest is the same work (Igor the same count of pictures, Yana 2 more) that ran 5.6 % (Yana)
   and 7.3 % (Igor) slower; the serve step was 4 to 5 % slower too. No other load was seen (load.txt has only totals). Cause not known. The CPU search
   (2.51) is at the top of the expected range.
7. **New knowledge:** seconds of search for each second of gap, the same piece of Yana. This PC: 16 logical processors, 8 threads for the pose models:

| | Decode on the graphics card | Decode on the CPU |
|---|---|---|
| Models on the graphics card | 0.453 | 1.258 |
| Models on the CPU | 1.297 | 2.512 |

   All 4 forms give the same 4 suggestions as the full run of Yana. The run with no graphics card gives the same 16 clips (bounds, server, side) as the full run on the
   graphics card. (The other 3 forms took their first stages from it.) The run with no graphics card: 28.3 min for the 10 min piece (all stages on the CPU; picture stage 503
   s, serve step 188 s, search 909 s). The piece is 7 to 14 % slower than the full matches (0.453 against 0.399 to 0.423).
   The app calculates search = gap value x (1 - share x (1 - ratio)). The model ratio of the self-test here is 0.234. So the shares must change too.
8. **Actions (proposal, nothing changed):**
   - DEEP_GAP_SECONDS 0.70 -> **2.5**, GPU_DECODE.deepGap 0.56 -> **1.3**, with the shares DEEP_MODEL_SHARE 0.75 -> 0.65 and GPU_DECODE.deepShare 0.95 -> 0.85.
     These values fit the piece, so the search of a full match on the graphics card is shown about 11 % too long. A long estimate is the safe side.
     If only the 2 values change and the shares stay: 2.5 and 1.5 (fitted to the full matches: 36, 53 and 30 min for the 3 matches). Then a PC with the models on
     the CPU and the decode on the graphics card is shown 15 % too long.
   - Caution: DEEP_GAP_SECONDS is also the value for a Mac and for a video that the graphics card cannot decode. Nobody measured it there. The shares are
     fitted to one graphics card. RoughDeepStageTest has the old value 0.70 as a fixed number.
   - Start page, minutes (calculated with the formula of the app; the present values were checked with the app code, difference 2 % or less):

| Match | Shows now | With the proposal | Measured |
|---|---|---|---|
| Yana | 21 | 38 | 38.3 |
| Igor | 31 | 57 | 49.7 |
| Edvard | 18 | 32 | 31.9 |
| 90 min, graphics card | 20 | 36 | 32 to 37 (scaled from the 3 matches) |
| 90 min, no graphics card | 73 | 170 | no full match measured |

   - The serve step has an old value too (side finding): with the CPU only it took 0.26 s for each second that the app counts in the piece (0.31
     for each second of the range); the app uses 0.18. So the real time for 90 min with no graphics card is probably more than 170 min. Igor is shown 15 % too long: it has
     fewer clips and gaps for each hour.

**Reviews.** Setup: an agent that did not do the work; its corrections are in plan.md (4 short runs in place of 2, a failure of a speed run does not stop the matches).
**Check of the count:** 12 clips of Edvard against the marks by hand: equal (points 1 to 12, each has its own clip, bounds within 2.3 s).
Result: a second agent counted all with its own code before it read this text: no difference in any count. It corrected 9 texts (the reason at the camera move, the far
limit, the estimate); they are in this version.

**Record of the runs.** Load before each run: CPU 5 to 7 %, graphics card 0 % (33 % before Yana). The manager ran 2 small scripts (13 s together) in the
picture stage of the CPU run, before the search. No run was killed or crashed. All models ran on the planned device in each run (logs). The last TIME run ended at 05:31:12.

Not checked: a match that was not used in the work; doubles; two equal full runs (the spread of the search); an earlier version on Edvard; a slower computer or a Mac; which of the
rules gave the change at 0:04:24.7 of Igor; the possible points of the picture curve (not of the search) are not counted, as on 26 December.
