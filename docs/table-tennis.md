# Table tennis

Table tennis is the fourth sport of the app (B-79 in `backlog.md`), after
tennis, padel (`padel.md`), and beach tennis (`beach-tennis.md`).

Status: implemented on 2026-11-30, not released. The author reviewed the
decisions on 2026-12-08. The section "Review of 2026-12-08" gives the result.
The changes of the review are implemented on 2026-12-09. The section "Decisions for
review" lists each decision that the implementation took, from the highest
impact to the lowest.

## Why table tennis is a larger change than beach tennis

Beach tennis uses the tennis engine without changes. Table tennis does not:

- Table tennis uses rally scoring. A game is to 11 points, with a lead of 2
  points. There are no 0, 15, 30, 40, no advantage, and no tiebreak.
- A match is best of 3, 5, or 7 games. There are no sets.
- The server changes every 2 points. From 10–10, the server changes every
  point.
- A player has one serve. A serve fault loses the point.
- Rallies are short (2–6 s). A best-of-5 match has 60–100 points.

## Rules that affect the app

| Rule | Tennis | Table tennis (ITTF) | In the app |
|---|---|---|---|
| Points in a game | 0, 15, 30, 40 | 1, 2, 3 … to 11, lead of 2 | Plain numbers |
| Deuce | Advantage or no-ad | 10–10: play to a lead of 2, no limit | No deuce rule setting |
| Match | Best of 3 or 5 sets | Best of 3, 5, or 7 games | Best of 1, 3, 5, or 7 games, or no end |
| Serve change | After each game | Every 2 points; every point from 10–10 | The engine computes it from one server mark |
| First server of a game | Alternates per game | The first receiver of the last game serves first | The same |
| Serves per point | Two | One. A net serve that lands correctly is a let. | Not tracked: table tennis has no advanced mode (decision 7) |
| Ends | Change after odd games | Change after each game, and at 5 in the deciding game | Not tracked |
| Doubles | Each player serves a game | A fixed order A1→B1→A2→B2 | Only the side is tracked |
| Expedite | — | After 10 min in a game, the serve changes every point | Not supported |
| Older format | — | Games to 21, 5 serves in a row | "Game to 21" in the scoring rules |

## How the app supports table tennis

### Data and engine

- `Sport.TABLE_TENNIS` and `MatchStructure.RALLY_GAMES`
  (`MatchRules.kt`, `ScoringEngine.kt`). The sport value in `score.json` is
  `TABLE_TENNIS`. The analytics value is `table_tennis`.
- The engine stores each table tennis game as an engine set. A finished
  game is a `SetScore` with the points of the game, for example 11–7. The
  current game uses the tiebreak counter, thus its points are numbers.
  `setsP1`/`setsP2` are the games won. With this model, the per-game
  statistics, the momentum chart, the game summaries, and the final score
  ("11–7 9–11 11–5") use the existing code.
- `bestOfSets` holds the games of the match, `tiebreakPoints` the points of
  a game (11 or 21), and `serveTurnPoints` the serves in a row (2 or 5).
- `ScoreIO` writes `version = 2` for a table tennis file and refuses a
  file with a version above 2 (`NewerScoreFileException`).

### User flows

