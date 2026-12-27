# What a wrong court does to the serve detection, 2026-12-27 (manager)

State: done. Kind: replay on saved pictures (3 matches with marked serves), serve step on 7 matches, search on 3 bad views. No app code changed.
Raw data, plan with all dated changes, code, setup review and result review: `D:\bananashot-lab\ws\mgr\noharm\`. App code: master 076ac243.

**Question (the user):** "For the court detection - I guess we either have to be sure it works really stable, or we should know that even if it's not correct we still can
deliver nice precision and don't make it worse than it was without any court detection at all."

**Answer:** yes, a wrong court can make the detection of today worse than no court: up to 33 of 127 seen serves are lost. The real errors that we know on low cameras (about 2 m at
the far line) lose nothing. A small guard with the serve map of the user stops the loss for all 55 courts of the test. One risk stays: a wrong court together with a camera move.
**Verdict:** reliable for "a wrong court can do harm today". Limited for the guard: 3 matches, it was made after the first results, and it needs a new match.

## Links
1. **Hypothesis.** With a wrong court at most 1 marked serve of 137 is lost against no court, and no clip of a real point is removed. Result: false for today's rules.
2. **Expected (before the numbers, guesses).** The serve map loses 0 or 1 serve and removes 6 of 6 known false finds. Align (the idea of the user, below): all good ends at level 1, the
   far end of Vlad at level 2. Align loses 0 to 2.
3. **Impact.** It decides if the court can stay in 2.1.0 as it is.
4. **Run.** The search of the app on saved people of Vika, Iliya and Edvard (137 marked serves, 5 picture phases), with no court, the app court and 54 wrong courts: the real errors of
   Vlad (V), 19 October (O) and Espinoza (E) copied to the good views, made errors in m and px, and courts that are wrong only in a part of the match. The scan repeats the wrong court
   (worst case). The serve step on 770 clips. 55 of 60 heavy minutes used.
   Check first: with no court 158.8 of 170 marked serves are seen (known value 159). The clips of Igor and Edvard read as in the app run (201 of 201, 148 of 148); Yana 138 of 159,
   because the time limit left 22 clips without the second read.
5. **Result.** Marked serves lost against no court (127.4 of 137 seen). Each version also wins about 3 serves of Vika, where no court reads a seated spectator.

| Court | Rules of today | Align, full | Level 1 only | Serve map, no court | Guard |
|---|---|---|---|---|---|
| App court | 0.2 | 0.2 | 0.2 | 0.2 | 0.2 |
| Errors of Vlad and 19 October | 0.2 | 0.2 | 0.0 | same | 0.2 |
| Errors of Espinoza | 4.4 to 4.8 | 0.2 | 0.0 | same | 0.2 |
| Far line 4 to 10 m wrong (player looks inside) | 10.4 to 16.4 | 0.2 | 0.0 | same | 0.2 |
| Near line 2 m or more wrong (player looks inside) | 33 | 0.2 | 0.2 | same | 0.2 |
| 3 or 4 m to the side | 1.6 to 36.4 | 0.2 * | 0.0 * | same | 0.2 |
| Picture 25 to 40 px too high | 10.8 to 17.4 | 0.2 | 0.0 | same | 0.2 |
| Wrong in 20 % of the clips (3 errors, 2 patterns) | 0.4 to 24.8 | **0.4 to 20.8** | **0.4 to 20.6** | same | 0.2 |
| Known false finds removed, app court (6) | 6 | 6 | 6 | 6 | 6 |
| Known false finds removed, wrong courts | 0 to 6 | 2 to 6 | 0 to 6 | 6 | 3 to 6 |

   \* after a change that I made with the results known; before it 1.6 to 10.8 were lost.
   - **Clips:** the fault rule removes 6 more clips of real points with the neighbour court (13 m to the side) and 1 with 4 m to the side. For each other court: none.
   - **`doubtful`** saves little: it needs most tosses outside. With the neighbour court it acts in 3 of 3 matches, with a near line 2 m wrong in none (33 lost).
   - **Cause:** the place rule makes almost all of the loss. The choice of the far player makes the loss of Espinoza (serves of Edvard with a second person). Only 10 far serves of the 137 have
     2 or more far persons, so the size for the player choice is not decided.
   - Yana, the 9 points that only the search finds: 9 found with the app court and 9 with the error of Vlad. The run with the error of Espinoza did not finish.
   - One sample by hand: Edvard 0:57:30. No court: a far toss at 0:57:29.8, x 887 px. Error of Espinoza: no toss. Guard: the toss is back.
6. **How wrong can the court be (rules of today, loss at most 1)?** Far line: 3 m toward the player looking inside, 4 m the other way. Near line: 1.5 m and 4 m. Side: 2 m. Whole picture: 20 px.
   So the user is right: an approximate court is sufficient, about 1.5 m near and 3 m far.
   **How wide can the limits be?** Near 4 m, far 8 m, side 2 m still remove the 6 known false finds (the nearest are at 4.4 m, 8.3 m and 2.4 m) and lose at most 0.2 with 40 px, but about
   4 to 5 more tosses at no marked serve stay. The player choice is not repaired by this. The limits come from the same 6 finds.
7. **The ideas of the user.**
   - **Serve map:** "in theory we should have a map of the serve positions from the sure serves, and we already might find the area where the serve is expected. The serves also should
     probably form 2 lines roughly - 1 on the near end and 1 on the far end. We might pull off the checks without the actual court recognition". It works. The servers of the sure clips
     form 2 lines in all 5 matches. Of 126 marked serves with visible feet, 0 are outside; the most extreme real server is 0.28 player heights toward the net, the nearest false find 0.57.
     5 sure serves of an end are sufficient. Doubles (16 October, 38 near and 42 far) also show the 2 bands: 0.2 and 1.6 m behind the lines.
     Raw pixels near in time are sufficient for the marked serves, also for Edvard and Vika. Its fault: when the camera moves, it can drop a player at the right place (2 tosses in pauses of Yana,
     camera move about 50 px). With 200 made camera moves for each match 0.70 % of the real servers are dropped. Two repairs give 0 of 13 there: servers before and after the toss must both
     say so (no court; made moves 0.19 %; 5 of 6 false finds), or the raw map and the map with the shift of the tracked corners must both say so (6 of 6; 0 serves lost for 55 courts).
   - **Align:** "guess the app could try and align these, then make decisions: server positions based on feet, or potentially other parts; court lines. If two align across the match, then they
     prove each other right. Then we could trust the court line and use it. Could be done for each line independently. If one or both lines are not aligning well with serve positions, then we
     might decide it's not recognized correctly and do our best with just the server positions to figure out the obvious outliers. But then we might want to only take the serve that are close
     by time to minimize the impact of the camera shiftings."
     It is a good check of the court for the whole match, not for one toss:

     | View | Near end | Far end |
     |---|---|---|
     | Vika, Iliya, Edvard, Yana, Igor, iPhone | level 1, 0.1 to 0.2 m behind the line | level 1, 1.6 to 2.0 m behind |
     | Vlad (far line wrong) | level 1 (that line is right) | level 3 |
     | 19 October (far line wrong) | no server | level 3 (8 tosses of 2 videos together) |
     | Espinoza (far part very wrong) | level 3 (12 tosses) | level 3 (20 tosses) |

     The spread of Vlad is 0.92 m and the limit is 0.75 m: a small margin. A court that is wrong in 20 % of the clips stays at level 1 and loses serves. So align alone is no guard.
     Window for level 3: 5 minutes have too few servers (6 of 28 finds judged); 10 minutes or the whole match judge 117 to 124 of 126 serves with 0 dropped.
   - **Self-check:** sure clips with no court are a sufficient source (42 to 136 for each match). 5 serves of an end give the right answer in all good ends but 1 (Igor near: 5 % false alarms, because
     the limit was 0.0 m; the level rule with -0.5 m has none). The height of the player is about 2.0 to 2.3 m in all views, also on Vlad: it does not find the wrong courts. It is no second signal.
   - Hips or shoulders in place of the feet: not tested.
8. **New knowledge and action points.**
   - **2.1.0, recommended: "guard", with the serve map in its two-sided form.** A toss is outside only when the court rule of today says so, and also the servers before the toss and the servers
     after it; no map (too few sure servers of the end) = not outside. The far player of
     the search: nearest to the serve map, else the middle. The serve step reads with no court (it reads 4 of 770 clips less well, no point changes). A court alone can then not drop a toss.
     Size, estimate from the lab code: 80 to 100 lines and tests.
   - **Raw or two-sided map in guard:** both drop 0 marked serves for all 55 courts. Raw removes 6 of 6 false finds on the app court, two-sided 5 of 6. The two-sided form is safer when the camera moves:
     of the far serves at most 5 minutes from a made move of 30 to 60 px, the raw map drops 8.8 % and the two-sided map 2.3 %. Guard drops them only when the court is wrong too. In Yana,
     guard with the raw map and a very wrong court drops the 2 tosses in the pauses; the two-sided form does not.
     The two-sided guard was checked on the tosses, not in the full replay. The table shows guard with the raw map.
   - Smallest version of the user's idea ("level 1 or no rule"): 40 to 50 lines, but it keeps the loss with courts that are wrong in a part of the match. Not recommended alone.
   - **Later:** the serve map without a court (two-sided or with the tracked corners), after a test on new matches. The levels as a warning for the user, together with the court pictures (about 40 lines).
   - Before the release: replay of guard with the app code on Yana, Igor and Edvard (same counts as today expected), and 1 new match with marked serves on a low camera.

## Not checked
- No marked serves exist on a view where the app court is wrong; the errors were only copied to good views.
- The serves of Stas have no clips of the serve step, so no map and no level: they prove nothing for these versions.
- The bands and limits come from the same matches; the 6 false finds helped to choose them. The side limit, the 2 repairs and guard came after results.
- Fewer than 5 sure servers at an end (short videos, first minutes): guard then removes nothing and is equal to no court.
- The time cost in the app, and the full app search with guard.
