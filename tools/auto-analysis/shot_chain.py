"""E28: the shot chain of a rally, and the winner evidence from it.

Input: the fitted flights of a rally (ball_full.py), the ball events that the flights refer to
(ball_bounce.py: "bounce", "hit", "other", "end"), and the net events (net_events.py).
Output of build(): the list of shots in time order. One shot = one hit and the path of the ball
until the next hit:
    hit (who, when, how the hitter is known) -> flight -> net touch or bounce (where) -> flight after the bounce.
Rules of the chain (facts of the game, no tuned values):
  - A flight that starts at a bounce event is the same shot after its bounce.
  - A flight that starts at a hit event, or that flies in the opposite direction along the court,
    is a new shot. The hitter is the player at the end that the ball leaves.
  - The ball data has gaps. A flight in the same direction as the shot before it, after a long gap
    or with a start far behind the place where the shot before ended, is a new shot of the same
    player: the return of the other player between them was not seen ("gap").
evidence(): the last shot before the end of the rally gives one case (CASES) and the end of the
winner. The probability of each case is measured on the marked matches (fit_cases(), leave one
match out).
Usage: python shot_chain.py                    the measurement on the 554 marked points
       python shot_chain.py <work folder> <t0> <t1> ...   the chain of the rallies of a work folder
"""
import json, os, sys
import numpy as np

SW, BL, SL = 4.115, 11.885, 6.40      # m: half width of the singles court, baseline, service line
# A190 (E414): the lines have width (court_lines). SW, BL, SL are the outer edges of the lines (the rules), and the bounce
# place is the contact point of the ball. Off: in = the contact point inside the outer edge (margin > 0). On
# (CHAIN_LINE_TOUCH=1): a ball that touches any part of a line is in: the margin gets BALL_TOUCH, the half width of the
# contact (CHAIN_BALL_TOUCH_M; the ball radius 3.3 cm is the most generous value), and the box side of a serve goes to the far
# edge of the centre service line (5 cm wide, on the middle). touch() and centre_half() give the two parts.
# E414 user decision (2026-12-12): on by default with a 1.5 cm contact ("0" = the contact point). The full radius
# 3.3 cm lost 2 lab winners (lines called in that the labels give out) and library case L2D.
LINE_TOUCH = os.environ.get("CHAIN_LINE_TOUCH", "1") == "1"
BALL_TOUCH = float(os.environ.get("CHAIN_BALL_TOUCH_M", "0.015"))     # m: contact half width (ball radius 0.033)
CENTRE_HALF = 0.025                    # m: half the width of the centre service line (court_lines)
MIN_DUR = 0.15        # s: shortest flight that is used (10 samples at 60 fps; 6 samples at 30 fps)
MIN_N = 6             # samples
SAME_GAP = 0.6        # s: a flight in the same direction after a shorter gap is the same shot (as old_quantities)
NEW_GAP = 1.5         # s: after a longer gap it is a new shot (a tennis ball is in the air for less than this between two hits)
BACK_M = 3.0          # m: or a new shot if the flight starts this far behind the last known place of the ball
# CROSSED (held repair 2, S4 2027-01-02; the manager: point 57 of a match of the user, 40:18 to 40:24): a ball that was
# seen BACK_M or more past the net cannot come down on the side of its hitter without a hit of the other player.
# Physics: nothing but a racket sends a ball back over the net (a net cord drops it within a metre or two of the net;
# BACK_M also covers the depth error of a fit). So a bounce on the side of the hitter after that is the bounce of a
# return that was not seen, as came_back() says when the shot has a bounce on the other side. A time limit is not the
# fact: a high lob is in the air up to about 3.5 s before its first bounce (top 10 to 15 m: 2 x sqrt(2 h / g) = 2.9 to
# 3.5 s), and the bounce of point 57 came 2.96 s after the hit. The ball was not seen for 2.0 s there because the
# return was not tracked, not because it was a lob. CHAIN_CROSSED=0 gives the old way.
CROSSED = os.environ.get("CHAIN_CROSSED", "1") == "1"
CROSSED_LOG = []      # lab: (bounce time, shot time, reach m, where) of each bounce that CROSSED gives to a return
HIT_V = 8.0           # m/s along the court: a flight back that is faster than this is a hit (ball_bounce.HIT_V)
# A175 (S3): a bounce on the side of the hitter OWN_WIDE m or more outside a sideline is "out" (a mishit that never
# reached the net; the user's labels call it out, label_measure E170), not "own". The labeled points m1021 34:17.95,
# m1030 70:30.63 and m1021 48:49.14 are 1.5 to 2.4 m outside; 11 lab rows end this way, 10 with the right winner (E410). The
# winner does not change (the hitter loses in both cases). CHAIN_OWN_WIDE=0 gives the old way.
OWN_WIDE = float(os.environ.get("CHAIN_OWN_WIDE", "1.0"))
OWN_BACK = 0.5        # m: a bounce on the side of the hitter counts up to this distance behind the baseline
NET_AFTER = 0.7       # s: a net event belongs to a shot if it is not later than this after the last sample of the shot
# E32:
FIRST_STEEP = os.environ.get("CHAIN_FIRST_STEEP", "1") == "1"
STEEP, STEEP_Z, FIRST_DEEP = 0.7, 1.0, 3.0      # vertical / ground speed (35 degrees up); m, start height (a ball after its bounce starts lower); m before the baseline
OUT_LINE = os.environ.get("OUT_LINE", "1") == "1"
NET_NEAR = float(os.environ.get("NET_NEAR", "0.5"))     # m behind the net: a bounce nearer to the net than this is not a good shot (the place of a bounce has an error of 0.1 to 0.3 m)
SLOW = os.environ.get("CHAIN_SLOW", "1") == "1"
SLOW_V = 4.0          # m/s over the ground: a slower flight does not start a shot (a ball toss, a ball that drops at the net, a ball in the hand)
FIRST_WEAK = os.environ.get("CHAIN_FIRST_WEAK", "1") == "1"
# A88 (S3, E238; M2-I15): a long flight with a seen bounce and a fit rms of 5 to LOB_RMS (usable() keeps rms < 5) is a
# shot of the chain when its fit crosses the net in the direction of its speed: a high lob (iPhone 2026-03-17, 1908.91,
# rms 5.8, 100 samples, bounce seen) has a larger fit error, but its samples, its bounce and its side are facts.
# E238 lab: points found the same, winners 2 more right and 0 lost; Igor and Misha the same numbers. Default "1" (on:
# the rule of the manager, no loss); CHAIN_LOB_FIT=0 gives the old way. usable() (the shot count of chain.py, the
# overlay, the old rule) does not change.
LOB_FIT = os.environ.get("CHAIN_LOB_FIT", "1") != "0"
LOB_RMS, LOB_N = 10.0, 30        # px (2 x the usable() limit); samples (0.5 s at 60 fps): set before the count
FIRST_DUR, FIRST_GAP = 0.4, 0.6     # s: a weak first shot shorter than FIRST_DUR with no bounce and no net event, and FIRST_GAP before the next shot, is not a shot
PRED_SIGMA, PRED_AFTER = 1.0, 1.0   # m, s: the fit landing is a "predicted" end of a shot if its 1-sigma error and its time after the last sample are below these
PRED_ERR = 1.2        # m: the measured error of a fit landing (E33: median 1.1 to 1.6 m against the seen bounces). A predicted landing nearer to a line is "line", not in or out
LATE_BOUNCE = os.environ.get("CHAIN_LATE_BOUNCE", "1") == "1"
# E121 (found on Igor, E76 group B; values from physics): the serve shot starts at the racket contact, not at the toss.
# A toss goes up 1 m or more over the hand and falls back to the racket: 2 * sqrt(2 * 1.0 / 9.81) = 0.9 s; 0.7 s allows
# for the samples that are lost at the start. A toss higher than 2.5 m over the hand is not normal: 1.5 s at most.
# 9 m from the net: the toss area of serve_ball.is_toss.
SERVE_TIME = os.environ.get("CHAIN_SERVE_TIME", "1") == "1"
TOSS_DUR, TOSS_MAX, TOSS_GAP, TOSS_Y = 0.7, 1.5, 0.3, 9.0   # s, s, s (a split of the track at the contact), m
# E123: a toss exists only at the serve, and the toss is over the court (|x| < TOSS_X m, as serve_ball.is_toss). The
# serve is the first shot of a point, or the second when one false shot is before it (ball handling, E76 group C).
SERVE_SHOTS, TOSS_X = 2, 5.5
# Item 8 (E76 group C, found on Igor m1116): a toss exists only at the serve (E123). When the second shot has the toss, the
# first shot is ball handling before the serve, and it is removed. A first shot that starts at the serve place (TOSS_Y m or
# more from the net on the end of its hitter) stays: it can be a fault, and the second serve follows.
PRE_SERVE = os.environ.get("CHAIN_PRE_SERVE", "1") == "1"
LATE_S, LATE_V = 1.5, (0.5, 2.0)    # s after the last sample of the shot; lowest and highest mean ground speed to the bounce, as a factor of the fit speed
CONT = os.environ.get("CHAIN_CONT", "1") == "1"
CONT_GAP, CONT_M = float(os.environ.get("CONT_GAP", "0.35")), float(os.environ.get("CONT_M", "4.0"))   # s, m: see continuous()
# A105 (E294): a flight back that continuous() rejects is a new shot (the return of the other player) when an audio hit
# is in the gap and the fit is plausible (audio_return). Only 2 lab flights test the limits.
AUDIO_RETURN = os.environ.get("CHAIN_AUDIO_RETURN", "1") == "1"      # E294: on (manager decision; no lab loss)
AR_DB, AR_KMH, AR_M = 18.0, 80.0, 15.0     # dB: onset of the audio hit; km/h and m: the highest speed and start distance of the fit
NET_CONF, NET_DIR = 0.4, 0.3      # lowest confidence of a net event and of its direction (net_events.HINT_DIR)
# Item 6 group D (found on Igor m1116): the ball is dead after a shot into the net, out or on the side of the hitter. A later
# "shot" is ball handling, and the shot list stops there (see dead_stop).
DEAD_STOP = os.environ.get("CHAIN_DEAD_STOP", "1") == "1"
DEAD_GAP = 1.0       # s from the last sample of the dead shot to the next shot (lab: 95 % of the gaps between real rally shots are shorter)
# E147 (S3, image facts m1015 1424.68, m1020 2653.95, m1030 3632.93): the ball after a net touch. Default "ab" (manager
# decision after E149; "b" after E147); "0" gives the old way.
# "a": a net event that conflicts with the direction of the shot in the air and comes after the last sample of that shot
#      starts its own net shot (the flight of the shot into the net was dropped, for example by continuous()).
#      E149 fixes: not when the next shot is of the hitter of the event and is not the ball at the net (then the touch
#      belongs to that shot: m1020 3291.82); the time of the net shot is the last hit event after the shot in the air
#      and before the touch, else the touch minus NET_FLY_S (the time cut uses the hit time: m1015 1424.68).
# "b": after a shot with a net event, the next shots whose first flight starts less than NET_ROLL_M from the net and is
#      slower than NET_ROLL_KMH are the ball at the net (it rolls or bounces along the net), not shots.
# "ab": both.
NET_DEAD = os.environ.get("CHAIN_NET_DEAD", "ab")
NET_ROLL_M, NET_ROLL_KMH = 1.5, 40.0
NET_FLY_S, NET_HIT_BACK = 0.5, 1.5    # s: flight time to the net with no hit event; how far back a hit event can be
NET_NEXT_S = 0.5                      # s: the next shot owns a touch only if it starts not later than this after the touch
# Item 6 group E (found on Igor m1116): one real shot gives two shots of the two players, and one of them is weak (see drop_splits).
SPLIT = os.environ.get("CHAIN_SPLIT", "1") == "1"
SPLIT_DT = 0.45      # s between the starts of two shots of the two players (lab: 99 % of these times between two shots that are not weak are longer)
# Item 7 (E76 group A, found on Igor m1116): the time of a "back" shot (its hit flight is not seen) is the meeting point of
# the incoming and the outgoing ball (see back_time).
BACK_TIME = os.environ.get("CHAIN_BACK_TIME", "1") == "1"
BOUNCE_KEEP = 0.36   # speed along the court after a bounce / before it (lab: median of 1303 bounces, 25 to 75 %: 0.23 to 0.50)
# s: a meeting time up to this before the last sample of the incoming ball is that sample (item 9: at seen hits the hit is
# 0.04 s after that sample, median; lab back shots 0.1 to 0.3 s before it: an audio candidate after the sample for 81 %, after the
# old time for 40 %; more than 0.3 s before: no support). An earlier meeting time is not used.
HIT_EARLY = 0.3
AUDIO_DB, AUDIO_WIN = 9.0, (-0.02, 0.2)   # E71: an audio hit candidate of 9 dB or more comes 0 to 0.2 s after the hit
# E164 (S3; S4 E171 items 5, 7 and 1; manager approval after E164 step 1): the shot list of a rally starts at the serve in
# play. Lab marks start at the second serve; a first-serve fault or a toss before it gave a false first shot. Default
# "ab" (manager decision after E164); "0" gives the old way; "a", "b" (see serve_start). Only rally windows of chain.py
# give the serve events (build serves=...).
# A40 (S4 E176 rule c1): the letter "c" drops false first shots before a later serve in play. Default "abc" (manager
# decision after E199); "ab" gives the way before.
SERVE_START = os.environ.get("CHAIN_SERVE_START", "abc")
SL_MAX, SL_MIN = 3.0, 1.0  # s: (c) the serve in play is not more than SL_MAX after the first shot, SL_MIN or more after the shot before it
SS_GAP = 2.0           # s: (a) the next shot of the same end is this much or more after the first shot (E164: 8 lab rows)
SS_SERVE = (0.5, 1.3)  # s: (b) the serve event of the same end is this long after the first shot (E164: 0.6 to 1.2 s)
# E166/E167 (S3; manager approval in gap-program 288cba3b): a cause of false dead ends. Default "a" (manager decision after
# E168: the shot ends are right facts); "0" gives the old way.
# "a" (time order, see time_order): an event before the contact of a shot is not an event of that shot. E167: 15 of the 27
#     "own" ends of a first shot are the bounce event at the start of the first flight of the shot (lab: such an event is
#     0.02 to 0.06 s before the flight start, 90 %), on the side of the hitter: the ball came down there before the contact.
#     E168: 19 first shots "own" to "none" on the lab; 1 winner lost was right from a wrong fact (m1030 1817).
# Part "c" of E166 (a net event with no flight is no shot before a same-end shot) is removed after E168: it took any next
# shot of the same end, not a serve event, and it removed a real net stop (label s002, m1020 2653.92).
TIME_ORDER = os.environ.get("CHAIN_TIME_ORDER", "a")
# A31 (S3, manager item "serve against the service box", gap-program section 5): the first bounce of a serve shot is judged
# against the service box, not the full court (serve_margin). "0" (default) = the full court, as before. "e" = the serve
# shots are the shots at a serve event (serve_ball.serve_events, not a toss alone; the same end, SB_AT s), the shot that
# serve_start (b) moved to a serve event, and the serve in play after a removed serve (serve_start (a)); only before the
# first shot of the other end. "ef" = also the first shot of the row with no serve event.
# A34 (E194, after E193: 16 serves in play read "out"): the letter "m" ("em", "efm") adds three conditions: out only
# beyond the place error of the bounce (serve_tol), the box side only when the serve flight starts SB_SIDE_M or more from
# the middle, and the box test only for the first bounce after the serve contact (serve_first_bounce).
# A96 (S5, M2-I9): the letter "s" ("es", "efs") adds two conditions: the box side from the sideServe of the row (A55:
# the pose feet x of the server, else the serve flight; chain.py passes it as build(side=...)) when its server end is
# the end of the shot, else from x0 as before; and no box test for a serve in play (a shot of the other end and one
# more shot after the serve: players do not play on after a fault). E300: a plain box rule made 27 serve ends "out" on
# the A89 lab rows, 18 of them serves in play; the bounces were 0.1 to 3.9 m behind the far service line.
# A99 (S5, the user's review items 22 and 23: iPhone points 74 and 75): the letter "h" ("esh") with "s": a margin for each
# half. A serve bounce is out only when it is past a box line by more than the place error of its half (E222, A49 p90:
# near half y 0.16 m, x 0.04 m; far half y SB_FAR_Y, x 0.08 m). Past the margin it is out also when the players play on
# (point 75: a double fault, played on), and the point ends at that serve (_evidence). Inside the margin it is in.
# SB_FAR_PLAY (lab switch): the in-play exemption stays in the far half (E300: the wrong outs in play were 1 to 4 m
# behind the far service line).
# E301 (lab, 9 + 4 runs): with no in-play exemption every far margin loses 10 to 13 winners net (16 near-half serves in
# play go out); "esh", far 0.6 m, the exemption in both halves (SB_PLAY_ALL) gains 1 (5 right, 3 wrong), and fault
# clips, in/out and points found stay the same; "efsh" loses 4. The default is "esh" (manager rule: on with no loss).
# "0" gives the full court as before.
SERVE_BOX = os.environ.get("CHAIN_SERVE_BOX", "esh")
SB_NEAR_Y, SB_NEAR_X = 0.16, 0.04                                   # m: A99, the near-half margin (E222: y p90 0.12 to 0.16, x 0.04)
SB_FAR_Y = float(os.environ.get("CHAIN_SERVE_FAR_M", "0.6"))        # m: A99, the far-half depth margin (E222: y p90 0.30 to 0.52)
SB_FAR_X = 0.08                                                     # m: A99 (E222: x p90 0.05 to 0.08)
SB_FAR_K = float(os.environ.get("CHAIN_SERVE_FAR_K", "0"))           # A99 (lab): > 0 = the far depth margin is k x the bounce sigma
SB_FAR_PLAY = os.environ.get("CHAIN_SERVE_FAR_PLAY", "0") == "1"
SB_PLAY_ALL = os.environ.get("CHAIN_SERVE_PLAY_ALL", "1") == "1"   # A99 (E301): the in-play exemption in both halves (default)
SB_AT = 0.3            # s: the serve event is this near to the start of the first flight or to the time of the shot
SIDE_X = 0.3           # m: a serve flight that starts nearer to the middle has no known side (chain.serve_side)
# A173 (S3; the user's decision on the m001 labels, 2026-12-11: follow the play as the players did). An out bounce of a
# serve or of any shot that the players play on does not end the point and is not a fault, unless it is a clear out:
# past OUT_MARGIN m of its half. A clear out ends the point, and a hit after it is a likely false hit. OUT_MARGIN is
# inside the user's band of 0.30 to 0.50 m and comes from the line-call error of E378 (CALL_ERROR, the one-sided p95 of
# the labeled bounces: near half 0.19 m, far half 0.43 m): near 0.30 m (the band floor; the p95 is below it), far
# 0.45 m (the p95 0.43 m, rounded up). The user's guard: "played on" changes only the point flow, never the call: the
# serve keeps its box call (no in-play exemption of SB_PLAY_ALL), and an out shot keeps "end": "out" and its margin.
# export writes "playedOn", "outMargin" and "callError" on each out shot (the review contract with S4). A serve is in
# play as in A96 (serve_play: a shot of the other end and one more shot); a rally shot when a later shot comes before
# the last shot. CHAIN_PLAYED_ON=0 gives the old way (SB_PLAY_ALL and serve_out_last).
# E386 (lab bench): the clear-out cut loses. The detected clear outs before the last shot are often not real outs:
# serves 2 rows right and 7 wrong (most of them 2 to 4 m out: misdetections), rally shots 9 right and 10 wrong; winner
# right on matched points m1021 82.7 to 78.8 %. So CHAIN_PLAYED_ON_CUT (letters "s": the serves, "r": the rally shots)
# is off by default: the point flow is as before (the last shot decides; an out serve ends the point only when it is
# not in play), and only the call changes (a played-on serve keeps its box call).
PLAYED_ON = os.environ.get("CHAIN_PLAYED_ON", "1") != "0"
PO_CUT = os.environ.get("CHAIN_PLAYED_ON_CUT", "")
# E413 (the user's decision on A173): the cut only past CHAIN_PLAYED_ON_CUT_M m out, one value for both halves, because
# the bounce place is not precise yet; make it smaller when the place gets more precise. 0 = OUT_MARGIN of the half.
# Only the point flow uses it: the call, "outMargin" and "callError" of the export do not change.
PO_CUT_M = float(os.environ.get("CHAIN_PLAYED_ON_CUT_M", "0"))
OUT_MARGIN = {"near": 0.30, "far": 0.45}
CALL_ERROR = {"near": 0.19, "far": 0.43}
SB_SIDE_M = 1.0        # m: "m": the box side only from a serve flight start this far from the middle (E193: 6 of 7 wrong sides had 0.35 to 0.90 m)
SB_GAP = 0.05          # s: "m": a flight of the serve shot that starts this much after the contact and before the bounce
# A167 (S3, the user's iPhone point 23: a deuce serve from the near end in the ad box, judged in): the box side test of
# "h" needed the serve flight start SB_SIDE_M from the middle (E193: a side from the flight start near the middle is
# often wrong). A server who stands near the center mark starts the flight near the middle (point 23: x0 -0.62 m, the
# bounce 0.36 m in the wrong box). The side from the feet of the server (chain.serve_pose_side, A55) does not come from
# the flight: with SB_FEET_SIDE it counts also when the flight starts near the middle, if no flight start SB_SIDE_M or
# more from the middle has the other sign, and only for a serve shot at a serve event with the serve pattern or a toss
# (not a plain "fast" event: a fast ball can be the return of a missed serve; lab m1021 2278.8: the return of the near
# player took the serve event, and its bounce was judged as a serve). A side from the flight start alone keeps the old rule.
SB_FEET_SIDE = os.environ.get("CHAIN_SERVE_FEET_SIDE", "1") == "1"


