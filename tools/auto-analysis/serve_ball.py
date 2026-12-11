"""E9: serve detection from the 3D ball flights.

Serve flight: starts behind a baseline (|y| > Y_MIN m), high (z > Z_MIN m),
fast (> V_MIN km/h), and flies to the other side.
Part 1 (this script, "points"): the first flight of each marked point
(window start-1 s to start+1.5 s). The marks start at the serve that was in,
so this measures the recall of the detector and checks the geometry:
  - the server end from the ball against the rules (sides.json server + ends.json nearPlayer),
  - the serve side (start x) against sides.json serveSide,
  - the landing point (bounce kink, else the fit) against the correct service box.
Usage: python serve_ball.py
"""
import json, os
import numpy as np
import lab
import winner_ball as wb

Y_MIN, Z_MIN, V_MIN = 10.0, 1.6, 45.0
# A47 (E220 cause 1, s011 m1030 1676.71): a slow serve fit (44 km/h) of a labeled fault serve had no serve event. With
# SERVE_V40=1 is_serve takes a serve from V_SLOW km/h (not V_MIN). E220 test, with the serve events in the fault chain (FS,
# S3): fault clips 10 to 11 of 23, serve events inside the marked points 58 to 59, no lab change. On by default after
# the combined check with FS (E221: the same numbers; lab bench no change); SERVE_V40=0 gives the old way. is_fast_out
# keeps 45 km/h.
SERVE_V40 = os.environ.get("SERVE_V40", "1") == "1"
V_SLOW = 40.0
# E77 (found on Igor, value from physics and the lab matches): the first sample of a toss is at the release, and the
# hand releases the ball from about hip height (1.0 m) up. The old limit (1.5 m) lost 40 % of the toss flights at
# the serve starts of the lab matches (median start 1.45 to 1.72 m). Far-end toss flights from 1.0 to 1.5 m: 33 at
# serve starts, 5 inside rallies (the band over 1.5 m: 58 and 9). Under 1.0 m the flights are mostly ball bounces.
TOSS_Z = 1.0
SW, SL = 4.115, 6.40


# E153 (c): a far serve moves down the image over its flight (the contact is above the far baseline row, the bounce is
# below it). A rising far toss can have an anchored fit that passes all checks (m1021 4536.79: rows 347 to 290, a
# 142 km/h "serve" 1.0 s before the contact). With SERVE_DOWN_IMAGE=1 a far flight (start y > 0) is not a serve or a
# fast flight if its dRow (row of the last blob - row of the first, ball_3d) is under DOWN_MIN_PX. The net movement, not
# each step: a kick serve can rise for some frames. A flight with no dRow (older files) is not checked. On by default
# after E154 (manager); SERVE_DOWN_IMAGE=0 gives the old way.
SERVE_DOWN_IMAGE = os.environ.get("SERVE_DOWN_IMAGE", "1") == "1"
DOWN_MIN_PX = 10.0


# A98 (S2, M2-I17): a far serve with a toss anchor (ball_3d.far_serves, prior 3) has its first sample up to 15 frames
# after the contact (p0 can be 5 m from the baseline). Its serve tests use the contact (field "contact": time, x, y, z),
# and its serve event has the contact time. SERVE_FAR_CONTACT=0 gives the tests of before (p0, t0).
SERVE_FAR_CONTACT = os.environ.get("SERVE_FAR_CONTACT", "1") == "1"


def start_of(f):
    """(t, p): the start of flight f for the serve tests: the contact of a far serve with a toss anchor, else t0 and p0."""
    c = f.get("contact")
    if SERVE_FAR_CONTACT and c is not None and f.get("prior") == 3:
        return c[0], c[1:4]
    return f["t0"], f["p0"]


def far_up(f):
    """True if SERVE_DOWN_IMAGE is on and f is a far flight that does not move down the image (E153)."""
    return SERVE_DOWN_IMAGE and f["p0"][1] > 0 and f.get("dRow") is not None and f["dRow"] < DOWN_MIN_PX


