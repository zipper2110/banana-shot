"""A140 (E363, E364): dense player pose in the rally windows, the stage "pose10" of detect.py (off by default).

The 1 fps pose (pose_extract.py, pose.npy) has the persons of the keyframes. This module runs the pose model
(RTMPose-m, the model of pose_extract) at 10 fps in the rally windows, on the boxes of the near and the far player
only: no person detector. The box of a player at a frame is linear between the boxes of the keyframes around it
(the player selection of feat_players: the person on the court nearest to the net in each half), GROW larger.

The decode: NVDEC (ffmpeg -hwaccel cuda), each STEP-th frame of a window (select before scale_cuda, so only the
selected frames go to the system memory), 1920 x 1080. The time of a frame comes from pts.npy (E364: a video with a
variable frame rate, m1030, is up to 0.12 s off with start + n / fps). There is no CPU path: the stage needs an
NVIDIA GPU (the manager: no pose10 without a GPU until its CPU time is measured).

E364 (lab, 10 fps, 1920): shot AUC 0.91, the hitter right in 63 of 64 shots; held out 0.84 to 0.86, 70 of 73.
Cost: about 10 ms a box on the GPU, about 5 min for each video hour (1500 s of rally).

Output: <work>/pose10.npy, float32 rows: t (s of the video), player (0 = near, 1 = far), box (x1, y1, x2, y2, px
of a 1920 x 1080 frame, before GROW), then 17 x (x, y, conf) in px of a 1920 x 1080 frame.
"""
import json
import os
import subprocess

import numpy as np

import platform_cfg

GROW = 0.30            # the box of the pose model: GROW larger than the linear box (E363)
RATE = 10.0            # posed frames each second (E363: 10 fps is enough; 5 fps loses about 0.03 shot AUC)
PAD = 1.0              # s before and after each rally window
MAX_GAP = 2.5          # s: the largest gap between two keyframes for a linear box
NEAR = 2.0             # s: with one keyframe only, its box within this time
COURT_X, COURT_Y = 8.0, 17.0     # m: a person on or near the court (feat_players)
MIN_SCORE = 0.3        # the mean keypoint score of a person of pose.npy
COLS = 6 + 51
SEEK_BACK = 0.004    # s: less than a quarter of a frame at 60 fps
# POSE_COURT_TIME (off by default): the player of each keyframe with the court model of its time (court_track.json,
# ball_events.court_windows), not one court.json for the whole video. Oksana (the phone moves): with court.json the far
# player is 2.4 m off at the median, and the player of a half is another person in 16 % of the seconds of the points.
POSE_COURT_TIME = os.environ.get("POSE_COURT_TIME", "0") == "1"


def available():
    """True if the stage can run: an NVIDIA GPU for the decode and for the pose model."""
    return platform_cfg.decode() == "cuda" and platform_cfg.ort_device() == "cuda"


def players(pose, H, H_of=None):
    """{keyframe k: {0: box of the near player, 1: box of the far player}} from the rows of pose.npy (the selection
    of feat_players: on the court, the nearest to the net in each half; cy < 0 = near). H_of(k): the court model of
    keyframe k (POSE_COURT_TIME); None = H for all keyframes."""
    from feat_players import person_feats
    best = {}
    for r in pose:
        if r[5] < MIN_SCORE:
            continue
        cx, cy = person_feats(r, H if H_of is None else H_of(int(r[0])))[:2]
        if not (abs(cx) <= COURT_X and abs(cy) <= COURT_Y):
            continue
        k, side = int(r[0]), (0 if cy < 0 else 1)
        cur = best.setdefault(k, {}).get(side)
        if cur is None or abs(cy) < cur[0]:
            best[k][side] = (abs(cy), np.asarray(r[1:5], dtype=float))
    return {k: {s: v[1] for s, v in d.items()} for k, d in best.items()}


def court_of(work, kt):
    """POSE_COURT_TIME: keyframe k -> the court model of its time (kt[k]), or None (switch off, or no court_track.json)."""
    if not POSE_COURT_TIME or not os.path.exists(os.path.join(work, "court_track.json")):
        return None
    ws = [w for w in json.load(open(os.path.join(work, "court_track.json"))) if w.get("ok", True)]   # as ball_events.court_windows (the first model H)
    if not ws:
        return None
    cache = {}

    def H_of(k):
        t = float(kt[min(max(k, 0), len(kt) - 1)])
        w = min(ws, key=lambda w: 0 if w["t0"] <= t < w["t1"] else min(abs(t - w["t0"]), abs(t - w["t1"])))   # ball_events.window_at
        if w["t0"] not in cache:
            cache[w["t0"]] = np.array(w["H"], np.float64)
        return cache[w["t0"]]
    return H_of


def box_at(B, kt, t, side):
    """The box of a player at time t (not grown): linear between the keyframes around t (MAX_GAP or less apart), else
    the box of the nearest keyframe within NEAR s. None if no keyframe near t has the player."""
    i = int(np.searchsorted(kt, t))
    a = [k for k in range(i - 1, max(-1, i - 3), -1) if side in B.get(k, {})]
    b = [k for k in range(i, min(len(kt), i + 2)) if side in B.get(k, {})]
    if a and b and kt[b[0]] - kt[a[0]] <= MAX_GAP:
        w = (t - kt[a[0]]) / max(1e-6, kt[b[0]] - kt[a[0]])
        return (1 - w) * B[a[0]][side] + w * B[b[0]][side]
    if a and t - kt[a[0]] <= NEAR:
        return B[a[0]][side]
    if b and kt[b[0]] - t <= NEAR:
        return B[b[0]][side]
    return None


