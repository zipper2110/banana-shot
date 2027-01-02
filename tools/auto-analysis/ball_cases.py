"""Test layer 1a, the raw ball detection: runs ball models on a library of described cases and finds the reason of each miss.

A case is a folder with case.json and the judged pictures of one play (the form: FORMAT.md in the library folder).
  inputs   one time for each case: reads the video and saves the exact pictures that the model gets, <case>/input/.
           <frame>-035.png = the small picture of the app. <judged>-<place>-070.png = a cut of 512 x 288 around the ball
           from the picture at 2 times the size. After this step no video is read.
  run      a model on all cases -> <case>/results/<name>.json (the form: docstring of ball_case_page.py), and the changed
           pictures of the reason tests as jpg beside it.
  check    the values on the saved pictures against the finds that the app saved for the same pictures.
Three kinds of finds: the ball in play, another real ball ("otherBalls" of the picture: lying, in a hand, next court), no ball.
Only the last one is a wrong find.
The groups of the app: 3 pictures with a step of 2 at 60 fps (g, g+2, g+4). Each picture is in exactly one group.

A reason test changes one thing in all 3 pictures of the group and looks if the model sees the ball then:
  size        the small picture enlarged 2 times: a larger ball with no new detail
  detail      the cut from the sharper picture at 2 times the size: a larger ball with its real detail
  brightness  the ball 15 points brighter       darkness  the ball 15 points darker
  color       the color difference of the ball to its surroundings 2.5 times
  background  the same ball on a plain color: no racket, body, net or line near it
  detail+background  the two changes together. A reason only if no single change brings the ball back
Control of each test: the same change at a place with no ball. It must not give a find.
  proven      exactly one reason brings the ball back, clearly (0.1 over the limit), its control is quiet, the ball was
              changed in 2 or more of the 3 pictures, and all tests could be made
  likely      several do, or one of these conditions fails
  not known   none does, or the ball cannot be separated from its surroundings
"size" and "detail" are one step apart: detail is a reason only if size alone does not bring the ball back.

Usage:
  python ball_cases.py inputs <library> --matches <matches.json> [--cases a,b]
  python ball_cases.py run <library> --matches <matches.json> --name k1 --title "new model" --weights <file> --limit 0.46
         [--trained matchA,matchB] [--folds folds.json] [--cases a,b]
  python ball_cases.py check <library> --matches <matches.json> --weights <file> [--cases a,b]
  python ball_cases.py table <library> --matches <matches.json>
matches.json: {"<match>": {"folder": <detection folder with pts.npy and court.json>, "video": <file>, "grid": 0}}; grid = the
number of a first picture of a group, modulo 6. Without "folder" (the app never ran on it) the full picture is used. folds.json: {"<match>": <weights of a model that did not see this match>}.
"""
import argparse, glob, json, os, subprocess, sys

os.environ.setdefault("BALL_PASSES", "dim")
os.environ.setdefault("BALL_WEIGHTS", "ball_e38.pth")
import cv2
import numpy as np
import torch
import lab
import platform_cfg
import ball_wasb as B
import wasb_hrnet

LOW, TOL, HALF, CUT_W, CUT_H = 0.15, 6.0, 7, 512, 288     # TOL: 95 % of the correct finds are within 4 to 5 px of the truth
GRAY = np.array([0.299, 0.587, 0.114], np.float32)
SINGLE = ("size", "detail", "brightness", "darkness", "color", "background")
TESTS = SINGLE + ("detail+background",)
SAY = {"size": "The ball is too small for the model. It sees the ball when the same picture is enlarged 2 times.",
       "detail": "The small picture of the model loses the detail of the ball. It sees the ball in the sharper, larger picture.",
       "brightness": "The ball is not bright enough against its surroundings.",
       "darkness": "The ball is not dark enough against its surroundings.",
       "color": "The color of the ball is too near to the color of its surroundings.",
       "background": "The things around the ball hide it from the model. It sees the same ball on a plain background.",
       "detail+background": "Two things together: the small picture loses the detail of the ball, and the things around the ball hide it. One change alone does not help."}
CAPTION = {"size": "enlarged 2 times, no new detail", "detail": "enlarged 2 times, with the real detail", "brightness": "ball brighter",
           "darkness": "ball darker", "color": "stronger ball color", "background": "plain background", "detail+background": "2 times with the real detail, on a plain background"}


