# B-11 Localization: Plan for More Languages in the App

This file tells what we must change so that the app can show more languages
than English. The backlog item is B-11 in `docs/backlog.md`.

The plan comes from a review of the code on 2026-10-10 (version
`1.0.1-SNAPSHOT`). It is an outline. Each section gives the work, the
decisions, and the risks. The tasks are in one file for each epic (see
"Epics").

## Scope

In the scope:

- The desktop app: all windows, tabs, dialogs, hints, help, tooltips,
  accessible names, and messages.
- The texts in the exported video: the scoreboard, the statistics card, and
  the set summaries.
- The texts that the app gets from a server: the rules file
  (`release/version-policy.json`) and the update notice.
- The contracts and the servers that must know the language: analytics,
  feedback, and the cockpit.
- The installer, the tests, the CI, and the translation workflow.

Not in the scope:

- The landing site (`site/`), its FAQ, its changelog, and its privacy page.
  Since 2026-12-25 the site has the languages of the app (site decisions 114
  to 116 in `docs/site/b-10-tasks.md`). The app still links to the English
  pages.
- Right-to-left languages (Arabic, Hebrew). See "9. Right-to-left and
  complex scripts".
- The log files. The log stays in English, because the author reads it.

## Decisions

The author must make these decisions before the work starts. Each row gives a
proposal or an accepted decision. The column "Status" tells which.

