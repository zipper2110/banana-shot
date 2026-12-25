# Detection lab

Facts for experiments on the automatic point detection. Checked on 2026-12-25.
Check a path or a count again before you use it.

## Where things are

- The lab documents and most lab tools are on the branch `auto-detect`. The
  tools folder on `master` has only a part of them. Read with
  `git show origin/auto-detect:<path>`, or in a worktree of `auto-detect`
  (`git worktree list`). Do not switch the branch of the main checkout.
- `docs/auto-analysis/README.md`: the journal ("Experiment log", E numbers).
- `docs/auto-analysis/gap-program.md`: the rules of the program, the limits of
  the PC and the decision rows. It is very large: search it, do not read it all.
- `docs/auto-analysis/test-library.md`: the library of labeled cases.
- Plans that did not run: the newest decision rows of `gap-program.md`, plan
  files on the branches of the streams (`git branch -r`), and
  `D:\bananashot-lab\ws\<stream>\`.
- `tools/auto-analysis/matches.json`: the video, the project and the type of each
  match (m1220 is not in it).
- `D:\bananashot-lab`: data, models, the Python environment (`venv`). Disk C is
  almost full, so all lab output goes to D. Write new output to
  `D:\bananashot-lab\ws\<stream or topic>\`. Do not replace a file that another
  run can read.

Names for the reports (the author, Dima, plays in each match):

| Singles | Doubles |
|---|---|
| m1015 Vika, m1020 Iliya, m1021 Stas, m1030 Edvard, m1113 Misha, m1116 Igor | m1001 and m1016 with Yana against Iliya and Marina |

m1220 is the singles match against Yana (December), and m1017 is beach tennis.
Yana is in three matches, so say which one.

## Where to write

- A lab experiment gets the next free E number of the block of its stream. If
  you have no block, ask the manager session, or the user if there is none.
- Add the row to the journal, also for a failure. A decision goes into
  `gap-program.md`.
- A stream reports to the manager with the 8 links, and changes the lab status
  with `lab_status.py`. The manager rejects a report with a missing link.

## Truth: which data can answer which question

| Question | Use | Do not use |
|---|---|---|
| Was the point found? | `truth.py`: `load(mid)`, `match(finds, points)`, `describe(mid)` | A private copy of the truth; the distance to the point start |
| Was the serve seen? | `D:\bananashot-lab\ws\s4\serve\serve_truth.json`, field `labelServes`: 170 exact serves of m1015, m1020, m1021, m1030 (singles) | Matches with no first-serve faults marked (m1220, the doubles) |
| Serve timing, arm positions, any fact about serves | The same 170 marked serves only | Finds of a search near a point mark. They are not verified: 6 of 59 were no serve (user, 2026-12-25) |
| Serves of a full match | m1116 (Igor) and m1113 (Misha): each first-serve fault has its own mark. These marks are cuts, not exact contacts | |
| Is the start or the end exact? | Exact event labels, or a seen serve with its own error | The point marks |
| Who won? | The marks, with their limit: old marks follow the count of the players, not always the video | Points with no winner |

- **The point marks are cuts for a good video.** They have a margin before the
  serve and time after the rally. A start within 1 s, or an end within 1 to 2 s,
  is neither right nor wrong. A model that learns from the marks learns the
  margins too. The marks of m1220 come from a detection: only the clearly wrong
  bounds were corrected.
- **Points with no winner** are not used for training or for a count. A find on
  one is its own class: not found, and not false.
- **First-serve faults.** A test of the serve recognition counts each serve that
  is there, also a fault. No rule drops or joins a result. In a test of points,
  a find on the first-serve fault is not a find on the point: count it apart.
- Players change clothes during a match. Test each rule that uses the look of a
  player against that.
- Do not use the beach tennis match for tennis results.

## Priorities of the user

1. **Recall first.** A missing point costs the user much more than a false one.
   Up to 5 false points for 1 found point is acceptable. A longer run time is
   acceptable too; make it faster later.
2. **True to the court.** First see the real events correctly (shots, bounces,
   net hits, serves). Then judge them by the rules of tennis.
3. **General.** It must work on other courts, angles, players and cameras.
4. **Weak computers.** Each step must also run with no GPU. Say which computer
   gave the numbers.

"fectz" are the facts that a step reads from the video. "rulz" are the rules on
them. These are internal words: use them in the lab, never in public text.

## Levels of tests

| Level | Length | Use |
|---|---|---|
| Unit case | 30 to 60 s | One behavior |
| Integration case | 7 to 10 min | A sequence, with an end change |
| End to end | 30 to 60 min | Several games |
| Full match | 1 to 2.5 h | Milestones only, with the go of the user or the manager |

A case that fails goes into the library first, with its labels. Then find the
fix. The fix is done when the case passes and no other case breaks.

## Tools

Run them from a checkout of `auto-detect`, in `tools/auto-analysis`.

| Tool | Use |
|---|---|
| `heavy_lock.py status` | Shows the job that runs now, and the queue |
| `heavy_lock.py run --who <name> --what "<text>" -- <command>` | Holds the lock for one heavy job |
| `start_hidden.py <log> <command> [args]` | Starts a long run detached, with no window |
| `bench.py snapshot --ref <commit>` | Exports the code of one commit; run from this copy |
| `cases.py run` | Runs the case library |
| `frame_times.py` | The real frame times. Do not use frame / 60 |

- Heavy work (detection, training, GPU, large Maven runs) takes the lock. Light
  work does not. Do not wait for free memory.
- A run that measures time has "TIME" at the start of the `--what` text. If the
  lock shows "TIME", start nothing, also no light work. Reading, editing and git
  are permitted.
- When the user runs a detection, do no long CPU work either.
- Use only models with a license that permits use in the app (MIT, Apache-2.0,
  BSD).
