# RallyClip and BananaShot: how each one finds the points

2026-12-29. Reading only. No code was run, no model was downloaded, and nothing was measured.

**Marks:** [F] = a fact that I read in code, a manifest or a record. [H] = a claim of the RallyClip author, measured by him on his own videos. [G] = my guess.

**Versions:** RallyClip main branch, commit f8d505d0 (model v0.8.1, 2026-12-23). His removed documents: commit 85f4c005, the one before pull request 88. BananaShot: the released detection 2.1.0, code of master e20c0e71.

**Licence:** RallyClip is AGPL-3.0. This file describes methods in our own words. It contains no code of his.

---

# Part 1. How each one works

## 1.1 RallyClip, step by step

Idea in one line: **follow the bodies of the 2 players through the full video, and let one small model learn how a point looks in their movement.**

| # | Step | What goes in | What it does | What comes out | Why it exists |
|---|---|---|---|---|---|
| 1 | Find the court | 7 pictures of the video | A trained model draws 5 lines: 2 baselines, 2 doubles sidelines, the net | The place of the court and the net in the picture (one result for the full video) | To ignore people off the court, and to know which player is near or far |
| 2 | Look at the pictures | 5 pictures for each second, the full video | Takes the pictures at an equal step | About 18,000 pictures for each hour | Fast movements such as a serve need more than 1 picture each second |
| 3 | Find people and their joints | Each picture, two times: the full picture, and an enlarged window at the top centre | One small trained model gives each person and 17 body joints (wrist, elbow, knee and so on) | People with joints | The far player is small, so the second look enlarges that area |
| 4 | Choose the 2 players | People, court, net line | Rules. Near player: below the net line. Far player: above the net, on the court, nearest to the centre line in metres | One near and one far player in each picture | Spectators and players of other courts must go |
| 5 | Describe the movement | The joints of the 2 players | Calculates positions, speeds, accelerations and limb lengths | 290 numbers for each picture | The movement tells more than one still picture |
| 6 | Judge each moment | 20 s pieces of these numbers | A small trained model looks at the seconds before and after each moment (up to about 12 s to each side) | 3 curves: "in a point", "a point starts here", "a point ends here" | This is the detection |
| 7 | Make the clips | The 3 curves | Rules: a clip is a stretch where the first curve is over 0.5. The start and end curves then move its two edges. Clips under 3 s go | The list of points | To change curves into times |
| 8 | Correct and export | The list | The user moves, adds or deletes points | Video or a time list | |

Sources: models/rallyclip_v0.8.1/manifest.json; pull requests 68 and 70; src/preprocessing/netline_slots.py, src/features/v2.py, src/infer/heatmap_decode.py. [F]

He uses **no sound**. I found no sound input in his feature list or manifest. [F]

## 1.2 BananaShot 2.1.0, step by step

Idea in one line: **a quick look at the full video with picture and sound finds the points. Then a close look at the bodies finds the serves, and the serves correct and complete the list.**

| # | Step | What goes in | What it does | What comes out | Why it exists |
|---|---|---|---|---|---|
| 1 | Listen | The full sound | Rules find sharp hits. The sound level is measured in 64 pitch bands | Sound numbers for each second | Hits and the quiet between points tell a lot, and sound is cheap |
| 2 | Look quickly | 1 picture for each second | A large ready-made picture model (DINOv2) describes the full picture. It does not look for people | Picture numbers for each second, and how much the picture changed | To see "players in position" with only few pictures |
| 3 | Judge each second | Sound and picture numbers of the full match | A small trained model reads the full match forwards and backwards | 1 curve: "in a point" | This is the main detection |
| 4 | Make the clips | The curve | Rules: start and stop limits, join gaps under 3 s, remove clips under 3 s, remove clips with a still picture, move the end by -0.3 s | The list of clips | To change the curve into times |
| 5 | Read the serve of each clip | 3 pictures at the start of each clip. If the answer is not sure: 10 pictures each second in a 7 s window | Trained models find people and joints. Rules find the raised arm | The server (near or far) and the side (deuce or ad) | The app needs the server for the score and for step 6. In doubles this step also finds the court |
| 6 | Remove first-serve faults | The serves of neighbour clips | Rule: a clip of 10 s or less goes if the next clip starts within 15 s with a serve of the same player from the same side | A shorter list | A fault looks like a very short point |
| 7 | Search the gaps | 4 pictures each second between the clips. Gaps under 30 s go if the serve order shows that nothing is missing | Follows the 2 players, looks for a raised arm, then looks closer. Rules remove faults and doubtful finds | "Possible points" | To find points that step 3 missed |
| 8 | Review | Clips and possible points | The user confirms. A possible point never goes into the list alone | The final points | A wrong suggestion then costs one click, not a wrong score |

