"""Automatic point detection for one video with no marks (the entry of the app integration,
docs/auto-analysis/app-integration.md). The app starts this script as an external process.

Stages (each one is skipped when its output is in the work folder, so a stopped run continues):
  media     audio, one keyframe for each second, frame times           (prep.py, frame_times.py)
  audio     audio and mel features                                      (feat_audio.py, feat_mel.py)
  image     DINOv2 features of the keyframes                            (feat_dino.py)
  court     court model each 60 s                                       (court_track.py)
  ball      ball detection on all frames, the slow stage                (ball_wasb.py)
  flights   3D flights and the ball features                            (ball_full.py, feat_wasb.py)
  pose      player poses on the keyframes                               (pose_extract.py)
  rallies   rally model, short points from serve events                 (rally_model.py, chain.py)
  pose10    A140: player poses at 10 fps in the rally windows; setting pose10, off by default (pose_dense.py)
  winners   winner, server end, fault candidate, end changes, decoder   (chain.py, match_decode.py)
Settings (JSON file, all optional):
  ballPass     true: all stages. false: no ball, no pose: only the rally boundaries (fast)
  threshold    rally probability threshold, default 0.5 (lower = more rallies)
  shortPoints  true: add short points (ace, double fault) from serve events. Default false: only about 30 % of them
               are real points (E61)
  ballPasses, ballWeights, chain, endModel, courtTrack: see main()
  pose10Chain  A140: true: the chain flips the winner when pose10 shows that the other player hit the deciding shot
               (shot_chain.POSE10). Default false, not in result.json "settings" unless the file sets it.
  pose10       A140: true: the pose10 stage (NVIDIA GPU only; else a warning and no stage). Default false, and not in
               result.json "settings" unless the file sets it.
  rows         the file result.json of the basic detection of the app (given_rows.py): the clips, the servers, the serve
               sides and the possible points come from it, and the run adds the winners, the shots and the faults. No
               image stage and no rally model. The chain adds, removes and moves no clip. "possible" of result.json
               has the possible points with the values of a second pass of the chain. One video file and singles only.
               Not in the defaults: a run without this setting is the run of before.
  parallel     A129: true (default, not in result.json "settings" unless the file sets it): side processes run
               audio, image, pose and the court stages beside the ball stage (detect_side.py). false: one stage
               after the other, as before. Both give the same result.json.
               A132: a side process starts only with enough free memory (detect_side.admit_plan), else its
               stages run in the main process; "always" (lab, to measure the memory needs): no such check.
The run reads no lab environment variable (LAB_ENV): a setting replaces each one (G12).
Cache (G12): video.json holds the identity of the video of the work folder; a work folder of another video stops
the run. The ball file name has the weights, the passes and a key of the code; stage_keys.json holds the key of
the inputs of each keyed stage, and a stage runs again when its key changes. Item 16 (E117): the key of a stage that
reads the files of an earlier stage (audio, image, court, pose: media) has the key of that stage.
Output: <work>/result.json. "warnings" lists each fallback of the run (G13). An exception after the rally stage
gives a partial result ("partial": true, the rallies that are ready, a warning) and no error. Lines on stdout that
start with "@" are for the app:
  @stage <name> start | @stage <name> done <seconds> | @stage <name> skip
  @progress <name> <0..1> | @result <file> | @overlay <file> | @warning <text> | @error <text>
Adoption of an old ball file (G12, E52): the ball stage takes hours. A ball file of a run before G12 has an old name,
so a new run makes it again. The operator can state the weights and passes of that file:
  python detect.py --adopt-ball <old file> --weights <file in the weights folder> --passes <dim or ""> --video <file> --work <folder>
The command checks the video identity, the time line and the frame range of the file, copies it to the
new name, and writes the adoption to stage_keys.json ("ballAdopted"). The old file stays. A later run gives a warning
that the ball candidates come from the adopted file. There is no automatic reuse.
Usage: python detect.py --video <file> --work <folder> [--settings <json file>] [--force]
"""
import argparse, json, os, sys, threading, time, traceback

MID = "job"
STAGE_S = {}
STAGE_KEYS = {}           # G12: the key of the inputs of each keyed stage (stage_keys.json of the work folder)
KEYS_FILE = None
READ_ONLY = False         # A152: detect.py --plan writes nothing (save_keys, save_times, check_video)
MACHINE = None            # A134 (a): machine.probe at the run start (result.json "machine")
RUN_MIN = None            # A134 (e): the length of the video in minutes, for the disk check (None: no check)
LEVEL = 0                 # A134 (b): the safety level of this try (BANANASHOT_LEVEL from detect_guard.py, E340)
SMALL_BATCH, SMALL_THREADS = 8, 2   # A134 level 1: the image stage batches (feat_dino: 32 pictures, 6 threads)
FAILED_STAGE = None       # A134 (b): the stage that did not end in the try before (BANANASHOT_FAILED_STAGE)
CPU_STAGES = []           # A134 (b): the stages that ran on the CPU at level 2 (result.json "recovery")
TIMES_FILE = None         # stage_times.json of the work folder (main sets it)
# A129 (detect_side.py): a reader thread of the side processes also writes the keys and the times. LOCK makes each
# write one complete file. SIDE_KEYS and SIDE_S hold what a side process reported; the main thread moves them into
# STAGE_KEYS and STAGE_S at the place of the serial order (side_move), so the key order of result.json stays.
LOCK = threading.RLock()
SIDE_KEYS, SIDE_S = {}, {}
PLACED = set()            # A129: the stages that got a placeholder (None) in STAGE_KEYS and STAGE_S at the launch
FALLBACK = {}             # A132: stage -> why the main process ran it, not a side process (result.json parallelFallback)
MISSING = object()
HERE = os.path.dirname(os.path.abspath(__file__))
# G12: the lab switches of the chain. An app run does not read them from the environment: an inherited value made
# a result with no record of it. The settings ballPasses, ballWeights, chain, endModel and courtTrack replace the
# ones that the app can change; the run computes the ball file tag (BLOB_TAG); the others keep the lab default.
LAB_ENV = ("BALL_PASSES", "BALL_WEIGHTS", "CHAIN", "END_MODEL", "COURT_TRACK", "BLOB_TAG", "BALL_TAG", "EV_TAG",
           "FULLFLIGHTS", "FPS_ADAPT", "SERVE_FILTER", "FAR_FAULT_M", "SELECT_TRIM", "TURN", "LEN_TIME", "OUT_LINE",
           "NET_NEAR", "CONT_GAP", "CONT_M", "CHAIN_NET_STOP", "SERVE_PRIOR_KEEP", "SERVE_PRIOR_WIDE",
           "SERVE_PRIOR_SPLIT", "RETURN_REAL_START", "SERVE_DOWN_IMAGE")    # and each CHAIN_* switch of shot_chain.py


def say(*a):
    print(*a, flush=True)


# A148 (the user, 2026-12-09, item 8: steady progress bars): "@progress" lines of the long stages with no lines of their
# own (the court windows, the pose frames, the flights parts). Only the main process of an app run says them (main()
# sets APP_PROGRESS): a side process (A129) must not move the stage of the app.
APP_PROGRESS = False


def progress_say(name, step=0.005):
    """A function f(done, total) that says "@progress <name> <part>" when the part grew by step or more (A148). The part
    stays below 1: the "@stage ... done" line ends the stage."""
    last = [-1.0]

    def f(done, total):
        if not APP_PROGRESS or total <= 0:
            return
        part = min(0.999, done / total)
        if part - last[0] >= step:
            last[0] = part
            say("@progress %s %.3f" % (name, part))
    return f


# The drift and best3 steps of the court stage (court_track.drift, court_track.best3) had no line: on the Oksana run
# (2026-12-29) the drift step took 15.9 min with no line, and the guard stops a run after detect_guard.HARD_S s (60 min)
# with no line. alive_say gives these steps one line each ALIVE_S s at most.
ALIVE_S = 30


def alive_say(name, every=ALIVE_S, clock=time.monotonic):
    """A function f(part) for a long step with no line of its own: each `every` s at most one line, with the largest
    part so far (below 1). In the main process of an app run: "@progress <name> <part>". The app has no stage and no
    sub-stage of this name, so its bars do not change (they do not go back). Else (a lab run, a side process):
    "court_track <name> <part>", a line for run.log and the guard only."""
    last, top = [clock()], [0.0]

    def f(part):
        top[0] = max(top[0], min(0.999, part))
        now = clock()
        if now - last[0] < every:
            return
        last[0] = now
        say(("@progress %s %.3f" if APP_PROGRESS else "court_track %s %.3f") % (name, top[0]))
    return f


def court_alive(court_track, n):
    """Wraps the functions of court_track that the drift step and the best3 step call for each sub-window or window
    (drift_fit, drift_edge, best3_dts, best3_refine; only the ones that the module has), so that each call can say an
    alive_say line. The results do not change. The wrap is here, not in court_track.py, so that the court key does not
    change. Gives the original functions (name -> function) for the restore."""
    orig = {k: getattr(court_track, k) for k in ("drift_fit", "drift_edge", "best3_dts", "best3_refine")
            if hasattr(court_track, k)}
    drift, best3 = alive_say("drift"), alive_say("best3")
    span = max(1, n)

    def drift_fit(mid, n_run):
        f = orig["drift_fit"](mid, n_run)

        def sub_fit(s, cands):
            r = f(s, cands)
            # the forward pass in time order to 0.95, then the backward pass ("next") from the end to 0.999
            drift(0.95 + 0.049 * (1 - s / span) if "next" in cands else 0.95 * s / span)
            return r
        return sub_fit

    def drift_edge(mid, n_run):
        f = orig["drift_edge"](mid, n_run)

        def edge_fit(s, H):
            r = f(s, H)
            drift(0.95 * s / span)
            return r
        return edge_fit

    def best3_dts(mid, t0, t1, n_run):
        r = orig["best3_dts"](mid, t0, t1, n_run)
        best3(t0 / span)
        return r

    def best3_refine(mid, n_run):
        f = orig["best3_refine"](mid, n_run)

        def refine_of(w, m):
            r = f(w, m)
            best3(w["t0"] / span)
            return r
        return refine_of
    for k, fn in (("drift_fit", drift_fit), ("drift_edge", drift_edge), ("best3_dts", best3_dts),
                  ("best3_refine", best3_refine)):
        if k in orig:
            setattr(court_track, k, fn)
    return orig


def save_keys():
    """Writes stage_keys.json: STAGE_KEYS and the keys that a side process reported (A129), with no placeholder."""
    if READ_ONLY:
        return
    with LOCK:
        data = {k: v for k, v in {**STAGE_KEYS, **SIDE_KEYS}.items() if v is not None}
        with open(KEYS_FILE, "w") as f:
            json.dump(data, f, indent=1)


def save_times():
    """Writes stage_times.json (STAGE_S and the times of the side processes, A129)."""
    if READ_ONLY:
        return
    with LOCK:
        data = {k: v for k, v in {**STAGE_S, **SIDE_S}.items() if v is not None}
        with open(TIMES_FILE, "w") as f:
            json.dump(data, f)


def must_run(name, outputs, force=False, key=None):
    """The rule of stage(): True if one of the output files is missing, or if key is not the key of the last run."""
    return force or not ((key is None or STAGE_KEYS.get(name) == key) and all(os.path.exists(o) for o in outputs))


def stage(name, outputs, fn, force=False, key=None):
    """Runs fn if one of the output files is missing, or if key (the key of its inputs) is not the key of the last
    run (G12). Records the run time."""
    if not must_run(name, outputs, force, key):
        say("@stage", name, "skip")
        return
    disk_stop(name)
    say("@stage", name, "start")
    t = time.time()
    fault(name, os.environ.get("BANANASHOT_FAULT", ""))
    if LEVEL == 2 and name == FAILED_STAGE:
        on_cpu(name, fn)
    else:
        fn()
    with LOCK:
        STAGE_S[name] = round(time.time() - t, 1)
        if key is not None:
            STAGE_KEYS[name] = key
    if key is not None:
        save_keys()
    say("@stage", name, "done", STAGE_S[name])


def disk_stop(name):
    """A134 (e): raises machine.DiskFull with the code of the stop when the free disk of the work folder is too little
    for the stage name (None: the rest of the run, at its start); run.log gets the text. No check before main knows the
    work folder and the length of the video."""
    if RUN_MIN is None or KEYS_FILE is None:
        return
    import machine
    stop = machine.disk_check(os.path.dirname(KEYS_FILE), name, RUN_MIN)
    if stop:
        say(stop[0])
        raise machine.DiskFull(stop[1])


def video_minutes(path):
    """A134 (e): the length of the video in minutes (ffprobe), or None."""
    try:
        import subprocess, platform_cfg
        r = subprocess.run([platform_cfg.tool("ffprobe"), "-v", "error", "-show_entries", "format=duration", "-of",
                            "csv=p=0", path], capture_output=True, text=True, timeout=60)
        return float(r.stdout.strip()) / 60
    except Exception:
        return None


def error_text(e):
    """The text of the "@error" line of an exception. A134 (e): a disk stop gives only its code (the app shows a
    catalog text for it)."""
    import machine
    if isinstance(e, machine.DiskFull):
        return str(e)
    return f"{type(e).__name__}: {e}".replace("\n", " ")


def fault(name, spec):
    """A134 (f), E340: a test fault (a test flag, not a lab setting). spec "<stage>:<kind>[:<last level>]" from
    BANANASHOT_FAULT: at the start of that stage, while the safety level is not above the last level (default 0, so the
    next try of the guard runs well), the fault comes. Kinds: oom (a MemoryError), device (a CUDA error text), crash (a
    native access violation: no Python error, no line), hang (no line and no CPU, as a frozen GPU driver)."""
    part = spec.split(":")
    if len(part) < 2 or part[0] != name or LEVEL > int(part[2] if len(part) > 2 else 0):
        return
    say(f"fault test: {part[1]} in the stage {name} (safety level {LEVEL})")
    if part[1] == "oom":
        raise MemoryError("CUDA out of memory (fault test)")
    if part[1] == "device":
        raise RuntimeError("CUDA error: an illegal memory access was encountered (fault test)")
    if part[1] == "crash":                  # the exit of a native crash (ctypes on Windows turns a real one into OSError)
        sys.stdout.flush()
        if os.name == "nt":
            import ctypes
            k32 = ctypes.windll.kernel32
            k32.TerminateProcess(ctypes.c_void_p(k32.GetCurrentProcess()), 0xC0000005)
        import signal
        os.kill(os.getpid(), signal.SIGSEGV)
    if part[1] == "hang":
        while True:
            time.sleep(3600)
    raise ValueError(f"BANANASHOT_FAULT: no fault kind {part[1]!r} (oom, device, crash, hang)")


def on_cpu(name, fn):
    """A134 level 2: the stage that did not end in the try before runs on the CPU (torch and onnxruntime). Its key stays
    (the manager, 2026-12-10: the output is valid in the cache; the device goes to result.json "recovery"). The decode
    stays: it is in the key of the ball stage."""
    import platform_cfg
    saved = {k: platform_cfg._cache.get(k) for k in ("device", "ort")}
    platform_cfg._cache.update(device="cpu", ort="cpu")
    say(f"recovery: the stage {name} runs on the CPU (safety level 2)")
    CPU_STAGES.append(name)
    try:
        fn()
    finally:
        for k, v in saved.items():
            if v is None:
                platform_cfg._cache.pop(k, None)
            else:
                platform_cfg._cache[k] = v


def recovery(work):
    """A134: result.json "recovery" after a try of the guard on a level over 0: the level, the stages on the CPU and the
    tries before (recover.json of detect_guard.py). None at level 0."""
    if LEVEL == 0:
        return None
    try:
        rec = json.load(open(os.path.join(work, "recover.json"), encoding="utf-8"))
    except Exception:
        rec = {}
    out = {"level": LEVEL, "failedStage": FAILED_STAGE, "cpuStages": list(CPU_STAGES), "tries": rec.get("tries", [])}
    if rec.get("startLevel"):                          # the guard started on the level kept for this computer
        out["startLevel"] = rec["startLevel"]
    return out


def side_record(name, seconds, key):
    """A129: a side process reported the stage name as done (a reader thread). The key and the time go to the files at
    once (a stopped run then keeps the stage); the main thread moves them into STAGE_KEYS and STAGE_S (side_move). The
    court stage: then the marker of an early court.json goes (the court stage is complete)."""
    with LOCK:
        SIDE_S[name] = seconds
        if key is not None:
            SIDE_KEYS[name] = key
    save_keys()
    save_times()
    if name == "court":
        early = os.path.join(os.path.dirname(KEYS_FILE), COURT_EARLY)
        if os.path.exists(early):
            os.remove(early)


def side_move(names):
    """A129: moves the keys and times that the side processes reported for names into STAGE_KEYS and STAGE_S (the
    main thread, at the place of the serial order). A placeholder of a stage that did not run goes."""
    with LOCK:
        for name in names:
            if name in SIDE_KEYS:
                STAGE_KEYS[name] = SIDE_KEYS.pop(name)
            elif name in PLACED and STAGE_KEYS.get(name, MISSING) is None:
                del STAGE_KEYS[name]
            if name in SIDE_S:
                STAGE_S[name] = SIDE_S.pop(name)
            elif name in PLACED and STAGE_S.get(name, MISSING) is None:
                del STAGE_S[name]
            PLACED.discard(name)
    save_keys()
    save_times()


