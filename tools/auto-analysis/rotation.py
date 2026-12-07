"""The rotation tag of a video in the CUDA decodes of the chain (A74, S2, 2026-12-08).

A phone video can have a display matrix (a rotation tag). An iPhone filmed upside down in landscape gives -180.
A software decode applies the tag (ffmpeg "autorotate", also mpv in the app and the export), so the picture is
upright. A decode with "-hwaccel_output_format cuda" does not apply it (ffmpeg 8.1): the chain then sees the
court upside down, the court and the ball positions are turned 180 degrees, and the overlay in the app does not
agree with the video.

The fix: for a 180 degree tag, "hflip,vflip" right after "hwdownload,format=nv12" in each CUDA decode of the video.
The picture is then the picture of the software decode (the crop of ball_wasb and decode10 comes after the flips,
so it uses the upright court). A 90 or 270 degree tag also swaps width and height: no fix, detect.py gives a
warning.

The decode modules (prep.py, ball_wasb.py, decode10.py) are not changed: detect.py puts a Shim on their
"subprocess" attribute only when the video has a 180 degree tag (as FfmpegLog, E201). Thus the code of these
modules, and the stage keys of each video with no tag, stay the same. For a tagged video, detect.py adds
key_parts() and this file to the media key and to the ball tag.
Standard library only.
"""
import json
import os
import subprocess

FLIP = {180: "hflip,vflip"}            # the filter after the download for each tag that has a fix
DOWNLOAD = "hwdownload,format=nv12"    # the CUDA decodes of the chain download NV12 frames


def degrees(value):
    """The rotation of a display matrix (ffprobe gives -180, 90, -90, ...) as 0, 90, 180 or 270."""
    try:
        return int(round(float(value))) % 360
    except (TypeError, ValueError):
        return 0


def of(video, ffprobe="ffprobe"):
    """The rotation tag of the first video stream: 0, 90, 180 or 270 (0 with no tag)."""
    r = subprocess.run([ffprobe, "-v", "error", "-select_streams", "v:0", "-show_entries",
                        "stream_side_data=rotation", "-of", "json", video], capture_output=True, text=True)
    st = (json.loads(r.stdout or "{}").get("streams") or [{}])[0]
    return next((degrees(d["rotation"]) for d in st.get("side_data_list", []) if "rotation" in d), 0)


def key_parts(rot):
    """The extra parts of a stage key: none with no fix (the key of before), else ("rot180",)."""
    return (f"rot{rot}",) if rot in FLIP else ()


def is_cuda_decode(cmd, video):
    """True when cmd is an ffmpeg command that decodes video on the GPU with CUDA frames as the output."""
    if not isinstance(cmd, (list, tuple)) or "-i" not in cmd:
        return False
    i = cmd.index("-i")
    same = lambda p: os.path.normcase(os.path.abspath(str(p)))
    return (i + 1 < len(cmd) and same(cmd[i + 1]) == same(video) and "-hwaccel_output_format" in cmd
            and cmd[cmd.index("-hwaccel_output_format") + 1] == "cuda")


def fix(cmd, video, rot):
    """The command with the flips of the tag rot after the CUDA download. Other commands (another file, a software
    decode, no fix for rot) stay the same. A CUDA decode of the video with no "-vf ...hwdownload,format=nv12" gives
    a ValueError: a new decode path must not give turned pictures with no error."""
    if rot not in FLIP or not is_cuda_decode(cmd, video):
        return cmd
    cmd = list(cmd)
    if "-vf" not in cmd or DOWNLOAD not in cmd[cmd.index("-vf") + 1]:
        raise ValueError(f"rotation.fix: a CUDA decode of {video} with no {DOWNLOAD}: {cmd}")
    j = cmd.index("-vf") + 1
    cmd[j] = cmd[j].replace(DOWNLOAD, DOWNLOAD + "," + FLIP[rot], 1)
    return cmd


class Shim:
    """A "subprocess" for a decode module: the same functions, but the command of Popen, run, call, check_call and
    check_output goes through fix(). base: the subprocess of the module before (the module, or another shim)."""

    def __init__(self, base, video, rot):
        self.base, self.video, self.rot = base, video, rot

    def __getattr__(self, k):
        return getattr(self.base, k)

    def _args(self, a, kw):
        if a:
            return (fix(a[0], self.video, self.rot),) + tuple(a[1:]), kw
        if "args" in kw:
            kw = dict(kw, args=fix(kw["args"], self.video, self.rot))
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


def install(modules, video, rot):
    """Puts a Shim on the subprocess attribute of each module when rot has a fix. Returns a function that puts the
    attributes of before back."""
    if rot not in FLIP:
        return lambda: None
    before = [(m, m.subprocess) for m in modules]
    for m, sp in before:
        m.subprocess = Shim(sp, video, rot)

    def undo():
        for m, sp in before:
            m.subprocess = sp
    return undo
