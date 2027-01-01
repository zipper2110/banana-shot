"""A140: tests of pose_dense.py (the pose10 stage) and of its plan row and key in detect.py. No GPU, no video.
Usage: python -m unittest test_pose10"""
import argparse, contextlib, io, json, os, tempfile, unittest
import numpy as np
import code_closure
import detect
import detect_plan
import pose_dense
import test_detect_plan


def person(k, x0, y0, h=100.0, score=0.9):
    """A pose.npy row: keyframe k, a box with its foot point at (x0, y0 + h), 17 keypoints at the box center."""
    kp = np.tile([x0 + 20.0, y0 + h / 2, 0.9], 17)
    return np.concatenate([[k, x0, y0, x0 + 40.0, y0 + h, score], kp])


class Parts(unittest.TestCase):
    def test_windows_are_padded_and_merged(self):
        seg = [(10.0, 20.0, 0.9), (21.5, 30.0, 0.8), (50.0, 55.0, -1)]
        self.assertEqual(pose_dense.windows(seg, 54), [(9.0, 31.0), (49.0, 54.0)])

    def test_frame_plan_uses_the_frame_times(self):
        pts = np.arange(600) / 60.0
        plan = pose_dense.frame_plan(pts, [(1.0, 2.0)])
        self.assertEqual(len(plan), 1)
        i0, step, idx = plan[0]
        self.assertEqual((i0, step), (60, 6))
        self.assertEqual(idx[:3], [60, 66, 72])
        self.assertTrue(pts[idx[-1]] <= 2.0)
        # a variable frame rate (E364, m1030): the first frame at or after the window start, from pts, not n / fps
        vfr = np.concatenate([np.arange(300) / 60.0, 5.5 + np.arange(300) / 60.0])
        i0, step, idx = pose_dense.frame_plan(vfr, [(6.0, 7.0)])[0]
        self.assertAlmostEqual(vfr[i0], 6.0, places=3)
        self.assertEqual(i0, 330)

    def test_30_fps_video_poses_each_3rd_frame(self):
        self.assertEqual(pose_dense.frame_plan(np.arange(300) / 30.0, [(0.0, 5.0)])[0][1], 3)

    def test_box_at_is_linear_between_keyframes(self):
        kt = np.array([0.0, 1.0, 2.0, 3.0, 10.0])
        B = {0: {0: np.array([0.0, 0, 10, 10])}, 1: {0: np.array([10.0, 0, 20, 10]), 1: np.array([5.0, 5, 6, 6])}}
        np.testing.assert_allclose(pose_dense.box_at(B, kt, 0.5, 0), [5, 0, 15, 10])
        np.testing.assert_allclose(pose_dense.box_at(B, kt, 2.5, 0), [10, 0, 20, 10])    # the nearest one within 2 s
        self.assertIsNone(pose_dense.box_at(B, kt, 3.5, 0))                                # 2.5 s after the last box
        np.testing.assert_allclose(pose_dense.box_at(B, kt, 0.5, 1), [5, 5, 6, 6])

    def test_grow_clips_to_the_frame(self):
        np.testing.assert_allclose(pose_dense.grow([100, 100, 200, 300]), [85, 70, 215, 330])
        self.assertEqual(pose_dense.grow([1900, 1000, 1950, 1100])[2:], [1920.0, 1080.0])
        self.assertIsNone(pose_dense.grow([1919, 0, 1925, 50]))

    def test_players_takes_the_person_nearest_to_the_net_in_each_half(self):
        H = np.diag([0.01, 0.01, 1.0])            # px * 0.01 = m; y < 0 = near
        H[1, 2] = -10.0                           # y px 1000 -> 0 m (the net)
        rows = [person(0, 100, 300), person(0, 200, 700), person(0, 300, 1050), person(0, 400, 1400),
                person(0, 900, 0)]                # 900 px x = 9 m: off the court
        B = pose_dense.players(np.array(rows), H)
        np.testing.assert_allclose(B[0][0][:2], [200, 700])    # near: foot at 800 px = -2 m (not -6 m)
        np.testing.assert_allclose(B[0][1][:2], [300, 1050])   # far: foot at 1150 px = 1.5 m (not 5 m)

    def test_court_time_takes_the_court_of_each_keyframe(self):
        """POSE_COURT_TIME: off = one court.json (no court function); on = the court_track window of the keyframe time."""
        H = np.diag([0.01, 0.01, 1.0]); H[1, 2] = -10.0          # net at y px 1000
        H2 = H.copy(); H2[1, 2] = -12.0                          # the court moved: the net at y px 1200
        w = tempfile.mkdtemp(prefix="p10c_")
        json.dump([{"t0": 0, "t1": 10, "ok": True, "H": H.tolist()}, {"t0": 10, "t1": 20, "ok": True, "H": H2.tolist()}],
                  open(os.path.join(w, "court_track.json"), "w"))
        kt = np.array([5.0, 15.0])
        rows = np.array([person(0, 300, 1050), person(1, 300, 1050)])   # foot at 1150 px at both keyframes
        old = pose_dense.POSE_COURT_TIME
        try:
            pose_dense.POSE_COURT_TIME = False
            self.assertIsNone(pose_dense.court_of(w, kt))
            pose_dense.POSE_COURT_TIME = True
            B = pose_dense.players(rows, H, pose_dense.court_of(w, kt))
        finally:
            pose_dense.POSE_COURT_TIME = old
        self.assertIn(1, B[0])                                   # keyframe 0 (5 s): 1.5 m, the far half
        self.assertIn(0, B[1])                                   # keyframe 1 (15 s): -0.5 m, the near half

    def test_decode_selects_the_frames_before_the_download(self):
        cmd = " ".join(pose_dense.decode_cmd("v.mp4", 1.0, 2.0, 6))
        self.assertIn("select='not(mod(n\\,6))',scale_cuda=1920:1080:format=nv12,hwdownload", cmd)
        self.assertIn("-hwaccel cuda", cmd)