def serve_side_x():
    """The smallest distance of the serve flight start from the middle for the box side test (m)."""
    return SB_SIDE_M if "m" in SERVE_BOX else SIDE_X


def touch(m):
    """A190: the margin of the ball to the outer edge of the line (m, positive = in): with LINE_TOUCH the ball radius more."""
    return m + BALL_TOUCH if LINE_TOUCH else m


def centre_half():
    """A190: the centre service line is part of both boxes: with LINE_TOUCH the box goes to its far edge."""
    return CENTRE_HALF if LINE_TOUCH else 0.0


def serve_margin(x, y, x0=None, side_x=None):
    """The margin of a serve bounce to the service box (m, positive = inside). x across, y along the serve (m after the
    net). Depth (service line SL) and the singles side lines always; the side of the box only when x0 (the x of the start
    of the serve flight) is side_x (default serve_side_x()) or more from the middle: the serve goes cross-court, so the
    bounce has the other sign."""
    side_x = serve_side_x() if side_x is None else side_x
    m = min(SW - abs(x), SL - y)
    if x0 is not None and abs(x0) >= side_x:
        m = min(m, (-x if x0 > 0 else x) + centre_half())
    return touch(m)


def serve_half_end(x, y, side, near_half, sigma=None):
    """A99: (end, margin) of a serve bounce with the margin of its half. x across, y along the serve (m after the net);
    side: the x side sign of the server (+1 / -1) or None (no side test); near_half: the bounce is in the near half (a far
    server). end: "out" when the bounce is past the depth line by more than the y margin of the half, or past a side
    line (singles line, center line) by more than the x margin; else "in". margin: the plain margin to the box.
    sigma: the place sigma of the bounce event (m) or None; with SB_FAR_K > 0 the far depth margin is SB_FAR_K x sigma."""
    ty, tx = (SB_NEAR_Y, SB_NEAR_X) if near_half else (SB_FAR_Y, SB_FAR_X)
    if not near_half and SB_FAR_K > 0 and sigma:                     # A99 (lab): the margin from the sigma of this bounce
        ty = SB_FAR_K * float(sigma)
    md = touch(SL - y)
    mx = SW - abs(x)
    if side is not None:
        mx = min(mx, (-x if side > 0 else x) + centre_half())
    mx = touch(mx)
    return ("out" if md < -ty or mx < -tx else "in"), min(md, mx)


def serve_half_side(sh):
    """A99: the side sign for the box side test of "h", or None. A side from the feet of the server (A167,
    SB_FEET_SIDE; a serve event that is not a plain "fast" event): always, unless the flight starts SB_SIDE_M or more
    from the middle on the other side. Else only when
    the serve flight starts SB_SIDE_M or more from the middle (A34, E193: 6 of 7 wrong box sides had a start 0.35 to 0.90 m from the middle) and the side of the
    row (serve_side_sign) has the same sign. iPhone 1459.6 (CC07, a point that was played): x0 0.51 m, the bounce
    1.12 m in the wrong box."""
    x0, sd = sh["serve"]["x0"], sh["serve"].get("side")
    if SB_FEET_SIDE and sd is not None and sh["serve"].get("feet") and sh["serve"].get("kind") not in (None, "fast"):  # A167
        return sd if abs(x0) < SB_SIDE_M or (sd > 0) == (x0 > 0) else None
    if abs(x0) < SB_SIDE_M or sd is None or (sd > 0) != (x0 > 0):
        return None
    return sd


def serve_tol(sigma):
    """A34: the place error of a serve bounce (m): with "m", the sigma of the bounce event when it has one, else LINE_M;
    without "m", 0 (the margin alone decides)."""
    if "m" not in SERVE_BOX:
        return 0.0
    return float(sigma) if sigma else LINE_M


def serve_end(m, sigma, tol=0.0):
    """The end of a serve bounce with the margin m to the box: "in" or "out" (out only beyond the place error)."""
    return "in" if m > -max(tol, serve_tol(sigma)) else "out"


def serve_first_bounce(sh, tb):
    """A34: True if the bounce at time tb can be the first bounce after the serve contact: no flight of the shot starts
    between the contact (the start of the first flight) and the bounce. A flight start between them is a bounce or a
    kink that the events did not see (E193: "first bounces" 1.5 to 4.4 m behind the service line). Without "m": True."""
    if "m" not in SERVE_BOX or not sh["fl"]:
        return True
    tc = sh["fl"][0]["t0"]
    return not any(tc + SB_GAP < f["t0"] < tb - SB_GAP for f in sh["fl"][1:])


def mark_serves(shots, serves, mode=None, side=None):
    """A31: sets sh["serve"] = {"x0": x of the serve flight start, "ev": True if a serve event} on each serve shot (see
    SERVE_BOX). Only the shots before the first shot of the other end can be serves. A96 ("s" in mode): also "side"
    (+1 / -1: the x side of the server, or None: not known) from side = the sideServe of the row (server near?, x > 0?)
    when its end is the end of the shot, else from x0 (abs(x0) >= serve_side_x()); and "play" (True: the serve is in
    play, see serve_play)."""
    mode = SERVE_BOX if mode is None else mode
    if mode == "0":
        return
    import serve_ball as sb
    # E376 (S4, manager way d): a shot whose flight is the far toss seen with a wrong depth (serve_ball.wrong_depth_toss,
    # with RETURN_TOSS) is no shot of the other end here (lab MS06, MS08: the toss came before the far serve in the row).
    toss = lambda p: sb.RETURN_TOSS and bool(p["fl"]) and sb.wrong_depth_toss(p["fl"][0])
    for i, sh in enumerate(shots):
        if any(p["near"] != sh["near"] and not toss(p) for p in shots[:i]):
            break
        if not sh["fl"] or sh.get("serve"):
            continue
        t0 = sh["fl"][0]["t0"]
        e = [x for x in (serves or ()) if bool(x[1]) == sh["near"] and x[2] != "toss"
             and min(abs(x[0] - t0), abs(x[0] - sh["t"])) <= SB_AT]
        if e:
            fl = e[0][3] if e[0][3] is not None else sh["fl"][0]       # the flight of the serve event, else of the shot
            sh["serve"] = {"x0": float(fl["p0"][0]), "ev": True, "kind": e[0][2]}    # A167: the kind of the serve event
        elif "tToss" in sh or sh.get("before") or ("f" in mode and i == 0):
            sh["serve"] = {"x0": float(sh["fl"][0]["p0"][0]), "ev": False}
        if "s" in mode and sh.get("serve"):
            sh["serve"]["side"] = serve_side_sign(sh, side)
            sh["serve"]["feet"] = serve_side_feet(sh, side)     # A167
            sh["serve"]["play"] = serve_play(shots, i)