Sources: autodetect/rough: RoughAudio, RoughMel, RoughImage, RallyNet, RoughRows, RoughServeStage, RoughServeDense, RoughServe, RoughDeepSearch; autodetect: DeepFinds, WarningCandidates. [F]

A second kind of possible point comes from weak places of the curve of step 3 (a peak of 0.12 or more). [F]

## 1.3 Side by side

| Step | RallyClip | BananaShot 2.1.0 | |
|---|---|---|---|
| Sound | Not used | Used for the full match | **Only we** |
| Pictures of the full video | 5 each second | 1 each second | Different |
| What the main model sees | The joints of 2 players | The full picture and the sound. No players | **Different: the main difference** |
| Main model | Small, reads pieces of 20 s | Small, reads the full match | Similar in size, different in type |
| Start and end | Own curves for start and end | From the same curve as the point | **Only he** |
| Curve to clips | Limit, then a shift of the edges, minimum 3 s | Two limits, joining under 3 s, minimum 3 s | Similar |
| People and joints | For all pictures. This is the main cost | Only at the clip starts and in the gaps | Different use |
| Court | Always, one time for each video | Only in doubles | Different |
| Far player | Enlarged window, nearest to the centre line in metres | Enlarged parts of the picture, nearest to the middle of the picture | Similar search, different choice |
| First-serve fault | v0.8.1: the fault is a clip of its own | A rule removes it | **Opposite aim** |
| Server and side | Not found | Found | **Only we** |
| Second search for missed points | None | Search of the gaps | **Only we** |
| Doubles | Singles only (1 player for each half); "can perform OK" in his README | An own set of rules | **Only we** |

**The main difference in the idea.** He uses one strong signal (body movement) everywhere and trains one model to do all the work. We use two cheap signals (sound and the full picture) everywhere, and body movement only where it is necessary. So his chain is simpler. Ours gives more (server, side, faults, missed points), but it has more rules.

---

# Part 2. A closer look

## 2.1 How the parts are organized

| | RallyClip | BananaShot |
|---|---|---|
| Runs one time for each video | Court | Sound, the main model, the clip rules |
| Runs for each picture | People and joints (2 looks) at 5 pictures each second | The picture model at 1 picture each second |
| Runs only at some places | Nothing | People and joints: at the clip starts and in the gaps |
| Trained models | 3: court lines (57 MB), people with joints (YOLOv8 nano), the time model (about 150,000 weights [H]) | 4: DINOv2 (picture), the time model (3 copies of about 130,000 weights, mean of the 3), YOLOX-m (people), HRNet (joints) |
| Trained by the author on tennis | Court lines and time model | Only the time model |
| Rules | Choice of players, curve to clips | Clip rules, serve, side, faults, gap search |

Sources: manifest; blog 2026-07-27; pull request 70; RallyNet.kt, RoughPose.kt, RoughImage.kt. [F] except where marked.

## 2.2 Larger differences, step by step

**Pictures each second.** He uses 5. We tested 2 and 4 for our main model, and the number of points found did not change outside the noise (E500). His model reads movement between pictures, so 1 picture each second is not sufficient for him. For us it is.

