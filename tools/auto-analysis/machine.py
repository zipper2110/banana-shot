"""A134 (a) (S5): the probe of the machine at the start of a run (journal E340).

probe(work) gives the facts that the guard and the sizing of the stages use: the system, the cores, the RAM, the free
commit memory (free_memory.commit_free_mb), the free disk of the work folder, and the device of the run with its GPU
memory. Each value is None when it is unknown; the probe never raises. detect.py prints one "machine: {json}" line in
run.log and writes the dict to result.json "machine".

This module is in no stage key (code_closure.NO_OUTPUT): the facts do not change the output of a stage.
"""
import json, os, platform, shutil, subprocess, sys

import free_memory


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