def is_serve(f):
    p0, v0 = start_of(f)[1], f["v0"]
    sp = 3.6 * float(np.linalg.norm(v0))
    return f["n"] >= 8 and f["rms"] < 5 and abs(p0[1]) > Y_MIN and abs(p0[1]) < 16 and p0[2] > Z_MIN and p0[2] < 3.6 \
        and (V_SLOW if SERVE_V40 else V_MIN) < sp < 240 and v0[1] * p0[1] < 0 and abs(p0[0]) < 6 \
        and not far_up(f)


def is_toss(f):
    """Serve toss: a slow, high ball above a baseline area."""
    p0, v0 = f["p0"], f["v0"]
    sp = 3.6 * float(np.linalg.norm(v0))
    return f["n"] >= 8 and f["rms"] < 5 and 9.0 < abs(p0[1]) < 16 and TOSS_Z < p0[2] < 4.0 and abs(p0[0]) < 5.5 and sp < 30


def is_fast_out(f):
    """A fast flight that starts on one half (5 m or more from the net) and flies to the other half."""
    p0, v0 = f["p0"], f["v0"]
    sp = 3.6 * float(np.linalg.norm(v0))
    return f["n"] >= 8 and f["rms"] < 5 and 5.0 < abs(p0[1]) < 16 and 1.2 < p0[2] < 3.6 and 45 < sp < 240         and v0[1] * p0[1] < 0 and abs(p0[0]) < 6 and not far_up(f)


RALLY_FILTER = os.environ.get("SERVE_FILTER", "1") == "1"      # E28e: a flight that returns a ball is not a serve event
RETURN_S, RETURN_V = 3.0, 8.0     # s (time for two flights: one shot in a gap of the ball data is normal), m/s along the court (ball_bounce.HIT_V)
# E126: a ball faster than RETURN_MAX km/h is a wrong 3D fit, not a return (the fastest serves are about 250 km/h;
# is_serve uses the same limit). The limit gives back 11 of the 22 lab starts where is_return removed the serve flight:
# the ball before was a fit at 240 to 1740 km/h, with a start up to 90 m behind the baseline (mostly the toss or the serve
# start with a wrong depth). At the other 11 the wrong fit is slower or the ball is a real one.
RETURN_MAX = 240.0
# E152 (a): a fit that starts more than RETURN_Y_MAX m from the net is not a real place (mostly the toss of the far
# server with a wrong depth: start y -30 m, 34 to 60 m/s along the court; m1020 p59, p141). With RETURN_REAL_START=1
# such a flight is not a return. Off by default until the measure.
RETURN_REAL_START = os.environ.get("RETURN_REAL_START", "0") == "1"
RETURN_Y_MAX = 16.0
# A42 (E174 cause 2): a return candidate with an impossible fit is not a ball from the other side. E174: at 4 of the 5
# labeled fault serves that the rally filter removed, the "return" was a far toss fit with a wrong depth: start y -30 to
# -112 m (18 to 100 m behind the near baseline) at 200 to 221 km/h. With RETURN_FIT=1 a candidate that starts more than
# RETURN_Y_MAX m from the net and is RETURN_FIT_KMH km/h or faster is not a return (a margin of 20 km/h below the E174
# facts; lab check: no removed flight inside a marked point comes back). Narrower than RETURN_REAL_START (E174: that one
# added 38 to 75 serve events inside the points). On by default after the A42 checks (E178: 4 of the 5 cause-2 serves back,
# fault clips 8 to 10 of 23, serve events inside the points 58 to 58, lab bench no change); RETURN_FIT=0 gives the old way.
RETURN_FIT = os.environ.get("RETURN_FIT", "1") == "1"
RETURN_FIT_KMH = 180.0
# E369 (S4): a return candidate that starts within RETURN_TOSS_X m of the center line, more than RETURN_Y_MAX m from the
# net, and ends on its own half (no net crossing) is the toss or a ball bounce of the far server seen with a wrong depth
# (lab: start y -16.5 to -36.9 m, |x| 0.5 m or less, 33 to 174 km/h; 5 far serves lost, MS06 to MS08), not a ball from
# the other side. Seen layer: serve 96 to 101/127, precision 88.9 to 89.4 %. Not wider: a guard on the junk fits off
# the court (|x| 10 to 99 m) or with no net crossing alone made rally shots serve events (XS01; precision 85.7 %).
RETURN_TOSS, RETURN_TOSS_X = True, 3.0


