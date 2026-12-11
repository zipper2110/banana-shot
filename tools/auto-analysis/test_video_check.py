"""Tests of the A168 video check (video_check.py): the score rule, the media thresholds, the hit rate, the camera
geometry of a court model and the view rule. No video and no model: synthetic inputs.
Usage: python -m unittest test_video_check"""
import unittest
import numpy as np
import video_check as vc


def court_H(cam, target=(0.0, 0.0, 0.0), f=1700.0, w=1920, h=1080, roll=0.0):
    """The court model H (image px -> court m) of a pinhole camera at cam (m) that looks at target."""
    c, t = np.array(cam, float), np.array(target, float)
    zc = (t - c) / np.linalg.norm(t - c)
    xc = np.cross(zc, [0, 0, 1.0])
    xc /= np.linalg.norm(xc)
    yc = np.cross(zc, xc)
    R = np.stack([xc, yc, zc])
    a = np.radians(roll)
    R = np.array([[np.cos(a), -np.sin(a), 0], [np.sin(a), np.cos(a), 0], [0, 0, 1]]) @ R
    K = np.array([[f, 0, w / 2], [0, f, h / 2], [0, 0, 1.0]])
    P = K @ np.c_[R, -R @ c]
    G = P[:, [0, 1, 3]]                                   # court (x, y, 1) on z = 0 -> image
    return np.linalg.inv(G / G[2, 2])


def media(**kw):
    d = {"duration": 3600.0, "fps": 60.0, "width": 3840, "height": 2160, "portrait": False, "transfer": "sdr", "channels": 2}
    d.update(kw)
    return {c["id"]: c for c in vc.media_checks(d)}


class Score(unittest.TestCase):
    def test_bad_gives_poor_warn_gives_so_so_unsure_does_not_count(self):
        ch = [vc._check("a", "ok", 1, "", levels=vc.LEVELS), vc._check("b", "unsure", 1, "", levels=vc.LEVELS)]
        self.assertEqual(vc.score_of(ch, "medium"), "good")
        ch.append(vc._check("c", "warn", 1, "", levels=vc.GEO))
        self.assertEqual(vc.score_of(ch, "medium"), "so-so")
        self.assertEqual(vc.score_of(ch, "basic-rough"), "good")          # c does not count for Basic
        ch.append(vc._check("d", "bad", 1, "", levels=vc.LEVELS, by_level={"basic-rough": "ok"}))
        self.assertEqual(vc.score_of(ch, "medium"), "poor")
        self.assertEqual(vc.score_of(ch, "basic-rough"), "good")          # the status of the level wins

    def test_level_key(self):
        self.assertEqual(vc.level_key("basic", None), "basic-rough")
        self.assertEqual(vc.level_key("basic", "precise"), "basic-precise")
        self.assertEqual(vc.level_key("medium", "rough"), "medium")


class Media(unittest.TestCase):
    def test_the_lab_and_the_iphone_are_ok(self):
        for m in (media(), media(fps=59.94, width=1920, height=1080, transfer="hlg")):
            self.assertEqual({c["status"] for c in m.values()}, {"ok"})

    def test_30_fps_is_a_warn_for_the_winners_and_unsure_for_basic_precise(self):
        c = media(fps=30.0)["fps"]
        self.assertEqual((c["status"], c["tipId"]), ("warn", "fps-low"))
        self.assertEqual(c["statusByLevel"]["basic-precise"], "unsure")
        self.assertNotIn("basic-rough", c["levels"])

    def test_values_with_no_lab_evidence_are_unsure(self):
        self.assertEqual(media(fps=20.0)["fps"]["status"], "unsure")
        self.assertEqual(media(width=1280, height=720)["resolution"]["status"], "unsure")
        self.assertEqual(media(transfer="pq")["hdr"]["status"], "unsure")
        self.assertEqual(media(channels=1)["audio"]["status"], "unsure")

    def test_no_sound_is_bad_for_each_level(self):
        c = media(channels=0)["audio"]
        self.assertEqual((c["status"], c["tipId"], c["levels"]), ("bad", "no-audio", list(vc.LEVELS)))

    def test_a_portrait_video_uses_the_short_side(self):
        self.assertEqual(media(width=1080, height=1920)["resolution"]["value"], 1080)


class Hits(unittest.TestCase):
    def test_the_rate_is_the_median_of_the_busier_half(self):
        hl = [np.zeros(n) for n in (0, 0, 2, 10, 20, 30, 1, 40)]
        self.assertAlmostEqual(vc.hit_rate(hl), np.median([40, 30, 20, 10]) * 2.0)

    def test_the_play_time_is_at_the_densest_hits(self):
        hl = [np.array([1.0, 9.0]), np.array([3.0, 3.5, 4.0, 4.5, 20.0])]
        self.assertAlmostEqual(vc.play_time([100.0, 500.0], hl), 502.5)

    def test_sample_starts_stay_inside_the_video(self):
        s = vc.sample_starts(3600.0)
        self.assertEqual(len(s), vc.AUDIO_N)
        self.assertGreaterEqual(min(s), 0.05 * 3600 - 1e-9)
        self.assertLessEqual(max(s) + vc.AUDIO_S, 0.95 * 3600 + 1e-9)
        self.assertEqual(vc.sample_starts(20.0), [0.0])


