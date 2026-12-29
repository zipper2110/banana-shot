"""S5 court rule, the Yana check again (prepared 2026-12-26; it needs the manager's GO and the user's time).
Two parts, each a CourtAppCheckMain run of s5/quick-look-app (snapshot ws/s5/courtapp/classes_app, COMMIT.txt) on
Yana's rows 528-1600 s (34 rows), the serve step only (no gaps: "-"):
  1. yana_off: the court rule off ("nocourt": no court in singles, the rule of the middle). The known part: its reads
     must be the reads of today ("ctx"). If not, the build is not today's serve step: stop, no conclusion.
  2. yana_on: the court rule on (the app of the branch).
Each output (yana_off.json, yana_on.json) has for each row the read of today ("ctx"), the new read ("read", "sure")
and if the row had the second pass ("second"); also "secondPass", "secondRows" and the step times. The main writes it
after the serve step. Calculated time: about 35 s start and model load and about 165 s for the 34 rows in each part
(the run of 13:28: 167 s with the court), so about 7 min for both. Run it alone under the heavy lock (TIME) in limit.py 8.
The STOP file stops it before each part. Score: score_yana.py.
The new start of 2026-12-26 14:2x (the manager's GO): rows 528-1165 (the first 22 of the 34) and a stop before the
second part when the first part took more than 162 s (2.7 min).
Usage: run_yana.py [off|on|both] [row range, default 528-1600] [max seconds of the first part, default none]"""
import os, sys, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import run_small as rs

NEW = [rs.B + r"\classes_app\test-classes", rs.B + r"\classes_app\classes"]
PARTS = {"off": ("yana_off", ["nocourt"]), "on": ("yana_on", [])}


def main(which, rows, first_max):
    for q, p in enumerate(["off", "on"] if which == "both" else [which]):
        if os.path.exists(rs.STOP):
            print("STOP file: stops before", p, flush=True)
            return 3
        name, extra = PARTS[p]
        t = time.time()
        rc = rs.java(name, NEW, "org.litvin.autodetect.rough.CourtAppCheckMain",
                     [rs.N, rs.CTX.format("m1220"), os.path.join(rs.B, name + ".json"), rows, "-", *extra])
        if rc:
            return rc
        if q == 0 and first_max is not None and time.time() - t > first_max:
            print("first part took %.1f s, more than %.0f s: stops before the second part" % (time.time() - t, first_max), flush=True)
            return 4
    return 0


if __name__ == "__main__":
    rc = main(sys.argv[1] if len(sys.argv) > 1 else "both", sys.argv[2] if len(sys.argv) > 2 else "528-1600",
              float(sys.argv[3]) if len(sys.argv) > 3 else None)
    print("RUN_RC=%d" % rc, flush=True)
    sys.exit(rc)