def wrong_depth_toss(g):
    """E369 (RETURN_TOSS): the flight g starts within RETURN_TOSS_X m of the center line, more than RETURN_Y_MAX m from
    the net, and ends on its own half: the far toss or a ball bounce of the far server seen with a wrong depth. E376:
    also no shot of the other end before a serve for shot_chain.mark_serves."""
    return (abs(g["p0"][0]) <= RETURN_TOSS_X and abs(g["p0"][1]) > RETURN_Y_MAX and g.get("p1") is not None
            and g["p1"][1] * g["p0"][1] > 0)


def is_return(f, flights):
    """True if the ball came from the other side less than RETURN_S s before the flight f: a reliable flight that
    starts on the other half, flies in the opposite direction faster than RETURN_V along the court, and ends in
    that time. Then f is a rally shot.
    Before a serve the ball does not come from the other side (the toss has no speed along the court)."""
    for g in flights:
        if g is not f and f["t0"] - RETURN_S <= g["t1"] <= f["t0"] + 0.05 and g["v0"][1] * f["v0"][1] < 0                 and g["p0"][1] * f["p0"][1] < 0 and abs(g["v0"][1]) >= RETURN_V and g["n"] >= 6 and g["t1"] - g["t0"] >= 0.15 - 1e-6 and g["rms"] < 5 \
                and 3.6 * float(np.linalg.norm(g["v0"])) < RETURN_MAX \
                and not (RETURN_REAL_START and abs(g["p0"][1]) > RETURN_Y_MAX) \
                and not (RETURN_FIT and abs(g["p0"][1]) > RETURN_Y_MAX and 3.6 * float(np.linalg.norm(g["v0"])) >= RETURN_FIT_KMH)                 and not (RETURN_TOSS and wrong_depth_toss(g)):
            return True
    return False


# A36 (E174, TJ): a toss and the serve flight after it make one event "toss+serve" (or "toss+fast"). With SERVE_JOIN_CONTACT=1
# the event gets the time of the serve flight (the contact), not of the toss start. The toss starts 1.05 to 1.18 s before
# the contact (E174: 7 labeled fault serves), so the event was outside the 1.0 s of the label measures, and the fault clip
# of the chain started too early. A later flight of the same end joins the event within 1.5 s of that time.
# On by default after the A36 checks (E175: lab rallies 95.1 % / 95.1 %, no change; fault clips 6 to 7 of 23); SERVE_JOIN_CONTACT=0
# gives the old way.
SERVE_JOIN_CONTACT = os.environ.get("SERVE_JOIN_CONTACT", "1") == "1"

# A113 (S2, E271): a ball between the points does not hide the next far serve. iPhone point 75: the far serve 3573.42 s
# follows the far toss 3572.45 s, but the flight 3570.25 s (near to far, a ball between the points) ends 0.05 s inside
# the RETURN_S window, so is_return dropped the serve. When the event before the flight is a far toss of the same end
# within 1.5 s, a flight that ends before the start of that toss is not a return: the server has the ball at the toss.
# Far tosses only: a near "toss" is not reliable (E10; with near tosses too, 20 more near events on the iPhone copy).
# SERVE_TOSS_NO_RETURN=0 gives the filter of before.
SERVE_TOSS_NO_RETURN = os.environ.get("SERVE_TOSS_NO_RETURN", "1") == "1"

