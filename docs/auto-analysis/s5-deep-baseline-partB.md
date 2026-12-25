# Part B: the deep search against the baseline on the fragments

## Work seconds for each video second

| fragments | count | baseline video s | baseline read | baseline models | baseline all | app gap s | app all (with model load) |
|---|---|---|---|---|---|---|---|
| miss | 20 | 300 | 1.74 | 13.38 | 15.12 | 693 | 0.26 |
| serve | 60 | 900 | 0.45 | 2.46 | 2.91 | 1672 | 0.32 |
| empty | 30 | 450 | 0.45 | 2.22 | 2.68 | 600 | 0.23 |

## Serves found (marked points)

### miss (20)
App: found 16 of 20; lost by step: no trigger 3, filter: SECOND_SERVE 1
Baseline at each frame: found 17; no toss 1, filter: FAULT 1, toss elsewhere 1
Baseline at 30.0/s: found 17; no toss 1, filter: FAULT 1, toss elsewhere 1
Baseline at 10.0/s: found 17; no toss 1, filter: FAULT 1, toss elsewhere 1
Baseline at 4.0/s: found 16; no toss 2, filter: FAULT 1, toss elsewhere 1
Baseline at 2.0/s: found 16; no toss 4
Baseline at 1.0/s: found 0; no toss 20
Replay (copy of the tracker), a trigger in the trigger window: app 10 of 20, app6-3 12 of 20, retry0 11 of 20, track3 11 of 20
- singles near: app found 3 of 5
- singles far: app found 8 of 9

| fragment | app | each frame | 30.0/s | 10.0/s | 4.0/s | 2.0/s | 1.0/s |
|---|---|---|---|---|---|---|---|
| miss-m1015-003 | found | found | no toss | no toss | no toss | no toss | no toss |
| miss-m1016-018 | found | no toss | found | found | found | found | no toss |
| miss-m1016-044 | found | found | found | found | found | found | no toss |
| miss-m1016-046 | filter: SECOND_SERVE | found | found | found | found | found | no toss |
| miss-m1016-048 | found | found | found | found | found | found | no toss |
| miss-m1016-106 | found | found | found | found | found | found | no toss |
| miss-m1016-108 | found | found | found | found | found | found | no toss |
| miss-m1021-100 | found | found | found | found | found | found | no toss |
| miss-m1030-076 | found | found | found | found | found | found | no toss |
| miss-m1220-012 | found | found | found | found | found | no toss | no toss |
| miss-m1220-028 | no trigger | filter: FAULT | filter: FAULT | filter: FAULT | filter: FAULT | no toss | no toss |
| miss-m1220-033 | no trigger | found | found | found | found | found | no toss |
| miss-m1220-071 | found | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | found | no toss |
| miss-m1220-073 | found | found | found | found | found | found | no toss |
| miss-m1220-074 | found | found | found | found | found | found | no toss |
| miss-m1220-100 | found | found | found | found | no toss | no toss | no toss |
| miss-m1220-102 | found | found | found | found | found | found | no toss |
| miss-m1220-104 | no trigger | found | found | found | found | found | no toss |
| miss-m1220-149 | found | found | found | found | found | found | no toss |
| miss-m1220-153 | found | found | found | found | found | found | no toss |

### serve (60)
App: found 30 of 60; lost by step: no toss in the dense read 12, no trigger 10, filter: SECOND_SERVE 7, filter: FAULT 1
Baseline at each frame: found 38; toss elsewhere 21, no toss 1
Baseline at 10.0/s: found 38; toss elsewhere 21, no toss 1
Baseline at 4.0/s: found 37; toss elsewhere 20, no toss 3
Baseline at 2.0/s: found 31; toss elsewhere 17, no toss 11, filter: FAULT 1
Baseline at 1.0/s: found 2; no toss 56, toss elsewhere 2
Replay (copy of the tracker), a trigger in the trigger window: app 36 of 60, app6-3 38 of 60, retry0 37 of 60, track3 36 of 60
- singles near: app found 10 of 15
- singles far: app found 6 of 15
- doubles near: app found 6 of 15
- doubles far: app found 8 of 15

