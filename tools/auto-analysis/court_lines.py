"""A190 (E414): the court lines with their width, in court metres (x across, y along the court; the net at y = 0, the
near half at y < 0), and the width of each line measured on the video of a court.

The rules (ITF rule 1): the court is measured to the OUTER edge of each line, so the court numbers of the model
(singles half width SW, doubles half width DW, baseline BL, service line SL) are the outer edges, and the paint goes
inward from them. The centre service line is on the middle (x = 0) and is 5 cm wide. The other lines are 2.5 to 5 cm
wide; a baseline can be up to 10 cm wide. The centre mark is 10 cm long and 5 cm wide, inside the court at the middle
of each baseline. All lines are part of the court: a ball that touches any part of a line is in.

Courts do not always follow the rules (the user), so measure() reads the width of each line on the video of the court
(court_refine.observe: the bright bar across each line, its half-height width, in court metres). A line is "sure" when
5 cm spans MIN_PX5 px or more across it, with MIN_N stations and a small spread. A line that is not sure takes the
width of its pair line when that one is sure ("copied": the far baseline from the near baseline, the left side line
from the right one), else the default (DEFAULT_BASE for a baseline, DEFAULT_WIDTH for the other lines). E414: the raw
half-height width with no blur correction gives the centre service line (5 cm by the rules) as 5.3 to 5.6 cm on the
lab and the iPhone; a blur correction of 1.5 px (court_refine BLUR) gives 3.8 cm, too small. So no correction.

For drawing (the video page, the mini court; A190 for S4):
- rects(widths) gives the 9 lines and the 2 centre marks, each as an axis-aligned rectangle ((x0, y0), (x1, y1)) in
  court metres (x0 < x1, y0 < y1). Map its 4 corners to the picture with the court homography (the inverse of
  picture px -> court m) and fill the polygon. The lines overlap at the corners: fill all with one colour.
- widths: the "lines" of <work folder>/court_lines.json (measure(), the CLI below), or None for the defaults.
  court_lines.json: {"lines": {name: {"width" m, "flag": "sure" | "copied" | "default", "measured" m, "px5",
  "n", "from" (copied only)}}, "windows", "rule"}.
- edges(widths) gives the inner and outer edge of each line ({"axis", "inner", "outer", "from", "to"}).
- A 1 px line at a model number is the OUTER edge of the line: the paint is inside it.
- Use the refined half models to map the corners: court_track_refined.json "H_near" for y < 0 and "H_far" for
  y > 0 (as court_refine.to_court). E414, the paint centre of the near baseline (it should be w/2 inside the outer
  edge, about +3.7 cm): H_near +2.4 to +3.6 cm on the lab, m1116 and the iPhone; the one-plane refined "H" +2 to
  +8 cm (it does not fit the near baseline); court_track.json "H" -4.3 to -4.9 cm on the lab (outside the edge: its
  near baseline is about 8 cm inside the true outer edge), -1.7 m1116, -0.3 iPhone. The ground points of the ball
  use the half models (ball_events.ground_fix).
- With the defaults: near_base x -5.485..5.485, y -11.885..-11.785; near_serv x -4.115..4.115, y -6.40..-6.35;
  center x -0.025..0.025, y -6.40..6.40; right_sgl x 4.065..4.115, y -11.885..11.885 (the far lines mirror).

Usage: python court_lines.py <work or match folder> [--out file]   (default out: <folder>/court_lines.json)
"""
import json, os, sys
import numpy as np

SW, DW, BL, SL = 4.115, 5.485, 11.885, 6.40     # m: outer edges (as court_refine, shot_chain)
DEFAULT_WIDTH = 0.05                             # m: the rules: 2.5 to 5 cm; the centre service line 5 cm
DEFAULT_BASE = 0.10                              # m: the rules: a baseline up to 10 cm (the manager's default)
MARK_LEN = 0.10                                  # m: the centre mark, inside the court from the baseline
MIN_PX5, MIN_N, MAX_IQR = 4.0, 30, 0.35          # sure: 5 cm >= 4 px across, 30 stations, IQR <= 35 % of the median
WIDTH_RANGE = (0.01, 0.15)                       # m: a measure outside this is not a line width
WINDOWS = 4                                      # court windows (median pictures) of a measure

