"""A168: the video check of the wizard (S2's step A169 reads the JSON). Design: docs/auto-analysis/video-check.md.

A short dry run on samples of the video, in about a minute: the media facts (frame rate, picture size, HDR, sound), the
hits heard in audio samples, the court and the camera (found, size, view, height, tilt) on a median picture of a play
part, the players on the pictures of that median, and the ball on a few seconds of play. Each check gives ok, warn, bad
or unsure, a measured value and a tip id. Each threshold comes from the lab videos (journal E379; the table EVIDENCE);
a value with no lab evidence gives "unsure", not a guess. A score for each level: poor with a bad check, so-so with a
warn check, else good; "unsure" does not change the score.

The check reads only the video. It writes only the --out file (the audio samples and the court file of the ball crop
go to a temp folder that it removes). It is not a stage: no stage key reads this file.

Usage: python video_check.py --video V --level basic|medium|advanced [--mode rough|precise] --out F.json
Progress: stdout lines "@check {json}" (step, done, of), then "@check-end {json}" (out).
Exit code: 0 when the JSON is written (also for a poor score); 2 when the video cannot be read.
"""
import argparse, json, os, shutil, subprocess, sys, tempfile, time
import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)

KIND, VERSION = "bananashot-video-check", 1
LEVELS = ("basic-rough", "basic-precise", "medium", "advanced")
BALL = LEVELS[1:]                     # the levels with the ball stages
GEO = ("medium", "advanced")          # the levels with the 3D ball track and the chain (winners, servers, shots)

# The thresholds and their lab evidence (journal E390). The numbers of the lab videos come from this file on the
# videos (D:/bananashot-lab/ws/s5/a168/out): the 8 lab matches (m1001, m1015, m1016, m1020, m1021, m1030, m1113,
# m1116) and the iPhone, all good in the detection. A value outside that range with no evidence of harm gives "unsure".
EVIDENCE = {
    # 60 fps: all lab videos and the iPhone (59.94). 30 fps (m0913, E28f): the winner rule decides fewer rallies (the
    # fit needs 20 samples: twice the time at 30 fps); not worse decisions.
    "fps": {"ok": 50.0, "warn": 25.0},
    # 2160 px (the lab) and 1080 px (the iPhone): both good; the pictures of the detection are 1920 x 1080.
    "resolution": {"ok": 1080},
    # SDR (the lab) and HLG (the iPhone) are tested; PQ is not.
    "hdr": {"ok": ("sdr", "hlg")},
    # Hits per minute in play samples (hit_rate): lab 26 (m1001) to 88, iPhone 92.
    "hits": {"ok": 26.0},
    # The far doubles baseline at 1920 px width: lab 551 (m1020) to 668 px (m1001), iPhone 634 (E353: 552 to 667 px).
    "court-size": {"lo": 550.0, "hi": 670.0},
    # View angle (deg) of the camera to the court long axis: lab 0.2 to 4.9 deg (m1113, a camera that moves), iPhone
    # 1.0 deg (behind the middle of a baseline). The B-83 side-corner video: 21.4 deg, x -7.76 m. A camera outside the doubles side lines (|x| > 5.49 m) is not behind the court (B-83 side corner):
    # bad for each level (the user, 2026-12-11: the app asks for a camera behind the baseline).
    "view": {"ok": 5.0, "side_x": 5.485},
    # Camera height (m): lab 3.11 (m1116) to 3.72 m, iPhone 3.32. m0913 (1.97 m) has the largest court error (E353:
    # 3.59 px against 1.41 to 2.30 px): a warn down to 1.9 m; lower: no evidence.
    "camera-height": {"ok": 3.1, "warn": 1.9},
    # Tilt of the far baseline (deg): the lab is up to 4.6; the court search holds to about 5 to 7 deg and fails at 8.5
    # to 10.6 deg (E353); the ball loses 1 point at 6 deg.
    "tilt": {"ok": 5.0, "bad": 8.5},
    # Frames with a moving ball in 4 s of play (ball_share): lab 23.8 (m1001) to 67.8 %, iPhone 11.7 %. One short
    # sample: a low value is "unsure", not "bad" (m0913: 1.7 %).
    "ball": {"ok": 10.0},
    # Pictures with a person on each half (player_share, 9 pictures): lab 77.8 (m1113, 7 of 9) to 100 %, iPhone 88.9 %.
    "players": {"ok": 77.0},
}

