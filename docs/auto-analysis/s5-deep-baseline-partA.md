# Part A: the tracker of the deep search on all app gaps

- a picture = a keyframe of the trigger pass; its second = the seconds since the last search, rounded (second 0 = the
  picture of the search, the reference). These videos have keyframes 0.9998 s apart, so a planned range has the
  pictures of seconds 0 to 6 and the next search at 7 s (= second 0 of the next range); an early range has 0 to 3.
- the confidence of a player = the score of its crop pose (RoughPose.Person.score);
- a range = from one search to the next search in the same gap. It STARTS with a planned search (the gap start or the
  6 s search) or with an early search (after a missing or lost player). It ENDS with the planned search, an early
  search, or the gap end.
- main table: when an early search stops the following, the remaining seconds of the range up to second 6 count as
  confidence 0 for the player that was lost (named in the reason of that search); the other player is left out for
  those seconds; a range that the gap end stops is left out after its last picture; a player that the starting search
  did not find is out of the table for that range (counted apart). The low picture keeps its real value.
- second table: only the full ranges (ended by the planned search), no zeros.
## m1220

Pictures: 3530; searches: 752.

### Confidence for each second since the search (main table: the zeros of the rule)

| s | near pictures | near zeros | near P10 | near median | near P90 | far pictures | far zeros | far P10 | far median | far P90 |
|---|---|---|---|---|---|---|---|---|---|---|
| 0 | 602 | 0 % | 0.83 | 0.87 | 0.90 | 521 | 0 % | 0.81 | 0.88 | 0.90 |
| 1 | 568 | 0 % | 0.51 | 0.85 | 0.89 | 487 | 0 % | 0.16 | 0.87 | 0.90 |
| 2 | 544 | 0 % | 0.28 | 0.85 | 0.89 | 463 | 0 % | 0.11 | 0.86 | 0.90 |
| 3 | 519 | 0 % | 0.18 | 0.85 | 0.89 | 439 | 0 % | 0.11 | 0.86 | 0.90 |
| 4 | 333 | 19 % | 0.00 | 0.84 | 0.88 | 367 | 27 % | 0.00 | 0.86 | 0.90 |
| 5 | 302 | 24 % | 0.00 | 0.83 | 0.88 | 339 | 32 % | 0.00 | 0.83 | 0.91 |
| 6 | 277 | 27 % | 0.00 | 0.83 | 0.88 | 322 | 37 % | 0.00 | 0.83 | 0.90 |

Ranges: 752. Left out because the starting search did not find the player: near 150, far 231 ranges.
With more than 10 % zeros in a second, its P10 is 0 and says nothing more.

### Only the full ranges (ended by the planned search), no zeros

| s | near pictures | near zeros | near P10 | near median | near P90 | far pictures | far zeros | far P10 | far median | far P90 |
|---|---|---|---|---|---|---|---|---|---|---|
| 0 | 189 | 0 % | 0.84 | 0.87 | 0.90 | 189 | 0 % | 0.82 | 0.88 | 0.90 |
| 1 | 189 | 0 % | 0.71 | 0.86 | 0.89 | 189 | 0 % | 0.72 | 0.88 | 0.90 |
| 2 | 189 | 0 % | 0.75 | 0.86 | 0.89 | 189 | 0 % | 0.76 | 0.88 | 0.90 |
| 3 | 189 | 0 % | 0.80 | 0.86 | 0.89 | 189 | 0 % | 0.78 | 0.88 | 0.91 |
| 4 | 189 | 0 % | 0.77 | 0.86 | 0.89 | 189 | 0 % | 0.78 | 0.88 | 0.91 |
| 5 | 189 | 0 % | 0.69 | 0.86 | 0.89 | 189 | 0 % | 0.76 | 0.88 | 0.91 |
| 6 | 188 | 0 % | 0.62 | 0.85 | 0.89 | 188 | 0 % | 0.77 | 0.88 | 0.91 |

Ranges: 189. Left out because the starting search did not find the player: near 0, far 0 ranges.


### Ranges cut short by an early search

Ranges: 752 = ended by the planned search 189, by an early search 404, by the gap end 159 (not counted).
Share of the planned ranges that an early search cuts short: 404 of 593 = 68.1 %.

