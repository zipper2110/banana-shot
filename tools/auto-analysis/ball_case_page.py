"""The page of the ball case library (test layer 1a, the raw ball detection). The user looks at the hard balls one
after the other and sees, for each judged picture, what makes it hard (tags), if each model sees the ball, and why not.

The case folder (D:/bananashot-lab/cases/ball/, format of the cases: its FORMAT.md) has one folder for each case:
  <case>/case.json    id, title (one line), description, found, match, point, play (the cases of one play have the same
                      value), training ({"<model>": true/false/null}: the model learned this match), conditions
                      ({"light": "sun", ...}), pictures: [{"frame", "t": video s, "file" (1920 x 1080), "role": "judged" |
                      "context", "truth": {"x", "y"} or null (no ball), "seen": "yes" | "partly" | "no" (a person),
                      "tags": [...], "lookalikes": [{"what", "x", "y"}], "otherBalls": [{"x", "y", "what"}] (a real
                      ball that is not the ball in play: a find on it is not wrong), "note", "view": a smaller copy
                      (JPEG) to show}].
                      The picture before and after a judged picture is the picture of the case with the frame one step
                      before and after (or "before", "after"). The page shows "view" and zooms on "file" (full size).
  <case>/results/<model>.json   model, name ("today's model", "new model"), summary (one sentence on the sequence),
                      trained (true: the model learned the matches of the cases), pictures: [{"frame" or "t",
                                  "find": {"x", "y", "value"} or null, "seen": true | false (optional), "limit",
                                  "valueAtBall", "falseFinds": [{"x", "y", "value"}] (finds that are not the ball),
                                  "reason": {"text", "proof", "sure" (0..1), "pictures": [{"file", "caption"}]} or null}]
  conditions.json     (optional) the table of conditions: [{"condition", "value", "videos": [match names]}]; no video
                      for a row with an empty list. With no file, the page makes the table from the cases.
A picture with a true place is seen when the result says so, or else when the find is within NEAR_PX of the true
place. A picture with no ball is right when the model has no find there; a find there is a false find.
The server writes <root>/review.json: {"cases": {"<case>": {"comment", "descriptionWrong", "tags": {"<t>": {"add": [],
"remove": []}}, "at"}}, "own": [{"match", "time", "text", "at"}]}. The tags of the user do not change the case.

Usage:
  python ball_case_page.py serve <root> [--port 8797] [--no-browser]
  python ball_case_page.py single <root> --out <file.html> [--cases a,b] [--width 960] [--side 400]
single makes one HTML file with the data and the pictures in it, for sending to a phone (read only: no comments).
The server answers only on this computer (127.0.0.1) and only for the page, the case data and the case pictures.
"""
import argparse, base64, datetime, hashlib, http.server, json, os, re, socket, subprocess, sys, tempfile, threading, time, urllib.parse, webbrowser

NEAR_PX = 8.0          # a find within this distance (px of a 1920 x 1080 picture) of the true place sees the ball
SAME_T = 0.005         # s: a result belongs to the judged picture of the same time
OTHER_PX = 12.0        # a find within this distance (px of 1920 x 1080) of another ball of the picture finds that ball


NO_PNG = False         # act as if no 4K PNG file is there (serve/single --no-png): the 4K picture comes from the piece
FULL_CACHE = os.path.join(tempfile.gettempdir(), "bananashot-case4k")   # 4K JPEG pictures decoded from the pieces
FULL_CACHE_BYTES = 200 * 1000 * 1000
FULL_QUALITY = 95
SERVE_THREADS = 4       # decode threads of the served page: only when the user opens a case with no PNG


def png_of(root, folder, p):
    """The 4K PNG file of the picture p, or None (no file, or NO_PNG)."""
    f = os.path.join(root, folder, p["file"]) if p.get("file") else None
    return f if f and not NO_PNG and os.path.isfile(f) else None


def has_piece(root, case):
    return bool(case.get("piece")) and case.get("pieceFirst") is not None and os.path.isfile(os.path.join(root, case["piece"]))


def piece_iter(root, case, frames, threads=1):
    """Yields (frame, 4K BGR picture) for the frames from the piece of the case (FORMAT.md version 3): the picture number in
    the piece is frame - pieceFirst; the turn is the turn of the PNG files ("pieceNoautorotate"). One ffmpeg pass (the served page uses 4 threads
    for a short time, so that the zoom comes in about 2 s),
    one picture in memory at a time. Nothing when the case has no piece."""
    import numpy as np
    if not has_piece(root, case):
        return
    first = int(case["pieceFirst"])
    idx = sorted({int(f) - first for f in frames if f is not None and int(f) - first >= 0})
    if not idx:
        return
    w, h = case.get("size") or (3840, 2160)
    cmd = ["ffmpeg", "-v", "error", "-nostdin", "-threads", str(threads)] + (["-noautorotate"] if case.get("pieceNoautorotate") else []) + \
          ["-i", os.path.join(root, case["piece"]), "-vf", "select=" + "+".join("eq(n\\,%d)" % i for i in idx),
           "-fps_mode", "passthrough", "-frames:v", str(len(idx)), "-f", "rawvideo", "-pix_fmt", "bgr24", "-"]
    pr = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
    try:
        for i in idx:
            b = pr.stdout.read(w * h * 3)
            if len(b) < w * h * 3:
                break
            yield i + first, np.frombuffer(b, np.uint8).reshape(h, w, 3)
    finally:
        pr.stdout.close(); pr.kill(); pr.wait()


class FullPictures:
    """The 4K pictures of the served page when the PNG file is not there: decoded from the piece, all pictures of a case in one
    pass in the background, kept as JPEG (quality 95) in FULL_CACHE, at most FULL_CACHE_BYTES (the oldest go first)."""

    def __init__(self, root):
        self.root, self.lock, self.busy = root, threading.Lock(), {}

    def case(self, folder):
        return load(os.path.join(self.root, folder, "case.json"), None)

    def path(self, folder, case, frame):
        st = os.stat(os.path.join(self.root, case["piece"]))
        tag = hashlib.sha1(("%s|%s|%s|%s" % (st.st_size, st.st_mtime, case.get("pieceFirst"), case.get("pieceNoautorotate"))).encode()).hexdigest()[:8]
        return os.path.join(FULL_CACHE, "%s_%s_%s.jpg" % (folder, frame, tag))

    def start(self, folder):
        """Starts the decode of the case in the background (once); returns the event that is set when it ends, or None."""
        case = self.case(folder)
        if not case or not has_piece(self.root, case):
            return None
        want = [p["frame"] for p in case.get("pictures", []) if p.get("role", "judged") == "judged" and p.get("frame") is not None
                and not png_of(self.root, folder, p) and not os.path.isfile(self.path(folder, case, p["frame"]))]
        with self.lock:
            if folder in self.busy:
                return self.busy[folder]
            ev = threading.Event()
            if not want:
                ev.set(); return ev
            self.busy[folder] = ev

        def run():
            import cv2
            try:
                os.makedirs(FULL_CACHE, exist_ok=True)
                for f, im in piece_iter(self.root, case, want, SERVE_THREADS):
                    out = self.path(folder, case, f)
                    cv2.imwrite(out + ".tmp.jpg", im, [cv2.IMWRITE_JPEG_QUALITY, FULL_QUALITY])
                    os.replace(out + ".tmp.jpg", out)
                self.prune()
            finally:
                with self.lock:
                    self.busy.pop(folder, None)
                ev.set()
        threading.Thread(target=run, daemon=True).start()
        return ev

    def get(self, folder, name):
        """The JPEG bytes of the 4K picture with the file name [name] of the case, or None."""
        case = self.case(folder)
        p = next((q for q in (case or {}).get("pictures", []) if q.get("file") == name), None)
        if p is None or not has_piece(self.root, case):
            return None
        out = self.path(folder, case, p["frame"])
        if not os.path.isfile(out):
            ev, t0 = self.start(folder), time.time()
            while ev and not ev.is_set() and not os.path.isfile(out) and time.time() - t0 < 120:
                ev.wait(0.05)                    # the pictures come one after the other: give this one when it is there
            if not os.path.isfile(out):          # a picture of the case that is not judged: decode it alone
                for f, im in piece_iter(self.root, case, [p["frame"]], SERVE_THREADS):
                    import cv2
                    os.makedirs(FULL_CACHE, exist_ok=True)
                    cv2.imwrite(out + ".tmp.jpg", im, [cv2.IMWRITE_JPEG_QUALITY, FULL_QUALITY]); os.replace(out + ".tmp.jpg", out)
        if not os.path.isfile(out):
            return None
        os.utime(out)
        return open(out, "rb").read()

    def prune(self):
        with self.lock:
            fs = sorted((os.stat(f).st_mtime, os.path.getsize(f), f) for f in
                        (os.path.join(FULL_CACHE, n) for n in os.listdir(FULL_CACHE) if n.endswith(".jpg") and ".tmp" not in n))
            total = sum(x[1] for x in fs)
            for _, size, f in fs:
                if total <= FULL_CACHE_BYTES:
                    break
                try:
                    os.remove(f); total -= size
                except OSError:
                    pass


def load(p, default=None):
    if not os.path.exists(p):
        return default
    with open(p, encoding="utf-8") as f:
        return json.load(f)


