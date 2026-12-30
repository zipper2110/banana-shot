"""The detection chain: from the features of a video to the rally rows of the result. detect.py (the app) and
pipeline.py (the lab benchmark) both call it, so the lab measures the chain that the app runs
(chain-inventory.md, G1). The chain does not read marks. score.py compares its rows with the marks.

Steps (E21 and later):
  1. segments(): the rally GRU probabilities -> rally segments, and short points from the ball serve events (E21b);
  2. winners(): for each rally the winner evidence (shot chain E28, old ball rule E16), the server end (pose vote
     E12, ball serve event E9), the end change (shirt color flip, E11), the first-serve fault candidate (E10);
     the winner of each rally comes from its own evidence (pBall); with CHAIN_DECODER=1 the old way: the score
     decoder (match_decode.py) over all rallies, from 0-0 with the server not known.
The rows have the format of the rallies in result.json (detect.py).
"""
import json, os, sys
import numpy as np
import cv2
import lab
import winner_ball as wb
import match_decode as md
import shot_chain as sc
import rally_end
import confidence
import server_rule
import serve_gate
import let_rule
from serve_ball import serve_events
from server_end import near_far, wrist_up
from ball_events import court_H
from near_identity import torso_color, flips
from feat_players import person_feats

# The parameters of the old ball rule (E16c) for a video with no marks: the value of 3 of the 4 lab matches.
PARAMS = {"margin": -0.15, "net_fwd": 2.0, "net_back": 4.0, "min_speed": 8}


def p_null(prob, shots):
    """Probability that a detected rally is not a point, from the mean GRU probability and the
    count of tracked shots (measured on the 4 singles matches, E21)."""
    base = 0.5 if prob < 0.6 else 0.33 if prob < 0.75 else 0.15 if prob < 0.85 else 0.05 if prob < 0.93 else 0.01
    return min(0.7, base * (1.6 if shots < 2 else 1.0 if shots < 4 else 0.6))


def p_miss(gap):
    """Probability of a missed point in the gap (s) before a detected rally (E21)."""
    return 0.02 if gap < 15 else 0.05 if gap < 25 else 0.2 if gap < 40 else 0.4

MIN_GAP = 2.0
# E122 (found on Igor, rule of tennis; S4 item 8): a detected rally that is a first-serve fault. After a fault the
# same player serves again from the same side of the court; after a point the server changes the side. A rally with
# FAULT_SHOTS chain shots or less, then the next rally from the same server end and the same side (x of the serve
# flight) not later than FAULT_NEXT s after it, is the first serve of the next rally: it is not a rally.
FAULT_SIDE = True
FAULT_SHOTS, FAULT_NEXT, SIDE_X = 2, 25.0, sc.SIDE_X   # shots; s (the time between points of the rules); m (x near 0: side not known)
# A50 (E213, E210 cause F): after a fault serve the players can hit on, so the fault row has more than FAULT_SHOTS
# shots. CHAIN_FAULT_PLAY_ON=1: FAULT_SIDE also takes a row with more shots when its first chain shot (the serve) ends
# "out" or "net" (FAULT_PLAY_ENDS); the same server and side as the next rally are still needed. Built on the 8 F rows
# of the head lab; on the 433 lab rows with a next rally 25 s or less after them it takes 2 F rows and no point.
# Default "1" (on: manager decision after E213); "0" gives the old way.
FAULT_PLAY_ON = os.environ.get("CHAIN_FAULT_PLAY_ON", "1") != "0"
FAULT_PLAY_ENDS = ("out", "net")
# item 10: when the serve flight does not give the side, the court x of the feet of the server (pose, the H of the
# court window at the rally start: ball_events.court_H; one court.json H is off when the camera moves) gives it.
# The rule of tennis: the server serves from the other side after a point, from the same side after a fault.
POSE_SIDE = os.environ.get("CHAIN_POSE_SIDE", "1") != "0"
# A55 (E216, S4 E223): the side of a rally for FAULT_SIDE. CHAIN_SERVE_POSE_SIDE=1: the server end of the first serve
# event (not a toss alone) of the rally start window, else serverNear; the x side from the court x of the feet of that
# player at the serve time (serve_pose_side), then from the serve flight x. With no side from these, the old rule
# (serve_side, then poseSide). E223: the pose feet x gave the right side for 48 of 48 labeled serves; the side of now
# is known for 35 and right for 32. E216 (lab): fault rows 15 to 12, 2 points back, no point lost. Default "1" (on:
# manager decision after E216); "0" gives the old way.
SERVE_POSE_SIDE = os.environ.get("CHAIN_SERVE_POSE_SIDE", "1") != "0"
# A168 (S3; S4 E375: m1116 points 74 and 75 with the far toss guard): the side for FAULT_SIDE from a serve flight only
# when the flight starts FAULT_FLIGHT_M m or more from the middle (E193: sides from a flight start 0.35 to 0.90 m from
# the middle are often wrong; the same distance as the box side test, shot_chain.SB_SIDE_M); else the feet of the
# server (A55, poseSide); else no side, and no fault mark by side. Point 75 got a right far serve event whose flight
# starts 0.37 m from the middle; points 74, 75 and 76 then had the same side, and 74 and 75 became faults. The rows get
# "sideFault" (and "sideFaultY" next to "sideServeY"); row_side reads them. The exported side (sideServe, serveSide)
# does not change. 0 = the old way (the flight from SIDE_X).
FAULT_FLIGHT_M = float(os.environ.get("CHAIN_FAULT_FLIGHT_M", str(sc.SB_SIDE_M)))
# A94 (HC11 to HC13: first-serve faults of the iPhone dev video that FAULT_SIDE did not see). Three rules, each with
# its own switch:
# - CHAIN_SERVE_END_Y=1 (HC13): a "fast" serve event (serve_ball.is_fast_out: a fast flight that starts 5 m or more
#   from the net) that starts less than SERVE_END_Y m from the net is a hit in the court, not a serve: it gives no
#   server end and no side (serve_fact). A serve is hit from behind the baseline (11.9 m); 9.0 m is the lower bound
#   of serve_ball.is_toss.
# - CHAIN_STANCE_SIDE=1 (HC11): serve_pose_side takes the feet of the server 1 s before the serve event (the seconds
#   int(t) - 2 and int(t) - 1), not at the serve event: at the hit the server steps into the court and to the middle,
#   so the x of the serve second is near 0 and the side falls back to the serve flight x.
# - CHAIN_FAULT_NO_END=1 (HC12): a short row with no server end and no side (no serve event, a weak pose vote) takes
#   the server end of the next row when the feet of that player at its start stand like a server (SIDE_X to
#   STANCE_MAX m from the middle; a receiver stands wider); the side is the x of those feet (fault_rallies).
# Defaults (E280, lab bench of 538 real points, cached flights): STANCE_SIDE and FAULT_NO_END are on (no loss:
# side right +2, wrong -2; HC11 and HC12 pass). SERVE_END_Y is off: it makes 2 right sides of m1021 not known (fast
# serves with p0 y -7.25 and -8.13) and adds 2 fault candidates that the lab cannot check (no fault labels); HC13
# stays a fail.
SERVE_END_Y_ON = os.environ.get("CHAIN_SERVE_END_Y", "0") != "0"
SERVE_END_Y = 9.0
# A111 (HC13, A109 triage): CHAIN_FAULT_END_Y=1 applies the SERVE_END_Y test only in the fault rule. A row whose first
# serve event is a "fast" event less than SERVE_END_Y m from the net gets a second side "sideServeY" (the server end and
# side with that event left out); row_side of fault_rallies uses it. The exported server end and side do not change
# (SERVE_END_Y in all places lost 2 right lab sides, E280). When this side makes the fault and the fault row has no
# serve event (HC13: only a toss), its first chain shot is the fault candidate (as with FAULT_NO_END).
FAULT_END_Y = os.environ.get("CHAIN_FAULT_END_Y", "1") != "0"      # E286: on (no lab change; HC13 passes)
STANCE_SIDE = os.environ.get("CHAIN_STANCE_SIDE", "1") != "0"
FAULT_NO_END = os.environ.get("CHAIN_FAULT_NO_END", "1") != "0"
STANCE_MAX = 1.5
# A94 point 74 (the user's idea through the manager): a row whose next row starts FAULT_GAP s or less after its end,
# with the same server end and side, is a first-serve fault with no shot test (fault_shots_ok). 0 = off. E281 (lab
# bench, 538 real points): 3 s no change; 5 s loses 1 real point (m1015 3418: the side of the next row is wrong);
# 7 s loses 3 and removes 1 false row. On at 3 s (no loss); point 74 (a gap of 4 s) stays a row with a winner.
FAULT_GAP = float(os.environ.get("CHAIN_FAULT_GAP", "3"))
# A181 (E411): a fault rally that fault_rallies removes gives its shots in the clip window (FAULT_BEFORE, FAULT_AFTER
# around the serve event) to the fault clip of the next rally ("fromRally"). Before, that clip had no shots, so the
# review window and case_history did not see its serve (lab: 7 labeled first-serve faults). Only when a shot of the
# row is at the serve event (shot_chain.SB_AT): else the clip would take a later shot as its serve contact (lab m1020
# 34:36). "0" = the old way.
FAULT_ROW_SHOTS = os.environ.get("CHAIN_FAULT_ROW_SHOTS", "1") != "0"
# A161 (E357; iPhone point 122 with the plite curves): the FAULT_GAP shortcut only for a row with short play: its chain
# shots up to the row end lie within FAULT_GAP_PLAY s of its first shot. A fault serve ends at once (the user's labels:
# in 59 fault serves the last event is 1.6 s or less after the serve; a return of the dead ball comes about 1 s later,
# point 74); a real point is followed by 9.4 s or more with no serve. Point 122: 7 shots over 8 s, then a false serve row
# 1.9 s later. 0 = no play test (the old way).
FAULT_GAP_PLAY = float(os.environ.get("CHAIN_FAULT_GAP_PLAY", "3"))
# A101 class 4 (iPhone points 40 and 60, S4 A95): the winner stays, but the row gets confidence level 0 ("Not sure" in
# the review; chain "doubt" = the letter of the reason, for the review text) with CHAIN_DOUBT letters: "a" = the chain
# decides from an "in" of its last shot, and the ball has no tracking after that bounce (a return can be missed); "b" =
# the last shot is the serve, "in", and the row goes on more than DOUBT_AFTER s after its bounce (the return was
# probably not tracked). Default "ab" (manager decision after E282: the new "Not sure" rows are about 20 % wrong, the
# sure rows 9 %). CHAIN_DOUBT=0 gives the old way.
DOUBT = os.environ.get("CHAIN_DOUBT", "ab")
DOUBT_AFTER = 3.0
# item 10: a rally with no shot in its chain and no server end from the pose has no evidence of a serve: it is not a point.
NO_SERVE_DROP = os.environ.get("CHAIN_NO_SERVE_DROP", "1") != "0"
# A48 (E212, E210 cause D: ball play between points). CHAIN_PLAY_DROP=1: a rally with no fact of a point is removed:
# no serve event (not a toss alone) from 1 s before its start to its end, no server end (serverNear None: no pose
# vote and no serve event), and no chain shot with an end of a ball in play (PLAY_ENDS: a bounce in or out, the net,
# the own side). Built on the head lab rows (E212): 9 rows of cause D and the 142 points with no serve event at the
# start; it removes 6 of the 9 and no point. Default "1" (on: manager decision after E212); "0" gives the old way.
PLAY_DROP = os.environ.get("CHAIN_PLAY_DROP", "1") != "0"
PLAY_ENDS = ("in", "out", "net", "own")
# E161 (S3, rally miss table E160): segments of the GRU with a gap of less than JOIN_GAP s are one rally. The old
# value 1.5 s (lab.segment) split 2 marked points into two rows (m1015 2190, m1030 5028: gap 2 s). Default 2.5 (manager
# decision after E161); 1.5 gives the old way.
JOIN_GAP = float(os.environ.get("CHAIN_JOIN_GAP", "2.5"))
# A193 (E416, manager and user decision): the row settings of the Rough level (no flights: no ball pass, or no ball
# stages). Lab LOMO 525 -> 530 found, 39 -> 38 false; m1116 196 found, 7 -> 6 false; iPhone 120 -> 121 found. A missed
# point costs the user more review time than a false clip. The "threshold" setting (the app sends 0.5) and JOIN_GAP
# stay for the ball path. The app port of Rough (S5, A191) uses the same numbers.
# E482 (S3, "Rough recall first", 5:1 cost = 5 x missed + 1 x false; manager decision after E482, app claude/s5-rows):
# HI 0.45 -> 0.15, LO 0.25 -> 0.05, minimum length 2 -> 3 s; the join stays 3.5 s. Lab FIT cost 462 -> 343.
ROUGH_HI, ROUGH_LO, ROUGH_JOIN, ROUGH_MIN_LEN = 0.15, 0.05, 3.5, 3.0
# A59 (E218, MVP measure 3): the GRU start of a rally is 1 to 2.5 s off the marked start at 52 of the 68 lab start
# misses; the marks start about 1.3 s before the serve event. CHAIN_START_CLAMP=1: the start of a result row is clipped
# to [s - START_C - START_W, s - START_C + START_W], s = the first serve event (not a toss alone) from start - 1 to
# start + 4 s (start_clamp); a row with no such event keeps its start. Only the shown start changes (after the
# decoder). E218: measure 3 lab 83.6 to 85.7 %, Igor 87.6 to 88.1 %; the other measures the same. Default "1" (on:
# manager decision after E218); "0" gives the old way.
START_CLAMP = os.environ.get("CHAIN_START_CLAMP", "1") != "0"
START_C, START_W, START_BEFORE, START_AFTER = 1.3, 1.0, 1.0, 4.0
# A38 (E198, cause B of E195): after a first-serve fault the GRU can fire on the fault serve and stay silent on the
# second-serve point. CHAIN_SECOND_SERVE=1: after a rally of SS_SHOTS chain shot (the serve alone), the first serve event
# ("serve" or "toss+serve") not later than SS_NEXT s after its end, from the same server end and the same side (x of
# the serve flight, both sides known: the rule of FAULT_SIDE), starts a new rally when no rally starts and the GRU
# stays below the threshold in the SS_QUIET s after the serve. The new rally: SS_BEFORE s before the serve to SS_AFTER
# s after the last flight of the flights that follow the serve (gaps of SS_GAP s or less). FAULT_SIDE then makes the
# first rally the fault candidate of the new rally. Default "1" (on: manager decision after E198); "0" gives the old way. SS_SHOTS 1, not FAULT_SHOTS 2: on the lab a
# real 2-shot point (m1030 4834) was followed by a serve-like flight of the same server and side, and FAULT_SIDE then
# removed the real point (E198).
SECOND_SERVE = os.environ.get("CHAIN_SECOND_SERVE", "1") != "0"
SS_SHOTS, SS_NEXT, SS_QUIET, SS_BEFORE, SS_AFTER, SS_GAP = 1, 13.0, 3, 1.5, 1.0, 2.5
# A107 (M2-I14, HC01 and HC02: the replay point after a let had no row; E295). CHAIN_REPLAY letters: "r" = SECOND_SERVE
# also takes a row that its old test skips (more than SS_SHOTS chain shots, or no side from a serve event) when the row
# has REPLAY_SHOTS or fewer chain shots up to its end (end_shots: the shots after the row end are ball play between
# points); the side of that row is row_side() (A55: the pose side when the serve event gives none). "f" = the shot
# test of FAULT_SIDE counts only the chain shots up to the row end. E295: lab points found 533 -> 535, false rows 20 ->
# 17, winners right 450 -> 452, no real point lost. Default "rf" (manager decision); "" gives the old way.
REPLAY = os.environ.get("CHAIN_REPLAY", "rf")
REPLAY_SHOTS = 2


