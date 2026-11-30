# Table tennis

Table tennis is a possible fourth sport of the app (B-79 in `backlog.md`),
after tennis, padel (`padel.md`), and beach tennis (`beach-tennis.md`).

Status: plan. Nothing is implemented. The analysis of 2026-11-30 examined
all user flows of the app. The decisions below are proposals. The author
did not decide them yet.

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

| Rule | Tennis | Table tennis (ITTF) | In the app (proposal) |
|---|---|---|---|
| Points in a game | 0, 15, 30, 40 | 1, 2, 3 … to 11, lead of 2 | Plain numbers, as in a tiebreak |
| Deuce | Advantage or no-ad | 10–10: play to a lead of 2, no limit | No deuce rule setting |
| Match | Best of 3 or 5 sets | Best of 3, 5, or 7 games | Best of 3, 5, or 7 games |
| Serve change | After each game | Every 2 points; every point from 10–10 | A new serve formula |
| First server of a game | Alternates per game | The first receiver of the last game serves first | The existing `changeServer` |
| Serves per point | Two | One. A net serve that lands correctly is a let. | One serve: the first fault ends the point |
| Ends | Change after odd games | Change after each game, and at 5 in the deciding game | Not tracked (see "Later") |
| Doubles | Each player serves a game | A fixed order A1→B1→A2→B2 | Only the side is tracked |
| Expedite | — | After 10 min in a game, the serve changes every point | Later |
| Older format | — | Games to 21, 5 serves in a row | Later, if users ask |

## Proposed defaults

- Best of 5 games to 11 points. This is the usual club and league format.
- Singles. The default side name is "Player 1" (the tennis text). The user
  types team names for doubles.
- The New project dialog shows one row: "Best of 3 / 5 / 7 games".

## Proposed design

### Engine: a table tennis game is stored as an engine "set"

Three options were compared:

1. A separate engine. All of `PointDetails`, `ServerChanges`, `MatchStats`,
   `ScoreboardTimeline`, and `ShareProject` use `ScoringEngine.Timeline`.
   A second engine must make the same timeline. Large, high risk.
2. One table tennis game as a `SINGLE_TIEBREAK`. The tiebreak serve formula
   is wrong (1 point, then 2 each), every game counts as a tiebreak, and the
   match ends after one "set".
3. **Recommended:** a new `MatchStructure.RALLY_GAMES` in the same `Match`
   class.
   - The current game uses the tiebreak point counter. Thus the points show
     as numbers, and the break point, service game, and deuce game logic
     skips itself.
   - At the end of a game, the engine stores a `SetScore` with the points
     (for example 11–7). `setsP1` and `setsP2` are the games won.
   - New code: the game check (target with a lead of 2), the serve formula
     (every `serveTurnPoints` points, every point from 10–10), and a
     `refreshPhase` branch.
   - Reuse `tiebreakPoints` as the game target and `serveTurnPoints` (2) as
     the serve turn.

With option 3, the per-game statistics, the momentum chart, the set
summaries in the export, and the final score ("11–7 9–11 11–5") work
without new code. Only the texts change.

### Words

Inside the code, a table tennis game is a "set". The user sees only "game".
Each text that says "set" needs a table tennis key. A word swap is not
sufficient: in many languages the table tennis word is different (de
"Satz", fr "manche", ru "партия", zh "局"). Add a table tennis block to
`docs/localization/glossary.md`.

### File compatibility: a guard must ship first

- An older version reads `TABLE_TENNIS` as `TENNIS` and `RALLY_GAMES` as
  `SETS` (`@JsonEnumDefaultValue`). It reads "best of 7" as 3
  (`MatchRulesV1.normalized`).
- Thus an older version shows 0/15/30/40 and a wrong server, and exports a
  wrong scoreboard with no warning. When it saves, it writes `TENNIS`, and
  the table tennis rules are lost.
- `ScoreV1.version` (`ScoreIO.kt:26`) exists, but nothing reads it.
- Proposal (TT-0): `ScoreIO.read` refuses, or opens read-only, a score file
  with a version that it does not know. Table tennis files use version 2.
  Ship this guard in a release before the table tennis release. Versions
  that are already released stay unprotected. Write this in the release
  notes, as for padel.

