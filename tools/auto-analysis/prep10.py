"""The 1 fps CUDA pictures of prep.py for a video with more than 8 bits (M2-I11, S5, 2026-12-08).

prep.media takes one picture each second with "fps=1:round=down,scale_cuda=1920:-2,hwdownload,format=nv12" when the
video has no keyframe each second (kf.fps1). A 10-bit video gives p010 frames on the GPU, and ffmpeg stops:
"Invalid output format nv12 for hwframe download". The fix: scale_cuda also converts to nv12 on the GPU
("scale_cuda=1920:-2:format=nv12"), as decode10.py does for the ball decode (E200).

prep.py is not changed: detect.py puts a Shim on the "subprocess" attribute of prep only when the video has more
than 8 bits (as the rotation shim of rotation.py, A74). Thus the code of prep.py, and the media key of each 8-bit
video, stay the same. For a video with more than 8 bits, detect.py adds key_parts() and this file to the media key.
The shim composes with the rotation shim: the download filter stays the same, so rotation.fix still finds it.
Standard library only.
"""
import os

SCALE = "scale_cuda=1920:-2,"                  # the scale of the 1 fps CUDA command of prep.media
SCALE10 = "scale_cuda=1920:-2:format=nv12,"    # the same scale with the conversion of p010 to nv12 on the GPU


def key_parts(bits):
    """The extra parts of the media key: none for 8 bits (the key of before), else ("prep10",)."""
    return ("prep10",) if bits > 8 else ()


def is_cuda_decode(cmd, video):
    """True when cmd is an ffmpeg command that decodes video on the GPU with CUDA frames as the output."""
    if not isinstance(cmd, (list, tuple)) or "-i" not in cmd:
        return False
    i = cmd.index("-i")
    same = lambda p: os.path.normcase(os.path.abspath(str(p)))
    return (i + 1 < len(cmd) and same(cmd[i + 1]) == same(video) and "-hwaccel_output_format" in cmd
            and cmd[cmd.index("-hwaccel_output_format") + 1] == "cuda")


def fix(cmd, video):
    """The command with the nv12 conversion in the 1 fps scale. Other commands (another file, a software decode,
    no SCALE in the filter) stay the same."""
    if not is_cuda_decode(cmd, video) or "-vf" not in cmd:
        return cmd
    j = cmd.index("-vf") + 1
    if SCALE not in cmd[j]:
        return cmd
    cmd = list(cmd)
    cmd[j] = cmd[j].replace(SCALE, SCALE10, 1)
    return cmd


class Shim:
    """A "subprocess" for prep: the same functions, but the command of Popen, run, call, check_call and
    check_output goes through fix(). base: the subprocess of the module before (the module, or another shim)."""

    def __init__(self, base, video):
        self.base, self.video = base, video

    def __getattr__(self, k):
        return getattr(self.base, k)

    def _args(self, a, kw):
        if a:
            return (fix(a[0], self.video),) + tuple(a[1:]), kw
        if "args" in kw:
            kw = dict(kw, args=fix(kw["args"], self.video))
        return a, kw

    def Popen(self, *a, **kw):
        a, kw = self._args(a, kw)
        return self.base.Popen(*a, **kw)

    def run(self, *a, **kw):
        a, kw = self._args(a, kw)
        return self.base.run(*a, **kw)

    def call(self, *a, **kw):
        a, kw = self._args(a, kw)
        return self.base.call(*a, **kw)

    def check_call(self, *a, **kw):
        a, kw = self._args(a, kw)
        return self.base.check_call(*a, **kw)

    def check_output(self, *a, **kw):
        a, kw = self._args(a, kw)
        return self.base.check_output(*a, **kw)


def install(modules, video, bits):
    """Puts a Shim on the subprocess attribute of each module when the video has more than 8 bits. Returns a
    function that puts the attributes of before back."""
    if bits <= 8:
        return lambda: None
    before = [(m, m.subprocess) for m in modules]
    for m, sp in before:
        m.subprocess = Shim(sp, video)

    def undo():
        for m, sp in before:
            m.subprocess = sp
    return undo
