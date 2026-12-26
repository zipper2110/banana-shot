# Full matches with the new detection, 2026-12-26 (manager)

State: done. Kind: full verification of master fa9f013c (court rule in singles + new search) against 986525eb.
Raw data and plan (written before the run): `D:\bananashot-lab\ws\mgr\rel21\` (plan.md, score21.txt, runs, load.txt, false_*.png).

**Answer:** the new detection loses nothing on the two matches, and the search finds all 3 points that were missing. It
makes more false suggestions, and the search takes about 2.6 times longer.
**Verdict:** reliable for "nothing broke" and for the times on this PC. No proof of a benefit of the court rule.

1. **Hypothesis:** no clip, point or correct server is lost, and the search finds Yana's points 28, 33, 104. Not false.
2. **Expected:** Yana 154 -> 157 points, servers and clips the same, false suggestions Yana 2-5 and Igor 7-11, limit 18
   together; both matches 60-85 min (told to the user first).
3. **Impact:** a loss would need a correction before 2.1.0. The search time goes into the estimate of the app.
4. **Run:** Yana 528-6076 s (157 points), Igor 160.3-8592.6 s (195 points), all stages fresh, WebGPU, `RoughRerunMain`.
   Known part first (Yana 1290-1560 s): pass. Setup review: no fault in the runner, 3 corrections of the score and the plan.
5. **Result** (counted two times, the second time by an agent that did not do the work; no difference):

| | Yana before | Yana now | Igor before | Igor now |
|---|---|---|---|---|
| Points with a clip | 148 | 148 | 195 | 195 |
| Points with a clip or a suggestion | 154 | 157 | 195 | 195 |
| False clips | 8 | 8 | 1 | 1 |
| False suggestions | 2 | 9 | 7 | 8 |
| Server named / right | 147 / 145 | 147 / 145 | 192 / 192 | 192 / 192 |
| Time, min | 20.0 | 35.6 | 26.9 | 46.3 |
| Search, s for each second of gap | 0.141 | 0.378 | 0.143 | 0.364 |

6. **Interpretation.** Wrong predictions: Yana's false suggestions (9, not 2-5) and her time (35.6 min, not 26-34). The first pass
   of the search is about 85 % of the added time. The rows are fully equal in both matches, so the court rule changed no
   row here. This does not show that the rule works or that it does nothing.
   The 8 new false suggestions, from the pictures:
   - 3 are real serves of Yana with no point: 1:03:30.9, 1:04:16.4, 1:20:51.7. The next point starts 20, 13 and 13 s later with the same
     server, so they are probably first-serve faults (faults are not marked in this match). The fault rule needs the same
     side. The app reads a wrong side for points 94 and 123, so the rule did not drop two of them.
   - 5 are no serves: ball hit or passed between points (24:18.8, 36:19.2), hands at the cap (44:51.8), at the bench
     (1:41:04.3), Igor catches a ball at the net (1:14:37.8).
7. **New knowledge:** 4 of the 17 false suggestions are players who are clearly not at their baseline (Yana 44:51.8, 1:08:48.2,
   1:41:04.3, Igor 1:14:37.8). The serve side is wrong in 4 of 147 Yana rows (94, 110, 123, 124), before and now; Igor 0 of 192.
   Two more suggestions touch a point but have no use (Yana 49:49, Igor 1:30:35), before and now.
8. **Actions:** (a) proposal: a suggestion needs a server near the baseline (the court is known now); (b) correct the time
   estimate before 2.1.0: the graphics card value 0.56 must be about 1.36 (calculated); (c) before 2.1.0 a short run with no
   graphics card: calculated 75-110 min for the search of Yana alone, not measured; (d) log how many rows had a trusted court.

Not checked: which of the 2 changes gave which effect in the search, two equal full runs, doubles, a match that was not used in the work.
