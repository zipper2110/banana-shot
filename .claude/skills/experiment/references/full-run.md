# Full verification, exploration and long runs

Read this for each run of more than about 10 minutes. `SKILL.md` has the links, the
checks, the review and the report. Read `past-faults.md` before the run and before
the report.

## Value against cost

- High value for the cost: run it first.
- Unknown value: permitted, but not before a known one. Keep it for a time when the
  PC is free.
- Two values that are hard to compare: use the priorities of the user in
  `detection-lab.md` (recall first).
- A known speed-up with exactly equal results can come first. Compare its building
  and checking time with the time that it saves.

## Design

- **Sufficient:** the effect is larger than the noise. If you expect 4 more finds
  and the noise is 3, use more cases. If the noise is not known, run the baseline
  two times in the first part. Say if the noise is for one video or for the total.
- **Many matches:** 100 serves of one match are not 100 independent cases. The gain
  must show in most matches, not only in the total.
- **Order:** the part that answers the question runs first, so that a clear answer
  can stop the rest.
- **Reference points:**
  - The app exactly as it is today.
  - The best result that the method can reach, for "how good is it". Prove first
    that it is better than the app on the test run. If it uses a
    fixed limit (a score of 0.7), it is not the best that is possible: show the
    found cases and the false finds for some other limits too.
  - A cheap rival: a simpler change that can give the same effect.
- **Numbers:** show the effect on the target cases, not only the total. For a
  spread, give the median and the 10th and 90th percentiles.
- **Exploration:** write the predictions anyway. Change the variables in a regular
  grid, with one run with no change. Run the corners first. In place of a "yes"
  limit, write the size of an effect that is interesting.

After a good quick check, extend it step by step: variants, borders, parameters.
Then do the full verification at the end: the chosen variant against the reference
points.

## Plan the observation

- A progress line at least every 5 minutes: parts done, parts in total, time. One
  long part needs lines too. The small test run must show them.
- Each part saves its result at once, and the run can continue after a stop.
- The first part has a known answer: 5 or more labeled cases, with some of each kind
  (near and far, easy and hard), and a pass limit. If it fails, the run stops.
- Time a small part (1 to 2 minutes), and calculate the estimate from it.
- The script applies the stop rules itself: an invalid part, an error, a part that
  takes 2 times too long. Write also which partial result gives a clear answer
  early. Your own check is the second protection.

## A queue (a night, a list of ideas)

- Work on saved data goes before the queue. Then the highest value for the cost.
- Give a time table with a reserve, and say what runs if an earlier part says "no".
- One go can cover a run that depends on an earlier result, if the limit is written
  before.
- Give links 1 to 4 for what you want to run. For a rejected or postponed idea, one
  line with the reason is sufficient.

## Run and observe

Start the run detached and hidden, so that it does not stop with your session. Set
your next check at the same time: with no planned check, nobody looks. First check
after 2 to 5 minutes, then every 10 to 30 minutes until the end, also at night. Use
the shorter time for a new script.

| Question | Look at | If not |
|---|---|---|
| Does it live? | The newest progress line, the process, the lock, the queue | No line for 2 times the normal distance: find the cause now |
| Is it on time? | Parts done against the plan; the new end time | 2 times over: find the cause. No end in sight within 30 min: stop it and free the lock |
| Is it correct? | Errors; partial results that are not empty and possible; the known part | Stop it |
| Is it still necessary? | The stop rules | Stop it, and say which rule applied |

- A check only reads. The lock is `heavy_lock.py` (see `detection-lab.md`): each
  heavy job on this PC takes it.
- Write one line for each check in the record: time, parts done, new end, state.
- Tell the user about a problem, a surprise, a much later end, or a result that
  they wait for. Not about each good check.
- Use partial numbers to find faults, not to change the limit or to stop early
  because they look good.
- For a hung run, first save the log and the process state. Then stop it.
- Find the cause before you start again. After a code change, repeat the known part
  and one finished part. The other finished parts stay valid only if both are the
  same as before.
- The go covers a new start only if the total stays inside the accepted time.
- Tell the user about a late check or a missed stop rule.
- Stop only your own runs. When the user takes the PC, stop them.

## Runs that measure time

The rules of `SKILL.md` ("Which one is faster?") apply. Also:

- A faster method with other results is a different experiment.
- Run old and new close in time.
- The time of a short piece is not the time of a full match.

## Analysis

1. Mark each prediction: right, wrong, or not clear. Compare also with earlier
   results in the journal.
2. Find the cause of a gap with the smallest test that separates the possible
   causes. Do not call it noise without the measured spread.
3. If more than one variable changed, look for combined effects: two together can
   do more than each one alone. Check that a variable means the same at each level
   (a blur of 2 px is stronger in a small picture).
4. Look about 10 minutes at the data that the goal did not need: cases that failed
   in all variants, the largest differences, the times of each step. If you look at
   many numbers, some look special by accident, so these are side findings.