| fragment | app | each frame | 10.0/s | 4.0/s | 2.0/s | 1.0/s |
|---|---|---|---|---|---|---|
| serve-m1220-054 | filter: SECOND_SERVE | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | no toss |
| serve-m1116-035 | no trigger | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | no toss |
| serve-m1116-099 | found | found | found | found | found | no toss |
| serve-m1116-177 | found | found | found | found | no toss | no toss |
| serve-m1116-125 | found | found | found | found | found | no toss |
| serve-m1220-139 | found | found | found | found | found | no toss |
| serve-m1220-008 | found | found | found | found | found | no toss |
| serve-m1116-006 | found | found | found | found | found | no toss |
| serve-m1220-087 | found | found | found | found | found | no toss |
| serve-m1220-001 | no toss in the dense read | toss elsewhere | toss elsewhere | toss elsewhere | found | no toss |
| serve-m1116-158 | found | found | found | found | no toss | no toss |
| serve-m1220-046 | no trigger | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere |
| serve-m1220-117 | found | found | found | found | found | no toss |
| serve-m1116-003 | filter: SECOND_SERVE | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | no toss |
| serve-m1116-023 | no toss in the dense read | no toss | no toss | no toss | no toss | no toss |
| serve-m1116-114 | found | found | found | found | no toss | no toss |
| serve-m1220-124 | no trigger | found | found | found | found | no toss |
| serve-m1116-171 | found | found | found | found | no toss | no toss |
| serve-m1116-149 | no trigger | found | found | found | found | no toss |
| serve-m1116-136 | found | found | found | found | no toss | no toss |
| serve-m1220-143 | found | found | found | found | found | no toss |
| serve-m1220-075 | filter: SECOND_SERVE | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | no toss |
| serve-m1116-085 | found | found | found | found | found | no toss |
| serve-m1116-046 | no trigger | found | found | found | found | no toss |
| serve-m1220-068 | found | found | found | found | found | no toss |
| serve-m1116-192 | no toss in the dense read | found | found | no toss | no toss | no toss |
| serve-m1220-070 | filter: SECOND_SERVE | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | no toss |
| serve-m1116-103 | no trigger | found | found | found | found | no toss |
| serve-m1116-167 | no toss in the dense read | found | found | found | no toss | no toss |
| serve-m1016-031 | found | found | found | found | found | no toss |
| serve-m1016-096 | no trigger | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere |
| serve-m1016-033 | found | found | found | found | found | no toss |
| serve-m1016-193 | no toss in the dense read | found | found | no toss | no toss | no toss |
| serve-m1016-125 | no toss in the dense read | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | no toss |
| serve-m1016-063 | found | found | found | found | found | no toss |
| serve-m1016-168 | filter: SECOND_SERVE | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | no toss |
| serve-m1016-074 | no toss in the dense read | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | no toss |
| serve-m1016-165 | no toss in the dense read | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | no toss |
| serve-m1016-067 | no toss in the dense read | found | found | found | found | no toss |
| serve-m1016-021 | found | found | found | found | found | no toss |
| serve-m1016-115 | no toss in the dense read | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | no toss |
| serve-m1016-050 | filter: SECOND_SERVE | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | no toss |
| serve-m1016-117 | no trigger | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | no toss |
| serve-m1016-176 | no trigger | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | no toss |
| serve-m1016-139 | found | found | found | found | found | no toss |
| serve-m1016-197 | found | found | found | found | found | no toss |
| serve-m1016-076 | no trigger | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | no toss |
| serve-m1016-205 | found | found | found | found | found | no toss |
| serve-m1016-196 | found | found | found | found | found | no toss |
| serve-m1016-179 | no toss in the dense read | found | found | found | no toss | no toss |
| serve-m1016-026 | found | found | found | found | found | no toss |
| serve-m1016-053 | found | found | found | found | no toss | no toss |
| serve-m1016-110 | found | toss elsewhere | toss elsewhere | toss elsewhere | found | no toss |
| serve-m1016-216 | no toss in the dense read | found | found | found | found | no toss |
| serve-m1016-025 | filter: SECOND_SERVE | toss elsewhere | toss elsewhere | toss elsewhere | toss elsewhere | no toss |
| serve-m1016-119 | found | toss elsewhere | toss elsewhere | found | found | no toss |
| serve-m1016-093 | filter: FAULT | toss elsewhere | toss elsewhere | toss elsewhere | filter: FAULT | no toss |
| serve-m1016-011 | found | found | found | found | found | no toss |