def serve_side_sign(sh, side):
    """A96: the x side (+1 / -1) of the server of the serve shot sh, or None. side: the sideServe of the row (server
    near?, x > 0?) or None; it counts only when its end is the end of the shot. Else the start x of the serve flight."""
    if side is not None and bool(side[0]) == sh["near"]:
        return 1 if side[1] else -1
    x0 = sh["serve"]["x0"]
    return (1 if x0 > 0 else -1) if abs(x0) >= serve_side_x() else None


def serve_side_feet(sh, side):
    """A167: True if serve_side_sign took the side of sh from the feet of the server: side (the sideServe of the row)
    has the third value True (chain.serve_pose_side with feet=True) and its end is the end of the shot."""
    return bool(side is not None and len(side) > 2 and side[2] and bool(side[0]) == sh["near"])


def serve_out_last(shots, li):
    """A99: the last shot li, or the first serve shot before it that ends out (shot_end with "h": past the margin of its
    half) and has no later serve up to li: the point ends at that serve, and the shots after it are play after a fault
    (point 75: a double fault). A first-serve fault before a second serve does not end the point (S3 review): with two
    out serves, the point ends at the second serve."""
    if li is None:
        return li
    return next((i for i in range(li) if shots[i].get("serve") and shot_end(shots[i])[0] == "out"
                 and not any(shots[k].get("serve") for k in range(i + 1, li + 1))), li)


def bounce_half(sh):
    """A173: the half of the court of the bounce of a shot that crossed the net: "far" for a near hitter."""
    return "far" if sh["near"] else "near"


def clear_out(sh):
    """A173: True when the shot ends out by the cut margin or more: PO_CUT_M (E413), else OUT_MARGIN of its half."""
    kind, m = shot_end(sh)
    return kind == "out" and m is not None and -m >= (PO_CUT_M or OUT_MARGIN[bounce_half(sh)])


def played_on_last(shots, li):
    """A173 (PLAYED_ON): the last shot li, or the first shot before it where the point ends: an out serve that is not
    in play (A96 "play"), or with PO_CUT a clear out (a serve: "s"; a rally shot: "r"). A serve with a later serve up to li is a first-serve
    fault: the point goes on with the second serve (as serve_out_last)."""
    if li is None:
        return li
    for i in range(li):
        sh = shots[i]
        if shot_end(sh)[0] != "out":
            continue
        if sh.get("serve"):
            if any(shots[k].get("serve") for k in range(i + 1, li + 1)):
                continue
            if not sh["serve"].get("play") or ("s" in PO_CUT and clear_out(sh)):
                return i
        elif "r" in PO_CUT and clear_out(sh):
            return i
    return li


def serve_play_cut(shots, li):
    """A96: sets "play" of each serve shot again with only the shots up to the last shot li (last_shot; None = none):
    a later shot is ball handling after the point (E300 case: iPhone 3566, a long first serve, a weak return and a
    late shot of the server)."""
    n = -1 if li is None else li
    for i, sh in enumerate(shots):
        if sh.get("serve") and "play" in sh["serve"]:
            sh["serve"]["play"] = i <= n and serve_play(shots[:n + 1], i)


def serve_play_exempt(sh):
    """A96 / A99: True if a serve in play keeps the full-court test: always with "s" alone; with "h" only in the far half
    with SB_FAR_PLAY (past the margin a serve is out also when the players play on)."""
    if PLAYED_ON:                                    # A173: the call of a serve does not depend on the play
        return False
    if "h" not in SERVE_BOX or SB_PLAY_ALL:
        return True
    return SB_FAR_PLAY and sh["near"]


def serve_play(shots, i):
    """A96: True if the serve shots[i] is in play: a shot of the other end comes after it, and one more shot after that."""
    j = next((k for k in range(i + 1, len(shots)) if shots[k]["near"] != shots[i]["near"]), None)
    return j is not None and j + 1 < len(shots)
# TO_EPS (manager, after E167): the shortest real time from a contact to a bounce on the side of the hitter is longer.
# A shot to the other side bounces there first; an overhead near the net can bounce about 0.1 s after the contact,
# but on the other side, so the side test keeps it. A bounce on the side of the hitter after a contact comes after a
# net touch: the ball falls from the top of the net (0.9 m) to the ground in 0.43 s or more. The bounce event at the
# start of a flight is 0.06 s before the flight start to 0.02 s after it (lab, 4291 events).
TO_EPS = 0.15          # s after the start of the first flight


def kmh(f):
    return 3.6 * float(np.linalg.norm(f["v0"]))


def usable(f, min_speed=8.0):
    """The fit of the flight is reliable for the direction along the court. G7 (d): usable() and pos_ok() are the one
    filter of a good flight (also the old rule, the "shots" count of chain.py and the overlay of detect.py)."""
    return f["t1"] - f["t0"] >= MIN_DUR - 1e-6 and f["n"] >= MIN_N and f["rms"] < 5 and min_speed < kmh(f) < 230


def lob_ok(f, events, min_speed=8.0):
    """A88 (see LOB_FIT): a flight that usable() rejects only for its rms (5 to LOB_RMS), with LOB_N samples or more, a
    seen bounce (bounceEv with a court place), a start in the court box (pos_ok), and a fit that crosses the net in the
    direction of its speed (p0 and p1 on the two sides, p1 - p0 along v0)."""
    if not (f["t1"] - f["t0"] >= MIN_DUR - 1e-6 and f["n"] >= max(MIN_N, LOB_N) and 5 <= f["rms"] < LOB_RMS
            and min_speed < kmh(f) < 230 and pos_ok(f)):
        return False
    b = _ev(events, f.get("bounceEv"), "bounce")
    if b is None or b.get("court") is None:
        return False
    return f["p0"][1] * f["p1"][1] < 0 and (f["p1"][1] - f["p0"][1]) * f["v0"][1] > 0


def pos_ok(f):
    """The 3D start position is inside a large box around the court (also old_good)."""
    return abs(f["p0"][1]) < 25 and abs(f["p0"][0]) < 12


def _ev(events, i, kind):
    return events[i] if (events is not None and i is not None and events[i]["kind"] == kind) else None


def continuous(cur, f, b0):
    """E39. A flight that changes the direction of the ball starts where the ball was: at the bounce event at its start,
    or at the end of the last flight of the shot with a plausible position. False: the start of the fit is too far from
    that place for the time between them. Then the fit is wrong (a short piece after a bounce on the far side often
    gets a fit that flies back fast from a far place), and its direction is not a fact."""
    if cur["fl"][-1]["n"] < f["n"]:
        return True                        # the fit with more samples is the better one: a short piece does not reject a long flight
    if b0 is not None and b0.get("court") is not None:
        # The place of the event is exact only if the ball was on the ground there. The flight before it gives that.
        ref, t, v = b0["court"], b0["t"], 0.0
    else:
        g = next((x for x in reversed(cur["fl"]) if pos_ok(x)), None)
        if g is None or g["n"] < f["n"]:
            return True
        ref, t, v = g["p1"], g["t1"], float(np.linalg.norm(g["v0"]))
    gap = f["t0"] - t
    if gap > CONT_GAP:
        return True
    reach = CONT_M + max(gap, 0.0) * max(v, min(float(np.linalg.norm(f["v0"])), 70.0))
    return float(np.hypot(f["p0"][0] - ref[0], f["p0"][1] - ref[1])) <= reach


def audio_return(cur, f, audio):
    """A105: True if an audio hit (hits.npy rows: time, onset dB, ...) with an onset of AR_DB or more is after the last
    sample of the shot cur and not later than 0.05 s after the start of flight f, and the fit of f is plausible: pos_ok,
    slower than AR_KMH, and it starts less than AR_M from the end of the last flight of cur. Then f is the return of the
    other player, not a wrong fit (E39: a wrong fit flies back fast from a far place)."""
    if audio is None or not len(audio):
        return False
    g = cur["fl"][-1]
    if not (pos_ok(f) and kmh(f) < AR_KMH and np.hypot(f["p0"][0] - g["p1"][0], f["p0"][1] - g["p1"][1]) < AR_M):
        return False
    a = np.asarray(audio)
    return bool(np.any((a[:, 0] > g["t1"]) & (a[:, 0] <= f["t0"] + 0.05) & (a[:, 1] >= AR_DB)))


def build(flights, events, nets=(), min_speed=8.0, weak=True, audio=None, serves=None, side=None):
    """The shot chain. flights: the flights of the rally window, in time order. events: the event list
    that "ev0", "ev1" and "bounceEv" of the flights refer to (None = a flights file with no events).
    nets: net events of the same time range. weak: also use flights with a start position outside the
    court box (their direction is used, their positions are not).
    audio: the audio hit candidates (hits.npy: time, dB, ...) or None (for back_time).
    serves: the serve events of a rally window (serve_ball.serve_events) for serve_start, or None (no serve_start).
    side: the sideServe of the row (A55) for the service box (A96, SERVE_BOX "s"), or None.
    Returns a list of shots: {"t", "near", "how", "fl", "bounces", "net", "weak", "serve"}."""
    shots, cur = [], None
    for f in flights:
        if not (usable(f, min_speed) or (LOB_FIT and lob_ok(f, events, min_speed))) or (not weak and not pos_ok(f)):
            continue
        to_far = f["v0"][1] > 0
        s = 1.0 if to_far else -1.0
        b0, h0 = _ev(events, f.get("ev0"), "bounce"), _ev(events, f.get("ev0"), "hit")
        same = cur is not None and cur["near"] == to_far
        new, how, turn = True, "first", None
        hs = float(np.hypot(f["v0"][0], f["v0"][1]))
        slow = SLOW and hs < SLOW_V
        if slow and (cur is None or (same and f["t0"] - cur["fl"][-1]["t1"] >= SAME_GAP) or (not same and b0 is None)):
            continue                                          # E32: a slow flight that is not a part of the shot before it starts no shot
        if FIRST_STEEP and cur is None and b0 is None and f["p0"][2] > STEEP_Z and f["v0"][2] > STEEP * hs:
            continue                                          # E32b: the first shot of a rally does not go up this steeply from this height: a ball toss
        if same:
            gap = f["t0"] - cur["fl"][-1]["t1"]
            if b0 is not None and gap < SAME_GAP:
                new = False                                   # the same shot after its bounce
            elif h0 is not None and gap < SAME_GAP:
                new = False                                   # a hit event with no change of the direction: not a new shot
            elif gap < SAME_GAP:
                new = False
            else:
                back = pos_ok(f) and cur["reach"] is not None and f["p0"][1] * s < cur["reach"] - BACK_M
                new, how = (gap >= NEW_GAP or back), "gap"
            if not new and came_back(cur, [e for e in (b0, _ev(events, f.get("bounceEv"), "bounce")) if e is not None], "same"):
                # The ball bounced on the other side, and now it bounces on the side of the hitter: the other
                # player returned it. The return was not seen (or its fit has the wrong direction).
                new, how, to_far, s = True, "back", not to_far, -s
        elif cur is not None:
            if CONT and not continuous(cur, f, b0) and not (AUDIO_RETURN and audio_return(cur, f, audio)):
                # E39: the fit does not start where the ball was. It is not a new shot. Its bounce event is the bounce of the shot.
                if b0 is not None and b0["court"] is not None and came_back(cur, [b0], "notContinuous") and to_far != cur["near"]:
                    # The ball bounced on the other side before, and now it bounces on the side of the hitter: the other
                    # player returned it (the return was not seen). The fit agrees with the direction of the return.
                    cur = {"t": float(f["t0"]), "near": bool(to_far), "how": "back", "fl": [f], "bounces": [b0], "net": None,
                           "reach": b0["court"][1] * s, "weak": True, "serve": None}
                    shots.append(cur)
                    continue
                if b0 is not None and b0["court"] is not None and all(b0 is not x for x in cur["bounces"]):
                    cur["bounces"].append(b0)
                    cur["reach"] = max(cur["reach"] if cur["reach"] is not None else -99.0, b0["court"][1] * (1.0 if cur["near"] else -1.0))
                continue
            how = "hit" if h0 is not None else "back"
            if b0 is not None:
                # The direction changes at an event that passed the bounce test. A fast flight back: the other player
                # hit the ball there (on the rise after the bounce, or in the air: then the event is not on the ground).
                # A slow flight back: the bounce is real, and the direction of the short fit after it is not reliable.
                if abs(f["v0"][1]) >= HIT_V and b0.get("byLanding"):
                    # E40: the flight before this event came to the ground there: the bounce is real. The hit after it
                    # made no event. The new shot starts after the bounce, and the bounce stays with the shot before.
                    how = "back"
                    if b0["court"] is not None and all(b0 is not x for x in cur["bounces"]):
                        cur["bounces"].append(b0)
                    b0 = None
                elif abs(f["v0"][1]) >= HIT_V:
                    how, turn = "hit", b0
                    cur["bounces"] = [e for e in cur["bounces"] if e is not b0]
                    cur["returned"] = True
                    b0 = None
                elif CROSSED and came_back(cur, [b0], "slowBack"):
                    # CROSSED: the ball was on the other side (a bounce there, or seen BACK_M past the net), and now it
                    # bounces on the side of the hitter: the bounce of a return that was not seen (as in the other branches)
                    how = "back"
                else:
                    new, to_far, s = False, cur["near"], -s
        if new:
            if turn is not None:
                h0 = turn
            cur = {"t": float(h0["t"] if h0 is not None else f["t0"]), "near": bool(to_far), "how": how, "fl": [], "bounces": [],
                   "net": None, "reach": None, "weak": not pos_ok(f), "serve": None}
            shots.append(cur)
        cur["fl"].append(f)
        for e in (b0, _ev(events, f.get("bounceEv"), "bounce")):
            if e is not None and e["court"] is not None and all(e is not x for x in cur["bounces"]):
                cur["bounces"].append(e)
        if pos_ok(f):
            r = max(f["p0"][1] * s, f["p1"][1] * s)
            cur["reach"] = r if cur["reach"] is None else max(cur["reach"], r)
        for e in cur["bounces"]:
            cur["reach"] = e["court"][1] * s if cur["reach"] is None else max(cur["reach"], e["court"][1] * s)
    if FIRST_WEAK and len(shots) >= 2:
        a, b = shots[0], shots[1]
        s0 = 1.0 if a["near"] else -1.0
        # E32b: also a flight that starts near the baseline of the end it flies to (it did not come over the net in view)
        deep = FIRST_STEEP and not a["weak"] and a["fl"][0]["p0"][1] * s0 > BL - FIRST_DEEP
        if (a["weak"] or deep) and not a["bounces"] and a["fl"][-1]["t1"] - a["fl"][0]["t0"] < FIRST_DUR and b["fl"][0]["t0"] - a["fl"][-1]["t1"] > FIRST_GAP:
            shots.pop(0)                                      # E32: the hitter of the next shot came from this flight: now it is the first shot
            b["how"] = "first"
    if SPLIT:
        shots = drop_splits(shots)
    if SERVE_TIME:
        toss = [serve_time(sh) for sh in shots[:SERVE_SHOTS]]
        if PRE_SERVE and toss == [False, True] and (shots[0]["fl"][0]["p0"][1] * (-1.0 if shots[0]["near"] else 1.0) < TOSS_Y):
            shots.pop(0)
            shots[0]["how"] = "first"
    if "a" in TIME_ORDER:
        time_order(shots)
    if LATE_BOUNCE and events:
        late_bounces(shots, events)
    if BACK_TIME:
        back_time(shots, events, audio)
    # net events: each one belongs to the shot that is in the air at its time
    seen, alone = list(shots), []
    for e in nets:
        if e["kind"] != "net" or e["conf"] < NET_CONF:
            continue
        c = [i for i, sh in enumerate(seen) if sh["fl"][0]["t0"] - 0.05 <= e["t"] <= sh["fl"][-1]["t1"] + NET_AFTER
             and (i + 1 == len(seen) or e["t"] < seen[i + 1]["fl"][0]["t0"])]
        if c:
            sh = seen[c[-1]]
            if sh["near"] == bool(e["toFar"]):
                if sh["net"] is None:
                    sh["net"] = e
            elif e["dirConf"] >= 0.7 and sh["weak"]:
                sh["near"], sh["net"] = bool(e["toFar"]), e           # the net event knows the direction better than a weak flight
            elif ("a" in NET_DEAD and e["dirConf"] >= NET_DIR and e["t"] > sh["fl"][-1]["t1"]
                  and not _next_owner(seen, c[-1], e)):
                # E147 (a): the shot in the air ended before the touch: the touch is of a shot whose flight was not kept
                alone.append({"t": _net_hit_time(events, e, sh["fl"][-1]["t1"]), "near": bool(e["toFar"]), "how": "net",
                              "fl": [], "bounces": [], "net": e, "reach": None, "weak": True, "serve": None})
            else:
                sh.setdefault("netConflict", e)                       # the ball flies away from the net: not a touch by this shot
        elif e["dirConf"] >= NET_DIR:
            alone.append({"t": float(e["t"]), "near": bool(e["toFar"]), "how": "net", "fl": [], "bounces": [], "net": e,
                          "reach": None, "weak": True, "serve": None})      # the flight of this shot was not tracked
    shots = sorted(seen + alone, key=lambda sh: sh["t"])
    if "b" in NET_DEAD:
        shots = net_roll(shots)
    if serves is not None and SERVE_START != "0":
        shots = serve_start(shots, nets, serves, side=side)
    if serves is not None:
        mark_serves(shots, serves, side=side)      # A31 (after serve_start: the serve in play of (a))
    if "a" in TIME_ORDER:
        time_order(shots)
    return dead_stop(shots) if DEAD_STOP else shots


