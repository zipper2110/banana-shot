# Deep search as a steady pipeline: design

2026-12-27. Design only: no build, no run, no commit. Code read at f940f234.
Marks: **[M]** measured, **[C]** calculated from measured numbers, **[G]** guess.

## 0. Recommendation

1. The search waits mostly for the VIDEO READ, not for the GPU lock. One reader thread runs one ffmpeg at a time.
   This is a strong conclusion from saved data, but no run measured the wait directly. Step 0 measures it.
2. Step 1 is small: **two readers, two parts ahead**. The GPU runs stay the same, in the same order.
   Calculated gain: 7 to 20 % of the search.
3. Step 2 is the pipeline that the user described: 3 gaps at a time and **one model thread with a job queue** (variant B).
   Steps 1 and 2 together: 12 to 26 % of the search.
4. Batches (variant C) come last. Without a faster read they give little on 4K60 video, and their results can differ.
5. Release: no step has to be in 2.1.0. Step 1 can go in only if it passes the limits of section 6 before the final test
   of the user. Steps 2 to 4 come after 2.1.0.
6. Fix one fault apart from this work (section 5.2): after a Stop, the app can lose the GPU video read until its next start.

## 1. Where the time goes today

### 1.1 Do calls x ms explain 1092 s?

Oksana: 4K, 60.0 frames each second [M, from the saved media part]. Counts from the saved parts of the run [M]: trigger
pass 7837 pictures with a person and 472 detector calls; dense read 1935 pictures and 683 calls.

Unit times [M, profile of 2026-12-25, another 4K60 match, no video read at the same time]:
- One pose is 22 ms for the GPU run and 24 ms in all. A picture with a person has about 1.88 poses, so 45 ms.
- One detector call is 3 x 35 ms plus input, 113 ms after speed-up 1. The player rule adds 1.3 poses (30 ms). Sum 143 ms.

| Part | Calculation | Model time [C] | Wall time [M] | Rest [C] |
|---|---|---|---|---|
| Trigger pass | 7837 x 45 ms + 472 x 143 ms | 420 s | 808 s | 388 s |
| Dense read | 1935 x 45 ms + 683 x 143 ms | 185 s | 284 s | 99 s |
| All | | **605 s (55 %)** | **1092 s** | **487 s (45 %)** |

So the answer is no: calls x ms explain a little more than half.
The rest has 3 parts, and no run separated them:
- The wait for pictures.
- Slower GPU runs while the video decoder and the user's other apps work. GPU busy was 71 % of 1092 s = 775 s [M x M]. If
  all of that is model work, the runs take 1.28 x the profile time. This is the upper limit of that effect.
- The court code of the old commit. Its time is not in the log. A later build needed 42 to 48 s for a full match [M].

Thus the wait for pictures is about 270 to 490 s of 1092 s [C]. The low end uses the factor 1.28.

### 1.2 Why the wait is the video read

The trigger pass needs 4 pictures each second. They are not all keyframes, so ffmpeg decodes ALL frames of the gap: 60 for each
second. One reader thread does this in parts of 30 pictures (about 7.5 s of video), with a new ffmpeg process for each part.

| For one full part of 30 pictures | Time |
|---|---|
| Start of the GPU decoder | about 0.6 s [M, 2026-12-24] |
| Decode of 450 frames | about 1.6 s at 285 frames/s [C, from one read of 41 pictures in 2.7 s] |
| Read, sum | **about 2.2 s** |
| Models, sum | **about 1.65 s** (2.1 s with the factor 1.28) |

The reader is one part ahead, so the time of a part is the larger of the two. Five facts agree with this:

1. File times of the saved parts, 6 full runs on 4 matches [M]: 82 to 103 ms for each trigger picture. The models explain 52 to 66 %.
2. Short gaps cost more for each picture: 103 to 123 ms in gaps with up to 40 pictures, 75 to 105 ms in gaps with more than 120 [M].
   A fixed start time for each read explains this. Model work does not.