class Run(unittest.TestCase):
    def test_run_writes_rows_with_the_frame_times(self):
        w = tempfile.mkdtemp(prefix="p10_")
        pts = np.arange(1200) / 60.0 + 0.003                    # 20 s
        np.save(os.path.join(w, "pts.npy"), pts)
        np.savetxt(os.path.join(w, "kf_times.csv"), np.arange(20) + 0.5)
        H = np.diag([0.01, 0.01, 1.0]); H[1, 2] = -10.0
        json.dump({"H": H.tolist()}, open(os.path.join(w, "court.json"), "w"))
        np.save(os.path.join(w, "pose.npy"), np.array([person(k, 200, 700) for k in range(20)] +
                                                      [person(k, 300, 1050) for k in range(20)], dtype=np.float32))
        calls = []

        def fake_frames(video, start, dur, step):
            calls.append((start, dur, step))
            n = int(round(dur * 60 / step)) + 1
            for _ in range(n):
                yield np.zeros((1080, 1920, 3), np.uint8)

        def fake_pose(img, bboxes):
            return np.tile(np.array([[[50.0, 60.0]]]), (len(bboxes), 17, 1)), np.full((len(bboxes), 17), 0.8)
        old = pose_dense.frames
        pose_dense.frames = fake_frames
        ticks = []
        try:
            n = pose_dense.run(w, "v.mp4", [(5.0, 7.0, 0.9)], pose_model=fake_pose, tick=lambda d, t: ticks.append((d, t)))
        finally:
            pose_dense.frames = old
        R = np.load(os.path.join(w, "pose10.npy"))
        self.assertEqual(R.shape, (n, 57))
        self.assertEqual(len(calls), 1)
        self.assertAlmostEqual(calls[0][0], pts[240] - pose_dense.SEEK_BACK, places=5)   # window 4 to 8 s, frame 240
        self.assertEqual(calls[0][2], 6)
        np.testing.assert_allclose(sorted(set(np.round(R[:, 0], 4)))[:2], np.round(pts[[240, 246]], 4), atol=1e-4)
        self.assertEqual(sorted(set(R[:, 1])), [0.0, 1.0])
        self.assertEqual(ticks[-1][0], ticks[-1][1])


class Stage(unittest.TestCase):
    def test_pose10_key_covers_its_closure(self):
        keyed = {f[:-3] for f in detect.POSE10_CODE}
        self.assertEqual(set(code_closure.modules(*keyed)) - keyed, {"lab"})

    def test_the_key_has_the_rally_windows(self):
        cfg = detect.run_settings()
        k1 = detect.pose10_key(cfg, [(1.0, 5.0, 0.9)])
        self.assertEqual(k1.split("_")[0], detect.pose10_base(cfg))
        self.assertNotEqual(k1, detect.pose10_key(cfg, [(1.0, 6.0, 0.9)]))
        self.assertNotEqual(detect.pose10_base(cfg), detect.pose10_base(dict(cfg, threshold=0.4)))

    def test_pose10_is_off_by_default(self):
        self.assertNotIn("pose10", detect.RUN_DEFAULTS)


