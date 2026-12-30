"""The review page of a ball round: the user looks at each point that the round changed and says if the new ball is right.

A round folder (outside git, for example D:/bananashot-lab/ws/s5/ball/round-1/) holds:
  before.json, after.json    the output of `ball_coverage.py run` (point, start, end, flight, longest, gaps, seen)
  overlay-before.json, overlay-after.json   the overlay of each run: flights (curve = the predicted places), events
                             (hit, bounce) and serves. round.json can name other paths: {"overlayBefore": ..., ...}
  repairs.json (optional)    {"<point>": "what repaired it, one line"}
The tool writes clips/p<N>.mp4 and clips/p<N>.json (the times of the pictures), index.html, and the server writes
review.json: {"<point>": {"verdict": "good" | "wrong object" | "still lost" | "no ball to see", "comment": "...", "at": "..."}}.
"no ball to see": the ball is hidden or out of the picture; it sets the possible limit of the point.
With no after.json (or no overlay-after.json) the old data is also the new data: a test of the page.

Usage:
  python ball_round_page.py clips <round> --pts pts.npy (--pics <dir> | --video V) [--points 7,10,43] [--width 1920] [--crf 18] [--budget 290]
  python ball_round_page.py page <round> [--project <app project folder>] [--points 7,10,43] [--min 0.02]
  python ball_round_page.py serve <round> [--port 8794] [--no-browser]
--pics can hold each n-th picture only (for example each 4th): the clip then has 60/n pictures in each second.
--replace: make the clips again (for example --width 1920 --crf 18) with the same pictures, and swap each one in one step
when it is complete, also while the page is open. A clip of each n-th picture needs --pics, a full clip --video.
--budget: the clip step starts no new point when the estimated end is after this many seconds.
--project: the app project of the match (edl.json, score.json, read only): the player names, near player and winner.
The page has a short list (the worse points, the 8 largest gains and 4 random points) and a switch to all points.
serve takes the next port when the port is in use, and opens the page in the browser.
clips makes the clips of the points (0.4 s before the serve hit to 0.4 s after the end) from the pictures that are on
the disk already (--pics: <dir>/<point>/<frame index>.jpg), or it decodes only these pieces of the video (--video).
Run it with the heavy lock. With no --points, the changed points (by --min of coverage, or a changed path) get a clip.
Picture k of a clip shows at k/60 s of the clip, and its video time is times[k] (pts.npy), also for a video with a
changing picture rate.
"""
import argparse, datetime, http.server, json, os, random, re, shutil, socket, subprocess, sys, time, webbrowser

PAD_S = 0.4
MIN_FREE_GB = 10.0


def load(p, default=None):
    if not os.path.exists(p):
        return default
    return json.load(open(p, encoding="utf-8"))


def files(rd):
    """The paths of the data of the round folder rd."""
    cfg = load(os.path.join(rd, "round.json"), {})
    j = lambda k, name: cfg.get(k) or os.path.join(rd, name)
    out = {"before": j("before", "before.json"), "after": j("after", "after.json"),
           "overlayBefore": j("overlayBefore", "overlay-before.json"), "overlayAfter": j("overlayAfter", "overlay-after.json")}
    if not os.path.exists(out["after"]):
        out["after"] = out["before"]
    if not os.path.exists(out["overlayAfter"]):
        out["overlayAfter"] = out["overlayBefore"]
    return out


def changed(before, after, least):
    """[(point, gain, before row, after row)]: worse points first (the most worse first), then the largest gains."""
    by = {r["point"]: r for r in after}
    rows = []
    for b in before:
        a = by.get(b["point"])
        if a is None:
            continue
        gain = a["flight"] - b["flight"]
        moved = len(a["seen"]) != len(b["seen"]) or any(abs(x[1] - y[1]) > 2 or abs(x[2] - y[2]) > 2 for x, y in zip(a["seen"], b["seen"]))
        if abs(gain) >= least or moved:
            rows.append((b["point"], gain, b, a))
    return sorted([r for r in rows if r[1] < 0], key=lambda r: r[1]) + sorted([r for r in rows if r[1] >= 0], key=lambda r: -r[1])


def short_list(order_rows):
    """The points for a quick look: all worse points, the 8 largest gains, 4 random points of the rest (always the same)."""
    worse = [r[0] for r in order_rows if r[1] < 0]
    gains = [r[0] for r in order_rows if r[1] >= 0][:8]
    rest = sorted(r[0] for r in order_rows if r[0] not in worse and r[0] not in gains)
    return worse + gains + sorted(random.Random(1).sample(rest, min(4, len(rest))))


def pick_points(rd, given, least):
    f = files(rd)
    if given:
        return [int(x) for x in given.split(",")]
    rows = changed(load(f["before"]), load(f["after"]), least)
    first = short_list(rows)
    return first + [r[0] for r in rows if r[0] not in first]


# ---- Clips ---------------------------------------------------------------------------------------------------------

def swap_in(new, old):
    """Replace old by new in one step. The server can hold old open for a moment: then try again."""
    for k in range(50):
        try:
            os.replace(new, old)
            return
        except PermissionError:
            time.sleep(0.2)
    raise SystemExit(f"cannot replace {old}: the file stays in use")