| reason of the early search | 3 s | 4 s | 5 s | 6 s | 7 s | other | all |
|---|---|---|---|---|---|---|---|
| near:missing+far:missing | 2 | 147 | 0 | 0 | 0 | 0 | 149 |
| far:lost | 1 | 82 | 12 | 10 | 0 | 0 | 105 |
| far:missing | 0 | 75 | 0 | 0 | 0 | 0 | 75 |
| near:lost | 1 | 43 | 9 | 2 | 0 | 0 | 55 |
| near:lost+far:lost | 0 | 15 | 0 | 0 | 0 | 0 | 15 |
| far:missing+near:lost | 0 | 5 | 0 | 0 | 0 | 0 | 5 |

Length of the ranges that the planned search ends: 6 s 1, 7 s 188

| range ends with | ranges | 1 or more values under 0.3: near | far | either |
|---|---|---|---|---|
| the planned search | 189 | 8 (4 %) | 5 (3 %) | 13 (7 %) |
| an early search | 404 | 77 (19 %) | 124 (31 %) | 180 (45 %) |
| the gap end | 159 | 3 (2 %) | 8 (5 %) | 11 (7 %) |

- near: 182 values under 0.3; 7 (4 %) come back to 0.3 or more before the next search. Pictures with no value (no box): 598 of 3530 (17 %).
- far: 303 values under 0.3; 13 (4 %) come back to 0.3 or more before the next search. Pictures with no value (no box): 921 of 3530 (26 %).

### Ranges by the search that starts them

| start | player | ranges | the search did not find the player | 1 or more values under 0.3 (of the found) |
|---|---|---|---|---|
| planned | near | 348 | 37 (11 %) | 44 (14 %) |
| planned | far | 348 | 43 (12 %) | 67 (22 %) |
| early | near | 404 | 113 (28 %) | 44 (15 %) |
| early | far | 404 | 188 (47 %) | 70 (32 %) |

### Confidence for each second, ranges that start with a planned search (zeros of the rule)

| s | near pictures | near zeros | near P10 | near median | near P90 | far pictures | far zeros | far P10 | far median | far P90 |
|---|---|---|---|---|---|---|---|---|---|---|
| 0 | 311 | 0 % | 0.83 | 0.87 | 0.90 | 305 | 0 % | 0.82 | 0.88 | 0.90 |
| 1 | 289 | 0 % | 0.52 | 0.85 | 0.89 | 283 | 0 % | 0.26 | 0.87 | 0.90 |
| 2 | 274 | 0 % | 0.26 | 0.85 | 0.89 | 268 | 0 % | 0.16 | 0.87 | 0.90 |
| 3 | 256 | 0 % | 0.17 | 0.85 | 0.88 | 250 | 0 % | 0.14 | 0.87 | 0.90 |
| 4 | 202 | 16 % | 0.00 | 0.84 | 0.88 | 214 | 21 % | 0.00 | 0.86 | 0.90 |
| 5 | 181 | 22 % | 0.00 | 0.84 | 0.88 | 194 | 27 % | 0.00 | 0.84 | 0.91 |
| 6 | 166 | 23 % | 0.00 | 0.84 | 0.89 | 184 | 31 % | 0.00 | 0.84 | 0.90 |

Ranges: 348. Left out because the starting search did not find the player: near 37, far 43 ranges.
With more than 10 % zeros in a second, its P10 is 0 and says nothing more.

### Confidence for each second, ranges that start with an early search (zeros of the rule)

| s | near pictures | near zeros | near P10 | near median | near P90 | far pictures | far zeros | far P10 | far median | far P90 |
|---|---|---|---|---|---|---|---|---|---|---|
| 0 | 291 | 0 % | 0.83 | 0.87 | 0.90 | 216 | 0 % | 0.81 | 0.87 | 0.90 |
| 1 | 279 | 0 % | 0.46 | 0.86 | 0.90 | 204 | 0 % | 0.11 | 0.85 | 0.90 |
| 2 | 270 | 0 % | 0.37 | 0.86 | 0.89 | 195 | 0 % | 0.09 | 0.85 | 0.90 |
| 3 | 263 | 0 % | 0.21 | 0.85 | 0.89 | 189 | 1 % | 0.09 | 0.86 | 0.90 |
| 4 | 131 | 24 % | 0.00 | 0.83 | 0.88 | 153 | 35 % | 0.00 | 0.85 | 0.90 |
| 5 | 121 | 28 % | 0.00 | 0.82 | 0.88 | 145 | 40 % | 0.00 | 0.79 | 0.90 |
| 6 | 111 | 32 % | 0.00 | 0.82 | 0.88 | 138 | 46 % | 0.00 | 0.79 | 0.91 |

