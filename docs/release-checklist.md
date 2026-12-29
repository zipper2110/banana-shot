# Release checklist

Use this guide for each Windows release. Do the steps in the given sequence.
Do not start a step before the step before it is complete.

The details of each step are in the linked documents. Do not copy them here.
The open work is in `backlog.md`.

## 1. Scope

- [ ] Select the version number (`MAJOR.MINOR.PATCH`).
- [ ] Check `backlog.md`. Each item that must be in this release is done.

## 2. Texts in the app

The features change between releases. Make sure that each text agrees with
the features of this release.

- [ ] Help: `HelpCatalog.kt`. Check each help page for each changed feature.
- [ ] Hints: `HintBalloon`, `ScoreSettingsHint`, `TransformHints`, and the
      first-time hints.
- [ ] Tooltips on the changed controls.
- [ ] More → About and More → Contact.
- [ ] Translations (B-11 E4-T3): look at the list of the missing and the
      stale texts in the job summary of CI, or run `TranslationCheckMain`
      (the command is in `TranslationCheckMain.kt`). No shipped language
      has a missing key. The "Windows release" workflow stops on a missing
      key. For each stale key, update the translation and write its record
      (`--stamp=<code> --keys=<key>`), or ship the stale text.

## 3. Feedback Worker

See `feedback-worker/README.md` and `docs/feedback/b-8-tasks.md`.

- [ ] The feedback Worker is deployed with the D1 schema and the secrets
      `TELEGRAM_BOT_TOKEN`, `TELEGRAM_CHAT_ID`, and `RATE_LIMIT_KEY`.
- [ ] `FEEDBACK_INGESTION_ENABLED` is `true`. The synthetic report
      (`feedback-contract/v1/smoke-report.json`) returns `201`, and the author
      chat gets the message. A second send returns `200`.
- [ ] The GitHub variable `FEEDBACK_ENDPOINT` is the URL of the Worker
      (`https://<host>/v1/feedback`). `Validate-AppImage.ps1` refuses a build
      without it.
- [ ] The deployed feedback Worker accepts all fields of this release
      (`feedback-contract/v1/report.schema.json`). The schema refuses unknown
      fields, so deploy the Worker before the app release. Since B-11 E2 the
      smoke report has `app_language` and `os_language`, and the author chat
      shows the line "Language: app en · Windows other".

## 3a. Analytics Worker and privacy notice

See `analytics-worker/README.md` and `docs/analytics/b-9-tasks.md`.

- [ ] For a change of a contract (`analytics-contract`, `feedback-contract`),
      deploy the Workers, the cockpit, and the site first. Then release the
      app. A rollback of the app is then safe, because the new Workers also
      accept the data of the previous build.

- [ ] The privacy notice (`site/public/privacy/index.html`) has the
      effective date, and the site is deployed. The URL
      `https://banana-shot-editor.app/privacy/` opens.
- [ ] The analytics Worker is deployed with the D1 schema in the EU
      jurisdiction and the secret `RATE_LIMIT_KEY`. All migrations are
      applied (`0002` adds the column `level`, `0003` adds the column
      `attributes`).
- [ ] The deployed Worker knows all counter keys and session attributes
      of this release (`analytics-contract/v1/counter-keys.json` and
      `attributes.json`) and accepts schema 5. Deploy the Worker before the
      app release, because the Worker refuses a summary with an unknown key,
      attribute, or schema version.
- [ ] `ANALYTICS_INGESTION_ENABLED` is `true`. The synthetic summary
      (`analytics-contract/v1/smoke-summary.json`) returns `204`. The
      "Cloudflare deploy" workflow does this check after each deploy of the
      analytics Worker.
- [ ] The GitHub variables `ANALYTICS_ENDPOINT` (`https://<host>/v1/session`),
      `ANALYTICS_PRIVACY_URL`, and `ANALYTICS_NOTICE_VERSION` are set.
      `ANALYTICS_NOTICE_VERSION` is `4` (A196). It must be equal to the
      notice version on the site page, to `AnalyticsSchema.NOTICE_VERSION`,
      and to `$expectedNoticeVersion` in `Build-AppImage.ps1` and
      `Validate-AppImage.ps1`, and to `EXPECTED_NOTICE_VERSION` in
      `distribution/macos/build-app-image.sh` and `validate-app-image.sh`.
      `Validate-AppImage.ps1` refuses a build without them.

