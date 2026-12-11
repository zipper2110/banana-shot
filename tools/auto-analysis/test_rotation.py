"""Tests of the rotation tag in the CUDA decodes (A74, rotation.py).
Usage: python -m unittest test_rotation"""
import os, tempfile, types, unittest
import detect
import rotation

V = os.path.abspath("clip.mov")


class Fake:
    """A subprocess that records the commands and starts nothing."""
    PIPE = -1

    def __init__(self):
        self.cmds = []

    def Popen(self, cmd, **kw):
        self.cmds.append(cmd)
        return types.SimpleNamespace(stdout=types.SimpleNamespace(read=lambda n: b""), wait=lambda timeout=None: 0)

    def run(self, cmd, **kw):
        self.cmds.append(cmd)
        return types.SimpleNamespace(returncode=0, stdout="")


class Degrees(unittest.TestCase):
    def test_the_display_matrix_values_give_0_to_270(self):
        self.assertEqual(rotation.degrees("-180"), 180)
        self.assertEqual(rotation.degrees(180.0), 180)
        self.assertEqual(rotation.degrees(-90), 270)
        self.assertEqual(rotation.degrees(90), 90)
        self.assertEqual(rotation.degrees(None), 0)

    def test_only_180_has_a_fix_and_key_parts(self):
        self.assertEqual(rotation.key_parts(0), ())
        self.assertEqual(rotation.key_parts(90), ())
        self.assertEqual(rotation.key_parts(180), ("rot180",))


class Fix(unittest.TestCase):
    CUDA = ["ffmpeg", "-v", "error", "-hwaccel", "cuda", "-hwaccel_output_format", "cuda", "-ss", "10", "-i", V,
            "-vf", "scale_cuda=640:360,hwdownload,format=nv12,crop=64:32:2:4,format=rgb24", "-f", "rawvideo", "-"]

    def test_the_flips_come_right_after_the_download_and_before_the_crop(self):
        out = rotation.fix(self.CUDA, V, 180)
        self.assertEqual(out[out.index("-vf") + 1],
                         "scale_cuda=640:360,hwdownload,format=nv12,hflip,vflip,crop=64:32:2:4,format=rgb24")
        self.assertEqual(self.CUDA[12], "scale_cuda=640:360,hwdownload,format=nv12,crop=64:32:2:4,format=rgb24")

    def test_other_commands_stay_the_same(self):
        self.assertIs(rotation.fix(self.CUDA, V, 0), self.CUDA)          # no tag
        self.assertIs(rotation.fix(self.CUDA, V, 90), self.CUDA)         # no fix: detect.py warns
        other = [c if c != V else os.path.abspath("other.mov") for c in self.CUDA]
        self.assertIs(rotation.fix(other, V, 180), other)                # another file
        soft = ["ffmpeg", "-hwaccel", "cuda", "-i", V, "-vf", "scale=1920:-2", "out.jpg"]
        self.assertIs(rotation.fix(soft, V, 180), soft)                  # ffmpeg turns these frames itself
        self.assertIs(rotation.fix("ffmpeg -i x", V, 180), "ffmpeg -i x")

    def test_the_path_compare_ignores_the_case_and_the_form(self):
        cmd = [c if c != V else V.upper() if os.name == "nt" else V for c in self.CUDA]
        self.assertIn("hflip,vflip", rotation.fix(cmd, V, 180)[12])

    def test_a_cuda_decode_with_no_download_stops(self):
        cmd = self.CUDA[:11] + ["-f", "null", "-"]
        with self.assertRaises(ValueError):
            rotation.fix(cmd, V, 180)


