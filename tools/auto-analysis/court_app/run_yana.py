"""S5 court rule, the Yana check again (prepared 2026-12-26; it needs the manager's GO, and the user's 4 minutes).
One part: CourtAppCheckMain of s5/quick-look-app (snapshot ws/s5/courtapp/classes_app, COMMIT.txt) on Yana's rows
528-1600 s (34 rows), the serve step only (no gaps: "-"). The output (new_yana2.json) has for each row the read of
today ("ctx"), the new read ("read", "sure"), and if the row had the second pass ("second"); also "secondPass",
"secondRows" and the step times. The main writes it after the serve step. Expected time: about 35 s model load and
about 170 s for the 34 rows (the run of 13:28: 167 s). Run it alone under the heavy lock (TIME) in limit.py 4.
The STOP file stops it before the start. Score: score_small.py-like, read new_yana2.json against the serve labels.
Usage: run_yana.py"""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import run_small as rs

NEW = [rs.B + r"\classes_app\test-classes", rs.B + r"\classes_app\classes"]


def main():
    if os.path.exists(rs.STOP):
        print("STOP file: no start", flush=True)
        return 3
    return rs.java("new_yana2", NEW, "org.litvin.autodetect.rough.CourtAppCheckMain",
                   [rs.N, rs.CTX.format("m1220"), os.path.join(rs.B, "new_yana2.json"), "528-1600", "-"])


if __name__ == "__main__":
    rc = main()
    print("RUN_RC=%d" % rc, flush=True)
    sys.exit(rc)