## 3b. Code signing

See `distribution/windows/README.md`, "Code signing".

- [ ] The Certum certificate is valid for the release date. A certificate is
      valid for at most 459 days.
- [ ] The secrets `CERTUM_USERNAME` and `CERTUM_TOTP_SECRET` are set in the
      GitHub environment `windows-release`. A release without them fails at
      "Validate release gates".
- [ ] The step "Check signatures and stage release files" of the dry run
      passed with the signature check (not with the "unsigned" warning).

## 4. Native dependencies

- [ ] If a pin in `native-dependencies.json` changed, make a new natives
      release. See `distribution/windows/README.md`, "Natives release".

## 5. Tests

- [ ] `<revision>` in `pom.xml` is the version of the new release with
      `-SNAPSHOT` (for example `1.4.0-SNAPSHOT`).
- [ ] A full run by hand of "Full tests" on the release commit is green,
      with all parts (Windows unit tests, Windows UI flows with the hotkey
      suite, and macOS): `gh workflow run ci.yml --ref master -f ref=<commit>`.
      A job that did not run is not green. Then `VersionPolicyFileTest` has
      checked that no rule in `release/version-policy.json` stops the new
      version.
- [ ] `mvn -B test` passes.
- [ ] `mvn -B -Pui-flow verify` passes with JDK 25.
- [ ] The hotkey suite passes (B-88, Level 3 of `check-levels.md`). It is a
      part of the job `windows-ui-flow` of the full run above.
- [ ] Fit check: the Detect tab pages fit in all 11 languages at 1280x700
      and 1366x728 (100 %) and at 1536x824 (125 %), with
      `WizardScaleSnapshotMain`, `ReviewOptionBSnapshotMain` and
      `SmallScreenMain` (one JVM for each language). The Help pages fit, with
      `HelpPageSnapshotMain`. This is Level 3 of `check-levels.md`: do it
      here and after a large-scale change, not after each UI change.

## 6. Dry run

- [ ] Start the "Release" workflow by hand with the version number. Select
      "macos" for a release with macOS files.
      Start only one signed run at a time. Two runs that log in to
      SimplySign at the same time can use the same TOTP code, and the
      second login fails.
      See `distribution/windows/README.md`, "Release requirements". The
      workflow builds the package and runs `Validate-Release.ps1`.
- [ ] Download the workflow artifact.
- [ ] Review the Maven dependency licenses and the SBOM
      (`bananashot-sbom.json`).
- [ ] "Java libraries" in `distribution/THIRD-PARTY-NOTICES.txt` lists each
      library of the SBOM with its version. The end of the file has the full
      text of each license that the list names.

## 7. Packaged app

Install the app with `BananaShot-win-Setup.exe` of the dry run. The app is
in `%LocalAppData%\BananaShot\current`.

- [ ] The setup installs with no administrator rights, makes the Start menu
      shortcut, and starts the app.

- [ ] `BananaShot Diagnostics.cmd` in the app folder passes. The check
      "libmpv load" shows that Windows finds all libmpv DLLs.
- [ ] The libmpv folder of the app has `BUILD-INFO.txt` and `LICENSES/` of
      the LGPL build that `native-dependencies.json` pins.
- [ ] Run the packaged smoke test with `-Installed` and complete its report.
      See `qa/windows/ui-smoke.md`. The smoke test does a real FFmpeg export and
      checks the adjustment controls.
- [ ] First start with empty app data: the usage statistics dialog opens.
      After you answer it, the Overview help opens. "Read privacy notice"
      opens the notice on the site.
- [ ] Analytics: at once after the start, a row with this app version and
      the level `essential` appears in D1
      (`analytics-worker/queries/sessions.sql`). Click "Send extended", and
      use some tabs. Within 5 minutes, the row has the level `extended` and
      the tab counters. Then turn off "Send extended statistics" in
      More → Privacy. Within 5 minutes, the row has the level `essential`
      again and no tab counters. Then turn off "Send essential statistics",
      and restart the app. No new row appears.
