# BananaShot

A desktop application that helps tennis, padel, beach tennis, and table tennis players turn full‑match recordings into compact, watchable videos. You can remove dead time between points, track the score, and export a final video with a scoreboard overlay.

- Site and download: <https://banana-shot-editor.app/>
- Releases: [GitHub releases](https://github.com/zipper2110/banana-shot/releases)

## Documentation

- Open work and the order of the work: [docs/backlog.md](docs/backlog.md)
- Package and dependency rules: [docs/architecture-rules.md](docs/architecture-rules.md)
- Steps of a release: [docs/release-checklist.md](docs/release-checklist.md)
- Windows packaging: [distribution/windows/README.md](distribution/windows/README.md)
- UI test lanes and the packaged smoke checklist: [qa/windows/ui-smoke.md](qa/windows/ui-smoke.md)
- Landing site: [site/README.md](site/README.md)
- Usage statistics server: [analytics-worker/README.md](analytics-worker/README.md)
- Feedback server: [feedback-worker/README.md](feedback-worker/README.md)
- Private dashboard of the numbers (cockpit): [cockpit-worker/README.md](cockpit-worker/README.md)
- Marketing strategy and the plan for the first users: [docs/marketing/strategy.md](docs/marketing/strategy.md)
- Padel support and its improvements (B-45): [docs/padel.md](docs/padel.md)
- Table tennis support and its decisions (B-79): [docs/table-tennis.md](docs/table-tennis.md)
- Changes for macOS support (B-13): [docs/macos/b-13-macos.md](docs/macos/b-13-macos.md)
- Plan for more languages in the app (B-11): [docs/localization/b-11-localization.md](docs/localization/b-11-localization.md) (the tasks are in one file for each epic, see "Epics")
- Brainstorm and trial plan for AI points detection: [docs/ai-points/ai-points-trial.md](docs/ai-points/ai-points-trial.md)
- Point details: serve faults, errors, and the scoring modes (B-68): [docs/point-details/b-68-point-details.md](docs/point-details/b-68-point-details.md)

## Key features

- Projects: create a project from a video. Open, rename, and delete projects.
- Sports: tennis, padel, beach tennis, and table tennis. A padel project can
  use the golden point, the star point, and Americano matches. See
  [docs/padel.md](docs/padel.md). Beach tennis uses the tennis counting (see
  [docs/beach-tennis.md](docs/beach-tennis.md)). Table tennis uses rally
  scoring: games to 11, best of 3, 5, or 7 games (see
  [docs/table-tennis.md](docs/table-tennis.md)).
- Points: mark the start and the end of each point. Edit points, delete
  points, and mark favorites. Add comments.
- Scoring: give each point a winner. The app computes the games, sets, and
  tiebreaks for the selected match format.
- Scoreboard: many scoreboard styles (one for padel), with a position, player colors, and
  other settings.
- Statistics: statistics of the match and of each set.
- Colors and Transform: color, crop, and rotation of the video.
- Export: the full video, only the points, or only the favorites. The export
  can show the scoreboard, the comments, a statistics card, and set
  summaries. A queue keeps the exports after a restart. The export can use
  hardware encoding.
- Help: an overview page and a help page for each tab.
- Languages: English, Spanish (Spain and Latin America), Russian,
  Portuguese (Brazil and Portugal), French, German, Japanese, and Chinese
  (Simplified and Traditional). The app starts in the Windows language if it
  has this language. Otherwise it starts in English. The user can change the
  language in More → Settings. The export can use another language for the
  video texts. The translations are machine translations (see
  [CONTRIBUTING.md](CONTRIBUTING.md), "Translations").
- Feedback: send a problem, an idea, or a question to the author from the
  app.
- Updates: the app shows when a new version is available. "Update and
  restart" installs it.

## Tech stack

- UI: Swing with FlatLaf (Kotlin/JVM)
- Preview: libmpv (JNA binding), GPU rendering with a custom FFmpeg-parity shader
- Export: FFmpeg as a separate process, optional hardware encoding
- Project files: JSON (Jackson)
- Runtime: a bundled JDK 25 runtime
- Packaging: Velopack setup EXE for Windows, signed with a Certum code
  signing certificate
- Servers: Cloudflare Workers with D1 for the usage statistics, the feedback
  reports, and the cockpit. The landing site is static HTML on Cloudflare.

## Project status

- Version 1.2.0 came out on 2026-10-17. The first public release, 1.0.0,
  came out on 2026-10-06. The development version is `1.3.0-SNAPSHOT`.
- The released app is for Windows x64. The macOS version (Apple Silicon,
  macOS 15 or later) is in progress (B-13): it builds, signs, notarizes, and
  updates, but it is not released yet. The plan and its status are in
  [docs/macos/b-13-macos.md](docs/macos/b-13-macos.md).
- The open work is in [docs/backlog.md](docs/backlog.md).

## Getting started (development)
### Prerequisites
- JDK 25 (the build and the bundled runtime use JDK 25; the bytecode target is 17).
  With an older JDK, Maven stops at the start with the message "BananaShot needs
  JDK 25". Set `JAVA_HOME` to a JDK 25 folder. Do not start the app on an older
  JDK: JDK 22 has an old `msvcp140.dll`, and the detection cannot use ONNX
  Runtime with it.
- Maven 3.9+
- FFmpeg (ffmpeg/ffprobe) and libmpv. The script below gets the pinned
  versions.

On Windows, provision the pinned native runtime before launching from IntelliJ
or another source-run configuration:

```powershell
.\distribution\windows\Get-NativeDependencies.ps1
```

This places libmpv under `target/native/windows-x64/mpv` and FFmpeg under
`target/native/windows-x64/ffmpeg`, which source runs prefer over machine-wide
installations. Packaged Windows builds already include the same pinned runtime.

On an Apple Silicon Mac (development only, B-13), get the pinned libmpv and
FFmpeg for macOS:

```bash
distribution/macos/get-native-dependencies.sh
```

The script places libmpv under `target/native/macos-arm64/mpv` and FFmpeg
under `target/native/macos-arm64/ffmpeg`. Source runs use these folders. If
`target/native/macos-arm64/mpv` does not exist, source runs use the libmpv of
Homebrew (`brew install mpv`) in `/opt/homebrew/lib`. To build the files from
source, see [distribution/macos/README.md](distribution/macos/README.md).

### Data folder of a development run

Only one instance of the app runs for each user account. The app locks
`instance.lock` in its data folder. By default, a development run uses the
same data folder as the installed app (`%APPDATA%\BananaShot` on Windows,
`~/Library/Application Support/BananaShot` on macOS). Then an open
installed app blocks the development run: the run shows "BananaShot is
already running" and quits.

To use a separate data folder, set the system property
`-Dbananashot.appDataDir=<folder>` or the environment variable
`BANANASHOT_APP_DATA_DIR` in the run configuration.

### Window size for a layout check

The main window opens at 1200 × 800, the size of the first start and of the
UI flow tests. To open it at an exact size, for example to check a
translation, give the program argument `--window-size=<width>x<height>`, or
the VM option `-Dbananashot.windowSize=<width>x<height>`. The size is in
Swing units: at a Windows display scale of 125 %, 1200 × 800 fills
1500 × 1000 screen pixels. A restart after a language change keeps the size.

```
mvn exec:java -Dexec.args="--window-size=1200x800" -Dbananashot.language=es
```

### Usage analytics in a development run

A development run has no analytics properties. Thus it sends no usage
statistics and does not show the consent dialog. With the properties, the run
sends the essential statistics at once. To see the dialog:

1. Add these VM options to the run configuration. You can use the
   production Worker. A development run sends the version `<x>-SNAPSHOT`,
   so you can find its rows (B-9 decision 18). The app accepts only https.
   - `-Dbananashot.analytics.endpoint=https://<host>/v1/session`
   - `-Dbananashot.analytics.privacyUrl=https://<host>/privacy`
   - `-Dbananashot.analytics.noticeVersion=1`
2. Delete the values `analytics.choice` and `analytics.noticeVersion` in the
   preferences node `org/litvin`. On Windows, they are in the registry key
   `HKCU\Software\JavaSoft\Prefs\org\litvin`. Java writes a `/` before each
   capital letter, so the second name is `analytics.notice/Version`. The
   installed app uses the same values. The app then asks again:

   ```powershell
   Remove-ItemProperty -Path 'HKCU:\Software\JavaSoft\Prefs\org\litvin' -Name 'analytics.choice','analytics.notice/Version' -ErrorAction SilentlyContinue
   ```

### Build information and the build expiry

The Maven phase `generate-sources` makes
`target/generated-sources/kotlin-templates/org/litvin/license/BuildInfo.kt`
from `src/main/kotlin-templates`. It contains the build date (UTC) and the
version from `pom.xml`. Each build expires 6 calendar months after its build
date.

IntelliJ does not run `generate-sources`. An IDE run uses the `BuildInfo.kt`
of the last Maven build, with its old build date. If no Maven build ran for 6
months, an IDE run opens in expired mode. To fix this, run one Maven build:

```bash
mvn -DskipTests package
```

Warning: a development run and the installed app use the same preferences
(`HKCU\Software\JavaSoft\Prefs`), also with a different data folder. Thus,
they share the saved time and the expired-mode flag. A manual clock test with
a development build changes the installed app. For example, a clock set to
2028 makes the installed app open in expired mode until it gets a server time.

### Build
```bash
mvn -DskipTests package
```

### Tests
- Run full test suite:
  ```bash
  mvn test
  ```
- Quick run for architecture dependency hygiene only:
  ```bash
  mvn -q -Dtest=ArchitectureDependencyHygieneTest test
  ```

## Testing UI flows

Which checks to run, and when, is in [docs/check-levels.md](docs/check-levels.md):
a task check after each task, a periodic check, and a full check before a
release or after a large-scale change. Run these commands from the repository
root with JDK 25 selected.

| Lane | Command | Use it for |
| --- | --- | --- |
| Fast checks | `mvn -B test` | CI runs it after each push. Locally, run only the test classes of the changed code (Level 1). |
| Deterministic Swing flows | `mvn -B -Pui-flow verify` | Levels 2 and 3: import/restart, editing across tabs, scoring, export configuration, and recovery flows. It uses fake media/export services so it is repeatable and fast. |
| Packaged Windows smoke | `pwsh -File qa/windows/Run-UiSmoke.ps1 -KeepArtifacts` | Before a release or after changing mpv, FFmpeg, packaging, or native UI integration. It drives the real packaged application against the checked-in sample clip. |

The UI-flow suite creates isolated app data and retains diagnostics under
`target/ui-test-artifacts` only when a test fails. The packaged smoke runner
prints its isolated app-data directory, report, and artifacts paths under
`target/ui-smoke`; these outputs are intentionally ignored by Git.

For the exact packaged-smoke checklist and report requirements, see
[qa/windows/ui-smoke.md](qa/windows/ui-smoke.md). The runner first runs
`NativeSmokeIT` (Maven profile `ui-smoke`) with the natives of the packaged
app. This test does a real FFmpeg export and checks that the adjustment
controls change the mpv preview and the exported video. Then you do the
manual checklist in the packaged app.

### Run

The main class is `org.litvin.SwingMainApp`. To start the app from Maven:

```bash
mvn compile exec:java
```

`exec:java` ignores `-Dexec.mainClass`. To start a different main class, use
`-Dapp.mainClass=<class>`.

On macOS, the trackpad pinch zooms the Points timeline. `exec:java` runs the
app in the Maven JVM, so give the option for the pinch in `MAVEN_OPTS`:

```bash
MAVEN_OPTS="--add-exports=java.desktop/com.apple.eawt.event=ALL-UNNAMED" mvn compile exec:java
```

Without this option, the pinch does nothing. Cmd + wheel still zooms.

### Scoreboard previews

To see the scoreboard styles without the app, render a preview sheet. Each
row is one style, and each column is one variant (title and credit, no title,
padel). The default output is `target/scoreboard-preview/scoreboards.png`.

```bash
mvn -q test-compile exec:java -Dexec.classpathScope=test -Dapp.mainClass=org.litvin.export.scoreboard.ScoreboardPreviewMainKt "-Dexec.args=--styles=STADIUM,STADIUM_COMPACT"
```

Leave out `--styles` to render all styles. Use `--out=<file.png>` for a
different file and `--scale=<number>` for a different size.

## CI
- `ci.yml` runs `mvn test` on pushes and pull requests to `main`/`master`.
- `windows-release.yml` builds, tests, signs, and publishes a Windows release.
  A tag push makes a draft GitHub release. See
  [docs/release-checklist.md](docs/release-checklist.md).
- `release-age-reminder.yml` runs each Monday. It opens an issue when the
  newest release is older than 4 months, because each build expires 6 months
  after its build date.
- The architecture dependency hygiene test (`org.litvin.ArchitectureDependencyHygieneTest`) is part of the suite and will fail the build on violations.

## High‑level architecture
See: [docs/architecture-rules.md](docs/architecture-rules.md)

## Roadmap
The pre-release and post-release work is in [docs/backlog.md](docs/backlog.md).

## Contributing
- Read [CONTRIBUTING.md](CONTRIBUTING.md). The project does not accept
  outside code contributions now.
- Keep EDL/score models versioned and migration‑ready.

## Privacy

### Usage analytics
- A release build sends anonymous usage statistics at two levels. The
  essential statistics are on by default: app version, OS family, session
  length, error counts, a range for the number of sessions, and marks for the
  first use in a week and in a month. The extended statistics add counts of
  the tabs and features in use and the export results. The app asks at the
  first start. In More → Privacy, you can turn the extended statistics on or
  off, or turn off all statistics. See the
  [privacy notice](https://banana-shot-editor.app/privacy/) (source:
  [site/public/privacy/index.html](site/public/privacy/index.html)) and
  [docs/analytics/design.md](docs/analytics/design.md).

### Feedback reports
- The app sends a feedback report only when you click Send in the feedback
  form. The usage statistics choice does not change this.
- The log files are in the report only if you select "Attach the log files".
  "Show the data" shows the exact data before you send.
- The server keeps the report for 90 days and sends it to the author with a
  Telegram bot. See "Feedback reports" in the
  [privacy notice](https://banana-shot-editor.app/privacy/#feedback) and
  [feedback-worker/README.md](feedback-worker/README.md).

### Version check and updates
- This is separate from the usage statistics. It is necessary for the license
  (the build expiry), so you cannot turn it off.
- The app reads a small file from GitHub when it starts and from time to time
  while it runs: `release/version-policy.json` in this repository, on
  `raw.githubusercontent.com`. The file tells if this version still works and
  if a new version is available.
- "Update and restart" downloads the setup EXE of the new version from GitHub.
- These requests send no user ID and no analytics data. GitHub receives the IP
  address and the standard HTTP headers.
- Details: "Privacy" in
  [docs/licensing/build-expiry-spec.md](docs/licensing/build-expiry-spec.md).

## Licensing & third‑party components
- BananaShot is source-available software under the Elastic License 2.0
  (ELv2). See [LICENSE](LICENSE) and [LICENSE-NOTICE](LICENSE-NOTICE). ELv2 is
  not an OSI open source license. You must not bypass the license key
  functionality that LICENSE-NOTICE describes.
- Versions up to the `last-gpl` tag were released under the GNU General Public
  License version 3 or later.
- Binary releases include the application source, an SBOM, native dependency
  provenance, and third-party notices. The bundled FFmpeg and libmpv builds
  and their source are in the
  [natives release](https://github.com/zipper2110/banana-shot/releases/tag/natives-2026-09).
- libmpv (LGPL build, `-Dgpl=false`) — loaded in the app process, shipped
  unmodified, and replaceable by users.
- FFmpeg (GPL build) — runs only as a separate `ffmpeg.exe` process. An
  in-process FFmpeg must be an LGPL build.
- [distribution/THIRD-PARTY-NOTICES.txt](distribution/THIRD-PARTY-NOTICES.txt)
  lists all components and their licenses, also the icon fonts.

## Acknowledgements
- FFmpeg, mpv, Kotlin, and FlatLaf teams for awesome tooling.
