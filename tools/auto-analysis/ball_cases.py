"""Test layer 1a, the raw ball detection: runs ball models on a library of described cases and finds the reason of each miss.

A case is a folder with case.json and the judged pictures of one play (the form: FORMAT.md in the library folder).
  inputs   one time for each case: reads the piece of the case (the video only if the case has no piece) and saves the exact pictures that the model gets, <case>/input/.
           <frame>-035.png = the small picture of the app. <judged>-<place>-070.png = a cut of 512 x 288 around the ball
           from the picture at 2 times the size. After this step no video is read.
  run      a model on all cases -> <case>/results/<name>.json (the form: docstring of ball_case_page.py), and the changed
           pictures of the reason tests as jpg beside it.
  check    the values on the saved pictures against the finds that the app saved for the same pictures.
Four kinds of finds: the ball in play, another real ball ("otherBalls" of the picture: lying, in a hand, next court), the right
ball in the wrong picture ("echoFinds": the place of the ball in another picture of the same group), no ball ("falseFinds").
A find with no ball counts as proven only after a person looked at it: input/looked.json of the case has the place and the kind
("racket", "hand" ...; "real ball" = a real ball that the case does not list, so the find is not wrong). Other finds have the kind
null = "not looked at", and the totals show them apart. sheet makes the pictures to look at, looked saves what the person saw.

The groups of the app: 3 pictures with a step of 2 at 60 fps (g, g+2, g+4). Each picture is in exactly one group.

A reason test changes one thing in all 3 pictures of the group and looks if the model sees the ball then:
  size        the small picture enlarged 2 times: a larger ball with no new detail
  detail      the cut from the sharper picture at 2 times the size: a larger ball with its real detail
  cut         only the same cut, not enlarged. If this brings the ball back, the size is not the reason
  brightness  the ball 15 points brighter       darkness  the ball 15 points darker
  color       the color difference of the ball to its surroundings 2.5 times
  background  the same ball on a plain color, the same in the 3 pictures: no racket, body, net or line near it
  detail+background  the two changes together. A reason only if no single change brings the ball back
Controls (they must not give a find): brightness, darkness, color = exactly the same change of the pixels at up to 4 empty places
beside the ball; background = the same plain disk at the same place, with the ball removed, and a second control that MUST give a
find: a clear known ball on that disk ("known"). If the model does not see it, the test is not valid and is no answer; the cuts = the strongest find far
from the ball that is not a real ball.
If the pixels of the ball cannot be separated (something touches it, or the contrast is low), a round disk of the ball width
is changed in place of them ("mask": "disk").
A change whose control gives a find too has no information: it is never the reason.
  proven      exactly one change brings the ball back, clearly (0.1 over the limit), its control is quiet, the ball was changed
              in 2 or more of the 3 pictures, all single tests could be made and are valid, and no disk was used beside a thing that touches the ball
  likely      several do, or one of these conditions fails (also: another change brings it back too, but its control fails)
  not known   none does with a quiet control, or only the larger pictures could be tried
"size" and "detail" are one step apart: detail is a reason only if size alone (with a quiet control) does not bring the ball back.
A result keeps the part of the case that it used. If the case changed after the run, the result is old: table does not count it.

Usage:
  python ball_cases.py inputs <library> --matches <matches.json> [--cases a,b]
  python ball_cases.py run <library> --matches <matches.json> --name k1 --title "new model" --weights <file> --limit 0.46
         [--trained matchA,matchB] [--folds folds.json] [--cases a,b] [--only-old] [--far]
  python ball_cases.py check <library> --matches <matches.json> --weights <file> [--cases a,b]
  python ball_cases.py table <library> --matches <matches.json>
  python ball_cases.py reasons <library> --matches <matches.json>      (judges the saved values again, no model)
  python ball_cases.py sheet <library> --matches <matches.json> --out <folder>       (the finds that nobody looked at, no model names)
  python ball_cases.py looked <library> --matches <matches.json> --out <folder> --by <who>     (reads kinds.json of that folder: {"racket": [0, 4], ...})
matches.json: {"<match>": {"folder": <detection folder with pts.npy and court.json>, "video": <file>, "grid": 0}}; --far (run): the model also looks at the far part of the court at 2 times the size (ball_far.far_box, one pass, the same limit). Its
finds are added to the normal finds; of two finds within 12 px the stronger one stays. The pictures come from the 4K pictures of the case.
A match with no known court has no far part; "court": <folder with court.json> in matches.json gives a court for the far part only, and the normal look does not change. "part": "ordinary" in case.json = a random moment of play; the
table shows the two parts apart. "piece" and "pieceFirst" in case.json: the 4K pictures come from a short copy of the video, not from PNG files. --results <folder>: a try goes to <case>/<folder>/ and not to <case>/results/, so the page does not change.
grid = the
number of a first picture of a group, modulo 6. Without "folder" (the app never ran on it) the full picture is used. folds.json: {"<match>": <weights of a model that did not see this match>}.
"""
import argparse, collections, glob, hashlib, json, os, subprocess, sys

os.environ.setdefault("BALL_PASSES", "dim")
os.environ.setdefault("BALL_WEIGHTS", "ball_e38.pth")
import cv2
import numpy as np
import torch
import lab
import platform_cfg
import ball_wasb as B
import wasb_hrnet

RES = "results"                                     # --results: the folder of the results in each case
LOW, TOL, HALF, CUT_W, CUT_H = 0.15, 6.0, 7, 512, 288     # TOL: 95 % of the correct finds are within 4 to 5 px of the truth
GRAY = np.array([0.299, 0.587, 0.114], np.float32)
SINGLE = ("size", "detail", "cut", "brightness", "darkness", "color", "background")
TESTS = SINGLE + ("detail+background",)
SAY = {"size": "The ball is too small for the model. It sees the ball when the same picture is enlarged 2 times.",
       "detail": "The small picture of the model loses the detail of the ball. It sees the ball in the sharper, larger picture.",
       "cut": "The surroundings far from the ball disturb the model. It sees the ball when it gets only the part of the picture around it, at the same size.",
       "brightness": "The ball is not bright enough against its surroundings.",
       "darkness": "The ball is not dark enough against its surroundings.",
       "color": "The color of the ball is too near to the color of its surroundings.",
       "background": "The things around the ball hide it from the model. It sees the same ball on a plain background.",
       "detail+background": "Two things together: the small picture loses the detail of the ball, and the things around the ball hide it."}
