"""A190 (E415): the model lines of the court fits (court_auto, court_track, court_fit) at the paint centre.

The court numbers are the OUTER edges of the lines (the rules), but a fit finds the bright paint of a line, so its
model line must be at the paint centre: half the width of the line inside the outer edge (court_refine does this for
its own fit). Before, these fits put the outer edge on the paint: E414, the paint centre of the near baseline was 4.3
to 4.9 cm OUTSIDE the outer edge of court_track.json on the lab (it must be about 3.7 cm inside it).
COURT_PAINT_CENTRE=1 moves each model line inward by half its width: WIDTH for the side lines and the service lines,
BASE for the baselines (the defaults of court_lines: the measured widths come after the court stage); the centre
service line stays on the middle. Only the lines that the fits compare with the picture move; the ends of each line,
the court numbers and the parameter corners (court_auto.COURT4) stay.
Only constants with no call at import (code_closure: court_auto stays out of the flights key, test_code_closure).
court_lines.py is not in the court stage key, so that a change of the drawing code does not make the court stage run.
"""
import os

SW, DW, BL, SL = 4.115, 5.485, 11.885, 6.40     # m: outer edges (court_fit)
WIDTH, BASE = 0.05, 0.10                         # m: the default widths (court_lines.DEFAULT_WIDTH, DEFAULT_BASE)
ON = os.environ.get("COURT_PAINT_CENTRE", "0") == "1"
HW, HB = (WIDTH / 2, BASE / 2) if ON else (0.0, 0.0)
XS, XD, YS, YB = SW - HW, DW - HW, SL - HW, BL - HB      # the model lines: singles and doubles side, service, base

ROWS = [YB, YS, -YS, -YB]                 # horizontal court lines, image top to bottom
COLS = [-XD, -XS, 0.0, XS, XD]            # side court lines, image left to right
SEGS = [((-DW, -YB), (DW, -YB)), ((-DW, YB), (DW, YB)), ((-XD, -BL), (-XD, BL)), ((XD, -BL), (XD, BL)),
        ((-XS, -BL), (-XS, BL)), ((XS, -BL), (XS, BL)), ((-SW, -YS), (SW, -YS)), ((-SW, YS), (SW, YS)),
        ((0, -SL), (0, SL))]
CORNERS = [(-XS, -YB), (XS, -YB), (-XS, YB), (XS, YB)]    # court_fit: the corners of the singles court
