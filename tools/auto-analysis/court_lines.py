"""A190 (E414): the court lines with their width, in court metres (x across, y along the court; the net at y = 0, the
near half at y < 0).

The rules (ITF rule 1 and appendix): the court is measured to the OUTER edge of each line, so the court numbers of
the model (singles half width SW, doubles half width DW, baseline BL, service line SL) are the outer edges. The paint
goes inward from them. The centre service line is on the middle (x = 0) and is 5 cm wide. The other lines are 2.5 to
5 cm wide; a baseline can be up to 10 cm wide. The centre mark is 10 cm long and 5 cm wide, inside the court at the
middle of each baseline. All lines are part of the court: a ball that touches any part of a line is in.

The same names and line ends as court_refine.LINES (which fits the paint centres, PAINT = 5 cm). E414: the video does
not resolve the width well (about 1 to 2 cm per pixel at the near lines); it gives 5 to 7 cm for the near baseline and
2 to 4 cm for the other lines. So the model uses the rules: 5 cm for each line, the baseline width is a parameter.

For drawing (the video page, the mini court): rects() gives each line as an axis-aligned rectangle in court metres;
map its 4 corners to the picture with the court homography.
"""
SW, DW, BL, SL = 4.115, 5.485, 11.885, 6.40     # m: outer edges (as court_refine, shot_chain)
WIDTH = 0.05                                     # m: the paint of a line (the rules: at most 5 cm, the centre line 5 cm)
BASE = 0.05                                      # m: the paint of a baseline (the rules: up to 10 cm)
MARK_LEN = 0.10                                  # m: the centre mark, inside the court from the baseline

# name: (axis of the line position, outer edge position, start, end along the line)
LINES = {"near_base": ("y", -BL, -DW, DW), "far_base": ("y", BL, -DW, DW),
         "near_serv": ("y", -SL, -SW, SW), "far_serv": ("y", SL, -SW, SW),
         "center": ("x", 0.0, -SL, SL),
         "left_dbl": ("x", -DW, -BL, BL), "right_dbl": ("x", DW, -BL, BL),
         "left_sgl": ("x", -SW, -BL, BL), "right_sgl": ("x", SW, -BL, BL)}


def width(name, base=BASE):
    return base if name.endswith("_base") else WIDTH


def edges(base=BASE):
    """{name: {"axis": "x" | "y", "inner", "outer", "from", "to"}}: the two edges of the paint of each line (m). For
    the centre line, "inner" and "outer" are the edges at x < 0 and x > 0. "from", "to": the line ends."""
    out = {}
    for n, (ax, pos, a, b) in LINES.items():
        w = width(n, base)
        if n == "center":
            inner, outer = -w / 2, w / 2
        else:
            inner, outer = pos - (w if pos > 0 else -w), pos
        out[n] = {"axis": ax, "inner": round(inner, 6), "outer": outer, "from": a, "to": b}
    return out


def rects(base=BASE):
    """{name: ((x0, y0), (x1, y1))}: each line and the two centre marks as a rectangle (x0 < x1, y0 < y1), m."""
    out = {}
    for n, e in edges(base).items():
        lo, hi = sorted((e["inner"], e["outer"]))
        out[n] = ((lo, e["from"]), (hi, e["to"])) if e["axis"] == "x" else ((e["from"], lo), (e["to"], hi))
    for n, y in (("near_mark", -BL), ("far_mark", BL)):
        s = 1 if y < 0 else -1
        out[n] = ((-WIDTH / 2, min(y, y + s * MARK_LEN)), (WIDTH / 2, max(y, y + s * MARK_LEN)))
    return out