CAPTION = {"size": "enlarged 2 times, no new detail", "detail": "enlarged 2 times, with the real detail", "cut": "only the part around the ball, not enlarged", "brightness": "ball brighter",
           "darkness": "ball darker", "color": "stronger ball color", "background": "plain background", "detail+background": "2 times with the real detail, on a plain background"}


# ---------- the matches, the groups and the pictures of the app ----------
class Match:
    def __init__(self, name, d, piece=None):
        """piece: a piece of this match. The turn of the video comes from it, so the original video is not necessary."""
        self.name, self.video, self.grid = name, d["video"], d.get("grid", 0)
        self.folder, self.slots, self.pts = d["folder"], None, None
        r = subprocess.run([platform_cfg.tool("ffprobe"), "-v", "error", "-select_streams", "v:0", "-show_entries", "stream_side_data=rotation",
                            "-of", "csv=p=0"] + [piece or d["video"]], capture_output=True, text=True).stdout.strip()
        self.turned = bool(r) and abs(round(float(r.split(",")[-1]))) == 180      # the app turns these pictures after the scale (rotation.py)
        self.full = not d["folder"] or not os.path.exists(d["folder"] + "/court.json")
        lab.MATCHES[name] = {"id": name, "video": d["video"]}
        old = lab.mdir
        self.far_id = name if not self.full else None           # the match id of the court for the far part (--far)
        if self.full and d.get("court"):                        # a court for the far part only: the normal look stays the full picture
            self.far_id = name + " (court)"
            lab.MATCHES[self.far_id] = {"id": self.far_id, "video": d["video"]}
        lab.mdir = lambda m: d["folder"] if m == name else d["court"] if d.get("court") and m == self.far_id else old(m)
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