**What the model reads.** His strongest input is the change of the joints between pictures. Without speeds and accelerations he loses 6.4 points of his F1, in 5 of 5 groups of videos (pull request 61). [H] We tested player numbers in our main model too, but only at 1 picture each second (E354, E411). The gain was inside the noise. So these two results do not disagree.

**The time model.**
- His: a convolution network with 5 levels. It can see 125 steps = 25 s, but it gets pieces of 20 s that overlap by 10 s. Loss: one yes/no loss for each of the 3 curves. The target of the start and end curves is a soft hill of 0.5 s around the marked time. (Blog 2026-09-14; v060_netline.yaml.)
- Ours: a recurrent network (GRU) in both directions over the full match, 1 step each second, one yes/no loss. In 50 % of the training windows the sound is hidden, so the model also works with bad sound (gap-program, 2026-12-23, "Sound stage 1").

**Court.** He needs the court for each video, because the choice of players depends on it. We took the court out of singles in 2.1.0. Reason: the court of our app was wrong but trusted on 3 of 13 camera views (court-check-2026-12-27.md).

**First-serve faults.** v0.8.1 marks each serve as its own segment. A fault and its second serve give two clips by design (models/README.md, manifest). We want one clip for each point, so his new model aims at another result than ours.

## 2.3 Training data

| | RallyClip v0.8.1 | BananaShot (model r4) |
|---|---|---|
| Matches for training | 39 videos: 33 of his own set, 6 from YouTube | 8 matches |
| Held out | 10 videos: 5 of his own set, 5 from YouTube | 2 full matches of the user (m1116, m1220). Both were used to choose the model or the search. Later also 1 new singles match, 3 doubles sets of one video, and 1 broadcast match (BC02, tested only with an older model) |
| Amount | 25.5 h and 2,571 segments in July (33 videos, holdout.yaml). The hours of v0.8.1 are not stated | About 1,000 marked points in 6 of the 8 matches |
| Meaning of a mark | Since December a fixed rule: start = serve contact - 2 s; end = last bounce + 0.5 s, or fault contact + 2 s | Video cuts of the user. Start about 1.3 s before the contact, end about 2.5 s after the last event (E505, medians) |
| Cleaning | 77 marked points with more than 20 s between two hits were flagged. All training windows that touch them were removed | Points with no winner are left out of the checks. Single errors were corrected when found |

Sources: manifests v0.8.0 and v0.8.1, holdout.yaml; gap-program rows of 2026-12-17 (BC01), 2026-12-21 and 2026-12-23. [F]

## 2.4 Speed

These numbers must not be compared as a race. The computers, the videos and the output are different.

- **RallyClip** [H]: a 15 min clip takes about 118 s on an Apple chip with its accelerators (pull request 75). That is about 8 min for each hour of video (my calculation). On a processor only, an old version needed 1,060 to 1,151 s for a 32 min video (docs/perf/JOURNAL.md). That version did not have the second look at the far side.
- **BananaShot** [F]: 19.1 min for a range of 58 min, 4K at 60 fps, RTX 3060, with server, side and gap search (gap-program 2026-12-27, "First run of the 2.1.0 scope"). With no graphics card: 28.3 min for a 10 min piece, before the rule that skips complete gaps (full-match-2026-12-27.md).

His speed on Windows, or with an NVIDIA card, is not in the documents.

## 2.5 What his tests show

**His score, "six-bin F1", in plain words.** Each found clip is compared with the marked point, and each pair goes into one of 6 boxes: good, decent, bad edges, poor overlap, false clip, missed point. Only "good" and "decent" count as right.
- "Good": the clip is at most 0.5 s too long and 0.2 s too short at each edge.
- "Decent", old limits: at most 1.5 s too long and 0.5 s too short at each edge.
- "Decent", new limits: start at most 2 s early or 0.5 s late; end at most 1 s early or 3 s late. Pull request 76 describes them, and the v0.8.0 cross-check uses them. That pull request is closed and not merged, and the public code still has the old limits. The same clips get 0.432 with the old limits and 0.520 with the new ones, so the limits alone change a lot.

