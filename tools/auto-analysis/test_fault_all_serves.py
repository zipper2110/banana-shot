"""Tests of CHAIN_FAULT_ALL_SERVES (A156 R1, E337): the fault candidate search can use the serve events without the
return filter. Usage: python -m unittest test_fault_all_serves"""
import unittest
import chain


class FaultEvents(unittest.TestCase):
    def setUp(self):
        self.old_flag, self.old_fn = chain.FAULT_ALL_SERVES, chain.serve_events
        self.calls = []
        chain.serve_events = lambda flights, t0, t1, rally_filter=None: self.calls.append(rally_filter) or ["all"]

    def tearDown(self):
        chain.FAULT_ALL_SERVES, chain.serve_events = self.old_flag, self.old_fn

    def test_off_uses_the_rally_serve_events(self):
        chain.FAULT_ALL_SERVES = False
        serves = [(10.0, True, "serve", {})]
        self.assertIs(chain.fault_events({"flights": []}, serves), serves)
        self.assertEqual(self.calls, [])

    def test_on_uses_the_events_with_no_return_filter(self):
        chain.FAULT_ALL_SERVES = True
        self.assertEqual(chain.fault_events({"flights": []}, []), ["all"])
        self.assertEqual(self.calls, [False])

    def test_off_by_default(self):
        import importlib, os
        os.environ.pop("CHAIN_FAULT_ALL_SERVES", None)
        self.assertFalse(importlib.reload(chain).FAULT_ALL_SERVES)


if __name__ == "__main__":
    unittest.main()