- [ ] More → About: the version is correct. The License, License notice, and
      Third-party notices buttons open the files from `legal/`.
- [ ] More → Contact: "Write an email" opens the email app. "Open log folder"
      opens the folder that contains `bananashot.log`.
- [ ] Feedback: in the sidebar, click Feedback. Select a topic, write a
      message, give an email address, and select "Attach the log files".
      "Show the data" shows the report and the log text. Click Send. The form
      closes, and the popup "Report sent" shows the report ID. The author
      chat gets the message and the `.log.gz` file with the same ID.
- [ ] Feedback without network: turn off the network and send a report. The
      form keeps the text and shows "Try again", "Copy report", and "Write an
      email". Turn on the network and click "Try again". The author chat gets
      the report one time.
- [ ] Help: the end of a help page has "Is something not clear? Tell us." The
      link opens the form with the topic Question.
- [ ] More → Settings: "Open folder" opens the app data folder.
- [ ] First-time hints: each hint shows at its trigger. A closed hint does not
      show again. "Show all hints again" shows the hints again.

Install over the previous release (B-26, check 3). Skip this for the first
release: B-26 did it with two test builds (passed on 2026-10-06).

- [ ] Uninstall the app. Install the previous published release, start it,
      and make a project. Then run `BananaShot-win-Setup.exe` of the dry run.
      The app closes, or the setup asks you to close it. The new version
      starts. The projects, the preferences, and the export history stay.

Uninstall (B-26, check 5):

- [ ] Uninstall the app in Windows Settings → Apps. The app data
      (`%APPDATA%\BananaShot`) and `HKCU\Software\JavaSoft\Prefs` stay.

If a check fails, fix the cause and start again at step 5.

## 7a. macOS release (B-13)

Do this section when the release has macOS files: the repository variable
`MACOS_RELEASE` is `true`, or this is the first macOS release. The plan is in
`docs/macos/b-13-macos.md`. The scripts are in `distribution/macos`.

- [ ] The secrets of the GitHub environment `macos-release` are set:
      `MACOS_SIGNING_P12_BASE64`, `MACOS_SIGNING_P12_PASSWORD`,
      `APPLE_API_KEY_P8`, `APPLE_API_KEY_ID`, `APPLE_API_ISSUER_ID`, and
      `APPLE_TEAM_ID`. The Developer ID Application certificate is valid for
      the release date (it expires on 2027-12-02).
- [ ] The analytics Worker and the cockpit are deployed with the
      `videotoolbox` counter keys. The Worker refuses a summary with an
      unknown key.
- [ ] The dry run of the "Release" workflow had the input "macos" selected,
      and the job `macos-installer` passed. The job notarizes the bundle and
      the `.pkg` and runs `test-release-signatures.sh --require-notarization`.
- [ ] Download the macOS artifact. Install `BananaShot-osx-Setup.pkg` with a
      double-click (it has the quarantine attribute of a download). No
      Gatekeeper warning shows. "Install for me only" needs no administrator
      password and puts the app in `~/Applications`.
- [ ] `BananaShot.app/Contents/MacOS/BananaShot --diagnostics` passes.
- [ ] The app menu shows "About BananaShot" and "Quit BananaShot". Cmd+Q
      saves the open project. About opens More → About.
- [ ] Open a project from the Dock: the preview plays, and an export with
      VideoToolbox works.
- [ ] Update from the previous macOS release: install it, make a project,
      and use "Update and restart". For the first macOS release, use the
      test of "Update test by hand" in `docs/macos/b-13-macos.md` (a test
      rules file and a local web server).
- [ ] Uninstall: drag the app to the Trash. The data folder
      (`~/Library/Application Support/BananaShot`) stays.

## 8. Release

- [ ] Push the tag `v<version>` on `master`. The release workflow makes a
      draft release.
- [ ] On the GitHub releases page, check the files and the release notes.
- [ ] The release notes link the natives release.
- [ ] The setup file is `BananaShot-win-Setup.exe`, with no version in the
      name. The stable URL of "Update and restart"
      (`releases/latest/download/BananaShot-win-Setup.exe`) needs this name.