def time_order(shots):
    """E166 (a): an event before the contact of a shot is not an event of that shot. Removes from sh["bounces"]:
    - a bounce on the side of the hitter not later than TO_EPS after the start of the first flight of the shot (the ball
      came down there before the hit: the bounce of the ball before the serve or of the shot before, or the contact read as
      a bounce). A bounce on the other side at the start of the first flight stays: the contact was before it, and the
      track starts after the bounce.
    - a bounce before the serve contact of a first shot that serve_start (b) moved to the serve event ("tToss").
    The removed events go to sh["early"]. Called twice in build (before late_bounces, and after serve_start); a second
    call changes only the shots that serve_start moved."""
    for sh in shots:
        if not sh["fl"]:
            continue
        s = 1.0 if sh["near"] else -1.0
        t0 = sh["fl"][0]["t0"]

        def early(e):
            if "tToss" in sh and e["t"] < sh["t"]:
                return True
            return e["court"][1] * s < 0.0 and e["t"] <= t0 + TO_EPS
        rm = [e for e in sh["bounces"] if early(e)]
        if rm:
            sh["bounces"] = [e for e in sh["bounces"] if all(e is not x for x in rm)]
            sh.setdefault("early", []).extend(rm)


def serve_start(shots, nets, serves, mode=None, side=None):
    """E164: the shot list starts at the serve in play. serves: the serve events of the window (t, near, kind, ...) of
    serve_ball.serve_events. mode: SERVE_START when None.
    "b" (item 7): the first shot has a flight and a serve event (not a toss alone) of the same end SS_SERVE s after it,
        and no shot starts before that event: the shot started at the toss. Its time becomes the serve event (the serve
        contact); "tToss" keeps the old time.
    "a" (items 5 and 1): after "b". The first shot ends in the net or out, or has a cord event (net_events kind "cord":
        a let), and the next shot is of the same end SS_GAP s or more later (no shot of the other end between): the first
        shot is a serve before the serve in play. It goes out of the list. The next shot gets how "first" and
        "before" = {"shot": the removed shot, "cord": the cord event or None}; chain.py makes a fault clip at the removed
        shot (no clip with a cord event: a let is no fault). The form for any end of the first shot is not used: it also
        removed serves in play (E164 step 1: 35 lab rows, 4 of them serves in play).
    "c" (A40, S4 E176 rule c1): after "a". See serve_late."""
    mode = SERVE_START if mode is None else mode
    if not shots:
        return shots
    s0 = shots[0]
    if "b" in mode and s0["fl"]:
        t_next = shots[1]["t"] if len(shots) > 1 else float("inf")
        e = [x for x in serves if bool(x[1]) == s0["near"] and x[2] != "toss" and SS_SERVE[0] <= x[0] - s0["t"] <= SS_SERVE[1]
             and x[0] < t_next - 0.1]
        if e:
            s0["tToss"], s0["t"] = s0["t"], float(e[0][0])
    mark_serves(shots, serves, side=side)          # A31: (a) tests the end of a serve against the service box
    if "a" in mode and len(shots) >= 2:
        s1 = shots[1]
        t0, t1 = (s0["fl"][0]["t0"], s0["fl"][-1]["t1"]) if s0["fl"] else (s0["t"], s0["t"])
        cord = [e for e in nets if e["kind"] == "cord" and e["conf"] >= NET_CONF and t0 - 0.05 <= e["t"] <= t1 + NET_AFTER
                and e["t"] < s1["t"]]
        if s1["near"] == s0["near"] and s1["t"] - s0["t"] >= SS_GAP and (shot_end(s0)[0] in ("net", "out") or cord):
            s1["how"] = "first"
            s1["before"] = {"shot": s0, "cord": cord[0] if cord else None}
            shots = shots[1:]
    if "c" in mode:
        shots = serve_late(shots, serves)
    return shots


def at_serve(sh, serves):
    """A40: a serve event (not a toss alone) of the end of shot sh not more than SB_AT s from the shot time or from the
    start of its first flight."""
    t0 = sh["fl"][0]["t0"] if sh["fl"] else sh["t"]
    return any(bool(x[1]) == sh["near"] and x[2] != "toss" and min(abs(x[0] - t0), abs(x[0] - sh["t"])) <= SB_AT
               for x in serves)


def serve_late(shots, serves):
    """A40 (S4 E176 rule c1; cause A of E176: a wrong fit, a ball off the court or the ball bounce of the server 1.0 to
    2.6 s before the serve): the first shot k >= 1 at a serve event (at_serve), not more than SL_MAX s after the first
    shot and SL_MIN s or more after shot k - 1 (not a return after a serve), when no shot before k is at a serve event:
    the shots before k go out of the list (they are before the serve in play); shot k gets how "first"."""
    for k in range(1, len(shots)):
        if shots[k]["t"] - shots[0]["t"] > SL_MAX:
            break
        if at_serve(shots[k], serves) and shots[k]["t"] - shots[k - 1]["t"] >= SL_MIN:
            if any(at_serve(s, serves) for s in shots[:k]):
                break
            shots[k]["how"] = "first"
            return shots[k:]
    return shots


def _roll(sh):
    """E147 (b): the first flight of the shot starts less than NET_ROLL_M from the net and is slower than NET_ROLL_KMH."""
    return bool(sh["fl"]) and abs(sh["fl"][0]["p0"][1]) < NET_ROLL_M and kmh(sh["fl"][0]) < NET_ROLL_KMH


def _next_owner(seen, i, e):
    """E149: the shot after seen[i] is of the hitter of the net event e, starts not later than NET_NEXT_S after the touch,
    and is not the ball at the net: the touch is of it."""
    return (i + 1 < len(seen) and seen[i + 1]["near"] == bool(e["toFar"]) and seen[i + 1]["t"] <= e["t"] + NET_NEXT_S
            and not _roll(seen[i + 1]))


def _net_hit_time(events, e, t_prev):
    """E149: the time of a net shot with no flight: the last hit event after t_prev (the last sample of the shot before)
    and before the touch, not more than NET_HIT_BACK s before it; else the touch minus NET_FLY_S."""
    h = [x["t"] for x in (events or []) if x.get("kind") == "hit" and t_prev < x["t"] < e["t"] and e["t"] - x["t"] <= NET_HIT_BACK]
    return float(h[-1]) if h else float(e["t"]) - NET_FLY_S


def net_roll(shots):
    """E147 (b): removes the shots after a shot with a net event while their first flight starts less than NET_ROLL_M from
    the net and is slower than NET_ROLL_KMH (the ball rolls or bounces along the net after the touch)."""
    out, after_net = [], False
    for sh in shots:
        if after_net and _roll(sh):
            continue
        out.append(sh)
        after_net = sh["net"] is not None
    return out


def dead(sh):
    """True if the ball is surely dead after the shot: a net event and no bounce on the other side (a let cord goes on), a bounce
    out by more than the bounce place error (LINE_M), or a bounce on the side of the hitter."""
    s = 1.0 if sh["near"] else -1.0
    if sh["net"] is not None and not any(e["court"][1] * s > NET_NEAR for e in sh["bounces"]):
        return True
    k, m = shot_end(sh)
    return k == "own" or (k == "out" and m < -LINE_M)


def dead_stop(shots):
    """Item 6 group D: the shots up to the first dead shot that has a gap of DEAD_GAP or more to the next shot. The stop needs
    a returned shot before the dead shot (a shot "in" and a shot of the other player less than DEAD_GAP after it): before the
    return, a dead ball can be a fault (a second serve follows) or ball handling before the serve. The gap keeps a real return
    after a dead ball that was measured wrong (lab, 4 matches: these returns start 0.3 s after the last sample, median)."""
    def t0(sh):
        return sh["fl"][0]["t0"] if sh["fl"] else sh["t"]

    def t1(sh):
        return sh["fl"][-1]["t1"] if sh["fl"] else sh["t"]
    returned = False
    for i in range(len(shots) - 1):
        sh, nx = shots[i], shots[i + 1]
        gap = t0(nx) - t1(sh)
        if returned and gap >= DEAD_GAP and dead(sh):
            return shots[:i + 1]
        returned = returned or (shot_end(sh)[0] == "in" and nx["near"] != sh["near"] and gap < DEAD_GAP)
    return shots


def serve_time(sh):
    """E121: a shot that has a toss flight and then a faster flight from the same end: the hit is at the start of the
    faster flight. Toss flight: it starts TOSS_Y m or more from the net on the end of the hitter and lasts TOSS_DUR to
    TOSS_MAX s. The faster flight starts on the same end not later than TOSS_GAP s after the end of the toss flight.
    Returns True if the shot has a toss."""
    s = -1.0 if sh["near"] else 1.0                     # the end of the hitter: the near player is at y < 0
    fl = sh["fl"]
    for f, g in zip(fl, fl[1:]):
        if (f["p0"][1] * s >= TOSS_Y and abs(f["p0"][0]) < TOSS_X and TOSS_DUR <= f["t1"] - f["t0"] <= TOSS_MAX and g["p0"][1] * s >= TOSS_Y
                and 0.0 <= g["t0"] - f["t1"] <= TOSS_GAP and np.linalg.norm(g["v0"]) > np.linalg.norm(f["v0"])):
            if g["t0"] > sh["t"]:
                sh["t"] = float(g["t0"])
            return True
    return False