def end_shots(r):
    """A107 (REPLAY): the chain shots of row r up to the row end."""
    return [s for s in r["chain"]["shots"] if s["t"] <= r["end"]]


# A46 (cause A of E210: the GRU is silent on a point). CHAIN_SERVE_ANCHOR=1: a serve event ("serve" or "toss+serve") at
# t starts a new rally when no rally is near it (no rally starts less than SA_BEFORE s after t, and no rally ends less
# than SA_AFTER s before t), the GRU max is below the threshold in [t, t + SS_QUIET] s and SA_FLOOR or more in
# [t, t + SA_WIN] s, and the flights from t - 0.3 s (gaps of SS_GAP s or less) are SA_FLIGHTS or more with SA_CHANGES
# or more court end changes (the sign of the court y of the flight start). The new rally: SS_BEFORE s before t to
# SS_AFTER s after the last of these flights. Filter (E211, from the facts of the 13 new rows of E210: 7 fault rows,
# 6 points): the new rally must end SA_PAUSE (= SS_QUIET) s or more before the next rally starts. The 7 fault rows all
# ran on into the next rally (1.7 s or less); a point ends with a pause. Default "1" (on: manager decision after E211); "0" gives the old way.
SERVE_ANCHOR = os.environ.get("CHAIN_SERVE_ANCHOR", "1") != "0"
SA_BEFORE, SA_AFTER, SA_WIN, SA_FLOOR, SA_FLIGHTS, SA_CHANGES, SA_PAUSE = 5.0, 8.0, 6, 0.3, 3, 1, float(SS_QUIET)
# item 12 (user decision): the winner of each rally comes from its own evidence; the score decoder does not change a
# winner. CHAIN_DECODER=1 gives the old way (pNearWins = the decoder posterior). The decoder code stays.
DECODER = os.environ.get("CHAIN_DECODER", "0") == "1"
FAULT_BEFORE, FAULT_AFTER = 1.0, 2.5    # the window of the shots of a fault candidate around its serve event (the fault clip of the app), s
# A47 (S4 E220, proposal FS): CHAIN_FAULT_SERVES=1: the chain of a fault candidate gets the serve events of its window
# (fault_pt), as the rally chain, so shot_chain.serve_start can move its first shot to the serve event. Before, the
# fault chain had no serve events (the contact of the fault clip of s014 70:26.567 was 0.45 s early). Default "1" (on: manager decision after S4 E221);
# "0" gives the old way.
FAULT_SERVES = os.environ.get("CHAIN_FAULT_SERVES", "1") != "0"
# A156 R1 (S4 E336/E337): CHAIN_FAULT_ALL_SERVES=1: the fault candidate search uses the serve events without the return
# filter (serve_ball.serve_events rally_filter=False). The filter can remove a far first serve (lab m1020 1951, m1021
# 1545: a far serve flight that is_return takes for a return), and then a double fault looks like one serve. The serve
# events of the rallies do not change. Default "0" (off) until the manager decides on the numbers.
FAULT_ALL_SERVES = os.environ.get("CHAIN_FAULT_ALL_SERVES", "0") == "1"
# A141 P1 (S4 E360): the row field "servePoseGap": the seconds in the gap before the row (the fault search window,
# max(previous row end + 1, start - 22) to start - MIN_GAP) whose keyframe shows the server end player in a serve pose
# (wrist_up > SPG_WU and arm_out > SPG_AO, feat_players.person_feats; the player: feet on the court by the court H, the
# half of the server, the one nearest to the net). A first serve that the ball data does not have (E336) shows here.
# Lab labels (292 contacts): the rule is in 94 % of the serve frames 0.1 s or less from the contact, 0 % of the shot
# frames, 4 % of the other frames. Only a field: no decision reads it. None = no server end or no court.
# CHAIN_SERVE_POSE_GAP=0 leaves the field out.
SERVE_POSE_GAP = os.environ.get("CHAIN_SERVE_POSE_GAP", "1") != "0"
SPG_WU, SPG_AO = 0.2, 1.2
SHORT_WAIT, P_NULL_SHORT = 12.0, 0.5
T_CUT_E2E = -2.5      # time cut of the winner rule for a detected end (E21b): the end is less exact than a mark (-1.5 there)
ID_ABS = 0.97         # E22b: probability that the color identity of a rally is right (None = use the local flips, E21)
CHAIN = os.environ.get("CHAIN", "1") == "1"      # E28, E29: the winner evidence comes from the shot chain (shot_chain.py) when the flights file has "events"; CHAIN=0 gives the old rule
FPS_ADAPT = os.environ.get("FPS_ADAPT", "1") == "1"   # E28: the sample count of a usable fit landing of the old rule follows the frame rate of the ball track (shot_chain.set_fps)
END_MODEL = os.environ.get("END_MODEL", "1") == "1"   # E60: the end for the winner evidence comes from the rally end detector (rally_end.py); END_MODEL=0 gives the GRU end
# The shirt colors of each rally (the image reads are the slow part). "_t2": the pictures of the true seconds (G2);
# the colors of color_cache.json came from the picture row of the second number. An absolute path is also valid.
COLOR_CACHE = "color_cache_t2.json"
# The net events file of a match, if it is not <match folder>/net_events.json. bench.py (S1, E85) puts here the net
# events that the code under test makes from the frozen lab inputs, as detect.py makes them.
NET_FILES = {}
# G13: the faults that the chain survives with a fallback. detect.py puts them in the warnings of result.json.
# Key: the kind of fault; value: [count, the first case as a text].
FAULTS = {}

