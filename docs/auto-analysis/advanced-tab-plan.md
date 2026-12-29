# Plan: the advanced detection in the Detect tab (branch auto-detect)

The user, 2026-12-29: "let's revive the auto-detection branch - bring to it the latest improvements from master branch. Let's put the
basic/advanced detection switch into the detection tab. It should be possible to run the advanced detection via that tab now. And also
the review tab for advanced detection should be assembled based on the current review tab + the tools we need for advanced one. The
advanced detection should be available only for the paid app."

The work is on `auto-detect`. It does not go to `master`, and nothing is released, without the word of the user.

## Facts on 2026-12-29

- The branches split at e93cb268 (2026-12-09). `master` has 804 commits more. A test merge gives 116 conflicts (61 add/add, 54 content, 1 rename/delete).
- Advanced = the Python lab program (`tools/auto-analysis/detect.py`, started by `DetectRunner`) with its own window (`DetectWizard`) and
  its own review (`ReviewWindow`). The released app has the Detect tab (`DetectTab`, `RoughWizard`) and `RoughReview`, run by `OnnxRoughRunner`.
- `autodetect.json` in the app data of the user names `C:/w/banana-shot/tools/auto-analysis/detect.py`. That checkout is on `master` and has no
  such file, so `DetectLab.load` returns null there.
- Cost of a full ball run on the RTX 3060: 1.72 times the length of the match (E312, 4K 60 fps).
- Paid switch: `Edition.isPaid` (`--paid` or `-Dbananashot.paid=true`).

## Decisions of the manager (working details)

1. Two levels only: **Basic** (the released detection) and **Advanced** (Basic + winners, shots, speeds, court image, serve faults). The old level Medium and
   the switch Rough / Precise do not show. Old results with `medium` still load.
2. In the free app there is no switch and no advanced tool, as for advanced scoring. A project with advanced results keeps the data; the free app shows it
   as a basic result. The gate is in the start of the run too, not only in the UI.
3. In a conflict of the merge, the released code of `master` wins. The lab parts come back on top of it. The basic detection must
   behave exactly as in 2.1.0.
4. One Detect tab and one review for both levels. The old wizard window and the old review window go away when the new ones have their tools.
5. The Expert tab, the evidence texts and the notes are developer tools. They show only with the lab switch (`labTools`), not for a paid user.
6. The first version of Advanced runs only on a PC with the lab (Python, CUDA). The tab says clearly when it is not available. The
   way to ship it to users is a later step.

## Steps

| Step | Worker | Needs | Done when |
|---|---|---|---|
| 1. Merge `master` into `auto-detect` | S2 | - | It is pushed, "Build" is green on `auto-detect`, the basic path is equal to `master`, the full tests are started by hand |
| 2. Engine note: Advanced on top of the clips, servers and possible points of Basic, or the full Python run as it is | S5 | - (read only) | One page: what each way needs, time for each hour of match, which way for the first version |
| 3. Mockup: the switch in the tab, and the review for Advanced | S4 | - (read only) | A table of the tools of the old review (keep, lab only, drop) and an HTML page; the user chooses |
| 4. The switch, the paid gate and the start of an advanced run from the tab | S2 | 1, 2, 3 | A paid app on the lab PC starts Basic and Advanced from the tab, stops, continues, and shows the right time estimate |
| 5. The advanced review on `RoughReview` | S4 | 1, 3 | The chosen design works on a saved advanced result |
| 6. One advanced run in the app on a 5 to 10 min piece | S5 | 4, 5, the go of the user | The run ends, the review opens, and the numbers are in the record |
