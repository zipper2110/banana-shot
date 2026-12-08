"""Tests of A123 (chain.short_end_drop, switch CHAIN_SHORT_END): a short point (prob -1) whose serve comes from the
other end than the server of the rally rows before and after it is ball handling between the points. The rows are
the iPhone cases of A121 (E274): 3164.1 (a near "serve" between two far serves) and 4517.8 (a far toss event, a near
first shot).
Usage: python -m unittest test_short_end"""
import unittest
import chain


def row(start, prob, server_near, first_near=None, end=None):
    shots = [] if first_near is None else [{"t": start + 0.5, "near": first_near}]
    return {"start": start, "end": start + 5.0 if end is None else end, "prob": prob, "serverNear": server_near,
            "chain": {"shots": shots}}


def starts(rows):
    return [r["start"] for r in rows]


class ShortEnd(unittest.TestCase):
    def test_short_row_from_the_receiving_end_is_dropped(self):
        rows = [row(3149.0, 0.92, False), row(3164.12, -1.0, True, True), row(3197.0, 0.94, False)]
        self.assertEqual(starts(chain.short_end_drop(rows, [(3164.62, True, "fast", None)])), [3149.0, 3197.0])

    def test_rally_row_with_no_server_is_skipped(self):
        """3185.0: a GRU rally with no server yet; the next rally row with a known server counts."""
        rows = [row(3149.0, 0.92, False), row(3164.12, -1.0, True, True), row(3185.0, 0.37, None),
                row(3197.0, 0.94, False)]
        self.assertEqual(starts(chain.short_end_drop(rows, [(3164.62, True, "fast", None)])), [3149.0, 3185.0, 3197.0])

    def test_first_chain_shot_gives_the_end(self):
        """4517.8: the serve event is a far toss, but the first chain shot is near."""
        rows = [row(4502.0, 0.87, False), row(4517.8, -1.0, False, True), row(4546.0, 0.93, False)]
        self.assertEqual(starts(chain.short_end_drop(rows, [(4518.3, False, "toss", None)])), [4502.0, 4546.0])

    def test_serve_event_when_no_shot(self):
        rows = [row(100.0, 0.9, True), row(130.0, -1.0, None), row(160.0, 0.9, True)]
        self.assertEqual(starts(chain.short_end_drop(rows, [(130.5, False, "serve", None)])), [100.0, 160.0])
        self.assertEqual(starts(chain.short_end_drop(rows, [(130.5, True, "serve", None)])), [100.0, 130.0, 160.0])

    def test_kept_when_the_server_of_the_neighbors_differs(self):
        """A game change (iPhone 5377.1): the short row stays."""
        rows = [row(5358.0, 0.9, True), row(5377.1, -1.0, True, True), row(5398.0, 0.9, False)]
        self.assertEqual(len(chain.short_end_drop(rows, [(5377.6, True, "serve", None)])), 3)

    def test_kept_at_the_end_and_with_no_end(self):
        rows = [row(5534.0, 0.9, False), row(5545.1, -1.0, True, True)]          # after the last point
        self.assertEqual(len(chain.short_end_drop(rows, [(5545.6, True, "serve", None)])), 2)
        rows = [row(100.0, 0.9, True), row(130.0, -1.0, None), row(160.0, 0.9, True)]
        self.assertEqual(len(chain.short_end_drop(rows, [])), 3)                 # no shot and no serve event

    def test_kept_from_the_server_end(self):
        rows = [row(100.0, 0.9, False), row(130.0, -1.0, False, False), row(160.0, 0.9, False)]
        self.assertEqual(len(chain.short_end_drop(rows, [(130.5, False, "serve", None)])), 3)

    def test_rally_rows_do_not_change(self):
        rows = [row(100.0, 0.9, False), row(130.0, 0.6, True, True), row(160.0, 0.9, False)]
        self.assertEqual(len(chain.short_end_drop(rows, [(130.5, True, "serve", None)])), 3)


if __name__ == "__main__":
    unittest.main()