| Subject | Decision | Status |
|---|---|---|
| Next languages | The author selected the languages after Russian on 2026-10-20, before the data of E2 (E7-T1, E8-T1). The order: Portuguese, French, and German in E7, then Japanese and Chinese in E8. The Latin languages come first because they use the shared tasks of E7 and need no new script. E8 first does the shared CJK tasks (E8-T2 to E8-T5). Later languages come from the `os_language` data (see "10. Analytics") | accepted 2026-10-20 |
| Portuguese variants | Two app languages: "Português (Brasil)" (`pt`) and "Português (Portugal)" (`pt-PT`). The `pt` catalog is Brazilian Portuguese. The `pt-PT` catalog files have only the texts that are different (for example "ecrã", "ficheiro", "transferir", "guardar", and "a exportar" for "exportando"). Windows `pt-BR` and `pt` give Brazil. `pt-PT` and all other Portuguese locales (`pt-AO`, `pt-MZ`, and others) give Portugal. Both variants use the imperative without a pronoun ("Selecione"). The analytics value is `pt` for both, as `es` for both Spanish variants. The tasks are in E7 (`E7-L-pt`) | accepted 2026-10-20 |
| Chinese scripts | Two app languages: "简体中文" (`zh-Hans`) and "繁體中文" (`zh-Hant`). Each has a full catalog, not a parent and a child, because many terms are different (for example "视频" and "影片", "项目" and "專案", "文件" and "檔案"). Simplified Chinese comes first. The Traditional draft starts as a conversion of the Simplified texts with the Taiwan terms. A later review (see "Translation") is separate for each script. `zh-CN`, `zh-SG`, `zh-Hans`, and `zh` give Simplified Chinese. `zh-TW`, `zh-HK`, `zh-MO`, and `zh-Hant` give Traditional Chinese. The analytics value is `zh` for both. The tasks are in E8 (`E8-L-zh-Hans`, `E8-L-zh-Hant`) | accepted 2026-10-20 |
| CJK fonts | The app bundles no CJK font and downloads none. It uses the Windows fonts of the language: "Yu Gothic UI" for the Japanese UI and "Yu Gothic" for the Japanese video texts. Both are in all installations of Windows 10 and 11, so the installer does not get larger (a bundled Noto Sans CJK is more than 15 MB for each language). A video text that the font of the style cannot show uses the font of the script (`ScoreboardFonts.family`): the export, the preview, and the Java2D images use the same font. Latin texts and numbers keep the style font. A missing UI font gives the Java font "Dialog". The macOS build (B-13) must decide again. Chinese uses Microsoft YaHei UI and Microsoft YaHei for `zh-Hans`, and Microsoft JhengHei UI and Microsoft JhengHei for `zh-Hant`, in the same way (E8-T2, E8-T3, done 2026-10-21) | accepted 2026-10-29 |
| Form of address | The informal form where the users of the language expect it from a sports app: German "du", Simplified and Traditional Chinese "你". French uses "vous". Portuguese uses the imperative without a pronoun ("Selecione"). Japanese uses the polite です/ます form in sentences, and short noun forms on buttons. The details are in `glossary.md` | accepted 2026-10-20 |
| Video language | A separate setting of each export. The default is the app language (see "6. Texts in the exported video") | accepted 2026-10-29 |
| Format locale | Numbers use the Windows format locale. Dates use the Windows format locale with month names only when its language is the app language (see "5. Formats") | accepted 2026-10-29 |
| Digits | The UI and the video always show the digits 0–9, also when the Windows format locale has other digits (for example `ar-EG`). All planned languages use these digits, and the time codes must use them | accepted 2026-10-10 |
| Video number format | The format locale if its language is the video language. If not, the default format of the video language (see "6. Texts in the exported video") | accepted 2026-10-10 |
| Language change | The change applies at the next start. The setting has a "Restart now" button | accepted 2026-10-29 |
| Existing users | The default setting is "System". Thus an existing user with Windows in a new language gets this language after the update. The app tells this one time, and tells where to change it | accepted 2026-10-10 |
| Language values | One fixed list of language codes: the primary language subtags of the Windows display languages (about 40) plus `other`. The analytics attributes `language` (app language) and `os_language` (Windows language), and the feedback fields `app_language` and `os_language`, all use it. A new app language needs no change of a contract or a worker (see "10. Analytics") | accepted 2026-10-10 |
| Language attributes level | The essential level sends `language` and `os_language`, not only the extended level. Opt-in data undercounts the users who do not read English well, and these are the users who need a translation. The legitimate interest assessment must cover them before the release. The other attributes stay on the extended level (see "10. Analytics") | accepted 2026-10-10 |
| Message format | `.properties` files in UTF-8 with the ICU message syntax. The app reads them with its own parser of the ICU subset that the catalog uses (`MessagePattern`: named arguments, `plural`, `select`, ICU apostrophes) and its own CLDR plural rules (`PluralRules`). The app does not bundle ICU4J (about 14 MB). A later language with more plural forms adds its rule to `PluralRules`, and the catalog syntax does not change. The installer sizes were not measured | accepted 2026-10-19 |
| Translation | Machine translation with the glossary and the key comments. Decided on 2026-10-28: the languages ship without a native review. The catalog tests, the fit tests, and the smoke test are the checks. A native speaker who plays tennis or padel can review a language later, if one comes forward (for example from the feedback form). Then the corrections go into the next release | accepted 2026-10-28 |
| Translation tool | The files stay in the repository. A hosted tool (Weblate or Crowdin) only if volunteer translators come | accepted 2026-10-29 |
| Incomplete language | The app does not show a language until 100% of its texts are translated and the checks of the language pass. A native review is not necessary (see "Translation"). Decided on 2026-10-28: the catalog tests fail for a missing text, so a language that is not complete cannot be in a build. The app has no hidden languages and no system property that shows them | accepted 2026-10-28 |
| Smoke test of a language | Decided on 2026-10-29: only Spanish gets the full Windows smoke test (E4-T12). Each other language gets the short form: the screenshots of `qa/Make-TranslatorScreenshots.ps1` on the release candidate, with a check for empty boxes, cut texts, and English texts. Each script or video font gets one manual export. For 1.3.0: Russian, Japanese, Simplified Chinese, and Traditional Chinese. The other risks (restart, formats, installer) use the same code in all languages, and the Spanish pass covers them | accepted 2026-10-29 |
| Languages of the first release | The release of E4 ships all languages whose texts are complete and whose checks pass, not only Spanish: on 2026-10-28, these are Spanish, Russian, Portuguese, French, German, Japanese, and Chinese (with their variants). The Settings list shows them, and "System" selects them. | accepted 2026-10-28 |
| Legal texts | The privacy notice on the site is in English only, and the English text is the binding version. It is not translated. The consent dialog and the Privacy page are translated. In each language other than English, they tell that the notice is in English and that the English text is binding (`privacy.notice.english`) | accepted 2026-10-28 |
| Notice version | Only a change of the content of the privacy notice increases `notice_version`. A new or updated translation does not | accepted 2026-10-28 |
| Right-to-left | Not in B-11 | accepted 2026-10-29 |
| Calendar | The UI and the video always use the Gregorian calendar, also when the Windows format locale has another calendar (for example `th-TH` with the Buddhist calendar, or `ja-JP-u-ca-japanese`). The year 2026 never shows as 2569 | accepted 2026-10-10 |
| Locale provider | The app uses the default locale data of the JDK (CLDR), not the `HOST` provider. A custom change of the Windows regional format (for example a changed date form) does not apply in the app: the app uses the standard forms of the regional format. Few users change these settings, and with `HOST` a custom setting can bring back other digits or a wrong separator. The author decided without a test on Windows (E1-T7) | accepted 2026-10-28 |
| Typed decimal separator | A number or a time code that the user types can have "." or ",", in all languages. A Spanish numeric keypad gives ",". The app shows the number in the format locale | accepted 2026-10-10 |
| Unknown language value | A stored language, a queued job language, or a project video language that this build does not have is not an error. The app uses the fallback of each case, and does not overwrite the stored value until the user changes it | accepted 2026-10-10 |
| Windows pseudo-locales | The Windows test locales `qps-ploc`, `qps-ploca`, and `qps-plocm` are not the app test language `qps`. The app uses English for them, and analytics sends `other` | accepted 2026-10-10 |
| Path back to English | A user who gets a language that they cannot read can find the language setting and English without help: the "Language" row has a globe icon and the word "Language" in English next to the translated label | accepted 2026-10-10 |
| Keys in the code | A key is a string literal: the first argument of `tr("…")`, or a constructor parameter of an enum that reads its text with `tr(key)` in a getter. `MessageCatalogTest` counts a key as used when a string literal in the main code is equal to it | accepted 2026-10-19 |
| Text holder | One global object `I18n` holds the texts of the start language. `main` installs it before the first window. Without `install`, the texts are English (tests). A constant with a text is a getter, so that it reads the installed language | accepted 2026-10-19 |
| Test locale | The unit tests and the UI-flow tests run with English and the `en-US` formats (`argLine` of surefire and failsafe in `pom.xml`). A developer PC with other regional formats gives the same results | accepted 2026-10-19 |
| Technical texts | Exception details, FFmpeg failure details, and the fields of the feedback report stay in English. The author reads the report. The text around a technical detail is translated | accepted 2026-10-19 |
| Spanish variants | Two app languages: "Español (España)" (`es`) and "Español (Latinoamérica)" (`es-419`). The `es-419` catalog files have only the texts that are different ("video", "computadora", "presiona", "Enter"). All other texts come from `es`. Windows `es-ES`, `es-GQ`, and `es` give Spain. All other Spanish locales give Latin America. Both use the "tú" imperative and «…» quotes. The terms are in `glossary.md` | accepted 2026-10-19 |
| Score word AD | The advantage score shows "AD" in all languages. TV graphics and scoreboards use it also in Spanish | accepted 2026-10-19 |
| Tagline | The tagline under the app name is translated (key `app.tagline`) | accepted 2026-10-19 |
| Credit line | The credit line "BananaShot app" at the bottom of the scoreboard and the statistics card stays English in all languages. It is a brand text (`APP_CREDIT`) | accepted 2026-10-19 |
| Analytics language before E2 | The analytics worker accepts only `en` until E2 widens the language list. Until then the app sends `en` also when the app language is Spanish | accepted 2026-10-19 |
| Feedback answer languages | The author answers feedback in all languages, with machine translation. The feedback form tells the user that they can write in their language (E2-T6) | accepted 2026-10-19 |
| Analytics schema for E2 | Schema version 4 with notice version 3. Version 4 lets the essential level send `language` and `os_language`. The Worker keeps one notice version for each schema version, so a new notice version needs a new schema version. The attributes stay in one JSON column, so the database does not change | accepted 2026-10-19 |
| Russian | The author selected Russian as the second language on 2026-10-20, before the data of E2 (E7-T1). One variant for all countries. The "вы" imperative, «…» quotes, "розыгрыш" for a marked point and "очко" for a score point. The terms are in `glossary.md`. The tasks are in E7 (`E7-L-ru`) | accepted 2026-10-20 |

