# Experiment checklist

The user's rule (2026-12-21): be meticulous about experiments. An experiment
is a chain. If one link fails, the whole chain is compromised. Use this
checklist for every experiment of the auto-analysis lab and the gap program.

## The chain

Each experiment record has these 8 links:

1. **Hypothesis.** One statement that the experiment can prove or disprove.
   Say if it is about the fectz or the rulz. An experiment about the
   fectz applies no rulz (the user, 2026-12-25): it counts each serve that is
   there, also a first-serve fault. No rule drops or joins a result.
2. **Expected result.** The numbers or the outcome that you expect, with
   the limit that separates "yes" from "no". Give the noise level (for
   example, the seed spread) and say that a change inside the noise is no
   change.
3. **Impact.** The value of the outcome: what it can change for the user
   (recall, false rows, run time for each hour of video, review time), and
   how much. An experiment with a small possible impact needs a reason.
4. **What was run.** The method, the inputs (file paths), the truth
   (`truth.describe(mid)`: file and point count), the match rule, the
   scripts, the code version and the cost (time for each hour of video).
5. **Actual result.** The measured numbers, in the same form as the
   expected result. No interpretation here.
6. **Interpretation.** What the numbers mean. Compare with the expected
   result and the noise. Name the other causes that can explain the
   numbers, and say why you reject them or that they stay open.
7. **New knowledge.** What we know now that we did not know before. Also a
   negative result.
8. **Action points.** What we change, apply or stop, with an owner. If
   nothing changes, say so and say why.

## Stages

The user's rule (2026-12-21): break an experiment into stages. At least 2
stages prevent a long run where a much simpler one is sufficient.

1. **Stage 1: core proof.** Show the facts in the easy, cheap and reliable
   way: a few cases, existing files, a small sample. If a straightforward
   check of the facts costs no additional time or resources, use it.
   Stage 1 decides if stage 2 is worth its cost.
2. **Stage 2: extension.** Loop additions on the proof: more variations,
   the borders of applicability, parameter adjustment.
3. **Stage 3: confirmation.** Run the chosen variant in the real chain:
   full matches that the earlier stages did not use, the app code path,
   the cost for each hour of video. Only at the end, for a result that
   will change the app. Keep the balance: enough to show that it works
   well, and no larger run when a larger run gives no more value.

Each stage has its own 8 links and its own gates. Explorative experiments
are allowed when a single short experiment cannot be set up; say so in the
plan.

## The 3 gates

Do a check against the chain at each gate. Write the result of the check in
the record. If a link fails, fix it before you go on.

### Gate 1: plan

- Links 1 to 3 are written before the run.
- The expected result has a decision limit and a noise level.
- The impact is large enough for the cost.

### Gate 2: before the run

- The method is the right and optimal fit to test the hypothesis: it
  changes only the item under test, and it does not answer a different
  question.
- The inputs are the correct files: the file that the chain or the bench
  opens, not a file with a similar name.
- The truth is complete: one shared truth for each match, loaded with
  `tools/auto-analysis/truth.py`. The point count agrees with the final
  project.
- The match rule is stated: span overlap, and the serve classes (on a
  point, first serve of a point, not a point).
- The control is in place: a baseline run, the same seeds, or a hold-out
  set.
- A small smoke run gives sane numbers before the full run.

### Gate 3: after the run

- Each number comes from the stated inputs and the stated truth. Recount
  one sample by hand.
- Recall and false rates use the points with a winner. Safety checks
  (real points lost, truth pairs) use all points, the NONE marks included.
- A false row is checked on the frames before it is called false, when
  the count changes a decision.
- The interpretation does not claim more than the numbers show. A gain
  inside the noise is no gain.
- The new knowledge and the action points are written, and the decision
  row is in `gap-program.md`.

## The start and the end of a point: what the marks can prove

The user's rule (2026-12-22). The point marks of the author's matches are
cuts for a good video. They are not exact rally bounds.

- The start often has a margin, to show the preparation of the serve. The
  end often has some time after the rally, so that the viewer understands
  the end.
- In a match that the author made from a detection (m1220), only the
  bounds that were clearly wrong were corrected. A bound that is 0.5 to
  1 s off stayed.
- So a start inside 1 s of the mark is neither right nor wrong. For an
  end, a difference of 1 s, and also of 2 s, can be acceptable.
- The marks are good for one question: did the detection find the point?
  They are not good for a decision about the bounds under these limits.
- For a decision about the bounds, use facts: the serve contact and the
  last event of the exact event labels, or a seen serve. A detected serve
  has its own error; give that error in the report.
- A model that learns from the marks learns their margins too. Say so in
  each training record.

## Time measurements

The user's rule (2026-12-22). While a run measures time, nothing else may
use the CPU or the GPU: no compile, no test, no snapshot, no script of
more than a few seconds. Else the times are random.

- Start the run under `heavy_lock.py` and put "TIME" at the start of the
  `--what` text.
- Before you start any work, look at `heavy_lock.py status`. If the job
  that runs now has "TIME", wait, also with light work. Reading, editing
  and git are permitted.
- Write the load of the PC at the start of the run in the record. If the
  user worked on the PC or another job ran, say so.
- Do not compare the first run (cold file cache) with a later run of the
  same video.
- Do not take the time of a short match range as the time of a full match:
  the app also reads sample pictures of the whole file.

## Report format

Reports to the manager and the user use the 8 links in this order:
hypothesis / expected result / impact / what was run / actual result /
interpretation / new knowledge / action points. Give costs for each hour of
video.