# A125 (S3, E288; lab m1030 2320.2): a near serve after a near toss can have a fit rms a little over the limit of
# is_serve (5 px): the ball is fast and near the camera. With SERVE_TOSS_RMS=1 a flight that passes is_serve except that
# its rms is TOSS_RMS_LO to TOSS_RMS_HI px is a serve when a near toss of the same end comes less than 1.5 s before it
# (toss_serve): the toss anchors the serve, and the event is "toss+serve". Lab: this pattern is at 8 marked point
# starts and at 1 other place. On by default (manager decision: right in principle and narrow; E288: lab points found
# +1, no false row). SERVE_TOSS_RMS=0 gives the old way.
SERVE_TOSS_RMS = os.environ.get("SERVE_TOSS_RMS", "1") == "1"
TOSS_RMS_LO, TOSS_RMS_HI = 5.0, 8.0


def toss_serve(f, ev, near, ft):
    """A125 (SERVE_TOSS_RMS): True if flight f (start time ft, near end near) is a serve with a fit rms of TOSS_RMS_LO to
    TOSS_RMS_HI px after a near toss of the same end (the last event of ev, less than 1.5 s before)."""
    return bool(SERVE_TOSS_RMS and ev and ev[-1][2] == "nearToss" and ev[-1][1] == near and ft - ev[-1][0] < 1.5
                and TOSS_RMS_LO <= f["rms"] < TOSS_RMS_HI and is_serve(dict(f, rms=0.0)))


# A172 (S5, m001 50:35.121 page time, a near first serve into the net): the track can find the serve flight late (its
# start 5.2 m behind the net), so it fails is_serve; with a fit rms of 5.5 px it also fails is_fast_out. With
# SERVE_TOSS_FAST (a part of A125, so only with SERVE_TOSS_RMS) a flight that passes is_fast_out except that its rms
# is TOSS_RMS_LO to TOSS_RMS_HI px is a "fast" flight after a near toss of the same end less than 1.5 s before it: the
# event is "toss+fast". Lab flights: 2 new serve events (this fault serve and the serve in play m1021 64:27.4), none
# removed. SERVE_TOSS_FAST=0 gives the old way.
SERVE_TOSS_FAST = os.environ.get("SERVE_TOSS_FAST", "1") == "1"


def toss_fast(f, ev, near, ft):
    """A172 (SERVE_TOSS_FAST): True if flight f is a fast flight with a fit rms of TOSS_RMS_LO to TOSS_RMS_HI px after a
    near toss of the same end (see toss_serve)."""
    return bool(SERVE_TOSS_RMS and SERVE_TOSS_FAST and ev and ev[-1][2] == "nearToss" and ev[-1][1] == near
                and ft - ev[-1][0] < 1.5 and TOSS_RMS_LO <= f["rms"] < TOSS_RMS_HI and is_fast_out(dict(f, rms=0.0)))


def return_pool(flights, i, ev, near, ft):
    """The flights before flight i that is_return checks: the 12 flights before it; with SERVE_TOSS_NO_RETURN, after a
    far toss event of the same end within 1.5 s, only the flights that end after the start of that toss."""
    pool = flights[max(0, i - 12):i]
    if SERVE_TOSS_NO_RETURN and not near and ev and ev[-1][1] == near and ev[-1][2] == "toss" and ft - ev[-1][0] < 1.5:
        pool = [g for g in pool if g["t1"] > ev[-1][0]]
    return pool


# S4 (E367, the toss-join timing): with toss_ball, a far toss with no serve flight joined (the serve flight fails the
# serve test: a fit rms of 5.1 px, MS01, or a slow fit, MS02), followed by a flight that starts within TOSS_BALL_GAP s
# of the toss end and goes far down the image (dRow >= TOSS_BALL_DOWN_PX: the ball leaves the far server toward the
# near end), is one serve event "toss+ball" at the start of that flight (the same time as a joined toss+serve). Not
# when a serve event of the same end follows within 1.5 s of the toss end (the serve is found: the flight is a part
# before it). Before, the event stayed a "toss" at the toss start (1 s before the contact), and the seen layer does
# not count a toss.
# TOSS_BALL_DOWN_PX 100: on the lab fragments the right ones had 131 to 359 px, the false ones 42 to 53 px.
TOSS_BALL_GAP, TOSS_BALL_DOWN_PX = 0.3, 100.0
# E368 (manager: the seen layer must measure the events of the app): on for all callers (the chain, the fault search
# windows, the rally model and feat_wasb inputs, the decoder).
TOSS_BALL = True