def on_other(pic, q):
    """True if the find q is on another ball of the picture ("otherBalls": a lying ball, a ball in a hand)."""
    return bool(q) and any(((q["x"] - o["x"]) ** 2 + (q["y"] - o["y"]) ** 2) ** 0.5 <= OTHER_PX
                           for o in pic.get("otherBalls") or [])


def same_place(q, finds):
    """True if the find q is one of finds (same place within 0.5 px)."""
    return bool(q) and any(abs(q["x"] - o["x"]) < 0.5 and abs(q["y"] - o["y"]) < 0.5 for o in finds or [])


def hidden(pic):
    """True if the ball is in play but hidden (truth null, and the truth source or a "hidden" field says so)."""
    return pic.get("truth") is None and (pic.get("hidden") is True or "hidden" in str(pic.get("truthSource") or "").lower())


def judge(pic, r):
    """"seen", "missed", "quiet" (no ball and no find), "other" (no ball, a find on another ball: not wrong), "false"
    (no ball, a find) or None (no result). The "seen" of the result (with the tolerance of the truth) wins over NEAR_PX."""
    if r is None:
        return None
    f, tr = r.get("find"), pic.get("truth")
    if hidden(pic):
        return "hidden"
    if tr is None:
        return ("other" if on_other(pic, f) or same_place(f, r.get("otherFinds")) else "false") if f else "quiet"
    if r.get("seen") is not None:
        return "seen" if r["seen"] else "missed"
    if f and ((f["x"] - tr["x"]) ** 2 + (f["y"] - tr["y"]) ** 2) ** 0.5 <= NEAR_PX:
        return "seen"
    return "missed"


CLICK = ""      # the folder of the blind click page (serve --click; ball_click.py), served at /click
NOTICE = ""     # one line at the top of the served page (serve --notice); the single file has none


def used(pictures):
    """The truth that a result depends on: the same code as used() in ball_cases.py. A result with another
    "caseState" is old."""
    keys = ("frame", "truth", "otherBalls", "role", "placeChecked")
    return hashlib.sha1(json.dumps([{k: p.get(k) for k in keys} for p in pictures], sort_keys=True).encode()).hexdigest()[:12]


def row_of(rows, p):
    return next((x for x in rows or [] if (x["frame"] == p["frame"] if x.get("frame") is not None and p.get("frame")
                 is not None else abs(x["t"] - p["t"]) < SAME_T)), None)


def read_root(root):
    """All cases with their results joined to the pictures: each picture gets "res": {model: {find, state, reason}};
    each case gets "models": {model: {"summary", "seen", "of", "false"}}. Also the list of models."""
    cases, models = [], {}
    for d in sorted(os.listdir(root)):
        f = os.path.join(root, d, "case.json")
        if not os.path.isfile(f):
            continue
        c = load(f)
        c["folder"] = d
        c.setdefault("id", d)
        every = c.get("pictures", [])
        state = used(every)
        pics = c["pictures"] = [p for p in every if p.get("role", "judged") == "judged"]
        by_frame = {p["frame"]: p for p in every if p.get("frame") is not None}
        step = int(c.get("step") or 1)
        for p in pics:
            p["res"] = {}
            p.setdefault("tags", [])
            p.setdefault("lookalikes", [])
            p["hidden"] = hidden(p)
            p["full"] = bool(png_of(root, d, p)) or has_piece(root, c)    # a 4K picture for the zoom is there
            for k, dk in (("before", -step), ("after", step)):
                q = by_frame.get(p["frame"] + dk) if p.get("frame") is not None else None
                if not p.get(k) and q is not None:
                    p[k] = q.get("view") or q["file"]
        c["models"] = {}
        rd = os.path.join(root, d, "results")
        for name in sorted(os.listdir(rd)) if os.path.isdir(rd) else []:
            if not name.endswith(".json"):
                continue
            res = load(os.path.join(rd, name))
            m = res.get("model") or name[:-5]
            models.setdefault(m, res.get("name") or m)
            if res.get("trained"):
                c.setdefault("training", {})[m] = True
            rows = res.get("pictures", [])
            n = k = bad = 0
            frames = {q["frame"] for q in every if q.get("frame") is not None}
            rf = {x["frame"] for x in rows if x.get("frame") is not None}
            if res.get("caseState"):
                old = res["caseState"] != state
            else:       # a result from before "caseState": the frames must agree
                old = bool(rf) and (not {q["frame"] for q in pics if q.get("frame") is not None} <= rf or not rf <= frames)
            fn = fk = echo = 0
            kinds = {}
            for p in pics:
                r = row_of(rows, p)
                s = judge(p, r)
                if r is not None:
                    p["res"][m] = {k2: r.get(k2) for k2 in ("find", "reason", "limit", "valueAtBall", "seenWithin",
                                                            "otherBallsKnown", "distance")}
                    p["res"][m]["echoFinds"] = r.get("echoFinds") or []
                    echo += len(p["res"][m]["echoFinds"])
                    if old:
                        p["res"][m]["old"] = True
                    if "fold" in res:
                        fs = judge(p, row_of(res["fold"], p))
                        p["res"][m]["fold"] = fs
                        if p.get("truth") is not None and fs not in (None, "hidden"):
                            fn += 1; fk += fs == "seen"
                    f0 = r.get("find")        # no ball: the find is also in falseFinds; count it one time
                    ff = [q for q in r.get("falseFinds") or [] if not (f0 and p.get("truth") is None and
                          abs(q["x"] - f0["x"]) < 0.5 and abs(q["y"] - f0["y"]) < 0.5)]
                    known = [q for q in r.get("otherFinds") or [] if not (f0 and p.get("truth") is None and
                             same_place(q, [f0]))]      # the result marks finds on other real balls: not wrong
                    p["res"][m].update(state=s, falseFinds=[q for q in ff if not on_other(p, q) and not same_place(q, known)],
                                       otherFinds=known + [q for q in ff if on_other(p, q) and not same_place(q, known)],
                                       otherFind=s == "missed" and (on_other(p, f0) or same_place(f0, known)))
                if p.get("truth") is not None and s not in (None, "hidden"):
                    n += 1; k += s == "seen"
                bad += (s == "false") + len(p["res"][m]["falseFinds"]) if r is not None and s != "hidden" else 0
                if r is not None and s != "hidden":
                    for q in p["res"][m]["falseFinds"] + ([r["find"]] if s == "false" and r.get("find") else []):
                        kinds[q.get("kind") or "other"] = kinds.get(q.get("kind") or "other", 0) + 1
            c["models"][m] = {"summary": res.get("summary", ""), "seen": k, "of": n, "false": bad, "echo": echo,
                              "kinds": dict(sorted(kinds.items(), key=lambda x: -x[1]))}
            if old:
                c["models"][m]["old"] = True
            if not rows:        # an empty result: the run did not judge this case
                c["models"][m] = {"summary": "", "seen": 0, "of": 0, "false": 0, "notRun": True}
            if "fold" in res:
                c["models"][m]["fold"] = {"seen": fk, "of": fn}
        cases.append(c)
    order = sorted(models, key=lambda m: (m != "today" and models[m] != "today's model", m))     # today's model first
    return cases, [{"model": m, "name": models[m]} for m in order]


AROUND, FEW = "around the ball", 2      # conditions counted from the tags of the pictures; a value with 1-2 cases is "too few"


def conditions(root, cases):
    """The rows of the table of conditions: conditions.json, or else each condition value of the cases."""
    rows = load(os.path.join(root, "conditions.json"))
    if rows is None:
        seen = {}
        for c in cases:
            for k, v in (c.get("conditions") or {}).items():
                seen.setdefault((k, v), set()).add(c.get("match"))
        rows = [{"condition": k, "value": v, "videos": sorted(x for x in m if x)} for (k, v), m in sorted(seen.items())]
    have = {c["folder"] for c in cases}
    for r in rows:
        if r["condition"] == AROUND:
            tag = r["value"].split(" (")[0]
            ids = [c["folder"] for c in cases if any(
                (not p.get("tags") and p.get("truth") is not None and not p.get("hidden")) if tag == "free"
                else tag in (p.get("tags") or []) for p in c["pictures"])]
        elif isinstance(r.get("cases"), list):
            ids = [x for x in r["cases"] if x in have]
        else:
            ids = [c["folder"] for c in cases if (c.get("conditions") or {}).get(r["condition"]) == r["value"]]
        r["ids"], r["cases"] = ids, len(ids)
        r["few"] = 0 < len(ids) <= FEW
    return rows


def frequency(root):
    """How often each tag comes in real play, and how often each model sees the ball then: from freq/tagged.json next to
    the case library (moments drawn by lot; each row: match, tags, today, K1). None if the file is not there."""
    rows = load(os.path.join(os.path.dirname(os.path.abspath(root)), "freq", "tagged.json"))
    if not rows:
        return None
    tags = {}
    for r in rows:
        for t in r.get("tags") or ["no tag"]:
            x = tags.setdefault(t, {"tag": t, "n": 0, "today": 0, "new": 0})
            x["n"] += 1; x["today"] += bool(r.get("today")); x["new"] += bool(r.get("K1"))
    out = sorted(tags.values(), key=lambda x: (x["tag"] == "no tag", -x["n"], x["tag"]))
    out.append({"tag": "all", "n": len(rows), "today": sum(bool(r.get("today")) for r in rows),
                "new": sum(bool(r.get("K1")) for r in rows)})
    return {"moments": len(rows), "matches": sorted({r.get("match") for r in rows if r.get("match")}), "rows": out}


