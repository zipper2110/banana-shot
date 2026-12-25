"""Picture test, step A (plan version 3): the blocks in order. check-<m>: the lab 1/s + 4/s on the missed-point pieces
of part B (normal lock), then check.py (a difference stops the loop). A2-<m>: the app of today on the label windows (quick
1/s, close 4/s and 10/s; TIME lock). A1-<m>: the baseline at 10/s on the label windows, all people saved, one file for
each window (normal lock), then the tosses (no model). A3: the baseline on each frame near the serves (normal lock).
A STOP file (D:/bananashot-lab/ws/s5/a_arm/STOP) stops the loop before the next block. Done files are skipped.
Version 4 (2026-12-25): first the second m1116 pair of the deep speed check (speed-old, speed-s12: the app deep search
old and with the 2 speed-ups, ws/s5/a_speed); last step B: the quick looks 2/s and 4/s with the close looks 4/s and
10/s (TIME lock). Version 5 (2026-12-25): an estimate for each block from its video seconds; a block that takes 2 times its
estimate (at least 10 min) is stopped (only its own process tree), the lock is freed, and the normal retry applies.
Version 6 (2026-12-25, the review of the manager): first the control block with a pass limit (control_check.py; a
fail stops the loop); then the check, then A2 and A1 of each match (m1015 first), A3, B; the m1116 speed pair last, and
only if it ends within 5 h 15 min of the loop start (a retry also keeps this limit).
Use: loop_a.py [first block]"""
import json, os, subprocess, sys, time, glob, threading, re
sys.path.insert(0, 'D:/bananashot-lab/ws/s5/a_pics')
sys.path.insert(0, 'D:/bananashot-lab/ws/s5/a_base')
import run
from loop import load, c_free_gb
B = r'D:\bananashot-lab\ws\s5\a_pics'
PY = r'D:\bananashot-lab\venv\Scripts\python.exe'
MGR = r'C:\w\banana-shot\.claude\worktrees\mgr-docs\tools\auto-analysis'
STOP = r'D:\bananashot-lab\ws\s5\a_arm\STOP'
MIDS = ('m1015', 'm1020', 'm1021', 'm1030')
MISS = ('m1015', 'm1016', 'm1021', 'm1030', 'm1220')
SPEED = r'D:\bananashot-lab\ws\s5\a_speed'
# the estimates (min): from the video seconds of each block (A1: 10/s at 0.21 s for each picture; the control of version 5: 0.24 s)
CHECK_MIN = dict(m1015=3, m1016=5, m1021=3, m1030=3, m1220=10)
A2_MIN = dict(m1015=12, m1020=11, m1021=8, m1030=11)
A1_MIN = dict(m1015=40, m1020=37, m1021=26, m1030=37)   # version 6: 0.24 s for each picture (the control)
B_MIN = dict(m1015=19, m1020=17, m1021=12, m1030=17)
BLOCKS = [('control', False, 8)] + [('check-' + m, False, CHECK_MIN[m]) for m in MISS] \
    + [x for m in MIDS for x in (('A2-' + m, True, A2_MIN[m]), ('A1-' + m, False, A1_MIN[m]))] + [('A3', False, 35)] \
    + [('B-' + m, True, B_MIN[m]) for m in MIDS] + [('speed-old', True, 13), ('speed-s12', True, 12)]
END_MIN = 315   # the speed pair (and a retry) runs only if it ends within this many minutes of the loop start
CTRL = r'D:\bananashot-lab\ws\s5\a_pics\control_q'   # the control block of the queue (control_check.py writes PASS)
HUNG = 124   # the exit code of a block that the stop rule stopped
MIN_LIMIT = 10   # min: the smallest stop limit
STOPPED = [False]   # set by the stop rule before it stops the processes: the block then exits with HUNG


def watchdog(name, minutes):
    """Stops this block (its own child processes and their trees, then this process) after 2 x its estimate."""
    limit = max(2 * minutes, MIN_LIMIT)
    def stop():
        STOPPED[0] = True
        status(f'{name}: {limit} min = 2 x the estimate of {minutes} min: the stop rule stops the block (own process tree); the lock is freed')
        out = subprocess.run(['powershell', '-NoProfile', '-Command', f"(Get-CimInstance Win32_Process -Filter 'ParentProcessId={os.getpid()}').ProcessId"],
                             capture_output=True, text=True).stdout
        for pid in out.split():
            if pid.isdigit(): subprocess.run(['taskkill', '/PID', pid, '/T', '/F'], capture_output=True)
        os._exit(HUNG)
    t = threading.Timer(limit * 60, stop)
    t.daemon = True
    t.start()


