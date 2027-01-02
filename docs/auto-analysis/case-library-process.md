# The case library process

Status: version 3, 2027-01-02. Version 2 had an independent review. Version 3: the regression runs on the library (the user). The user gave the process (section 1). The manager added the rules in section 2 that
close the gaps. This file is for layer 1a (the raw ball detection). The later layers use the same process (section 7).

## 1. The idea of the user (2027-01-02)

> "The library should be the most valuable part. And we should not work with videos directly during the improvement."

For each new video:

1. Run the Advanced detection in the app.
2. A worker looks for the parts that are difficult for the ball detector.
3. The worker analyses the parts where the detector of today is weak, finds out why, and brings some of them into the
   library as cases.
4. We work on these cases: understand the weak part of the detector, then improve it.
5. We test on these cases. If it works, we do the regression.
6. We bring the change into the app.

The regression runs on the library too (the user, 2027-01-02):

> "No, the regression should run on the library. The library should have enough data to validate the change. Only the
> acceptance tests can run on the original match, and it's rarely, not every day."

From time to time we review the library. A case that is wrong or not useful any more becomes a candidate for a change or
for removal.

The process agrees with the two rules of 2026-12-10 ([test-library.md](test-library.md), section 0): the case goes into the
library before the fix, and each new match gives its useful cases.

## 2. What we added, and why

| Gap | Rule |
|---|---|
| The detector does not know what it missed. If we look only where it has doubts, we never see its silent faults. | The worker looks at the doubtful places **and** at a fixed number of random moments of play. |
| If we improve on a case and test on the same case, a pass can be learned by heart. | A new video is first an **exam** for the detector of today, and only then a source of cases. Some cases are check cases: nobody works on them. |
| A library of failures alone does not show what we break. | Each video also gives a few cases that work today, of conditions that we have too seldom. |
| A model that was trained on a case does not prove anything on it. | Pictures of the library never go into a training. The page marks a case when its match was in the training. |
| Difficult cases alone do not show what happens in ordinary play. | The library has two parts: **difficult cases** and **ordinary play** (random moments). The regression runs on both. |
| A better result on pictures is not yet a better result in the app. | The **acceptance test** on a complete match, seldom, and only when the user asks for it or agrees. |
| The library is on one disk only. | It needs a second copy (open, section 8). |

## 3. The steps for one video

Every step has an output. The next step starts only with this output.

### Step 1. Detect
The user runs the Advanced detection in the app. **Output:** the work folder of the run, with all finds of the model.
Note the version of the detector.

### Step 2. Exam
Before anybody opens the difficult parts, `exam_draw.py` draws the moments with a written seed: **75 inside the points** of the
app (each point 1 s longer at both ends) and **10 outside them**, each at an equal chance in time. The outside moments count,
because a point that the app missed must be possible to draw. **The user** sets the true place of the ball on the **click page**
(`ball_click.py`: a loop of 1.2 s, then the 4K still picture; no find, no letter, no model name). An agent as a blind reader
failed on 2 January 2027 (the doubles reading: 2 of 5 right in the hidden test, and about 15,500 tokens for each sheet), so the
click page takes its place. Then `exam_score.py` compares. **Output:** two lines in the exam table, because the two parts have other
chances and are never added:
- **in the points (the main number):** ball seen in x of y, ball hidden or not visible to a person (this is no miss), no ball
  in the picture, finds with no ball by kind, tags;
- **outside the points:** the same, and each ball in play there is play that the app missed.

**Why 75 (calculated, S2, 2 Jan 2027):** the exam is also the source of the misses for step 4, because the search of step 3
does not find misses (see there). About 1 of 5 to 1 of 8 moments in the points is a miss (the Oksana test with e38: 12 of 40,
more). One third of the plays become check plays, so only 2 of 3 moments can give work cases. 6 misses as an average need 45
to 72 moments; 6 misses with a chance of 9 of 10 need about 70 to 110. So 75, and 35 more if the first 75 give fewer than 6.
Cost for the user: one click (or one state key) for each moment, and 5 moments two times (to measure how exact the clicks are):
about 90 clicks, estimated 15 to 25 minutes (not measured yet; the doubles page gives the first time). No reading tokens.

