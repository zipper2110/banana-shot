# A168 video check: JSON contract, version 1 (S5, 2026-12-11; view rule corrected the same day)

S2's wizard step (A169) reads this. The contract goes into docs/auto-analysis/video-check.md with the S5 head.

## Command

    python tools/auto-analysis/video_check.py --video <file> --level basic|medium|advanced [--mode rough|precise] --out <file.json>

- The check reads only the video. It writes only the --out file (no work folder, no cache).
- Time: about 1 min on a 1-hour video on the lab PC. It reads samples only.
- Progress: stdout lines `@check {"step": "<check id>", "done": k, "of": n}`. At the end: `@check-end {"out": "<file>"}`.
- Exit code 0 when the JSON is written, also for a poor score. Exit code 2 when the video cannot be read; then the JSON has "error" and no checks.
- --mode is only for Basic (the default is rough, as DetectSettings.effectiveMode).

## Output

```json
{
  "kind": "bananashot-video-check",
  "version": 1,
  "video": "D:/x.mp4",
  "duration": 3612.4,
  "level": "medium",
  "mode": "precise",
  "score": "good",
  "scores": {"basic-rough": "good", "basic-precise": "good", "medium": "good", "advanced": "good"},
  "checks": [
    {"id": "fps", "status": "ok", "value": 59.94, "unit": "fps", "tipId": null,
     "levels": ["basic-precise", "medium", "advanced"]}
  ],
  "seconds": 48.2,
  "error": null
}
```

- "score": the score of the chosen level and mode, and the same as scores[<key>]. The key is "basic-rough", "basic-precise", "medium" or "advanced".
- "scores": the score of every level. The wizard can say "this video suits Basic only" (B-83).
- Score rule for a level: "poor" when one of its checks is "bad"; "so-so" when one is "warn"; else "good". An "unsure" check does not change the score. The wizard shows it as "not checked".
- "checks": each check that ran, in a fixed order.
  - id: a fixed name (see the table).
  - status: "ok", "warn", "bad" or "unsure". Unsure = no lab evidence for this value, or the check could not run (for example no GPU for the ball check).
  - value: a number, or a string for "hdr" and "view". It is null when the check could not measure.
  - unit: "fps", "px", "deg", "m", "%", "/min", "" (no unit).
  - tipId: the tip for the next video, or null. A tip is set for each warn and bad status, and it can also be set for unsure.
  - levels: the levels for which this check counts in the score.
- A status can depend on the level ("fps": 30 fps is "warn" for Medium and Advanced and "unsure" for Basic Precise; "court": not found is "bad" for Medium and Advanced and "unsure" for Basic Precise). Then the check has "statusByLevel": {"<level key>": "<status>"}; "status" is the status for Medium.
- The view (the user, 2026-12-11, gap-program "Camera behind the baseline"): the app asks for a camera behind the baseline. A view that is not behind the baseline is "bad" for every level, Basic too. The app does not say that other angles work.

## Checks (thresholds come from lab evidence only; the journal row cites each one)

| id | value, unit | levels | meaning |
|---|---|---|---|
| fps | frames per second, fps | basic-precise, medium, advanced | the frame rate |
| resolution | picture height, px | basic-precise, medium, advanced | the picture size |
| hdr | transfer name ("sdr", "hlg", "pq"), no unit | all | the HDR kind |
| audio | number of channels, no unit | all | the video has sound |
| hits | hits heard in play samples, /min | all | the hit sounds are heard |
| court | samples with a court found, % | basic-precise, medium, advanced | the court lines are found |
| court-size | far baseline length at 1920 px width, px | basic-precise, medium, advanced | the size of the court in the picture |
| view | "behind" or "side"; extra fields "angle" (deg, the camera direction to the court long axis) and "cameraX" (m, to the side of the middle line) | all | the camera is behind a baseline |
| camera-height | camera height over the court, m | medium, advanced | the camera is high enough |
| tilt | tilt of the far baseline, deg | basic-precise, medium, advanced | the picture is level |
| ball | play sample frames with a ball found, % | basic-precise, medium, advanced | the ball is seen |
| players | samples with the near and the far player, % | medium, advanced | both players are seen |

## Tip ids (S2 writes the texts in the catalogs)

| tipId | meaning for the next video |
|---|---|
| fps-low | film at 60 fps (30 fps gives fewer winner decisions) |
| resolution-low | film at 1080p or more |
| hdr-unknown | this HDR kind is not tested; film in SDR or HLG |
| no-audio | the video has no sound; turn on the sound recording |
| hits-quiet | the hits are not heard well; put the phone nearer, or away from wind and noise |
| court-not-found | the court lines are not seen; show the full court |
| court-small | the court is small in the picture; put the camera nearer |
| court-large | the court is larger than the picture; put the camera farther back |
| view-side | put the camera behind the baseline, in the middle, as high as possible |
| camera-low | put the camera higher |
| tilt | make the camera level |
| ball-not-seen | the ball is hard to see; more light, a sharp picture, a plain background |
| players-not-seen | both players must be in the picture |

## Thresholds (journal E390; the code: video_check.EVIDENCE)

The lab set: the 8 lab matches (m1001, m1015, m1016, m1020, m1021, m1030, m1113, m1116) and the iPhone, all good in
the detection. A value outside the lab range with no evidence of harm is "unsure".

| check | ok | warn | bad | evidence |
|---|---|---|---|---|
| fps | 50 or more | 25 to 50 | - | lab 60, iPhone 59.94; 30 fps (m0913, E28f): fewer winner decisions |
| resolution | 1080 px or more | - | - | lab 2160, iPhone 1080 |
| hdr | SDR, HLG | - | - | lab SDR, iPhone HLG; PQ is not tested |
| audio | 2 channels | - | no sound | the rally models read the audio and mel features at each level |
| hits | 26 /min or more | - | - | lab 26 (m1001) to 88, iPhone 92 |
| court | found | - | not found (Medium, Advanced) | court_auto.detect: the median picture, then 2 single pictures; the lab needs at most 3 tries (m1116: 3); the beach video m1017: the start search of the app finds no court in 14 tries, and detect.py then gives only the rally boundaries |
| court-size | 550 to 670 px | - | - | lab 551 (m1020) to 668 (m1001), iPhone 634 (E353) |
| view | 5 deg or less | - | camera outside the doubles side lines (abs(x) over 5.49 m) | lab 0.2 to 4.9 deg, iPhone 1.0; B-83 side corner 21.4 deg, x -7.76 m |
| camera-height | 3.1 m or more | 1.9 to 3.1 m | - | lab 3.11 to 3.72 m, iPhone 3.32; m0913 1.97 m: the largest court error (E353) |
| tilt | 5 deg or less | 5 to 8.5 deg | 8.5 deg or more | lab up to 4.6 deg; the court search fails at 8.5 to 10.6 deg (E353) |
| ball | 10 % or more | - | - | lab 23.8 to 67.8 %, iPhone 11.7 % (one 4 s sample) |
| players | 77 % or more | - | - | lab 77.8 to 100 %, iPhone 88.9 % (9 pictures) |

## Time and memory (lab PC, RTX 3060, one check alone)

- 27 to 53 s on a 1-hour video when the court is found at the first try; 102 s with 3 court tries (m1116).
- The court search is most of the time: about 20 to 30 s for each try (court_auto.detect from zero on the CPU).
- Peak commit memory of the check process: about 3.2 GB.
- No NVIDIA GPU: the pictures and the ball use the CPU path (cuda_scale); the time is not measured yet.