def cut_clips(rd, video, pics, pts_file, points, width, budget, replace=False, crf=24, preset="veryfast"):
    import numpy as np
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    import platform_cfg
    pts = np.load(pts_file)
    t_start, done_pics, done_s = time.time(), 0, 0.0
    rows = {r["point"]: r for r in load(files(rd)["before"])}
    out = os.path.join(rd, "clips")
    os.makedirs(out, exist_ok=True)
    for n in points:
        free = shutil.disk_usage(out).free / 1e9
        if free < MIN_FREE_GB + 1:
            sys.exit(f"stop: only {free:.1f} GB free on the disk of {out}")
        r = rows[n]
        i0, i1 = np.searchsorted(pts, r["start"] - PAD_S), np.searchsorted(pts, r["end"] + PAD_S)
        fps, idx = 60, list(range(i0, i1))
        mp4, info = os.path.join(out, f"p{n}.mp4"), os.path.join(out, f"p{n}.json")
        old = load(info)
        if replace:
            # A new clip of the same pictures (the same times, so that the marks of the open page fit), only wider or better
            if not old or not os.path.exists(mp4):
                print(f"point {n}: no clip to replace", flush=True)
                continue
            if old.get("width", 960) == width and old.get("crf", 24) == crf:
                print(f"point {n}: done before", flush=True)
                continue
            use_pics = old["fps"] < 60
            if use_pics and not pics or not use_pics and not video:
                print(f"point {n}: the clip has {old['fps']} pictures a second; it needs {'--pics' if use_pics else '--video'}", flush=True)
                continue
        elif os.path.exists(mp4) and old:
            print(f"point {n}: done before", flush=True)
            continue
        else:
            use_pics = bool(pics)
        if use_pics:
            folder = os.path.join(pics, str(n))
            if not os.path.isdir(folder):
                print(f"point {n}: no pictures in {folder}", flush=True)
                continue
            have = sorted(int(f[:-4]) for f in os.listdir(folder) if f.endswith(".jpg"))
            k = have[1] - have[0] if len(have) > 1 else 1
            if have != list(range(have[0], have[-1] + 1, k)) or 60 % k:
                sys.exit(f"point {n}: the pictures in {folder} are not each {k}-th picture")
            fps, idx = 60 // k, have
            # The pictures as one list, so that a step of k in the file numbers is no problem
            lst = os.path.join(out, f"p{n}.txt")
            open(lst, "w").write("".join(f"file '{os.path.join(folder, '%06d.jpg' % i).replace(os.sep, '/')}'\nduration {1 / fps:.6f}\n" for i in have))
            src = ["-f", "concat", "-safe", "0", "-i", lst]
        else:
            # -ss half a picture before the first picture: ffmpeg gives the first picture at or after it
            src = ["-hwaccel", "cuda", "-ss", "%.4f" % (pts[i0] - .008), "-i", video]
        times = [round(float(pts[i]), 4) for i in idx]
        if replace and (fps != old["fps"] or times != old["times"]):
            print(f"point {n}: the new clip has other pictures than the old one; not replaced", flush=True)
            continue
        if done_s and time.time() - t_start + len(idx) * done_s / done_pics > budget:
            print(f"stop before point {n}: the time budget of {budget} s is used", flush=True)
            break
        # Each picture once, at k/60 s. A key picture each 10 pictures, so that a step back in the page is fast.
        t0 = time.time()
        target = os.path.join(out, f"p{n}.new.mp4") if replace else mp4
        subprocess.run([platform_cfg.tool("ffmpeg"), "-v", "error", "-y", *src, "-frames:v", str(len(idx)), "-an",
                        "-vf", f"setpts=N/{fps}/TB,scale={width}:-2:flags=lanczos", "-r", str(fps), "-fps_mode", "cfr",
                        "-c:v", "libx264", "-preset", preset, "-crf", str(crf), "-g", "10", "-pix_fmt", "yuv420p",
                        "-movflags", "+faststart", target], check=True)
        got = int(subprocess.run([platform_cfg.tool("ffprobe"), "-v", "error", "-count_frames", "-select_streams", "v:0", "-show_entries",
                                  "stream=nb_read_frames", "-of", "csv=p=0", target], capture_output=True, text=True).stdout.strip() or 0)
        if got != len(idx):
            print(f"point {n}: the new clip has {got} pictures in place of {len(idx)}; not used", flush=True)
            os.remove(target)
            continue
        if replace:
            swap_in(target, mp4)
        # The json last: a clip with its json is complete, so that a stopped run can continue
        tmp = info + ".tmp"
        json.dump({"point": n, "fps": fps, "width": width, "crf": crf, "times": times}, open(tmp, "w"))
        os.replace(tmp, info)
        if use_pics:
            os.remove(lst)
        done_pics, done_s = done_pics + len(idx), done_s + time.time() - t0
        print(f"point {n}: {len(idx)} pictures at {fps} a second, {os.path.getsize(mp4) / 1e6:.1f} MB, {time.time() - t0:.1f} s", flush=True)


# ---- Page ----------------------------------------------------------------------------------------------------------

def overlay_part(o, a, z):
    """The overlay data of a..z: predicted places (the curves of the flights), hits and bounces."""
    pred = [[round(c[0], 3), round(c[1], 1), round(c[2], 1)] for f in o.get("flights", []) if f["t1"] >= a and f["t0"] <= z
            for c in f.get("curve", []) if a <= c[0] <= z]
    ev = [{"t": round(e["t"], 3), "kind": e["kind"], "x": e["px"][0], "y": e["px"][1]} for e in o.get("events", [])
          if a <= e["t"] <= z and e["kind"] in ("hit", "bounce") and e.get("px")]
    return {"pred": sorted(pred), "events": ev}