# A178 (S5; m001 51:36.4 page time, MF04): a far serve can be seen as two flights. The first is a partial fit near the
# far baseline: it moves down the image less than TOSS_BALL_DOWN_PX and stops before the net (lab: 3.6 to 7 m from the
# net). The serve flight starts 0.25 to 0.45 s after it and goes down the image. Before, the event stayed on the first
# flight, more than 0.30 s before the contact. With SERVE_FAR_SPLIT=1 a far serve event moves to a serve or fast flight
# of the same end that starts within FAR_SPLIT_GAP s, has a dRow of TOSS_BALL_DOWN_PX or more, and ends at least
# FAR_SPLIT_DEEPER m further toward the near end. Not when the first flight crosses the net and the next one goes no
# further (m1021 75:57.7: the first flight is the serve). Seen layer: serve 132 to 135/165, precision 89.2 to 91.2 %,
# the same 148 detections. SERVE_FAR_SPLIT=0 gives the old way.
SERVE_FAR_SPLIT = os.environ.get("SERVE_FAR_SPLIT", "1") == "1"
FAR_SPLIT_GAP, FAR_SPLIT_DEEPER = 0.6, 2.0


def far_split(e, f, kind, ft):
    """A178 (SERVE_FAR_SPLIT): True if the far serve event e is on a partial flight and flight f (kind, start time ft)
    of the same end is the serve flight after it."""
    g = e[3]
    return bool(SERVE_FAR_SPLIT and not e[1] and kind in ("serve", "fast") and e[2] in ("serve", "fast", "toss+serve", "toss+fast")
                and ft - e[0] <= FAR_SPLIT_GAP and (g.get("dRow") or 0.0) < TOSS_BALL_DOWN_PX
                and (f.get("dRow") or 0.0) >= TOSS_BALL_DOWN_PX and f.get("p1") is not None and g.get("p1") is not None
                and f["p1"][1] <= g["p1"][1] - FAR_SPLIT_DEEPER)


# A179 (S5; m1021 106:58.3 page time): a far serve with a toss anchor (start_of: the contact) can have its first sample
# past the net (p0 y -1.1 m; the contact y 11.4 m). Its serve tests use the contact, but the end and the return test used
# p0: a near event, and the rally filter saw the far flight before it as a return. With SERVE_CONTACT_END=1 the end
# and the return test of such a flight use its contact (time and place). Off by default (E397): the serve comes back,
# but a far rally shot with a false toss anchor (m1021 34:22.6, XS01 BROKEN) becomes a serve event; the old p0 view saw
# it as a return. SERVE_CONTACT_END=1 turns it on.
SERVE_CONTACT_END = os.environ.get("SERVE_CONTACT_END", "0") == "1"


def contact_view(f):
    """A179 (SERVE_CONTACT_END): flight f with t0 and p0 of its start for the serve tests (start_of), else f."""
    t, p = start_of(f)
    return dict(f, t0=t, p0=list(p)) if SERVE_CONTACT_END and t != f["t0"] else f