AUDIO_N, AUDIO_S = 8, 30.0           # audio samples: 8 windows of 30 s, spread over the video
MED_N, MED_SPREAD = 9, 8.0           # the court picture: the median of 9 pictures 8 s apart (court_track.run)
BALL_S = 4.0                         # seconds of play for the ball check
MIN_ONSET = 9.0                      # dB over the background: a hit (feat_audio.THRESHOLDS; ball_3d audio hits)


def _check(cid, status, value, unit, tip=None, levels=LEVELS, by_level=None, **extra):
    c = {"id": cid, "status": status, "value": value, "unit": unit, "tipId": tip, "levels": list(levels)}
    if by_level:
        c["statusByLevel"] = dict(by_level)
    c.update(extra)
    return c


# ---- media

def probe(video):
    """The media facts of ffprobe: duration, fps (the average), width, height, transfer, audio channels."""
    import platform_cfg
    r = subprocess.run([platform_cfg.tool("ffprobe"), "-v", "error", "-show_entries",
                        "format=duration:stream=codec_type,width,height,avg_frame_rate,r_frame_rate,color_transfer,channels",
                        "-of", "json", video], capture_output=True, text=True)
    d = json.loads(r.stdout or "{}")
    vs = [s for s in d.get("streams", []) if s.get("codec_type") == "video"]
    aus = [s for s in d.get("streams", []) if s.get("codec_type") == "audio"]
    if r.returncode != 0 or not vs:
        return None
    v = vs[0]
    rate = lambda s: (lambda a, b: float(a) / float(b) if float(b) else 0.0)(*(s or "0/1").split("/"))
    rot = v.get("width", 0) < v.get("height", 0)
    return {"duration": float(d.get("format", {}).get("duration") or 0.0), "fps": round(rate(v.get("avg_frame_rate")), 2),
            "width": v.get("width"), "height": v.get("height"), "portrait": rot,
            "transfer": {"arib-std-b67": "hlg", "smpte2084": "pq"}.get(v.get("color_transfer"), "sdr"),
            "channels": max([a.get("channels", 0) for a in aus] or [0])}


def media_checks(info):
    e = EVIDENCE
    fps = info["fps"]
    if fps >= e["fps"]["ok"]:
        st, tip = "ok", None
    elif fps >= e["fps"]["warn"]:
        st, tip = "warn", "fps-low"
    else:
        st, tip = "unsure", "fps-low"
    by = {"basic-precise": "ok" if st == "ok" else "unsure"}          # the rallies at 30 fps: no lab measure
    out = [_check("fps", st, fps, "fps", tip, ("basic-precise",) + GEO, by_level=by)]
    h = min(info["width"], info["height"])
    out.append(_check("resolution", "ok" if h >= e["resolution"]["ok"] else "unsure", h, "px",
                      None if h >= e["resolution"]["ok"] else "resolution-low", BALL))
    ok_hdr = info["transfer"] in e["hdr"]["ok"]
    out.append(_check("hdr", "ok" if ok_hdr else "unsure", info["transfer"], "", None if ok_hdr else "hdr-unknown"))
    ch = info["channels"]
    # No sound: the rally models read the audio and mel features (feat_audio, feat_mel) at each level. One channel:
    # feat_audio reads two (the stereo balance); no lab video has one.
    out.append(_check("audio", "bad" if ch == 0 else "ok" if ch >= 2 else "unsure", ch, "",
                      None if ch >= 2 else "no-audio"))
    return out