PLAIN = [("WORSE: ", "Worse: "), ("Closer look at the far half: ", "The closer look at the far half found "),
         ("mostly: no find", "mostly the app did not find the ball"), ("mostly: no flight curve", "mostly the app found the ball, but made no flight of it"),
         ("mostly: found but not joined to the path", "mostly the app found the ball, but did not join it to the path"),
         ("mostly: other path", "mostly the app followed a different object"), ("Wrong place found in the check: ", "A wrong place in the check: ")]


def plain(s):
    for a, b in PLAIN:
        s = s.replace(a, b)
    # Video times as the user sees them (m:ss.ss), not raw seconds
    return re.sub(r"at (\d+(?:\.\d+)?) s", lambda m: "at %d:%05.2f" % divmod(float(m.group(1)), 60), s)


def app_points(project):
    """{point number of the app: {near, far, winner}} from the app project (read only)."""
    if not project:
        return {}, None
    pts = sorted(load(os.path.join(project, "edl.json"))["points"], key=lambda p: p["startMs"])
    sc = load(os.path.join(project, "score.json"), {})
    names = {1: sc.get("player1Name") or "Player 1", 2: sc.get("player2Name") or "Player 2"}
    out = {}
    for i, p in enumerate(pts, 1):
        near = (p.get("auto") or {}).get("nearPlayer")
        won = (sc.get("outcomes") or {}).get(p["id"])
        out[i] = {"near": names.get(near), "far": names.get(3 - near) if near else None, "winner": names.get({"P1": 1, "P2": 2}.get(won)),
                  "startMs": p["startMs"], "endMs": p["endMs"]}
    return out, names


def point_data(n, b, a, ob, oa, repairs, rd, app):
    times = (load(os.path.join(rd, "clips", f"p{n}.json")) or {}).get("times")
    lo, hi = (times[0], times[-1]) if times else (b["start"] - PAD_S, b["end"] + PAD_S)
    # S5: the seen ball is "seen" of the coverage rows; in a round a seen place can have no flight
    side = lambda r, o: dict(overlay_part(o, lo, hi), seen=[s for s in r["seen"] if lo <= s[0] <= hi], flight=r["flight"], longest=r["longest"],
                             gaps=[[g["t0"], g["t1"]] for g in r["gaps"]], tracked=[s[0] for s in r["seen"]],
                             play=r.get("play") or [[r["start"], r["end"]]], missing=r.get("missing"))
    fps = (load(os.path.join(rd, "clips", f"p{n}.json")) or {}).get("fps", 60)
    return {"point": n, "start": b["start"], "end": b["end"], "clip": f"clips/p{n}.mp4" if times else None, "times": times, "fps": fps,
            "repair": plain(repairs.get(str(n), "")), "app": app.get(n), "old": side(b, ob), "new": side(a, oa)}


def make_page(rd, points, least, project, out=None):
    import numpy as np
    f = files(rd)
    app, names = app_points(project)
    before, after = load(f["before"]), load(f["after"])
    ob, oa = load(f["overlayBefore"]), load(f["overlayAfter"])
    repairs = load(os.path.join(rd, "repairs.json"), {})
    rows = changed(before, after, least)
    order, short = [r[0] for r in rows], short_list(rows)
    if points:
        order = [p for p in order if p in points] + [p for p in points if p not in order]
    bb, aa = {r["point"]: r for r in before}, {r["point"]: r for r in after}
    data = [dict(point_data(n, bb[n], aa[n], ob, oa, repairs, rd, app), short=short.index(n) if n in short else None) for n in order]
    same = f["after"] == f["before"] and f["overlayAfter"] == f["overlayBefore"]
    head = {"round": os.path.basename(os.path.normpath(rd)), "same": same, "points": len(before), "players": names,
            "meanBefore": float(np.mean([r["flight"] for r in before])), "meanAfter": float(np.mean([r["flight"] for r in after]))}
    html = PAGE.replace("/*DATA*/null", json.dumps({"head": head, "points": data}, separators=(",", ":")))
    # Write a new page in one step: the user can have the page open
    target = os.path.join(out or rd, "index.html")
    open(target + ".tmp", "w", encoding="utf-8").write(html)
    os.replace(target + ".tmp", target)
    print(f"{target}: {len(data)} points")


# ---- Server: the page and review.json ------------------------------------------------------------------------------