## False finds in the fragments with no serve

App: 1 finds in 30 fragments: none 1
Baseline at 0.0/s: 5 finds: none 5
Baseline at 1.0/s: 1 finds: none 1
Baseline at 10.0/s: 5 finds: none 5
Baseline at 2.0/s: 1 finds: none 1
Baseline at 4.0/s: 2 finds: none 2

## Tracked players against the baseline (keyframes of the trigger pass in the fragments)

| player | s since search | pictures | missing | lost | same person as the baseline |
|---|---|---|---|---|---|
| near | 0 | 299 | 43 | 0 | 256 of 256 (100 %) |
| near | 1 | 299 | 48 | 29 | 184 of 243 (76 %) |
| near | 2 | 301 | 49 | 30 | 179 of 244 (73 %) |
| near | 3 | 291 | 48 | 37 | 168 of 228 (74 %) |
| near | 4 | 156 | 0 | 9 | 125 of 151 (83 %) |
| near | 5 | 149 | 0 | 2 | 122 of 145 (84 %) |
| near | 6 | 136 | 0 | 9 | 102 of 130 (78 %) |
| far | 0 | 299 | 63 | 0 | 236 of 236 (100 %) |
| far | 1 | 299 | 66 | 24 | 166 of 225 (74 %) |
| far | 2 | 301 | 66 | 38 | 164 of 223 (74 %) |
| far | 3 | 291 | 64 | 40 | 151 of 208 (73 %) |
| far | 4 | 156 | 0 | 4 | 124 of 150 (83 %) |
| far | 5 | 149 | 0 | 7 | 113 of 141 (80 %) |
| far | 6 | 136 | 0 | 4 | 97 of 130 (75 %) |

Confidence at the same keyframes for each second since the search: the app crop pose (the copy of the tracker,
app plan) and the baseline (the pose of the person that the baseline takes as the player; no tracking). "No value" =
no box (a separate count, not a zero).

| player | s | pictures | app no value | app P10 | app median | app P90 | baseline no value | baseline P10 | baseline median | baseline P90 |
|---|---|---|---|---|---|---|---|---|---|---|
| near | 0 | 299 | 43 | 0.83 | 0.87 | 0.90 | 43 | 0.78 | 0.84 | 0.88 |
| near | 1 | 299 | 48 | 0.23 | 0.85 | 0.89 | 51 | 0.78 | 0.83 | 0.88 |
| near | 2 | 301 | 49 | 0.19 | 0.85 | 0.89 | 49 | 0.79 | 0.83 | 0.88 |
| near | 3 | 291 | 48 | 0.14 | 0.84 | 0.89 | 41 | 0.78 | 0.83 | 0.88 |
| near | 4 | 156 | 0 | 0.65 | 0.85 | 0.88 | 5 | 0.79 | 0.83 | 0.87 |
| near | 5 | 149 | 0 | 0.68 | 0.85 | 0.89 | 4 | 0.78 | 0.83 | 0.88 |
| near | 6 | 136 | 0 | 0.48 | 0.85 | 0.89 | 6 | 0.79 | 0.83 | 0.89 |
| far | 0 | 299 | 63 | 0.84 | 0.90 | 0.91 | 63 | 0.80 | 0.87 | 0.89 |
| far | 1 | 299 | 66 | 0.25 | 0.89 | 0.91 | 69 | 0.81 | 0.87 | 0.89 |
| far | 2 | 301 | 66 | 0.09 | 0.89 | 0.91 | 71 | 0.79 | 0.87 | 0.89 |
| far | 3 | 291 | 64 | 0.08 | 0.88 | 0.91 | 65 | 0.80 | 0.87 | 0.89 |
| far | 4 | 156 | 0 | 0.77 | 0.89 | 0.91 | 6 | 0.80 | 0.87 | 0.89 |
| far | 5 | 149 | 0 | 0.71 | 0.89 | 0.92 | 8 | 0.81 | 0.87 | 0.89 |
| far | 6 | 136 | 0 | 0.74 | 0.89 | 0.92 | 6 | 0.81 | 0.87 | 0.89 |