So a clip that shows the full point but starts 3 s early counts as **wrong**. An F1 of 0.5 does not mean that half of the points are missing. In his check of v0.6, only 5.9 % of all cases were missed points and 12.3 % were false clips (pull request 70). Most errors were the edges.

| Change | His result | How sure |
|---|---|---|
| Net-line choice of the players + enlarged far window | F1 34.3 to 39.3, better in 5 of 5 groups (PR 61) | Good direction. The groups differ much: 0.27 to 0.57 (manifest v0.6.0) |
| Enlarged far window alone | Test 42.3 to 39.0, validation 40.3 to 46.6 (ablations.md) | No result. He calls differences under 3 points noise. 5 test videos |
| Without the far player | About neutral (PR 61); -1.2 (ablations.md) | Weak, but seen two times |
| Without speeds and accelerations | -6.4, worse in 5 of 5 groups (PR 61) | Good |
| Start and end curves added (July) | 42.2 against 37.1 on his own videos; 46.3 against 31.3 on old videos (DECISIONS, 07-20) | One training, 3 + 3 videos. He asks for more runs himself |
| Only start and end curves, no "in a point" curve | Worse (blog 2026-09-14) | He also writes "not settled" |
| Direct training on the time error; other learning rates; larger or smaller model | Neutral or worse (DECISIONS, 07-21) | One training each |
| Flagged marks removed + longer training + more videos | 0.389 to 0.432, better on 5 of 5 test videos, gain 0.027 to 0.071 (v0.8.0) | His best test: scored one time. Three changes together, so the part of the cleaning is not known |
| Joining clips under 5 s apart | +0.8 (v0.8.0) | Small. Taken out again in v0.8.1 |
| A mark for each serve + 6 YouTube matches (v0.8.1) | 0.312 to 0.535, better on 10 of 10 videos | Not a clean gain: the old model never learned these marks. With one mark for each point, the new model is **worse**: 0.336 against 0.427 (manifest) |

Two more facts:
- On his own kind of video the new model has 0.599, on YouTube videos 0.426 (manifest v0.8.1). So it loses much on other cameras.
- His court mask failed for all videos for a time, and nobody saw it (DECISIONS, 07-20).

**Can we compare his numbers with ours? No.**
- We count a point as found when a clip touches it. He counts it only when both edges are right.
- The videos and the meaning of the marks are different.
- He also has a softer number: at least 50 % overlap, mean 0.82 on 4 validation videos (v0.6.0; DECISIONS, 10-29). It is nearer to our way to count, but it is still on other videos.
- The only fair way: his app and our app on the same video, with one way to count.

---

# Part 3. Ideas for us, in order

There is no large gain ready to take. Four ideas are worth a cheap test. The best one was in our notes before.

### Idea 1. A small movement model that checks each possible serve
- **What:** today a rule looks at the height of the wrists. In its place, a small time model reads the joints and their speeds for some seconds around the raised arm. It answers "serve" or "no serve". His full product works with this one signal, and speeds are his strongest input.
- **Problem:** ball play between points that becomes a false suggestion.
- **Already tried?** Not in this form. Near it: player numbers at 1 picture each second in the main model (E354, E411: only m1116 had fewer false clips, 6 to 3 or 4); serve patterns from 3 pictures (E232: failed); sound and ball after the serve (E506: do not separate the finds that are left). The proposal is in research-serves-2026-12-27.md, "not decided".
- **Cheapest test:** saved joints at 10 pictures each second around the 170 marked serves (54.8 min, 4 matches). Leave one match out. Compare with the numbers of today on the same data: app search 143 serves and 13 false; two-arm rule 163 and 31; a loose one-arm rule 166 and 102 (gap-program, "T1 result"). The model gets the finds of the loose rule and must remove the false ones. No new video read. Work 2 to 4 days (the guess in our notes).
- **Risk:** few examples of "no serve", and only 4 matches. A first-serve fault is a real serve, so this model cannot remove it.

