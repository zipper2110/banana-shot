---
name: experiment
description: Plan, run, observe, check and report an experiment in the BananaShot project, in the user's 8-link format (hypothesis, expected result, impact, what was run, actual result, interpretation, new knowledge, action points). Use it for every experiment, benchmark, measurement, comparison, training run or speed test of the detection lab, the app or ffmpeg, and also when the user does not say "experiment" - for example "let's check if 2 fps is better", "which one is faster", "measure the time difference", "how good is the current algo", "what can we run tonight", "did that change help", "how is the run going", "give me the results". Use it too when you write a brief for a stream that runs an experiment, or review its report. Not for UI prototypes and mockups, unit tests, or a bug with a known cause.
---

# Experiment

We build the software on facts. An experiment gives a result, and it tells us how
much we can trust that result. It is a chain of 8 links: if one link fails, the
whole chain fails. The user found most of the past faults, not the lab, so do the
checks before the report. Write in Simplified Technical English (`AGENTS.md`).

## Understand first, then change (the user, 2027-01-02)

A change comes from a cause that we saw and can show, and not from a try that made
a number go up. "The numbers won't give much, the facts do, and the facts should be
studied and analysed."

1. **Look at the situations.** Take the real cases where the result is wrong. Look at
   the video, and follow each case through the steps of the code: at which step is it
   lost, and why there? A place ("near a player") is not a cause.
2. **Name the cause, and how sure it is:** proven by a small check, likely, or not
   known. "Not known" is a good answer: study more, do not try a change.
3. **Write what the change does to this cause,** and what the pictures must show after.
4. **After the run, look at the same situations first:** did the change do that, for
   that reason? Only then read the numbers. They check that nothing else broke. A
   pass or a fail by a number with no known reason is not a result.

## Select the size first

| Kind | Question | What it can prove | Read |
|---|---|---|---|
| **Quick check**: up to about 10 min, a few cases, mostly cases that are bad today | Is the idea alive? | A clear "no", or a reason to continue. It does not change the app | This file |
| **Full verification**: longer, two or more videos that the idea did not use before, the real code path of the app | Is it true in general? | A decision about the app | Also `references/full-run.md` |
| **Exploration**: one or more variables over a range | What happens when we change them? | New hypotheses. A finding needs a new test on other data | Also `references/full-run.md` |

Start with a quick check when it can stop a bad idea at a much lower cost.
For a detection experiment, read `references/detection-lab.md` too: the data, the
truth, the tools and the priorities of the user.

A quick check is short in each step: links 1 to 3 in one line each, the checks with
a star (*), the verdict, and a record and report with one short line for each link.

## The 8 links

Write links 1 to 3 before the run. Written after the result, they have no value.

1. **Hypothesis.** One statement that the run can prove false. Write the result
   that makes it false.
   - Bad: "More pictures improve the serve search."
   - Good: "With 2 pictures per second in place of 1, the search sees at least 4
     more of the 170 labeled serves." False: a gain of 3 or less.
   - Say if it is about facts (what the detection sees) or rules (what it does
     with them). A test of facts has all rules off.
   - An exploration has one clear question in place of the hypothesis.
2. **Expected result.** A number or a range, its reason, the limit between "yes"
   and "no", and the noise (the spread of two equal runs).
   - Say if it is measured, calculated or a guess. Measure the share of the part
     that you change: a part that takes 15 % of the time cannot save 43 %.
   - Keep the first number that the user got, also when a later estimate
     replaces it.
3. **Impact.** What we do with each possible outcome. If each outcome gives the
   same action, do not run it. Split the present losses by cause from saved data:
   the part that the change can repair is the largest possible gain.
4. **What was run.** Method, input files, truth and its count, match rule, code
   commit, cost.
5. **Actual result.** The numbers in the same form as link 2. No explanation.
   - Compare the same cases before and after: "+2" can be 2 new and 0 lost, or 12
     new and 10 lost. Give the new and the lost cases, and the result of each match.
6. **Interpretation.** Is the hypothesis false, not false, or not decided? Compare
   with link 2 and the noise. A gap in either direction is the most useful output:
   which reason of the prediction was wrong?
   If you do not know, write "cause not known" and the test that can find it. A
   possible cause is not a fact: name the other causes, and why each one is out or
   stays open.
7. **New knowledge.** What we know now and did not know before. Something outside
   the goal is a "side finding (not proven)".
8. **Action points.** What we apply, change, stop or test next, and who does it.

## Before the run

Look at the journal, the saved results and the code first: is a run necessary?
Look also for a plan that is ready and did not run: check it, correct its gaps and
use it. If the truth cannot answer the question, say so. Then write the answers in
the record, and correct a failed check first.

- [ ] * The run can prove the hypothesis false.
- [ ] * The method answers this question, and not a different one. Imagine the
      result "yes": what else can cause it? The control excludes that: a
      baseline, the same seeds or held-out data.
- [ ] * Only the item under test changes. "The app of today" is the full path of the
      app with no lab change. If the test uses only one step of it, name that step.
- [ ] * The inputs are the files that the code really opens. Find the `open` call.
- [ ] * The truth has a label for each thing that you count, and its count agrees
      with the source project. Search the existing labels before you say that
      data is missing.
- [ ] * A small test run agrees **with the truth**: it finds a case that it must
      find, and it stays quiet on a case with nothing to find. "The same as the
      last run" is not enough: both can be wrong. If it misses a known case, find
      the cause before you go on. For a speed test, the results of old and new are
      the same.
