# Backlog of the paid version

This file lists the work for the paid version ("Pro"). The main backlog is
`backlog.md`. Added on 2026-11-12.

An item here has the prefix `P-`. The milestone B-66 is in this file too.

The paid features that the code has now are in `paid-features.md`. When a
paid feature is implemented, add it to that list.

## The paid switch

- Decided on 2026-11-12: until the paid version has a subscription check
  (P-2), a simple switch turns on the paid features.
- Give the program argument `--paid` or the VM option
  `-Dbananashot.paid=true`. Without them, the app is the free version.
- The code is `org.litvin.shared.util.Edition`. `Edition.isPaid` tells if
  the paid features are on. A restart after a language change keeps the
  switch.
- Each paid feature has a mark in the code (for example
  `CommentStyle.paid`). Before a free release, the free version must not
  show a paid feature.
- Any person who knows the argument can turn on the paid features. This is
  acceptable only while the paid version is not for sale. P-2 replaces the
  switch before the paid release.

### B-66 Milestone: paid version

- Added on 2026-11-11. Moved from `backlog.md` on 2026-11-12. This is a
  milestone. It collects other items.
- The site calls this version "Pro" (Pricing page, decision 32 of
  `docs/site/b-10-tasks.md`). `docs/marketing/strategy.md` says: decide on
  the Pro version only after the free version has steady users.
- Price: a monthly subscription. The standard price is $8 per month
  (changed from $9 on 2026-12-06).
- A user who cannot pay the standard price can get a lower price. Two
  options (not decided, 2026-12-06):
  - A. Request: the user asks for a discount or for free access. The user
    writes a short reason (for example a student, a junior coach, or a
    country with low incomes). The author answers each request. The
    request can use the feedback channel (`feedback-worker`).
  - B. Price slider: the purchase page has a block with a slider. The
    slider starts at $8. The user can move it down to a lower price. No
    reason is necessary. The minimum price is $3 or $5 (not decided).
  - The two options can also work together: the slider for a lower price,
    and a request for free access.
- Option: a one-time payment for a lifetime license to the current version
  and its features.
- Features of the paid version:
  - Short vertical videos with camera movement (see B-16 in `backlog.md`).
  - An intro and outro constructor (see B-15 in `backlog.md`).
  - Audio tracks: the user can add an audio track (for example music) to the
    intro, the outro, and the main video.
  - More styles for scoreboards and thumbnails, or a constructor for a
    personal style.
  - More comment styles (P-1).
  - Comment animations (P-3).
  - Filter and export by point detail (B-69).
  - Advanced scoring for tennis (B-68 in `backlog.md`). Decided on
    2026-11-15. It is implemented. See `paid-features.md`.
  - The advanced tier of the automatic match analysis: shots, ball speed,
    court diagram, serve faults, and more (P-4). The basic tier (rallies and
    score) is free.
  - Maybe other features.
  - Maybe more than 5 exported videos per month. Probably not.
- Open questions: the lower price (option A, option B, or both); the
  minimum price of the slider; whether the payment provider (P-2) supports
  a price that the user selects; whether to offer the lifetime license;
  which other features go in the paid version (for example the announcements
  of B-71); whether the free version gets an export limit. The Pricing page
  now says that the free version has all features, so an export limit
  changes that promise.
- Done when: the user can buy the paid version, and the paid features work
  only with a valid subscription or license.

### P-1 Paid comment styles

- Decided on 2026-11-12: the comment styles Glow, TV label (lower third),
  and Bubble are for the paid version. They have `paid = true` in
  `CommentStyle`.
- The free version does not show them in the comment dialog. It draws a
  comment with a paid style as Outline in the preview and in the export.
  When the user edits that comment, the dialog shows Outline.
- The texts of the three styles are in all languages already.
- Done when: the paid version shows and draws the three styles, and the
  free version does not.

### P-2 Subscription check

- Added on 2026-11-12. Replace the paid switch with a check of an online
  subscription or a license.
- Open questions: the payment provider; how often the app checks the
  subscription; how long the paid features work offline; what the app shows
  when the subscription ends.
- Use the licensing work in `docs/licensing/` (the online check and the
  threat model) as a base.
- Done when: only a user with a valid subscription or license gets the paid
  features, and `--paid` has no effect in a released build.

### P-3 Paid comment animations

- Decided on 2026-11-13: the comment animations Fade, Pop, and Slide up
  are for the paid version. They have `paid = true` in `CommentAnimation`.
  Only None is free.
