---
name: experiment
description: Plan, run, observe, check and report an experiment in the BananaShot project, in the user's 8-link format (hypothesis, expected result, impact, what was run, actual result, interpretation, new knowledge, action points). Use it for every experiment, benchmark, measurement, comparison, training run or speed test of the detection lab, the app or ffmpeg, and also when the user does not say "experiment" - for example "let's check if 2 fps is better", "which one is faster", "measure the time difference", "how good is the current algo", "what can we run tonight", "did that change help", "how is the run going", "give me the results". Use it too when you write a brief for a stream that runs an experiment, or review its report. Not for UI prototypes and mockups, unit tests, or a bug with a known cause.
---

# Experiment

We build the software on facts. If a fact is not reliable, each decision that
uses it is not reliable, and the software is not reliable too. So an experiment
has two products: a result, and the knowledge of how much we can trust it.

An experiment is a chain of 8 links. If one link fails, the whole chain is
compromised. The user found most of the past faults, not the lab. This skill
puts the checks before the report.

Write all text in Simplified Technical English (`AGENTS.md`).

Read these files when you need them:

- `references/detection-lab.md`: the data, the truth, the tools and the
  priorities of the detection lab. Read it before you plan or run a detection
  experiment.
- `references/past-faults.md`: real faults of past experiments, and the check
  that finds each one. Read it at gate 2 and gate 3.

## The 8 links

| Link | Content |
|---|---|
| 1. Hypothesis | One falsifiable statement, or the goal of an exploration. |
| 2. Expected result | Our prediction and its reason, the limit between "yes" and "no", and the noise. |
| 3. Impact | The value: what the answer can change for the user, and how much. |
| 4. What was run | Method, input files, truth and its count, match rule, code commit, cost. |
| 5. Actual result | The measured numbers, in the same form as link 2. No explanation. |
| 6. Interpretation | What the numbers mean against link 2 and the noise. Why there is a gap. |
| 7. New knowledge | What we know now and did not know before, also outside the goal. |
| 8. Action points | What we apply, change, stop or test next, and who does it. |

The steps: goal and value (1), design (2), check (3), run and observe (4),
analyze (5), judge the reliability (6), decide (7), report (8).

## Step 1: The goal and its value

Write links 1 to 3 before the run. Text that you write after the result has no
value.

**Hypothesis.** One statement that the run can prove false. Do a check: write
the result that would make it false. If you cannot name one, it is not a
hypothesis yet.

- Bad: "More pictures improve the serve search."
- Good: "With 2 pictures per second in place of 1, the search sees at least 4
  more of the 170 labeled serves." It is false if the gain is 3 or less.

Say if it is about facts (what the detection sees) or about rules (what it does
with the facts).

**Expected result.** This is our present understanding, written as a number or a
range, so that we can compare it with the outcome.

- Give the reason for the prediction. A wrong prediction then shows which part
  of our understanding is wrong.
- Give the limit for "yes" and the noise, for example the spread of two equal
  runs. A change inside the noise is no change. If the noise is not known, run
  the baseline two times in the first part. Say if the noise is for one video or
  for the total.
- Say if the prediction is measured, calculated or a guess. Before you tell the
  user a number, measure the share of the part that you change: a part that
  takes 15 % of the time cannot save 43 %.
- Write the first number that the user gets into the record. The report must
  show it, also when a later estimate replaces it.

**Impact.** Ask what we do with each possible outcome. If each outcome gives the
same action, the value is low. Before you test an improvement, split the present
losses by cause from the saved data: the part that the change can repair is the
largest possible gain.

Then compare the value with the cost:

- High value for the cost: run it first.
- Unknown value: permitted, but it does not go before a known one. Put it in a
  list for a time when the PC is free.
- No action from any outcome: do not run it, also when the PC is free.
- If two values are hard to compare, use the priorities of the user in
  `references/detection-lab.md` (recall first).

**Is a run necessary?** Do the cheapest thing that answers the question. Look at
the journal, the saved results and the code first. Look also for a plan that is
ready and did not run: use it, do the checks of this skill on it, and correct
its gaps. If the truth data cannot answer the question, say so, and do not
report numbers that it cannot support.

## Step 2: The design

### Select the kind