- [ ] * The match rule is written: when is a find correct, and can one find count
      two times?
- [ ] There are enough cases to show the expected effect above the noise, and no
      part that tests nothing. If the noise is not known, run the baseline two times.
- [ ] No truth leaks into the training or the test input. Cases that made a rule
      do not prove it.
- [ ] The code comes from one commit, and no edit can change it from the last test
      run to the end of the run.
- [ ] For the large sizes: the review of the setup is done (see "The review").

You can change the plan before the first result: write the change and the reason.
After the first result, a new limit or match rule makes a new experiment.

**The user's PC.** More than 5 minutes of heavy work, or a run that measures time,
needs the go of the user, after the review and if there is no go yet. Give links 1
to 4, the time, what the user cannot do meanwhile, and how the run stops. Ask one
time. If the user designed the test,
keep it: a change needs a reason before the run, and a guess about the result is
not a reason to remove a variant.

**During the run.** Time a small part first. Stop at 2 times the estimate, and find
the cause. Stop only your own runs, and stop them when the user takes the PC.

**Which one is faster?** Nothing else uses the CPU or the GPU: no compile, no test,
no script. Run old and new in turn, two times or more, and do not count the first
run (cold file cache). Record the load of the PC; do not guess what the user did.

## The review

The person who runs an experiment does not see its weak links. So a full
verification, an exploration, and each run over 1 hour get two reviews by a session
or an agent that did not do the work. Give it the plan and the raw files, not your
opinion. It asks questions and gives advice; it does not change files.

- **Before the run:** Can the result be false? Does the setup test this question?
  Does the test run agree with the truth? What is the cheapest thing that gives
  the same answer? Which question will the user ask that this run cannot answer?
- **After the run:** Recount a sample from the raw output before you read the
  interpretation. What else can cause this result? Which claim is stronger than
  its numbers? What follow-up is worth its cost?

Write each question and its answer in the record. Correct a fault before the run
or the report. Show the user what stays open.

## The verdict

Before the report, check:

- [ ] * The run was the planned one: the same inputs, truth, code, match rule and
      limit, with no error and no other load.
- [ ] * You counted one sample by hand from the raw output.
- [ ] * No claim is stronger than its numbers. The result is right for the right
      reason: a correct winner from a wrong event is luck.
- [ ] Look at the frames of a false find before you call it false, if the count
      changes a decision.

| Verdict | Meaning |
|---|---|
| **Reliable** | All checks pass, and the data can show the difference that matters. "No effect" can be reliable too |
| **Partly reliable** | Name the valid numbers, and decide only on them |
| **Not reliable** | The idea was not tested. Correct the method and run it again, or leave it |

A check that you did not do goes under "not checked". If a link was not
written before the run, say so; do not make it later. For an exploration, "reliable" is about these
videos only.

## The decision

- **Apply** a change that is correct in principle and improves its target cases,
  also when the total stays inside the noise. Small improvements add up.
  Report the target cases first, then the total with its noise.
- **Apply** also a change that makes the numbers worse, when the facts show that it does
  the right thing and we saw it in the pictures (the user, 2027-01-02). Then a second
  fault was hidden by the first one: find it, name it, and repair it next. Tell the
  user what gets worse before it goes into the app.
- **Reject** a change that does the wrong thing in the cases that we looked at, or a rule that fits only
  one case, court or camera angle.
- **Propose a follow-up** for a gap with no known cause, a good side finding or a
  weak fact that matters: hypothesis, value and cost in one line each. Do not start
  it as a part of this experiment.
- **Nothing** is a correct action too. Give the reason.

In the lab, apply a sound change and report it. The user decides about a change
that the users of the app can see, and about a merge that is not permitted already.

## The record and the report

Write the record at once, also for a failed run: the 8 links, the kind, the date, the
state, the changes of the plan, the check lines of the run, the review and the
verdict. If you may not write it, say so in the report. Lab: see "Where to write" in
`references/detection-lab.md`. Other: the feature document or the backlog item in
`docs/`. Correct a wrong number in old records too. A new rule of the user goes
into this skill, and a new kind of fault into `references/past-faults.md`.

A correction or a warning comes first. Then:

```markdown
**<The answer in one sentence, and what it means for the app.>**
**Reliability:** <verdict>: <the reason in one sentence>

1. **Hypothesis:** ... (exploration: **Goal:** the question)
2. **Expected result:** <the first number that the user got; then a later one>
3. **Impact:** ...
4. **What was run:** <data in the user's words, amount, method>
5. **Actual result:** <a small table for 2 or more variants; new and lost cases>
6. **Interpretation:** <as expected or not, and why>
7. **New knowledge:** <the answer; then side findings (not proven)>
8. **Action points:** <changes; follow-ups; what the review left open>
```

- Use names that the user knows: the player of the match, the app point number,
  the time in the video. No internal ids (E504, m1220, S5).
  Explain a technical word the first time.
- Say if a number is measured, calculated or estimated. Give costs as minutes for
  each hour of video.
- Write what did not run and what was not checked.
- A plan: links 1 to 4, the kind, the time, how you observe it, "nothing has
  started".
- "How is it going?": on time or not, parts done, new end time, problems, the
  preliminary numbers with that word, the next step. No 8 links.
- More than one experiment: one numbered list with short titles, highest value
  first.
- End with one question and your recommendation, only if a decision is open.
