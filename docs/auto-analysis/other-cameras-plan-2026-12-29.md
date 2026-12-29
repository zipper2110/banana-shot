# Plan: the detection of 2.1.0 on matches of other people

State: **plan, nothing has started.** Kind: full verification. Written 2026-12-29, before any video was there. The user collects the
videos (2026-12-29: "Yes, I can").

1. **Hypothesis:** the detection of 2.1.0 finds 95 % or more of the points in singles matches that other people filmed with other
   cameras on other courts. False: under 95 % over all matches together. A match under 90 % is a finding of its own.
2. **Expected result (estimate):** 97 % with the suggestions, 93 % with a clip, 10 % or fewer false clips. Reason: on our own cameras
   500 of 500 with the suggestions and 491 of 500 with a clip (Yana, Igor, Edvard, 2026-12-27); on the broadcast match BC02 121 of 122 but 30 of 151
   clips false (model r3). Noise: with about 100 points, 1 point is 1 %, so a result from 93 to 97 % is "not clear" and needs more matches.
3. **Impact:** 95 % or more: go on with the exact ends. Under 95 %: look for the cause (camera height, small far player, sound,
   court) before all other work on the detection.
4. **Method:**
   - 3 to 5 singles matches, 20 to 30 min in one piece of each (about 35 points in 20 min, calculated from the match of Yana).
   - Truth: the user marks each point by hand, with a winner, in a project with no detection. The marks are finished before the detection runs.
   - Run: the released 2.1.0 path of the app with default settings, on a copy of the project data. Baseline: the numbers of our own cameras above.
   - Match rule: `truth.py` (a clip or suggestion that overlaps the point). Points with no winner do not count. A find on a first-serve
     fault is counted apart, after a look at the pictures.
   - Report for each match and in total: points with a clip, points with a suggestion, false clips, false suggestions, server and side.
   - The matches stay closed: no training and no choice of values with them. If we ever use one, it is no test match any more.
   - Cost: about 7 to 10 min of the PC for each piece (calculated: 19.1 min for 58 min of 4K). It needs the go of the user.
5. **Before the run:** the review of the setup by an agent that did not write this plan, and a small run on a known piece of Yana.

Privacy: the videos stay on the PC of the user. No picture of them goes into the repository, the site or a post.