75 moments show only a large difference in the exam line, so we read the table over several videos, and not one line alone.
Test (2 Jan 2027): on 40 Oksana moments with known answers the scripts give the known line. `exam_library.py` puts the
moments into the library (tested on 2 moments).

**These moments go into the library as ordinary play**, with their pictures, true places and tags. So each new video makes the
regression stronger.

These moments also give the tags of real play. So we learn which conditions are frequent, and not only which are difficult.

### Step 3. Search
The worker lists the places where the detector is probably weak:
- the ball track has a hole inside a point, or a jump;
- a hit or a bounce has no find near it;
- a second look (2 times the size with the real detail, or another model) finds a ball that the detector does not find;
- the find has a value near the limit;
- a find is far from the flight of the ball (probably not a ball);
- the user commented on the place in the review.

**Test result (2 Jan 2027, Oksana 30 places and Vlad 30 places, `weak_search.py`):** the search finds **lookalikes** (a lone
find with no ball: 9 of 9 and 9 of 15), but **not misses** (3 of 11 and 2 of 15; limit 3 of 30 not met). So it stays only for
lookalikes, outside the check plays; the misses come from the random moments of step 2.

This search cannot find each fault. It does not see a find on the racket close beside the ball that counts as seen, a hole that the
track filled by calculation, the right ball in the wrong picture, or a place that is always 2 to 4 px off. So the exam and the cases
that work today stay necessary, and the worker looks at these finds on a zoom too.

**Output:** a list with time and reason, sorted by kind. A place on the list is a suspicion and not a fault.

### Step 4. Analyse and select
The worker looks at the pictures, sets the true place, and runs the reason tests (`ball_cases.py`): proven, likely or not
known. Then the worker selects, for each video:
- up to 8 weak cases. A kind that is new or rare in the library comes first. Two cases that show the same thing are one case;
- up to 2 cases that work today, for a condition that has fewer than 3 cases;
- 1 case of a find with no ball, if there is a new kind.

Zero new cases is a good result: the library knows this video already.

**Output:** the cases in the format of `D:\bananashot-lab\cases\ball\FORMAT.md`, and one page with the new cases for the
user.

### Step 5. Check the cases
A second worker measures the places and the tags without seeing the values of the first one. A place that is wrong is corrected
before any model runs. The second worker also looks at each find with no ball, because it can be a real ball that lies on the court.
Then the second worker draws the **check cases** by lot: about one third of each kind. Cases of the same play stay
together. Cases from a match that was in a training are never check cases. A new case goes to the split first, and the models run
on it only after the split; the worker who improves sees no results of the check cases.
**The unit of the split is the rally** (rule of 2 Jan 2027): cases and moments of one video that are 10 s or less apart, in a
chain, found by time and never by the name of a case or a play. `split_guard.py` checks all difficult and ordinary cases together
and ends with an error when a rally has cases on both sides; each lot runs it. A case that shares a rally with a work case is a
work case. Until the library has 30 check plays, half of the new difficult plays (not one third) go to the check side. Ordinary
check plays count in the regression, but apart from the difficult ones. The second worker keeps the list, and the page hides the results
of the check cases from the people who do the improvement. **Output:** the new version number of the
library.

### Step 6. Understand
We work on a **kind** of weakness and not on one case. Write the cause, how we know it, and what would prove it wrong.
Use the saved pictures of the library and not the video. **Output:** a written cause and one proposed change. If the cause is not known,
the next step is a test that can find it, and not a change.

### Step 7. Improve
One change at a time. Write the expected result before the run. A change must be right in general: no rule for one case, one
court or one camera.