# ---- the stage bodies (A129: the same code in the main process and in a side process)

def stage_audio():
    import feat_audio, feat_mel
    feat_audio.run(MID)
    feat_mel.run(MID)


def small_batches(batches, level):
    """A134 level 1: feat_dino.batches with SMALL_BATCH pictures and SMALL_THREADS loader threads (less GPU and commit
    memory). Level 0: batches as it is (the same output). The key stays: a batch size changes no picture, but on the GPU
    the last bits of a feature can differ (as for the CPU stages of level 2)."""
    if level < 1:
        return batches
    import functools
    return functools.partial(batches, size=SMALL_BATCH, threads=SMALL_THREADS)


def stage_image():
    import platform_cfg, timm, feat_dino
    model = platform_cfg.to_device(timm.create_model(DINO_MODEL, pretrained=True, img_size=(feat_dino.H, feat_dino.W))).eval()
    before = feat_dino.batches
    feat_dino.batches = small_batches(before, LEVEL)
    try:
        feat_dino.run(MID, model)
    finally:
        feat_dino.batches = before
    del model
    platform_cfg.empty_cache()


def stage_pose():
    import glob, lab, pose_extract, pose_device     # lab: the progress lines of the main process (A148)
    dev = pose_device.device()                       # A165: cuda, mps, dml (DirectML) or cpu; with CUDA as before
    det, ps = pose_device.models(dev)
    say(f"pose: the models run on {dev}")
    if APP_PROGRESS:      # A148: the progress of the frames, from the calls of the person detector (one for each tile)
        det = counted_calls(det, len(glob.glob(os.path.join(lab.mdir(MID), "kf", "*.jpg"))), progress_say("pose"),
                            lambda img: len(pose_extract.tiles(img.shape[1], img.shape[0])))
    pose_extract.run(MID, det, ps)


def stage_pose10(work, a, cfg, seg, warn):
    """A140: the pose10 stage (pose_dense.py) with the rally windows seg. With an NVIDIA GPU: NVDEC and CUDA (as
    before). A165: else the software decode with the pictures of cuda_scale and the pose model on pose_device.device(),
    when pose_device.dense_ok(); else a warning and no stage. An error: a warning; the winners stage then has no
    pose10. warn: the warning function of main (G13)."""
    import pose_dense, pose_device
    video, tick = os.path.abspath(a.video), progress_say("pose10")
    if pose_dense.available():
        run = lambda: pose_dense.run(work, video, seg, tick=tick)
    elif pose_device.dense_ok():
        say(f"pose10: software decode, the pose model on {pose_device.device()}")
        run = lambda: pose_device.run_dense(work, video, seg, tick=tick)
    else:
        warn("The setting pose10 needs a GPU for the pose model. The run has no 10 fps player poses.")
        return
    try:
        stage("pose10", [os.path.join(work, "pose10.npy")], run, a.force, pose10_key(cfg, seg))
    except Exception as e:
        traceback.print_exc()
        warn(f"No 10 fps player poses ({type(e).__name__}: {e}).")


def counted_calls(fn, total, tick, per_frame):
    """A148: fn with a count of its calls; tick(frames, total) after each call. per_frame(first argument of the first
    call) is the count of calls for each frame (pose_extract.detect calls the detector once for each tile, and the first
    tile is the full frame). The calls and their results do not change."""
    seen = {"calls": 0, "per": None}

    def call(img, *args, **kw):
        if seen["per"] is None:
            seen["per"] = max(1, per_frame(img))
        seen["calls"] += 1
        tick(seen["calls"] / seen["per"], total)
        return fn(img, *args, **kw)
    return call


def stage_court2(work):
    # E26: the paint centre of each line at sub-pixel accuracy. ball_events.court_windows uses the result
    # only when the first model has a clear fault at the far end (E26f).
    # A152: a progress line after each refined window (main process only; the iPhone run of 2026-12-09: 319 s with no
    # line). The wrap is here, not in court_refine.py, so that the court2 key does not change.
    import court_refine
    orig = court_refine.refine
    if APP_PROGRESS:
        track = json.load(open(os.path.join(work, "court_track.json")))
        total, done, tick = max(1, sum(1 for w in track if w.get("ok", True))), [0], progress_say("court2")

        def counted(*args, **kw):
            r = orig(*args, **kw)
            done[0] += 1
            tick(done[0], total)
            return r
        court_refine.refine = counted
    try:
        court_refine.run(work, log=False)
    finally:
        court_refine.refine = orig


def court2_warning(e):
    return f"No refined court model ({type(e).__name__}: {e}). The ground points use the first court model."


# A129: the marker of a court.json that a side process wrote before the end of its court stage (court_body, early).
# A run that stops before the end of that court stage leaves it; the next run then removes that court.json when the
# court stage runs again (court_early), so that court_track starts as in a run that did not stop.
COURT_EARLY = "court_early.txt"


def write_court_json(work, m, early=False):
    """court.json: the H and the cost of the court window m (court_body). early (A129): first the marker COURT_EARLY."""
    if early:
        with open(os.path.join(work, COURT_EARLY), "w") as f:
            f.write("A129: court.json of a court stage that is not complete\n")
    tmp = os.path.join(work, "court.json.tmp")
    with open(tmp, "w") as f:
        json.dump({"H": m["H"], "chamfer_px": max(1.0, m["cost"])}, f)
    os.replace(tmp, os.path.join(work, "court.json"))


def court_marker_off(work):
    """A132: the court stage ended in the main process (a fallback): court.json is complete, so its marker goes."""
    f = os.path.join(work, COURT_EARLY)
    if os.path.exists(f):
        os.remove(f)


def court_early(work, court_runs):
    """A129: removes the marker COURT_EARLY of an earlier run, and its court.json when the court stage runs again."""
    f = os.path.join(work, COURT_EARLY)
    if os.path.exists(f):
        if court_runs and os.path.exists(os.path.join(work, "court.json")):
            os.remove(os.path.join(work, "court.json"))
        os.remove(f)


