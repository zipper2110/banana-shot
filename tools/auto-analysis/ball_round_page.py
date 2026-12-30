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
  python ball_round_page.py clips <round> --pts pts.npy (--pics <dir> | --video V) [--points 7,10,43] [--width 960]
  python ball_round_page.py page <round> [--points 7,10,43] [--min 0.02]
  python ball_round_page.py serve <round> [--port 8794]
clips makes the clips of the points (0.4 s before the serve hit to 0.4 s after the end) from the pictures that are on
the disk already (--pics: <dir>/<point>/<frame index>.jpg), or it decodes only these pieces of the video (--video).
Run it with the heavy lock. With no --points, the changed points (by --min of coverage, or a changed path) get a clip.
Picture k of a clip shows at k/60 s of the clip, and its video time is times[k] (pts.npy), also for a video with a
changing picture rate.
"""
import argparse, datetime, http.server, json, os, re, shutil, subprocess, sys
import numpy as np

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


def pick_points(rd, given, least):
    f = files(rd)
    if given:
        return [int(x) for x in given.split(",")]
    return [r[0] for r in changed(load(f["before"]), load(f["after"]), least)]


# ---- Clips ---------------------------------------------------------------------------------------------------------

def cut_clips(rd, video, pics, pts_file, points, width):
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    import platform_cfg
    pts = np.load(pts_file)
    rows = {r["point"]: r for r in load(files(rd)["before"])}
    out = os.path.join(rd, "clips")
    os.makedirs(out, exist_ok=True)
    for n in points:
        free = shutil.disk_usage(out).free / 1e9
        if free < MIN_FREE_GB + 1:
            sys.exit(f"stop: only {free:.1f} GB free on the disk of {out}")
        r = rows[n]
        i0, i1 = np.searchsorted(pts, r["start"] - PAD_S), np.searchsorted(pts, r["end"] + PAD_S)
        mp4, info = os.path.join(out, f"p{n}.mp4"), os.path.join(out, f"p{n}.json")
        if os.path.exists(mp4) and os.path.exists(info):
            print(f"point {n}: done before", flush=True)
            continue
        if pics:
            folder = os.path.join(pics, str(n))
            have = sorted(int(f[:-4]) for f in os.listdir(folder) if f.endswith(".jpg"))
            i0, i1 = have[0], have[-1] + 1
            if len(have) != i1 - i0:
                sys.exit(f"point {n}: {i1 - i0 - len(have)} pictures are missing in {folder}")
            src = ["-framerate", "60", "-start_number", str(i0), "-i", os.path.join(folder, "%06d.jpg")]
        else:
            # -ss half a picture before the first picture: ffmpeg gives the first picture at or after it
            src = ["-hwaccel", "cuda", "-ss", "%.4f" % (pts[i0] - .008), "-i", video]
        # Each picture once, at k/60 s. A key picture each 10 pictures, so that a step back in the page is fast.
        subprocess.run([platform_cfg.tool("ffmpeg"), "-v", "error", "-y", *src, "-frames:v", str(i1 - i0), "-an",
                        "-vf", f"setpts=N/60/TB,scale={width}:-2", "-r", "60", "-fps_mode", "cfr",
                        "-c:v", "libx264", "-preset", "veryfast", "-crf", "24", "-g", "10", "-pix_fmt", "yuv420p",
                        "-movflags", "+faststart", mp4], check=True)
        # The json last: a clip with its json is complete, so that a stopped run can continue
        json.dump({"point": n, "fps": 60, "times": [round(float(t), 4) for t in pts[i0:i1]]}, open(info, "w"))
        print(f"point {n}: {i1 - i0} pictures, {os.path.getsize(mp4) / 1e6:.1f} MB", flush=True)


# ---- Page ----------------------------------------------------------------------------------------------------------

def overlay_part(o, a, z):
    """The overlay data of a..z: predicted places (the curves of the flights), hits and bounces."""
    pred = [[round(c[0], 3), round(c[1], 1), round(c[2], 1)] for f in o.get("flights", []) if f["t1"] >= a and f["t0"] <= z
            for c in f.get("curve", []) if a <= c[0] <= z]
    ev = [{"t": round(e["t"], 3), "kind": e["kind"], "x": e["px"][0], "y": e["px"][1]} for e in o.get("events", [])
          if a <= e["t"] <= z and e["kind"] in ("hit", "bounce") and e.get("px")]
    return {"pred": sorted(pred), "events": ev}


def point_data(n, b, a, ob, oa, repairs, rd):
    times = (load(os.path.join(rd, "clips", f"p{n}.json")) or {}).get("times")
    lo, hi = (times[0], times[-1]) if times else (b["start"] - PAD_S, b["end"] + PAD_S)
    # S5: the seen ball is "seen" of the coverage rows; in a round a seen place can have no flight
    side = lambda r, o: dict(overlay_part(o, lo, hi), seen=[s for s in r["seen"] if lo <= s[0] <= hi], flight=r["flight"], longest=r["longest"],
                             gaps=[[g["t0"], g["t1"]] for g in r["gaps"]], tracked=[s[0] for s in r["seen"]])
    fps = (load(os.path.join(rd, "clips", f"p{n}.json")) or {}).get("fps", 60)
    return {"point": n, "start": b["start"], "end": b["end"], "clip": f"clips/p{n}.mp4" if times else None, "times": times, "fps": fps,
            "repair": repairs.get(str(n), ""), "old": side(b, ob), "new": side(a, oa)}


def make_page(rd, points, least):
    f = files(rd)
    before, after = load(f["before"]), load(f["after"])
    ob, oa = load(f["overlayBefore"]), load(f["overlayAfter"])
    repairs = load(os.path.join(rd, "repairs.json"), {})
    order = [r[0] for r in changed(before, after, least)]
    if points:
        order = [p for p in order if p in points] + [p for p in points if p not in order]
    bb, aa = {r["point"]: r for r in before}, {r["point"]: r for r in after}
    data = [point_data(n, bb[n], aa[n], ob, oa, repairs, rd) for n in order]
    same = f["after"] == f["before"] and f["overlayAfter"] == f["overlayBefore"]
    head = {"round": os.path.basename(os.path.normpath(rd)), "same": same, "points": len(before),
            "meanBefore": float(np.mean([r["flight"] for r in before])), "meanAfter": float(np.mean([r["flight"] for r in after]))}
    html = PAGE.replace("/*DATA*/null", json.dumps({"head": head, "points": data}, separators=(",", ":")))
    open(os.path.join(rd, "index.html"), "w", encoding="utf-8").write(html)
    print(f"{os.path.join(rd, 'index.html')}: {len(data)} points")


# ---- Server: the page and review.json ------------------------------------------------------------------------------

def serve(rd, port):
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

    print(f"http://localhost:{port}/  (review: {path})", flush=True)
    http.server.ThreadingHTTPServer(("127.0.0.1", port), H).serve_forever()


PAGE = r"""<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><title>Ball round review</title>
<style>
:root{--bg:#15171a;--panel:#1e2125;--line:#30343a;--fg:#e8eaed;--fg2:#a6abb3;--lime:#cde84a;--old:#ff9d4a;--new:#4ad8ff;--seen:#ffffff;--bad:#ff6b6b;--good:#6bdc8b}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--fg);font:14px system-ui,sans-serif;display:flex;height:100vh}
#list{width:300px;overflow:auto;border-right:1px solid var(--line);flex:none}
#list .head{padding:12px;color:var(--fg2);font-size:12.5px;border-bottom:1px solid var(--line)}
.item{padding:9px 12px;border-bottom:1px solid var(--line);cursor:pointer}.item:hover{background:var(--panel)}
.item.sel{background:#2a2f1a;border-left:3px solid var(--lime)}.item .n{font-weight:600}.item .d{color:var(--fg2);font-size:12.5px;margin-top:2px}
.worse{color:var(--bad)}.better{color:var(--good)}.tag{float:right;font-size:11.5px;padding:1px 6px;border-radius:8px;background:var(--line)}
#main{flex:1;display:flex;flex-direction:column;min-width:0;padding:12px;gap:10px;overflow:auto}
#title{font-size:17px;font-weight:600}#sub{color:var(--fg2)}
#views{display:flex;gap:10px;align-items:flex-start}.view{position:relative;flex:1;min-width:0}
.view video{width:100%;display:block;background:#000}.view canvas{position:absolute;left:0;top:0;width:100%;height:100%;pointer-events:none}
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
.note{color:var(--fg2);font-size:12.5px}
</style></head><body>
<div id="list"></div>
<div id="main">
 <div><div id="title"></div><div id="sub"></div></div>
 <div id="ctl">
  <button id="vOld">Old<kbd>1</kbd></button><button id="vNew">New<kbd>2</kbd></button><button id="vBoth">Side by side<kbd>3</kbd></button>
  <button id="play">Play<kbd>Space</kbd></button><button id="slow">Slow<kbd>S</kbd></button>
  <button id="back">&#9664; Picture<kbd>&larr;</kbd></button><button id="fwd">Picture &#9654;<kbd>&rarr;</kbd></button>
  <button id="gap">Next gap<kbd>G</kbd></button><span id="clock"></span>
 </div>
 <div id="views"></div>
 <div id="bars"><canvas id="bar" height="58"></canvas></div>
 <div id="legend"><span>&#9679; seen ball</span><span>&#9675; predicted place (never counts)</span><span style="color:#ffd84a">&#9650; hit</span><span style="color:#7dff7d">&#10006; bounce</span><span>Bar: top row old, bottom row new; light = ball seen, dark = gap; the lime line is the playhead</span></div>
 <div id="verdict">
  <button data-v="good">Good<kbd>Q</kbd></button><button data-v="wrong object">Wrong object<kbd>W</kbd></button><button data-v="still lost">Still lost<kbd>E</kbd></button><button data-v="no ball to see">No ball to see<kbd>R</kbd></button>
  <textarea id="comment" placeholder="Comment (optional)"></textarea><button id="save">Save</button><span id="saved"></span>
 </div>
 <div class="note">Keys: N / P next or previous point. The answers go to review.json in the round folder (with the server of the tool), else to this browser only.</div>
</div>
<script>
const DATA = /*DATA*/null;
const W = 1920, H = 1080;
let cur = 0, view = "both", slow = false, reviews = {}, server = location.protocol.startsWith("http");
const $ = id => document.getElementById(id);
const fmt = t => Math.floor(t / 60) + ":" + (t % 60).toFixed(2).padStart(5, "0");
const pct = v => (100 * v).toFixed(0) + " %";

function listHtml() {
  const h = DATA.head;
  let s = `<div class="head">Round ${h.round}: ${DATA.points.length} changed points of ${h.points}. Mean coverage ${pct(h.meanBefore)} &rarr; ${pct(h.meanAfter)}.` +
    (h.same ? "<br><b>Test: the old path is also the new path.</b>" : "") + `</div>`;
  DATA.points.forEach((p, i) => {
    const d = p.new.flight - p.old.flight, r = reviews[p.point];
    s += `<div class="item${i === cur ? " sel" : ""}" data-i="${i}"><span class="tag">${r ? r.verdict : "open"}</span>` +
      `<div class="n">Point ${p.point} <span class="${d < 0 ? "worse" : d > 0 ? "better" : ""}">${d >= 0 ? "+" : ""}${(100 * d).toFixed(0)} %</span></div>` +
      `<div class="d">${fmt(p.start)} &middot; ${pct(p.old.flight)} &rarr; ${pct(p.new.flight)}${p.repair ? " &middot; " + p.repair : ""}</div></div>`;
  });
  $("list").innerHTML = s;
  document.querySelectorAll(".item").forEach(e => e.onclick = () => show(+e.dataset.i));
}

let vids = [];
function show(i) {
  cur = Math.max(0, Math.min(DATA.points.length - 1, i));
  const p = DATA.points[cur];
  $("title").textContent = `Point ${p.point} at ${fmt(p.start)} (${(p.end - p.start).toFixed(1)} s)`;
  $("sub").textContent = `Coverage ${pct(p.old.flight)} \u2192 ${pct(p.new.flight)} \u00b7 longest gap ${p.old.longest} \u2192 ${p.new.longest} s` +
    (p.repair ? ` \u00b7 repaired by: ${p.repair}` : "");
  const r = reviews[p.point] || {};
  $("comment").value = r.comment || "";
  $("saved").textContent = r.verdict ? `Saved: ${r.verdict} (${r.at || "this browser"})` : "";
  document.querySelectorAll("#verdict [data-v]").forEach(b => b.classList.toggle("on", b.dataset.v === r.verdict));
  buildViews();
  listHtml();
}

let shownPoint = -1;
function buildViews() {
  const p = DATA.points[cur];
  // A new view of the same point keeps the picture
  const keep = shownPoint === cur && main() ? main().currentTime : 0; shownPoint = cur; pause();
  const sides = view === "both" ? ["old", "new"] : [view];
  $("views").innerHTML = sides.map(s => `<div class="view"><span class="lab" style="color:var(--${s})">${s === "old" ? "Old" : "New"}</span>` +
    (p.clip ? `<video muted playsinline preload="auto"></video>` : `<div style="padding:40px;color:var(--fg2)">No clip for this point</div>`) +
    `<canvas></canvas></div>`).join("");
  vids = [...document.querySelectorAll(".view")].map((e, k) => ({side: sides[k], v: e.querySelector("video"), c: e.querySelector("canvas")}));
  vids.forEach(o => { if (o.v) { o.v.addEventListener("loadeddata", draw); o.v.addEventListener("seeked", draw); } });
  // The clip as a blob: the small server has no byte ranges, and a video without them cannot seek
  if (p.clip) clipUrl(p.clip).then(u => { const t = keep;
    vids.forEach(o => { if (o.v && DATA.points[cur] === p) { o.v.src = u; o.v.playbackRate = slow ? 0.25 : 1; o.v.currentTime = t; } }); });
  ["vOld", "vNew", "vBoth"].forEach(id => $(id).classList.toggle("on", id === {old: "vOld", new: "vNew", both: "vBoth"}[view]));
  $("slow").classList.toggle("on", slow);
}

const blobs = {};
function clipUrl(path) { return blobs[path] || (blobs[path] = fetch(path).then(r => r.blob()).then(b => URL.createObjectURL(b))); }
const main = () => vids[0] && vids[0].v;
// The time of the video for the playhead: the clip starts at the first picture of times
function pictureAt(s) { const p = DATA.points[cur]; return Math.max(0, Math.min(p.times.length - 1, Math.floor(s * p.fps + 1e-3))); }
function now() { const p = DATA.points[cur], v = main(); return p.times && v ? p.times[pictureAt(v.currentTime)] : p.start; }
function frameIndex(t) { const ts = DATA.points[cur].times || []; let lo = 0, hi = ts.length - 1;
  while (lo < hi) { const m = (lo + hi + 1) >> 1; if (ts[m] <= t + 1e-4) lo = m; else hi = m - 1; } return lo; }
function seekTo(t) { const p = DATA.points[cur]; if (!p.times) return;
  const k = frameIndex(t), x = (k + 0.5) / p.fps; vids.forEach(o => o.v && (o.v.currentTime = x)); }
function step(d) { const p = DATA.points[cur]; if (!p.times) return; pause(); const k = frameIndex(now()) + d;
  seekTo(p.times[Math.max(0, Math.min(p.times.length - 1, k))]); }
function pause() { vids.forEach(o => o.v && o.v.pause()); $("play").classList.remove("on"); }
function play() { const v = main(); if (!v) return; if (v.paused) { vids.forEach(o => o.v && o.v.play()); $("play").classList.add("on"); } else pause(); }
function nextGap() { const p = DATA.points[cur], t = now(); pause();
  const g = [...p.old.gaps, ...p.new.gaps].map(x => x[0]).sort((a, b) => a - b).find(x => x > t + 0.02);
  seekTo(g === undefined ? (p.old.gaps[0] || p.new.gaps[0] || [p.start])[0] : g); }

function drawSide(o, t) {
  const p = DATA.points[cur], d = p[o.side], c = o.c, v = o.v;
  if (!v) return;
  c.width = c.clientWidth * devicePixelRatio; c.height = c.clientHeight * devicePixelRatio;
  const g = c.getContext("2d"), k = c.width / W;
  g.clearRect(0, 0, c.width, c.height);
  const col = o.side === "old" ? "#ff9d4a" : "#4ad8ff";
  // Predicted places of 0.5 s before to 0.15 s after: small rings
  g.strokeStyle = col; g.lineWidth = 1.2 * devicePixelRatio;
  d.pred.forEach(q => { if (q[0] > t - 0.5 && q[0] < t + 0.15) { g.beginPath(); g.arc(q[1] * k, q[2] * k, 3 * devicePixelRatio, 0, 7); g.stroke(); } });
  // Seen places: a trail of 0.5 s, and the place of this picture larger
  d.seen.forEach(q => { if (q[0] > t - 0.5 && q[0] <= t + 0.004) { const a = 1 - (t - q[0]) / 0.5; g.fillStyle = `rgba(255,255,255,${0.25 + 0.6 * a})`;
    g.beginPath(); g.arc(q[1] * k, q[2] * k, 2.5 * devicePixelRatio, 0, 7); g.fill(); } });
  const here = d.seen.find(q => Math.abs(q[0] - t) < 0.009);
  if (here) { g.strokeStyle = "#fff"; g.lineWidth = 2 * devicePixelRatio; g.beginPath(); g.arc(here[1] * k, here[2] * k, 9 * devicePixelRatio, 0, 7); g.stroke(); }
  // Hits and bounces of the last 0.6 s
  d.events.forEach(e => { if (e.t > t - 0.6 && e.t <= t + 0.004) { const x = e.x * k, y = e.y * k, r = 8 * devicePixelRatio; g.lineWidth = 2.5 * devicePixelRatio;
    if (e.kind === "hit") { g.strokeStyle = "#ffd84a"; g.beginPath(); g.moveTo(x, y - r); g.lineTo(x + r, y + r * .8); g.lineTo(x - r, y + r * .8); g.closePath(); g.stroke(); }
    else { g.strokeStyle = "#7dff7d"; g.beginPath(); g.moveTo(x - r, y - r); g.lineTo(x + r, y + r); g.moveTo(x + r, y - r); g.lineTo(x - r, y + r); g.stroke(); } } });
}

function drawBar(t) {
  const p = DATA.points[cur], c = $("bar"), ts = p.times;
  c.width = c.clientWidth * devicePixelRatio; c.height = 58 * devicePixelRatio;
  const g = c.getContext("2d"), a = ts ? ts[0] : p.start - 0.4, z = ts ? ts[ts.length - 1] : p.end + 0.4, X = s => (s - a) / (z - a) * c.width;
  const rowH = 18 * devicePixelRatio, top = [8 * devicePixelRatio, 32 * devicePixelRatio];
  ["old", "new"].forEach((s, r) => {
    const d = p[s], y = top[r], col = s === "old" ? "#ff9d4a" : "#4ad8ff";
    g.fillStyle = "#30343a"; g.fillRect(X(p.start), y, X(p.end) - X(p.start), rowH);
    g.fillStyle = col; const w = Math.max(1, c.width / ((z - a) * 60));
    d.tracked.forEach(q => g.fillRect(X(q), y, w, rowH));
    g.fillStyle = "#e8eaed"; g.font = `${11 * devicePixelRatio}px system-ui`; g.fillText(s === "old" ? "old" : "new", 4, y + rowH - 5 * devicePixelRatio);
  });
  g.fillStyle = "#cde84a"; g.fillRect(X(t) - devicePixelRatio, 0, 2 * devicePixelRatio, c.height);
}

function draw() { const t = now(); vids.forEach(o => drawSide(o, t)); drawBar(t);
  const ts = DATA.points[cur].times; $("clock").textContent = `${fmt(t)} \u00b7 picture ${ts ? frameIndex(t) + 1 : 0} of ${ts ? ts.length : 0}` + (slow ? " \u00b7 0.25\u00d7" : ""); }
function loop() { const v = main(); if (v && !v.paused) { if (vids[1] && vids[1].v && Math.abs(vids[1].v.currentTime - v.currentTime) > 0.04) vids[1].v.currentTime = v.currentTime; draw(); }
  requestAnimationFrame(loop); }

$("bar").onclick = e => { const p = DATA.points[cur], ts = p.times; if (!ts) return; pause();
  const r = e.target.getBoundingClientRect(); seekTo(ts[0] + (e.clientX - r.left) / r.width * (ts[ts.length - 1] - ts[0])); };
$("vOld").onclick = () => { view = "old"; buildViews(); }; $("vNew").onclick = () => { view = "new"; buildViews(); }; $("vBoth").onclick = () => { view = "both"; buildViews(); };
$("play").onclick = play; $("slow").onclick = () => { slow = !slow; vids.forEach(o => o.v && (o.v.playbackRate = slow ? 0.25 : 1)); $("slow").classList.toggle("on", slow); draw(); };
$("back").onclick = () => step(-1); $("fwd").onclick = () => step(1); $("gap").onclick = nextGap;

async function save(verdict) {
  const p = DATA.points[cur], old = reviews[p.point] || {};
  const entry = {point: p.point, verdict: verdict || old.verdict || "", comment: $("comment").value};
  if (!entry.verdict) { $("saved").textContent = "Select a verdict first."; return; }
  if (server) { try { await fetch("review", {method: "POST", headers: {"Content-Type": "application/json"}, body: JSON.stringify(entry)}); entry.at = new Date().toLocaleString(); }
    catch (e) { server = false; } }
  reviews[p.point] = {verdict: entry.verdict, comment: entry.comment, at: entry.at};
  localStorage.setItem("ballReview-" + DATA.head.round, JSON.stringify(reviews));
  show(cur);
}
document.querySelectorAll("#verdict [data-v]").forEach(b => b.onclick = () => save(b.dataset.v));
$("save").onclick = () => save();

document.addEventListener("keydown", e => {
  if (e.target.tagName === "TEXTAREA") { if (e.key === "Escape") e.target.blur(); return; }
  const k = e.key.toLowerCase(), act = {" ": play, s: () => $("slow").click(), arrowleft: () => step(-1), arrowright: () => step(1), g: nextGap,
    n: () => show(cur + 1), p: () => show(cur - 1), "1": () => $("vOld").click(), "2": () => $("vNew").click(), "3": () => $("vBoth").click(),
    q: () => save("good"), w: () => save("wrong object"), e: () => save("still lost"), r: () => save("no ball to see")}[k];
  if (act) { e.preventDefault(); act(); }
});
window.addEventListener("resize", draw);

(async () => {
  reviews = JSON.parse(localStorage.getItem("ballReview-" + DATA.head.round) || "{}");
  if (server) { try { reviews = Object.assign(reviews, await (await fetch("review.json", {cache: "no-store"})).json()); } catch (e) { server = false; } }
  show(0); requestAnimationFrame(loop);
})();
</script></body></html>
"""

if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("cmd", choices=["clips", "page", "serve"]); ap.add_argument("round")
    ap.add_argument("--video"); ap.add_argument("--pics"); ap.add_argument("--pts"); ap.add_argument("--points"); ap.add_argument("--width", type=int, default=960)
    ap.add_argument("--min", type=float, default=0.02); ap.add_argument("--port", type=int, default=8794)
    o = ap.parse_args()
    if o.cmd == "clips":
        cut_clips(o.round, o.video, o.pics, o.pts, pick_points(o.round, o.points, o.min), o.width)
    elif o.cmd == "page":
        make_page(o.round, [int(x) for x in o.points.split(",")] if o.points else None, o.min)
    else:
        serve(o.round, o.port)