| Flow | What table tennis gets |
|---|---|
| New project | Table tennis in the sport switch. No table tennis rule rows: a new project gets games to 11 with no match end (`Sport.defaultRules`). The first table tennis project shows the popup "Table tennis is experimental" with "Send feedback" (`ExperimentalSportNotice`). |
| Scoring rules | The sport shows, but it does not change. Table tennis formats ("No end" first), a "Games" row and a "Game to 11 / 21" row. No deuce, set, tiebreak, manual scoring, or scoring mode rows. Advanced mode is for tennis only (decision 7). |
| Mark points | No lead-in and no tail: the points stay as the user marks them (`PointPadding` gives 0 s). |
| Score points | GAME and MATCH badges in the points list. Basic mode only. |
| Override score | The finished games (points of each game) and the points of the current game. Best of N allows N games. "No end" allows up to 99 games, and the dialog scrolls from left to right. |
| Scoreboard | All styles show the games won and the points. The new "Table Tennis" style also shows the scores of the finished games. GAME POINT and MATCH POINT badges. |
| Export | Game summaries in place of set summaries. |
| Statistics | Table tennis rows, per-game scope, a table drawing. No short and long point rows, and no ratings (decisions 18 and 19). |
| Share | "Game N · p–p", up to 7 game scores on a thumbnail and 48 characters in the SCORE field (only table tennis), "TABLE TENNIS" as the match kind. |
| Help | Notes on the rules, the serve, the marks of short points, the statistics, and the scoreboard. |
| Projects tab | The tagline and the app mark show the sports one after the other. Table tennis gets a table tennis ball that bounces (`AnimatedAppMark`, `MarkBall`). |
| Texts | All new texts in the 11 app languages, with the table tennis terms of each language in `localization/glossary.md`. |

## Review of 2026-12-08

The author reviewed the decisions below on 2026-12-08. A decision that is not
in this list stays as implemented.

Changed decisions:

- 1: release table tennis with no special handling of older versions. An
  older version will probably never open a project of a newer version. The
  release notes do not need the warning.
- 3 and 10: the New project dialog shows no table tennis rule rows. A new
  table tennis project gets "No end", with games to 11. The user changes the
  format and the game length (11 or 21) in the Scoring rules dialog.
- 4: each sport has its own saved default scoreboard style.
- 6: no lead-in and no tail. Table tennis gets 0 s, as the other sports.
- 8: in the app, the tagline rotates between the supported sports (tennis,
  padel, beach tennis, table tennis). The logo changes with the sport. For
  table tennis, the ball is a table tennis ball with the same play icon and
  gradient, and with an animation (for example a bounce). Where a text
  cannot rotate (the installers, the package description), it says "racket
  sports".
- 11: the Scoring rules dialog lists "No end" first.
- 17 and 19: table tennis has no short point and long point rows. The
  default video rows are points won, longest run of points, points won on
  serve, game points won, and duration.
- 18: table tennis does not show the Ratings group until the anchors are
  calibrated with real matches.
- 20: only table tennis gets 7 scores on the thumbnail and 48 characters in
  the SCORE field. The other sports keep the old limit.
- 23: Traditional Chinese uses "乒乓球", not "桌球". Brazilian Portuguese
  keeps "set".

New items:

- The first table tennis project opens a popup. It tells the user that the
  table tennis support is experimental, and asks the user to send feedback.
- An existing project cannot change its sport. The Scoring rules dialog
  shows the sport, but the user cannot change it. Decision 31 is then not
  necessary.
- Decision 32 with the new "No end" default: Override score allowed only 7
  finished games. Since 2026-12-09, "No end" allows up to 99 games, and the
  dialog scrolls from left to right.

Kept as implemented: 2, 5, 9 (2 × 2), 12 to 16, 21, 22, 24, and the LOW
decisions 26 to 35. Decision 7 was decided earlier on 2026-12-08.

## Decisions for review

Each decision gives the chosen option and the alternatives. The impact
levels:

- HIGH: the decision changes what each table tennis user sees, the file
  format, or the release.
- MEDIUM: the decision changes one screen or one option.
- LOW: a detail.

### HIGH

1. **Release with no guard in the older versions.** Released versions
   (1.5.0 and older) read `TABLE_TENNIS` as tennis and `RALLY_GAMES` as
   sets. They show a tennis score, and a save writes the project as tennis.
   - Chosen: release table tennis with the version guard in the same
     release, and warn in the release notes: "Do not open a table tennis
     project in an older version."
   - Alternatives: release the guard one version before table tennis (a
     delay of one release); or keep table tennis files in a separate file
     that older versions do not read (more code).
2. **The engine model.** A table tennis game is an engine set.
   - Alternatives: a separate engine (large, and all consumers of the
     timeline need a second path).
3. **Default rules.** Best of 5 games to 11 points, singles, "Player 1" and
   "Player 2".
   - Alternatives: best of 7 (international events); "Team 1" and "Team 2".