def court_body(work, n, write_json, on_ready=None):
    """The court stage: court_track.run, then court.json (the ok window nearest to the middle of the video) if
    write_json. court.json is an input of the ball tag (the crop of the ball stage). A new court key (a code change)
    must not force a ball run (item 13): an existing court.json stays; --force makes it again. court_track starts from
    it, so each court run starts from the same court.
    on_ready (A129, a side process): court.json is written as soon as its window is final (detect_side.court_pick), then
    on_ready() is called; the ball stage of the main process can start. The file is the same as at the end."""
    import court_track
    picked = []
    orig = court_track.fit_window
    tick = progress_say("court")     # A148: one window each court_track.STEP s (main process only)
    fitted = [0]

    def counted(mid, t0, n_run, start, ref_cost, one=False, prev_how=None):
        r = orig(mid, t0, n_run, start, ref_cost, one, prev_how)
        fitted[0] += 1
        tick(fitted[0], -(-n_run // court_track.STEP))
        return r
    if on_ready is not None and write_json:
        import detect_side
        known = {}

        def fit(mid, t0, n_run, start, ref_cost, one=False, prev_how=None):
            r = orig(mid, t0, n_run, start, ref_cost, one, prev_how)
            c2, _, chk, ok, _ = r
            # the window as court_track.run puts it into the track (A80: a model with no camera is not ok)
            known[t0 // court_track.STEP] = {"t0": t0, "ok": bool(ok and court_track.has_camera(c2)), "cost": float(chk),
                                             "H": court_track.to_H(c2).tolist()}
            if not picked:
                m = detect_side.court_pick(known, -(-n_run // court_track.STEP), court_track.STEP, n / 2,
                                           court_track.TRUST, court_track.BEST3)
                if m is not None:
                    write_court_json(work, m, early=True)
                    picked.append(m)
                    on_ready()
            return r
        court_track.fit_window = fit
    elif APP_PROGRESS:
        court_track.fit_window = counted
    alive = court_alive(court_track, n)
    try:
        tr = court_track.run(MID)
    finally:
        court_track.fit_window = orig
        for k, fn in alive.items():
            setattr(court_track, k, fn)
    ok = [w for w in (tr or []) if w["ok"]]
    if ok and write_json and not picked:
        m = min(ok, key=lambda w: abs(w["t0"] - n / 2))
        write_court_json(work, m, early=on_ready is not None)
        if on_ready is not None:
            on_ready()


def run_side(a):
    """A129: a side process (detect_side.py) of the run with the work folder a.work: runs the stages of the job file
    a.side and prints "@side" lines. The main process decided which stages run (the cache rule) and gave their keys;
    only court2 decides here (its key has the bytes of court_track.json of this run)."""
    import detect_side
    detect_side.child_setup(say)                    # first: the parent watch and the heartbeat (also during imports)
    job = json.load(open(a.side, encoding="utf-8"))
    work = os.path.abspath(a.work)
    if {"audio", "image", "pose"} & set(job["stages"]):
        import platform_cfg, torch                  # torch before ONNX Runtime (CUDA libraries)
    import lab                                      # A132: the court side process does not load torch (0.7 GB less)
    lab.MATCHES[MID] = {"id": MID, "video": os.path.abspath(a.video)}
    lab.mdir = lambda m, _o=lab.mdir: work if m == MID else _o(m)
    W = lambda *p: os.path.join(work, *p)
    keys, cur = job["keys"], "side"

    def run(name, fn, key):
        say("@side", name, "start")
        t = time.time()
        fn()
        say("@side", name, "done", round(time.time() - t, 1), key or "-")
    try:
        for cur in job["stages"]:
            if cur == "audio":
                run(cur, stage_audio, keys["audio"])
            elif cur == "image":
                run(cur, stage_image, keys["image"])
            elif cur == "pose":
                # the court stage decides (no pose after a court problem)
                if detect_side.wait_command(a.side) == "pose":
                    run(cur, stage_pose, keys["pose"])
                else:
                    say("@side pose notrun")
            elif cur == "court":
                run(cur, lambda: court_body(work, job["n"], job["courtJson"], on_ready=lambda: say("@side court ready")),
                    keys["court"])
            elif cur == "court2":
                if court_problem(W("court_track.json")):
                    say("@side court2 notrun")
                    continue
                key = stage_key("court2", files=[W("court_track.json")])
                if not (job["force"] or job.get("court2Recorded") != key or not os.path.exists(W("court_track_refined.json"))):
                    say("@side court2 skip")
                    continue
                try:
                    run(cur, lambda: stage_court2(work), key)
                except Exception as e:              # the first model stays
                    if detect_side.is_memory_error(type(e).__name__, f"{e}"):
                        raise                       # A132: not a court2 failure: the main process runs court2 again
                    traceback.print_exc()
                    say("@side court2 failed", court2_warning(e))
    except Exception as e:
        traceback.print_exc()
        say("@side error", cur, type(e).__name__, f"{e}".replace("\n", " "))
        sys.stdout.flush()
        os._exit(1)


def content_key(*parts, files=()):
    """8 hex digits of SHA-1 over the parts and the bytes of the files (line ends of a text file do not count)."""
    import hashlib
    h = hashlib.sha1()
    for p in parts:
        h.update(repr(p).encode() + b"\0")
    for f in files:
        b = open(f, "rb").read() if os.path.exists(f) else b"-"
        h.update(b.replace(b"\r\n", b"\n") + b"\0")
    return h.hexdigest()[:8]


def video_id(path):
    """The identity of a video file: SHA-1 of its size (decimal text), its first MiB and its last MiB. The app names
    the work folder with the first 8 hex digits (DetectRunner.workName)."""
    import hashlib
    size = os.path.getsize(path)
    h = hashlib.sha1(str(size).encode())
    with open(path, "rb") as f:
        h.update(f.read(1 << 20))
        if size > 1 << 20:
            f.seek(max(1 << 20, size - (1 << 20)))
            h.update(f.read(1 << 20))
    return h.hexdigest()


def check_video(work, video):
    """Stops the run if the work folder has the files of another video. A work folder with no record gets one."""
    vid, f = video_id(video), os.path.join(work, "video.json")
    if os.path.exists(f):
        old = json.load(open(f))
        if old.get("id") != vid:
            raise RuntimeError(f"The work folder {work} has the files of another video ({old.get('video')}). "
                               "Use another work folder.")
    elif not READ_ONLY:
        json.dump({"id": vid, "video": os.path.abspath(video), "size": os.path.getsize(video)}, open(f, "w"), indent=1)
    return vid


# Item 13 (decision 90f2389d). The stages media, audio, court, court2 and flights: the key has the import closure of
# the entry modules (code_closure.files; A39: only the modules that the run can use, code_closure.reach). The ball and pose stages (1 h and more): a hand list, and test_code_closure
# fails when their closure gets a module that is not in the list or on its "no effect" list.
FLIGHTS_ENTRIES = ("ball_full", "net_events", "feat_wasb")
STAGE_ENTRIES = {"media": ("prep", "frame_times"), "audio": ("feat_audio", "feat_mel"), "court": ("court_track",),
                 "court2": ("court_refine",), "flights": FLIGHTS_ENTRIES, "netband": ("net_band",)}
BALL_CODE_OLD = ("ball_wasb.py", "wasb_hrnet.py")          # the ball tag before item 13 (adopt_keys)
BALL_CODE = BALL_CODE_OLD + ("burst_ball.py", "cuda_scale.py", "platform_cfg.py")
# E200: a video with more than 8 bits also has decode10.py in its ball tag (ball_tag). decode10.frames is a copy of
# ball_wasb.frames with the 10-bit fix: put the fix into ball_wasb.py at its next change that changes the tag anyway.
BALL_CODE_10BIT = ("decode10.py",)
# E345: the CPU path (cuda_scale with no CUDA decode) now scales the 10-bit samples of a video with more than 8 bits,
# and flips a video with a 180 degree tag after the scale, as the GPU chain does. cuda_scale.py is pinned in the keys
# (code_closure.KEY_PIN); these parts go into the ball tag and the media key of those cases only, so their old
# outputs run again and no other key changes.
CPU10_PART, CPUROT_PART = "cpu10", "cpurot"


def cpu10(bits=None, rot=None):
    """The E345 key parts of a run with no CUDA decode: CPU10_PART for more than 8 bits, CPUROT_PART for a video with a
    rotation fix (rotation.FLIP). () for a run with a CUDA decode, and for an 8-bit video with no tag."""
    import platform_cfg, rotation
    bits = VIDEO["bits"] if bits is None else bits
    rot = VIDEO.get("rotation", 0) if rot is None else rot
    if platform_cfg.decode() == "cuda":
        return ()
    return ((CPU10_PART,) if bits > 8 else ()) + ((CPUROT_PART,) if rot in rotation.FLIP else ())
POSE_CODE = ("pose_extract.py", "platform_cfg.py")         # pose_extract.py has the URLs of the pose models
# A140: the pose10 stage (pose_dense.py). A hand list, as for pose: feat_players uses lab only for its own run().
POSE10_CODE = ("pose_dense.py", "feat_players.py", "pose_extract.py", "platform_cfg.py")
# A140: the inputs of the rally windows that the plan can know (pose10_base). The windows themselves are in the key
# of the run (pose10_key); the plan compares only the base, so a change of the rally model file alone is not seen
# by the plan (the run then makes pose10.npy again).
POSE10_WINDOW_CODE = ("chain.py", "rally_model.py")
# A142: the players stage (feat_players.py: the per-second player features of the rally model "ballpl"). A hand list:
# feat_players reads pose.npy, court.json and the frame times (lab.py).
PLAYERS_CODE = ("feat_players.py", "lab.py")
# Item 16 (E117): the image stage (feat_dino.npy, DINO features of the 1 fps pictures). A hand list, as for pose:
# feat_dino uses lab only for the path of the work folder (test_code_closure). The model name is a part of the key.
IMAGE_CODE = ("feat_dino.py", "platform_cfg.py")
DINO_MODEL = "vit_small_patch14_dinov2.lvd142m"
# Item 16 (E117): the stages that read the files of an earlier stage get its recorded key in their key. Without it,
# new pictures or new audio of the media stage left the old features in place. The value: the earlier stage and the
# files of it that the stage reads (adopt_keys and auto_adopt: each output must be newer than each of these files;
# item 16b: a media run after the stage gives newer media files).
# court2 and flights have the bytes of court_track.json in their key, so they follow a court run.
UPSTREAM = {"audio": ("media", ("audio.flac",)), "image": ("media", ("kf.done", "kf_times.csv")),
            "court": ("media", ("kf.done", "kf_times.csv")), "pose": ("media", ("kf.done", "kf_times.csv"))}
# Item 6 (b): level 1 of the net band (net_band_mask.py: the masks of the moved pixels, a decode of the candidate
# windows, about 40 % of a video). A hand list: ball_wasb and its imports are in the ball tag.
NETMASK_CODE = ("net_band_mask.py",)
# The code files of the flights key before item 13 (a hand list; adopt_keys)
FLIGHTS_CODE_OLD = ("ball_full.py", "ball_3d.py", "ball_bounce.py", "ball_events.py", "ball_tracks.py", "net_events.py",
                    "net_lab.py", "feat_wasb.py", "frame_times.py", "court_refine.py")


def code_key(name, *parts, files=()):
    """The key of a stage with an import-closure key: the parts, the input files, and the code of STAGE_ENTRIES[name]."""
    import code_closure
    return content_key(*parts, files=list(files) + code_closure.files(*STAGE_ENTRIES[name]))


# A45 (S2, E204): the flights stage in three parts, each with its own key. Before, one key had the code of all three
# (FLIGHTS_ENTRIES), so a serve_ball.py change (only feat_wasb uses it) also made the ball flights again (about 1340 s
# of 1399 s on m1116). Each key has the key of the part before it, so a part runs again with each part after it.
# The netband key is a part of the net events key (ball_full does not read the net band).
FLIGHT_PARTS = (("flights", "ball_full", ("fullflights_s0.35.json",)), ("netevents", "net_events", ("net_events.json",)),
                ("wasbf", "feat_wasb", ("feat_wasb.npy", "feat_wasbf.npy")))


def flight_keys(tag, court_track, court_files, netband=None, folder=HERE):
    """{part: key} of the three parts of the flights stage (A45). folder: the code (a test can give a copy)."""
    import code_closure
    k1 = tag + "_" + content_key(court_track, files=list(court_files) + code_closure.files("ball_full", folder=folder))
    k2 = content_key(k1, netband or "", files=code_closure.files("net_events", folder=folder))
    k3 = content_key(k2, files=code_closure.files("feat_wasb", folder=folder))
    return {"flights": k1, "netevents": k2, "wasbf": k3}


def one_flights_key(tag, court_track, court_files, netband=None, folder=HERE):
    """The one key of the flights stage before A45 (A39 formula: the code of ball_full, net_events and feat_wasb)."""
    import code_closure
    k = tag + "_" + content_key(court_track, files=list(court_files) + code_closure.files(*FLIGHTS_ENTRIES, folder=folder))
    return k + "_nb" + netband if netband else k


def flight_parts_to_run(work, keys, force=False):
    """The parts that run (A45): from the first part with a new key or a missing output, that part and each after it."""
    names = [p for p, _, _ in FLIGHT_PARTS]
    for i, (n, _, outs) in enumerate(FLIGHT_PARTS):
        if force or STAGE_KEYS.get(n) != keys[n] or not all(os.path.exists(os.path.join(work, o)) for o in outs):
            return names[i:]
    return []


def adopt_flight_parts(work, tag, court_track, court_files, netband=None, folder=HERE):
    """A45: a folder with the one flights key of before A45 that is the key of now gets the three part keys (the same
    code and inputs, so no part runs). True if it adopted."""
    if "netevents" in STAGE_KEYS or not STAGE_KEYS.get("flights"):
        return False
    if STAGE_KEYS["flights"] != one_flights_key(tag, court_track, court_files, netband, folder):
        return False
    if not all(os.path.exists(os.path.join(work, o)) for _, _, outs in FLIGHT_PARTS for o in outs):
        return False
    old = STAGE_KEYS["flights"]
    STAGE_KEYS.update(flight_keys(tag, court_track, court_files, netband, folder))
    STAGE_KEYS["flightsSplit"] = {"from": old, "time": time.strftime("%Y-%m-%dT%H:%M:%S")}
    if KEYS_FILE:
        save_keys()
    return True


FLIGHT_PART_SHARE = {"flights": 0.87, "netevents": 0.13}      # A148: the parts of the flights stage (E312 times)


def refilled(frames, want, warn, free=None, wait_s=5.0, tries=2):
    """E341: the frames function of the netmask fill-in (net_band_mask.fill_in), with a count for each window. A window
    that gives fewer pictures than want(start, dur) (the check_decode rule) is decoded again: `tries` times on the GPU,
    then one time on the CPU path (platform_cfg.decode "software": the cuda_scale path of the same module). Each try
    gives only the pictures after the ones that the window already has, so the mask writer gets each picture once. A
    good decode is not changed (the same pictures, the same bytes): the netmask key stays. A window that stays short
    gives a warning; the run goes on (a mask with a gap is better than no run). free(): called before each try (the
    torch cache: a CUDA decoder context needs GPU memory; the resumed iPhone run of 2026-12-10 had cuCtxCreate
    CUDA_ERROR_OUT_OF_MEMORY)."""
    import platform_cfg

    def on_cpu(*a, **k):
        saved = platform_cfg._cache.get("decode")
        platform_cfg._cache["decode"] = "software"
        try:
            yield from frames(*a, **k)
        finally:
            if saved is None:
                platform_cfg._cache.pop("decode", None)
            else:
                platform_cfg._cache["decode"] = saved

    def wrapped(mid, start, dur, *a, **k):
        need = want(start, dur)
        enough = lambda n: n >= 0.9 * need - 3
        got = 0
        for fr in frames(mid, start, dur, *a, **k):
            got += 1
            yield fr
        for i, fn in enumerate([frames] * tries + [on_cpu]):
            if enough(got):
                return
            say(f"decode: the window {start:.1f} s to {start + dur:.1f} s gave {got} pictures of about {need:.0f}: "
                f"try {i + 2} ({'GPU' if fn is frames else 'CPU'})")
            if free is not None:
                free()
            time.sleep(wait_s)
            n = 0
            for fr in fn(mid, start, dur, *a, **k):
                n += 1
                if n > got:
                    got += 1
                    yield fr
        if not enough(got):
            warn(f"The net mask decode gave {got} pictures of about {need:.0f} ({start:.0f} s to {start + dur:.0f} s "
                 f"of the video), also after {tries + 1} more tries. The net band has a gap there. See the ffmpeg lines "
                 f"in run.log.")
    return wrapped


class counted_fits:
    """A152 fix (the resumed iPhone run of 2026-12-10: the flights part fitted 146 chunks in 253 s with no line): calls
    on_part(part of the chunks that ended) after each chunk fit of ball_full. Main process only, and a wrap here, not in
    ball_full.py, so the flights key and the output do not change. The pool path: the results of ProcessPoolExecutor.map
    come in the order of the chunks; the path with no pool: ball_full.fit_one. The wrap of fit_one keeps its name, so a
    pool still pickles ball_full.fit_one (a worker imports ball_full and gets the original)."""

    def __init__(self, on_part):
        self.on_part = on_part

    def __enter__(self):
        import concurrent.futures, ball_full
        self.saved = (ball_full.fit_chunks, ball_full.fit_one, concurrent.futures.ProcessPoolExecutor)
        orig_chunks, orig_one, orig_pool = self.saved
        state = {"n": 1, "done": 0}

        def tick():
            state["done"] += 1
            self.on_part(min(1.0, state["done"] / state["n"]))

        def fit_chunks(mid, jobs, *a, **k):
            state.update(n=max(1, len(jobs)), done=0)
            return orig_chunks(mid, jobs, *a, **k)

        def fit_one(job):
            r = orig_one(job)
            tick()
            return r
        fit_one.__module__, fit_one.__name__, fit_one.__qualname__ = orig_one.__module__, orig_one.__name__, orig_one.__qualname__

        class Pool(orig_pool):
            def map(self, fn, *iterables, **kw):
                for r in super().map(fn, *iterables, **kw):
                    tick()
                    yield r
        ball_full.fit_chunks, ball_full.fit_one, concurrent.futures.ProcessPoolExecutor = fit_chunks, fit_one, Pool
        return self

    def __exit__(self, *exc):
        import concurrent.futures, ball_full
        ball_full.fit_chunks, ball_full.fit_one, concurrent.futures.ProcessPoolExecutor = self.saved
        return False


def run_flight_parts(work, keys, fns, force=False):
    """Runs the parts of flight_parts_to_run with fns[part] and records the key of each part after it. The app sees one
    stage "flights" (DetectStage.FLIGHTS); the run time of each part is only in run.log (the app adds the values of
    stageSeconds, so a part time there would count twice)."""
    todo = flight_parts_to_run(work, keys, force)
    if not todo:
        say("@stage", "flights", "skip")
        return todo
    # E356: the start line names the parts that run ("@stage flights start wasbf"): a reader can tell a run of the light
    # part wasbf alone (under 1 s) from a run of the heavy parts (bench.heavy_start). The app reads only the first two words.
    say("@stage", "flights", "start", *todo)
    t = time.time()
    # A148: a progress line after each part, by the part times of E312 (flights 290 s, netevents 43 s, wasbf 0.2 s)
    share = {n: FLIGHT_PART_SHARE.get(n, 0.01) for n in todo}
    tick, done = progress_say("flights", step=0.0), 0.0
    total = sum(share.values())
    for n in todo:
        t1 = time.time()
        if n == "flights":                            # A152 fix: a line after the chunk fits (the long part)
            with counted_fits(lambda part, d=done: tick(d + share["flights"] * part, total)):
                fns[n]()
        else:
            fns[n]()
        STAGE_KEYS[n] = keys[n]
        if KEYS_FILE:
            save_keys()
        say(f"flights part {n} done {time.time() - t1:.1f} s")
        done += share[n]
        if n != todo[-1]:
            tick(done, total)
    STAGE_S["flights"] = round(time.time() - t, 1)
    say("@stage", "flights", "done", STAGE_S["flights"])
    return todo


def up(name):
    """Item 16: the parts of the key of a stage from the recorded key of the stage before it (UPSTREAM); () = none."""
    return (UPSTREAM[name][0] + "=" + str(STAGE_KEYS.get(UPSTREAM[name][0])),) if name in UPSTREAM else ()


def rotation_key(rot=None):
    """A74: the extra key parts and files of a video with a rotation fix (rotation.py); ((), []) for each other video,
    so its keys stay the keys of before. rot: the tag (None: VIDEO of this run)."""
    import rotation
    rot = VIDEO.get("rotation", 0) if rot is None else rot
    parts = rotation.key_parts(rot)
    return parts, ([os.path.join(HERE, "rotation.py")] if parts else [])


def prep10_key(bits=None, work=None):
    """M2-I11: the extra media key parts and files of a video with more than 8 bits on the 1 fps CUDA path (kf.fps1
    in the work folder, written by prep.media before the decode); ((), []) for each other video, so its key stays the
    key of before. A first run records the media key again after prep (main): the path is then known."""
    import prep10
    bits = VIDEO["bits"] if bits is None else bits
    work = (os.path.dirname(KEYS_FILE) if KEYS_FILE else None) if work is None else work
    if bits <= 8 or not work or not os.path.exists(os.path.join(work, "kf.fps1")):
        return (), []
    return prep10.key_parts(bits), [os.path.join(HERE, "prep10.py")]


def stage_key(name, files=()):
    """The key of now of the stage name (item 16: with the key of the stage before it). files: input files (court2).
    A74: the media key of a video with a rotation fix also has rotation_key (the stages after it follow with up)."""
    if name == "media":
        parts, rfiles = rotation_key()
        p10, f10 = prep10_key()                     # M2-I11: () for each video that is not on the failing path
        parts, rfiles = parts + p10 + cpu10(), rfiles + f10           # E345: () for each run with a CUDA decode
        if parts:
            return code_key(name, *up(name), *parts, files=list(files) + rfiles)
    if name == "pose":
        return content_key(*up(name), files=[os.path.join(HERE, f) for f in POSE_CODE])
    if name == "image":
        return content_key(DINO_MODEL, *up(name), files=[os.path.join(HERE, f) for f in IMAGE_CODE])
    return code_key(name, *up(name), files=files)


def old_key(name, files=()):
    """The key of the stage name before item 16 (no key of the stage before it; the image stage had no key)."""
    if name == "pose":
        return content_key(files=[os.path.join(HERE, f) for f in POSE_CODE])
    return None if name == "image" else code_key(name, files=files)


def pose_key():
    return stage_key("pose")


def pose10_base(cfg):
    """A140: the part of the pose10 key that the plan can know: the code, the pose key (pose.npy gives the boxes), the
    flights key (the rally model reads the flights) and the settings and the code of the rally windows."""
    parts = (pose_key(), STAGE_KEYS.get("wasbf"), cfg.get("threshold"), cfg.get("shortPoints"), cfg.get("range"),
             cfg.get("chain"))
    if os.environ.get("POSE_COURT_TIME") == "1":          # pose_dense.POSE_COURT_TIME: the court track chooses the players
        parts += ("poseCourtTime", STAGE_KEYS.get("court"), STAGE_KEYS.get("court2"))
    return content_key(*parts, files=[os.path.join(HERE, f) for f in POSE10_CODE + POSE10_WINDOW_CODE])


def pose10_key(cfg, seg):
    """A140: the key of the pose10 stage: pose10_base and the rally windows of this run."""
    return pose10_base(cfg) + "_" + content_key([(round(a, 2), round(b, 2)) for a, b, _ in seg])


def players_key():
    """A142: the key of the players stage: the pose key, the court key (court.json) and PLAYERS_CODE."""
    return content_key(pose_key(), "court=" + str(STAGE_KEYS.get("court")), files=[os.path.join(HERE, f) for f in PLAYERS_CODE])


def lines_key():
    """A190: the key of the lines stage: the court and court2 keys and the code of court_lines (its import closure). No
    other stage has court_lines.py in its key, so the stage does not make the stages of a project stale."""
    import code_closure
    return content_key("court=" + str(STAGE_KEYS.get("court")), "court2=" + str(STAGE_KEYS.get("court2")),
                       files=code_closure.files("court_lines"))


def stage_lines(work, force):
    """A190 (E414): court_lines.json, the width of each court line measured on the video (court_lines.measure; a few
    seconds). A light stage after the court stages with its own key (lines_key). A failure does not stop the run: the
    file gets the default widths and the error, the log gets a line, and the next run tries again (no key). Returns
    True when the widths are measured (or the measure of before is good)."""
    import court_lines
    out = os.path.join(work, "court_lines.json")
    try:
        stage("lines", [out], lambda: court_lines.write(work, out), force, lines_key())
        return True
    except Exception as e:
        traceback.print_exc()
        text = f"{type(e).__name__}: {e}"
        court_lines.write_defaults(out, text)
        say(f"court lines: no measure ({text}); the line widths are the defaults")
        return False


def stage_players(work, a, warn):
    """A142: feat_players.npy for the rally model "ballpl". Returns False (with a warning) when it cannot be made: the
    run then uses the model "ball"."""
    import feat_players
    if not (os.path.exists(os.path.join(work, "pose.npy")) and os.path.exists(os.path.join(work, "court.json"))):
        warn("No player positions for the rally model (no player poses or no court), so the run uses the rally model "
             "without them.")
        return False
    try:
        stage("players", [os.path.join(work, "feat_players.npy")], lambda: feat_players.run(MID), a.force, players_key())
        return True
    except Exception as e:
        traceback.print_exc()
        warn(f"No player positions for the rally model ({type(e).__name__}: {e}), so the run uses the rally model "
             "without them.")
        return False


def rally_key(model_name):
    """G12 (E192): the key of the rallies stage: the name and the bytes of the rally model file. The stage always
    runs; the key records in stage_keys.json and result.json which model made the rallies (a new model file gives a
    new key). A37: with rally_model.SEEDS > 1, all the seed files and the seed count; SEEDS 1 gives the old key."""
    import rally_model
    f = rally_model.path(model_name)
    pl = ("players=" + str(STAGE_KEYS.get("players")),) if rally_model.uses_players(model_name) else ()     # A142
    if rally_model.SEEDS <= 1:
        return content_key(os.path.basename(f), *pl, files=[f])
    return content_key(os.path.basename(f) + f"+seeds{rally_model.SEEDS}", *pl, files=rally_model.model_files(model_name))


def netmask_key(tag):
    """The key of net_band_mask.npz: the ball tag (the pictures and the time line of the ball stage) and NETMASK_CODE."""
    return tag + "_" + content_key(files=[os.path.join(HERE, f) for f in NETMASK_CODE])


RANGE = None     # A81: the match range of this run (start s, end s), or None for the full video (main sets it)


def match_range(value, n):
    """A81: the match range of the settings ("range": [start s, end s]) as whole seconds (start down, end up) inside
    0 to n. None for no range, and for a range that is the full video (the keys of before). A range of less than
    10 s is an error."""
    import math
    if not value:
        return None
    a, b = max(0, int(math.floor(float(value[0])))), min(int(n), int(math.ceil(float(value[1]))))
    if b - a < 10:
        raise RuntimeError(f"The match range {value[0]} s to {value[1]} s of the settings is shorter than 10 s "
                           f"(the video has {n} s).")
    return None if a == 0 and b >= n else (a, b)


def range_frames(pts, rng):
    """A81: the frames i0 to i1 (i1 not included) of the time line pts in the range rng; the full line for None. Frame
    i0 is frame 0 of the ball file of the range (as frame_times.times: the first frame at or after the start)."""
    import numpy as np
    if rng is None:
        return 0, len(pts)
    return int(np.searchsorted(pts, rng[0] - 1e-4)), int(np.searchsorted(pts, rng[1] - 1e-4))


def ball_window(n, rng=None):
    """A81: (start, dur) of the ball file: (0, n) with no range (the file of before), else the range."""
    rng = RANGE if rng is None else rng or None
    return (0, n) if rng is None else (rng[0], rng[1] - rng[0])


def cut_ball(full_file, blob, pts, rng):
    """A81: the ball file of the range from the ball file of a full-video run (60 fps time line): the rows of the
    frames in the range, frame 0 = the first frame of the range. The rows are the rows of a run on the range, except
    in the first frames (the detector sees frames in groups). Written to a temp name, then renamed."""
    import numpy as np
    d = np.load(full_file)
    i0, i1 = range_frames(pts, rng)
    out = d[(d[:, 0] >= i0) & (d[:, 0] < i1)].copy()
    out[:, 0] -= i0
    tmp = blob[:-4] + ".tmp.npy"
    np.save(tmp, out)
    os.replace(tmp, blob)
    return len(out)


def ball_tag(weights, passes, n, work, code=BALL_CODE, bits=None, rot=None, rng=None):
    """The tag of the ball file name (lab.BLOB_TAG): the weights, the passes, and a key of the inputs: the detector
    code, the weights bytes, the court model (the crop), the decode path and n. New weights or new code give a new
    file (G12). bits: the bits of the video (None: VIDEO of this run). E200: a video with more than 8 bits also has
    "<bits>bit" and decode10.py in the key; the tag of an 8-bit video is the tag of before. A74: a video with a
    rotation fix also has rotation_key (rot: the tag, None: VIDEO of this run); no change for the other videos.
    A81: a match range adds "r<start>-<end>" (rng: the range, None: RANGE of this run, False: the full video); no
    change with no range. The key of a cut file (cut_ball) is thus the key of its source file and the range."""
    import code_closure, platform_cfg
    bits = VIDEO["bits"] if bits is None else bits
    extra, code = ((f"{bits}bit",), tuple(code) + BALL_CODE_10BIT) if bits > 8 else ((), tuple(code))
    rparts, rfiles = rotation_key(rot)
    rparts += cpu10(bits, VIDEO.get("rotation", 0) if rot is None else rot)          # E345
    extra, code = extra + rparts, code + tuple(os.path.basename(f) for f in rfiles)
    rng = RANGE if rng is None else rng or None
    if rng is not None:
        extra += (f"r{rng[0]}-{rng[1]}",)
    return "_" + weights.split(".")[0] + ("_" + passes if passes else "") + "_" + content_key(
        weights, passes, n, platform_cfg.decode(), *extra, files=[code_closure.key_path(os.path.join(HERE, f)) for f in code] + [
                                                       os.path.join(platform_cfg.weights_dir(), weights), os.path.join(work, "court.json")])


# ---- E200 (G15): the format of the video. The ball decode of a video with more than 8 bits is decode10.frames.
VIDEO = {"bits": 8, "pixFmt": None, "transfer": None, "rotation": 0}   # the video of this run (main sets it)
HDR = {"arib-std-b67": "HLG", "smpte2084": "PQ"}           # the color transfers of HDR video


def bits_of(pix_fmt, raw=None):
    """The bits of a sample: ffprobe bits_per_raw_sample, else the number in the pixel format (yuv420p10le: 10,
    p010le: 10), else 8."""
    import re
    if str(raw).isdigit() and int(raw) > 0:
        return int(raw)
    m = re.search(r"p(\d+)(le|be)?$", pix_fmt or "") or re.search(r"(\d+)(le|be)$", pix_fmt or "")
    return int(m.group(1)) if m and int(m.group(1)) > 8 else 8


def video_format(path):
    """{"bits", "pixFmt", "transfer", "rotation"} of the first video stream (ffprobe). A74: "rotation" is the rotation
    tag (0, 90, 180 or 270, rotation.py)."""
    import subprocess, platform_cfg, rotation
    r = subprocess.run([platform_cfg.tool("ffprobe"), "-v", "error", "-select_streams", "v:0", "-show_entries",
                        "stream=pix_fmt,bits_per_raw_sample,color_transfer", "-of", "json", path],
                       capture_output=True, text=True)
    st = (json.loads(r.stdout or "{}").get("streams") or [{}])[0]
    return {"bits": bits_of(st.get("pix_fmt"), st.get("bits_per_raw_sample")), "pixFmt": st.get("pix_fmt"),
            "transfer": st.get("color_transfer"), "rotation": rotation.of(path, platform_cfg.tool("ffprobe"))}


def ball_decoder(bits):
    """The module of the ball decode: None for 8 bits (ball_wasb.frames, the code of before; decode10 is not
    imported), else decode10."""
    if bits <= 8:
        return None
    import decode10
    return decode10


class FfmpegLog:
    """G13 (E201): the stderr of the processes that the modules start with subprocess.Popen (no stderr given) goes
    to temp files, so that a short decode can quote the ffmpeg message. text() also copies it to stderr (run.log), as
    before. Only a module attribute changes for this run: the code of the modules and the ball tag stay."""

    def __init__(self, modules):
        import subprocess as sp
        self.sp, self.mods, self.files, self.procs = sp, list(modules), [], []
        # A74: the subprocess of each module as it is now: the module, or a rotation.Shim (a video with a rotation
        # tag). The shim of this log calls it, so the rotation fix stays in the ball stage.
        self.before = [(m, getattr(m, "subprocess", sp)) for m in self.mods]
        log = self

        class Shim:
            def __init__(self, base):
                self.base = base

            def __getattr__(self, k):
                return getattr(self.base, k)

            def Popen(self, *a, **kw):
                if kw.get("stderr") is None:
                    import tempfile
                    kw["stderr"] = tempfile.TemporaryFile()
                    log.files.append(kw["stderr"])
                p = self.base.Popen(*a, **kw)
                log.procs.append(p)
                return p
        for m, base in self.before:
            m.subprocess = Shim(base)

    def text(self):
        for p in self.procs:
            try:
                p.wait(timeout=10)
            except Exception:
                pass
        out = []
        for f in self.files:
            f.seek(0)
            out.append(f.read().decode("utf-8", "replace"))
            f.close()
        self.files, self.procs = [], []
        t = "".join(out)
        if t:
            sys.stderr.write(t)
            sys.stderr.flush()
        return t

    def close(self):
        """Copies the rest of the text to stderr and puts the subprocess module of each module back (always, also when
        the copy fails)."""
        try:
            self.text()
        finally:
            for m, base in self.before:
                m.subprocess = base


def check_decode(count, expected, text, ss, dur):
    """G13 (E201): a ball decode that gives no pictures, or far fewer than its window has, stops the run before a
    ball file is written. The error quotes the ffmpeg message (the lines with "error" or "invalid" first)."""
    if count >= 0.9 * expected - 3:
        return
    lines = [ln.strip() for ln in text.splitlines() if ln.strip()]
    key = [ln for ln in lines if "error" in ln.lower() or "invalid" in ln.lower()]
    quote = " | ".join((key or lines)[:3]) or "no message"
    raise RuntimeError(f"The ball decode gave {count} pictures of about {expected:.0f} ({ss:.0f} s to "
                       f"{ss + dur:.0f} s of the video), so no ball file is written. ffmpeg: {quote}")


def run_net_events(work, blob, band_file, warn):
    """The net events of the folder (net_events.run_folder). G13 (E201): a ball file with no rows (no ball
    candidate in the video) gives an empty net_events.json and a warning; run_folder needs at least one row."""
    import numpy as np
    if len(np.load(blob)) == 0:
        warn("The ball stage found no ball candidate in the video: no net events.")
        with open(os.path.join(work, "net_events.json"), "w") as f:
            json.dump({"about": "E16f net events (tools/auto-analysis/net_events.py)", "events": []}, f, indent=1)
        return
    import net_events
    # A81: with a match range, the lab path of net_lab.Source (the window of ball_full.WINDOWS, the folder lab.mdir)
    net_events.run_folder(work if RANGE is None else MID, band_file=band_file)


def adopt_ball(work, video, old, weights, passes):
    """E52: gives an old ball file (a run before G12) the name of the new cache key. The operator states the weights
    and the passes of the old file; the command checks what it can check. Returns the record of the adoption.
    Raises RuntimeError when a check fails. The new name is a copy; the old file stays."""
    import re, shutil
    import numpy as np
    import platform_cfg, lab
    passes = (passes or "").replace(",", "-").replace("+", "-")
    old = old if os.path.isabs(old) else os.path.join(work, old)
    if not os.path.isfile(old):
        raise RuntimeError(f"No ball file {old}.")
    for f in ("pts.npy", "kf_times.csv", "court.json"):
        if not os.path.exists(os.path.join(work, f)):
            raise RuntimeError(f"The work folder has no {f}: the media and court stages of the old run are not there.")
    if not os.path.exists(os.path.join(platform_cfg.weights_dir(), weights)):
        raise RuntimeError(f"The weights {weights} are not in {platform_cfg.weights_dir()}.")
    m = re.fullmatch(r"wasb_0_(\d+)_s0\.35.*_k2\.npy", os.path.basename(old))
    if not m:
        raise RuntimeError(f"{os.path.basename(old)} is not a ball file of a full run (wasb_0_<seconds>_s0.35..._k2.npy).")
    n_old, n = int(m.group(1)), lab.video_seconds(work)
    pts = np.load(os.path.join(work, "pts.npy"))
    if np.percentile(np.diff(pts), 90) >= 0.02 and not os.path.exists(os.path.join(work, "pts_video.npy")):
        # A video that is not 60 fps: the ball stage writes the 60 fps time line (pts.npy) and keeps the video times
        # in pts_video.npy. Without pts_video.npy the old ball stage did not end.
        raise RuntimeError("The video is not 60 fps and the work folder has no pts_video.npy: the old ball stage did not end.")
    d = np.load(old, mmap_mode="r")
    if d.ndim != 2 or d.shape[1] != 5 or len(d) == 0:
        raise RuntimeError(f"{os.path.basename(old)} has the shape {d.shape}, not (rows, 5).")
    fr = np.asarray(d[:, 0])
    if (np.diff(fr) < 0).any():
        raise RuntimeError(f"The frames of {os.path.basename(old)} are not in order.")
    last = float(fr[-1]) / 60.0                    # the detections are on the 60 fps time line
    if last > n + 1.0:
        raise RuntimeError(f"The last detection is at {last:.0f} s, after the end of the video ({n} s): another video.")
    if last < 0.8 * n:
        raise RuntimeError(f"The last detection is at {last:.0f} s of {n} s: the old ball stage did not end.")
    # The video must be the video of the work folder: its length against the frame times of the folder, then its
    # identity (video.json; a folder of a run before G12 has none and gets this video).
    import subprocess
    r = subprocess.run([platform_cfg.tool("ffprobe"), "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0",
                        video], capture_output=True, text=True)
    dur = float(r.stdout.strip() or "nan")
    vt = np.load(os.path.join(work, "pts_video.npy")) if os.path.exists(os.path.join(work, "pts_video.npy")) else pts
    if not abs(dur - float(vt[-1])) < 2.0:
        raise RuntimeError(f"The video is {dur:.1f} s long, but the frames of the work folder end at {float(vt[-1]):.1f} s: another video.")
    vid = check_video(work, video)
    lab.BLOB_TAG = ball_tag(weights, passes, n, work)
    new = lab.blob_file(work, 0, n)
    if os.path.exists(new):
        raise RuntimeError(f"{os.path.basename(new)} is already there: nothing to adopt.")
    # A copy, not a hard link: np.save truncates an existing path in place, so a later ball run that writes the new
    # name would also change the old file through a link (the lab scripts read the old file).
    shutil.copy2(old, new)
    rec = {"file": os.path.basename(new), "from": os.path.basename(old), "weights": weights, "passes": passes,
           "statedBy": "operator", "videoId": vid, "seconds": n, "oldSeconds": n_old,
           "lastDetectionS": round(last, 1), "time": time.strftime("%Y-%m-%dT%H:%M:%S")}
    keys_file = os.path.join(work, "stage_keys.json")
    keys = json.load(open(keys_file)) if os.path.exists(keys_file) else {}
    keys["ballAdopted"] = rec
    json.dump(keys, open(keys_file, "w"), indent=1)
    return rec



def git_changes(files, since):
    """The commits of this folder after the time since (s, a file time) that change one of the files, as text lines;
    None when git does not answer."""
    import subprocess
    try:
        r = subprocess.run(["git", "log", "--format=%h %cI %s", "--since=" + time.strftime("%Y-%m-%dT%H:%M:%S", time.localtime(since)),
                            "--"] + [os.path.join(HERE, f) for f in files], cwd=HERE, capture_output=True, text=True)
    except OSError:
        return None
    return None if r.returncode else [x for x in r.stdout.splitlines() if x]


def adopt_keys(work, weights, passes, n, court_track="", dry=False):
    """Item 13 (decision 90f2389d): a ball file of the tag before item 13 (BALL_CODE_OLD) gets the name of the new tag,
    and an existing pose.npy gets the pose key, only when git shows no change of the added code files after the file
    was made. The flights get the new key when their recorded key is the key before item 13 (the old ball tag, the old
    hand list, the court files of now), the ball file is adopted or current, and git shows no change of the files of
    the import closure after fullflights_s0.35.json was made. The media, audio, court and court2 stages had no key
    before item 13: they get the key of now when they have no recorded key, their outputs exist, and git shows no
    change of the files of their import closure after the newest output was made. Else the file is stale: the next
    run makes it again. Item 16 (E117): the audio, image, court and pose keys also have the recorded media key. A key
    of the formula before item 16 (old_key) gets the key of now when the media key is current and the outputs are
    newer than the media files that the stage reads; the image stage (no key before) also needs no git change of
    IMAGE_CODE. Each adopted stage notes its old key ("from"). The record of an earlier adoption stays ("earlier").
    dry: no copy and no write (a check). Returns {"ball": ..., "pose": ..., "media": ..., "audio": ..., "image": ...,
    "court": ..., "court2": ..., "flights": ...}."""
    import shutil
    import lab
    out, tag = {}, lab.BLOB_TAG
    try:
        old_tag = lab.BLOB_TAG = ball_tag(weights, passes, n, work, BALL_CODE_OLD)
        old = lab.blob_file(work, 0, n)
        new_tag = lab.BLOB_TAG = ball_tag(weights, passes, n, work)
        new = lab.blob_file(work, 0, n)
    finally:
        lab.BLOB_TAG = tag
    added = [f for f in BALL_CODE if f not in BALL_CODE_OLD]
    if os.path.exists(new):
        out["ball"] = {"state": "current", "file": os.path.basename(new)}
    elif not os.path.exists(old):
        out["ball"] = {"state": "none", "file": os.path.basename(old)}
    else:
        ch = git_changes(added, os.path.getmtime(old))
        if ch is None or ch:
            out["ball"] = {"state": "stale", "file": os.path.basename(old), "changes": ch if ch else "no git"}
        else:
            if not dry:
                shutil.copy2(old, new)             # a copy, not a link (E52)
            out["ball"] = {"state": "adopted", "file": os.path.basename(new), "from": os.path.basename(old)}
            rec = STAGE_KEYS.get("ballAdopted")
            if rec and rec.get("file") == os.path.basename(old):
                rec["file"] = os.path.basename(new)  # the E52 warning stays with the file under its new name
    import code_closure
    W = lambda f: os.path.join(work, f)
    stages = {"media": [W("audio.flac"), W("kf_times.csv"), W("kf.done"), W("pts.npy")],
              "audio": [W("feat_audio.npy"), W("feat_mel.npy")], "image": [W("feat_dino.npy")],
              "court": [W("court_track.json")], "court2": [W("court_track_refined.json")], "pose": [W("pose.npy")]}
    code = {"image": list(IMAGE_CODE), "pose": list(POSE_CODE)}
    for name, outputs in stages.items():            # in this order: media first (its key is a part of the others)
        files = [W("court_track.json")] if name == "court2" else ()
        key = stage_key(name, files)
        if STAGE_KEYS.get(name) == key:
            out[name] = {"state": "current"}
            continue
        if not all(os.path.exists(o) for o in outputs):
            out[name] = {"state": "none"}
            continue
        # Item 16: the media key must be current, and the outputs must be newer than the media files that they read.
        why = None
        if name in UPSTREAM:
            u, ufiles = UPSTREAM[name]
            if out.get(u, {}).get("state") not in ("current", "adopted"):
                why = f"the {u} stage is not current"
            elif min(os.path.getmtime(o) for o in outputs) < max(os.path.getmtime(W(f)) for f in ufiles if os.path.exists(W(f))):
                why = f"older than the {u} files ({', '.join(ufiles)})"
        old = old_key(name, files)
        if why is not None:
            out[name] = {"state": "stale", "changes": why}
        elif name in STAGE_KEYS and STAGE_KEYS[name] == old and old is not None:
            STAGE_KEYS[name] = key                   # item 16: the key formula grew; the code and the inputs are the same
            out[name] = {"state": "adopted", "from": f"key {old} (before item 16)"}
        elif name in STAGE_KEYS:
            out[name] = {"state": "stale", "changes": "the recorded key is not the key of now"}
        else:
            ch = git_changes(code.get(name) or [os.path.basename(f) for f in code_closure.files(*STAGE_ENTRIES[name])],
                             max(os.path.getmtime(o) for o in outputs))
            if ch is None or ch:
                out[name] = {"state": "stale", "changes": ch if ch else "no git"}
            else:
                STAGE_KEYS[name] = key
                out[name] = {"state": "adopted", "from": "no recorded key (git: no change of the code after the file)"}
    court = [W("court_track.json"), W("court_track_refined.json")]
    flights_old = old_tag + "_" + content_key(court_track, files=court + [os.path.join(HERE, f) for f in FLIGHTS_CODE_OLD])
    flights_new = new_tag + "_" + code_key("flights", court_track, files=court)
    full = W("fullflights_s0.35.json")
    if STAGE_KEYS.get("flights") == flights_new:
        out["flights"] = {"state": "current"}
    elif not os.path.exists(full) or STAGE_KEYS.get("flights") != flights_old:
        out["flights"] = {"state": "none" if not os.path.exists(full) else "stale",
                          "changes": None if not os.path.exists(full) else "the recorded key is not the key before item 13"}
    elif out["ball"]["state"] not in ("adopted", "current"):
        out["flights"] = {"state": "stale", "changes": "the ball file is not adopted"}
    else:
        ch = git_changes([os.path.basename(f) for f in code_closure.files(*FLIGHTS_ENTRIES)], os.path.getmtime(full))
        if ch is None or ch:
            out["flights"] = {"state": "stale", "changes": ch if ch else "no git"}
        else:
            STAGE_KEYS["flights"] = flights_new
            out["flights"] = {"state": "adopted"}
    rec = dict(out, time=time.strftime("%Y-%m-%dT%H:%M:%S"))
    if "keysAdopted" in STAGE_KEYS:
        rec["earlier"] = STAGE_KEYS["keysAdopted"]     # item 16: the record of the adoption before this one stays
    STAGE_KEYS["keysAdopted"] = rec
    if not dry:
        save_keys()
    return out


AUTO_OUTPUTS = {"audio": ("feat_audio.npy", "feat_mel.npy"), "image": ("feat_dino.npy",), "court": ("court_track.json",),
                "pose": ("pose.npy",)}


def auto_adopt(work):
    """Item 16b (E118): a work folder of a run before item 16 keeps its files with no git check. A stage of UPSTREAM gets
    the key of now, with no run, when the media key in stage_keys.json is the media key of now, its outputs are
    newer than the media files that it reads, and its recorded key is its key before item 16 of the code of now
    (old_key). The image stage had no key before item 16 (it ran only when feat_dino.npy was missing): with no recorded
    key it is kept on the same media and picture test. In all other cases the stage runs as before. Writes a note
    ("automatic") into keysAdopted. Returns {stage: note} of the adopted stages."""
    W = lambda f: os.path.join(work, f)
    if STAGE_KEYS.get("media") is None or STAGE_KEYS["media"] != stage_key("media"):
        return {}
    done = {}
    for name, (u, ufiles) in UPSTREAM.items():
        outputs = [W(f) for f in AUTO_OUTPUTS[name]]
        rec, old = STAGE_KEYS.get(name), old_key(name)
        if rec == stage_key(name) or not all(os.path.exists(o) for o in outputs):
            continue
        if not (rec == old if old is not None else rec is None):
            continue
        if min(os.path.getmtime(o) for o in outputs) < max(os.path.getmtime(W(f)) for f in ufiles if os.path.exists(W(f))):
            continue
        STAGE_KEYS[name] = stage_key(name)
        done[name] = {"state": "adopted", "how": "automatic",
                      "from": f"key {old} (before item 16)" if old is not None else "no recorded key (before item 16)"}
    if done:
        rec = dict(done, time=time.strftime("%Y-%m-%dT%H:%M:%S"))
        if "keysAdopted" in STAGE_KEYS:
            rec["earlier"] = STAGE_KEYS["keysAdopted"]
        STAGE_KEYS["keysAdopted"] = rec
        save_keys()
    return done


# Item 17 (E119): the ball pass in parts, so that a stopped run continues after the last complete part. ball_wasb.run
# gives the model groups of 3 * stride frames, and each group is independent: a part that starts on a group bound
# gives the same rows as the one pass (no overlap; measured in E119). With the net band on, each part also writes
# the masks of its pictures (mask_part), and a join gives the mask file of the one pass.
PART_S = 600.0                  # s of video in each part


def ball_plan(n, fps, pts=None, part_s=PART_S, rng=None):
    """The parts of the ball pass: [(f0, f1, ss, dur)]. f0, f1: the frames of the ball file (60 fps frames of the
    video); f1 None = to the end. ss, dur: the decode window (s) of ball_wasb.run. The first part starts at 0 s, and
    the last part ends at n s, as the one pass. Measured (E119, frame checksums): ffmpeg -ss is in the time of the
    stream (pts, not pts - pts[0]); a seek to the middle of the frames f0 - 1 and f0 starts at f0. A video that is not
    60 fps (the fps filter of ball_wasb.FPS) is one part, as before item 17 (manager, option A): after a seek the
    filter starts at a frame that depends on the frame times near the seek, and with start_time it adds a frame at
    the end of the video (E119). So only the path with no fps filter continues after a stop.
    A81: rng = the match range (start s, end s): the frames are the frames of the range (frame 0 = the first frame
    at or after the start), the first part starts at the start, and the last part ends at the end."""
    if fps != 60:
        if rng is not None:
            return [(0, None, rng[0], rng[1] - rng[0])]
        return [(0, None, 0, n)]                              # the call of before item 17: run(MID, 0, n)
    i0, i1 = range_frames(pts, rng)
    end = n if rng is None else rng[1]
    total, step = i1 - i0, int(part_s * 60) // 6 * 6
    out, f0 = [], 0
    while True:
        f1 = f0 + step if f0 + step < total else None
        a = i0 + f0
        ss = 0 if a == 0 else (float(pts[a - 1]) + float(pts[a])) / 2      # the seek starts at frame a (E119)
        out.append((f0, f1, ss, end - ss if f1 is None else float(pts[i0 + f1]) - ss + 1.0))
        if f1 is None:
            return out
        f0 = f1


def part_file(blob, f0, f1):
    """The file of a part: the name of the ball file (with its tag) and the frame range."""
    return f"{blob[:-4]}.part{f0}-{'end' if f1 is None else f1}.npy"


def mask_part(blob, f0, f1):
    """The net band masks of a part (net_band_mask.MaskWriter.save): the name of the ball part and ".mask.npz"."""
    return part_file(blob, f0, f1)[:-4] + ".mask.npz"


def clean_parts(blob):
    """Deletes the part files (ball and masks) of other ball tags and the temp files of a stopped write (they are
    never used)."""
    import glob
    for f in glob.glob(os.path.join(os.path.dirname(blob), "wasb_*.part*")):
        if ".tmp." in os.path.basename(f) or not os.path.basename(f).startswith(os.path.basename(blob)[:-4] + ".part"):
            os.remove(f)


def ball_parts(blob, plan, run_part, extra=lambda f0, f1: []):
    """Runs the parts of plan that have no part file, and joins all parts. run_part(ss, dur, f0, f1) gives the rows
    of the decode window, frame 0 = its first frame. The rows at or after f1 - f0 are dropped (they belong to the next
    part). A part is written to a temp name and then renamed, so a stop during the write leaves no part file.
    extra(f0, f1): the other files of a part (the masks), which run_part writes; a part without them runs again.
    Returns (the joined rows, the part files)."""
    import numpy as np
    files = []
    for f0, f1, ss, dur in plan:
        p = part_file(blob, f0, f1)
        if not part_done(blob, f0, f1, extra):
            d = np.array(run_part(ss, dur, f0, f1), np.float32).reshape(-1, 5)
            if f1 is not None:
                d = d[d[:, 0] < f1 - f0]
            d[:, 0] += f0
            tmp = p[:-4] + ".tmp.npy"
            np.save(tmp, d)
            os.replace(tmp, p)
        files.append(p)
    return np.concatenate([np.load(p) for p in files]), files


def part_done(blob, f0, f1, extra=lambda f0, f1: []):
    """A part is done when its ball part file and its other files exist."""
    return all(os.path.exists(f) for f in [part_file(blob, f0, f1)] + list(extra(f0, f1)))


def court_problem(track_file):
    """A text if the court model of the video is missing or not plausible, else None. Plausible: the corners
    of the doubles court are not far outside the frame, and the near baseline is below the far baseline. The
    court detector was made for a camera high behind the court; from a low camera it can give a wrong model
    with a good fit cost (seen on a video of 2026-09-13)."""
    import numpy as np
    import court_auto
    if not os.path.exists(track_file):
        return "No tennis court found in the video."
    ok = [w for w in json.load(open(track_file)) if w["ok"]]
    if not ok:
        return "No tennis court found in the video."
    good = 0
    for w in ok:
        q = court_auto.to_img(np.array(w["H"]), court_auto.QUAD)        # near left, near right, far right, far left
        inside = (q[:, 0] > -1.5 * 1920).all() and (q[:, 0] < 2.5 * 1920).all() and (q[:, 1] > -0.2 * 1080).all() and (q[:, 1] < 2.0 * 1080).all()
        good += bool(inside and min(q[0, 1], q[1, 1]) > max(q[2, 1], q[3, 1]) + 100 and q[1, 0] > q[0, 0] and q[2, 0] > q[3, 0])
    if good < 0.7 * len(ok):
        return "The court model is not plausible (the camera position is different from the lab matches)."
    return None


def add_views(work, rallies, n):
    """Gives each rally a "view": a 1 fps picture that shows the two players, with their boxes in px of the picture
    ("near", "far": x1, y1, x2, y2). "second" is the second of the video, "picture" is the number k of the picture
    file kf/<k+1>.jpg (G2: k is not the second). The app shows this picture for the question "who is this player?".
    The second is the one where the pose detector is most sure of the two persons. A rally with no such picture
    gets no view."""
    import lab
    from server_end import near_far
    if not os.path.exists(os.path.join(work, "pose.npy")):
        return
    pose = lab.pose_by_second(work, n)
    kf = lab.kf_of_second(work, n)
    for r in rallies:
        best = None
        for s in range(max(0, int(r["start"])), min(n, int(r["end"]) + 1)):
            near, far = near_far(pose[s])
            if near is None or far is None:
                continue
            score = float(min(near[5], far[5]))
            if best is None or score > best[0]:
                best = (score, s, near, far)
        if best:
            box = lambda row: [round(float(v), 1) for v in row[1:5]]
            r["view"] = {"second": int(best[1]), "picture": int(kf[best[1]]), "near": box(best[2]), "far": box(best[3])}


def overlay_poses(work, min_box=0.3, min_point=0.3):
    """The body poses for overlay.json: one row for each person on each 1 fps keyframe,
    [t, x0, y0, ... x16, y16] with the 17 COCO keypoints in px. A keypoint with a low confidence is -1, -1."""
    import numpy as np
    import lab
    f = os.path.join(work, "pose.npy")
    if not os.path.exists(f):
        return []
    kt = lab.kf_times(work)                # the true time of each picture (also for a video with kf.fps1)
    rows = []
    for r in np.load(f):
        k = int(r[0])
        if r[5] < min_box or k >= len(kt):
            continue
        pts = r[6:].reshape(17, 3)
        row = [round(float(kt[k]), 3)]
        for x, y, c in pts:
            row += [int(round(float(x))), int(round(float(y)))] if c >= min_point else [-1, -1]
        rows.append(row)
    rows.sort(key=lambda row: row[0])
    return rows


def load_net_events(work):
    """The net events of the video (net_events.py, E16f): the moments at which the ball touches the net."""
    import net_events
    path = os.path.join(work, "net_events.json")
    if not os.path.exists(path):
        net_events.run_folder(work)
    return json.load(open(path))["events"]


def add_net_hits(out, net):
    """Adds "netHit" to each rally that ends with a ball into the net: time, end of the hitter, confidence of
    the touch and of the hitter, and "serve" (the net ball came less than 3 s after the rally start).
    The score model does not use it (E16g: the full chain became worse). It is a fact for the user."""
    import net_events, chain
    if chain.NETHIT != "0":                  # G7 (c), E146: the chain made netHit (chain.net_hit)
        return
    for r in out:
        h = net_events.winner_hint(net, r["end"], t_start=r["start"])
        if h:
            e = h["event"]
            r["netHit"] = {"t": e["t"], "hitterNear": bool(e["toFar"]), "conf": e["conf"], "dirConf": e["dirConf"],
                           "serve": bool(h["sinceStart"] is not None and h["sinceStart"] < 3.0)}


# CAMERA_DRAW: the curve of a flight in the overlay uses the camera of its fit (ball_3d.CAMERA_TIME), and follows the phone
# when it moves. 0 = the court model at the start of the flight, which is not the camera of the fit when the phone moves.
CAMERA_DRAW = os.environ.get("CAMERA_DRAW", os.environ.get("CAMERA_TIME", "1")) == "1"     # follows the fit, if it is not set
BALL_NEAR_PX = 25.0        # a detection is the ball of a flight if it is this near to the fitted path
# FIT_EDGE (S3, ball_links.fit_edge; held change of the manager, 2027-01-02): between the end of a flight and its event
# (at most 0.2 s), a find of the chosen path within 6 px of the curve is drawn as a ball place. S2's check: 18 of 20 in
# the pictures are the ball, 2 not sure, 0 wrong; bench v6 +2.0 points of coverage, 0 losses. Only the drawn ball
# changes. On by default; FIT_EDGE=0 gives the overlay of before.
FIT_EDGE = os.environ.get("FIT_EDGE", "1") == "1"


BALL_WEIGHTS = "ball_e38.pth"   # the default weights of the ball detector (E38)
RUN_DEFAULTS = {"ballPass": True, "threshold": 0.5, "shortPoints": False, "ballPasses": "dim", "ballWeights": BALL_WEIGHTS,
                "chain": True, "endModel": True, "courtTrack": "", "netBand": True, "range": None}


def run_settings(path=""):
    """The settings of a run: RUN_DEFAULTS and the settings file path ("" = none). A152: the run and the plan use it."""
    cfg = dict(RUN_DEFAULTS)
    if path:
        cfg.update(json.load(open(path, encoding="utf-8")))
    return cfg


def ball_weights(cfg):
    """The weights file of the ball detector of the settings cfg: ballWeights when the file is in the weights folder,
    else the WASB tennis weights (main then gives a warning)."""
    import platform_cfg
    w = cfg["ballWeights"]
    return w if w and os.path.exists(os.path.join(platform_cfg.weights_dir(), w)) else "wasb_tennis.pth.tar"


def ball_passes(cfg):
    """The passes of the ball tag of the settings cfg ("dim" or ""; "," and "+" become "-")."""
    return (cfg["ballPasses"] or "").replace(",", "-").replace("+", "-")


def cut_source(work, blob, weights, passes, n, force=False):
    """A81 (manager Q3): the ball file of an earlier full-video run of the same code, which the run cuts to the range
    (RANGE) for the ball file blob of the range; None when there is no such file. Only with a range, no blob, and a
    60 fps time line (no pts_video.npy): the masks of the net band then come from the netmask stage. A152: the run
    and the plan use it."""
    import numpy as np
    if RANGE is None or force or os.path.exists(blob):
        return None
    full_file = os.path.join(work, f"wasb_0_{n}_s0.35{ball_tag(weights, passes, n, work, rng=False)}_k2.npy")
    if not os.path.exists(full_file) or os.path.exists(os.path.join(work, "pts_video.npy")):
        return None
    return full_file if np.percentile(np.diff(np.load(os.path.join(work, "pts.npy"))), 90) < 0.02 else None


def far_stage(work, blob, rows, n, force, warn):
    """The setting "ballFar" (off by default, not in RUN_DEFAULTS): the ball model also looks at the far part of the court at 2
    times the size, in the clips of the basic detection, or in the full range with no clips (ball_far.app_run). About 22
    minutes of GPU for 1 hour of match. Returns (the file of the finds, the tag of the joined ball file), or None."""
    import numpy as np
    import ball_far, ball_full, ball_wasb, cuda_scale, lab
    uneven = os.path.exists(os.path.join(work, "pts_video.npy"))      # the ball file counts places of 1/60 s, and each second one is a picture
    if uneven and RANGE is not None:
        warn("No closer look at the far side: it does not work yet for a video that is not 60 fps with a match range.")
        return None
    pts = np.load(os.path.join(work, "pts_video.npy" if uneven else "pts.npy"))
    if uneven:
        video, times = ball_full.slot_frames(pts, n * 30), np.arange(n * 30) / 30.0
    else:
        i0, i1 = range_frames(pts, RANGE)
        video, times = np.arange(i0, i1), pts[i0:i1]
    stride = 1 if uneven else 2
    plan = ball_far.app_plan(rows or [(float(times[0]), float(times[-1]))], times, 3 * stride)
    tag = lab.BLOB_TAG + "_far" + content_key(plan, files=[os.path.join(HERE, "ball_far.py")])
    out = os.path.join(work, "ballfar" + tag + ".npy")
    total = max(1, sum(b - a for a, b in plan))

    def run():
        net, done = [], [0]
        flog = FfmpegLog(list({id(m): m for m in (ball_wasb, cuda_scale, sys.modules.get(ball_wasb.frames.__module__)) if m}.values()))

        def part(ss, dur, f0, f1):
            net.append(ball_wasb.load_model()) if not net else None
            count = []
            d = ball_far.app_run(MID, f0, f1, video, pts, stride, net[0], count)
            check_decode(count[0], f1 - f0, flog.text(), float(times[f0]), float(times[f1 - 1] - times[f0]))
            done[0] += f1 - f0
            say("@progress ballfar %.3f" % (done[0] / total))
            return d
        try:
            d, files = ball_parts(out, [(a, b, None, None) for a, b in plan], part) if plan else (np.zeros((0, 5), np.float32), [])
        finally:
            flog.close()
        d[:, 0] *= 3 - stride                       # the places of the ball file
        np.save(out, d)
        for f in files:
            os.remove(f)
        import platform_cfg
        platform_cfg.empty_cache()
    stage("ballfar", [out], run, force)
    return out, tag


def far_tag(tag, limit):
    """The tag of the joined ball file: the limit is a part of it, so each limit has its own flights."""
    return tag if limit is None else "%s_l%g" % (tag, limit)


def far_join(work, blob, far, limit=None):
    """Writes the ball file with the finds of the far part (far_stage) under its own tag and sets lab.BLOB_TAG, so the stages
    after it (net band, flights, winners) read it and have their own keys. Returns its path.
    limit: the setting "ballFarLimit" (none by default): only finds of the far part with a peak over it count. The ball has another
    size in this look, so the same value does not mean the same certainty. The model does not run again for another limit."""
    import numpy as np
    import ball_far, lab
    lab.BLOB_TAG = far_tag(far[1], limit)
    new = lab.blob_file(work, *ball_window(lab.video_seconds(work)))
    if not os.path.exists(new) or os.path.getmtime(new) < max(os.path.getmtime(f) for f in (blob, far[0])):
        tmp = new[:-4] + ".tmp.npy"
        d = np.load(far[0])
        np.save(tmp, ball_far.app_join(np.load(blob), d if limit is None else d[d[:, 4] > limit]))
        os.replace(tmp, new)
    return new


def flight_camera(Hm):
    """A74 (E261): the 3x4 camera of the court model Hm for the curve of a flight in the overlay, or None when the
    model gives no camera (ball_3d.NoCamera, A80). Then the flight has no curve, and the other data of the overlay stay."""
    import ball_3d
    try:
        return ball_3d.camera(Hm)[0]
    except ball_3d.NoCamera:
        return None


def write_overlay(work, n, full, serves, net_ev=()):
    """Writes <work>/overlay.json: the data that the app draws on the preview (decision 19 of
    app-integration.md). Image points are px of a 1920 x 1080 frame. Times are seconds of the video.
      court    for each 60 s window with a trusted model: the court lines and the net line
      ball     the ball of the flights: [t, x, y]. For each frame in the time range of a flight, the detection
               nearest to the fitted path, if it is not farther than BALL_NEAR_PX. The detections that no flight
               uses are not here: most of them are false (lamps, shoes, a ball on the next court).
      flights  the fitted flights: time range, landing point in the image, speed at the start, direction, start
               point and landing point on the court in m (x across, y along, 0 at the net, + = far end), net height.
               E17d: landT, land, landM are the bounce event of the flight if it has one. If not, they are the
               landing of the fit, or null if that landing is before the last detection of the flight. Also: ev0, ev1 (index in events of the event at the start and at the end, or null), bounceEv (= ev1
               if that event is a bounce, else null), landSigma (m, 1-sigma error of an extrapolated landing),
               curve (the fitted path in the image: [t, x, y, court x, court y], one sample each 1/30 s from t0 to the bounce or,
               with no bounce, to the landing of the fit; the last sample is at that end), curveObsEnd (the time
               of the last detection of the flight: the curve after it is an extrapolation)
      events   E17d (ball_bounce.py), sorted by time: t, kind ("bounce", "hit", "other", "end"), px (ball center),
               court (m, or null), src ("vertex", "kink", "fit"), conf (1-sigma error of court in m, or null),
               and for "end" (an extrapolated landing): tLast. After these events come the net events (E16f,
               net_events.py): kind "net" (the ball stays at the net) or "cord" (the ball goes over), px, toFar
               (true = the hitter is at the near end), conf (0 to 1, 0.7 or more = the ball was seen to drop at
               the net), src. The event indices of the flights do not point to them.
      serves   the serve events: time, end of the server, kind, speed
      poses    the body poses of the persons on the 1 fps keyframes (overlay_poses)"""
    import numpy as np
    import court_auto, ball_full, ball_3d, ball_events, lab
    import shot_chain as sc    # G7 (d): "used" = the one filter of the shot chain (usable and pos_ok)
    W = lambda *p: os.path.join(work, *p)
    track = ball_events.court_windows(work)
    court = []
    for w in track:
        H = np.array(w.get("ground", w)["H"])                             # the refined model, if the video uses it (E26f)
        lines = [court_auto.to_img(H, [a, b]).round(1).ravel().tolist() for a, b in court_auto.SEGS]
        net = court_auto.to_img(H, [(-court_auto.DW, 0), (court_auto.DW, 0)]).round(1).ravel().tolist()
        court.append({"t0": w["t0"], "t1": w["t1"], "lines": lines, "net": net})

    def H_at(t):                                                         # the first model: the 3D camera of the flights
        return np.array(min(track, key=lambda w: abs((w["t0"] + w["t1"]) / 2 - t))["H"])

    def G_at(t):                                                         # the model of the ground positions
        w = ball_events.window_at(track, t) if CAMERA_DRAW else min(track, key=lambda w: abs((w["t0"] + w["t1"]) / 2 - t))
        return np.array((w.get("ground", w) if full.get("groundFix") else w)["H"])

    steady = {}

    def fit_camera(f):
        """CAMERA_DRAW: the camera of the fit of f, and the movement of the phone since then (None: the fit did not use it)."""
        t = f.get("camT", full["start"] + (f["t0"] - full["start"]) // ball_full.CHUNK * ball_full.CHUNK)
        if t not in steady:
            steady[t] = flight_camera(np.array(ball_events.window_at(track, t)["H"])), ball_3d.Steady(track, t)
        return steady[t][0], steady[t][1] if "camT" in f else None
    start, dur = ball_window(n)                                          # A81: the ball file of the range
    d = np.load(lab.blob_file(work, start, dur))
    d = d[np.argsort(d[:, 0], kind="stable")]
    tt = ball_full.clock(MID, start)                                     # the true time of each frame (E17d)
    bt = tt[np.minimum(d[:, 0].astype(int), len(tt) - 1)]
    events = full.get("events", [])

    def curve(f, land_t):
        """The fitted path of a flight in the image, from t0 to its bounce or its landing."""
        be = f.get("bounceEv")
        end = events[be]["t"] if be is not None else (land_t if land_t is not None else f["t1"])
        end = min(max(end, f["t0"]), f["t0"] + 4.0)
        ts = np.append(np.arange(0.0, end - f["t0"] - 1e-6, 1 / 30.0), end - f["t0"])
        P, move = fit_camera(f) if CAMERA_DRAW else (flight_camera(H_at(f["t0"])), None)
        if P is None:                                                    # A74: a court window with no camera
            return []
        fit = f.get("evFit", f)
        X = ball_3d.simulate(np.array(fit["p0"], float), np.array(fit["v0"], float), ts)
        h = (P @ np.concatenate([X, np.ones((len(X), 1))], 1).T).T
        out = []
        for a, (u, v, w), q in zip(ts, h, X):
            # The path stops where the fit goes behind the camera or far out of the picture. A bad fit of a short
            # flight can pass the plane of the camera: there the projection goes to infinity and comes back from the
            # other side, and the overlay shows lines across the full picture.
            if w * h[0][2] <= 0 or not (-1920 < u / w < 2 * 1920 and -1080 < v / w < 2 * 1080):
                break
            # The place of the ball over the court in m (x across, y along) is for the ball on the court diagram.
            out.append([round(float(f["t0"] + a), 3), round(float(u / w), 1), round(float(v / w), 1), round(float(q[0]), 2), round(float(q[1]), 2)])
        if move is not None and out:                                     # each point in the picture of its own time
            for o, xy in zip(out, move.to_picture([o[0] for o in out], [o[1:3] for o in out])):
                o[1:3] = [round(float(v), 1) for v in xy]
        return out
    flights = []
    for f in full["flights"]:
        # A flight that does not come down has no landing: its landing time is NaN, and JSON has no NaN.
        land_t = f.get("landT")
        if land_t is not None and not np.isfinite(land_t):
            land_t = None
        land_m = f.get("land")
        e1 = events[f["ev1"]] if f.get("ev1") is not None else None
        if e1 is not None and e1["kind"] == "bounce":                    # E17d: the flight ends at a bounce event: that is its landing
            land_t, land_m = e1["t"], e1["court"]
        elif e1 is not None and e1["kind"] == "end":                     # E17d: the landing of the event fit, or none (the fit comes down before the last detection)
            land_t, land_m = (e1["t"], e1["court"]) if e1["court"] is not None else (None, None)
        land = court_auto.to_img(G_at(f["t1"] if CAMERA_DRAW else f["t0"]), [land_m])[0] if land_m and land_t is not None else None
        flights.append({"t0": round(f["t0"], 3), "t1": round(f["t1"], 3), "landT": None if land_t is None else round(float(land_t), 3),
                        "land": None if land is None else [round(float(land[0]), 1), round(float(land[1]), 1)],
                        "speedKmh": round(3.6 * float(np.linalg.norm(f["v0"])), 1), "good": bool(f["n"] >= 8 and f["rms"] < 5),
                        # "good": the app draws the flight. "used": the decision can use the flight (G7 d; the app does not read it yet)
                        "used": bool(sc.usable(f) and sc.pos_ok(f)),
                        "toFar": bool(f["v0"][1] > 0), "start": [round(float(v), 2) for v in f["p0"]],
                        "landM": None if land is None else [round(float(v), 2) for v in land_m],
                        "netZ": round(float(f["netZ"]), 2) if f.get("netZ") is not None and np.isfinite(f["netZ"]) else None})
        if "events" in full:
            sg = f.get("landSigma")
            flights[-1].update(ev0=f.get("ev0"), ev1=f.get("ev1"), bounceEv=f.get("bounceEv"),
                               landSigma=round(float(sg), 2) if sg is not None and np.isfinite(sg) else None,
                               curve=curve(f, land_t), curveObsEnd=round(f["t1"], 3))
    # The ball: for each frame, the detection nearest to the path of a flight of that time.
    best = {}
    for f in flights:
        c = np.array(f.get("curve") or np.zeros((0, 3)))
        if len(c) < 2:
            continue
        i0, i1 = np.searchsorted(bt, f["t0"] - 0.02), np.searchsorted(bt, f["t1"] + 0.02)
        px = np.interp(bt[i0:i1], c[:, 0], c[:, 1]); py = np.interp(bt[i0:i1], c[:, 0], c[:, 2])
        dist = np.hypot(d[i0:i1, 1] - px, d[i0:i1, 2] - py)
        for k in np.nonzero(dist <= BALL_NEAR_PX)[0]:
            fr = int(d[i0 + k, 0])
            if fr not in best or dist[k] < best[fr][0]:
                best[fr] = (float(dist[k]), i0 + k)
    ball = [[round(float(bt[i]), 3), round(float(d[i, 1]), 1), round(float(d[i, 2]), 1)] for _, i in (best[fr] for fr in sorted(best))]
    # The candidates of the detector that are not the ball of a flight, for the debug view: the user can see a real
    # ball that the track or the flight fit rejected. Rows: time, x, y, peak of the detector.
    used = {i for _, i in best.values()}
    ball_other = [[round(float(bt[i]), 3), round(float(d[i, 1]), 1), round(float(d[i, 2]), 1), round(float(d[i, 4]), 2)]
                  for i in range(len(d)) if i not in used]
    ev = []
    for e in events:
        o = {"t": round(float(e["t"]), 3), "kind": e["kind"], "px": [round(float(v), 1) for v in e["px"]],
             "court": None if e["court"] is None else [round(float(v), 2) for v in e["court"]], "src": e["src"],
             "conf": None if e["conf"] is None or not np.isfinite(e["conf"]) else round(float(e["conf"]), 2)}
        if "tLast" in e:
            o["tLast"] = round(float(e["tLast"]), 3)
        ev.append(o)
    for e in net_ev:
        ev.append({"t": e["t"], "kind": e["kind"], "px": e["px"], "court": None, "src": e["src"], "conf": e["conf"], "toFar": e["toFar"]})
    sv = [{"t": round(float(e[0]), 3), "near": bool(e[1]), "kind": e[2], "speedKmh": round(3.6 * float(np.linalg.norm(e[3]["v0"])), 1)}
          for e in serves]
    json.dump({"version": 2 if "events" in full else 1, "width": 1920, "height": 1080, "court": court, "ball": ball, "ballOther": ball_other, "flights": flights,
               "events": ev, "serves": sv, "poses": overlay_poses(work)},
              open(W("overlay.json"), "w"), default=float)
    if FIT_EDGE:
        import ball_links
        ball_links.fit_edge(work, n, lab.blob_file(work, *ball_window(n)))
    say("@overlay", W("overlay.json"))


def safety_level(text):
    """A134: the safety level 0 to 3 of BANANASHOT_LEVEL (detect_guard.py); 0 for no value or a bad value."""
    try:
        return min(3, max(0, int(text or 0)))
    except ValueError:
        return 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--video", required=True)
    ap.add_argument("--work", required=True)
    ap.add_argument("--settings", default="")
    ap.add_argument("--force", action="store_true")
    ap.add_argument("--adopt-ball", default="", help="an old ball file to adopt (E52); needs --weights and --passes")
    ap.add_argument("--weights", default=None, help="with --adopt-ball: the weights of the old file")
    ap.add_argument("--passes", default=None, help='with --adopt-ball: the passes of the old file ("dim" or "")')
    ap.add_argument("--adopt-keys", action="store_true", help="item 13: adopt the ball and pose files under the new keys (git check)")
    ap.add_argument("--side", default="", help=argparse.SUPPRESS)      # A129: a side process (detect_side.py)
    ap.add_argument("--plan", action="store_true", help="A152: print what a run would do with the cache (read only)")
    a = ap.parse_args()
    if a.side:
        run_side(a)
        return
    if a.plan:
        import detect_plan
        detect_plan.plan(a, sys.modules[__name__])
        return
    global APP_PROGRESS, LEVEL, FAILED_STAGE
    APP_PROGRESS = True
    LEVEL = safety_level(os.environ.get("BANANASHOT_LEVEL"))
    FAILED_STAGE = os.environ.get("BANANASHOT_FAILED_STAGE") or None
    if LEVEL >= 1:                                    # A134: one flights worker (ball_full reads it at the import)
        os.environ["FLIGHTS_WORKERS"] = "1"
    work = os.path.abspath(a.work)
    if a.adopt_ball:
        if a.weights is None or a.passes is None:
            raise RuntimeError("--adopt-ball needs --weights and --passes: state the weights and passes of the old file.")
        rec = adopt_ball(work, a.video, a.adopt_ball, a.weights, a.passes)
        say("@adopted", json.dumps(rec))
        return
    os.makedirs(work, exist_ok=True)
    # ballPasses (E27): "dim" = a second pass of the ball detector on a dimmed picture, for a ball in front of a
    # bright background (about 2 times the ball stage). "" = one pass.
    # ballWeights (E38): the weights file of the ball detector in the weights folder. The default is our fine-tune of
    # the WASB tennis weights (ball_train2.py): it also finds a ball that is not brighter than its background.
    # "" = the WASB tennis weights. If the file is not there, the run uses the WASB tennis weights and gives a warning.
    # chain (E29): true = the shot chain gives the winner evidence; false = the old ball rule (lab: CHAIN=0).
    # endModel (E60): true = the end for the winner evidence comes from the rally end detector (lab: END_MODEL).
    # courtTrack (E26f): "" = the court model rule of ball_events.court_windows; a file name = that court file only.
    # netBand (item 6, E88 to E137): true = the motion of the net picture rejects or confirms the net touches
    # (net_band_mask.py, net_band.py). On by default (E137: lab net touches 26 to 28 of 35, false 8 to 3 of 70;
    # rallies the same). bench.py has net_band.npz in the flights key and the manifest (661f460d, e882d2b8).
    cfg = run_settings(a.settings)
    warnings = []

    def warn(text):
        """G13: each fallback of the run goes to result.json, not only to run.log."""
        warnings.append(text)
        say("@warning", text)
    gone = sorted(k for k in list(os.environ) if k.upper() in LAB_ENV or k.upper().startswith("CHAIN_"))
    for k in gone:
        del os.environ[k]
    if gone:
        warn(f"The run does not use the lab environment variables {', '.join(gone)}. Use the settings file.")
    os.environ["BALL_PASSES"] = cfg["ballPasses"] or ""              # ball_wasb reads it at import
    weights = ball_weights(cfg)
    if weights == cfg["ballWeights"]:
        os.environ["BALL_WEIGHTS"] = weights
    elif cfg["ballWeights"]:
        warn(f"The ball weights {cfg['ballWeights']} are not there. The run uses the WASB tennis weights.")
    global KEYS_FILE
    KEYS_FILE = os.path.join(work, "stage_keys.json")
    if os.path.exists(KEYS_FILE) and not a.force:
        STAGE_KEYS.update(json.load(open(KEYS_FILE)))
    vid = check_video(work, a.video)
    basic = given = None                             # the setting "rows": the basic result, and its clips (given_rows.py)
    if cfg.get("rows"):
        import given_rows
        basic = given_rows.load(cfg["rows"], vid)
    VIDEO.update(video_format(a.video))                # E200: before each ball tag of this run
    if a.adopt_keys:
        import lab
        rec = adopt_keys(work, weights, ball_passes(cfg), lab.video_seconds(work),
                         cfg["courtTrack"])
        say("@adopted", json.dumps(rec))
        return
    if not a.force:
        done = auto_adopt(work)                      # item 16b: an old folder with the same code keeps its files
        if done:
            say("stage keys adopted automatically (item 16b):", ", ".join(done))
    times_file = os.path.join(work, "stage_times.json")
    global TIMES_FILE
    TIMES_FILE = times_file
    if os.path.exists(times_file) and not a.force:
        STAGE_S.update(json.load(open(times_file)))
    t_all = time.time()

    import numpy as np
    import platform_cfg
    import torch                                    # before ONNX Runtime (CUDA libraries)
    import lab
    say(platform_cfg.summary())
    global MACHINE
    import machine                                    # A134 (a): the facts of the machine (E340)
    MACHINE = machine.probe(work, platform_cfg.device(), platform_cfg.ort_device())
    say(machine.line(MACHINE))
    global RUN_MIN
    RUN_MIN = video_minutes(a.video)                  # A134 (e): the disk check of the run and of each stage
    disk_stop(None)
    if VIDEO["bits"] > 8:                          # E200: the switch is in run.log and in result.json (videoFormat)
        say(f"video: {VIDEO['bits']}-bit ({VIDEO['pixFmt']}), 10-bit decode (decode10.py)")
        import prep, prep10                        # M2-I11: the 1 fps CUDA pictures convert p010 to nv12
        prep10.install([prep], os.path.abspath(a.video), VIDEO["bits"])
    if VIDEO["transfer"] in HDR:
        warn(f"The video is HDR ({HDR[VIDEO['transfer']]}). The colors are not converted to SDR, and the ball "
             f"detector learned SDR video: it can find fewer balls.")
    rot = VIDEO["rotation"]
    if rot:
        import rotation
        if rot in rotation.FLIP:                   # A74: the CUDA decodes turn the picture as the software decode
            import prep, ball_wasb, pose_dense
            dec = ball_decoder(VIDEO["bits"])
            rotation.install([prep, ball_wasb, pose_dense] + ([dec] if dec is not None else []), os.path.abspath(a.video), rot)
            say(f"video: rotation tag {rot} degrees, the CUDA decodes turn the picture ({rotation.FLIP[rot]}, rotation.py)")
        else:
            warn(f"The video has a rotation tag of {rot} degrees. The detection does not turn such a picture, so the "
                 f"court and the ball positions can be wrong. Turn the video with a video editor, then make the "
                 f"project again.")
    lab.MATCHES[MID] = {"id": MID, "video": os.path.abspath(a.video)}
    lab.mdir = lambda m, _o=lab.mdir: work if m == MID else _o(m)
    W = lambda *p: os.path.join(work, *p)
    import ball_events
    ball_events.COURT_TRACK = cfg["courtTrack"] or None

    # ---- media
    import prep, frame_times
    media_key = stage_key("media")
    stage("media", [W("audio.flac"), W("kf_times.csv"), W("kf.done"), W("pts.npy")],
          lambda: (prep.prep(lab.MATCHES[MID], work), frame_times.load(MID)), a.force, media_key)
    if STAGE_KEYS.get("media") == media_key != stage_key("media"):    # M2-I11: prep chose the 1 fps path in this run
        STAGE_KEYS["media"] = stage_key("media")
        save_keys()
    save_times()
    kt = lab.kf_times(work)
    n = lab.video_seconds(work)            # G2: the seconds of the video, not the count of pictures
    if n >= 10 and len(kt) < 0.5 * n:      # G13 (E201): a decode that failed gave no pictures (see the ffmpeg message)
        raise RuntimeError(f"The media stage made {len(kt)} pictures for a video of {n} s (one for each second). "
                           f"See the ffmpeg message in run.log.")
    step = float(np.median(np.diff(kt))) if n > 2 else 0.0
    if not 0.9 < step < 1.1:
        raise RuntimeError(f"The video has a keyframe each {step:.2f} s. The lab models need a keyframe each second.")
    global RANGE
    RANGE = match_range(cfg.get("range"), n)   # A81: the ball, net and flights stages and the rallies use only the range
    if RANGE is not None:
        say(f"match range: {RANGE[0]} s to {RANGE[1]} s of {n} s (A81)")
    if basic is not None:
        given = given_rows.given(basic, n)
        say(f"rows: {len(given.rows)} clips and {len(given.possible)} possible points of the basic detection")
        far = [r for r in given.rows if RANGE is not None and (r["end"] <= RANGE[0] or r["start"] >= RANGE[1])]
        if far:
            warn(f"{len(far)} clips of the basic detection are outside the match range of this run: they get no winner.")

    # ---- audio and image features
    model_name = "base"
    ball_ok = bool(cfg["ballPass"])
    if LEVEL >= 1:
        say(f"recovery: safety level {LEVEL} (detect_guard.py; the stage before: {FAILED_STAGE or '-'})")
    if LEVEL >= 3 and ball_ok:                        # A134: the last level: only the stages that the rallies need
        warn("The detection stopped more than once on this computer, so the result has only the rally boundaries: no "
             "winners, no serve faults, no short points. Run the detection again to try the other steps.")
        ball_ok = False
    # A129 (A128 fixes 1 and 2): side processes (detect_side.py) run audio, image and pose, and the court stages, beside
    # the main process; the ball stage starts as soon as court.json is known. Only with the ball pass. The setting
    # "parallel": false (not in the defaults: result.json "settings" stays) gives the serial run.
    side = None
    mode = {"features": False, "court": False}        # A132: the side processes that run (admission, fallback)
    if ball_ok and cfg.get("parallel", True) and LEVEL < 1:     # A134: from level 1 on, serial
        import detect_side
        side = detect_side.Side(say, side_record, lambda: court_problem(W("court_track.json")))
    else:
        stage("audio", [W("feat_audio.npy"), W("feat_mel.npy")], stage_audio, a.force, stage_key("audio"))
        if basic is None:                            # only the rally model reads the image features
            stage("image", [W("feat_dino.npy")], stage_image, a.force, stage_key("image"))
        save_times()

    def court_follow():
        """After the court stages with no court problem: the court windows and the warning of a camera that moves."""
        ball_events.court_windows(work, say)
        stage_lines(work, a.force)               # A190: the line widths (a failure gives the defaults)
        track = json.load(open(W("court_track.json")))
        if any(w.get("onePicture") for w in track):
            # E55 (G15): the camera moves; court_track found the court only on single pictures.
            import court_auto
            Hs = [np.array(w["H"]) for w in track if w["ok"]]
            move = max([court_auto.model_dist(a, b) for a, b in zip(Hs, Hs[1:])] or [0.0])
            warn(f"The camera moves during the video (the court lines move up to {move:.0f} px from one minute to "
                 "the next). The court model is less exact, and so are the ball positions, the serve faults and the "
                 "winners. A fixed camera gives better results.")

    def side_launch(court_key):
        """A129: starts the side processes and prints the app lines of the start, in the serial order. Returns the
        court problem when the court stage is in the cache (as in the serial run: before the ball stage), else None."""
        out = {"audio": [W("feat_audio.npy"), W("feat_mel.npy")], "image": [W("feat_dino.npy")],
               "court": [W("court_track.json")], "court2": [W("court_track_refined.json")], "pose": [W("pose.npy")]}
        keys = {"audio": stage_key("audio"), "image": stage_key("image"), "court": court_key, "pose": pose_key()}
        feats = [s for s in ("audio", "image") if (basic is None or s != "image") and must_run(s, out[s], a.force, keys[s])]
        court_runs = must_run("court", out["court"], a.force, court_key)
        problem = None if court_runs else court_problem(W("court_track.json"))
        court2 = court_runs
        if not court_runs and problem is None:
            court2 = must_run("court2", out["court2"], a.force, stage_key("court2", files=[W("court_track.json")]))
        pose = problem is None and must_run("pose", out["pose"], a.force, keys["pose"])
        courts = (["court"] if court_runs else []) + (["court2"] if court2 else [])
        with LOCK:                                   # the key order of the serial run: the stages before the ball stage
            for s in feats + courts:
                if s not in STAGE_KEYS:
                    STAGE_KEYS[s] = None
                    PLACED.add(s)
                if s not in STAGE_S:
                    STAGE_S[s] = None
                    PLACED.add(s)
        # A132: admission. A side process starts only if the free commit memory keeps the need of the ball stage and
        # the margin; the court side process first (fix 1: the ball stage starts before the end of the court stage).
        # "parallel": "always" (lab: a measurement of the needs): no admission check (the fallback stays).
        free = None if cfg.get("parallel") == "always" else side.free_mb()
        ok, why = detect_side.admit_plan(free, [("court", courts), ("features", feats + (["pose"] if pose else []))],
                                         main_mb=detect_side.private_mb())
        for name, stages in (("court", courts), ("features", feats + (["pose"] if pose else []))):
            if name in why:
                for s in stages:
                    FALLBACK[s] = why[name]
                say(f"side: the side process {name} does not start ({why[name]}); the main process runs "
                    f"{', '.join(stages)} at the serial place (parallel fallback)")
        mode.update(ok)

        def cmd(name, stages, **extra):
            f = W(f"side_{name}.json")
            with open(f, "w") as fh:
                json.dump(dict(stages=stages, n=n, force=a.force, keys=keys, court2Recorded=STAGE_KEYS.get("court2"),
                               **extra), fh, indent=1)
            return [sys.executable, "-u", os.path.abspath(__file__), "--video", a.video, "--work", work, "--side", f]
        writes = court_runs and (a.force or not os.path.exists(W("court.json")))     # this run writes court.json
        if mode["court"]:
            side.plan("court", courts)
            c = cmd("court", courts, courtJson=writes)
            side.start("court", c, c[-1])            # first: it works while the main process runs audio and image
        if mode["features"]:
            side.plan("features", feats + (["pose"] if pose else []))
            for s in ("audio", "image"):
                if s in feats:
                    side.announce(s)
                else:
                    say("@stage", s, "skip")
            c = cmd("features", feats + (["pose"] if pose else []))
            side.start("features", c, c[-1], pose_go=(True if pose and not court_runs else None))
        else:                                        # the serial stages, in the serial order
            stage("audio", out["audio"], stage_audio, a.force, keys["audio"])
            if basic is None:
                stage("image", out["image"], stage_image, a.force, keys["image"])
        if not mode["court"]:
            return None                              # main: the serial court stages
        if court_runs:
            side.announce("court")                   # the last start line: the app shows the court stage
        else:
            say("@stage court skip")
            if problem is None:
                side.announce("court2")
        if writes:
            side.wait_court_json()                   # the ball stage needs it
            if side.status("court") == "fallback":   # A132: the court side process stopped before court.json
                mode["court"] = False
                return None                          # main: the serial court stages
            problem = side.cancel
        return problem

    def side_serial(name, outputs, fn, key):
        """A132: a stage of a side process that the main process runs at its serial place (a fallback)."""
        why = (side.fallback_reason(name) if side is not None else None) or FALLBACK.get(name) or "-"
        FALLBACK[name] = why
        say(f"side: {name} runs in the main process (parallel fallback: {why})")
        stage(name, outputs, fn, a.force, key)

    def court_join(snap):
        """A129: after the ball stage, the court stages of the court side process, with their app lines and warnings
        at the place of the serial order (before the warnings of the ball stage). Returns False after a court problem:
        then the ball stage of this run does not count, as in the serial run (it has no ball stage)."""
        keys0, ball_s, n_warn = snap
        side.wait_stages(["court"])
        if side.status("court") == "fallback":       # A132: the court side process stopped during the ball stage
            side_serial("court", [W("court_track.json")],
                        lambda: court_body(work, n, a.force or not os.path.exists(W("court.json"))), court_key)
            court_marker_off(work)
        tail = warnings[n_warn:]
        del warnings[n_warn:]
        problem = court_problem(W("court_track.json"))
        if problem:
            with LOCK:
                for k, v in keys0.items():
                    if v is MISSING:
                        STAGE_KEYS.pop(k, None)
                    else:
                        STAGE_KEYS[k] = v
                if ball_s is MISSING:
                    STAGE_S.pop("ball", None)
                else:
                    STAGE_S["ball"] = ball_s
            side.wait_stages(["court2"])
            side_move(["court", "court2"])
            warn(problem + " The result has only the rally boundaries: no winners, no serve faults, no short points.")
            return False
        side.wait_stages(["court2"])
        if side.status("court2") == "fallback":      # A132
            try:
                side_serial("court2", [W("court_track_refined.json")], lambda: stage_court2(work),
                            stage_key("court2", files=[W("court_track.json")]))
            except Exception as e:                   # the first model stays
                traceback.print_exc()
                warn(court2_warning(e))
        else:
            side.announce("court2")
            text = side.failed_text("court2")
            if text:
                warn(text)
        side_move(["court", "court2"])
        court_follow()
        warnings.extend(tail)
        save_times()
        return True

    if ball_ok:
        # ---- court
        court_key = stage_key("court")
        court_early(work, must_run("court", [W("court_track.json")], a.force, court_key))
        if side is not None:
            problem = side_launch(court_key)
        if side is None or not mode["court"]:          # A132: also when the court side process did not start or stopped
            court_fn = lambda: court_body(work, n, a.force or not os.path.exists(W("court.json")))
            fb = side is not None                    # A132: a fallback (the court stage of a side process before)
            if fb and must_run("court", [W("court_track.json")], a.force, court_key):
                side_serial("court", [W("court_track.json")], court_fn, court_key)
            else:
                stage("court", [W("court_track.json")], court_fn, a.force, court_key)
            court_marker_off(work)
            # The check comes first: with no court model (court_track.json is not written), the steps below fail.
            problem = court_problem(W("court_track.json"))
            if not problem:
                try:
                    k2 = stage_key("court2", files=[W("court_track.json")])
                    if fb and must_run("court2", [W("court_track_refined.json")], a.force, k2):
                        side_serial("court2", [W("court_track_refined.json")], lambda: stage_court2(work), k2)
                    else:
                        stage("court2", [W("court_track_refined.json")], lambda: stage_court2(work), a.force, k2)
                except Exception as e:        # the first model stays
                    traceback.print_exc()
                    warn(court2_warning(e))
                court_follow()
            if mode["features"]:
                side.court_known(not problem)  # the features side process: pose after the ball stage, or no pose
        save_times()
        if problem:
            if side is not None:                     # A129: the court stage of this run (if it ran): its key
                side.wait_stages(["court", "court2"])
                side_move(["court", "court2"])
            # The ball stages need a correct court model. Without it, the result has only the rally boundaries.
            warn(problem + " The result has only the rally boundaries: no winners, no serve faults, no short points.")
            ball_ok = False

    if ball_ok:
        # ---- ball (the slow stage)
        import ball_wasb, ball_full, feat_wasb
        ball_full.WINDOWS[MID] = ball_window(n)        # A81: the match range, or (0, n)
        # G12: the ball file name has the weights, the passes, and a key of the inputs (ball_tag).
        passes = ball_passes(cfg)
        lab.BLOB_TAG = ball_tag(weights, passes, n, work)
        blob = lab.blob_file(work, *ball_window(n))
        adopted = STAGE_KEYS.get("ballAdopted")
        if adopted and adopted.get("file") == os.path.basename(blob) and os.path.exists(blob) and not a.force:
            warn(f"The ball candidates come from the older file {adopted['from']}: the operator stated the weights "
                 f"{adopted['weights']} and the passes \"{adopted['passes']}\" ({adopted['time']}). This run did not make them.")

        net_on = bool(cfg["netBand"])
        mask_file = W("net_band_mask.npz")
        made = []
        dec = ball_decoder(VIDEO["bits"])
        if dec is not None:                          # E200: the 10-bit decode (also for the netmask fill-in)
            ball_wasb.frames = dec.frames
        base = ball_wasb.frames
        seen = [0]

        def frames0(*args, **kw):                    # G13 (E201): count the pictures of each part
            for fr in base(*args, **kw):
                seen[0] += 1
                if side is not None and seen[0] % 256 == 0:
                    side.check()                     # A129: an error of a side process or a court problem stops it
                yield fr

        def mask_writer(step, index):
            """Item 6 (b): the ball stage also gives its pictures to the level-1 writer of the net band."""
            import net_band_mask
            crop = ball_wasb.crop_box(MID, 0.35, bool(ball_wasb.PASSES))[:4]
            Hm = json.load(open(W("court.json")))["H"]
            w = net_band_mask.MaskWriter(Hm, crop, 0.35, step, index, tmp_dir=work)
            ball_wasb.frames = w.wrap(frames0)
            return w

        def ball():
            if STAGE_KEYS.pop("ballAdopted", None) or STAGE_KEYS.pop("ballCut", None):   # the stage makes the file
                save_keys()                    # itself (A81: no cut)
            import cuda_scale
            flog = FfmpegLog([ball_wasb, cuda_scale] + ([dec] if dec is not None else []))
            try:
                ball_run(flog)
            finally:
                flog.close()
                ball_wasb.frames = base

        def ball_run(flog):
            # The frame times of the video. A run before this one on a video that is not 60 fps put them in
            # pts_video.npy, and pts.npy is then the 60 fps time line of the detections (see below). Without this,
            # a second run of the ball stage reads the time line, decides "60 fps", and each detection gets half of its time.
            pts = np.load(W("pts_video.npy") if os.path.exists(W("pts_video.npy")) else W("pts.npy"))
            fps = 60 if np.percentile(np.diff(pts), 90) < 0.02 else 30
            # Item 17: the parts. With the net band on, each part also writes the masks of its pictures.
            plan = ball_plan(n, fps, pts, part_s=PART_S, rng=RANGE)
            extra = (lambda f0, f1: [mask_part(blob, f0, f1)]) if net_on else (lambda f0, f1: [])
            clean_parts(blob)
            i0, i1 = range_frames(pts, RANGE)
            total = ((i1 - i0) if fps == 60 else (n if RANGE is None else RANGE[1] - RANGE[0]) * 30.0)
            done = sum((total if f1 is None else f1) - f0 for f0, f1, _, _ in plan if part_done(blob, f0, f1, extra))
            say("@progress ball %.3f start" % min(1.0, done / total))   # the app counts the parts that are done
            off = [0]
            prog = lambda fr: say("@progress ball %.3f" % min(1.0, (off[0] + fr) / total))

            def part(ss, dur, f0, f1, stride):
                off[0] = f0
                ball_wasb.frames, seen[0] = frames0, 0
                flog.text()
                # The masks: the frame index of picture i of the part (60 fps: f0 + i; 30 fps: each second frame).
                mw = mask_writer(stride, (lambda i: f0 + i) if stride == 2 else (lambda i: 2 * (f0 + i))) if net_on else None
                try:
                    rows = ball_wasb.run(MID, ss, dur, stride=stride, save=False)
                finally:
                    ball_wasb.frames = frames0
                # G13 (E201): the pictures that the window has (60 fps: the frame times; else 30 for each second)
                want = (np.count_nonzero((pts >= ss - 1e-6) & (pts < ss + dur)) if fps == 60
                        else (min(ss + dur, float(pts[-1])) - ss) * 30)
                check_decode(seen[0], want, flog.text(), ss, dur)
                if mw is not None:                                   # before the ball part: its rename marks the part done
                    m = mask_part(blob, f0, f1)
                    mw.save(m[:-4] + ".tmp.npz")
                    os.replace(m[:-4] + ".tmp.npz", m)
                return rows
            if fps == 60:                                            # a 60 fps video, as the lab matches
                ball_wasb.PROGRESS = prog
                d, files = ball_parts(blob, plan, lambda ss, dur, f0, f1: part(ss, dur, f0, f1, 2), extra)
                np.save(blob, d)
            else:
                # Another frame rate, or a mix of 30 and 60 fps (E23b). The ball detector learned frames that
                # are 1/30 s apart, and the flight code counts in frames of 1/60 s. So: decode at a constant
                # 30 fps, use each frame (stride 1), and put the detections on each second frame of a
                # 60 fps time line. pts.npy becomes that time line (the times of the video: pts_video.npy).
                ball_wasb.FPS = 30
                ball_wasb.PROGRESS = prog
                d, files = ball_parts(blob, plan, lambda ss, dur, f0, f1: part(ss, dur, f0, f1, 1), extra)
                d[:, 0] *= 2
                np.save(W("pts_video.npy"), pts)
                np.save(W("pts.npy"), np.arange(n * 60) / 60.0)
                np.save(blob, d)
            if net_on:                                               # the masks of all pictures: no fill-in decode
                import net_band_join
                k = 1 if fps == 60 else 2                            # the frame index of the masks: blobs (60 fps line)
                net_band_join.join_parts([(mask_part(blob, f0, f1), f0 * k, None if f1 is None else f1 * k)
                                         for f0, f1, _, _ in plan], mask_file)
            import glob                                              # the ball file is complete: no part is needed
            for f in glob.glob(glob.escape(blob[:-4]) + ".part*"):   # (also the masks of a run with the net band on)
                os.remove(f)
            if net_on:
                STAGE_KEYS["netmask"] = netmask_key(lab.BLOB_TAG)
                save_keys()
                made.append("netmask")
            platform_cfg.empty_cache()
        full_file = cut_source(work, blob, weights, passes, n, a.force)   # A81: the ball file of the range from the full file
        if full_file is not None:
            rows = cut_ball(full_file, blob, np.load(W("pts.npy")), RANGE)
            STAGE_KEYS["ballCut"] = {"from": os.path.basename(full_file), "file": os.path.basename(blob),
                                     "range": list(RANGE), "rows": rows}
            save_keys()
            say(f"ball: the ball file of the range is cut from the full-video ball file {os.path.basename(full_file)} "
                f"({rows} rows, {RANGE[0]} s to {RANGE[1]} s); the ball stage does not run (A81)")
        snap = ({k: STAGE_KEYS.get(k, MISSING) for k in ("netmask", "ballAdopted", "ballCut")}, STAGE_S.get("ball", MISSING),
                len(warnings))
        try:
            stage("ball", [blob], ball, a.force)
        except Exception as e:
            if side is None or not isinstance(e, detect_side.BallCancel):
                raise
            say(f"ball: the ball stage stops: the court model has a problem ({e})")
        save_times()
        far = None                                   # the setting "ballFar" (off): before the pose, the GPU is free
        if cfg.get("ballFar") and os.path.exists(blob):
            far = far_stage(work, blob, None if given is None else [(r["start"], r["end"]) for r in given.rows + given.possible],
                            n, a.force, warn)
            save_times()
        if side is not None:
            side.ball_done()                         # pose (features side process) starts now: the GPU is free
            if mode["court"]:                        # A132: else the main process ran the court stages before
                ball_ok = court_join(snap)

    if ball_ok:
        if net_on:
            # ---- net band (item 6 (b)). Level 1: the masks of the moved pixels near the net. A folder with a ball file
            # and no current mask file decodes only the windows around the net candidates of the ball file (not of the
            # flights: the flights key has the net band key). A candidate outside these windows gets no net band rule.
            def netmask():
                import net_band_mask, net_events
                d = np.load(blob)
                d = d[np.argsort(d[:, 0], kind="stable")]
                pts = np.load(W("pts.npy"))
                pts = pts[range_frames(pts, RANGE)[0]:]          # A81: frame 0 of the ball file of the range
                t = pts[np.minimum(d[:, 0].astype(int), len(pts) - 1)]
                rows = np.column_stack([t, d[:, 1:5]])
                track = ball_events.court_windows(work)

                def H(c):
                    w = min(track, key=lambda w: 0 if w["t0"] <= c < w["t1"] else min(abs(c - w["t0"]), abs(c - w["t1"])))
                    return np.array(w["H"], np.float64)
                times, c, step = [], float(t[0]) if len(t) else 0.0, 30.0
                while len(t) and c < t[-1]:                          # the chunks of net_events.run_folder
                    i0, i1 = np.searchsorted(t, c - 2), np.searchsorted(t, c + step + 2)
                    if i1 > i0:
                        times += [q["t"] for q in net_events.candidates(rows[i0:i1], H(c + step / 2)) if c <= q["t"] < c + step]
                    c += step
                say("@netmask candidates", len(times))
                # E341: a window with too few pictures (a failed CUDA decoder start) is decoded again
                video_t = np.load(W("pts_video.npy") if os.path.exists(W("pts_video.npy")) else W("pts.npy"))
                if os.path.exists(W("pts_video.npy")):                   # fill_in decodes at 30 fps
                    want = lambda s, d: max(0.0, min(s + d, float(video_t[-1])) - s) * 30
                else:
                    want = lambda s, d: float(np.count_nonzero((video_t >= s - 1e-6) & (video_t < s + d)))
                frames_before = ball_wasb.frames
                ball_wasb.frames = refilled(frames_before, want, warn, free=platform_cfg.empty_cache)
                try:
                    net_band_mask.fill_in(MID, pts, times, json.load(open(W("court.json")))["H"], mask_file,
                                          fps30=os.path.exists(W("pts_video.npy")),
                                          progress=lambda j, m: say("@progress netmask %.3f" % (j / max(1, m))))
                finally:
                    ball_wasb.frames = frames_before
                platform_cfg.empty_cache()
            if "netmask" not in made:
                stage("netmask", [mask_file], netmask, a.force, netmask_key(lab.BLOB_TAG))
                save_times()

            # Level 2: the bins of the net and the ball mask (cheap: no decode).
            if far is not None:                      # the masks above do not depend on the far look; all after them does
                blob = far_join(work, blob, far, cfg.get("ballFarLimit"))

            def netband():
                import net_band
                net_band.build(mask_file, np.load(blob), json.load(open(W("court.json")))["H"], W("net_band.npz"))
            stage("netband", [W("net_band.npz")], netband, a.force, STAGE_KEYS["netmask"] + "_" + code_key("netband")
                  + ("" if far is None else far_tag(far[1][-12:], cfg.get("ballFarLimit"))))
            save_times()
        elif far is not None:
            blob = far_join(work, blob, far, cfg.get("ballFarLimit"))

        def wasbf():
            feat_wasb.run(MID)
            np.save(W("feat_wasbf.npy"), np.load(W("feat_wasb.npy"))[:, [4, 5, 6]])
        # G12: the flights run again when the ball file, the court files or the code of the flights change.
        # A45: in three parts, each with its own key (flight_keys); a part runs with each part after it.
        court_files = [W("court_track.json"), W("court_track_refined.json")]
        nb_key = STAGE_KEYS["netband"] if net_on else None
        if adopt_flight_parts(work, lab.BLOB_TAG, cfg["courtTrack"], court_files, nb_key):
            say("flights: the one flights key of before A45 is the key of now; the 3 part keys are recorded")
        if side is not None:                         # E368: the flights read hits.npy of the audio stage
            side.wait_stages(["audio"])
        run_flight_parts(work, flight_keys(lab.BLOB_TAG, cfg["courtTrack"], court_files + [W("hits.npy")], nb_key),
                         {"flights": lambda: ball_full.run(MID),
                          "netevents": lambda: run_net_events(work, blob, W("net_band.npz") if net_on else None, warn),
                          "wasbf": wasbf}, a.force)
        save_times()

        # ---- pose
        if side is None or not mode["features"]:      # A132: also when the features side process did not start
            stage("pose", [W("pose.npy")], stage_pose, a.force, pose_key())
        elif side.status("pose") is None:            # A129: in the cache
            say("@stage pose skip")
        else:
            side.wait_stages(["pose"])
            if side.status("pose") == "fallback":    # A132
                side_serial("pose", [W("pose.npy")], stage_pose, pose_key())
            else:
                side.announce("pose")
            side_move(["pose"])
        save_times()
        import rally_model
        model_name = rally_model.ball_name()            # A54: "ballsv" with SERVE_INPUT

    if side is not None:                             # A129: audio and image (and pose) are done
        side.wait_stages(["audio", "image", "pose"])
        for s_, outs, fn in (("audio", [W("feat_audio.npy"), W("feat_mel.npy")], stage_audio),
                             ("image", [W("feat_dino.npy")], stage_image)):
            if side.status(s_) == "fallback":        # A132: the features side process stopped
                side_serial(s_, outs, fn, stage_key(s_))
        side_move(["audio", "image", "pose"])
        side.memory_report()
        side.close()

    # ---- rallies (chain.py: the same chain as the lab benchmark, pipeline.py)
    import rally_model, chain
    chain.CHAIN, chain.END_MODEL = bool(cfg["chain"]), bool(cfg["endModel"])     # G12: the settings, not the environment
    chain.sc.POSE10 = bool(cfg.get("pose10Chain"))     # A140: the winner flip by the pose hitter (off; not in RUN_DEFAULTS)
    if given is None and ball_ok and rally_model.uses_players(model_name) and not stage_players(work, a, warn):     # A142
        model_name = "ball"
    if given is None and not ball_ok:                 # A164: the Rough model (rally_model.ROUGH_DELTA)
        model_name = rally_model.rough_name()
        if "dinodelta" in rally_model.MODELS[model_name] and not os.path.exists(W("feat_dinodelta.npy")):
            warn("No feat_dinodelta.npy: the rallies use the base model.")
            model_name = "base"
        elif not os.path.exists(rally_model.path(model_name)):          # e.g. a pack with no basedelta files
            warn(f"No rally model file {os.path.basename(rally_model.path(model_name))}: the rallies use the base model.")
            model_name = "base"
    say("@stage rallies start")
    t = time.time()
    full = json.load(open(W("fullflights_s0.35.json"))) if ball_ok else None
    if given is None:
        prob = rally_model.predict(MID, model_name, flights=None if full is None else full["flights"])
        STAGE_KEYS["rallies"] = rally_key(model_name)
        save_keys()
        np.save(W(f"rally_prob_{model_name}.npy"), prob.astype(np.float32))
    else:                                             # the clips of the basic detection: no rally model
        prob, model_name = given.prob, basic.get("rallyModel")
        STAGE_KEYS["rallies"] = content_key("rows", files=[cfg["rows"]])
        save_keys()
    seg, serves = chain.segments(prob, full, cfg) if RANGE is None else chain.segments(prob, full, cfg, *RANGE)
    if given is not None:                             # only the serve events are from chain.segments
        seg = [given_rows.seg(r, prob) for r in given.rows]
    STAGE_S["rallies"] = round(time.time() - t, 1)
    say("@stage rallies done", STAGE_S["rallies"])

    # ---- pose10 (A140, off by default): poses at 10 fps in the rally windows. An error gives a warning; the run goes on.
    if ball_ok and seg and cfg.get("pose10"):
        stage_pose10(work, a, cfg, seg if given is None else sorted(seg + [given_rows.seg(r, prob) for r in given.possible]), warn)

    # ---- winners. G13: from here an exception gives a partial result with the rallies that are ready.
    out, partial = chain.rally_rows(seg), False
    possible = []                                     # the possible points of the basic detection (setting "rows")
    if given is not None:
        out, possible = [dict(r) for r in given.rows], [dict(r) for r in given.possible]
    try:
        if ball_ok and (seg or possible):
            say("@stage winners start")
            t = time.time()
            chain.FAULTS.clear()
            if given is None:
                out = chain.winners(MID, seg, full, serves, prob=prob)
            else:
                out, possible = given_rows.run(given, lambda s, keep: chain.winners(MID, s, full, serves, prob=prob, given=keep))
            for text in chain.fault_texts():
                warn(text)
            STAGE_S["winners"] = round(time.time() - t, 1)
            say("@stage winners done", STAGE_S["winners"])
        if ball_ok:
            try:
                add_views(work, out + possible, n)
            except Exception as e:        # with no view, the app shows the picture of the rally start
                traceback.print_exc()
                warn(f"No player pictures ({type(e).__name__}: {e}). The player question shows the picture of the rally start.")
            try:
                net = load_net_events(work)
                add_net_hits(out + possible, net)
                write_overlay(work, n, full, serves, net)
            except Exception as e:        # the overlay is a debug view: the result is more important
                traceback.print_exc()
                warn(f"No overlay data ({type(e).__name__}: {e}).")
    except Exception as e:
        traceback.print_exc()
        partial = True
        has_winners = any("winner" in r for r in out)
        warn(f"The run failed after the rally stage ({type(e).__name__}: {e})." +
             ("" if has_winners else " The result has only the rally boundaries: no winners, no serve faults."))
    save_times()
    # version (G14): the contract with the app (DetectResult.CONTRACT_VERSION). 2 = video seconds (G2), videoId, work,
    # cache, partial, view.picture. Increase it when the app cannot read the file in the old way.
    res = {"version": 2, "video": os.path.abspath(a.video), "videoId": vid, "work": work, "videoSeconds": n, "settings": cfg,
           "range": None if RANGE is None else list(RANGE),
           "machine": MACHINE, "rallyModel": model_name, "cache": {"ballFile": os.path.basename(lab.blob_file(work, *ball_window(n))) if ball_ok else None,
                                               "stageKeys": {k: v for k, v in STAGE_KEYS.items() if v is not None}},
           "stageSeconds": {k: v for k, v in STAGE_S.items() if v is not None}, "thisRunSeconds": round(time.time() - t_all, 1),
           "created": time.strftime("%Y-%m-%dT%H:%M:%S"), "partial": partial, "warnings": warnings,
           "videoFormat": dict(VIDEO, ballDecode="10-bit decode (decode10.py)" if VIDEO["bits"] > 8 else "ball_wasb"),
           "rallies": out}
    if given is not None:                              # the setting "rows": see given_rows.py
        res["possible"] = possible
        res["rowsFrom"] = given_rows.record(given, cfg["rows"])
        res.update({k: basic[k] for k in given_rows.COPY if basic.get(k) is not None})
    if recovery(work):                                 # A134: the tries of the guard (lab data, not a user warning)
        res["recovery"] = recovery(work)
    if FALLBACK:                                       # A132: for the lab (not a user warning); only after a fallback
        res["parallelFallback"] = dict(FALLBACK)
    # A115: the looks of the players (a clothes change starts a new look); the app asks who is who once for each
    import looks
    res["looks"] = looks.segments(out, n)
    json.dump(res, open(W("result.json"), "w"), indent=1, default=float)
    # the facts of the Stats tab (stats_facts.py): only with the ball and the rows of the winners stage. An error gives
    # no facts file and a line in run.log; the result stays (the app runs stats_facts.py again when the file is missing).
    if ball_ok and any(r.get("chain") for r in out + possible):
        try:
            import stats_facts
            stats_facts.write(work, res, W("facts.json"), paths=False)
            say("@facts", W("facts.json"))
        except Exception as e:
            traceback.print_exc()
            say(f"No stats facts ({type(e).__name__}: {e}).")
    say("@result", W("result.json"))


if __name__ == "__main__":
    try:
        main()
    except Exception as e:
        if type(e).__name__ != "DiskFull":
            traceback.print_exc()
        say("@error", error_text(e))
        sys.exit(1)
