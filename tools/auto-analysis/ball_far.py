"""Ball round 1 (2026-12-30): the far part of the picture at two times the scale, and weak finds at the ends of the
track pieces. Lab module; the app uses only the far part (app_*, the setting "ballFar" of detect.py). It is NOT a part of ball_wasb.py, because each change there
changes the key of all saved ball files (hours of GPU for each analyzed video).

  run(mid, start, dur)     the passes of the app (picture and dim() at scale 0.35) and the far part (the picture down
                           to the net, scale 0.7) in one decode. Rows: frame, x, y, score, peak, look (0 picture,
                           1 dim, 6 far part). Finds over 0.5 are made as in ball_wasb.blobs. A weak find (WEAK to
                           0.5) is a component of its own, so it never moves the center of a strong find.
  finds(rows, looks)       the strong finds of these looks, merged as in ball_wasb: with looks (0, 1) the finds of the app.
  weak(rows, looks, d)     the weak finds that are not at a strong find of d. On the hand labels the weak finds of the
                           far part alone give the same result as those of all looks, so (6,) is sufficient.
  grow(d, w)               d and the weak finds that continue a piece of the track at one of its ends. A weak find
                           never starts a piece. Each place is a real find in the picture; nothing is predicted.
"""
import json, os, subprocess
import numpy as np
import cv2
import torch
import ball_3d
import ball_tracks
import ball_wasb as B
import lab
import platform_cfg

SCALE, FAR_SCALE, FAR_H, WEAK, TOP = 0.35, 0.7, 384, 0.15, 6
LOOKS = (0, 1, 6)
GROW_PEAK = 0.2                    # the lowest peak of a weak find that can continue a piece
GROW_GAP, GROW_MIN = 4, 4          # missing pictures at the end of a piece; the finds of a piece that can grow
GROW_BLIND = 15                    # pictures (0.25 s) that a piece can continue with weak finds only