class Geometry(unittest.TestCase):
    def test_a_camera_behind_the_baseline(self):
        g = vc.geometry(court_H((0.3, -20.0, 3.3)))
        self.assertAlmostEqual(g["height"], 3.3, places=1)
        self.assertAlmostEqual(g["x"], 0.3, places=1)
        self.assertLess(g["angle"], 1.0)
        self.assertLess(abs(g["tilt"]), 0.5)
        self.assertGreater(g["farBaseline"], 300)

    def test_the_tilt_of_a_rolled_camera(self):
        self.assertAlmostEqual(abs(vc.geometry(court_H((0.0, -20.0, 3.3), roll=4.0))["tilt"]), 4.0, delta=0.3)

    def test_a_side_corner_camera_is_bad_for_each_level(self):
        g = vc.geometry(court_H((-9.0, -16.0, 3.0)))
        self.assertGreater(abs(g["x"]), vc.EVIDENCE["view"]["side_x"])
        view = {c["id"]: c for c in vc.court_checks(True, g)}["view"]
        self.assertEqual((view["status"], view["value"], view["tipId"]), ("bad", "side", "view-side"))
        self.assertNotIn("statusByLevel", view)
        self.assertGreater(view["angle"], 25)
        self.assertEqual({vc.score_of([view], k) for k in vc.LEVELS}, {"poor"})

    def test_no_court_is_bad_for_medium_and_advanced(self):
        # The beach video (m1017): the start search of court_track.run finds no court in 14 tries (E390), and
        # detect.py then gives only the rally boundaries (court_problem). Basic Rough does not need the court.
        c = vc.court_checks(False, None)
        self.assertEqual([(x["id"], x["status"], x["tipId"]) for x in c], [("court", "bad", "court-not-found")])
        self.assertEqual(c[0]["statusByLevel"], {"basic-precise": "unsure"})
        self.assertEqual({k: vc.score_of(c, k) for k in vc.LEVELS},
                         {"basic-rough": "good", "basic-precise": "good", "medium": "poor", "advanced": "poor"})

    def test_a_large_tilt_is_bad(self):
        g = vc.geometry(court_H((0.0, -20.0, 3.3), roll=9.0))
        self.assertEqual({c["id"]: c for c in vc.court_checks(True, g)}["tilt"]["status"], "bad")


class Thresholds(unittest.TestCase):
    def test_the_lab_range_is_ok_and_values_outside_it_are_unsure(self):
        self.assertEqual(vc.hits_check(26.0)["status"], "ok")
        self.assertEqual((vc.hits_check(10.0)["status"], vc.hits_check(10.0)["tipId"]), ("unsure", "hits-quiet"))
        self.assertEqual(vc.ball_check(11.7)["status"], "ok")                  # the iPhone
        self.assertEqual((vc.ball_check(1.7)["status"], vc.ball_check(1.7)["tipId"]), ("unsure", "ball-not-seen"))
        self.assertEqual(vc.ball_check(None)["status"], "unsure")
        self.assertEqual(vc.players_check(77.8)["status"], "ok")               # m1113: 7 of 9 pictures
        self.assertEqual(vc.players_check(66.7)["status"], "unsure")

    def test_court_size_camera_height_and_view(self):
        def checks(cam):
            return {c["id"]: c for c in vc.court_checks(True, vc.geometry(court_H(cam)))}
        lab = checks((0.0, -20.0, 3.3))
        self.assertEqual(lab["camera-height"]["status"], "ok")
        self.assertEqual(lab["view"]["status"], "ok")
        low = checks((0.0, -17.0, 2.0))                                       # m0913: 1.97 m
        self.assertEqual((low["camera-height"]["status"], low["camera-height"]["tipId"]), ("warn", "camera-low"))
        self.assertEqual(vc.score_of(list(low.values()), "medium"), "so-so")
        self.assertEqual(vc.score_of(list(low.values()), "basic-rough"), "good")   # the height counts for the chain only
        aside = checks((-3.0, -20.0, 3.3))                                      # behind, but 8.5 deg to the side
        self.assertEqual((aside["view"]["status"], aside["view"]["value"]), ("unsure", "behind"))
        g = vc.geometry(court_H((0.0, -20.0, 3.3)))
        for size, st, tip in ((540.0, "unsure", "court-small"), (600.0, "ok", None), (700.0, "unsure", "court-large")):
            c = {x["id"]: x for x in vc.court_checks(True, dict(g, farBaseline=size))}["court-size"]
            self.assertEqual((c["status"], c["tipId"]), (st, tip))


if __name__ == "__main__":
    unittest.main()
