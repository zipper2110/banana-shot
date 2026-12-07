"""A71 (S3, E232): two row rules from the pose at the rally start, a step after the decoder of chain.winners (it only
removes result rows). From the research scan 2026-12 (section 3.2, its E20 and E9: serve-side parity and a server
position gate). Switch CHAIN_SERVE_GATE, default "g" (on: manager decision after E233); "0" or "" = off; "gp" adds the
parity rule and "p" is the parity rule alone (parity is off by default: E232). Letters:
  g  gate    a row is removed when no player is in serve position in the pictures of the seconds int(start) to
             int(start) + 2 (the 1 fps pose, lab.pose_by_second; the player: server_end.near_far). Serve position: the
             feet (the bottom center of the box, ball_events.court_H) behind the baseline of the end of that player,
             with the place error: BL - Y_IN <= |y| <= BL + Y_OUT and |x| <= X_MAX. A ball hit between points has no
             server in serve position. Only the pictures with a trusted court model count (E233): the court_track
             window of that second has a check cost under COURT_TRUST (court_track.TRUST); with no such picture the
             gate has no facts and keeps the row. E233: the 5 real m1030 points that E232 lost were at "weak" court
             windows (cost 1.8 to 2.4, a model that does not fit the picture: the far feet mapped 5 to 7 m too deep).
  p  parity  a row is removed when the next row starts PARITY_GAP s or less after its end with the same server end and
             the same serve side (chain.serve_pose_side, A55): a first-serve fault repeats the server and the side; a
             new point changes the side.
E232: the gate passes at 543 of 566 lab marks (the server end) and 196 of 196 Igor marks. The numbers are set from the
court before the count, not fitted.
"""
import os
import numpy as np

MODE = os.environ.get("CHAIN_SERVE_GATE", "g").replace("0", "")
BL, Y_IN, Y_OUT, X_MAX = 11.885, 1.0, 4.0, 6.0     # m
PARITY_GAP = 25.0                                  # s
COURT_TRUST = 1.0                                  # px: court_track.TRUST (a check cost under it is a trusted model)


def in_position(xy, near):
    """xy: the feet (x, y) in court m of the player of that end, or None."""
    if xy is None or not np.all(np.isfinite(xy)):
        return False
    x, y = float(xy[0]), float(xy[1])
    return abs(x) <= X_MAX and BL - Y_IN <= abs(y) <= BL + Y_OUT and (y < 0) == bool(near)


def court_trusted(mid, s):
    """True when the court model of second s is trusted: the court_track window of s (ball_events.court_windows, the
    windows that court_H uses) has a check cost under COURT_TRUST. No court_track.json: court_H uses court.json (True)."""
    import lab
    from ball_events import court_windows, window_at
    if mid not in _WINDOWS:
        d = lab.mdir(mid)
        _WINDOWS[mid] = court_windows(d) if os.path.exists(os.path.join(d, "court_track.json")) else None
    ws = _WINDOWS[mid]
    return ws is None or not ws or float(window_at(ws, float(s)).get("cost", 0.0)) < COURT_TRUST


_WINDOWS = {}


def feet(mid, pose, s):
    """[(near feet xy or None), (far feet xy or None)] at second s (the pose rows of that second), or None when the
    court model of that second is not trusted (court_trusted)."""
    import cv2
    from server_end import near_far
    from ball_events import court_H
    if not court_trusted(mid, s):
        return None
    if not 0 <= s < len(pose) or not len(pose[s]):
        return [None, None]
    out, H = [], None
    for r in near_far(pose[s]):
        if r is None:
            out.append(None)
            continue
        H = court_H(mid, float(s)) if H is None else H
        out.append(cv2.perspectiveTransform(np.array([[[(r[1] + r[3]) / 2, r[4]]]], np.float64), H)[0, 0])
    return out


def gate(feet_of, a):
    """True when a player is in serve position in one of the seconds int(a) to int(a) + 2, or when none of these
    seconds has a trusted court model (no facts). feet_of(s) -> feet() (None: not trusted)."""
    known = False
    for s in range(int(a), int(a) + 3):
        nf = feet_of(s)
        if nf is None:
            continue
        known = True
        if in_position(nf[0], True) or in_position(nf[1], False):
            return True
    return not known


def drop(rows, sides, feet_of, mode=None):
    """The indices of the rows to remove. rows: the result rows ("start", "end") in time order; sides: the serve side of
    each row ((server near, x > 0) or None); feet_of(s) -> [near xy, far xy] of second s."""
    mode = MODE if mode is None else mode
    out = set()
    for i, r in enumerate(rows):
        if "g" in mode and not gate(feet_of, r["start"]):
            out.add(i)
        if "p" in mode and i + 1 < len(rows) and rows[i + 1]["start"] - r["end"] <= PARITY_GAP \
                and sides[i] is not None and sides[i + 1] is not None and tuple(sides[i]) == tuple(sides[i + 1]):
            out.add(i)
    return out


def apply(mid, out, sides, mode=None):
    """The result rows of chain.winners without the removed rows."""
    import lab
    mode = MODE if mode is None else mode
    if not os.path.exists(os.path.join(lab.mdir(mid), "court.json")) or not os.path.exists(os.path.join(lab.mdir(mid), "pose.npy")):
        mode = mode.replace("g", "")               # no court or no pose: the gate has no facts, so it removes nothing
    if not mode:
        return out
    pose = lab.pose_by_second(lab.mdir(mid)) if "g" in mode else None
    memo = {}

    def feet_of(s):
        if s not in memo:
            memo[s] = feet(mid, pose, s)
        return memo[s]
    d = drop(out, sides, feet_of, mode)
    return [r for i, r in enumerate(out) if i not in d]