## Work by user flow

Sizes: S = small, M = medium, L = large.

### Phase 0: ship before table tennis

| Id | Task | Size | Files |
|---|---|---|---|
| TT-0 | Score file version guard (see above) | S | `ScoreIO.kt` |
| TT-1 | One serve per point: with one serve, the first `SERVE_FAULT` ends the pack and gives the point to the receiver. Hide "2nd serve" labels, the 2ND SERVE mark, and the second-serve statistics. Beach tennis has the same gap (B-68). | M | `PointDetails.kt:201`, `ScoreboardTimeline.kt:268`, `MatchStats.kt`, `PointRowLabels.kt`, `PointsScoringControls.kt` |

### Phase 1: a table tennis player can do all steps

The goal is the same as the padel baseline: create a project, mark points,
score them by the table tennis rules, export a video with a correct
scoreboard, and see correct statistics.

| Id | Flow | Task | Size |
|---|---|---|---|
| TT-2 | All | `Sport.TABLE_TENNIS`: title, default rules, side name, no deuce rules, no deciding point badge. The compiler shows each exhaustive `when` (about 22 files). | M |
| TT-3 | Scoring | `MatchStructure.RALLY_GAMES`: the engine changes of option 3, best-of options for each structure (3, 5, 7), `canonical()`, presets for each sport (the tennis presets must not show for table tennis). | M |
| TT-4 | Create project | Change `PadelRulesGroup` into a rules group for each sport. Table tennis shows "Best of 3 / 5 / 7 games". Change `lastPadelRules` into rules for each sport. Check that the sport switch fits with 4 long names (ru, pt). | M |
| TT-5 | Points tab | Score settings: hide deuce, games per set, set tiebreak, tiebreak points, and final set. Point badges: GAME and MATCH only. The server change text and the scoreboard sample in style settings. | M |
| TT-6 | Points tab | Override score: plain points, "Games" and "Points" parts, `MAX_SETS` 5 → 7. Manual "game won" closes a table tennis game. | M |
| TT-7 | Export | Add the sport to `OverlaySpan` (with a default, so that saved queue jobs load). A table tennis branch in `ScoreboardComponent.display()`: points as numbers, games won in the games column, no finished game columns. Then all 19 styles draw a correct board. | M |
| TT-8 | Export | Texts: "Game N statistics" in place of set summaries, the preview strip, the card title. | S |
| TT-9 | Stats | Hide the rows with no meaning (games, tiebreaks, service and return games, break points, deciding points, 1st/2nd serve). Rename "Sets won" → "Games won", "Set points won" → "Game points won", "Double faults" → "Serve faults". Deuce games at 10–10. Table tennis video rows by default. Point length limits: short ≤ 3 s, long ≥ 8 s. | M |
| TT-10 | Stats | Performance ratings: hide them for table tennis in phase 1. They use service games, break points, and tiebreaks. | S |
| TT-11 | Share | Match kind "TABLE TENNIS", "Game N · p–p", up to 7 scores in `sets()`, SCORE field longer than 24 characters. | S |
| TT-12 | Texts | All new keys in 11 languages (about 30–50 keys), glossary, help pages (the server change note, sets and games), the tagline. | L |
| TT-13 | Analytics | `table_tennis` in the contract, the Worker, the cockpit, and the privacy page. Deploy them before the first app build that sends the value. Then the app value. | S |
| TT-14 | Tests | `TableTennisScoringTest` (as `PadelScoringTest`), serve timeline, `ScoreIOTest`, a golden project, a UI flow, share and thumbnail cases, a Worker case. | M |
| TT-15 | Docs | Update this file with the decisions, `README.md`, the release notes, and the package descriptions (`pom.xml:11` and the two build scripts). | S |

### Phase 2: make table tennis good

