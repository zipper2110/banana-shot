# The baseline rule for suggestions and the court of the nearest clip (2026-12-26)

Kind: a change that is correct in principle, with a check that nothing breaks. State: in master (13e91c7a), not released.
Data and scripts: `D:\bananashot-lab\ws\mgr\base` (plan.md was written before the numbers). Verdict: **partly reliable**. Valid:
a visible server on these cameras stays, and the 9 useful finds of Yana stay. Not shown: that no point is lost on a new match.

1. **Hypothesis:** with the court of the nearest clip, the feet of a server are inside the serve place, and at least the 4 known
   false finds are outside. False if a useful find of Yana or a marked serve goes out. Result: not false.
2. **Expected result:** 0 to 2 of the 170 marked serves outside; Yana 9 of 9 useful finds stay; Yana 44:51, 1:08:48, 1:41:04 and
   Igor 1:14:37 go; perhaps also Yana 24:18 and 36:19.
3. **Impact:** fewer false suggestions on matches that we do not have. Without the court correction the rule deletes real serves.
4. **What was run:**
   - Saved poses (10/s) at the 170 marked serves of Vika, Iliya, Stas and Edvard, with the row courts of the Kotlin code.
   - New row courts for all 157 rows of Yana and 197 rows of Igor (all trusted), and the saved finds of the full runs.
   - The changed app code on the 25 parts with finds (762 s of video, WebGPU, about 9 min with the start of the program); one control
     run of the old code on 2 parts of Igor. An independent review of the code and the setup. 98 related tests.
5. **Actual result:**
   - Marked serves: 169 have visible feet, 0 outside. On the better of the 2 courts the server is 0.04 m or more behind the baseline
     and at most 3.1 m from the middle. The review made the tosses again with the app rule: 0 of 153 dropped.
   - Yana: 19 finds to 15. The 9 useful ones are the same (time, end, side). Gone: 44:51, 1:08:48, 1:41:04 and 49:49 (a wrong-server
     find 6.5 s before point 73; the right find at 49:56 stays). 24:18 and 36:19 stay (at the baseline).
   - Igor: 9 finds to 6 in this run. Gone: 1:14:37 (place rule) and 4:24 (the player walks 6.5 m from the middle and hits a ball over the net;
     the next toss of the group is dropped by the near-row rule). 1:52:56 is also gone, but the old code drops it too on the same part, so this
     comes from the cut of the part, not from the change.
6. **Interpretation:** as expected. Calculated for the full matches: false finds 17 to 12 (Yana 9 to 6, Igor 8 to 6).
7. **New knowledge:**
   - Yana's camera sinks: the far service line moves from y 357 to 461 px during the match; between 2 clips 3.6 px (median), 33 px at most.
     Igor's camera stands still (3 px at most).
   - The search took the court of the first clip for the full match, because all fits differ and "the most common" was the first one.
   - One court alone is not enough for a far player: a move of 20 px is some metres there (Stas 93:21).
8. **Action points:** merged. Corrected after the review: one court for the 2 passes of a gap; the next toss of a group also when its peak is
   earlier; no far rule with one court only; no rule when the people show doubles; a cut-off near player is not judged; the rule is off when 6 or
   more tosses and more than half of them are outside.

Side finding: at 31 of the 90 marked far serves the near receiver stands outside the serve place. A suggestion that was right only
because the receiver raised an arm now goes away. In the 4 marked matches this loses no serve (review).

Not checked: a full run of the merged code (the changed court can make or lose finds in the parts that had none); a match that was not used
in the work; a low camera, a cut-off near player, a wrong trusted court; doubles (the serve side now uses the court of the nearest clip).