If a training needs new pictures, a worker takes them from videos in a separate step, and never from the pictures of a case or
from the same seconds of play. They belong to the training data and not to the library.

### Step 8. Test, in this order
1. **The cases of this kind.** Look at the pictures first, then count.
2. **All work cases.** List each case that got better and each case that got worse. Each worse case needs a reason in
   words. Count the finds with no ball in all pictures with the same weight as the misses: most cases are misses, so a
   change that only marks more places looks good here and is not.
3. **The check cases**, one time for each candidate. If the work cases get better and the check cases do not, we learned the
   cases by heart. A kind is decided only with 10 or more check pictures. We count each look. After 5 candidates we draw new check
   cases.
   **The unit of the check is the play** (rule of 2 Jan 2027, for all next looks), because the pictures of one play are not
   independent (candidate 2 gained 3 balls, all in one play). Cases of one play count as one.
   - gained play: the candidate sees 1 or more balls that the base does not see;
   - lost play: the candidate loses 1 or more balls that the base sees;
   - fault play: 1 or more new finds with no ball, or a new echo (the ball of another picture of the group);
   - pass: fault plays + lost plays are not more than gained plays, and 0 plays with a picture with no ball called a ball.
     A play can count on more than one side. The pictures are a second line (the size for the user), never the decision.
   Compare the candidate with the base model on the same check cases only. Never compare the share seen on the check side with
   the share on the work side: the lot can give sides of another difficulty (the Vlad ordinary check plays: 95 % seen by K1,
   the work plays 90 %, by chance).
   The 9 check plays of today are a guard against gross faults only, and never prove a gain. The number we want (calculated,
   S2): **30 check plays** soon, so that a candidate with new faults in 1 of 10 plays fails with a chance of about 96 %; and
   about **250 check plays** to prove a gain (sign test, 5 %, power 80 %, when 1 of 5 plays changes and 2 of 3 changes are
   gains). A third of the plays are check plays, so the library needs about 90 and about 750 plays for this.
4. **The regression: the complete library**, with the difficult cases and all ordinary play. We count the balls that are seen,
   the finds with no ball, and the time. Before the run we write how many pictures the decision needs. If the library has too
   few pictures of a kind, the answer is "the library cannot decide this yet", and we add cases. We do not go to a complete match for it.

**Not a part of the daily work: the acceptance test.** It runs the real code of the app on a complete match, from the video to the
winners. It is seldom: before a release, or after several changes together, and the user says when. A fault that it finds becomes
a case of the library first.

A short technical check of the app code stays with each change (the app starts, the result is the same with the change
switched off). It says nothing about the quality.

A change that is right by the facts can stay with a slightly worse number (rule of the user, 2027-01-02). Then
the record says which fact, and which cases got worse.

### Step 9. Into the app
The user decides, with the pictures of the cases before and after. Then the change goes into the app, one worker runs the real path
of the app on one match, and the user can pull it. **Output:** a new detector version. The next video is its exam.

## 4. Who may use what

| Material | Work on it | Measure on it | Train on it |
|---|---|---|---|
| Work cases | yes | yes | no |
| Check cases | no | one time for each candidate | no |
| Training pictures (separate) | yes | no | yes |
| Ordinary play in the library | no | yes, in the regression | no |
| Complete matches | no | acceptance test only, seldom | only if they are in the training list, and never the seconds of the library |
| Matches of other people | no | yes, with their written permission | no |

The video itself is opened in the steps 1 to 4, for training pictures in step 7, and for the seldom acceptance test. In all other work
we use the library. No video and no case goes into the public repository. Each case keeps its 4K pictures and the exact input of the model, so it stays complete when the video is
deleted.

## 5. The review of the library

**When:** after each 5 new videos, or when the user asks. A case is also reviewed at once when somebody doubts its truth.