# G7 (c), E146: the source of "netHit" (the ball into the net at the end of the rally, a fact for the user; the winner
# does not use it). "0" = detect.add_net_hits (net_events.winner_hint: the last net event 4.5 to 1.5 s before the
# rally end). "A" = the net case of the shot chain only (cases net_* and late_net: the net event of the last shot).
# "B" = the net case of the chain; when the chain has no fact of the last shot (no chain, or the cases old_*, back_*,
# none), winner_hint. Default "B" (manager decision after E146). A lab switch: an app run removes each CHAIN_*
# variable (detect.py, G12), thus the app uses the default.
NETHIT = os.environ.get("CHAIN_NETHIT", "B")
CHAIN_FACTS = ("net", "own", "out", "in", "stop", "late")    # case prefixes with a fact of the last shot (no winner_hint in B)


def net_hit(ch, a, b, nets):
    """The "netHit" of a rally a..b (NETHIT "A" or "B"), or None. ch: the result of shot_chain.evidence, or None.
    nets: the net events of the video. The fields are the fields of detect.add_net_hits."""
    import net_events
    if ch is not None and (ch["case"].startswith("net_") or ch["case"] == "late_net"):
        sh = ch["shots"][ch["last"]]
        e = sh["net"]
        return {"t": e["t"], "hitterNear": bool(sh["near"]), "conf": e["conf"], "dirConf": e["dirConf"],
                "serve": bool(e["t"] - a < 3.0), "src": "chain"}
    if NETHIT == "B" and (ch is None or not ch["case"].startswith(CHAIN_FACTS)):
        h = net_events.winner_hint(nets, b, t_start=a)
        if h:
            e = h["event"]
            return {"t": e["t"], "hitterNear": bool(e["toFar"]), "conf": e["conf"], "dirConf": e["dirConf"],
                    "serve": bool(h["sinceStart"] is not None and h["sinceStart"] < 3.0), "src": "hint"}
    return None


def note_fault(kind, t, e):
    """Records a fault of the chain at video time t (s) with the exception e."""
    f = FAULTS.setdefault(kind, [0, f"{t:.1f} s: {type(e).__name__}: {e}"])
    f[0] += 1


def fault_texts():
    """The warning texts of the recorded faults."""
    what = {"shot chain": "the old ball rule gave the winner evidence",
            "fault chain": "the fault candidate has no shots"}
    return [f"The {k} failed on {c} {'rally' if c == 1 else 'rallies'} (first at {first}); {what.get(k, 'a fallback was used')}."
            for k, (c, first) in FAULTS.items()]


def warn_faults(where):
    """Prints one warning for each kind of recorded fault (count and first error) on stderr, also in a quiet run.
    Returns {kind: count} ({} = no fault). E116: a NameError in shot_chain._evidence was caught on 79 rows with no
    message; the bench showed only the missing chain cases."""
    for text in fault_texts():
        print(f"WARNING ({where}): {text}", file=sys.stderr, flush=True)
    return {k: c for k, (c, _) in FAULTS.items()}


def rally_chain(pt, nets, t_end, p, mid, old):
    """The shot chain of one rally: (evidence, case probability, row for the result). A fault in the chain must not
    stop the detection: it is recorded (note_fault) and the result is (None, None, None); the old rule decides."""
    try:
        ch = sc.evidence(pt, nets, T_CUT_E2E, p, p["min_speed"], old=old)      # old: one computation of the old rule
        pc = ch["pGraded"] if ch.get("pGraded") is not None else sc.case_prob(ch["case"], mid)    # A104: pred_line
        return ch, pc, sc.export(ch, t_end, T_CUT_E2E, CHAIN, pc)
    except Exception as e:
        note_fault("shot chain", pt["start"], e)
        return None, None, None


def rallies(prob, serves, hi=0.5, lo=0.35, short=True, t0=0.0, t1=None):
    """Rally segments (start, end, mean probability) from the GRU probabilities, inside t0 to t1 (s). A test (E21)
    moved the start to a ball serve event near it: the start error got larger (0.42 -> 0.6 s), so the start stays
    as it is. E21b: the GRU misses short points (ace, serve winner, double fault: 4 to 7 s in the marks).
    A ball serve event outside the segments with no other serve event and no segment start in
    the SHORT_WAIT s after it is added as a short point (time - 0.5 s to time + 4.5 s), with the probability -1.
    The decoder gets P_NULL_SHORT for it (about half of these are real points)."""
    t1 = len(prob) if t1 is None else t1
    out = []
    for a, b in lab.segment(prob, smooth=1, hi=hi, lo=lo, min_len=2.0, join_gap=JOIN_GAP):
        if a >= t0 and b <= t1:
            out.append((float(a), float(b), float(prob[int(a):int(b) + 1].mean())))
    if SHORT_WAIT is None or not short:
        return out
    ts = [e[0] for e in serves]
    add = []
    for t in ts:
        if any(a - 3 <= t <= b + 2 for a, b, _ in out):
            continue
        nxt = min([x for x in ts if x > t + 0.5] + [a for a, _, _ in out if a > t] + [1e18])
        if nxt - t >= SHORT_WAIT:
            if add and t - add[-1] < 6:
                add[-1] = t
            else:
                add.append(t)
    for t in add:
        out.append((float(t - 0.5), float(t + 4.5), -1.0))           # -1: a short point from a serve event
    return sorted(out)


# A123 (S2, E275; cause table A121, E274): a short point (prob -1) is ball handling between the points when its serve
# comes from the other end than the server of the rally rows before and after it (the nearest rally rows with a known
# server; both the same). The serve end: the first chain shot of the short row (else its serve event; a far "toss" event
# can come before a near shot). iPhone (A121): 7 of 8 false rows were short rows; 5 of them had a "serve" from the
# receiving end. Only short rows change; the rally rows do not (the same test on rally rows lost real points: the first
# chain shot of a short rally is often the return). CHAIN_SHORT_END=0 gives the old way.
SHORT_END = os.environ.get("CHAIN_SHORT_END", "1") != "0"


def short_end_drop(rows, serves):
    """The rows without the short rows of ball handling (see SHORT_END). rows: the rows of evidence in time order
    (prob -1 = a short point, "serverNear", "chain" with "shots"); serves: the serve events (t, near, ...)."""
    known = [i for i, r in enumerate(rows) if r["prob"] >= 0 and r["serverNear"] is not None]
    out = []
    for i, r in enumerate(rows):
        if r["prob"] < 0:
            shots = (r.get("chain") or {}).get("shots") or []
            e = [x for x in serves if r["start"] <= x[0] <= r["start"] + 1.0]
            end = bool(shots[0]["near"]) if shots else (bool(e[0][1]) if e else None)
            before = [rows[k]["serverNear"] for k in known if k < i][-1:]
            after = [rows[k]["serverNear"] for k in known if k > i][:1]
            if end is not None and before and after and before[0] == after[0] and end != before[0]:
                continue
        out.append(r)
    return out


