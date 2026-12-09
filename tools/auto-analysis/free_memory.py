"""A133 (S2): the free commit memory of the machine, for the sizing of a process pool (ball_full.fit_chunks).
The same code as detect_side.commit_free_mb (A132, S5). It is a module of its own, so the code key of the flights
(code_closure.py: the modules that ball_full reaches) does not have detect_side.py: a change of the side processes
must not make the flights again. The number of workers does not change the output (byte checks of A130 and A133)."""
import os


def commit_free_mb():
    """The free commit memory in MB: what new allocations of all programs can still get (Windows: the commit limit,
    RAM + page file, minus the commit charge; Linux: MemAvailable + SwapFree). None: unknown (macOS): no check."""
    try:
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