- [ ] The release has `BananaShot-win-Update.exe` and, with macOS files,
      `BananaShot-osx-Update.pkg`. Each one has the same size as the setup
      file of its system. "Update and restart" downloads these copies, so
      that the cockpit counts an update apart from a new download (B-90).
- [ ] Publish the draft within 7 days after the workflow built it. Each day as
      a draft is a day less of use for the users, because the build expiry
      starts at the build date. If more than 7 days passed, delete the draft
      and run the release workflow of the tag again. No script can check the
      day of the publish.
- [ ] Publish the release with "Set as the latest release" selected. The
      stable URL of the setup file points to the latest release.
- [ ] With macOS files: the release has `BananaShot-osx-Setup.pkg` (no
      version in the name), the `osx-full.nupkg` update package,
      `releases.osx.json`, and `native-dependencies-macos.json`. The release
      notes also link the macOS natives release.

## 9. After the release

- [ ] "What's new" page (B-54, optional): write
      `site/public/changelog/<version>/whats-new.md` with its images in the
      same folder. Use relative image addresses, for example
      `![Zoom](zoom.png)`. Use PNG, JPEG, or GIF. A wide image gets the
      width of the popup (about 550 pixels). The window belongs to the
      OLD app, and apps before 2.1.0 scale a picture with no smoothing. So
      make both files of each picture with
      `site/tools/whats-new-picture.py` (`<name>.png` and `<name>@2x.png`),
      and look at them in the installed old version on a screen at 125 %.
      Prefer an illustration to a screenshot. Also write the extended page
      about the release on the site. Deploy the site before the next step,
      because the app loads the page when it sees the new `latest`.
- [ ] Set `latest` in `release/version-policy.json` to the new release, and
      push the change to `master`:
      - `version`: the new version.
      - `downloadUrl`: `https://github.com/zipper2110/banana-shot/releases/latest`.
      - `installerUrl`:
        `https://github.com/zipper2110/banana-shot/releases/download/v<version>/BananaShot-win-Update.exe`
        (from 2.1.0). Open the URL first: it must start a download.
      - `macInstallerUrl` (only with macOS files):
        `https://github.com/zipper2110/banana-shot/releases/download/v<version>/BananaShot-osx-Update.pkg`
        (from 2.1.0). Open the URL first: it must start a download.
        Builds before the macOS version ignore it.
      - `notes` (optional): a short text about the release. The app shows it
        as plain text. Builds before 1.3.0 show only this text.
      - `whatsNewUrl` (optional):
        `https://banana-shot-editor.app/changelog/<version>/whats-new.md`.
        Builds from 1.3.0 show this page in the "What's new" popup.
      - `pageUrl` (optional): the extended page about the release on the
        site. The popup and the update notice link to it.
      - `notesByLanguage` and `whatsNewUrlByLanguage` (B-11 E6): the notes
        and the "What's new" page in each shipped language, for example
        `{"es": "…", "de": "…"}`. A machine translation can make them. Read
        each text before the push. Write each translated page next to the
        English page, for example `whats-new.es.md`, and deploy the site
        before the push. Builds from 1.3.0 show the text of the app
        language. See `docs/licensing/build-expiry-spec.md`, "Texts in other
        languages".
      - When you change an English text (`notes`, `whatsNewUrl`, or a rule
        `message`), change or remove each translation of it in the same
        push. An old translation that tells a different thing is worse than
        the English text.
- [ ] Site changelog (`site/public/changelog/index.html`): write the release
      date (YYYY-MM-DD) of the new version, and deploy the site. For the
      first release, replace "coming soon" of 1.0.0. Also change
      `softwareVersion` in the JSON-LD of `site/public/index.html`. Change the
      version and the date on the three download pages
      (`site/public/download/index.html`, `download/windows/index.html`, and
      `download/mac/index.html`), and the size of the setup file on the
      two Windows pages and of the installer on the Mac page. `/download/`
      and `/download/windows/` have the same `<main>`. Change the `<lastmod>` of these
      pages and the changelog in `sitemap.xml`. Then translate the new texts
      (`site/README.md`, "Languages"): `node site/tools/build-site.mjs --check`
      must list no missing text.