class ChainDecodes(unittest.TestCase):
    """The commands of the chain modules (not a copy of them) get the flips through the shim."""

    def setUp(self):
        import platform_cfg
        self.pc = platform_cfg
        self.saved = platform_cfg._cache.get("decode")
        platform_cfg._cache["decode"] = "cuda"

    def tearDown(self):
        self.pc._cache["decode"] = self.saved

    def test_the_1_fps_pictures_of_prep(self):
        import prep
        fake, w = Fake(), tempfile.mkdtemp(prefix="rot_")
        os.makedirs(os.path.join(w, "kf"))
        for f, text in (("audio.flac", ""), ("kf_times.csv", "0.5\n1.5\n"), ("kf.fps1", "ok")):
            open(os.path.join(w, f), "w").write(text)
        before = prep.subprocess
        prep.subprocess = fake
        undo = rotation.install([prep], V, 180)
        try:
            prep.media({"id": "t"}, w, V, {})
        finally:
            undo()
        self.assertIs(prep.subprocess, fake)
        prep.subprocess = before
        vf = fake.cmds[0][fake.cmds[0].index("-vf") + 1]
        self.assertEqual(vf, "fps=1:round=down,scale_cuda=1920:-2,hwdownload,format=nv12,hflip,vflip")

    def test_the_ball_decodes_of_ball_wasb_and_decode10(self):
        import ball_wasb, decode10, lab
        fake = Fake()
        saved = (ball_wasb.subprocess, decode10.subprocess, ball_wasb.crop_box)
        lab.MATCHES["trot"] = {"id": "trot", "video": V}
        try:
            ball_wasb.subprocess = decode10.subprocess = fake
            ball_wasb.crop_box = lambda *a: (2, 4, 64, 32, 128, 72)
            undo = rotation.install([ball_wasb, decode10], V, 180)
            list(ball_wasb.frames("trot", 10.0, 1.0, 0.35))
            list(decode10.frames("trot", 10.0, 1.0, 0.35))
            undo()
            self.assertIs(ball_wasb.subprocess, fake)
        finally:
            ball_wasb.subprocess, decode10.subprocess, ball_wasb.crop_box = saved
            lab.MATCHES.pop("trot", None)
        for cmd in fake.cmds:
            vf = cmd[cmd.index("-vf") + 1]
            self.assertIn("hwdownload,format=nv12,hflip,vflip,crop=64:32:2:4", vf)

    def test_ffmpeg_log_keeps_the_rotation_shim(self):
        fake, mod = Fake(), types.SimpleNamespace()
        mod.subprocess = fake
        rotation.install([mod], V, 180)
        shim = mod.subprocess
        log = detect.FfmpegLog([mod])
        mod.subprocess.Popen(Fix.CUDA, stdout=-1)
        log.close()
        self.assertIn("hflip,vflip", fake.cmds[0][12])
        self.assertIs(mod.subprocess, shim)

    def test_no_fix_no_shim(self):
        mod = types.SimpleNamespace(subprocess=Fake())
        before = mod.subprocess
        rotation.install([mod], V, 0)()
        rotation.install([mod], V, 270)
        self.assertIs(mod.subprocess, before)


class Keys(unittest.TestCase):
    def setUp(self):
        self.w = tempfile.mkdtemp(prefix="rk_")
        open(os.path.join(self.w, "court.json"), "w").write('{"H": [[1, 0, 0], [0, 1, 0], [0, 0, 1]]}')
        self.saved = dict(detect.VIDEO)

    def tearDown(self):
        detect.VIDEO.clear()
        detect.VIDEO.update(self.saved)

    def test_a_video_with_no_tag_keeps_the_keys_of_before(self):
        import code_closure, platform_cfg
        detect.VIDEO.update(bits=8, rotation=0)
        before_media = detect.code_key("media", *detect.up("media"))
        self.assertEqual(detect.stage_key("media"), before_media)
        # E345: the key reads the frozen copy of a KEY_PIN module (code_closure.key_path), so the key stays the key of
        # before when cuda_scale.py changes.
        before_ball = "_ball_e38_dim_" + detect.content_key(
            "ball_e38.pth", "dim", 100, platform_cfg.decode(), files=[code_closure.key_path(os.path.join(detect.HERE, f)) for f in detect.BALL_CODE] + [
                os.path.join(platform_cfg.weights_dir(), "ball_e38.pth"), os.path.join(self.w, "court.json")])
        self.assertEqual(detect.ball_tag("ball_e38.pth", "dim", 100, self.w), before_ball)
        # 90 and 270 have no fix: the keys of before, and a warning in the run.
        detect.VIDEO.update(rotation=90)
        self.assertEqual(detect.stage_key("media"), before_media)
        self.assertEqual(detect.ball_tag("ball_e38.pth", "dim", 100, self.w), before_ball)

    def test_a_180_tag_gives_new_media_and_ball_keys(self):
        detect.VIDEO.update(bits=10, rotation=0)
        media0, ball0 = detect.stage_key("media"), detect.ball_tag("ball_e38.pth", "dim", 100, self.w)
        detect.VIDEO.update(rotation=180)
        self.assertNotEqual(detect.stage_key("media"), media0)
        self.assertNotEqual(detect.ball_tag("ball_e38.pth", "dim", 100, self.w), ball0)
        self.assertEqual(detect.ball_tag("ball_e38.pth", "dim", 100, self.w, rot=0), ball0)


if __name__ == "__main__":
    unittest.main()