| Kind | Question | Scope | What it can prove |
|---|---|---|---|
| Quick check | Is the idea alive? | Minutes. A few cases, short pieces or saved files. Most of them bad today, some good | A clear "no", or a reason to continue. It does not change the app |
| Full verification | Is it true in general, in the app? | Hours. Data that the idea did not use before, two or more different videos, the real code path of the app | A decision about the app |
| Exploration | What happens when we change these variables? | One or more variables over a range. No strong theory | Findings and new hypotheses. A finding is not proven until a new test on other data |

Start with a quick check when it can stop a bad idea. Go directly to a full
verification only when the quick check would cost about the same. Between the
two, add variants, borders and parameters if the quick check justifies it.

For an exploration, the goal is a question ("how do size, frame rate and bitrate
change the found points?"). Write the predictions anyway. Change the variables
in a regular grid, so that the effect of each one can be separated. Run the
corners first: a surprise then shows early. In place of a "yes" limit, write the
size of an effect that is interesting for us. Include a run with no change of
the variables.

### Make it sufficient, and no larger

- **Sufficient:** the data has enough cases to show the expected effect above the
  noise. If you expect 4 more finds and the noise is 3, use more cases.
- **Optimal:** for each variant, video and number, say which part of the
  hypothesis it tests. Remove what tests nothing. Run the part that answers the
  question first, so that a clear answer can stop the rest.
- **Clean:** change only the item under test. In a test of facts, turn all rules
  off. Keep other questions for other experiments.

If the user proposes the design, keep it. If you want to remove or change a
part, say it and give the reason before the run. A prediction is not a reason to
remove a variant: the run is there to test the prediction.

### Reference points

- The app exactly as it is today.
- The best result that the method can reach (slow, not optimized), when the
  question is "how good is it" or "how much more can we get". Each improvement
  then has a value: the part of the distance that it closes.
- A cheap rival: a simpler or faster change that can give the same effect. An
  expensive change must win against it too.

Choose numbers that show the effect on the target cases, not only the total.
Include the cost as time for each hour of video. For a spread, give the median
and the 10th and 90th percentiles, not only the mean.

If a known speed-up gives exactly equal results, consider it before a long run.
Compare its building and checking time with the time that it saves.

### Plan the observation

Plan it together with the run. A run that shows nothing until its end can waste
a full night.

- The run writes a progress line at least every 5 minutes: parts done, parts in
  total, time.
- The run is split into parts. It saves the result of each part at once, and it
  can continue after a stop.
- The first part has a known answer (for example, the app of today on a known
  piece). If this answer is wrong, stop.
- Time a small part (1 to 2 minutes) first, and calculate the estimate from it.
- Write the stop rules: which partial result shows that the run is not valid,
  and which one gives a clear answer early. The script applies the rules itself:
  it stops at an invalid part, an error, or a part that takes 2 times too long.
  Your own check is the second protection.

### More than one experiment

For a night or a list of ideas, make one queue:

- Work that needs no run (saved data, a lost report) goes before the queue.
- Then the highest value for the cost first. A quick check goes before the full
  verification that it can stop.
- Give a time table with a reserve for delays, and say what runs if an earlier
  part says "no".
- One go can cover a run that depends on an earlier result, if the limit is
  written before. The user does not have to be awake.
- Give links 1 to 4 for the experiments that you want to run. For an idea that
  you reject or postpone, one line with the reason and the next step is
  sufficient.

## Step 3: Check before the run

Write the answer to each check in the record. Correct a failed check first.

Gate 1, the plan:

- [ ] The hypothesis is falsifiable, or the goal of the exploration is one clear
      question.
- [ ] The prediction, its reason, the limit and the noise are written.
- [ ] The value justifies the cost, against the other experiments that wait.
- [ ] The design is sufficient, optimal and clean.

Gate 2, the setup:

- [ ] The method answers the hypothesis, and not a different question. Imagine
      the result "yes": what else can cause it? The control must exclude that.
- [ ] The inputs are the files that the code really opens. Find the `open` call;
      do not trust a similar name. Write the paths.
- [ ] The truth has labels for each thing that you count. Look at the existing
      labels first, before you say that data is missing or make new labels.
- [ ] The truth is complete: the count agrees with the source project.
- [ ] The match rule is written: when is a find correct, and can one find count
      two times?
- [ ] "The app of today" is the app as it is, with no lab change.
- [ ] No truth leaks into the training or into the test input.
- [ ] The control exists: a baseline, the same seeds, or held-out data. Cases
      that were used to make a rule or an estimate do not prove it.
- [ ] The code comes from one commit, and no edit can change it during the run.
- [ ] A small smoke run gives sane numbers, and its progress lines are visible.

A change of the plan is permitted before the first result. Write the change and
the reason in the record. After the first result, a change of the limit or of
the match rule makes a new experiment.

**Get the go for a long run.** It is the user's working PC. For more than 5
minutes of heavy work, or a run that measures time, get the go first, unless the
user gave it already. Give links 1 to 4, the time of each part, what the user
cannot do on the PC during that time, and how the run stops. Then ask one
question, one time. Do not repeat it in each later message. The go covers a new
start after a fault only if the total stays inside the time that the user
accepted. If not, ask again.

## Step 4: Run and observe

Start a long run detached and hidden. When you start it, also set your next
check (a scheduled wake-up or a monitor). With no planned check, nobody looks.

**The first check is after 2 to 5 minutes**, because most faults of a script
show at the start. **Then check every 10 to 30 minutes** until the end, also at
night. Use the shorter time for a new script, and the longer time for a run that
was stable before. For each check, answer 4 questions:

| Question | Look at | If not |
|---|---|---|
| Does it live? | The time of the newest progress line, the process, the lock and the queue | No new line for 2 times the normal distance: find the cause now |
| Is it on time? | Parts done against the plan. Calculate the new end time | 2 times over the estimate: find the cause. No end in sight within 30 minutes: stop it and free the lock |
| Is it correct? | Errors in the log. Partial results: not empty, possible values, the known part has the known answer | Stop it. A run on a wrong setup only wastes time |
| Is it still necessary? | The stop rules of the plan | Stop it, and say which rule applied |

- A check is light work: read the log and the partial results. During a run that
  measures time, only read; calculate nothing large.
- Write one line for each check in the record: time, parts done, new end time,
  state. These lines also prove later that the run was correct.
- Tell the user about a problem, a surprise, a much later end, or the end of a
  part that they wait for. Do not send a message for each good check.
- Partial numbers are preliminary. Use them to find faults, not to change the
  limit or to stop early because the result looks good. Only a stop rule of the
  plan can stop a valid run early.
- For a hung run, first save what shows the cause (the log, the state of the
  process), in a few minutes. Then stop it and free the lock.
- After a stop or a crash, find the cause before you start again. If you change
  the code, repeat the known part and one finished part. The other finished parts
  stay valid only if both give the same result as before.
- If a check was late or a stop rule was missed, say it to the user.
- Stop only the runs that you started. When the user says that they take the PC, stop yours.

**Runs that measure time:**

- Nothing else uses the CPU or the GPU: no compile, no test, no script.
- Record the load of the PC during the run. Do not guess what the user did.
- Run old and new in turn, close in time, two times or more.
- Do not compare a first run (cold file cache) with a later run.
- The time of a short piece is not the time of a full match.
- Check first that the results are the same. A faster method with different
  results is a different experiment.

## Step 5: Analyze the result

1. **Compare with the prediction.** Mark each prediction: right, wrong, or not
   clear. Say if the hypothesis is false, not false, or not decided. Compare also
   with earlier results in the journal: do they agree?
2. **Explain the gap.** A result far from the prediction, in either direction, is
   the most useful output: our understanding was wrong somewhere. Find which
   reason of the prediction failed. Use the smallest test that separates the
   possible causes. If you do not know, write "cause not known" and name the test
   that can find it. Do not present a possible cause as a fact, and do not call
   the gap noise without the measured spread.
3. **Say what it means.** Remove each claim that the numbers do not show. Is the
   result right for the right reason? A correct winner from a wrong event is
   luck, and it does not hold in the next match.
4. **Look for combined effects**, if more than one variable changed. Two variables
   together can do more than each one alone. Check also that a variable means the
   same at each level: a blur of 2 px is stronger in a small picture.
5. **Look at the other data.** Do a short look (about 10 minutes) at the data that
   the run made and that the goal did not need: the cases that failed in all
   variants, the largest differences, the times of each step, one unusual group.
   Write what is useful for our work as a **side finding**. It is an observation,
   not a proof: if you look at many numbers, some look special by accident.

## Step 6: Judge the reliability (gate 3)

Do this before the report, for the run and for each fact.

- [ ] The run was the planned one: the same inputs, code, match rule and limit.
- [ ] The observation lines show no stop, no error and no other load that can
      change the result.
- [ ] Recount one sample by hand from the raw output.
- [ ] Each number comes from the inputs and the truth in the plan.
- [ ] Look at the frames of a false find before you call it false, if the count
      changes a decision.
- [ ] The method did test the hypothesis. Ask again what else can cause this
      result.

If a check cannot be done, write it under "not checked". If a link was not
written before the run, say so. Do not make a prediction or a limit after the
result. Then give a verdict:

| Verdict | Meaning | Use of the facts |
|---|---|---|
| Reliable | All checks pass, and the effect is above the noise | Decide on them |
| Partly reliable | Some numbers are valid. Name them, and name the others | Decide only on the valid ones |
| Not reliable | The run or the data cannot answer the question | No new knowledge about the hypothesis. Correct the method and run it again, or leave it |

For an exploration, the verdict is about the measured data only. "Reliable" means
that the effect is real in these videos. That it is true in general needs a full
verification.

Say a bad verdict first and clearly in the report. An experiment with no valid
answer is not a failed idea: the idea was not tested.

## Step 7: Decide the action points

Decide for each reliable fact:

- **Change the software?** Apply a change that is correct in principle and
  improves its target cases, also when the total stays inside the noise.
  Improvements add up, and a change that stays off can never show that. Report
  the target cases first, then the total with its noise.
- **Reject** a change that makes the total worse by clearly more than the noise,
  or a rule that fits only one case, one court or one camera angle.
- **Follow-up experiment?** Propose one for a fact that is not reliable enough and
  matters, for a gap with no known cause, for a good side finding, or for a new
  idea. Give each one a hypothesis, its value and its cost in one line, in the
  order of priority. Do not start it as a part of this experiment.
- **Nothing** is a correct action too. Give the reason.

Who decides: in the lab, apply a sound change and report it. The user decides
about a change that the users of the app can see, and about each merge that the
user did not permit already. Then give one recommendation and ask.

## Step 8: Record and report

Write the record at once, also for a failed or invalid run: the 8 links, the
kind, the date, the state, the changes of the plan, the observation lines, the
gates and the verdict. If another session owns the record, or if you may only
read, say in the report that the record is not written yet.

- Detection lab: see "Where to write" in `references/detection-lab.md`.
- Other experiments: the document of the feature or its backlog item in `docs/`.

If an old record or document has a wrong number, correct it there too. If the
user gives a new rule for experiments, add it to this skill at once, with its
reason. A new kind of fault goes into `references/past-faults.md`.

The report to the user starts with the answer and what it means for the app. A
correction or a warning goes before all other content. Use short lines:

```markdown
**<The answer in one sentence.>**
**Reliability:** <reliable / partly reliable / not reliable>: <the reason in one sentence>

1. **Hypothesis:** ...
2. **Expected result:** <the first number that the user got; then a later estimate, if any>
3. **Impact:** ...
4. **What was run:** <data in the user's words, amount, method>
5. **Actual result:** <a small table, if there are 2 or more variants>
6. **Interpretation:** <as expected or not, and why>
7. **New knowledge:** <the answer; then "Side finding (not proven):", if any>
8. **Action points:** <changes of the software; follow-up experiments>
```

- For an exploration, link 1 is "**Goal:**" with the question.
- For the state of a run ("how is it going?"): on time or not, parts done and the
  new end time, problems, what you did, the preliminary numbers with that word,
  and the next step. Do not use the 8 links.
- For a plan, give links 1 to 4, the kind, the time, and how you observe the run.
  Say that nothing has started.
- For more than one experiment, use this format for each one, in one numbered
  list with a short title that says what was tested. Put the one with the
  highest value first.
- Use names that the user knows: the player names of the match, the app point
  number, the time in the video. The user cannot recall internal ids (E504,
  m1220, S5, A21). Explain a technical word the first time.
- Say for each number if it is measured, calculated or estimated.
- Give costs as minutes for each hour of video.
- Write what did not run and what was not checked.
- If a decision is open, end with one question and your recommendation.