Time with no player (pictures of about 1 s): 
- near: 304 of 1631 pictures; near the frame edge 67, elsewhere 237
- far: 376 of 1631 pictures; near the frame edge 12, elsewhere 364

## Confidence (score of the pose)

| source | player | pictures | values | no value | P10 | median | P90 |
|---|---|---|---|---|---|---|---|
| app trigger crop | near | all | 1129 | 52 | 0.43 | 0.85 | 0.89 |
| app trigger crop | near | serve window | 318 | 2 | 0.75 | 0.86 | 0.89 |
| app trigger crop | far | all | 1128 | 53 | 0.65 | 0.89 | 0.91 |
| app trigger crop | far | serve window | 318 | 2 | 0.81 | 0.89 | 0.91 |
| app dense crop | near | all | 1326 | 0 | 0.82 | 0.86 | 0.89 |
| app dense crop | near | serve window | 422 | 0 | 0.82 | 0.85 | 0.89 |
| app dense crop | far | all | 1326 | 0 | 0.82 | 0.89 | 0.91 |
| app dense crop | far | serve window | 422 | 0 | 0.81 | 0.89 | 0.91 |
| baseline | near | all | 26847 | 946 | 0.79 | 0.83 | 0.87 |
| baseline | near | serve window | 7363 | 36 | 0.79 | 0.82 | 0.87 |
| baseline | far | all | 26833 | 960 | 0.80 | 0.87 | 0.89 |
| baseline | far | serve window | 7363 | 36 | 0.80 | 0.86 | 0.89 |


# Part B addition: the wrist and the pose crop in the serve time; count 2; the cost

Toss time: the baseline toss (right end, in the point by count 2) for 77 of 80 serves; else the point start - 1.8 s.
Close look: the dense pictures in toss - 1 s .. toss + 0.8 s; quick look: the keyframes in toss - 2 s .. toss + 1 s. Crop = the app box (grown 30 %) with padding 1.25 and the shape 3:4, clamped to the picture. Reference: the raised (higher) wrist of the baseline server with a score over 0.3. Heights: the baseline box height.
End of the server: from the baseline toss for 6 doubles missed points (the truth has no end there).

## Close look (4 pictures each second, boxes between the anchors)

| group | serves | pictures with the wrist | serves: wrist outside | pictures: wrist outside | sides (top/left/right/bottom) | how far: median | serves: elbow/shoulder/head outside | serves: wrist inside, low score | serves: wrist inside, wrong place | wrong player pictures | reserve P10 | reserve median |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| miss doubles far | 6 | 40 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 0/0/0 | 0 (0 %) | 0 (0 %) | 0 | 0.28 | 0.47 |
| miss singles far | 9 | 42 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 0/0/0 | 1 (11 %) | 0 (0 %) | 0 | 0.23 | 0.40 |
| miss singles near | 5 | 19 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 0/0/0 | 0 (0 %) | 0 (0 %) | 0 | 0.21 | 0.35 |
| serve doubles far | 15 | 68 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 0/0/0 | 0 (0 %) | 4 (27 %) | 0 | 0.21 | 0.43 |
| serve doubles near | 15 | 55 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 1/0/0 | 0 (0 %) | 0 (0 %) | 0 | 0.07 | 0.36 |
| serve singles far | 15 | 41 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 0/0/0 | 0 (0 %) | 0 (0 %) | 0 | 0.33 | 0.43 |
| serve singles near | 15 | 61 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 0/0/0 | 0 (0 %) | 0 (0 %) | 0 | 0.22 | 0.39 |
| all | 80 | 326 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 1/0/0 | 1 (1 %) | 4 (5 %) | 0 | 0.21 | 0.40 |
| all far | 45 | 191 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 0/0/0 | 1 (2 %) | 4 (9 %) | 0 | 0.24 | 0.43 |
| all near | 35 | 135 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 1/0/0 | 0 (0 %) | 0 (0 %) | 0 | 0.16 | 0.37 |