- The free version does not show the Animation switch in the comment
  dialog. It draws a comment with a paid animation without animation in
  the preview and in the export. When the user edits that comment, the
  dialog saves None.
- The texts of the animations are in all languages already.
- Done when: the paid version shows and draws the animations, and the
  free version does not.

### B-69 Filter and export by point detail

- Added on 2026-11-13. Moved from `backlog.md` on 2026-11-17.
- Let the user filter the points by their details and export only these
  points. For example: "all my unforced errors", "all my winners", or "all
  my forced and unforced errors". This is good for training and for a
  coach.
- Decided on 2026-11-17:
  - The filter is for the paid version. It uses only the details of
    advanced scoring (B-68), and advanced scoring is paid. Basic scoring
    has only the winner, so it gets no filter.
  - The filter is in the Export tab. It is a multi-select: the user can
    select more than one value, for example "Forced errors" and "Unforced
    errors".
- The rules of the filter (2026-11-17):
  - Decided on 2026-11-17: the filter is a button with a filter icon on
    the right side of the "Only points" card and of the "Only favorites"
    card. A click opens the filter as a dropdown menu on top of the tab
    content. Both buttons open the same filter. With a selection, the
    button is lime and shows the number of selected values.
  - The buttons show only for a project in advanced mode in the paid
    version.
  - It has three groups: player, ending (aces, winners, forced errors,
    unforced errors, double faults), and error kind (net, long, wide).
    Strokes need B-70, because advanced mode records no strokes.
  - "Player" is the player who made the ending: the winner of an ace or a
    winner, and the other player for an error or a double fault. Thus "all
    my unforced errors" is "player 1" and "Unforced errors".
  - In one group, a point matches when it has one of the selected values.
    A point must match each group that has a selection. A group with no
    selection keeps all points. A filter with no selection keeps all
    points.
  - With a selection, a point with no ending does not match: a point with
    only the winner (Q, E, or basic mode), a W clip, and a pack with no
    point clip.
  - The fault clips and the let clips of a point that matches go in with
    the option "Include serve faults and lets".
  - The filter works with "Only points" and "Only favorites". The content
    cards show the length and the count of the points that match.
  - The filter is not saved. It is empty when the user opens a project.
  - The file name gets "filtered" in place of "points" or "favs".
- Done when: in the paid version, the user selects a filter in the Export
  tab, and the export has only the points that match it. The free version
  does not show the filter.

### P-4 Two tiers of the automatic match analysis

- Added on 2026-12-06. A product idea for the roadmap. It is not
  implemented. The research is in `docs/auto-analysis/README.md`.
- Decided on 2026-12-29: the Detect tab gets a switch between the basic and
  the advanced detection. The advanced detection is only in the paid
  version. The work is on the branch `auto-detect`
  (`docs/auto-analysis/advanced-tab-plan.md` there).
- The automatic match analysis has two tiers:
  - **Basic tier, in the free version:** rally detection (the start and the
    end of each point) and the score (the winner of each point, and thus the
    score). This is the same data as basic scoring.
  - **Advanced tier, in the paid version:** all other results:
    - Shot detection: each hit, the hitter, and the stroke type.
    - Ball speed of each shot.
    - Court diagram: the landing point of each shot.
    - Serve faults (first-serve faults and double faults) and lets.
    - Others, for example the endings and the error kinds of advanced
      scoring (ace, winner, forced error, unforced error; net, long, wide),
      rally length in shots, and shot statistics.
- Why this split:
  - It follows the scoring split. Basic scoring (the winner only) is free.
    Advanced scoring is paid (B-68, decided on 2026-11-15). The basic tier
    fills the data of basic mode. The advanced tier fills the data of
    advanced mode and the shot data (as B-70, but automatic).
  - A free basic tier makes the free version stronger than the rally-cut
    apps that charge for the automatic cuts (Rallytics, TennisCut, Aero AI;
    see `docs/marketing/competitors.md`). The advanced tier is the answer to
    SwingVision Pro (about $180 per year).
- Facts from the lab that affect the split (2026-11-16, see the experiment
  log in `docs/auto-analysis/README.md`):
  - Rallies are cheap. The best model (E8: audio, mel, and keyframe
    embeddings, GRU) gives recall 90.5 % and precision 88.7 % on 6 matches.
    It uses only the keyframes (T1) and the audio, so it can run on most
    machines. It is not yet at the go rule (recall 97 %, precision 90 %).
  - The score is not cheap. With no ball track, the winner is near chance
    (E13: 60.8 % at best). The winner needs the ball tracker (H20, E16) and
    the score decoder (E14). The ball tracker needs the dense decode (T3:
    about 16 min for a match on the RTX 3060; not practical on a CPU only,
    E0b). Thus the score in the free tier uses the same heavy pipeline as
    the paid tier.
