# Check levels

The user decided this on 2026-12-17. Do not run the full regression, the
UI-flow suite, or the language and fit checks after each change. That gives
too much overhead. Use the three levels below.

All Maven runs take the heavy work lock (`tools/auto-analysis/heavy_lock.py`
on the `auto-detect` branch). A snapshot JVM does not take it. Never wait for
free memory.

## Level 1: task check

Changed by the user on 2026-12-27: the tests run after the push, and not
before it. Reason: the time from a request to a usable `master` is more
important than a `master` with no fault. Only a release must have no fault.

Before the push to `master` (about one minute):

- Read the diff one time. Merge the present `origin/master` into the change.
- Push. Do not wait in the queue of the PC for a compile, a test or a picture
  (2026-12-27: a finished change waited 26 minutes in that queue, only for
  compiles).
- If the queue is free, you can compile first
  (`mvn -B -Dkotlin.compiler.incremental=true test-compile`).
- Run the related test classes first only for these changes:
  - code that writes, converts or deletes the projects or the settings of
    the user;
  - data that the app sends.
  A fault there can damage real data, and a later fix does not repair it.

The worker pushes its change itself and waits for no approval (the user,
2026-12-27). Pictures of a visible change go to the manager after the push.

After the push:

- Look at the workflow "Build" (`build.yml`) of your commit. It compiles each
  push, and a newer push does not stop it. If it fails, correct it at once, or
  revert your commit. The manager tells the user to pull only a commit with a
  green "Build".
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
session, the test worker, owns the regression.

- The regression is: `ci.yml` and `ui-flow-qps.yml` (UI flow tests and
  hotkeys on Windows), on GitHub. `ci.yml` has the job `build-and-test` (all
  unit tests on Windows) and the job `macos` (all unit tests and the UI flow
  tests on macOS, on one Mac). A push to `master` starts them.
- A newer push stops the older Windows jobs. The `macos` job of a newer push
  waits until the older `macos` job ends, and does not stop it: a stopped
  Mac job gives no result. A newer push replaces a `macos` job that waits.
  Thus the run of the newest commit covers all changes.
- The test worker collects the requests. When no push came for about
  10 minutes, or when the manager says so, it reads the result of the newest
  commit that has runs (a `[skip ci]` commit has none).
- For each failure it finds the change that caused it, and it reports to the
  worker of that change: the test, the error, and the commit.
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

- The last CI run on `master` passed.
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
  Run it on GitHub: `gh workflow run ui-flow-qps.yml --ref master`. The
  workflow runs all UI flow tests and then the suite (12 tests, about
  2.5 min); the full run takes about 7 min. Read a failure with
  `gh run view <id> --log-failed`. The workflow also runs after each push
  to `master`. A local run (only on a free PC, the windows take the focus):
  `mvn -B -Pui-flow verify -Duiflow.hotkeysOnly=true -Dtest=HotkeyInventoryTest -Dsurefire.failIfNoSpecifiedTests=false`.
- The fit check at all 3 sizes: 1280x700 and 1366x728 at 100 %, and
  1536x824 at 125 %. Tools: `WizardScaleSnapshotMain`,
  `ReviewOptionBSnapshotMain`, `HelpPageSnapshotMain`, and the real-app
  check `SmallScreenMain`. Use one JVM for each language, because a JVM
  keeps the fonts of its first language.
- The packaged Windows smoke test (`qa/windows/Run-UiSmoke.ps1`), if mpv,
  FFmpeg, packaging or the native UI integration changed, and always before
  a release.
