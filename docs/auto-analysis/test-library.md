# The labeled test library (A162 design note, S5, 2026-12-10)

Status: a design only. No code and no run. The user decision is in gap-program.md, row "Layer measures and test
library" (2026-12-10). Journal: E347.

## 1. Goal

A rare event (a net cord, a double contact, an untracked first serve) comes too seldom in a held-out match to show a
change in a rule. So each rare event that we find goes into a library of labeled cases, and it stays there as a
regression case. A rule for a rare event must pass all library cases of its kind and break no other case. A full new
match becomes an acceptance test (a milestone check), not the main check.

## 2. The three levels

| Level | Span | Test kind | Source now |
|---|---|---|---|
| L1 unit | one point with a pad, 30 to 60 s | one behavior | the small fragments of A21 (s001 to s056, case_lib.py); the hard cases (hard_cases.json) |
| L2 integration | 7 to 10 min, across an end change | behaviors in a sequence (serve order, ends, score) | the medium fragments of A30 (m001 to m004) |
| L3 end-to-end | several games, 30 to 60 min | the full chain over games | parts of the lab matches (gt.json, ends.json) |
| Acceptance | a full new match | the shipped detection | held-out matches, at a milestone only |

## 3. The case format ("case/1")

One small JSON file for each case, in the repository: `tools/auto-analysis/cases/<kind>/<id>.json`. The clips and the
stage outputs stay on D:\bananashot-lab. Fields:

- `id`, `level` (`unit`, `integration`, `e2e`), `kind` (see section 7), `tags`.
- `video`: the video key (a lab match id, or an app video key as in hard_cases.json "videos").
- `range`: `{"eval": [t0, t1], "run": [r0, r1]}` in seconds of the video. The chain needs context before t0 (the
  serve, the end before), so the run range has a pad (default 15 s before, 5 s after).
- `fragment`: the case_lib fragment id, if the case has one (the clip, court.json, the label page).
- `labels`: the user label files that the expected values come from, with `labeler: "user"` and the date. Agents do
  not label (the rule of the lab). Allowed sources: case_lib `labels/<id>.events.json`, iphone_truth.json,
  hard_cases.json (the user's review), gt.json and ends.json of a lab match, hit_labels, bounce_labels.json,
  net_labels.json.
- `expect`, in the two layers of A160 and A161:
  - `seen`: the events that the detection must see: `[{kind: serve|shot|bounce|net, t, tol, end: near|far, net:
    stop|cord, out}]`.
  - `judge`: the judgement: a row in `[start, end]` or no row, the winner (near or far), a serve fault, the end reason,
    and the tennis rule that decides it (for example "a net cord that goes over is in play").
- `checks`: a list of checks. The four check types of hard_cases.py stay (`no_row`, `row`, `shot`, `fault`). Two
  types are new: `event` (a `seen` item against the detected events, with score_events.py matching) and `truth_judge`
  (the chain fed with the labeled events gives the `judge` value; A161).
- `baseline`: `pass` or `fail` for each check when the case is added. `status`: `open` (a fail: a target) or
  `regression` (a pass: it must stay).
- `inputs`: the stage outputs that the runner reads, with the stage key of each (section 4).
- `found`: the journal id, the stream, the date.

## 4. The runner (seconds, not a full run)

`cases.py run [--level unit] [--kind net-cord] [--case <id>]`. It runs no heavy stage.

1. **Inputs.** The runner reads the stored outputs of the heavy stages in the work folder of the video:
   fullflights_s0.35.json, net_events.json, hits.npy, pose.npy, kf_times.csv, court.json, court_track_refined.json,
   color_cache_t2.json, rally_prob_ball.npy (in a lab folder: fullflights_s0.35_ev.json). It compares the stage key of
   each input with the key of the code under test (detect.stage_key, code_closure). A different key gives the verdict
   `stale` for the case, not pass or fail. A stale case needs a heavy run on the run range, through gpu_lock (detect.py
   with the "range" setting). The runner never mixes the outputs of two code versions.
2. **Layer seen (A160).** score_events.load on the work folder, shot_chain.build on the run range, then the
   score_events matching against `expect.seen` in the eval range.
3. **Layer judge.** chain.segments and chain.winners on the run range from the stored files, as
   ws/s2/a127/iphone99.py does now (lab.mdir pointed to the work folder, writes guarded). Then the hard_cases checks
   on the rows in the eval range.
4. **Layer truth_judge (A161).** The same chain step, with the labeled events in place of the detected events.
5. **Report.** pass, fail, skip or stale for each check, and BROKEN (baseline pass, now fail) or FIXED. Totals by level
   and by kind. Exit code 1 for a BROKEN case. Outputs: report.md and a JSON file. Target: under 60 s for 100 unit
   cases on the CPU.

The runner replaces no bench: bench.py stays the acceptance measure. hard_cases.py becomes the `judge` checker of the
runner (its check code moves into a module that both use).

## 5. The reuse of what we have

- **hard_cases.py (45 cases: 42 on the iPhone video, 3 on m1030).** A converter writes each case as case/1 (level
  unit; the check stays). hard_cases.json stays until the converter is checked: the two give the same verdicts on the
  pinned lab run (labBench, A114) and on the iPhone app folder. The pin rule stays for the cases that read bench rows.
- **A21 small fragments (s001 to s056).** Each fragment with an events file becomes a unit case. The fragment kind
  becomes the case kind (missed-short-point, far-serve-not-seen, net-touch-missed, false-bounce, fault-serve, ...). The
  control fragments (s004, s005b, s014, s015, s029 to s036) become control cases: no false event and no false row.
  s051 to s056 have no labels yet: they wait for the user (A21).
- **A30 medium fragments (m001 to m004).** Integration cases. They need the user's event labels first (now only the
  mapped marks of m002 and m004).