## Quick look (1 picture each second, boxes moved by the keypoints)

| group | serves | pictures with the wrist | serves: wrist outside | pictures: wrist outside | sides (top/left/right/bottom) | how far: median | serves: elbow/shoulder/head outside | serves: wrist inside, low score | serves: wrist inside, wrong place | wrong player pictures | reserve P10 | reserve median |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| miss doubles far | 6 | 18 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 0/0/0 | 0 (0 %) | 0 (0 %) | 0 | 0.15 | 0.45 |
| miss singles far | 9 | 22 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 0/0/0 | 0 (0 %) | 1 (11 %) | 5 | 0.22 | 0.45 |
| miss singles near | 5 | 11 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 0/0/0 | 0 (0 %) | 0 (0 %) | 4 | 0.17 | 0.43 |
| serve doubles far | 15 | 28 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 0/0/0 | 0 (0 %) | 0 (0 %) | 7 | 0.17 | 0.45 |
| serve doubles near | 15 | 30 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 1/0/0 | 0 (0 %) | 2 (13 %) | 13 | 0.08 | 0.34 |
| serve singles far | 15 | 42 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 0/0/0 | 0 (0 %) | 0 (0 %) | 3 | 0.24 | 0.45 |
| serve singles near | 15 | 40 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 0/0/0 | 0 (0 %) | 1 (7 %) | 4 | 0.16 | 0.42 |
| all | 80 | 191 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 1/0/0 | 0 (0 %) | 4 (5 %) | 36 | 0.17 | 0.43 |
| all far | 45 | 110 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 0/0/0 | 0 (0 %) | 1 (2 %) | 15 | 0.22 | 0.45 |
| all near | 35 | 81 | 0 (0 %) | 0 (0 %) | 0/0/0/0 | - | 1/0/0 | 0 (0 %) | 3 (9 %) | 21 | 0.13 | 0.37 |

## Serves found, count 1 (the plan rule) and count 2 (after the point before)

| fragments | serves | baseline count 1 | baseline count 2 | app count 1 | app count 2 |
|---|---|---|---|---|---|
| miss singles near | 5 | 4 | 4 | 3 | 3 |
| miss singles far | 9 | 8 | 8 | 8 | 8 |
| miss doubles far | 6 | 5 | 5 | 5 | 6 |
| **miss all** | 20 | 17 (85 %) | 17 (85 %) | 16 (80 %) | 17 (85 %) |
| serve singles near | 15 | 10 | 15 | 10 | 15 |
| serve singles far | 15 | 12 | 14 | 6 | 8 |
| serve doubles near | 15 | 9 | 15 | 6 | 10 |
| serve doubles far | 15 | 7 | 14 | 8 | 14 |
| **serve all** | 60 | 38 (63 %) | 58 (97 %) | 30 (50 %) | 47 (78 %) |

## The cost: the serves that the baseline finds (count 2) and the app does not: the first step that fails