Ranges: 404. Left out because the starting search did not find the player: near 113, far 188 ranges.
With more than 10 % zeros in a second, its P10 is 0 and says nothing more.

### Does the early search get the player back?

For each early search and each player named in its reason: the player found again by the search (yes / no); back = found
and a crop score of 0.3 or more at the search picture. Before = the score in the last picture before the search ("none":
no box); after = the score at the search picture.

| reason of the player | player | early searches | found again | back | before: median | after: median (of the found) |
|---|---|---|---|---|---|---|
| missing | near | 149 | 59 | 59 | - | 0.87 |
| missing | far | 229 | 72 | 72 | - | 0.87 |
| lost | near | 75 | 66 | 66 | 0.12 | 0.86 |
| lost | far | 120 | 97 | 97 | 0.12 | 0.86 |

Early searches in a row for the same player until it is back (a run that ends with no return: at the gap end or
after a planned search):

- near: back after 1 search: 94, 2 searches: 10, 3 searches: 12, 4 searches: 2, 5 searches: 4, 6 searches: 1, 8 searches: 1, 28 searches: 1; not back: after 4: 1
- far: back after 1 search: 118, 2 searches: 21, 3 searches: 9, 4 searches: 5, 5 searches: 8, 6 searches: 2, 7 searches: 1, 8 searches: 1, 9 searches: 1, 11 searches: 1, 16 searches: 1, 32 searches: 1; not back: after 3: 1, after 4: 1

## m1116

Pictures: 5029; searches: 1019.

### Confidence for each second since the search (main table: the zeros of the rule)

| s | near pictures | near zeros | near P10 | near median | near P90 | far pictures | far zeros | far P10 | far median | far P90 |
|---|---|---|---|---|---|---|---|---|---|---|
| 0 | 849 | 0 % | 0.83 | 0.87 | 0.91 | 666 | 0 % | 0.83 | 0.89 | 0.92 |
| 1 | 812 | 0 % | 0.62 | 0.86 | 0.90 | 629 | 0 % | 0.51 | 0.88 | 0.91 |
| 2 | 787 | 0 % | 0.61 | 0.86 | 0.90 | 605 | 0 % | 0.36 | 0.88 | 0.91 |
| 3 | 756 | 0 % | 0.57 | 0.86 | 0.90 | 574 | 0 % | 0.16 | 0.87 | 0.91 |
| 4 | 483 | 12 % | 0.00 | 0.86 | 0.90 | 494 | 14 % | 0.00 | 0.87 | 0.91 |
| 5 | 451 | 15 % | 0.00 | 0.85 | 0.89 | 456 | 16 % | 0.00 | 0.87 | 0.91 |
| 6 | 410 | 18 % | 0.00 | 0.85 | 0.89 | 415 | 19 % | 0.00 | 0.87 | 0.91 |

Ranges: 1019. Left out because the starting search did not find the player: near 170, far 353 ranges.
With more than 10 % zeros in a second, its P10 is 0 and says nothing more.

### Only the full ranges (ended by the planned search), no zeros