class PlanRow(test_detect_plan.Plan):
    def setUp(self):
        super().setUp()
        self.saved_av = pose_dense.available
        pose_dense.available = lambda: True

    def tearDown(self):
        pose_dense.available = self.saved_av
        super().tearDown()

    def test_no_row_when_off(self):
        self.assertNotIn("pose10", self.plan())

    def test_row_when_on(self):
        self.settings = {"pose10": True}
        p = self.plan()
        self.assertEqual(p["pose10"][:2], ("missing", "nofile"))
        self.valid_folder()
        open(self.w("pose10.npy"), "w").write("x")
        keys = json.load(open(self.w("stage_keys.json")))
        cfg = detect.run_settings()
        cfg.update(self.settings)
        detect.STAGE_KEYS.clear(); detect.STAGE_KEYS.update(keys)
        keys["pose10"] = detect.pose10_base(cfg) + "_abcdef12"
        json.dump(keys, open(self.w("stage_keys.json"), "w"))
        self.assertEqual(self.plan()["pose10"][:2], ("valid", "cache"))
        keys["pose10"] = "00000000_abcdef12"
        json.dump(keys, open(self.w("stage_keys.json"), "w"))
        self.assertEqual(self.plan()["pose10"][:2], ("rerun", "key"))

    def test_no_gpu(self):
        from unittest import mock
        import pose_device
        pose_dense.available = lambda: False
        self.settings = {"pose10": True}
        with mock.patch.object(pose_device, "dense_ok", return_value=False):      # A165: no path for pose10
            self.assertEqual(self.plan()["pose10"][:2], ("none", "noGpu"))

    def test_no_nvidia_gpu_runs_the_software_path(self):
        from unittest import mock
        import pose_device
        pose_dense.available = lambda: False
        self.settings = {"pose10": True}
        with mock.patch.object(pose_device, "dense_ok", return_value=True):       # A165: software decode
            self.assertEqual(self.plan()["pose10"][:2], ("missing", "nofile"))


def pose_row(t, side, arm):
    """A pose10.npy row: shoulders at y 0, hips at y 100 (torso 100 px), one wrist `arm` torso lengths from the hip."""
    k = np.zeros((17, 3)); k[:, 2] = 0.9
    k[5], k[6], k[11], k[12] = [0, 0, .9], [20, 0, .9], [0, 100, .9], [20, 100, .9]
    k[9], k[10] = [10 + arm * 100, 100, .9], [10, 100, .9]
    return np.concatenate([[t, side, 0, 0, 10, 10], k.ravel()])


class Hitter(unittest.TestCase):
    def test_the_player_with_the_larger_arm_out_hits(self):
        import shot_chain as sc
        rows = np.array([pose_row(1.0, 0, 0.5), pose_row(1.1, 0, 1.8), pose_row(1.1, 1, 0.6), pose_row(1.5, 1, 3.0)])
        near, margin = sc.pose_hitter(rows, 1.05)
        self.assertTrue(near)
        self.assertAlmostEqual(margin, 1.2, places=2)                     # 1.8 - 0.6; the far 3.0 is 0.45 s later
        self.assertIsNone(sc.pose_hitter(rows[:2], 1.05))                 # no far pose
        self.assertIsNone(sc.pose_hitter(np.zeros((0, 57)), 1.0))

    def test_the_switch_flips_the_winner_of_a_chain_case_only(self):
        import shot_chain as sc
        rows = np.array([pose_row(1.0, 0, 0.4), pose_row(1.0, 1, 2.0)])   # the far player hits
        saved = (sc._evidence, sc.POSE10)
        try:
            for case, on, want, flip in (("out", False, False, None), ("out", True, True, True),
                                         ("old_in", True, False, None)):
                sc._evidence = lambda *a, case=case, **k: {"nearWins": False, "case": case, "last": 0,
                                                            "shots": [{"t": 1.0, "near": True, "fl": [], "weak": False}]}
                sc.POSE10 = on
                r = sc.evidence({"end": 2.0, "flights": [], "pose10": rows}, [], 0.5)
                self.assertEqual((r["nearWins"], r.get("poseFlip")), (want, flip), (case, on))
                self.assertEqual("poseHitter" in r, not case.startswith("old_"))
        finally:
            sc._evidence, sc.POSE10 = saved

    def test_the_lab_reads_pose10_from_its_folder(self):
        import chain
        d = tempfile.mkdtemp(prefix="p10d_")
        np.save(os.path.join(d, "m9.npy"), np.ones((2, 57)))
        old = os.environ.get("CHAIN_POSE10_DIR")
        os.environ["CHAIN_POSE10_DIR"] = d
        try:
            self.assertEqual(chain.load_pose10("m9", "nowhere").shape, (2, 57))
            self.assertIsNone(chain.load_pose10("m8", "nowhere"))
        finally:
            if old is None:
                del os.environ["CHAIN_POSE10_DIR"]
            else:
                os.environ["CHAIN_POSE10_DIR"] = old


if __name__ == "__main__":
    unittest.main()
