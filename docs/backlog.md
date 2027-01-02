# Backlog

This file lists the open work. For the steps of a release, see
`release-checklist.md`.

When item is done, move it under 
`docs/version-scope/<upcoming-release-version-number>.md` file.

When an item closes without the work, move it to `backlog-closed.md`, and
write the reason.

The work for the paid version is in `backlog-paid.md`.

### B-42 Manual checks after the first release

- Moved from B-26 check 2 and E11-S2 (proxy) and from E11-S1 (sleep) on
  2026-10-06. The author postponed them to after the first release.
- Decided on 2026-11-03: the release 1.4.0 (the first macOS release) does
  not wait for these checks on a Mac. Do them later, on Windows and on a Mac.
- Sleep (E11-S1): on a laptop, start the app, sleep for 10 minutes, and
  wake it. The log shows a run time that includes the 10 minutes.
- Set a manual proxy in Windows (for example a local Fiddler or mitmproxy),
  with analytics on. Start the installed app. The proxy shows the request
  for the rules file and the analytics request. Remove the proxy setting
  after the check.
- TLS inspection (S-12 of `docs/licensing/expiry-scenarios.md`): use
  mitmproxy with its root certificate only in the Windows store. The app
  gets the rules file through the proxy. Remove the proxy setting and the
  certificate after the check.
- Done when: the three checks pass with a released build.

### B-33 Replies to feedback inside the app

- Option C of B-8, decided on 2026-10-03. The author can reply to a report
  in the app. The user does not need to give an email address.
- The app keeps the `report_id` of each sent report. It checks the Worker
  for replies and shows a badge when a reply is available.
- The author can mark a report as fixed in a version. The app shows "Fixed
  in version X" after the update.
- Each report needs a secret that only the app knows. Without it, a person
  who knows a `report_id` must not read the replies.
- Do this after B-8 (`docs/feedback/b-8-tasks.md`).

### B-34 Social media accounts

- Decided on 2026-10-03: after the first release. Show the accounts in the
  app (the Contact and About pages in More) and on the landing site (B-10).
- Make the accounts only when the app name is final. Use the same name on
  all platforms.
- Most users are in Europe and the USA. Some are in Latin America and Asia.
  The analysis of 2026-10-03 (not decided):
  - YouTube: yes. It is the main place for tennis video in all regions. Use
    it for how-to videos, release videos, and match highlights.
  - Instagram: yes. It is strong in Europe, the USA, Latin America, India,
    and Southeast Asia. Use it for short clips made with the app and for
    direct messages.
  - Facebook page: optional. Meta Business Suite can copy the Instagram
    posts to it. It reaches older club players and Latin America.
  - TikTok: later, when there is time to make clips often. It is blocked in
    India.
  - WhatsApp channel: later, if many users are in Latin America. A channel
    is one-way, so use it for announcements such as "Fixed in 1.2".
  - Discord: later, at about 100 active users. It needs moderation.
  - Reddit (r/10s): take part, but do not show it as an account.
  - Not useful: X, Threads, Bluesky, LINE, KakaoTalk, WeChat.
- Each account that the app shows is a promise to answer messages there.
  Start with few accounts.
- The in-app feedback form of B-8 stays the main way to report a problem.
  Direct messages cannot attach the log.
- The icon pack of the app (Material2) has no brand logos. Use SVG files
  (JSVG) or an icon pack with brand icons.

### B-11 Localization

- Translate the user interface into more languages.
- The plan is in `docs/localization/b-11-localization.md`.
- The work has 8 epics (E1 to E8). Each epic has its own file with its
  tasks in `docs/localization/` (see "Epics" in the plan).

### B-13 macOS

- Target: 1.4.0, the first release with the macOS version (decision of the
  author on 2026-11-03).
- Build, package, and test the app on macOS.
- The list of changes is in `docs/macos/b-13-macos.md`.

### B-64 Intermittent JVM crash in the macOS CI job

- Added on 2026-11-03. It does not block 1.4.0 (decision of the author).
- The job `macos-test` of `ci.yml` (macOS 15, JDK 25) crashes in about 1
  of 3 runs: 13 of 37 runs from 2026-11-02 to 2026-11-03. The JVM stops
  with SIGSEGV in `objc_msgSend` (`libobjc.A.dylib`). Surefire then
  reports `OverrideScoreDialogTest` as the crashed test. Re-run the job
  to get a green result.
- It did not crash on the M1 test Mac (macOS 27.2, JDK 27) in 28 runs.
- The order of the test classes is the same in all 37 runs. The crash is
  always in class 21, `OverrideScoreDialogTest`. It is the first class
  after `ComponentNameContractTest` (class 2) that makes a native window.
  Later window tests (for example `SwingApplicationFactoryTest`) do not
  crash.
- The stack (run 41706359520, 2026-11-03, the first crash after eaac20d):
  the crashed thread is "Java2D Queue Flusher", in
  `sun.java2d.metal.MTLRenderQueue.flushBuffer` →
  `-[MTLContext pullCommandBufferWrapper]` → `objc_msgSend` (SIGSEGV,
  SEGV_ACCERR). Thus the crash is in the Metal pipeline of Java2D (JDK
  25.0.5), not in the code of the app or of the tests. The runner is a
  virtual Mac ("VirtualMac2,1", macOS 15.8.2) with a virtual GPU.
- The earlier hypothesis (the global state of `MacIntegration.install`
  from `ComponentNameContractTest`) is not supported by the stack.
- Risk for users: the app uses the same Metal pipeline. No crash on a real
  Mac is known (28 local runs on the M1 test Mac, and the manual checks).
  The crash can be special to the virtual GPU of the runner.
- Next steps: look for a JDK bug about `MTLRenderQueue.flushBuffer` and
  `pullCommandBufferWrapper`, and check if a newer JDK fixes it. For CI
  only, try `JAVA_TOOL_OPTIONS=-Dsun.java2d.metal=false` in the job
  `macos-test`, if the JDK 25 still has another pipeline on macOS.
- Found on 2026-12-09: the job `ui-flow-macos` of "UI flow on macOS" has
  a similar symptom. Since 2026-11-19, it fails in most runs on `master`
  (for example 9 of the 10 runs on 2026-12-08). All tests pass, and then
  failsafe says "There was a timeout or other error in the fork".
- Cause of the `ui-flow-macos` failure (2026-12-09): it is not a JVM
  crash, and it is not the Metal problem of `macos-test`. It is the fork
  timeout of the `ui-flow` profile in `pom.xml`
  (`forkedProcessTimeoutInSeconds` = 180). This limit is for the full
  fork, because all UI flow classes run in one JVM. The proof:
  - In run 48161099595 (attempt 2), the fork started at 21:28:57 and
    Maven stopped it at 21:31:58. The `.dump` file says "Killing self
    fork JVM. Received SHUTDOWN command from Maven shutdown hook", and
    `failsafe-summary.xml` has `timeout="true"`. No `hs_err` file.
  - Passing runs needed 165 to 177 s for the fork. Failing runs stopped
    at 180 s, in the last class `AssertJSwingCompatibilityUiFlowIT`.
    The slow classes are `ExportConfigurationUiFlowIT` (41 s),
    `ApplicationShellUiFlowIT` (29 s), and `AllWindowsUiFlowIT` (29 s).
- Fix (commit eb0e3298): the fork timeout of the `ui-flow` profile is now
  600 s. The job limit of 45 min still stops a fork that does not end.
- Result: on 2026-12-09, 5 of 5 runs of `ui-flow-macos` on eb0e3298
  passed (runs 48170042161, 48170052643, 48170063984, 48170071287,
  48170077764). The fork needed 172, 190, 195, 193, and 188 s. Thus 4 of
  these 5 runs fail with the old limit of 180 s. The `ui-flow-macos`
  part of B-64 is done. The `macos-test` crash stays open.
- 2026-12-18: the crash came back in run 50305512446 (2 attempts, both in
  `OverrideScoreDialogTest`): SIGBUS in `realizeClassWithoutSwift`
  (`libobjc`), thread "Java2D Queue Flusher", JDK 25.0.5.1. The try: the
  job `macos-test` sets `JAVA_TOOL_OPTIONS=-Dsun.java2d.metal=false`
  (CI only). Result: run 50307467051 (2 attempts): no crash, 2754 tests
  ran, but `InstanceLockTest` failed 2 times, because the "Picked up
  JAVA_TOOL_OPTIONS" line went into the output of its probe process. The
  option now goes only to the test JVM (`-Dsurefire.extraArgLine` of
  `pom.xml`). Result: run 50311206513 passed 1 attempt: 2754 tests, no
  failure, no crash, and all 387 test classes ran with
  `sun.java2d.metal=false`. The other 2 attempts were cancelled before
  the tests (a newer push). Open until 10 runs in a row pass.
- 2026-12-24: the crash also comes with `sun.java2d.metal=false`, so this
  option is not a fix. Run 51591731373 (branch `s3/hotkeys-mac`), attempts
  2 and 3: SIGSEGV in `objc_retain` (`libobjc`), thread "Java2D Queue
  Flusher", in `sun.java2d.opengl.OGLRenderQueue.flushBuffer` →
  `OGLSD_Flush` → `+[ThreadUtilities performOnMainThreadWaiting:block:]`,
  JDK 25.0.5.1, again in `OverrideScoreDialogTest`. Runs with the same
  runner image, the same JDK, and the same class order passed on the same
  day (`e4438723`: no crash; `d434bf71`: 2986 tests, green). Two different
  pipelines crash at the same place, so the cause is probably not in Metal
  alone (not proven).
- 2026-12-28: the crash blocks the check before the release of 2.1.0. The
  test worker saw it 4 times on this day (1d2f4fbd, ffe97d41, 737b51ea,
  ebc2bee9): exit code 134 in `OverrideScoreDialogTest` after 405 tests,
  so the other classes did not run. Attempt 2 of ffe97d41 passed (3211
  tests). The stack of run 52282428899 (attempt 1, job 161685746129):
  SIGSEGV in `objc_retain`, from `_Block_copy` in
  `+[ThreadUtilities performOnMainThreadWaiting:block:]`, from `OGLSD_Flush`
  in `OGLRenderQueue.flushBuffer`, thread "Java2D Queue Flusher", 48 s after
  the start of the JVM. `OGLSD_Flush` gives the layer of the current
  destination surface to a block for the AppKit thread. The retain of that
  layer crashes, so the layer was probably already released (not proven).
- Probable cause (not proven): each test of `OverrideScoreDialogTest` makes
  an `OverrideScoreDialog`. Its constructor calls `pack()` (a native window
  with a layer, not shown), and the test disposes it at once. Ten such
  windows come and go in less than a second. The flusher thread can then
  flush to the surface of a window whose layer the dispose released. This
  is a race in the JDK (25.0.5.1), not in the code of the app: the stack has
  no frame of the app. No JDK bug with this stack was found (searched
  bugs.openjdk.org: the related Queue Flusher crashes JDK-8146238,
  JDK-8244818 and JDK-8262750 have other triggers). In the app, a dialog
  stays on the screen for some seconds before its dispose, so the race is
  much less probable there. No crash on a real Mac is known.
- Change (2026-12-28): the job `macos-test` runs
  `.github/scripts/macos-unit-tests.sh`. After a crash, it runs the classes
  that did not finish (also the crashed class) in a new JVM, at most 3 tries
  in all. Each crash gives a warning on the run and a line in the job
  summary. The step is green only when the last try ends with no crash and
  no report has a failure or an error. The summary gives the count of the
  classes and the tests. The Windows job and `pom.xml` do not change. The
  job also shows the thread list and the events of an hs_err file.
- Result (2026-12-28): CI run 52351553042 (b8547625, the same app code as
  96b69e82), job `macos-test` 161920231231, green. Try 1 crashed (exit code
  134) in `OverrideScoreDialogTest` after 405 tests. Try 2 ran the other
  classes: 2806 tests, no failure. The summary: 434 classes, 3211 tests, 0
  failures, 0 errors, 44 skipped, in 2 tries. 405 + 2806 = 3211, the count
  of ffe97d41. So the job gives a full result also after a crash.
- Change (2026-12-29): the crashed class ran first in the next try. On
  auto-detect, DetectWizardFitTest crashed in 3 of 3 tries, and only 31
  classes ran. Now the next try runs the other classes without the crashed
  class. Then each crashed class runs alone in its own JVM, last. If it
  crashes again, the job is red and names it, but all other classes have a
  result. The summary names each class that crashed, also when it passed
  alone. `.github/scripts/macos-unit-tests.test.sh` (in the job
  `windows-unit`) tests the script with a fake Maven. A small Maven project
  with surefire 2.22.2 and a made-up class that always crashes gave the
  same result on a PC.
- The crash data of this job (hs_err_pid2899.log) has the same stack as
  run 52282428899: `objc_retain` from `OGLSD_Flush`, thread "Java2D Queue
  Flusher", 46.7 s after the start of the JVM. The thread list: at the
  crash, "AWT-EventQueue-0" was in native code, and the "AppKit Thread" was
  blocked. This agrees with the probable cause (the event thread works on
  a native window while the flusher flushes), but it does not prove it:
  the hs_err file has no stack of the event thread. The last 20 JVM events
  are thread starts and ends up to 40.3 s, so they do not show the moment
  of the crash. The cause stays not known.
