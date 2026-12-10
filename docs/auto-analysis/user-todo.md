# What waits for the user

A short list. The manager keeps it current. Done items go away; decisions go into `gap-program.md`.

## 1. M2 usability test in the app (A74, measure 8)

You judge how easy the flow is, not how accurate it is. Write down each problem when you see it.

1. Restart the app, so that it has the newest auto-detect build.
2. Open the iPhone project (`D:\IMG_0004.MOV`). Or make a new project with "Create and detect points".
3. "Before you start": read the computer check and the run time.
4. "Match range": set the start and the end of the match.
5. The players step: type the names and the final score.
6. "Settings", the level choice:
   - Click Basic, Medium and Advanced. Read the note under each.
   - Basic: try Rough and Precise. The run time must change.
   - Medium and Advanced: Rough must be disabled, and the note must say why.
7. Start the detection. Close the wizard, and look at the "Detect points" button in the Points tab.
8. "Identify players": answer the questions.
9. The review: check the points, the bounds, the winners and the servers. Try "Fast review". The shot panel with the speeds shows only for an Advanced result.

## 2. Native check of the new texts

The new texts since 2026-12-09 have machine translations only. Check that each one is correct and sounds natural.

Languages: German, Spanish, French, Japanese, Portuguese (Brazil), Russian, Chinese (Simplified), Chinese (Traditional).
Portugal and Latin America have their own text only for some keys (listed below).

| Group | Keys | Where the user sees them |
| --- | --- | --- |
| New project | `projects.new.createDetect`, `.tooltip` | New project window |
| Wizard | `detect.wizard.closeContinue`, `detect.wizard.runTime` | Detection wizard |
| Detect button | `detect.bar.running`, `.running.tooltip`, `detect.bar.done`, `.done.tooltip` | Points tab during and after a run |
| Steps | `detect.step.start`, `media`, `audio`, `image`, `court`, `ball`, `flights`, `pose`, `rallies`, `winners` | Progress page |
| Disk errors | `detect.error.disk`, `diskStart`, `diskFull` | Progress page, run errors |
| Levels | `detect.level.basic`, `medium`, `advanced`, each with `.what` and `.note`; `detect.level.estimate`, `detect.level.estimating` | Settings page |
| Rough and Precise | `detect.mode.rough`, `.rough.what`, `.rough.faster`, `.rough.fasterPlain`, `detect.mode.precise`, `.precise.what`, `detect.mode.needsBall` | Settings page |
| Import | `detect.import.filled` | Message after an import |

Portugal (`pt_PT`) has its own text for: `projects.new.createDetect` and its tooltip, `detect.wizard.closeContinue`, the 4 `detect.bar.*` texts, `detect.step.start`, `court`, `ball` and `rallies`, the 3 disk errors, `detect.level.basic.note`, `medium.note`, `advanced.note`, `detect.level.estimating`, `detect.mode.needsBall`, `detect.import.filled`.
Latin America (`es_419`) has its own text for: `detect.step.media`, `detect.step.court`, `detect.error.diskFull`.

## 3. Labeling

| Item | What | Time |
| --- | --- | --- |
| A158 | Label about 20 iPhone contacts as near or far, so S4 can check that the sound tells the hitter on another camera. | about 10 min |
| S5 list | The event kinds that have no example in the test library yet. S5 adds the list here. | open |
| A21 | Label the rest of the small level (s034, s045 next). | open |
| A23 | Faults step: 27 rows before a marked point. | about 8 min |
| A24 | Sides step: who is near, 5 matches. | about 12 min |
| A66 | Hits after the decisive shot at 47 rows (page: `D:\bananashot-lab\ws\s3\a65\label\label_hits.html`). | about 60 min |