### Idea 2. Own curves for start and end, trained on marks with one fixed rule
- **What:** our main model gets 2 more outputs: "starts here" and "ends here". The marks for the training get one fixed rule (serve contact and last bounce) where we have exact labels.
- **Problem:** exact start and end, mostly the end. The user moved a start or an end in 16 of 112 points of the last singles match and cut 17 ends in one doubles set.
- **Already tried?** The two outputs: no record found. Near it: more pictures each second (E500, E503: no clear gain for the ends); a fixed shift of the end (E497, in the app); an end detector for the old ball chain (E60). **One part of his method failed for us:** the fault as "play" in the training (F2, 2026-12-23) gave more false clips, so do not repeat it. For the start, the time of the ball toss is already better than the curve (median error 0.19 s against 0.53 s, E503). The app does not use it for normal clips yet.
- **Cheapest test:** the saved inputs of the training matches. One training took 12 to 17 s on the graphics card (E475). Compare 4 versions: old or fixed marks, with or without the 2 outputs. Two trainings each. Measure only on the 101 points with exact labels (E505).
- **Risk:** our model has 1 step each second, so the gain can be small. The exact labels are only from singles. His own proof is one training.

### Idea 3. A search for wrong marks in our training data
- **What:** a script lists marks that look wrong: a long time with no hit inside, two serves inside one mark, or a clear serve with no mark. A person looks only at this list.
- **Problem:** points split or joined, and wrong numbers in our own tests.
- **Already tried?** Only in parts: points with no winner (2026-12-21), a wrong server in one tiebreak (2026-12-24), no gaps in the marks of m1021 (A193). I found no search over all matches.
- **Cheapest test:** saved hit times and serve reads, some minutes on the processor. If under 1 % of the marks are wrong, stop.
- **Risk:** low. The gain is probably small: we have about 1,000 points, he found 77 flagged marks in a larger set. Do not remove real long points.

### Idea 4. The joints of both players in one model run
- **What:** he sends the 2 looks of one picture together to the model. His full run became about 20 % faster with the same clips (pull request 75). [H]
- **Problem:** slow computers.
- **Already tried?** No. It is step 4 in deep-search-pipeline-design.md. The same file calculates that our gap search waits mostly for the video read. So on a graphics card the gain is probably small.
- **Cheapest test:** the time of 1 and 2 people in one run, on the processor and on the graphics card, and the difference of the outputs. About one hour.
- **Risk:** on a processor two in one run can give no gain. His 20 % is for Apple chips. Small changes of the output can change a find, and the user wants the same quality on each computer.

## Not worth a test now

- **His court model for the far player.** The quick check of today (court-net-check-2026-12-29.md): alone it is right on 2 of 11 pictures where our court is wrong. As the start of our own fine search it is right on 4 of 11 (the clay court) and on all 55 good ones. Our own rule "nearest to the court" exists already. It waits for a court that we can trust.
- **A mark for each serve.** Tested here as F2 and rejected. His own model also became worse for "one clip for each point".
- **Joining at 5 s.** Our joining limit of 3 s was already chosen on our data (E475).
- **5 pictures each second for the main model.** E500: no gain.
- **A smaller people model.** He uses a nano model. We tested a smaller input: small time gain, but far servers were lost at the smallest size (gap-program 2026-12-15).
- **Doubles.** He has nothing for doubles.

## A lesson for our tests

His result falls from 0.599 to 0.426 on videos of other people. Our main held-out matches are from the user's own videos. The one held-out broadcast match (BC02) shows the same effect: an older model found 121 of 122 points, but 37 of 158 clips were false (gap-program 2026-12-18). So we need more held-out matches from other cameras before we can say how good the detection is for a new user.

---

# Part 4. What we do better (only with evidence)

