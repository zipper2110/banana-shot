"""A134 (b) (S5): the guard of a detection run (journal E340, the manager's design answers of 2026-12-10).

The app and the lab start this script in place of detect.py, with the same arguments. The guard starts detect.py, passes
each line on, and watches it. A run always ends: with "@result", or with one "@error" after the last safety level.

  crash    detect.py ends with no "@result" (an exception with "@error", a native crash, a kill by the system)
  freeze   no line for SILENT_S seconds and less than 1 s of CPU of the process tree in STALL_S seconds, or no line for
           HARD_S seconds; the guard stops the process tree
After a crash or a freeze, the guard starts detect.py again on the next safety level. The caches keep the stages that
ended, so the new try continues the run. detect.py reads the level from BANANASHOT_LEVEL and the stage that did not end
from BANANASHOT_FAILED_STAGE:
  0  normal
  1  serial (no side processes), one flights worker, small GPU batches, LOW_THREADS threads for OpenBLAS, OpenMP and
     torch (each OpenBLAS thread holds its own buffer: the native crash at 2.2 GB free commit memory, E342)
  2  the stage that failed runs on the CPU
  3  the optional stages (pose, net band, player pictures, overlay) are skipped; the result has a warning, and a stage
     that is skipped is not recorded as done (the next run tries it again)
The guard holds back the "@error" line of a try that it starts again; it prints "@guard restart <level> <stage> <cause>"
in place of it. Before each new try it waits for WAIT_MB MB of free commit memory, at most WAIT_S seconds ("@guard wait
memory <free MB> <need MB>" each HEART_S seconds), and then starts the try anyway. Each HEART_S seconds it prints "@guard alive <seconds>", so the app knows that the guard lives
(DetectRunner shows Failed after some minutes with no line). recover.json in the work folder has each try (level,
stage, cause, seconds); detect.py copies it to result.json "recovery".

The guard uses only the standard library: it starts fast, it has no stdin reader (A129 R3), and it is in no stage key.
"""
import argparse, json, os, queue, subprocess, sys, threading, time

HEART_S = 30
SILENT_S = 300
STALL_S = 600
HARD_S = 3600
MAX_LEVEL = 3
RECOVER_FILE = "recover.json"
LOW_THREADS = 2          # A134 level 1: the threads of OpenBLAS, OpenMP (torch) and MKL
WAIT_MB = 3000           # A134 level 1: the free commit memory that a new try waits for (MB)
WAIT_S = 180             # A134 level 1: the longest wait for it (s); under the 5 min silence limit of DetectRunner
THREAD_VARS = ("OPENBLAS_NUM_THREADS", "OMP_NUM_THREADS", "MKL_NUM_THREADS", "NUMEXPR_NUM_THREADS")


def say(*a):
    print(*a, flush=True)


# ---- the CPU time of a process tree

def _windows_processes():
    """(pid, parent pid) of each process (Toolhelp snapshot)."""
    import ctypes
    from ctypes import wintypes

    class PE(ctypes.Structure):
        _fields_ = [("dwSize", wintypes.DWORD), ("cntUsage", wintypes.DWORD), ("th32ProcessID", wintypes.DWORD),
                    ("th32DefaultHeapID", ctypes.c_void_p), ("th32ModuleID", wintypes.DWORD),
                    ("cntThreads", wintypes.DWORD), ("th32ParentProcessID", wintypes.DWORD),
                    ("pcPriClassBase", ctypes.c_long), ("dwFlags", wintypes.DWORD), ("szExeFile", ctypes.c_wchar * 260)]
    k = ctypes.windll.kernel32
    k.CreateToolhelp32Snapshot.restype = wintypes.HANDLE
    snap = k.CreateToolhelp32Snapshot(2, 0)                 # TH32CS_SNAPPROCESS
    out = []
    try:
        e = PE()
        e.dwSize = ctypes.sizeof(PE)
        ok = k.Process32FirstW(snap, ctypes.byref(e))
        while ok:
            out.append((e.th32ProcessID, e.th32ParentProcessID))
            ok = k.Process32NextW(snap, ctypes.byref(e))
    finally:
        k.CloseHandle(snap)
    return out


def _windows_cpu(pid):
    import ctypes
    from ctypes import wintypes
    k = ctypes.windll.kernel32
    k.OpenProcess.restype = wintypes.HANDLE
    h = k.OpenProcess(0x1000, False, pid)                   # PROCESS_QUERY_LIMITED_INFORMATION
    if not h:
        return None
    try:
        t = [wintypes.FILETIME() for _ in range(4)]
        if not k.GetProcessTimes(wintypes.HANDLE(h), *[ctypes.byref(x) for x in t]):
            return None
        return sum((x.dwHighDateTime << 32 | x.dwLowDateTime) for x in t[2:]) / 1e7
    finally:
        k.CloseHandle(wintypes.HANDLE(h))