def meet_time(prev, sh, events):
    """The time at which the ball line of the shot sh, extended back, meets the incoming ball line of the shot prev (the other
    player), along the court (y). Incoming line: the last flight of prev; from its bounce (seen, else the fit landing of a flight
    that did not bounce yet) with BOUNCE_KEEP of its speed. None if the lines do not meet between the last sample of the incoming
    ball (- HIT_EARLY) and the first sample of sh. A time before the last incoming sample is that sample (item 9)."""
    fi = [f for f in prev["fl"] if pos_ok(f)]
    if not fi or not sh["fl"] or not pos_ok(sh["fl"][0]):
        return None
    fi, fo = fi[-1], sh["fl"][0]
    ti, yi, vi = fi["t0"], fi["p0"][1], fi["v0"][1]
    post = events is not None and fi.get("ev0") is not None and events[fi["ev0"]]["kind"] == "bounce"
    bl = [e for e in prev["bounces"] if e["t"] > fi["t1"] - 0.05]
    if bl:
        e = min(bl, key=lambda e: e["t"])
        ti, yi, vi = e["t"], e["court"][1], vi * BOUNCE_KEEP
    elif not post and fi.get("landT") is not None and fi.get("land") is not None and fi["landT"] > fi["t1"] - 0.05:
        ti, yi, vi = fi["landT"], fi["land"][1], vi * BOUNCE_KEEP
    vo = fo["v0"][1]
    if vi * vo >= 0:
        return None
    t = (fo["p0"][1] - yi + vi * ti - vo * fo["t0"]) / (vi - vo)
    return min(max(t, fi["t1"]), fo["t0"]) if fi["t1"] - HIT_EARLY <= t <= fo["t0"] else None   # item 9: the hit is not before the last incoming sample


def back_time(shots, events, audio=None):
    """Item 7: a "back" shot starts at its first seen flight, often 0.2 to 0.9 s after the hit. Its time becomes the meet_time
    with the shot before (lab, 4 matches: the error at seen hit events has a median of 0.06 s; an audio candidate follows the
    new time for 77 % of the back shots, the old time for 40 %, a random time for 40 %). With audio: the old time stays if an
    audio candidate follows it and none follows the new time."""
    au = None if audio is None or not len(audio) else np.asarray(audio)[np.asarray(audio)[:, 1] >= AUDIO_DB, 0]

    def heard(t):
        return au is not None and bool(((au >= t + AUDIO_WIN[0]) & (au <= t + AUDIO_WIN[1])).any())
    for prev, sh in zip(shots, shots[1:]):
        if sh["how"] != "back" or prev["near"] == sh["near"]:
            continue
        t = meet_time(prev, sh, events)
        if t is None or (heard(sh["t"]) and not heard(t)):
            continue
        sh["t"] = float(t)


def drop_splits(shots):
    """Item 6 group E: two shots of the two players that start less than SPLIT_DT apart, of which one is weak (its start is
    outside the court box), are one shot: the weak one is a broken fit of the other one. The weak shot is removed. A bounce of a
    later weak shot on the other side of the kept shot goes to the kept shot."""
    out = []
    for sh in shots:
        pv = out[-1] if out else None
        if (pv is not None and pv["near"] != sh["near"] and pv["weak"] != sh["weak"] and pv["fl"] and sh["fl"]
                and sh["fl"][0]["t0"] - pv["fl"][0]["t0"] < SPLIT_DT):
            if sh["weak"]:
                s = 1.0 if pv["near"] else -1.0
                for e in sh["bounces"]:
                    if e["court"][1] * s > 0 and all(e is not x for x in pv["bounces"]):
                        pv["bounces"].append(e)
                        pv["reach"] = e["court"][1] * s if pv["reach"] is None else max(pv["reach"], e["court"][1] * s)
                continue
            if pv["how"] == "first":
                sh["how"] = "first"
            out[-1] = sh
            continue
        out.append(sh)
    return out


def late_bounces(shots, events):
    """E36: a bounce event that no shot has, after the last sample of a shot and before the next shot. The track of
    the ball stopped in the air, and the flight after the bounce is too short to use, so no flight of the shot refers
    to the event. The shot gets the bounce if it is on the other side of the net, not later than LATE_S after the last
    sample, and at a distance that agrees with the speed of the last flight."""
    owned = {id(e) for sh in shots for e in sh["bounces"]}
    for i, sh in enumerate(shots):
        if sh["bounces"] or not sh["fl"] or sh.get("returned"):
            continue
        f = sh["fl"][-1]
        if not pos_ok(f):
            continue
        s = 1.0 if sh["near"] else -1.0
        t_next = shots[i + 1]["t"] if i + 1 < len(shots) else f["t1"] + LATE_S
        hs = float(np.hypot(f["v0"][0], f["v0"][1]))
        for e in events:
            if e["kind"] != "bounce" or e["court"] is None or id(e) in owned or not f["t1"] < e["t"] <= min(t_next, f["t1"] + LATE_S):
                continue
            v = float(np.hypot(e["court"][0] - f["p0"][0], e["court"][1] - f["p0"][1])) / (e["t"] - f["t0"])
            if e["court"][1] * s > 0 and LATE_V[0] * hs <= v <= LATE_V[1] * hs:
                sh["bounces"].append(e)
                owned.add(id(e))
                break


def came_back(sh, evs, where=""):
    """True if one of the bounce events evs is more than BACK_M behind a bounce of the shot that is on the other side.
    CROSSED: also when the ball of the shot was seen BACK_M or more past the net (its reach), and the bounce is on the side
    of the hitter."""
    s = 1.0 if sh["near"] else -1.0
    far = [e["court"][1] * s for e in sh["bounces"] if e["court"][1] * s > 0]
    for e in evs:
        if far and e["court"] is not None and all(e is not x for x in sh["bounces"]) and e["court"][1] * s < min(0.0, max(far) - BACK_M):
            if where == "slowBack":                       # CROSSED: this branch asks came_back() only with CROSSED
                CROSSED_LOG.append((float(e["t"]), float(sh["t"]), float(max(far)), where + ":farBounce"))
            return True
    if not CROSSED or sh["reach"] is None or sh["reach"] < BACK_M:
        return False
    for e in evs:
        if e["court"] is not None and all(e is not x for x in sh["bounces"]) and e["court"][1] * s < 0.0:
            CROSSED_LOG.append((float(e["t"]), float(sh["t"]), float(sh["reach"]), where))
            return True
    return False


def first_bounce(sh):
    """(x, across; y, along the court in the direction of the shot (m after the net); time; sigma m) or None."""
    if not sh["bounces"]:
        return None
    e = min(sh["bounces"], key=lambda e: e["t"])
    s = 1.0 if sh["near"] else -1.0
    return float(e["court"][0]), float(e["court"][1] * s), float(e["t"]), float(e["conf"] or 0.0)


def shot_end(sh, tol=0.0):
    """The end of a shot as a fact: (kind, margin m). kind: "net", "own" (the bounce is on the side of the
    hitter), "in", "out", "none" (not seen). margin: distance to the nearest line (positive = inside)."""
    if sh["net"] is not None:
        return "net", None
    b = first_bounce(sh)
    if b is None:
        return "none", None
    x, y = b[0], b[1]
    if y < -(BL + OWN_BACK):
        return "none", None           # behind the baseline of the hitter: not a bounce of a shot that flies to the net
    if y < NET_NEAR:
        if OWN_WIDE > 0 and abs(x) >= SW + OWN_WIDE:
            return "out", SW - abs(x)  # A175: a mishit far outside a sideline on the side of the hitter
        return "own", min(y, 0.0)     # E32: also a bounce right behind the net: the ball touched the net and dropped
    if SERVE_BOX != "0" and sh.get("serve") and serve_first_bounce(sh, b[2]) and not ("s" in SERVE_BOX and sh["serve"].get("play") and serve_play_exempt(sh)):
        if "h" in SERVE_BOX:                        # A99: the margin of the half of the bounce
            return serve_half_end(x, y, serve_half_side(sh), not sh["near"], b[3])
        if "s" in SERVE_BOX:                        # A96: the side sign of the server (serve_side_sign), or no side test
            sd = sh["serve"].get("side")
            m = serve_margin(x, y, None if sd is None else float(sd), 0.5)
        else:
            m = serve_margin(x, y, sh["serve"]["x0"])   # A31: a serve must land in the service box
        return serve_end(m, b[3], tol), m
    m = touch(min(SW - abs(x), BL - y))
    return ("in" if m > -tol else "out"), m


# E74 (G7): the net test of the old rule (winner_sweep.decide, match_decode.PARAMS net_back and net_fwd) in the chain.
NET_STOP = os.environ.get("CHAIN_NET_STOP", "1") == "1"
STOP_BACK, STOP_FWD, STOP_Z = 4.0, 2.0, 1.8     # m before and after the net plane along the shot; highest end of the flight
# A97 (E291): a net call must agree with the landing. (a) No "net" (old rule) or "stop" call when the fit landing of the
# same flight is past the net and in by more than PRED_ERR. (b) No "net_lo" call when a later good flight before the time
# cut crosses the net higher than NET_HI_Z. iPhone points 9, 11 and 26 (A95): net heights 0.71 m and 0.75 m with an in
# landing 1.6 m and 3.1 m past the net; a later flight over the net at 2.5 m after a net event with dirConf 0.33.
NET_LAND = os.environ.get("CHAIN_NET_LAND", "0") == "1"
NET_HI_Z = 1.0        # m: a flight that crosses the net higher than this did not touch the net
# A103 (E293): net calls from weak evidence. "p" = a net event does not decide when a good flight of the same shot spans
# the net in its samples (net_pass). "x" = an extrapolated net height (the samples of the run end before the net) of
# 0.85 m or less does not decide alone: the old rule gives no decision when its landing is in (old_decide).
NET_WEAK = os.environ.get("CHAIN_NET_WEAK", "x")      # E293: "x" on (no loss), "p" off (lab loss)
# A118 (iPhone points 9 and 11, A112 net call class): net calls against a ball that passed the net.
# "r" = a net event with a weak direction (dirConf < 0.7) does not decide when a later good flight before the time cut
# comes back over the net toward the hitter higher than NET_HI_Z, between the net posts (returned_over_net). After a net
# touch the ball stays on the side of the hitter, so a ball from the other side means that the shot passed the net.
# Then the old rule decides. On (E287: no lab change; iPhone point 9 goes from a wrong winner to no winner).
# "y" = the net height of the old rule (0.85 m) does not say "not in" when the samples of the run end past the net
# zone of the old rule (end_y > net_fwd): the ball was tracked on the other side, so it passed the net (passed_net).
# On (manager decision 5fb9ab5e: right in principle; the 3 lab rows that it loses were right by luck. E287: iPhone
# point 11 gets the right winner).
NET_CALL = os.environ.get("CHAIN_NET_CALL", "ry")
NET_POST_X = 5.485 + 0.914     # m: the net posts, 0.914 m outside the doubles sidelines (ITF rules)
# A157 (S4 E338/E339): a net cord. CHAIN_NET_OVER=1: a net call of the last shot (kind "net") with a ball bounce event
# NET_OVER_Y m past the net (on the side of the receiver, |x| <= NET_OVER_X) in NET_OVER_S s after the net event gives
# the case "net_over_hi" or "net_over_lo": the ball went over the net after the touch, and the hitter wins. The bounce
# position does not decide (Igor 5842: x 6.4 m, the hitter won). E338: 3 wrong net rows (lab m1020 4122, Misha 2655,
# Igor 5842; the hitter won in all 3) and no right row; the thresholds were chosen with all rows in view. The case has
# no measured probability: case_prob gives it the value of the net case that it replaces (net_hi or net_lo).
# Default "0" (off) until a check on a match that was not used to choose it.
NET_OVER = os.environ.get("CHAIN_NET_OVER", "0") == "1"
NET_OVER_S, NET_OVER_Y, NET_OVER_X = 1.5, (1.0, 13.0), 6.5


def net_pass(sh):
    """A103 "p": True if a good flight of the shot sh that ends before its net event starts on the side of the hitter
    and ends more than 0.5 m past the net plane (its samples span the net)."""
    s = 1.0 if sh["near"] else -1.0
    return any(usable(f) and pos_ok(f) and f["t1"] <= sh["net"]["t"] + 0.1 and f["p0"][1] * s < -0.5 and f["p1"][1] * s > 0.5
               for f in sh["fl"])


def landed_in(f, s):
    """A97 (a): True if the fit landing of flight f is past the net and in by more than PRED_ERR. s: 1.0 if the shot
    goes to the far end, else -1.0. The fit must have OLD_LAND_N samples (the usable fit landing of the old rule)."""
    land = f.get("land")
    if land is None or f["n"] < OLD_LAND_N or not np.all(np.isfinite(land[:2])):
        return False
    x, y = float(land[0]), float(land[1]) * s
    return min(SW - abs(x), BL - y, y) > PRED_ERR


def crossed_high(flights, t_from, t_to, min_speed=8.0):
    """A97 (b): True if a good flight that starts after t_from and before t_to crosses the net plane (its first and last
    samples are on the two sides) at a height above NET_HI_Z (netZ of ball_3d.landing)."""
    for f in flights:
        z = f.get("netZ")
        if not t_from < f["t0"] < t_to or z is None or not np.isfinite(z) or z <= NET_HI_Z:
            continue
        if f["p0"][1] * f["p1"][1] < 0 and usable(f, min_speed) and pos_ok(f):
            return True
    return False


def returned_over_net(flights, sh, t_to, min_speed=8.0):
    """A118 "r": True if a good flight that starts after the net event of the shot sh and before t_to crosses the net
    plane toward the hitter of sh at a height above NET_HI_Z, between the net posts (|x| < NET_POST_X at the net plane,
    linear between the first and the last sample)."""
    s = 1.0 if sh["near"] else -1.0
    for f in flights:
        z = f.get("netZ")
        if not sh["net"]["t"] < f["t0"] < t_to or z is None or not np.isfinite(z) or z <= NET_HI_Z:
            continue
        if f["v0"][1] * s < 0 and f["p0"][1] * f["p1"][1] < 0 and usable(f, min_speed) and pos_ok(f):
            a = f["p0"][1] / (f["p0"][1] - f["p1"][1])
            if abs(f["p0"][0] + a * (f["p1"][0] - f["p0"][0])) < NET_POST_X:
                return True
    return False


def net_over(sh, events):
    """A157 (NET_OVER): True if a ball bounce event is NET_OVER_Y m past the net on the side of the receiver of shot sh,
    with |x| <= NET_OVER_X, in NET_OVER_S s after the net event of sh."""
    s, tn = (1.0 if sh["near"] else -1.0), sh["net"]["t"]
    for e in events or []:
        c = e.get("court")
        if e.get("kind") == "bounce" and tn < e["t"] <= tn + NET_OVER_S and c is not None and c[0] is not None and c[1] is not None:
            if NET_OVER_Y[0] <= c[1] * s <= NET_OVER_Y[1] and abs(c[0]) <= NET_OVER_X:
                return True
    return False