- **Server and serve side.** 138 of 140 sure reads right in 3 doubles sets; 112 of 112 sides right in the last singles match. RallyClip does not give them.
- **A second search for missed points.** m1220: 148 of 157 points as clips, 157 of 157 with the possible points (full-match-2026-12-27.md, one commit state before the final scope of 2.1.0). He has no such step.
- **Doubles.** 148 points in 3 sets: 145 as clips, 2 as possible points, 1 removed as a fault (that rule is corrected). 9 of 154 clips were not points. One video and one camera place.
- **Bad sound or no sound.** Our model was tested with added noise and with no sound. It needs no court in singles.
- **Windows.** Our detection is in the app with graphics cards of different makers (run on NVIDIA and Intel), and it falls back to the processor. His packaged app is only for Apple chips; Windows and Linux need a manual setup (his README).

Not proven: that we find more points than he does. No video was run through both.

# What I could not find out

- How his model works on our videos.
- The hours and the types of video in his v0.8.1 data, and how many doubles matches are in it.
- Which "decent" limits the 0.535 of v0.8.1 uses. The manifest does not say it.
- His speed on Windows, and on a processor with the present version.
- How much of the gain of v0.8.1 comes from the marks and how much from the 6 new videos.
- Pull request 77 and the training scripts outside the repository were not read.

---

# Part 5. What this comparison leads to (manager, 2026-12-29; a list, nothing is started)

This order replaces the order of Part 3. Reason: a look at the present losses. The full runs of 27 December give 13 false
suggestions in 3 matches (Yana 6, Igor 6, Edvard 1), and at least 2 of them are probably real first-serve faults. All points of
these 3 matches are found. So on our own videos there is little left to gain, and the largest unknown is other cameras.

| # | Experiment | Hypothesis | Limit | Data and cost | Value |
|---|---|---|---|---|---|
| 1 | Matches of other people | The app finds 95 % or more of the points on videos of other cameras | Under 95 % = false | 3 to 5 singles matches, 20 to 30 min of each, marked by hand before the detection runs. No such videos yet. About 1/3 of the video length for the run (19.1 min for 58 min) | Shows if new users get the quality that we see |
| 2 | Exact ends | A model that ignores the seconds next to a mark, or has own start and end outputs, moves the clip end from 2.9 s to 1.5 s after the last event | More than 7 of 984 points lost, or more than 3 more cuts on the 101 exact points = harmful | Saved inputs. The first half has a ready plan: ws/s3/margins/README.md. One training takes 12 to 17 s | Less trimming in the review |
| 3 | Serve check model | A small movement model on the finds of the loose arm rule (166 serves, 102 false) keeps 155 or more of the 170 marked serves with 13 or fewer false finds. The app search: 143 and 13 | Under 150 serves, or more than 13 false = false | Saved joints at 10 pictures/s (ws/s5/a_pics). Leave one match out | More serves seen for the same false finds; a safety net for matches where the main model misses points |
| 4 | Both apps on the same video | RallyClip finds at least 2 points that our clips miss | 0 or 1 = false | One 30 min piece with known misses (Yana). Needs a download of RallyClip and its models: the user's yes. Run it apart, use no code | Shows if full-match movement is worth a build |
| 5 | Wrong marks in our training data | At least 1 % of about 1,000 marks are wrong | Under 1 % = stop | Saved hits and serve reads | Cleaner training and checks |
| 6 | Both players in one model run | 10 % or more less time for the joints on a processor, with the same serve reads | Under 10 % = stop | A time test; needs the PC free | Slow computers |

**Not experiments (working rules):**
- New training marks follow one rule: from the serve contact to the last bounce. The margin for the video is added later.
- Each result has two lines: our own cameras, and other cameras.
- New matches of other people stay closed: no training on them and no choice of values with them.
- Each step of a run reports how often it gave no result. His court mask failed for all videos, and nobody saw it. Our court had
  a similar fault on 3 of 13 camera views.

**Later, when the court comes back to singles:** his court model as the start of our court search (court-net-check-2026-12-29.md).

**Correction to Part 2 and the lesson in Part 3:** the 37 false clips of 158 on the broadcast match BC02 are from the model r2.
The next model r3 had 30 false clips, also with 121 of 122 points. r3 and the present r4 learned from another match of the same stream (BC01), so
BC02 is no clean test of a new camera any more. r4 was not measured on BC02; its saved inputs exist.