- **score_events.py.** Its matching and tolerances are the `event` check.
- **The label page (ws/s4/events/label_events.html).** The user labels a new case there.

## 6. How a case is added

1. **Found.** A stream finds a wrong result (a journal row), or the user finds one in the review. The stream writes a
   candidate: the video, the range, the kind, what is wrong, the journal id. A candidate has no expected values.
2. **Labeled.** case_lib cuts the clip and writes fragment.json; the label page shows it; the user labels the events
   and the judgement. A label that the user gave before (iphone_truth.json, hard_cases.json, gt.json) is also valid.
3. **Filled.** The stream fills `expect` from the user labels (a fixed mapping, no judgement by the agent) and runs the
   runner for the baseline.
4. **Accepted.** The manager accepts the case into the library (one commit for each batch of cases).

A case on a test-only video (matches.json "testOnly": Misha m1113, Igor m1116) is not allowed now: the held-out sets
stay clean (the hard_cases.py guard). See question Q1.

## 7. The first 10 cases

All are on lab or iPhone videos. "Labels" names the user label that exists now; "needs" names the label that the user
must add.

| Id | Kind | Video, time (s) | Found | Expected (from the labels) | Labels / needs |
|---|---|---|---|---|---|
| NC01 | net-cord-over | m1020 4122 (net_lo) | E338 | the hitter wins the point | A110 lab row (winner); needs the net event label |
| NC02 | net-cord-late-bounce | m1020 1409 (bounce 1.8 s after the net) | E338 | the hitter wins | A110 lab row; needs the net and bounce labels |
| NC03 | net-tape-no-ball-after | m1021 920 (net_hi) | E333, E338 | the hitter wins (baseline fail: no ball data past the net) | A110 lab row; needs the net label |
| FS01 | far-serve-into-net-false-row | m1030 3433 | E333, E336 | no row (a fault only) | gt.json; check `no_row` |
| US01 | untracked-first-serve | m1020 1951 (far serve removed by serve_ball.is_return) | E336, E337 | a double fault: 2 serves, the receiver wins | A110 lab row; needs the serve labels |
| US02 | untracked-first-serve | m1021 1545 | E336, E337 | a double fault | A110 lab row; needs the serve labels |
| US03 | untracked-first-serve-tosses-only | m1020 4191 | E336 | a double fault | A110 lab row; needs the serve labels |
| US04 | first-serve-rule-guard | m1030 5084.6 (R1 lost it) | E337 | the row stays, with its winner | gt.json; regression guard for R1 |
| NL01 | net-lo-then-far-return | iPhone 1496.21, far return 1499.28 (point 9) | E351 | the row and the winner of the review | hard_cases HC06 (converted) |
| SB01 | slow-ball-stops-at-net | iPhone point 26 | E351 | the row and the winner of the review | hard_cases HC10 (converted) |

Candidates that the held-out rule blocks now: m1113 2655 and 2702 (net tape, ball over), m1113 3101 (two contacts at
the same time: the only double contact that we know), m1113 3682 (a serve fault taken as the point end), m1116 4705
(a far serve into the net), m1116 5842 (net cord). The fixed iPhone 1800 case (E337) is a good regression case when a
second untracked-serve case is needed.

## 8. Questions to the manager

- **Q1.** The only double contact and 4 net-cord cases are on Misha and Igor (held-out). Keep them out (proposal: yes;
  ask the user to label the same kinds on lab matches or on new videos), or move parts of these videos into the
  library and out of the held-out set?
- **Q2.** The inputs: the runner reads the work folders as they are and marks a changed key as stale (proposal), or
  the library keeps a frozen copy of the window slices of each input (more disk, no stale cases, but a copy can get old
  without a sign)?
- **Q3.** L3: which lab parts (for example one set of m1015 and one of m1030), and are gt.json and ends.json enough as
  their labels?

## 9. Work after an OK (small steps)

1. case/1 schema, a loader with a form check, and the converter of hard_cases.json and case_lib fragments (tests).
2. The runner with the layers judge and seen, the stale rule, and the report (tests on a tiny fixture).
3. The first 10 cases as candidates, and a label list for the user.
4. The truth_judge layer, when A161 gives its entry point.