- 2026-12-28: the job `macos-test` of `ci.yml` and the job `ui-flow-macos`
  of "UI flow on macOS" are now one job `macos` in `ci.yml` ("Full tests",
  one time each day or by hand, not after each push). It asks for one
  Mac for each push, not two. The unit tests run first, on the default
  screen. The UI flows run also when the unit tests fail, with the Metal
  pipeline and with no new compile. The job summary shows each part. The
  reason: in the last 90 runs (25 to 28 December), 40 of 204 Mac jobs got
  no runner. `mac-runner-retry.yml` now starts such a job again (at most 4
  times, only for the newest run of `master`).
- Done when: the cause is known and fixed, and the job passes 10 runs in
  a row.

### B-45 Padel improvements

- The baseline is the padel support of the first release with padel
  (B-14, done on 2026-10-10). `padel.md` describes the baseline.
- The tasks P-1 to P-7 are in `padel.md`, section "Improvements".
- P-7 (site and FAQ) is done (2026-11-04). Do P-6 (Spanish) with B-11.

### B-43 Padel Americano events

- Decided on 2026-10-08: a separate item. The author does not know yet what
  users need.
- The app has one Americano match for each project (structure
  `TOTAL_POINTS`, see `padel.md`). Each team serves 2 or 4 points in a row.
- Open questions:
  - Serve turn: organizers use 2 or 4 serves before the serve goes to the
    other team. Some events rotate by player, not by team. Are 2 or 4
    points for each team sufficient?
  - Events: an Americano or Mexicano event has many short matches with
    different partners. The points belong to each player, and a
    leaderboard shows the winner. Do users need one video with many
    rounds, with the points of each player?
  - Draw: a draw shows the equal points. Nothing on the scoreboard or in
    Stats says "Draw".

### B-49 A match from several video files

- Let a project use several video files of one match, one after the other.
  Action cameras and some phones split a long recording into several
  files. Now a project uses one video file, so the user must join the files
  first with another tool.
- The site does not tell about this limit now (decided on 2026-10-18). When
  the feature is done, add it to the FAQ answer "Can I use a video from any
  phone or camera?" (`site/public/faq/index.html`, `#any-camera`).
- Decided on 2026-11-17: the FAQ answer has the sentence about several
  files now. Deploy the site only after the app release with B-49.
- Decided on 2026-11-17: the files make one continuous timeline. The
  points, replays, comments and adjustments keep their times on this
  timeline. The export uses the ffmpeg concat filter, not the concat
  demuxer. Each kept segment opens the file that contains it. A segment
  that crosses a file boundary becomes two inputs.
- Decided on 2026-11-17: the feature supports only files with the same
  format (codec, resolution, frame rate and audio). The app compares the
  files when the user adds them. If the files are the same, the app shows
  no warning. If they are different, the app warns the user: the app does
  not support different files yet, and some features can work
  incorrectly. The warning asks the user to request the support for their
  case through the feedback form.
- Changed on 2026-12-28 (B-100): a different frame rate or sound is
  supported and gives no warning.
- Decided on 2026-11-17: the author tests the feature with their own
  videos, then releases it. The user who asked for it (DJI camera) checks
  it with their files. If it does not work, the author asks that user for
  the files.
- Decided on 2026-11-17: the feature is in the free version.
- Decided on 2026-11-17: the "New project" dialog sorts the selected files
  by file name. Then the user can move a file up or down in the list.
- Decided on 2026-11-17: the file list is fixed after the user makes the
  project. The user can only find a missing file again.
- Decided on 2026-11-18: the "New project" dialog has an "Add videos"
  button under the video. It adds the selected files at the bottom of the
  list. The files can be in different folders. The dialog sorts each new
  selection by file name, and does not add a file that is already in the
  list. The file chooser opens in the folder of the last file. With one
  file, the button next to the path is "Change video": it replaces the
  file. This replaces the decision that the dialog sorts all files by name.
- Decided on 2026-11-18: a project of several files shows "N videos" and a
  list button in the projects table and on the current project card. The
  button opens a popup with all paths in play order. A missing file shows
  in red. The rename dialog also shows the read-only list of the videos.
- Decided on 2026-11-18: the VIDEO track of the Points timeline shows one
  block for each file of a project of several files, with the number and
  the name of the file. A replay cuts a block into parts. The name goes in
  the widest part, and the app shortens the name when the part is too
  short. The ruler has a tick and the start time at each file boundary,
  and a dashed line goes down through all tracks. There is no tooltip for
  the files. A project of one file shows the video track as before.
- Decided on 2026-11-17 (implementation): the project file keeps the list
  of files (`sourceVideos`, with the start and the length of each file).
  The preview plays an mpv EDL file (`source.edl` in the project folder)
  that the app makes from this list. The format probes read the first
  file. The end of the video is the end of the last file.
- Decided on 2026-11-17 (implementation): the format warning shows after
  the project opens. Its "Send feedback" button opens the feedback form
  with the topic "Idea" and the formats of the files in the message.
- Decided on 2026-11-17 (implementation): when the user finds one missing
  file, the app also finds the other missing files with the same names in
  the same folder. Then the app asks for each file that is still missing.

### B-52 Add comment during a replay

- Postponed from B-50 on 2026-10-26. Do it after B-50.
- "Add comment" should work during a replay. It needs a concept first.

### B-55 Lightweight scoreboard style

- Add a new scoreboard style with no background. The texts have an outline,
  so that they stay clear on a light or a dark video.
- Keep the other parts to a minimum. The existing "Minimal" style still has
  a background panel, so the new style is a different style.
- Done when: the user can select the style on the Points tab, and the export
  shows it with no background.

### B-56 Show the scoreboard only after each point

- Add a scoreboard option: show the scoreboard only after each point, not
  during the whole video.
- The scoreboard comes in with an ease-in animation (for example a fade)
  after the point ends. It stays for a short time with the new score. Then
  it goes out with an ease-out animation.
- Open questions: how long the scoreboard stays, and whether the user can
  change this time.
- Done when: the user can turn on the option, and the export shows the
  scoreboard only after each point, with the two animations.

### B-57 Emoji in comments

- Let the user put emoji in a comment. The preview and the exported video
  show the emoji correctly.
- The export draws comments with ASS subtitles (`CommentAss.kt`). Find out
  first how the emoji look there now (color, black and white, or missing).
- Done when: a comment with emoji shows the same emoji in the preview and in
  the export.

### B-62 Trim the start and the end of the video

- Let the user cut off the start and the end of the video, for example the
  warm-up before the match and the time after it.
- Decided on 2026-10-30:
  - The trim is on its own sub-tab "Trim" of the Colors & Transform tab. It
    is not on the Transform sub-tab, because it changes the time, not the
    frame.
  - The trim has a start time and an end time. They apply to the whole
    video and have no change points. They are in `adjustments.json`.
  - The Points tab timeline shows only the time between the start and the
    end. So the timeline shows the match larger.
  - The "Full video" export uses only the time between the start and the
    end. The scoreboard and the comments move with the video.
  - The "Only points" and "Only favorites" exports do not use the trim.
    They keep all their points.
  - The score does not change. The scoreboard at the start shows the score
    of the points before the start.
  - The trim sub-tab sends no analytics event for its tab, because the
    analytics contract has no key for it.
- Points outside the trim, decided on 2026-10-30:
  - The user can set a trim that cuts off points. The user decides.
  - The app keeps these points. It deletes no data.
  - The Trim sub-tab shows the points as marks on its timeline, so the user
    sees where they are.
  - While points are outside the trim, a warning banner shows. It goes away
    when no point is outside the trim.
  - The first time that a trim cuts off points in a project, a warning
    dialog also shows. The project remembers that the dialog showed.
- Sub-tabs, decided on 2026-10-31:
  - The sub-tabs are large tabs in a strip across the top of the Colors &
    Transform tab, not a small control in the right panel.
  - The order is Trim, Colors, Transform. The tab opens on Trim.
  - Each sub-tab has an icon, a title and a short subtitle. The open tab
    has a lime icon.