4. **Default scoreboard style.** A new table tennis project gets the new
   "Table Tennis" style. When the saved default style is "Table Tennis", a
   new project of another sport gets "Broadcast".
   - Alternatives: the saved default style for all sports; a saved default
     for each sport.
5. **The live board.** The usual styles show the games won and the points
   of the current game. Only the "Table Tennis" style shows the scores of
   the finished games. The final board of the usual styles shows the games
   won (3–1).
   - Alternatives: the finished games in all styles (they look like set
     columns, and "11 9 | 2 | 5" is not clear).
6. **Lead-in and tail.** A table tennis point that the user marks with the
   keys or the start button starts 1.0 s before the playhead and ends
   0.5 s after it. A click on the timeline gets no padding. Tennis, padel,
   and beach tennis get 0 s.
   - Alternatives: other values; a setting; padding for all sports;
     padding at export time.
7. **Advanced mode (paid) for table tennis.** Decided on 2026-12-08:
   advanced mode is for tennis only (`Sport.hasAdvancedMode`). A table
   tennis project uses basic mode. A project that stores advanced mode
   keeps the stored mode in `score.json`, but uses basic mode. Thus the
   rows and the filters that need point endings (service winners, serve
   faults, winners, errors) do not show for table tennis. The one-serve
   code of advanced mode (`Sport.servesPerPoint`, the "Serve fault" texts,
   the table tennis labels and rating anchors of these rows) is removed. A
   table tennis project can store details from before this change.
   `PointDetails.resolveOutcomes` does not use them, so the stored winners
   do not change.
8. **The tagline and the package description.** "Racket Sports Video
   Editor" and "Turn racket sport match recordings into compact scored
   videos." The old texts named only tennis (and padel).
   - Alternatives: name the four sports; a sport-neutral line.

### MEDIUM

9. **The sport switch** in the New project dialog and the scoring rules
   shows 2 sports in each row (2 × 2), for all sports. With 4 sports in one
   row, "Настольный теннис" and "Beach tennis" do not fit.
   - Alternatives: a combo box; 2 × 2 only when the names do not fit.
10. **The New project rules row** has "Best of 3 / 5 / 7" and "No end"
    (games with no match end, for practice). "One game" and "Game to 21"
    are only in the scoring rules.
11. **The formats of table tennis:** best of 5, best of 7, best of 3, one
    game, games without match end, plain points, custom.
12. **No manual scoring** for table tennis. The user corrects a score with
    Override score.
13. **Badges.** GAME POINT and MATCH POINT for table tennis, no DEUCE
    badge. The switch "Game point / match point badge" replaces the golden
    point switch. Tennis, padel, and beach tennis keep only the deciding
    point badge.
    - Alternatives: a DEUCE badge at 10–10; the same badges for tennis.
14. **Game summaries** are off by default, as set summaries are. A best of
    7 can add 7 cards of 6–12 s.
    - Alternative: a short score-only card for table tennis (not made).
15. **Statistics rows.** Hidden: games, tiebreaks, first serve, second
    serve, service and return games, break points, deciding points, aces.
    Renamed: Games won, Game points won, Points won on serve, Points won on
    receive. Deuce games are
    the games from 10–10.
16. **New statistics rows** (table tennis only): longest run of points,
    game points saved, games won from behind (3 or more points behind),
    deciding game won, serve turns won 2–0. Longest run and game points
    saved are also correct for tennis.
    - Alternative: show these two rows in all sports.
17. **Default video rows of table tennis:** points won, longest run,
    points won on serve, game points won, short points, long points,
    duration.
18. **Rating anchors** are estimates: game points won 20–80 %, saved
    0–60 %, points from 10–10
    20–80 %. Calibrate them with real matches.
19. **Point length limits:** short ≤ 3 s, long ≥ 8 s.
20. **Thumbnails** take up to 7 scores, and the SCORE field takes 48
    characters, for all sports.
21. **The missed start key hint.** An end key with no started point shows a
    hint with "Don't show again", for all sports.
    - Alternative: table tennis only.