- Decided on 2026-12-06: the score in the free tier is fully automatic.
  - The app finds the winner of each point with no help from the user. The
    result is a scoreboard with the score after each point.
  - The user can give the final score (for example the set scores) if the
    user knows it. This is optional. The score decoder (H21, E14) then uses
    it as a limit and finds the most probable winner of each point.
  - Without the final score, the decoder uses only the video evidence.
  - Consequence: the free tier needs the ball tracker and the dense decode
    (see the facts above). Hardware that cannot run them in a practical time
    is an open question.
- Product limits:
  - The marketing message is "no AI to fix" and "you decide each cut"
    (`docs/marketing/strategy.md`). Each tier gives suggestions that the
    user checks and fixes easily. The message changes on purpose, or it
    stays as "AI that you control".
  - The free tier runs locally. The author cannot pay a cloud cost for each
    match of each free user (`docs/ai-points/ai-points-trial.md` 2.3). The
    advanced tier can use the cloud later, because the subscription can pay
    for it.
- Open questions:
  - What does the free tier do on a machine that cannot run the ball
    tracker in a practical time (for example a CPU only)? Possible answers:
    a slow run, the rallies only, or the cloud.
  - Which "other" results go in the advanced tier first?
  - Does the advanced tier run locally, in the cloud, or both?
  - Idea of the user (2026-12-27), not now: detection in the cloud for users
    with a slow computer. The user of the app chooses it. It is faster than
    the own computer, and the computer stays free. To decide: who pays (see
    the limit above), the upload of a large video (or only the small pictures
    that the detection reads), and the privacy, because the videos stay on the
    computer now.
  - Sports: tennis first. Which tier gets padel, pickleball, and the other
    sports?
  - What does the free version do with a project that has advanced-tier
    results (for example from a trial of the paid version)? Proposal: as
    for advanced scoring, it keeps the data and does not show it.
- Done when: the free version finds the rallies and the score after each
  point automatically, with or without the final score from the user, and
  the paid version also finds the shots, the ball speed,
  the landing points on a court diagram, and the serve faults. The free
  version does not show the advanced results.

### B-114 Accounts: keep the match data safe and on all devices

- The author, 2027-01-01: the match data of the library (B-113) is important.
  The user must not lose it, and must have it on all devices. Accounts are a
  possible way.
- The author, 2027-01-01: accounts are only for the paid version. The author
  also wants to find a way to keep them optional there.
- Two needs, and they are not the same:
  - **Do not lose it:** a backup. A sync is not a backup: it also copies a
    deletion or a fault to all devices. Old versions must stay for some time.
  - **Have it on all devices:** a sync. It needs a rule for a match that the
    user changed on two devices.
- Facts:
  - The data is small. In 32 projects of the author, the points, the score and
    the settings of a match are 18 KB (median) and 85 KB (largest). The facts
    file of an advanced detection is 332 KB, 66 KB compressed (one file
    measured). The video is not a part of this data.
  - The site and the guides promise "free, with no account and no upload", and
    that the app works offline. `docs/marketing/strategy.md` uses this as a
    reason to choose the app.
  - P-2 needs a way to know who has a subscription.
- Proposals (not decided):
  - The sync is the only feature that needs the account. All other features work
    with no account.
  - When a subscription ends, all data stays on the PC, and the user can
    download the data of the account.
  - Only the match data goes to the account. The video stays on the PC.
  - Step 1: a backup file, and an automatic copy to a folder that the user
    selects, for example in OneDrive, iCloud or Google Drive. It needs no
    account and no server. It can be in the free version.
  - Step 2: an optional account with sync and old versions. The same account
    is used for the subscription of P-2, so that the user has one account.
  - Sign in with a code by email or with Google or Apple. The app then stores
    no passwords.
  - The user can download all data and delete the account with its data.
- Before a release with accounts: change the texts "no account" and "no upload"
  on the site, in all languages, and change the Privacy page. The author
  decides which data the app sends.
- Open: how the app checks a subscription with no account (P-2); the cost of the server for each user; what the
  server stores about other players, and about children; if a phone or a web
  page can show the library.
- Related: B-113 (the match library) and B-112 (the AI agent) in `backlog.md`,
  P-2 (the subscription check).
- Done when: the user signs in on a second computer and sees all matches and
  statistics with no video, and can restore a match that was deleted by mistake.