def serve(rd, port, browser=True):
    rd = os.path.normpath(rd)
    path = os.path.join(rd, "review.json")

    class H(http.server.SimpleHTTPRequestHandler):
        def __init__(self, *a, **k):
            super().__init__(*a, directory=rd, **k)

        def log_message(self, *a):
            pass

        def do_GET(self):
            p = self.path.split("?")[0]
            # Only the page, the clips and the answers: the round folder can have private subfolders
            if not (p in ("/", "/index.html", "/review.json") or re.fullmatch(r"/clips/p\d+\.mp4", p)):
                self.send_error(404); return
            if p == "/review.json":
                body = json.dumps(load(path, {})).encode()
                self.send_response(200); self.send_header("Content-Type", "application/json"); self.send_header("Cache-Control", "no-store")
                self.end_headers(); self.wfile.write(body); return
            super().do_GET()

        def do_POST(self):
            if self.path != "/review":
                self.send_error(404); return
            entry = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or b"{}")
            all_ = load(path, {})
            n = str(int(entry.pop("point")))
            entry["at"] = datetime.datetime.now().isoformat(timespec="seconds")
            all_[n] = entry
            tmp = path + ".tmp"
            json.dump(all_, open(tmp, "w", encoding="utf-8"), indent=1, ensure_ascii=False)
            os.replace(tmp, path)
            self.send_response(200); self.send_header("Content-Type", "application/json"); self.end_headers()
            self.wfile.write(b'{"ok":true}')

    if not os.path.exists(os.path.join(rd, "index.html")):
        sys.exit(f"No page in {rd}. Make it first: python ball_round_page.py page {rd}")
    class Server(http.server.ThreadingHTTPServer):
        # No shared port: on Windows the address reuse lets a second server take a port that is in use
        allow_reuse_address = False

        def server_bind(self):
            if hasattr(socket, "SO_EXCLUSIVEADDRUSE"):
                self.socket.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
            super().server_bind()

    srv = None
    for p in range(port, port + 20):
        try:
            srv = Server(("127.0.0.1", p), H)
            break
        except OSError:
            print(f"Port {p} is in use. I try port {p + 1}.", flush=True)
    if srv is None:
        sys.exit(f"Ports {port} to {port + 19} are all in use.")
    url = f"http://localhost:{srv.server_address[1]}/"
    print(f"The review page is open at {url}", flush=True)
    print(f"Your answers go to {path}. Close this window (or press Ctrl+C) to stop the page.", flush=True)
    if browser:
        webbrowser.open(url)
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass


PAGE = r"""<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><title>Ball round review</title>
<style>
:root{--bg:#15171a;--panel:#1e2125;--line:#30343a;--fg:#e8eaed;--fg2:#a6abb3;--lime:#cde84a;--old:#ff9d4a;--new:#4ad8ff;--seen:#ffffff;--bad:#ff6b6b;--good:#6bdc8b}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--fg);font:14px system-ui,sans-serif;display:flex;height:100vh}
#list{width:300px;overflow:auto;border-right:1px solid var(--line);flex:none}
#list .head{padding:12px;color:var(--fg2);font-size:12.5px;border-bottom:1px solid var(--line)}#list .head button{margin-top:8px;width:100%}
.item{padding:9px 12px;border-bottom:1px solid var(--line);cursor:pointer}.item:hover{background:var(--panel)}
.item.sel{background:#2a2f1a;border-left:3px solid var(--lime)}.item .n{font-weight:600}.item .d{color:var(--fg2);font-size:12.5px;margin-top:2px}
.worse{color:var(--bad)}.better{color:var(--good)}.tag{float:right;font-size:11.5px;padding:1px 6px;border-radius:8px;background:var(--line)}
#main{flex:1;display:flex;flex-direction:column;min-width:0;padding:12px;gap:10px;overflow:auto}
#title{font-size:17px;font-weight:600}#sub{color:var(--fg2)}
#views{display:flex;gap:10px;align-items:flex-start}.view{position:relative;flex:1;min-width:0;overflow:hidden;cursor:zoom-in}.zoomed .view{cursor:grab}
.view video{width:100%;display:block;background:#000;transform-origin:0 0}.view canvas{position:absolute;left:0;top:0;width:100%;height:100%;pointer-events:none}
.view .lab{position:absolute;left:8px;top:6px;font-weight:600;padding:2px 8px;border-radius:6px;background:#000a;z-index:2}
#bars{position:relative}#bars canvas{width:100%;height:58px;display:block;cursor:pointer;background:var(--panel);border-radius:6px}
#ctl{display:flex;flex-wrap:wrap;gap:8px;align-items:center}
button{background:var(--panel);color:var(--fg);border:1px solid var(--line);border-radius:6px;padding:6px 10px;font:inherit;cursor:pointer}
button.on{border-color:var(--lime);color:var(--lime)}kbd{font-size:11px;color:var(--fg2);border:1px solid var(--line);border-radius:4px;padding:0 4px;margin-left:4px}
#clock{font-variant-numeric:tabular-nums;color:var(--fg2);min-width:210px}
#legend{color:var(--fg2);font-size:12.5px;display:flex;gap:14px;flex-wrap:wrap}
#verdict{display:flex;gap:8px;align-items:flex-start;flex-wrap:wrap;border-top:1px solid var(--line);padding-top:10px}
#verdict textarea{flex:1;min-width:260px;height:52px;background:var(--panel);color:var(--fg);border:1px solid var(--line);border-radius:6px;padding:6px;font:inherit}
#saved{color:var(--fg2);font-size:12.5px;align-self:center}
#help{background:var(--panel);border:1px solid var(--line);border-radius:6px;padding:7px 10px;font-size:12.5px;color:var(--fg2);line-height:1.5}#help b{color:var(--fg)}
.note{color:var(--fg2);font-size:12.5px}
</style></head><body>
<div id="list"></div>
<div id="main">
 <div id="help"><b>Marks:</b> &#9679; larger white dot = the ball that the app sees now, small white dots = its last half second &middot; small orange or blue dots = where the app expects the ball (they do not count)
  &middot; <span style="color:#ffd84a">&#9650;</span> hit &middot; <span style="color:#7dff7d">&#10006;</span> bounce.
  <b>Bar:</b> color = the app sees the ball, dark = the app does not see it while the ball is in play, lime strip = ball in play, no fill = not in play.
  <b>Zoom:</b> mouse wheel or Z / X at the mouse place, drag to move, double-click for the full picture; 1 or 2 shows one side at full width.
  <b>Keys:</b> Space play &middot; &larr; &rarr; one picture &middot; S slow &middot; G next gap &middot; H hide or show the marks &middot; N / P next or previous point &middot;
  Q good &middot; W wrong object &middot; E still lost &middot; R no ball to see. Each answer and comment saves at once.</div>
 <div><div id="title"></div><div id="sub"></div></div>
 <div id="ctl">
  <button id="vOld">Before<kbd>1</kbd></button><button id="vNew">After<kbd>2</kbd></button><button id="vBoth">Side by side<kbd>3</kbd></button>
  <button id="play">Play<kbd>Space</kbd></button><button id="slow">Slow<kbd>S</kbd></button>
  <button id="back">&#9664; Picture<kbd>&larr;</kbd></button><button id="fwd">Picture &#9654;<kbd>&rarr;</kbd></button>
  <button id="gap">Next gap<kbd>G</kbd></button><span id="clock"></span>
 </div>
 <div id="views"></div>
 <div id="bars"><canvas id="bar" height="58"></canvas></div>
 <div id="verdict">
  <button data-v="good">Good<kbd>Q</kbd></button><button data-v="wrong object">Wrong object<kbd>W</kbd></button><button data-v="still lost">Still lost<kbd>E</kbd></button><button data-v="no ball to see">No ball to see<kbd>R</kbd></button>
  <textarea id="comment" placeholder="Comment (optional). It saves at once."></textarea><span id="saved"></span>
 </div>
 <div class="note">Good = the new ball is right. Wrong object = the app follows something that is not the ball. Still lost = you can see the ball, but the app does not.
  No ball to see = the ball is hidden or out of the picture. The answers go to review.json in the round folder.</div>
</div>
<script>
const DATA = /*DATA*/null;
const W = 1920, H = 1080;
let cur = 0, view = "both", slow = false, reviews = {}, server = location.protocol.startsWith("http"), quick = true, POINTS = [];
const $ = id => document.getElementById(id);
const fmt = t => Math.floor(t / 60) + ":" + (t % 60).toFixed(2).padStart(5, "0");
const mmss = t => Math.floor(t / 60) + ":" + String(Math.floor(t % 60)).padStart(2, "0");
const ss = s => s.length ? s[0].toUpperCase() + s.slice(1) : s;
function players(p) { const a = p.app; return a && a.near ? `${a.near} near, ${a.far} far` : ""; }
function pickPoints() { POINTS = quick ? DATA.points.filter(p => p.short !== null).sort((a, b) => a.short - b.short) : DATA.points; }
const pct = v => (100 * v).toFixed(0) + " %";

function listHtml() {
  const h = DATA.head;
  const done = POINTS.filter(p => (reviews[p.point] || {}).verdict).length;
  let s = `<div class="head">The app sees the ball in ${pct(h.meanBefore)} of the play time before, and in ${pct(h.meanAfter)} after the change` +
    ` (all ${h.points} points). ${quick ? `Quick look: ${POINTS.length} points (the worse ones, the largest gains and 4 random ones).` : `All ${POINTS.length} changed points.`}` +
    ` ${done} of ${POINTS.length} have an answer.` + (h.same ? "<br><b>Test: the old path is also the new path.</b>" : "") +
    `<button id="mode">${quick ? `Show all ${DATA.points.length} changed points` : "Show the quick look only"}</button></div>`;
  POINTS.forEach((p, i) => {
    const d = p.new.flight - p.old.flight, r = reviews[p.point] || {};
    s += `<div class="item${i === cur ? " sel" : ""}" data-i="${i}"><span class="tag">${r.verdict || (r.comment ? "comment" : "open")}</span>` +
      `<div class="n">Point ${p.point} &middot; ${mmss(p.start)} <span class="${d < 0 ? "worse" : d > 0 ? "better" : ""}">${d < 0 ? "worse" : "better"} ${d >= 0 ? "+" : ""}${(100 * d).toFixed(0)} %</span></div>` +
      `<div class="d">${players(p)}${players(p) ? " &middot; " : ""}ball seen ${pct(p.old.flight)} &rarr; ${pct(p.new.flight)}</div></div>`;
  });
  $("list").innerHTML = s;
  document.querySelectorAll(".item").forEach(e => e.onclick = () => show(+e.dataset.i));
  $("mode").onclick = () => { const n = POINTS[cur] && POINTS[cur].point; quick = !quick; pickPoints();
    const j = POINTS.findIndex(p => p.point === n);
    // The same point stays: no new video, so the picture stays
    if (j >= 0) { cur = j; listHtml(); } else show(0); };
}

let vids = [];
function show(i) {
  saveComment();
  cur = Math.max(0, Math.min(POINTS.length - 1, i));
  const p = POINTS[cur], a = p.app || {};
  $("title").textContent = `Point ${p.point} of the app \u00b7 video time ${mmss(p.start)}` + (a.near ? ` \u00b7 ${players(p)}` : "") + (a.winner ? ` \u00b7 won by ${a.winner}` : "");
  $("sub").textContent = `The app sees the ball in ${pct(p.old.flight)} of the play time before, ${pct(p.new.flight)} after.` +
    ` Longest gap: ${p.old.longest} s before, ${p.new.longest} s after.` + (p.repair ? " " + ss(p.repair) : "") +
    (p.fps < 60 ? ` This clip has only each ${60 / p.fps}th picture of the video, so it is less smooth.` : "");
  const r = reviews[p.point] || {};
  $("comment").value = r.comment || ""; typed = false;
  $("saved").textContent = r.verdict || r.comment ? `Saved${r.verdict ? ": " + r.verdict : ""} (${r.at || "this browser"})` : "";
  document.querySelectorAll("#verdict [data-v]").forEach(b => b.classList.toggle("on", b.dataset.v === r.verdict));
  buildViews();
  listHtml();
}

let shownPoint = -1;
function buildViews() {
  const p = POINTS[cur];
  // A new view of the same point keeps the picture
  const keep = shownPoint === p.point && main() ? main().currentTime : 0; shownPoint = p.point; pause();
  const sides = view === "both" ? ["old", "new"] : [view];
  $("views").innerHTML = sides.map(s => `<div class="view"><span class="lab" style="color:var(--${s})">${s === "old" ? "Before" : "After"}</span>` +
    (p.clip ? `<video muted playsinline preload="auto"></video>` : `<div style="padding:40px;color:var(--fg2)">No clip for this point</div>`) +
    `<canvas></canvas></div>`).join("");
  vids = [...document.querySelectorAll(".view")].map((e, k) => ({side: sides[k], v: e.querySelector("video"), c: e.querySelector("canvas")}));
  vids.forEach(o => { if (o.v) { o.v.addEventListener("loadeddata", draw); o.v.addEventListener("seeked", draw); } });
  applyZoom();
  // The clip as a blob: the small server has no byte ranges, and a video without them cannot seek
  if (p.clip) clipUrl(p.clip).then(u => { const t = keep;
    vids.forEach(o => { if (o.v && POINTS[cur] === p) { o.v.src = u; o.v.playbackRate = slow ? 0.25 : 1; o.v.currentTime = t; } }); });
  ["vOld", "vNew", "vBoth"].forEach(id => $(id).classList.toggle("on", id === {old: "vOld", new: "vNew", both: "vBoth"}[view]));
  $("slow").classList.toggle("on", slow);
}

const blobs = {};
function clipUrl(path) { return blobs[path] || (blobs[path] = fetch(path).then(r => r.blob()).then(b => URL.createObjectURL(b))); }
const main = () => vids[0] && vids[0].v;
let hideMarks = false;
// The zoom of all views: picture place x shows at x * z + f * (view size); f is from 1 - z to 0
const zoom = {z: 1, fx: 0, fy: 0};
let mouse = null, drag = null;
function zoomTo(z, mx, my) {
  z = Math.max(1, Math.min(12, z));
  const fx = mx - (mx - zoom.fx) * z / zoom.z, fy = my - (my - zoom.fy) * z / zoom.z;
  zoom.z = z; zoom.fx = Math.max(1 - z, Math.min(0, fx)); zoom.fy = Math.max(1 - z, Math.min(0, fy)); applyZoom();
}
function applyZoom() {
  vids.forEach(o => o.v && (o.v.style.transform = `translate(${zoom.fx * 100}%, ${zoom.fy * 100}%) scale(${zoom.z})`));
  $("views").classList.toggle("zoomed", zoom.z > 1); draw();
}
// The mouse place as a part (0 to 1) of the view under the mouse
function placeIn(e) { const v = e.target.closest && e.target.closest(".view"); if (!v) return null; const r = v.getBoundingClientRect();
  return [(e.clientX - r.left) / r.width, (e.clientY - r.top) / r.height, r]; }
$("views").addEventListener("wheel", e => { const m = placeIn(e); if (!m) return; e.preventDefault();
  zoomTo(zoom.z * (e.deltaY < 0 ? 1.25 : 0.8), m[0], m[1]); }, {passive: false});
$("views").addEventListener("mousemove", e => { mouse = placeIn(e);
  if (drag && mouse) { zoom.fx = Math.max(1 - zoom.z, Math.min(0, drag[2] + (mouse[0] - drag[0]))); zoom.fy = Math.max(1 - zoom.z, Math.min(0, drag[3] + (mouse[1] - drag[1]))); applyZoom(); } });
$("views").addEventListener("mousedown", e => { const m = placeIn(e); if (m && zoom.z > 1) { drag = [m[0], m[1], zoom.fx, zoom.fy]; e.preventDefault(); } });
window.addEventListener("mouseup", () => drag = null);
$("views").addEventListener("mouseleave", () => mouse = null);
$("views").addEventListener("dblclick", () => { zoom.z = 1; zoom.fx = zoom.fy = 0; applyZoom(); });
function zoomKey(f) { const m = mouse || [0.5, 0.5]; zoomTo(zoom.z * f, m[0], m[1]); }
// The time of the video for the playhead: the clip starts at the first picture of times
function pictureAt(s) { const p = POINTS[cur]; return Math.max(0, Math.min(p.times.length - 1, Math.floor(s * p.fps + 1e-3))); }
function now() { const p = POINTS[cur], v = main(); return p.times && v ? p.times[pictureAt(v.currentTime)] : p.start; }
function frameIndex(t) { const ts = POINTS[cur].times || []; let lo = 0, hi = ts.length - 1;
  while (lo < hi) { const m = (lo + hi + 1) >> 1; if (ts[m] <= t + 1e-4) lo = m; else hi = m - 1; } return lo; }
function seekTo(t) { const p = POINTS[cur]; if (!p.times) return;
  const k = frameIndex(t), x = (k + 0.5) / p.fps; vids.forEach(o => o.v && (o.v.currentTime = x)); }
function step(d) { const p = POINTS[cur]; if (!p.times) return; pause(); const k = frameIndex(now()) + d;
  seekTo(p.times[Math.max(0, Math.min(p.times.length - 1, k))]); }
function pause() { vids.forEach(o => o.v && o.v.pause()); $("play").classList.remove("on"); }
function play() { const v = main(); if (!v) return; if (v.paused) { vids.forEach(o => o.v && o.v.play().catch(() => {})); $("play").classList.add("on"); } else pause(); }
function nextGap() { const p = POINTS[cur], t = now(); pause();
  const g = [...p.old.gaps, ...p.new.gaps].map(x => x[0]).sort((a, b) => a - b).find(x => x > t + 0.02);
  seekTo(g === undefined ? (p.old.gaps[0] || p.new.gaps[0] || [p.start])[0] : g); }

function drawSide(o, t) {
  const p = POINTS[cur], d = p[o.side], c = o.c, v = o.v;
  if (!v) return;
  c.width = c.clientWidth * devicePixelRatio; c.height = c.clientHeight * devicePixelRatio;
  const g = c.getContext("2d"), k = c.width / W;
  g.clearRect(0, 0, c.width, c.height);
  // The marks follow the zoom of the video, and keep their size on the screen
  g.setTransform(zoom.z, 0, 0, zoom.z, zoom.fx * c.width, zoom.fy * c.height);
  const u = devicePixelRatio / zoom.z, col = o.side === "old" ? "#ff9d4a" : "#4ad8ff";
  // Predicted places of 0.5 s before to 0.15 s after: small dots
  if (hideMarks) return; g.fillStyle = col;
  d.pred.forEach(q => { if (q[0] > t - 0.5 && q[0] < t + 0.15) { g.beginPath(); g.arc(q[1] * k, q[2] * k, 1.6 * u, 0, 7); g.fill(); } });
  // Seen places: a trail of 0.5 s, and the place of this picture larger
  d.seen.forEach(q => { if (q[0] > t - 0.5 && q[0] <= t + 0.004) { const a = 1 - (t - q[0]) / 0.5; g.fillStyle = `rgba(255,255,255,${0.25 + 0.6 * a})`;
    g.beginPath(); g.arc(q[1] * k, q[2] * k, 1.6 * u, 0, 7); g.fill(); } });
  const here = d.seen.find(q => Math.abs(q[0] - t) < 0.009);
  if (here) { g.fillStyle = "#fff"; g.strokeStyle = "#000"; g.lineWidth = u; g.beginPath(); g.arc(here[1] * k, here[2] * k, 3 * u, 0, 7); g.fill(); g.stroke(); }
  // Hits and bounces of the last 0.6 s
  d.events.forEach(e => { if (e.t > t - 0.6 && e.t <= t + 0.004) { const x = e.x * k, y = e.y * k, r = 8 * u; g.lineWidth = 2.5 * u;
    if (e.kind === "hit") { g.strokeStyle = "#ffd84a"; g.beginPath(); g.moveTo(x, y - r); g.lineTo(x + r, y + r * .8); g.lineTo(x - r, y + r * .8); g.closePath(); g.stroke(); }
    else { g.strokeStyle = "#7dff7d"; g.beginPath(); g.moveTo(x - r, y - r); g.lineTo(x + r, y + r); g.moveTo(x + r, y - r); g.lineTo(x - r, y + r); g.stroke(); } } });
}

function drawBar(t) {
  const p = POINTS[cur], c = $("bar"), ts = p.times;
  c.width = c.clientWidth * devicePixelRatio; c.height = 58 * devicePixelRatio;
  const g = c.getContext("2d"), a = ts ? ts[0] : p.start - 0.4, z = ts ? ts[ts.length - 1] : p.end + 0.4, X = s => (s - a) / (z - a) * c.width;
  const rowH = 18 * devicePixelRatio, top = [10 * devicePixelRatio, 34 * devicePixelRatio];
  // The lime strip: the ball is in play. Only a gap in play counts; after the rally no ball is normal.
  g.fillStyle = "#cde84a"; p.new.play.forEach(q => g.fillRect(X(q[0]), 2 * devicePixelRatio, X(q[1]) - X(q[0]), 5 * devicePixelRatio));
  ["old", "new"].forEach((s, r) => {
    const d = p[s], y = top[r], col = s === "old" ? "#ff9d4a" : "#4ad8ff";
    g.fillStyle = "#0b0c0e"; d.play.forEach(q => g.fillRect(X(q[0]), y, X(q[1]) - X(q[0]), rowH));
    g.fillStyle = col; const w = Math.max(1, c.width / ((z - a) * 60));
    d.tracked.forEach(q => g.fillRect(X(q), y, w, rowH));
    g.fillStyle = "#e8eaed"; g.font = `${11 * devicePixelRatio}px system-ui`; g.fillText(s === "old" ? "before" : "after", 4, y + rowH - 5 * devicePixelRatio);
  });
  g.fillStyle = "#cde84a"; g.fillRect(X(t) - devicePixelRatio, 0, 2 * devicePixelRatio, c.height);
}

function draw() { const t = now(); vids.forEach(o => drawSide(o, t)); drawBar(t);
  const ts = POINTS[cur].times; $("clock").textContent = `${fmt(t)} \u00b7 picture ${ts ? frameIndex(t) + 1 : 0} of ${ts ? ts.length : 0}` + (slow ? " \u00b7 0.25\u00d7" : ""); }
function loop() { const v = main(); if (v && !v.paused) { if (vids[1] && vids[1].v && Math.abs(vids[1].v.currentTime - v.currentTime) > 0.04) vids[1].v.currentTime = v.currentTime; draw(); }
  requestAnimationFrame(loop); }

$("bar").onclick = e => { const p = POINTS[cur], ts = p.times; if (!ts) return; pause();
  const r = e.target.getBoundingClientRect(); seekTo(ts[0] + (e.clientX - r.left) / r.width * (ts[ts.length - 1] - ts[0])); };
$("vOld").onclick = () => { view = "old"; buildViews(); }; $("vNew").onclick = () => { view = "new"; buildViews(); }; $("vBoth").onclick = () => { view = "both"; buildViews(); };
$("play").onclick = play; $("slow").onclick = () => { slow = !slow; vids.forEach(o => o.v && (o.v.playbackRate = slow ? 0.25 : 1)); $("slow").classList.toggle("on", slow); draw(); };
$("back").onclick = () => step(-1); $("fwd").onclick = () => step(1); $("gap").onclick = nextGap;

let typed = false, timer = 0;
function saveComment() { clearTimeout(timer); if (typed) { typed = false; save(undefined, true); } }
$("comment").addEventListener("input", () => { typed = true; $("saved").textContent = "Typing\u2026"; clearTimeout(timer); timer = setTimeout(saveComment, 700); });
$("comment").addEventListener("blur", saveComment);
async function save(verdict, quiet) {
  const p = POINTS[cur], old = reviews[p.point] || {};
  const entry = {point: p.point, verdict: verdict || old.verdict || "", comment: $("comment").value};
  if (server) { try { await fetch("review", {method: "POST", headers: {"Content-Type": "application/json"}, body: JSON.stringify(entry)}); entry.at = new Date().toLocaleString(); }
    catch (e) { server = false; } }
  reviews[p.point] = {verdict: entry.verdict, comment: entry.comment, at: entry.at};
  localStorage.setItem("ballReview-" + DATA.head.round, JSON.stringify(reviews));
  if (quiet) { $("saved").textContent = `Saved (${entry.at || "this browser"})`; listHtml(); return; }
  show(cur);
}
document.querySelectorAll("#verdict [data-v]").forEach(b => b.onclick = () => save(b.dataset.v));

document.addEventListener("keydown", e => {
  if (e.target.tagName === "TEXTAREA") { if (e.key === "Escape") e.target.blur(); return; }
  const k = e.key.toLowerCase(), act = {" ": play, s: () => $("slow").click(), arrowleft: () => step(-1), arrowright: () => step(1), g: nextGap, h: () => { hideMarks = !hideMarks; draw(); }, z: () => zoomKey(1.5), x: () => zoomKey(1 / 1.5),
    n: () => show(cur + 1), p: () => show(cur - 1), "1": () => $("vOld").click(), "2": () => $("vNew").click(), "3": () => $("vBoth").click(),
    q: () => save("good"), w: () => save("wrong object"), e: () => save("still lost"), r: () => save("no ball to see")}[k];
  if (act) { e.preventDefault(); act(); }
});
window.addEventListener("resize", draw);

(async () => {
  reviews = JSON.parse(localStorage.getItem("ballReview-" + DATA.head.round) || "{}");
  if (server) { try { reviews = Object.assign(reviews, await (await fetch("review.json", {cache: "no-store"})).json()); } catch (e) { server = false; } }
  pickPoints(); show(0); requestAnimationFrame(loop);
})();
</script></body></html>
"""

if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("cmd", choices=["clips", "page", "serve"]); ap.add_argument("round")
    ap.add_argument("--video"); ap.add_argument("--pics"); ap.add_argument("--pts"); ap.add_argument("--points"); ap.add_argument("--width", type=int, default=1920)
    ap.add_argument("--min", type=float, default=0.02); ap.add_argument("--port", type=int, default=8794)
    ap.add_argument("--replace", action="store_true"); ap.add_argument("--crf", type=int, default=18); ap.add_argument("--preset", default="fast")
    ap.add_argument("--budget", type=float, default=290); ap.add_argument("--project"); ap.add_argument("--no-browser", action="store_true"); ap.add_argument("--out")
    o = ap.parse_args()
    if o.cmd == "clips":
        cut_clips(o.round, o.video, o.pics, o.pts, pick_points(o.round, o.points, o.min), o.width, o.budget, o.replace, o.crf, o.preset)
    elif o.cmd == "page":
        make_page(o.round, [int(x) for x in o.points.split(",")] if o.points else None, o.min, o.project, o.out)
    else:
        serve(o.round, o.port, not o.no_browser)