def far_box(mid):
    """x0, y0, w, h of the far part at FAR_SCALE: 7 m to each side of the court center, down to just under the net line."""
    _, _, cw, ch, _, _ = B.crop_box(mid, FAR_SCALE, True)
    x0 = B.crop_box(mid, FAR_SCALE, True)[0]
    H = np.array(json.load(open(os.path.join(lab.mdir(mid), "court.json")))["H"])
    q = np.linalg.inv(H) @ np.array([[-7, 7], [13, 13], [1, 1.0]])
    n = np.linalg.inv(H) @ np.array([0, 0, 1.0])
    qx, yn = q[0] / q[2] * FAR_SCALE, int(min(ch, n[1] / n[2] * FAR_SCALE + 20)) // 32 * 32 + 32
    yn = min(yn, ch)
    xa = int(max(0, qx[0] - x0 - 60)) // 2 * 2
    xb = int(min(cw, qx[1] - x0 + 60))
    w = min(cw - xa, -(-(xb - xa) // 32) * 32) // 2 * 2
    y0 = max(0, yn - FAR_H) // 2 * 2
    return x0 + xa, y0, w, (yn - y0) // 2 * 2


def frames(mid, start, dur):
    """Yields (picture at SCALE, far part at FAR_SCALE) for each frame, from one decode."""
    x0, y0, cw, ch, fw, fh = B.crop_box(mid, SCALE, True)
    fx, fy, tw, th = far_box(mid)
    gw, gh = int(1920 * FAR_SCALE), int(1080 * FAR_SCALE)
    video = lab.MATCHES[mid]["video"]
    if platform_cfg.decode() != "cuda":
        import cuda_scale
        yield from zip(cuda_scale.rgb_frames(video, start, dur, B.FPS, fw, fh, x0, y0, cw, ch),
                       cuda_scale.rgb_frames(video, start, dur, B.FPS, gw, gh, fx, fy, tw, th))
        return
    W = max(cw, tw)
    one = "scale_cuda={}:{}:format=nv12,hwdownload,format=nv12,crop={}:{}:{}:{},format=rgb24,pad={}:{}:0:0"
    vf = ((f"fps={B.FPS}," if B.FPS else "") + "split=2[a][b];[a]" + one.format(fw, fh, cw, ch, x0, y0, W, ch) + "[p];[b]"
          + one.format(gw, gh, tw, th, fx, fy, W, th) + "[q];[p][q]vstack")
    cmd = [platform_cfg.tool("ffmpeg"), "-v", "error", "-hwaccel", "cuda", "-hwaccel_output_format", "cuda",
           "-ss", str(start), "-t", str(dur), "-i", video, "-filter_complex", vf, "-fps_mode", "passthrough", "-f", "rawvideo", "-"]
    size = W * (ch + th) * 3
    p = subprocess.Popen(cmd, stdout=subprocess.PIPE, bufsize=size * 4)
    try:
        while True:
            buf = p.stdout.read(size)
            if len(buf) < size:
                break
            a = np.frombuffer(buf, np.uint8).reshape(ch + th, W, 3)
            yield a[:ch, :cw], a[ch:, :tw]
    finally:
        p.stdout.close()
        p.wait()


# ---- the far part in the app (detect.py, setting "ballFar", off by default). The pictures and the finds come from the code of
# the ball stage (ball_wasb.run with the decoder of this run), so a turned video, a 10-bit video and a computer with no
# NVIDIA GPU work as in the ball stage. One pass (the picture), only in the clips.
CLIP_PRE, CLIP_POST, PART = 1.5, 1.0, 14400        # s before and after a clip; the longest part (places)


def app_plan(clips, times, step):
    """The parts [(f0, f1)] of the far look: the places (indices of times) of the clips [(start s, end s)]. Each part has whole
    groups of step places on the grid of the ball file. Clips that touch are one part; a long one is cut."""
    out, end = [], len(times) // step * step
    for a, b in sorted(clips):
        f0 = int(np.searchsorted(times, a - CLIP_PRE)) // step * step
        f1 = min(-(-int(np.searchsorted(times, b + CLIP_POST)) // step) * step, end)
        if f0 >= f1:
            continue
        if out and f0 <= out[-1][1]:
            out[-1][1] = max(out[-1][1], f1)
        else:
            out.append([f0, f1])
    return [(f, min(f + PART // step * step, f1)) for f0, f1 in out for f in range(f0, f1, PART // step * step)]


def app_run(mid, f0, f1, video, pts, stride, net, count=None):
    """The finds of the far part in the places f0 to f1 (f1 not included): rows place - f0, x, y, score, peak.
    video[f] = the picture of the video at place f, pts = the times of these pictures (s). stride: 2 for a place each 1/60 s,
    1 for a place each 1/30 s. count: a list; the number of the pictures that came is added to it."""
    v = np.asarray(video[f0:f1])
    a, last = int(v[0]), int(v[-1])
    ss = 0 if a == 0 else (float(pts[a - 1]) + float(pts[a])) / 2       # the seek starts at picture a (detect.ball_plan)
    dur = (float(pts[last + 1]) if last + 1 < len(pts) else float(pts[-1]) + 0.1) - ss + 0.02
    box = (*far_box(mid), int(1920 * FAR_SCALE), int(1080 * FAR_SCALE))
    keep = {k: getattr(B, k) for k in ("frames", "crop_box", "PASSES", "FPS", "PROGRESS")}
    seen = [0]

    def places(*args, **kw):
        it, pos, pic = iter(keep["frames"](*args, **kw)), a - 1, None
        for j in v:
            while pos < j:
                pic = next(it, None)
                if pic is None:
                    return
                pos += 1
            seen[0] += 1
            yield pic
        for _ in it:                               # to the end of the decode, so that ffmpeg ends
            pass
    B.frames, B.crop_box, B.PASSES, B.FPS, B.PROGRESS = places, lambda *x, **k: box, ["far"], None, None
    try:
        return B.run(mid, ss, dur, scale=FAR_SCALE, stride=stride, save=False, net=net, quiet=True)
    finally:
        for k, q in keep.items():
            setattr(B, k, q)
        if count is not None:
            count.append(seen[0])


def app_join(near, far):
    """The rows of the ball file with the finds of the far part: of two finds within MERGE_R px the one with the higher peak. A
    picture with no find in the far part keeps its rows."""
    by = {}
    for r in far:
        by.setdefault(int(r[0]), []).append((*map(float, r[1:5]), 1.0))
    old = {}
    for r in near[np.isin(near[:, 0], list(by))]:
        old.setdefault(int(r[0]), []).append((*map(float, r[1:5]), 1.0))
    new = np.array([(f, *b) for f in by for b in B.merge_passes([old.get(f, []), by[f]])[:6]], np.float32).reshape(-1, 5)
    out = np.concatenate([near[~np.isin(near[:, 0], list(by))], new]).astype(np.float32)
    return out[np.argsort(out[:, 0], kind="stable")]


def weak_blobs(hm):
    """The components over WEAK with no pixel over 0.5: (x, y, score, peak), highest peak first."""
    if hm.max() <= WEAK:
        return []
    n, lb, st, _ = cv2.connectedComponentsWithStats((hm > WEAK).astype(np.uint8), connectivity=8)
    out = []
    for i in range(1, n):
        x, y, w, h, _ = st[i]
        sub = hm[y:y + h, x:x + w] * (lb[y:y + h, x:x + w] == i)
        if sub.max() > 0.5:
            continue
        s = float(sub.sum())
        yy, xx = np.mgrid[0:h, 0:w]
        out.append((x + float((xx * sub).sum()) / s, y + float((yy * sub).sum()) / s, s, float(sub.max())))
    return sorted(out, key=lambda b: -b[3])[:TOP]


def run(mid, start, dur, stride=2, net=None, looks=LOOKS):
    net = net or B.load_model()
    x0, y0 = B.crop_box(mid, SCALE, True)[:2]
    fx, fy, _, _ = far_box(mid)
    mean = platform_cfg.fp(platform_cfg.to_device(torch.tensor(B.MEAN).view(1, 3, 1, 1)))
    std = platform_cfg.fp(platform_cfg.to_device(torch.tensor(B.STD).view(1, 3, 1, 1)))
    rows, need, group, base = [], 3 * stride, [], 0
    trip = [list(range(ph, need, stride)) for ph in range(stride)]

    def one(p, look, ox, oy, s):
        h, w = p.shape[2:]
        p = torch.nn.functional.pad((p - mean) / std, (0, -w % 32, 0, -h % 32), mode="replicate")
        with torch.no_grad():
            hm = torch.sigmoid(net(torch.stack([p[t].reshape(9, *p.shape[2:]) for t in trip]))).float()[:, :, :h, :w].cpu().numpy()
        for t, h3 in zip(trip, hm):
            for i, m in zip(t, h3):
                rows.extend((base + i, (bx + ox) / s, (by + oy) / s, sc, pk, look) for bx, by, sc, pk in B.blobs(m) + weak_blobs(m))

    for pair in frames(mid, start, dur):
        group.append(pair)
        if len(group) < need:
            continue
        x, f = (platform_cfg.fp(platform_cfg.to_device(torch.from_numpy(np.stack([g[k] for g in group]))).permute(0, 3, 1, 2)).div_(255) for k in (0, 1))
        if 0 in looks:
            one(x, 0, x0, y0, SCALE)
        if 1 in looks:
            one(B.dim(x), 1, x0, y0, SCALE)
        if 6 in looks:
            one(f, 6, fx, fy, FAR_SCALE)
        base, group = base + need, []
    return np.array(rows, np.float32).reshape(-1, 6), base


def _merged(rows, looks, top):
    by = {}
    for r in rows[np.isin(rows[:, 5], looks)]:
        by.setdefault(int(r[0]), {}).setdefault(int(r[5]), []).append((float(r[1]), float(r[2]), float(r[3]), float(r[4]), 1.0))
    return np.array([(f, *b) for f in sorted(by) for b in B.merge_passes(list(by[f].values()))[:top]], np.float32).reshape(-1, 5)


def finds(rows, looks=LOOKS):
    return _merged(rows[rows[:, 4] > 0.5], looks, 6)


def weak(rows, looks, d):
    w = _merged(rows[(rows[:, 4] <= 0.5) & (rows[:, 4] > GROW_PEAK)], looks, 12)
    at = {}
    for r in d:
        at.setdefault(int(r[0]), []).append((r[1], r[2]))
    keep = [not any(abs(r[1] - x) < B.MERGE_R and abs(r[2] - y) < B.MERGE_R for x, y in at.get(int(r[0]), ())) for r in w]
    return w[np.array(keep, bool)] if len(w) else w


def _extend(tr, by, used, sign):
    """Continues the piece tr (rows frame, x, y, index) in the direction sign. A strong find is taken in the gate of the
    link; a weak find only in a gate of half that size around a line or a curve of the last finds."""
    f, miss, last = tr[-1][0], 0, tr[-1][0]
    while miss < GROW_GAP + 1 and abs(f - last) < GROW_BLIND:
        f, miss = f + sign, miss + 1
        c = by.get(f)
        if c is None:
            continue
        a = np.array([t[:3] for t in tr[-6:]], float)
        t, gap = a[:, 0] - a[-1, 0], abs(f - a[-1, 0])
        k = 2 if len(a) >= 6 else 1
        px, py = (np.polyval(np.polyfit(t, a[:, j], k), f - a[-1, 0]) for j in (1, 2))
        speed = np.hypot(*(a[-1, 1:3] - a[0, 1:3])) / max(1.0, abs(a[-1, 0] - a[0, 0]))
        e = np.hypot(c[:, 1] - px, c[:, 2] - py)
        e[[int(i) in used for i in c[:, 5]]] = 1e9
        strong = c[:, 4] > 0.5
        for sel, gate in ((strong, 12 + 0.5 * speed * gap), (~strong, 5 + 0.25 * speed * gap)):
            if sel.any():
                j = int(np.where(sel, e, 1e9).argmin())
                if e[j] < gate:
                    used.add(int(c[j, 5])); tr.append((f, float(c[j, 1]), float(c[j, 2]), int(c[j, 5]))); miss = 0
                    last = f if sel is strong else last
                    break


def grow(d, w):
    """d: the strong finds (frame, x, y, score, peak); w: the weak finds. The longest pieces grow first."""
    if not len(w) or not len(d):
        return d
    al = np.concatenate([d, w])
    still = ~ball_3d.still_mask(al) if ball_3d.STILL_MASK else np.zeros(len(al), bool)      # an object that stands still, also with weak finds
    al = al.astype(np.float64)
    al = np.column_stack([al, np.arange(len(al))])
    al = al[~still]
    if not len(al):
        return d
    al = al[np.argsort(al[:, 0], kind="stable")]
    by = {int(c[0, 0]): c for c in np.split(al, np.flatnonzero(np.diff(al[:, 0])) + 1)}
    used, taken = set(), set()
    for t in sorted(ball_tracks.link(d[~still[:len(d)]]), key=lambda t: -len(t)):
        tr = []
        for f, x, y in t[:, :3]:
            c = by[int(f)]
            tr.append((int(f), float(x), float(y), int(c[np.hypot(c[:, 1] - x, c[:, 2] - y).argmin(), 5])))
        tr = [r for r in tr if r[3] not in used]
        if len(tr) < GROW_MIN:
            continue
        used |= {r[3] for r in tr}
        for sign in (1, -1):
            _extend(tr, by, used, sign)
            tr = tr[::-1]
        taken |= {r[3] for r in tr if r[3] >= len(d)}
    out = np.concatenate([d, w[np.array(sorted(i - len(d) for i in taken), int)]]) if taken else d
    return out[np.argsort(out[:, 0], kind="stable")]