def passed_net(q, p):
    """A118 "y": True if the samples of the run of the old rule end past the net zone (end_y > net_fwd)."""
    return bool("y" in NET_CALL and q["end_y"] > p["net_fwd"])


def net_stop(sh, t_last):
    """True if the ball of a shot with no net event and no bounce event stopped at the net: the last flight of the shot
    that starts before t_last ends 4 m before to 2 m after the net plane, lower than 1.8 m (the old rule: "in the net").
    NET_LAND: not if the fit landing of that flight is in (landed_in)."""
    if sh["net"] is not None or sh["bounces"]:
        return False
    fl = [f for f in sh["fl"] if f["t0"] < t_last and pos_ok(f)]
    if not fl:
        return False
    s = 1.0 if sh["near"] else -1.0
    if NET_LAND and landed_in(fl[-1], s):
        return False
    return -STOP_BACK < fl[-1]["p1"][1] * s < STOP_FWD and fl[-1]["p1"][2] < STOP_Z


def after_bounce(sh):
    """Seconds for which the ball was tracked after the first bounce of the shot."""
    b = first_bounce(sh)
    if b is None or not sh["fl"]:
        return 0.0
    return max(0.0, sh["fl"][-1]["t1"] - b[2])


def last_shot(shots, t_end, t_cut):
    """Index of the last shot that starts before t_end + t_cut (winner_ball.T_CUT: later shots are ball handling), or None."""
    c = [i for i, sh in enumerate(shots) if (sh["fl"][0]["t0"] if sh["fl"] else sh["t"]) < t_end + t_cut]
    return c[-1] if c else None


# ---------------------------------------------------------------- the old rule (G7 step 1)
# The landing test of the old rule (E16: winner_ball.analyse, winner_sweep.decide, match_decode.case_key), moved into the
# chain with the same decisions (G7, manager decision 5199e697). The chain uses its decision only when the last shot has
# no net, bounce or stop fact (cases "old_*" and "back_*"). The old rule has its own filter, run and bounce: the last run
# of good flights in one direction, its first low kink (the kink rule) or else the fit landing of its first flight.
OLD_LAND_N = 20                    # samples of a flight with a usable fit landing, at 60 fps (0.32 s)
# G7 step 3: the seen bounce of the old rule. "event" = the bounce event at the end of a flight of the run (ball_bounce, the
# one bounce fact of the chain); "kink" = the kink rule (a low kink in the court area, before G7 step 3).
OLD_BOUNCE = os.environ.get("CHAIN_OLD_BOUNCE", "event")
# A101 class 3 (iPhone point 61, S4 A95): a slow flight that starts right after a bounce event at the end of the flight
# before it is the same ball after the bounce, not a new shot. With CHAIN_BOUNCE_FLIGHT=1 the old rule (and so the
# "back_*" cases) does not use it (post_bounce). On by default (manager decision after E282: right in principle; the lab
# winners do not change, 3 right rows get "Not sure"). CHAIN_BOUNCE_FLIGHT=0 gives the old way.
BOUNCE_FLIGHT = os.environ.get("CHAIN_BOUNCE_FLIGHT", "1") != "0"
BF_DT, BF_KMH = 0.1, 25.0          # s after the bounce event; km/h
# A101 class 4 (point 67): with CHAIN_EARLY_OLD=1 a chain decision from an "_early" case (a later shot was probably not
# tracked) yields to the old rule when the old rule has a flight with a landing (src 1 or 2) that starts after the last
# flight of the last chain shot: the case is "old_" + the case of the old rule (evidence). Off (E282: the lab loses
# winners).
EARLY_OLD = os.environ.get("CHAIN_EARLY_OLD", "0") != "0"
# A104 class 5 (iPhone point 21, S4 A95): with CHAIN_HANDLING=1 a shot that bounces more than HANDLE_BACK m behind a
# baseline, or a weak shot that comes down on the side of the hitter, starts the ball handling after the point: the
# chain stops at the shot before it and decides from that shot (handling_start, evidence). Off (E283: the lab loses 5
# right winners; a ball out by more than 3 m and a weak own shot are often the real end of a lab point).
HANDLING = os.environ.get("CHAIN_HANDLING", "0") != "0"
HANDLE_BACK = 3.0
# A111 (HC09, A109 triage): a narrow HANDLING. With CHAIN_HANDLE_OUT=1 a shot that bounces more than HANDLE_BACK m
# behind a baseline starts the ball handling only when the shot before it ends "out": the ball was dead, and the deep
# ball is the return of the ball to the server. The chain decides from the "out" shot (handling_out). It applies only
# when HANDLING is off.
HANDLE_OUT = os.environ.get("CHAIN_HANDLE_OUT", "1") != "0"        # E286: on (no lab change; HC09 passes)
# A111 (HC17, iPhone point 61): with CHAIN_LAND_CONTRA=1 the old rule does not use the fit landing of a flight of the
# run when the next flight of the same run starts before that landing (BF_DT s margin) and more than PRED_ERR m past it
# (toward the net): the ball was still in the air there. It takes the fit landing of the next flight (land_flight).
LAND_CONTRA = os.environ.get("CHAIN_LAND_CONTRA", "1") != "0"      # E286: on (manager decision: right in principle; the lab -1, m1030 2344, was right by luck)
# A104 class 2 (point 12): with CHAIN_PRED_LINE=1 a rally with no decision (case "none") whose last shot has a predicted
# landing in the "line" zone (predicted_end: |margin| < PRED_ERR) gets the winner of that landing with the graded
# probability Phi(|margin| / PRED_ERR) in place of 0.5 (case "pred_line", r["pGraded"]; chain doubt "c": "Not sure").
# On (E283: no lab row changes; iPhone point 12 gets the right winner). CHAIN_PRED_LINE=0 gives the old way.
PRED_LINE = os.environ.get("CHAIN_PRED_LINE", "1") != "0"
# A120 (E297, E298; the missed-shot class of A112): with CHAIN_RETURN_IN a shot that bounces in (case "in") is not the
# last shot of the rally when a bounce event inside the court lines (+ RI_M m) in the half of its hitter comes RI_T0 to
# RI_T1 s after its bounce (return_in): the receiver returned the ball in, and the return was not tracked. The receiver
# wins (case "ret_in"). On (manager decision: right in principle; E297: lab +3 -1, iPhone +1, point 108).
# CHAIN_RETURN_IN=0 gives the old way.
RETURN_IN = os.environ.get("CHAIN_RETURN_IN", "1") != "0"
RI_T0, RI_T1, RI_M = 0.3, 2.5, 0.1


def set_fps(fps):
    """E28: the sample count of a usable fit landing for a ball track with fps samples in each second (the same time)."""
    global OLD_LAND_N
    OLD_LAND_N = max(8, int(round(20 * fps / 60.0)))


def old_good(f, min_speed=8.0):
    """A good flight of the old rule: the one filter (G7 d), usable() and pos_ok()."""
    return usable(f, min_speed) and pos_ok(f)


def post_bounce(flights, i, events):
    """A101 (BOUNCE_FLIGHT): True when flights[i] starts less than BF_DT s after the bounce event at the end of the
    flight before it and is slower than BF_KMH: the ball after the bounce, not a new shot."""
    if i == 0 or not events:
        return False
    b = flights[i - 1].get("bounceEv")
    if b is None:
        return False
    return 0.0 <= flights[i]["t0"] - float(events[b]["t"]) < BF_DT and kmh(flights[i]) < BF_KMH


def old_quantities(pt, t_cut, min_speed=8.0):
    """The quantities of the last shot of the old rule (before G7: winner_ball.analyse), or None if there is no
    good flight that starts before the end + t_cut. The seen bounce: OLD_BOUNCE; else the fit landing of the first
    flight of the run."""
    T = pt["end"]
    fl = [f for i, f in enumerate(pt["flights"]) if old_good(f, min_speed) and f["t0"] < T + t_cut
          and not (BOUNCE_FLIGHT and post_bounce(pt["flights"], i, pt.get("events")))]
    if not fl:
        return None
    run = [fl[-1]]
    for f in fl[-2::-1]:
        if (f["v0"][1] > 0) == (run[0]["v0"][1] > 0) and run[0]["t0"] - f["t1"] < 0.6:
            run.insert(0, f)
        else:
            break
    to_far = run[0]["v0"][1] > 0
    s = 1.0 if to_far else -1.0
    bounce, src = None, 0
    if OLD_BOUNCE == "event" and "events" not in pt:
        raise ValueError("old rule (G7 step 3): the window has no \"events\"; read a flights file with events "
                         "(fullflights_s0.35.json of ball_full.py, or lab_points: flights_s%s.json)" % EV_TAG)
    events = pt.get("events")
    for f in run if OLD_BOUNCE == "event" and events else []:
        if f.get("bounceEv") is not None:            # this flight ends at a bounce event
            e = events[f["bounceEv"]]
            bounce, src = (e["court"][0], e["court"][1], e["t"]), 2
            break
    for k in pt["kinks"] if OLD_BOUNCE == "kink" else []:   # the kink rule: a kink where the ball is low, inside the court area
        t = k[0]
        if t < run[0]["t0"] + 0.1 or t > run[-1]["t1"] + 0.3:
            continue
        pre = [f for f in run if 0 <= t - f["t1"] < 0.2]
        post = [f for f in run if 0 <= f["t0"] - t < 0.2]
        low = (pre and pre[-1]["p1"][2] < 0.7) or (post and post[0]["p0"][2] < 0.6 and post[0]["v0"][2] > 0)
        if low and abs(k[3]) < 12 and abs(k[4]) < 22:
            bounce, src = (k[3], k[4], t), 2
            break
    lf = run[land_flight(run, s)]                    # A111: run[0], or a later flight with LAND_CONTRA
    if bounce is None and not np.isnan(lf["land"][0]) and lf["n"] >= OLD_LAND_N and lf["landT"] < T + 1.5:
        bounce, src = (lf["land"][0], lf["land"][1], lf["landT"]), 1
    crossed = any(f["p1"][1] * s > 0.5 for f in run) or (bounce is not None and bounce[1] * s > 0)
    q = {"to_far": to_far, "src": src, "n_run": len(run), "n_pts": sum(f["n"] for f in run), "speed": kmh(run[0]),
         "t_rel": run[0]["t0"] - T, "t_end_rel": run[-1]["t1"] - T, "net_z": run[0]["netZ"], "crossed": crossed,
         "start_y": run[0]["p0"][1] * s, "start_z": run[0]["p0"][2], "end_y": run[-1]["p1"][1] * s, "end_z": run[-1]["p1"][2],
         "bx": np.nan, "by": np.nan, "margin": np.nan, "n_flights": len(fl), "coverage": pt["coverage"], "sigma": np.nan}
    if bounce is not None:
        bx, by = bounce[0], bounce[1] * s
        q.update(bx=abs(bx), by=by, margin=min(SW - abs(bx), BL - by, by), b_rel=bounce[2] - T)
    return q


def old_decide(q, p):
    """The decision of the old rule (before G7: winner_sweep.decide): True = the near player wins, None = no decision.
    p: margin (a bounce out by less than this is in), net_back and net_fwd (the net test), optional z (landing sigma)."""
    if q is None:
        return None
    land_in = old_landed_in(q)
    if -p["net_back"] < q["end_y"] < p["net_fwd"] and q["end_z"] < 1.8 and not q["src"] == 2 and not land_in:
        return not q["to_far"]                         # in the net: the hitter loses
    if q["src"] == 0:
        return None
    if q["src"] == 1 and p.get("z", 0) > 0 and not np.isnan(q.get("sigma", np.nan)) and abs(q["margin"] + p["margin"]) < p["z"] * q["sigma"]:
        return None
    is_in = q["margin"] > -p["margin"] and (np.isnan(q["net_z"]) or q["net_z"] > 0.85 or land_in or passed_net(q, p))
    if "x" in NET_WEAK and not is_in and q["margin"] > -p["margin"] and q["end_y"] < 0.5:
        return None                                    # A103 "x": only an extrapolated net height says "not in"
    return q["to_far"] if is_in else not q["to_far"]


def old_landed_in(q):
    """A97 (a) for the old rule: NET_LAND and the landing of the run (fit or seen) is past the net and in by more than
    PRED_ERR. Then the net test and the net height (0.85 m) do not make a "net" or "out" decision."""
    return bool(NET_LAND and q["src"] >= 1 and q["margin"] > PRED_ERR)


def old_case_key(q, p):
    """The case of a decision of the old rule (before G7: match_decode.case_key). "early" = the last shot starts more than 4 s
    before the end (a later shot was probably missed)."""
    early = q["t_rel"] < -4
    land_in = old_landed_in(q)
    if -p["net_back"] < q["end_y"] < p["net_fwd"] and q["end_z"] < 1.8 and q["src"] != 2 and not land_in:
        return "net_early" if early else "net"
    is_in = q["margin"] > -p["margin"] and (np.isnan(q["net_z"]) or q["net_z"] > 0.85 or land_in or passed_net(q, p))
    if is_in:
        return "in_seen" if q["src"] == 2 else ("in_early" if early else "in")
    return "out_early" if early else ("out_seen" if q["src"] == 2 else "out")


def old_rule(pt, t_cut, p):
    """(quantities, decision, case) of the old rule for the window pt (needs "kinks" and "coverage")."""
    q = old_quantities(pt, t_cut, p["min_speed"])
    w = old_decide(q, p)
    return q, w, (old_case_key(q, p) if w is not None else None)


# ---------------------------------------------------------------- winner evidence

