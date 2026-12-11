"""A129 (S5): independent stages of detect.py at the same time (speed fixes 1 and 2 of A128, journal E307).

A128 measured that the stages run one after the other, most of them on one CPU thread, and that the GPU works only in
the ball stage (63 % of a full match). With side processes, detect.py runs two child processes of itself beside the
main process:
  court     court (court_track.py), then court2 (court_refine.py): CPU only, below normal priority
  features  audio, image, then pose (pose only after the court is known good, as in the serial order, and only after
            the ball stage: R3 of A129 measured that pose beside the ball stage gives no gain, because both use the
            GPU, and it needs about 1.9 GB of GPU memory more)
The main process runs media, then the ball stage as soon as court.json is known (court_pick), then the stages after
the ball stage. The setting "parallel": false gives the serial run of before (the setting is not in the defaults of
detect.py, so result.json "settings" stays the same).

The app lines ("@stage <name> start|done <s>|skip") keep the order of the serial run: the main process prints them
at the places of the serial order (Side.announce). A child prints "@side ..." lines for run.log; the app and
bench.py do not read them. The protocol of a child (its stdout, one line each):
  @side <stage> start
  @side <stage> done <seconds> <key or ->
  @side <stage> skip                    court2: its key has the bytes of court_track.json of this run
  @side <stage> notrun                  court2 or pose after a court problem (the serial run has no such stage)
  @side <stage> failed <text>           court2: the warning text; the run continues with the first court model
  @side court ready                     court.json is final and in its place
  @side error <stage> <ExcName> <text>  the child stops, and the run stops with this error
  @side alive <cpu seconds> <run|wait> <private MB> <pages>
                                        each HEARTBEAT_S seconds (a thread): the CPU time of the child process, its
                                        private memory and its disk activity (io_pages)
The main process gives the features child "pose" or "nopose" in a command file (side_<name>.go, next to the job
file). A child has no stdin: on Windows a thread that reads a pipe stdin makes "import torch" in the child hang (R3 of
A129, 2026-12-09). A child stops when the main process ends (a thread waits for the main process). The main process
stops the run with an error when a child sends no line for SILENT_S seconds, or uses less than 1 s of CPU and less than
STALL_PAGES pages of disk activity in STALL_S seconds while it runs a stage (a hang), so that a run never waits for ever.
The disk activity (E329 follow-up): a cold "import torch" on a busy PC waits for the disk (the torch DLLs, about 2 GB) with
little CPU; its page faults and reads still grow (a warm import: about 125,000 page faults and 22 MB of reads in 3 s), but
a hung child has almost none (an idle child with its heartbeat: about 6 page faults a second, no reads).

Memory (A132; E310: a full match failed when the ball, image and court processes together used all the commit memory
of a PC with 16 GB RAM and many other programs). A side process must never make a run fail that a serial run passes:
  admission  a side process starts only if the free commit memory (RAM + page file) minus the need of the ball stage and
             MARGIN_MB is at least its need (NEED_MB, measured peaks with a reserve); else its stages run in the main
             process at their serial places
  fallback   a side stage that fails with a memory error (is_memory_error), and each stage of that side process that did
             not end, runs in the main process at its serial place; the run does not stop
  low memory while side processes run, free commit memory under LOW_MB stops the side process with the most memory;
             its stages that did not end run in the main process (the same fallback)
The main process prints one "side:" line for each fallback (run.log), and result.json has "parallelFallback" (stage ->
reason), not a user warning. Each heartbeat has the private memory of the child; at the end the main process prints the
memory peaks of each process and the lowest free commit memory.
"""
import os, subprocess, sys, threading, time