def safe(root, rel):
    """The file of the case folder for the path rel (only pictures), or None."""
    rel = urllib.parse.unquote(rel).lstrip("/")
    if ".." in rel or not re.fullmatch(r"[\w .()-]+/(?:[\w .()-]+/)*[\w .()-]+\.(?:jpg|jpeg|png)", rel, re.I):
        return None
    p = os.path.normpath(os.path.join(root, rel))
    return p if p.startswith(os.path.normpath(root) + os.sep) and os.path.isfile(p) else None


def review_update(r, e, now):
    """The review after the change e of the page (a comment, a tag change or an own case)."""
    r.setdefault("cases", {}); r.setdefault("own", [])
    if e.get("own"):
        o = {k: str(e["own"].get(k, ""))[:500] for k in ("match", "time", "text")}
        o["at"] = now
        r["own"].append(o)
        return r
    c = r["cases"].setdefault(str(e["case"])[:200], {})
    if "comment" in e:
        c["comment"] = str(e.get("comment", ""))[:4000]
        c["descriptionWrong"] = bool(e.get("descriptionWrong"))
    if e.get("tag"):
        t, tag, op = "%.4f" % float(e["t"]), str(e["tag"]).strip()[:60], e.get("op")
        if tag:
            tg = c.setdefault("tags", {}).setdefault(t, {"add": [], "remove": []})
            for k in ("add", "remove"):
                if tag in tg[k]:
                    tg[k].remove(tag)
            if op in ("add", "remove"):
                tg[op].append(tag)
    c["at"] = now
    return r


def serve(root, port, browser=True):
    root = os.path.normpath(root)
    rpath = os.path.join(root, "review.json")
    full = FullPictures(root)

    class H(http.server.BaseHTTPRequestHandler):
        def log_message(self, *a):
            pass

        def send(self, code, body, ctype):
            self.send_response(code); self.send_header("Content-Type", ctype); self.send_header("Cache-Control", "no-store")
            self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)

        def do_GET(self):
            p = self.path.split("?")[0]
            if p in ("/", "/index.html"):
                return self.send(200, PAGE.encode("utf-8"), "text/html; charset=utf-8")
            if p == "/data.json":
                cases, models = read_root(root)
                return self.send(200, json.dumps({"cases": cases, "models": models, "review": load(rpath, {}),
                                                  "conditions": conditions(root, cases), "nearPx": NEAR_PX, "notice": NOTICE,
                                                  "frequency": frequency(root)}).encode(),
                                 "application/json")
            if p.startswith("/prefetch/"):              # the page opened a case: decode its 4K pictures when there is no PNG
                full.start(urllib.parse.unquote(p[len("/prefetch/"):]).strip("/").replace("..", ""))
                return self.send(200, b"ok", "text/plain")
            if p.startswith("/files/"):
                f = safe(root, p[len("/files/"):])
                if f and NO_PNG and f.lower().endswith(".png"):
                    f = None
                if not f and p.lower().endswith(".png"):
                    rel = urllib.parse.unquote(p[len("/files/"):]).strip("/").split("/")
                    b = full.get(rel[0], rel[-1]) if len(rel) == 2 and ".." not in rel[0] else None
                    if b:
                        return self.send(200, b, "image/jpeg")
                if f:
                    return self.send(200, open(f, "rb").read(), "image/png" if f.lower().endswith(".png") else "image/jpeg")
            if CLICK and p.startswith("/click"):
                import ball_click
                if ball_click.get(self, CLICK, p):
                    return
            self.send(404, b"not found", "text/plain")

        def do_POST(self):
            if CLICK and self.path.startswith("/click"):
                import ball_click
                if ball_click.post(self, CLICK, self.path, self.rfile.read(int(self.headers.get("Content-Length", 0)))):
                    return
            if self.path != "/review":
                return self.send(404, b"not found", "text/plain")
            e = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or b"{}")
            r = review_update(load(rpath, {}), e, datetime.datetime.now().isoformat(timespec="seconds"))
            tmp = rpath + ".tmp"
            json.dump(r, open(tmp, "w", encoding="utf-8"), indent=1, ensure_ascii=False)
            os.replace(tmp, rpath)
            self.send(200, json.dumps(r).encode(), "application/json")

    class Server(http.server.ThreadingHTTPServer):
        allow_reuse_address = False           # on Windows the address reuse lets a second server take a used port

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
    print(f"The case page is open at {url}. Your comments go to {rpath}.", flush=True)
    if browser:
        webbrowser.open(url)
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass


ZOOM_S, ZOOM_W = 50, 520     # the zoom shows 2*ZOOM_S px of 1920 around the ball, in a canvas of ZOOM_W px


def zoom_cut(im, cx, cy, s=ZOOM_S, w=ZOOM_W):
    """The part of the picture that the zoom of the page shows (2*s px of 1920 around cx, cy), as w x w px:
    the same place as drawImage(im, (cx-s)*sx, (cy-s)*sy, 2*s*sx, 2*s*sy, 0, 0, w, w). Outside the picture: black."""
    import cv2, numpy as np
    sx, sy = im.shape[1] / 1920, im.shape[0] / 1080
    kx, ky = w / (2 * s * sx), w / (2 * s * sy)
    m = np.float32([[kx, 0, -(cx - s) * sx * kx + 0.5 * kx - 0.5], [0, ky, -(cy - s) * sy * ky + 0.5 * ky - 0.5]])
    return cv2.warpAffine(im, m, (w, w), flags=cv2.INTER_CUBIC, borderMode=cv2.BORDER_CONSTANT, borderValue=0)


def single(root, out, only=None, width=960, side=400, match=""):
    """One HTML file with the data and the pictures (as data URLs) in it. Read only. The zoom of each judged picture
    is a cut of the full picture; the whole picture is width px wide, the pictures before and after side px."""
    import cv2
    cases, models = read_root(root)
    total = len(cases)
    if only:
        cases = [c for c in cases if c["folder"] in only or c["id"] in only]
    if match:       # "Oksana": only the cases of this match; "!Oksana": all other cases
        no = match.startswith("!")
        cases = [c for c in cases if (c.get("match") == match.lstrip("!")) != no]
    files = {}

    def embed(rel, w):
        if rel and rel not in files:
            im = cv2.imread(os.path.join(root, rel))
            if im is None:
                return
            if im.shape[1] > w:
                im = cv2.resize(im, (w, int(im.shape[0] * w / im.shape[1])), interpolation=cv2.INTER_AREA)
            ok, b = cv2.imencode(".jpg", im, [cv2.IMWRITE_JPEG_QUALITY, 75])
            files[rel] = "data:image/jpeg;base64," + base64.b64encode(b.tobytes()).decode()
    def zooms(c, p, im):
        """The zoom cuts of the picture p from its 4K picture im, for each centre that the zoom can have: the ball, else
        the find of a model, else the first look-alike."""
        ctrs = [p["truth"]] if p.get("truth") else [r["find"] for r in p["res"].values() if r.get("find")] + \
            (p.get("lookalikes") or [])[:1] + [{"x": 960, "y": 540}]
        p["zooms"] = []
        for q in ctrs if im is not None else []:
            if any(abs(z["x"] - q["x"]) < 1e-6 and abs(z["y"] - q["y"]) < 1e-6 for z in p["zooms"]):
                continue
            key = "%s/zoom/%s_%d.jpg" % (c["folder"], p.get("frame", p["t"]), len(p["zooms"]))
            ok, b = cv2.imencode(".jpg", zoom_cut(im, q["x"], q["y"]), [cv2.IMWRITE_JPEG_QUALITY, 88])
            files[key] = "data:image/jpeg;base64," + base64.b64encode(b.tobytes()).decode()
            p["zooms"].append({"key": key, "x": q["x"], "y": q["y"]})
    for c in cases:
        for p in c["pictures"]:
            p["zooms"] = []
            embed(c["folder"] + "/" + (p.get("view") or p["file"]), width)
            for k in ("before", "after"):
                if p.get(k):
                    embed(c["folder"] + "/" + p[k], side)
            for r in p["res"].values():
                for q in (r.get("reason") or {}).get("pictures", []):
                    embed(c["folder"] + "/results/" + q["file"], side)
            png = png_of(root, c["folder"], p)
            if png:
                zooms(c, p, cv2.imread(png))
        # the 4K pictures with no PNG: from the piece, all of the case in one pass, one picture in memory at a time
        by = {p.get("frame"): p for p in c["pictures"] if not png_of(root, c["folder"], p)}
        for f, im in piece_iter(root, c, list(by)):
            zooms(c, by[f], im)
    data = {"cases": cases, "models": models, "review": load(os.path.join(root, "review.json"), {}),
            "conditions": conditions(root, cases), "frequency": frequency(root),
            "nearPx": NEAR_PX, "files": files, "single": True,
            "part": "" if len(cases) == total else "%d of the %d cases%s" % (len(cases), total, (
                " (the match %s)" % match if match and not match.startswith("!") else
                " (all matches but %s)" % match[1:] if match else ""))}
    html = PAGE.replace("const EMBED=null;", "const EMBED=" + json.dumps(data).replace("</", "<\\/") + ";")
    open(out, "w", encoding="utf-8").write(html)
    print(out, round(len(html) / 1e6, 1), "MB,", len(cases), "cases,", len(files), "pictures")


