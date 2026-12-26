# Is the court of the app exact enough for the baseline rule? (night of 2026-12-27)

Kind: full verification of facts (where the lines are). State: done. Plan and limits: `court-check-plan.md` (limits not changed).
Data and scripts: `D:\bananashot-lab\ws\mgr\court` (plan.md was written before the first result). Code: classes of 07ed1791 (in master).

**Answer: yes for the usual camera place of the user, no in general. In 3 of 13 camera views the far half of the court is wrong, and the app still
calls this court trusted and clear. No server on a baseline goes out because of it, but at the far baseline only 0 to 0.4 m of the 2 m limit is left.**
**Verdict: partly reliable.** Valid: all numbers in metres, and "wrong but trusted" on these 3 views. Not valid: a rate for other users, and the
effect on real serves in these 3 views (no marked serves there).

1. **Hypothesis:** a trusted court is right to 0.5 m near and 1.0 m far in at least 95 % of the pictures. **False:** 55 of 66 (83 %). On the views
   where the far baseline is not behind the net: 55 of 55.
2. **Expected result (a guess):** median 0.1 m near and 0.3 m far; 0 to 2 of about 60 pictures over the limits. Result: median 0.06 and 0.27 m, as
   expected; 11 of 66 over the limits, not as expected.
3. **Impact:** the far limit gets wider, or there is no far rule on these views, before 2.1.0 (see 8).
4. **What was run:**
   - Marks: 53 new pictures of 9 videos, marked by eye in enlarged 4K cut-outs by agents that did not see the court of the app, and 13 of the 18 old
     marked pictures (the videos of Stas and of 1 October are absent). 10 pictures two times: 0.3 px (median), 1.7 px at most; at the
     baselines 0.07 m at most. The second pass also agrees with the old marks (0.4 to 1.1 px median).
   - For each picture: the court of the nearest clip, and the scan of this one picture from a clip court 60 to 180 s away.
   - All 223 clips (each 30 s) of Oksana and all 157 clips of Yana: the marks of the nearest marked picture moved by the picture itself (no court of the app).
   - 342 changed copies of 19 pictures. 137 marked serves. About 35 min of heavy work, 3 processes. A scan takes 0.6 s (median, 3 at the same time), 4.4 s at most.
   - Error: where the app court puts the marked baseline crossings. Near and far = the largest error of the picture.
5. **Actual result** (the scan; near and far: median / 90 % / largest in m)

   | Video | Pictures | Near | Far | Right | Wrong | Not trusted |
   |---|---|---|---|---|---|---|
   | Oksana (never used before) | 20 | 0.05 / 0.06 / 0.06 | 0.28 / 0.41 / 0.52 | 20 | 0 | 0 |
   | Yana, December | 8 | 0.06 / 0.07 / 0.07 | 0.28 / 0.55 / 0.55 | 8 | 0 | 0 |
   | Igor | 5 | 0.08 / 0.08 / 0.08 | 0.30 / 0.32 / 0.32 | 5 | 0 | 0 |
   | Vika | 3 | 0.05 / 0.06 / 0.06 | 0.19 / 0.21 / 0.21 | 3 | 0 | 0 |
   | Iliya | 2 | 0.05 / 0.06 / 0.06 | 0.09 / 0.12 / 0.12 | 2 | 0 | 0 |
   | Edvard | 3 | 0.06 / 0.07 / 0.07 | 0.15 / 0.44 / 0.44 | 3 | 0 | 0 |
   | Doubles 16 October | 2 | not in the picture | 0.11 / 0.16 / 0.16 | 2 | 0 | 0 |
   | Set 2 | 5 | 0.03 / 0.03 / 0.03 | 0.15 / 0.18 / 0.18 | 5 | 0 | 0 |
   | iPhone | 4 | 0.04 / 0.04 / 0.04 | 0.25 / 0.27 / 0.27 | 4 | 0 | 0 |
   | YouTube, Varones - Gonzalez | 3 | 0.03 / 0.03 / 0.03 | not visible, not tested | 3 | 0 | 0 |
   | **Vlad** (low camera) | 3 | not in the picture | 1.84 / 1.90 / 1.90 | 0 | 3 | 0 |
   | **19 October 2025** (2 short videos, low camera) | 4 | 0.04 / 0.07 / 0.07 | 1.95 / 2.01 / 2.01 | 0 | 4 | 0 |
   | **Espinoza - Seba** (YouTube, clay) | 4 | 0.31 / 0.50 / 0.50 | not visible; service lines 4 to 12 m wrong | 0 | 4 | 0 |

   - The clip courts give the same classes (far at most 0.90 m on the good views, 2.04 m on the bad ones).
   - All 223 clips of Oksana: 0 wrong, clip court and scan (far median 0.28, largest 0.86 m). All 157 of Yana: clip court 0 wrong
     (largest 0.95 m); scan 3 wrong: 1:28:25 and 1:28:45 clear, 1.17 and 1.37 m; 1:14:32 not clear, so it does not decide alone.
   - **Clear, wrong and at most 30 px from the start court: 8 of the 66 marked pictures** (Vlad 3, October 2025 2, Espinoza 3), 2 of the 380
     clips, 54 of the 342 changed copies. 53 of these 54 come from the 4 pictures that were wrong before the change; 1 is new (Igor, picture 20 px up).
   - Changed copies of the 15 good pictures: moved, turned or darker by itself is no problem, except Igor (above) and the iPhone (5 moves
     of 20 or 40 px give a wrong court more than 100 px off: clear, but too far to decide alone). A blur gives 1.1 to 1.5 m far in 6 pictures, all
     not clear. The app said "not trusted" for 2 of 342 copies only.
   - Marked serves (Vika, Iliya, Edvard): 137 scans, far at most 0.26 m, near at most 0.06 m. 126 with visible feet: 0 dropped with the app court, 0
     with the marked court. The far server is 1.4 m or more behind the baseline on both courts.
