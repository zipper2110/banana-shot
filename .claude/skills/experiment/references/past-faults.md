# Past faults

Each row is a real fault of this project. Read the "Check" column before the
run and before the report.

## Truth and data

| Date | What went wrong | Check |
|---|---|---|
| 2026-12-21 | The false points of one match were counted with a partial truth (150 of 160 points). 8 correct finds counted as false, and the reports were wrong for a day. | Does the count of the truth agree with the source project? |
| 2026-12-24 | A serve test used matches where first-serve faults are not marked. Its serve numbers were not reliable, and the test had to run again. The user: "That's the whole point - to pick the data that has them." | Does the data have a label for each thing that you count? |
| 2026-12-25 | The plan said that labels do not exist. The user had made them already. | Did you search the existing labels? |
| 2026-12-22 | "27 % of the starts are too late" came from marks that are cuts for a video. | Is the difference larger than the error of the truth? |
| 2026-12-23 | Training noise started and stopped at the true point bounds. The model learned the bounds from the noise, and the results were not valid. | Can the input tell the model the answer? |

## Method

| Date | What went wrong | Check |
|---|---|---|
| 2027-01-02 | The work/check split of the case library drew by the play name of each case. Cases 1 to 5 s apart in one rally had other names (oks-2648 and oks-2651), so 4 of 9 check plays shared a rally with work cases. | Is the unit of the lot the rally, found by time (10 s or less apart, in a chain)? Does split_guard.py end with 0? |
| 2027-01-02 | The false finds of two ball models were compared at one fixed limit of the value. The start model seemed to have no finds at rackets (12, our models 31 to 38). At an equal share of seen balls (98 %) it had 157, and our models 29 and 7. Its low values only hid them, and a day went to the wrong cause. | Are the false finds of two models compared at an equal share of seen balls, and not only at a fixed limit? |
| 2027-01-02 | In the training of two ball models, the brightened background left a dark ring of 24 to 49 pixels around the real ball, in about one third of the samples. Nobody saw it for weeks. | Before each training: did you look at 20 samples by lot as the model gets them, next to the original? |
| 2027-01-02 | A blind reading sheet gave letters at moving places, but no clear answer for "a ball with no letter at it". The reader wrote "no ball" for a ball in play. | Does the answer list have a word for each real state, also "the ball is at no letter"? |
| 2027-01-02 | On a reading sheet, two balls moved (the ball in play and a ball between the players). The reader took the wrong one. | Can the reader tell the ball in play from other moving balls on the sheet? |
| 2027-01-02 | One moment with no time around it cannot show if a moving ball is in play or is a ball between points. A hidden known moment "not in play" was read as a ball. | Does the reader see enough time around the moment to judge "in play"? |
| 2027-01-02 | The reading budget used 4,600 tokens for each call. A call with one large sheet picture (1560 x 1500) cost about 15,500 tokens; the reading stopped after 5 of 9 sheets. | Did you measure the cost of one real call (with its picture) before the budget? |
| 2026-11-26 | A diagnosis read a file with a similar name, not the file that the chain opens. The next step was wrong too. | Which `open` call reads this file? |
| 2026-11-26 | "A serve event exists" was counted as "the serve is seen". The event was on a different ball flight. | Is it the correct event, or only an event? |
| 2026-12-25 | A test of the serve recognition also applied the fault rules. The user: "I expect no rules to be applied." | Is it a test of facts? Then are all rules off? |
| 2026-12-25 | A find on the first-serve fault counted as a find on the point. | Are different kinds of finds counted apart? |
| 2026-12-22 | A limit from the lab ("8 finds") did not hold in the app, because the lab check had no serve data on some rows. | Does the lab path do the same as the app path? |
| 2026-12-23 | The plan left out some variants, because of a prediction that they are bad. The user asked for the full grid. The prediction was wrong: a low frame rate did little harm. | Did you remove a variant because of a guess? |
| 2026-12-25 | The test run had 1 real serve, and the new search found 0. The report said only "the same as the last run", so nobody saw it. | Does the test run agree with the truth, and not only with an earlier run? |
| 2026-12-25 | The "full search" was the reference for all improvements. A review before the run found that it saw only 3 of 6 serves in the test windows: it had more pictures, but the same fixed limit. | Is the reference better than the app on the test run? |
| 2026-12-26 | The goal was "at least 12 more serves", but the baseline left only 10 to gain. No result could reach the goal. | Is the goal smaller than the number of cases that the baseline misses? |
| 2026-12-26 | "154 of 157 points found" added clips of the project and suggestions that the user must accept. The version with no such suggestions looked worse than it was: both had 148 clips. | Does the count mean the same for the user in each variant? Count clips and suggestions apart. |

