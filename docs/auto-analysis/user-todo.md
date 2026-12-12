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

## 2. Russian check of the new texts

You check only Russian. The other languages keep their machine translations.
Open the app in Russian and look at these texts where you see them:

| Group | Keys | Where you see them |
| --- | --- | --- |
| New project | `projects.new.createDetect`, `.tooltip` | New project window |
| Wizard | `detect.wizard.closeContinue`, `detect.wizard.runTime` | Detection wizard |
| Detect button | `detect.bar.running`, `.running.tooltip`, `detect.bar.done`, `.done.tooltip` | Points tab during and after a run |
| Steps | `detect.step.*` (10 steps) | Progress page |
| Disk errors | `detect.error.disk`, `diskStart`, `diskFull` | Progress page, run errors |
| Levels | `detect.level.*` (names, `.what`, `.note`, the estimate) | Settings page |
| Rough and Precise | `detect.mode.*` | Settings page |
| Import | `detect.import.filled` | Message after an import |
| Preview and Rough (release) | `detect.vcheck.rough.*` (5), `detect.wizard.subPreview`, `detect.preview.title`, `.text`, `.feedback`, `.report`, `detect.event.noShot` | Check and start page, the wizard header, the first-use popup |

Send the bad texts to the manager in chat. A stream fixes them in `messages_ru.properties`.

## 3. Labeling

| Item | What | Time |
| --- | --- | --- |
| A158 | Label about 20 iPhone contacts as near or far, so S4 can check that the sound tells the hitter on another camera. | about 10 min |
| Rally net touches | Label the events (net, bounces) of 23 points where the ball may touch the net in a rally and play goes on. The point list is in `test-library.md` section 11 (m1015, m1020, m1021: 6 each; m1030: 1; iPhone: 4). | about 25 min |
| Net cord winners | Label net and bounce events at NC01 to NC03 (a net cord that goes over and wins). | about 5 min |
| Far serve into the net | Label serve and net events at FS01. | about 2 min |
| Untracked serves | Label serve events at US01 to US03. | about 3 min |
| No example yet | A double contact, a serve fault taken as the point end, a second let. When you see one in a match, note the time. | when seen |
| A21 | Label the rest of the small level (s034, s045 next). | open |
| A23 | Faults step: 27 rows before a marked point. | about 8 min |
| A24 | Sides step: who is near, 5 matches. | about 12 min |
| A66 | Hits after the decisive shot at 47 rows (page: `D:\bananashot-lab\ws\s3\a65\label\label_hits.html`). | about 60 min |
