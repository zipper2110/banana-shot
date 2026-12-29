# The OpenTennis court model on our marked pictures (2026-12-29)

Kind: quick check. State: done. Plan with the limits (written before the results): `D:\bananashot-lab\ws\mgr\courtnet\plan.md`; scripts and
results in the same folder. Model: `court_lines_v1.1.onnx` (57 MB, Apache-2.0, https://huggingface.co/isi2005/tennis-court-detector), CPU.

**Answer: the model alone is not more exact than the app, and it does not repair the low cameras. But as a START for our fine search it repairs the
clay court (0 to 4 of 4 right) and keeps all 55 good pictures.**
**Reliability: partly.** Valid: the counts on these 66 pictures. Not valid: "it repairs clay" in general. It is one YouTube video, and it can be in his
training data (he does not name his videos).

1. **Hypothesis:** the model gives a right court on at least 6 of the 11 pictures where the app is wrong and trusted. **False: 2 of 11.**
2. **Expected (guesses):** alone 7 of 11, 45 to 55 of the 55 good ones, far error 0.5 m. As a check: far difference over 1 m on at least 8 of 11 wrong and
   at most 5 of 55 right. As a start: clay 4 of 4, low cameras 2 of 7, good pictures 53 or more.
3. **Impact:** a start or a second opinion for the self-checked court, with no training of our own.
4. **What was run:** the 66 marked pictures of `court-check-2026-12-27.md` (13 camera views), its marks, error measure and limits (near 0.5 m, far 1 m, service
   lines 1 m). One picture each. The line fit is his method, written again from his Apache-2.0 text. The app scan is the class of 07ed1791;
   CourtDetect is equal in 2.1.0, and CourtTrack is 11 lines shorter there (not checked if the scan uses them).
5. **Result** (right pictures)

   | Pictures | App scan (27 Dec) | His model alone | His court as the start + our scan |
   |---|---|---|---|
   | Good in the app (55) | 55 | 46 | **55** |
   | Clay, Espinoza - Seba (4) | 0 | 2 | **4** |
   | Low cameras, Vlad and October 2025 (7) | 0 | 0 | 0 |
   | Far error on the good pictures, median | 0.27 m | 0.70 m | 0.27 m |

   Time: 0.26 s for each picture (6 threads). His flag "ok" was true on all 66 pictures, also on the 18 wrong ones: it does not help here.
   As a check: far difference over 1 m on 7 of 11 wrong (clay 4, Vlad 3) and on 6 of 55 right pictures: a little below the limits.
   Exploration, not in the plan: near service line difference over 1 m: the 4 clay pictures, 0 of 55 right ones.
6. **Interpretation:** his lines are in the right place but some px off (a picture of 512x288 px): 3 to 8 px at the far lines. Behind the net
   that is 1 m or more. Our scan is exact, but it needs a right start. On the low cameras it goes to the net tape from his start too, so the fault there is in
   our scan. On Vlad his far half errs in the other direction than ours.
7. **New knowledge:** the clay fault is a fault of the start, the low camera fault is a fault of the fine search. They need different repairs.
8. **Action points:** nothing is changed in the app. For the self-checked court: (a) a test of this start on more clay and on other people's videos;
   (b) the fine search must not take the net tape as the far baseline. His model also gives the net tape as a line, so it can tell the scan where not to look;
   (c) before shipping: ask the author about the source of his training pictures.

**Checked:** one picture recalculated in a different way (equal); the 4 clay courts, one Vlad and one YouTube court looked at by eye.
**Not checked:** his own program (only his method), version 1.0, more pictures of one video together, a full detection run, the model on the GPU.