6. **Interpretation:** the usual result is as good as expected. The check of 14 December missed the bad views, because it compared the app with the lab
   court, and the lab court had the same fault (journal E26b: Vlad 1.8 m wrong).
   - October 2025 and Vlad: the far baseline of the app is on the net tape. The far baseline comes 1.6 to 2.0 m too near to the net, so a server on
     the line seems 1.6 to 2.0 m inside. The limit of the rule is 2.0 m.
   - Espinoza: both service lines are on bare clay. The far player is then farther than 20 m, so the rule never judges him. For the near player the rule
     says "outside" at 0.5 to 0.8 m inside, not at 1.5 m.
   - Igor with a start court 10 to 25 px too low: also the net tape, but in the other direction (a server seems 3 to 4 m behind the line). That
     can keep a false find; it cannot drop a server. Igor's camera stands still, so it did not occur in the match.
7. **New knowledge:** "clear" shows that lines fit, not that they are the right lines. A scan does not repair a wrong start court: with the
   iPhone courts from before the fix of 14 December, all 4 scans were 10 to 32 m wrong and clear. Side finding (not proven; found in the same data):
   the app already knows when it sees the far baseline through the net (`CourtDetect.hidden`): true for 11 of 11 wrong and 0 of 55 right pictures. But
   that is 3 views, and on the clay court it is a result of the wrong court, not the cause.
8. **Action points** (nothing is changed in the app):
   - **The far limit: 3 m in place of 2 m** (largest error toward the net 2.0 m, 2.35 m in the changed copies at most 30 px from the start court). On Yana and Igor it costs nothing:
     the far finds that the rule removes are 8 and 10 m inside, or go out at the side.
   - Or: no far rule when `hidden` is true. It is more exact, but it needs a test on a view that is not in this data (Set 3 is absent).
   - Follow-up: do not let the far baseline fit on the net tape (Vlad, October 2025, Igor moved). Value: a correct far half on low cameras.

**Changes of the plan.** (a) A wrong service line (more than 1 m) also makes a picture wrong; the written plan had only the baselines. With the plan as
written: 7 wrong, not 11 (Espinoza would be right by luck). (b) Added after the first result, exploration: the same picture with a start court moved by 5
to 30 px, 918 scans of the 51 good pictures without the iPhone: 16 clear and wrong, all Igor. (c) The first iPhone run used the clip courts from before the
fix (a file with a similar name). It was found in the pictures, and the iPhone and Vlad courts were made again with the code of now.

**Checks.** One picture recalculated by hand with a different program: the same. The class copy was made while a Maven run was busy; all court
classes were compared after it: equal. An agent that did not do the work recalculated 12 pictures and all counts: no count is wrong. Its other
points are in the text above. It counts 13 camera views at about 6 places, and 9 of the 14 videos look like the same club.

**Not checked:** Set 3 (absent), the match of 26 December (no permission yet), real serves on the 3 bad views, the far end of the YouTube match
Varones - Gonzalez, the reason for the 2 clear wrong scans of Yana, how often other users have such a camera.