LINE_M = 0.3          # m: a bounce nearer to a line than this is a "line" case (the position error of a bounce event, E17d-2: 90 % below 0.28 m)
EARLY = -4.0          # s: the last shot starts more than this before the end: a later shot was probably not tracked (old_case_key)
# The cases, and the probability that the decision of the case is right (all 4 marked matches, T_CUT -1.5, events of E32;
# fit_cases() measures them; use_lomo_cases() gives each lab match the table of the other 3 matches).
# E38d: fitted with the detections of the fine-tuned ball weights (each match with weights that did not see it).
# E74: fitted again with the cases "stop" and "stop_early" (the net test of the old rule in the chain).
CASE_P = {"back_in": 0.58, "back_stop": 0.85, "in": 0.88, "in_early": 0.83, "in_line": 0.79, "in_line_early": 0.83, "net_hi": 0.97, "net_lo": 0.8, "old_in": 0.7, "old_in_early": 0.75, "old_in_seen": 0.75, "old_net": 0.5, "old_out": 0.72, "old_out_early": 0.55, "old_out_seen": 0.94, "out": 0.96, "out_early": 0.9, "out_line": 0.83, "out_line_early": 0.75, "own": 0.8, "own_early": 0.61, "stop": 0.87, "stop_early": 0.83}
CASE_P["ret_in"] = CASE_P["ret_in_early"] = 0.75      # A120 (E297): the fit_cases value (3 + 2 * P_DEC) / (4 + 2) of the 4 lab rows (3 right)
CASES_BY_MATCH = None
TEXT = {"net": "the ball touched the net and stayed on the side of the hitter", "own": "the ball came down on the side of the hitter",
        "out": "the ball bounced out", "in": "the ball bounced in and no return was seen",
        "back": "the end of this shot was not seen", "stop": "the flight of the ball ends low near the net", "old": "no bounce or net event; the fitted flight decides", "none": "nothing is known"}


def evidence(pt, nets, t_cut, p=None, min_speed=8.0, old=None):
    """The winner evidence of the window pt (_evidence). p: the parameters of the old rule (old_rule; None = no old
    rule, for example the shots of a fault candidate). old: the result (q, w, case) of old_rule(pt, t_cut, p) if the
    caller has it already (one computation). r["old"]: the quantities, the decision and the case of the old
    rule (for the "lastShot" of the result and for CHAIN=0)."""
    if old is not None:
        q, w_old, old_case = old
    else:
        q, w_old, old_case = old_rule(pt, t_cut, p) if p is not None else (None, None, None)
    r = _evidence(pt, nets, t_cut, q, w_old, old_case, min_speed)
    k = handling_start(r["shots"], r["last"]) if HANDLING and r["last"] is not None else None
    if k is None and HANDLE_OUT and not HANDLING and r["last"] is not None:
        k = handling_out(r["shots"], r["last"])      # A111: the narrow rule
    if k is not None:                                # A104: decide from the shot before the ball handling
        sh = r["shots"][k]
        pt = dict(pt, end=(sh["fl"][0]["t0"] if sh["fl"] else sh["t"]) - t_cut)
        q, w_old, old_case = old_rule(pt, t_cut, p) if p is not None else (None, None, None)
        r = _evidence(pt, nets, t_cut, q, w_old, old_case, min_speed)
        r["handling"] = k
        if r["last"] == k - 1 and r["case"].endswith("_early"):
            r["case"] = r["case"][:-len("_early")]   # the next shot is known (the handling): no shot was missed
    if PRED_LINE and r["case"] == "none" and r["last"] is not None:
        sh = r["shots"][r["last"]]
        pe = predicted_end(sh, pt.get("events"))
        if pe is not None and pe["end"] == "line":   # A104: the winner of the landing, graded
            r["nearWins"] = sh["near"] if pe["margin"] > 0 else (not sh["near"])
            r["case"], r["pGraded"] = "pred_line", phi(abs(pe["margin"]) / PRED_ERR)
    if EARLY_OLD and r["case"].endswith("_early") and r["last"] is not None and w_old is not None and q["src"] in (1, 2):
        sh = r["shots"][r["last"]]
        if sh["fl"] and pt["end"] + q["t_rel"] > sh["fl"][-1]["t1"]:     # A101: a later flight with a landing
            r["nearWins"], r["case"] = w_old, "old_" + old_case
    r["events"] = pt.get("events")
    r["old"] = {"q": q, "nearWins": w_old, "case": old_case}
    r["hitDoubt"] = hit_doubt(r["shots"], r["last"], pt.get("audio"))
    if pt.get("pose10") is not None and r["last"] is not None and not r["case"].startswith(POSE_SKIP):
        ph = pose_hitter(pt["pose10"], r["shots"][r["last"]]["t"])     # A140: the hitter of the deciding shot by the pose
        if ph is not None:
            r["poseHitter"] = {"near": ph[0], "margin": round(ph[1], 2)}
            if POSE10 and r["nearWins"] is not None and ph[0] != r["shots"][r["last"]]["near"] and abs(ph[1]) >= PH_MARGIN:
                r["nearWins"], r["poseFlip"] = (not r["nearWins"]), True     # the other player hit the deciding shot
    return r


# A140 (E365): the hitter of the deciding shot from the 10 fps pose (pose_dense.py, pose10.npy). E363/E364: the player
# with the larger arm_out (the wrist distance from the hip center, in torso lengths) within PH_WIN s of a labeled
# contact is the hitter in 63 of 64 lab shots and 70 of 73 held-out shots. The field "poseHitter" is always there when
# the row has pose10; POSE10 (off by default) flips the winner when the pose says the other player hit the deciding
# shot by PH_MARGIN or more. The cases of POSE_SKIP do not decide from the last shot of the chain.
POSE10 = os.environ.get("CHAIN_POSE10", "0") == "1"
PH_WIN, PH_MARGIN, PH_CONF = 0.2, float(os.environ.get("CHAIN_PH_MARGIN", "0.5")), 0.3
POSE_SKIP = ("old_", "back_", "none", "late_")


def arm_out(k):
    """The arm_out of feat_players.person_feats for a 17 x 3 keypoint array, or NaN when the body is not seen."""
    sh, hip, wr = k[[5, 6]], k[[11, 12]], k[[9, 10]]
    if min(sh[:, 2].min(), hip[:, 2].min()) <= PH_CONF or wr[:, 2].max() <= PH_CONF:
        return np.nan
    torso = np.linalg.norm(sh[:, :2].mean(0) - hip[:, :2].mean(0)) + 1e-3
    good = wr[wr[:, 2] > PH_CONF]
    return float(np.linalg.norm(good[:, :2] - hip[:, :2].mean(0), axis=1).max() / torso)


def pose_hitter(rows, t):
    """(near, margin): the player with the larger max arm_out within PH_WIN s of t (rows of pose10.npy: t, player
    0 = near / 1 = far, box, 17 x 3 keypoints), and the near max minus the far max. None if a player has no pose."""
    rows = np.asarray(rows)
    if not len(rows):
        return None
    k = np.abs(rows[:, 0] - t) <= PH_WIN
    best = []
    for side in (0, 1):
        v = [arm_out(r[6:].reshape(17, 3)) for r in rows[k & (rows[:, 1] == side)]]
        v = [x for x in v if np.isfinite(x)]
        if not v:
            return None
        best.append(max(v))
    return bool(best[0] > best[1]), float(best[0] - best[1])


# E333 (A112 P1, manager 2026-12-10): a doubt about the hitter of the deciding shot. Only a field of the export: no
# decision reads it. Labels (the user's 292 contacts, lab camera): a near shot has an audio hit of 14 dB or more in 92 %,
# a far shot in 10 %. Lab rows (A110): "quiet" 19 rows, 9 wrong; "fast" 31 rows, 11 wrong (all rows: 96 wrong of 551).
HD_DB, HD_WIN, HD_FAST = 14.0, 0.12, 0.9     # dB of the audio onset; s around the shot time; s from the contact before


def hit_doubt(shots, li, audio):
    """The doubt about the hitter of the deciding shot shots[li] (E333), or None.
    "fast": the shot is less than HD_FAST s after the shot before it (the ball needs about 1 s to cross the court: one of
    the 2 contacts is a false shot). "quiet": the chain says near, and no audio hit (hits.npy rows: time, onset dB, ...)
    of HD_DB dB or more is within HD_WIN s of the shot time. None: no doubt, no deciding shot, or no audio for "quiet"."""
    if li is None or not 0 <= li < len(shots):
        return None
    t = shots[li].get("t")                     # .get: a shot of a test stub can have only some keys
    t0 = shots[li - 1].get("t") if li > 0 else None
    if t is None:
        return None
    if t0 is not None and t - t0 < HD_FAST:
        return "fast"
    if shots[li].get("near") and audio is not None and len(audio):
        a = np.asarray(audio)
        k = (a[:, 0] >= t - HD_WIN) & (a[:, 0] <= t + HD_WIN)
        if not k.any() or a[k, 1].max() < HD_DB:
            return "quiet"
    return None


def handling_out(shots, last):
    """A111 (HANDLE_OUT): the index of the first shot after the serve, up to the last shot, that bounces more than
    HANDLE_BACK m behind a baseline when the shot before it ends "out" (shot_end), or None."""
    for k in range(1, last + 1):
        b = first_bounce(shots[k])
        if b is not None and abs(b[1]) > BL + HANDLE_BACK and shot_end(shots[k - 1])[0] == "out":
            return k
    return None


def land_flight(run, s):
    """A111 (LAND_CONTRA): the index of the flight of the run whose fit landing the old rule uses: 0, or later when
    the next flight starts before the landing (+ BF_DT s) and more than PRED_ERR m past it toward the net."""
    k = 0
    while LAND_CONTRA and k + 1 < len(run) and not np.isnan(run[k]["land"][0]):
        f, g = run[k], run[k + 1]
        if g["t0"] < f["landT"] + BF_DT and (g["p0"][1] - f["land"][1]) * s > PRED_ERR:
            k += 1
        else:
            break
    return k


def handling_start(shots, last):
    """A104 (HANDLING): the index of the first shot after the serve, up to the last shot, that starts the ball handling
    (a bounce more than HANDLE_BACK m behind a baseline, or a weak shot that comes down on the side of the hitter), or
    None."""
    for k in range(1, last + 1):
        b = first_bounce(shots[k])
        if b is not None and abs(b[1]) > BL + HANDLE_BACK:
            return k
        if shots[k]["weak"] and shot_end(shots[k])[0] == "own":
            return k
    return None


def phi(z):
    """The standard normal distribution function."""
    import math
    return 0.5 * (1.0 + math.erf(z / math.sqrt(2.0)))


def return_in(sh, events):
    """A120 (RETURN_IN): True when a bounce event inside the court lines (+ RI_M m) in the half of the hitter of shot sh
    comes RI_T0 to RI_T1 s after the first bounce of sh (a return of the receiver that was not tracked and landed in)."""
    b = first_bounce(sh)
    if b is None or not events:
        return False
    s = -1.0 if sh["near"] else 1.0                  # the sign of the court y in the half of the hitter
    for e in events:
        if e.get("kind") == "bounce" and e.get("court") and b[2] + RI_T0 < e["t"] <= b[2] + RI_T1:
            x, y = float(e["court"][0]), float(e["court"][1])
            if y * s > NET_NEAR and abs(x) <= SW + RI_M and abs(y) <= BL + RI_M:
                return True
    return False


def predicted_end(sh, events):
    """E32. A shot with no seen end: the landing of the fit of its last flight ("end" event of ball_bounce.py), if the
    fit is good. Returns {"t", "end" ("in", "out", "line" = too near to a line for a decision, "own"), "court", "margin", "sigma"} or None. This is for the display.
    The winner evidence does not use it: the old rule uses the same landing with its measured probability."""
    if not sh["fl"] or events is None:
        return None
    i = sh["fl"][-1].get("ev1")
    e = events[i] if i is not None else None
    if e is None or e["kind"] != "end" or e.get("court") is None or e.get("conf") is None or e["conf"] > PRED_SIGMA:
        return None
    if not -0.05 <= e["t"] - sh["fl"][-1]["t1"] <= PRED_AFTER:
        return None
    s = 1.0 if sh["near"] else -1.0
    x, y = float(e["court"][0]), float(e["court"][1]) * s
    if y < -(BL + OWN_BACK):
        return None
    kind, m = ("own", min(y, 0.0)) if y < NET_NEAR else (lambda m: ("line" if abs(m) < PRED_ERR else "in" if m > 0 else "out", m))(touch(min(SW - abs(x), BL - y)))
    return {"t": round(float(e["t"]), 3), "end": kind, "court": [round(x, 2), round(y * s, 2)], "margin": round(m, 2), "sigma": round(float(e["conf"]), 2)}