| fragment | end | format | step | trigger pictures (base/app/same) | close pictures with the wrist: outside / not seen |
|---|---|---|---|---|---|
| miss-m1220-033 | near | singles | no trigger with the wrist seen | 3/3/3 | 0 / 0 of 0 |
| miss-m1220-104 | far | singles | no trigger with the wrist seen | 3/3/3 | 0 / 0 of 0 |
| serve-m1220-124 | far | singles | toss rule | 3/3/2 | 0 / 0 of 1 |
| serve-m1116-149 | far | singles | no trigger with the wrist seen | 3/3/3 | 0 / 0 of 0 |
| serve-m1116-046 | far | singles | no trigger with the wrist seen | 3/3/2 | 0 / 0 of 0 |
| serve-m1116-192 | far | singles | toss rule | 3/3/3 | 0 / 0 of 2 |
| serve-m1116-103 | far | singles | no trigger with the wrist seen | 3/3/3 | 0 / 0 of 0 |
| serve-m1116-167 | far | singles | toss rule | 3/3/3 | 0 / 0 of 2 |
| serve-m1016-096 | near | doubles | no dense pictures at the toss | 2/2/0 | 0 / 0 of 0 |
| serve-m1016-193 | near | doubles | toss rule | 3/3/2 | 0 / 0 of 7 |
| serve-m1016-067 | near | doubles | toss rule | 3/3/3 | 0 / 0 of 7 |
| serve-m1016-076 | near | doubles | wrong player | 3/3/0 | 0 / 0 of 0 |
| serve-m1016-179 | near | doubles | toss rule | 3/3/3 | 0 / 0 of 2 |

Steps: toss rule 6, no trigger with the wrist seen 5, no dense pictures at the toss 1, wrong player 1

The app finds and the baseline does not (count 2): 2: miss-m1016-018, miss-m1220-071


## Why the app loses the serves of the cost table (wrist up, the trigger 0.3, the toss ON 0.7)

| fragment | end | step | app keyframes: max up | baseline keyframes: max up | baseline all pictures: max up | app dense: pictures >= 0.7 | baseline same pictures: >= 0.7 | app dense max | baseline same max |
|---|---|---|---|---|---|---|---|---|---|
| miss-m1220-033 | near | no trigger with the wrist seen | 0.28 | 0.39 | 1.04 | 0 of 0 | 0 | - | - |
| miss-m1220-104 | far | no trigger with the wrist seen | 0.25 | 0.15 | 1.12 | 0 of 0 | 0 | - | - |
| serve-m1220-124 | far | toss rule | 0.58 | 0.58 | 0.87 | 1 of 5 | 0 | 0.86 | 0.58 |
| serve-m1116-149 | far | no trigger with the wrist seen | 0.28 | 0.26 | 0.97 | 0 of 0 | 0 | - | - |
| serve-m1116-046 | far | no trigger with the wrist seen | 0.17 | 0.32 | 0.98 | 0 of 0 | 0 | - | - |
| serve-m1116-192 | far | toss rule | 0.50 | 0.44 | 0.74 | 0 of 10 | 0 | 0.62 | 0.44 |
| serve-m1116-103 | far | no trigger with the wrist seen | 0.21 | 0.20 | 0.97 | 0 of 0 | 0 | - | - |
| serve-m1116-167 | far | toss rule | 0.39 | 0.41 | 0.81 | 1 of 9 | 0 | 0.82 | 0.41 |
| serve-m1016-096 | near | no dense pictures at the toss | 0.81 | 0.90 | 0.96 | 0 of 0 | 0 | - | - |
| serve-m1016-193 | near | toss rule | 0.68 | 0.63 | 0.73 | 0 of 8 | 0 | 0.65 | 0.63 |
| serve-m1016-067 | near | toss rule | 0.72 | 0.67 | 0.89 | 2 of 8 | 1 | 0.78 | 0.78 |
| serve-m1016-076 | near | wrong player | -0.60 | 0.30 | 1.12 | 0 of 0 | 0 | - | - |
| serve-m1016-179 | near | toss rule | 1.08 | 0.93 | 1.07 | 1 of 10 | 1 | 1.08 | 0.93 |
