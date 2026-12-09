"""A152 fix: detect.counted_fits gives a part after each chunk fit of ball_full, in the pool and with no pool, and it
does not change the results (CPU, a fake fit function)."""
import concurrent.futures, unittest

import numpy as np

import ball_full
import detect


def fake_fit(mid, rows, w0, w1, t_ref):
    return {"mid": mid, "rows": int(len(rows)), "w0": w0, "w1": w1, "t": t_ref}


JOBS = [(np.zeros((i + 1, 4)), float(i), float(i + 1), float(i)) for i in range(6)]


class CountedFitsTest(unittest.TestCase):
    def check(self, workers):
        plain = ball_full.fit_chunks("m", JOBS, workers=workers, fn="test_flights_progress:fake_fit")
        parts = []
        before = (ball_full.fit_chunks, ball_full.fit_one, concurrent.futures.ProcessPoolExecutor)
        with detect.counted_fits(parts.append):
            got = ball_full.fit_chunks("m", JOBS, workers=workers, fn="test_flights_progress:fake_fit")
        self.assertEqual(before, (ball_full.fit_chunks, ball_full.fit_one, concurrent.futures.ProcessPoolExecutor))
        self.assertEqual(plain, got)
        self.assertEqual([(i + 1) / 6 for i in range(6)], parts)
        self.assertTrue(all(st == "ok" for st, _ in got), got)

    def test_with_no_pool(self):
        self.check(1)

    def test_in_a_pool(self):
        self.check(2)


if __name__ == "__main__":
    unittest.main()