def _evidence(pt, nets, t_cut, q, w_old, old_case, min_speed=8.0):
    """Winner evidence of a rally from its shot chain.
    pt: {"end", "flights", "events"}; nets: the net events of the window; t_cut: winner_ball.T_CUT;
    q, w_old, old_case: the quantities, the decision and the case of the old rule (old_rule) for the same window.
    Returns {"nearWins": bool or None, "case", "shots", "last": index of the last shot or None}.
    Order of the facts of the last shot: net event; bounce event (on the side of the hitter, out, in);
    else the old rule (kink or fit landing). "back_": the old rule decided from the shot before the last
    shot of the chain (it did not use the last flight)."""
    shots = build(pt["flights"], pt.get("events"), nets, min_speed, audio=pt.get("audio"), serves=pt.get("serves"), side=pt.get("sideServe"))
    li = last_shot(shots, pt["end"], t_cut)
    if "s" in SERVE_BOX:                             # A96: a serve is in play only by shots before the time cut
        serve_play_cut(shots, li)
    if PLAYED_ON:                                    # A173: the point ends at a clear out or an out serve not in play
        li = played_on_last(shots, li)
    elif "h" in SERVE_BOX:                           # A99: the point ends at a serve that is out past the margin
        li = serve_out_last(shots, li)
    old = (lambda pre: (w_old, pre + old_case) if w_old is not None else (None, "none"))
    if li is None:
        # No shot starts before the time cut (a short rally). Then the cut has no sense: the last shot before the
        # end decides if it has a fact. Cases "late_...": too rare in the marked matches for a measured probability.
        lj = last_shot(shots, pt["end"], 0.0)
        kind = shot_end(shots[lj])[0] if lj is not None else "none"
        if kind != "none" and w_old is None:
            return {"nearWins": shots[lj]["near"] if kind == "in" else (not shots[lj]["near"]), "case": "late_" + kind, "shots": shots, "last": lj}
        w, case = old("old_")
        return {"nearWins": w, "case": case, "shots": shots, "last": None}
    sh = shots[li]
    kind, m = shot_end(sh)
    e = "_early" if sh["t"] - pt["end"] < EARLY else ""
    # same: the old rule used the first flight of the last shot (else its decision is about a shot before it).
    same = bool(q is not None and sh["fl"] and abs((pt["end"] + q["t_rel"]) - sh["fl"][0]["t0"]) < 1e-6)
    # G7 step 2b: no FIRST_DT override. The kink rule of the old rule does not remove the bounce event of the chain.
    if kind == "net" and NET_LAND and sh["net"]["dirConf"] < 0.7 and crossed_high(pt["flights"], sh["net"]["t"], pt["end"] + t_cut, min_speed):
        kind = "none"                                  # A97 (b): a later flight goes over the net high; the old rule decides
    if kind == "net" and "r" in NET_CALL and sh["net"]["dirConf"] < 0.7 and returned_over_net(pt["flights"], sh, pt["end"] + t_cut, min_speed):
        kind = "none"                                  # A118 "r": a later flight comes back over the net high; the old rule decides
    if kind == "net" and "p" in NET_WEAK and net_pass(sh):
        kind = "none"                                  # A103 "p": a flight of the shot passes the net; the old rule decides
    if kind == "net":
        w, case = (not sh["near"]), "net_" + ("hi" if sh["net"]["dirConf"] >= 0.7 else "lo")
        if NET_OVER and net_over(sh, pt.get("events")):
            w, case = sh["near"], "net_over_" + case[len("net_"):]    # A157: a net cord; the hitter wins
    elif kind == "own":
        w, case = (not sh["near"]), "own" + e
    elif kind == "out":
        w, case = (not sh["near"]), "out" + ("_line" if OUT_LINE and m > -LINE_M else "") + e      # E32: "out" near a line is its own case, as "in"
    elif kind == "in":
        w, case = sh["near"], "in" + ("_line" if m < LINE_M else "") + e
        if RETURN_IN and return_in(sh, pt.get("events")):
            w, case = (not sh["near"]), "ret_in" + e     # A120: a return of the receiver landed in
    elif NET_STOP and net_stop(sh, pt["end"] + t_cut):
        w, case = (not sh["near"]), "stop" + e
    else:
        w, case = old("old_")
        if not same:
            # The old rule did not use the last flight: its decision is about a shot before the last shot.
            # The chain facts of that shot have priority: "in" = the last shot is its return, and the end of the
            # return is not known. Net, out, own side = the ball after it is not a rally shot.
            prev = [x for x in shots[:li] if q is not None and x["fl"] and abs((pt["end"] + q["t_rel"]) - x["fl"][0]["t0"]) < 1e-6]
            pk = shot_end(prev[-1])[0] if prev else "none"
            if pk == "in":
                w, case = None, "none"
            elif pk in ("net", "out", "own"):
                w, case = (not prev[-1]["near"]), "back_stop"
            elif w is not None:                       # 2 cases only: the old rule says "in" or it says "net or out"
                case = "back_in" if old_case.startswith("in") else "back_stop"
    return {"nearWins": w, "case": case, "shots": shots, "last": li}


def _who(near):
    return "Near player" if near else "Far player"


def explain(r, t_end, t_cut):
    """One sentence group for the user: the facts of the last shot and what they mean for the winner."""
    shots, li, case, w = r["shots"], r["last"], r["case"], r["nearWins"]
    if li is None:
        return "No shot was tracked before the end of the rally." + ("" if w is None else " The fitted flight decides (old rule).")
    sh = shots[li]
    kind, m = shot_end(sh)
    b = first_bounce(sh)
    how = {"hit": "hit the ball", "back": "sent the ball back (the hit was not seen)", "gap": "hit the ball again (the return between was not seen)",
           "first": "hit the first tracked ball", "net": "hit the ball (only the net touch was seen)"}[sh["how"]]
    txt = f"{_who(sh['near'])} {how} at {sh['t']:.1f} s."
    win = "" if w is None else f" {_who(w)} wins the point."
    fact = kind if (case.startswith("late_") or case.split("_")[0] in ("net", "own", "out", "in")) else None
    if fact == "net":
        return txt + f" The ball touched the net at {sh['net']['t']:.1f} s and stayed on the side of the hitter." + win
    if fact == "own":
        return txt + f" The ball came down on the side of the hitter at {b[2]:.1f} s." + win
    if fact == "out":
        return txt + f" The ball bounced out at {b[2]:.1f} s ({-m:.1f} m outside)." + win
    if fact == "in":
        a = after_bounce(sh)
        line = " This is near a line." if m < LINE_M else ""
        seen = f" The ball was tracked for {a:.1f} s after the bounce, and no return was seen." if a >= 0.1 else " No return was seen."
        return txt + f" The ball bounced in at {b[2]:.1f} s ({m:.1f} m inside).{line}{seen}" + win
    if case.startswith("ret_in"):                    # A120
        return (txt + f" The ball bounced in at {b[2]:.1f} s. A later bounce in the court on the side of the hitter shows a"
                " return that was not tracked." + win)
    if case.startswith("stop"):
        return txt + " No bounce event and no net event. The flight of the ball ends low near the net: the ball stopped at the net." + win
    if case == "back_stop":
        return txt + " The end of this shot was not seen. The shot before it went into the net or out, so this ball is not a rally shot." + win
    if case == "back_in":
        return txt + " The end of this shot was not seen. The fitted flight of the shot before it landed in." + win
    if kind in ("own", "out", "in") and case.startswith("old_"):
        return txt + " A bounce event exists, but the ball touched the ground before it. The first ground contact decides (old rule)." + win
    if case.startswith("old_"):
        what = "stopped at the net" if "net" in case else "landed in" if "_in" in case else "landed out"
        return txt + f" No bounce event and no net event. The fitted flight {what}." + win
    pe = predicted_end(sh, r.get("events")) if case == "pred_line" else None
    if pe is not None:                               # A104
        side = f"{pe['margin']:.1f} m inside" if pe["margin"] > 0 else f"{-pe['margin']:.1f} m outside"
        return txt + f" The end of this shot was not seen. The fitted flight lands near a line ({side}): not sure." + win
    prev = [x for x in shots[:li] if x["fl"]]
    if prev and shot_end(prev[-1])[0] == "in" and prev[-1]["near"] != sh["near"]:
        pb = first_bounce(prev[-1])
        return txt + f" This is the return of the ball that bounced in at {pb[2]:.1f} s. The end of the return was not seen: no decision."
    return txt + " The end of this shot was not seen: no decision."


def export(r, t_end, t_cut, used, p=None):
    """The chain of a rally for the review window (JSON). Times in s of the video, places in m of the court
    (x across, y along: negative = near half). See docs/auto-analysis/app-integration.md."""
    li = r["last"]
    out = []
    for i, sh in enumerate(r["shots"]):
        kind, m = shot_end(sh)
        b = first_bounce(sh)
        s = 1.0 if sh["near"] else -1.0
        d = {"t": round(sh["t"], 3), "near": sh["near"], "how": sh["how"], "end": kind}
        if sh["fl"]:
            # The speed of the shot: the flight with the most samples before the first bounce. (Before: the first flight.
            # A shot can start with a short piece that has a bad fit, for example right after the contact of a serve.)
            pre = [f for f in sh["fl"] if b is None or f["t0"] < b[2]] or sh["fl"]
            d["kmh"] = round(kmh(max(pre, key=lambda f: f["n"])))
            d["tLast"] = round(sh["fl"][-1]["t1"], 3)
        if kind == "net":
            d["tEnd"], d["netConf"] = round(sh["net"]["t"], 3), sh["net"]["conf"]
        elif kind != "none":
            d["tEnd"], d["court"], d["margin"], d["sigma"] = round(b[2], 3), [round(b[0], 2), round(b[1] * s, 2)], round(m, 2), round(b[3], 2)
            d["after"] = round(after_bounce(sh), 2)
            if PLAYED_ON and kind == "out":         # A173: the review contract (S4)
                h = bounce_half(sh)
                d["playedOn"] = bool(li is not None and i < li)
                d["outMargin"], d["callError"] = OUT_MARGIN[h], CALL_ERROR[h]
        else:
            pe = predicted_end(sh, r.get("events"))
            if pe is not None:
                d["predicted"] = pe
        if sh["weak"]:
            d["weak"] = True              # the 3D start of the flight is not plausible: only the direction is used
        if SERVE_BOX != "0" and sh.get("serve"):
            d["serve"] = {"x0": round(sh["serve"]["x0"], 2), "ev": sh["serve"]["ev"]}   # A31: judged against the box
            if "s" in SERVE_BOX:
                d["serve"].update(side=sh["serve"].get("side"), play=sh["serve"].get("play"))   # A96
        if (sh["fl"][0]["t0"] if sh["fl"] else sh["t"]) >= t_end + t_cut:
            d["late"] = True              # after the time cut: ball handling after the point, not used
        out.append(d)
    return {"case": r["case"], "nearWins": r["nearWins"], "p": None if (p is None or r["nearWins"] is None) else round(p, 2), "used": bool(used),
            "last": li, "text": explain(r, t_end, t_cut), "shots": out, "hitDoubt": r.get("hitDoubt"),
            **({"poseHitter": r["poseHitter"]} if r.get("poseHitter") else {}), **({"poseFlip": True} if r.get("poseFlip") else {})}


def point_evidence(pt, nets, p, t_cut=None):
    """evidence() for a marked point (flights file of ball_3d.py with events), with the old rule (parameters p)."""
    import winner_ball as wb
    return evidence(pt, nets, wb.T_CUT if t_cut is None else t_cut, p, p["min_speed"])


EV_TAG = os.environ.get("EV_TAG", "0.35_ev")       # the flights files with events of the lab matches


def lab_points(mid):
    """The points of a lab match with their flights and events (flights_s<EV_TAG>.json, the same order as ends.json).
    G7 step 3: each script that uses the old rule reads this file (the bounce events are the one bounce fact)."""
    import lab
    return json.load(open(os.path.join(lab.mdir(mid), f"flights_s{EV_TAG}.json")))


def marked(mid):
    """The marked points of a lab match: list of (point, winnerNear, net events of its window)."""
    import lab
    pts = lab_points(mid)
    ends = json.load(open(os.path.join(lab.mdir(mid), "ends.json")))
    ne = json.load(open(os.path.join(lab.mdir(mid), "net_events.json")))["events"]
    return [(pt, e["winnerNear"], [x for x in ne if pt["start"] - 1.0 <= x["t"] <= pt["end"] + 2.5])
            for pt, e in zip(pts, ends) if e["winnerNear"] is not None]


_COUNTS = {}


def counts(mid):
    """{case: [decisions, right]} of the marked points of one lab match."""
    import match_decode as md
    if mid not in _COUNTS:
        c = {}
        for pt, y, nn in marked(mid):
            r = point_evidence(pt, nn, md.PARAMS[mid])
            if r["nearWins"] is not None:
                v = c.setdefault(r["case"], [0, 0])
                v[0] += 1; v[1] += int(r["nearWins"] == y)
        _COUNTS[mid] = c
    return _COUNTS[mid]


def fit_cases(mids):
    """Case table from the marked points of the given matches (2 pseudo counts at P_DEC for each case, as match_decode.fit_cases)."""
    from score_decode import P_DEC
    import lab
    lab.check_train(mids)
    tot = {}
    for mid in mids:
        for k, (n, r) in counts(mid).items():
            v = tot.setdefault(k, [0, 0]); v[0] += n; v[1] += r
    return {k: float(np.clip((r + 2 * P_DEC) / (n + 2), 0.5, 0.97)) for k, (n, r) in tot.items()}


def use_lomo_cases():
    global CASES_BY_MATCH
    import winner_ball as wb
    CASES_BY_MATCH = {m: fit_cases([x for x in wb.SINGLES if x != m]) for m in wb.SINGLES}


def case_prob(case, mid=None):
    """Probability that the decision of the case is right. A case that the table does not have: P_DEC."""
    from score_decode import P_DEC
    t = CASES_BY_MATCH[mid] if (CASES_BY_MATCH and mid in CASES_BY_MATCH) else CASE_P
    if case.startswith("net_over_"):                 # A157: not measured; the value of the net case that it replaces
        case = "net_" + case[len("net_over_"):]
    return t.get(case, P_DEC)


def main():
    import winner_ball as wb, match_decode as md
    use_lomo_cases()
    tot, allc = [0, 0, 0, 0.0], {}
    for mid in wb.SINGLES:
        h = d = n = 0
        hp = 0.0
        for pt, y, nn in marked(mid):
            r = point_evidence(pt, nn, md.PARAMS[mid])
            n += 1
            w = r["nearWins"]
            if w is not None and case_prob(r["case"], mid) <= 0.5:      # the other 3 matches say: this case is a coin
                w = None
            if w is not None:
                d += 1; h += int(w == y)
        for k, (cn, cr) in counts(mid).items():
            v = allc.setdefault(k, [0, 0]); v[0] += cn; v[1] += cr
        tot = [tot[0] + h, tot[1] + d, tot[2] + n]
        print(f"{mid}: decided {100 * d / n:.0f}%, correct of decided {100 * h / max(1, d):.1f}%, with coin {100 * (h + 0.5 * (n - d)) / n:.1f}%")
    h, d, n = tot[:3]
    print(f"ALL (chain, case tables leave one match out): decided {100 * d / n:.0f}%, correct of decided {100 * h / d:.1f}%, with coin {100 * (h + 0.5 * (n - d)) / n:.1f}%")
    t = fit_cases(wb.SINGLES)
    for k in sorted(allc):
        print(f"  {k:18s} decisions {allc[k][0]:4d}, right {allc[k][1]:4d} ({100 * allc[k][1] / allc[k][0]:5.1f}%), table {t[k]:.2f}")
    print("CASE_P =", json.dumps({k: round(v, 2) for k, v in sorted(t.items())}))


if __name__ == "__main__":
    main()
