"""Tests of the 1 fps CUDA pictures of a video with more than 8 bits (M2-I11, prep10.py).
Usage: python -m unittest test_prep10"""
import os, tempfile, types, unittest
import prep10
import rotation

V = os.path.abspath("clip10.mov")
OLD = "fps=1:round=down,scale_cuda=1920:-2,hwdownload,format=nv12"
NEW = "fps=1:round=down,scale_cuda=1920:-2:format=nv12,hwdownload,format=nv12"


class Fake:
    """A subprocess that records the commands and starts nothing."""
    PIPE = -1

    def __init__(self):
        self.cmds = []

    def run(self, cmd, **kw):
        self.cmds.append(cmd)
        return types.SimpleNamespace(returncode=0, stdout="")


def kf_cmd(video=V, vf=OLD):
    return ["ffmpeg", "-v", "error", "-y", "-hwaccel", "cuda", "-hwaccel_output_format", "cuda", "-i", video,
            "-vf", vf, "-frames:v", "2", "-q:v", "3", "kf/%05d.jpg"]


class Fix(unittest.TestCase):
    def test_the_scale_converts_to_nv12(self):
        cmd = kf_cmd()
        out = prep10.fix(cmd, V)
        self.assertEqual(out[out.index("-vf") + 1], NEW)
        self.assertEqual(cmd[cmd.index("-vf") + 1], OLD)               # the command of the caller stays the same

    def test_other_commands_stay_the_same(self):
        other = kf_cmd(os.path.abspath("other.mov"))
        self.assertIs(prep10.fix(other, V), other)                       # another file
        soft = ["ffmpeg", "-skip_frame", "nokey", "-hwaccel", "cuda", "-i", V, "-vf", "scale=1920:-2", "out.jpg"]
        self.assertIs(prep10.fix(soft, V), soft)                         # frames in system memory: no scale_cuda
        ball = kf_cmd(vf="scale_cuda=640:360:format=nv12,hwdownload,format=nv12,crop=64:32:2:4,format=rgb24")
        self.assertIs(prep10.fix(ball, V), ball)                         # decode10 has the conversion already
        self.assertIs(prep10.fix("ffmpeg -i x", V), "ffmpeg -i x")

    def test_only_more_than_8_bits_has_key_parts(self):
        self.assertEqual(prep10.key_parts(8), ())
        self.assertEqual(prep10.key_parts(10), ("prep10",))


class Prep(unittest.TestCase):
    """The command of prep.media (not a copy of it) through the shims."""

    def setUp(self):
        import platform_cfg
        self.pc, self.saved = platform_cfg, platform_cfg._cache.get("decode")
        platform_cfg._cache["decode"] = "cuda"

    def tearDown(self):
        self.pc._cache["decode"] = self.saved

    def vf(self, bits, rot):
        import prep
        fake, w = Fake(), tempfile.mkdtemp(prefix="p10_")
        os.makedirs(os.path.join(w, "kf"))
        for f, text in (("audio.flac", ""), ("kf_times.csv", "0.5\n1.5\n"), ("kf.fps1", "ok")):
            open(os.path.join(w, f), "w").write(text)
        before = prep.subprocess
        prep.subprocess = fake
        undo10 = prep10.install([prep], V, bits)
        undo_rot = rotation.install([prep], V, rot)
        try:
            prep.media({"id": "t"}, w, V, {})
        finally:
            undo_rot()
            undo10()
            prep.subprocess = before
        return fake.cmds[0][fake.cmds[0].index("-vf") + 1]

    def test_8_bit_keeps_the_command_of_before(self):
        self.assertEqual(self.vf(8, 0), OLD)

    def test_10_bit_converts_to_nv12(self):
        self.assertEqual(self.vf(10, 0), NEW)

    def test_10_bit_and_180_degrees_get_both_fixes(self):
        self.assertEqual(self.vf(10, 180), NEW + ",hflip,vflip")

    def test_8_bit_and_180_degrees_get_only_the_flips(self):
        self.assertEqual(self.vf(8, 180), OLD + ",hflip,vflip")

    def keyframe_cmd(self, bits):
        """The command of prep.media on the keyframe path (IMG_0004: a keyframe each 0.93 s)."""
        import prep
        fake, w = Fake(), tempfile.mkdtemp(prefix="p10k_")
        os.makedirs(os.path.join(w, "kf"))
        open(os.path.join(w, "audio.flac"), "w").write("")
        before = prep.subprocess
        prep.subprocess = fake
        undo10 = prep10.install([prep], V, bits)
        undo_rot = rotation.install([prep], V, 180)
        try:
            prep.media({"id": "t"}, w, V, {})
        finally:
            undo_rot()
            undo10()
            prep.subprocess = before
        self.assertFalse(os.path.exists(os.path.join(w, "kf.fps1")))
        return [c[:-1] for c in fake.cmds if "-skip_frame" in c]     # no output path (a temp folder)

    def test_the_keyframe_path_of_a_10_bit_video_keeps_its_command(self):
        cmds = self.keyframe_cmd(10)
        self.assertEqual(len(cmds), 1)
        self.assertEqual(cmds, self.keyframe_cmd(8))
        self.assertEqual(cmds[0][cmds[0].index("-vf") + 1], "scale=1920:-2")


class Keys(unittest.TestCase):
    """The media key: a new key only for more than 8 bits on the 1 fps path (manager option C)."""

    def setUp(self):
        import detect
        self.d, self.saved, self.w = detect, dict(detect.VIDEO), tempfile.mkdtemp(prefix="p10key_")

    def tearDown(self):
        self.d.VIDEO.clear()
        self.d.VIDEO.update(self.saved)

    def key(self, bits, rot, fps1):
        if fps1:
            open(os.path.join(self.w, "kf.fps1"), "w").write("ok")
        elif os.path.exists(os.path.join(self.w, "kf.fps1")):
            os.remove(os.path.join(self.w, "kf.fps1"))
        self.d.VIDEO.update(bits=bits, rotation=rot)
        saved, self.d.KEYS_FILE = self.d.KEYS_FILE, os.path.join(self.w, "stage_keys.json")
        try:
            return self.d.stage_key("media")
        finally:
            self.d.KEYS_FILE = saved

    def before(self, rot):
        """The media key before M2-I11 (A74: with the rotation parts of a 180 degree tag)."""
        parts, files = self.d.rotation_key(rot)
        return self.d.code_key("media", *self.d.up("media"), *parts, files=files)

    def test_8_bit_keeps_the_key_of_before_on_each_path(self):
        for rot in (0, 180):
            self.assertEqual(self.key(8, rot, fps1=False), self.before(rot))
            self.assertEqual(self.key(8, rot, fps1=True), self.before(rot))

    def test_10_bit_on_the_keyframe_path_keeps_the_key_of_before(self):
        self.assertEqual(self.key(10, 180, fps1=False), self.before(180))      # IMG_0004
        self.assertEqual(self.key(10, 0, fps1=False), self.before(0))

    def test_10_bit_on_the_1_fps_path_gets_a_new_key(self):
        for rot in (0, 180):
            self.assertNotEqual(self.key(10, rot, fps1=True), self.before(rot))
        self.assertNotEqual(self.key(10, 0, fps1=True), self.key(10, 180, fps1=True))


if __name__ == "__main__":
    unittest.main()