def status(text):
    line = time.strftime('%Y-%m-%d %H:%M:%S') + ' ' + text
    open(os.path.join(B, 'status.txt'), 'a', encoding='utf-8').write(line + '\n')
    print(line, flush=True)
    subprocess.run([PY, '-I', os.path.join(MGR, 'lab_status.py'), 'now', '--who', 'S5', '--text', 'picture test: ' + text[:150]])


def pieces(jf):
    return [p['id'] for p in json.load(open(jf))['pieces']]


def done(name):
    kind, _, m = name.partition('-')
    if kind == 'speed': return os.path.exists(f'{SPEED}/full_m1116_{m}_2.json')
    if kind == 'control': return os.path.exists(f'{CTRL}/PASS')
    if kind == 'B': return all(os.path.exists(f'{B}/b/{p}.json') for p in pieces(f'{B}/jobs_{m}.json'))
    if kind == 'check': return all(os.path.exists(f'{B}/check/{p}.json') for p in pieces(f'{B}/jobs_miss_{m}.json'))
    if kind == 'A2': return all(os.path.exists(f'{B}/a2/{p}.json') for p in pieces(f'{B}/jobs_{m}.json'))
    if kind == 'A1': return all(os.path.exists(f'{B}/base10/{p}_toss.json') for p in pieces(f'{B}/jobs_{m}.json'))
    return all(os.path.exists(f'{B}/base0/{p}_toss.json') for m in MIDS if os.path.exists(f'{B}/jobs_a3_{m}.json') for p in pieces(f'{B}/jobs_a3_{m}.json')) \
        and all(os.path.exists(f'{B}/jobs_a3_{m}.json') for m in MIDS)


def one(name):
    log = os.path.join(B, 'logs', name + '.log')
    os.makedirs(os.path.dirname(log), exist_ok=True)
    status(f'{name}: lock taken; at the start: {load()}')
    def sample():
        while True:
            time.sleep(120)
            x = load()
            peak = any(float(v) >= 10.0 for v in re.findall(r' ([0-9.]+)%', x.split('top:')[1].split(';')[0])) if 'top:' in x else False
            open(os.path.join(B, 'logs', name + '_load.txt'), 'a').write(time.strftime('%H:%M:%S ') + ('PEAK ' if peak else '') + x + '\n')
    threading.Thread(target=sample, daemon=True).start()
    watchdog(name, dict((b[0], b[2]) for b in BLOCKS)[name])
    kind, _, m = name.partition('-')
    if kind == 'control':
        rc = run.java('DeepPictureLabMain', 'base', run.N, f'{B}\\jobs_control2.json', CTRL + r'\base10', '10', log=log)
        rc = rc or run.java('DeepPictureLabMain', 'basetoss', f'{B}\\jobs_control2.json', CTRL + r'\base10', log=log)
        rc = rc or run.java('DeepPictureLabMain', 'pics', run.N, f'{B}\\jobs_control2.json', CTRL + r'\app', '1', log=log)
        return rc or subprocess.run([PY, '-I', f'{B}\\control_check.py', CTRL], stdout=open(log, 'a')).returncode
    if kind == 'speed':
        sys.path.insert(0, SPEED)
        import importlib.util
        spec = importlib.util.spec_from_file_location('speedrun', SPEED + r'\run.py'); sr = importlib.util.module_from_spec(spec); spec.loader.exec_module(sr)
        return sr.java(m, 'DeepSpeedCheckMain', sr.N, r'D:\bananashot-lab\ws\s5\a_base\ctx_m1116.json', f'{SPEED}\\full_m1116_{m}_2.json', log=f'{SPEED}\\full_m1116_{m}_2.log')
    if kind == 'B': return run.java('DeepPictureLabMain', 'pics', run.N, f'{B}\\jobs_{m}.json', f'{B}\\b', '2,4', log=log)
    if kind == 'check': return run.java('DeepPictureLabMain', 'pics', run.N, f'{B}\\jobs_miss_{m}.json', f'{B}\\check', '1', log=log)
    if kind == 'A2': return run.java('DeepPictureLabMain', 'pics', run.N, f'{B}\\jobs_{m}.json', f'{B}\\a2', '1', log=log)
    if kind == 'A1':
        rc = run.java('DeepPictureLabMain', 'base', run.N, f'{B}\\jobs_{m}.json', f'{B}\\base10', '10', log=log)
        return rc or run.java('DeepPictureLabMain', 'basetoss', f'{B}\\jobs_{m}.json', f'{B}\\base10', log=log)
    rc = subprocess.run([PY, '-I', f'{B}\\a3.py', 'jobs'], stdout=open(log, 'a')).returncode
    for m in MIDS:
        rc = rc or run.java('DeepPictureLabMain', 'base', run.N, f'{B}\\jobs_a3_{m}.json', f'{B}\\base0', '0', log=log)
        rc = rc or run.java('DeepPictureLabMain', 'basetoss', f'{B}\\jobs_a3_{m}.json', f'{B}\\base0', log=log)
    return rc