HEARTBEAT_S = 15             # a child prints "@side alive" this often
SILENT_S = 180               # no line from a child for this long: the run stops with an error
STALL_S = 600                # a running child with less than 1 s of CPU in this time: the run stops with an error
STALL_PAGES = 1000           # ... and less than this disk activity (io_pages) in this time (a disk wait is no hang)
PARENT_ENV = "BANANASHOT_SIDE_PARENT"
STATE = ["run"]              # in a child: "wait" while it waits for the main process (the pose command)
# A132: the peak private memory (MB) of each process + 25 % (sample, 4K: ball 4.3 GB in the main process, the features
# process 4.1 GB in pose, the court process 3.2 GB with torch loaded; it no longer loads torch).
NEED_MB = {"ball": 5400, "features": 5100, "court": 4000}
MARGIN_MB = 1500             # commit memory that stays free for the system and the other programs
LOW_MB = 1000                # less free commit memory than this while a side process runs: stop one (fallback)
STOP_GAP_S = 30              # after a low-memory stop, the next stop waits this long (the memory must come free first)
MEMORY_TEXTS = ("insufficient memory", "out of memory", "outofmemory", "cudaerrorunknown", "cuda error: unknown error",
                "cudaerrormemoryallocation", "failed to allocate", "bad_alloc", "not enough memory", "cannot allocate",
                "unable to allocate", "paging file is too small")


def is_memory_error(exc_name, text):
    """True for an error that comes from too little memory (RAM, commit memory or GPU memory): MemoryError, the CUDA
    out-of-memory errors, OpenCV "Insufficient memory", numpy "Unable to allocate", and "CUDA error: unknown error" (E310:
    the CUDA form of a failed host allocation). A side stage with such an error runs again in the main process."""
    t = f"{exc_name} {text}".lower()
    return exc_name in ("MemoryError", "OutOfMemoryError", "_ArrayMemoryError") or any(m in t for m in MEMORY_TEXTS)


def admit_plan(free, wanted, need=None, margin=None, main_mb=0):
    """A132: which side processes may start. free: the free commit memory MB (None: no check: all start). wanted: [(name,
    stages)] in the order of priority (court first: fix 1). The need of the ball stage and the margin stay free first.
    main_mb: the private memory of the main process now; it is a part of the ball need already (it is committed), so only
    the rest stays free. Returns ({name: True|False}, {name: the reason of a refusal})."""
    need = NEED_MB if need is None else need
    reserve = max(0, need["ball"] - (main_mb or 0)) + (MARGIN_MB if margin is None else margin)
    ok, why = {}, {}
    for name, stages in wanted:
        if not stages:
            ok[name] = False
            continue
        if free is None or free - reserve >= need[name]:
            ok[name] = True
            reserve += need[name]
        else:
            ok[name] = False
            why[name] = (f"not started: {free} MB free commit memory; the need is {need[name]} MB, and {reserve} MB stay "
                         f"for the ball stage, the margin and the side processes before it")
    return ok, why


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


def private_mb():
    """The private (commit) memory of this process in MB, or None."""
    try:
        if os.name == "nt":
            import ctypes
            from ctypes import wintypes

            class PMC(ctypes.Structure):
                _fields_ = [("cb", wintypes.DWORD), ("PageFaultCount", wintypes.DWORD)] + [
                    (n, ctypes.c_size_t) for n in ("PeakWorkingSetSize", "WorkingSetSize", "QuotaPeakPagedPoolUsage",
                                                   "QuotaPagedPoolUsage", "QuotaPeakNonPagedPoolUsage",
                                                   "QuotaNonPagedPoolUsage", "PagefileUsage", "PeakPagefileUsage",
                                                   "PrivateUsage")]
            c = PMC()
            c.cb = ctypes.sizeof(PMC)
            k = ctypes.windll.kernel32
            k.GetCurrentProcess.restype = wintypes.HANDLE
            fn = getattr(ctypes.windll, "psapi").GetProcessMemoryInfo
            fn.argtypes = [wintypes.HANDLE, ctypes.c_void_p, wintypes.DWORD]
            if fn(k.GetCurrentProcess(), ctypes.byref(c), c.cb):
                return c.PrivateUsage // 2 ** 20
            return None
        import resource
        r = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss
        return r // (2 ** 20 if sys.platform == "darwin" else 1024)
    except Exception:
        return None