| Sign | Proposal |
|---|---|
| The true place or a tag is wrong | correct it; old results of this case are not valid any more |
| Two cases show the same thing | keep the clearer one |
| All versions see it for a long time | keep it as a guard; run it only with the complete library |
| A person cannot see the ball either | mark it "not possible"; it does not count as a miss |
| A condition that we do not support | propose the removal |
| A check case that somebody worked on | make it a work case, and choose a new check case |

The worker makes a list with pictures and reasons. **The user decides about each removal.** A removed case goes to an
archive folder and is not deleted. Results are compared only with the same library version.

## 6. What we keep for each video

One line in a table: date, video, detector version, exam result, number of suspicious places, new cases by kind, the causes that
we understood, the changes that came from it. After some videos it shows two things: whether the exam results get better, and
whether new videos still show new kinds of weakness.

**The limits:** about 11 new cases for each video, about 90 MB for each case, and 50,000 tokens of reading for the cases (an
estimate). The exam costs no tokens: the user clicks it (about 15 to 25 minutes). First 5 sheets as a test of the cost. If the work needs more, the worker stops and asks.

## 7. The other layers

The process is the same. Only the case, the truth and the test change.

| Layer | A case is | The truth is | The input of the test |
|---|---|---|---|
| 1a raw ball detection | a few pictures | the place of the ball | the pictures |
| 1b final ball track | a short piece of play | the place in each picture | the finds of 1a, and perfect finds |
| 2 hits and bounces | one event | time, kind and player | the track of 1b, and a perfect track |
| 3 flight on the court | one flight | the bounce place and the height | the events of 2, and perfect events |
| 4 the point | one point | the winner and the reason | all of the above |

With perfect input we see the fault of the layer itself. With the real input we see what the user gets. We start a layer only
when the user is happy with the layer below it.

## 8. What we have on 2027-01-02, and what is missing

| Part | State |
|---|---|
| Format, page, model run, reason tests, second check | ready, in first use |
| 50 cases | ready; the user has not reviewed them yet |
| Exam of a new video (step 2) | built: `exam_draw.py`, `exam_score.py` (tested on 40 known Oksana moments), `exam_library.py`. Reader: the user on the click page (`ball_click.py`); an agent reader failed on 2 Jan. Missing: the link from the draw to the click page and back (a list for the page, the answers as the table of `exam_score.py`). The first exam is the next video that the user films |
| Search for weak places (step 3) | `weak_search.py`: good for lookalikes, not for misses (tested on Oksana and Vlad) |
| Work cases and check cases | split by lot before any change: 39 work cases, 11 check cases. Enough check pictures (10 or more) only for pale wall (24), small and far (12, all from the Vlad hall) and no tag (10). Too few for racket, body, net mesh, shadow, blur, dull colour, white line, second ball, clutter, trees or sky, and "ball in the player's shadow near green clothes" (the ball is dark green beside a green shirt or racket; both models lose it, 2 Jan body study): the next videos fill these kinds first |
| Training rule | the library has cases from 3 matches that were in a training (Vika, Iliya, Edvard); the page marks them. Their pictures must go out of the next training |
| Ordinary play in the library | not built. Moments with a known ball place exist: 462 of Oksana, the hand labels of Vlad (11 windows), a part of Igor. Calculated (S2, 80 % power, the versions differ in 10 % of the moments): 700 moments show a gain of 3 points, 1,500 a gain of 2 points; a gain of 1 point needs about 6,000 and stays "not decided". Moments at least 0.5 s apart. Goal: 5 matches or more with different light, court and camera, none over a quarter of the moments. Moments that were chosen from the finds of a model are not ordinary play (so the 36 sure places of Igor stay out). New videos are needed |
| Acceptance test on a complete match | the tools exist (`ball-fast-loop.md`); it runs only on the word of the user |
| Table of section 6, library version number, archive folder | not built |
| Second copy of the library | none. It is about 4.4 GB on drive D: and cannot go into the public repository. The user decides where it goes |