| Id | Flow | Task | Size |
|---|---|---|---|
| TT-16 | Mark points | Lead-in and tail: move the start back (for example 1.0 s) and the end forward (for example 0.7 s) when the user marks a point. A value for each sport. With 2–6 s rallies, the reaction delay cuts the serve toss. Today no sport has padding. | M |
| TT-17 | Mark points | Q or E with no started point does nothing and shows nothing. Show a hint, or make a point of a default length that ends at the playhead. | S–M |
| TT-18 | Export | GAME POINT, MATCH POINT, and DEUCE badges. The engine has the stakes (`PointStakes`), but `ScoringRules.Snapshot` does not give them. Tennis could get the same badges. | M |
| TT-19 | Stats | A table tennis table drawing (blue top, white lines, center line, net). `CourtView` needs a parameter for the outline. | M |
| TT-20 | Stats | New rows: game points saved, longest run of points (a new key), games won from behind, deciding game won, serve turns won 2–0. | M |
| TT-21 | Stats | Performance ratings for table tennis: serve faults and service winners for Serve, game points and 10–10 for Pressure. | M |
| TT-22 | Points tab | Advanced mode (paid) for table tennis. It needs TT-1. | S |
| TT-23 | Export | A short "game result" card in place of a full statistics card. A best-of-7 match can get 7 cards of 6–12 s, but a game lasts only 60–90 s. | M |
| TT-24 | Export | An optional table tennis scoreboard style that shows the finished game scores. | M–L |
| TT-25 | Site | Sports page, FAQ, JSON-LD, SEO. Do this only after the release (`docs/marketing/strategy.md`: do not promote a sport before the app supports its rules). | M |

### Later

- Expedite: a mark from a point to the end of the game. The server then
  changes every point.
- Change of ends and timeouts. The engine does not track them.
- The order of the players in doubles. The app has one name for each side.
- Games to 21 with 5 serves in a row.
- Automatic point detection. The lab models are for tennis, they have an
  error of 0.5–0.7 s (10–35% of a table tennis rally), and the context of
  ±8 s covers the next point. Table tennis has much research (TTNet,
  OpenTTGames), and the ball sound is a strong signal. See
  `docs/auto-analysis/`.

## Open decisions

The recommendation is in brackets.

1. Engine mapping. [Option 3: a table tennis game is an engine "set".]
2. Default format. [Best of 5 games to 11.]
3. Singles by default with "Player 1", or "Team 1". [Singles, "Player 1".]
4. A rules group in the New project dialog. [Yes, one "Best of" row.]
5. The guard for older versions: refuse, or open read-only. In which
   release. [Read-only, in the release before table tennis.]
6. The live board: games won and points only, or also the finished game
   scores. [Games won and points. Finished scores only in the final board,
   the Share tab, and the optional style TT-24.]
7. Q and E: a fixed player, or the side of the screen. [A fixed player, as
   for tennis. Tennis players also change ends.]
8. Advanced mode (paid) in phase 1. [No. Phase 2, after TT-1.]
9. Is the sport free. [Yes. `paid-features.md` says that basic scoring is
   free in all sports.]
10. The tagline. ["Tennis & Padel Video Editor" is already incomplete.
    Use a generic racket sports line.]
11. Point length limits. [Short ≤ 3 s, long ≥ 8 s.]
12. "Aces" and "Service winners": two rows or one. [One row, "Service
    winners".]
13. Expedite and 21-point games in phase 1. [No.]
14. The demand. `docs/marketing/strategy.md` puts table tennis in group F
    ("later"). No competitor is a manual-first desktop editor for table
    tennis. The closest is a generic score counter. [Ask table tennis
    communities first, as planned for pickleball.]

## Known limits

- Released versions have no guard (TT-0). A table tennis project that a
  released version opens shows a tennis score, and a save loses the rules.
- The Worker refuses an unknown sport. Deploy the Worker with
  `table_tennis` before the first app build that sends it.

## Sources

- ITTF Handbook, chapter 2 "The Laws of Table Tennis" (2.11 a game, 2.12 a
  match, 2.13 the order of serving, 2.15 the expedite system). Add the link
  to the current edition when the rules are checked for TT-3.