def grow(x, w=1920.0, h=1080.0):
    """The box x made GROW larger around its center, clipped to the frame; None if too small after the clip."""
    cx, cy = (x[0] + x[2]) / 2, (x[1] + x[3]) / 2
    hw, hh = (x[2] - x[0]) * (1 + GROW) / 2, (x[3] - x[1]) * (1 + GROW) / 2
    q = [max(0.0, cx - hw), max(0.0, cy - hh), min(w, cx + hw), min(h, cy + hh)]
    return q if q[2] - q[0] >= 4 and q[3] - q[1] >= 8 else None


def windows(seg, n_seconds):
    """The decode windows: the rally windows of seg ((start, end, prob) in s), PAD larger, merged when they touch."""
    out = []
    for a, b, _ in sorted(seg):
        a, b = max(0.0, a - PAD), min(float(n_seconds), b + PAD)
        if b <= a:
            continue
        if out and a <= out[-1][1]:
            out[-1][1] = max(out[-1][1], b)
        else:
            out.append([a, b])
    return [tuple(w) for w in out]


def frame_plan(pts, wins, rate=RATE):
    """For each window: (first frame index, step, the frame indices to pose). The first frame is the first frame at
    or after the window start (the accurate seek of ffmpeg); step = frames between two posed frames."""
    dt = float(np.median(np.diff(pts))) if len(pts) > 1 else 1 / 60
    step = max(1, int(round(1.0 / (rate * dt))))
    plan = []
    for a, b in wins:
        i0, i1 = int(np.searchsorted(pts, a - 1e-4)), int(np.searchsorted(pts, b, side="right"))
        if i1 > i0:
            plan.append((i0, step, list(range(i0, i1, step))))
    return plan


def decode_cmd(video, start, dur, step):
    """ffmpeg: each step-th frame of the window, 1920 x 1080 RGB (NVDEC; scale_cuda format=nv12 also converts the p010
    frames of a 10-bit video, E200)."""
    return [platform_cfg.tool("ffmpeg"), "-v", "error", "-hwaccel", "cuda", "-hwaccel_output_format", "cuda",
            "-ss", "%.4f" % start, "-t", "%.4f" % dur, "-i", video,
            "-vf", f"select='not(mod(n\\,{step}))',scale_cuda=1920:1080:format=nv12,hwdownload,format=nv12,format=rgb24",
            "-fps_mode", "passthrough", "-f", "rawvideo", "-"]


def frames(video, start, dur, step):
    """Yields the RGB frames of decode_cmd."""
    size = 1920 * 1080 * 3
    p = subprocess.Popen(decode_cmd(video, start, dur, step), stdout=subprocess.PIPE, bufsize=size * 2)
    try:
        while True:
            buf = p.stdout.read(size)
            if len(buf) < size:
                break
            yield np.frombuffer(buf, np.uint8).reshape(1080, 1920, 3)
    finally:
        p.stdout.close()
        p.wait()


def run(work, video, seg, pose_model=None, tick=None, out=None):
    """Writes <work>/pose10.npy for the rally windows of seg. pose_model: an rtmlib RTMPose (a test gives a fake);
    tick(done, total): the progress (frames); out: the output file (default <work>/pose10.npy). Returns the count of rows."""
    W = lambda *p: os.path.join(work, *p)
    pts = np.load(W("pts.npy"))
    kt = np.loadtxt(W("kf_times.csv"), ndmin=1)
    H = np.array(json.load(open(W("court.json")))["H"])
    B = players(np.load(W("pose.npy")), H, court_of(work, kt))
    if pose_model is None:
        from rtmlib import RTMPose
        import pose_extract
        pose_model = RTMPose(platform_cfg.pose_model(pose_extract.POSE), model_input_size=(192, 256),
                             backend="onnxruntime", device=platform_cfg.ort_device())
    plan = frame_plan(pts, windows(seg, pts[-1] if len(pts) else 0))
    total, done, rows = sum(len(f) for _, _, f in plan), 0, []
    short = 0
    for i0, step, idx in plan:
        # the seek starts SEEK_BACK before the first frame (a rounded start after it would skip it); the window ends
        # just after the last posed frame
        start = float(pts[i0]) - SEEK_BACK
        got = 0
        for j, img in zip(idx, frames(video, start, float(pts[idx[-1]]) - start + SEEK_BACK, step)):
            done += 1; got += 1
            t = float(pts[j])
            bx = [(s, x, grow(x)) for s in (0, 1) for x in [box_at(B, kt, t, s)] if x is not None]
            bx = [(s, x, q) for s, x, q in bx if q is not None]
            if bx:
                kp, sc = pose_model(np.ascontiguousarray(img[:, :, ::-1]), bboxes=[q for _, _, q in bx])
                for (s, x, _), k, c in zip(bx, kp, sc):
                    rows.append(np.concatenate([[t, s], x, np.concatenate([k, np.asarray(c)[:, None]], 1).ravel()]))
            if tick is not None:
                tick(done, total)
        short += len(idx) - got
    if short:
        print(f"pose10: {short} of {total} frames not decoded", flush=True)
    arr = np.array(rows, dtype=np.float32).reshape(-1, COLS)
    np.save(out or W("pose10.npy"), arr)
    return len(arr)