| s | near pictures | near zeros | near P10 | near median | near P90 | far pictures | far zeros | far P10 | far median | far P90 |
|---|---|---|---|---|---|---|---|---|---|---|
| 0 | 316 | 0 % | 0.84 | 0.88 | 0.92 | 316 | 0 % | 0.84 | 0.89 | 0.92 |
| 1 | 316 | 0 % | 0.77 | 0.87 | 0.91 | 316 | 0 % | 0.69 | 0.88 | 0.91 |
| 2 | 316 | 0 % | 0.80 | 0.87 | 0.91 | 316 | 0 % | 0.75 | 0.88 | 0.91 |
| 3 | 316 | 0 % | 0.79 | 0.87 | 0.90 | 316 | 0 % | 0.80 | 0.87 | 0.91 |
| 4 | 316 | 0 % | 0.78 | 0.86 | 0.90 | 316 | 0 % | 0.81 | 0.88 | 0.91 |
| 5 | 316 | 0 % | 0.75 | 0.86 | 0.90 | 316 | 0 % | 0.80 | 0.89 | 0.91 |
| 6 | 316 | 0 % | 0.70 | 0.86 | 0.90 | 316 | 0 % | 0.81 | 0.89 | 0.92 |

Ranges: 316. Left out because the starting search did not find the player: near 0, far 0 ranges.


### Ranges cut short by an early search

Ranges: 1019 = ended by the planned search 316, by an early search 501, by the gap end 202 (not counted).
Share of the planned ranges that an early search cuts short: 501 of 817 = 61.3 %.

| reason of the early search | 3 s | 4 s | 5 s | 6 s | 7 s | other | all |
|---|---|---|---|---|---|---|---|
| far:missing | 0 | 180 | 0 | 0 | 0 | 0 | 180 |
| near:missing+far:missing | 1 | 168 | 0 | 0 | 0 | 0 | 169 |
| far:lost | 0 | 64 | 4 | 9 | 0 | 0 | 77 |
| near:lost | 0 | 51 | 10 | 9 | 0 | 0 | 70 |
| near:lost+far:lost | 0 | 3 | 0 | 0 | 0 | 0 | 3 |
| far:missing+near:lost | 0 | 2 | 0 | 0 | 0 | 0 | 2 |

Length of the ranges that the planned search ends: 7 s 316

| range ends with | ranges | 1 or more values under 0.3: near | far | either |
|---|---|---|---|---|
| the planned search | 316 | 11 (3 %) | 10 (3 %) | 21 (7 %) |
| an early search | 501 | 77 (15 %) | 80 (16 %) | 153 (31 %) |
| the gap end | 202 | 1 (0 %) | 0 (0 %) | 1 (0 %) |

- near: 173 values under 0.3; 8 (5 %) come back to 0.3 or more before the next search. Pictures with no value (no box): 678 of 5029 (13 %).
- far: 184 values under 0.3; 13 (7 %) come back to 0.3 or more before the next search. Pictures with no value (no box): 1408 of 5029 (28 %).

### Ranges by the search that starts them

| start | player | ranges | the search did not find the player | 1 or more values under 0.3 (of the found) |
|---|---|---|---|---|
| planned | near | 518 | 62 (12 %) | 55 (12 %) |
| planned | far | 518 | 72 (14 %) | 58 (13 %) |
| early | near | 501 | 108 (22 %) | 34 (9 %) |
| early | far | 501 | 281 (56 %) | 32 (15 %) |

### Confidence for each second, ranges that start with a planned search (zeros of the rule)

| s | near pictures | near zeros | near P10 | near median | near P90 | far pictures | far zeros | far P10 | far median | far P90 |
|---|---|---|---|---|---|---|---|---|---|---|
| 0 | 456 | 0 % | 0.83 | 0.88 | 0.91 | 446 | 0 % | 0.83 | 0.89 | 0.91 |
| 1 | 424 | 0 % | 0.62 | 0.86 | 0.90 | 414 | 0 % | 0.58 | 0.88 | 0.91 |
| 2 | 406 | 0 % | 0.52 | 0.86 | 0.90 | 396 | 0 % | 0.49 | 0.88 | 0.91 |
| 3 | 381 | 0 % | 0.48 | 0.87 | 0.90 | 371 | 0 % | 0.26 | 0.87 | 0.91 |
| 4 | 312 | 10 % | 0.01 | 0.86 | 0.90 | 319 | 12 % | 0.00 | 0.88 | 0.91 |
| 5 | 288 | 14 % | 0.00 | 0.85 | 0.89 | 291 | 15 % | 0.00 | 0.88 | 0.91 |
| 6 | 261 | 18 % | 0.00 | 0.85 | 0.90 | 263 | 19 % | 0.00 | 0.87 | 0.91 |

