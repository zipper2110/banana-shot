# Check levels

The user decided this on 2026-12-17. Do not run the full regression, the
UI-flow suite, or the language and fit checks after each change. That gives
too much overhead. Use the three levels below.

Maven runs with tests take the heavy work lock
(`tools/auto-analysis/heavy_lock.py` on the `auto-detect` branch). A plain
compile and a snapshot JVM do not take it. The only exception: while the text
of the lock starts with "TIME", a compile waits too. Never wait for
free memory.

## Level 1: task check

Changed by the user on 2026-12-27: the tests run after the push, and not
before it. Reason: the time from a request to a usable `master` is more
important than a `master` with no fault. Only a release must have no fault.

The idea (the user, 2026-12-30): delivery first, then the checks. On that day
a worker followed each rule and still waited 11 of 51 minutes for GitHub
builds, and the manager held a finished screen back until the tests passed.
Both were wrong. No check stops the next part of the work or the message to
the user.

Before the push to `master` (about one minute):

- Read the diff one time. Merge the present `origin/master` into the change.
- Compile on the PC, in your own worktree, with no heavy work lock:
  `mvn -B -q -Dkotlin.compiler.incremental=true compile` (`test-compile` if
  you changed a test). The user, 2026-12-30: "they can run mvn compile locally
  and that's it. They also should do that before pushing the changes, not
  after." If the compile fails, correct it first.
- Push. Do not wait for a test, a picture or GitHub.
- Run the related test classes first only for these changes:
  - code that writes, converts or deletes the projects or the settings of
    the user;
  - data that the app sends.
  A fault there can damage real data, and a later fix does not repair it.

The worker pushes its change itself and waits for no approval (the user,
2026-12-27). Pictures of a visible change go to the manager after the push.

After the push:

- Report the push to the manager in one line, and begin the next part at once.
  The manager tells the user at once that the part is there, and says what is
  not checked yet.
- Do not wait for the workflow "Build" (`build.yml`) and do not watch it: your
  compile on the PC gave the answer. The test worker looks at it and reports a
  failure. Then correct it before all other work. A push starts only "Build": no unit tests and no UI flows
  (the user, 2026-12-28). The tests run in the daily full run (see "Test
  worker").
- If the change is visible: make one picture, and look at it.
- Send a test request to the test worker: the commit, what changed, and your
  name. Then take the next task. Do not wait for the result.
- Do not run the regression yourself. You can run the tests that you made or
  changed, and a specific test that you need for a reason.
- When the test worker reports a failure of your change, correct it at once
  with a new commit, and send a new request.
- If the app does not start, or if the correction takes more than about
  30 minutes, revert the change on `master` first.

For all tests:

- In a test, do not assert exact values from a simulated mouse drag. Take
  the expected value from the component's own pixel-to-value mapping, or
  allow one pixel of tolerance.

## Test worker

The user decided this on 2026-12-27: when more than one change is in work, the
regression runs one time after all the changes, and not after each part. One
session, the test worker, owns the regression. The user, 2026-12-28: the full
run is one time each day, not after each push.

- The regression is the workflow "Full tests" (`ci.yml`) on GitHub. One run
  tests one commit with three jobs: `windows-unit` (all unit tests on
  Windows), `windows-ui-flow` (the UI flow tests and the hotkey suite on
  Windows, in qps) and `macos` (all unit tests and the UI flow tests on one
  Mac). The job summary of `macos` shows each part.
- It runs each day at 22:43 UTC (02:43 at UTC+4) on the newest commit of
  `master`, but only when `src/`, `pom.xml`, `distribution/`, `qa/` or
  `.github/` changed after the last full run with a result. The job `plan`
  writes the reason in the summary. A push never stops a run.
- A run by hand, for one commit, branch or tag, with a choice of the parts:
  `gh workflow run ci.yml --ref master -f ref=<commit or tag>` (all parts),
  or for example `-f macos=false -f windows_ui_flow=false` (only the
  Windows unit tests). The run title shows the parts: "Full tests WUM on
  <ref>" is a full run.
- The test worker collects the requests and reads the daily run. For each
  failure it finds the change that caused it, and it reports to the worker
  of that change: the test, the error, and the commit.
- After a risky change (for example a shared model, the natives, the build,
  or a large UI change), or when the manager asks, it starts a run by hand
  with the parts that the change needs. It does not wait for the next day.
- When the `macos` job got no runner, `mac-runner-retry.yml` starts it again
  by itself: at most 4 times, and only while no newer run exists. The test
  worker does not start a Mac job again by hand. The known crash of the Mac
  test JVM (B-64) is not a failure of a change: the job then runs the other
  test classes, and it shows the crash as a warning.
- It does not correct the app. It keeps a list of the open failures, and it
  tells the manager when `master` is good.

## Level 2: periodic check

When: one time each day in which `master` got changes, or after about 5
merged UI changes. The manager starts it at a quiet time. It does not run
while the user runs a detection.

- The last daily run of "Full tests" on `master` passed.
- `mvn -B -Pui-flow verify`.
- The fit check of the Detect tab pages and the Help pages in all 11
  languages at 1280x700 (the smallest size).
- Each fault becomes a task for the owner of that area.

## Level 3: full check

When: before a release (`release-checklist.md`, section 5), and after a
large-scale change. A large-scale change is, for example, a change of a
shared model or an engine with many callers, of the fonts, the theme, the
sidebar or the layout of more than one tab. The manager decides at the
merge. If not sure, use Level 2.

Before a release, the quality has priority over the speed (the user,
2026-12-27). The changes of the version went to `master` with no approval, so
this is the point where all of them are examined:

- Make the list of all changes since the last release from
  `git log <last tag>..master`, and compare it with
  `docs/version-scope/<version>.md`. Each change that a user can see has a
  line there.
- For each line, write who looked at it in the running app, and the result.
  An open line stops the release.
- The regression of the release commit is green on Windows and on macOS. A
  job that did not run is not green.

The full check also has these parts:

- All of Level 2.
- The hotkey suite (B-88): all hotkeys on all screens, in the real window.
  It is a part of the job `windows-ui-flow` of "Full tests": the job runs all
  UI flow tests and then the suite (12 tests, about 2.5 min); the job takes
  about 7 min. Only this part:
  `gh workflow run ci.yml --ref master -f ref=<commit> -f windows_unit=false -f macos=false`.
  Read a failure with `gh run view <id> --log-failed`. A local run (only on
  a free PC, the windows take the focus):
  `mvn -B -Pui-flow verify -Duiflow.hotkeysOnly=true -Dtest=HotkeyInventoryTest -Dsurefire.failIfNoSpecifiedTests=false`.
- The fit check at all 3 sizes: 1280x700 and 1366x728 at 100 %, and
  1536x824 at 125 %. Tools: `WizardScaleSnapshotMain`,
  `ReviewOptionBSnapshotMain`, `HelpPageSnapshotMain`, and the real-app
  check `SmallScreenMain`. Use one JVM for each language, because a JVM
  keeps the fonts of its first language.
- The packaged Windows smoke test (`qa/windows/Run-UiSmoke.ps1`), if mpv,
  FFmpeg, packaging or the native UI integration changed, and always before
  a release.