22. **The points list** shows "GAME" (with the outline style of the SET
    badge) and "MATCH".
23. **The words of each language** for a table tennis game: es "juego",
    pt (Brazil) "set", pt-PT "jogo", fr "manche", de "Satz", ru "партия",
    ja "ゲーム", zh "局". See the glossary. Points to check:
    - Brazilian Portuguese uses "set" and "set point", because Brazilian
      table tennis uses these words. All other languages avoid the tennis
      word for a set.
    - Traditional Chinese uses "桌球", the Taiwan term. In Hong Kong this
      word means billiards. The alternative is "乒乓球".
    - French and German keep "match" for the match, as the shared texts
      do ("Matchball", "balle de match").
    - Russian uses "геймбол" for a game point, not "сетбол".
    - Some translations are longer than the limit in the key comment by one
      or two characters: ru "Настольный теннис" (style name), pt-PT "Falta
      de serviço".
24. **New `stats.json` keys:** `longest_run_of_points`, `serve_turns_won`,
    `game_points_saved`, `games_won_from_behind`, `deciding_game_won`.

### LOW

25. Removed: the Edit dialog with no "Serve" field was a part of advanced
    mode (decision 7).
26. The serve turn row shows "{count}–0" (5–0 in a game to 21). The deuce
    row says "Games won from 10–10" (20–20 in a game to 21).
27. A run of points continues into the next game. A serve turn that the end
    of a game cuts does not count.
28. Chart labels for many games: "Game N", then "GN", then none.
29. The table drawing uses the real proportions of the net.
30. In "Plain points", the table tennis rows of the scoring rules are dim.
31. A table tennis project that changes back to tennis loses manual
    scoring.
32. A table tennis match with no end allows up to 7 finished games in
    Override score.
33. The statistics card keeps the hyphen in game scores ("11-9"). The Share
    tab uses an en dash.
34. The English text "2 serves each" under "Game to 11" can be ambiguous.
    The alternative is "2 serves in a row".
35. The row "Games won from behind" does not say the limit (3 points or
    more behind).

## Known small problems

Found in the off-screen check of 2026-11-30 (golden project
`src/test/resources/golden/table-tennis/`). All are LOW:

- The card of one game labels its time "Match duration". The set cards of
  tennis do the same.
- The ratings say "Return", but the table tennis rows say "receive".
- For a 3–1 match, "Deciding game won" says "The deciding game did not end
  in these points." The text does not say that no deciding game was
  played.
- The bar of "Game points won" compares the counts, not the rates. Tennis
  does the same.
- `score.json` writes `"isEmpty": false` in each score override, for all
  sports. The read ignores it.
- `TableTennisUiFlowIT` compiles, but it did not run: the robot key input
  did not reach the window in the session of the check (a macOS input
  permission). The existing UI flow tests stopped in the same way. Run it
  on a desktop or in the macOS CI job.

## Not supported

- Expedite: from a point to the end of the game, the server changes every
  point.
- Change of ends and timeouts.
- The order of the players in doubles. The app has one name for each side.
- Automatic point detection. The lab models are for tennis. Their error is
  0.5–0.7 s (10–35 % of a table tennis rally), and their context of ±8 s
  covers the next point. See `docs/auto-analysis/`.

## Before the release

- Deploy the analytics Worker, the cockpit, and the site (privacy page)
  with `table_tennis` before the first app build that sends it. The Worker
  refuses an unknown sport.
- Release notes: name table tennis, and say that it is experimental. No
  warning about older versions (decision 1, review of 2026-12-08).
- The site: the sports page, the FAQ, and the demos (B-60) name only the
  sports that the app scores by their rules (decision 47 of
  `site/b-10-tasks.md`). Add table tennis after the release.
- A native speaker must review the new texts, as for all B-11 texts.

## Sources

- ITTF Handbook, chapter 2 "The Laws of Table Tennis" (2.11 a game, 2.12 a
  match, 2.13 the order of serving, 2.15 the expedite system).
