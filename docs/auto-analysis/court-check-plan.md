# Plan: is the court of the app good enough for the baseline rule? (2026-12-26, not started)

The user asked for it: "validate the introduced court detection with some experiments just in case". Kind: full verification of facts (where the
lines are). No serve or point rule takes part, except in part 4. Run it with the skill `experiment`; an agent that did not do the work
reviews the setup and the result.

**Why now.** The court was used for the serve side only. There, an error of some pixels has no effect. The baseline rule changes that: 1.5 m
(near) and 2 m (far) decide if a suggestion stays, and 2 m at the far baseline is only 10 to 14 px. The check of 14 December (E472) gave
1 to 2 px (median) and 8 px at most at the clips of 8 videos, but in pixels, on videos that were known during the work, and mostly at 2 venues.

1. **Hypothesis:** a court that the app calls trusted is right to 0.5 m at the near baseline and 1.0 m at the far baseline in at least 95 % of
   the pictures, also in matches that were not used in the work. False if more than 5 % are worse, or if one trusted court is wrong by more than
   the limit of the rule (1.5 m near, 2 m far) with both neighbour clips wrong in the same way.
2. **Expected result (a guess from the 1 to 2 px of E472):** median 0.1 m near and 0.3 m far; 0 to 2 of about 60 pictures above the limits.
3. **Impact:** yes = the rule stays as it is. No = the far limit gets wider or the rule is off for that type of video, before 2.1.0. A wrong
   court that is trusted can hide useful suggestions with no message, so it matters more than a court that is not found.
4. **Parts, in this order:**
   1. **Known pictures in metres.** The 18 marked pictures (`court_ref.json`, 8 videos): the app court of the same time against the marks, in m
      at the 2 baselines and the singles side lines. The first part with a known answer: the pixel numbers must agree with E472, if not, stop.
   2. **New matches (the main part).** Oksana, 24 December (111 min), never used in the work, and the video of 26 December when its copy is
      complete and the user agrees. The app court at one time in each 30 s, plus 20 pictures for each match, spread evenly over the match. An
      agent marks the line crossings in these pictures without the court of the app. No detection run is necessary.
   3. **Difficult video.** Set 3 (low camera, doubles), Set 2, the iPhone video, and copies of single pictures with a known change: moved by 10, 20
      and 40 px, turned by 1 degree, darker, less sharp, the bottom 10 % cut off. The change is exact, so the right court is known exactly.
      Question: does the app follow the change or say "not trusted", or does it keep a wrong court and trust it?
   4. **Effect on the rule.** The 170 serves that the user marked: the rule with the app court against the rule with the marked court. Limit: 0 servers
      dropped with either court.
   **Change of 2026-12-27, before the start:** the place rule now scans the court on ONE picture at the toss (`CourtTrack.scan`), from the court
   of the nearest clip. So each part tests this scan too, with `CourtScanLabMain`:
   - Parts 1 and 2: the scan of the marked picture, started from the app court of a clip 1 to 3 minutes away, against the marks. The same
     limits: 0.5 m near, 1.0 m far, in at least 95 %.
   - Part 3: the scan of each changed picture, started from the court of the picture with no change. This is the most important case: a
     trusted scan that is wrong and at most 30 px from the start court is the only court of the rule. Count these.
   - Part 4: the scan 0.5 s before each marked serve. Limit: 0 servers dropped.
5. **Truth:** marked crossings in the picture, two independent passes for 10 of the pictures. The difference between the passes is the noise. The court of
   the app is never the truth. A line that is not visible is not marked.
6. **Numbers to report:** for each match the error in m (median, 90th percentile, largest), near and far apart; trusted and right, trusted and wrong,
   not trusted; the time of the step.
7. **Cost (estimate from the 354 clips of Yana and Igor, about 5 min):** about 20 min of CPU in total, no graphics card, in pieces of 2 to 4 min.
   The marks need no heavy work.
8. **Go:** the PC belongs to the user now. Start only when the user says so. The full run of Yana with the final code (about 36 min of GPU) is a
   separate run and goes after it: if the court is wrong, that run has less value.
