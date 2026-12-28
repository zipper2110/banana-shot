# Legitimate interest assessment: essential statistics

Status: reviewed by the author, 2026-10-06. Claude wrote the first draft. It is not legal advice.

Update for the language attributes (B-11 E2, task E2-T8): draft by Claude,
2026-10-19. Reviewed and approved by the author, 2026-10-29. The two
attributes are on the essential level.

Update for the crash keys (B-67): draft by Claude, 2026-11-11. Reviewed and
approved by the author, 2026-11-16, with the new privacy text of the site.

Update for the detection run counts (A196, M7 first release): draft by Claude,
2026-12-12, after the decision of the author ("we should have at least
something for the essential analytics level to see how much people use it").
Reviewed and approved by the author, 2026-12-18, with the class removed.

Update for the detection accuracy (A198): draft by Claude, 2026-12-15, after
the decision of the author to send the accuracy of each finished review on
the essential level. Reviewed and approved by the author, 2026-12-18, with
the class removed. See the section "Update for the detection accuracy".

Update for the user count: draft by Claude, 2026-12-26, after the decision of
the author to count the users of each week and month. Not reviewed by the
author yet. See the section "Update for the user count".
The days with use in a month (B-103) are a draft by Claude, 2026-12-28, in
the same section. Not reviewed by the author yet.

This assessment covers only the essential level of the usage statistics
(`docs/analytics/design.md`, "Levels"). The extended level uses consent
(GDPR Article 6(1)(a)), so it needs no assessment. Review this file when an
essential key, the retention, or the processor changes.

## Processing

- Controller: the author of BananaShot (contact on the privacy notice).
- Processor: Cloudflare (Worker and D1 database in the EU jurisdiction).
- Data that the app sends: a random session ID that lives only in memory,
  the level, the app version, the OS family, the summary number, the final
  flag, the session length, the active time, the notice version, and the
  counters `unclean_exit`, `uncaught_error`, and `session_n_<bucket>`.
- Since B-67: the crash keys `crash_<kind>`, `crash_lib_<library>`, and
  `crash_at_<activity>`. Each is a value of a closed list: 4 types, 7
  libraries, and 4 activities. The app never sends a text of the crash.
- Since schema 4 (B-11 E2): the attributes `language` (the language of the
  app interface) and `os_language` (the Windows display language). Each is
  one code from a fixed list of about 40 primary language subtags, or
  `other`. Never a region or a full locale.
- Since schema 5 (A196): the counters `detect_started`,
  `detect_completed`, and `detect_failed`: the number of runs of the
  automatic point detection that started, completed, and failed in the
  session. The other detection counters (rallies, run time, video length,
  failure reasons) stay on the extended level.
- Data that Cloudflare receives for the delivery: the IP address. The Worker
  does not store it. The rate limit keeps a keyed hash of it for one hour.
- Data on the device: the session count in the Java preferences gives
  `session_n_<bucket>`. The session marker file in the app data folder
  (B-67) gives `unclean_exit` and the crash keys. The crash folder in the
  log folder keeps the safe part of the last 5 JVM crash files. These files
  stay on the device. Only a feedback report that the user sends contains
  them.
- Retention: 90 days after the last summary of a session.

## 1. Purpose test

The interest: know if people use the app, how many come back, which
versions and OS families are in use, and if a new version crashes. The
author is one person with a small project. Without these numbers, the
author cannot decide where to put the work, or see a bad release.

- The interest is real and present: it is the reason for the change of
  2026-10-06.
- The interest is lawful. Product statistics and stability monitoring are
  usual interests of a software provider.

The interest of the language attributes: decide which languages to translate
the app into, and see if the users use the translations. A translation costs
the author about one week of work. The author must spend this on the
languages of the real users.

- The interest is real and present: B-11 plans more languages after Spanish,
  and selects them from this data.
- The interest is lawful. Localization planning is a usual interest of a
  software provider.

The interest of the detection run counts: know if people use the automatic
point detection, a new feature of the first release (a free preview), and if
it works on their computers. The detection is the largest piece of work of
the release, and it runs for a long time on the computer of the user. If the
runs fail on many computers, the author must see it soon after the release.

- The interest is real and present: the detection ships in the first release
  as a preview. Its future (more levels, the paid version) depends on use.
- The interest is lawful. Stability monitoring of a new feature is a usual
  interest of a software provider, the same interest as `unclean_exit`.

## 2. Necessity test

- The opt-in extended level alone does not meet the purpose. Few users
  select an opt-in, and the users who do are not typical. Thus opt-in
  numbers cannot tell how many people use the app.
- A less intrusive way with the same result is not known. Download counts
  from GitHub show downloads, not use or return. Feedback reports are rare.
- Each item is necessary for the purpose. The level has no feature use, no
  export data, and no tab data. The session number is a range, not a count.
  There is no install ID, so the server cannot link two sessions.
- The times on the server are rounded to the hour. The server keeps no IP
  address.

The language attributes:

- The extended level alone gives biased data. The extended level is opt-in,
  and the opt-in dialog is in English for each user whose language the app
  does not have. A user who does not read English well is less likely to
  select an opt-in in an English dialog. Thus opt-in data undercounts
  exactly the users who need a translation.
- A less intrusive way with the same result is not known. The countries of
  the site visits do not tell the language (for example Switzerland or the
  United States). The feedback reports are rare.
- Each attribute is the minimum: only the primary language, never the
  region. The app language alone does not show the users that a translation
  can help, because these users now use the app in English. The Windows
  language alone does not show if the users use a translation.

The detection run counts:

- The extended level alone does not meet the purpose, for the same reason as
  above: few users select an opt-in. A failure rate from few, untypical users
  does not show if the feature works.
- A less intrusive way with the same result is not known. The crash keys show
  only crashes of the app, not a failed run of the detection process.
- The counts are the minimum: three counts. No video data, no file names,
  no error text, no computer data, no time of a run, and no number of
  rallies.
- The essential level now has this one feature use. The rule "the essential
  level has no feature use" changes for this case only. Other feature use
  stays on the extended level.

## 3. Balancing test

Factors for the user:

- The data does not identify the user. Only the IP address in transit is
  personal data, and the server does not keep it.
- No special category data, no data about children, and no data from the
  videos or the projects.
- No profiling, no advertising, no transfer to third parties other than the
  processor.
- A user of desktop software can expect anonymous usage statistics. Many
  products send them by default (for example VS Code and Firefox).
- New risk of the language attributes: in a small user base, a rare language
  with a rare app version can make one session easy to see. This does not
  identify a person: the server keeps no IP address, no install ID, and no
  value that links two sessions. The author cannot find the person behind a
  session.

Safeguards:

- The first-start dialog tells about the essential level, before the user
  works with the app. It tells where to turn off all statistics.
- More → Privacy has the switch "Send essential statistics". When the user
  turns it off, the app stops at once and sends nothing after a restart.
  This is the way to object (GDPR Article 21).
- The privacy notice lists each item, the legal basis, the retention, and
  the way to object.
- The 90-day retention and the EU storage.
- The language list stays short (about 40 values). A rare language becomes
  `other` in the app, before the send.
- The cockpit shows a language only when it has at least 5 sessions in the
  period, or in the week of a weekly chart. Smaller languages count as
  `other`, and a group with fewer than 5 sessions does not show. The rule
  applies to each cell, also to a language combined with another value (the
  Windows language of the sessions with the app in English). The cockpit does
  not show a language combined with an app version.
- The notice version increases from 2 to 3. The first-start dialog shows
  again, and it names the two languages under the essential level.

The detection run counts (A196):

- Purpose and necessity: see sections 1 and 2.
- Balance: three counters with small numbers (a user starts few runs) in a
  session that already has the crash keys. They do not identify a person,
  and they do not link two sessions.
- New fact: the essential level tells that the user used one feature. A
  user can expect this less than the crash counts. Thus the notice version
  increases from 3 to 4: the first-start dialog shows again, and it names the
  number of detection runs under the essential level. The off switch stops
  the counts as all other essential data.

The crash keys (B-67):

- Purpose: the same interest as `unclean_exit` ("if a new version crashes").
  A count without a cause does not tell the author what to fix. The type,
  the library, and the activity tell where to look.
- Necessity: feedback reports are rare, and a user who turned off the
  statistics usually does not send a report. The keys are the minimum: no
  stack, no file name, no fingerprint, and no time. A fingerprint of the
  stack is not a value of a closed list, so it is not in the essential level.
- Balance: the keys add 15 values of closed lists to a session that already
  has `unclean_exit`. They do not identify a person, and they do not link two
  sessions. The notice version does not change, because the keys tell the
  same type of data as `unclean_exit`: if and how the app crashed. The site
  notice lists the keys.

Result: the interest of the author is not overridden by the interests or
rights of the users, with the safeguards above.

## Update for the detection accuracy

Status: draft by Claude, 2026-12-15. Reviewed and approved by the author,
2026-12-18, with the class removed.

The processing: when the user finishes the review of a detection run, the
app adds 1 to a count of finished reviews for the sport and the format, and 1
to one range of each of five measures (`docs/analytics/design.md`,
"Detection review accuracy"): the share of detected points that the user
kept, the share of sure serve reads that agree with the score, and the shares of points
that the user brought back, added by hand, or moved by more than 1 s. The
ranges are wide (for example 90 to 92 %, or 3 to 5 %). The keys are on the
essential level of schema 5 and notice version 4.

### Purpose test

- The interest: know how good the detection is on the videos of real users,
  for each sport and format. The author can then see where the detection
  fails, and if a new version is better or worse.
- The lab videos do not show this. They come from few cameras, courts and
  players, and mostly from tennis. Real videos have other cameras, heights,
  lenses, light, courts and sports. A number from the lab alone can be far
  from the number that the users see.
- The interest is real and present: the detection ships in the first release
  as a preview, and the author promised to improve it from the results. It is
  lawful: quality monitoring of a feature is a usual interest of a software
  provider, the same interest as the detection run counts (A196).

### Necessity test

- The extended level alone does not meet the purpose. Opt-in data is small,
  and the users who opt in are not typical: an accuracy from few, untypical
  users does not show the accuracy of the feature. This is the same reason as
  for the detection run counts.
- A less intrusive way with the same result is not known. The feedback form
  gives stories, not numbers. A request for test videos gives few videos and
  needs much more personal data (the video itself).
- The data is the minimum for the purpose:
  - only ranges, never the exact counts;
  - no times, no point data, no video data, no file names;
  - no ID of the review, the project, or the video;
  - only finished reviews, so the number is the result of the user, not a
    review that the user stopped. A finished review has no open point, no
    open removed row or gap item, and the user looked at half or more of the
    detected points (the full rule is in `docs/analytics/design.md`,
    "Detection review accuracy").
- The sport and the format are necessary, because the detection works
  differently for each of them, and a fault in one needs its own fix.
- This widens the "no feature use" exception of the essential level a second
  time, for the same feature: the run counts (A196) tell that the user used
  the detection; the accuracy tells how well it worked. Other feature use stays
  on the extended level.

### Balancing test

- The data does not identify a person, and it does not link two sessions. A
  range of a share, in a session that already has the run counts, adds no
  identifier. The number of finished reviews in a session is small.
- The cockpit shows only groups of at least 5 sessions: a smaller range joins
  its neighbours, and a small sport joins "Other sports". The session IDs stay
  in the Worker.
- New fact for the user: the essential level now also tells how many of the
  detected points the user kept, added or moved, and how often the serve
  read matched the score. Notice version 4 names these items under the essential level before
  its first deploy, so the first-start dialog of notice version 4 covers them.
  The off switch stops them as all other essential data.
- The user can expect this: the app calls the detection a preview, and asks
  for feedback on it. The ranges show the quality of the detection, not the
  play of the user.

Result: the interest of the author is not overridden by the interests or
rights of the users, with the safeguards above. Approved by the author,
2026-12-18.

## Update for the user count

Status: draft by Claude, 2026-12-26. Not reviewed by the author yet.

The processing: the first session of an install in a week, and in a month,
with 1 minute of active time sends the mark `user_week` or `user_month`. The
app keeps the last counted week and month on the device
(`docs/analytics/design.md`, "User count").

- Purpose: know how many people use the app in a week and in a month. This is
  the first purpose of the essential level. The author decides with this
  number how much work to put into the app.
- Necessity: the session count does not give the number. Ten sessions can be
  one user or ten users. The other ways need more data: an install ID links
  all sessions of a user, and a stored hash of the IP address is personal
  data. The marks are the minimum: two values that are 1 or absent.
- Balance: the marks do not identify a person, and they do not link two
  sessions. The server learns only that a session is the first one of its
  week or month. This is the same type of data as the session number, so the
  notice version does not change. The site notice and the Privacy page of the
  app name the marks. The off switch stops them.
- The two saved values on the device add to the open risk below, as the
  session count does.

### Days with use in a month (B-103)

Status: draft by Claude, 2026-12-28, after the decision of the user to count
the days with use. Not reviewed by the author yet.

The processing: the session that counts the 2nd, the 4th or the 8th
different day with use of an install in a UTC month sends the mark
`user_month_d2`, `user_month_d4` or `user_month_d8`. A day counts with 1
minute of active time (`docs/analytics/design.md`, "Days with use in a
month").

- Purpose: know how regularly people use the app: on one day of a month, on
  some days, or on many days. The number of users does not tell this. The
  author decides with it if the app helps people again and again, or if most
  people try it once and stop.
- Necessity: the app counts days, not sessions, because one long day of work
  and ten short starts on the same day are the same use. The app sends only
  the milestones 2, 4 and 8, not the exact number of days, and each mark is
  1 or absent. Four groups are sufficient for the question. Other ways need
  more data: an install ID links all sessions of a user, and a date of each
  session gives a pattern of use.
- Balance: the marks do not identify a person, and they do not link two
  sessions. The server learns only that a session counted the 2nd, the 4th
  or the 8th day of its install in a month. It does not learn the dates or
  the exact count. This is the same type of data as `user_month`, so the
  notice version does not change. The Privacy page of the app names the
  marks in simple words. The off switch stops them and removes the values on
  the device.
- The values on the device: the UTC month of the count, the number of days
  (maximum 31), the last counted local date, and the highest accepted
  milestone. They stay on the device. With the other saved values, they add
  to the open risk below.

## Open risk

The ePrivacy Directive, Article 5(3), is separate from the GDPR. It can
require consent when software reads or stores information on the device,
also for anonymous data. The EDPB Guidelines 2/2023 read it broadly. Some
national authorities (for example CNIL in France) exempt strictly limited
audience measurement. The app reads its own session count and version, and
it has an off switch. The author accepts this risk for the first release
(B-9 decision 26). If an authority or a user raises it, change the default
of the essential level to off for EU users, or ask in the first-start
dialog.

Since B-11 E2, the app also reads the Windows display language from the
device for the essential level. This adds to the same open risk. The app
reads only the language part, and the off switch stops it.