# ---- audio hits

def audio_sample(video, t, dur, path):
    import platform_cfg
    r = subprocess.run([platform_cfg.tool("ffmpeg"), "-v", "error", "-y", "-ss", f"{t:.3f}", "-t", f"{dur:.3f}", "-i", video,
                        "-vn", "-ac", "2", "-ar", "48000", "-c:a", "pcm_s16le", path], capture_output=True)
    return r.returncode == 0 and os.path.exists(path)


def hits_of(path):
    """The hit times (s from the sample start) of feat_audio's rule: a local peak MIN_ONSET dB or more over the 1 s
    median background, with a rise of more than 5 dB in 15 ms."""
    import feat_audio
    from scipy.ndimage import median_filter, maximum_filter
    db = feat_audio.envelopes(path, bands=(feat_audio.BANDS[0],))["db"]
    if len(db) < 400:
        return np.zeros(0)
    bg = median_filter(db, size=200)
    onset = db - bg
    lm = maximum_filter(onset, size=21)
    rise = db - np.concatenate([np.full(3, db[0]), db[:-3]])
    idx = np.where((onset >= MIN_ONSET) & (onset == lm) & (rise > 5))[0]
    return idx * feat_audio.HOP_S


def sample_starts(duration, n=AUDIO_N, dur=AUDIO_S):
    """n window starts spread over the video, not at the first and the last 5 %."""
    if duration <= dur:
        return [0.0]
    lo, hi = 0.05 * duration, max(0.05 * duration, 0.95 * duration - dur)
    return [float(x) for x in np.linspace(lo, hi, n)] if hi > lo else [max(0.0, (duration - dur) / 2)]