# A127 (S2, E277; measure A124, E276): a fault candidate whose serve has the other side than the serve of its row is a
# point of its own (a missed short point, for example an ace), not the first-serve fault of the row: a first-serve fault
# and the second serve come from the same side. Side: the sign of v0 x of the serve flight (the flight that starts
# at the time). Only when both abs(v0 x) >= FAULT_OWN_V m/s (small values gave a wrong side: lab m1020 3585.27, a real
# fault) and the row serve (its first chain shot) comes FAULT_OWN_GAP s or more after the fault serve (a point and the
# pause fit in it). The new row is a short point (prob -1, the time of rallies()), also with shortPoints off. Lab pin
# (A124): 4 missed points fixed, 0 false rows; iPhone point 117 fixed. FAULT_OWN_V rests on few cases (iPhone 117 has
# 3.08 and -3.12). CHAIN_FAULT_OWN=0 gives the old way.
FAULT_OWN = os.environ.get("CHAIN_FAULT_OWN", "1") != "0"
FAULT_OWN_V, FAULT_OWN_GAP = 3.0, 9.0                # m/s; s


# A172 (S5; the user's m001 labels, S4 E379): the window of the fault candidate of a row. (1) It starts FAULT_AFTER_END s
# after the end of the row before (before: 1 s; m001 46:08.0 page time: a ball 2.0 s after the row before was a false
# fault; the true first-serve faults on the labeled lab fragments come 7.9 s or more after it). (2) Its end (MIN_GAP s
# before) and its start (FAULT_BACK s before) count from the serve event of the row when there is one, else from the
# row start as before. The row start can be 1 s or more before the serve: m001 51:36.1 (a fault serve 1.9 s before an
# early row start) was out of the window; m001 48:39.5 (22.9 s before the row serve, 21.5 s before the row start) was a
# false fault. True faults on the labeled fragments: 18.7 s or less before the row serve. CHAIN_FAULT_WINDOW=0 gives
# the old way.
FAULT_WINDOW = os.environ.get("CHAIN_FAULT_WINDOW", "1") != "0"
FAULT_AFTER_END, FAULT_BACK = 4.0, 22.0             # s


def fault_window(prev_end, a, ev):
    """A172: (first, last) time of the fault candidate of a row that starts at a; prev_end: the end of the row before;
    ev: the serve events of the row (the first one is its serve)."""
    if not FAULT_WINDOW:
        return max(prev_end + 1.0, a - FAULT_BACK), a - MIN_GAP
    t = ev[0][0] if ev else a
    return max(prev_end + FAULT_AFTER_END, t - FAULT_BACK), t - MIN_GAP


def fault_events(full, serves):
    """The serve events of the fault candidate search: serves (the rally serve events), or with FAULT_ALL_SERVES
    (A156 R1) all serve events of the flights with no return filter."""
    return serve_events(full["flights"], 0.0, 1e9, rally_filter=False) if FAULT_ALL_SERVES else serves


def side_fault_segs(rows, flights):
    """A127 (see FAULT_OWN): the new short segments (start, end, -1.0) at the fault serves with the other side.
    rows: the rows of evidence ("fault", "chain"); flights: the flights (t0, v0)."""
    fl = [f for f in flights if f.get("t0") is not None and f.get("v0") is not None]
    t0 = np.array([f["t0"] for f in fl])

    def vx(t):                                       # v0 x of the flight that starts at t (0.3 s), else None
        if not len(t0):
            return None
        k = int(np.argmin(np.abs(t0 - t)))
        return float(fl[k]["v0"][0]) if abs(t0[k] - t) < 0.3 else None

    add = []
    for r in rows:
        f, shots = r.get("fault"), (r.get("chain") or {}).get("shots") or []
        if not f or f.get("t") is None or not shots or shots[0]["t"] - f["t"] < FAULT_OWN_GAP:
            continue
        v_row, v_fault = vx(shots[0]["t"]), vx(f["t"])
        if v_row is None or v_fault is None or min(abs(v_row), abs(v_fault)) < FAULT_OWN_V or v_row * v_fault > 0:
            continue
        add.append((float(f["t"] - 0.5), float(f["t"] + 4.5), -1.0))
    return add

def track_fps(flights):
    """Samples in each second of the ball track (30 or 60 for the known videos). A flight with no missing
    sample has exactly this rate; flights with missing samples have a lower rate. So: the 90 % point."""
    r = [(f["n"] - 1) / (f["t1"] - f["t0"]) for f in flights if f["n"] >= 8 and f["t1"] > f["t0"]]
    return float(round(np.percentile(r, 90))) if r else 60.0


def a_end_t(q, t_end):
    """The video time of the start of the last shot (q["t_rel"] is relative to the end of the rally)."""
    return float(t_end + q["t_rel"])


def load_pose10(mid, out):
    """A140: the rows of pose10.npy (pose_dense.py) of the match, or None. The lab reads them from CHAIN_POSE10_DIR
    (<mid>.npy) when it is set (the lab data folders stay read only); a run of detect.py from the work folder."""
    d = os.environ.get("CHAIN_POSE10_DIR")
    f = os.path.join(d, mid + ".npy") if d else os.path.join(out, "pose10.npy")
    return np.load(f) if os.path.exists(f) else None


def cut_point(pt, nets, b0, t_from, t_to, min_speed):
    """The rule of a point with bounds that the user moved (S5, advanced-engine-note.md part 18; one_clip.py). pt: the
    window of the rally as evidence() makes it for the row of the detection (start, end b0, and its end of the rally
    end model); t_from, t_to: the new bounds (s). Returns (pt, nets) of the new bounds:
      - a shot with its hit after t_to does not count: its flights, bounces, kinks and net events and all later ones go;
        the rest of the last shot before it stays (its bounce, net or out counts up to the time cut after the end);
      - with a later start, the shots with their hit before t_from go;
      - a hit in the part that the user added (b0 < hit <= t_to) counts, and the last one decides: the end of the window
        is then max(t_to, that hit - T_CUT_E2E + 0.1). Else the end stays the end of the rally end model.
    The window of the detection selects the last shot, so ball handling after it does not count, as in the detection."""
    def shots(q, ns):
        return sc.build(q["flights"], q.get("events"), ns, min_speed, audio=q.get("audio"), serves=q.get("serves"), side=q.get("sideServe"))

    def hit0(sh):
        return min(sh["fl"][0]["t0"], sh["t"]) if sh["fl"] else sh["t"]

    sh = shots(pt, nets)
    late = [x for x in sh if x["t"] > t_to]
    if late:
        cut = min(hit0(x) for x in late)
        ev = pt.get("events")
        if ev is not None:
            ev = [e if e["t"] < cut or e["kind"] != "bounce" else dict(e, kind="cut", court=None) for e in ev]
        fl = [dict(f, bounceEv=None) if ev is not None and f.get("bounceEv") is not None and ev[f["bounceEv"]]["kind"] == "cut" else f
              for f in pt["flights"] if f["t0"] < cut]
        pt = dict(pt, flights=fl, kinks=[x for x in pt["kinks"] if x[0] < cut])
        if ev is not None:
            pt["events"] = ev
        nets = [e for e in nets if e["t"] < cut]
        sh = shots(pt, nets)
    add = [x["t"] for x in sh if b0 < x["t"] <= t_to]
    early = [x for x in sh if x["t"] >= t_from]
    if early and len(early) < len(sh):
        cut = hit0(early[0])
        pt = dict(pt, flights=[f for f in pt["flights"] if f["t0"] >= cut])
        nets = [e for e in nets if e["t"] >= cut]
    return dict(pt, end=max(t_to, max(add) - T_CUT_E2E + 0.1) if add else pt["end"]), nets