def read(m, start, n, boxes, piece=None):
    """n pictures from the one at the time `start`, each as one list of cuts; the same chain as ball_wasb.frames.
    piece: (file, number of the first picture in it): read from the piece of the case in place of the full video."""
    w, h = max(b[2] for b in boxes), sum(b[3] for b in boxes)
    vf = "trim=start_frame=%d:end_frame=%d," % (piece[1], piece[1] + n) if piece else ""
    vf += "split=%d" % len(boxes) + "".join("[a%d]" % i for i in range(len(boxes))) + ";"
    for i, (x, y, cw, ch, fw, fh) in enumerate(boxes):
        vf += ("[a%d]scale_cuda=%d:%d:format=nv12,hwdownload,format=nv12%s,crop=%d:%d:%d:%d,format=rgb24,pad=%d:%d:0:0[b%d];"
               % (i, fw, fh, ",hflip,vflip" if m.turned else "", cw, ch, x, y, w, ch, i))
    vf += "".join("[b%d]" % i for i in range(len(boxes))) + ("vstack=%d" % len(boxes) if len(boxes) > 1 else "null")
    where = ["-i", piece[0]] if piece else ["-ss", "%.4f" % max(0.0, start - 0.004), "-i", m.video]
    out = subprocess.run([platform_cfg.tool("ffmpeg"), "-v", "error", "-hwaccel", "cuda", "-hwaccel_output_format", "cuda"] + where +
                         ["-filter_complex", vf,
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


PIECE = {}                                          # the pictures of the last piece: {file: {number in the piece: picture}}


def in_piece(root, c, frame):
    """(file, number of the picture in it) for a case with a piece, or None."""
    return (os.path.join(root, c["piece"]), frame - c["pieceFirst"]) if c.get("piece") else None


def picture(root, c, frame):
    """The 4K picture `frame` of a case (BGR), or None. From "piece", a copy of a short part of the video with no new encoding
    ("pieceFirst" = the number of its first picture in the video). Only a case with no piece reads p<frame>.png. Never a JPG."""
    if not c.get("piece"):
        f = os.path.join(root, c["folder"], "p%d.png" % frame)
        return cv2.imread(f) if os.path.exists(f) else None
    f, k = in_piece(root, c, frame)
    if k < 0:
        return None
    if k not in PIECE.get(f, {}):                   # one picture in memory at a time; only the pictures of the case stay (25 MB each)
        PIECE.clear()
        PIECE[f] = {}
        w, h = c.get("size", [3840, 2160])
        want = {q["frame"] - c["pieceFirst"] for q in c["pictures"]} | set(range(max(0, k - 4), k + 1))    # a group can have a picture that is not in the list
        p = subprocess.Popen([platform_cfg.tool("ffmpeg"), "-v", "error", "-nostdin"] + (["-noautorotate"] if c.get("pieceNoautorotate") else []) +
                             ["-i", f, "-frames:v", str(max(want) + 1), "-fps_mode", "passthrough", "-f", "rawvideo", "-pix_fmt", "bgr24", "-"],
                             stdout=subprocess.PIPE)
        for n in range(max(want) + 1):
            b = p.stdout.read(w * h * 3)
            if len(b) < w * h * 3:                  # the end of the piece
                break
            if n in want:
                PIECE[f][n] = np.frombuffer(b, np.uint8).reshape(h, w, 3)
        p.stdout.close()
        p.wait()
    return PIECE[f].get(k)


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
        fr = read(m, m.time(group[0], c), group[-1] - group[0] + 1, [small, (a, b, CUT_W, CUT_H, fw, fh)],
                  in_piece(root, c, group[0]))
        whole = picture(root, c, p)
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

    def finds(self, x, place, ox, oy, scale, dim=True):
        """x: 3 pictures, h, w, 3 (0..1). All finds over LOW in the picture at `place`, the two passes of the app (picture and
        dim) together: [x, y, value] in px of a 1920 x 1080 picture, the strongest first."""
        t = platform_cfg.fp(platform_cfg.to_device(torch.from_numpy(np.ascontiguousarray(x, np.float32)).permute(0, 3, 1, 2)))
        h, w = t.shape[2:]
        out = []
        for q in (t, B.dim(t)) if dim else (t,):
            z = torch.nn.functional.pad((q - self.mean) / self.std, (0, -w % 32, 0, -h % 32), mode="replicate")
            with torch.no_grad():
                hm = torch.sigmoid(self.net(z.reshape(1, 9, *z.shape[2:]))).float()[0, place, :h, :w].cpu().numpy()
            for f in B.blobs(hm) + weak(hm):
                out.append([(f[0] + ox) / scale, (f[1] + oy) / scale, f[3]])
        return strongest(out)


def strongest(finds):
    """Of two finds within 12 px only the stronger one, the strongest first."""
    keep = []
    for f in sorted(finds, key=lambda f: -f[2]):
        if all(np.hypot(f[0] - k[0], f[1] - k[1]) > 12 for k in keep):
            keep.append(f)
    return keep


def far_finds(model, root, c, g, box):
    """The finds in the far part at scale 0.7, from the 4K pictures of the case with the scaling of the app (cuda_scale)."""
    import cuda_scale
    x0, y0, w, h = box
    dev = platform_cfg.to_device(torch.zeros(1)).device
    on = lambda a: torch.from_numpy(np.ascontiguousarray(a)).to(dev)
    x = []
    for f in g["pictures"]:
        whole = picture(root, c, f)
        if whole is None:
            raise RuntimeError("%s: no picture %d" % (c["folder"], f))
        t = on(whole[:, :, ::-1]).float()
        (iy, cy), (ix, cx) = cuda_scale._taps(t.shape[0], 756, y0, h), cuda_scale._taps(t.shape[1], 1344, x0, w)
        r = sum(t[on(iy[k])] * on(cy[k])[:, None, None] for k in range(3))
        x.append((sum(r[:, on(ix[k])] * on(cx[k])[None, :, None] for k in range(3)).clamp(0, 255) / 255).cpu().numpy())
    return model.finds(np.stack(x), g["place"], x0, y0, 0.7, dim=False)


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
    """The ball share (0..1) of each pixel around (px, py), and the color of the surroundings; or a text: why it cannot be separated."""
    cx, cy = int(round(px)), int(round(py))
    half, z0 = HALF * s, s
    q = img[max(0, cy - half):cy + half + 1, max(0, cx - half):cx + half + 1]
    if q.shape[:2] != (2 * half + 1, 2 * half + 1):
        return "edge"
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
        return "low contrast"
    ky, kx = np.unravel_index(k, z.shape)
    lo = max(1.5 * noise, 0.08 * top)
    s = np.clip((d - lo) / (0.9 * top - lo), 0, 1) * np.clip(4.5 * z0 - np.hypot(xx - xx[ky, kx], yy - yy[ky, kx]), 0, 1)
    b = v[ky, kx]
    cos = (v @ b) / (np.linalg.norm(v, axis=2) * np.linalg.norm(b) + 1e-6)
    s = s * np.clip((cos - 0.6) / 0.3, 0, 1)
    _, l = cv2.connectedComponents((s > 0).astype(np.uint8), connectivity=4)
    s = np.where(l == l.flat[k], s, 0).astype(np.float32)
    if r[s > 0.5].max() > 3.5 * z0:                      # a leg, a line or a racket came along: this is not only the ball
        return "touches"
    return s, wall.astype(np.float32)


def ball_mask(img, p, s, size):
    """(share, color of the surroundings, "own" or the cause of the disk). The disk has the ball width (size, px of 1920). None: no width, or at the edge."""
    m = share(img, p[0], p[1], s)
    if not isinstance(m, str):
        return m + ("own",)
    if m == "edge" or not size:
        return None
    cx, cy, half = int(round(p[0])), int(round(p[1])), HALF * s
    q = img[cy - half:cy + half + 1, cx - half:cx + half + 1]
    yy, xx = np.mgrid[-half:half + 1, -half:half + 1]
    r = np.hypot(xx - (p[0] - cx), yy - (p[1] - cy))
    wall = np.median(q[(r >= 5 * s) & (r <= 7.5 * s)], 0)
    return np.clip(size * 0.35 * s / 2 + 0.5 - r, 0, 1).astype(np.float32), wall.astype(np.float32), m


KNOWN_W = 10.0                                      # the width of the known ball (px of 1920): a size that the model sees in play


def plain_color(x, places, s=1):
    """The plain color of the test "background": ONE color for the 3 pictures, and a color that is really in the ring around the
    ball (5 to 12 px, the one with the most similar pixels), so the ball keeps about the contrast that it has there. The median of each picture gave a disk that changed its color from picture to
    picture, and a color that is nowhere in the scene, when half of the ring is wall and half is court (2 Jan 2027)."""
    q = []
    for j, p in enumerate(places):
        if p is not None:
            yy, xx = np.mgrid[0:x.shape[1], 0:x.shape[2]]
            d = np.hypot(xx - p[0], yy - p[1])
            q.append(x[j][(d >= 5 * s) & (d <= 12 * s)])
    q = np.concatenate(q)
    q = q[::max(1, len(q) // 1500)]
    return q[(np.abs(q[:, None] - q[None]).max(2) <= 12 / 255).sum(1).argmax()]


def paint(x, places, kind, s=1, sizes=(0, 0, 0), empty=False, known=False):
    """A copy of the 3 pictures with the change at the ball (places in px of the picture; None = no change there), and how the ball
    was separated in each. s: 1 for the small picture, 2 for the large cut. empty (background only): the ball is removed.
    known (background only): a clear round ball in place of the real one (KNOWN_W or the width of the real ball).
    None: cannot be made."""
    y, h, w = x.copy(), x.shape[1], x.shape[2]
    yy, xx = np.mgrid[0:h, 0:w]
    how, half = [], HALF * s
    plain = plain_color(x, places, s) if kind == "background" and any(p is not None for p in places) else None
    for j, p in enumerate(places):
        if p is None:
            continue
        m = ball_mask(x[j], p, s, sizes[j])
        if m is None:
            return None
        how.append(m[2])
        d = np.hypot(xx - p[0], yy - p[1])
        cx, cy = int(round(p[0])), int(round(p[1]))
        sl = (slice(cy - half, cy + half + 1), slice(cx - half, cx + half + 1))
        if kind == "background":                    # a plain disk of 14 px, with a soft border of 4 px
            a = np.clip((18 * s - d) / (4 * s), 0, 1)[..., None]
            new = x[j] * (1 - a) + plain * a
            if known:
                color = np.array([0.85, 0.95, 0.35], np.float32)
                color = color if abs(float((color - plain) @ GRAY)) >= 40 / 255 else 0.6 * color
                q = np.clip(max(KNOWN_W, sizes[j]) * 0.35 * s / 2 + 0.5 - d, 0, 1)[..., None]
                new = new * (1 - q) + color * q
            elif not empty:
                q = m[0][..., None]
                new[sl] = np.where(q > 0, np.clip(x[j][sl] + (1 - q) * (plain - m[1]), 0, 1), new[sl])
            y[j] = new
            continue
        disk = np.zeros((h, w, 1), np.float32)      # only the pixels of the ball change, not the wall around it
        disk[sl] = m[0][..., None]
        if kind == "color":
            v = x[j] - m[1]
            y[j] = np.clip(x[j] + 1.5 * disk * (v - (v @ GRAY)[..., None]), 0, 1)
        else:
            y[j] = np.clip(x[j] + (0.15 if kind == "brightness" else -0.15) * disk, 0, 1)
    return (y, how) if how else None


def places_of(model, c, pic, group, x, small):
    """The ball in the 3 pictures of the group: the truth, else a line between two pictures, else the best find near it. None where
    a person says that no ball is visible. Second value: the pictures with a place that nobody checked."""
    Q = {int(q["frame"]): q for q in c["pictures"]}
    T = {f: (q["truth"]["x"], q["truth"]["y"]) for f, q in Q.items() if q.get("truth")}
    me, out, guess = T[int(pic["frame"])], [], []
    for k, g in enumerate(group):
        why = (Q[g].get("truthSource") or "") if g in Q else ""
        if g in T:
            out.append(T[g])
            if Q[g].get("placeChecked") == "not yet":
                guess.append(g)
            continue
        if why.startswith(("no ball", "hidden")):
            out.append(None)
            continue
        guess.append(g)
        a, b = [f for f in T if f < g and g - f <= 8], [f for f in T if f > g and f - g <= 8]
        if a and b:
            a, b = max(a), min(b)
            r = (g - a) / (b - a)
            out.append(tuple(T[a][i] * (1 - r) + T[b][i] * r for i in (0, 1)))
            continue
        f = [f for f in model.finds(x, k, *small, 0.35) if np.hypot(f[0] - me[0], f[1] - me[1]) < 90 and f[2] > 0.3]
        out.append((f[0][0], f[0][1]) if f else None)
    return [None if p is None else (p[0] * 0.35 - small[0], p[1] * 0.35 - small[1]) for p in out], guess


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
    """frame -> ball width: the larger of the width of the case and the one measured here (each can be too small for a dull ball).
    Without both, the median of the other pictures of the case."""
    if "widths" not in c:
        d = os.path.join(root, c["folder"], "input")
        g, w = json.load(open(d + "/input.json"))["groups"], {}
        for q in c["pictures"]:
            e, t = g.get(str(q["frame"])), q.get("truth")
            if t:
                w[q["frame"]] = float(t.get("size") or 0)
                if e and q.get("role", "judged") == "judged":
                    a = width(png("%s/%s-%d-070.png" % (d, q["frame"], e["place"])), t["x"] * 0.7 - e["cut"][0], t["y"] * 0.7 - e["cut"][1])
                    w[q["frame"]] = max(w[q["frame"]], a)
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


def judge(model, root, c, pic, g, limit, name, far_box=None, far_limit=0.0):
    d = os.path.join(root, c["folder"])
    group, place, small, cut = g["pictures"], g["place"], g["small"], g["cut"]
    x = np.stack([png("%s/input/%d-035.png" % (d, f)) for f in group]).astype(np.float32) / 255
    finds = model.finds(x, place, *small, 0.35)
    if far_box:
        finds = strongest(finds + [f for f in far_finds(model, root, c, g, far_box) if f[2] > far_limit])
    r = {"t": pic["t"], "frame": pic["frame"], "limit": limit, "reason": None, "otherBallsKnown": "otherBalls" in pic}
    over, others = [f for f in finds if f[2] > limit], pic.get("otherBalls") or []
    real = lambda f: any(np.hypot(f[0] - o["x"], f[1] - o["y"]) <= max(8.0, float(o.get("size") or 0)) for o in others)
    asd = lambda f: {"x": round(float(f[0]), 1), "y": round(float(f[1]), 1), "value": round(float(f[2]), 3)}
    near_by = [q["truth"] for q in c["pictures"] if q["frame"] in group and q["frame"] != pic["frame"] and q.get("truth")]
    echo = lambda f: any(np.hypot(f[0] - o["x"], f[1] - o["y"]) <= TOL for o in near_by)
    tr = pic.get("truth")
    size = widths(root, c).get(pic["frame"], 0.0) if tr else 0.0
    tol = max(TOL, size / 2 + 3)                    # the find is on the ball (3 px for the noise of a correct find)
    far = lambda f: np.hypot(f[0] - tr["x"], f[1] - tr["y"]) if tr else 1e9
    hit, rest = [f for f in over if far(f) <= tol], [f for f in over if far(f) > tol]
    r.update(otherFinds=[asd(f) for f in rest if real(f)], echoFinds=[asd(f) for f in rest if not real(f) and echo(f)],
             falseFinds=[asd(f) for f in rest if not real(f) and not echo(f)])
    if tr is None:
        r.update(find=(r["falseFinds"] or [None])[0], seen=not r["falseFinds"])
        return r
    r.update(ballWidth=round(size, 1), seenWithin=round(tol, 1), find=asd(hit[0]) if hit else None, seen=bool(hit),
             valueAtBall=round(near(finds, tr["x"], tr["y"], tol), 3))
    if hit:
        r["distance"] = round(float(far(hit[0])), 1)
        return r
    # the reason tests
    P, guess = places_of(model, c, pic, group, x, small)
    S = [widths(root, c).get(f, size) for f in group]
    px, py = P[place]
    h, w = x.shape[1:3]
    offs = []
    for a in np.arange(12) * 5 % 12 * np.pi / 6:    # the places of the control: 30 px beside the ball, where the model sees nothing
        o = (int(round(30 * np.cos(a))), int(round(30 * np.sin(a))))
        q = ((px + o[0] + small[0]) / 0.35, (py + o[1] + small[1]) / 0.35)
        K = [(p[0] + o[0], p[1] + o[1]) for p in P if p is not None]
        if (len(offs) < 4 and near(finds, *q, 35) < LOW and all(20 < u < w - 20 and 20 < v < h - 20 for u, v in K)
                and all(np.hypot(u - p[0], v - p[1]) > 15 for u, v in K for p in P if p is not None)):
            offs.append(o)
    tests, pics = [], [("as the model gets it", view(x[place], px, py), r["valueAtBall"])]
    for kind in TESTS:
        how = []
        if kind in ("size", "detail", "cut"):
            sc = 0.35 if kind == "cut" else 0.7
            if kind == "detail":
                z = np.stack([png("%s/input/%s-%d-070.png" % (d, pic["frame"], k)) for k in range(3)]).astype(np.float32) / 255
                ox, oy = cut
            else:
                a = int(np.clip(px - CUT_W / 4, 0, w - CUT_W // 2))
                b = int(np.clip(py - CUT_H / 4, 0, h - CUT_H // 2))
                z, ox, oy = x[:, b:b + CUT_H // 2, a:a + CUT_W // 2], a + small[0], b + small[1]
                if kind == "size":
                    z = np.stack([cv2.resize(q, (CUT_W, CUT_H), interpolation=cv2.INTER_CUBIC) for q in z]).clip(0, 1)
                    ox, oy = 2 * ox + 0.5, 2 * oy + 0.5
            f = model.finds(z, place, ox, oy, sc)
            value = near(f, tr["x"], tr["y"], tol)
            control = max([q[2] for q in f if far(q) > 40 and not real(q) and not echo(q)], default=0.0)
            im = cv2.resize(cv2.getRectSubPix((z[place] * 255).round().astype(np.uint8)[:, :, ::-1].copy(), (int(sc * 172), int(sc * 129)),
                                              (float(tr["x"] * sc - ox), float(tr["y"] * sc - oy))), (480, 360), interpolation=cv2.INTER_NEAREST)
        elif kind == "detail+background":
            z = np.stack([png("%s/input/%s-%d-070.png" % (d, pic["frame"], k)) for k in range(3)]).astype(np.float32) / 255
            Q = [None if p is None else (2 * (p[0] + small[0]) - cut[0], 2 * (p[1] + small[1]) - cut[1]) for p in P]
            inside = all(q is None or (48 < q[0] < CUT_W - 48 and 48 < q[1] < CUT_H - 48) for q in Q)
            e = paint(z, Q, "background", 2, S) if inside else None
            if e is None:
                tests.append({"what": kind, "value": None, "control": None})
                continue
            value = near(model.finds(e[0], place, *cut, 0.7), tr["x"], tr["y"], tol)
            control = near(model.finds(paint(z, Q, "background", 2, S, empty=True)[0], place, *cut, 0.7), tr["x"], tr["y"], tol)
            known = near(model.finds(paint(z, Q, "background", 2, S, known=True)[0], place, *cut, 0.7), tr["x"], tr["y"], tol)
            z, how = e
            im = cv2.resize(cv2.getRectSubPix((z[place] * 255).round().astype(np.uint8)[:, :, ::-1].copy(), (120, 90),
                                              (float(Q[place][0]), float(Q[place][1]))), (480, 360), interpolation=cv2.INTER_NEAREST)
        else:
            e = paint(x, P, kind, 1, S)
            if e is None:
                tests.append({"what": kind, "value": None, "control": None})
                continue
            z, how = e
            value = near(model.finds(z, place, *small, 0.35), tr["x"], tr["y"], tol)
            if kind == "background":
                control = near(model.finds(paint(x, P, kind, 1, S, empty=True)[0], place, *small, 0.35), tr["x"], tr["y"], tol)
                known = near(model.finds(paint(x, P, kind, 1, S, known=True)[0], place, *small, 0.35), tr["x"], tr["y"], tol)
            else:                                   # the same change of the pixels, moved to the empty places
                q = [near(model.finds(np.clip(x + np.roll(z - x, (o[1], o[0]), (1, 2)), 0, 1), place, *small, 0.35),
                          (px + o[0] + small[0]) / 0.35, (py + o[1] + small[1]) / 0.35, 35) for o in offs]
                control = max(q) if q else None
            im = view(z[place], px, py)
        tests.append({"what": kind, "value": round(value, 3), "control": None if control is None else round(control, 3)})
        if "background" in kind:
            tests[-1]["known"] = round(known, 3)
        if how:
            tests[-1].update(mask="own" if set(how) == {"own"} else "disk", why=sorted(set(how) - {"own"}))
        pics.append((CAPTION[kind] + ("" if valid(tests[-1], limit) else ": TEST NOT VALID"), im, value))
    r["reason"] = reason(tests, limit, sum(p is not None for p in P))
    r["reason"].update(tests=tests, placesKnown=sum(p is not None for p in P), pictures=[])
    r["reason"]["controlPlaces"] = len(offs)
    r["reason"]["preliminary"] = bool(guess)        # a place in the group was not checked by eye yet
    if guess:
        r["reason"]["text"] += PRELIMINARY
    for i, (cap, im, v) in enumerate(pics):
        f = "%s-%s-%d.jpg" % (name, pic["frame"], i)
        cv2.imwrite("%s/%s/%s" % (d, RES, f), im, [cv2.IMWRITE_JPEG_QUALITY, 95])
        r["reason"]["pictures"].append({"file": f, "caption": "%s: %.2f%s" % (cap, v, " (seen)" if v > limit else "")})
    return r


def seen_by_person(root, c):
    f = os.path.join(root, c["folder"], "input", "looked.json")
    return json.load(open(f, encoding="utf-8")) if os.path.exists(f) else []


def sort_finds(r, looked):
    """Gives each find with no ball its kind (None = not looked at). A real ball goes to otherFinds."""
    keep = []
    for f in r["falseFinds"]:
        q = [e for e in looked if e["frame"] == r["frame"] and np.hypot(e["x"] - f["x"], e["y"] - f["y"]) <= 6]
        f["kind"] = q[-1]["kind"] if q else None
        (r["otherFinds"] if f["kind"] == "real ball" else keep).append(f)
    r["falseFinds"] = keep
    if r.get("valueAtBall") is None:                # a picture with no ball in play
        r.update(find=(keep or [None])[0], seen=not keep)
    return r


PRELIMINARY = " Preliminary: the place of the ball in the other pictures is not checked yet."


def valid(t, limit):
    """False: the test "background" cannot answer. The model does not see the ball, and it does not see a clear known ball on the same
    plain disk either. Then a value of 0 says nothing about the things around the ball."""
    return t["value"] is None or t["value"] > limit or t.get("known") is None or t["known"] > limit


def reason(tests, limit, known):
    V = {t["what"]: t for t in tests}
    dead = [k for k in TESTS if not valid(V[k], limit)]
    back = [k for k in TESTS if V[k]["value"] is not None and V[k]["value"] > limit]
    quiet = [k for k in back if V[k]["control"] is not None and V[k]["control"] <= limit]
    gone = set()
    if "cut" in quiet:                              # the same cut without the enlargement is enough
        gone |= {"size", "detail", "detail+background"}
    if "size" in quiet:
        gone.add("detail")                          # size alone is enough
    if [k for k in quiet if k != "detail+background"]:
        gone.add("detail+background")
    back, quiet = [k for k in back if k not in gone], [k for k in quiet if k not in gone]
    loud = [k for k in back if k not in quiet]
    disk = {w for k in SINGLE for w in V[k].get("why", [])}
    note = "" if not disk else " The ball could not be separated exactly (%s), so a round disk of its width was changed." % " and ".join(
        {"touches": "something touches it", "low contrast": "its contrast is low"}[w] for w in sorted(disk))
    none = {"kind": None, "proof": "not known", "sure": 0.0}
    if any(V[k]["value"] is None for k in SINGLE):
        return {"text": "Not known: only the larger picture could be tried, not the brightness, the color and the background."
                + (" With it: %s." % ", ".join("%s %s" % (CAPTION[k], "helps" if k in quiet else "does not help, or not clearly") for k in ("size", "detail"))), **none}
    warn = " No information from: %s. The model sees a ball there with the same change and no ball too." % ", ".join(CAPTION[k] for k in loud) if loud else ""
    if dead:
        warn += " Test not valid: %s. The model does not see a clear known ball there either." % ", ".join(CAPTION[k] for k in dead)
    if not quiet:
        return {"text": ("Not known: no change brings the ball back." if not loud else "Not known.") + warn + note, **none}
    main = max(quiet, key=lambda k: V[k]["value"])
    clear = V[main]["value"] >= limit + 0.1 and (known >= 2 or main in ("size", "detail", "cut"))
    if len(back) == 1 and clear and "touches" not in disk and main != "detail+background" and "background" not in dead:
        return {"text": SAY[main] + note, "kind": main, "proof": "proven", "sure": 0.9}
    others = [CAPTION[k] for k in quiet if k != main]
    text = SAY[main] + (" These changes bring it back too: %s." % ", ".join(others) if others else "")
    if not clear:
        text += " The effect is small, or the ball was changed in only one of the 3 pictures, so this is not sure."
    if main == "detail+background" and not loud:
        text += " One change alone does not help."
    return {"text": text + warn + note, "kind": main, "proof": "likely", "sure": 0.6}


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
        late = sum(f.get("kind") is None for r in P for f in r["falseFinds"])
        s.append("Finds with no ball: %d%s." % (false, " (%d not looked at: these can be real balls)" % late if late else ""))
    echo = sum(len(r["echoFinds"]) for r in P)
    if echo:
        s.append("The right ball in the wrong picture of the group: %d." % echo)
    other = sum(len(r["otherFinds"]) for r in P)
    if other:
        s.append("Finds of another real ball: %d (not a fault)." % other)
    if not all(r["otherBallsKnown"] for r in P):
        s.append("The other real balls are not listed yet, so a find with no ball can be a real ball.")
    return " ".join(s)


def used(c):
    """What a result depends on in the case. Another text, tag or picture of the page does not make a result old."""
    keys = ("frame", "truth", "otherBalls", "role", "placeChecked")
    return hashlib.sha1(json.dumps([{k: p.get(k) for k in keys} for p in c["pictures"]], sort_keys=True).encode()).hexdigest()[:12]


def old(c, o):
    return o.get("caseState") != used(c)


def open_finds(A, C):
    """The places of the finds that nobody looked at, one for both models, in an order that does not show case or model."""
    U = {}
    for c in C:
        for f in sorted(glob.glob(os.path.join(A.library, c["folder"], RES, "*.json"))):
            o = json.load(open(f, encoding="utf-8"))
            if not old(c, o):
                for r in o["pictures"]:
                    for q in r["falseFinds"]:
                        if q.get("kind") is None and not any(k[:2] == (c["folder"], r["frame"]) and np.hypot(k[2] - q["x"], k[3] - q["y"]) <= 6 for k in U):
                            U[c["folder"], r["frame"], q["x"], q["y"]] = c
    K = sorted(U)
    return [(K[i], U[K[i]]) for i in np.random.default_rng(len(K)).permutation(len(K))]


def sheet(A, C):
    """Pictures of 100 x 75 px (of 1920) around each open find, 3 times larger, with four marks around the place."""
    os.makedirs(A.out, exist_ok=True)
    K, T, W, H = open_finds(A, C), [], 300, 225
    for i, ((folder, frame, x, y), c) in enumerate(K):
        pic = next(p for p in c["pictures"] if p["frame"] == frame)
        im = picture(A.library, c, frame)
        s = im.shape[1] / 1920
        z = cv2.resize(cv2.getRectSubPix(im, (int(100 * s), int(75 * s)), (x * s, y * s)), (W, H), interpolation=cv2.INTER_CUBIC)
        for a, b in ((-1, -1), (1, -1), (-1, 1), (1, 1)):
            cv2.line(z, (W // 2 + a * 22, H // 2 + b * 22), (W // 2 + a * 34, H // 2 + b * 34), (0, 0, 255), 2)
        z = cv2.copyMakeBorder(z, 20, 2, 2, 2, cv2.BORDER_CONSTANT)
        cv2.putText(z, str(i), (4, 15), 0, 0.5, (255, 255, 255), 1)
        T.append(z)
    for a in range(0, len(T), 32):
        t = T[a:a + 32]
        t += [np.zeros_like(T[0])] * (-len(t) % 8)
        cv2.imwrite(os.path.join(A.out, "sheet-%d.png" % (a // 32)), np.vstack([np.hstack(t[j:j + 8]) for j in range(0, len(t), 8)]))
    json.dump([dict(folder=k[0], frame=k[1], x=k[2], y=k[3]) for k, _ in K], open(os.path.join(A.out, "finds.json"), "w"), indent=1)
    print("finds that nobody looked at:", len(K), "sheets:", (len(K) + 31) // 32)


def looked(A, C):
    F, kinds = (json.load(open(os.path.join(A.out, n), encoding="utf-8")) for n in ("finds.json", "kinds.json"))
    k = {i: n for n, v in kinds.items() for i in v}
    if sorted(k) != list(range(len(F))) or sum(map(len, kinds.values())) != len(F):
        raise SystemExit("kinds.json must name each of the %d places one time" % len(F))
    for c in C:
        new = [dict(frame=f["frame"], x=f["x"], y=f["y"], kind=k[i], by=A.by) for i, f in enumerate(F) if f["folder"] == c["folder"]]
        if new:
            f = os.path.join(A.library, c["folder"], "input", "looked.json")
            json.dump(seen_by_person(A.library, c) + new, open(f, "w", encoding="utf-8"), indent=1)
    print("saved:", len(F), "- now run: reasons")


def about(c, o):
    """The text of a result."""
    T = {p["frame"]: p.get("truth") for p in c["pictures"]}
    return summary(o["pictures"], [T[r["frame"]] for r in o["pictures"]]) + (
        " This match was in the training of this model%s." % ("" if "fold" in o else ", so the result can be too good") if o["trained"] else "")


def reasons(A, C):
    """Judges the saved values of the reason tests again with the rules of reason(). No model runs."""
    for c in C:
        for f in glob.glob(os.path.join(A.library, c["folder"], RES, "*.json")):
            o = json.load(open(f, encoding="utf-8"))
            if old(c, o):
                print(c["folder"], o["model"], "is old: run it again")
                continue
            look = seen_by_person(A.library, c)
            for r in o["pictures"] + o.get("fold", []):
                sort_finds(r, look)
                q = r["reason"]
                if q:
                    n = reason(q["tests"], r["limit"], q["placesKnown"])
                    n["text"] += PRELIMINARY if q["preliminary"] else ""
                    if (n["proof"], n["kind"]) != (q["proof"], q["kind"]):
                        print("%s %s %s: %s %s -> %s %s" % (c["folder"], r["frame"], o["model"], q["proof"], q["kind"], n["proof"], n["kind"]))
                    q.update(n)
            o["summary"] = about(c, o)
            json.dump(o, open(f, "w", encoding="utf-8"), indent=1)


def run(A, C, M):
    model, folds, loaded = Model(A.weights), json.load(open(A.folds)) if A.folds else {}, {}
    for c in C:
        f = os.path.join(A.library, c["folder"], "input", "input.json")
        if not ready(A.library, c):
            print(c["folder"], "no inputs, or the case changed: run inputs again")
            continue
        f2 = os.path.join(A.library, c["folder"], RES, A.name + ".json")
        if A.only_old and os.path.exists(f2) and not old(c, json.load(open(f2, encoding="utf-8"))):
            continue
        G = json.load(open(f))["groups"]
        J = [p for p in c["pictures"] if p.get("role", "judged") == "judged" and G.get(str(p["frame"]))]
        os.makedirs(os.path.join(A.library, c["folder"], RES), exist_ok=True)
        look = seen_by_person(A.library, c)
        far = None
        if A.far and M[c["match"]].far_id:
            import ball_far
            far = [int(v) for v in ball_far.far_box(M[c["match"]].far_id)]
        R = [sort_finds(judge(model, A.library, c, p, G[str(p["frame"])], A.limit, A.name, far, A.far_limit), look) for p in J]
        trained = c["match"] in (A.trained or "").split(",")
        o = {"model": A.name, "name": A.title, "limit": A.limit, "trained": trained, "caseState": used(c), "summary": "", "pictures": R}
        if A.far:
            o["farLimit"] = A.far_limit or A.limit
            o["farPart"] = far                      # None: no court, so only the normal look
        if trained and c["match"] in folds:
            if c["match"] not in loaded:
                loaded[c["match"]] = Model(folds[c["match"]])
            o["fold"] = [sort_finds(judge(loaded[c["match"]], A.library, c, p, G[str(p["frame"])], A.limit, A.name + "-fold"), look) for p in J]
        o["summary"] = about(c, o)
        json.dump(o, open(os.path.join(A.library, c["folder"], RES, A.name + ".json"), "w", encoding="utf-8"), indent=1)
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


def part(c):
    """The part of the library: "ordinary" = a random moment of play; no value = a difficult case that somebody chose."""
    return c.get("part") or "difficult"


def table(A, C):
    """One table for each part of the library. The parts are never added: the difficult cases were chosen, the moments of ordinary play came by lot."""
    parts = sorted({part(c) for c in C})
    for q in parts:
        if parts != ["difficult"]:
            print("=== %s: %d cases ===" % ({"difficult": "DIFFICULT CASES", "ordinary": "ORDINARY PLAY"}.get(q, q), sum(part(c) == q for c in C)))
        tags_table(A, [c for c in C if part(c) == q])


def tags_table(A, C):
    """For each tag: in how many judged pictures with a ball each model sees it. A tag is what a person sees, not a reason."""
    T, names, late, F, R, wide, K = {}, set(), [], {}, {}, [], []
    for c in C:
        tags = {p["frame"]: (p.get("tags") or ["no tag"]) for p in c["pictures"] if p.get("truth")}
        for f in glob.glob(os.path.join(A.library, c["folder"], RES, "*.json")):
            o = json.load(open(f, encoding="utf-8"))
            names.add(o["model"])
            if old(c, o):
                late.append(c["folder"] + " " + o["model"])
                continue
            q = F.setdefault(o["model"], [0] * 7)
            for r in o["pictures"]:
                n = len(r["falseFinds"])
                K += [(o["model"], f) for f in r["falseFinds"]]
                for i, v in enumerate((1, n, len(r["echoFinds"]), len(r["otherFinds"]), r["frame"] not in tags, r["frame"] not in tags and n > 0,
                                       sum(f.get("kind") is None for f in r["falseFinds"]))):
                    q[i] += v
                for t in tags.get(r["frame"], []) + (["ALL"] if r["frame"] in tags else []):
                    e = T.setdefault(t, {}).setdefault(o["model"], [0, 0])
                    e[0] += r["seen"]
                    e[1] += 1
                if r["reason"]:
                    k = (r["reason"]["proof"], r["reason"]["kind"] or "-")
                    R.setdefault(k, {}).setdefault(o["model"], [0, 0])[0] += 1
                    R[k][o["model"]][1] += r["reason"]["preliminary"]
                if r.get("distance", 0) > r.get("ballWidth", 0) / 2 + 1:
                    wide.append("%s %s %s: %.1f px, ball %.1f px" % (c["folder"], r["frame"], o["model"], r["distance"], r["ballWidth"]))
    names = sorted(names)
    print("%-16s" % "tag", *("%-10s" % n for n in names))
    for t in sorted(T, key=lambda t: (t == "ALL", t)):
        print("%-16s" % t, *("%-10s" % ("%d of %d" % tuple(T[t].get(n, [0, 0]))) for n in names))
    for n in names:
        if n in F:
            print("%s: %d pictures; finds with no ball %d (of these NOT LOOKED AT %d), right ball in the wrong picture %d, another real ball %d; pictures with no ball %d, called a ball %d" % (n, F[n][0], F[n][1], F[n][6], *F[n][2:6]))
            kinds = collections.Counter(f.get("kind") or "not looked at" for k, f in K if k == n)
            print("   " + ", ".join("%s %d" % q for q in kinds.most_common()))
    for k in sorted(R):
        print("reason %-10s %-18s" % k, *("%s %d (%d preliminary)" % (n, *R[k].get(n, [0, 0])) for n in names))
    for q in wide:
        print("seen, but not on the ball itself:", q)
    print("old results, not counted:", ", ".join(late) or "none")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("command", choices=("inputs", "run", "check", "table", "reasons", "sheet", "looked"))
    ap.add_argument("library")
    ap.add_argument("--matches", required=True)
    ap.add_argument("--cases", default="")
    ap.add_argument("--part", choices=("difficult", "ordinary"), help="only this part of the library")
    ap.add_argument("--weights")
    ap.add_argument("--limit", type=float, default=0.5)
    ap.add_argument("--name", default="model")
    ap.add_argument("--title", default="")
    ap.add_argument("--trained", default="")
    ap.add_argument("--folds")
    ap.add_argument("--out", help="sheet, looked: the folder of the sheets")
    ap.add_argument("--by", default="", help="looked: who looked")
    ap.add_argument("--only-old", action="store_true", help="run: only the cases with no result or with an old one")
    ap.add_argument("--far", action="store_true", help="run: also the far part at 2 times the size")
    ap.add_argument("--far-limit", type=float, default=0.0, help="run: with --far, an own limit for the finds of the far part (none = --limit)")
    ap.add_argument("--results", default=RES, help="the folder of the results in each case")
    A = ap.parse_args()
    globals()["RES"] = A.results
    if A.far and A.folds:
        raise SystemExit("--far does not work with --folds yet")
    C = library(A.library, [q for q in A.cases.split(",") if q])
    C = [c for c in C if A.part in (None, part(c))]
    D = json.load(open(A.matches, encoding="utf-8"))
    pieces = {c["match"]: os.path.join(A.library, c["piece"]) for c in C if c.get("piece")}
    M = {n: Match(n, D[n], pieces.get(n)) for n in {c["match"] for c in C} if n in D}
    for c in [c for c in C if c["match"] not in M]:
        print(c["folder"], "unknown match", c["match"])
    C = [c for c in C if c["match"] in M]
    if A.command == "inputs":
        for c in C:
            if ready(A.library, c):
                continue
            print(c["folder"], "pictures with inputs:", make_inputs(A.library, c, M[c["match"]]), flush=True)
    elif A.command == "run":
        run(A, C, M)
    elif A.command == "table":
        table(A, C)
    elif A.command in ("reasons", "sheet", "looked"):
        {"reasons": reasons, "sheet": sheet, "looked": looked}[A.command](A, C)
    else:
        check(A, C, M)


if __name__ == "__main__":
    main()