def loop(first=None):
    names = [b[0] for b in BLOCKS]
    todo = BLOCKS[names.index(first) if first else 0:]
    status('loop starts: ' + ', '.join(b[0] for b in todo))
    t_start = time.time()
    failed = []
    for attempt in (1, 2):
        for name, timed, minutes in todo:
            if os.path.exists(STOP): status('STOP file: the loop stops'); return
            if c_free_gb() < 10.0: status(f'C: has {c_free_gb():.1f} GB free (under 10 GB): the loop stops'); return
            if name == 'check-' + MISS[-1] and done(name) and attempt == 1:
                rc = subprocess.run([PY, '-I', f'{B}\\check.py', f'{B}\\check'], stdout=open(os.path.join(B, 'logs', 'check.out'), 'w')).returncode
                if rc != 0: status('the check found a difference against part B (logs/check.out): the loop stops'); return
            if done(name): continue
            left = END_MIN - (time.time() - t_start) / 60
            if name == 'speed-old' and left < sum(b[2] for b in BLOCKS if b[0].startswith('speed')):
                status(f'speed pair skipped: {left:.0f} min left of {END_MIN} min, the pair needs 25 min'); break
            if attempt == 2 and left < minutes:
                status(f'{name}: retry skipped: {left:.0f} min left of {END_MIN} min'); continue
            what = ('TIME ' if timed else '') + f'S5 picture test {name} (about {minutes} min)'
            status(f'{name}: waits for the lock (about {minutes} min), try {attempt}')
            t = time.time()
            rc = subprocess.run([PY, '-I', os.path.join(MGR, 'heavy_lock.py'), 'run', '--who', 's5', '--what', what, '--',
                                 PY, '-I', os.path.join(B, 'loop_a.py'), 'one', name]).returncode
            status(f'{name}: rc {rc}, {(time.time() - t) / 60:.1f} min; after: {load()}')
            if name == 'control' and rc != 0:
                status(f'the control block failed (rc {rc}, logs/control.log): the loop stops'); return
            if rc != 0:
                failed.append((name, rc))
                status(f'{name}: ' + ('stopped by the stop rule' if rc == HUNG else f'error rc {rc}') + f' (log logs/{name}.log); the loop goes on')
                if attempt == 1 and len([x for x in failed if x[1] == rc]) >= 2: status(f'two blocks failed with rc {rc}: the loop stops'); return
                continue
            if name == 'check-' + MISS[-1]:
                rc = subprocess.run([PY, '-I', f'{B}\\check.py', f'{B}\\check'], stdout=open(os.path.join(B, 'logs', 'check.out'), 'w')).returncode
                if rc != 0: status('the check found a difference against part B (logs/check.out): the loop stops'); return
                status('the check passed (logs/check.out)')
            time.sleep(30)
        todo = [b for b in todo if any(f[0] == b[0] for f in failed)]
        failed = []
        if not todo: break
        status('again: ' + ', '.join(b[0] for b in todo))
    for v in ('old', 's12'):
        if os.path.exists(f'{SPEED}/full_m1116_{v}_2.json'):
            subprocess.run([PY, '-I', f'{SPEED}\\cmp.py', f'{SPEED}\\full_m1116_old.json', f'{SPEED}\\full_m1116_{v}_2.json'], stdout=open(os.path.join(B, 'logs', f'speed_{v}.out'), 'w'))
    subprocess.run([PY, '-I', f'{B}\\score.py'], stdout=open(os.path.join(B, 'logs', 'score.out'), 'w'))
    subprocess.run([PY, '-I', f'{B}\\a3.py', 'score'], stdout=open(os.path.join(B, 'logs', 'a3.out'), 'w'))
    status('the control, A, B (and the speed pair if it ran) done; score.md, a3_0.50.md, a3_0.70.md and logs/speed_*.out written')
    subprocess.run([PY, '-I', os.path.join(MGR, 'lab_status.py'), 'idle', '--who', 'S5'])


if __name__ == '__main__':
    if len(sys.argv) > 1 and sys.argv[1] == 'one':
        rc = one(sys.argv[2])
        sys.exit(HUNG if STOPPED[0] else rc)
    loop(*(sys.argv[1:2]))