3. The GPU load falls to nearly nothing, not to a middle value: 21 % and 25 % of the samples of 2 night runs are under
   20 % (155 and 244 samples, one each 30 s, all stages with a high GPU clock) [M].
4. The decoder works in short bursts of about 95 % [M]. The pauses between them fit the starts of ffmpeg.
5. A calculation with one reader gives Yana 1386 to 1461 s (measured 1317), Igor 1915 to 2017 s (measured 1818), and Oksana
   933 to 991 s (measured 1073 with the court code). The error is -13 to +11 %.

**Not the cause:** the lock (`oneAtATime`). Only one thread asks for GPU runs today, so nobody waits at the lock.

### 1.3 The waits that the structure causes

| Wait | Size | Repair |
|---|---|---|
| The worker waits for the reader | 270 to 490 s [C] | Step 1 |
| CPU work between 2 GPU runs (first detector input, near input, output decode) | up to about 15 % of the model time [G, from self-test 20 / 35 ms against 24 / 41 ms] | Step 2 |
| The last part of the trigger pass, then the first dense read | a few seconds | Step 2b |
| Dense read: a picture that is not in the plan is read inside the worker | rare; not counted | Step 2 (other gaps continue) |

## 2. Dependencies

**Must stay in order**
- Pictures inside a gap. `Tracker` moves the box with the keypoint center of the last pose. It also decides on a new detector call
  from the scores of this picture.
- Near and far candidates of a detector picture. `nearFar` stops at the first good score, and the far limits need the near player.
- Doubles in the serve step: the court track goes from row to row.

**Free**
- Gaps: each gap has its own new `Tracker`. No state goes from gap to gap.
- Dense groups. But the group list needs the triggers of ALL gaps up to 4 s after the group (`MERGE_S`), and `closeQ` needs the
  saved quick pictures from 1 s before to 2 s after the group, which can be in a neighbour gap.
- Decode of any part, and all input preparation from a known box.
- Near and far pose of one tracked picture: both boxes are known before the first run.
- The 3 picture parts of one detector call.
- The filters and fault rules (`decide`) need all tosses. They take almost no time.

**Dense reads can start early (step 2b).** Gaps are in time order. A group is final when all gaps that start before its end + 4 s are
done. Its quick pictures are complete then too (2 s is less than 4 s). The index of a final group cannot change, so the names
`dense-<k>.bin` stay valid.

## 3. The pipeline

```
 plan (parts, in time order)
   |
 READERS   2 threads, 1 ffmpeg each          limit: picture budget
   |  parts of up to 30 pictures (BGR, 1920 px)
 GAP WORKERS   3 threads, 1 gap each         Tracker unchanged, own input buffers
   |  job = (model, input buffer) -> future  limit: 1 waiting job for each worker
 MODEL THREAD  1 thread, owns both models    takes the oldest ready job
   |
 RESULTS   by gap index -> store, progress, people callback in gap order
```

### 3.1 Variants

| | A: K workers share the sessions | **B: one model thread with a queue** | C: B plus batches |
|---|---|---|---|
| GPU runs | Same runs, order by the lock | Same runs, order by the queue | Other runs (more rows) |
| Results | Equal expected | Equal expected | Can differ in the last digits; the finds need a new check |
| `SafeNet` | Must be changed: not safe for 2 callers (5.3) | No change: one caller | No change, but new self-tests for each batch size |
| Queue visible for measuring | No | Yes: length and empty time | Yes |
| Way to batches | No | Yes: the thread sees all ready jobs | Done |
| Size | Small, but in risky code | Medium | Large; the detector needs a new model file |
| Gain | Equal to B | Section 4 | Not known |

**Choice: B.** It has the gain of A, and it leaves the crash-safe code alone.