Ranges: 518. Left out because the starting search did not find the player: near 62, far 72 ranges.
With more than 10 % zeros in a second, its P10 is 0 and says nothing more.

### Confidence for each second, ranges that start with an early search (zeros of the rule)

| s | near pictures | near zeros | near P10 | near median | near P90 | far pictures | far zeros | far P10 | far median | far P90 |
|---|---|---|---|---|---|---|---|---|---|---|
| 0 | 393 | 0 % | 0.82 | 0.87 | 0.92 | 220 | 0 % | 0.83 | 0.88 | 0.92 |
| 1 | 388 | 0 % | 0.59 | 0.86 | 0.91 | 215 | 0 % | 0.29 | 0.87 | 0.91 |
| 2 | 381 | 0 % | 0.62 | 0.86 | 0.91 | 209 | 0 % | 0.18 | 0.87 | 0.91 |
| 3 | 375 | 0 % | 0.58 | 0.86 | 0.90 | 203 | 0 % | 0.10 | 0.87 | 0.91 |
| 4 | 171 | 14 % | 0.00 | 0.85 | 0.90 | 175 | 16 % | 0.00 | 0.87 | 0.91 |
| 5 | 163 | 16 % | 0.00 | 0.84 | 0.89 | 165 | 17 % | 0.00 | 0.87 | 0.91 |
| 6 | 149 | 19 % | 0.00 | 0.83 | 0.88 | 152 | 20 % | 0.00 | 0.88 | 0.92 |

Ranges: 501. Left out because the starting search did not find the player: near 108, far 281 ranges.
With more than 10 % zeros in a second, its P10 is 0 and says nothing more.

### Does the early search get the player back?

For each early search and each player named in its reason: the player found again by the search (yes / no); back = found
and a crop score of 0.3 or more at the search picture. Before = the score in the last picture before the search ("none":
no box); after = the score at the search picture.

| reason of the player | player | early searches | found again | back | before: median | after: median (of the found) |
|---|---|---|---|---|---|---|
| missing | near | 169 | 97 | 97 | - | 0.88 |
| missing | far | 351 | 103 | 103 | - | 0.88 |
| lost | near | 75 | 55 | 55 | 0.12 | 0.87 |
| lost | far | 80 | 66 | 66 | 0.08 | 0.88 |

Early searches in a row for the same player until it is back (a run that ends with no return: at the gap end or
after a planned search):

- near: back after 1 search: 99, 2 searches: 37, 3 searches: 11, 4 searches: 2, 5 searches: 1, 11 searches: 1, 13 searches: 1; not back: after 1: 1
- far: back after 1 search: 119, 2 searches: 21, 3 searches: 11, 4 searches: 3, 5 searches: 1, 6 searches: 1, 9 searches: 1, 10 searches: 1, 11 searches: 1, 12 searches: 1, 13 searches: 2, 14 searches: 4, 19 searches: 1, 21 searches: 1, 23 searches: 1; not back: after 12: 1, after 15: 1

## both matches

Pictures: 8559; searches: 1771.

### Confidence for each second since the search (main table: the zeros of the rule)

| s | near pictures | near zeros | near P10 | near median | near P90 | far pictures | far zeros | far P10 | far median | far P90 |
|---|---|---|---|---|---|---|---|---|---|---|
| 0 | 1451 | 0 % | 0.83 | 0.87 | 0.91 | 1187 | 0 % | 0.82 | 0.88 | 0.91 |
| 1 | 1380 | 0 % | 0.58 | 0.86 | 0.90 | 1116 | 0 % | 0.25 | 0.87 | 0.91 |
| 2 | 1331 | 0 % | 0.50 | 0.86 | 0.90 | 1068 | 0 % | 0.16 | 0.87 | 0.91 |
| 3 | 1275 | 0 % | 0.32 | 0.86 | 0.90 | 1013 | 0 % | 0.12 | 0.87 | 0.91 |
| 4 | 816 | 15 % | 0.00 | 0.85 | 0.89 | 861 | 19 % | 0.00 | 0.87 | 0.91 |
| 5 | 753 | 18 % | 0.00 | 0.84 | 0.89 | 795 | 23 % | 0.00 | 0.86 | 0.91 |
| 6 | 687 | 22 % | 0.00 | 0.84 | 0.89 | 737 | 27 % | 0.00 | 0.86 | 0.91 |

