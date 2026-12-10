"""A134 (a) (S5): the probe of the machine at the start of a run (journal E340).

probe(work) gives the facts that the guard and the sizing of the stages use: the system, the cores, the RAM, the free
commit memory (free_memory.commit_free_mb), the free disk of the work folder, and the device of the run with its GPU
memory. Each value is None when it is unknown; the probe never raises. detect.py prints one "machine: {json}" line in
run.log and writes the dict to result.json "machine".

A134 (e): disk_check gives the text (for run.log) and the code (for the app) of a stop when the free disk of the work
folder is too little for a stage, or for the rest of the run at its start. The code is "disk <free GB> <need GB>
<stage>" ("-" for a value that is not known, and for the run start); the app shows a catalog text in the language of
the user for it (DetectTexts.error). The need comes from the files of two full runs of 4K video (E343): the media stage
writes 23 to 28 MB for each minute (the keyframe pictures and audio.flac), the net mask stage up to 7 MB, each other
stage about 1 MB. The guard does not start a new try after this stop (a new try cannot make disk space).

This module is in no stage key (code_closure.NO_OUTPUT): the facts do not change the output of a stage.
"""
import json, os, platform, shutil, subprocess, sys

import free_memory

DISK_TEXT = "Not enough free disk space"           # the start of the run.log text of a disk stop
DISK_CODE = "disk"                                  # the first word of the "@error" code of a disk stop
DISK_MB_PER_MIN = {"media": 28, "netmask": 7}       # the files of a stage for each minute of 4K video (MB, E343)
DISK_OTHER_MB_PER_MIN = 1                           # each other stage, and all of them together for the full run
DISK_MARGIN = 1.25
DISK_RESERVE_MB = 1024                              # the free disk that stays for the system (page file, swap)


class DiskFull(RuntimeError):
    """A134 (e): the free disk is too little for the next stage. The message is the code (disk_code); the run stops
    with no new try."""


def disk_code(stage, free_mb=None, need_mb=None):
    """The "@error" code of a disk stop: "disk <free GB> <need GB> <stage>", "-" for a value that is not known."""
    gb = lambda mb: "-" if mb is None else f"{mb / 1024:.1f}"
    return f"{DISK_CODE} {gb(free_mb)} {gb(need_mb)} {stage or '-'}"


def ram_total_mb():
    """The size of the RAM in MB, or None."""
    try:
        if os.name == "nt":
            import ctypes

            class MS(ctypes.Structure):
                _fields_ = [("dwLength", ctypes.c_ulong), ("dwMemoryLoad", ctypes.c_ulong)] + [
                    (n, ctypes.c_ulonglong) for n in ("total", "avail", "totalPage", "availPage", "totalVirt", "availVirt",
                                                      "availExt")]
            m = MS()
            m.dwLength = ctypes.sizeof(MS)
            return m.total // 2 ** 20 if ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(m)) else None
        if sys.platform == "darwin":
            out = subprocess.run(["sysctl", "-n", "hw.memsize"], capture_output=True, text=True, timeout=5)
            return int(out.stdout.strip()) // 2 ** 20 if out.returncode == 0 else None
        if os.path.exists("/proc/meminfo"):
            for ln in open("/proc/meminfo"):
                if ln.startswith("MemTotal:"):
                    return int(ln.split()[1]) // 1024
    except Exception:
        pass
    return None


def disk_free_mb(path):
    """The free space in MB of the disk of path (or of its first parent folder that is there), or None."""
    try:
        p = os.path.abspath(path)
        while not os.path.exists(p) and os.path.dirname(p) != p:
            p = os.path.dirname(p)
        return shutil.disk_usage(p).free // 2 ** 20
    except Exception:
        return None


def disk_need_mb(stage, minutes):
    """The disk in MB that the stage writes for a video of `minutes` minutes, with DISK_MARGIN. stage None: the
    full run (all the stages)."""
    if stage is None:
        per = sum(DISK_MB_PER_MIN.values()) + DISK_OTHER_MB_PER_MIN
    else:
        per = DISK_MB_PER_MIN.get(stage, DISK_OTHER_MB_PER_MIN)
    return per * max(0.0, minutes) * DISK_MARGIN


def folder_mb(path):
    """The size in MB of the files in the folder and its subfolders."""
    total = 0
    for top, _, files in os.walk(path):
        for f in files:
            try:
                total += os.path.getsize(os.path.join(top, f))
            except OSError:
                pass
    return total / 2 ** 20


def disk_check(work, stage, minutes, free_mb=None):
    """None, or (run.log text, code) of a stop: the free disk of the work folder is less than the need of the stage
    plus DISK_RESERVE_MB. stage None (the run start): the need of the full run less the files that are in the work folder
    now (a run that continues needs less). An unknown free disk or length is no stop."""
    free = disk_free_mb(work) if free_mb is None else free_mb
    if free is None or minutes is None:
        return None
    need = disk_need_mb(stage, minutes)
    if stage is None:
        need = max(0.0, need - folder_mb(work))
    if free >= need + DISK_RESERVE_MB:
        return None
    what = "the detection" if stage is None else f"the next step ({stage})"
    text = (f"{DISK_TEXT}: {free / 1024:.1f} GB is free on the disk of {work}, and {what} needs about "
            f"{(need + DISK_RESERVE_MB) / 1024:.1f} GB. Make free space on that disk, then start the detection again. "
            f"The steps that ended are kept.")
    return text, disk_code(stage, free, need + DISK_RESERVE_MB)


def gpu(device):
    """The GPU facts of the torch device ("cuda", "mps" or "cpu"): name, total and free memory in MB. Only for a
    device that the run uses: the run imports torch in any case."""
    if device == "cpu":
        return None
    try:
        import torch
        if device == "cuda":
            free, total = torch.cuda.mem_get_info()
            return {"name": torch.cuda.get_device_name(0), "totalMb": total // 2 ** 20, "freeMb": free // 2 ** 20}
        if device == "mps":
            return {"name": "Apple MPS", "totalMb": torch.mps.recommended_max_memory() // 2 ** 20, "freeMb": None}
    except Exception as e:
        return {"name": None, "error": f"{type(e).__name__}: {e}"[:200]}
    return None


def probe(work, device=None, ort=None):
    """The facts of the machine for a run in the work folder (see the module text)."""
    return {"system": f"{platform.system()} {platform.release()}", "machine": platform.machine(),
            "cores": os.cpu_count(), "ramMb": ram_total_mb(), "commitFreeMb": free_memory.commit_free_mb(),
            "diskFreeMb": disk_free_mb(work), "device": device, "ort": ort, "gpu": gpu(device)}


def line(facts):
    """The run.log line of the facts."""
    return "machine: " + json.dumps(facts, separators=(",", ":"))