def evidence(mid, seg, full, serves, p=PARAMS, prob=None, given=None, colors=True, cut=None):
    """The evidence of each rally of seg (start, end, prob). p: the parameters of the old ball rule. prob: the GRU
    probability of each second, for the rally end detector (None: the evidence uses the GRU end). given: see winners().
    colors False (one_clip.py): no shirt colors, so no picture read and no write of the color cache; "color" and
    "flip" of each row are None. cut (one_clip.py, None: no cut): (t_from, t_to) for each rally of seg, the bounds of
    the point that the user set; seg has the row of the detection (cut_point)."""
    out = lab.mdir(mid)
    n = lab.n_seconds(mid)
    pose = lab.pose_by_second(out, n)                # the poses of the picture of each second (G2)
    kf = lab.kf_of_second(out, n)
    fl_t0 = np.array([f["t0"] for f in full["flights"]])
    kk_t = np.array([k[0] for k in full["kinks"]])
    rows, feats, prev_end = [], [], -1e9
    fault_serves = fault_events(full, serves)
    cp = os.path.join(out, COLOR_CACHE)
    cache = json.load(open(cp)) if os.path.exists(cp) else {}
    dirty = False
    if FPS_ADAPT:
        sc.set_fps(track_fps(full["flights"]))      # the old rule in the shot chain
    np_ = NET_FILES.get(mid) or os.path.join(out, "net_events.json")
    nets = json.load(open(np_))["events"] if os.path.exists(np_) else []
    hits = rally_end.load_hits(out)
    p10 = load_pose10(mid, out)                      # A140: the 10 fps poses (None: no pose10 stage)
    gru = prob
    for k, (a, b, prob) in enumerate(seg):
        g_near, g_right = (None, None) if given is None else given[k]     # the server and the x side that the row keeps
        own = serves if g_near is None else [e for e in serves if bool(e[1]) == g_near]      # the serve events of its server
        # E60: the end of the winner evidence (the window of the flights and the time cut). The row keeps the GRU end b.
        t_end = rally_end.end(mid, a, b, full, nets, gru, hits, T_CUT_E2E) if END_MODEL else b
        w_end = t_end if cut is None else max(t_end, cut[k][1])     # one_clip.py: the window also has the added part
        fls = [full["flights"][i] for i in np.nonzero((fl_t0 >= a - 1.0) & (fl_t0 <= w_end + 2.5))[0]]
        kks = [full["kinks"][i] for i in np.nonzero((kk_t >= a - 1.0) & (kk_t <= w_end + 2.5))[0]]
        pt = {"start": a, "end": t_end, "flights": fls, "kinks": kks, "coverage": 0.0, "audio": hits}   # audio: item 7 (shot_chain.back_time)
        if p10 is not None:
            pt["pose10"] = p10[(p10[:, 0] >= a - 1.0) & (p10[:, 0] <= w_end + 2.5)]    # A140 (shot_chain.pose_hitter)
        if "events" in full:                         # E17d: the flights refer to the events by index
            pt["events"] = full["events"]
        if sc.SERVE_START != "0":                    # E164: the serve events of the window for shot_chain.serve_start
            pt["serves"] = [e for e in serves if a - 1.0 <= e[0] <= w_end + 2.5]
        if "s" in sc.SERVE_BOX:                      # A96: the serve side (A55) for the service box of the chain
            pt["sideServe"] = serve_pose_side(mid, pose if os.path.exists(os.path.join(out, "court.json")) else None, own, a, g_near,
                                              feet=True)          # A167: (near, x > 0, from the feet) for the box side
            if g_right is not None:                  # the basic detection reads the side from the feet too
                pt["sideServe"] = (g_near, g_right, True)
        near_nets = [e for e in nets if a - 1.0 <= e["t"] <= w_end + 2.5]
        if cut is not None:
            pt, near_nets = cut_point(pt, near_nets, b, cut[k][0], cut[k][1], p["min_speed"])
            t_end = pt["end"]
        q, w, old_case = sc.old_rule(pt, T_CUT_E2E, p)    # G7 step 1: the old rule is in the shot chain
        pw = 0.5 if w is None else (md.case_prob(q, p, mid) if w else 1 - md.case_prob(q, p, mid))
        ch = None
        if "events" in full:                         # E28: the shot chain of the rally (facts for the user; with CHAIN also the evidence)
            ch, pc, chain_row = rally_chain(pt, near_nets, t_end, p, mid, (q, w, old_case))
            if CHAIN and ch is not None:
                pw = 0.5 if ch["nearWins"] is None else (pc if ch["nearWins"] else 1 - pc)
        # server end: pose vote, then the ball serve event
        nu, fu, nx, fx = [], [], [], []
        Hc = court_H(mid, a) if POSE_SIDE and os.path.exists(os.path.join(out, "court.json")) else None
        for s in range(max(0, int(a) - 1), min(n, int(a) + 3)):
            r, fr = near_far(pose[s])
            for row, up, xs in ((r, nu, nx), (fr, fu, fx)):
                if row is None:
                    continue
                up.append(wrist_up(row))
                if Hc is not None and s <= int(a) + 1:     # the feet: the bottom center of the box
                    xs.append(cv2.perspectiveTransform(np.array([[[(row[1] + row[3]) / 2, row[4]]]], np.float64), Hc)[0, 0, 0])
        nmax = np.nanmax(nu) if np.isfinite(nu).any() else -9
        fmax = np.nanmax(fu) if np.isfinite(fu).any() else -9
        srv = None if max(nmax, fmax) < 0.5 else bool(nmax > fmax)
        xs = nx if srv else fx
        x_srv = float(np.median(xs)) if srv is not None and xs else None
        pose_side = None if x_srv is None or abs(x_srv) < SIDE_X else (srv, x_srv > 0)
        srv_pose = srv                               # A111: the server end of the pose alone
        ev = [e for e in own if a - 1.0 <= e[0] <= a + 2.5 and (e[2] == "toss" or serve_fact(e))]
        if g_near is not None:
            srv = g_near
        speed = None
        if ev:
            srv = ev[0][1]
            if ev[0][2] != "toss":
                speed = 3.6 * float(np.linalg.norm(ev[0][3]["v0"]))
        # fault candidate: the last serve event from the server end before this rally
        fault = None
        if srv is not None:
            lo, hi = fault_window(prev_end, a, ev)   # A172
            c = [e for e in fault_serves if lo <= e[0] <= hi and e[1] == srv]
            if c:
                fault = {"t": c[-1][0], "kind": c[-1][2], "speed": 3.6 * float(np.linalg.norm(c[-1][3]["v0"]))}
                if "events" in full:
                    # The shots of the fault candidate, for the review window (the same window as the fault clip of
                    # the app: 1 s before the serve event to 2.5 s after it). They are facts for the user only.
                    try:
                        fa, fb = fault["t"] - FAULT_BEFORE, min(fault["t"] + FAULT_AFTER, a)
                        fpt = fault_pt(fa, fb, full, fl_t0, serves)
                        fch = sc.evidence(fpt, [e for e in nets if fa <= e["t"] <= fb], T_CUT_E2E, None, p["min_speed"])
                        fault["chain"] = {"shots": [{k: v for k, v in s.items() if k != "late"} for s in sc.export(fch, fb, T_CUT_E2E, False)["shots"]]}
                        # The serve must land in the service boxes (the chain tests the full court; sc.serve_margin). The
                        # side of the box: only with CHAIN_SERVE_BOX (A31), from the start of the serve flight.
                        s0 = fault["chain"]["shots"][0] if fault["chain"]["shots"] else None
                        if s0 is not None and s0["end"] in ("in", "out") and s0.get("court"):
                            x0 = (side_x(c[-1]) if BOX_CONTACT else float(c[-1][3]["p0"][0])) if sc.SERVE_BOX != "0" else None
                            s0["margin"] = round(sc.serve_margin(s0["court"][0], abs(s0["court"][1]), x0), 2)
                            s0["end"] = sc.serve_end(s0["margin"], s0.get("sigma"))   # A34 "m": out only beyond the place error
                    except Exception as e:           # the fault candidate stays, with no shots
                        note_fault("fault chain", fault["t"], e)
        if ch is not None and ch["shots"] and ch["shots"][0].get("before") and ch["shots"][0]["before"]["cord"] is None:
            # E164 (a): the chain removed a serve before the serve in play (into the net or out): it is the fault clip
            # (it is later than any serve event before the rally). The server is the end of that shot.
            fault = before_fault(ch["shots"][0]["before"]["shot"], t_end)
            srv = fault["near"] if srv is None else srv
        spg = None
        if SERVE_POSE_GAP and srv is not None and os.path.exists(os.path.join(out, "court.json")):
            spg = serve_pose_gap(pose, court_H(mid, a), srv, max(prev_end + 1.0, a - 22.0), a - MIN_GAP)
        # shirt color: near minus far (cached: the image reads are the slow part)
        key = f"{int(a)}_{int(b)}"
        if not colors:
            pass
        elif key not in cache:
            cols = []
            for s in range(int(a) + 1, min(n, int(b))):
                r, fr = near_far(pose[s])
                if r is None or fr is None:
                    continue
                img = cv2.imread(lab.kf_file(out, s, kf))
                c1, c2 = torso_color(img, r), torso_color(img, fr)
                if c1 is not None and c2 is not None:
                    cols.append((c1 - c2).tolist())
            cache[key] = cols
            dirty = True
        cols = [np.array(c) for c in cache[key]] if colors else []
        feats.append(np.median(cols, 0) if len(cols) >= 2 else None)
        last = None
        if q is not None:
            # "nearWins": what the old ball rule says (None = no decision); "case": the case of the rule (sc.old_case_key)
            last = {"nearWins": w, "case": old_case, "t": a_end_t(q, t_end),
                    "endY": q["end_y"], "endZ": q["end_z"], "netZ": None if np.isnan(q["net_z"]) else q["net_z"],
                    "toFar": bool(q["to_far"]), "speed": q["speed"], "src": int(q["src"]),
                    "margin": None if np.isnan(q["margin"]) else q["margin"],
                    "bx": None if np.isnan(q["bx"]) else q["bx"], "by": None if np.isnan(q["by"]) else q["by"], "tRel": q["t_rel"]}
        rows.append({"start": a, "end": b, "prob": prob, "pBall": pw, "serverNear": srv, "serveSpeed": speed, "fault": fault, "lastShot": last,
                     "shots": int(sum(sc.usable(f, p["min_speed"]) and sc.pos_ok(f) and a <= f["t0"] <= b for f in fls)), "poseSide": pose_side})
        if SERVE_POSE_SIDE:                          # A55
            has_court = os.path.exists(os.path.join(out, "court.json"))
            rows[-1]["sideServe"] = serve_pose_side(mid, pose if has_court else None, own, a, srv) if g_right is None else (g_near, g_right)
            if FAULT_END_Y and not SERVE_END_Y_ON and ev and court_hit(ev[0]):     # A111: the side for the fault rule
                rows[-1]["sideServeY"] = side_without_court_hits(mid, pose if has_court else None, serves, a, srv_pose)
            if FAULT_FLIGHT_M:                       # A168: the side of the fault rule (a flight only from FAULT_FLIGHT_M)
                rows[-1]["sideFault"] = serve_pose_side(mid, pose if has_court else None, serves, a, srv, flight_min=FAULT_FLIGHT_M)
                if "sideServeY" in rows[-1]:
                    rows[-1]["sideFaultY"] = side_without_court_hits(mid, pose if has_court else None, serves, a, srv_pose,
                                                                     flight_min=FAULT_FLIGHT_M)
            if FAULT_NO_END and has_court:           # A94: the feet x of each end at the start, for fault_rallies
                rows[-1]["feetX"] = (pose_feet_x(mid, pose, a, True), pose_feet_x(mid, pose, a, False))
        if ch is not None:
            rows[-1]["chainCase"], rows[-1]["chainNearWins"] = ch["case"], ch["nearWins"]
            rows[-1]["chain"] = chain_row
            why = doubt(chain_row, b) if chain_row is not None else None
            if why:
                chain_row["doubt"] = why
        if NETHIT != "0":                            # G7 (c), E146
            rows[-1]["netHit"] = net_hit(ch, a, b, nets)
        if spg is not None:                          # A141 P1
            rows[-1]["servePoseGap"] = spg
        prev_end = b
    if dirty:
        json.dump(cache, open(cp, "w"))
    for r, f, c in zip(rows, flips(feats), feats):
        r["flip"] = f
        r["color"] = None if c is None else [float(x) for x in c]      # for identity.py (E22)
    return rows


