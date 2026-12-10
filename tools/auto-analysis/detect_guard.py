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

The level of a computer (A134, --level-file, the app gives a file in its app data): after a run with a result, the file
keeps the level of the try that ended (at most KEEP_MAX: level 3 drops steps, so a run never starts there) and, for
level 2, the stage that runs on the CPU. The next run starts on that level ("@guard level ..."), and a crash moves it up
as before. The way back to level 0: after GOOD_RUNS runs that ended on the kept level with no new try, the next run
tries one level lower; when that run ends there, the file keeps the lower level. A new RAM size, core count or system,
or a new LEVEL_FILE_VERSION, starts at level 0 again; --start-level 0 (or no file) starts at level 0 at once.

A disk stop (the code "disk <free GB> <need GB> <stage>" from detect.py, or a "no space left" error of the system, which
the guard changes to "disk - - <stage>") ends the run with no new try: a new try cannot make disk space.

The guard uses only the standard library and the small lab modules machine and free_memory (no numpy): it starts fast,
it has no stdin reader (A129 R3), and it is in no stage key.
"""
import argparse, json, os, platform, queue, subprocess, sys, threading, time

import machine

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
KEEP_MAX = 2             # the highest level that the level file keeps
GOOD_RUNS = 3            # runs that end on the kept level with no new try; then a run tries one level lower
LEVEL_FILE_VERSION = 1   # a new value starts each computer at level 0 again
DISK_SIGNS = ("[Errno 28]", "[WinError 112]", "No space left on device")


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


def machine_sig():
    """The facts that tie a kept level to this computer."""
    return {"system": f"{platform.system()} {platform.release()}", "machine": platform.machine(),
            "cores": os.cpu_count(), "ramMb": machine.ram_total_mb()}


def read_level(path, sig):
    """The data of the level file, or {} (no file, a bad file, another version, or another computer)."""
    try:
        with open(path, encoding="utf-8") as f:
            d = json.load(f)
    except Exception:
        return {}
    if not isinstance(d, dict) or d.get("version") != LEVEL_FILE_VERSION or d.get("machine") != sig:
        return {}
    if type(d.get("level")) is not int or not 0 <= d["level"] <= KEEP_MAX:
        return {}
    return d


def start_of(kept):
    """(start level, stage for the CPU, "@guard level" line or None) of a run from the kept data (see the module
    text)."""
    level, good = kept.get("level", 0), kept.get("good", 0)
    if level == 0:
        return 0, None, None
    if good >= GOOD_RUNS:
        start = level - 1
        text = (f"@guard level {start}: {good} runs ended on the kept level {level} of this computer, so this run "
                f"tries one level lower")
    else:
        start = level
        text = f"@guard level {start}: the level of this computer from the runs before"
    return start, (kept.get("stage") if start >= 2 else None), text


def kept_after(kept, start, end, stage2, sig):
    """The data of the level file after a run that started on level `start` and ended with a result on level `end`.
    stage2: the stage that ran on the CPU at level 2."""
    level = min(end, KEEP_MAX)
    same = level > 0 and level == kept.get("level", 0) and end == start
    return {"version": LEVEL_FILE_VERSION, "machine": sig, "level": level, "stage": stage2 if level >= 2 else None,
            "good": kept.get("good", 0) + 1 if same else 0, "updated": time.strftime("%Y-%m-%d %H:%M:%S")}


def save_level(path, data):
    """Writes the level file (a temp file, then a rename). A file that cannot be written is no error."""
    try:
        os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
        tmp = path + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(data, f, indent=1)
        os.replace(tmp, path)
    except Exception:
        pass


def disk_error(text):
    """True for the error of a full disk: the code of a disk stop, or an error of the system."""
    return (text or "").split(" ")[0] == machine.DISK_CODE or any(s in (text or "") for s in DISK_SIGNS)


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
    ap.add_argument("--level-file", default=None, help="the level of this computer (see the module text)")
    ap.add_argument("--start-level", type=int, default=-1, help="the start level; -1: from the level file")
    ap.add_argument("--no-parent-watch", action="store_true")
    a, rest = ap.parse_known_args(argv)
    if rest[:1] == ["--"]:
        rest = rest[1:]
    if not a.no_parent_watch:
        watch_parent(os.getppid())
    work = rest[rest.index("--work") + 1] if "--work" in rest else None
    tries = []
    sig = machine_sig() if a.level_file else None
    kept = read_level(a.level_file, sig) if a.level_file else {}
    if a.start_level >= 0:
        level, failed = min(a.start_level, a.max_level), None
        text = f"@guard level {level}: the start level of the command" if level else None
    else:
        level, failed, text = start_of(kept)
    start, stage2 = level, failed
    if text:
        out(text)

    def record():
        if work and os.path.isdir(work):
            with open(os.path.join(work, RECOVER_FILE), "w", encoding="utf-8") as f:
                json.dump(dict({"tries": tries}, **({"startLevel": start} if start else {})), f, indent=1)
    record()
    while True:
        env = level_env(os.environ, level, failed)
        t0 = time.monotonic()
        rc, result, error, stage, freeze = one_try([sys.executable, "-u", a.child] + rest, env,
                                                   os.path.dirname(os.path.abspath(a.child)), a, out)
        if result and rc == 0 and not freeze:
            if a.level_file:
                save_level(a.level_file, kept_after(kept, start, level, stage2, sig))
            return 0
        cause = freeze or error or f"exit code {rc}" + ("" if result else " with no result")
        tries.append({"level": level, "stage": stage, "cause": cause[:300], "seconds": round(time.monotonic() - t0, 1)})
        record()
        if disk_error(error):                               # no new try: it cannot make disk space
            if error.split(" ")[0] != machine.DISK_CODE:
                out(f"@guard disk full in the step {stage or '-'}: {error}".replace("\n", " "))
                error = machine.disk_code(stage)
            out("@error " + error.replace("\n", " "))
            return 1
        if level >= a.max_level:
            out("@error " + (error or cause).replace("\n", " "))
            return 1
        level, failed = level + 1, stage or failed
        if level == 2:
            stage2 = failed
        out(f"@guard restart {level} {stage or '-'} {cause}".replace("\n", " "))
        tries[-1]["waitS"] = wait_memory(a.wait_mb, a.wait_s, out)
        record()


if __name__ == "__main__":
    sys.exit(main())