- [ ] Site: open `https://banana-shot-editor.app/download/` on Windows and on
      a Mac. Windows shows the Windows page there. A Mac opens
      `/download/mac/` (`assets/download.js`). The button downloads
      `BananaShot-win-Setup.exe` or `BananaShot-osx-Setup.pkg` of the new
      release.
- [ ] Microsoft Store (`docs/marketing/microsoft-store/README.md`): in Partner Center, start
      an update submission. Set the package URL to
      `https://banana-shot-editor.app/store/<version>/BananaShot-win-Setup.exe`
      (not the GitHub address: the Store refuses a redirect), write "What's
      new" in each language, and submit. Never replace the setup file of a
      release: the Store does not permit it. Do not skip this
      step for many releases, because an old Store version stops after 6
      months.
- [ ] Set `<revision>` in `pom.xml` to the next version with `-SNAPSHOT`.
- [ ] "Update and restart" (B-26, check 4). Skip this for the first release.
      Install the previous release, and start it. GitHub can need about 5
      minutes to show the new `latest`. The update notice shows the new
      version. Click "Update and restart", then "Update" in the Velopack
      dialog. The new version starts with the same projects, preferences,
      and export queue.
- Recommendation (not a check): wait about 30 days before you add a rule that
  stops the version before this release (N-1). If the new version has a
  serious bug on some computers, users can install N-1 again until a fix is
  available. Stop N-1 earlier when necessary, for example when N-1 can damage
  project files.
- When you add a rule with a `message`, also add `messageByLanguage` with
  the message in each shipped language (B-11 E6). Read each text before the
  push.

- [ ] First macOS release only: update the site (B-13, section 10 of
      `docs/macos/b-13-macos.md`) and deploy it after the publish. The
      download page gets "Download for Mac"
      (`releases/latest/download/BananaShot-osx-Setup.pkg`), the system needs
      (macOS 15 or later, a Mac with Apple Silicon), the install steps (with
      "Install for me only", the app is in the Applications folder of the
      home folder, not in the Applications folder of the sidebar), and the
      uninstall steps. Change the page title and the texts that say
      "Windows" on the home page, the FAQ, and the pricing page. Do not
      deploy these changes before the release has the `.pkg`.
      For 1.4.0, these changes are ready on the site pages, also the
      changelog entry with the date `YYYY-MM-DD`.

## Emergency rebuild

Each build stops 6 months after its build date (`build-expiry-spec.md`,
"Build expiry"). Do this when no normal release is ready and the newest build
expires in less than 60 days. The release age reminder (below) opens an issue
at this time.

- [ ] Push the next patch tag (for example `v1.4.1`) on the commit of the
      newest release. The release workflow builds it with a new build date, so
      the new build works for 6 more months.
- [ ] If the release workflow of the old commit fails (for example, an action
      that GitHub no longer supports), fix the workflow on a branch from the
      release commit. Then push the tag on the commit with the fix.
- [ ] Do steps 8 and 9 for the new build.

Why 60 days: the expiry warning starts 30 days before the expiry. With 60
days, the update notice gets to the users before the warning. Also, a new
user who downloads the newest release gets a build with some months of use.

## Natives releases

- Do not delete a natives release (for example `natives-2026-09`) while a
  release tag uses it. The release workflow downloads the natives release
  that `native-dependencies.json` of the tagged commit names. An emergency
  rebuild of an old commit fails when its natives release is deleted.

## Release age reminder

- The weekly workflow `release-age-reminder.yml` opens an issue when the
  newest release is older than 4 months (`build-expiry-spec.md`, "Release age
  reminder"). It reads the date of `BananaShot-win-Setup.exe` of each
  published release. If the name of the setup file changes, change it also in
  `.github/scripts/release-age-reminder.js`.
- In a public repository, GitHub turns off scheduled workflows after 60 days
  with no activity in the repository. GitHub sends an email to the owner
  before it does this. If you get this email, the reminder can stop: treat
  the email as the reminder, and turn the workflow on again.