def serve_pose_gap(pose, H, near, lo, hi):
    """A141 P1 (SERVE_POSE_GAP): the seconds s in lo..hi whose keyframe (pose[s], lab.pose_by_second) shows the player
    of the server end (near: True = the near end) in a serve pose. H: the court homography of the pictures."""
    H = np.asarray(H, dtype=float)
    out = []
    for s in range(max(0, int(np.ceil(lo))), min(len(pose), int(np.floor(hi)) + 1)):
        best = None
        for r in pose[s]:
            if r[5] < 0.3:
                continue
            cx, cy, wu, ao, _ = person_feats(r, H)
            if abs(cx) <= 8 and abs(cy) <= 17 and (cy < 0) == bool(near) and (best is None or abs(cy) < best[0]):
                best = (abs(cy), wu, ao)
        if best is not None and np.isfinite(best[1]) and best[1] > SPG_WU and best[2] > SPG_AO:
            out.append(s)
    return out


def fault_pt(fa, fb, full, fl_t0, serves):
    """The window of the shots of a fault candidate (fa to fb). A47 (FAULT_SERVES): it also gets the serve events of
    its window, as the rally chain (1 s before to 2.5 s after), so shot_chain.serve_start acts on the fault chain."""
    fpt = {"start": fa, "end": fb, "events": full["events"], "kinks": [],
           "flights": [full["flights"][i] for i in np.nonzero((fl_t0 >= fa) & (fl_t0 <= fb))[0]]}
    if FAULT_SERVES and sc.SERVE_START != "0":
        fpt["serves"] = [e for e in serves if fa - 1.0 <= e[0] <= fb + 2.5]
    return fpt


def before_fault(sh, t_end):
    """E164 (a): the fault candidate of a shot that shot_chain.serve_start removed (a serve before the serve in play).
    Its chain is the removed shot (export form), so the fault clip of the app starts at its time."""
    one = sc.export({"case": "none", "nearWins": None, "last": None, "shots": [sh], "events": None}, t_end, T_CUT_E2E, False)["shots"][0]
    one.pop("late", None)
    return {"t": one["t"], "kind": "chain", "speed": one.get("kmh"), "near": bool(sh["near"]), "fromChain": True,
            "chain": {"shots": [one]}}


def segments(prob, full, cfg, t0=0.0, t1=None):
    """Step 1. The rally segments (start, end, prob; prob -1 = a short point) and the ball serve events inside
    t0 to t1 (s). full: the flights file, or None when the video has no ball stages (then: no short points).
    cfg: the settings of detect.py ("threshold", "shortPoints"; with no flights the Rough settings ROUGH_HI, ROUGH_LO and
    ROUGH_JOIN, ROUGH_MIN_LEN; A193, E482)."""
    hi = float(cfg.get("threshold", 0.5))
    lo = max(0.05, hi - 0.15)
    if full is None:
        t1 = len(prob) if t1 is None else t1
        return [(float(a), float(b), float(prob[int(a):int(b) + 1].mean()))
                for a, b in lab.segment(prob, smooth=1, hi=ROUGH_HI, lo=ROUGH_LO, min_len=ROUGH_MIN_LEN, join_gap=ROUGH_JOIN)
                if a >= t0 and b <= t1], []                     # A193: the Rough settings
    serves = serve_events(full["flights"], t0, len(prob) if t1 is None else t1)
    # E61: short points are off by default. Only 18 of 62 added short points were real on the 4 lab matches, and no
    # rule on the serve facts reached 70 % with a small loss of the real ones.
    return rallies(prob, serves, hi, lo, bool(cfg.get("shortPoints", False)), t0, t1), serves


def winners(mid, seg, full, serves, p=PARAMS, prob=None, given=None):
    """Step 2. The result rows of the rallies in seg: evidence; the winner = the evidence (pBall), or with CHAIN_DECODER=1 the score decoder from 0-0 with the server
    not known. Player 1 is the player at the near end in the first rally. The player at the near end comes from
    the shirt colors (identity.py, E22): the decoder gets it as evidence for each rally (E22b). The decoder's own
    state is not usable for the names: right for 30 to 66 %. prob: the GRU probabilities for the rally end
    detector (E60).
    given (the setting "rows" of detect.py, given_rows.py; None: the way of before): the rallies come from the basic
    detection. One (server near?, x side of the server > 0?) for each rally of seg, None for a value that is not known.
    Then the result has one row for each rally of seg in the same order, with the same start and end, and a known
    server and side stay: the rules that add, remove or move a rally and server_rule do not act on them."""
    import identity
    keep = given is not None
    rows = evidence(mid, seg, full, serves, p, prob, given)
    if SERVE_ANCHOR and prob is not None and not keep:
        add = serve_anchor_segs(rows, serves, full["flights"], prob)
        if add:                                      # the evidence of all rallies again, with the new ones (A46)
            seg = sorted(list(seg) + add, key=lambda s: s[0])
            rows = evidence(mid, seg, full, serves, p, prob)
    if SECOND_SERVE and prob is not None and not keep:
        add = second_serve_segs(rows, serves, full["flights"], prob)
        if add:                                      # the evidence of all rallies again, with the new ones (A38)
            rows = evidence(mid, sorted(list(seg) + add, key=lambda s: s[0]), full, serves, p, prob)
    if FAULT_OWN and not keep:                       # A127: a fault serve with the other side is a point of its own
        add = side_fault_segs(rows, full["flights"])
        if add:                                      # the evidence of all rallies again, with the new ones (as A46)
            own = {a for a, _, _ in add}
            rows = evidence(mid, sorted([(r["start"], r["end"], r["prob"]) for r in rows] + add, key=lambda s: s[0]),
                            full, serves, p, prob)
            for r in rows:
                if r["start"] in own:
                    r["ownServe"] = True             # fault_rallies keeps it
    if FAULT_SIDE and not keep:
        rows = fault_rallies(rows, serves)
    if NO_SERVE_DROP and not keep:
        rows = [r for r in rows if not (r["prob"] >= 0 and r.get("chain") is not None and not r["chain"]["shots"] and r["serverNear"] is None)]
    if PLAY_DROP and not keep:
        rows = [r for r in rows if not play_between(r, serves)]
    if SHORT_END and not keep:                       # A123: no short row of ball handling
        rows = short_end_drop(rows, serves)
    st0 = {(0, 0, 0, 0, -1, srv, True, 0): 0.5 for srv in (1, 2)}
    # A106: with identity.ID_BREAK (CHAIN_ID_BREAK) a clothes change after a pause is a break of the color identity; the
    # serve end links the two sides (the server changes each game)
    near1 = identity.p1_near([r["color"] for r in rows], [r["serverNear"] for r in rows],
                             [None] + [rows[i]["start"] - rows[i - 1]["end"] for i in range(1, len(rows))])
    import looks                                     # A115: the look of the players of each rally (the app asks once for each)
    look = looks.index(len(rows), identity.breaks([r["color"] for r in rows], [None] + [rows[i]["start"] - rows[i - 1]["end"] for i in range(1, len(rows))]) if identity.ID_BREAK else [])
    if ID_ABS:
        md.FLIP, md.P_ID = None, ID_ABS
        ps = [(r["serverNear"], 0 if n1 else 1) for r, n1 in zip(rows, near1)]
    else:
        md.FLIP = [r["flip"] for r in rows]
        ps = [r["serverNear"] for r in rows]
    for i, r in enumerate(rows):
        r["pNull"] = P_NULL_SHORT if r["prob"] < 0 else p_null(r["prob"], r["shots"])
        r["pMiss"] = p_miss(r["start"] - rows[i - 1]["end"]) if i else 0.02
    if DECODER:
        post = md.decode([r["pBall"] for r in rows], ps, st0, [], [r["pMiss"] for r in rows], [r["pNull"] for r in rows])
    else:
        post = [r["pBall"] for r in rows]       # pNearWins = the evidence of the rally; no decoder
    out = []
    for i, (r, pp, p1_near) in enumerate(zip(rows, post, near1)):
        near_wins = None if abs(pp - 0.5) < 0.02 else bool(pp > 0.5)
        out.append({
            "start": start_clamp(r["start"], r["end"], serves) if START_CLAMP and not keep else r["start"], "end": r["end"],
            "kind": "short" if r["prob"] < 0 else "rally",
            "prob": None if r["prob"] < 0 else r["prob"], "pNotPoint": r["pNull"],
            "p1Near": p1_near, "pNearWins": pp, "pBall": r["pBall"], "look": look[i],
            "winner": None if near_wins is None else ("P1" if near_wins == p1_near else "P2"),
            "confidence": max(pp, 1 - pp),
            "server": None if r["serverNear"] is None else ("P1" if r["serverNear"] == p1_near else "P2"),
            "serverNear": r["serverNear"], "serveSpeedKmh": r["serveSpeed"], "fault": r["fault"],
            "serveSide": serve_side_name(r.get("sideServe")),      # A86: deuce, ad or None (from sideServe, A55)
            "shots": r["shots"], "lastShot": r["lastShot"], "endChangeBefore": bool(p1_near != near1[i - 1]) if i else None,     # E64: from the identity, as p1Near (the color flips had 7 false changes, the identity 1)
            # E28: the shot chain of the rally (shot_chain.py). E29: it is also the winner evidence of the
            # score model (CHAIN is on).
            "chain": r.get("chain")})
        if r.get("netHit") is not None:              # G7 (c): CHAIN_NETHIT "A" or "B"
            out[-1]["netHit"] = r["netHit"]
        if r.get("servePoseGap") is not None:        # A141 P1
            out[-1]["servePoseGap"] = r["servePoseGap"]
    sides = [r.get("sideServe") for r in rows]
    if let_rule.MODE and not keep:                   # A86 (E237): the same-side let rule, off by default (CHAIN_LET_RULE)
        out, sides = let_rule.apply(mid, out, sides, serves)
    if serve_gate.MODE and not keep:                 # A71 (E232, E233): the gate on by default, parity off (CHAIN_SERVE_GATE)
        out = serve_gate.apply(mid, out, sides)
    if server_rule.FILL:
        server_rule.apply(mid, out, [keep and given[i][0] is not None for i in range(len(out))])
    confidence.apply(out, serves)
    for o in out:                                    # A101: after confidence.py (S4), which does not know the reason
        if (o.get("chain") or {}).get("doubt"):
            o["confidentLevel"], o["confident"] = 0, False
    return out


