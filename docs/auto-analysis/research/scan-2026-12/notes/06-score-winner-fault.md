# Score decoding, rally winner, and first-serve faults (research scan 2026-12-06)

Scope: new items only. The README (H21, H24, H10, H11, E11 to E14) and
sections 8 to 9 of `../../rally-events-strokes.md` are not repeated here.
Marks: **verified** = I opened the page or the text and saw the claim.
**search summary** = only a search engine summary or an abstract listing; check
before a decision depends on it. **from memory** = a standard reference that I
did not open in this session.

Own work in this scan: a small exact score decoder (forward-backward and
Viterbi over the full tennis score grammar) on simulated matches. Code and raw
output: `06-sim/` (`hmm.py`, `exp2.py`, `exp3.py`, `count.py`, `*.txt`).
Python + numpy, about 0.2 s for one match of 150 points on one CPU core.

---

## Top ideas to try

1. **Fix a wrong rule in our docs first.** `rally-events-strokes.md` 8.3 item 3
   says "the winner of the game is shown by the next server". This is wrong for
   tennis, padel and beach tennis: the server changes after every game, whoever
   wins it. The next server shows the **game end** (H24 says this correctly),
   not the game winner. The next server shows the **point winner** only in
   side-out or rally-scoring sports where the winner serves next (badminton,
   pickleball side-out, volleyball, squash). Table tennis: the serve changes
   every 2 points, whoever wins, so it shows nothing about the winner.
   (Rule knowledge; consequence checked in the simulation below.)

2. **Build E14 as an exact forward-backward over the app's own score states,
   not as a WFST library project.** The full best-of-3 tennis state space
   (sets, games, points with deuce folded, current server) has only about 5,900
   states (5,300 with golden point). An exact pass is cheap. Generate the
   transitions by calling the app's `ScoringEngine` (its `Match.pointWonBy`
   logic) from each state, so the decoder follows exactly the rules the app
   shows (golden point, star point, beach tennis, table tennis rally scoring,
   match tiebreak). The user's final score is a **mask on the set-end
   transitions** plus a mask on the end state (no state growth). See the
   design sketch at the end of this file.

3. **The final score alone does not give a correct score after each point.**
   Simulation (20 synthetic matches, perfect point boundaries, see Q2):
   with a 70 % per-point winner classifier, server evidence in 60 % of points,
   and game-end gaps, the decoder gets the games/sets part of the score right
   after 30 % of points without the final score and 70 % with it. The full
   score (with 15/30/40) is right after only 21 % / 49 % of the points. Even a
   90 % classifier reaches only 81 % full-score-exact with all evidence and
   the final score. One wrong point moves every later score in that game, and
   one wrong game moves every later game count. **Plan the product around a
   short review step, or around more evidence, not around the classifier
   alone.**

4. **Ask the user for the score at 3 to 5 moments, not for single point
   winners.** Simulation (12 matches, 70 % classifier, server + gaps + final
   score): asking "what was the score here?" at 5 moments with the highest
   decoder uncertainty raised games/sets-correct from 67 % to 93 % and
   full-score-correct from 48 % to 71 %. Ten moments: 99.7 % / 77 %. Asking 20
   single point winners (highest entropy) gave only 80 % / 64 %. This is the
   "correction propagation" idea of interactive structured prediction
   (Kristjansson, Culotta, McCallum), applied to a score. A UI: "We are not
   sure about the score here. What was it?" with the clip and 2 to 3 decoder
   proposals as buttons.

5. **Spoken score calls are probably the strongest cheap winner signal.**
   The tennis "Code" (USTA rule 32) says the server announces the score before
   each point; pickleball rule 4.A.1 says the score must be called before the
   serve (required in tournaments, etiquette in casual play). In the
   simulation, a heard score call before 20 % of the points (90 % correct
   after speech recognition) raised full-score-correct from 45 % to 57 %, and
   50 % call rate gave 77 % (70 % classifier, with final score). With no final
   score the gain is larger in relative terms (12 % to 35 % at 20 % calls).
   A heard call is also the score **the players believed**, which matches
   our ground truth (agreed score with overrides). Build a small test: run a
   multilingual speech model (Whisper or Vosk with a phrase grammar) on the
   10 s before each serve in our 7 matches and count how often a score call is
   audible. Nobody in the lab has measured this yet.

6. **Model player mistakes as "edit" transitions, as in speech recognition.**
   Our ground truth has manual score fixes in 4 of 7 matches. Add rare jump
   transitions (for example: point score ±1 in the game, game count ±1, wrong
   server) with a fixed penalty, as an ASR decoder has insertion and deletion
   penalties. Also add "phantom point" (a detected point that is a fault or a
   let) and "two points in one segment" transitions. Serve-side parity and the
   server identity are the evidence that triggers these. Tune the penalties on
   the 4 matches with overrides.