## During the run

| Date | What went wrong | Check |
|---|---|---|
| 2026-12-10 | The plan was 25 min. The run was stopped after 1 h 54 min, because it was about 50 times slower than planned. It wrote no progress lines, so nobody saw it earlier. | Is there a progress line every 5 minutes, and an estimate from a timed part? |
| 2026-12-09 | A session crashed, and its run froze. The run held the lock of the PC for 49 minutes and did nothing. | Is the run detached? When was the newest line? |
| 2026-12-22 | The app restarted at 00:14 and stopped the queue of the night before any test had run. The queue started again at 01:09. | Did you look a few minutes after the start, and then every 10 to 30 minutes? |
| 2026-12-26 | Git Bash changed `cmd /c` to `cmd C:/`. An empty command window held the lock of the PC for 8 minutes and did nothing. | Is a real work process running, and is its first log line there? From Git Bash write `cmd //c`. |
| 2027-01-02 | Two blind readings by agents went over their token limit: 192k for a limit of 150k, then 70k for a hard stop of 35k. The cost was estimated by sheets, but an agent pays again for its whole context at each tool call (about 4,600 tokens a call). | Before a reading by agents, tell the manager the number of calls and sheets. The brief gives the number of calls as the limit, with "stop and report what you have". Run the first 5 sheets as a cost test, then the rest. |

## Time

| Date | What went wrong | Check |
|---|---|---|
| 2026-12-24 | A hardware decode was 10 times faster in a script, but 9 % faster in the app. The app read the pictures from the pipe in a slow way. A test of this one read found it, and the app then got 6 times faster. | Did you measure in the app path? Is the surprise explained? |
| 2026-12-22 | Other jobs ran during a time run, so the result could not be used. | Did only this job run? Is the load recorded? |
| 2026-12-25 | The user was told "up to 43 %" from one 10-minute piece. The gain was 5 to 14 %. | What share of the time does the changed part have, on more than one video? |

## Report

| Date | What went wrong | Check |
|---|---|---|
| 2026-12-25 | The report gave "about 14 %" as the expectation, and not the 43 % that the user was told. | Is the first number that the user got in the report? |
| 2026-12-25 | The report said that the user used the PC during the run. Nobody had checked it, and it was wrong. | Is each cause in the report measured? |
| 2026-12-25 | The time between the two arms was measured on finds of the search near point marks. 6 of 59 were no serve. The user: use only marked and verified data. | Did the user mark each case that you count? |
| 2026-11-26 | "Court corners moved 9.6 px" was about a point far outside the picture. The real corners moved 0.1 to 0.6 px. | Which point was measured, and is it in the picture? |
| 2027-01-02 | In one night, about 16 rules for the ball path were tried by count on one match, and most failed. The two best steps (wrong training labels, a dark ring in the training pictures) came from looking at pictures. The user: we replace the understanding of the causes with a large number of tests. | Which cause did you see, in which pictures, and what does the change do to it? |
| 2026-11-23 | Three correct improvements got "no gain" and stayed off, because the total did not move. | Is the total inside the noise? What is the result on the target cases? |
| 2026-12-21 | A report was too hard to read. The user: "Can't understand anything." | Does it use the 8 links and names that the user knows? |