def serve_events(flights, t0, t1, rally_filter=None, toss_ball=None):
    """Serve events in [t0, t1]: list of (time, server near?, kind, flight). A toss and the fast
    flight after it (same end, within 1.5 s) make one event.
    rally_filter (default RALLY_FILTER): no event from a flight that returns a ball (is_return).
    toss_ball (E367; default TOSS_BALL): a far toss alone with a down flight after it is a "toss+ball" event (see
    TOSS_BALL_GAP)."""
    ev = []
    rally_filter = RALLY_FILTER if rally_filter is None else rally_filter
    toss_ball = TOSS_BALL if toss_ball is None else toss_ball
    for i, f in enumerate(flights):
        ft = start_of(f)[0]
        if not (t0 <= ft <= t1):
            continue
        kind = "serve" if is_serve(f) else "toss" if is_toss(f) else "fast" if is_fast_out(f) else None
        fc = contact_view(f)                         # A179
        if kind is None and toss_serve(f, ev, f["p0"][1] < 0, ft):
            kind = "serve"                           # A125: the serve after a near toss, with a larger fit rms
        elif kind is None and toss_fast(f, ev, f["p0"][1] < 0, ft):
            kind = "fast"                            # A172: the same for a fast flight
        if kind is None:
            continue
        near = fc["p0"][1] < 0
        if rally_filter and kind != "toss" and is_return(fc, return_pool(flights, i, ev, near, ft)):
            continue
        if kind == "toss" and near and not (ev and ev[-1][1] == near and ft - ev[-1][0] < 1.5):
            ev.append((ft, near, "nearToss", f))    # kept only to join a fast flight after it
            continue
        if ev and ev[-1][1] == near and ft - ev[-1][0] < 1.5:
            if kind != "toss" and ev[-1][2] in ("toss", "nearToss"):
                ev[-1] = (ft if SERVE_JOIN_CONTACT else ev[-1][0], near, "toss+" + kind, f)
            elif far_split(ev[-1], f, kind, ft):
                ev[-1] = (ft, near, ev[-1][2], f)        # A178: the serve flight after a partial one
            continue
        ev.append((ft, near, kind, f))
    # E10 check by eye (m1015): a toss alone at the near end was never a serve (the player walks
    # or bounces the ball). The 3D height of a ball near the camera is not reliable.
    if toss_ball:
        ev = [toss_ball_event(e, flights, rally_filter) if e[2] == "toss" and not e[1]
              and not any(x[1] == e[1] and x[2] not in ("toss", "nearToss") and 0 < x[0] - e[3]["t1"] < 1.5 for x in ev) else e
              for e in ev]
    return [e for e in ev if e[2] != "nearToss"]


def toss_ball_event(e, flights, rally_filter=False):
    """E367: the far toss event e as a "toss+ball" event at the start of the down flight after the toss, else e.
    rally_filter (E368): not when the down flight is a return (is_return, the pool of serve_events after this toss)."""
    toss = e[3]
    j = min((k for k, f in enumerate(flights) if 0 < f["t0"] - toss["t1"] <= TOSS_BALL_GAP), key=lambda k: flights[k]["t0"],
            default=None)
    nxt = None if j is None else flights[j]
    if nxt is None or nxt.get("dRow") is None or nxt["dRow"] < TOSS_BALL_DOWN_PX:
        return e
    if rally_filter and is_return(nxt, return_pool(flights, j, [e], False, nxt["t0"])):
        return e
    return (nxt["t0"], e[1], "toss+ball", nxt)


def main_events():
    """Serve events at the point starts: recall and server end."""
    tot = [0, 0, 0]
    for mid in wb.SINGLES:
        pts = json.load(open(os.path.join(lab.mdir(mid), f"flights_s{lab.BALL_TAG}.json")))
        ends = json.load(open(os.path.join(lab.mdir(mid), "ends.json")))
        sides = json.load(open(os.path.join(lab.mdir(mid), "sides.json")))
        n = det = ok = 0
        kinds = {}
        for pt, e, sd in zip(pts, ends, sides):
            n += 1
            ev = serve_events(pt["flights"], pt["start"] - 1.0, pt["start"] + 2.5)
            if not ev:
                continue
            det += 1
            ok += int(ev[0][1] == (sd["server"] == e["nearPlayer"]))
            kinds[ev[0][2]] = kinds.get(ev[0][2], 0) + 1
        tot = [tot[0] + n, tot[1] + det, tot[2] + ok]
        print(f"{mid}: serve event at {100 * det / n:.0f}% of the point starts, server end right {100 * ok / max(1, det):.1f}%, kinds {kinds}")
    print(f"ALL: serve event at {100 * tot[1] / tot[0]:.0f}%, server end right {100 * tot[2] / tot[1]:.1f}%")