def doubt(chain_row, t_end):
    """A101 (DOUBT): the letter of the reason why a chain winner is not sure ("a" or "b", see DOUBT; A104: "c" = the
    case "pred_line", always), or None.
    chain_row: sc.export of the rally; t_end: the end of the row."""
    li = chain_row["last"] if chain_row else None
    if li is None or chain_row["nearWins"] is None:
        return None
    sh = chain_row["shots"][li]
    if chain_row["case"] == "pred_line":             # A104: the winner of a predicted landing near a line
        return "c"
    if "a" in DOUBT and chain_row["case"] in ("in", "in_line") and sh.get("after") == 0.0:
        return "a"
    if "b" in DOUBT and li == 0 and sh["how"] == "first" and sh["end"] == "in" and t_end - sh["tEnd"] > DOUBT_AFTER:
        return "b"
    return None


def serve_side_name(side):
    """A86: "deuce", "ad" or None of a sideServe (A55: (server near?, x side > 0?)). The server stands right of the
    center mark in the deuce court (serve_ball.py): right is x > 0 for the near server and x < 0 for the far server."""
    if side is None:
        return None
    near, x_pos = side
    return "deuce" if bool(near) == bool(x_pos) else "ad"


# A178 (S5): the serve side x of a serve event from the start of its flight for the serve tests (serve_ball.start_of: the
# contact of a far serve with a toss anchor), not from p0. The first sample of such a flight can be 0.35 s after the
# contact, on the other side of the center line (m1021 37:15.95 page time: contact x +0.55 m, p0 x -1.02 m; then A38
# added no second-serve row). CHAIN_SIDE_CONTACT=0 gives the old way (p0).
SIDE_CONTACT = os.environ.get("CHAIN_SIDE_CONTACT", "1") != "0"


# A179 (S5): the fault serve box side (CHAIN_SERVE_BOX) from side_x of the fault candidate (the contact of a far serve
# with a toss anchor), not from p0. CHAIN_BOX_CONTACT=0 gives the old way.
BOX_CONTACT = os.environ.get("CHAIN_BOX_CONTACT", "1") != "0"


def side_x(e):
    """The x (m) of the serve flight start of serve event e (see SIDE_CONTACT)."""
    from serve_ball import start_of
    f = e[3]
    return float(start_of(f)[1][0] if SIDE_CONTACT and f.get("contact") is not None else f["p0"][0])


def serve_side(serves, a, flight_min=None):
    """(server near?, x side of the serve flight start > 0?) of the first serve event (not a toss alone) of a rally
    that starts at a, or None. A168: flight_min: the distance from the middle that the flight start needs (None:
    SIDE_X)."""
    ev = [e for e in serves if a - 1.0 <= e[0] <= a + 2.5 and serve_fact(e)]
    if not ev or abs(side_x(ev[0])) < (SIDE_X if flight_min is None else max(SIDE_X, flight_min)):
        return None
    return ev[0][1], side_x(ev[0]) > 0


def serve_fact(e):
    """True for a serve event that gives the server end and the side: not a toss alone; with SERVE_END_Y_ON (A94) not a
    "fast" event that starts less than SERVE_END_Y m from the net (a hit in the court)."""
    if e[2] == "toss":
        return False
    return not (SERVE_END_Y_ON and e[2] == "fast" and abs(float(e[3]["p0"][1])) < SERVE_END_Y)


def start_clamp(a, b, serves):
    """A59 (see START_CLAMP): the start of a row from a to b, clipped to the band around the first serve event (not a
    toss alone) from a - START_BEFORE to a + START_AFTER; not later than b - 1 s. a when there is no such event."""
    ev = [e for e in serves if a - START_BEFORE <= e[0] <= a + START_AFTER and e[2] != "toss"]
    if not ev:
        return a
    s = float(ev[0][0])
    return min(max(a, s - START_C - START_W), s - START_C + START_W, max(a, b - 1.0))


def pose_feet_x(mid, pose, t, near):
    """A55: the court x (m) of the feet of the near (or far) player (server_end.near_far, the bottom center of the
    box, ball_events.court_H at t) in the seconds int(t) - 1 and int(t), the median; None with no pose there."""
    H = court_H(mid, t)
    xs = []
    for s in (int(t) - 1, int(t)):
        if not 0 <= s < len(pose):
            continue
        r, fr = near_far(pose[s])
        row = r if near else fr
        if row is None:
            continue
        xs.append(float(cv2.perspectiveTransform(np.array([[[(row[1] + row[3]) / 2, row[4]]]], np.float64), H)[0, 0, 0]))
    return float(np.median(xs)) if xs else None


def serve_pose_side(mid, pose, serves, a, server_near, feet=False, flight_min=None):
    """A55 (see SERVE_POSE_SIDE): (server near?, x side > 0?) of a rally that starts at a, or None. The server end: the
    first serve event (not a toss alone) from a - 1 to a + 2.5 s, else server_near. The x side: the pose feet x of
    that player at the time of that serve event (else at a), then the x of the serve flight start; known when
    |x| >= SIDE_X. pose: the poses of each second, or None (no court H). A94 (STANCE_SIDE): the feet 1 s before the
    serve event. A167: feet=True gives a third value, True when the x side is from the feet (not the flight).
    A168: flight_min: the distance from the middle that the flight start needs (None: SIDE_X)."""
    ev = [e for e in serves if a - 1.0 <= e[0] <= a + 2.5 and serve_fact(e)]
    near = bool(ev[0][1]) if ev else server_near
    if near is None:
        return None
    t = (float(ev[0][0]) - (1.0 if STANCE_SIDE else 0.0)) if ev else a
    x = None if pose is None else pose_feet_x(mid, pose, t, near)
    if x is not None and abs(x) >= SIDE_X:
        return (near, x > 0, True) if feet else (near, x > 0)
    if ev and abs(side_x(ev[0])) >= (SIDE_X if flight_min is None else max(SIDE_X, flight_min)):
        return (near, side_x(ev[0]) > 0, False) if feet else (near, side_x(ev[0]) > 0)
    return None


def court_hit(e):
    """A111: True for a "fast" serve event that starts less than SERVE_END_Y m from the net (a hit in the court)."""
    return e[2] == "fast" and abs(float(e[3]["p0"][1])) < SERVE_END_Y


def side_without_court_hits(mid, pose, serves, a, srv_pose, flight_min=None):
    """A111 (FAULT_END_Y): serve_pose_side of a row with the SERVE_END_Y test on: the server end from the first serve
    event that is not a hit in the court (else srv_pose, the server end of the pose), and the side of that end."""
    global SERVE_END_Y_ON
    old, SERVE_END_Y_ON = SERVE_END_Y_ON, True
    try:
        ev = [e for e in serves if a - 1.0 <= e[0] <= a + 2.5 and (e[2] == "toss" or serve_fact(e))]
        return serve_pose_side(mid, pose, serves, a, ev[0][1] if ev else srv_pose, flight_min=flight_min)
    finally:
        SERVE_END_Y_ON = old


