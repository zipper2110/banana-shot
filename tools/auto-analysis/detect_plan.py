"""A152: detect.py --plan. What a run of detect.py would do with the cache of a work folder: for each stage of the
script one line "@plan {json}" (stage, step, state, reason, after, seconds), then "@plan-end {json}". The app reads it
(DetectPlan.kt): step 0 shows the valid steps, and the time estimate of a run counts only the stages that run.

One rule for "valid": the plan uses the functions of the run (run_settings, stage_key, must_run, ball_tag, cut_source,
netmask_key, code_key, adopt_flight_parts, flight_keys, flight_parts_to_run, pose_key, court_problem). It is read only:
detect.READ_ONLY stops save_keys, save_times and the video record.

A stage that runs records its key of now, as stage() does, so that the keys of the stages after it see it. Some keys
have the bytes of an output of an earlier stage (court2 and the flights parts: court_track.json and
court_track_refined.json; the ball tag: court.json). The plan cannot know the new bytes, so such a stage "follows"
the earlier stage: it runs again when the earlier stage runs. This can count a stage that a real run then keeps
(the same bytes), never the other way.

The states: valid (the run says "@stage <stage> skip" or makes no line), rerun (the outputs are there, the run makes
them again), missing (an output is not there), none (the run does not do the stage). The seconds: the time of the
stage in stage_times.json of the work folder (the last run of the stage on this computer), with the stages of the
match range scaled from the range of that run to the range of this run; 0 for a valid stage. A166: a stage with no
time in the folder gets the time from DEFAULT_RATES of the device (platform_cfg.device()); null with no rate either.
"""
import json
import os
import subprocess

STEP = {"media": "media", "audio": "audio", "image": "image", "court": "court", "court2": "court", "ball": "ball",
        "netmask": "ball", "netband": "ball", "flights": "flights", "netevents": "flights", "wasbf": "flights",
        "pose": "pose", "rallies": "rallies", "pose10": "pose10", "winners": "winners"}   # the steps of the app (DetectProgress)
RANGE_STAGES = ("ball", "netmask", "netband", "flights", "netevents", "wasbf")   # A81: they use only the range
CUT_S = 2.0          # the cut of the ball file of the range from the full-video file (cut_ball: one read, one write)

# A166: the seconds of a stage for each second of video (of the range for RANGE_STAGES) when the work folder has no
# time of the stage: a fresh folder. cuda: the lab PC with the RTX 3060, the larger value of the full runs of m1113
# (4K 60 fps, 8758 s) and of the iPhone video (range 4362 s). cpu: Basic Rough with no GPU on the lab PC (i7-11800H,
# software decode, journal E327), the larger value of the same two videos; the other stages on the CPU have no
# measurement (null: the app uses the computer check). mps: no table (the app uses the computer check).
DEFAULT_RATES = {
    "cuda": {"media": 0.0565, "audio": 0.0053, "image": 0.0127, "court": 0.1787, "court2": 0.0576, "ball": 1.537,
             "netmask": 0.132, "netband": 0.0084, "flights": 0.0979, "pose": 0.1414, "rallies": 0.0003,
             "winners": 0.0005},
    "cpu": {"media": 0.132, "audio": 0.0041, "image": 0.130, "rallies": 0.0005},
}


def default_rate(name):
    """A166: the seconds of the stage name for each second of video on this device, or None."""
    import platform_cfg
    return DEFAULT_RATES.get(platform_cfg.device(), {}).get(name)


def video_length(d, work, video):
    """The seconds of the video as the run counts them (lab.video_seconds of the media files), else from ffprobe."""
    import lab
    if os.path.exists(os.path.join(work, "pts.npy")) or os.path.exists(os.path.join(work, "kf_times.csv")):
        try:
            return lab.video_seconds(work)
        except Exception:
            pass
    import platform_cfg
    r = subprocess.run([platform_cfg.tool("ffprobe"), "-v", "error", "-show_entries", "format=duration", "-of", "json",
                        video], capture_output=True, text=True)
    return int(float(json.loads(r.stdout or "{}").get("format", {}).get("duration", 0)))


def earlier_span(work, n):
    """The seconds of the range of the run that made the range stages of the cache: the range in result.json, else
    the full video (a result of before A81, or no result)."""
    try:
        res = json.load(open(os.path.join(work, "result.json")))
    except (OSError, ValueError):
        return n
    rng = res.get("range")
    return (rng[1] - rng[0]) if rng else n