# G7 (a), E155: the bounce fact is ball_bounce.events. With SERVE_LAND_EVENT=1 landing takes the court point of the
# bounce event of the flight (bounceEv, an index into the "events" list of the flights file) when there is one. On by
# default after E155 (manager); SERVE_LAND_EVENT=0 gives the old way (lab only: the app chain does not call landing).
SERVE_LAND_EVENT = os.environ.get("SERVE_LAND_EVENT", "1") == "1"


def landing(f, kinks, events=None):
    """Bounce of a serve flight: with SERVE_LAND_EVENT and events, the bounce event of the flight; else an anchored
    bounce, else a kink near the predicted landing time (homography position), else the ballistic landing.
    Returns (x, y, source)."""
    if SERVE_LAND_EVENT and events is not None and f.get("bounceEv") is not None:
        e = events[f["bounceEv"]]
        if e.get("kind") == "bounce" and e.get("court") is not None:
            return e["court"][0], e["court"][1], "event"
    if f.get("bounce"):
        return f["bounce"][0], f["bounce"][1], "anchor"
    lt = f.get("landT")
    if lt is not None and not np.isnan(f["land"][0]):
        near = [k for k in kinks if abs(k[0] - lt) < 0.12]
        if near:
            k = min(near, key=lambda k: abs(k[0] - lt))
            return k[3], k[4], "kink"
        return f["land"][0], f["land"][1], "fit"
    return np.nan, np.nan, "none"


def box_margin(x, y, server_near, side):
    """Distance (m) inside the correct service box (negative = out)."""
    s = 1.0 if server_near else -1.0        # the box is on the far side for a near server
    yy = y * s
    right_of_server_is_plus_x = server_near
    deuce_box_x_sign = -1.0 if right_of_server_is_plus_x else 1.0   # the receiver's right
    xs = deuce_box_x_sign if side == "deuce" else -deuce_box_x_sign
    xx = x * xs
    return min(yy, SL - yy, xx, SW - xx)


NET_Z, OUT_M = 0.7, -0.3


def serve_result(f, kinks, server_near, side, kind="", events=None):
    """Result of a serve flight: "net", "out", "in" or "unknown".
    Order: a toss alone -> unknown. A bounce anchor (seen bounce) decides in or out. Else net:
    the fitted height at the net plane is below NET_Z m, or the flight stops near the net
    (|end y| < 2.6 m, end z < 1.2 m). Else the landing from a kink or the fit.
    Tolerance: 0.3 m across; along the court 0.3 m for a far server and 1.0 m for a near
    server (the depth of a ball that flies away from the camera is the weak direction, E17a)."""
    if kind == "toss":
        return "unknown"
    tol_y = 1.0 if server_near else 0.3

    def inside(x, y):
        s_ = 1.0 if server_near else -1.0
        yy = y * s_
        xs = (-1.0 if server_near else 1.0) * (1.0 if side == "deuce" else -1.0)
        xx = x * xs
        return min(xx, SW - xx) > -0.3 and min(yy, SL - yy) > -tol_y
    x, y, src = landing(f, kinks, events)
    if src == "event":                              # G7 (a): the bounce event decides, as a seen bounce
        return "in" if inside(x, y) else "out"
    if f.get("bounce"):
        return "in" if inside(*f["bounce"]) else "out"
    if not np.isnan(f["netZ"]) and f["netZ"] < NET_Z:
        return "net"
    if abs(f["p1"][1]) < 2.6 and f["p1"][2] < 1.2 and not np.isnan(f["netZ"]) and f["netZ"] < 1.0:
        return "net"
    x, y, src = landing(f, kinks, events)
    if np.isnan(x):
        return "unknown"
    if inside(x, y):
        return "in"
    # E10b: for a near server, a kink or fit landing behind the service line is often the
    # return hit of the receiver (the ball is above the ground there). No decision.
    return "unknown" if server_near else "out"