## Goal

A user who does not read English can do all the steps in their language:

- The app starts in the language of Windows, if the app has this language.
  Otherwise it starts in English.
- The user can change the language in More, Settings.
- All texts of the app are in the selected language. Dates, numbers, and
  sizes use the Windows regional format (see "5. Formats").
- The exported video shows the scoreboard and statistics texts in the
  selected video language. All texts fit in their boxes.
- The update notice and the expiry messages are in the selected language.
- A new English text in a pull request cannot go into a release without a
  translation, or the release shows the English text and the CI tells about
  it. The app never shows a message key.

## Current state

Updated on 2026-10-29: E3 changed this state. The app has a message catalog
(`src/main/resources/i18n/`), the test language `qps`, and the rules in
`docs/architecture-rules.md`, "Texts for the user". The domain texts below
come from the catalog. The project files save "not set" for the default
title and the default side names. The list below is the state before E3.

- The app has no message catalog. All texts are string literals in Kotlin.
  There are about 1,100 different texts in about 150 files.
- Some texts are in the domain packages, not in `ui`. Examples:
  - `stats/StatRows.kt`: the names of the statistics ("Points won on serve").
  - `stats/StatsCard.kt`: "Match statistics", "Set 1 statistics".
  - `scoring/Sport.kt`: the badges "GOLDEN POINT", "STAR POINT", and
    `title` and `sideNoun`. The default side name "Team 1" is made from the
    parts "Team" and "1".
  - `ScoreboardTimeline.kt`: the default names "Player 1", "Team 1".
  - `scoring/ScoreboardSettingsV1.kt`: the style and position titles, the
    default title "Your tournament or club" (`DEFAULT_TITLE`), and the credit
    line "BananaShot app" (`APP_CREDIT`). See "Saved default texts" below.
  - `scoring/MatchRules.kt`: the titles of the match formats.
  - `stats/StatRows.kt`: the reasons why a statistic is not available
    ("There are not sufficient points.").
  - `export/ExportVideoOptions.kt`, `export/EncoderCapabilities.kt`, and
    `export/ExportPlanner.kt` (`ExportResolution.label`): the quality,
    encoder, and resolution names.
  - `export/ExportFailureAdvice.kt`: the advice after a failed export.
  - `ScoreboardTimeline.kt` and `AssOverlayWriter.kt`: the text overlay
    "Player 1: pts …". Check if the app still uses it. If not, remove it.
  - `ui/expiry/ExpiryTexts.kt` and `license/EffectiveExpiry.kt` say "English
    only until localization (B-11)".
- Saved default texts: the project keeps `ScoreboardSettingsV1.title`, and
  its default is the English text "Your tournament or club". The video shows
  this text. A Spanish user gets an English title in the video, and old
  projects keep the English text.
- The formats are done (E1, 2026-10-28): machine texts use
  `MachineFormats`, and texts for the user use `DisplayFormats`. The rules
  are in `docs/architecture-rules.md`, "Formats and the locale". The
  format points below describe the state before E1.
- Formats use fixed locales: `Locale.US`, `Locale.ROOT`, `Locale.ENGLISH`.
  This is correct for FFmpeg arguments, ASS files, and JSON. It is not
  correct for texts that the user reads, for example the date in
  `ExportsTable.kt` ("d MMM yyyy") and the expiry moment
  (`ExpiryMomentFormat`).
- Some formats use the default locale: 10 calls of `"…".format(…)` and
  `String.format(…)` without a locale. Most write hexadecimal colors, which
  are safe. `ui/commons/CommentDialog.kt` writes a time code with
  `"%02d:%02d:%02d.%03d".format(…)`, and `Timecode.parse` reads it again.
  With a Windows regional format in Arabic or Persian, `String.format`
  writes Arabic-Indic digits (JDK 21 with `ar-EG` gives U+0665 for 5). This
  is a risk now, also without right-to-left languages in the app.
- The Kotlin functions `uppercase()` and `lowercase()` without an argument
  use `Locale.ROOT`. They are safe for machine texts. They are not correct
  for user texts in Turkish or German.
- The bundled runtime has `jdk.localedata`
  (`distribution/windows/Build-AppImage.ps1`). Thus the date and number
  formats of other locales are available, and the packaging needs no change.
- The UI font is "Segoe UI". The scoreboard fonts are Windows fonts (Segoe
  UI, Arial Black, Georgia, Trebuchet MS, Tahoma, Consolas, Ink Free). B-13
  section 5 decided to replace the scoreboard fonts with bundled open fonts.
- The analytics attribute `language` has only the value `en`
  (`AnalyticsEvent.Language`). The analytics worker rejects other values.
- The rules file fields `message` and `latest.notes` are English only.
- The feedback report does not tell the language of the app.
- Shortcuts use letter keys (Q, W, E, R, C, V, A, S, F). The help shows the
  key names in English ("Space", "Shift+Left").
- Some code compares or stores a display text. These places break when the
  text is translated:
  - `ui/tabs/points/PointsScoring.kt` and `ui/tabs/points/ui/PointsTableRows.kt`
    compare a badge text with `"SET"`.
  - `ui/tabs/crop/TransformControls.kt` compares a formatted number with
    `"0.0"` and `"-0.0"`. With a decimal comma, the check fails.
  - `ui/more/MoreDialog.kt` finds a section by its title
    (`selectSection(title)`).
  - `export/ExportVideoOptions.kt` finds the default resolution by its title
    `"1080p"`.
  - `ui/tabs/export/ExportQualityPanel.kt` makes a component name from the
    resolution title.
- Some code parses a number that the user typed with `toFloatOrNull()`
  (`ui/commons/SliderValueRow.kt`). It accepts only ".". If the field shows
  "1,5", the user cannot type the value again in the same form.
