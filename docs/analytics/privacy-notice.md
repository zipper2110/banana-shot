# Privacy notice: usage analytics (maintainer notes)

The full text of the notice is on the landing site (B-10):
`site/public/privacy/index.html`, section "Usage statistics" (`#analytics`).
The section tells about the two levels (`#essential`, `#extended`), the
legal basis of each level, the right to object, and how to turn off all
statistics (`#turn-off`).
The URL of the page is `https://banana-shot-editor.app/privacy/`. Since
2026-10-03 (B-10 decision 4), the site page is the only full text. Change the
text there, not in this file.

The build gets the URL of the page through `-AnalyticsPrivacyUrl` (the GitHub
variable `ANALYTICS_PRIVACY_URL`). The site must show the notice before the
first release with analytics.

The app has a short version of this text: the consent dialog
(`AnalyticsConsentDialog.ESSENTIAL` and `EXTENDED`) and the Privacy page in
More (`PrivacyPage.ANALYTICS_ESSENTIAL`, `ANALYTICS_EXTENDED`, and
`ANALYTICS_EXCLUDED`). Keep the texts in agreement.

When a counter key or a session attribute is added or changed, update the list in the "Usage
statistics" section of the site page. A new essential key needs a strong
reason: the essential level is on by default, and it rests on legitimate
interest. Update `docs/analytics/legitimate-interest.md` first. Increase the notice version if the new
key collects a new type of data. The app then asks the user again.

- Notice version: 4 (A196, 2026-12-12). Version 4 adds the number of runs of
  the automatic point detection (started, completed, failed) to the essential
  level. The author removed the class GPU or CPU only before the first
  deploy (2026-12-18), because the detection runs on the CPU on all
  computers. The other detection counts are extended. Before
  its first deploy, version 4 also got the accuracy ranges of each finished
  review (A198, 2026-12-15) on the essential level: the share of detected
  points kept, the shares of points brought back, added by hand, or moved,
  and how often the serve read matched the score. The serve share tells if
  the read agrees with the score, not if it is the true server: never write
  "the serve reads were right".
  Before its first deploy, version 4 also got the detection steps (the
  author, 2026-12-18) on the extended level only: the wizard steps opened,
  gone back, and left, with the active time on each step; the computer check
  level; the pass times, the run options, and the run warnings; the shares of
  detected points with a court and with a sure serve, and the detected points
  per hour, as ranges;
  the Result page action; the review opens and actions, the review warnings,
  the first server answer, and the review time and the share looked at, as
  ranges.
  `privacy.extended` and `consent.extended.text` say "how many exports you
  make and whether they succeed, which detection steps you go through and how
  they end" (the author, 2026-12-18). The older words "the export results"
  and "their results" sounded as if the app sends the video or the points.
  Since 2.1.0, the essential level also has the marks of the user count
  (`user_week`, `user_month`; the author, 2026-12-26). The notice version did
  not change, because they are the same type of data as the session number
  (`docs/analytics/design.md`, "User count").
  Since 2.1.0, the essential level also has the marks of the days with use
  in a month (`user_month_d2`, `user_month_d4`, `user_month_d8`; the user,
  2026-12-28, B-103). The notice version did not change, for the same reason
  (`docs/analytics/design.md`, "Days with use in a month"). `privacy.essential`
  says "on how many different days of a month you use the app (only as
  steps: 2, 4 or 8 days)".
  Since 2.1.0, the extended level also has the kind of the error and the step
  of a failed detection run (`detect_err_*`; the author, 2026-12-27). The
  notice version did not change, because the cause of a failed run was
  already in the notice. The app texts stay: "which detection steps you go
  through and how they end" covers the two. The site page names them.
  Since the release after 2.1.0, the extended level also has the kind of the error of a failed
  export (`export_err_*`; the author, 2027-01-01). The notice version did not
  change, because the cause of a failed export was already in the notice. The
  app texts stay: "how many exports you make and whether they succeed" covers
  it. The site page names it.
- Version 3 (B-11 E2, 2026-10-19) moved the app language to the essential
  level and added the Windows display language there. Both are codes of a
  fixed language list, never a region.
- Version 2 (B-44, 2026-10-09) added the session attributes: the theme, the
  accent (default or custom), the app language, and the sports of the
  projects. Version 1 was effective from 6 October 2026 (B-10 decision 29).
- Effective date: 19 December 2026 (version 4, with the accuracy ranges and the detection steps; the 2.0.0 release date, the author, 2026-12-18). It is on the site page
  ("Effective from"). When the notice version changes, write the new date.
  The site deploy of version 4 goes with the Worker deploy, on the word of
  the author; if it is later, change the date to the deploy date.

The "Version check and updates" section of the same page tells about the
request to GitHub (`docs/licensing/build-expiry-spec.md`). That request is
separate from the analytics consent.