def main_result():
    """E10: serve result for the serves at the point starts (they are in) and for the
    fault candidates before the points (they are serves that were not in)."""
    from fault_ball import MIN_GAP
    tot = {"own": {}, "cand": {}}
    for mid in wb.SINGLES:
        pp = os.path.join(lab.mdir(mid), f"preflights_s{lab.BALL_TAG}.json")
        if not os.path.exists(pp):
            continue
        pts = json.load(open(os.path.join(lab.mdir(mid), f"flights_s{lab.BALL_TAG}.json")))
        pre = json.load(open(pp))
        ends = json.load(open(os.path.join(lab.mdir(mid), "ends.json")))
        sides = json.load(open(os.path.join(lab.mdir(mid), "sides.json")))
        res = {"own": {}, "cand": {}}
        for pt, w, e, sd in zip(pts, pre, ends, sides):
            near = sd["server"] == e["nearPlayer"]
            ev = [x for x in serve_events(pt["flights"], pt["start"] - 1.0, pt["start"] + 2.5) if x[1] == near]
            if ev:
                r = serve_result(ev[0][3], pt["kinks"], near, sd["serveSide"], ev[0][2])
                res["own"][r] = res["own"].get(r, 0) + 1
            ev = [x for x in serve_events(w["flights"], w["w0"], pt["start"] - MIN_GAP) if x[1] == near]
            if ev:
                r = serve_result(ev[-1][3], w["kinks"], near, sd["serveSide"], ev[-1][2])
                res["cand"][r] = res["cand"].get(r, 0) + 1
        for k in res:
            for r, c in res[k].items():
                tot[k][r] = tot[k].get(r, 0) + c
        print(f"{mid}: serves at the point start {res['own']} | candidates before the point {res['cand']}")
    print(f"ALL: serves at the point start {tot['own']} | candidates before the point {tot['cand']}")


def main():
    tot = {"n": 0, "det": 0, "end": 0, "side": 0, "inbox": 0, "land": 0}
    for mid in wb.SINGLES:
        pts = json.load(open(os.path.join(lab.mdir(mid), f"flights_s{lab.BALL_TAG}.json")))
        ends = json.load(open(os.path.join(lab.mdir(mid), "ends.json")))
        sides = json.load(open(os.path.join(lab.mdir(mid), "sides.json")))
        c = {k: 0 for k in tot}
        margins = []
        for pt, e, sd in zip(pts, ends, sides):
            c["n"] += 1
            fl = [f for f in pt["flights"] if pt["start"] - 1.0 <= f["t0"] <= pt["start"] + 1.5 and is_serve(f)]
            if not fl:
                continue
            f = fl[0]
            c["det"] += 1
            server_near = f["p0"][1] < 0
            true_near = sd["server"] == e["nearPlayer"]
            c["end"] += int(server_near == true_near)
            # serve side: the server stands right of the center mark in the deuce court
            right = f["p0"][0] > 0 if server_near else f["p0"][0] < 0
            c["side"] += int((sd["serveSide"] == "deuce") == right)
            x, y, src = landing(f, pt["kinks"])
            if not np.isnan(x):
                c["land"] += 1
                m = box_margin(x, y, true_near, sd["serveSide"])
                margins.append(m)
                c["inbox"] += int(m > -0.3)
        for k in tot:
            tot[k] += c[k]
        mm = np.array(margins)
        print(f"{mid}: points {c['n']}, serve found {100 * c['det'] / c['n']:.0f}%, server end right {100 * c['end'] / max(1, c['det']):.1f}%, "
              f"serve side right {100 * c['side'] / max(1, c['det']):.1f}%, landing found {c['land']}, in the box (0.3 m) {100 * c['inbox'] / max(1, c['land']):.1f}%, "
              f"median margin {np.median(mm) if len(mm) else np.nan:.2f} m")
    t = tot
    print(f"ALL: points {t['n']}, serve found {100 * t['det'] / t['n']:.0f}%, server end right {100 * t['end'] / t['det']:.1f}%, serve side right {100 * t['side'] / t['det']:.1f}%, "
          f"in the box {100 * t['inbox'] / max(1, t['land']):.1f}% of {t['land']}")


if __name__ == "__main__":
    main()
    main_events()
    main_result()