- `Timecode.parse` accepts only "." as the decimal separator. A time code
  with "," gives an error.
- `ui/tabs/points/ui/EditPointDialog.kt` shows the message of an exception
  to the user ("Minutes/seconds out of range"). This text is not in a
  catalog.
- Some UI captions use `uppercase()` without a locale (`StatsTable`,
  `ToolWindowKit`, `ProjectsUi`). `Locale.ROOT` is not correct for a
  translated caption (German "ß", Turkish "i").

## 1. Architecture

### New package `org.litvin.i18n`

- A leaf package, like `shared.util`. It must not depend on another
  `org.litvin` package.
- All packages can depend on it. Add this rule to
  `docs/architecture-rules.md` and to `ArchitectureDependencyHygieneTest`.
- Contents:
  - `AppLanguage`: the enum of the languages of the app, with the BCP 47
    tag and the name of the language in this language ("Español").
  - `Messages`: gets a text for a key and arguments. One instance for the
    UI language and one for each video language.
  - `Text`: a value with a key and arguments. Domain code returns a `Text`,
    not an English string.
  - `DisplayFormats`: dates, numbers, sizes, and durations for the user.
  - `MachineFormats`: the fixed formats for FFmpeg, ASS, JSON, and the log.
    These always use `Locale.ROOT`.

### Rules for the code

- The domain packages (`stats`, `scoring`, `export`, `projects`, `license`)
  do not make texts for the user. They return enums, `Text` values, or
  numbers. The UI or the overlay writer makes the text.
- Presenters get `Messages` through the constructor and put the final
  strings into the `ViewState`. The views stay passive. The tests of the
  presenters use the English catalog.
- Do not make a sentence from parts. Use one key for the full sentence with
  placeholders. The word order is different in other languages.
- Do not put HTML markup in the catalog if possible. When a text needs bold
  parts, use named placeholders for these parts.
- Do not save a default text in a file. Save "not set" (an empty or null
  value), and show the text from the catalog. For the scoreboard title, the
  empty field shows "Your tournament or club" as a placeholder in the
  language of the app. An old project with the English default text gets
  "not set" when the app reads it. `APP_CREDIT` stays English as the brand
  text (see "Decisions", "Credit line").
- Component names (`name = "more-settings-theme"`) stay in English. Tests
  find components by name, not by text. Do not make a component name from
  a display text.
- Code logic never depends on a display text. Do not compare, parse, store,
  or search a display text. Use an enum, an ID, or a number. Preferences and
  project files keep codes, not texts.
- The user never sees the message of an exception. The UI changes each
  error into a catalog text.
- Do not change the default locale of the JVM. Pass the locale to each
  format call. A changed default locale can break the FFmpeg arguments and
  the ASS files (decimal comma in place of a decimal point).

## 2. Message catalog

### Format

- One file for each language: `src/main/resources/i18n/messages.properties`
  (English, the source) and `messages_es.properties`, and so on.
- UTF-8. `ResourceBundle` reads `.properties` files as UTF-8 since Java 9.
  `Properties.load` with an `InputStream` does not. Use a `Reader` there.
- Message syntax: ICU MessageFormat. It has plural forms and selection.
  Russian, Polish, and other languages need more than 2 plural forms
  ("1 point", "2 points", "5 points" are 3 forms in Russian). The JDK
  `MessageFormat` and `ChoiceFormat` cannot do this correctly.
- Library: ICU4J (Unicode license, compatible with the app license). It adds
  about 14 MB to the installer. If the size is a problem (B-29), an
  alternative is our own plural rules for the shipped languages from the
  CLDR data, with the JDK `MessageFormat`. Measure the size before the
  decision.

### Keys

- Form: `<area>.<part>.<item>`. Examples: `export.quality.title`,
  `scoring.settings.deuceRule.goldenPoint`, `stats.row.servicePointsWon`.
- Each key has a comment for the translator: where the text shows, what the
  placeholders are, and the maximum length if the space is small.
- Placeholders have names (`{playerName}`), not numbers.
- An apostrophe shows as written ("don't", "l'export"). In the JDK
  `MessageFormat`, an apostrophe starts a quoted part and is lost. ICU4J
  with the default apostrophe mode keeps it. The own plural rules
  alternative must give the same result.
- A Kotlin object holds the keys as constants. A test checks that each
  constant has a text in the English file, and that each key in the file
  has a constant (no unused keys).

### Fallback

- A missing text in a language uses the English text. The log gets one
  warning for each missing key.
- A missing key in the English file is a test failure, not a runtime case.

## 3. Extraction of the texts

This is the largest part of the work. Do it in small pull requests, one area
in each. Each pull request moves the texts to the English catalog and does
not change the behavior. The tests stay green.

Areas, in a proposed order:

1. Common widgets and dialogs (`ui/commons`: `MessageDialog`, `DialogKit`,
   `FilePicker`, `HintRegistry`, `TransportButtons`, `SpeedControl`).
2. App shell, sidebar, and the More window (`SwingMainApp`, `ui/more`).
3. Projects tab and the new-project dialogs, with the padel rules.
4. Points tab.
5. The scoring controls of the Points tab and the score settings dialog.
6. Statistics tab and the statistics names (`stats/StatRows.kt`).
7. Colors and Transform tabs.
8. Export tab, the queue, the exports table, and `ExportFailureAdvice`.
9. Expiry and update texts (`ui/expiry`, `license`).
10. Privacy, consent, and feedback (`ui/privacy`, `ui/feedback`).
11. Help (`ui/help/HelpCatalog.kt`). The help is long. It gets its own file
    for each language (`help.properties`, `help_es.properties`).
12. The texts in the video (see section 6).

Leave these texts in English:

- The log messages and the exception messages that only the log shows.
- The diagnostics tab (`ui/tabs/test`). It shows only with the test flag.
- `BananaShot Diagnostics.cmd` and the PowerShell scripts.
- Technical texts in the feedback report (`error`, system info).