Ranges: 1771. Left out because the starting search did not find the player: near 320, far 584 ranges.
With more than 10 % zeros in a second, its P10 is 0 and says nothing more.

### Only the full ranges (ended by the planned search), no zeros

| s | near pictures | near zeros | near P10 | near median | near P90 | far pictures | far zeros | far P10 | far median | far P90 |
|---|---|---|---|---|---|---|---|---|---|---|
| 0 | 505 | 0 % | 0.84 | 0.88 | 0.91 | 505 | 0 % | 0.83 | 0.88 | 0.91 |
| 1 | 505 | 0 % | 0.73 | 0.87 | 0.91 | 505 | 0 % | 0.71 | 0.88 | 0.91 |
| 2 | 505 | 0 % | 0.77 | 0.87 | 0.90 | 505 | 0 % | 0.75 | 0.88 | 0.91 |
| 3 | 505 | 0 % | 0.80 | 0.87 | 0.90 | 505 | 0 % | 0.79 | 0.88 | 0.91 |
| 4 | 505 | 0 % | 0.77 | 0.86 | 0.90 | 505 | 0 % | 0.80 | 0.88 | 0.91 |
| 5 | 505 | 0 % | 0.72 | 0.86 | 0.90 | 505 | 0 % | 0.80 | 0.88 | 0.91 |
| 6 | 504 | 0 % | 0.68 | 0.86 | 0.90 | 504 | 0 % | 0.80 | 0.88 | 0.91 |

Ranges: 505. Left out because the starting search did not find the player: near 0, far 0 ranges.


### Ranges cut short by an early search

Ranges: 1771 = ended by the planned search 505, by an early search 905, by the gap end 361 (not counted).
Share of the planned ranges that an early search cuts short: 905 of 1410 = 64.2 %.

| reason of the early search | 3 s | 4 s | 5 s | 6 s | 7 s | other | all |
|---|---|---|---|---|---|---|---|
| near:missing+far:missing | 3 | 315 | 0 | 0 | 0 | 0 | 318 |
| far:missing | 0 | 255 | 0 | 0 | 0 | 0 | 255 |
| far:lost | 1 | 146 | 16 | 19 | 0 | 0 | 182 |
| near:lost | 1 | 94 | 19 | 11 | 0 | 0 | 125 |
| near:lost+far:lost | 0 | 18 | 0 | 0 | 0 | 0 | 18 |
| far:missing+near:lost | 0 | 7 | 0 | 0 | 0 | 0 | 7 |

Length of the ranges that the planned search ends: 6 s 1, 7 s 504

| range ends with | ranges | 1 or more values under 0.3: near | far | either |
|---|---|---|---|---|
| the planned search | 505 | 19 (4 %) | 15 (3 %) | 34 (7 %) |
| an early search | 905 | 154 (17 %) | 204 (23 %) | 333 (37 %) |
| the gap end | 361 | 4 (1 %) | 8 (2 %) | 12 (3 %) |

- near: 355 values under 0.3; 15 (4 %) come back to 0.3 or more before the next search. Pictures with no value (no box): 1276 of 8559 (15 %).
- far: 487 values under 0.3; 26 (5 %) come back to 0.3 or more before the next search. Pictures with no value (no box): 2329 of 8559 (27 %).

### Ranges by the search that starts them

| start | player | ranges | the search did not find the player | 1 or more values under 0.3 (of the found) |
|---|---|---|---|---|
| planned | near | 866 | 99 (11 %) | 99 (13 %) |
| planned | far | 866 | 115 (13 %) | 125 (17 %) |
| early | near | 905 | 221 (24 %) | 78 (11 %) |
| early | far | 905 | 469 (52 %) | 102 (23 %) |

### Confidence for each second, ranges that start with a planned search (zeros of the rule)

