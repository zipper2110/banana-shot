# The labeled test library (A162 design note, S5, 2026-12-10)

Status: the design (E347) and the first build (E348: tools/auto-analysis/cases.py, the case files in
tools/auto-analysis/cases/). The user decisions are in gap-program.md, rows "Layer measures and test library" and
"Library workflow" (2026-12-10). The answers of the manager to Q1 to Q3 are in section 8.

## 0. The two rules of the user (Library workflow, 2026-12-10; all streams)

1. **Test first** (as in TDD). A case that the detection does badly goes into the library first: labeled by the user,
   with the baseline "fail" (status open). Then the streams search for a fix. A fix is done when its case passes and no
   other case breaks (no BROKEN case in `cases.py run`).
2. **Each new match.** Extract its useful cases into the library, the rare kinds first (net cords, double contacts,
   untracked serves, lets, unusual outs). `cases.py candidates <video>` lists the candidates of a match run: rare
   kinds, rows that differ from the user's marks, and rows where the chain doubts (section 6).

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
   `stale` for the case, not pass or fail. A stale case needs a heavy run on the run range, through the heavy work lock (detect.py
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

1. **Found.** A stream finds a wrong result (a journal row), or the user finds one in the review, or
   `cases.py candidates <video> [--bench <run> | --work <folder>]` lists it from a match run. The command gives three
   groups, rare kinds first: rare (a net touch with play after it, two shots of one player in less than 0.35 s, a short
   point), "differs from the marks" (a row with no marked point, a marked point with no row, another winner than the
   marks), and doubt (confidence level 0, or a look). A time that a library case covers is left out. A candidate
   has no expected values (status candidate).
2. **Labeled.** case_lib cuts the clip and writes fragment.json; the label page shows it; the user labels the events
   and the judgement. A label that the user gave before (iphone_truth.json, hard_cases.json, gt.json) is also valid.
3. **Filled.** The stream fills `expect` from the user labels (a fixed mapping, no judgement by the agent) and runs the
   runner for the baseline (`cases.py baseline` fills each empty baseline from a verdict that is not stale). For a
   marked point of a lab match, `cases.py add-gt <mid> <t> <id> <kind> <found> [--no-row]` makes the case from
   gt.json and ends.json. Three more builders (2026-12-10): `add-range <mid> <t0> <t1> <id> <kind> <found>` (L3: a
   row check with the winner end for each marked point in the range, and an event check with the fragment labels in
   it), `add-fragment <fragment> <id> <kind> <found>` (the labeled events of a case_lib fragment, and the marked
   points in its label window), `add-rare <video> <prefix> <found> [--bench | --work] [--dry]` (a case for each rare
   candidate that the user's labels cover: a lab match from gt.json and ends.json, the iPhone video from
   iphone_truth.json; a row that the labels do not cover gets no case). The kind of a rare case comes from the sign of
   the chain. Where the event labels cover all of the point, they decide it: "net-touch-play-after" stays only when a
   labeled net event has a shot after it, else the kind is "false-net-touch"; with no full event labels the case has
   the tag "kind not confirmed".
4. **Accepted.** The manager accepts the case into the library (one commit for each batch of cases).

A case on a test-only video (matches.json "testOnly": Misha m1113, Igor m1116) is not allowed: the held-out sets
stay clean (the cases.py and hard_cases.py guard; Q1).

## 7. The first 10 cases

All are on lab or iPhone videos. "Labels" names the user label that exists now; "needs" names the label that the user
must add. In the build, the expected judgement of the 8 lab cases comes from gt.json and ends.json (the user's point
marks and the winner end), and NL01 and SB01 keep their hard-case ids HC06 and HC10. The tag "first-10" marks them.

| Id | Kind | Video, time (s) | Found | Expected (from the labels) | Labels / needs |
|---|---|---|---|---|---|
| NC01 | net-cord-over | m1020 4122 (net_lo) | E338 | the hitter wins the point | gt.json, ends.json; needs the net event label |
| NC02 | net-cord-late-bounce | m1020 1409 (bounce 1.8 s after the net) | E338 | the hitter wins | gt.json, ends.json; needs the net and bounce labels |
| NC03 | net-tape-no-ball-after | m1021 920 (net_hi) | E333, E338 | the hitter wins (baseline fail: no ball data past the net) | gt.json, ends.json; needs the net label |
| FS01 | far-serve-into-net-false-row | m1030 3433 | E333, E336 | no row (a fault only) | gt.json; check `no_row` |
| US01 | untracked-first-serve | m1020 1951 (far serve removed by serve_ball.is_return) | E336, E337 | a double fault: 2 serves, the receiver wins | gt.json, ends.json; needs the serve labels |
| US02 | untracked-first-serve | m1021 1545 | E336, E337 | a double fault | gt.json, ends.json; needs the serve labels |
| US03 | untracked-first-serve-tosses-only | m1020 4191 | E336 | a double fault | gt.json, ends.json; needs the serve labels |
| US04 | first-serve-rule-guard | m1030 5084.6 (R1 lost it) | E337 | the row stays, with its winner | gt.json; regression guard for R1 |
| NL01 | net-lo-then-far-return | iPhone 1496.21, far return 1499.28 (point 9) | E351 | the row and the winner of the review | hard_cases HC06 (converted) |
| SB01 | slow-ball-stops-at-net | iPhone point 26 | E351 | the row and the winner of the review | hard_cases HC10 (converted) |

Candidates that the held-out rule blocks now: m1113 2655 and 2702 (net tape, ball over), m1113 3101 (two contacts at
the same time: the only double contact that we know), m1113 3682 (a serve fault taken as the point end), m1116 4705
(a far serve into the net), m1116 5842 (net cord). The fixed iPhone 1800 case (E337) is a good regression case when a
second untracked-serve case is needed.

## 8. The answers of the manager (2026-12-10)

- **Q1: keep m1113 and m1116 clean.** The rare cases there stay out. The user is asked to label the same kinds on lab
  matches or on new videos, in this order: (1) a double contact (we know only m1113 3101); (2) a net cord with the
  ball over; (3) a serve fault that the chain takes as the point end; (4) a far serve into the net that gives a false
  row.
- **Q2: the stale rule, no frozen copies.** `cases.py run` gives "stale" (not pass or fail) when the judge code
  (chain, rally_model, pipeline and the modules that they import) changed since the rows were made, when that code is
  not known, or when a stored heavy stage of an app video is not of this code (detect.py --plan). The text keeps the
  verdict "with these rows". `cases.py refresh` makes new rows: the lab rows with bench.py run --no-heldout from a
  snapshot of HEAD; an app video with the light refresh (the rallies and winners stages on the stored files, about
  20 s), and with `--yes` a range run of detect.py for each case, through the heavy work lock, when a heavy stage is stale. The
  iPhone video gets no range run (the user's rule: no new detection run of D:\IMG_0004.MOV): its cases stay stale
  while its stored heavy stages are older than the code.
- **Q3: S5 proposes 2 L3 parts** (about 13 min, 3 to 4 games each, the most user event labels): m1015 2651 to 3431 s
  (fragments s024, s036, s037: 63 labeled events, 23 marked points; it overlaps the medium fragment m001) and m1030
  3589 to 4369 s (s003, s009, s014, s026: 80 events, 29 points). The labels: gt.json and ends.json for the rows and
  winners, the small-fragment events for the seen layer.

## 9. The state of the build (E348)

1. Done: case/1, the loader with the form check and the held-out guard, the converter of the 45 hard cases, the 8 lab
   cases, the runner with the judge layer (the hard_cases checks), the stale rule, refresh, baseline, candidates, and
   unit tests (test_cases_lib.py).
2. The `event` check (the seen layer) calls score_events.match_case (S4, A160, 15c49f45). It is active when that
   commit is merged; until then it gives "skip". The format of expect.seen: the case_lib label events as they are,
   with an optional tol; the serve faults come from score_events.serve_faults (a fixed mapping).
3. The `truth_judge` check: done (E372; see section 12).
4. Next: the case_lib fragments as cases (when their labels are complete), the 2 L3 parts, and the label list for the
   user (Q1).

## 10. The library routine (manager, 2026-12-10; gap-program.md row "E345 merged")

1. **Each stream**, before it reports a head: commit tools/auto-analysis (refresh runs a snapshot of HEAD and stops if
   that folder has changes that are not committed), then from the repository root:

       D:/bananashot-lab/venv/Scripts/python.exe tools/auto-analysis/cases.py refresh && D:/bananashot-lab/venv/Scripts/python.exe tools/auto-analysis/cases.py run

   In PowerShell 5.1 (no `&&`):

       D:\bananashot-lab\venv\Scripts\python.exe tools\auto-analysis\cases.py refresh; if ($?) { D:\bananashot-lab\venv\Scripts\python.exe tools\auto-analysis\cases.py run }

   The report gives the head and the "Total" line (pass, fail, stale) and the BROKEN line. `run` exits with 1 when a
   case is BROKEN (baseline pass, now fail): that needs a manager decision before the merge.
2. **The manager** runs the same two commands on the merged head after each merge that touches chain, shot_chain,
   rally_model or the pipeline (the judge code: each such merge makes all cases stale).
3. **Time.** Normal: about 1 min (the lab bench about 50 s, the iPhone light refresh about 12 s; `run` 2 s). When the
   key of the flights code changed (ball_full, net_events and the files of the G12 flights key): the bench makes the
   lab flights again, CPU only, about 15 to 25 min for each match, the 4 matches in parallel, so about 25 min; the
   result is cached under the key (<lab>/ws/s1/bench/flights), and the next refresh is again about 1 min.
4. **Shared state.** All streams write the same state file (<lab>/ws/s5/cases/state.json; the lab entry is the last
   refresh). When another stream refreshed its head between your refresh and your run, `run` gives "stale": refresh
   again. Two refreshes at the same time are safe (the file is merged at write time; the bench takes the heavy work lock).
5. **The iPhone video** ("noRerun"): when its stored heavy stages are older than the code (ball, flights, pose), its
   cases stay stale; the light refresh does not fix that. Only `cases.py refresh --video iphone0317 --full` fixes it
   (the stale heavy stages in a lab copy, through the heavy work lock, GPU); that needs a manager decision each time (the user's
   rule: no new detection runs of D:\IMG_0004.MOV, except decided lab-copy runs).

## 11. The library growth from the labels (2026-12-10; manager order after A163)

1. **Built.** 39 new cases, 101 new checks. With the cases of the other streams, the library has 163 checks: 108 pass, 55 fail, 0 stale, none broken (rows: bench 20261210-142449-59f4a68e-cases and the iPhone light refresh). The baselines are the verdicts of now.
   - L3: L3A m1015 2651 to 3431 s (24 checks: 23 points and 1 event check with 63 labeled events) and L3B m1030 3589 to 4369 s (30 checks: 29 points and 1 event check with 68 events).
   - Rare candidates (`add-rare`, 31 cases): RA01 to RA06 (m1015), RB01 to RB08 (m1020), RC01 to RC07 (m1021), RD01 to RD05 (m1030), RI01 to RI06 (iPhone).
     - Kinds: 19 net-touch-play-after (not confirmed), 4 false-net-touch (m1030 1836, 2836, 2858, 4120: the user's events show a net stop or no net touch), 6 short-point, 2 no-row cases on the iPhone (rows that the user deleted).
     - Not covered: the iPhone row 5545 s (after the last clip).
   - Fragment cases: SC01 to SC04, serve net cords (s025, s040, s046, s050). LT01 is the labeled let (s038). It overlaps HC01 and HC02 but adds the event check.
2. **Event checks.** Most event fails are serve-fault matches ("fault None, label False") and serves that the detection did not see. S4's change of the lab flights in event_verdict can move these verdicts: then update the baselines (FIXED or BROKEN).
3. **Kinds with no labeled example yet (for the user's labeling list).**
   - (1) A double contact: none on the lab or the iPhone video, and no candidate (only m1113 3101, held out).
   - (2) A net touch in a rally with play after it: all labeled net cords are at serves. 23 candidates wait for event labels on the label page:
     - m1015 937.7, 1980.6, 2869.7, 3009.0, 3098.5, 3552.9.
     - m1020 3000.8, 3148.7, 3507.9, 3792.2, 4520.3, 4584.2.
     - m1021 893.3, 1678.4, 3751.0, 5010.0, 5967.2, 6677.6.
     - m1030 2077.0.
     - The iPhone points 42 (2501), 69 (3407), 91 (4149), 127 (5397).
   - (3) A net cord that goes over and wins the point: NC01, NC02 and NC03 have the row checks; their net and bounce events have no labels.
   - (4) A serve fault that the chain takes as the point end: no lab example (only m1113 3682, held out).
   - (5) A far serve into the net that gives a false row: FS01 (m1030 3433) needs its serve and net labels (m1116 4705 is held out).
   - (6) A let: one labeled let (s038, m1030 1646.9). The let of s008 (m1020 1495.1) is only a note, and its events were removed. A label of it gives a second example.
   - (7) Untracked first serves: US01 to US03 need their serve labels.

## 12. The truth_judge cases (E372, 2026-12-10)

- The check `{"type": "truth_judge"}` calls `truth_judge.match_case(case)` (S3, A161). The case gives `fragment`,
  `range.eval` (one marked point) and `expect.judge.winner` ("near" or "far", from ends.json).
- The check reads no stage output, so it is never stale.
- A check with `"hold": "<text>"` gives skip. The report lists it under "Held". Use it for a label conflict that waits
  for the user.
- `cases.py add-judge <prefix> <found> [--hold MATCH:T TEXT]` makes a case for each marked point that is fully in a
  label window.
- The 66 cases TJ01 to TJ66 all pass. TJ29 and TJ30 (m1021 s006, 4536.8 and 4569.1) were held: the labels showed a
  far double fault, but the marks gave the point to the far server. The user decided (2026-12-10): the labels are
  right. The marks of the lab truth now give both points to the near player, and the 2 cases expect "near".

## 13. The Rough mode (E373, 2026-12-10; A164)

- A case can have `"mode": "rough"` or `"mode": "precise"`. The default is precise.
- Precise: the rows of the full detection (the bench rows of a lab match, the light refresh of an app video).
- Rough: the rows of detect.py with ballPass off. That is the base rally model and chain.segments with no flights.
- The runner makes the Rough rows itself, with `cases.py _rough <video> <out> [--work <folder>]` in a new process.
  A lab training match uses its fold model (LOMO). An app video uses the stored features of its work folder.
- The rows are kept in `D:/bananashot-lab/ws/s5/cases/rough/<video>.json`. The runner makes them again when the judge
  code, the work folder or a model file changes.
- An app video is stale when the light refresh found stale heavy stages.
- The report gives the count of the checks in each mode.

## 14. The first integration case (L2; E392, 2026-12-12)

- **Source.** The user's m001 labels (m1015 43:06 to 53:34, 206 events, 19 marked points, an end change; S4 E379).
  m002 to m004 have no event labels yet.
- **Builder.** `cases.py add-integration <fragment> <id> <found> [--hold T TEXT]`. Level "integration", kind
  "games-sequence". One "row" check for each marked point that is fully in the label window, and one "event" check
  with all the labeled events of the window.
- **New fields of a row check** (optional; `SEQ_FIELDS`; L2 tests a sequence, not one point):
  - `serverNear`: the server end. The last serve of the point that is no fault (label_faults.infer_faults of the user's
    serve labels).
  - `server`, `winner`: the players "P1" or "P2" (ends.json nearPlayer and gt.json outcome). They test the end change
    and the serve order.
  - `fault`: a first-serve fault before the serve in play (true or false). There is no field when a serve of the point
    is "unsure".
  - A wrong field makes the check fail. The text names each wrong field, for example "server P2 (labels P1)".
- **Hold.** Any check with `"hold": "<text>"` gives skip (before: only truth_judge). L2A holds the 4 points with the
  E379 doubtful labels that wait for the user: 43:25.557, 43:40.838, 45:45.451 (the 45:58 point), 48:26.892 and 49:06.019 (page times).
- **L2A** (cases/games-sequence/L2A.json): 19 row checks (5 held) and 1 event check. The faults and the servers are
  the same as the S4 compare (ws/s4/m001/compare.py). The baselines are empty: they are filled at the next library
  refresh (A177), because the judge code changed after the last bench run.

## 15. More L2 and the first single-event L1 cases (E393, 2026-12-12)

- **Player names.** P1 of the marks can be the player that the detection calls P2 (the lab measure of identity.py
  allows that too). The runner chooses one swap for each case: the choice with the most agreement of the server and
  winner fields over the row checks that are not held (`name_swap`; a tie: no swap). The text of the check says
  "names swapped".
- **Marks only (L2).** A medium fragment with no event labels (m002 to m004) gives an L2 case from the user's point
  marks. The server end is ends.json "serverNearRules" (the tennis rules on the marks; it agrees with the serve labels
  on all 19 points of m001). Such a case has no fault field and no event check, and the tag "marks only".
  - L2B m1020 (m002, 16 points), L2C m1021 (m003, 18 points), L2D m1030 (m004, 20 points).
- **Fault serves (L1).** `cases.py add-faults <fragment> <prefix> <found> [--hold T TEXT]`: a unit case for each
  labeled first-serve fault of a fragment (label_faults.infer_faults; an "unsure" serve gives no case). Checks: "fault"
  from 1 s before to 1.5 s after the serve, and "event" with the labeled events from the fault serve to the next serve.
  - MF01 to MF06 from m001: 4 net stops (48:19.7, 49:17.7, 50:35.1 near; 51:36.4 far) and 2 bounces out (51:58.4
    far, 53:09.5 near). None of them is at a doubtful place.
  - Fixed by A178 (E396; was a known miss, E394): MF04, the far serve at 51:36.4 (into the net) was not seen as an event. Its fault check passes
    (the chain fault candidate is the serve event 51:36.1, A172), but the seen layer has no serve that matches the
    label; its event check fails.
- **Baselines.** Empty until the next library refresh (A177).

## 16. Held-out benchmark cases (S4, 2026-12-17; gap-program.md row "New case: VARONES MUCELLI broadcast")

- **What.** A benchmark case is a "case/1" file in `tools/auto-analysis/benchmarks/<kind>/<id>.json`. It has the
  form of a library case, but it is not in `cases/`: `cases.py run` and the library averages do not read it. The
  field "use" says what the case is for (a held-out test, or training data). The user decides it.
- **Truth.** The user's own review of an app project, not labels by eye: a "row" check for each reviewed point (the
  user's start and end) and a "no_row" check (the run row start +- 2 s) for each run row that the user declined.
  The field "open" lists the review items that the user did not resolve; they have no check.
- **Runner.** `python benchmark.py [--case <id>] [--rows <result.json>] [--json <file>]` gives recall, precision
  (the rows in the eval range that match a point), the start and end errors (row -/+ 0.5 s, the import pad, against
  the user's bounds; a case gives its import pad in "run"."pad"), and BROKEN/FIXED against the baseline. Default rows: the stored run ("run"."rows"). For a new
  run, give its result.json. Test: `test_benchmark.py`.
- **BC01** (`benchmarks/broadcast/BC01.json`, video "varones720"): the VARONES MUCELLI project of the user. A 10 h
  public court stream, 1280x720, 30 fps, video 253 kbit/s, a high camera behind one end, broadcast overlays. Tags:
  broadcast, low bitrate, 720p, high camera. Mode rough (the app run: CPU, onnx-rough-1, basedelta, ballPass off).
  - Use: training data since 2026-12-17 (the user; the S3 retrain), and a stress case, not a target. It was a held-out
    benchmark before.
  - The truth covers only 1683-8107 s: 104 points (99 from the run, 5 added by hand) and 46 declined rows.
  - Open: 2 rows that the fault rule removed are not resolved (3798-3804 s, 5713-5718 s); 2 possible points of the
    review are not resolved (the app does not store their times).
  - The score box of the range names other players (S. SOLANILLA, C. ALVARADO) than the file name: the stream has
    more than one match. The players change shirts.
  - Baseline (the app run of 2026-12-17): recall 95.2 % (99 of 104), precision 67.8 % (99 of 146 rows); start error
    within 1 s 87 %, end error within 1 s 80 %; 6 starts and 16 ends more than 3 s off.
  - The kind of each false row and miss: D:/bananashot-lab/ws/s4/varones/measure/kinds.json (from the data and frame
    sheets). The largest kinds: between points 17, changeover or set break 13, fault serve 8, set break with court
    sweeping and watering 6, long point split 2. Misses: 2 with no signal, 1 short point, 1 row removed by the fault
    rule, 1 bound (overlap under 50 %).
- **BC02** (`benchmarks/broadcast/BC02.json`, video "varones720"; S4, 2026-12-18; gap-program.md row "New case BC02:
  second VARONES match"): the second match of the same stream. The user ran the detection on the Mac (r2, master of
  2026-12-17; Rough mode, ballPass off) and reviewed all 158 rows. Use: the held-out test of the BC01 retrain
  model against r2; not training data.
  - The truth covers only the match range 15095.267-23310.653 s (4:11:35-6:28:31): 122 points (all from the run; one
    of them is a possible point that the user kept) and 37 declined rows. The import pad of this run is 1.0 s.
  - Open: 1 possible point (5:39:54-5:40:00, prob 0.06) that the user did not add and did not decline (no check);
    2 points with no winner in score.json (5:07:29, 5:40:33; no effect on the row checks).
  - Baseline (the Mac run): recall 99.2 % (121 of 122), precision 76.6 % (121 of 158 rows); start error within 1 s
    95 %, within 2 s 95 %; end error within 1 s 88 %, within 2 s 89 %; 4 starts and 10 ends more than 3 s off.
  - The miss is the kept possible point at 4:43:48 (a rule removed its row). At 6:09:16 the user made one point of
    two rows and declined the second row.
- **BC03** (`benchmarks/doubles/BC03.json`, video "set2"; S4, 2026-12-18; the manager's task "a new truth case from
  the author"): the user's project "Set 2" on this PC. A doubles match at night under floodlights, 1920x1080,
  59.94 fps, 24:37; the camera is behind one end. The run: r3 (model d228e62ed3f3), Rough mode, ballPass off, import
  pad 0.5 s. Use: held-out benchmark; not training data.
  - The truth covers only the review range (the trim) 59.122-1435.69 s: 39 points (all from the run; none added by
    hand) and 2 declined rows. No rows removed by a rule, no possible points, no open items.
  - Baseline: recall 100 % (39 of 39), precision 95.1 % (39 of 41 rows); start and end within 1 s 100 % (the user
    moved no bound).
  - The 2 declined rows (0:19:39 and 0:19:50) are a mistake of the players: at 3-0 in points of game 6 the near
    server serves from the deuce side, and the score gives the ad side (frames 1179-1193 s). The row 0:19:39 has the
    detected side deuce, so the app shows a side disagreement there, and it is right. The final 39 points have no
    side disagreement and no same-side gap row.
  - r2 against r3 (S3, E495; the app Rough run on the same cache, only the rally model changed): r2 (63348c007fcb)
    found 39 of 39, 40 rows, 1 false (precision 97.5 %), start within 1 s 95 %, end within 1 s 100 %; it has no row
    at 0:19:39 (the declined wrong-side serve). r3 (d228e62ed3f3): the baseline above; the S3 run gives exactly the
    rows of the user run. The truth bounds are the r3 rows, so the bound numbers favor r3.
- **BC04** (`benchmarks/doubles/BC04.json`, video "set3"; S4, 2026-12-18; the manager's task "a new truth case"):
  the user's project "Set 3" on this PC. A doubles match, 1920x1080, 59.97 fps, 31:18 (.mov); a low camera behind
  the near baseline. The run: r3 (model d228e62ed3f3), Rough mode, ballPass off, import pad 0.5 s. Use: held-out
  benchmark; not training data.
  - The truth covers only the review range (the trim) 47.891-1732.913 s: 47 points (all from the run; none added by
    hand) and 2 declined rows (0:05:59-0:06:04, prob 0.30; 0:15:24-0:15:32, prob 0.82). No rows removed by a rule,
    no possible points, all points have a winner.
  - Baseline: recall 100 % (47 of 47), precision 95.9 % (47 of 49 rows); start and end within 1 s 96 %, within
    2 s 96 %. The user moved 4 bounds: 2 starts later (0:13:02 by 6.1 s, 0:27:35 by 5.7 s) and 2 ends sooner
    (0:15:42 by 4.7 s, 0:28:07 by 13.1 s).
  - Serve: the serve step found the court on 5 of 49 rows and gave no sure serve; no row has a server end or a
    serve side. The server truth is only one server mark in score.json (the first point, 0:01:01: P2 serves
    first); no ends answer. With the score rules (doubles, serve turns), the server of each point follows from the
    mark and the score.