def row_side(r, serves):
    """The side of rally r for FAULT_SIDE: with SERVE_POSE_SIDE its "sideServe" (A55) when it is known, else the old
    rule: the serve flight (serve_side), then the pose side at the rally start (POSE_SIDE). A111 (FAULT_END_Y): the
    "sideServeY" of a row whose first serve event is a hit in the court. A168 (FAULT_FLIGHT_M): "sideFault" and
    "sideFaultY" in place of them when the row has them, and the serve flight only from FAULT_FLIGHT_M."""
    sv, sy = ("sideFault", "sideFaultY") if "sideFault" in r else ("sideServe", "sideServeY")
    if FAULT_END_Y and sy in r:
        return None if r[sy] is None else tuple(r[sy])
    if SERVE_POSE_SIDE and r.get(sv) is not None:
        return tuple(r[sv])
    return serve_side(serves, r["start"], FAULT_FLIGHT_M or None) or (r.get("poseSide") if POSE_SIDE else None)


def second_serve_segs(rows, serves, flights, prob, hi=0.5):
    """A38 (see SECOND_SERVE): the new rally segments (start, end, GRU max) of the second-serve points after a short
    rally that the GRU did not find. rows: the rallies with their chain; serves: serve_events; prob: the GRU of each
    second."""
    fl = sorted((f for f in flights if f.get("t0") is not None), key=lambda f: f["t0"])
    t0s = [f["t0"] for f in fl]
    out = []
    for i, r in enumerate(rows):
        if r.get("chain") is None:
            continue
        s1 = serve_side(serves, r["start"])
        if len(r["chain"]["shots"]) > SS_SHOTS or s1 is None:
            if "r" not in REPLAY or len(end_shots(r)) > REPLAY_SHOTS:
                continue
            s1 = row_side(r, serves)                 # A107: the pose side when the serve event gives none
        if s1 is None:
            continue
        ev = [e for e in serves if 0 < e[0] - r["end"] <= SS_NEXT and e[2] in ("serve", "toss+serve") and bool(e[1]) == s1[0]]
        if not ev:
            continue
        t, x = float(ev[0][0]), side_x(ev[0])
        if abs(x) < SIDE_X or (x > 0) != s1[1]:
            continue
        nxt = rows[i + 1]["start"] if i + 1 < len(rows) else float("inf")
        if nxt < t + SS_QUIET or float(np.max(prob[int(t):int(t) + SS_QUIET + 1])) >= hi:
            continue
        k = int(np.searchsorted(t0s, t - 0.3))
        if k >= len(fl):
            continue
        j = k
        while j + 1 < len(fl) and fl[j + 1]["t0"] - fl[j]["t0"] <= SS_GAP:
            j += 1
        a = max(t - SS_BEFORE, r["end"] + 0.5)
        b = min(max(float(fl[j]["t1"]), t) + SS_AFTER, nxt - 0.5)
        if b > a:
            out.append((a, b, round(float(np.max(prob[int(a):int(b) + 1])), 3)))
    return out


def play_between(r, serves):
    """A48 (see PLAY_DROP): True when the rally r (a row of evidence) has no fact of a point: ball play between points."""
    if r["prob"] < 0 or r.get("chain") is None or r["serverNear"] is not None:
        return False
    if any(r["start"] - 1.0 <= e[0] <= r["end"] and e[2] != "toss" for e in serves or ()):
        return False
    return not any(s.get("end") in PLAY_ENDS for s in r["chain"]["shots"])


def serve_anchor_segs(rows, serves, flights, prob, hi=0.5):
    """A46 (see SERVE_ANCHOR): the new rally segments (start, end, GRU max) at the serve events with no rally near
    them. rows: the rallies (start, end); serves: serve_events; prob: the GRU of each second."""
    fl = sorted((f for f in flights if f.get("t0") is not None and f.get("p0") is not None), key=lambda f: f["t0"])
    t0s = [f["t0"] for f in fl]
    starts = sorted(r["start"] for r in rows)
    out, last = [], -float("inf")

    def gmax(a, b):
        w = prob[max(int(a), 0):int(b) + 1]
        return float(np.max(w)) if len(w) else 0.0
    for e in serves or []:
        if e[2] not in ("serve", "toss+serve"):
            continue
        t = float(e[0])
        if t < last or any(r["start"] - SA_BEFORE <= t <= r["end"] + SA_AFTER for r in rows):
            continue
        if gmax(t, t + SS_QUIET) >= hi or gmax(t, t + SA_WIN) < SA_FLOOR:
            continue
        k = int(np.searchsorted(t0s, t - 0.3))
        if k >= len(fl):
            continue
        j = k
        while j + 1 < len(fl) and fl[j + 1]["t0"] - fl[j]["t0"] <= SS_GAP:
            j += 1
        g = fl[k:j + 1]
        ch = sum(1 for i in range(1, len(g)) if np.sign(g[i]["p0"][1]) != np.sign(g[i - 1]["p0"][1]))
        if len(g) < SA_FLIGHTS or ch < SA_CHANGES:
            continue
        b = max(float(g[-1]["t1"]), t) + SS_AFTER
        nxt = next((s for s in starts if s > t), float("inf"))
        if nxt - b < SA_PAUSE:                       # the filter: the play runs on into the next rally
            continue
        a = t - SS_BEFORE
        out.append((a, b, round(gmax(a, b), 3)))
        last = b
    return out


def short_play(r):
    """A161: True if the chain shots of row r up to its end lie within FAULT_GAP_PLAY s of its first shot (or the test
    is off)."""
    t = [x["t"] for x in r["chain"]["shots"] if x["t"] <= r["end"]]
    return not FAULT_GAP_PLAY or len(t) < 2 or max(t) - min(t) <= FAULT_GAP_PLAY


def fault_shots_ok(shots):
    """The shot test of a fault rally (FAULT_SIDE): FAULT_SHOTS shots or less; with FAULT_PLAY_ON (A50) also more shots
    when the first shot (the serve) ends out or in the net."""
    if len(shots) <= FAULT_SHOTS:
        return True
    return FAULT_PLAY_ON and shots[0].get("end") in FAULT_PLAY_ENDS


def fault_rallies(rows, serves):
    """E122: removes each rally that is a first-serve fault before the next rally (see FAULT_SIDE). The next rally
    gets its serve event as the fault candidate when it has none. A94 (FAULT_NO_END): a row with no server end and no
    side takes the server end of the next row when the feet of that player stand like a server (see FAULT_NO_END);
    with no serve event its first chain shot is the fault candidate. FAULT_GAP: a next row that starts FAULT_GAP s or
    less after the end of the row needs no shot test."""
    out, i = [], 0
    while i < len(rows):
        r = rows[i]
        nxt = rows[i + 1] if i + 1 < len(rows) else None
        if (nxt is not None and r.get("chain") is not None and nxt["start"] - r["end"] <= FAULT_NEXT
                and not r.get("ownServe")             # A127: an other-side serve row is not a fault
                and (fault_shots_ok(end_shots(r) if "f" in REPLAY else r["chain"]["shots"]) or (nxt["start"] - r["end"] <= FAULT_GAP and short_play(r)))):
            s1, s2 = row_side(r, serves), row_side(nxt, serves)
            y_side = FAULT_END_Y and ("sideServeY" in r or "sideServeY" in nxt)     # A111: see FAULT_END_Y
            no_end = False
            if FAULT_NO_END and s1 is None and s2 is not None and r.get("serverNear") is None and r.get("feetX"):
                x = r["feetX"][0 if s2[0] else 1]
                if x is not None and SIDE_X <= abs(x) <= STANCE_MAX:
                    s1, no_end = (s2[0], x > 0), True
            if s1 is not None and s1 == s2:
                e = [x for x in serves if r["start"] - 1.0 <= x[0] <= r["start"] + 2.5 and serve_fact(x)]
                if nxt.get("fault") is None and e:
                    e = e[0]
                    nxt["fault"] = {"t": e[0], "kind": e[2], "speed": 3.6 * float(np.linalg.norm(e[3]["v0"])), "fromRally": True}
                    fs = [dict(x) for x in r["chain"]["shots"] if e[0] - FAULT_BEFORE <= x["t"] <= e[0] + FAULT_AFTER]
                    if FAULT_ROW_SHOTS and any(abs(x["t"] - e[0]) <= sc.SB_AT for x in fs):     # A181: a shot at the serve
                        nxt["fault"]["chain"] = {"shots": fs}
                elif nxt.get("fault") is None and (no_end or y_side) and r["chain"]["shots"]:
                    sh = r["chain"]["shots"][0]
                    nxt["fault"] = {"t": sh["t"], "kind": "chain", "speed": sh.get("kmh"), "fromRally": True,
                                    "chain": {"shots": [sh]}}
                i += 1
                continue
        out.append(r)
        i += 1
    return out


def rally_rows(seg):
    """The result rows with only the boundaries: no ball stages, or a partial result (G13). prob -1 = a short point."""
    return [{"start": a, "end": b, "kind": "short" if prob < 0 else "rally", "prob": None if prob < 0 else prob} for a, b, prob in seg]