def hit_rate(hit_lists, dur=AUDIO_S):
    """Hits per minute of play: the median of the windows in the top half by their hit count (a play part)."""
    counts = sorted((len(h) for h in hit_lists), reverse=True)
    top = counts[:max(1, (len(counts) + 1) // 2)]
    return float(np.median(top)) * 60.0 / dur


def play_time(starts, hit_lists, span=BALL_S):
    """The start of the span s with the most hits (the play part for the court picture and the ball)."""
    best = (-1, starts[0])
    for t0, h in zip(starts, hit_lists):
        for x in h:
            n = int(((h >= x) & (h < x + span)).sum())
            if n > best[0]:
                best = (n, t0 + max(0.0, x - 0.5))
    return best[1]


def hits_check(rate):
    ok = EVIDENCE["hits"]["ok"]
    if ok is None:
        return _check("hits", "unsure", round(rate, 1), "/min", None)
    return _check("hits", "ok" if rate >= ok else "unsure", round(rate, 1), "/min", None if rate >= ok else "hits-quiet")


# ---- court and camera

def picture(video, t, w=1920, h=1080):
    """The BGR picture w x h of the detection at time t (s): the software decode and the scale_cuda kernel on the CPU
    (cuda_scale; bit-exact with the GPU chain, as pose_device.dense_frames). One frame, so both ffmpeg end cleanly."""
    import threading, cuda_scale, platform_cfg
    info = cuda_scale.probe(video)
    sc = cuda_scale.Scaler(info["w"], info["h"], w, h, bits=info["bits"], flip=info["rot"] == 180)
    src = cuda_scale._decode(video, ["-threads", "2", "-ss", "%.4f" % max(0.0, t)], [], sc, ["-frames:v", "1"])
    vf = ",".join(f for f in (cuda_scale._setparams(info["color"]), "format=bgr24") if f)
    dst = subprocess.Popen([platform_cfg.tool("ffmpeg"), "-v", "error", "-f", "rawvideo", "-pix_fmt", "nv12", "-s",
                            f"{w}x{h}", "-i", "-", "-vf", vf, "-frames:v", "1", "-f", "rawvideo", "-"],
                           stdin=subprocess.PIPE, stdout=subprocess.PIPE)
    threading.Thread(target=cuda_scale._pump, args=(src, sc, dst), daemon=True).start()
    try:
        buf = cuda_scale._read(dst.stdout, w * h * 3)
    finally:
        dst.stdout.close()
        dst.wait()
        src.wait()
    return None if buf is None else np.frombuffer(buf, np.uint8).reshape(h, w, 3).copy()


def pictures(video, times):
    """The pictures of the detection at the times (picture()); a time with no picture is left out."""
    return [p for p in (picture(video, t) for t in times) if p is not None]


def court_find(pics):
    """court_auto.detect as court_track.run starts a video with no marks: first the median of the pictures (the
    players go away), then one picture (E55: a camera that moves blurs the median), the middle one and then the first
    one. (H, cost, ok, tries)."""
    import court_auto
    med = np.median(np.stack(pics), 0).astype(np.uint8)
    tries = 0
    for img in (med, pics[len(pics) // 2], pics[0]):
        tries += 1
        H, cost, info = court_auto.detect(img)
        if H is not None and info.get("ok"):
            return H, float(cost), True, tries
    return None, float(cost), False, tries


def geometry(H):
    """The camera of a court model H (image -> court m): height (m), x (m, to the side of the middle line), view angle
    (deg, to the court long axis), far doubles baseline length (px) and its tilt (deg)."""
    import court_auto
    f, c = court_auto.camera(H)
    x, y, z = (float(v) for v in c[0])
    far = court_auto.BL if y < 0 else -court_auto.BL
    a, b = court_auto.to_img(H, [(-court_auto.DW, far), (court_auto.DW, far)])
    if a[0] > b[0]:
        a, b = b, a
    return {"height": abs(z), "x": x, "y": y, "angle": float(np.degrees(np.arctan2(abs(x), abs(y)))),
            "farBaseline": float(np.hypot(*(b - a))), "tilt": float(np.degrees(np.arctan2(b[1] - a[1], b[0] - a[0])))}


def court_checks(found, g):
    e = EVIDENCE
    if not found:
        # No court after all tries (court_find): detect.py then gives only the rally boundaries (court_problem: no
        # winners, no faults). The beach video m1017: the start search of court_track.run also finds no court in 14
        # tries (E390). Basic Precise falls back to the rally boundaries: no lab measure. Basic Rough needs no court.
        return [_check("court", "bad", 0.0, "%", "court-not-found", BALL, by_level={"basic-precise": "unsure"})]
    out = [_check("court", "ok", 100.0, "%", None, BALL)]
    lo, hi = e["court-size"]["lo"], e["court-size"]["hi"]
    s = g["farBaseline"]
    st = "unsure" if lo is None else "ok" if lo <= s <= hi else "unsure"
    out.append(_check("court-size", st, round(s, 1), "px", None if st == "ok" else "court-small" if lo and s < lo else
                      "court-large" if hi and s > hi else None, BALL))
    ang, side = g["angle"], abs(g["x"]) > e["view"]["side_x"]
    vok = e["view"]["ok"]
    if side:
        vst, view = "bad", "side"
    elif vok is not None and ang <= vok:
        vst, view = "ok", "behind"
    else:
        vst, view = "unsure", "behind"
    # The user, 2026-12-11 (gap-program "Camera behind the baseline"): the app asks for a camera behind the baseline,
    # so a view that is not behind it is bad for each level, Basic too.
    out.append(_check("view", vst, view, "", None if vst == "ok" else "view-side", LEVELS,
                      angle=round(ang, 1), cameraX=round(g["x"], 2)))
    hz, hok, hwarn = g["height"], e["camera-height"]["ok"], e["camera-height"]["warn"]
    hst = "unsure" if hok is None else "ok" if hz >= hok else "warn" if hz >= hwarn else "unsure"
    out.append(_check("camera-height", hst, round(hz, 2), "m", None if hst == "ok" else "camera-low", GEO))
    t = abs(g["tilt"])
    tst = "ok" if t <= e["tilt"]["ok"] else "warn" if t < e["tilt"]["bad"] else "bad"
    out.append(_check("tilt", tst, round(g["tilt"], 1), "deg", None if tst == "ok" else "tilt", BALL))
    return out


# ---- players

def player_share(pics, H, dev=None):
    """The share (%) of the pictures with a person on each half of the court (feet inside the doubles court plus 2 m)."""
    import cv2, court_auto, pose_device, pose_extract
    det, _ = pose_device.models(dev)
    both = 0
    for img in pics:
        boxes = pose_extract.detect(det, img)
        if not len(boxes):
            continue
        feet = np.c_[(boxes[:, 0] + boxes[:, 2]) / 2, boxes[:, 3]].astype(np.float32)
        m = cv2.perspectiveTransform(feet[None], np.asarray(H, np.float64))[0]
        inside = (np.abs(m[:, 0]) <= court_auto.DW + 2.0) & (np.abs(m[:, 1]) <= court_auto.BL + 2.0)
        ys = m[inside, 1]
        both += bool((ys < 0).any() and (ys > 0).any())
    return 100.0 * both / max(1, len(pics))


def players_check(share):
    ok = EVIDENCE["players"]["ok"]
    st = "unsure" if ok is None else "ok" if share >= ok else "unsure"
    return _check("players", st, round(share, 1), "%", None if st == "ok" else "players-not-seen", GEO)


# ---- ball

def ball_share(video, H, t0, dur=BALL_S, fps=None):
    """The share (%) of the frames of the play span with a moving ball: a WASB blob (peak 0.5 or more) with a blob of
    the next frame 3 to 60 px away for each 1/60 s (a light or a still blob does not move). The decode of the ball
    stage of detect.py: 60 fps with stride 2; another rate at a constant 30 fps with stride 1; a video with more than 8
    bits through decode10.frames (E200)."""
    import ball_wasb, cuda_scale, lab
    tmp = tempfile.mkdtemp(prefix="vcheck-")
    vid = "_vcheck"
    f60 = fps is not None and fps >= 50
    old_mdir, old_fps, old_frames = lab.mdir, ball_wasb.FPS, ball_wasb.frames
    try:
        json.dump({"H": np.asarray(H).tolist()}, open(os.path.join(tmp, "court.json"), "w"))
        lab.MATCHES[vid] = {"id": vid, "video": video}
        lab.mdir = lambda m, _o=old_mdir: tmp if m == vid else _o(m)
        ball_wasb.FPS = None if f60 else 30
        if cuda_scale.probe(video)["bits"] > 8:
            import decode10
            ball_wasb.frames = decode10.frames
        rows = ball_wasb.run(vid, t0, dur, stride=2 if f60 else 1, save=False, quiet=True)
    finally:
        lab.mdir, ball_wasb.FPS, ball_wasb.frames = old_mdir, old_fps, old_frames
        lab.MATCHES.pop(vid, None)
        shutil.rmtree(tmp, ignore_errors=True)
    n, step = int(dur * (60 if f60 else 30)), 1 if f60 else 2
    rows = rows[rows[:, 4] >= 0.5]
    moving = 0
    for f in range(n - 1):
        a, b = rows[rows[:, 0] == f, 1:3], rows[rows[:, 0] == f + 1, 1:3]
        if len(a) and len(b):
            d = np.hypot(a[:, None, 0] - b[None, :, 0], a[:, None, 1] - b[None, :, 1])
            moving += bool(((d >= 3 * step) & (d <= 60 * step)).any())
    return 100.0 * moving / max(1, n - 1)


def ball_check(share):
    ok = EVIDENCE["ball"]["ok"]
    st = "unsure" if ok is None or share is None else "ok" if share >= ok else "unsure"
    return _check("ball", st, None if share is None else round(share, 1), "%", None if st == "ok" else "ball-not-seen", BALL)


# ---- score

def score_of(checks, key):
    """poor with a bad check of the level, so-so with a warn check, else good (unsure does not count)."""
    sts = [c.get("statusByLevel", {}).get(key, c["status"]) for c in checks if key in c["levels"]]
    return "poor" if "bad" in sts else "so-so" if "warn" in sts else "good"


def level_key(level, mode):
    return f"basic-{mode or 'rough'}" if level == "basic" else level


def run(video, level, mode=None, say=print, device=None):
    """The check result (the JSON of the contract)."""
    t_start = time.time()
    key = level_key(level, mode)
    res = {"kind": KIND, "version": VERSION, "video": video, "duration": None, "level": level,
           "mode": (mode or "rough") if level == "basic" else "precise", "score": None, "scores": {}, "checks": [],
           "seconds": None, "error": None}
    steps = ["media", "hits", "court", "players", "ball"]
    step_s, last = {}, [None, time.time()]

    def prog(s):
        if last[0]:
            step_s[last[0]] = round(time.time() - last[1], 1)
        last[0], last[1] = s, time.time()
        if s:
            say("@check " + json.dumps({"step": s, "done": steps.index(s), "of": len(steps)}))
    prog("media")
    info = probe(video)
    if info is None:
        res["error"] = "the video cannot be read"
        return res
    res["duration"] = round(info["duration"], 1)
    checks = media_checks(info)
    prog("hits")
    tmp = tempfile.mkdtemp(prefix="vcheck-")
    try:
        starts, hl = sample_starts(info["duration"]), []
        if info["channels"]:
            for i, t in enumerate(starts):
                p = os.path.join(tmp, f"a{i}.wav")
                hl.append(hits_of(p) if audio_sample(video, t, AUDIO_S, p) else np.zeros(0))
            checks.append(hits_check(hit_rate(hl)))
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    t_play = play_time(starts, hl) if hl and any(len(h) for h in hl) else info["duration"] / 2
    prog("court")
    times = [min(max(0.0, t_play + MED_SPREAD * k), max(0.0, info["duration"] - 1)) for k in range(-(MED_N // 2), MED_N // 2 + 1)]
    pics = pictures(video, times)
    H, cost, found, tries = court_find(pics) if pics else (None, 0.0, False, 0)
    g = geometry(H) if found else None
    cc = court_checks(found, g)
    cc[0]["tries"] = tries                     # the court check: the detect tries (court_find)
    checks += cc
    res["playTime"] = round(t_play, 2)
    prog("players")
    if found:
        try:
            checks.append(players_check(player_share(pics, H, device)))
        except Exception as e:                    # no model file or no runtime: the check could not run
            checks.append(_check("players", "unsure", None, "%", None, GEO, why=f"{type(e).__name__}: {e}"))
    prog("ball")
    if found:
        try:
            checks.append(ball_check(ball_share(video, H, t_play, fps=info["fps"])))
        except Exception as e:
            checks.append(_check("ball", "unsure", None, "%", None, BALL, why=f"{type(e).__name__}: {e}"))
    prog(None)
    res["checks"] = checks
    res["stepSeconds"] = step_s
    res["scores"] = {k: score_of(checks, k) for k in LEVELS}
    res["score"] = res["scores"][key]
    res["seconds"] = round(time.time() - t_start, 1)
    return res


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("--video", required=True)
    ap.add_argument("--level", choices=("basic", "medium", "advanced"), required=True)
    ap.add_argument("--mode", choices=("rough", "precise"))
    ap.add_argument("--out", required=True)
    a = ap.parse_args(argv)
    res = run(a.video, a.level, a.mode, say=lambda s: print(s, flush=True))
    with open(a.out, "w", encoding="utf-8") as f:
        json.dump(res, f, indent=1)
    print("@check-end " + json.dumps({"out": a.out}), flush=True)
    return 2 if res["error"] else 0


if __name__ == "__main__":
    sys.exit(main())