def plan(a, d=None):
    """Prints the plan of a run with the arguments a (--video, --work, --settings, --force) and returns its lines as
    dicts. d: the module detect (main gives its own module)."""
    if d is None:
        import detect as d
    d.READ_ONLY = True
    work = os.path.abspath(a.work)
    W = lambda *p: os.path.join(work, *p)
    cfg = d.run_settings(a.settings)
    d.KEYS_FILE = W("stage_keys.json")              # prep10_key finds the work folder by it (READ_ONLY: no write)
    if os.path.exists(d.KEYS_FILE) and not a.force:
        d.STAGE_KEYS.update(json.load(open(d.KEYS_FILE)))
    try:
        times = json.load(open(W("stage_times.json")))
    except (OSError, ValueError):
        times = {}
    if os.path.isdir(work):
        d.check_video(work, a.video)                # another video in the work folder: the run stops, so the plan too
    d.VIDEO.update(d.video_format(a.video))
    if not a.force and os.path.isdir(work):
        d.auto_adopt(work)
    weights, passes = d.ball_weights(cfg), d.ball_passes(cfg)
    lines, runs = [], set()
    ratio = [1.0]
    guess = {}                    # A165: the estimate of a stage with no time in the work folder (pose_device rates)
    n = video_length(d, work, a.video)
    d.RANGE = d.match_range(cfg.get("range"), n)
    span = (d.RANGE[1] - d.RANGE[0]) if d.RANGE is not None else n
    ratio[0] = span / max(1.0, earlier_span(work, n))

    def seconds(name, run, share=1.0, base=None):
        if not run:
            return 0.0
        t = times.get(base or name)
        if t is None:
            g = guess.get(base or name)
            if g is not None:
                return round(g * share, 1)
            rate = default_rate(base or name)             # A166: a fresh folder
            if rate is None:
                return None
            return round(rate * share * (span if name in RANGE_STAGES else n), 1)
        return round(t * share * (ratio[0] if name in RANGE_STAGES else 1.0), 1)

    def put(name, state, reason, after=None, sec=None):
        row = {"stage": name, "step": STEP[name], "state": state, "reason": reason, "after": after, "seconds": sec}
        lines.append(row)
        if state in ("rerun", "missing"):
            runs.add(name)
        d.say("@plan", json.dumps(row))

    def judge(name, outputs, key, follows=()):
        """A keyed stage: the rule of stage() (must_run), or a stage before it in follows that runs. True if it runs."""
        after = next((f for f in follows if f in runs), None)
        have = all(os.path.exists(o) for o in outputs)
        run = d.must_run(name, outputs, a.force, key) or after is not None
        if not run:
            put(name, "valid", "cache", sec=0.0)
            return False
        reason = "force" if a.force else "nofile" if not have else "follows" if after else "key"
        if key is not None:
            d.STAGE_KEYS[name] = key                 # as stage(): the stages after it see the key of now
        put(name, "rerun" if have else "missing", reason, after if reason == "follows" else None, seconds(name, True))
        return True

    def none(names, reason):
        for s in names:
            put(s, "none", reason, sec=0.0)

    # ---- media, audio, image (main: the same order; the side processes use the same keys)
    judge("media", [W("audio.flac"), W("kf_times.csv"), W("kf.done"), W("pts.npy")], d.stage_key("media"))
    import pose_device                               # A165: the measured rates of the pose stages on this device
    guess["pose"] = pose_device.pose_seconds(n)
    if cfg.get("pose10"):
        guess["pose10"] = pose_device.dense_seconds(n)
    judge("audio", [W("feat_audio.npy"), W("feat_mel.npy")], d.stage_key("audio"))
    if cfg.get("rows"):                              # the clips of the basic detection: no rally model reads the image features
        none(["image"], "rows")
    else:
        judge("image", [W("feat_dino.npy")], d.stage_key("image"))
    ball_ok = bool(cfg["ballPass"])
    if not ball_ok:
        none(["court", "court2", "ball", "netmask", "netband", "flights", "netevents", "wasbf", "pose"], "noBall")
    else:
        # ---- court
        court_runs = judge("court", [W("court_track.json")], d.stage_key("court"))
        problem = None if court_runs else d.court_problem(W("court_track.json"))
        if problem:
            none(["court2", "ball", "netmask", "netband", "flights", "netevents", "wasbf", "pose"], "courtProblem")
            ball_ok = False
        else:
            judge("court2", [W("court_track_refined.json")], d.stage_key("court2", files=[W("court_track.json")]),
                  follows=("court",))
    if ball_ok:
        # ---- ball. The ball tag has the bytes of court.json: a court stage that writes court.json (none there, or the
        # court.json of a court stage that did not end, A129) gives a new tag.
        import lab
        writes = court_runs and (a.force or not os.path.exists(W("court.json")) or os.path.exists(W(d.COURT_EARLY)))
        tag = lab.BLOB_TAG = d.ball_tag(weights, passes, n, work)
        blob = lab.blob_file(work, *d.ball_window(n))
        if writes:
            have = os.path.exists(blob)
            put("ball", "rerun" if have else "missing", "follows", "court", seconds("ball", True))
        elif a.force:
            put("ball", "rerun" if os.path.exists(blob) else "missing", "force", sec=seconds("ball", True))
        elif os.path.exists(blob):
            put("ball", "valid", "cache", sec=0.0)
        elif d.cut_source(work, blob, weights, passes, n, a.force) is not None:
            put("ball", "valid", "cut", sec=CUT_S)
        else:
            import glob
            other = glob.glob(glob.escape(work) + os.sep + "wasb_*_k2.npy")
            put("ball", "rerun" if other else "missing", "key" if other else "nofile", sec=seconds("ball", True))
        net_on = bool(cfg["netBand"])
        if net_on:
            mask = W("net_band_mask.npz")
            if "ball" in runs:                       # the ball stage writes the masks (main: made)
                d.STAGE_KEYS["netmask"] = d.netmask_key(tag)
                put("netmask", "rerun" if os.path.exists(mask) else "missing", "follows", "ball", 0.0)
            else:
                judge("netmask", [mask], d.netmask_key(tag))
            judge("netband", [W("net_band.npz")], d.STAGE_KEYS["netmask"] + "_" + d.code_key("netband"))
        else:
            none(["netmask", "netband"], "netOff")
        # ---- flights (A45: three parts, each with its own key; a part runs with each part after it)
        court_files = [W("court_track.json"), W("court_track_refined.json")]
        nb_key = d.STAGE_KEYS.get("netband") if net_on else None
        d.adopt_flight_parts(work, tag, cfg["courtTrack"], court_files, nb_key)
        keys = d.flight_keys(tag, cfg["courtTrack"], court_files + [W("hits.npy")], nb_key)   # E368: the audio hits
        todo = d.flight_parts_to_run(work, keys, a.force)
        after = next((s for s in ("court", "court2") if s in runs), None)
        names = [p for p, _, _ in d.FLIGHT_PARTS]
        total = sum(d.FLIGHT_PART_SHARE.get(p, 0.01) for p in names)
        first = 0 if after is not None else names.index(todo[0]) if todo else len(names)   # the first part that runs
        for i, (p, _, outs) in enumerate(d.FLIGHT_PARTS):
            share = d.FLIGHT_PART_SHARE.get(p, 0.01) / total
            have = all(os.path.exists(W(o)) for o in outs)
            if p not in todo and after is None:
                put(p, "valid", "cache", sec=0.0)
                continue
            if a.force:
                why, by = "force", None
            elif not have:
                why, by = "nofile", None
            elif i > first:
                why, by = "follows", names[first]
            elif after is not None:
                why, by = "follows", after
            else:
                why, by = "key", None
            d.STAGE_KEYS[p] = keys[p]                        # as run_flight_parts
            put(p, "rerun" if have else "missing", why, by, seconds(p, True, share, "flights"))
        # ---- pose
        judge("pose", [W("pose.npy")], d.pose_key())
    # ---- rallies and winners: in each run
    put("rallies", "rerun", "always", sec=seconds("rallies", True))
    # ---- pose10 (A140): a row only when the setting is on. The plan cannot know the rally windows of the run: it
    # compares the base of the key (detect.pose10_base); a stage that the base keeps is valid.
    if ball_ok and cfg.get("pose10"):
        import pose_dense
        if not (pose_dense.available() or pose_device.dense_ok()):       # A165: also the path with no NVIDIA GPU
            none(["pose10"], "noGpu")
        else:
            out = W("pose10.npy")
            have, base = os.path.exists(out), d.pose10_base(cfg)
            if have and not a.force and str(d.STAGE_KEYS.get("pose10", "")).split("_")[0] == base:
                put("pose10", "valid", "cache", sec=0.0)
            else:
                put("pose10", "rerun" if have else "missing", "force" if a.force else "key" if have else "nofile",
                    sec=seconds("pose10", True))
    if ball_ok:
        put("winners", "rerun", "always", sec=seconds("winners", True))
    else:
        none(["winners"], "noBall" if not cfg["ballPass"] else "courtProblem")
    known = [r["seconds"] for r in lines if r["seconds"] is not None]
    end = {"videoSeconds": n, "range": None if d.RANGE is None else list(d.RANGE), "seconds": round(sum(known), 1),
           "unknown": [r["stage"] for r in lines if r["seconds"] is None]}
    d.say("@plan-end", json.dumps(end))
    return lines