# name: (axis of the line position, outer edge position, start, end along the line)
LINES = {"near_base": ("y", -BL, -DW, DW), "far_base": ("y", BL, -DW, DW),
         "near_serv": ("y", -SL, -SW, SW), "far_serv": ("y", SL, -SW, SW),
         "center": ("x", 0.0, -SL, SL),
         "left_dbl": ("x", -DW, -BL, BL), "right_dbl": ("x", DW, -BL, BL),
         "left_sgl": ("x", -SW, -BL, BL), "right_sgl": ("x", SW, -BL, BL)}
PAIR = {"near_base": "far_base", "far_base": "near_base", "near_serv": "far_serv", "far_serv": "near_serv",
        "left_dbl": "right_dbl", "right_dbl": "left_dbl", "left_sgl": "right_sgl", "right_sgl": "left_sgl"}


def default(name):
    return DEFAULT_BASE if name.endswith("_base") else DEFAULT_WIDTH


def width_of(name, widths=None):
    """The width of a line (m): widths[name] (a number, or a measure() entry with "width"), else the default."""
    w = (widths or {}).get(name)
    if isinstance(w, dict):
        w = w.get("width")
    return default(name) if w is None else float(w)


def edges(widths=None):
    """{name: {"axis": "x" | "y", "inner", "outer", "from", "to"}}: the two edges of the paint of each line (m). For
    the centre line, "inner" and "outer" are the edges at x < 0 and x > 0. "from", "to": the line ends.
    widths: {name: m} or the "lines" of measure(); a line that is not in it has the default width."""
    out = {}
    for n, (ax, pos, a, b) in LINES.items():
        w = width_of(n, widths)
        if n == "center":
            inner, outer = -w / 2, w / 2
        else:
            inner, outer = pos - (w if pos > 0 else -w), pos
        out[n] = {"axis": ax, "inner": round(inner, 6), "outer": outer, "from": a, "to": b}
    return out


def rects(widths=None):
    """{name: ((x0, y0), (x1, y1))}: each line and the two centre marks as a rectangle (x0 < x1, y0 < y1), m."""
    out = {}
    for n, e in edges(widths).items():
        lo, hi = sorted((e["inner"], e["outer"]))
        out[n] = ((lo, e["from"]), (hi, e["to"])) if e["axis"] == "x" else ((e["from"], lo), (e["to"], hi))
    wc = width_of("center", widths)
    for n, y in (("near_mark", -BL), ("far_mark", BL)):
        s = 1 if y < 0 else -1
        out[n] = ((-wc / 2, min(y, y + s * MARK_LEN)), (wc / 2, max(y, y + s * MARK_LEN)))
    return out


def decide(obs):
    """obs: [(line name, part "near" | "far", width m, px of 5 cm across the line)] of the bars of a court.
    Returns {name: {"width", "flag": "sure" | "copied" | "default", "n", "px5", "iqr", "from"}}. For each line the
    part with more px decides (the far part of a side line is at a lower resolution)."""
    by = {}
    for name, part, w, px5 in obs:
        if WIDTH_RANGE[0] <= w <= WIDTH_RANGE[1]:
            by.setdefault((name, part), []).append((w, px5))
    out = {}
    for n in LINES:
        parts = [np.array(by[(n, p)]) for p in ("near", "far") if (n, p) in by]
        best = max(parts, key=lambda a: np.median(a[:, 1])) if parts else None
        if best is None:
            out[n] = {"width": default(n), "flag": "default", "n": 0}
            continue
        w, px5 = float(np.median(best[:, 0])), float(np.median(best[:, 1]))
        iqr = float(np.percentile(best[:, 0], 75) - np.percentile(best[:, 0], 25))
        sure = px5 >= MIN_PX5 and len(best) >= MIN_N and iqr <= MAX_IQR * w
        out[n] = {"width": round(w, 4) if sure else default(n), "flag": "sure" if sure else "default", "n": len(best),
                  "px5": round(px5, 1), "iqr": round(iqr, 4), "measured": round(w, 4)}
    for n, e in out.items():
        p = PAIR.get(n)
        if e["flag"] == "default" and p and out[p]["flag"] == "sure":
            e.update(width=out[p]["width"], flag="copied", **{"from": p})
    return out


