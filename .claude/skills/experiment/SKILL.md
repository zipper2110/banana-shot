---
name: experiment
description: Plan, run, check and report an experiment in the BananaShot project, in the user's 8-link format (hypothesis, expected result, impact, what was run, actual result, interpretation, new knowledge, action points). Use it for every experiment, benchmark, measurement, comparison, training run or speed test of the detection lab, the app or ffmpeg, and also when the user does not say "experiment" - for example "let's check if 2 fps is better", "which one is faster", "measure the time difference", "how good is the current algo", "what can we run tonight", "did that change help", "give me the results". Use it too when you write a brief for a stream that runs an experiment, or review its report. Not for UI prototypes and mockups, unit tests, or a bug with a known cause.
---

# Experiment

An experiment is a chain of 8 links. If one link fails, the whole chain is
compromised, and all decisions after it are wrong too. The user found most of
the past faults, not the lab. This skill puts these checks before the report.

Write all text in Simplified Technical English (`AGENTS.md`).

Read these files when you need them:

- `references/detection-lab.md`: the data, the truth, the tools and the
  priorities of the detection lab. Read it before you plan a detection
  experiment.
- `references/past-faults.md`: real faults of past experiments, and the check
  that finds each one. Read it at gate 2 and gate 3.

## The 8 links

| Link | Content |
|---|---|
| 1. Hypothesis | One statement that the run can prove or disprove. |
| 2. Expected result | Numbers, the limit between "yes" and "no", and the noise. |
| 3. Impact | What the outcome can change for the user, and how much. |
| 4. What was run | Method, input files, truth and its count, match rule, code commit, cost. |
| 5. Actual result | The measured numbers, in the same form as link 2. No explanation. |
| 6. Interpretation | What the numbers mean against link 2 and the noise. Other possible causes. |
| 7. New knowledge | What we know now and did not know before. A negative result counts. |
| 8. Action points | What we apply, change or stop, and who does it. "Nothing" needs a reason. |

## Step 1: Decide if a run is necessary

Do the cheapest thing that answers the question. A long run on the user's PC
costs hours, and it blocks other work.

1. Look in the journal and in the saved results. The user wants no repeated
   experiments. Look also for a plan that is ready and did not run. If there is
   one, use it: do gate 1 on it, name each gap, and correct it before the run.
2. Look at the code and at the saved files. A calculation from saved numbers
   can answer the question in seconds.
3. Ask what the user will do with each possible outcome. If each outcome gives
   the same action, do not run it.
4. Ask if the truth data can answer the question. If it cannot, say so and
   measure something else. Do not report numbers that the truth cannot
   support.

If the user proposes the experiment, keep their design. If you want to remove
or change a part, say it and give the reason before the run. A prediction is
not a reason to remove a variant: the run is there to test the prediction.

## Step 2: Plan (gate 1)

Write links 1 to 3 and the plan of link 4 **before** the run, in the record.
An expectation that you write after the result has no value.

- **One question.** Change only the item under test. Say if the question is
  about facts (what the detection sees) or about rules (what it does with the
  facts). In a test of facts, turn all rules off.
- **Where the loss is.** Before you test an improvement, split the present
  losses by cause from the saved data. The part that the change can repair is
  the largest possible gain. If the gain is too small, stop here.
- **The cheap rival.** Look for a simpler or faster change that can give the
  same effect, and put it in the test. An expensive change must win against it,
  not only against the app of today.
- **Expected result.** Give a number or a range. Give the limit for "yes". Give
  the noise, for example the spread of two equal runs or of the training seeds.
  A change inside the noise is no change.
- **The basis of the expectation.** Say if it is measured, calculated or a
  guess. An upper limit from one small sample is not an expectation. Before you
  tell the user a number, measure the share of the part that you change: a part
  that takes 15 % of the time cannot save 43 %.
- **Told to the user.** Write the first number that the user gets into the
  record. The report must show it, also when a later estimate replaces it.
- **Reference points.** Compare with the app exactly as it is today. When the
  question is "how good is it" or "how much more can we get", add the best
  result that the method can reach (slow, not optimized). Then each improvement
  has a value: the part of the distance that it closes.
- **Metrics.** Choose the numbers that show the effect on the target cases, not
  only the total. Include the cost, as time for each hour of video. For a
  spread, use the median and the 10th and 90th percentiles, not only the mean.

### Stages

Do the stages in this order. Each stage has its own 8 links. A stage starts
only if the stage before it justifies the cost.

1. **Core proof.** A few cases, existing files, short pieces. Run the part that
   answers the user's question first, and the wider reference later. Pick the cases
   where the result is not good today, because an improvement shows there. Add
   some good cases, to see damage.
2. **Extension.** More variants, the borders, the parameters. Run the corners of
   a grid first: a surprise then shows early. Use two or more different videos,
   so that the result is not about one match.
