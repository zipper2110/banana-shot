"""E159: the rule of label_faults.infer_faults on made-up marks . Usage: python -m unittest test_label_faults"""
import unittest
import json, os, tempfile
import label_faults as lf
from label_faults import infer_faults


def sv(t, end="far", x=False):
    return {"kind": "serve", "end": end, "fault": x, "t": t}


def b(t, cx=None, cy=-3.0, out=False):
    return {"kind": "bounce", "out": out, "seen": True, "t": t, **({"court": [cx, cy]} if cx is not None else {})}


def net(t, k="stop"):
    return {"kind": "net", "net": k, "t": t}


def res(ev, **k):
    return [(r["fault"], r["reason"]) for r in infer_faults(ev, **k)]


class LabelFaults(unittest.TestCase):
    def test_order_decides_before_the_gap(self):
        # s008 marks 17 to 24 (the manager, 2026-12-10): the point of mark 17 ends with a net stop after the near shot
        # (mark 20). So mark 21 is the first serve of a new point; its net stop is a first-serve fault, and mark 23 is
        # its second serve, although the gap is 18.7 s (more than NEW_MIN).
        ev = [sv(1469.92), b(1470.82, -1.304, -4.58), {"kind": "shot", "end": "near", "t": 1471.52}, net(1472.17),
              sv(1488.434), net(1488.901), sv(1507.148), b(1507.998, 1.035, -2.804)]
        got = res(ev)
        assert got[0][0] is False
        assert got[1][0] is True and "first serve" in got[1][1], got[1]
        assert got[2][0] is False and "second serve" in got[2][1], got[2]

    def test_the_gap_decides_when_the_order_does_not(self):
        # No serve before it in the labels: the order does not tell a first serve from a second serve.
        ev = [sv(0), net(0.6), sv(18.7), b(19.5, 1.0)]
        assert res(ev)[0][0] is False and "a new point" in res(ev)[0][1]

    def test_x_not_read(self):
        # No fault flag (2026-12-10): the X mark is not read; 30 s later is a new point.
        ev = [sv(0, x=True), b(0.8, 1.0, out=True), sv(30)]
        assert res(ev)[0][0] is False


    def test_gap_limits(self):
        for gap, want in ((6.0, True), (12.6, True), (13.5, "unsure"), (14.6, False), (20.0, False)):
            assert res([sv(0), net(0.5), sv(gap)])[0][0] == want, gap


    def test_other_end_and_no_later_serve(self):
        assert res([sv(0), net(0.5), sv(6, "near")])[0][0] is False
        assert res([sv(0), net(0.5)])[0][0] == "unsure"


    def test_box(self):
        assert res([sv(0), b(0.8, 2.0, -8.0, out=True), sv(20), b(20.8, 2.0)])[0][0] == "unsure"     # same box, long gap
        assert res([sv(0), b(0.8, 2.0, -8.0, out=True), sv(9), b(9.8, 2.0)])[0][0] is True
        assert res([sv(0), b(0.8, 2.0, -8.0, out=True), sv(20), b(20.8, -2.0)])[0][0] is False
        assert res([sv(0), b(0.8, 2.0, -8.0, out=True), sv(9), b(9.8, -2.0)])[0][0] == "unsure"     # other box, short gap
        # out inside a service box = the wrong box: the side is the other side
        assert res([sv(0), b(0.8, 0.6, -4.0, out=True), sv(20), b(20.8, 1.2)])[0][0] is False


    def test_let_and_second_serve(self):
        assert res([sv(0), net(0.5, "cord"), b(0.7, 2.0), sv(12)])[0][0] == "unsure"
        assert res([sv(0), net(0.5, "cord"), b(0.7, 2.0, -8.0, out=True), sv(6)])[0][0] is True
        r = res([sv(0), net(0.5), sv(6), b(6.8, 2.0, -8.0, out=True)])           # fault, then a double fault, no later serve
        assert r[0][0] is True and r[1][0] is False and r[1][1].startswith("the second serve")



class UserChecks(unittest.TestCase):
    """label_checks.json (the user, 2026-12-09): a checked "no fault serve in the span" wins over the rule."""
    CHECK = {"fragment": "s999", "noFaultServe": True, "span": [99.0, 110.0], "checked": "2026-12-09"}

    def test_s048_is_in_the_file(self):
        c = lf.user_check("s048")
        self.assertEqual((c["match"], c["noFaultServe"], c["checked"]), ("m1021", True, "2026-12-09"))
        self.assertIsNone(lf.user_check("s000"))

    def test_a_missing_file_gives_no_check(self):
        self.assertIsNone(lf.user_check("s048", os.path.join(tempfile.gettempdir(), "no-such-checks.json")))

    def test_a_checked_span_has_no_fault(self):
        ev = [{"kind": "serve", "end": "far", "fault": False, "t": 100.0}, {"kind": "net", "net": "stop", "t": 100.5},
              {"kind": "serve", "end": "far", "fault": False, "t": 106.0}, {"kind": "serve", "end": "far", "fault": False, "t": 120.0},
              {"kind": "net", "net": "stop", "t": 120.5}, {"kind": "serve", "end": "far", "fault": False, "t": 126.0}]
        before = [r["fault"] for r in infer_faults(ev)]
        got = infer_faults(ev, check=self.CHECK)
        self.assertEqual((before[0], before[2]), (True, True))
        self.assertEqual((got[0]["fault"], got[2]["fault"]), (False, True))       # 120 s is outside the span
        self.assertIn("user check 2026-12-09", got[0]["reason"])
        json.dumps(got)


if __name__ == "__main__":
    unittest.main()