7. **Serve-side parity: use it for point counting and fault detection, not
   for the winner.** In tennis and padel the side (deuce/ad) = parity of the
   points in the current game. It does not tell who won, but it detects a
   missed or extra point (the parity breaks) and a first-serve fault (same
   server, same side, twice in a row). In **pickleball singles** the server's
   side = parity of the **server's own score** (even: right, odd: left), so
   there the side is direct winner evidence. No paper uses this; we can
   measure its reliability at once: `sides.json` (S1) already has the serve
   side for each marked point, and the court homography gives the server's
   foot position relative to the center mark.

8. **Calibrate the winner classifier before decoding.** The decoder multiplies
   likelihoods; an over-confident 60 % classifier hurts. Fit temperature or
   isotonic scaling leave-one-match-out on the 1,100 marked points (Guo et al.
   2017). Then the decoder posterior gives the "uncertain points" list for
   the review UI for free.

9. **First-serve faults: no new tennis method found in 2024 to 2026.** The best
   cue stack is still sequence logic: two serve attempts from the same server
   on the same side less than about 25 s apart, with no rally between, plus
   the score decoder (a fault does not change the score state). Two commercial
   notes support this: SwingVision fixed "serves that die at the net
   occasionally being scored in" (it scores serve attempts), and Wingfield
   warns that balls hit overhead between points are mistaken for serves
   (a false-serve risk for H10).

---

## Q1. Who infers the score or rally winners from video (2024 to 2026), and how well?

### Takeaway
No product publishes an accuracy figure for automatic scoring, and no paper
decodes a full tennis score from amateur video with a grammar. Two products
use exactly our planned pattern: decode with hidden alternatives, then let the
user confirm the final score (SwingVision Final Score mode, Wingfield match
mode). The closest academic work is old (Surrey 2004 to 2014, broadcast tennis,
HMM over events) or badminton (winner serves next).

