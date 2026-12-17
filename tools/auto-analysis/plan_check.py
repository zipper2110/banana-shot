"""A152: the check of detect.py --plan against real runs, stage by stage (a lab check with the GPU: run it through
heavy_lock). It copies a work folder of the lab sample, then for each scenario: the plan, a real run of detect.py, and a
compare of the plan lines with the "@stage" lines of run.log.

    python heavy_lock.py run --who s5 --what "A152 plan check" -- python plan_check.py --out D:/bananashot-lab/ws/s5/a152/check

The scenarios, in this order on the same folder:
  old    the copy as it is (the keys of an old run): most stages run
  again  the folder after that run: all stages valid
  range  a match range: the ball file is cut from the full file, the range stages run
  lost   pose.npy and court_track_refined.json deleted: pose and court2 run, the flights follow court2

A plan "rerun" with the reason "follows" can meet a run "skip": the earlier stage ran but gave the same bytes. The
check counts it apart (allowed). Each other difference is a fault. The result goes to <out>/plan_check.json.
"""
import argparse, json, os, re, shutil, subprocess, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
SAMPLE_WORK = r"D:\bananashot-lab\app\Sample m1020"
SAMPLE_VIDEO = r"D:\bananashot-lab\samples\m1020_sample.mp4"
COPY = ("audio.flac", "court.json", "court_track.json", "court_track_refined.json", "feat_audio.npy", "feat_dino.npy",
        "feat_dinodelta.npy", "feat_dinogrid.npy", "feat_mel.npy", "feat_wasb.npy", "feat_wasbf.npy",
        "fullflights_s0.35.json", "hits.npy", "kf", "kf.done", "kf_times.csv", "net_events.json", "pose.npy", "pts.npy",
        "rally_prob_ball.npy", "result.json", "stage_times.json", "wasb_0_180_s0.35_k2.npy")


def plan_lines(video, work, settings):
    r = subprocess.run([sys.executable, "-u", os.path.join(HERE, "detect.py"), "--video", video, "--work", work,
                        "--settings", settings, "--plan"], capture_output=True, text=True, cwd=HERE)
    rows = [json.loads(x.split(" ", 1)[1]) for x in r.stdout.splitlines() if x.startswith("@plan ")]
    end = [json.loads(x.split(" ", 1)[1]) for x in r.stdout.splitlines() if x.startswith("@plan-end ")]
    if r.returncode or not end:
        raise RuntimeError("the plan failed: " + (r.stdout + r.stderr)[-2000:])
    return rows, end[0]


def run(video, work, settings, log):
    t = time.time()
    with open(log, "w", encoding="utf-8") as f:
        r = subprocess.run([sys.executable, "-u", os.path.join(HERE, "detect.py"), "--video", video, "--work", work,
                            "--settings", settings], stdout=f, stderr=subprocess.STDOUT, cwd=HERE)
    if r.returncode:
        raise RuntimeError(f"the run failed (exit {r.returncode}): see {log}")
    return round(time.time() - t, 1)


def run_states(log):
    """{stage: "ran" | "skip"} of run.log. The flights parts from "flights part <p> done"; netmask in the ball stage:
    the stage keys of the run (see compare)."""
    text = open(log, encoding="utf-8", errors="replace").read()
    out = {}
    for name, what in re.findall(r"^@stage (\S+) (start|skip)", text, re.M):
        out[name] = "ran" if what == "start" else out.get(name, "skip")
    if "@stage flights" in text:
        for p in ("flights", "netevents", "wasbf"):
            out[p] = "ran" if re.search(rf"^flights part {p} done", text, re.M) else "skip"
    if re.search(r"^ball: the ball file of the range is cut", text, re.M):
        out["ball"] = "skip"
    return out


def compare(rows, states):
    """The faults and the allowed differences of the plan rows against the run states."""
    faults, allowed = [], []
    for r in rows:
        s, plan = r["stage"], r["state"]
        got = states.get(s)
        if s == "netmask" and r["reason"] == "follows" and r["after"] == "ball":
            got = "ran" if states.get("ball") == "ran" else got     # the ball stage wrote the masks
        if plan == "none":
            ok = got is None
        elif plan == "valid":
            ok = got in (None, "skip")
        else:
            ok = got == "ran"
            if not ok and r["reason"] == "follows" and got in (None, "skip"):
                allowed.append(f"{s}: plan rerun (follows {r['after']}), run {got}")
                continue
        if not ok:
            faults.append(f"{s}: plan {plan} ({r['reason']}), run {got}")
    return faults, allowed


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", required=True)
    ap.add_argument("--source", default=SAMPLE_WORK)
    ap.add_argument("--video", default=SAMPLE_VIDEO)
    a = ap.parse_args()
    work = os.path.join(a.out, "work")
    if os.path.exists(work):
        shutil.rmtree(work)
    os.makedirs(work)
    for f in COPY:
        src = os.path.join(a.source, f)
        if os.path.isdir(src):
            shutil.copytree(src, os.path.join(work, f))
        elif os.path.exists(src):
            shutil.copy2(src, os.path.join(work, f))
    base = {"ballPass": True, "threshold": 0.5, "shortPoints": True}
    scenarios = [("old", base, None), ("again", base, None), ("range", dict(base, range=[30.0, 150.0]), None),
                 ("lost", dict(base, range=[30.0, 150.0]), ("pose.npy", "court_track_refined.json"))]
    report = []
    for name, settings, delete in scenarios:
        for f in delete or ():
            os.remove(os.path.join(work, f))
        sfile = os.path.join(a.out, f"settings_{name}.json")
        json.dump(settings, open(sfile, "w"))
        rows, end = plan_lines(a.video, work, sfile)
        log = os.path.join(a.out, f"run_{name}.log")
        seconds = run(a.video, work, sfile, log)
        states = run_states(log)
        faults, allowed = compare(rows, states)
        item = {"scenario": name, "plan": {r["stage"]: [r["state"], r["reason"], r["after"], r["seconds"]] for r in rows},
                "run": states, "faults": faults, "allowed": allowed, "planSeconds": end["seconds"],
                "runSeconds": seconds}
        report.append(item)
        print(f"{name}: faults {len(faults)}, allowed {len(allowed)}, plan {end['seconds']} s, run {seconds} s", flush=True)
        for x in faults + allowed:
            print("   ", x, flush=True)
    json.dump(report, open(os.path.join(a.out, "plan_check.json"), "w"), indent=1)
    print("faults in all:", sum(len(r["faults"]) for r in report))


if __name__ == "__main__":
    main()