A test finds the texts that are still hard-coded. It scans the `ui` package
for string literals given to `text`, `toolTipText`, `title`, and the
dialog functions. It also scans the other main packages (`stats`,
`scoring`, `export`, `projects`, `license`, and the root package) for
string literals in `title`, `label`, `text`, and `const val` texts. Many
user texts are there (see "Current state"). Log messages and exception
messages are not in the scan. An allowlist holds the accepted exceptions
(for example "F1", "4K"). Start the test with all current texts in the
allowlist, and make the list shorter with each extraction pull request.

## 4. Language selection

- The default value of the setting is "System". With "System", the app
  uses the display language of Windows at each start
  (`Locale.getDefault(Locale.Category.DISPLAY)`). If the app does not have
  this language, the app uses English. A regional variant uses the main
  language: `es-AR` and `es-MX` use `es`.
- More, Settings, gets a "Language" row. The list shows each language in its
  own language ("English", "Español"). The preferences node `org/litvin`
  keeps the choice (`ui.language`). The value "system" follows Windows.
- A change applies at the next start. The row shows "The app uses the new
  language after a restart" and a "Restart now" button. A live change is
  possible later, but each custom-painted component must then render again.
  The cost is high and the gain is small.
- The app must do the restart safely: save the open project, and keep the
  export queue (the queue already survives a restart).
- The restart and the instance lock (B-19): the old process holds the lock
  until it exits. A new process that starts before this shows "already
  running" and quits. Thus:
  - Use the close sequence of `UpdateAndRestart`. It also asks the user
    when an export runs.
  - If the save of the open project fails, the restart stops. The user
    sees the error.
  - The install path can have spaces and non-ASCII letters (for example
    `C:\Users\José\AppData\Local\BananaShot`).
  - Start the new process with a restart argument. With this argument, the
    new process tries to get the lock again for some seconds before it
    shows "already running".
  - Start the Velopack launcher, not the JAR. Find its path from the
    install folder.
- Swing and FlatLaf have their own texts (for example the context menu of a
  text field). Set the locale of these components with the app language.
  FlatLaf has translations for some languages. The native Windows file
  dialog uses the language of Windows. This is acceptable.

## 5. Formats

- The format locale is the Windows regional format
  (`Locale.getDefault(Locale.Category.FORMAT)`), for example `es-ES`.
- Do not make a locale from the app language and the Windows region (for
  example `en-ES`). The CLDR data does not have most of these locales, and
  the JDK then uses the `en` formats. Measured on JDK 21:

  | Locale | MEDIUM date | `%.2f` of 2.35 |
  |---|---|---|
  | `es-ES` | 10 oct 2026 | 2,35 |
  | `en-ES` | Oct 10, 2026 | 2.35 |
  | `en-DE` | 10 Oct 2026 | 2,35 |
  | `en-US-u-rg-eszzzz` | Oct 10, 2026 | 2.35 |

- Dates:
  - If the language of the format locale is the app language, use
    `DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)` with the format
    locale ("10 oct 2026").
  - If not, use `FormatStyle.SHORT` with the format locale. It has only
    digits ("10/10/26" for `es-ES`, "10.10.26" for `de-DE`). Thus an English
    window does not show Spanish month names.
  - This applies to `ExportsTable`. Times use the 24-hour or 12-hour form
    of the format locale.
  - The expiry moment (`ExpiryMomentFormat`) keeps its own form for each
    app language, with the full month name ("29 March 2027, 16:00").
    Decided on 2026-10-28 (E1-T6).