def _posix_cpu_table():
    """pid -> (parent pid, CPU seconds) from ps (Linux and macOS)."""
    out = subprocess.run(["ps", "-A", "-o", "pid=,ppid=,time="], capture_output=True, text=True, timeout=10).stdout
    table = {}
    for ln in out.splitlines():
        w = ln.split()
        if len(w) != 3:
            continue
        days, _, hms = w[2].rpartition("-")
        s = 0.0
        for part in hms.split(":"):
            s = s * 60 + float(part)
        table[int(w[0])] = (int(w[1]), s + (int(days) * 86400 if days else 0))
    return table


def tree_cpu(root):
    """pid -> CPU seconds of root and of each process under it (the processes that live now)."""
    try:
        if os.name == "nt":
            pairs = _windows_processes()
            cpu_of = _windows_cpu
        else:
            table = _posix_cpu_table()
            pairs = [(p, v[0]) for p, v in table.items()]
            cpu_of = lambda p: table.get(p, (0, None))[1]
        kids = {}
        for p, pp in pairs:
            if p != pp:
                kids.setdefault(pp, []).append(p)
        out, todo = {}, [root]
        while todo:
            p = todo.pop()
            if p in out:
                continue
            c = cpu_of(p)
            if c is not None:
                out[p] = c
            todo += kids.get(p, [])
        return out
    except Exception:
        return {}


def kill_tree(proc):
    """Stops proc and each process under it."""
    try:
        if os.name == "nt":
            subprocess.run(["taskkill", "/T", "/F", "/PID", str(proc.pid)], capture_output=True, timeout=30)
        else:
            for p in sorted(tree_cpu(proc.pid), reverse=True):
                try:
                    os.kill(p, 9)
                except OSError:
                    pass
    except Exception:
        pass
    try:
        proc.kill()
    except Exception:
        pass


class Watch:
    """The freeze rule of one try (see the module text); the CPU of a process counts only while it lives."""

    def __init__(self, silent_s, stall_s, hard_s, now):
        self.silent_s, self.stall_s, self.hard_s = silent_s, stall_s, hard_s
        self.last_line = now
        self.prev = {}
        self.gains = []                                     # (time, CPU seconds gained since the sample before)

    def line(self, now):
        self.last_line = now

    def sample(self, cpu, now):
        gain = sum(max(0.0, c - self.prev.get(p, 0.0)) for p, c in cpu.items())
        self.prev = dict(cpu)
        self.gains.append((now, gain))
        self.gains = [(t, g) for t, g in self.gains if t > now - self.stall_s]

    def frozen(self, now):
        """The cause text of a freeze, or None."""
        silent = now - self.last_line
        if silent >= self.hard_s:
            return f"freeze: no line for {silent:.0f} s"
        cpu = sum(g for t, g in self.gains[1:])            # the first sample counts the CPU before the window
        if silent >= self.silent_s and now - self.gains[0][0] >= self.stall_s * 0.9 and cpu < 1.0:
            return f"freeze: no line for {silent:.0f} s and {cpu:.1f} s of CPU in {self.stall_s:.0f} s"
        return None


def one_try(cmd, env, cwd, a, out):
    """Runs one try. Gives (rc, result line seen, error text, stage that did not end, freeze cause)."""
    proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL, env=env,
                            cwd=cwd, text=True, encoding="utf-8", errors="replace", bufsize=1)
    CURRENT[0] = proc
    lines = queue.Queue()

    def read():
        for ln in proc.stdout:
            lines.put(ln.rstrip("\r\n"))
        lines.put(None)
    threading.Thread(target=read, daemon=True, name="guard-read").start()
    t0 = time.monotonic()
    watch = Watch(a.silent_s, a.stall_s, a.hard_s, t0)
    watch.sample(tree_cpu(proc.pid), t0)
    result, error, stage, freeze = False, None, None, None
    next_heart = t0 + a.heart_s
    next_sample = t0 + a.sample_s
    while True:
        now = time.monotonic()
        try:
            ln = lines.get(timeout=max(0.05, min(next_heart, next_sample) - now))
        except queue.Empty:
            ln = ""
        now = time.monotonic()
        if ln is None:
            break
        if ln:
            watch.line(now)
            w = ln.split()
            if w[0] == "@error":
                error = ln[len("@error"):].strip()
                continue                                     # held back: the guard decides (see the module text)
            if w[0] == "@result":
                result = True
            if w[0] == "@stage" and len(w) >= 3:
                stage = w[1] if w[2] == "start" else (None if w[1] == stage else stage)
            out(ln)
        if now >= next_heart:
            out(f"@guard alive {now - t0:.0f}")
            next_heart = now + a.heart_s
        if now >= next_sample:
            watch.sample(tree_cpu(proc.pid), now)
            next_sample = now + a.sample_s
            freeze = watch.frozen(now)
            if freeze:
                kill_tree(proc)
                break
    try:
        rc = proc.wait(timeout=30)
    except subprocess.TimeoutExpired:
        kill_tree(proc)
        rc = proc.wait()
    proc.stdout.close()
    CURRENT[0] = None
    return rc, result, error, stage, freeze