- Trim controls, decided on 2026-10-31 (from the user's mock):
  - The right panel shows a card with the length that the video keeps, the
    time cut off and the points. A card for each end shows its time, a
    large "Start at the current position" or "End at the current position"
    button, and a "Go" button. The texts do not use the word "playhead".
  - Under the video, a trim timeline shows the whole video. The user drags
    two handles to set the start and the end. Pills above the handles show
    their times. The parts outside the trim are hatched. The points show
    on the track, and the points outside the trim are red.
  - The trim timeline replaces the seek bar on the Trim sub-tab. A click on
    it seeks. The drag of a handle seeks the video with it, so the user
    sees the frame. The trim timeline shows the playhead as the Points
    tab does: a thin line with a small triangle. It shows no "Kept" text, because the
    right panel shows the kept length.
  - While the user drags a handle, the right panel shows the new length,
    the points and the warning at once.
- Colors and Transform, decided on 2026-12-28 (for 2.1.0):
  - Their timelines show only the time between the start and the end, as the
    Points tab does. The Trim sub-tab shows the whole video.
  - The app keeps the change points outside the trim. A change point before
    the start still sets the look at the start.
- Done when: the Points tab timeline and the "Full video" export use the
  trim.

### B-15 Intro and outro videos

- Let the user add an intro video and an outro video to the exported video.
- Postponed on 2026-10-30. The work has 3 epics (E1 to E3). The concept,
  the open questions and the epics are in
  `docs/intro-outro/b-15-intro-outro.md`.

### B-16 Social media features

- Add features for social media use.
- Decided on 2026-10-15: these features go on the Share tab (B-46). The
  vertical clips for Shorts, Reels, and TikTok come there later.

### B-17 Audio noise reduction

- Remove background noise from the audio in the exported video. Examples are
  rain, wind, and traffic noise.
- The sounds of the game (ball hits, calls) must stay clear.
- Rejected (2026-10-07): the ffmpeg `highpass` + `afftdn` chain. The author
  tested 3 strengths on a rain video. All of them made the sound muffled.
  With heavy rain, only the strongest level removed enough rain, but it
  distorted the game sounds too much.
- Rejected (2026-10-07): a sidechain gate that opens on ball hits. The rain
  pumps between hits, and the rain comes back on each hit.
- Rejected (2026-10-07): Meta SAM Audio. It needs a 2.4 GB or larger model
  and a GPU with 6-8 GB of video memory or more.
- Do not use speech-only models (RNNoise, DeepFilterNet and similar). They
  remove ball hits as noise.

### B-20 Build libmpv in our own CI

- The app now uses the LGPL libmpv build of `lpbborges/grid`. One person
  keeps that project, so it can stop.
- Copy its MIT-licensed MSYS2 workflow into this project or into a separate
  repository. CI must make a pinned LGPL libmpv and its source archive.

### B-25 Full automatic update with Velopack

- B-30 downloads the full setup EXE and shows the setup window. Replace it
  with the Velopack updater: delta packages, no setup window, and a restart
  into the new version.
- Velopack has no Java SDK. Bind its C library (`velopack_libc`) with JNA:
  check, download, and apply. Do a short test of the binding first.
- The release workflow downloads the previous release, makes a delta
  package, and uploads the feed file and the packages.
- Done when: version N-1 updates to version N with a delta package and no
  setup window, and version N starts with the same projects.

### B-28 winget package

- Add a winget manifest for each release. Users can then install with
  `winget install` and update with `winget upgrade`.
- Do this after B-22.

### B-29 Smaller installer

- libmpv contains its own FFmpeg libraries. Thus, the installer has two
  copies of FFmpeg. The FFmpeg archive is 81 MB compressed.
- Build FFmpeg in our own CI with only the codecs and filters that the app
  uses. Do this together with B-20.
- Measure the installer size before and after the change.

### B-38 Minor findings of the feature audit

- The minor and super-minor findings (F-04 to F-17) of the feature audit of
  2026-10-05. Decided on 2026-10-05: after the first release.
- The tasks and the open questions are in `docs/audit/b-38-tasks.md`.
- Done when: each task of the file is done, or it has a decision to keep the
  current behavior.

### B-39 Silent errors

- Found by the feature audit of 2026-10-05. Decided on 2026-10-05: after the
  first release.
- Problem: many code paths catch all errors and continue with no log and no
  message. Some of them can hide data loss from the user. Two known cases
  are in B-38: a skipped overlay or statistics card in an export (T2), and a
  failed save of `adjustments.json` (T6). T6 is done (2026-11-04):
  `AdjustmentsSession.persist` in `AdjustmentsStore.kt` is a "Show" block.
- On 2026-10-05, `src/main/kotlin` had 90 blocks
  `catch (_: Throwable)` or `catch (_: Exception)`. Most are in
  `RenderQueue.kt` (15), `SwingExportPanel.kt` (10), `SwingScoringPanel.kt`
  (6), `AdjustmentsStore.kt` (6), and `FFmpegCapabilities.kt` (5). Also look
  for `catch (e: ...) { }` with an empty body.
- Tasks:
  1. Make a list of each block: file, line, and the operation that can fail.
     Put the list in this item or in a separate file.
  2. Put each block in one class:
     - Expected: the error is a normal case (for example, an optional probe
       or a UI cleanup). Keep the catch. Add a short comment that tells why.
     - Log: the error does not change the user data or the result. Write it
       to the log with the context.
     - Show: the error can lose user data or change the result (a save, an
       export, the queue file). Show it to the user, for example with the
       "Autosave failed" status or an export warning.
  3. Fix the "Show" blocks first, then the "Log" blocks.
  4. Catch `Throwable` only where the code must survive an `Error` (for
     example, a thread loop). In other places, catch `Exception` or a
     narrower type.
  5. Add tests for each "Show" block: a failing store or writer gives a
     message to the user.
- Optional: add a guard test that refuses a new empty catch block without a
  comment.
- Done when: each block of the list has a class, and each "Show" and "Log"
  block is fixed.

### B-60 Feature demos with different sports

- Added on 2026-10-29.
- The feature demos on the landing site (`site/public/index.html`) show
  only tennis singles. The scripts are in `site/public/assets/demos/`.
- Update the demos, so that they use different sports as examples: tennis,
  padel, and beach tennis. Padel and beach tennis are usually doubles, so
  their demos show two teams.
- Update the `aria-label` text of each demo to match its sport.
- The site has no padel screenshots. The padel demos replace them (decided
  on 2026-11-04, when B-45 P-7 closed).
- Open question: which demo shows which sport.

### B-65 Quick feedback popup

- Added on 2026-11-10.
- Show a popup that asks the user to rate the app. The popup has 4 or 5 key
  parameters (for example: ease of use, speed, export quality, and overall
  rating).
- The user must be able to answer very quickly: one click or one tap for
  each parameter (for example stars or emoji faces), and one button to send.
  The user can close the popup without an answer.
- Open questions: which parameters to ask about, when to show the popup
  (for example after the first export, or after some days of use), and how
  often to show it again.
- Send the answers with the feedback channel of B-8, or with analytics.
- Done when: the popup shows at the selected time, and the author receives
  the answers.

### B-66 Milestone: paid version

- Moved to `backlog-paid.md` on 2026-11-12. All work for the paid version
  is in that file.

### B-67 Crash evidence

- Added on 2026-11-11.
- A crash now gives only a count in the cockpit. A native crash shows no
  popup, and the next start shows nothing.
- Keep the JVM crash file and the log end on the computer. Show a popup at
  the next start that opens the feedback form. Send the crash type, library,
  and activity as essential counters.
- The plan, the decisions, and the status are in
  `docs/crashes/b-67-crash-evidence.md`.
- Done when: after a native crash, the next start shows the popup, the report
  has the crash stack, and the cockpit shows the crash type.

### B-78 OS crash reports

- Added on 2026-11-21. Continues B-67.
- On 2026-11-21, 2 crashes of 1.5.0 were `crash_unknown`: no JVM crash
  file and no freeze. A native `abort()` (libmpv, FFmpeg) or a Windows
  fail-fast stop gives no JVM crash file, but the OS writes a crash report.
- At the next start, read the OS crash report of the old process (macOS
  `.ips`, Windows event 1000). Keep the safe part, and send the library with
  the keys of B-67. No new analytics keys.
- The plan, the decisions, and the status are in
  `docs/crashes/b-78-os-crash-reports.md`.
- Done when: after a native `abort()` on a packaged build, the next start
  shows the popup, the report has the stack, and the cockpit shows
  `crash_native` with the library.

### B-68 Point details

- Added on 2026-11-13. Tennis only. Other sports can get the same or an
  adapted version later.
- Decided on 2026-11-15: advanced mode is a paid feature
  (`docs/paid-features.md`). The free version uses basic mode and does not
  show the scoring mode.
- The user records more than the winner: serve faults, double faults,
  lets, aces, winners, and the kinds of errors. A switch selects the
  scoring mode: basic (as now) or advanced. Shot-by-shot mode is B-70.
- The concept, the open questions, and the epics are in
  `docs/point-details/b-68-point-details.md`.
- Done when: in advanced mode, the user marks a match with the ending
  buttons, X, and L, and the Stats tab shows the double faults, the 1st
  serve in %, and the unforced errors of each player. Also, the user can
  record the error kind after an error ending, and the scoreboard shows
  the "2nd serve" mark on a 2nd serve.
- Follow-up items: B-72 (the error kind strip moves the video), B-73 (the
  scoring mode in the project settings), and B-74 (statistics insights).

### B-69 Filter and export by point detail

- Moved to `backlog-paid.md` on 2026-11-17. It is a paid feature.

### B-70 Shot-by-shot scoring mode

- Added on 2026-11-13. Out of scope for now. Do this after B-68.
- A third scoring mode: the user presses a stroke key at each ball contact.
  The app knows who hit each shot, because the sides alternate. Each shot
  keeps its video time.
- The concept and the open questions are in
  `docs/point-details/b-70-shot-by-shot.md`.
- Advanced mode (B-68) records no strokes. The strokes come only from this
  mode.
- Done when: the user marks a rally shot by shot, and the Stats tab shows
  the rally length in shots.

### B-71 Announcements for viewers

- Added on 2026-11-14. Show short announcements in the video for the
  viewers, for example "Set point", "Match point", "Break point", "Break"
  (after a break of serve), and maybe other events.
- `ScoringEngine.PointStakes` already finds the set points, the match
  points, and the break points. Now only the Stats tab (`MatchStats`) uses
  them. The teaser concept of B-15 uses them too.
- Ideas for more score comments (added on 2026-12-17 by the user):
  - At a deuce, show the count of deuces in this game, for example
    "Deuce 3".
  - Show the break points.
  - Show the set points and the match points. If it is not the first one,
    show its count too, for example "Set point 2".
  - In advanced mode (B-68), show the serve faults that the user marked
    with X, for example "Fault" and "Double fault".
- Related items: B-56 (the scoreboard after each point), P-1 and P-3 in
  `backlog-paid.md` (the comment styles and the animations).
- Open questions: free or paid version (B-66); the list of announcements;
  where the announcement shows and for how long; whether the user can turn
  off each announcement or change its text.
- Done when: the export shows an announcement before each point that has a
  set point, a match point, or a break point.

### B-72 Error kind strip moves the video

- Added on 2026-11-14. A follow-up of B-68.
- The error kind strip (`ErrorKindStrip`) is under the point bar in
  `SwingPointsPanel`. When the strip shows or hides, the video area
  changes its height. Thus the video jumps.
- Keep the video area the same when the strip shows or hides. Possible
  ways: keep the space for the strip always, or show the strip over a part
  of the point bar.
- Done when: in advanced mode with "Ask error kind" on, the strip shows and
  hides, and the video does not move or change its size.
- Implemented on 2026-11-14: `ErrorKindSlot` holds the strip. While the
  project asks the error kind (advanced mode and "Ask error kind" on), the
  slot keeps the height of the strip, also when the strip is hidden. The
  empty slot shows the background and the top line of the strip. The video
  moves only when the user turns the option on or off. Test:
  `ErrorKindSlotTest`. Not checked in the running app (check 2 in
  `docs/point-details/b-68-point-details.md`).

### B-73 Scoring mode in the project settings

- Added on 2026-11-14. A follow-up of B-68.
- The mode bar (`ScoringModeBar`) above the point bar has the switch
  (basic or advanced) and the "Ask error kind" switch. The user usually
  sets the mode one time for each project. The bar uses space in the
  Points tab all the time.
- Remove the mode bar from the Points tab. Put the two switches in the
  settings of the project. More → Settings keeps the defaults for new
  projects.
- Update the help page (`HelpPage.ADVANCED_SCORING`) and the B-68 concept
  (`docs/point-details/b-68-point-details.md`, section "Scoring modes").
- Open questions: where the project settings are in the UI, and if the
  Points tab shows the current mode in a small label.
- Done when: the Points tab has no mode bar, and the user changes the mode
  and "Ask error kind" of the project in the settings.
- Implemented on 2026-11-15. Decisions for the open questions:
  - The project settings are the Scoring rules dialog
    (`ScoreSettingsDialog`). It has a new group "Scoring mode" with Basic
    and Advanced, and the switch "Ask error kind". Only a tennis project
    shows the group. In basic mode, the switch is dim. A new project opens
    this dialog one time, so the user sets the mode at the start.
  - The Points tab shows no label of the mode. The point bar already shows
    the mode: advanced mode has the ending buttons.
- `ScoringModeBar` is removed. The help texts and the More → Settings text
  name Scoring rules in all languages. Tests: `ScoreSettingsDialogModeTest`,
  `PointsScoringServeTest`, `PointsScoringEndingsTest`,
  `PointsScoringErrorKindTest`. Not checked in the running app (check 2 in
  `docs/point-details/b-68-point-details.md`).

### B-74 Statistics insights from advanced scoring

- Added on 2026-11-14. A follow-up of B-68.
- The Stats tab shows the numbers of advanced mode (`MatchStats`,
  `DetailStats`). Add insights: short sentences that tell the user what the
  numbers mean. For example: "Player 1 lost 60% of the 2nd serve points",
  "Most unforced errors of Player 2 went into the net", or "Player 1 made
  more winners than unforced errors".
- Open questions: the list of insights and their thresholds; where they
  show (the Stats tab, the statistics card of the export, or both); the
  minimum number of points with details before an insight shows. The
  insights use the data of advanced mode, which is a paid feature since
  2026-11-15 (`docs/paid-features.md`).
- The author, 2027-01-01: keep this item in the backlog, as the match summary
  in words. B-115 (the level estimate) is the more interesting one of the two.
- Proposals of 2027-01-01 (not decided):
  - A short summary of the match: the strong sides, the weak sides, and one or
    two things to work on.
  - Each sentence names its points, so that the user can watch them.
  - Fixed rules on the numbers of the Stats tab make the sentences. They need
    no AI service, and the data stays on the PC.
  - The summary also uses the values of the advanced detection, for example the
    rally length, the depth and the errors into the net.
  - A short summary from the score only can be in the free version.
- Related: B-112 (the AI agent can use the summary), B-115 (the level estimate).
- Done when: for a match marked in advanced mode, the Stats tab shows the
  insights that match the data.
- Built on 2027-01-01 (the author said "ok let's go ahead"; on the branch
  `auto-detect`): the block "Match summary" at the top of the Advanced Stats
  tab, above the momentum chart. Only in the paid version. Code:
  `MatchSummary`, `SummaryPoints`, `WorkAreas`, `TypedScoreCheck`.
  - The sentences: the result, "What decided it", and a strong side and a weak
    side of each player. Fixed rules on the numbers of the tab select them: a
    minimum number of cases and a z value of about 1 (0.75 for the break
    points). A topic shows only when its row shows in the tab. No sentence about
    double faults or the unmarked causes of points. A detected speed says
    "about".
  - Each sentence opens its first point on a click. The numbers of its points
    are small links under it (at most 8, then "+ n" shows all).
  - "What to work on": each area of a player is compared with the same player
    in the same match, not with the opponent. The areas: the second serve
    against the first serve, the serve and the return on the ad side against
    the deuce side, a set against the other sets, the long rallies against the
    short points. A line needs 10 cases in each part and z >= 2.0; the area
    with the largest loss is the line. The return against the serve is not an
    area: its loss is the same for both players (the serve advantage of the
    match). No line shows when no area passes.
  - The error line is a plain fact: one error kind is 60 % or more of the own
    errors of the player, with 10 or more errors of a known kind ("Most errors
    of Dima went into the net: about 12 of 18."). The manager chose the 60 %
    limit on 2027-01-01. It is not measured: more matches must confirm it. Do
    not tune it on one match.
  - When the detection sees the other player serving, the note has a button
    "Set <player> as the server" (a normal server mark, with Undo). Until then,
    the summary does not use the numbers that depend on the server.
  - A typed score (Override score) ends no game that it says goes on, and the
    points of that game have no break, set or match points in the statistics
    (`TypedScoreCheck`; ScoringEngine stays the same). Found on a match of the
    user: point 76, typed 40-40, was counted as a break.
  - The first sentence (the manager, 2027-01-02): "won the match" or "won the
    set" with its score only when the engine ended it. While the serve note is
    open: who won more points, with the numbers, and "The score can change
    when the servers are correct." A match that did not end names the sets
    that ended ("Ann won the first set 6-0."); with no ended set, who won more
    points.
  - Break points and deuce games stay out of the summary while a game of them
    has a detected winner that is not sure (under 85 %, the limit of the
    review) and that the user did not check or accept. The rows stay.
  - The serve rows of advanced mode come from the fault clips of all points.
    Aces, winners and errors need an ending in 2 points or more; before that
    the row says that no point has details, not 0.
  - Short and long points, measured on 2027-01-02 on two matches of the user
    (140 and 100 points): the rally time (first hit to last hit) moves fewer
    points between the groups than the clip length when the clip bounds
    change (14 against 34 points; 0 against 9), but nothing shows that it is
    more true. The two groups agree on 77 % and 83 % of the points, and 5 % and
    12 % of the points have no rally time. The manager decided: the rows and
    the settings in seconds stay. The shot groups (1-4, 5-8, 9+ shots) are
    not a better base for the summary either: they also change with the
    detected points and clip bounds (1-4 shots: 33 of 59 on the detected
    points, 34 of 62 with the right winners, 40 of 66 true), and on the
    other match the clip-length fact (41 of 67) has no shot fact in its
    place (29 against 30 of 59). The summary keeps the clip length.
  - Speed outliers (the user, 2026-12-30: "we find the outliers and remove
    them from the count"; built 2027-01-02): for each player, serves and
    shots apart, a speed outside Q1 - 1.5 x IQR to Q3 + 1.5 x IQR does not
    count for the average speed, from 8 speeds on. The shot still counts for
    all other numbers. On two matches of the user, 0 to 10 % of the speeds of
    a player go, and all speeds over 150 km/h go (up to 262 km/h). Rejected
    before: a speed error of the fit over 20 km/h (22 % of the speeds lost on
    one match, and 210 and 199 km/h stay), and "the fit and the app speed
    agree" (up to 31 % lost). The app shows no top speed.
  - For the later work on the hit times, the causes of the false fast
    speeds: a weak bounce event 0.29 s after the hit (the fitted flight lands
    later on the other half), and a hit time from the start of the seen
    flight when no hit event is there (the flight starts past the net, but
    the hit place is the feet at the end line).
  - Not built: a summary in the free version, the summary on the statistics
    card of the export.

### B-75 Export preview

- Added on 2026-11-17. Now the user sees the export result only after the
  encode. An encode can take an hour. When the result is not correct, the
  user must encode again.
- A Preview button on the Export tab opens a separate window. The window
  plays the export result with libmpv, before the encode: the kept points,
  the scoreboard, the comments, the replays, the cards, the colors, the
  crop, and the rotation. A strip of items under the player goes from
  point to point.
- Decided on 2026-11-17: libmpv, not FFmpeg; a separate modal window (the
  main window gets no input while it is open); a free feature; the item
  strip; no preview of a queued job and no sample encode.
- The plan, the open questions, and the tasks are in
  `docs/export-preview/b-75-tasks.md`.
- Done when: the preview of "Only points" and of "Only favorites" shows
  the same content, scoreboard, comments, replays, and cards as the export.
- Implemented on 2026-11-17 (T0 to T6, decisions 11 to 18 in the tasks
  file). Tests: `ExportPreviewTimelineTest`, `ExportPreviewDirectorTest`,
  `ExportPreviewOverlayTest`, `ExportPreviewStripTest`, and
  `ExportPreviewSettingsTest` (each combination of the content, scoreboard,
  comments, statistics card, set cards, replays, and trim goes through
  `ExportPlanner` into the preview). Checked in the running app on Windows on
  2026-11-17 with a 4K project: full video, only points, only favorites,
  replays with comments, the statistics card, the keys, and the modal
  window. Not compared frame by frame with a real export, and not on
  macOS (T7).

### B-76 More serve and return statistics

- Added on 2026-11-18. TV statistics (ATP, WTA, Grand Slams) show these
  rows, and the Stats tab does not have them.
- 1st serve return points won and 2nd serve return points won: the points
  that the player won on the opponent's 1st serve and 2nd serve. Advanced
  mode (B-68) already has the data (`ServePacks`). Put the rows in the Serve
  group, after "Points won on return".
- Tiebreaks won: the tiebreaks and the match tiebreaks that the player won,
  of the tiebreaks played. The score already has the data. Basic mode also
  shows it. Put the row in the Overview group, after "Sets won".
- Unreturned serves: the serves in that the receiver touches but does not
  return in play. Add a new ending "Unreturned serve" next to Ace
  (`Ending`). The server wins. Show it in the point bar, the endings row,
  and the help page (`HelpPage.ADVANCED_SCORING`). Update the B-68 concept
  (`docs/point-details/b-68-point-details.md`).
- Decided on 2026-11-18: the "Unreturned serves" row counts the aces and
  the new ending. The "Aces" row stays.
- Decided on 2026-11-18: Z is the key of the new ending for now
  (`AppShortcuts`). The ending always gives the point to the server, so one
  key is sufficient, as for X (serve fault).
- Decided on 2026-11-18: with no known server, Z does nothing, as the ace
  keys. Only the group of the server shows the unreturned serve button.
- Decided on 2026-11-18: the export filter (B-69) has an "Unreturned
  serves" chip. It keeps the aces too, as the statistic counts them.
- Done when: the Stats tab shows the four new rows for a match marked in
  advanced mode, and "Tiebreaks won" also in basic mode.
- Implemented on 2026-11-18. "Tiebreaks won" counts the tiebreaks that end
  in the points: the set tiebreaks, the match tiebreak, and the single
  tiebreak. Without a tiebreak, the row shows no value. Tests:
  `MatchStatsTest`, `StatRowsTest`, `PointEndingsTest`, `PointDetailsTest`,
  `PointFilterTest`, `PointsScoringEndingsTest`. Not checked in the running
  app.

### B-77 Performance ratings (experimental)

- Added on 2026-11-18. The Stats tab shows a rating from 0 to 10 for each
  player in some areas of play: Serve, Return, Attack, Consistency, and
  Pressure, and an Overall rating. The ratings use the statistics, not the
  score. For example: "Player 1 served better (7.5 vs 6.3)".
- Research: the ATP and Infosys leaderboards add up percentages (for
  example, the Return rating). Tennis Abstract uses the Dominance Ratio and
  the Aggression score. No consumer app that we found publishes a 0 to 10
  rating.
- Decided on 2026-11-18: the ratings are experimental. The group title
  says "experimental". The formulas and the anchors can change in a later
  version. The ratings are not in the video by default.
- Decided on 2026-11-18: a fixed scale for amateur tennis. Each input has
  two anchors: the value for 0 and the value for 10. A value between the
  anchors gives a value on a straight line, and a value outside the anchors
  gives 0 or 10. A rating is the average of its inputs. The two players get
  independent values, thus both players can have a high value. This was the
  recommendation of the agent. The user did not choose between this scale
  and a head-to-head scale (5 = even, the two values add up to 10).
- Decided on 2026-11-18: a rating that uses advanced scoring is paid.
  Attack and Consistency need advanced mode, thus they are paid. In advanced
  mode, Serve and Return also use the data of advanced mode. In basic mode,
  Serve, Return, Pressure, and Overall use only the basic data, and they are
  free.
- Decided on 2026-11-18: an input counts only with sufficient data (for
  example, 10 service points or 3 service games). A rating without an input
  shows no value. Overall needs two ratings or more.
- The formulas and the anchors are in `PerformanceRatings`.
- Decided on 2026-11-18: 50% of the points and of the games won on serve or
  on return gives 5. With anchors near pro level, a real club match with
  both players near 50% on serve gave Serve ratings of 3.3 and 4.1.
- Decided on 2026-11-18: without a server mark, the Serve, Return, and
  Overall rows tell the user to mark the server.
- Related item: B-74 (statistics insights) can use the ratings in its
  sentences.
- Decided by the user on 2026-12-08: the ratings of basic mode stay free,
  as in 1.5.0. A change that made all ratings paid (0112d2bf) was reverted
  on the same day, because the free 1.5.0 release has these ratings.
- Done when: the Stats tab shows the Ratings group with a value for each
  player, and the free version shows only the ratings of basic mode.
- Implemented on 2026-11-18. Tests: `PerformanceRatingsTest`. Checked with an
  off-screen image of the Stats tab of a real basic project (171 points, a
  server mark added to a copy). No project with advanced mode was available,
  thus the Attack and Consistency rows were not checked in the app.
- Decided by the manager on 2027-01-02: on a detected match the ratings wait
  for the check of the user. While the serve note is open, or while a point
  has a detected winner that is not sure (under 85 %) and that the user did
  not check, the Ratings group has one row with no values: "Check the points
  first. Then the ratings show." The video card gets no rating row then. A
  reviewed project and a project with no detection do not change. One
  condition in the code (`StatsReport.ratingsWait`): to show the numbers
  again, change it there. Measured on a detected match of the user (140
  points, 10 missed and 8 false points); the server clicks did not repair
  the ratings, and the right winners did not either:

  | Rating | True | Detected | After the server clicks | Right winners, after the clicks |
  |---|---|---|---|---|
  | Serve, player A | 7.5 | 7.0 | 6.3 | 7.6 |
  | Return, player A | 3.6 | 7.5 | 7.2 | 6.0 |
  | Pressure, player A | 5.2 | 5.9 | 7.1 | 1.3 |
  | Serve, player B | 6.4 | 4.6 | 5.2 | 5.7 |
  | Return, player B | 2.5 | 3.9 | 4.6 | 3.1 |
  | Pressure, player B | 4.8 | 5.3 | 4.0 | 9.2 |

### B-79 Table tennis

- Added on 2026-11-30.
- Add table tennis as the fourth sport. Table tennis uses rally scoring
  (games to 11, best of 3, 5, or 7 games, the server changes every 2
  points). The engine got a new match structure, `RALLY_GAMES`.
- Implemented on 2026-11-30, not released. The decisions, grouped by
  impact, are in `docs/table-tennis.md`, "Decisions for review".
- The author reviewed the decisions on 2026-12-08 ("Review of 2026-12-08"
  in `docs/table-tennis.md`). The changes of the review are implemented on
  2026-12-09.
- Before the release: deploy the analytics Worker, the cockpit, and the
  site with `table_tennis`. The release notes say that table tennis is
  experimental. They do not warn about older versions (decision 1).
- Related items: B-60 (site demos), B-11 (native review of the new texts).
- Done when: a release has table tennis.

### B-80 Ball trail in the exported video

- Added on 2026-12-08. In the exported video, the ball is small and can be
  difficult to see. A mark on the ball can help the viewer follow the
  rally.
- Option A (preferred): draw a short trail behind the ball. The trail
  shows the last positions of the ball and fades out. The author thinks
  that this option is safer: a small position error or a missing frame is
  less visible in a trail.
- Option B: give the ball a stronger color (or a glow) in each frame. Each
  frame needs a correct ball position. An error is very visible, because
  the color moves away from the ball.
- Both options need the ball position in each frame of the exported
  points. The ball tracker is research work of the automatic match
  analysis (`docs/auto-analysis/research/ball-court-tracking.md`, and
  `backlog-paid.md`).
- Requirements: the trail must be correct and smooth. When the tracker is
  not sure of the position, do not draw the trail. Do not draw a wrong
  position.
- Decided by the author on 2026-12-08: try it for the next release after
  1.5.0. Make a prototype first, and compare the two options on real
  amateur videos.
- Asked by the user on 2026-12-26: the trail has different styles, and the
  user selects one. The trail makes the ball and its path easier to see.
  Examples of styles (proposal): a thin line, a line that fades out, a comet,
  dots, and a color by the ball speed.
- Related items: B-93 (ball highlight on the Colors tab) continues option B.
  B-95 (bounces) and B-96 (shots) use the same ball data.
- Open questions: free or paid version (`paid-features.md`); an on/off
  setting on the Export tab; the list of styles; the length of the trail (the
  last positions, or the full path of the shot); the trail in the export preview (B-75); the
  encode time with the tracker.
- Done when: an export with the setting on shows a smooth trail behind the
  ball in the kept points, and shows no trail at wrong positions.

### B-81 Website after the release: comparisons, articles, search

- Added on 2026-12-17 by the author. Do this after the release with the
  automatic point detection.
- Comparisons: add comparison pages with Rallytics and other similar
  software. The site has one now (`guides/swingvision-alternatives-windows`).
  The facts of Rallytics (2026-12-17): a desktop app for Windows and Mac,
  tennis only, English only; it sends a low-resolution copy of the video
  for analysis; a free tier and paid hour packs; an editor with
  transitions, but no scoreboard, statistics or color tools. Check each
  fact again before the page goes live.
- Started on 2026-12-24 by the author: the separate Rallytics article (site
  decision 111). The prices on rallytics.app on 2026-12-24: 60 minutes free;
  $5.99 for 3 hours (use in 2 months); $12.99 for 8 hours (use in 4 months);
  $79.99 for a year with 6 hours each month. It has its own guides
  (SwingVision alternative, editors for Windows and Mac, dead time); none
  names BananaShot.
- Articles: add more guides in `site/public/guides` (now 6).
- Search: improve the search engine optimization: titles and
  descriptions, structured data, `sitemap.xml`, internal links, and the
  page speed.
- Follow the site copy style (casual and simple; no overclaims). Deploys
  go through CI and need the author's word.
- Changed on 2026-12-17 by the author: start now, not after the release.
  The goal is more reach through web search and AI search. Feature
  presentation in 3 layers: (1) the main flow on the home page, cards
  with animations, as now; (2) a grid of feature tiles on the home page
  (an idea from the TennisCut site); (3) a separate features page: each
  feature with a screen animation, its power and its main uses in simple
  words. The automatic point detection gets its own feature card. The
  manager's proposal for the details waits for the author's choice.
- Decided on 2026-12-17 by the author: the main flow stays short and
  high level; a visitor reads it in a short time. Step 2 says that the app
  can find the points for you, with a small link to the detection feature.
  Rule for the whole site: short at the high level, then small,
  non-aggressive links to the places with more detail (the features page,
  a feature page, a guide). Texts about the detection follow
  docs/marketing/strategy.md section 3, "Automatic help, with the user in
  control".
- Decided on 2026-12-17 by the author: first iteration now, the site
  stream uses its best judgment, then the author and the stream improve
  it. Scope: feature tiles on the home page; the main flow and the other
  home page texts updated for the automatic detection; a features page
  with the features in groups and a headline. Headline ideas that the
  author likes: "Do it your way: by hand, or with a head start." and
  "Automatic when you want it, by hand when you need it." No deploy
  without the author's word.
- Decided on 2026-12-17 by the author (after iteration 1, 77438444): step 2
  of the main flow shows a fork between two more equal options, by hand
  and automatic, in place of one line about the detection under the
  manual step.
- Done when: the comparison pages and the new articles are live, and the
  sitemap lists them.

### B-82 Computer speed test and speed settings

- Added on 2026-12-21 by the author. The GPU video decode is 4 to 6 times
  faster on a Windows PC with a GPU (E501), but slower on the MacBook Air
  M1 (51.2 against 31.9 min for each hour of 4K video). One Mac does not
  tell us about other Macs (other chips, more cores, a fan, ffmpeg limits).
  So the app must measure each computer.
- In the computer check of the detection wizard (step 1, the notice and the
  computer check; the manager's recommendation, not a separate step): a
  "Speed settings" block with the values that the user can change, for
  example the video decode (Auto, GPU, CPU) and, later, the image model
  (Auto, GPU, CPU).
- A button "Test my computer and find the fastest settings" runs a short
  test: it decodes a few seconds on each method and keeps the fastest.
  After a test, the block shows the values found and the date of the test,
  and the button says "Run the test again".
- The settings belong to the computer, not to the project.
- Until this is done: macOS uses the CPU decode by default; Windows uses
  the GPU (d3d11va) with a CPU fallback. The pictures are byte-equal on
  both, so only the speed changes.
- Open: the layout (HTML mockups with 2 to 3 options first); the test
  time; whether the newer wizard design (`design/detect-wizard-redesign`)
  changes step 1.

### B-83 Deep search in the app

- Added on 2026-12-22 by the author; the work starts now. Decided on
  2026-12-22: the deep search gets a setting, because it almost doubles the
  run time on the CPU. It is on by default until the author decides about
  the default with the GPU times. The place in the UI: design options
  first. The code with no setting can go into master before that.
- Decided on 2026-12-22 by the author (design option C): the setting is the
  switch "Look for missed points" in "More options" of Players and
  settings, closed by default, with the clip times. Its help text: "Spend
  more time, but find more points." Each setting shows its recommended
  value (the value of a new user). The GPU switch "Use the GPU" of B-85
  goes into the same part.
- Decided on 2026-12-22 by the author: "Look for missed points" is on by
  default for everyone, also with no usable GPU ("On for everyone").
- The deep search reads the gaps between the found points and looks for a
  serve. It adds possible points for the review. It adds no point without
  a review.
- Gain on top of the app of today (points with a winner): m1220 155 to 157
  of 157; the 6 lab matches 972 to 982 of 984; m1116 195 to 195 of 195.
- Method: the fast CPU path, decode ahead plus player tracking with a full
  detection each 6 s. About 18 min more for each hour of video on the
  author's PC (27 min before). All known finds stay.
- Known limit: in doubles, the tracking can follow the wrong far player.
- A found point starts 0.56 s before the ball toss. The time of the user
  from "Add time before the rally" comes on top.
- Done when: one complete run in the app on one singles match and one
  doubles match gives the points of the lab.

### B-84 GPU for the detection on a Mac

- Added on 2026-12-22 by the author; the work starts now.
- The ONNX Runtime library of the app has CoreML already, so the installer
  gets no new file. Lab result on one MacBook Air M1: player detection and
  pose 9 times faster, the image model 4.7 times faster, the same points
  on one clip of 10 minutes.
- One part of the app chooses the device for all models (B-85 uses the
  same part). It checks the output of the GPU on a known picture against
  the stored right output, and it checks the time. If the output is wrong,
  if there is an error, or if the GPU is slower, the app uses the CPU.
- CoreML uses the CPU and the GPU, and a folder for the compiled models
  (about 0.8 GB). The app must show or limit this disk use.
- The CPU stays complete: each step must run with no GPU.
- Done when: a complete run of the app on the Mac gives the points of the
  CPU run, and the self-test selects the CPU when a test makes the GPU
  output wrong.

### B-85 GPU for the detection on Windows, with its distribution

- Added on 2026-12-22 by the author; the work starts now. The author: the
  solution must include a way to distribute it with our software.
- Decided on 2026-12-22 by the author: the WebGPU plugin of Microsoft
  (onnxruntime-ep-webgpu 0.6.0, MIT, beta label, pinned version), in the
  installer for everyone, with the self-test of B-84 and the CPU as
  fallback. The comparison of all ways is in
  `docs/auto-analysis/windows-gpu-distribution.md` (branch auto-detect).
- Lab result with WebGPU and the Java library of the app: an RTX 3060 gives
  the output of the CPU and is 5.7 times faster in the player detection,
  1.9 times in the pose and 7 times in the image model. An Intel UHD gives
  the right output but is slower than the CPU, so it stays on the CPU.
- Decided on 2026-12-22 by the author: the app picks the GPU by itself, and
  a setting turns the GPU off for the detection (on by default). A list to
  pick one of two or more GPUs comes later, if users ask for it. The
  place in the UI: design options first, together with the deep search.
- Decided on 2026-12-22 by the author (design option C): the setting is the
  switch "Use the GPU" in "More options", one text on all systems, with
  the help text "The detection is faster on the GPU (the graphics
  processor). Turn it off only if the detection has problems." The last
  line says "Runs on:" and the GPU name. With no usable GPU there is no
  GPU row, and the line names the processor and the reason.
- Files: 2 DLLs signed by Microsoft, 32 MB (about 14 MB in the installer).
- DirectML is faster on the RTX 3060 (14, 3.3 and 7.9 times), but it needs
  our own build of the library. It stays possible for later.
- Distribution, the facts of 2026-12-22: Microsoft has no ready Java
  package with DirectML, and the Java library of the app is built without
  it. The build takes native files and models from GitHub releases with a
  checksum (`distribution/windows/native-dependencies.json`), and the
  release build signs each DLL. The GPU files can use the same way.
- Done on 2026-12-23: the plugin files are in the pre-release
  `natives-2026-12`, with the word of the author, and the Windows release
  build takes them from there. A complete run on an RTX 3060 works.
- Not tested: an AMD GPU, a computer with no GPU, a signed installer with
  the GPU files (the next dry run checks it).
- Done when: a signed installer contains the GPU files, and an installed
  app uses the GPU on an NVIDIA computer and the CPU on others.

### B-86 Strict rally marks for the training of the detection

- Added on 2026-12-22 by the author, as an idea for later. The author can
  mark rallies very strictly, for the training of the rally model.
- Reason: the marks of today are cuts for a good video. They have a margin
  before the serve and after the rally, so they do not show the exact
  bounds. The model learns these margins, and a measurement of the starts
  and the ends is not exact.
- Before the marking starts: write one rule for the start (for example the
  contact of the serve) and one for the end (for example the second bounce
  or the ball in the net). Use the label page, which has frame-exact times.
- The amount: first use the exact labels that exist (about 66 points of the
  lab matches) to learn how large the margins are and if a training without
  the seconds next to a mark helps. This shows if strict marks are worth
  the time, and how many points and which matches (singles and doubles) are
  necessary.
- Keep strict marks apart from the marks for the video.

### B-87 Contact the user after a poor detection

- Added on 2026-12-23 by the author. Goal: when a detection goes badly, the
  app says so, shows that the author cares, and turns the negative feeling
  into a message to the author. The user can say what is wrong and can offer
  the video. There is no other way to reach these users.
- Decided on 2026-12-23 by the author, two moments:
  1. Before the review: the app looks for clear signs of a bad result when
     the detection ends. Reason: a user with a bad result can leave and
     never finish the review.
  2. After the review: numbers of the review tell if the detection was bad.
- Decided on 2026-12-23 by the author: a dedicated window, not the rating
  dialog.
- The app has these numbers after a review: the clips kept, the points
  added by hand, the points brought back, the clips with a moved start or
  end, and the serve reads that agree with the score.
- Decided on 2026-12-23 by the author: design option 2, "Facts first", is
  the base of the window (`design/poor-detection-window`, a local folder).
- Limits, from the study on the lab matches (`docs/auto-analysis/gap-program.md`,
  branch auto-detect):
  - After the review: bad when (clips declined + points brought back + points
    added by hand) / final points is 0.26 or more. Moved starts and ends do
    not count: they show the cut style of the user.
  - The user leaves the review early: the same rule on the checked part, only
    after 20 % of the review and 30 checked points.
  - Before the review: only an almost empty result, under 30 points for each
    hour of video. Good matches have 81 to 127. This limit has no test on a
    real bad case.
  - No sound is not a sign.
- Also from the review of the rules: at least 30 review items after a
  finished review, and at least 20 minutes of video before the review.
- Decided on 2026-12-23 by the author, version 2 of the window
  (`design/poor-detection-window/final.html`):
  - Both windows have "Not now" and "Send" only. No "Review the points" and
    no "Run it again": they belong to a different screen.
  - Before the review, the text starts with "Hi, Dmitrii here. I made the
    detection."
  - After the review, no thanks for the repair work: the users do it for
    themselves. The text: "I am sorry it took this much work to get there.
    What do you think went wrong?", and under it a separate label "Dmitrii,
    creator of BananaShot".
  - The switch "I could share this video to improve the detection" starts
    off. With it on, the email is necessary (manager).
  - No line about the data that the author gets.
  - The window title is empty.
  - After 3 windows in a row with no message (the two windows count
    together), the window also has "Don't show again". It stops both windows
    for good. A sent message starts the count again (manager).
- Built on 2026-12-23 and merged into master. When the user leaves the review
  early, the window says "So far, ...". The line "Only 82 of the 120 points it
  found were real points" does not show when over 90 % of them were real. Not
  tested: the window in a full run of the real app.
- Proposal of the manager, not decided: a small line "Does it look wrong?
  Write to me" on the finished step.
- The video never leaves the computer without a clear action of the user.
  The present feedback form can carry the message with no change of the
  Worker.
- Proposed on 2026-12-27 by the author: the window also for a detection that
  fails with an error again and again. Reason: on 2026-12-27, one session of
  2.0.0 on a Mac (first use of the app, padel) had 14 started and 14 failed
  detections, and no report came. All 14 had a known error text of the app
  (`detect_fail_script`), and the progress page showed for 2 s in total. The
  statistics do not tell which error it was.
- Decided on 2026-12-27 by the author, for 2.1.0, all three parts:
  1. The author window after the second failed detection in a row (a stop by
     the user does not count). It shows the error. The error text and the end
     of the log go with the message; a switch leaves them out.
  2. A "Send a report" button on the page of a failed detection, from the
     first failure.
  3. The kind of the error in the statistics (a fixed list, no file name and
     no error text), with the privacy text.
  Choices of the build (manager):
  - The count is for all projects and all starts of the app. A completed run
    sets it to 0. After the window, 2 more failures are necessary for the
    next one. "Send a report" also sets this start.
  - "Send a report" also shows after a failed import, and after "Don't show
    again".
  - The report has the last 32 KB of `run.log` and the start of `error.log`
    of this detection. The log files of the app do not go: they have the
    names of other projects. The app removes the name and the folder of the
    video, the project folder, the work folder and the user folder.
  - "Show the data" shows the exact report before Send. The report does not
    mix with an open draft of the feedback form.
  - With the switch off, a text is necessary.
  - Deploy the analytics Worker before the app release: the old Worker
    refuses a summary with an unknown key.
- Decided on 2026-12-27 by the author, for 2.1.0: the detection is only for
  tennis. A project of another sport has no Detect tab, no "Detect points"
  and no "Create and detect points". Reason: the detection is made and tested
  only on tennis. The manager's choice for old projects: a project of another
  sport that has a detection already keeps its review, so no work is lost.
- Decided on 2026-12-27 by the author, for 2.1.0: the page of a failed
  detection has its own card that asks for a report. It says that a report is
  important to fix the errors and to improve the detection. "Send a report"
  is a prominent button in that card. It replaces the small button in the
  "What happened" card.
  Choices of the build (manager):
  - "Try again" has only a lime border while the card shows, so the page has
    one filled lime button.
  - After the server has the report of this failure, the card says thank you
    and has no button. A closed window or a failed send does not change it.
  - Space for small windows: the rows "Failed step", "Done steps" and "Run
    time" are not in the "What happened" card of an error. The top of the
    page and the strip of the steps show the first two, and the run time is
    at the top, next to the failed step.

### B-88 Tests for all hotkeys on all screens

- Added and decided on 2026-12-23 by the author: a test suite checks all the
  hotkeys everywhere, and it runs before each release. Version 2.1.0 is the
  first one.
- Reason: on the match range step, Space opened the Projects tab. The key
  binding was correct, but the sidebar had the focus.
- The suite presses real keys in the real window, after each way to arrive on
  a screen (a click, Next, Back, a return from another tab, a closed dialog).
- A table names each hotkey. A key binding that is not in the table fails a
  test.
- Work: S3, branch `s3/hotkey-tests`.

### B-89 Letter hotkeys with a keyboard language that is not Latin

- Asked by the user on 2026-12-24 (planned for 2.1.0): with the Russian keyboard
  language selected, the letter hotkeys (A, Q, W, E, R, S, F, X, L, Z,
  Ctrl+Z, Ctrl+R) do nothing.
- Wanted: a letter key works in each keyboard language. When the language
  gives a Latin letter for the key, the hotkey follows that letter, as now
  (AZERTY, QWERTZ). When it gives no Latin letter (Russian, Ukrainian,
  Greek), the hotkey follows the place of the key on the US keyboard.
- Typing in text fields does not change.
- The cause is not known yet. The app binds the keys by the key code of
  Java, and by its code this must not depend on the language. So first a
  measurement of the real key events, then the fix in one place for all
  windows.
- Done when: the hotkey suite (B-88) also presses the letter keys with the
  Russian language, on Windows and on macOS, and it is green.
- State on 2026-12-24: parked. The user cannot repeat the fault, and 5 tests
  on Windows also show no fault: a plain window, the Points tab, a start with
  Russian active, the app language Russian, and the real video player. The
  user: "let's consider it fine for now". No fix, and not a condition for
  2.1.0. The tests are on the branch `s3/hotkey-layouts` (not merged).
- macOS (S6, the real MacBook, 2026-12-24): also no fault. In a test window,
  the 11 letters, Cmd+Z and Cmd+R work with Russian as with ABC. The JDK
  source agrees: the key code follows the place of the key. Not tested on
  the Mac: the app itself.
- Closed as "cannot be repeated". Open it again when a user reports it with
  the key and the screen.

### B-90 Exact download numbers: bursts and app updates

- Asked by the user on 2026-12-25. The cockpit showed 16 setup downloads and
  2 new installs for 2026-12-24, and the user was afraid of a broken install.
- Facts: 15 of the 16 downloads were for Windows. A normal day has 0 to 5.
  On the same day, the site had 18 desktop visits from the US with no source
  and almost no more clicks (3 such visits in the 34 days before). It looks
  like a program, but it is not proven. The user wrote a comment on Reddit
  that day. A click on Reddit normally gives the source "reddit.com", and no
  visit of that day has it. The comment had only the name of the app, and the
  link is in the profile of the user. The cause stays unknown.
- "Update and restart" downloads the setup file, so an update of a user also
  counted as a setup download. Until 2026-12-23, Windows had 83 setup
  downloads and 34 first starts (versions 1.4.0 to 2.0.0).
- Decided by the user on 2026-12-25:
  1. The cockpit keeps the installer downloads of each hour and shows the
     busiest hours. Thus a burst is visible.
  2. From 2.1.0, a release has a copy of each installer for the app:
     `BananaShot-win-Update.exe` and `BananaShot-osx-Update.pkg`. `latest` in
     `release/version-policy.json` gives their URLs. The cockpit counts them
     as app updates. The app needs no change, and 2.0.0 also uses the URLs.
- Before the publish of 2.1.0: change the two URLs in the version policy of
  the branch `s7/release-2.1.0` to the copies.
- Built on 2026-12-25. The cockpit deploy needs the word of the user.
- Not solved: a setup that fails before the first start of the app sends
  nothing. The test of the signed installer (release checklist) covers it.

### B-91 Export each rally as a separate video

- Asked by the user on 2026-12-25. An export option that writes each rally to
  its own video file, in place of one video with all rallies.
- Reason: a person who edits the video by hand in a different editor needs the
  rallies as separate clips.
- Built on 2026-12-26. Rallytics can also save each point as its own file
  (`docs/marketing/seo.md`).
- Decisions of the user (2026-12-26): the start button of the Export tab has
  a dropdown with the entry "Export points as separate videos". The entry is
  there only when it makes sense.
- Choices of the implementation (`SeparateVideos`):
  - The arrow of the dropdown shows only for "Only points" and "Only
    favorites" with two or more points. It is the only entry, so the arrow
    does not show without it.
  - The user selects a folder. The export makes a new folder in it, for
    example `Match-points`. Thus it never replaces a file.
  - The file name has the number of the point in the Points list, for example
    `Match-point-007.mp4`. "Only favorites" keeps these numbers.
    The file name has a maximum of 40 characters of the project name, cut
    between two words when possible. The folder has the full project name.
  - The scoreboard, the comments, and the quality are the settings of the
    Export tab. A replay is in the file of its point. A comment ends at the
    end of its point. The set cards and the statistics card are files of
    their own.
  - Each file is a new encode, as in the usual export.
  - The queue has one job for all files. The complete files stay after a
    cancel or an error. After the app closes, the job continues with the
    files that are missing.
- Decisions of the user (2026-12-26): this feature is free. The file names
  have the project name, with a limit of its length.
- Site changes, in all languages. Decisions of the user (2026-12-26):
  - Correct the guides that name separate files as an advantage of Rallytics
    (`guides/bananashot-vs-rallytics` and
    `guides/swingvision-alternatives-windows`). Name the feature on the
    features page and in `guides/cut-dead-time-tennis-video`.
  - The feature is in the release 2.1.0 (`version-scope/2.1.0.md`).
  - These changes go live only with the release that has the feature. Do not
    put them in `site/public` on `master` before that, because each deploy of
    the site publishes that folder.
  - The user selected the options 1B, 2B, 3A, and 4B of
    `design/site-separate-videos/index.html`. The English texts:
    - `guides/bananashot-vs-rallytics`: the table row "Each point as its own
      file" has "Yes, all points or only your favorites, also with the
      scoreboard" for BananaShot. Remove the item "Clips for other editors"
      from "Where Rallytics is better". The last item of "Which one to
      choose" is "You want a tagged library of points: Rallytics." Change
      the version in the table head "BananaShot 2.0.0".
    - `guides/swingvision-alternatives-windows`: remove ", and each rally as
      its own file" from the strengths of Rallytics. In the strengths of
      BananaShot, "a flexible export" becomes "a flexible export (one video,
      or each point as its own file)".
    - `features`, "Export your way": after the first sentence, add "You can
      also get each point as its own video." In "Good for", add "Separate
      clips, ready for your video editor."
    - `guides/cut-dead-time-tennis-video`, "Tips": add "Want to finish the
      video in your own editor? BananaShot can export each point as its own
      file, so the cuts are already done. On the Export tab, click the arrow
      next to **Start export**, and select **Export points as separate
      videos**."
  - Also add the feature to the changelog page of that release.
- Done when: the user turns on the option, and the export writes one playable
  file for each kept rally, in match order.

### B-92 Export only the selected rallies

- Asked by the user on 2026-12-25. The user selects some rallies, and the
  export has only these rallies.
- Now the choice is "Full video", "Only points", or "Only favorites". The
  filter by point detail (B-69) selects by a rule, only in the paid version
  and only with advanced scoring. The user cannot pick rallies one by one for
  one export without a change of the favorites.
- It must work together with B-91: the selected rallies as one video, or as
  separate files.
- The scoreboard shows the correct score of the match for each selected rally,
  as "Only favorites" does.
- Open questions:
  - The place of the selection: the points list of the Points tab, or a list
    on the Export tab.
  - Whether the project saves the selection, or it is for one export only.
  - How it works with the favorites and with the filter of B-69.
  - Free or paid version.
- Done when: the user selects rallies that are not favorites, and the export
  has only these rallies, with the correct score.

### B-93 Ball highlight on the Colors tab

- Asked by the user on 2026-12-26. In some videos, the ball is not clear, and
  the match is not comfortable to watch. The app makes the ball easier to
  see: more contrast and more color saturation, only on the ball.
- The place is the Colors tab. The feature is available only when the project
  has a result of the Advanced detection, because it needs the ball track.
- This is near option B of B-80 (a stronger ball color in each frame). B-80
  prefers the trail, because a position error is very visible with a stronger
  color. Compare the two in one prototype.
- Facts from the code (2026-12-26):
  - The app on `master` runs only the Basic detection, with no ball stage. The
    ball tracker is lab code. Thus this item waits for the Advanced detection
    in the app.
  - The color controls change the full picture. A change on one small area
    that moves is new work in the preview shader and in the export command.
    The two must give the same picture.
- Requirements:
  - Highlight the ball only when the tracker is sure of the position. Do not
    highlight a wrong object.
  - The highlight must not flicker when the tracker misses some frames.
- Open questions:
  - The look: contrast and saturation only, or also a brighter ball, a small
    glow, or a larger ball. Try the looks on real amateur videos.
  - One switch, or a slider for the strength.
  - B-80 and this item: two features, or one feature with two styles.
  - Whether the Medium detection is sufficient. It has the ball track too.
  - Free or paid version (`paid-features.md`, P-4 in `backlog-paid.md`).
- Done when: with the highlight on, the ball is easier to see in the preview
  and in the export, and no wrong object has the highlight.

### B-94 Court line highlight on the Colors tab

- Asked by the user on 2026-12-26. The app makes the court lines clearer, for
  example with more contrast, for a better view of the match. The app finds
  the court in the detection, so it knows where the lines are.
- The place is the Colors tab (proposal, the same as B-93).
- Facts from the code (2026-12-26):
  - The Basic detection already finds the court at the start of each found
    rally, for singles and doubles. Thus this item does not need the ball
    track or the Advanced detection. It can come before B-93.
  - The app does not find the court in each video. A low camera is one known
    cause.
  - The result of the detection does not keep the court positions. The app
    must save them.
- Requirements:
  - The change is only on the lines. It must not draw over a player, the net,
    or the ball. Proposal: change only the pixels near a line that already
    have the line color.
  - The highlight follows the crop, the rotation, and a camera move.
  - With no trusted court, the app shows no highlight. It does not draw lines
    at a wrong place.
- Open questions:
  - The look: more contrast on the real lines, or also a repair of worn lines.
  - One switch, or a slider for the strength.
  - The lens distortion of a wide camera: the real lines are curved, and the
    court model has straight lines.
  - A project with no detection: no highlight, or the user marks the court
    corners.
  - The time between the rallies, where the detection has no court.
  - Free or paid version.
- Done when: with the highlight on, the court lines are clearer in the preview
  and in the export, and the players in front of the lines do not change.

### B-95 Bounce highlight

- Asked by the user on 2026-12-26. When the ball hits the ground, the video
  shows a short animation at that point. It is mostly cosmetic, but it can
  make the match better to watch.
- Examples of the animation (proposal): a ring that grows and fades out, or a
  mark that stays for a moment. The animation lies flat on the court, so it
  uses the perspective of the court model.
- Facts from the code (2026-12-26):
  - The shot data of the detection has the time of the end of each shot, its
    place on the court in meters, and "in" or "out" (`ChainShot`).
  - This data comes from the ball track. The app on `master` runs only the
    Basic detection, with no ball stage. Thus this item waits for the
    Advanced detection in the app, as B-93 does.
- Requirements:
  - Show the animation only for a bounce that the detection saw. Do not show
    it for a calculated landing point (`PredictedEnd`).
  - The time and the place must agree with the video. An animation that is
    early, late, or beside the ball is worse than no animation.
  - The animation does not draw over a player.
- Open questions:
  - The styles, and one switch for this item, B-80, and B-96, or three.
  - A different color for "in" and "out". The detection can be wrong near a
    line, so a color can show a wrong call.
  - The second bounce, and the bounces between the points.
  - The place of the setting. Free or paid version.
- Done when: with the setting on, the preview and the export show the
  animation at the seen bounces, at the correct time and place.

### B-96 Shot highlight

- Asked by the user on 2026-12-26 as an idea ("maybe"). When a player hits
  the ball, the video shows an effect for the shot.
- The user did not define the effect. Examples (proposal): a short flash at
  the contact point, a mark at the player who hits, or a label with the ball
  speed.
- Facts from the code (2026-12-26): the shot data has the start time of each
  shot, the player who hit it (near or far end), and the speed (`ChainShot`).
  It does not have the contact point in the picture. This item waits for the
  Advanced detection in the app, as B-93 does.
- Requirements: show the effect only for a hit that the detection saw. When
  the detection only calculated the shot from the next ball flight, do not
  show it.
- Open questions: the effect; all shots, or only some (for example the serve,
  the fastest shot, or the last shot); the stroke type, which the data does
  not have now; the place of the setting; free or paid version.
- Do this after B-80 and B-95. Make the prototype of the three effects
  together, because too many effects at one time can disturb the viewer.
- Done when: the author selects the effect, and the preview and the export
  show it at the correct shots and at the correct time.

### B-97 One more try of the GPU after a stop of the app

- Done in 2.1.0. The manager found the fault. The fix is on the list for the
  release candidate that the user saw on 2026-12-27.
- The fault: the app writes a mark before the GPU work. After a stop of the
  app during this work, the next start took the mark as a crash of the
  graphics driver. A user can also end the app in the Task Manager or lose
  power. Then each later detection ran on the CPU, with a good GPU.
- The rule now: after one stop, the GPU gets one more try. After a second stop
  in a row, the models that were open stay on the CPU until the app version,
  the driver, the model or ONNX Runtime changes.
- A complete run with GPU work clears the count. One good stage is not
  sufficient: a driver that always crashes in the last stage would then get a
  new try in each run.
- The start of the WebGPU plugin (about 1 s) had the same fault, with its own
  mark. The rule is the same there. A good start clears its count.
- A wrong output and an error of the driver stay final at once.

### B-98 Speed up the search for missed points

- Update of 2026-12-27 (the user): one part goes into 2.1.0. The search skips
  a gap shorter than 30 s when the serves before and after it show that no
  point is missing: a sure server, the same end, and the other side.
- The other speed work stays for a later version. The rule of the user: no
  speed change that loses points, and the same detection on each computer,
  also with no graphics card. Good times are 15 to 20 minutes, or a run in the
  background of not more than about 2.5 hours.
- The first decision, before this update:
- Decided by the user on 2026-12-27: not in 2.1.0. "I wish we could speed up
  the search, but let's leave it for the next version I guess." It is the
  first detection task after 2.1.0.
- The main added time is the look at 4 pictures each second in all gaps
  between the found points.
- Idea: look at 1 picture each second first. Look closer only where the order
  of the serves does not show that the points are complete. The complete gaps
  are 61 % (Yana) and 79 % (Igor) of the gap time.
- Risk: two missed points in a row still look complete.
- The idea was checked only on the saved data of 2 matches.
- The code is on the branches `s5/quick-steps` and `s5/quick-look`. The
  numbers are in the rows of 2026-12-26 in
  `docs/auto-analysis/gap-program.md` (branch `auto-detect`).
- Done when: the search is faster on full matches, and it finds each missed
  point that the search of 2.1.0 finds.

### B-99 Adjust the video automatically

- Asked by the user on 2026-12-27: a single button that keeps the picture
  stable in a video where the camera moved, "so that the user doesn't have to
  do anything".
- Today the user goes through the video and corrects the rotation by hand.
  The Transform tab keeps these corrections as change points (B-47).
- Idea: the app finds the camera movement from fixed things in the background.
- It depends on the experiments for a stable picture. They are an item to plan
  in `docs/auto-analysis/gap-program.md` (branch `auto-detect`, 2026-12-27).
  Do this item only if the movement is reliable.
- Not now. The detection comes first.
- Open questions: does the button make change points that the user can edit, or
  a continuous correction; what does the app show when it is not sure; free or
  paid version.
- Done when: the button gives a stable picture in the test videos where the
  camera moved, and it changes nothing in a video with a still camera.

### B-100 Video files with a different frame rate or sound in one project

- Asked by a user on 2026-12-27 (feedback "Idea", 2.0.0 on macOS, no address
  for a reply). Eight DJI files, 4K HEVC 10 bit: the first file has 30 fps and
  the others have 50 fps; two files have stereo sound and six have mono sound.
  Files 4 to 8 have the same format and look like one recording.
- Decided by the author on 2026-12-28: scope parts 1 and 2 below, in 2.1.0. A
  dedicated session does it.
- Today (B-49) a project accepts files with different formats, but it shows a
  warning. The app reads the format of the first file only
  (`SourceVideo.firstFile`). So the first file sets the highest frame rate of
  the export and the frame rate of the replays. The user cannot select 50 fps.
- In a small test on 2026-12-28 (generated clips, the concat filter of the
  export), files with 30 and 50 fps, stereo and mono, and 44.1 and 48 kHz
  joined with no error. A different picture size and a file with no sound made
  ffmpeg stop.

**Part 1: a different frame rate or number of sound channels**

- The source frame rate of a project is the highest frame rate of its files.
  The export options, the presets and the replays use it.
- The source bitrate comes from the files in the same way, so that a first file
  with a low bitrate does not limit the export.
- Stereo and mono: the export already writes stereo. Check the result only.
- The step by one frame in the preview uses the frame rate of the file at that
  time.

**Part 2: a different sound rate, or a file with no sound**

- The export writes one sound rate for all its parts. It renders long exports
  and replays in parts and then joins them with no new encode, so all parts
  must have the same sound format.
- The slow sound of a replay uses the sound rate of its own file.
- The app finds for each file if it has sound. A range of a file with no sound
  gets silence, also in a clip that crosses into a different file.
- The detection needs sound. Check what it does when only some files have
  sound, and that a different frame rate does not change the times of the
  points.

**The warning**

- No warning for a different frame rate, number of channels or sound rate, or
  for a file with no sound.
- The cover picture in a file (an `mjpeg` stream with `attached_pic`) is not a
  part of the format.
- The warning stays for a different picture size, pixel shape, rotation, pixel
  format or codec. It names the files that are different and says what is
  different, for example "File 1 is 1920x1080, the others are 3840x2160". A
  user can then remove a wrong file.
- The report in the feedback form stays.

**Out of scope:** files with a different picture size or shape (the crop, the
zoom, the replays and the scoreboard use one picture size), and files with
different colors, for example HDR and normal video.

**State on 2026-12-28:** built and merged into master (parts 1, 2 and the
warning).

- The preview: mpv plays the next sound too early after a file with no sound,
  and opens the sound device again for a different sound format. So the
  preview gives silence to a file with no sound and one sound format to all
  files (`JoinedPreview`).
- The detection reads each file separately. It needed no change.
- Checked on Windows with test clips of 30 and 50 fps, stereo and mono, 44.1
  and 48 kHz and no sound: the export (`MixedFilesExportTest`), the preview in
  the real player (`JoinedPreviewCheckMain`) and the detection
  (`MultiPartCheckMain`).
- On macOS, the CI job `macos-test` runs `MixedFilesExportTest`. The Windows
  test job has no ffmpeg and skips it, so run it on a PC with the bundled
  ffmpeg after a change of the export.
- Not checked: the preview and the detection on macOS, and the DJI files of
  the user.
- Known limit, also with equal files: in the export, the sound can be up to
  about 20 ms too early after each file boundary. For files with a different
  frame rate or sound, this is corrected.

- Done when: a project of files with 30 and 50 fps, stereo and mono, 44.1 and
  48 kHz, and one file with no sound has no warning; the preview, the
  detection and the export work with it; the export can have 50 fps; picture
  and sound stay together at each file boundary, in replays and in separate
  videos (B-91); a project of equal files gives the same export as before.

### B-101 A watermark on videos with detected points

- Decided by the author on 2026-12-28, in the scope of 2.1.0. The purpose: more
  people learn about the app.
- An exported video has the watermark when at least one of its points comes
  from the automatic detection (`PointV1.auto`). A video with only hand-marked
  points has no watermark.
- A switch in the scoreboard settings turns it off, at any time and for free.
  It is on by default. The watermark does not need a visible scoreboard.
- The look: the ball of the logo in light lime (`#D3F35A`). The seams and
  the play triangle are holes, so the video shows through them. Next to it are
  "BananaShot" in white and "POINTS FOUND BY AI" in the lime of the ball. All of
  it has 95 % opacity and a soft shadow. The text is a brand text: English in
  all languages.
- The animation is only at the start of each exported video (the author,
  2026-12-28): only the ball for 0.5 s, then the words roll out from the ball in
  0.8 s. After that the watermark stays open to the end. A very short video
  starts open.
- The place: the bottom right corner. It uses a different corner when the
  scoreboard is there. There it ends 6 % of the width before the right edge
  (the author, 2027-01-01): YouTube puts the icon of the channel in this corner
  and covered the text. The icon uses 52 px of each player, so the watermark is
  free of it in a player of about 870 px or wider. The author did not want the
  bottom left corner.
- The author changed it on 2026-12-28 after the first version: the watermark
  also shows in the video of the Points tab and of the detection review, it is
  10 % smaller (1 em = 1.755 % of the width at 16:9), and it is nearer to the
  side edge (1.4 % of the width; the bottom right has 6 % since 2027-01-01).
- The "BananaShot app" line of the scoreboard follows only its own switch. The
  watermark does not hide it (the author, 2026-12-28).
- The public texts say it clearly: videos with detected points have a small
  watermark, it helps more people find the app, and the user can turn it off
  at any time, for free. The texts "no watermark" (Pricing page, YouTube,
  AlternativeTo) must change with the release of 2.1.0.

### B-102 The time left of the detection on a PC with no SMT

- In 2.1.0. A PC with 8 cores and 8 logical processors showed 2 h 39 min for a
  run of 74 min.
- The estimate uses the real count of the cores. The threads of the models did
  not change.
- The measured speed of a step gives the time of that step only. The lab runner
  keeps the old rule, because its times are from a different PC.
- The total bar does not go back when a later step becomes longer.
- Not measured: a computer with 4 real cores or fewer. On such a computer with
  a GPU, the estimate can be short.

### B-103 How regularly people use the app

- Decided by the user on 2026-12-28, for 2.1.0. The question: which part of
  the users are regulars, and which part uses the app only sometimes?
- The app counts the different days with active use in a month, on the device.
  It sends one mark when the count reaches a milestone: the 2nd, the 4th and
  the 8th day. The mark of the first day is `user_month`, which exists already.
- Days, not sessions: five starts in one evening are one match, not a habit.
- Milestones, not the exact number: with few users, the numbers 23 and 24
  could connect two sessions. There is no user ID.
- The cockpit shows four groups for each month: randoms (1 day), occasionals
  (2 or 3 days), regulars (4 to 7 days) and ultras (8 days or more). A group is
  the number of one milestone minus the number of the next one.
- Only for the month. The count of the users of a week stays as it is.
- Limits: one person with two computers counts as two users. The users with the
  statistics off do not count. The groups of a month are final only at its end.
- The privacy texts of the app and of the site name the marks. The server must
  accept the marks before the release.

### B-104 The switch "Use the GPU" does not stop the GPU video read

- Found in the release check of 2.1.0 (2026-12-28). The switch "Use the GPU"
  of More options turns off only the GPU of the models. On Windows, the
  detection still reads the pictures of the video with the GPU (d3d11va,
  else dxva2, `RoughMedia.HwDecode`). The line "Runs on: the processor (the
  GPU is turned off)" is then not fully true.
- A user who turns the GPU off because of driver problems still gets the GPU
  read. When the GPU read fails, the CPU reads the remaining pictures, and
  the app uses the CPU read until it closes.
- Not changed for 2.1.0 (the manager, 2026-12-28): the read runs in a
  separate ffmpeg process with a CPU fallback, the pictures are byte-equal,
  and a change also touches the time estimate just before the release.
- Done when: with the switch off, the video read uses the CPU, and the time
  on the Start button uses the costs of the CPU read.

### B-105 German texts mix "du" and "Sie"

- Found in the release check of 2.1.0 (2026-12-28). Most German texts use
  "du". About 12 texts use the formal "Sie", for example
  `detect.result.step1` to `step3`, `detect.vcheck.slide.*`,
  `detect.review.gapItem.addTip` and `export.sameAsSource.text`. The mix is
  older than 2.0.0.
- Done when: all German texts of the app and of Help use "du".
- Other languages with two words for one thing (the fit check of 2.1.0,
  2026-12-28): Spanish "ordenador", "computadora" and "equipo", and "agregar"
  and "añadir"; Chinese 检查 and 审阅 for the review. In Chinese, a space is
  missing before the number in "找到了38 个".

### B-106 Faults from the app check of 2.1.0 on a Mac

- Found on 2026-12-28 in the app check of the signed test build on an M1.
  The Mac was operated in the background, so a fault can look different for
  a real user. Not corrected for 2.1.0.
- The hint "New: Detect can find the points in your video for you." stays
  over the Detect wizard and covers the start of the title of step 3.
- The total bar of a detection jumped from 35 % to 53 % at the start of the
  deep search (a clip of 10 min). It did not go back.
- Export > Advanced shows "Detected GPUs: none".
- The English UI shows a decimal comma ("0,5 s") when the region of macOS is
  Russian.
- Help over a modal dialog: open Help, then Points > Scoreboard settings.
  Help (`HelpDialog`, modeless, owned by the main window) stays above the
  modal dialog and covers most of it. Its close button does nothing until
  the dialog closes, because the modal dialog blocks it. Not corrected: a
  modal exclusion of Help also changes Windows, and no Mac test is possible
  now.
- Done when: each fault is corrected or closed with a reason.

### B-107 Lines to level the picture on the Transform tab

- The author, 2026-12-28: a leveling help for the Transform tab. It draws 4
  horizontal lines across the picture at different heights, so that the user
  can level the picture more easily.
- Today the user turns the picture with the rotation handle or the two
  rotation sliders, and there is no straight line to compare with.
- The lines stay horizontal while the picture turns under them. The user
  compares them with the baselines, the net and the fence.
- `CropEditorOverlay` draws the crop rectangle and the handles in the player.
  The lines can use the same overlay.
- The lines show only in the editor. They are never in the export, the export
  preview or the thumbnail.
- Open: when the lines show (a switch, or only while the user changes the
  rotation). Make some options for the author first.
- Related: B-99 (the rotation).
- Done when: the author can level a tilted video with the lines, and the
  exported video has no lines.

### B-108 The last comment color is the default in all projects

- The author, 2026-12-28: remember the last color of a comment, and use it by
  default globally, for any project.
- Today the last color is saved in each project (`commentDefaults` of the
  project file, `CommentDispatcher`). A new project starts with the standard
  color again.
- The last style, size and opacity of a comment are already global
  (`CommentStyleDefaults`, in the app settings). Save the color there too.
- A project that already has its own last color: the global color wins,
  because the author wants one default for any project. Comments that exist
  never change their color.
- The comments of a replay use the same default.
- Done when: the user picks a color in one project, and the next new comment
  has this color in each other project, also after a restart of the app.

### B-109 The counts above the points list work as filters

- The author, 2026-12-28: on the Points tab, make the number of markers and
  the number of favorites clickable, so that they work as filters.
- Today `EventsHeader` shows three counts above the list: markers (flag),
  favorites (star) and comments. They are only text with an icon.
- A click on a count shows only these rows in the list. A second click shows
  all rows again. The active count must look pressed, so that the user knows
  why rows are missing.
- The filter changes only what the list shows. It does not change the points,
  the score, the timeline or the export.
- Open, for the options for the author: does the count of the comments work
  the same way; can two filters be on at the same time; what occurs when the
  user adds a point, or when the current point is not in the filter.
- Related: B-69 (filter and export by point detail, paid). This item is only
  a quick view of the list.
- Done when: a click on the markers or on the favorites shows only these rows,
  and a second click brings the full list back.

### B-110 The pause icon changes late on a very short video

- Found in the smoke test of 2.1.0 on the Mac (2026-12-29): on the Points tab
  with a video of 4 s, the video stops at once after a pause, but the button
  shows the pause icon for about 1 s more. In a video of 10 min it changes at
  once.
- The icon waits for the "pause" event of mpv (`MpvSwingMediaPlayerAdapter`).
  Why this event is late is not known. To find it, log the time of the click
  and the time of the event.
- Small correction: `togglePlayPause` shows the new state at once, and the
  event of mpv confirms it.
- Done when: the icon changes at once on `ui-smoke.mp4`, on Windows and on
  the Mac.

### B-111 Blur areas of the video

- The author, 2026-12-29: blur some areas of the video, for example a person
  who does not want to be in the video, or an advertisement. A gentle blur
  does not change the experience of the match, and it makes it easier for
  people to post the video.
- The user draws an area on the picture, and the app blurs it. More than one
  area is possible. The app does not change the original file.
- The blur must be in each picture that leaves the app: the export, the
  replays, the separate videos of the points, and the thumbnail. The preview
  shows the same blur. An area that is blurred in the preview but not in the
  export is a privacy fault.
- An area belongs to the video picture, not to the screen. It stays on its
  place in the scene when the user changes the zoom, the position or the
  rotation (`CropGeometryMath`).
- The scoreboard, the comments and the watermark are above the blur.
- For a person, the blur must be strong enough that nobody can recognize the
  person. For an advertisement, a gentle blur is sufficient.
- First step (proposal): areas that do not move. They are sufficient for a
  banner on a fence or a person on a bench with a fixed camera. An area that
  follows a person who walks needs tracking, and that is a later step.
- Open, for the options for the author:
  - The place: a new step next to Colors and Transform, or a part of
    Transform.
  - The shape: rectangle, ellipse, or both. A soft edge, and a slider for the
    strength.
  - The time: the full video, or a start and an end for each area. The change
    points of Colors and Transform can be a model, also when the camera moves.
  - A player in front of a blurred area becomes blurred too. Decide if the
    app only warns about this, or keeps the players sharp (this needs the
    outline of the players).
  - Free or paid version.
- Not checked: the effect of the blur on the export time.
- Related: B-107 (Transform tab), B-93 and B-94 (they also change only a part
  of the picture, in the preview and in the export).
- Done when: the user blurs an advertisement and a person at the side of the
  court, and the two are blurred in the preview, in the export and in the
  thumbnail, also after a change of the crop.

### B-112 Connect the app to the AI agent of the user

- The author, 2027-01-01: let the AI agent of the user work with the app, for
  example through MCP. The app does the exact work: the points, the score, the
  statistics, the export, the history and the review screen. The agent answers
  questions, gives advice and does repeated work.
- What the author wants most (2027-01-01):
  - **Coach:** the agent reads the match history and answers questions. It
    finds the strong and the weak parts of the game, and gives advice on the
    goals for the next match. It follows the changes across the matches, and
    checks if a goal is met.
  - **Work in bulk:** for example, import several videos, run the detection on
    each, and report which matches need a review.
- Other ideas of the author:
  - Scoreboard styles that the agent makes. `ScoreboardScene` is already a list
    of shapes and texts, so a style file can describe it. The agent gives the
    style to the app, and the app checks it and saves it.
  - Comments that the agent adds to the video.
  - The agent runs the detection, then reviews and corrects the result, and
    marks the winners.
- Why it fits (the author, 2027-01-01): the agent does not have to invent its
  own way to get the data from a video, and the user can see and check the data
  in the app.
- Facts for the coach:
  - `MatchStat` has the statistics of one match. The comparison of matches, the
    players and the goals are a part of B-113.
  - First serves, double faults, winners and errors need advanced scoring.
    Basic scoring gives the points won on serve and on return, the break
    points, the deuce games and the short and long points.
  - One match is a small sample. With 60 serve points, a change of about 10
    percentage points between two matches can be chance. The opponent also
    changes the numbers.
- Proposals for the coach (not decided):
  - The app gives the number of points with each percentage, so that the agent
    does not make a conclusion from too few points.
  - The agent suggests a goal, and the app stores it (B-113). Thus a new chat
    of the agent knows the goals.
  - Each piece of advice names its points, so that the user can watch them in
    the app.
- Facts for the review by an agent: in the test of 2026-10-15
  (`docs/ai-points/claude-marking-log.md`), Claude marked one match by eye in
  about 7 hours, with a precision of 80 %. It knew the winner for 13 of the
  first 69 points. Thus our detection does the full match, and an agent can
  look only at the doubtful points. Test this before the work on it.
- Decided by the author on 2027-01-01: the agent does not use the project files
  directly, above all not to write. It asks the app, and the app reads and
  writes.
  - Reason for writes: the Points tab writes `score.json` from its own copy, so
    a change from outside can be lost. The app also checks each change.
  - Reason for reads: the agent gets the same numbers as the user sees, and the
    file format can change.
- Proposed rules (not decided):
  - The changes of the agent have a mark, and the user can remove them all in
    one step.
  - The connection is off by default. Pictures of the video need a separate
    permission, because they go to the AI company of the user.
- Proposed order (not decided):
  1. A button that copies the history and the statistics as text for any AI
     chat. It needs no MCP, and it shows if the users want the coach.
  2. A local MCP server that only reads the matches and the statistics, and
     writes the goals.
  3. Work in bulk: import, detection, export.
  4. Scoreboard styles and comments. Then the review of doubtful points, if the
     test is good.
- Open: free or paid version; how many users have an agent that can connect to
  a desktop app.
- Related: B-113 (the match library, a separate idea: the agent can read it),
  B-74 (statistics insights), B-77 (ratings), B-71 (announcements).
- Done when: the user asks an agent about the matches, gets an answer with the
  correct numbers of the app, sets a goal, and sees after the next match if the
  goal is met.

### B-113 Match library: the history of the players

- The author, 2027-01-01, a direction for the future: go beyond videos, and
  store the full history of the games of one player or of several players. The
  app becomes a library of the knowledge from the videos.
- This item is separate from the AI agent (B-112). The library is useful with no
  AI, and B-112 is one way to use it.
- Decided by the author on 2027-01-01: a match is the main record, and the video
  is an optional part of it. The user can delete a large video and keep all the
  knowledge of the match.
- Decided by the author on 2027-01-01: the app tracks the players across the
  matches. The user can specify which player is the user, or mark a player as a
  kind of "favorite person".
- Facts of the code:
  - The points, the score and the statistics settings are small files in the
    project folder. The Stats tab reads only these files, so it does not need
    the video. The Points tab does not open a project with a missing video.
  - The shots, the bounces and the player positions of the advanced detection
    are in a facts file in the project folder (`DetectionFacts`, branch
    `auto-detect`).
  - The project does not store the date of the match. The Share tab reads the
    date of the video file, so the date is lost with the video.
  - A player is only a name in one project. Nothing connects the same player in
    two projects.
  - To delete a project also deletes its match data.
- Agreed by the author on 2027-01-01:
  - A player is a record with an id. Each side of a match has one player, or
    two in doubles. For old projects, the app suggests the players from the
    names, and the user confirms. The user can join two spellings of a name.
  - The user can follow several players, for example a child or a student. One
    of them is the main player: the library opens with this player. A followed
    player can have the mark "This is me", so that the agent of B-112
    understands "my serve".
  - The name in the video stays free text. It does not change the connection to
    the player.
  - In doubles, the statistics are for the pair: the score says which side won
    a point, not which of the two players.
  - Keep the events (the points, the shots), not only the percentages. Then a
    new or corrected statistic also works for old matches.
  - Each value shows its source: marked by the user, detected and checked, or
    detected and not checked.
  - The library has its own screen: the matches of a player, the changes across
    matches, the results against one opponent, and the goals.
  - A goal uses a key of `MatchStat`, for example "second serve points won: 50 %
    or more in the next 3 matches". The user sets it, and the app shows the
    result.
  - All other players are saved too. The user can open an opponent and see the
    results, and does not have to follow this player.
  - After the user names the players of a match, the app asks one time if the
    user wants to follow one of them. In the next match, the app connects the
    same name, and the user can correct it.
  - The screen uses "Follow" or "My players", not "favorite": the app already
    uses "favorite" for points.
  - The library has an export and a backup, because the user cannot make it
    again when the videos are gone. B-114 in `backlog-paid.md` has the ways.
- Proposed first step (not decided): store the date of the match in the
  project now. It is small, and a date that is lost later cannot come back.
- Decided by the author on 2027-01-01: the free version does not get a weak
  version of the library. It is less useful, and it does not show how good the
  full version is, so it does not impress the user. A free user gets the full
  version for a limited time: a trial, or access at some points in time.
- Proposals for the free version (not decided):
  - The library is one complete paid feature. The free version stays a complete
    video tool, as now.
  - The first trial is 30 days, with the matches of the user. It starts when the
    user has some matches, for example 5, and opens the library. An empty
    library does not impress. The old projects fill it.
  - Later, the full library opens again for a short time, for example for 3 days,
    at most one time in 3 months, and only if there are new scored matches. The
    user then sees new results. The time limit is the protection: a rule with
    only a count of matches is easy to abuse with random videos (the author,
    2027-01-01).
  - The trial needs no account. The app stores the trial on the PC. A user who
    wants to cheat can start it again, and that is acceptable.
  - A sample library with many matches of a sample player shows the full version
    at any time.
  - After the trial, the projects, their statistics and the export of the match
    data work as before. The app keeps the match data, so the library is
    complete when the user buys it.
- Open: can the user add a match that has no video, for example only the score;
  what the app stores about other players, because they
  did not agree to it.
- Related: B-112 (the AI agent), B-74 (statistics insights), B-77 (ratings).
  In `backlog-paid.md`: B-114 (accounts, backup and sync) and P-4 (the two tiers
  of the detection).
- Done when: the user opens a player, sees all matches of this player and the
  changes across them, also for a match with a deleted video.

### B-115 Estimate the level of a player

- The author, 2027-01-01: the app estimates the level of the player, for example
  on the scales NTRP and UTR. This item is more interesting than the match
  summary in words (B-74).
- Reason (the author, 2027-01-01): many countries have no calibrated rating of
  amateur players. There, an estimate of the app is the best that a player can
  get.
- What follows from this reason: the app cannot only ask for the rating of the
  opponent, because the opponent has no rating too. The estimate must also work
  from the play in the video.
- Possible inputs (not decided):
  1. The play: serve speed, serves in, shot speed, depth, rally length, errors.
     They need the advanced detection.
  2. The results against other players in the match library (B-113). They give
     the order of the players in one group, also with no official rating. One
     player with a known rating connects the group to the scale.
  3. A few questions to the user about the strokes, as in the self-rating
     guides.
- Facts:
  - A first estimate by hand on one match of the author (2027-01-01) gave NTRP
    2.5 to 3.5 and UTR 2 to 4. A part of it was judgment. No check with a known
    rating was possible.
  - We have no matches of players with a known rating. Without them, we do not
    know how good an estimate is.
  - The opponent changes most of the numbers. One match is a small sample.
  - Our speed is the average from the hit to the bounce. A radar shows a higher
    value, so the published serve speeds are not directly comparable.
  - NTRP has separate levels for men and women. UTR has one scale for all.
  - The ratings of B-77 use a fixed scale from 0 to 10. They are not a level.
- Proposed rules (not decided):
  - Show a range, not one number. The range gets smaller with more matches.
  - Show the reasons, and what the next level needs.
  - Say that it is an estimate of the app, not an official rating.
- Proposed order (not decided):
  1. Collect matches of players with a known rating, from different levels, with
     the permission of the players.
  2. Test which inputs separate the levels, on matches that did not set the
     rule. Use the skill `experiment`.
  3. If the test is good: show the estimate for one match, as experimental.
  4. Add the results of the match library.
- Open: where the matches with a known rating come from; may the app use the
  names NTRP and UTR, or does it need its own scale; free or paid version.
- Related: B-113 (the match library), B-77 (ratings), B-74 (match summary),
  B-112 (the AI agent).
- Done when: the user sees an estimated level as a range, with its reasons, and
  a test on players with a known rating shows how often the range is right.

### B-116 Serve order at a typed score that puts a finished game back

- Added on 2027-01-01. A fault of 2.1.0, so all users get the correction.
- The fault: the user typed a score (Override score) after a point, for example
  40-40, but the marked winners had ended the game at that point. ScoringEngine
  kept the game end: the serve went to the other player one game too early, on
  the scoreboard of the video, in the export and in the statistics. Found on a
  match of the user: point 76 was typed as 40-40, and the scoreboard showed the
  wrong player serving from point 77 on.
- The rule: a typed score puts back the game that the point had ended (or a
  table tennis game) when the typed points are not 0-0 AND the typed games or
  sets are not the ones that the engine has after the game end. Then the game
  did not end: the point gets no "game won" and no "set won" flag, and the
  server of the game stays. When only points are typed (for example 15-0,
  because the first point of the next game is not in the video), or the typed
  games and sets are the ones of the engine, the game end and the change of the
  server stay. A typed score that only skips games (points 0-0) does not change
  the serve order: nobody knows who served the skipped games. (The manager
  corrected the first rule on 2027-01-01: points alone put back the game.)
- Decided by the user on 2027-01-01 ("Yes, fix it", to "Should I have this fixed
  in the scoring itself?"), with these points:
  - In existing projects with such a typed score, the serve ball on the
    scoreboard can change.
  - Server marks of the user stay and win over the computed server.
  - The winners and the score do not change.
- Scope: the next version.
- Done in `ScoringEngine.Match.applyOverride`, tests in `TypedScoreServeTest`.
  Checked on copies of the 31 projects of the author (read only): 3 projects
  change (2 with other servers, 1 with only the game flag).