def observe(folder, windows=WINDOWS):
    """The bars of the court lines on the median pictures of some windows of court_track_refined.json:
    [(line, part, width m, px of 5 cm)]. Reads the pictures (keyframes) of the folder."""
    import cv2
    import court_refine as cr
    w = json.load(open(os.path.join(folder, "court_track_refined.json")))
    w = [x for x in w if x.get("ok") and x.get("refine", {}).get("done")]
    if not w:
        return []
    out = []
    for x in [w[int(k)] for k in np.unique(np.linspace(0, len(w) - 1, windows).astype(int))]:
        img = cr.median_frame(folder, x["t0"], x["t1"])
        if img is None:
            continue
        gray = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY).astype(np.float32)
        closed = cv2.morphologyEx(gray, cv2.MORPH_CLOSE, cv2.getStructuringElement(cv2.MORPH_RECT, (5, 5)))
        H = np.array(x["H"], float)
        G = np.linalg.inv(H)
        _, sid, wid = cr.observe(gray, closed, H, 4)
        for s, wd in zip(sid, wid):
            name = cr.NAMES[cr.ST_L[s]]
            p = cr.ST_P[s:s + 1]
            across = np.array([(0.2, 0.0)]) if LINES[name][0] == "x" else np.array([(0.0, 0.2)])
            px_m = float(np.linalg.norm(cr.proj(G, p + across) - cr.proj(G, p))) / 0.2
            raw = (wd * px_m + 1.5) / px_m          # observe takes 1.5 px of blur off; E414: no correction
            out.append((name, "far" if p[0, 1] > 0 else "near", raw, px_m * 0.05))
    return out


def measure(folder, windows=WINDOWS):
    """{"lines": decide(observe(folder)), "windows": windows, "rule": the sure rule}."""
    return {"lines": decide(observe(folder, windows)), "windows": windows,
            "rule": {"minPx5": MIN_PX5, "minN": MIN_N, "maxIqr": MAX_IQR, "defaultBase": DEFAULT_BASE,
                     "defaultWidth": DEFAULT_WIDTH}}


def write(folder, out=None):
    """measure(folder) to out (default <folder>/court_lines.json). Returns the result."""
    r = measure(folder)
    with open(out or os.path.join(folder, "court_lines.json"), "w") as f:
        json.dump(r, f, indent=1)
    return r


def write_defaults(out, error):
    """The default widths of each line (flag "default") with the error of the measure (detect.py: no failed run)."""
    r = {"lines": decide([]), "windows": 0, "error": error}
    with open(out, "w") as f:
        json.dump(r, f, indent=1)
    return r


if __name__ == "__main__":
    folder = sys.argv[1]
    out = sys.argv[sys.argv.index("--out") + 1] if "--out" in sys.argv else os.path.join(folder, "court_lines.json")
    r = write(folder, out)
    for n, e in r["lines"].items():
        m = f"  (measured {e['measured'] * 100:.1f} cm, 5 cm = {e['px5']} px, n {e['n']})" if "measured" in e else ""
        print(f"{n:10s} {e['width'] * 100:5.1f} cm  {e['flag']:7s} {e.get('from', '')}{m}")
    print("written:", out)