CURRENT = [None]                                            # the detect.py process of the try that runs


def watch_parent(pid):
    """The guard stops the process tree of detect.py and itself when the app (pid) ends, also after a hard stop."""
    def run():
        try:
            if os.name == "nt":
                import ctypes
                k = ctypes.windll.kernel32
                h = k.OpenProcess(0x00100000, False, pid)       # SYNCHRONIZE
                if h:
                    k.WaitForSingleObject(h, 0xFFFFFFFF)        # INFINITE; ctypes releases the GIL
            else:
                while True:
                    os.kill(pid, 0)
                    time.sleep(2)
        except Exception:
            pass
        if CURRENT[0] is not None:
            kill_tree(CURRENT[0])
        os._exit(3)
    threading.Thread(target=run, daemon=True, name="guard-parent").start()


def level_env(base, level, failed, threads=LOW_THREADS):
    """The environment of a try: BANANASHOT_LEVEL, BANANASHOT_FAILED_STAGE, and from level 1 on `threads` threads for
    OpenBLAS, OpenMP (torch reads OMP_NUM_THREADS at its start) and MKL. Level 0 keeps the environment as it is."""
    env = dict(base, BANANASHOT_LEVEL=str(level), PYTHONUNBUFFERED="1")
    env.pop("BANANASHOT_FAILED_STAGE", None)
    if failed:
        env["BANANASHOT_FAILED_STAGE"] = failed
    if level >= 1:
        env.update({k: str(threads) for k in THREAD_VARS})
    return env


def wait_memory(need_mb, limit_s, out, free_mb=None, sleep=time.sleep, clock=time.monotonic, every=HEART_S, step=5.0):
    """A134 level 1: waits until the free commit memory is need_mb or more, at most limit_s seconds. Prints "@guard wait
    memory <free> <need>" at the start and each `every` seconds (the app sees a line). Gives the seconds of the wait.
    An unknown free memory (None) is no wait."""
    if free_mb is None:
        import free_memory
        free_mb = free_memory.commit_free_mb
    t0 = clock()
    last = None
    while True:
        free = free_mb()
        if free is None or free >= need_mb:
            return round(clock() - t0, 1)
        if clock() - t0 >= limit_s:
            out(f"@guard wait memory {free:.0f} {need_mb:.0f}: the time limit of {limit_s:.0f} s; the try starts")
            return round(clock() - t0, 1)
        if last is None or clock() - last >= every:
            out(f"@guard wait memory {free:.0f} {need_mb:.0f}")
            last = clock()
        sleep(step)


def main(argv=None, out=say):
    ap = argparse.ArgumentParser(description="The guard of detect.py (A134).", allow_abbrev=False)
    ap.add_argument("--child", default=os.path.join(os.path.dirname(os.path.abspath(__file__)), "detect.py"))
    ap.add_argument("--heart-s", type=float, default=HEART_S)
    ap.add_argument("--silent-s", type=float, default=SILENT_S)
    ap.add_argument("--stall-s", type=float, default=STALL_S)
    ap.add_argument("--hard-s", type=float, default=HARD_S)
    ap.add_argument("--sample-s", type=float, default=15.0)
    ap.add_argument("--max-level", type=int, default=MAX_LEVEL)
    ap.add_argument("--wait-mb", type=float, default=WAIT_MB)
    ap.add_argument("--wait-s", type=float, default=WAIT_S)
    ap.add_argument("--no-parent-watch", action="store_true")
    a, rest = ap.parse_known_args(argv)
    if rest[:1] == ["--"]:
        rest = rest[1:]
    if not a.no_parent_watch:
        watch_parent(os.getppid())
    work = rest[rest.index("--work") + 1] if "--work" in rest else None
    tries = []

    def record():
        if work and os.path.isdir(work):
            with open(os.path.join(work, RECOVER_FILE), "w", encoding="utf-8") as f:
                json.dump({"tries": tries}, f, indent=1)
    level, failed = 0, None
    record()
    while True:
        env = level_env(os.environ, level, failed)
        t0 = time.monotonic()
        rc, result, error, stage, freeze = one_try([sys.executable, "-u", a.child] + rest, env,
                                                   os.path.dirname(os.path.abspath(a.child)), a, out)
        if result and rc == 0 and not freeze:
            return 0
        cause = freeze or error or f"exit code {rc}" + ("" if result else " with no result")
        tries.append({"level": level, "stage": stage, "cause": cause[:300], "seconds": round(time.monotonic() - t0, 1)})
        record()
        if level >= a.max_level:
            out("@error " + (error or cause).replace("\n", " "))
            return 1
        level, failed = level + 1, stage or failed
        out(f"@guard restart {level} {stage or '-'} {cause}".replace("\n", " "))
        tries[-1]["waitS"] = wait_memory(a.wait_mb, a.wait_s, out)
        record()


if __name__ == "__main__":
    sys.exit(main())