# ---------- the matches, the groups and the pictures of the app ----------
class Match:
    def __init__(self, name, d):
        self.name, self.video, self.grid = name, d["video"], d.get("grid", 0)
        self.folder, self.slots, self.pts = d["folder"], None, None
        r = subprocess.run([platform_cfg.tool("ffprobe"), "-v", "error", "-select_streams", "v:0", "-show_entries", "stream_side_data=rotation",
                            "-of", "csv=p=0"] + [d["video"]], capture_output=True, text=True).stdout.strip()
        self.turned = bool(r) and abs(round(float(r.split(",")[-1]))) == 180      # the app turns these pictures after the scale (rotation.py)
        self.full = not d["folder"] or not os.path.exists(d["folder"] + "/court.json")
        lab.MATCHES[name] = {"id": name, "video": d["video"]}
        old = lab.mdir
        lab.mdir = lambda m: d["folder"] if m == name else old(m)
        if not d["folder"] or not os.path.exists(d["folder"] + "/pts.npy"):
            return                                  # the app never ran on this match: the times come from the case
        self.pts = np.load(d["folder"] + "/pts.npy")
        f = d["folder"] + "/pts_video.npy"
        if os.path.exists(f):                       # uneven picture times: the app reads the video at 30 fps
            import ball_full
            self.pts = np.load(f)
            self.slots = ball_full.slot_frames(self.pts, len(np.load(d["folder"] + "/pts.npy")) // 2 + 1)

    def time(self, frame, c):
        """The time of a picture. Without times of the app: from the nearest picture of the case (60 pictures a second)."""
        if self.pts is not None:
            return float(self.pts[frame])
        q = min(c["pictures"], key=lambda q: abs(q["frame"] - frame))
        return float(q["t"]) + (frame - q["frame"]) / 60

    def box(self, scale):
        """x0, y0, width, height, full width, full height of the court region; the full picture if the court is not known."""
        if self.full:
            w, h = int(1920 * scale), int(1080 * scale)
            return 0, 0, w // 2 * 2, h // 2 * 2, w, h
        return B.crop_box(self.name, scale, True)

    def group(self, p):
        """The 3 pictures of the group of picture p, and the place of p in it."""
        if self.slots is None:
            g = (p - self.grid) // 6 * 6 + self.grid
            first = g + (p - g) % 2
            return [first, first + 2, first + 4], (p - first) // 2
        k = int(np.searchsorted(self.slots, p))
        if k >= len(self.slots) or self.slots[k] != p:
            return None, None                       # the app does not read this picture
        g = k // 3 * 3
        return [int(v) for v in self.slots[g:g + 3]], k - g


def read(m, start, n, boxes):
    """n pictures from the one at the time `start`, each as one list of cuts; the same chain as ball_wasb.frames."""
    w, h = max(b[2] for b in boxes), sum(b[3] for b in boxes)
    vf = "split=%d" % len(boxes) + "".join("[a%d]" % i for i in range(len(boxes))) + ";"
    for i, (x, y, cw, ch, fw, fh) in enumerate(boxes):
        vf += ("[a%d]scale_cuda=%d:%d:format=nv12,hwdownload,format=nv12%s,crop=%d:%d:%d:%d,format=rgb24,pad=%d:%d:0:0[b%d];"
               % (i, fw, fh, ",hflip,vflip" if m.turned else "", cw, ch, x, y, w, ch, i))
    vf += "".join("[b%d]" % i for i in range(len(boxes))) + ("vstack=%d" % len(boxes) if len(boxes) > 1 else "null")
    out = subprocess.run([platform_cfg.tool("ffmpeg"), "-v", "error", "-hwaccel", "cuda", "-hwaccel_output_format", "cuda",
                          "-ss", "%.4f" % max(0.0, start - 0.004), "-i", m.video, "-filter_complex", vf,
                          "-frames:v", str(n), "-fps_mode", "passthrough", "-f", "rawvideo", "-"], capture_output=True).stdout
    a = np.frombuffer(out, np.uint8)
    if len(a) != n * w * h * 3:
        raise RuntimeError("pictures are missing: %s from %.3f s" % (m.name, start))
    res = []
    for f in a.reshape(n, h, w, 3):
        y, q = 0, []
        for b in boxes:
            q.append(f[y:y + b[3], :b[2]])
            y += b[3]
        res.append(q)
    return res


def png(path, rgb=None):
    if rgb is None:
        a = cv2.imread(path)
        if a is None:
            raise RuntimeError("no picture " + path)
        return cv2.cvtColor(a, cv2.COLOR_BGR2RGB)
    cv2.imwrite(path, cv2.cvtColor(rgb, cv2.COLOR_RGB2BGR))


def center(pic):
    """The place of the large cut: the true ball, else the first thing that looks like a ball, else the middle."""
    t = pic.get("truth") or (pic.get("lookalikes") or [None])[0] or {"x": 960, "y": 400}
    return float(t["x"]), float(t["y"])


VERSION = 2                                         # of the inputs


def state(c):
    """What the inputs depend on. If the case changes, the inputs are made again."""
    return [VERSION] + [[p["frame"], list(center(p))] for p in c["pictures"] if p.get("role", "judged") == "judged"]


def ready(root, c):
    f = os.path.join(root, c["folder"], "input", "input.json")
    return os.path.exists(f) and json.load(open(f)).get("state") == state(c)


def make_inputs(root, c, m):
    d = os.path.join(root, c["folder"], "input")
    os.makedirs(d, exist_ok=True)
    info = {"match": c["match"], "state": state(c), "groups": {}}
    small = m.box(0.35)
    for pic in c["pictures"]:
        if pic.get("role", "judged") != "judged":
            continue
        p = int(pic["frame"])
        group, place = m.group(p)
        if group is None:
            info["groups"][str(p)] = None
            continue
        x0, y0, cw, ch, fw, fh = m.box(0.7)
        x, y = center(pic)
        a = x0 + int(np.clip(x * 0.7 - x0 - CUT_W / 2, 0, max(0, cw - CUT_W))) // 2 * 2
        b = y0 + int(np.clip(y * 0.7 - y0 - CUT_H / 2, 0, max(0, ch - CUT_H))) // 2 * 2
        fr = read(m, m.time(group[0], c), group[-1] - group[0] + 1, [small, (a, b, CUT_W, CUT_H, fw, fh)])
        whole = cv2.imread(os.path.join(root, c["folder"], pic.get("file") or "p%d.png" % p))
        if whole is not None:                       # a guard: the same picture as the one that the person sees?
            e = cv2.resize(whole, small[4:], interpolation=cv2.INTER_AREA)[small[1]:small[1] + small[3], small[0]:small[0] + small[2], ::-1]
            e = float(np.abs(e.astype(np.float32) - fr[p - group[0]][0]).mean())
            if e > 15:
                raise RuntimeError("%s %d: the input is not the picture of the case (difference %.0f)" % (c["folder"], p, e))
        for k, g in enumerate(group):
            png("%s/%d-035.png" % (d, g), fr[g - group[0]][0])
            png("%s/%d-%d-070.png" % (d, p, k), fr[g - group[0]][1])
        info["groups"][str(p)] = {"pictures": group, "place": place, "small": [small[0], small[1]], "cut": [a, b]}
    json.dump(info, open(d + "/input.json", "w"), indent=1)
    return len(info["groups"])


# ---------- the model ----------
class Model:
    def __init__(self, weights):
        self.net = platform_cfg.fp(platform_cfg.to_device(wasb_hrnet.load(weights)))
        self.net.eval()
        self.mean = platform_cfg.fp(platform_cfg.to_device(torch.tensor(B.MEAN).view(1, 3, 1, 1)))
        self.std = platform_cfg.fp(platform_cfg.to_device(torch.tensor(B.STD).view(1, 3, 1, 1)))

    def finds(self, x, place, ox, oy, scale):
        """x: 3 pictures, h, w, 3 (0..1). All finds over LOW in the picture at `place`, the two passes of the app (picture and
        dim) together: [x, y, value] in px of a 1920 x 1080 picture, the strongest first."""
        t = platform_cfg.fp(platform_cfg.to_device(torch.from_numpy(np.ascontiguousarray(x, np.float32)).permute(0, 3, 1, 2)))
        h, w = t.shape[2:]
        out = []
        for q in (t, B.dim(t)):
            z = torch.nn.functional.pad((q - self.mean) / self.std, (0, -w % 32, 0, -h % 32), mode="replicate")
            with torch.no_grad():
                hm = torch.sigmoid(self.net(z.reshape(1, 9, *z.shape[2:]))).float()[0, place, :h, :w].cpu().numpy()
            for f in B.blobs(hm) + weak(hm):
                out.append([(f[0] + ox) / scale, (f[1] + oy) / scale, f[3]])
        out.sort(key=lambda f: -f[2])
        keep = []
        for f in out:
            if all(np.hypot(f[0] - k[0], f[1] - k[1]) > 12 for k in keep):
                keep.append(f)
        return keep


def weak(hm):
    """The places between LOW and 0.5, each with its own peak."""
    n, l, st, _ = cv2.connectedComponentsWithStats((hm > LOW).astype(np.uint8), connectivity=8)
    out = []
    for i in range(1, n):
        x, y, w, h, _ = st[i]
        s = hm[y:y + h, x:x + w] * (l[y:y + h, x:x + w] == i)
        if s.max() <= 0.5:
            yy, xx = np.mgrid[0:h, 0:w]
            out.append((x + float((xx * s).sum() / s.sum()), y + float((yy * s).sum() / s.sum()), float(s.sum()), float(s.max())))
    return out


# ---------- the changes of the pictures ----------
def share(img, px, py, s=1):
    """The ball share (0..1) of each pixel around (px, py), and the color of the surroundings. None: no clear ball."""
    cx, cy = int(round(px)), int(round(py))
    half, z0 = HALF * s, s
    q = img[max(0, cy - half):cy + half + 1, max(0, cx - half):cx + half + 1]
    if q.shape[:2] != (2 * half + 1, 2 * half + 1):
        return None
    yy, xx = np.mgrid[-half:half + 1, -half:half + 1]
    r = np.hypot(xx - (px - cx), yy - (py - cy))
    ring = (r >= 5 * z0) & (r <= 7.5 * z0)
    wall = np.median(q[ring], 0)
    v = q - wall
    d = np.abs(v).max(2)
    noise = float(np.median(d[ring]))
    z = np.where(r <= 2.0 * z0, d, 0)
    k = int(z.argmax())
    top = float(z.flat[k])
    if top < max(3 * noise, 0.06):
        return None
    ky, kx = np.unravel_index(k, z.shape)
    lo = max(1.5 * noise, 0.08 * top)
    s = np.clip((d - lo) / (0.9 * top - lo), 0, 1) * np.clip(4.5 * z0 - np.hypot(xx - xx[ky, kx], yy - yy[ky, kx]), 0, 1)
    b = v[ky, kx]
    cos = (v @ b) / (np.linalg.norm(v, axis=2) * np.linalg.norm(b) + 1e-6)
    s = s * np.clip((cos - 0.6) / 0.3, 0, 1)
    _, l = cv2.connectedComponents((s > 0).astype(np.uint8), connectivity=4)
    s = np.where(l == l.flat[k], s, 0).astype(np.float32)
    if r[s > 0.5].max() > 3.5 * z0:                      # a leg, a line or a racket came along: this is not only the ball
        return None
    return s, wall.astype(np.float32)


def paint(x, places, kind, ball=True, s=1):
    """A copy of the 3 small pictures with the change at the places (px of the small picture; None = no change there).
    s: 1 for the small picture, 2 for the large cut. ball=False: the control, the same change with no ball (the places are beside the ball). None: cannot be made."""
    y, h, w = x.copy(), x.shape[1], x.shape[2]
    yy, xx = np.mgrid[0:h, 0:w]
    done, half = 0, HALF * s
    for j, p in enumerate(places):
        if p is None:
            continue
        d = np.hypot(xx - p[0], yy - p[1])
        disk = np.clip(2.5 * s - d, 0, 1)[..., None]
        cx, cy = int(round(p[0])), int(round(p[1]))
        sl = (slice(cy - half, cy + half + 1), slice(cx - half, cx + half + 1))
        sh = share(x[j], *p, s) if ball else None
        if ball:                                    # only the pixels of the ball change, not the wall around it
            if sh is None:
                return None
            disk = np.zeros((h, w, 1), np.float32)
            disk[sl] = sh[0][..., None]
        ring = (d >= 5 * s) & (d <= 7.5 * s)
        wall = np.median(x[j][ring], 0)
        if kind in ("brightness", "darkness"):
            y[j] = np.clip(x[j] + (0.15 if kind == "brightness" else -0.15) * disk, 0, 1)
        elif kind == "color":
            v = x[j] - wall
            y[j] = np.clip(x[j] + 1.5 * disk * (v - (v @ GRAY)[..., None]), 0, 1)
        else:                                       # background: a plain disk of 14 px, with a soft border of 4 px
            far = (d >= 14 * s) & (d <= 24 * s)
            plain = np.median(x[j][far], 0)
            a = np.clip((18 * s - d) / (4 * s), 0, 1)[..., None]
            new = x[j] * (1 - a) + plain * a
            if ball:
                q = sh[0][..., None]
                new[sl] = np.where(q > 0, np.clip(x[j][sl] + (1 - q) * (plain - sh[1]), 0, 1), new[sl])
            y[j] = new
        done += 1
    return y if done else None


def places_of(model, c, pic, group, place, x, small):
    """The ball in the 3 pictures of the group: the truth, else a line between two judged pictures, else the best find near it."""
    T = {int(q["frame"]): (q["truth"]["x"], q["truth"]["y"]) for q in c["pictures"] if q.get("truth")}
    me, out = T[int(pic["frame"])], []
    for k, g in enumerate(group):
        if g in T:
            out.append(T[g])
            continue
        a, b = [f for f in T if f < g and g - f <= 8], [f for f in T if f > g and f - g <= 8]
        if a and b:
            a, b = max(a), min(b)
            r = (g - a) / (b - a)
            out.append(tuple(T[a][i] * (1 - r) + T[b][i] * r for i in (0, 1)))
            continue
        f = [f for f in model.finds(x, k, *small, 0.35) if np.hypot(f[0] - me[0], f[1] - me[1]) < 90 and f[2] > 0.3]
        out.append((f[0][0], f[0][1]) if f else None)
    return [None if p is None else (p[0] * 0.35 - small[0], p[1] * 0.35 - small[1]) for p in out]


def width(img, px, py):
    """The width of the ball in px of a 1920 x 1080 picture, from the large cut. 0: not clear."""
    cx, cy, R = int(round(px)), int(round(py)), 24
    q = img[max(0, cy - R):cy + R + 1, max(0, cx - R):cx + R + 1].astype(np.float32)
    if q.shape[:2] != (2 * R + 1, 2 * R + 1):
        return 0.0
    yy, xx = np.mgrid[-R:R + 1, -R:R + 1]
    r = np.hypot(xx, yy)
    ball, wall = np.median(q[r <= 1.5], 0), np.median(q[(r >= 16) & (r <= 22)], 0)
    if np.abs(ball - wall).max() < 20:
        return 0.0
    near_ball = np.linalg.norm(q - ball, axis=2) < np.linalg.norm(q - wall, axis=2)
    _, l, st, _ = cv2.connectedComponentsWithStats(near_ball.astype(np.uint8), connectivity=4)
    _, _, w, h, area = st[l[R, R]]
    round_ = max(w, h) <= 1.5 * min(w, h) + 1 and area >= 0.6 * w * h     # else a racket, a line or a body came along
    return 2 * float(np.sqrt(area / np.pi)) / 0.7 if near_ball[R, R] and round_ and max(w, h) <= 21 else 0.0


def widths(root, c):
    """frame -> ball width. Where the ball touches a racket or a line, the median of the other pictures of the case."""
    if "widths" not in c:
        d = os.path.join(root, c["folder"], "input")
        g, w = json.load(open(d + "/input.json"))["groups"], {}
        for q in c["pictures"]:
            e, t = g.get(str(q["frame"])), q.get("truth")
            if e and t and q.get("role", "judged") == "judged":
                w[q["frame"]] = width(png("%s/%s-%d-070.png" % (d, q["frame"], e["place"])), t["x"] * 0.7 - e["cut"][0], t["y"] * 0.7 - e["cut"][1])
        known = [v for v in w.values() if v]
        c["widths"] = {f: v or (float(np.median(known)) if known else 0.0) for f, v in w.items()}
    return c["widths"]


# ---------- one judged picture ----------
def near(finds, x, y, tol):
    return max([f[2] for f in finds if np.hypot(f[0] - x, f[1] - y) <= tol], default=0.0)


def view(x, px, py, mark=True):
    """A cut of 60 x 45 px of the small picture, 8 times larger, for the page."""
    z = cv2.getRectSubPix((x * 255).round().astype(np.uint8)[:, :, ::-1].copy(), (60, 45), (float(px), float(py)))
    return cv2.resize(z, (480, 360), interpolation=cv2.INTER_NEAREST)


def judge(model, root, c, pic, g, limit, name):
    d = os.path.join(root, c["folder"])
    group, place, small, cut = g["pictures"], g["place"], g["small"], g["cut"]
    x = np.stack([png("%s/input/%d-035.png" % (d, f)) for f in group]).astype(np.float32) / 255
    finds = model.finds(x, place, *small, 0.35)
    r = {"t": pic["t"], "frame": pic["frame"], "limit": limit, "reason": None, "otherBallsKnown": "otherBalls" in pic}
    over, others = [f for f in finds if f[2] > limit], pic.get("otherBalls") or []
    real = lambda f: any(np.hypot(f[0] - o["x"], f[1] - o["y"]) <= max(8.0, float(o.get("size") or 0)) for o in others)
    asd = lambda f: {"x": round(float(f[0]), 1), "y": round(float(f[1]), 1), "value": round(float(f[2]), 3)}
    tr = pic.get("truth")
    if tr is None:
        no = [f for f in over if not real(f)]
        r.update(find=asd(no[0]) if no else None, seen=not no, falseFinds=[asd(f) for f in no], otherFinds=[asd(f) for f in over if real(f)])
        return r
    size = float(tr.get("size") or 0) or widths(root, c).get(pic["frame"], 0.0)
    tol = max(TOL, size / 2 + 3)                    # the find is on the ball (3 px for the noise of a correct find)
    r.update(ballWidth=round(size, 1), seenWithin=round(tol, 1))
    hit = [f for f in over if np.hypot(f[0] - tr["x"], f[1] - tr["y"]) <= tol]
    r.update(find=asd(hit[0]) if hit else None, seen=bool(hit), valueAtBall=round(near(finds, tr["x"], tr["y"], tol), 3),
             falseFinds=[asd(f) for f in over if np.hypot(f[0] - tr["x"], f[1] - tr["y"]) > tol and not real(f)],
             otherFinds=[asd(f) for f in over if np.hypot(f[0] - tr["x"], f[1] - tr["y"]) > tol and real(f)])
    if hit:
        return r
    # the reason tests
    P = places_of(model, c, pic, group, place, x, small)
    px, py = P[place]
    h, w = x.shape[1:3]
    off = None
    for a in np.arange(0, 2 * np.pi, np.pi / 6):    # the place of the control: 30 px beside the ball, where the model sees nothing
        o = (30 * np.cos(a), 30 * np.sin(a))
        q = ((px + o[0] + small[0]) / 0.35, (py + o[1] + small[1]) / 0.35)
        if all(p is None or (20 < p[0] + o[0] < w - 20 and 20 < p[1] + o[1] < h - 20) for p in P) and near(finds, *q, 35) < LOW:
            off = o
            break
    tests, pics = [], [("as the model gets it", view(x[place], px, py), r["valueAtBall"])]
    for kind in TESTS:
        if kind in ("size", "detail"):
            if kind == "size":
                a = int(np.clip(px - CUT_W / 4, 0, w - CUT_W // 2))
                b = int(np.clip(py - CUT_H / 4, 0, h - CUT_H // 2))
                z = np.stack([cv2.resize(q[b:b + CUT_H // 2, a:a + CUT_W // 2], (CUT_W, CUT_H), interpolation=cv2.INTER_CUBIC) for q in x]).clip(0, 1)
                ox, oy = 2 * (a + small[0]) + 0.5, 2 * (b + small[1]) + 0.5
            else:
                z = np.stack([png("%s/input/%s-%d-070.png" % (d, pic["frame"], k)) for k in range(3)]).astype(np.float32) / 255
                ox, oy = cut
            f = model.finds(z, place, ox, oy, 0.7)
            value = near(f, tr["x"], tr["y"], tol)
            control = max([q[2] for q in f if np.hypot(q[0] - tr["x"], q[1] - tr["y"]) > 40], default=0.0)
            im = cv2.resize(cv2.getRectSubPix((z[place] * 255).round().astype(np.uint8)[:, :, ::-1].copy(), (120, 90),
                                              (float(tr["x"] * 0.7 - ox), float(tr["y"] * 0.7 - oy))), (480, 360), interpolation=cv2.INTER_NEAREST)
        elif kind == "detail+background":
            z = np.stack([png("%s/input/%s-%d-070.png" % (d, pic["frame"], k)) for k in range(3)]).astype(np.float32) / 255
            Q = [None if p is None else (2 * (p[0] + small[0]) - cut[0], 2 * (p[1] + small[1]) - cut[1]) for p in P]
            inside = all(q is None or (48 < q[0] < CUT_W - 48 and 48 < q[1] < CUT_H - 48) for q in Q)
            e = None
            if inside and off is not None:
                O = [None if q is None else (q[0] + 2 * off[0], q[1] + 2 * off[1]) for q in Q]
                if all(q is None or (48 < q[0] < CUT_W - 48 and 48 < q[1] < CUT_H - 48) for q in O):
                    e = paint(z, O, "background", ball=False, s=2)
            z = paint(z, Q, "background", s=2) if inside else None
            if z is None:
                tests.append({"what": kind, "value": None, "control": None})
                continue
            value = near(model.finds(z, place, *cut, 0.7), tr["x"], tr["y"], tol)
            control = None if e is None else near(model.finds(e, place, *cut, 0.7), (px + off[0] + small[0]) / 0.35, (py + off[1] + small[1]) / 0.35, 35)
            im = cv2.resize(cv2.getRectSubPix((z[place] * 255).round().astype(np.uint8)[:, :, ::-1].copy(), (120, 90),
                                              (float(Q[place][0]), float(Q[place][1]))), (480, 360), interpolation=cv2.INTER_NEAREST)
        else:
            z = paint(x, P, kind)
            if z is None:
                tests.append({"what": kind, "value": None, "control": None})
                continue
            value = near(model.finds(z, place, *small, 0.35), tr["x"], tr["y"], tol)
            control = None
            if off is not None:
                e = paint(x, [None if p is None else (p[0] + off[0], p[1] + off[1]) for p in P], kind, ball=False)
                control = near(model.finds(e, place, *small, 0.35), (px + off[0] + small[0]) / 0.35, (py + off[1] + small[1]) / 0.35, 35)
            im = view(z[place], px, py)
        tests.append({"what": kind, "value": round(value, 3), "control": None if control is None else round(control, 3)})
        pics.append((CAPTION[kind], im, value))
    r["reason"] = reason(tests, limit, sum(p is not None for p in P))
    r["reason"].update(tests=tests, placesKnown=sum(p is not None for p in P), pictures=[])
    for i, (cap, im, v) in enumerate(pics):
        f = "%s-%s-%d.jpg" % (name, pic["frame"], i)
        cv2.imwrite("%s/results/%s" % (d, f), im, [cv2.IMWRITE_JPEG_QUALITY, 95])
        r["reason"]["pictures"].append({"file": f, "caption": "%s: %.2f%s" % (cap, v, " (seen)" if v > limit else "")})
    return r


def reason(tests, limit, known):
    V = {t["what"]: t for t in tests}
    back = [k for k in TESTS if V[k]["value"] is not None and V[k]["value"] > limit]
    if "size" in back and "detail" in back:
        back.remove("detail")                       # size alone is enough
    if "detail+background" in back and len(back) > 1:
        back.remove("detail+background")
    if not back:
        return {"text": "Not known: no change brings the ball back." + (" The ball could not be separated from its surroundings, so only the larger picture was tried." if V["color"]["value"] is None else ""), "kind": None, "proof": "not known", "sure": 0.0}
    quiet = [k for k in back if V[k]["control"] is not None and V[k]["control"] <= limit]
    main = max(quiet or back, key=lambda k: V[k]["value"])
    full = all(V[k]["value"] is not None for k in SINGLE)
    clear = V[main]["value"] >= limit + 0.1 and (known >= 2 or main in ("size", "detail"))
    if len(back) == 1 and quiet and clear and full:
        return {"text": SAY[main], "kind": main, "proof": "proven", "sure": 0.9}
    others = [CAPTION[k] for k in back if k != main]
    text = SAY[main] + (" These changes bring it back too: %s." % ", ".join(others) if others else "")
    if len(back) == 1 and quiet and not clear:
        text += " The effect is small, or the ball was changed in only one of the 3 pictures, so this is not sure."
    if not full:
        text += " The ball could not be separated from its surroundings, so the other changes were not tried."
    if main not in quiet:
        text += " But the same change with no ball gives a find too, so this is not sure."
    return {"text": text, "kind": main, "proof": "likely", "sure": 0.6 if quiet else 0.3}


# ---------- the commands ----------
def library(root, only):
    out = []
    for f in sorted(glob.glob(os.path.join(root, "*", "case.json"))):
        c = json.load(open(f, encoding="utf-8"))
        c["folder"] = os.path.basename(os.path.dirname(f))
        if not only or c["folder"] in only:
            out.append(c)
    return out


def summary(P, truth):
    ball = [r for r, t in zip(P, truth) if t]
    false = sum(len(r["falseFinds"]) for r in P)
    s = []
    if ball:
        n = sum(r["seen"] for r in ball)
        kinds = [r["reason"]["kind"] for r in ball if r["reason"]]
        s.append("The model sees the ball in %d of %d pictures." % (n, len(ball)))
        if kinds:
            main = max(set(kinds), key=kinds.count)
            s.append("Main reason of the misses: %s (%d of %d)." % (CAPTION[main] + " helps" if main else "not known", kinds.count(main), len(kinds)))
    if len(ball) < len(P):
        q = [r for r, t in zip(P, truth) if not t]
        s.append("No ball in %d pictures; the model calls something a ball in %d of them." % (len(q), sum(bool(r["falseFinds"]) for r in q)))
    if false:
        s.append("Finds with no ball: %d." % false)
    other = sum(len(r["otherFinds"]) for r in P)
    if other:
        s.append("Finds of another real ball: %d (not a fault)." % other)
    if not all(r["otherBallsKnown"] for r in P):
        s.append("The other real balls are not listed yet, so a find with no ball can be a real ball.")
    return " ".join(s)


def run(A, C):
    model, folds, loaded = Model(A.weights), json.load(open(A.folds)) if A.folds else {}, {}
    for c in C:
        f = os.path.join(A.library, c["folder"], "input", "input.json")
        if not ready(A.library, c):
            print(c["folder"], "no inputs, or the case changed: run inputs again")
            continue
        G = json.load(open(f))["groups"]
        J = [p for p in c["pictures"] if p.get("role", "judged") == "judged" and G.get(str(p["frame"]))]
        os.makedirs(os.path.join(A.library, c["folder"], "results"), exist_ok=True)
        R = [judge(model, A.library, c, p, G[str(p["frame"])], A.limit, A.name) for p in J]
        trained = c["match"] in (A.trained or "").split(",")
        o = {"model": A.name, "name": A.title, "limit": A.limit, "trained": trained,
             "summary": summary(R, [p.get("truth") for p in J]) + (" This match was in the training of this model." if trained else ""), "pictures": R}
        if trained and c["match"] in folds:
            if c["match"] not in loaded:
                loaded[c["match"]] = Model(folds[c["match"]])
            o["fold"] = [judge(loaded[c["match"]], A.library, c, p, G[str(p["frame"])], A.limit, A.name + "-fold") for p in J]
        json.dump(o, open(os.path.join(A.library, c["folder"], "results", A.name + ".json"), "w", encoding="utf-8"), indent=1)
        print(c["folder"], "|", o["summary"], flush=True)


def check(A, C, M):
    """The strong finds on the saved pictures against the finds that the app saved (wasb_*_s0.35_ball_e38_dim_*.npy; an older file is from another model)."""
    model, n, same, worst = Model(A.weights), 0, 0, 0.0
    for c in C:
        f = os.path.join(A.library, c["folder"], "input", "input.json")
        m = M[c["match"]]
        S = sorted(glob.glob(str(m.folder) + "/wasb_*_s0.35_ball_e38_dim_*_k2.npy"))
        if not os.path.exists(f) or not S:
            print(c["folder"], "no saved finds to compare")
            continue
        start = float(os.path.basename(S[0]).split("_")[1])           # the saved finds count the pictures from the start of the range
        base = int(np.searchsorted(m.pts, start - 1e-6)) if start > 0 else 0
        S = np.load(S[0])
        for p, g in json.load(open(f))["groups"].items():
            if not g:
                continue
            x = np.stack([png("%s/%s/input/%d-035.png" % (A.library, c["folder"], q)) for q in g["pictures"]]).astype(np.float32) / 255
            mine = [q for q in model.finds(x, g["place"], *g["small"], 0.35) if q[2] > 0.5]
            slot = int(p) - base if m.slots is None else 2 * int(np.searchsorted(m.slots, int(p)))
            app = S[S[:, 0] == slot]
            ok = len(mine) > 0 or len(app) == 0
            for q in mine:
                e = app[np.hypot(app[:, 1] - q[0], app[:, 2] - q[1]) <= 3] if len(app) else []
                ok &= len(e) > 0
                if len(e):
                    worst = max(worst, float(np.abs(e[:, 4] - q[2]).min()) if app.shape[1] > 4 else 0.0)
            n, same = n + 1, same + bool(ok)
            if not ok:
                print("  differs:", c["folder"], p, "here", [[round(float(v), 2) for v in q] for q in mine], "app", app[:, 1:5].round(2).tolist())
    print("CHECK: %d of %d pictures have the finds of the app; largest difference of a value %.3f" % (same, n, worst))


def table(A, C):
    """For each tag: in how many judged pictures with a ball each model sees it. A tag is what a person sees, not a reason."""
    T, names = {}, set()
    for c in C:
        tags = {p["frame"]: (p.get("tags") or ["no tag"]) for p in c["pictures"] if p.get("truth")}
        for f in glob.glob(os.path.join(A.library, c["folder"], "results", "*.json")):
            o = json.load(open(f, encoding="utf-8"))
            names.add(o["model"])
            for r in o["pictures"]:
                for t in tags.get(r["frame"], []) + (["ALL"] if r["frame"] in tags else []):
                    q = T.setdefault(t, {}).setdefault(o["model"], [0, 0])
                    q[0] += r["seen"]
                    q[1] += 1
    names = sorted(names)
    print("%-16s" % "tag", *("%-10s" % n for n in names))
    for t in sorted(T, key=lambda t: (t == "ALL", t)):
        print("%-16s" % t, *("%-10s" % ("%d of %d" % tuple(T[t].get(n, [0, 0]))) for n in names))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("command", choices=("inputs", "run", "check", "table"))
    ap.add_argument("library")
    ap.add_argument("--matches", required=True)
    ap.add_argument("--cases", default="")
    ap.add_argument("--weights")
    ap.add_argument("--limit", type=float, default=0.5)
    ap.add_argument("--name", default="model")
    ap.add_argument("--title", default="")
    ap.add_argument("--trained", default="")
    ap.add_argument("--folds")
    A = ap.parse_args()
    C = library(A.library, [q for q in A.cases.split(",") if q])
    D = json.load(open(A.matches, encoding="utf-8"))
    M = {n: Match(n, D[n]) for n in {c["match"] for c in C} if n in D}
    for c in [c for c in C if c["match"] not in M]:
        print(c["folder"], "unknown match", c["match"])
    C = [c for c in C if c["match"] in M]
    if A.command == "inputs":
        for c in C:
            if ready(A.library, c):
                continue
            print(c["folder"], "pictures with inputs:", make_inputs(A.library, c, M[c["match"]]), flush=True)
    elif A.command == "run":
        run(A, C)
    elif A.command == "table":
        table(A, C)
    else:
        check(A, C, M)


if __name__ == "__main__":
    main()