PAGE = r"""<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Hard balls</title>
<style>
:root{--bg:#15171a;--panel:#1f2226;--line:#33373d;--text:#e8e8e8;--dim:#9aa0a6;--ok:#3fb950;--part:#d29922;--bad:#f85149;--na:#6e7681}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--text);font:15px/1.4 system-ui,sans-serif}
a{color:#58a6ff}header{position:sticky;top:0;z-index:5;background:var(--panel);border-bottom:1px solid var(--line);padding:8px 12px;display:flex;flex-wrap:wrap;gap:8px;align-items:center}
header h1{font-size:17px;margin:0 10px 0 0}select,button,input,textarea{font:inherit;color:var(--text);background:#2a2e33;border:1px solid var(--line);border-radius:6px;padding:6px 8px}
button{cursor:pointer}button.on{background:#2f6feb;border-color:#2f6feb}main{padding:10px 12px;max-width:1300px;margin:0 auto}
.grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(250px,1fr));gap:10px}
.card{background:var(--panel);border:1px solid var(--line);border-radius:8px;overflow:hidden;cursor:pointer}.card .b{padding:8px}
.cut{display:block;width:100%;aspect-ratio:1;background:#000}.card .cut{aspect-ratio:16/9}
.note{color:var(--dim);font-size:13px}.kind{font-size:12px;color:var(--dim)}
.chip{display:inline-block;font-size:12px;border-radius:10px;padding:2px 8px;border:1px solid var(--line);margin:2px 2px 0 0}
.chip.old{background:#3d321a;border-color:var(--part)}.chip.all,.s-seen,.s-quiet{background:#1a3d24;border-color:var(--ok)}.chip.some{background:#3d321a;border-color:var(--part)}.chip.none,.s-missed,.s-false{background:#3d1a1a;border-color:var(--bad)}.s-other{background:#1a2d4d;border-color:#58a6ff}
.proof{font-weight:600}.proof.proven{color:var(--ok)}.proof.likely{color:var(--part)}.proof.unknown{color:var(--dim)}.why{font-size:12px;margin:2px 0 0 4px}
.tag{display:inline-block;font-size:12px;border-radius:4px;padding:1px 6px;margin:2px 2px 0 0;background:#2d333b;border:1px solid var(--line)}
.tag.user{border-style:dashed;border-color:#58a6ff}.tag.gone{text-decoration:line-through;opacity:.6}
.changed{outline:2px solid #2f6feb}table{border-collapse:collapse;margin:6px 0 14px;font-size:14px}td,th{border-bottom:1px solid var(--line);padding:5px 10px;text-align:left}
td.n{cursor:pointer;color:#58a6ff}.strip{display:grid;grid-template-columns:repeat(auto-fill,minmax(260px,1fr));gap:10px}
.pic{background:var(--panel);border:1px solid var(--line);border-radius:8px;padding:6px;cursor:pointer}.pic .r{font-size:13px;margin-top:3px;border-radius:4px;padding:1px 5px;border:1px solid var(--line)}
.models{display:grid;grid-template-columns:repeat(auto-fit,minmax(300px,1fr));gap:0 10px}.guide p{margin:4px 0}
.panel{background:var(--panel);border:1px solid var(--line);border-radius:8px;padding:10px;margin:10px 0}
.big{display:flex;gap:10px;align-items:flex-start}.big .zoom{flex:0 0 520px;width:520px}.big .main{flex:1;min-width:0}
#zm{width:100%;aspect-ratio:1;display:block;background:#000;border-radius:6px}.ba{display:flex;gap:6px;margin-top:6px}.ba>div{flex:1;min-width:0}.ba img{width:100%;border-radius:4px;background:#000}
#cv{width:100%;display:block;background:#000;border-radius:6px;touch-action:pan-y}.old{background:#3d321a;border-color:var(--part)}#fBtn{display:none}
.bar{display:flex;flex-wrap:wrap;gap:6px;align-items:center;margin:8px 0}.rpics{display:flex;gap:8px;overflow-x:auto}.rpics figure{margin:0;flex:0 0 auto;width:min(300px,75vw)}
.rpics img{width:100%;border-radius:4px}.rpics figcaption{font-size:13px;color:var(--dim)}textarea{width:100%;min-height:64px}
@media (max-width:700px){header{position:static}header h1{width:100%}.grid{grid-template-columns:1fr 1fr;gap:6px}.card .b{padding:6px;font-size:13px}
 .big{flex-direction:column}.big .zoom{width:100%;flex:none}
 header.fold #fBtn{display:inline-block}header.fold label,header.fold #count{display:none}header.fold.open label{display:inline-flex;gap:4px;align-items:center}.strip{grid-template-columns:1fr 1fr}main{padding:8px}}
</style></head><body>
<header><h1>Hard balls</h1><button id="fBtn" onclick="this.parentNode.classList.toggle('open')">Filters</button>
<label>Tag <select id="fTag"></select></label>
<label>Kind <select id="fKind"><option value="">all</option><option value="simple">simple (one tag)</option><option value="complex">complex (several tags)</option></select></label>
<label>Model <select id="fModel"></select></label>
<label>Seen <select id="fState"><option value="">any</option><option value="all">in all pictures</option><option value="some">in some</option><option value="none">in no picture</option><option value="old">old result</option></select></label>
<label>Compare with <select id="fCmp"><option value="">none</option></select></label>
<span class="note" id="count"></span></header>
<main id="main"></main>
<script>
const EMBED=null;
let D=null,model=null,showTruth=true,showFind=true,showMarks=true;
const TAGS=['racket','body','net mesh','pale wall','shadow','small and far','blur','dull colour','trees or sky','white line','second ball','cut off'];
const $=id=>document.getElementById(id);
const esc=s=>String(s==null?'':s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const jsq=s=>esc(String(s).replace(/\\/g,'\\\\').replace(/'/g,"\\'"));
function hms(t){t=Math.max(0,t||0);const m=Math.floor(t/60),s=(t-60*m).toFixed(2).padStart(5,'0');return m+':'+s}
function src(c,rel){if(!rel)return '';if(D.files)return D.files[c.folder+'/'+rel]||'';return '/files/'+encodeURIComponent(c.folder)+'/'+rel.split('/').map(encodeURIComponent).join('/')}
const name=m=>(D.models.find(x=>x.model===m)||{name:m}).name;
function rv(c){return ((D.review||{}).cases||{})[c.folder]||{}}
function tagsOf(c,p){const e=((rv(c).tags||{})[p.t.toFixed(4)])||{add:[],remove:[]};
  return {all:[...p.tags.filter(t=>!e.remove.includes(t)),...e.add.filter(t=>!p.tags.includes(t))],own:p.tags,add:e.add,remove:e.remove}}
function caseTags(c){return [...new Set(c.pictures.flatMap(p=>tagsOf(c,p).all))]}
function kindOf(c){return caseTags(c).filter(t=>t!=='no ball').length<=1?'simple':'complex'}   /* simple: all judged pictures have the same one tag or none */
function learned(c){const t={};Object.entries(c.training||{}).forEach(([k,v])=>t[k.toLowerCase()]=v);return D.models.filter(m=>t[m.model.toLowerCase()]===true||t[String(m.name).toLowerCase()]===true).map(m=>m.name)}
function stateOf(c,m){const s=c.models[m];if(!s||s.notRun)return 'na';if(s.old)return 'old';if(!s.of)return 'nob';return s.seen===s.of?'all':s.seen?'some':'none'}
const unchecked=c=>c.pictures.some(p=>p.otherBalls===undefined);
function seenText(c,m){const s=c.models[m];if(!s||s.notRun)return 'no result yet';if(s.old)return 'old result (the case changed after the run)';let t=s.of?`seen in ${s.seen} of ${s.of} pictures`:'no ball to see';
  if(s.fold&&s.fold.of)t+=`; trained without this match: ${s.fold.seen} of ${s.fold.of}`;
  if(s.echo)t+=`, ${s.echo} right ball${s.echo>1?'s':''} marked in the wrong picture`;
  const ks=Object.entries(s.kinds||{}).filter(([k])=>k!=='other').map(([k,n])=>n>1?`${k} ${n}`:k).join(', ');
  if(s.false)t+=`, ${s.false} find${s.false>1?'s':''} with no ball${ks?` (${esc(ks)})`:''}${unchecked(c)?' (other balls not checked yet)':''}`;return t}
function capt(t){return String(t||'').replace(/:?\s*TEST NOT VALID:?\s*([\d.]+)?/,(m,v)=>' (test not valid'+(v?', value '+v:'')+')')}
const TEST={size:'the size',detail:'the detail',cut:'the cut-out',brightness:'the brightness',darkness:'the darkness',color:'the colour',background:'the background','detail+background':'the detail and the background together'};
const STATE={seen:'seen',missed:'not seen',quiet:'no ball: no find (right)',false:'no ball: a false find',other:'no ball: found another ball (not wrong)',hidden:'the ball is hidden behind a player: not counted'};
function kindsOf(qs){const k=[...new Set((qs||[]).map(q=>q.kind).filter(Boolean))];return k.length?` (${esc(k.join(', '))})`:''}
function resLine(p,m){const r=p.res[m];if(!r)return `<div class="r">${esc(name(m))}: no result yet</div>`;if(r.old)return `<div class="r old">${esc(name(m))}: old result</div>`;
  const v=r.find&&r.find.value!=null&&(r.state==='seen'||r.state==='false')?' '+r.find.value.toFixed(2):r.state==='missed'&&r.valueAtBall!=null?' ('+r.valueAtBall.toFixed(2)+')':'';
  const ff=(r.falseFinds||[]).length,of=(r.otherFinds||[]).length+(r.otherFind?1:0),nf=!r.find&&r.state!=='quiet'?' · no find':'';
  const nc=ff&&p.otherBalls===undefined?' (other balls not checked yet)':'';
  const why=r.state==='missed'||r.state==='false'?`<div class="why">${r.reason?`${proofWord(r.reason)} ${esc(first(r.reason.text))}`:'<span class="note">No reason yet.</span>'}</div>`:'';
  return `<div class="r s-${r.state}">${esc(name(m))}: ${STATE[r.state]}${v}${nf}${ff?` · ${ff} find${ff>1?'s':''} with no ball${kindsOf(r.falseFinds)}${nc}`:''}${of?` · <span style="color:#58a6ff">found another ball</span>`:''}${(r.echoFinds||[]).length?' · <span style="color:#d2a8ff">ball marked in the wrong picture</span>':''}${why}</div>`}
function proofWord(rs){const w=rs.proof||(rs.sure!=null?`how sure: ${Math.round(100*rs.sure)} %`:''),k=rs.proof==='proven'?'proven':rs.proof==='likely'?'likely':'unknown';
  const t=(rs.reviewed?'Why':'Preliminary reason')+(w&&!new RegExp('^'+w,'i').test(rs.text||'')?` (${esc(w)})`:'');return `<span class="proof ${k}">${t}:</span>`}
const first=t=>{const m=String(t||'').match(/^.*?[.:](\s|$)/);return m?m[0].trim():String(t||'')};
/* a cut-out around the ball (or the middle of the picture) drawn into a canvas */
const shown=p=>p.view||p.file;
function cutout(cv,c,p,size,ring){const im=new Image();{const g=cv.getContext('2d');g.fillStyle='#000';g.fillRect(0,0,cv.width,cv.height);
  g.fillStyle='#9aa0a6';g.font=Math.round(cv.width/12)+'px system-ui';g.textAlign='center';g.fillText('loading…',cv.width/2,cv.height/2);g.textAlign='start'}im.onload=()=>{const g=cv.getContext('2d'),W=cv.width,H=cv.height,sx=im.naturalWidth/1920,sy=im.naturalHeight/1080;
  const tr=p.truth||{x:960,y:540},w=size,h=size*H/W;g.drawImage(im,(tr.x-w/2)*sx,(tr.y-h/2)*sy,w*sx,h*sy,0,0,W,H);
  if(p.truth&&(showTruth||ring)){g.strokeStyle=ring||'#3fb950';g.lineWidth=2;g.beginPath();g.arc(W/2,H/2,Math.max(8,W*22/w),0,7);g.stroke()}};im.src=src(c,shown(p))}
async function start(){
  D=EMBED||await (await fetch('/data.json')).json();
  const tags=[...new Set(D.cases.flatMap(caseTags))].sort();
  $('fTag').innerHTML='<option value="">all</option>'+tags.map(t=>`<option>${esc(t)}</option>`).join('');
  const mo=D.models.map(m=>`<option value="${esc(m.model)}">${esc(m.name)}</option>`).join('');
  $('fModel').innerHTML=mo||'<option value="">no model yet</option>';$('fCmp').innerHTML='<option value="">none</option>'+mo;
  model=D.models.length?D.models[0].model:null;
  ['fTag','fKind','fState','fCmp'].forEach(i=>$(i).onchange=()=>{if(location.hash)location.hash='';else route()});
  $('fModel').onchange=()=>{model=$('fModel').value||null;route()};
  window.onhashchange=route;route();
}
let cond=null;
function route(){const h=decodeURIComponent(location.hash.slice(1)).split('/');document.querySelector('header').classList.toggle('fold',h[0]==='case');cond=h[0]==='cond'?[h[1],h.slice(2).join('/')]:null;
  if(h[0]==='case'){const c=D.cases.find(x=>x.folder===h[1]);if(c)return h.length>2?showPic(c,+h[2]):showCase(c)}
  if(h[0]==='tag')return showTag(h.slice(1).join('/'));if(h[0]==='own')return showOwn();if(h[0]==='look')return showLook();showList()}
function go(h){location.hash=h.split('/').map(encodeURIComponent).join('/')}
function filtered(){const tg=$('fTag').value,k=$('fKind').value,s=$('fState').value,cmp=$('fCmp').value;
  let cs=D.cases.filter(c=>(!tg||caseTags(c).includes(tg))&&(!k||kindOf(c)===k)&&(!s||stateOf(c,model)===s)&&(!cond||condIds(cond).includes(c.folder)));
  const grp=c=>{const ms=D.models.map(m=>c.models[m.model]).filter(s=>s&&!s.old&&!s.notRun);if(!ms.length)return 2;if(ms.some(s=>s.seen<s.of))return 0;
    return ms.some(s=>s.seen!==ms[0].seen||s.false!==ms[0].false)?1:2};if(!cmp)cs=cs.map((c,i)=>[grp(c),i,c]).sort((a,b)=>a[0]-b[0]||a[1]-b[1]).map(x=>x[2]);
  if(cmp&&model){const d=c=>{const a=c.models[model],b=c.models[cmp];return a&&b&&!a.old&&!b.old?Math.abs(a.seen-b.seen)+Math.abs(a.false-b.false):0};cs.sort((a,b)=>d(b)-d(a))}
  return cs}
const NOTAG='no tag (easy)',NOBALL='no ball in play',HIDDEN='ball hidden (not counted)';
const tagsOrEasy=(c,p)=>{const a=tagsOf(c,p).all.filter(t=>t!=='no ball');if(p.hidden)return [HIDDEN,...a];if(!p.truth)return [NOBALL,...a];return a.length?a:[NOTAG]};
function totals(){if(!D.models.length)return '';return `<p class="panel"><b>All pictures:</b> ${D.models.map(m=>{let n=0,k=0,f=0,e=0,o=0,nr=0;
  D.cases.forEach(c=>{const s=c.models[m.model];if(!s||s.notRun||s.old){nr++;return}n+=s.of;k+=s.seen;f+=s.false;e+=s.echo||0});
  return `${esc(m.name)}: ball seen in ${k} of ${n}, ${f} find${f===1?'':'s'} with no ball${e?`, ${e} right ball${e>1?'s':''} marked in the wrong picture`:''}${nr?` (${nr} case${nr>1?'s':''} with no current result)`:''}`}).join(' · ')}</p>`}
function freqTable(){const F=D.frequency;if(!F)return '';const nm=(k,d)=>{const m=D.models.find(m=>m.model.toLowerCase()===k);return m?m.name:d};
  const a=nm('e38',"today's model"),b=nm('k1','new model');
  return `<details><summary><b>How often in real play</b> <span class="note">(${F.matches.length} matches (${esc(F.matches.join(', '))}), ${F.moments} moments drawn by lot; sampling error about ±10 points; click to open)</span></summary>
   <p class="note">The share of moments with each tag, and in how many of them each model sees the ball. One moment can have more than one tag.</p>
   <table><tr><th>Tag</th><th>Share</th><th>${esc(a)} sees</th><th>${esc(b)} sees</th></tr>${F.rows.map(r=>`<tr${r.tag==='all'?' style="font-weight:600"':''}><td>${esc(r.tag)}</td>
   <td>${Math.round(100*r.n/F.moments)} %</td><td>${r.today} of ${r.n}</td><td>${r.new} of ${r.n}</td></tr>`).join('')}</table></details>`}
function tagTable(){const rows={};D.cases.forEach(c=>c.pictures.forEach(p=>tagsOrEasy(c,p).forEach(t=>{const r=rows[t]=rows[t]||{n:0,m:{}};r.n++;
  D.models.forEach(m=>{const x=p.res[m.model];const q=r.m[m.model]=r.m[m.model]||{ok:0,of:0};if(x&&!x.old&&x.state!=='hidden'){q.of++;if(x.state==='seen'||x.state==='quiet'||x.state==='other')q.ok++}})})));
  const ts=Object.keys(rows).sort((a,b)=>rows[b].n-rows[a].n);if(!ts.length)return '';
  const cell=(t,v)=>`<td class="n" onclick="go('tag/${jsq(t)}')">${v}</td>`;
  return `<details open><summary><b>By tag</b> <span class="note">(right = the ball seen, or no find where there is no ball)</span></summary><table><tr><th>Tag</th><th>Pictures</th>${D.models.map(m=>`<th>${esc(m.name)}: right</th>`).join('')}</tr>
   ${ts.map(t=>`<tr><td>${esc(t)}</td>${cell(t,rows[t].n)}${D.models.map(m=>{const q=rows[t].m[m.model];return cell(t,q&&q.of?`${q.ok} of ${q.of}`:'–')}).join('')}</tr>`).join('')}</table></details>`}
function condIds(k){const r=(D.conditions||[]).find(r=>r.condition===k[0]&&r.value===k[1]);return r?r.ids||[]:[]}
function condTable(){const rows=D.conditions||[];if(!rows.length)return '';let last=null;
  const gaps=rows.filter(r=>!(r.videos||[]).length).length;
  return `<details${cond?' open':''}><summary><b>Conditions of real videos</b> <span class="note">(${rows.length} conditions${gaps?`, ${gaps} with no video`:''}; click to open)</span></summary><table><tr><th>Condition</th><th>Value</th><th>Cases</th><th>Videos</th></tr>
   ${rows.map(r=>{const k=r.condition===last?'':esc(r.condition);last=r.condition;return `<tr><td>${k}</td><td>${esc(r.value)}</td>${r.cases?`<td class="n" onclick="go('cond/${jsq(r.condition)}/${jsq(r.value)}')">${r.cases}${r.few?' <span class="note">(too few)</span>':''}</td>`:'<td>0</td>'}
    <td>${(r.videos||[]).length?esc(r.videos.join(', ')):'<span style="color:var(--bad)">no video</span>'}</td></tr>`}).join('')}</table></details>`}
function looks(){const out=[];D.cases.forEach(c=>c.pictures.forEach((p,i)=>(p.lookalikes||[]).forEach(l=>out.push([c,p,i,l]))));return out}
function guide(){return `<div class="panel guide"><p><b>What this is:</b> short pieces of real matches where a ball detector can fail, and what ${D.models.length>1?'the two models':'the model'} found in each picture.</p>
  <p><b>How to go through it:</b> open a case, then click a picture to see it large: the green ring is the true place of the ball, the red cross is the find of a model; the arrows go to the next picture.</p>
  ${D.part?`<p><b>This file has ${esc(D.part)}.</b> The totals and the tables count only these cases; the other file has the rest.</p>`:''}
  <p><b>How to comment:</b> ${D.single?'this copy is read only; open the page on the PC to write comments.':'write in the box at the end of each case and press Save; you can also add or remove a tag on a picture.'}</p>
  <p class="note">The ball counts as seen when the mark of a model is on the ball or at most 3 px beside it (always at least 6 px from its center, in a 1920 x 1080 picture), with a value over the limit of the model. "Preliminary" marks a reason that nobody has checked yet. A test of a reason is "not valid" when the model does not see a clear known ball either, with the same change at the same place: such a test tells nothing about the real ball.</p></div>`}
function showList(){const cs=filtered(),cmp=$('fCmp').value,nl=looks().length;$('count').textContent=cs.length+' of '+D.cases.length+' cases';
  $('main').innerHTML=(D.notice?`<p class="chip some" style="display:block">⚠ ${esc(D.notice)}</p>`:'')+guide()+totals()+tagTable()+freqTable()+condTable()+(cond?`<div class="bar"><span class="chip some">${esc(cond[0])}: ${esc(cond[1])}</span><button onclick="go('')">Show all cases</button></div>`:'')+`<div class="bar"><b>Cases</b>${nl?`<button onclick="go('look')">Things that look like a ball (${nl})</button>`:''}${D.single?'<span class="note">Read only: comments need the page on the PC.</span>':`<button onclick="go('own')">Add my own case</button>`}</div>
   <div class="grid">${cs.map(c=>{const a=c.models[model],b=c.models[cmp],ch=cmp&&a&&b&&(a.seen!==b.seen||a.false!==b.false);
    const chips=D.models.length?D.models.map(m=>`<span class="chip ${stateOf(c,m.model)}">${esc(m.name)}: ${seenText(c,m.model)}</span>`).join(''):'<span class="chip">no model result yet</span>';
    return `<div class="card ${ch?'changed':''}" onclick="go('case/${jsq(c.folder)}')"><canvas class="cut" width="480" height="270" data-c="${esc(c.folder)}"></canvas>
     <div class="b"><div class="kind">${kindOf(c)} · ${c.pictures.length} picture${c.pictures.length>1?'s':''}${ch?' · changed':''}${rv(c).comment?' · 💬':''}${learned(c).length?' · ⚠ learned by '+esc(learned(c).join(', ')):''}</div><div>${esc(c.title||c.id)}</div>
     <div class="note">${esc(c.match||'')}${c.point?' · point '+esc(c.point):''} · ${hms((c.pictures[0]||{}).t)}</div><div>${caseTags(c).map(t=>`<span class="tag">${esc(t)}</span>`).join('')}</div><div>${chips}</div></div></div>`}).join('')||'<p class="note">No case fits the filter.</p>'}</div>`;
  document.querySelectorAll('canvas.cut[data-c]').forEach(cv=>{const c=D.cases.find(x=>x.folder===cv.dataset.c);const p=c.pictures.find(q=>q.truth)||c.pictures[0];if(p)cutout(cv,c,p,480)})}
const SEEN={yes:'a person sees it',partly:'a person sees it in part',no:'a person cannot see it'};
function picCard(c,p,i,extra){const t=tagsOf(c,p);return `<div class="pic" onclick="go('case/${jsq(c.folder)}/${i}')"><canvas class="cut" width="360" height="360" data-c="${esc(c.folder)}" data-i="${i}"></canvas>
  <div class="note">${extra||''}${hms(p.t)} · ${p.truth?SEEN[p.seen||'yes']:p.hidden?'ball hidden':'no ball'}${(p.lookalikes||[]).length?' · '+p.lookalikes.length+' look-alike'+(p.lookalikes.length>1?'s':''):''}</div>
  <div>${t.all.map(x=>`<span class="tag ${t.add.includes(x)?'user':''}">${esc(x)}</span>`).join('')}${t.remove.map(x=>`<span class="tag gone">${esc(x)}</span>`).join('')}</div>${D.models.map(m=>resLine(p,m.model)).join('')}</div>`}
function drawCuts(){document.querySelectorAll('canvas.cut[data-i]').forEach(cv=>{const c=D.cases.find(x=>x.folder===cv.dataset.c);cutout(cv,c,c.pictures[+cv.dataset.i],180)})}
function showCase(c){$('count').textContent='';if(!D.files)fetch('/prefetch/'+encodeURIComponent(c.folder)).catch(()=>{});const r=rv(c),same=D.cases.filter(x=>x!==c&&c.play&&x.play===c.play);
  $('main').innerHTML=`<div class="bar"><button onclick="go('')">◀ All cases</button><span class="kind">${kindOf(c)}</span></div>
   <h2 style="margin:4px 0">${esc(c.title||c.id)}</h2><div class="note">${esc(c.match||'')}${c.point?' · point '+esc(c.point):''} · ${hms((c.pictures[0]||{}).t)}</div>
   <p>${esc(c.description||'')}</p>${c.found?`<p class="note">How it was found: ${esc(c.found)}</p>`:''}
   ${c.modelStep>1?`<p class="note">The app uses each ${c.modelStep===2?'2nd':c.modelStep===3?'3rd':c.modelStep+'th'} picture of this video.</p>`:''}
   ${c.conditions?`<p class="note">Conditions: ${Object.entries(c.conditions).map(([k,v])=>esc(k)+': '+esc(v)).join(' · ')}</p>`:''}
   ${learned(c).length?`<p class="chip some">⚠ ${esc(learned(c).join(', '))} learned this match: a good result here proves less.</p>`:''}${same.length?`<p class="note">The same play: ${same.map(x=>`<a href="#case/${encodeURIComponent(x.folder)}">${esc(x.title||x.id)}</a>`).join(' · ')}</p>`:''}
   <div class="models">${D.models.map(m=>`<div class="panel"><b>${esc(m.name)}</b>: ${seenText(c,m.model)}${c.models[m.model]&&c.models[m.model].summary?`<br>${esc(c.models[m.model].summary)}`:''}</div>`).join('')||'<p class="note">No model result yet.</p>'}</div>
   ${D.notice?`<p class="note" style="color:var(--part)">⚠ ${esc(D.notice)}</p>`:''}
   <p class="note">Click a picture to see it large.</p><div class="strip">${c.pictures.map((p,i)=>picCard(c,p,i)).join('')}</div>
   ${D.single?'':`<div class="panel"><b>Your comment on this case</b><textarea id="cText" placeholder="What do you see?">${esc(r.comment||'')}</textarea>
    <label><input type="checkbox" id="cWrong" ${r.descriptionWrong?'checked':''}> The description is wrong</label>
    <div class="bar"><button id="cSave">Save</button><span class="note" id="cMsg">${r.at?'Saved '+esc(r.at):''}</span></div></div>`}`;
  drawCuts();if(!D.single)$('cSave').onclick=async()=>{await post({case:c.folder,comment:$('cText').value,descriptionWrong:$('cWrong').checked});$('cMsg').textContent='Saved'};scrollTo(0,0)}
function showTag(tag){$('count').textContent='';const items=[];D.cases.forEach(c=>c.pictures.forEach((p,i)=>{if(tagsOrEasy(c,p).includes(tag))items.push([c,p,i])}));
  $('main').innerHTML=`<div class="bar"><button onclick="go('')">◀ All cases</button></div><h2>Tag: ${esc(tag)}</h2><p class="note">${items.length} pictures. A click opens the picture.</p>
   <div class="strip">${items.map(([c,p,i])=>picCard(c,p,i,esc(c.title||c.id)+'<br>')).join('')}</div>`;drawCuts();scrollTo(0,0)}
function showLook(){$('count').textContent='';const L=looks();
  $('main').innerHTML=`<div class="bar"><button onclick="go('')">◀ All cases</button></div><h2>Things that look like a ball</h2><p class="note">${L.length} places that are not the ball. A click opens the picture.</p>
   <div class="strip">${L.map(([c,p,i,l],j)=>`<div class="pic" onclick="go('case/${jsq(c.folder)}/${i}')"><canvas class="cut" width="220" height="220" data-l="${j}"></canvas>
    <div><span class="tag" style="border-color:#f0883e">${esc(l.what)}</span></div><div class="note">${esc(c.title||c.id)}<br>${hms(p.t)}</div></div>`).join('')}</div>`;
  document.querySelectorAll('canvas.cut[data-l]').forEach(cv=>{const [c,p,,l]=L[+cv.dataset.l];const q=Object.assign({},p,{truth:{x:l.x,y:l.y}});cutout(cv,c,q,220,'#f0883e')});scrollTo(0,0)}
let cur=null,ci=0;
function showPic(c,i){if(cur!==c&&!D.files)fetch('/prefetch/'+encodeURIComponent(c.folder)).catch(()=>{});cur=c;ci=Math.max(0,Math.min(i,c.pictures.length-1));const p=c.pictures[ci],t=tagsOf(c,p);$('count').textContent='';
  $('main').innerHTML=`<div class="bar"><button onclick="go('case/${jsq(c.folder)}')">◀ The case</button>
    <button id="pPrev" ${ci?'':'disabled'}>◀ Picture</button><span>${ci+1} of ${c.pictures.length}</span><button id="pNext" ${ci<c.pictures.length-1?'':'disabled'}>Picture ▶</button>
    <button id="bT" class="${showTruth?'on':''}">Green ring: true place</button><button id="bF" class="${showFind?'on':''}">Red cross: find of the model</button>${(p.lookalikes||[]).length||(p.otherBalls||[]).length?`<button id="bL" class="${showMarks?'on':''}">${(p.lookalikes||[]).length?'Orange: looks like a ball':''}${(p.lookalikes||[]).length&&(p.otherBalls||[]).length?' · ':''}${(p.otherBalls||[]).length?'Blue: another ball':''}</button>`:''}</div>
   <div class="note">${esc(c.title||c.id)} · ${hms(p.t)} · ${p.truth?SEEN[p.seen||'yes']:p.hidden?'the ball is in play but hidden behind a player':'no ball in this picture'}</div>
   <div class="bar">${D.models.map(m=>`<button data-m="${esc(m.model)}" class="${m.model===model?'on':''}">${esc(m.name)}</button>`).join('')}</div>
   <div class="big"><div class="zoom"><div class="note">Zoom on the ball</div><canvas id="zm" width="520" height="520"></canvas></div>
    <div class="main"><div class="note">The whole picture</div><canvas id="cv" width="1920" height="1080"></canvas>
     <div class="ba">${p.before?`<div><div class="note">The picture before</div><img src="${src(c,p.before)}"></div>`:''}${p.after?`<div><div class="note">The picture after</div><img src="${src(c,p.after)}"></div>`:''}</div></div></div>
   ${D.notice?`<p class="note" style="color:var(--part)">⚠ ${esc(D.notice)}</p>`:''}
   <div class="models">${D.models.map(m=>{const r=p.res[m.model];if(!r)return `<div class="panel"><b>${esc(m.name)}</b>: no result yet</div>`;
     if(r.old)return `<div class="panel"><b>${esc(m.name)}: old result</b><div class="note">The case changed after the run of this model, so this result is not shown and not counted. The next run makes it new.</div></div>`;
     const f=r.find,rs=r.reason,ff=r.falseFinds||[],ef=r.echoFinds||[],disk=rs&&(rs.tests||[]).filter(x=>x.mask==='disk');return `<div class="panel"><b>${esc(m.name)}: ${STATE[r.state]}</b>${f&&f.value!=null?` <span class="note">(value of the find ${f.value.toFixed(2)}${r.state==='false'&&f.kind?', on '+esc(f.kind):''})</span>`:''}
     ${r.state==='seen'&&r.distance!=null?`<div class="note">The find is ${r.distance.toFixed(1)} px from the true place.</div>`:''}
     ${r.fold?`<div class="note">The same model trained without this match: ${STATE[r.fold]}.</div>`:''}
     ${ef.length?`<div class="note" style="color:#d2a8ff">The model found the ball, but marked it in another picture of its group of 3 (purple cross): ${ef.map(q=>q.value.toFixed(2)).join(', ')}. This is not a false find.</div>`:''}
     ${disk&&disk.length?`<div class="note">The ball could not be cut out exactly (${esc([...new Set(disk.flatMap(x=>x.why||[]))].join(', ')||'no cause given')}), so a round disk of its width was changed in the tests of: ${esc([...new Set(disk.map(x=>TEST[x.what]||String(x.what).replace(/\+/g,' and ')))].join(', '))}.</div>`:''}
     ${r.valueAtBall!=null||r.limit!=null?`<div class="note">Value at the ball ${r.valueAtBall!=null?r.valueAtBall.toFixed(2):'–'}; the model needs ${r.limit!=null?r.limit.toFixed(2):'–'} or more.</div>`:''}
     ${!f&&r.state!=='quiet'?`<div class="note">No find in this picture (so no red cross).</div>`:''}
     ${ff.length?`<div class="note">${ff.length} other find${ff.length>1?'s':''} that ${ff.length>1?'are':'is'} not the ball: ${ff.map(q=>q.value.toFixed(2)+(q.kind?' on '+esc(q.kind):'')).join(', ')} (small red circles)${p.otherBalls===undefined?'; other balls not checked yet':''}</div>`:''}
     ${(r.otherFinds||[]).length||r.otherFind?`<div class="note" style="color:#58a6ff">The model found another ball (not the ball in play; not wrong).</div>`:''}
     ${r.otherBallsKnown===false?`<div class="note" style="color:var(--warn,#d29922)">The other balls of this picture are not listed yet: a false find can be a real ball.</div>`:''}
     ${r.seenWithin!=null&&p.truth?`<div class="note">A find counts as seen within ${r.seenWithin.toFixed(1)} px of the ball.</div>`:''}
     ${r.state==='missed'||r.state==='false'?(rs?`<p>${proofWord(rs)} ${esc(rs.text)}</p>
      <div class="rpics">${(rs.pictures||[]).map(q=>`<figure><img src="${src(c,'results/'+q.file)}"><figcaption${/\(seen\)/.test(q.caption||'')?' style="color:var(--ok);font-weight:600"':/TEST NOT VALID/.test(q.caption||'')?' style="font-style:italic;opacity:.7"':''}>${esc(capt(q.caption))}</figcaption></figure>`).join('')}</div>`:'<p class="note">No reason is given for this picture yet.</p>'):''}</div>`}).join('')}</div>
   ${p.note?`<p class="note">Note: ${esc(p.note)}</p>`:''}${(p.lookalikes||[]).length?`<div class="panel"><b>Things that look like a ball</b> <span class="note">(not the ball)</span><div>${p.lookalikes.map(l=>`<span class="tag" style="border-color:#f0883e">${esc(l.what)}</span>`).join('')}</div></div>`:''}
   <div class="panel"><b>Tags</b> <span class="note">(what makes it hard)</span><div>${t.all.map(x=>`<span class="tag ${t.add.includes(x)?'user':''}">${esc(x)}${D.single?'':` <a href="#" data-rm="${esc(x)}" title="Remove">✕</a>`}</span>`).join('')}${t.remove.map(x=>`<span class="tag gone">${esc(x)}${D.single?'':` <a href="#" data-back="${esc(x)}">undo</a>`}</span>`).join('')}</div>
    ${D.single?'':`<div class="bar"><input id="tagNew" list="tagList" placeholder="Add a tag" style="width:180px"><datalist id="tagList">${TAGS.map(x=>`<option value="${x}">`).join('')}</datalist><button id="tagAdd">Add</button><span class="note">Your tags go to your comments; the case does not change.</span></div>`}</div>
`;
  $('pPrev').onclick=()=>step(-1);$('pNext').onclick=()=>step(1);
  $('bT').onclick=()=>{showTruth=!showTruth;showPic(c,ci)};if($('bL'))$('bL').onclick=()=>{showMarks=!showMarks;showPic(c,ci)};$('bF').onclick=()=>{showFind=!showFind;showPic(c,ci)};
  document.querySelectorAll('[data-m]').forEach(b=>b.onclick=()=>{model=b.dataset.m;$('fModel').value=model;showPic(c,ci)});
  if(!D.single){$('tagAdd').onclick=()=>tagOp(c,p,$('tagNew').value,'add');
    document.querySelectorAll('[data-rm]').forEach(a=>a.onclick=e=>{e.preventDefault();const x=a.dataset.rm;tagOp(c,p,x,t.add.includes(x)?'clear':'remove')});
    document.querySelectorAll('[data-back]').forEach(a=>a.onclick=e=>{e.preventDefault();tagOp(c,p,a.dataset.back,'clear')})}
  const im=new Image();im.onload=()=>{drawBig(im,p);if(!D.files&&p.view&&p.full){const full=new Image();full.onload=()=>{if(cur===c&&c.pictures[ci]===p)drawZoom(full,p)};full.src=src(c,p.file)}};im.src=src(c,shown(p));scrollTo(0,0)}
function drawBig(im,p){const cv=$('cv');if(!cv)return;const g=cv.getContext('2d');g.drawImage(im,0,0,1920,1080);const r=model&&p.res[model]&&!p.res[model].old?p.res[model]:null,f=r&&r.find,tr=p.truth;
  if(showMarks)(p.lookalikes||[]).forEach(l=>{g.strokeStyle='#f0883e';g.lineWidth=4;g.beginPath();g.moveTo(l.x,l.y-20);g.lineTo(l.x+20,l.y);g.lineTo(l.x,l.y+20);g.lineTo(l.x-20,l.y);g.closePath();g.stroke();
    g.font='bold 26px system-ui';g.lineWidth=6;g.strokeStyle='#000';g.strokeText(l.what,l.x+24,l.y+30);g.fillStyle='#f0883e';g.fillText(l.what,l.x+24,l.y+30)});
  if(showTruth&&tr){g.strokeStyle='#3fb950';g.lineWidth=2;g.beginPath();g.arc(tr.x,tr.y,Math.max(26,(p.widthPx||0)+14),0,7);g.stroke()}
  if(showMarks)(p.otherBalls||[]).forEach(o=>{g.strokeStyle='#58a6ff';g.lineWidth=4;g.beginPath();g.arc(o.x,o.y,20,0,7);g.stroke();
    g.font='bold 26px system-ui';g.lineWidth=6;g.strokeStyle='#000';const w=o.what||'another ball';g.strokeText(w,o.x+24,o.y+30);g.fillStyle='#58a6ff';g.fillText(w,o.x+24,o.y+30)});
  if(showFind&&r)(r.otherFinds||[]).forEach(q=>{g.strokeStyle='#58a6ff';g.lineWidth=3;g.beginPath();g.moveTo(q.x-12,q.y-12);g.lineTo(q.x+12,q.y+12);g.moveTo(q.x+12,q.y-12);g.lineTo(q.x-12,q.y+12);g.stroke()});
  if(showFind&&r&&!r.old)(r.echoFinds||[]).forEach(q=>{g.strokeStyle='#d2a8ff';g.lineWidth=3;g.beginPath();g.moveTo(q.x-14,q.y-14);g.lineTo(q.x+14,q.y+14);g.moveTo(q.x+14,q.y-14);g.lineTo(q.x-14,q.y+14);g.stroke()});
  if(showFind&&r&&!f){const t=name(model)+': no find';g.font='bold 40px system-ui';g.lineWidth=8;g.strokeStyle='#000';g.strokeText(t,30,60);g.fillStyle='#ff4d4d';g.fillText(t,30,60)}
  if(showFind&&r)(r.falseFinds||[]).forEach(q=>{g.strokeStyle='#ff4d4d';g.lineWidth=3;g.beginPath();g.arc(q.x,q.y,14,0,7);g.stroke();
    g.font='bold 24px system-ui';g.lineWidth=5;g.strokeStyle='#000';const lb=q.value.toFixed(2)+(q.kind?' '+q.kind:'');g.strokeText(lb,q.x+18,q.y+26);g.fillStyle='#ff4d4d';g.fillText(lb,q.x+18,q.y+26)});
  const fc=r&&(r.state==='other'||r.otherFind)?'#58a6ff':'#ff4d4d';
  if(showFind&&f){g.strokeStyle=fc;g.lineWidth=4;g.beginPath();g.moveTo(f.x-16,f.y-16);g.lineTo(f.x+16,f.y+16);g.moveTo(f.x+16,f.y-16);g.lineTo(f.x-16,f.y+16);g.stroke();
    if(f.value!=null){g.font='bold 30px system-ui';g.lineWidth=6;g.strokeStyle='#000';g.strokeText(f.value.toFixed(2),f.x+22,f.y-20);g.fillStyle=fc;g.fillText(f.value.toFixed(2),f.x+22,f.y-20)}}
  drawZoom(im,p)}
function drawZoom(im,p){const cv=$('zm');if(!cv)return;const r=model&&p.res[model]&&!p.res[model].old?p.res[model]:null,f=r&&r.find,tr=p.truth;
  const lk=(p.lookalikes||[])[0],z=cv.getContext('2d'),c=tr||f||lk||{x:960,y:540},s=50,k=cv.width/(2*s),sx=im.naturalWidth/1920,sy=im.naturalHeight/1080;
  const zq=D.files&&(p.zooms||[]).find(q=>Math.abs(q.x-c.x)<1e-6&&Math.abs(q.y-c.y)<1e-6),zc=zq?D.files[zq.key]:null;
  if(zc&&im.dataset.zoom!=='1'){const zi=new Image();zi.dataset.zoom='1';zi.onload=()=>{if(cur&&cur.pictures[ci]===p)drawZoom(zi,p)};zi.src=zc;return}
  if(im.dataset.zoom==='1')z.drawImage(im,0,0,cv.width,cv.height);else z.drawImage(im,(c.x-s)*sx,(c.y-s)*sy,2*s*sx,2*s*sy,0,0,cv.width,cv.height);z.lineWidth=1.5;
  if(showTruth&&tr){z.strokeStyle='#3fb950';z.beginPath();z.arc((tr.x-c.x+s)*k,(tr.y-c.y+s)*k,Math.max(22,((p.widthPx||4)/2+4)*k),0,7);z.stroke()}
  if(showMarks)(p.lookalikes||[]).forEach(l=>{const x=(l.x-c.x+s)*k,y=(l.y-c.y+s)*k;z.strokeStyle='#f0883e';z.beginPath();z.moveTo(x,y-12);z.lineTo(x+12,y);z.lineTo(x,y+12);z.lineTo(x-12,y);z.closePath();z.stroke()});
  if(showFind&&f){const x=(f.x-c.x+s)*k,y=(f.y-c.y+s)*k;z.strokeStyle='#ff4d4d';z.beginPath();z.moveTo(x-14,y-14);z.lineTo(x-5,y-5);z.moveTo(x+5,y+5);z.lineTo(x+14,y+14);z.moveTo(x+14,y-14);z.lineTo(x+5,y-5);z.moveTo(x-5,y+5);z.lineTo(x-14,y+14);z.stroke()}}
function step(d){if(!cur)return;const n=ci+d;if(n<0||n>=cur.pictures.length)return;go('case/'+cur.folder+'/'+n)}
async function tagOp(c,p,tag,op){tag=(tag||'').trim();if(!tag)return;await post({case:c.folder,t:p.t,tag,op});showPic(c,ci)}
async function post(body){const r=await fetch('/review',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});D.review=await r.json();return D.review}
function showOwn(){$('count').textContent='';$('main').innerHTML=`<div class="bar"><button onclick="go('')">◀ All cases</button></div><h2>My own case</h2>
  <p class="note">A place where the ball is hard to see. It goes to the list of cases to make.</p>
  <p><input id="oMatch" placeholder="Match (player names)" style="width:100%"></p><p><input id="oTime" placeholder="Time in the video, for example 40:18" style="width:100%"></p>
  <p><textarea id="oText" placeholder="One sentence: what happens"></textarea></p><button id="oSave">Save</button> <span class="note" id="oMsg"></span>
  <div>${(((D.review||{}).own)||[]).map(o=>`<p class="note">${esc(o.match)} · ${esc(o.time)}: ${esc(o.text)}</p>`).join('')}</div>`;
  $('oSave').onclick=async()=>{const o={match:$('oMatch').value,time:$('oTime').value,text:$('oText').value};if(!o.text.trim()){$('oMsg').textContent='Write one sentence first.';return}
   await post({own:o});showOwn();$('oMsg').textContent='Saved'}}
function inPic(){return location.hash.startsWith('#case/')&&location.hash.split('/').length>2}
document.addEventListener('keydown',e=>{if(!inPic()||/TEXTAREA|INPUT/.test(e.target.tagName))return;if(e.key==='ArrowRight')step(1);else if(e.key==='ArrowLeft')step(-1);else if(e.key==='Escape')go('case/'+cur.folder)});
let tx=null;document.addEventListener('touchstart',e=>{tx=e.touches.length===1?[e.touches[0].clientX,e.touches[0].clientY]:null},{passive:true});
document.addEventListener('touchend',e=>{if(!tx||!inPic())return;const dx=e.changedTouches[0].clientX-tx[0],dy=e.changedTouches[0].clientY-tx[1];if(Math.abs(dx)>60&&Math.abs(dx)>2*Math.abs(dy))step(dx<0?1:-1);tx=null},{passive:true});
start();
</script></body></html>
"""


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("serve"); s.add_argument("root"); s.add_argument("--port", type=int, default=8797); s.add_argument("--no-browser", action="store_true")
    s.add_argument("--notice", default="", help="one line at the top of the page, for example about a known fault")
    s.add_argument("--no-png", action="store_true", help="act as if no 4K PNG file is there: the zoom picture comes from the piece")
    s.add_argument("--click", default="", help="the folder of the blind click page (ball_click.py build), served at /click")
    g = sub.add_parser("single"); g.add_argument("root"); g.add_argument("--out", required=True); g.add_argument("--cases", default="")
    g.add_argument("--width", type=int, default=960)
    g.add_argument("--side", type=int, default=400, help="width of the pictures before and after and of the reasons")
    g.add_argument("--no-png", action="store_true", help="act as if no 4K PNG file is there: the zoom cuts come from the piece")
    g.add_argument("--match", default="", help='only the cases of one match ("Oksana"), or all others ("!Oksana")')
    a = ap.parse_args()
    global NO_PNG
    NO_PNG = a.no_png
    if a.cmd == "serve":
        global NOTICE, CLICK
        NOTICE, CLICK = a.notice, a.click
        serve(a.root, a.port, not a.no_browser)
    else:
        single(a.root, a.out, [x for x in a.cases.split(",") if x] or None, a.width, a.side, a.match)


if __name__ == "__main__":
    main()