3. **Confirmation.** Full matches that the earlier stages did not use, through
   the real code path of the app. Only for a result that will change the app.

An exploration with no single hypothesis is permitted. Say that it is one, and
write the predictions anyway.

If a known speed-up gives exactly equal results, consider it before a long
grid. Compare its building and checking time with the time that it saves.

## Step 3: Check before the run (gate 2)

Write the answer to each check in the record. Correct a failed check first.

- [ ] The method answers the hypothesis, and not a different question.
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
- [ ] A small smoke run gives sane numbers.

A change of the plan is permitted before the first result. Write the change and
the reason in the record. After the first result, a change of the limit or of
the match rule makes a new experiment.

### Get the go for a long run

It is the user's working PC. For a run of more than 5 minutes of heavy work, or
a run that measures time, get the go first, unless the user gave it already.
Give the full description in the 8-link format (links 1 to 4), the time
estimate for each stage, what the user cannot do on the PC during that time,
and how the run stops. Then ask one question. Ask it one time; do not repeat it
in each later message.

Start the approved run detached and hidden, save each result at once, and make
it possible to continue after a stop. When the user says that they take the PC,
stop the run.

### Runs that measure time

- Nothing else uses the CPU or the GPU: no compile, no test, no script.
- Record the load of the PC during the run. Do not guess what the user did.
- Run old and new in turn, close in time, two times or more.
- Do not compare a first run (cold file cache) with a later run.
- The time of a short piece is not the time of a full match.
- Check first that the results are the same. A faster method with different
  results is a different experiment.

## Step 4: Check after the run (gate 3)

- [ ] Recount one sample by hand from the raw output.
- [ ] Each number comes from the inputs and the truth in the plan.
- [ ] Look at the frames of a false find before you call it false, if the count
      changes a decision.
- [ ] Mark each prediction: right, wrong, or not clear.
- [ ] Is the result right for the right reason? A correct winner from a wrong
      event is luck, and it does not hold in the next match.
- [ ] Read the interpretation again. Remove each claim that the numbers do not
      show.

If a check cannot be done (for example, there is no raw output), write it under
"not checked". If a link was not written before the run, say so in the report.
Do not make an expectation or a limit after the result.

**Explain a surprise before you go on.** A result far from the expectation, in
either direction, is the most useful output of the run. Find the cause with the
smallest test that can separate the possible causes. If you do not know the
cause, write "cause not known" and name the test that can find it. Do not fill
the gap with a possible cause, and do not call it noise without the measured
spread.

If the data was not suitable, say it first and clearly: which numbers are not
valid, which numbers stay valid and why, and if the run must be repeated.

## Step 5: Decide

- **Apply** a change that is correct in principle and improves its target
  cases, also when the total stays inside the noise. Improvements add up, and a
  change that stays off can never show that. Report the result on the target
  cases first, then the total with its noise.
- **Reject** a change that makes the total worse by clearly more than the noise,
  or a rule that fits only one case, one court or one camera angle.
- **Do not decide** from an invalid result or from a difference inside the
  limits of the truth.
- Who decides: in the lab, apply a sound change and report it. The user decides
  about a change that the users of the app can see, and about each merge that
  the user did not permit already. Then give one recommendation and ask.

## Step 6: Record

Write the record at once, also for a failed or invalid run. Use one block with
the 8 links, plus: the date, the state, the number told to the user, the
changes of the plan, and the results of gates 2 and 3.

- Detection lab: see "Where to write" in `references/detection-lab.md`.
- Other experiments: the document of the feature or its backlog item in `docs/`.

If an old record or document has a wrong number, correct it there too.

If the user gives a new rule for experiments, add it to this skill at once, with
its reason. A new kind of fault goes into `references/past-faults.md`.

## Report to the user

Start with one or two sentences: the answer, and what it means for the app. A
correction or a warning goes before all other content. Then use this format,
with short lines:

```markdown
**<The answer in one sentence.>**

1. **Hypothesis:** ...
2. **Expected result:** <the first number that the user got; then a later estimate, if any>
3. **Impact:** ...
4. **What was run:** <data in the user's words, amount, method>
5. **Actual result:** <a small table, if there are 2 or more variants>
6. **Interpretation:** ...
7. **New knowledge:** ...
8. **Action points:** ...
```

- For a plan, give links 1 to 4 and the time. Say that nothing has started.
- For more than one experiment, use this format for each one, in one numbered
  list with a short title that says what was tested.
- Use names that the user knows: the player names of the match, the app point
  number, the time in the video. The user cannot recall internal ids (E504,
  m1220, S5, A21). Explain a technical word the first time.
- Say for each number if it is measured, calculated or estimated.
- Give costs as minutes for each hour of video.
- Write what did not run and what was not checked.
- If a decision is open, end with one question and your recommendation.