- The JDK `HOST` locale provider reads the real Windows settings, also the
  changes of the user. The app does not use it (see "Decisions", "Locale
  provider").
- Numbers in the UI: always use the format locale. Example: the decimal
  separator of `es-ES` gives "1,5 s". This applies to `formatSeconds`,
  `RenderFormatting` sizes ("2,35 GB"), the transform values, and the
  percentages.
- Numbers for machines: FFmpeg arguments, ASS files, shader parameters, JSON,
  and the analytics payload always use `MachineFormats`. Add a test that runs
  the FFmpeg command builder tests and the ASS writer tests with the default
  locale set to `de-DE`, `tr-TR`, and `ar-EG`. The output must be the same
  as with `en-US`. `de-DE` has a decimal comma, `tr-TR` has a different "i",
  and `ar-EG` has Arabic-Indic digits.
- Time codes that the user can edit (`CommentDialog`, `EditPointDialog`)
  are machine formats: ASCII digits and ".". Thus "1,5 s" and "1:23.5" can
  show in the same window. This is acceptable.
- Units: "s", "GB", "fps". Put the units in the catalog with the number as a
  placeholder. Some languages put a space or a different symbol.
- Upper case: the scoreboard titles use `uppercase(Locale.US)`. Use the
  locale of the video language. German "ß" and Turkish "i" change in a
  different way. The Kotlin `uppercase()` without an argument uses
  `Locale.ROOT`. It is correct for machine texts, not for user texts.
- Sort order: sort project names with a `Collator` of the app locale.
- Time codes (`1:23:45`) and score values (15, 30, 40) stay the same in all
  languages.
- Export file names (`<project>-points-<preset>-1080p.mp4`) stay in English.
  The words are short codes, and a file name with only ASCII letters is
  safer. The project name in the file name can have any letters already.

## 6. Texts in the exported video

The video is the result that the user shares. The people who watch it can
use a different language from the user. Thus the video language is a
separate setting.

### Setting

- The Export tab gets a "Video language" choice. The default is the app
  language. The list has the same languages as the app language setting.
  Each shipped language is complete, also its video texts (see
  "Decisions", "Incomplete language").
- The project keeps the last choice in the export settings (the field
  `videoLanguage` of the project manifest). Thus a new export of the same
  project makes the same video. The project saves the video language only
  when the user selects one. Without a selection, the project follows the
  app language.
- The code makes the video texts in a block with the video language
  (`I18n.inVideo`). In the block, `tr`, the upper case, and the number
  formats use the video language (E5).
- A queued render job keeps the language that was selected when the user
  queued it (`SavedRenderQueue`). A language change after the queue does not
  change the job. Do this already in E4, when the video uses the app
  language: a language change restarts the app, and the queue survives the
  restart. `SavedRenderQueue` ignores unknown fields, so older builds can
  read the queue.
- The live preview of the scoreboard and of the statistics card uses the
  video language, not the app language.

### Texts to translate

- Scoreboard: the deciding-point badges (`Sport.kt`: "GOLDEN POINT", "STAR
  POINT", "DECIDING POINT"), the titles of the layouts, "SET" and "GAME"
  marks, and the tiebreak marks.
- The score words: "AD" stays in all languages (see "Decisions", "Score word
  AD"). Keep the digits.
- Statistics card: the title ("Match statistics", "Set 2 statistics"), the
  names of the statistics, "Point difference", and the momentum chart texts.
- Set summaries.
- The default side names: "Player 1", "Team 1".
- User texts (player names, comments, project names) are not translated.
- Numbers in the video ("4.2 s", "64%") use the video number format (see
  "Decisions"). Example: a Spanish video shows "4,2 s", but "4.2 s" when
  the Windows regional format is "Spanish (Mexico)".

### Fit

- Translations are often longer than English. German is up to 30% longer,
  and Spanish is about 20% longer. The scoreboard boxes and the statistics
  card columns have fixed sizes.
- Measure each text with `ScoreboardFonts.textWidth`. If a text is too long,
  make the font smaller down to a limit. Then cut the text with "…".
- The catalog comment of each video text gives the maximum length.
- A test renders each scoreboard layout and the statistics card with the
  longest text of each language. Each text must stay inside its box.

### Fonts

- The export (libass), the preview (libmpv), and the Java2D thumbnails must
  use the same font files. Otherwise the preview and the video are
  different.
- Do this together with B-13 section 5: bundle open fonts and give the
  folder to libass and libmpv. Select fonts with Latin Extended, Cyrillic,
  and Greek letters. Examples: Inter, Noto Sans, Roboto.
- Chinese, Japanese, and Korean need large fonts (Noto Sans CJK, more than
  15 MB for each). Add them only with one of these languages, or download
  them on demand.
- This also fixes a current problem: a player name or a comment in Cyrillic
  or another script can show with a fallback font or with empty boxes.
- A test checks that each font can show all letters of the video texts of
  each language (`Font.canDisplayUpTo`).

## 7. The UI layout

- Use layouts that grow with the text. Do not set fixed widths for buttons,
  labels, and table columns with text.
- Custom-painted parts with text need a check: `ScoreButtons`,
  `PointsTableRows`, `SwingTimelineComponent`, `MomentumChart`,
  `StatsTable`, `ProjectsHeader`, the sidebar, and the hint balloons.
- The UI font "Segoe UI" has no Chinese, Japanese, or Korean letters. A
  physical font in Swing does not fall back to another font. A language with
  these letters needs a different UI font (see E8).
- Long words do not wrap. German has long nouns. `WrapText` and the help
  must break a long word if it is wider than the line.
- Test with pseudo-localization (see section 12).

## 8. Shortcuts and key names

- The shortcuts use key codes (`KeyEvent.VK_Q`), so they work with other
  keyboard layouts. On an AZERTY keyboard, Q and W are in different places.
  This is acceptable for B-11. A later item can let the user change the keys.
- With a Cyrillic or Greek keyboard layout, a letter key gives a different
  character. Check that each shortcut works with the Russian and Greek
  layouts. Bind the key code, not the typed character.
- The key names in the help and the hints come from the catalog ("Espacio",
  "Mayús+Izquierda"). The letters stay the same.

## 9. Right-to-left and complex scripts

- Not in B-11. Arabic and Hebrew need a mirrored layout
  (`ComponentOrientation`), and many custom-painted components draw text
  from left to right. The scoreboard layouts also need a mirrored design.
- What B-11 must do now: user texts in any script (player names, comments,
  project names) must work. Test the input with an input method (IME) for
  Chinese and Japanese, and test `SafeFileName` with non-Latin names.

## 10. Analytics

- The analytics summary has two language attributes. The essential level
  and the extended level send them (see "Decisions", "Language attributes
  level"):
  - `language`: the language of the app interface. It exists now, with only
    the value `en`.
  - `os_language`: the Windows display language. It is new.
- Both attributes use one fixed list of values (see "Decisions", "Language
  values"): the primary language subtags of the Windows display languages
  (for example `es`, `ru`), about 40 values, plus `other`. Never a region
  or a full locale.
- E2 widens `language` to this list and adds `os_language`, before the
  first translation. Then the worker and the cockpit accept each later app
  language. A new language needs no worker deployment before its release.
- The test language `qps` is not a value of the list. When it is on, the app
  sends `language` = `en`. A language that the system property
  `bananashot.language` selects sends its own code.
- Why the essential level: the extended level is opt-in. Few users select
  it, and they are not typical. A user who does not read English well is
  less likely to select an opt-in in an English dialog. Thus extended data
  undercounts the users who need a translation.
- The contract today rejects all attributes in an essential summary. The
  contract gets a list of the attributes that the essential level can send:
  only `language` and `os_language`. `theme`, `accent`, and `sport` stay on
  the extended level. A change from extended to essential keeps the two
  language attributes.
- The essential level rests on legitimate interest (GDPR Article 6(1)(f)).
  Update `docs/analytics/legitimate-interest.md` before the release:
  - the purpose and the necessity of the language data (the bias above);
  - the new risk: a rare language with a rare app version can make one
    session easy to see in a small user base;
  - the safeguards: a short list with `other` for rare languages, and the
    cockpit shows a language only with at least 5 sessions in the period;
  - the open ePrivacy risk: the app also reads the Windows display
    language from the device.
  If the balancing test is negative, the attributes stay on the extended
  level.
- `os_language` tells which languages to add next. It is new data on the
  essential level, so:
  - Change `docs/analytics/design.md`, "Levels" and "Attributes". It says
    now that the app does not send the locale of the computer. The new text
    tells that the app sends only the language part of the Windows display
    language, from the fixed list, also on the essential level.
  - Change the privacy notice (`docs/analytics/privacy-notice.md` and the
    site privacy page), the first-start dialog, and the Privacy page. They
    list the two languages under the essential level.
  - Increase `notice_version`. The app shows the first-start dialog
    again. Later translations of the notice do not increase it (see
    "Decisions").
  - Release it some weeks before the first translation, to get data.

## 11. Texts from servers and other contracts

### Rules file and update notice

- Add optional fields with translations to `release/version-policy.json`:
  `latest.notesByLanguage` and `messageByLanguage` in each rule, for example
  `{"es": "…"}`. Keep `schema: 1`. Released builds ignore the new fields, and
  this is safe (see `build-expiry-spec.md`, "Changes to the file format").
- The app uses the text of the app language. If there is none, it uses the
  English field.
- The app shows these texts as plain text, as now.
- Add the check of the translated fields to `docs/release-checklist.md`.

### Feedback

- Add the optional fields `app_language` and `os_language` to the feedback
  report (`feedback-contract/v1/report.schema.json`). Both use the value
  list of the analytics attribute `os_language`. Thus a new app language
  needs no change of the feedback contract. The schema has
  `additionalProperties: false`, so deploy the feedback worker first.
- The Telegram message shows the language. The user can write in their
  language. The author can use machine translation to read and answer.
- The feedback form says in which languages the author can answer.

### Installer and Windows

- The Velopack installer shows almost no text. Check its texts on a Windows
  in Spanish. The app name "BananaShot" does not change.
- The Windows shortcut names stay "BananaShot".

## 12. Tests and quality checks

- Catalog tests:
  - All language files have the same keys as the English file, or fewer
    (missing keys use the fallback).
  - The placeholders of each translation are the same as in English.
  - Each message parses with ICU.
  - No unused keys, and no key in the code without a text.
- The hard-coded text test of section 3.
- Pseudo-localization: a test language (`qps`) that changes each text, for
  example "Export" to "[Éxƥôŕţ ~~~~]". It makes texts 40% longer and uses
  accented letters. A system property switches it on. It shows hard-coded
  texts, cut texts, and missing letters.
- The video texts of `qps` use only Latin-1 and Latin Extended-A letters
  ("É", "ô", "ŕ", "ţ"). A letter such as "ƥ" (Latin Extended-B) is not in
  some scoreboard fonts, and no planned language uses it. The font tests of
  section 6 find the font gaps.
- The UI flow tests (`ui/flow`) run one time with `qps` in CI and save
  screenshots (`UiFlowScreenshots`). A person checks the screenshots for each
  release with new texts.
- The locale tests of section 5 (`de-DE`, `tr-TR`, `ar-EG` default locale).
- The fit tests and the font tests of section 6.
- Screenshots for translators: the UI flow tests make screenshots of each
  tab in each language. The author (and a later reviewer) checks the texts
  in their place. The command is
  `qa/Make-TranslatorScreenshots.ps1 -Language <code>` (E4-T4).
- Windows smoke test (`qa/windows/ui-smoke.md`): add one pass on Windows in
  Spanish for each new language.

- Negative cases: each epic file has requirements for the cases that go
  wrong, not only for the normal case. Examples: a broken or empty
  translation, an unknown stored language, a locale without data, a typed
  value in a different format, an older build that reads a new file, and a
  user who cannot read the selected language. Each such case has a defined
  result: a fallback, a clear message, or a test failure. It is never a
  crash, a message key, or a lost project or export.

## 13. Translation workflow

- The source language is English. The English texts use Simplified
  Technical English (`AGENTS.md`). Short and clear sentences give better
  translations.
- A glossary for each language: `docs/localization/glossary.md` (or a CSV).
  It holds the sport terms and the app terms. Examples: point, game, set,
  tiebreak, deuce, advantage, golden point ("punto de oro"), star point,
  serve, return, break point, favorite, project, export, scoreboard,
  Transform. Each term has one translation, and all texts use it.
- First draft: machine translation with the glossary and the comments of
  the keys.
- Review: not necessary for a release (see "Decisions", "Translation").
  If a native speaker who plays tennis or padel comes forward later, they
  review from the screenshots, not only from the file. Good candidates are
  users from the feedback form or the local chats of the marketing plan.
- Changes to English texts:
  - Each translated file keeps a hash of the English text that it
    translates. A change of the English text makes the translation stale.
  - A CI check lists the missing and the stale keys for each language. It
    does not stop a pull request. It stops a release if a shipped language
    has missing keys (see the release checklist).
  - A stale translation stays in use until a new draft updates it.
- New languages: the app shows a language only when it is complete and
  its checks pass. Until then, a system property can show it for the
  author.

## 14. Documentation to change

- `docs/architecture-rules.md`: the `i18n` package and the rules of section 1.
- `CONTRIBUTING.md`: how to add a text, and how to add a language.
- `docs/release-checklist.md`: the translation check, the rules file
  translations, and the deployment order for a change of a contract.
- `docs/analytics/design.md` and the privacy notice: `os_language`, the
  new `language` values, and the two language attributes on the essential
  level.
- `docs/analytics/legitimate-interest.md`: the two language attributes on
  the essential level.
- `feedback-contract/v1/README.md`: `app_language` and `os_language`.
- `docs/macos/b-13-macos.md`: the bundle declares the languages of the app
  in `Info.plist` (`CFBundleLocalizations`). Without it, the native dialogs
  and the app menu on macOS stay in English.
- `docs/licensing/build-expiry-spec.md`: the translated fields.
- `docs/padel.md`: P-6 points to this plan.
- `README.md`: the list of the languages.
- `distribution/THIRD-PARTY-NOTICES.txt`: ICU4J and the bundled fonts.

## Parts to cover

Not all parts are necessary for the first language. The table tells when
each part becomes necessary. The column "Epic" refers to "Epics".

| Part | Section | Necessary for | Epic |
|---|---|---|---|
| Machine formats safe from the default locale | 5 | All languages. It also protects the current English app | E1 |
| Display formats (dates, numbers, sizes) | 5 | All languages | E1 |
| Language data in analytics and feedback | 10, 11 | The choice of the next languages. Not necessary for Spanish | E2 |
| `i18n` package and message catalog | 1, 2 | All languages | E3 |
| Extraction of the UI texts | 3 | All languages | E3 |
| Extraction of the video texts from the domain packages | 3, 6 | All languages | E3 |
| Saved default texts (scoreboard title) | 1 | All languages | E3 |
| Queued render job keeps its language | 6 | All languages | E4 |
| Pseudo-localization and the hard-coded text test | 12 | All languages | E3 |
| Language setting, detection, and restart | 4 | All languages | E3 (hidden), E4 (shown) |
| Layout fixes for longer texts | 7 | All languages | E3, E4 |
| Fit of the video texts (smaller font, "…") | 6 | All languages | E3 |
| The language list for the analytics `language` attribute | 10 | Each new language. Without it, the worker rejects the summaries. E2 adds all values at one time | E2 |
| Glossary, translation, and review | 13 | Each new language | E4 |
| Separate video language | 6 | Not necessary. A user can share a video in a different language | E5 |
| Translated update notes and expiry messages | 11 | Not necessary. The English text is the fallback | E6 |
| Plural rules with more than 2 forms (ICU) | 2 | Russian, Polish, Czech, Ukrainian, Arabic, and others. Spanish has 2 forms | E3 (syntax), E7 (check) |
| Shortcuts with Cyrillic and Greek keyboard layouts | 8 | Russian, Ukrainian, Greek, and other non-Latin layouts | E7 |
| Bundled fonts for Latin, Cyrillic, and Greek | 6 | macOS (B-13). On Windows, the current fonts have these letters (verify "Ink Free") | E7 |
| Fonts and input methods for CJK and other scripts | 6, 9 | Chinese, Japanese, Korean, Hindi, Thai | E8 |
| Live language change without restart | 4 | Not necessary | Later |
| Right-to-left languages | 9 | Arabic, Hebrew | Later |
| Hosted translation tool | 13 | Not necessary. Only if volunteers come | Later |
| User-defined shortcuts | 8 | Not necessary. AZERTY users can ask for it | Later |

## Epics

Each step of the implementation is an epic. Each epic gives a feature that a
user or the author can see, and the epic prepares the next epic. You can
release the app after each epic. Each epic has its own file with its tasks.

| Epic | File | Feature | Depends on | Size |
|---|---|---|---|---|
| E1 | [b-11-e1-regional-formats.md](b-11-e1-regional-formats.md) | The English app uses the Windows regional format | — | A few days |
| E2 | [b-11-e2-language-data.md](b-11-e2-language-data.md) | The cockpit and the feedback show the languages of the users | — | A few days, plus the time for the data |
| E3 | [b-11-e3-translatable-app.md](b-11-e3-translatable-app.md) | All texts come from the catalog. A test language shows it | E1 | 4 to 5 weeks |
| E4 | [b-11-e4-spanish.md](b-11-e4-spanish.md) | The app and the video in Spanish | E3 (E2 released some weeks before) | 1 to 2 weeks |
| E5 | [b-11-e5-video-language.md](b-11-e5-video-language.md) | A video language separate from the app language | E4 | A few days |
| E6 | [b-11-e6-server-notices.md](b-11-e6-server-notices.md) | Translated update notes and expiry messages | E3 | 1 to 2 days |
| E7 | [b-11-e7-latin-cyrillic-languages.md](b-11-e7-latin-cyrillic-languages.md) | More languages with Latin and Cyrillic letters | E4, E2 | About 1 week for each language |
| E8 | [b-11-e8-other-scripts.md](b-11-e8-other-scripts.md) | Languages with other scripts (CJK) | E7, E2 | 1 to 2 weeks for a new script |

The order of the open tasks of all epics is in
[b-11-sequence.md](b-11-sequence.md).

### How to use the epic files

- Each epic file has the value, the dependencies, a summary table of the
  tasks, and the tasks.
- Each task has a status, the plan sections, the value, the requirements,
  the acceptance criteria, and the tests that prove it. Some tasks also
  have notes.
  - The value tells why the task is necessary for the user or the author.
  - The requirements tell what must be true after the task. They do not
    tell which files to change. The implementer selects the changes.
  - The acceptance criteria are checks that pass or fail. A task is done
    only when all of them pass.
  - The notes give only the code facts that are not easy to find and that
    can cause a defect (for example a value in three places).
- The plan has priority. If the plan changes, change the tasks too.
- Task IDs have the form `E<epic>-T<number>`, for example `E3-T21`. The
  language tasks of E7 and E8 have the form `E7-L-<code>`, for example
  `E7-L-pt`.
- Do not remove a task when it is done. Set its status to `done`, and write
  the test classes or the test methods in "Tests".
- Keep the summary table of each epic file up to date when a task status
  changes. Set the epic status to `done` when all its tasks are `done` or `later`.
- One pull request can contain one or more tasks of one epic. Each pull
  request must pass CI.

Status values:

| Status | Meaning |
|---|---|
| `open` | No work started. |
| `in-progress` | Work started. The task is not complete. |
| `done` | All acceptance criteria pass. "Tests" names the proof. |
| `later` | Not necessary for the epic now. The task stays for a later release. The epic can be `done` with `later` tasks. |

### Later

These parts are not in B-11. Make a new backlog item for each one when the
users ask for it: live language change, right-to-left languages, a hosted
translation tool, and user-defined shortcuts.

## Costs

- ICU4J: about 14 MB more in the installer (or our own plural rules).
- Bundled fonts: a few MB for Latin, Cyrillic, and Greek. More than 15 MB
  for each CJK language.
- Native reviewers: their time, or a fee for a professional review. Only
  if a reviewer comes forward. A release does not need one (see
  "Decisions", "Translation").
- A hosted translation tool: free or paid, only if volunteers come.

## Done when

B-11 is done after E6. E7 and E8 continue with each new language.

- The app has a complete Spanish translation. A native review is not
  necessary (see "Decisions", "Translation").
- At the first start on Windows in Spanish, the app shows Spanish.
- The user can change the app language and the video language.
- A Spanish export shows the Spanish scoreboard and statistics texts, and
  all texts fit.
- The FFmpeg and ASS tests pass with the default locales `de-DE`, `tr-TR`,
  and `ar-EG`.
- The hard-coded text test has no UI texts in the allowlist.
- The analytics, feedback, and rules file contracts know the language.
- The Windows smoke test passes in Spanish.
