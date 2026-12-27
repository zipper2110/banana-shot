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

Before the push to `master` (a few minutes):

- Merge the present `origin/master` into the change.
- Compile the app and the tests (`mvn -B test-compile`). A `master` that does
  not compile stops the user.
- If the change is visible: make one snapshot of the changed page.
- Run the related test classes first only for these changes:
  - code that writes, converts or deletes the projects or the settings of
    the user;
  - data that the app sends.
  A fault there can damage real data, and a later fix does not repair it.

After the push:

- CI (`ci.yml`) runs the full unit suite (about 5 min on Windows), and
  `ui-flow-qps.yml` runs the UI flow tests and the hotkey suite (about
  7 min). A local run of the same tests is not necessary.
- The worker that made the change looks at the results and corrects a
  failure at once, with a new commit. The task is complete when the Windows
  runs pass.
- If the app does not start, or if the correction takes more than about
  30 minutes, revert the change on `master` first.
- Run a test on the PC only to find the cause of a failure, or for a test
  that CI does not have. Then run only the necessary classes.
- A Mac job that got no runner is not a failure of the change. Level 3 needs
  a Mac run that passed.

For all tests:

- In a test, do not assert exact values from a simulated mouse drag. Take
  the expected value from the component's own pixel-to-value mapping, or
  allow one pixel of tolerance.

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
