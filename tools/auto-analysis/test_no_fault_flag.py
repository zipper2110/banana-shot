"""No fault flag (the user, 2026-12-10, gap-program.md "No fault flag"): a serve fault comes only from the marks after
the serve (an out bounce, a net stop). A "fault" field of an old label file is not read.
Usage: python -m unittest test_no_fault_flag"""
import unittest
import score_events as se
from label_faults import infer_faults


def serve(t, end="far", **k):
    return {"kind": "serve", "end": end, "t": t, **k}


def faults(ev):
    return [e["fault"] for e in se.serve_faults(ev) if e["kind"] == "serve"]


class NoFaultFlag(unittest.TestCase):
    def test_a_flag_with_an_in_bounce_is_no_fault(self):
        ev = [serve(10.0, fault=True), {"kind": "bounce", "out": False, "seen": True, "t": 10.8}]
        self.assertEqual(faults(ev), [False])
        self.assertIs(infer_faults(ev + [serve(18.0)])[0]["fault"], False)

    def test_no_flag_and_a_net_stop_is_a_fault(self):
        ev = [serve(10.0), {"kind": "net", "net": "stop", "t": 10.7}]
        self.assertEqual(faults(ev), [True])
        # The next serve of the same end 8 s later: the second serve, so a first-serve fault.
        self.assertIs(infer_faults(ev + [serve(18.0)])[0]["fault"], True)

    def test_a_net_cord_then_an_out_bounce_is_a_fault(self):
        ev = [serve(10.0), {"kind": "net", "net": "cord", "t": 10.6}, {"kind": "bounce", "out": True, "seen": True, "t": 11.0}]
        self.assertEqual(faults(ev), [True])

    def test_a_flag_with_no_mark_after_it_is_no_fault(self):
        self.assertEqual(faults([serve(10.0, fault=True)]), [False])


if __name__ == "__main__":
    unittest.main()