def io_pages():
    """The disk activity of this process: its page faults plus its read bytes in 4 KB pages (the reads of the disk, or
    of a DLL that the system maps in), or None. It grows while a child waits for the disk; a hung child has almost none."""
    try:
        if os.name == "nt":
            import ctypes
            from ctypes import wintypes

            class IOC(ctypes.Structure):
                _fields_ = [(n, ctypes.c_ulonglong) for n in ("ReadOps", "WriteOps", "OtherOps", "ReadBytes",
                                                              "WriteBytes", "OtherBytes")]

            class PMC(ctypes.Structure):
                _fields_ = [("cb", wintypes.DWORD), ("PageFaultCount", wintypes.DWORD)] + [
                    (f"x{i}", ctypes.c_size_t) for i in range(9)]
            k = ctypes.windll.kernel32
            k.GetCurrentProcess.restype = wintypes.HANDLE
            k.GetProcessIoCounters.argtypes = [wintypes.HANDLE, ctypes.c_void_p]
            fn = ctypes.windll.psapi.GetProcessMemoryInfo
            fn.argtypes = [wintypes.HANDLE, ctypes.c_void_p, wintypes.DWORD]
            h, c, m = k.GetCurrentProcess(), IOC(), PMC()
            m.cb = ctypes.sizeof(PMC)
            if not (k.GetProcessIoCounters(h, ctypes.byref(c)) and fn(h, ctypes.byref(m), m.cb)):
                return None
            return int(m.PageFaultCount + c.ReadBytes // 4096)
        import resource
        r = resource.getrusage(resource.RUSAGE_SELF)
        return int(r.ru_minflt + r.ru_majflt + r.ru_inblock)
    except Exception:
        return None


class BallCancel(Exception):
    """The court stage ended with a problem (detect.court_problem) after the ball stage started: the ball stage stops.
    The run then continues as a serial run with that problem (only the rally boundaries)."""


def side_error(exc_name, text):
    """An exception with the name and the text of the exception of the child, so that the "@error" line of the main
    process is the line of a serial run."""
    return type(exc_name if exc_name.isidentifier() else "RuntimeError", (RuntimeError,), {})(text)


class LineOut:
    """A text stream that writes whole lines only: one write and one flush for each line, under one lock for all
    instances. With side processes, the main thread, the reader threads and the tracebacks write to the same pipe; a
    line of one of them must not go into the middle of a line of another (the app reads the "@" lines)."""
    LOCK = threading.RLock()

    def __init__(self, raw):
        self.raw = raw
        self.local = threading.local()

    def write(self, s):
        buf = getattr(self.local, "buf", "") + s
        if "\n" in buf:
            head, _, buf = buf.rpartition("\n")
            with LineOut.LOCK:
                try:
                    self.raw.write(head + "\n")
                except UnicodeEncodeError:
                    enc = getattr(self.raw, "encoding", None) or "ascii"
                    self.raw.write((head + "\n").encode(enc, "replace").decode(enc))
                self.raw.flush()
        self.local.buf = buf
        return len(s)

    def flush(self):
        with LineOut.LOCK:
            self.raw.flush()

    def __getattr__(self, name):
        return getattr(self.raw, name)


def court_pick(known, nwin, step, center, trust, best3):
    """The window of court.json (detect.court_body: the ok window with t0 nearest to center, the first one of equal
    distance) as soon as it is final, or None. known: {window index: {"t0", "ok", "cost", "H"}} of the windows that
    court_track.run has fitted. A window is final when it has its fit and best3 cannot change its H (best3 changes
    only ok windows with a cost of TRUST or more). Before the window of the pick, each window of a smaller distance
    must be known and not ok."""
    for w in sorted(range(nwin), key=lambda w: (abs(w * step - center), w)):
        e = known.get(w)
        if e is None:
            return None
        if not e["ok"]:
            continue
        return e if (e["cost"] < trust or not best3) else None
    return None


def watch_parent(pid):
    """In a child: a thread waits for the end of the main process pid, then the child stops at once (also after a hard
    stop of the main process only)."""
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
        os._exit(3)
    threading.Thread(target=run, daemon=True, name="side-parent").start()


def heartbeat(say):
    """In a child: a thread prints "@side alive <cpu seconds> <run|wait> <private MB> <pages>" each HEARTBEAT_S
    seconds (pages: io_pages, -1 when not known)."""
    def run():
        while True:
            pages = io_pages()
            say("@side alive", round(time.process_time(), 1), STATE[0], private_mb() or 0, -1 if pages is None else pages)
            time.sleep(HEARTBEAT_S)
    threading.Thread(target=run, daemon=True, name="side-heartbeat").start()


def child_setup(say):
    """In a child, first: whole lines on stdout (the heartbeat thread also writes), the parent watch, the heartbeat."""
    if not isinstance(sys.stdout, LineOut):
        sys.stdout, sys.stderr = LineOut(sys.stdout), LineOut(sys.stderr)
    pid = os.environ.get(PARENT_ENV, "")
    if pid.isdigit():
        watch_parent(int(pid))
    heartbeat(say)


def ctl_file(job_file):
    """The command file of a child: next to its job file (side_features.json -> side_features.go)."""
    return os.path.splitext(job_file)[0] + ".go"


def wait_command(job_file, poll=0.5):
    """In a child: waits for the command file of the main process and returns its text ("pose" or "nopose")."""
    f = ctl_file(job_file)
    STATE[0] = "wait"
    try:
        while not os.path.exists(f):
            time.sleep(poll)
        with open(f, encoding="utf-8") as fh:
            return fh.read().strip()
    finally:
        STATE[0] = "run"


FINAL = ("done", "skip", "notrun", "failed", "fallback")   # fallback: the main process runs the stage (A132)


class Side:
    """The side processes of one run (main process). say: detect.say. record(stage, seconds, key): a child reported a
    stage as done (detect: the pending key and time, written at once). on_court(): called on a reader thread when the
    court stage is done; returns the court problem text or None. wrap: sys.stdout and sys.stderr become LineOut streams."""

    def __init__(self, say, record, on_court, wrap=True, silent_s=None, stall_s=None, tick=5.0, low_mb=None,
                 free_mb=commit_free_mb, stall_pages=None):
        self.say, self.record, self.on_court = say, record, on_court
        self.silent_s = SILENT_S if silent_s is None else silent_s
        self.stall_s = STALL_S if stall_s is None else stall_s
        self.stall_pages = STALL_PAGES if stall_pages is None else stall_pages
        self.tick = tick
        self.low_mb = LOW_MB if low_mb is None else low_mb
        self.free_mb = free_mb       # the free commit memory (tests: a fake)
        self.fb = {}                 # child -> the reason of its fallback (its stages that did not end: "fallback")
        self.peak = {}               # process (main or child) -> the peak private memory MB
        self.min_free = None         # the lowest free commit memory MB while side processes ran
        self.last_stop = 0.0
        self.ctl, self.life = {}, {}  # child -> command file; child -> {"line": t, "cpu": s, "pages": n, "cpu_t": t, "state"}
        self.dog = None
        self.pose_ok = None          # True: the court is good (pose may run); False: no pose
        self.ball_over = False       # the ball stage of the main process ended (Side.ball_done)
        self.pose_sent = False
        self.cv = threading.Condition()
        self.st = {}                 # stage -> {"status", "s", "key", "text", "announced", "child"}
        self.ready = False           # court.json of this run is final
        self.checked = False         # the court stage is done and on_court has decided the court problem
        self.error = None            # (exception name, text)
        self.cancel = None           # the court problem text: the ball stage stops
        self.children = {}
        if wrap and not isinstance(sys.stdout, LineOut):      # wrap=False: tests (no change of sys.stdout)
            sys.stdout, sys.stderr = LineOut(sys.stdout), LineOut(sys.stderr)
        import atexit
        atexit.register(self.close)

    # ---- children
    def plan(self, name, stages):
        """Records the stages of the child name before it starts (announce can then print their start lines first)."""
        with self.cv:
            for s in stages:
                self.st.setdefault(s, {"status": "wait", "announced": False})["child"] = name

    def start(self, name, cmd, job_file, pose_go=None):
        """Starts the child name (cmd: python detect.py ... --side <job_file>). pose_go: True or False sends "pose" or
        "nopose"; None: the court stage decides (on_court). "pose" goes only after the ball stage (ball_done). The
        child has no stdin (see the module text)."""
        ctl = ctl_file(job_file)
        if os.path.exists(ctl):
            os.remove(ctl)                           # a command file of a run before
        env = dict(os.environ, PYTHONUNBUFFERED="1", PYTHONIOENCODING="utf-8", **{PARENT_ENV: str(os.getpid())})
        flags = getattr(subprocess, "BELOW_NORMAL_PRIORITY_CLASS", 0)   # Windows: the ball stage gets the CPU first
        p = subprocess.Popen(cmd, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, env=env,
                             text=True, encoding="utf-8", errors="replace", bufsize=1, creationflags=flags)
        now = time.time()
        with self.cv:
            self.children[name], self.ctl[name] = p, ctl
            self.life[name] = {"line": now, "cpu": 0.0, "pages": None, "cpu_t": now, "state": "run"}
        threading.Thread(target=self._read, args=(name, p), daemon=True, name="side-" + name).start()
        if self.dog is None:
            self.dog = threading.Thread(target=self._watch, daemon=True, name="side-watch")
            self.dog.start()
        if pose_go is not None:
            self._pose(pose_go)

    def send(self, name, text):
        """Gives the child name a command: its command file (written whole: a temp file, then a rename)."""
        f = self.ctl.get(name)
        if f is None:
            return
        tmp = f + ".tmp"
        with open(tmp, "w", encoding="utf-8") as fh:
            fh.write(text)
        os.replace(tmp, f)

    def _watch(self):
        """The watchdog of the main process: a child that sends no line for silent_s seconds, or that runs a stage with
        less than 1 s of CPU and less than stall_pages of disk activity in stall_s seconds, stops the run with an error
        (a hang must not stop the run for ever; a wait for the disk is no hang)."""
        while True:
            time.sleep(self.tick)
            now, bad = time.time(), None
            self._memory(now)
            with self.cv:
                if self.error:
                    return
                for name, p in self.children.items():
                    life = self.life[name]
                    if p.poll() is not None:
                        continue
                    if now - life["line"] > self.silent_s:
                        bad = f"The side process {name} sent no line for {now - life['line']:.0f} s. It hangs. See run.log."
                    elif life["state"] == "run" and now - life["cpu_t"] > self.stall_s:
                        bad = (f"The side process {name} used no CPU and no disk for {now - life['cpu_t']:.0f} s while "
                               f"it ran a stage. It hangs. See run.log.")
                    if bad:
                        self.error = ("RuntimeError", bad)
                        self.cv.notify_all()
                        break
            if bad:
                self.say("side:", bad)
                self.close()
                return

    def _memory(self, now):
        """The memory part of the watchdog: the peaks, and the low-memory stop (see the module text)."""
        free, own = self.free_mb(), private_mb()
        victim = None
        with self.cv:
            if own is not None:
                self.peak["main"] = max(self.peak.get("main", 0), own)
            running = [n for n, p in self.children.items() if p.poll() is None and n not in self.fb
                       and any(e.get("child") == n and e["status"] not in FINAL for e in self.st.values())]
            if free is None or not running:
                return
            self.min_free = free if self.min_free is None else min(self.min_free, free)
            if free < self.low_mb and now - self.last_stop > STOP_GAP_S:
                victim = max(running, key=lambda n: self.life[n].get("mb", 0))
                self.last_stop = now
        if victim:
            self.fallback(victim, f"low memory: {free} MB free commit memory, under {self.low_mb} MB")

    def fallback(self, name, reason, kill=True):
        """The child name stops (kill), and each of its stages that did not end gets the status "fallback": the main
        process runs them at their serial places (A132). One "side:" line for run.log."""
        with self.cv:
            if name in self.fb:
                return
            self.fb[name] = reason
            stages = [s for s, e in self.st.items() if e.get("child") == name and e["status"] not in FINAL]
            for s in stages:
                self.st[s].update(status="fallback", text=reason)
            self.cv.notify_all()
        self.say(f"side: the side process {name} stops ({reason}); the main process runs "
                 f"{', '.join(stages) or 'no stage'} at the serial place (parallel fallback)")
        p = self.children.get(name)
        if kill and p is not None and p.poll() is None:
            p.kill()

    def fallback_reason(self, stage):
        with self.cv:
            e = self.st.get(stage, {})
            return e.get("text") if e.get("status") == "fallback" else None

    def memory_report(self):
        """One line for run.log: the memory peaks of each process and the lowest free commit memory (A132)."""
        with self.cv:
            peaks = ", ".join(f"{k} {v} MB" for k, v in sorted(self.peak.items()))
            low = self.min_free
        self.say(f"side: memory peaks (private): {peaks or '-'}; lowest free commit memory with side processes: "
                 f"{'-' if low is None else str(low) + ' MB'}")

    def close(self):
        """Stops each child that still runs (an error of the main process, or the end of the run)."""
        for p in self.children.values():
            if p.poll() is None:
                p.kill()

    def _read(self, name, p):
        try:
            for line in p.stdout:
                self._line(name, line.rstrip("\r\n"))
            rc = p.wait()
            try:
                p.stdout.close()
            except OSError:
                pass
            with self.cv:
                open_ = [s for s, e in self.st.items() if e.get("child") == name and e["status"] not in FINAL]
                if name in self.fb:                   # a fallback: the stop was expected (or the stages end in main)
                    for s in open_:
                        self.st[s].update(status="fallback", text=self.fb[name])
                elif (rc != 0 or open_) and self.error is None:
                    self.error = ("RuntimeError", f"The side process {name} stopped (exit code {rc}) before the "
                                                  f"stages {', '.join(open_) or '-'} ended. See run.log.")
                self.cv.notify_all()
        except Exception as e:          # a reader thread must not stop with no record: the main process waits for it
            with self.cv:
                self.error = self.error or (type(e).__name__, f"side process {name}: {e}")
                self.cv.notify_all()

    def _line(self, name, line):
        now = time.time()
        w = line.split(" ")
        with self.cv:
            life = self.life.get(name)
            if life is not None:
                life["line"] = now
                if len(w) in (4, 5, 6) and w[:2] == ["@side", "alive"]:
                    cpu = float(w[2])
                    pages = int(w[5]) if len(w) == 6 and int(w[5]) >= 0 else None
                    disk = pages is not None and (life["pages"] is None or pages >= life["pages"] + self.stall_pages)
                    if cpu >= life["cpu"] + 1.0 or disk or w[3] != life["state"]:
                        life.update(cpu=cpu, pages=pages, cpu_t=now)   # progress (or a new state: the stall time starts again)
                    life["state"] = w[3]
                    if len(w) >= 5:
                        life["mb"] = int(float(w[4]))
                        self.peak[name] = max(self.peak.get(name, 0), life["mb"])
        if len(w) in (4, 5, 6) and w[:2] == ["@side", "alive"]:
            return                                            # not in run.log: one line each 15 s of each child
        self.say(line)                                        # run.log: each line of the child as it is
        if len(w) < 3 or w[0] != "@side":
            return
        stage, what, court_done = w[1], w[2], False
        if stage == "error" and is_memory_error(w[3] if len(w) > 3 else "", " ".join(w[4:])):
            self.fallback(name, f"memory error in {what}: {w[3] if len(w) > 3 else ''} {' '.join(w[4:])}"[:300],
                          kill=False)                 # the child ends by itself after its error line
            return
        with self.cv:
            if stage == "error":
                self.error = (w[3] if len(w) > 3 else "RuntimeError", " ".join(w[4:]))
            elif stage == "court" and what == "ready":
                self.ready = True
            else:
                e = self.st.setdefault(stage, {"status": "wait", "announced": False, "child": name})
                if what == "start":
                    e["status"] = "run"
                elif what == "done":
                    e.update(status="done", s=float(w[3]), key=None if w[4] == "-" else w[4])
                    self.record(stage, e["s"], e["key"])
                    if e["announced"]:
                        self.say("@stage", stage, "done", e["s"])
                    court_done = stage == "court"
                elif what in ("skip", "notrun"):
                    e["status"] = what
                elif what == "failed":
                    e.update(status="failed", text=" ".join(w[3:]))
            self.cv.notify_all()
        if court_done:
            problem = self.on_court()
            with self.cv:
                if problem:
                    self.cancel = problem
                self.checked = True
                self.cv.notify_all()
            self._pose(not problem)

    def _pose(self, ok):
        """ok: the court is known good (True) or has a problem (False). Sends "nopose" at once, or "pose" when the
        ball stage also ended."""
        with self.cv:
            if ok is not None:
                self.pose_ok = ok
            pose = self.st.get("pose")
            if pose is None or self.pose_sent or self.pose_ok is None or (self.pose_ok and not self.ball_over):
                return
            self.pose_sent = True
            text = "pose" if self.pose_ok else "nopose"
        self.send(pose["child"], text)

    def court_known(self, ok):
        """The main process ran the court stages (no court side process, A132): ok = no court problem. Pose then runs
        after the ball stage, or not at all."""
        self._pose(bool(ok))

    def ball_done(self):
        """The main process: the ball stage ended (also after BallCancel). Pose can now use the GPU."""
        with self.cv:
            self.ball_over = True
        self._pose(None)

    # ---- the main thread
    def check(self):
        """Raises the error of a child, or BallCancel after a court problem (the ball stage calls it)."""
        if self.error:
            raise side_error(*self.error)
        if self.cancel:
            raise BallCancel(self.cancel)

    def status(self, stage):
        with self.cv:
            return self.st.get(stage, {}).get("status")

    def wait(self, test, what):
        """Waits until test() (under the lock) is true. Raises the error of a child."""
        t0, said = time.time(), False
        with self.cv:
            while not test():
                if self.error:
                    raise side_error(*self.error)
                if not said and time.time() - t0 > 2:
                    self.say(f"side: the main process waits for {what}")
                    said = True
                self.cv.wait(5)
            if self.error:
                raise side_error(*self.error)

    def wait_stages(self, stages):
        self.wait(lambda: all(self.st.get(s, {}).get("status", "done") in FINAL for s in stages), " and ".join(stages))

    def wait_court_json(self):
        """Waits until court.json of this run is final, or the court stage is done and checked (cancel then has the
        court problem, for example no court.json: no court)."""
        self.wait(lambda: self.ready or self.checked or self.st.get("court", {}).get("status") == "fallback",
                  "court.json")

    def announce(self, stage):
        """Prints the app line of a side stage at its place of the serial order: start (and done when it is done),
        skip, or nothing (notrun). Returns the status. The stage must be final or running."""
        with self.cv:
            e = self.st.get(stage)
            if e is None or e["announced"]:
                return None if e is None else e["status"]
            if e["status"] == "fallback":
                return "fallback"                    # the main process runs it: its own app lines (not announced)
            if e["status"] == "skip":
                self.say("@stage", stage, "skip")
            elif e["status"] != "notrun":
                self.say("@stage", stage, "start")
                if e["status"] == "done":
                    self.say("@stage", stage, "done", e["s"])
            e["announced"] = True
            return e["status"]

    def failed_text(self, stage):
        with self.cv:
            e = self.st.get(stage, {})
            return e.get("text") if e.get("status") == "failed" else None
