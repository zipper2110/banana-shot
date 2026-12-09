"""A133 (S2): the free commit memory of the machine, for the sizing of a process pool (ball_full.fit_chunks).
The same code as detect_side.commit_free_mb (A132, S5). It is a module of its own, so the code key of the flights
(code_closure.py: the modules that ball_full reaches) does not have detect_side.py: a change of the side processes
must not make the flights again. The number of workers does not change the output (byte checks of A130 and A133)."""
import os, subprocess, sys

# A148 follow-up: free_memory is not in the code key of a stage (code_closure.NO_OUTPUT): a change here runs no stage again.


def mac_available_mb(vm_stat):
    """The available memory of a Mac in MB from the text of vm_stat: the free and the inactive pages (as psutil counts
    the available memory on macOS; "Pages free" of vm_stat has no speculative pages). None: the text has no values."""
    import re
    size = re.search(r"page size of (\d+) bytes", vm_stat)
    free = re.search(r"^Pages free:\s+(\d+)", vm_stat, re.M)
    if not size or not free:
        return None
    inactive = re.search(r"^Pages inactive:\s+(\d+)", vm_stat, re.M)
    pages = int(free.group(1)) + (int(inactive.group(1)) if inactive else 0)
    return pages * int(size.group(1)) // 2 ** 20


def commit_free_mb():
    """The free commit memory in MB: what new allocations of all programs can still get (Windows: the commit limit,
    RAM + page file, minus the commit charge; Linux: MemAvailable + SwapFree; macOS (A148 follow-up): the available
    memory of vm_stat, the free and the inactive pages; macOS has no commit limit, and its swap grows when needed, so
    this is the memory that new allocations get with no swap). None: unknown (vm_stat fails): no check."""
    try:
        if sys.platform == "darwin":
            out = subprocess.run(["vm_stat"], capture_output=True, text=True, timeout=5)
            return mac_available_mb(out.stdout) if out.returncode == 0 else None
        if os.name == "nt":
            import ctypes

            class MS(ctypes.Structure):
                _fields_ = [("dwLength", ctypes.c_ulong), ("dwMemoryLoad", ctypes.c_ulong)] + [
                    (n, ctypes.c_ulonglong) for n in ("total", "avail", "totalPage", "availPage", "totalVirt", "availVirt",
                                                      "availExt")]
            m = MS()
            m.dwLength = ctypes.sizeof(MS)
            if ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(m)):
                return m.availPage // 2 ** 20
            return None
        if os.path.exists("/proc/meminfo"):
            v = {ln.split(":")[0]: int(ln.split()[1]) for ln in open("/proc/meminfo") if ln.split()[1:2]}
            return (v.get("MemAvailable", 0) + v.get("SwapFree", 0)) // 1024
    except Exception:
        pass
    return None