| s | near pictures | near zeros | near P10 | near median | near P90 | far pictures | far zeros | far P10 | far median | far P90 |
|---|---|---|---|---|---|---|---|---|---|---|
| 0 | 767 | 0 % | 0.83 | 0.87 | 0.90 | 751 | 0 % | 0.83 | 0.89 | 0.91 |
| 1 | 713 | 0 % | 0.58 | 0.86 | 0.90 | 697 | 0 % | 0.46 | 0.88 | 0.91 |
| 2 | 680 | 0 % | 0.42 | 0.86 | 0.90 | 664 | 0 % | 0.27 | 0.88 | 0.91 |
| 3 | 637 | 0 % | 0.29 | 0.86 | 0.89 | 621 | 0 % | 0.16 | 0.87 | 0.91 |
| 4 | 514 | 13 % | 0.00 | 0.85 | 0.89 | 533 | 16 % | 0.00 | 0.87 | 0.91 |
| 5 | 469 | 17 % | 0.00 | 0.85 | 0.89 | 485 | 20 % | 0.00 | 0.87 | 0.91 |
| 6 | 427 | 20 % | 0.00 | 0.85 | 0.89 | 447 | 24 % | 0.00 | 0.86 | 0.91 |

Ranges: 866. Left out because the starting search did not find the player: near 99, far 115 ranges.
With more than 10 % zeros in a second, its P10 is 0 and says nothing more.

### Confidence for each second, ranges that start with an early search (zeros of the rule)

| s | near pictures | near zeros | near P10 | near median | near P90 | far pictures | far zeros | far P10 | far median | far P90 |
|---|---|---|---|---|---|---|---|---|---|---|
| 0 | 684 | 0 % | 0.83 | 0.87 | 0.91 | 436 | 0 % | 0.82 | 0.88 | 0.91 |
| 1 | 667 | 0 % | 0.57 | 0.86 | 0.90 | 419 | 0 % | 0.15 | 0.86 | 0.91 |
| 2 | 651 | 0 % | 0.56 | 0.86 | 0.90 | 404 | 0 % | 0.10 | 0.86 | 0.91 |
| 3 | 638 | 0 % | 0.45 | 0.86 | 0.90 | 392 | 0 % | 0.09 | 0.87 | 0.91 |
| 4 | 302 | 18 % | 0.00 | 0.84 | 0.89 | 328 | 25 % | 0.00 | 0.86 | 0.91 |
| 5 | 284 | 21 % | 0.00 | 0.83 | 0.89 | 310 | 28 % | 0.00 | 0.86 | 0.91 |
| 6 | 260 | 25 % | 0.00 | 0.82 | 0.88 | 290 | 32 % | 0.00 | 0.86 | 0.91 |

Ranges: 905. Left out because the starting search did not find the player: near 221, far 469 ranges.
With more than 10 % zeros in a second, its P10 is 0 and says nothing more.

### Does the early search get the player back?

For each early search and each player named in its reason: the player found again by the search (yes / no); back = found
and a crop score of 0.3 or more at the search picture. Before = the score in the last picture before the search ("none":
no box); after = the score at the search picture.

| reason of the player | player | early searches | found again | back | before: median | after: median (of the found) |
|---|---|---|---|---|---|---|
| missing | near | 318 | 156 | 156 | - | 0.88 |
| missing | far | 580 | 175 | 175 | - | 0.88 |
| lost | near | 150 | 121 | 121 | 0.12 | 0.87 |
| lost | far | 200 | 163 | 163 | 0.10 | 0.86 |

Early searches in a row for the same player until it is back (a run that ends with no return: at the gap end or
after a planned search):

- near: back after 1 search: 193, 2 searches: 47, 3 searches: 23, 4 searches: 4, 5 searches: 5, 6 searches: 1, 8 searches: 1, 11 searches: 1, 13 searches: 1, 28 searches: 1; not back: after 1: 1, after 4: 1
- far: back after 1 search: 237, 2 searches: 42, 3 searches: 20, 4 searches: 8, 5 searches: 9, 6 searches: 3, 7 searches: 1, 8 searches: 1, 9 searches: 2, 10 searches: 1, 11 searches: 2, 12 searches: 1, 13 searches: 2, 14 searches: 4, 16 searches: 1, 19 searches: 1, 21 searches: 1, 23 searches: 1, 32 searches: 1; not back: after 3: 1, after 4: 1, after 12: 1, after 15: 1
