# Predictions of S5 for the user's grid (written before the first run, 2026-12-24)

These predictions are fixed. I do not change them after the first run of the grid.
The grid runs with the fixed build: 64 KB pipe reads and the GPU decode for keyframes.

Pieces:

- A: m1220, 2700 to 3294 s, 16 points.
- B: m1116, 759 to 1359 s, 17 points.
- C: the iPhone video, 4920 to 5520 s, 20 points.

"Today" is the old reading. On W1 (10 min of m1220) it measured: pictures 104 s, serve 138 s,
deep search 132 s, other 9 s, total 386 s.

## Time of the detection (without the convert time)

1. Original A with the new build: 200 to 260 s, against 386 s with the old reading.
   - The picture step: 35 to 55 s.
   - The serve step: 90 to 120 s.
   - The deep search: 50 to 80 s.
   The serve step is now the largest part.
2. The app scales each picture to 1920 px before the pipe. Thus the cost for each picture after the decode
   is nearly the same for all sizes. A smaller size saves only the decode time.
   - 4K60 to 720p60 on A and B saves 20 to 30 % of the detection time.
   - 480p saves at most 5 % more than 720p.
   This agrees with the new prediction of the manager.
3. fps on A and B, at the same size:
   - From 60 to 30 fps: -10 to -20 %.
   - 10 fps: -20 to -30 %.
   - 5 fps: the same time as 10 fps (±5 %).
   The serve and deep windows decode all frames between the keyframes. The picture step reads only
   the keyframes, so its time does not change with the fps.
4. The best corner, 720p 10 fps, on A and B: 40 to 50 % less time than the original.
   It does not reach half.
5. The bitrate changes the time by less than 5 %.
6. C (1080p source): a smaller size saves at most 10 %. 10 fps saves 15 to 25 %.
   The C original has B-frames. The C 1080p60 100 % file has no B-frames. Their times are within ±5 %.
7. -Dbananashot.hwaccel=none takes 1.8 to 2.3 times as long as the original on A and B.
   On C it takes 1.2 to 1.5 times as long.
8. The 720p30 file with a keyframe each 5 s: the picture step takes at least 2 times as long as in
   720p30 with a keyframe each second, because the picture step must decode the frames between the
   keyframes. The total time is not better than 720p30.
9. The convert time with NVENC on this PC, for a 10-min piece:
   - 4K60 output: 350 to 450 s.
   - 4K at 30 fps and less: 150 to 300 s.
   - 1080p, 720p and 480p from a 4K source: 120 to 180 s, because the decode limits the speed.
   - C outputs: 40 to 90 s.
   With the convert time, no variant of A or B is faster than its original.
   Convert first does not pay for a phone video with keyframes each second.

## Points found and servers

10. The rally curve uses only the keyframes, and all variants keep them.
    Points found change by at most 1 for each video, for all sizes of 720p and more, all fps, and
    50 % and 100 % bitrate.
11. 480p: at most 2 points lost for each video at 100 % and 50 %. At 10 % (0.3 Mbit/s): 1 to 4 lost.
12. Far servers known:
    - 1080p is equal to 4K (±1).
    - 720p: 1 to 3 fewer than 4K, of 9 on A and B.
    - 480p: 3 to 6 fewer.
    Near servers known: ±1 for all sizes of 720p and more, 1 to 2 fewer at 480p.
13. fps and servers:
    - 30 fps: servers equal to 60 fps (±1).
    - 10 fps: far known 1 to 3 fewer.
    - 5 fps: far known 3 to 6 fewer, near known 1 to 3 fewer.
    A server that is known stays right in more than 90 % of the cases. A wrong server is rare, and an
    unknown server is the usual effect.
14. 10 % bitrate: no change at 4K and 1080p. At 720p, far servers known 1 to 3 fewer.
15. The deep search: real finds equal to the original (±1) at 720p and more, and at 30 fps and more.
    At 5 fps and at 480p 10 %: fewer finds.
16. The starts and ends against the original: an encode of the same size moves 30 to 60 % of the rows
    by more than 0.5 s. This is the same noise as W1, where 16 of 20 rows moved. Lower sizes or fps do
    not move more rows than this noise.

## The 3 videos

17. B behaves as A: the same order of the variants in time and in points, and time ratios within 10 %.
18. C saves less time with a smaller size (see 6), as the manager predicts.
19. In C, the variants keep 10 bit and HLG. The points do not change more than in A and B.
