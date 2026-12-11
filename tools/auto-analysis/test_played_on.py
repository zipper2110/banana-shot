"""A174 (the user, 2026-12-11): an out bounce followed by a hit in the same rally is "played on". The user's guard:
played on changes only the point flow; the bounce stays out by its real distance for the truth and every line-call
measure. Usage: python -m unittest test_played_on"""
import json, os, tempfile, unittest
import case_lib
import label_faults as lf
import label_measure as lm
import score_events as se
import truth_judge as tj


def sv(t, end="near"):
    return {"kind": "serve", "end": end, "t": t}


def sh(t, end):
    return {"kind": "shot", "end": end, "t": t}


def b(t, out=False, court=(1.0, 4.0)):
    return {"kind": "bounce", "out": out, "seen": True, "t": t, "court": list(court)}


def net(t, kind="stop"):
    return {"kind": "net", "net": kind, "t": t}


class PlayedOn(unittest.TestCase):
    def test_an_out_serve_returned_by_the_receiver_is_played_on_and_stays_out(self):
        E = lf.played_on([sv(10.0), b(10.8, out=True, court=(1.0, 6.5)), sh(11.4, "far"), b(12.4, court=(0.5, -8.0))])
        self.assertIs(E[1]["out"], True)
        self.assertIs(E[1]["playedOn"], True)
        self.assertFalse(lf.ends_point(E[1]))
        r = lf.infer_faults(E)[0]
        self.assertIs(r["fault"], False)
        self.assertIn("played on", r["reason"])

    def test_the_input_is_not_changed(self):
        ev = [sv(10.0), b(10.8, out=True), sh(11.4, "far")]
        lf.played_on(ev)
        self.assertEqual(ev[1], b(10.8, out=True))

    def test_a_hit_of_the_same_end_is_not_a_return(self):
        E = lf.played_on([sh(10.0, "near"), b(10.8, out=True), sh(11.4, "near")])
        self.assertNotIn("playedOn", E[1])
        self.assertTrue(lf.ends_point(E[1]))

    def test_a_hit_later_than_the_gap_is_not_the_same_rally(self):
        E = lf.played_on([sh(10.0, "near"), b(10.8, out=True), sh(10.8 + lf.PLAYED_ON_GAP + 0.1, "far")])
        self.assertNotIn("playedOn", E[1])

    def test_a_net_or_a_bounce_between_is_not_played_on(self):
        for mid in (net(11.0), b(11.0)):
            E = lf.played_on([sh(10.0, "near"), b(10.8, out=True), mid, sh(11.4, "far")])
            self.assertNotIn("playedOn", E[1], mid)

    def test_an_in_bounce_is_never_played_on(self):
        E = lf.played_on([sh(10.0, "near"), b(10.8), sh(11.4, "far")])
        self.assertNotIn("playedOn", E[1])

    def test_the_fault_map_does_not_take_a_played_on_serve(self):
        E = lf.played_on([sv(10.0), b(10.8, out=True, court=(1.0, 6.5)), sh(11.4, "far")])
        self.assertFalse(lm._out_or_stop(lf._after_serve(E, 0)[1]))

    def test_the_line_call_measure_counts_a_played_on_bounce_as_out(self):
        # The user's guard: no line-call measure counts it as in. A chain bounce at the same out place is right.
        E = lf.played_on([sv(10.0), b(10.8, out=True, court=(1.0, 6.9)), sh(11.4, "far")])
        out = lm.event_errors(E, {}, None, [], [], [], [{"t": 10.8, "court": [1.0, 6.9]}], [E[1]], [(0, 0)], [], [], [])
        self.assertEqual((out["inOutN"], out["inOutOk"]), (1, 1))
        out = lm.event_errors(E, {}, None, [], [], [], [{"t": 10.8, "court": [1.0, 5.0]}], [E[1]], [(0, 0)], [], [], [])
        self.assertEqual(out["inOutWrong"][0]["label"], "out")

    def test_the_judge_goes_on_after_a_played_on_serve(self):
        # m001 48:26 (the user): a first-serve fault, the second serve a bit out, the receiver plays on and hits the net.
        # A174: the near server wins; without it: a double fault, the far player wins. The marked end is 2.2 s after
        # the last mark (the judge cuts the contacts of the last T_CUT s).
        ev = [sv(5.0), net(5.5), sv(12.0), b(12.8, out=True, court=(0.0, 6.5)), sh(13.4, "far"), net(13.8)]
        self.assertFalse(tj.judge(se.serve_faults(ev), 16.0)["nearWins"])
        self.assertTrue(tj.judge(se.serve_faults(lf.played_on(ev)), 16.0)["nearWins"])

    def test_labels_give_the_truth_and_the_raw_marks(self):
        d = tempfile.mkdtemp()
        old = (case_lib.ROOT, case_lib.LABELS, case_lib.PUBLISHED)
        try:
            case_lib.ROOT, case_lib.LABELS, case_lib.PUBLISHED = d, os.path.join(d, "labels"), os.path.join(d, "published.json")
            os.makedirs(case_lib.LABELS)
            json.dump({"fragments": [{"id": "x001", "t0": 5.0}]}, open(os.path.join(d, "manifest.json"), "w"))
            ev = [sv(10.0), b(10.8, out=True), sh(11.4, "far")]
            json.dump({"t0": 5.0, "events": ev}, open(os.path.join(case_lib.LABELS, "x001.events.json"), "w"))
            got = case_lib.labels(lambda *a: None)["x001"]["events"][1]
            self.assertEqual((got["out"], got["playedOn"]), (True, True))
            self.assertEqual(case_lib.labels(lambda *a: None, raw=True)["x001"]["events"], ev)
        finally:
            case_lib.ROOT, case_lib.LABELS, case_lib.PUBLISHED = old


M001 = os.path.join(case_lib.LABELS, "m001.events.json")
T_4826 = 2906.892            # m001 48:26.892 (page time): the second serve, a bit out, played on (the user, 2026-12-11)


def m001_rally():
    """The user's m001 marks, or None while the rally marks after 48:26.892 are not in the file."""
    if not os.path.exists(M001):
        return None
    ev = json.load(open(M001, encoding="utf-8"))["events"]
    return ev if any(e["kind"] == "shot" and 0 < e["t"] - T_4826 <= lf.PLAYED_ON_GAP for e in ev) else None


@unittest.skipIf(m001_rally() is None, "m001: the rally marks of 48:27 to 48:34 are not in yet")
class M001PlayedOn(unittest.TestCase):
    def test_the_bounce_stays_out_and_the_serve_is_no_double_fault(self):
        L = case_lib.labels(lambda *a: None)["m001"]
        E = L["events"]
        k = min(range(len(E)), key=lambda i: abs(E[i]["t"] - T_4826))
        self.assertEqual(E[k]["kind"], "bounce")
        self.assertIs(E[k]["out"], True)                 # the real call: out (no "in" in the truth)
        self.assertIs(E[k].get("playedOn"), True)
        serve = max((e for e in E if e["kind"] == "serve" and e["t"] < T_4826), key=lambda e: e["t"])
        self.assertIs(next(r for r in lf.infer_faults(E) if abs(r["t"] - serve["t"]) < 1e-6)["fault"], False)
        r = [x for x in tj.measure(["m1015"]) if x["fragment"] == "m001" and x["start"] < T_4826 < x["end"]][0]
        self.assertNotEqual(r["case"], "double")


if __name__ == "__main__":
    unittest.main()
