"""Tests of A190 (E415): the court fits put the model lines at the paint centre (court_paint, COURT_PAINT_CENTRE).
Usage: python -m unittest test_court_paint"""
import importlib, os, unittest
import code_closure
import court_paint as cp
import detect

OUTER = [((-5.485, -11.885), (5.485, -11.885)), ((-5.485, 11.885), (5.485, 11.885)),
         ((-5.485, -11.885), (-5.485, 11.885)), ((5.485, -11.885), (5.485, 11.885)),
         ((-4.115, -11.885), (-4.115, 11.885)), ((4.115, -11.885), (4.115, 11.885)),
         ((-4.115, -6.40), (4.115, -6.40)), ((-4.115, 6.40), (4.115, 6.40)), ((0, -6.40), (0, 6.40))]


def load(on):
    """court_paint, court_auto and court_track with the switch on or off."""
    import court_auto, court_track
    keep = os.environ.get("COURT_PAINT_CENTRE")
    os.environ["COURT_PAINT_CENTRE"] = "1" if on else "0"
    try:
        for m in (cp, court_auto, court_track):
            importlib.reload(m)
    finally:
        if keep is None:
            os.environ.pop("COURT_PAINT_CENTRE", None)
        else:
            os.environ["COURT_PAINT_CENTRE"] = keep
    return court_auto, court_track


def r(v):
    return round(v, 4)


class PaintCentre(unittest.TestCase):
    def tearDown(self):
        load(os.environ.get("COURT_PAINT_CENTRE") == "1")

    def test_off_by_default_and_off_keeps_the_outer_edges(self):
        self.assertFalse(load(False) and cp.ON)
        ca, ct = load(False)
        self.assertEqual(ca.SEGS, OUTER)
        self.assertEqual(ct.SEGS, OUTER)
        self.assertEqual(ca.ROWS, [11.885, 6.40, -6.40, -11.885])
        self.assertEqual(ca.COLS, [-5.485, -4.115, 0.0, 4.115, 5.485])

    def test_on_each_line_moves_inward_by_half_its_width(self):
        ca, ct = load(True)
        s = ca.SEGS
        self.assertEqual((r(s[0][0][1]), r(s[1][0][1])), (-11.835, 11.835))      # baselines: half of 10 cm
        self.assertEqual((s[0][0][0], s[0][1][0]), (-5.485, 5.485))              # the ends of a line stay
        self.assertEqual((r(s[3][0][0]), r(s[4][0][0])), (5.46, -4.09))          # side lines: half of 5 cm
        self.assertEqual((s[4][0][1], s[4][1][1]), (-11.885, 11.885))
        self.assertEqual(r(s[7][0][1]), 6.375)                                    # far service line, toward the net
        self.assertEqual(s[8], ((0, -6.40), (0, 6.40)))                          # the centre line stays
        self.assertEqual([r(v) for v in ca.ROWS], [11.835, 6.375, -6.375, -11.835])
        self.assertEqual([r(v) for v in ca.COLS], [-5.46, -4.09, 0.0, 4.09, 5.46])
        self.assertEqual(ct.SEGS, s)
        self.assertEqual(r(float(ca.SAMPLES[0, 1])), -11.835)                    # the near baseline samples
        self.assertEqual([[r(float(v)) for v in c] for c in ca.COURT4], [[-4.115, -6.4], [4.115, -6.4], [-4.115, 6.4], [4.115, 6.4]])

    def test_the_defaults_are_the_line_model(self):
        import court_lines
        self.assertEqual((cp.WIDTH, cp.BASE), (court_lines.DEFAULT_WIDTH, court_lines.DEFAULT_BASE))

    def test_the_court_key_has_the_switch_module_and_the_flights_key_has_no_detector(self):
        self.assertIn("court_paint", code_closure.reach(*detect.STAGE_ENTRIES["court"]))
        self.assertNotIn("court_auto", code_closure.reach(*detect.FLIGHTS_ENTRIES))


if __name__ == "__main__":
    unittest.main()