### Cited Findings
- SwingVision release notes (App Store, 2026 versions): 11.9.71 "Auto Scoring
  now includes points from a partially completed final game" and "Match Stats &
  Strategy Insights are shown even when Auto Scoring can't score all points";
  11.9.64 "Fixed auto scoring for matches ending mid-set at 5-6"; 11.9.63
  "Fixed serves that die at the net occasionally being scored 'in'"; 11.9.72
  "New padel matches now default to no-ad scoring"; 11.9.64 "Fixed volleyed
  shots being incorrectly called 'out' by Audio Line Calls". **verified** —
  [App Store AU](https://apps.apple.com/au/app/swing-tennis/id989461317)
- SwingVision help center: Auto-Scoring does not keep the score in real time;
  in Final Score mode the user enters the set scores after recording; the app
  then asks the user to confirm the first server and the winner. **search
  summary** (the help center now redirects to a "help center closed" page) —
  [Zendesk article](https://swingvision.zendesk.com/hc/en-us/articles/23556754246427-Auto-Scoring-Overview)
- A search snippet of a SwingVision App Store listing says "Auto Scoring now
  handles games being scored in the wrong order within each changeover". I did
  not see this line on the page I opened. **search summary** — [App Store](https://apps.apple.com/US/app/id989461317).
  If true, it means SwingVision's decoder works at changeover granularity and
  can permute the game winners between two changeovers: a sign that its game
  winner evidence is weak and the changeover structure (2 games) is strong.
- An App Store user review reports that SwingVision auto scoring gets 1 to 2
  games and 10+ points wrong on average over 20+ sets; the developer answered
  that audited scores train the AI scorer. **search summary** — [App Store](https://apps.apple.com/kh/app/id989461317?l=en-gb)
- A 2024 Tennis.com article: an update will ask users to confirm the final set
  scores at the end of a match to produce a point-by-point scoreboard during
  playback. **search summary** — [Tennis.com](https://liveblogging-dapi.tennis.com/baseline/articles/swingvision-delivers-pro-level-insights-for-recreational-players)
- ITF approved SwingVision as player analysis technology under Rule 31 (2025)
  for keeping score and line calls. **search summary** — [ITF approval report](https://www.itftennis.com/media/15294/pat-25-037-approval-report-swingvision.pdf)
- Wingfield match mode: score recognition is automatic and AI-based; the
  players tap a button at each change of ends; "unclear situations" are handled
  by keeping several possible outcomes in the background, and "the correct
  match course can still be reconstructed after you manually confirm the final
  result"; stopping mid-game may prevent full reconstruction; balls hit over
  the head between points can be registered as serves. **verified** —
  [Wingfield help](https://help.wingfield.io/en/match-mode)
- PB Vision (pickleball): I found no description of how it scores and no
  accuracy figure. **search summary** — [PB Vision App Store](https://apps.apple.com/app/id6467020610)
- PlaySight padel lists a "SmartScore / complete score integration" feature,
  method unknown. **search summary** — [padelbrowser](https://www.padelbrowser.com/blog/playsight-smart-camera-technology-padel)
- Kolonias, Christmas, Kittler, "Tracking the evolution of a tennis match using
  hidden Markov models", SSPR 2004: hierarchical HMMs from low-level events to
  the point award (and up). No numbers seen. **search summary** — [Springer](https://link.springer.com/content/pdf/10.1007/978-3-540-27868-9_53.pdf)
- Yan et al., "Automatic annotation of tennis games: an integration of audio,
  vision, and learning", Image and Vision Computing 32(11), 2014: ball tracking
  plus audio events; event classification as sequence labelling; HMM compared
  with a structured-output (SVM) approach; tested on 3 real games. No numbers
  seen. **search summary** — [UEA record](https://ueaeprints.uea.ac.uk/id/eprint/50428/)
- "Inferring the structure of a tennis game using audio information" (UEA):
  audio only, maximum-entropy Markov model, F > 0.7 for point detection.
  **search summary** — [UEA](https://ueaeprints.uea.ac.uk/26065)
- Wang Yutong, "Multi-Modal Deep Learning for Badminton Winning Prediction
  Point-by-Point", JAIST master thesis, 2025-09: 12 full singles matches;
  MFCC audio + MMPose keypoints with cross-modal attention; rally and
  **non-rally** segments fused; a sliding window over consecutive points; best
  binary accuracy 88.75 %. The non-rally segments and the audio improved the
  result. **verified (abstract)** — [JAIST](https://dspace02.jaist.ac.jp/dspace/bitstream/10119/20039/3/abstract.pdf)
- Yue et al. 2025 (Springer): badminton rally detection, service start with
  BiLSTM/CNN, rally end from shuttle motion; 95 % average accuracy over 187
  rallies. Not a winner model. **search summary** — [Monash record](https://research.monash.edu/en/publications/a-comparative-analysis-of-deep-learning-models-and-gradient-compu/)
- US 2018/0117440 A1: patent on automatic rally detection and scoring for
  badminton and table tennis (a serve starts a new rally; the score updates).
  **search summary** — [patent PDF](https://patentimages.storage.googleapis.com/a5/77/d0/f0f546d6df8aec/US20180117440A1.pdf)
- Voice score apps exist as products: PadelVoice Pro ("OUR POINT" / "THEIR
  POINT"), PingVoice (table tennis), Centre Court (AirPods), Pickleball Voice
  Score. **search summary** — [PadelVoice Pro](https://apps.apple.com/app/id6757200591), [PingVoice](https://apps.apple.com/us/app/-/id6774570592), [Centre Court](https://apps.apple.com/ai/app/centre-court/id1668849158)

### Inferences
- The JAIST 88.75 % is badminton, where the winner serves the next rally, so
  the non-rally segment after a point contains the answer. This is the
  "side channel" effect: do not expect the same number for tennis, where the
  next server tells nothing about the point winner. For our pickleball
  (side-out scoring) and any badminton later, this cue is strong.
- "Final score from the user + hidden alternatives" is now the industry
  pattern (SwingVision, Wingfield). Our product decision (2026-12-06) matches it.
- Wingfield asks the user to tap at each change of ends. That is a cheap,
  strong game-count signal. We get the same from long gaps and from the
  near-player identity (E11), with no tap.

### Gaps
- No accuracy figure for any commercial auto-score. The SwingVision help
  center is closed; PB Vision has no public scoring documentation.
- I could not open the full texts of Kolonias 2004 and Yan 2014 (paywalled or
  repository errors), so their accuracy numbers are unknown.
- I found nothing for volleyball, squash, or table tennis score decoding from
  video beyond rally detection.

---

## Q2. Which structured-prediction design fits "noisy point evidence + optional final score + human errors"?

### Takeaway
An exact HMM over the score states (forward-backward for per-point confidence,
Viterbi for one consistent score line), with the final score as a mask on
transitions, is enough. The state space is small, so WFST tooling, CRF training
and probabilistic programming are not needed for the first version. Add ASR-style
edit transitions for player mistakes. Calibrated inputs matter more than the
decoder type.

### Cited Findings
- Speech recognition composes an acoustic model, a lexicon and a language model
  as weighted finite-state transducers and decodes the best path; insertion
  and deletion handling is part of this design. **from memory** — [Mohri, Pereira, Riley 2002](https://cs.nyu.edu/~mohri/pub/csl01.pdf)
- Interactive information extraction with CRFs: a user correction is added as
  a constraint to Viterbi, and the "constrained Viterbi" then fixes other
  fields ("correction propagation"). Culotta and McCallum reduced the total
  annotation actions by 22 %. The AIJ 2006 paper discusses which error to ask
  first: the least confident one, or the one that maximises correction
  propagation. **search summary** — [Culotta & McCallum AAAI 2005](https://www.cs.umass.edu/%7Emccallum/papers/multichoice-aaai05.pdf), [Culotta et al. AIJ 2006](https://www.cs.umass.edu/%7Emccallum/papers/corrective-aij06.pdf), [Kristjansson et al. AAAI 2004](https://people.cs.umass.edu/mccallum/papers/addrie-aaai04.pdf)
- Chess from video: systems check candidate moves against the legal-move list
  (python-chess); one paper notes that trackers which depend on the previous
  state carry one wrong move into all later states. **search summary** —
  [Brno 2025](https://excel.fit.vutbr.cz/submissions/2025/075/75.pdf), [chessboard2fen](https://www.github.com/aelmiger/chessboard2fen), [Masouris & van Gemert](https://arxiv.org/pdf/2310.04086v3.pdf)
- Go from video (VideoKifu): fully automatic game record from video,
  "preliminary but positive" results, no numbers in the abstract.
  **verified (abstract)** — [arXiv 1701.05419](https://arxiv.org/abs/1701.05419)
- Tools (licenses **from memory**, not checked; gh access was blocked):
  pytorch-struct (MIT; differentiable HMM, semi-Markov CRF) [repo](https://github.com/harvardnlp/pytorch-struct);
  k2 (Apache-2.0; differentiable FSA on GPU/CPU) [repo](https://github.com/k2-fsa/k2);
  OpenFst / Pynini (Apache-2.0) [OpenFst](https://www.openfst.org);
  NumPyro (Apache-2.0; enumeration of discrete latents) [repo](https://github.com/pyro-ppl/numpyro).
- Calibration: temperature scaling of a network's outputs fixes most
  over-confidence. **from memory** — [Guo et al. 2017](https://arxiv.org/abs/1706.04599)
- Points in tennis are close to independent and identically distributed; the
  deviations are small. This supports a simple constant point prior.
  **from memory** — [Klaassen & Magnus 2001, JASA](https://doi.org/10.1198/016214501753168217)

### Own simulation (worked analysis, `06-sim/`)
Setup: best of 3, tiebreak at 6-6, ad scoring (and a golden-point run);
point win probability 0.5 (lab: server wins about 50 %); 20 synthetic matches,
mean 163 points. Evidence: (a) winner classifier with accuracy `acc`, used as a
calibrated likelihood; (b) server identity seen in 60 % of points, 97 % right
(lab E12); (c) "long gap after the point": 70 % if a game ended, 10 % if not;
(d) optional final set scores. Point boundaries are perfect. Metrics: MPM =
per-point winner accuracy of the posterior; "games-sets" = sets and games right
after the point; "full" = also the points (15/30/40) right; both along the Viterbi path.

| acc | server + gaps | final score | raw acc | MPM acc | games-sets right | full score right |
|---|---|---|---|---|---|---|
| 0.6 | no | no | 0.617 | 0.617 | 0.095 | 0.028 |
| 0.6 | yes | no | 0.602 | 0.609 | 0.240 | 0.146 |
| 0.6 | yes | yes | 0.602 | 0.641 | 0.585 | 0.375 |
| 0.7 | no | yes | 0.709 | 0.709 | 0.279 | 0.080 |
| 0.7 | yes | no | 0.695 | 0.711 | 0.296 | 0.205 |
| 0.7 | yes | yes | 0.695 | 0.726 | 0.697 | 0.493 |
| 0.8 | yes | yes | 0.796 | 0.819 | 0.789 | 0.613 |
| 0.9 | yes | no | 0.896 | 0.903 | 0.637 | 0.554 |
| 0.9 | yes | yes | 0.896 | 0.913 | 0.923 | 0.813 |

Golden point (padel no-ad) at acc 0.9 with all evidence: games-sets 0.875,
full 0.721 (`golden20.txt`). Spoken score calls (12 matches, `exp2`): see Q4.
User queries (12 matches, `exp2`, `exp3`): see Q6.

### Inferences
- The grammar barely improves the **per-point** winner accuracy (+1 to +4
  points). Its value is consistency: game boundaries, set ends, and the final
  score. The final score is worth a lot (games-sets right 30 % to 70 % at
  acc 0.7), but only together with game-boundary evidence (server, gaps).
- Without game-boundary evidence, the final score helps little (acc 0.7:
  28 % games-sets right). So E12 (server end) and gap features are as important
  as the winner classifier.
- Viterbi is a little worse than the raw classifier per point in some
  settings, while MPM is always better. Use MPM (posterior marginals) for the
  confidence list, and Viterbi (or a constrained MPM path) for the displayed
  score line.
- The state graph is tiny: write it in Kotlin next to `ScoringEngine` later;
  prototype in Python now. A WFST or k2 is useful only if we train end to end
  (gradient through the decoder), which is not needed with 1,100 points.

### Gaps
- The simulation has perfect point boundaries, independent errors, and no
  player mistakes. Real errors cluster (a bad camera hour).
- Known simplification in `hmm.py`: a tiebreak past 6-6 is folded back to 6-6,
  so the expected server is wrong in long tiebreaks (after 7-7). Rare; a real
  decoder must keep the tiebreak point count modulo 4. Run the same
  decoder on the 7 real matches with the real E12 server output and a real
  winner classifier before trusting the numbers.

---

## Q3. How much does the tennis structure alone constrain the winners?

### Takeaway
Knowing where each game starts and ends (from the server change, the serve
side, the gaps) leaves about 0.62 bits of the 1 bit per point (ad scoring) and
0.67 (golden point). The final set score then removes most of the game-winner
uncertainty but does not touch the point order inside a game.

### Cited Findings (own computation, `06-sim/count.py`)
- Number of winner sequences of one ad game with N points, if the game winner
  is known: N=4: 1; 5: 4; 6: 10; 8: 20; 10: 40; 12: 80 (odd N above 6 is
  impossible). If the winner is not known, double it.
- Golden point: N=4..7: 1, 4, 10, 20.
- Tiebreak to 7, winner known: N=7: 1; 8: 7; 9: 28; 10: 84; 11: 210; 12: 462;
  14: 924.
- With p = 0.5: mean game length 6.75 points; remaining uncertainty 4.2 bits
  per game = **0.62 bits per point** when the game boundaries are known and the
  game winner is not. Golden point: 5.81 points, 3.89 bits, 0.67 bits/point.
- Game-winner sequences consistent with one set score: 6-0: 1; 6-3: 56;
  6-4: 126; 7-5: 252. So a set score leaves about 0.6 to 0.7 bits per game.

### Inferences
- The grammar alone cannot give the point winners; it only reduces the
  problem by about 40 %. A 4-point game is the only fully determined case,
  and only when the game winner is known.
- Most of the remaining entropy is the **order** of points within the game.
  Order errors make the displayed 15/30/40 wrong even when the game is right.
  If a perfect point-by-point score is too hard, a product fallback is to show
  the game and set score with confidence, and 15/30/40 only when confident.

### Gaps
- No literature value found; this is our own counting.

---

## Q4. Side-channel winner signals: score calls, next serve, positions, celebrations

### Takeaway
Score calls by the players are the one side channel that gives the score
directly in tennis, padel and pickleball, and they are required by the rules or
the code of conduct. Speech recognition of a small score vocabulary is a solved
problem in clean audio; nobody has measured it on a phone 10+ m away on a court.

### Cited Findings
- USTA "The Code" rule 32: the server announces the score; USTA guidance says
  the server should call the score clearly before each point, loud enough for
  the receiver; if the receiver heard and did not object, the announced score
  stands. **search summary** — [USTA sportsmanship](https://www.usta.com/en/home/improve/tips-and-instruction/national/tennis-sportsmanship.html), [USTA officiating scenarios 2018](https://www.usta.com/content/dam/usta/pdfs/20180119_USTA_Officiating_Scenarios_and_Interpretations-2018.pdf), [USTA PNW newsletter](https://preview.usta.com/content/dam/usta/sections/pacific-northwest/pdfs/staycurrent/adult-newsletter/Roving%20Eye.pdf)
- Pickleball rule 4.A.1: the entire score must be called before the serve;
  doubles call 3 numbers (serving team, receiving team, server 1 or 2);
  4.K: a wrong score call can be corrected before the return. In casual play,
  calling is etiquette, not required. **search summary** — [playpickleball.com](https://www.playpickleball.com/2025-usa-pickleball-rules-section-4-the-serve-service-sequence-and-scoring-rules/), [pickleball.com guide](https://pickleball.com/docs/en/article/how-to-call-the-score-in-pickleball-a-simple-guide.html)
- Vosk (Apache-2.0 toolkit; many small models Apache-2.0) can build a
  recognizer from a phrase list ("grammar") at run time with small models;
  words may still be recognized one by one. **search summary** — [Vosk models](https://alphacephei.com/vosk/models), [Go binding](https://pkg.go.dev/github.com/alphacep/vosk-api/go), [voskjs grammar example](https://unpkg.com/@solyarisoftware/voskjs@1.2.8/examples/grammars.md)
- Noise-robust keyword spotting with Whisper encoders exists (open-vocabulary
  KWS with a tiny Whisper encoder; call-for-help detection with a noise head),
  but none is tested on sports courts. **search summary** — [arXiv 2508.04857](https://arxiv.org/html/2508.04857v1), [arXiv 2501.11631](https://arxiv.org/html/2501.11631v1)
- Own simulation (12 matches, `exp2_12matches.txt`), acc 0.7, server + gaps,
  a score call heard before a share H of points, 90 % right:

| H | final score | MPM acc | games-sets right | full score right |
|---|---|---|---|---|
| 0 | no | 0.704 | 0.204 | 0.119 |
| 0.2 | no | 0.764 | 0.427 | 0.346 |
| 0.5 | no | 0.839 | 0.501 | 0.443 |
| 0 | yes | 0.728 | 0.655 | 0.449 |
| 0.2 | yes | 0.789 | 0.691 | 0.569 |
| 0.5 | yes | 0.844 | 0.857 | 0.765 |

  At acc 0.6 the gain is larger (MPM 0.60 to 0.79 with H = 0.5).
  (The simulated call gives only the 15/30/40 part, not the games.)

### Inferences
- Other side channels and what they give (own reasoning, no paper found):
  | Cue | Gives | Sports |
  |---|---|---|
  | Next server | Point winner | Badminton, pickleball side-out, volleyball, squash |
  | Next server | Game end only | Tennis, padel, beach tennis |
  | Serve side (deuce/ad) | Parity of points in the game: point count check, fault check | Tennis, padel |
  | Serve side (right/left) | Parity of the server's own score: winner evidence | Pickleball singles |
  | Long gap / change of ends | Game end, odd game count | Tennis, padel, beach tennis |
  | Spoken score | The believed score (with player mistakes) | All, if players call |
  | Who collects the balls | Weak; the server's side collects in tennis anyway | - |
  | Celebration / body language | Weak (lab E13: 57 to 61 %) | All |
- Whisper (MIT) or faster-whisper with a prompt of score words, or Vosk with a
  grammar of all legal score phrases per language ("fifteen love", "quince
  nada", "trente-quinze", "deuce", "iguales", "ventaja"), then a parser to a
  score state. Use the decoder's current posterior to restrict the phrases:
  only the 3 to 5 most likely scores are plausible, like a lexicon in OCR.
- A score call is evidence of the **believed** score. If we target the
  agreed score (our ground truth with overrides), calls are the best evidence
  for override points. Use them with the edit transitions of idea 6.

### Gaps
- Nobody (lab or literature) has measured how often amateurs call the score
  audibly in our recordings, or the word error rate of a phone 10 to 25 m
  away. This is a 1-day experiment on our 7 matches.
- Privacy: speech recognition of players' voices may need a note in the app.

---

## Q5. First-serve fault detection

### Takeaway
Nothing new for tennis since the November scan. The adjacent work is about
serve legality in table tennis and badminton (toss, height) with several
cameras. For us the best plan is still the sequence logic (H10) plus the score
decoder, and SwingVision's notes show that serve in/out at the net is a real
failure case.

### Cited Findings
- Table tennis serve fouls with 3D ball tracking (several cameras, YOLO11,
  transformer sequence analysis), Electronics 14(1):27, 2025 (AUT). **search
  summary** (page 403) — [MDPI](https://mdpi.com/2079-9292/14/1/27), [AUT repository](https://openrepository.aut.ac.nz/bitstreams/9d17ced2-ba07-49d4-aabb-29507355a26e/download)
- SwingVision fixed "serves that die at the net occasionally being scored
  in" (11.9.63). **verified** — [App Store AU](https://apps.apple.com/au/app/swing-tennis/id989461317)
- Wingfield: balls hit over the head between points can be registered as
  serves. **verified** — [Wingfield help](https://help.wingfield.io/en/match-mode)

### Inferences
- Cues, best first, for a fixed camera behind the baseline:
  1. Same server, same side, two serve motions within about 8 to 25 s, with
     no rally (at most 1 to 2 hits). Serve-side parity makes this robust:
     a new point must change the side, a fault must not.
  2. The receiver does not hit, or catches or stops the ball (pose: no swing).
  3. The server takes a second ball at once (no walk to collect balls).
  4. Ball track: no bounce in the far service box (lateral is easy from our
     camera; depth is the weak direction, E17a), or the ball stops at the net.
  5. Audio: a serve hit followed by a net sound or a single bounce and no
     return hit.
- In the decoder, a point segment gets a hidden "attempt" variable (first
  serve, second serve, let). A fault keeps the score state. Then the parity
  and server checks work also on segments that are faults.
- Pitfall from Wingfield: practice overheads and ball feeding between points
  look like serves. Require the serve position (behind the baseline, near the
  center mark on the expected side).

### Gaps
- No tennis or padel first-serve fault paper or product accuracy found.

---

## Q6. Confidence and review: which points to ask the user about first

### Takeaway
Ask for the **score at a moment** (a checkpoint), chosen where the decoder is
least sure of the game/set score, not for single point winners. In the
simulation, 5 checkpoint questions fixed more than 20 point questions.

### Cited Findings
- Interactive structured prediction: constrained Viterbi after each user
  correction; choose the least-confident field or the field that maximises
  correction propagation; 22 % fewer annotation actions. **search summary** —
  [Culotta & McCallum 2005](https://www.cs.umass.edu/%7Emccallum/papers/multichoice-aaai05.pdf), [AIJ 2006](https://www.cs.umass.edu/%7Emccallum/papers/corrective-aij06.pdf)
- Active learning for sequence labelling compares query strategies (token
  entropy, sequence entropy, expected gradient). **from memory** — [Settles & Craven 2008](https://aclanthology.org/D08-1112/)
- Own simulation (12 matches, acc 0.7, server + gaps + final score;
  `exp2_12matches.txt`, `exp3_12matches.txt`):

| Question type | K | games-sets right | full score right | MPM acc |
|---|---|---|---|---|
| none | 0 | 0.668 | 0.475 | 0.730 |
| point winner, highest entropy | 10 | 0.683 | 0.513 | 0.781 |
| point winner, random | 10 | 0.741 | 0.541 | 0.757 |
| point winner, highest entropy | 20 | 0.800 | 0.636 | 0.818 |
| score after a point, highest game/set entropy | 3 | 0.860 | 0.649 | 0.754 |
| score after a point, evenly spaced | 3 | 0.877 | 0.630 | 0.741 |
| score after a point, highest game/set entropy | 5 | 0.928 | 0.708 | 0.764 |
| score after a point, evenly spaced | 5 | 0.909 | 0.664 | 0.754 |
| score after a point, highest game/set entropy | 10 | 0.997 | 0.771 | 0.795 |

### Inferences
- A user knows the score at a changeover better than the winner of a single
  point. "What was the score here?" is also natural for amateurs.
- Point-winner entropy is a poor query rule for score correctness (it picked
  points that do not change the game result). Pick by the entropy of the
  score **state** (games/sets) instead, or by expected correction propagation.
- Even spacing is almost as good as entropy for 3 to 5 questions. The first
  UI can ask "score at each set end" or "at 3 changeovers" with no model of
  uncertainty, then improve.
- The full 15/30/40 line stays at about 70 to 77 % with 5 to 10 questions at
  acc 0.7. Point order inside a game needs a better winner classifier (ball
  track, E16) or score calls.

### Gaps
- Small sample (12 synthetic matches); differences of 2 to 3 points between
  strategies are noise. Repeat on real decoder output.

---

## Design sketch: score decoder E14 (proposal)

1. **States.** The app's `MatchState` snapshot (sets, games, points, tiebreak,
   server, serve turn) with long deuce games folded into 3 states (40-40,
   AD-40, 40-AD; same for 6-6 in a tiebreak), plus a
   flag "attempt" (1st serve / 2nd serve) if faults are modelled. Enumerate
   by breadth-first search from the start state, calling the engine's
   `pointWonBy(1|2)` for successors. Sport, golden/star point, tiebreak and
   match-tiebreak rules then come from `MatchRulesV1` for free.
2. **Steps.** One step per detected point segment. Extra arcs:
   `fault/let` (state unchanged, attempt flag set), `missed point` (two point
   transitions in one step), and `player mistake` (jump to a nearby state,
   penalty ε, tuned on the 4 matches with overrides).
3. **Evidence per step (log-likelihoods, calibrated).** Winner classifier and
   ball-track winner (E16); server identity and end (E12, E11); serve side vs
   the expected side (parity); gap length before the next point (game end,
   changeover); spoken score call (when heard, likelihood over states that
   match the parsed call); segment shape (very short + same side = fault).
4. **Final score.** If given: a mask on set-completion arcs (set k must end
   with the given games) and a terminal mask (match complete). If only the
   match winner or the set count is given, use the matching weaker mask. If
   the recording stops mid-match, no terminal mask.
5. **Outputs.** Forward-backward posteriors: per-point winner confidence and
   per-point state confidence. Viterbi path: the displayed score line. List of
   review moments: the k points with the highest entropy of the game/set
   state. After each answer, clamp and re-run (0.2 s).
6. **Evaluation on our data, no video model needed first.** Use the 1,100
   marks: synthetic winner noise at 60/70/80 %, the real E12 server output, and
   the real gaps between marked points. Measure games-sets-right and
   full-score-right after each point, with and without the final score. Then
   replace the synthetic winner noise with the E13 classifier (57 to 61 %)
   and later E16.

---

## Sources

Commercial products
- SwingVision App Store (release notes, opened): https://apps.apple.com/au/app/swing-tennis/id989461317
- SwingVision App Store (search snippets): https://apps.apple.com/US/app/id989461317 ; https://apps.apple.com/kh/app/id989461317?l=en-gb
- SwingVision help center, Auto Scoring Overview (closed, search summary): https://swingvision.zendesk.com/hc/en-us/articles/23556754246427-Auto-Scoring-Overview
- Tennis.com on SwingVision final-score confirmation: https://liveblogging-dapi.tennis.com/baseline/articles/swingvision-delivers-pro-level-insights-for-recreational-players
- ITF PAT approval report SwingVision: https://www.itftennis.com/media/15294/pat-25-037-approval-report-swingvision.pdf
- Wingfield match mode (opened): https://help.wingfield.io/en/match-mode
- PB Vision App Store: https://apps.apple.com/app/id6467020610
- PlaySight padel: https://www.padelbrowser.com/blog/playsight-smart-camera-technology-padel
- PadelVoice Pro: https://apps.apple.com/app/id6757200591
- PingVoice: https://apps.apple.com/us/app/-/id6774570592
- Centre Court: https://apps.apple.com/ai/app/centre-court/id1668849158

Papers and theses
- Kolonias, Christmas, Kittler, SSPR 2004: https://link.springer.com/content/pdf/10.1007/978-3-540-27868-9_53.pdf
- Yan et al., IVC 2014: https://ueaeprints.uea.ac.uk/id/eprint/50428/ ; preprint link (did not download): https://repository.mdx.ac.uk/download/c0ccd47576bf3fbefcc5238a6e392709e31221c17abbe66a1438bdffa2a8aaf5/1728007/IVC14.pdf
- Yan, Christmas, Kittler, BMVC 2005 ball tracking (opened; tracker only): https://bmva-archive.org.uk/bmvc/2005/papers/150/paper.pdf
- UEA audio tennis structure (MEMM): https://ueaeprints.uea.ac.uk/26065
- JAIST 2025 badminton point-by-point winner (abstract opened): https://dspace02.jaist.ac.jp/dspace/bitstream/10119/20039/3/abstract.pdf
- Badminton rally detection 2025: https://research.monash.edu/en/publications/a-comparative-analysis-of-deep-learning-models-and-gradient-compu/
- US 2018/0117440 A1: https://patentimages.storage.googleapis.com/a5/77/d0/f0f546d6df8aec/US20180117440A1.pdf
- Table tennis serve fouls (Electronics 2025): https://mdpi.com/2079-9292/14/1/27 ; https://openrepository.aut.ac.nz/bitstreams/9d17ced2-ba07-49d4-aabb-29507355a26e/download
- Culotta & McCallum AAAI 2005: https://www.cs.umass.edu/%7Emccallum/papers/multichoice-aaai05.pdf
- Culotta et al. AIJ 2006: https://www.cs.umass.edu/%7Emccallum/papers/corrective-aij06.pdf
- Kristjansson et al. AAAI 2004: https://people.cs.umass.edu/mccallum/papers/addrie-aaai04.pdf
- Settles & Craven 2008 (from memory): https://aclanthology.org/D08-1112/
- Mohri, Pereira, Riley 2002 (from memory): https://cs.nyu.edu/~mohri/pub/csl01.pdf
- Guo et al. 2017 (from memory): https://arxiv.org/abs/1706.04599
- Klaassen & Magnus 2001 (from memory): https://doi.org/10.1198/016214501753168217
- VideoKifu (abstract opened): https://arxiv.org/abs/1701.05419
- Chess: https://excel.fit.vutbr.cz/submissions/2025/075/75.pdf ; https://www.github.com/aelmiger/chessboard2fen ; https://arxiv.org/pdf/2310.04086v3.pdf
- KWS: https://arxiv.org/html/2508.04857v1 ; https://arxiv.org/html/2501.11631v1

Rules
- USTA sportsmanship: https://www.usta.com/en/home/improve/tips-and-instruction/national/tennis-sportsmanship.html
- USTA officiating scenarios 2018: https://www.usta.com/content/dam/usta/pdfs/20180119_USTA_Officiating_Scenarios_and_Interpretations-2018.pdf
- USTA PNW newsletter: https://preview.usta.com/content/dam/usta/sections/pacific-northwest/pdfs/staycurrent/adult-newsletter/Roving%20Eye.pdf
- Pickleball rules section 4 (2025): https://www.playpickleball.com/2025-usa-pickleball-rules-section-4-the-serve-service-sequence-and-scoring-rules/
- Pickleball score calling guide: https://pickleball.com/docs/en/article/how-to-call-the-score-in-pickleball-a-simple-guide.html

Tools
- Vosk: https://alphacephei.com/vosk/models ; https://pkg.go.dev/github.com/alphacep/vosk-api/go ; https://unpkg.com/@solyarisoftware/voskjs@1.2.8/examples/grammars.md
- pytorch-struct: https://github.com/harvardnlp/pytorch-struct ; k2: https://github.com/k2-fsa/k2 ; OpenFst: https://www.openfst.org ; NumPyro: https://github.com/pyro-ppl/numpyro (licenses from memory)

Own work
- `06-sim/count.py` (sequence counts and bits), `06-sim/hmm.py` (decoder and
  main table, output `main20.txt`, `golden20.txt`), `06-sim/exp2.py` (score
  calls, point queries, output `exp2_12matches.txt`), `06-sim/exp3.py`
  (checkpoint queries, output `exp3_12matches.txt`).