ONNX Runtime does not make A faster. The WebGPU provider reports no concurrent runs, and the session then puts a lock around
`Run`. ([webgpu_execution_provider.h](https://raw.githubusercontent.com/microsoft/onnxruntime/v1.32.0/onnxruntime/core/providers/webgpu/webgpu_execution_provider.h),
[plugin ep.cc](https://raw.githubusercontent.com/microsoft/onnxruntime/v1.32.0/onnxruntime/core/providers/webgpu/ep/ep.cc),
[inference_session.cc](https://raw.githubusercontent.com/microsoft/onnxruntime/v1.32.0/onnxruntime/core/session/inference_session.cc).)
This is source code of v1.32.0, not a documented promise. The plugin has its own version, and it was not checked. For 2 DIFFERENT
sessions at the same time, the documentation only says that they share a device and a buffer cache
([WebGPU provider](https://onnxruntime.ai/docs/execution-providers/WebGPU-ExecutionProvider.html)). It does not say that this is
safe. So `oneAtATime = true` stays.

### 3.2 Steps

**Step 0. Measure (no change of behaviour).** Add to the log line: seconds that the worker waits for pictures, seconds in model runs,
seconds of the reads, count of reads. Add a load log for each second.
- Hypothesis: the worker waits for pictures for 20 % or more of the search.
- False: less than 10 %. Then skip step 1 and go to step 2. From 10 to 20 %: step 1 is still correct, with a smaller gain.

**Step 1. Two readers.** About 20 lines in `runGaps`:
- `newFixedThreadPool(2)` in place of `newSingleThreadExecutor`.
- `next` becomes a queue of 2 futures, in the order of the parts. The same for `nextD` and the dense groups.
- Free each picture after its use (today a part stays in memory until its end).
- Use 2 readers only when the models AND the video read are on the GPU, and the maximum heap is 3 GB or more. Else 1, as today.
- `framesAt` gets the same commands, so the pictures are the same. The worker is the same thread with the same order of runs.
- 3 readers give only 2 to 4 % more [C] and one more part in memory. Start with 2.

**Step 2. Gap workers and the model thread.**
- `QueueNet : OrtNet`. `run(input, rows)` puts a job in the queue and waits. The model thread calls the real `SafeNet`.
- `RoughPose` gets a second constructor that takes 2 open nets and does not close them. Each worker has its own `RoughPose`: its
  buffers and its `made` field are not safe for 2 threads. The models load one time.
- `Tracker`, `denseRead`, `nearFar`: no change.
- Queue order: first in, first out. With 3 workers and 1 job each, no job waits for more than 2 runs.
- The helper threads (`AHEAD_THREADS`) become one shared pool of 2 to 4 threads, not 2 for each worker.
- The trigger pass and the dense read use the same workers. Collect results by index, then join them in gap order.
- Step 2b (apart): start a dense group as soon as it is final (section 2).

**Step 3. Decode fewer frames.** In a video with a keyframe each second, the last picture is near 0.75 s. The frames after it are
decoded for nothing: about 25 % of the trigger frames [C]. Find a way to drop these packets before the decoder. Not designed: it is
not known whether the bundled ffmpeg can do it with a seek and `-copyts`. The pictures must be byte-equal.

**Step 4. Batches: an experiment first.** The pose file has a free batch dimension; the detector file has none. Measure the time of 1,
2 and 4 poses in one run, and the difference of the outputs. The user asks for exactly the same finds, and different output digits can
move a score over a limit. So step 4 goes on only with equal finds on all check matches.

**Serve step later.** Its rows have no tracker, so they are a simple customer for the same workers and model thread. Its first pass reads
only 3 keyframes for each row, on the CPU (under `MIN_GPU_KEYS`). A second reader can help there too. Doubles keep the court track in
row order. Do this after step 2, with its own check: it took 289 s in the run of Oksana.

## 4. Largest possible gain

### 4.1 Floors
No order of the work can be faster than the busiest part. For Oksana (1092 s) [C]:

| Part | Floor |
|---|---|
| Video decoder, 172,700 frames at 354 / 285 frames/s | 488 / 606 s |
| Models at profile speed / with the factor 1.28 | 605 / 774 s |

So steps 1 and 2 can never take off more than 29 to 45 %. Batches cannot go under the decoder floor.
- 354 frames/s: the NVIDIA table gives 1415 frames/s for HEVC 1080p on Ampere, divided by 4 for 4K
  ([NVDEC note](https://docs.nvidia.com/video-technologies/video-codec-sdk/13.0/nvdec-application-note/index.html)). The division by 4 is
  our assumption, and a laptop can have a lower video clock. The note also says that GeForce has one decoder and that several
  reads share it with almost no loss.
- 285 frames/s: what one reader reached. If this is already the limit of the chip, 2 readers save only the start times.
- **This is the largest unknown of the design.** Step 0 plus one read test decides it.

### 4.2 Gain by step
Calculated with the real counts of each gap and group of 3 matches (script `g5.py`). Assumptions: 0.6 s for each start, model factor
1.0 to 1.28, step 2 takes 15 % off the model time [G]. The first number is for a decoder limit of 285, the second for 354.

| Step | Search | Oksana, old commit: search 1092 s, all 1758 s | Release code: search about 420 s, all about 1080 s [C] |
|---|---|---|---|
| 0 | 0 | 0 | 0 |
| 1 | **-7 to -20 %** | -76 to -218 s; full run -4 to -12 % | -29 to -84 s; full run **-3 to -8 %** |
| 1 + 2 | **-12 to -26 %** | -131 to -284 s; full run -7 to -16 % | -50 to -109 s; full run **-5 to -10 %** |
| 3 | decoder floor -20 % | not added up: helps only where the decoder is the limit | same |
| 4 | not known | not above the decoder floor | same |

- The release code skips complete gaps, so its search is already short. In minutes, the gain there is about 0.5 to 2 min.
- Its remaining gaps are longer. Long gaps have fewer starts for each picture, so the gain can be nearer to the low end.
- The wait of the worker falls from 22 to 38 % of the search to 8 to 32 % after step 1 [C].
- **A GPU load of 95 % is not a realistic goal for 4K60 video.** The decoder and the models need nearly the same time.
- 1080p60 video needs about a quarter of the decode work. There the models are the limit, so step 2 counts more.

## 5. What must stay

### 5.1 Cancel
- Each worker checks `cancel` before each picture, as today. The wait for a job or a part also checks it.
- The first fault or stop ends all workers. Order of the end: workers, then model thread, then the nets close, then the readers.
  A net must never close during a run.
- `run()` returns only when no thread and no ffmpeg of this run is left, as today.

### 5.2 A fault of today: Stop can turn the GPU video read off
`framesAt` marks the GPU method as failed when ffmpeg ends badly (`if (!ok) HwDecode.failed(...)`). A Stop kills ffmpeg, so this looks
like a fault. The method is then off until the app starts again. `pictures` has the guard `!cancel()`, but `framesAt` has none.
- Effect: "Continue the run" in the same app session reads on the CPU. The trigger pass then took 351 s in place of 114 s in the
  10 min test [M: runs `mix2` and `gpu`].
- Also: after the kill, `framesAt` starts a CPU read, although the run stops.
- Found by reading the code, **not reproduced**. Two readers make it more likely. Fix it before step 1 or with it.

### 5.3 GPU to CPU in the middle of a run
`SafeNet` is not safe for 2 callers. `onGpu` and `net` are plain fields, and the lock covers only the GPU run:
1. Caller 1 fails, closes the GPU net, and opens the CPU net.
2. Caller 2 waited at the lock. It now runs on a closed net, gets an error, and starts the same fallback.
3. It can close the NEW CPU net while caller 1 uses it. The app can crash.

With one model thread this cannot occur. After a fallback the jobs run one after the other on the CPU with all model threads. New rule:
when a net has left the GPU, start no new gap while another gap runs. The crash marks, the stop count and `runEnded` do not change:
there is still one pair of nets for the run.

### 5.4 Continue after a stop
- `trig-<k>.bin` and `dense-<k>.bin` have their own index, so the order of writing is free. The key and `METHOD` stay, so old parts
  stay valid in steps 1 and 2.
- With 3 gaps at a time, a stop loses up to 3 unfinished gaps, not 1. The mean gap of Oksana took 7 s, so this is small.

### 5.5 Progress and the remaining time
- Step 1: no change. Step 2: count finished pictures, not finished gaps; else the bar jumps.
- The estimate (`GPU_DECODE.deepGap` 1.3) becomes too long. That is the safe side. Set it again from the new runs, one time after the
  last merged step.

### 5.6 Computers

| Computer | Rule | Reason |
|---|---|---|
| Models and read on the GPU | 2 readers, 3 gaps | The case of this design |
| No GPU | 1 reader, 1 gap, as today | The CPU is 89 to 95 % busy already [M]. More gaps only fight for the cores and use memory |
| Models on the CPU, read on the GPU | 1 and 1 | CPU 93 to 96 % busy [M] |
| Models on the GPU, read on the CPU | 1 and 1 at first; own test later | The read is clearly the limit (455 s against 164 s), and the CPU is only 42 to 45 % busy [M]. A second reader can help much |
| Mac (CoreML) | 1 and 1 at first | It reads on the CPU, so it is like the row above. Not measured. An 8 GB Mac needs the memory limit |

ONNX Runtime gives each session its own threads, and it warns about contention between sessions that run at the same time
([threads](https://onnxruntime.ai/docs/performance/tune-performance/threading.html)).

### 5.7 Memory
One picture is 1920 x 1080 x 3 = 6.2 MB. One part of 30 is 187 MB.

| | Pictures at most | Java heap |
|---|---|---|
| Today: the part in work + 1 ahead | 60 | 373 MB |
| Step 1: + 2 ahead | 90 | 560 MB (+187 MB) |
| Step 2 with no limit: 3 gaps x 2 parts | 180 | 1120 MB |
| **Step 2 with a budget of 90** | 90 | 560 MB + about 16 MB of inputs for each worker |

- The app sets no maximum heap, so Java takes 1/4 of the memory
  ([Java default](https://docs.oracle.com/en/java/javase/25/gctuning/ergonomics.html)): about 4 GB on this PC, 2 GB on an 8 GB PC.
- During the run of Oksana about 3.5 GB of PC memory was free. +187 MB is acceptable.
- A second ffmpeg also needs memory in the PC and on the GPU. Not measured. GPU memory was 1.9 of 6 GB, so there is room.
- Budget rule: a part takes its permits before its read, and the worker gives back 1 permit after each picture. Read only parts of gaps
  that have a worker, in the order of each gap. Then each waiting part can be used, and the pipeline cannot lock itself.

### 5.8 The PC stays usable
- One GPU run is 20 to 37 ms, and only one runs at a time. Windows can draw between two runs. This stays.
- But the pauses go away. The GPU works 81 to 96 % of the time [C: the same busy seconds in a 12 to 26 % shorter search], not 71 %. Other GPU apps and a video preview can become less
  smooth. The laptop gets warmer (76 to 78 C in the night runs [M]), and a lower clock can take back a part of the gain.
- The two ffmpeg processes can run with a lower CPU priority. Test it only if the user sees a problem.

## 6. Tests

### 6.1 Equal results
Saved full dumps (`ws/s5/a_speed/full_*.json`) are from the old search with 1 picture each second. They are NOT a reference for this
code. So each check needs one base run and one new run.
- Tool: `DeepSpeedCheckMain` writes each player of each picture. `a_speed/cmp.py` compares exact values, finds, drops and counts.
- Inputs that exist: `ctx_m1220.json` (Yana) and `ctx_m1116.json` (Igor). Oksana: make a context from her result file. Add one doubles
  match (`ctx_m1016.json`).
- Limit: 0 differences. One different digit stops the merge.
- Before the check, run the base twice on a small part. Without base = base, the test proves nothing.
- Step 2 must give the pictures to the callback in gap order, or `cmp.py` reports a false difference.

Unit tests with false readers and nets (no models): results do not depend on the order in which parts or gaps finish; a stop in each
state ends all threads; a fault of one worker reaches the caller; a stop and a continue give the same output; the budget cannot
block; a GPU fault in the middle uses one CPU net; 1 reader and 1 gap give the path of today.

### 6.2 Time and steadiness
Run with the heavy lock and a text that starts with "TIME". Order: base, new, new, base. Two matches, one of them not Oksana. One value
each second: GPU busy, decoder busy, GPU watts, clock, CPU, memory. "GPU busy" is the share of time with at least one GPU program
([nvidia-smi](https://docs.nvidia.com/deploy/nvidia-smi/index.html)). It does not show how full the GPU is, so also read the watts.

Limits, written before the runs:

| | Step 1 | Steps 1 + 2 |
|---|---|---|
| Results | 0 differences | 0 differences |
| Search time, each match | 7 % shorter or more | 12 % shorter or more |
| Seconds with GPU busy under 20 % | half of the base or less | 5 % of the time or less |
| GPU busy, median | 5 points higher or more | 80 % or more |
| GPU busy, 10th percentile | report only | 40 % or more |
| Memory of the app and ffmpeg, peak | +400 MB or less | +600 MB or less |

- Noise: equal old runs were about 1 % apart; two builds in two nights 2 to 5 %. A gain under 5 % counts as "not decided".
- If step 1 gives less than 7 %, do not merge it for speed. First read the wait times of step 0.
- Also one run with the CPU only (3 gaps): equal results, and not more than 3 % slower.
- PC time: about 1.5 to 2 h for each step, in the night or when the user agrees.

## 7. Risks for 2.1.0

| Risk | Step 1 | Step 2 |
|---|---|---|
| Wrong results | Very low: same runs, same order | Low: other order between gaps |
| Hang or lost stop | Low: one more reader | Medium: 3 kinds of threads |
| Crash of the driver | Low: 2 video reads at the same time are new | Low: still one GPU run at a time |
| Memory | +187 MB, plus one ffmpeg | About the same with the budget |
| Time estimate wrong | A little too long | Too long |

The user froze 2.1.0 on 2026-12-27 and moved the speed work to the next version. The gain in the release code is small (about 0.5 to
1.5 min for step 1), because the skip of complete gaps already does the larger part. So:
- **Recommendation: 2.1.0 without the pipeline.** The fix of 5.2 is worth a place in 2.1.0 after it is reproduced.
- Step 1 can go in only if all limits pass BEFORE the user starts the final test. Do not move the release for it.
- Step 2 and later: after 2.1.0.

## 8. Open questions for the user

1. May the search use the GPU nearly all the time, also when you work at the PC? The search gets shorter, but other GPU apps can
   become less smooth, and the laptop gets warmer. Proposal: yes, with no new setting.
2. Does step 1 go into 2.1.0 if it passes all limits in time, or does the freeze stay? Proposal: the freeze stays.

## 9. Not verified
- The wait for pictures was never measured directly (step 0).
- The decoder limit of this laptop (285 or 354 frames/s) and the gain of 2 reads at the same time.
- The 15 % of CPU work between GPU runs (step 2).
- The fault of 5.2 (code reading only).
- The behaviour of the WebGPU plugin version that the app ships; the source of v1.32.0 of ONNX Runtime was read.
- The time of the skip rule on Oksana (about 7 min) is a calculation of the manager.
- Mac, 8 GB PC and 1080p video: no data for the new search.

Scripts of the calculation (reading only): `gaps.py`, `g4.py`, `g5.py` in this folder. Run `g5.py` from this folder.
